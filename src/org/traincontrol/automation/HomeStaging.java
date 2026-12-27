package org.traincontrol.automation;

import org.traincontrol.util.I18n;
import java.util.ArrayList;
import org.traincontrol.base.Accessory;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Deque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.IdentityHashMap;
import java.util.Objects;
import org.traincontrol.base.Locomotive;

/**
 * Plans the moves that put every locomotive back on its home station.
 *
 * Home is where a locomotive was when it first appeared on the graph (Layout.claimHome).  A locomotive with no home is
 * a *free agent*: it may be moved aside but never has to end anywhere in particular.
 *
 * <b>This is a rearrangement problem, not a routing one.</b>  A station holds one locomotive, so a train cannot go home
 * while another sits there.  Pebble motion on a graph: feasibility is polynomial, the shortest solution is NP-hard.
 *
 * <b>Nothing here touches the live layout.</b>  snapshot() copies the occupancy and the planner works on that copy;
 * it does NOT call Layout.isPathClear (live feedback cannot be evaluated for a hypothetical future).  At rest a
 * locomotive occupies exactly its own station's sensor, so a point is passable iff its s88 is not one an occupied
 * station reports.  Occupancy is keyed by <b>sensor address, not by point</b>: points may share an s88.
 *
 * Plans are sequential, one train at a time; the runtime may overlap the moves provided it respects their order.
 *
 * @author Adam
 */
public final class HomeStaging
{
    /** Configurations examined before the search gives up.  Reached only on large, tightly packed
     *  layouts; a plain greedy pass solves the ordinary case without searching at all. */
    private static final int SEARCH_LIMIT = 50000;

    /**
     * How heavily the second half of the search weighs moves still needed against moves made (OB-230): weighted, the
     * plan may be longer by at most this factor, but a crowded railway does not run out of budget.
     */
    private static final int ANY_PLAN_WEIGHT = 5;

    /**
     * Route work one plan may spend (`spent`), shared between the passes (OB-230).  Work, not time, so a plan is the
     * same on any machine (OB-413); about 10 s on the owner's machine.  No solution says NO_PLAN_FOUND within it.
     */
    private static final long SEARCH_BUDGET = 175000000L;

    /** What an edge a route tries costs, in places of the own-tail walk (OB-413); measured at about eight. */
    private static final int EDGE_COST = 8;

    /** The budget this planner uses; a field so a test can shrink it. */
    private long budget = SEARCH_BUDGET;

    /** Route work spent by the search in progress, counted in `firstClearRoute`: routes, edges tried, places walked. */
    private long spent;

    /** Whether a pass stopped at its share of the budget or at SEARCH_LIMIT with arrangements still open. */
    private boolean ranOut;

    /** Expansions allowed per route search.  A point can be revisited under different accessory settings. */
    private static final int ROUTE_SEARCH_LIMIT = 20000;

    private final Layout layout;

    /** Station -> occupant, at the moment of the snapshot.  The whole of the planner's world. */
    private final Map<Point, Locomotive> start;

    private final Map<Locomotive, Point> homes;

    /** Every station a locomotive could rest on, snapshot once. */
    private final List<Point> stations;

    /** Sensors that were genuinely reading occupied when the snapshot was taken. */
    private final Set<String> sensorsSet;

    /** Which points report each sensor, so a sensor can be released when its point is vacated. */
    private final Map<String, List<Point>> pointsBySensor;

    /** The track trains were lying across at the snapshot, and who (OB-184), as `Layout.isPathClear` consults it. */
    private final Map<Locomotive, Map<Edge, Locomotive>> coveredAtStart;

    /** The same, by place rather than by edge - what the shared-metal refusal is narrowed with. */
    private final Map<Locomotive, Map<String, Locomotive>> placesCoveredAtStart;

    /**
     * The route each train the search has moved last took, for the arrangement being expanded (OB-228, MT-335); set
     * before every expansion.
     */
    private Map<Locomotive, List<Edge>> movedAlong = new HashMap<>();

    /** A train's body at a square, by the square, the train and the road the plan moved it along (OB-294). */
    private final Map<List<Object>, TrainFit.Body> bodies = new HashMap<>();

    /** The places of an edge as numbers, so a route is checked from its last edge on. */
    private final Map<String, Integer> placeNumbers = new HashMap<>();
    private final Map<Edge, BitSet> placesOf = new IdentityHashMap<>();

    /** The last refusal by the train's own cars, and whether the search passes them, to tell if they alone hold it (OB-771). */
    private String heldByItsCars;
    private boolean passesItsCars;

    /** What the greedy pass left in `movedAlong`, for A* to start from. */
    private Map<Locomotive, List<Edge>> greedyMovedAlong = new HashMap<>();

    /** The covering each moved train would leave, by train and route, so a route is walked once per search. */
    private final Map<List<Edge>, Map<Edge, Locomotive>> coveredByAMove = new IdentityHashMap<>();

    /** The same, in places. */
    private final Map<List<Edge>, Map<String, Locomotive>> placesByAMove = new IdentityHashMap<>();

    /** Stations with zero incoming edges - hand-staged launch pads; see snapshot. */
    private final Set<String> launchPads;

    private HomeStaging(Layout layout, Map<Point, Locomotive> start, Map<Locomotive, Point> homes,
        List<Point> stations, Set<String> sensorsSet, Map<String, List<Point>> pointsBySensor,
        Set<String> launchPads)
    {
        this.launchPads = launchPads;
        this.layout = layout;
        this.start = start;

        // Taken once with the starting state, at both grains (edges a tail touches, metal it lies on), one train at a
        // time.
        this.coveredAtStart = new LinkedHashMap<>();
        this.placesCoveredAtStart = new LinkedHashMap<>();

        if (layout != null)
        {
            for (Map.Entry<Locomotive, Object[]> tail : layout.tailsOfEachStandingTrain().entrySet())
            {
                @SuppressWarnings("unchecked")
                Map<Edge, Locomotive> edges = (Map<Edge, Locomotive>) tail.getValue()[0];
                @SuppressWarnings("unchecked")
                Map<String, Locomotive> places = (Map<String, Locomotive>) tail.getValue()[1];

                this.coveredAtStart.put(tail.getKey(), edges);
                this.placesCoveredAtStart.put(tail.getKey(), places);
            }
        }

        this.homes = homes;
        this.stations = stations;
        this.sensorsSet = sensorsSet;
        this.pointsBySensor = pointsBySensor;
    }

    /**
     * Copies everything the planner needs out of a layout.  Nothing afterwards reads live state.
     */
    public static HomeStaging snapshot(Layout layout)
    {
        Map<Point, Locomotive> occupancy = new LinkedHashMap<>();
        List<Point> stations = new ArrayList<>();
        Set<String> sensorsSet = new HashSet<>();
        Map<String, List<Point>> pointsBySensor = new HashMap<>();

        for (Point p : layout.getPoints())
        {
            if (p.isDestination() && p.isActive()) stations.add(p);

            if (p.getCurrentLocomotive() != null) occupancy.put(p, p.getCurrentLocomotive());

            if (p.getS88() != null)
            {
                if (!pointsBySensor.containsKey(p.getS88())) pointsBySensor.put(p.getS88(), new ArrayList<>());

                pointsBySensor.get(p.getS88()).add(p);

                // READ, never inferred: a stationary locomotive need not hold its sensor (simulation pulses feedback).
                if (layout.isFeedbackOccupied(p.getS88())) sensorsSet.add(p.getS88());
            }
        }

        // Launch pads: stations with zero incoming edges, where trains are staged by hand; the search never moves one
        // off.
        Set<Point> entered = new HashSet<>();

        for (Edge e : layout.getEdges()) entered.add(e.getEnd());

        Set<String> launchPads = new HashSet<>();

        for (Point p : layout.getPoints())
        {
            if (!entered.contains(p)) launchPads.add(p.getName());
        }

        // A POSITIONAL home on a launch pad stops being a home once the locomotive has LEFT (nothing can re-enter, and
        // a plan is all-or-nothing); still standing there it is satisfied.  An ASSIGNED home keeps the strict contract.
        Map<Locomotive, Point> homes = new LinkedHashMap<>(layout.getHomeStations());

        for (Iterator<Map.Entry<Locomotive, Point>> it = homes.entrySet().iterator(); it.hasNext();)
        {
            Map.Entry<Locomotive, Point> entry = it.next();

            // Identity, not a name: a name comparison would answer false for ever and treat every home as positional.
            boolean assigned = entry.getKey().equals(entry.getValue().getHomeLoc());
            // The SQUARE, not the Point (MT-165): a train on the other copy of its own home would read as not on it.
            boolean standingOnIt = atHome(entry.getValue(), locationOf(occupancy, entry.getKey()));

            if (!assigned && !standingOnIt && launchPads.contains(entry.getValue().getName())) it.remove();
        }

        // A PAUSED TRAIN STAYS WHERE IT STANDS (FR-117): its home is where it stands, so nothing is planned for it and
        // the search never moves it (`paused`); one away from a home of its own is logged (`getPausedAwayFromHome`).
        Set<Locomotive> paused = new HashSet<>();
        List<Locomotive> pausedAway = new ArrayList<>();

        for (Locomotive l : new LinkedHashSet<>(occupancy.values()))
        {
            if (!l.isAutonomyPaused()) continue;

            paused.add(l);

            Point at = locationOf(occupancy, l);
            Point home = homes.get(l);

            if (home == null) continue;

            if (!atHome(home, at)) pausedAway.add(l);

            homes.put(l, at);
        }

        HomeStaging staging = new HomeStaging(layout, occupancy, homes, stations,
            sensorsSet, pointsBySensor, launchPads);

        staging.paused = paused;
        staging.pausedAway = pausedAway;

        return staging;
    }

    /** The trains paused when the snapshot was taken, which no plan moves (FR-117). */
    private Set<Locomotive> paused = Collections.emptySet();

    /** Those of them standing away from a home of their own, which the plan leaves there (FR-117). */
    private List<Locomotive> pausedAway = Collections.emptyList();

    /**
     * The paused trains standing away from their homes, which the plan leaves where they stand (FR-117), for the log.
     */
    public List<Locomotive> getPausedAwayFromHome()
    {
        return Collections.unmodifiableList(pausedAway);
    }

    // The answer

    /**
     * Why a staging run is or is not available.
     *
     * IMPOSSIBLE and NO_PLAN_FOUND are deliberately different answers.  The first is a proof - some
     * locomotive has no route to its home under any arrangement of the others.  The second means the
     * search ran out of room, which is not the same claim, and reporting it as impossible would be a
     * statement this class cannot support.
     */
    public enum Outcome
    {
        /** Every locomotive with a home is already on it */
        ALREADY_HOME,
        /**
         * Every train that can be sent home is home, but some are paused (OB-355): not ALREADY_HOME; see getBlocked.
         */
        PAUSED_AWAY,
        /** A plan exists - see getMoves */
        READY,
        /** No locomotive is placed on the graph */
        NO_LOCOMOTIVES,
        /** Locomotives are placed, but none has a home to return to */
        NO_HOMES,
        /** At least one locomotive cannot reach its home at all - see getBlocked */
        IMPOSSIBLE,
        /** No plan was found within the search limit.  May still be possible. */
        NO_PLAN_FOUND,

        /**
         * A locomotive is held on more than one point, so where it stands cannot be said (see getBlocked): a failed
         * unlock leaves reservations the model cannot tell from a train.
         */
        POSITION_AMBIGUOUS,

        /** Something is already moving - not a conclusion about the layout, just the wrong moment. */
        LOCOMOTIVES_RUNNING
    }

    /**
     * One locomotive, one path, to be executed in list order.
     */
    public static final class Move
    {
        private final Locomotive loc;
        private final List<Edge> path;

        Move(Locomotive loc, List<Edge> path)
        {
            this.loc = loc;
            this.path = path;
        }

        public Locomotive getLocomotive()
        {
            return this.loc;
        }

        public List<Edge> getPath()
        {
            return this.path;
        }

        public Point getEnd()
        {
            return this.path.get(this.path.size() - 1).getEnd();
        }

        @Override
        public String toString()
        {
            // The square, not the builder's copy of it - this is the "planned" line the log shows.
            return this.loc.getName() + " -> " + Layout.placeNameOf(getEnd());
        }
    }

    /**
     * The result of planning: whether it can run, and what it would do.
     */
    public static final class Plan
    {
        private final Outcome outcome;
        private final List<Move> moves;
        private final List<Locomotive> blocked;

        /**
         * Why each locomotive could not be brought home, or empty when nothing was found wrong (FR-078); see
         * `getReasons`.
         */
        private final Map<Locomotive, List<String>> reasons;

        Plan(Outcome outcome, List<Move> moves, List<Locomotive> blocked)
        {
            this(outcome, moves, blocked, Collections.<Locomotive, List<String>>emptyMap());
        }

        /** Whether the search used up its budget before trying every arrangement it could reach (OB-413). */
        private final boolean ranOut;

        Plan(Outcome outcome, List<Move> moves, List<Locomotive> blocked,
            Map<Locomotive, List<String>> reasons)
        {
            this(outcome, moves, blocked, reasons, false);
        }

        Plan(Outcome outcome, List<Move> moves, List<Locomotive> blocked,
            Map<Locomotive, List<String>> reasons, boolean ranOut)
        {
            this.outcome = outcome;
            this.moves = moves;
            this.blocked = blocked;
            this.reasons = reasons;
            this.ranOut = ranOut;
        }

        /**
         * Whether the search stopped at its limit with arrangements untried (OB-413), so a shorter plan may exist.
         * @return true when the budget, not the railway, ended the search
         */
        public boolean ranOutOfSearch()
        {
            return this.ranOut;
        }

        /**
         * Why each locomotive the plan could not bring home was refused (FR-078): a proof for IMPOSSIBLE, only what can
         * be SEEN for NO_PLAN_FOUND.
         * @return the sentences, keyed by locomotive, in the order the planner found them
         */
        public Map<Locomotive, List<String>> getReasons()
        {
            return Collections.unmodifiableMap(this.reasons);
        }

        /** A reason with the train's name before it, but where it names the train itself, its own cars being in the way (OB-771). */
        public static String line(Locomotive loc, String named, String why)
        {
            return why.startsWith(I18n.f("autolayout.errorTrackCoveredByStandingTrain", loc.getName(), "|").split("\\|")[0])
                ? why : I18n.f("autolayout.infoReturnToHomeWhy", named, why);
        }

        public Outcome getOutcome()
        {
            return this.outcome;
        }

        /** True when a staging run can be offered - there is something to do and a way to do it. */
        public boolean isPossible()
        {
            return this.outcome == Outcome.READY;
        }

        /** The moves, in the order they must be applied */
        public List<Move> getMoves()
        {
            return Collections.unmodifiableList(this.moves);
        }

        /** Locomotives that cannot reach their home, when the outcome is IMPOSSIBLE; the paused ones away, for PAUSED_AWAY */
        public List<Locomotive> getBlocked()
        {
            return Collections.unmodifiableList(this.blocked);
        }
    }

    // Planning

    /**
     * Works out how to get every homed locomotive back to its home.
     */
    public Plan plan()
    {
        Outcome trivial = triage();

        // Paused trains away from their homes are the plan's "blocked" here, so the sentence can name them
        if (trivial == Outcome.PAUSED_AWAY) return new Plan(trivial, empty(), new ArrayList<>(this.pausedAway));

        if (trivial != null) return new Plan(trivial, empty(), noLocs());

        // A locomotive in two places at once (a failed unlock leaves reservations that look like trains) cannot be
        // reasoned about: NO_PLAN_FOUND naming it, with the remedy (place the train on its square).
        List<Locomotive> ambiguous = new ArrayList<>();

        for (Locomotive l : this.start.values())
        {
            if (ambiguous.contains(l)) continue;

            int held = 0;

            for (Locomotive at : this.start.values())
            {
                if (at.equals(l)) held++;
            }

            if (held > 1) ambiguous.add(l);
        }

        if (!ambiguous.isEmpty()) return new Plan(Outcome.POSITION_AMBIGUOUS, empty(), ambiguous);

        // A locomotive with no route home is the only impossibility this class can prove; ones already home are
        // skipped.
        List<Locomotive> unreachable = new ArrayList<>();

        // One sentence per fact, per locomotive, for the log (FR-078).
        Map<Locomotive, List<String>> reasons = new LinkedHashMap<>();

        for (Locomotive l : this.start.values())
        {
            Point home = this.homes.get(l);

            if (home == null || atHome(home, locationOf(this.start, l))) continue;

            // A home the locomotive could never rest at, or an origin it cannot leave, is impossible by construction;
            // the STATELESS canRest, as this pre-scan reads the STARTING occupancy (OB-073).
            //
            // THE SQUARE: `canRest` and `connected` are asked of the same copy of the home.
            //
            // The inactive start is refused here deliberately: a square switched off is one its author said to leave
            // alone.
            if (!locationOf(this.start, l).isActive()
                || !locationOf(this.start, l).isDestination()
                || !canGetHome(l, locationOf(this.start, l), home))
            {
                unreachable.add(l);

                // And why (FR-078), asked of the same three conditions so the sentence describes the rule that refused.
                reasons.put(l, whyNotHome(l, locationOf(this.start, l), home));
            }
        }

        // Nor one that cannot leave where it stands (OB-325): it passes the scan above yet has no first move, and the
        // search would burn its budget naming nobody.  Asked with every other train taken off (`hasAFirstMove`).
        for (Locomotive l : this.start.values())
        {
            Point home = this.homes.get(l);

            if (home == null || unreachable.contains(l)) continue;

            Point from = locationOf(this.start, l);

            if (atHome(home, from) || this.hasAFirstMove(l, from, true)) continue;

            // Not where a sensor is all that holds it: a sensor reading occupied with no known train is live state, not
            // a proof; such a train is left to the search.
            if (this.hasAFirstMove(l, from, false)) continue;

            unreachable.add(l);
            this.passesItsCars = true;
            boolean itsCars = this.hasAFirstMove(l, from, false);
            this.passesItsCars = false;
            reason(reasons, l, itsCars ? this.heldByItsCars
                : I18n.f("autolayout.whyHomeCannotLeave", Layout.placeNameOf(from)));
        }

        // Goals that conflict, which no arrangement can satisfy: two homes on one detection section.  Provable
        // pairwise.
        for (Map.Entry<Locomotive, Point> a : this.homes.entrySet())
        {
            if (!this.start.containsValue(a.getKey())) continue;

            for (Map.Entry<Locomotive, Point> b : this.homes.entrySet())
            {
                if (a.getKey().equals(b.getKey()) || !this.start.containsValue(b.getKey())) continue;

                if (!sharesSection(a.getValue(), b.getValue())) continue;

                // Both already parked: nothing arrives, so nothing is checked; without the exemption the WHOLE run is
                // refused though a third locomotive only needed driving on.
                if (atHome(a.getValue(), locationOf(this.start, a.getKey()))
                    && atHome(b.getValue(), locationOf(this.start, b.getKey()))) continue;

                if (!unreachable.contains(a.getKey())) unreachable.add(a.getKey());
                if (!unreachable.contains(b.getKey())) unreachable.add(b.getKey());

                reason(reasons, a.getKey(), I18n.f("autolayout.whyHomeSharesASection",
                    Layout.placeNameOf(a.getValue()), b.getKey().getName(), Layout.placeNameOf(b.getValue())));
            }
        }

        // No cycle scan over the occupancy restrictions (OB-085): IMPOSSIBLE asserts no arrangement exists, so an
        // exhausted search answers NO_PLAN_FOUND.

        if (!unreachable.isEmpty()) return new Plan(Outcome.IMPOSSIBLE, empty(), unreachable, reasons);

        List<Move> moves = search();

        if (moves == null) return new Plan(Outcome.NO_PLAN_FOUND, empty(), noLocs(), whatCanBeSeen(), this.ranOut);

        return new Plan(Outcome.READY, moves, noLocs(), Collections.<Locomotive, List<String>>emptyMap(), this.ranOut);
    }

    /**
     * Compares the planner's idea of where each locomotive may go against the runtime's, for the state now.
     *
     * The planner re-implements the rules instead of calling isPathClear (live feedback); this checks that
     * re-implementation against the original for the ONE state where both can be asked, the present.
     *
     * Logged rather than enforced: a divergence is a defect in this class, not a reason to refuse a staging run.
     *
     * @return the number of disagreements
     */
    public int auditAgainstRuntime()
    {
        int disagreements = 0;
        Set<String> blocked = blockedSensors(this.start);

        for (Map.Entry<Point, Locomotive> e : this.start.entrySet())
        {
            Locomotive loc = e.getValue();

            // Inactive: getPossiblePaths is asked at rest, where the runtime's inactive rule is not in force.
            if (!e.getKey().isActive()) continue;

            Set<Point> runtimeSays = new HashSet<>();

            // Asked as a leg of Return Home, which alone may run through a stop-only station (FR-111): both sides must
            // answer about the same trips.
            for (List<Edge> path : this.layout.getPossiblePathsGoingHome(loc, true))
            {
                runtimeSays.add(path.get(path.size() - 1).getEnd());
            }

            Set<Point> plannerSays = new HashSet<>();

            for (Point to : this.stations)
            {
                if (firstClearRoute(this.start, blocked, loc, e.getKey(), to) != null) plannerSays.add(to);
            }

            for (Point p : runtimeSays)
            {
                // Inactive points are a correct divergence: at rest the runtime skips its inactive rule; the planner
                // reasons about running.
                if (!p.isActive()) continue;

                // And exclusions: getPossiblePaths does not filter on them (pickPath does).
                if (p.excludes(loc)) continue;

                // AND NO FR-001 EXEMPTION: both sides apply it in every tier, so they agree; an exemption would blind
                // the audit.

                if (!plannerSays.contains(p))
                {
                    disagreements++;
                    this.logStagingAudit(loc.getName(), Layout.placeNameOf(p), true);
                }
            }

            for (Point p : plannerSays)
            {
                // A destination only a lap reaches belongs on THIS side: `Layout.bfs` refuses a route doubling back
                // through its own square, the planner does not, and the RUNTIME agrees (`isPathClear`).
                if (onlyALapReachesIt(e.getKey(), p)) continue;

                if (!runtimeSays.contains(p))
                {
                    disagreements++;
                    this.logStagingAudit(loc.getName(), Layout.placeNameOf(p), false);
                }
            }
        }

        return disagreements;
    }

    /**
     * The part of the answer that needs no planning: is there anything to do at all?
     *
     * plan() delegates to it, so a caller can ask cheaply and the two cannot disagree.
     *
     * @return the outcome, or null when planning is needed to say more
     */
    public Outcome triage()
    {
        if (this.start.isEmpty()) return Outcome.NO_LOCOMOTIVES;

        boolean anyHomed = false;

        for (Locomotive l : this.start.values())
        {
            if (this.homes.containsKey(l)) anyHomed = true;
        }

        if (!anyHomed) return Outcome.NO_HOMES;

        if (misplaced(this.start) == 0)
        {
            // A paused train counts as home for the plan (FR-117), said apart so "already home" is not shown over
            // trains standing away (OB-355)
            return this.pausedAway.isEmpty() ? Outcome.ALREADY_HOME : Outcome.PAUSED_AWAY;
        }

        return null;
    }

    /**
     * Greedy first, then A*.
     *
     * The greedy pass sends home any locomotive whose home is free and reachable right now, repeatedly.
     * On a layout with spare stations that finishes the job without searching, which is the common
     * case.  What it cannot do is move a train *out of the way*, so anything cyclic falls through to
     * the search.
     */
    private List<Move> search()
    {
        Map<Point, Locomotive> state = new LinkedHashMap<>(this.start);

        // ONE BUDGET, for every search this runs, shared out below.
        this.spent = 0;
        this.ranOut = false;

        List<Move> plan = greedy(state);

        if (misplaced(state) == 0) return plan;

        Map<Locomotive, List<Edge>> greedyRoutes = new HashMap<>(this.movedAlong);

        // A SHARE OF THE BUDGET EACH (OB-230): from the railway as it stands, from where greedy stopped, then any plan;
        // thirds if greedy moved something, else halves.
        boolean retry = !plan.isEmpty();

        long share = this.budget / (retry ? 3 : 2);

        // From the railway as it stands first (OB-413): when it finishes it is the shortest plan, cheaply.
        this.greedyMovedAlong = new HashMap<>();

        List<Move> fromTheStart = astar(new LinkedHashMap<>(this.start), share, 1);

        if (fromTheStart != null) return fromTheStart;

        // Then from where the greedy pass left things, inheriting the routes that pass gave (OB-228).
        if (retry)
        {
            this.greedyMovedAlong = greedyRoutes;

            List<Move> rest = astar(state, 2 * share, 1);

            this.greedyMovedAlong = new HashMap<>();

            if (rest != null)
            {
                plan.addAll(rest);

                return plan;
            }
        }

        // And then for ANY plan, not the shortest (OB-230): a crowded railway runs the shortest-plan search out of
        // room.
        return astar(new LinkedHashMap<>(this.start), this.budget, ANY_PLAN_WEIGHT);
    }

    /**
     * Sends home, again and again, every train whose home is free and reachable; leaves `state` and `movedAlong` where
     * it stopped.
     */
    private List<Move> greedy(Map<Point, Locomotive> state)
    {
        List<Move> plan = new ArrayList<>();

        // Nothing has moved yet (OB-228).
        this.movedAlong = new HashMap<>();

        boolean progress = true;

        while (progress && misplaced(state) > 0)
        {
            progress = false;

            for (Locomotive l : new ArrayList<>(state.values()))
            {
                Point home = this.homes.get(l);

                if (home == null || atHome(home, locationOf(state, l))) continue;

                List<Edge> path = firstClearRoute(state, blockedSensors(state), l,
                    locationOf(state, l), home);

                if (path != null)
                {
                    apply(state, l, home);
                    plan.add(new Move(l, path));

                    // AND ITS TAIL NOW LIES ALONG THIS ROUTE, for every move after it (OB-228).
                    this.movedAlong.put(l, path);

                    progress = true;
                }
            }
        }

        return plan;
    }

    /**
     * A* over configurations, `movesStillNeeded` as heuristic weighted by `weight`, until `spent` reaches `until`.
     *
     * Admissible: the estimate counts only moves that cannot be avoided (OB-230).
     */
    private List<Move> astar(Map<Point, Locomotive> from, long until, int weight)
    {
        Map<String, Map<Point, Locomotive>> states = new HashMap<>();
        Map<String, Integer> cost = new HashMap<>();
        Map<String, Integer> score = new HashMap<>();
        Map<String, Move> arrivedBy = new HashMap<>();
        Map<String, String> cameFrom = new HashMap<>();

        // The routes each arrangement's moved trains came by, kept with it: same squares with different tails are
        // different arrangements.
        Map<String, Map<Locomotive, List<Edge>>> routesOf = new HashMap<>();
        Map<Locomotive, List<Edge>> startRoutes = new HashMap<>(this.greedyMovedAlong);

        String startKey = tailKey(from, startRoutes);

        routesOf.put(startKey, startRoutes);
        states.put(startKey, from);
        cost.put(startKey, 0);
        score.put(startKey, weight * movesStillNeeded(from));

        // Ordered on an f-score carried by each entry: re-scoring a state in the map would break the heap.
        //
        // Ties break towards the goal (OB-230).
        PriorityQueue<Scored> open = new PriorityQueue<>((a, b) -> a.score != b.score
            ? Integer.compare(a.score, b.score) : Integer.compare(a.stillNeeded, b.stillNeeded));

        open.add(new Scored(startKey, score.get(startKey), movesStillNeeded(from)));

        Set<String> closed = new HashSet<>();
        int examined = 0;

        while (!open.isEmpty())
        {
            if (examined >= SEARCH_LIMIT || this.spent >= until)
            {
                this.ranOut = true;

                break;
            }

            Scored polled = open.poll();
            String currentKey = polled.key;

            if (closed.contains(currentKey)) continue;

            // A cheaper route to this state was found after this entry was queued.  The better entry is
            // still in the queue and will come up in its own place, so this one is stale.
            if (polled.score != score.get(currentKey)) continue;

            closed.add(currentKey);
            examined++;

            Map<Point, Locomotive> current = states.get(currentKey);

            if (misplaced(current) == 0) return rebuild(currentKey, cameFrom, arrivedBy);

            // THE ROUTES THAT BROUGHT THE TRAINS TO THIS ARRANGEMENT (OB-228), as it was reached.
            this.movedAlong = routesOf.get(currentKey);

            // One set per state, not one per candidate move: nothing moves while we expand this state
            Set<String> blocked = blockedSensors(current);

            for (Locomotive l : new ArrayList<>(current.values()))
            {
                Point at = locationOf(current, l);

                // NOR A PAUSED TRAIN (FR-117): it stays where it stands, in somebody's way or not
                if (this.paused.contains(l)) continue;

                // A locomotive on a launch pad stays unless its assigned home lies elsewhere: a move off a pad (no
                // incoming edges) can never be undone.  Keyed on pad and home, not homelessness; one already dispatched
                // is free.
                Point ownHome = this.homes.get(l);

                // atHome: a train on the far copy of its own home square is at home; pinning the exact copy can ask for
                // an impossible move.
                if (this.launchPads.contains(at.getName()) && (ownHome == null || atHome(ownHome, at))) continue;

                // A train that cannot reverse is turned on the way only to go home (Adam: "This should only be allowed
                // if the train is going to reverse into its berth on the next turn.", OB-205), and only one THIS PLAN
                // has moved (`movedAlong` has an entry).
                boolean turnedByThePlan = !l.isReversible() && !atHome(ownHome, at)
                    && this.movedAlong.containsKey(l)
                    && (turnsATrainArrivingAt(at)
                        || turnedOnTheWay(this.movedAlong.get(l)));

                for (Point to : this.stations)
                {
                    if (to.equals(at) || current.containsKey(to)) continue;

                    if (turnedByThePlan && !atHome(ownHome, to)) continue;

                    if (!l.isReversible() && ownHome == null && turnsATrainArrivingAt(to)) continue;

                    List<Edge> path = firstClearRoute(current, blocked, l, at, to);

                    if (path == null) continue;

                    // Nor turned mid-move and sent on: a route may turn the train at a reversing point (MT-245),
                    // allowed only where the move ends somewhere the turn was FOR (home, a berth, or a square it rests
                    // facing out of).
                    boolean turnedOnTheWay = false;

                    for (int e = 0; e + 1 < path.size(); e++)
                    {
                        if (path.get(e).getEnd().isReversing()) turnedOnTheWay = true;
                    }

                    if (!l.isReversible() && turnedOnTheWay && !atHome(ownHome, to)
                        && !turnsATrainArrivingAt(to) && to.isAutoDestination())
                    {
                        continue;
                    }

                    Map<Point, Locomotive> next = new LinkedHashMap<>(current);
                    apply(next, l, to);

                    Map<Locomotive, List<Edge>> nextRoutes = new HashMap<>(this.movedAlong);

                    nextRoutes.put(l, path);

                    String nextKey = tailKey(next, nextRoutes);
                    int nextCost = cost.get(currentKey) + 1;

                    if (!cost.containsKey(nextKey) || nextCost < cost.get(nextKey))
                    {
                        states.put(nextKey, next);
                        cost.put(nextKey, nextCost);
                        int stillNeeded = movesStillNeeded(next);

                        score.put(nextKey, nextCost + weight * stillNeeded);
                        cameFrom.put(nextKey, currentKey);
                        arrivedBy.put(nextKey, new Move(l, path));
                        routesOf.put(nextKey, nextRoutes);
                        open.add(new Scored(nextKey, score.get(nextKey), stillNeeded));
                    }
                }
            }
        }

        return null;
    }

    private List<Move> rebuild(String end, Map<String, String> cameFrom, Map<String, Move> arrivedBy)
    {
        LinkedList<Move> out = new LinkedList<>();
        String at = end;

        while (cameFrom.containsKey(at))
        {
            out.addFirst(arrivedBy.get(at));
            at = cameFrom.get(at);
        }

        return out;
    }

    // The shadow rules

    /**
     * A route from one station to another that is clear in this hypothetical state, or null; breadth-first, so the
     * shortest.
     *
     * Searches the points that can be entered given who stands where, not a filtered few routes (a loop can block them
     * all).
     */
    private List<Edge> firstClearRoute(Map<Point, Locomotive> state, Set<String> blocked, Locomotive loc,
        Point from, Point to)
    {
        this.spent++;

        if (from == null || to == null || from.equals(to)) return null;

        // Not round a loop back onto the square it stands on (Adam: "These are the same point so we should never do a
        // round trip just to change direction").  Another copy of its own square is the same track (`atHome`).
        if (from.getBlock() != null && from.getBlock().equals(to.getBlock())) return null;

        // The origin is exempt from every other test but not these two: isPathClear applies its inactive-point rule to
        // the first edge.
        if (!from.isActive()) return null;

        // And "Starting point is not a station": staging is autonomous; missing it STARTS the run and the retry loop
        // abandons it.
        if (!from.isDestination()) return null;
        // FR-001 at the arrival is asked below of every square it arrives at, on the PLANNED state
        // (`auditAgainstRuntime`).
        if (!canRest(loc, to) || state.containsKey(to)) return null;

        // Where the plan has put everybody, for the FR-001 question at every square on the way (OB-295).
        final Point.Occupancy planned = plannedOccupancy(state);

        // Its own body as it stands here (OB-294): the road this plan moved it along, or what the railway records;
        // walked once per train and road.
        List<Edge> cameAlong = this.movedAlong.get(loc);

        if (cameAlong != null && (cameAlong.isEmpty() || !from.isSamePlaceAs(cameAlong.get(cameAlong.size() - 1).getEnd())))
        {
            cameAlong = null;
        }

        final TrainFit.Body ownBody = this.layout == null ? new TrainFit.Body()
            : this.bodies.computeIfAbsent(java.util.Arrays.asList(from, loc, cameAlong),
                key -> this.layout.fit().bodyOfATrainAt(from, loc, (List<Edge>) key.get(2)));

        Deque<Candidate> queue = new ArrayDeque<>();
        Map<String, List<Map<String, Accessory.accessorySetting>>> seen = new HashMap<>();
        int expansions = 0;

        // A train already standing on a reversing point sets off turned; anywhere else it does not.
        //
        // `turned` only keeps two routes to one square apart in the visited key; not seeded at a TERMINUS, where
        // `executePath`'s flip turns a backed-in train to face out, so seeding true would count it twice.
        //
        // From the copy it turns on where it may not carry on and may turn there (FR-260), as getPossiblePaths sets off
        final Point setOff = this.layout == null ? from : this.layout.journeys().setsOffFrom(from, loc);

        // Where its body lies, by whichever way it came in
        BitSet lies = numbersOf(ownBody.reach.keySet());
        for (TrainFit.Body way : ownBody.ways) lies.or(numbersOf(way.legs.keySet()));

        queue.add(new Candidate(setOff, new LinkedList<Edge>(),
            new HashMap<String, Accessory.accessorySetting>(), setOff.isReversing(), 0, lies));

        // The own-tail walk below returns at once for a train with no length, and costs nothing then.
        boolean walksItsBody = loc.getTrainLength() != null && loc.getTrainLength() > 0;

        while (!queue.isEmpty() && expansions++ < ROUTE_SEARCH_LIMIT)
        {
            Candidate current = queue.poll();

            // Nor onward out of a copy it may not carry on out of (FR-260), as isPathClear asks of a path's first edge
            if (current.at == from && from.barsPassingBySide(loc)) continue;
            // By name, not as the railway shuffles them: `Layout.getNeighbors` shuffles deliberately and this returns
            // the FIRST clear route, so a plan would flip between READY and NO_PLAN_FOUND.
            List<Edge> outward = new ArrayList<>(this.layout.getNeighbors(current.at));

            Collections.sort(outward, (one, two) -> one.getName().compareTo(two.getName()));

            for (Edge e : outward)
            {
                Point next = e.getEnd();

                this.spent += EDGE_COST;

                // The copy rule is NOT applied here: `Layout.bfs` refuses routes passing another copy of the start or
                // end square (menu and autonomy only), but applying it lost Return Home plans; the runtime agrees
                // (`isPathClear`) and `auditAgainstRuntime` matches.
                //
                // Whether the train has been turned around by the time it stands here: part of the STATE
                // (Candidate.turned).
                boolean turned = current.turned || next.isReversing();

                if (!canEnter(next, loc, blocked, state)) continue;

                // And not through a square held back by an occupied one (OB-295): FR-001 on the planned state, `to`
                // included.
                if (Point.heldBackBy(next, loc, planned) != null) continue;

                // And the track a standing train lies across (OB-184): the EDGE, since a long train protrudes past its
                // point.
                if (!passesTheTailsOfTrainsThatHaveNotMoved(e, loc, state)) continue;
                if (!passesTheTailsOfTrainsItHasMoved(e, loc, state)) continue;

                // Lock edges are deliberately NOT consulted: the runtime does not count an edge occupied when its point
                // holds another locomotive, and a staging plan runs ONE TRAIN AT A TIME (`auditAgainstRuntime` agrees).

                Map<String, Accessory.accessorySetting> commands = withCommandsOf(e, current.commands);

                // Two edges asking one accessory for opposite settings
                if (commands == null) continue;

                // Keyed by the situation, not the square: the same point reached with and without a reversal behind it
                // are two states.
                List<Edge> route = new LinkedList<>(current.route);
                route.add(e);

                int places = current.places + e.getPlaceIds().size();

                // The walk of its own body below, charged whether or not it is needed: another charge, another plan (OB-413).
                if (walksItsBody) this.spent += places;

                // And not round a loop into its own tail (OB-294), as `Layout.isPathClear` asks; prefix-closed, and
                // the route passed without this edge, so asked only where the edge comes back to the route or the body.
                BitSet rail = this.placesOf.computeIfAbsent(e, r -> numbersOf(r.getPlaceIds()));
                boolean comesBack = current.been.intersects(rail) || rail.cardinality() < e.getPlaceIds().size();
                String ownTail = !comesBack || this.passesItsCars ? null
                    : TrainFit.whyItWouldMeetItsOwnTail(route, loc, ownBody);
                if (ownTail != null)
                {
                    this.heldByItsCars = ownTail;
                    continue;
                }

                // Room is asked before the arrival is recorded: `alreadyReached` is a DOMINANCE test, so a short
                // arrival recorded first would drop a longer one unmeasured.  Asked only where the runtime asks
                // (MT-333).
                if (next.equals(to))
                {
                    // At the destination, the berth rule as well as the room (`TrainFit.whyABerthCannotHoldIt`, OB-073);
                    // the room as `measuredRoomAtTheEndOf`, not `whyTooLongForThisRoute`, which would be stricter
                    // (FR-087).
                    Integer room = TrainFit.measuredRoomAtTheEndOf(route, loc);

                    if (room != null && loc.getTrainLength() > room
                        && !TrainFit.theApproachItselfHoldsIt(route, loc))
                    {
                        continue;
                    }

                    // The station's stated capacity is not asked here: `canRest` ends with
                    // `at.validateTrainLength(loc)`.

                    if (TrainFit.whyABerthCannotHoldIt(route, loc) != null) continue;
                }
                else if (next.isReversing())
                {
                    // Only a square the train turns at, as the runtime judges it (MT-333).
                    Integer room = TrainFit.measuredRoomAtTheEndOf(route, loc);

                    if (room != null && loc.getTrainLength() > room) continue;
                }

                String key = next.getUniqueId() + (turned ? "/turned" : "/straight");

                if (alreadyReached(seen, key, commands)) continue;

                if (!seen.containsKey(key)) seen.put(key, new ArrayList<>());
                seen.get(key).add(commands);

                if (next.equals(to))
                {
                    // Room was asked above, before this arrival was recorded.
                    //
                    // No turn is required (Adam: "Return home is manual, take the rule out and say why."), as in
                    // `isPathClear` for manual operation; `pickPath` keeps the rule.
                    return route;
                }

                // A terminus may be arrived at but not driven through, so it is never expanded
                if (next.isTerminus()) continue;

                BitSet been = (BitSet) current.been.clone();
                been.or(rail);
                queue.add(new Candidate(next, route, commands, turned, places, been));
            }
        }

        return null;
    }

    /** A queued state and the score it was queued with, so re-scoring cannot reorder what is already in. */
    private static final class Scored
    {
        private final String key;
        private final int score;

        /** The estimate alone, which breaks a tie between two equal scores (OB-230) */
        private final int stillNeeded;

        private Scored(String key, int score, int stillNeeded)
        {
            this.key = key;
            this.score = score;
            this.stillNeeded = stillNeeded;
        }
    }

    /** A partial route and the accessory settings it has committed to along the way. */
    private static final class Candidate
    {
        private final Point at;
        private final List<Edge> route;
        private final Map<String, Accessory.accessorySetting> commands;

        /** Whether a reversing point has been passed on the way here: part of the STATE, not of the square. */
        private final boolean turned;

        /** The places along `route`, which is what walking it costs (OB-413). */
        private final int places;

        /** Those places and the ones the train's body lay on, as numbers. */
        private final BitSet been;

        private Candidate(Point at, List<Edge> route, Map<String, Accessory.accessorySetting> commands,
            boolean turned, int places, BitSet been)
        {
            this.at = at;
            this.route = route;
            this.commands = commands;
            this.turned = turned;
            this.places = places;
            this.been = been;
        }
    }

    /** These places as numbers, the same for a place every time. */
    private BitSet numbersOf(Collection<String> places)
    {
        BitSet numbers = new BitSet();
        for (String place : places) numbers.set(this.placeNumbers.computeIfAbsent(place, p -> this.placeNumbers.size()));
        return numbers;
    }

    /**
     * The commands so far plus this edge's, or null if they contradict.
     *
     * One accessory cannot be asked for two settings on one route: isPathClear refuses the same way.
     */
    static Map<String, Accessory.accessorySetting> withCommandsOf(Edge e,
        Map<String, Accessory.accessorySetting> soFar)
    {
        return withCommands(e.getConfigCommands(), soFar);
    }

    /**
     * The settings so far plus these, or null where one is set two ways; change `GraphReducer.searchBySettings` too.
     */
    static Map<String, Accessory.accessorySetting> withCommands(Map<String, Accessory.accessorySetting> settings,
        Map<String, Accessory.accessorySetting> soFar)
    {
        if (settings.isEmpty()) return soFar;

        Map<String, Accessory.accessorySetting> merged = new HashMap<>(soFar);

        for (Map.Entry<String, Accessory.accessorySetting> command : settings.entrySet())
        {
            Accessory.accessorySetting existing = merged.get(command.getKey());

            if (existing != null && !existing.equals(command.getValue())) return null;

            merged.put(command.getKey(), command.getValue());
        }

        return merged;
    }

    /**
     * Whether an earlier arrival here committed to nothing these have not; change `GraphReducer.alreadyReached` too.
     */
    static boolean alreadyReached(Map<String, List<Map<String, Accessory.accessorySetting>>> seen,
        String p, Map<String, Accessory.accessorySetting> commands)
    {
        if (!seen.containsKey(p)) return false;

        for (Map<String, Accessory.accessorySetting> earlier : seen.get(p))
        {
            boolean dominates = true;

            for (Map.Entry<String, Accessory.accessorySetting> command : earlier.entrySet())
            {
                if (!command.getValue().equals(commands.get(command.getKey())))
                {
                    dominates = false;
                    break;
                }
            }

            if (dominates) return true;
        }

        return false;
    }

    /** Whether this edge is free of the tails the plan's own moves leave (OB-228); a train never blocks itself. */
    private boolean passesTheTailsOfTrainsItHasMoved(Edge edge, Locomotive mover, Map<Point, Locomotive> state)
    {
        if (this.layout == null || this.movedAlong.isEmpty()) return true;

        for (Map.Entry<Locomotive, List<Edge>> moved : this.movedAlong.entrySet())
        {
            Locomotive train = moved.getKey();
            List<Edge> road = moved.getValue();

            if (train.equals(mover) || road == null || road.isEmpty()) continue;

            Map<Edge, Locomotive> covered = tailOfAMove(train, road, state);

            if (covered == null) continue;

            Map<String, Locomotive> places = this.placesByAMove.computeIfAbsent(road,
                r -> this.layout.placesATailWouldCover(r.get(r.size() - 1).getEnd(), train, r));

            // The same question as for a train that has not moved, asked of the tail this move left
            if (liesAcross(edge, train, covered, places)) return false;
        }

        return true;
    }

    /** The track a moved train's tail lies across, or null once it no longer stands where its road ends. */
    private Map<Edge, Locomotive> tailOfAMove(Locomotive train, List<Edge> road, Map<Point, Locomotive> state)
    {
        Point end = road.get(road.size() - 1).getEnd();

        if (end == null || !train.equals(state.get(end))) return null;

        return this.coveredByAMove.computeIfAbsent(road, r -> this.layout.edgesATailWouldCover(end, train, r));
    }

    /**
     * Whether this edge is free of the tails of trains still where they started (OB-184); every train lying across it
     * is asked, a train never blocks ITSELF.
     */
    private boolean passesTheTailsOfTrainsThatHaveNotMoved(Edge edge, Locomotive mover,
        Map<Point, Locomotive> state)
    {
        Set<Locomotive> lyingAcross = new LinkedHashSet<>();

        // EACH TRAIN'S OWN RECORD, one at a time - so a place two tails claim answers with both.
        for (Map.Entry<Locomotive, Map<Edge, Locomotive>> each : this.coveredAtStart.entrySet())
        {
            Locomotive train = each.getKey();

            // THE MOVER'S OWN TAIL IS NOT THE ANSWER, only not an obstacle (OB-285); the others on the same metal are
            // asked, as `Layout.isPathClear` does.
            if (train.equals(mover)) continue;

            if (liesAcross(edge, train, each.getValue(), this.placesCoveredAtStart.get(train))) lyingAcross.add(train);
        }

        for (Locomotive train : lyingAcross)
        {
            if (stillWhereItStarted(train, state)) return false;
        }

        return true;
    }

    /**
     * Whether this train's tail lies over metal this edge runs on (OB-184), for a tail at the start or one a planned
     * move left (OB-228).
     */
    private static boolean liesAcross(Edge edge, Locomotive train, Map<Edge, Locomotive> covered,
        Map<String, Locomotive> places)
    {
        if (places == null) places = Collections.emptyMap();

        if (covered.containsKey(edge)) return true;

        // And the track it shares metal with (OB-184): a train across a SWITCH fouls every road through it; read as
        // `Layout.isPathClear` does, through `getLockEdges` restricted to SYMMETRIC partners.
        for (Edge sharing : edge.getLockEdges())
        {
            if (!covered.containsKey(sharing)) continue;

            if (!sharing.getLockEdges().contains(edge)) continue;

            // Only over the part of the edge the train lies on (OB-207), as `StandingTrains.tailLiesOn` with the same fallback:
            // both sides must be described in places or nothing narrows.
            if (!edge.getPlaceIds().isEmpty() && !sharing.getPlaceIds().isEmpty()
                && !StandingTrains.tailLiesOn(edge, train, places))
            {
                continue;
            }

            return true;
        }

        // AND EVERY OTHER COPY OF THE SAME METAL, as `Layout.isPathClear` asks it: the rail into a turning copy
        // runs over the places of the rail into its plain twin, and is no lock partner of it.
        return StandingTrains.tailLiesOn(edge, train, places);
    }

    /**
     * Whether a train is still on its starting station, so its tail is where it was (OB-184); one covering track with
     * no starting station counts as moved.
     */
    private boolean stillWhereItStarted(Locomotive train, Map<Point, Locomotive> state)
    {
        for (Map.Entry<Point, Locomotive> was : this.start.entrySet())
        {
            if (!train.equals(was.getValue())) continue;

            return train.equals(state.get(was.getKey()));
        }

        return false;
    }

    /**
     * Whether a locomotive may enter a point at all - the traversal half of what isPathClear enforces,
     * evaluated against the shadow state instead of live feedback.
     *
     * The origin is never tested, which is what keeps the moving locomotive's own sensor from blocking
     * its own departure.
     */
    private boolean canEnter(Point p, Locomotive loc, Set<String> blocked,
        Map<Point, Locomotive> state)
    {
        if (!p.isActive()) return false;

        // The runtime's rule: Edge.isOccupied is true when the BLOCK the edge leads into holds someone else.  This
        // planner models occupancy per Point; the shared-sensor rule below catches the same pairs.
        Locomotive occupant = state.get(p);

        if (occupant != null && !occupant.equals(loc)) return false;

        if (p.getS88() != null && blocked.contains(p.getS88())) return false;

        // Two ACTIVE points reporting one sensor are one detection section and cannot both hold a train.
        if (p.getS88() != null && this.pointsBySensor.containsKey(p.getS88()))
        {
            for (Point sibling : this.pointsBySensor.get(p.getS88()))
            {
                // Not gated on the sibling being active: a train on a deactivated siding holds the sensor as hard.
                if (sibling.equals(p)) continue;

                Locomotive there = state.get(sibling);

                // The MOVER is not exempt: isPathClear checks the end of every edge against live feedback (latching).
                if (there != null) return false;
            }
        }

        // Passing, not stopping (`canRest`): the rule isPathClear asks.
        return !this.layout.journeys().barsPassing(p, loc);
    }

    /**
     * Sensors reading occupied that no locomotive on the graph accounts for.
     *
     * A sensor a KNOWN train stands on is not blocked here, nor one its TAIL lies on (Adam: "Yes, tails hold sensors.",
     * OB-073): once the plan has moved the train the section is free, so this reads the STATE.
     */
    private Set<String> blockedSensors(Map<Point, Locomotive> state)
    {
        Set<String> out = new HashSet<>();

        // PER CAUSE AND PER END, not per sensor (OB-073): a sensor is freed only when every tail accounting for it has
        // gone, and a tail accounts for an edge's end only where the places say it reached it.
        Map<String, Boolean> everyTailHasGone = new LinkedHashMap<>();

        for (Map.Entry<Locomotive, Map<Edge, Locomotive>> each : this.coveredAtStart.entrySet())
        for (Map.Entry<Edge, Locomotive> covered : each.getValue().entrySet())
        {
            Locomotive tail = each.getKey();

            // THIS TRAIN'S OWN PLACES, so a second tail on the same square is not read as this one's.
            Map<String, Locomotive> tailPlaces = this.placesCoveredAtStart.get(tail);

            boolean moved = false;

            for (Map.Entry<Point, Locomotive> was : this.start.entrySet())
            {
                if (!tail.equals(was.getValue())) continue;

                moved = !tail.equals(state.get(was.getKey()));

                break;
            }

            List<String> places = covered.getKey().getPlaceIds();

            for (int which = 0; which < 2; which++)
            {
                Point end = which == 0 ? covered.getKey().getStart() : covered.getKey().getEnd();

                if (end == null || end.getS88() == null) continue;

                // Only the end the tail reached: `StandingTrains.tailLiesOn` answers for the whole edge, which would free the
                // far point of a long edge too.  With no places, the edge is claimed whole.
                if (!places.isEmpty())
                {
                    String nearest = places.get(which == 0 ? 0 : places.size() - 1);

                    if (tailPlaces == null || !tail.equals(tailPlaces.get(nearest))) continue;
                }

                Boolean soFar = everyTailHasGone.get(end.getS88());

                everyTailHasGone.put(end.getS88(), (soFar == null || soFar) && moved);
            }
        }

        for (String sensor : this.sensorsSet)
        {
            boolean explained = Boolean.TRUE.equals(everyTailHasGone.get(sensor));

            for (Point p : this.pointsBySensor.get(sensor))
            {
                if (this.start.containsKey(p)) explained = true;
            }

            if (!explained) out.add(sensor);
        }

        return out;
    }

    /**
     * Whether this station could ever be a home for this locomotive: the planner's own question, so the answer matches
     * Return Home's.
     */
    public static boolean canBeHome(Locomotive loc, Point at)
    {
        return whyNotAHome(loc, at) == null;
    }

    /**
     * Why this square cannot be a home, or null when it can; split from {@link #canBeHome} so the refusal says why
     * (OB-050).
     *
     * @return a message key, or null when the assignment is fine
     */
    public static String whyNotAHome(Locomotive loc, Point at)
    {
        // A split square is an ordinary home: the home is the SQUARE (`Point.isSamePlaceAs`, MT-165), asked of every
        // copy.
        return canRestOnSquare(loc, at) ? null : "autolayout.errorHomeCannotRestHere";
    }

    /**
     * The home assignment that excluding these locomotives from this station would contradict.
     *
     * canBeHome from the other side: excluding a locomotive from its home station reaches the same dead state
     * (IMPOSSIBLE), so the guard stands on both doors.
     *
     * @param p the station whose exclusion list is being changed
     * @param toExclude the locomotives that would be excluded from it
     * @return the name of the home locomotive this would strand, or null if none
     */
    public static String homeBrokenByExcluding(Point p, Collection<Locomotive> toExclude)
    {
        if (p == null || p.getHomeLoc() == null || toExclude == null) return null;

        for (Locomotive l : toExclude)
        {
            // Identity, but the answer is a NAME because the warning shows it to the user.
            if (l != null && l.equals(p.getHomeLoc())) return p.getHomeLoc().getName();
        }

        return null;
    }

    /**
     * Whether this train could move from where it stands with every other train taken off (OB-325): none here means
     * none in any arrangement, so `plan` may name it as a proof.  Looser than the search on purpose; `plan` asks twice
     * (reading the sensors, then not).
     */
    private boolean hasAFirstMove(Locomotive l, Point from, boolean readTheSensors)
    {
        // Nothing to ask the track with: not a proof either way
        if (this.layout == null || from == null) return true;

        Map<Point, Locomotive> alone = new HashMap<>();

        for (Map.Entry<Point, Locomotive> at : this.start.entrySet())
        {
            if (l.equals(at.getValue())) alone.put(at.getKey(), l);
        }

        Set<String> blocked = readTheSensors ? blockedSensors(alone) : new HashSet<String>();

        // AS THE SEARCH BEGINS: nothing moved yet, so no train carries a route that brought it here
        Map<Locomotive, List<Edge>> was = this.movedAlong;

        this.movedAlong = new HashMap<>();

        try
        {
            for (Point to : this.stations)
            {
                if (to.equals(from) || alone.containsKey(to)) continue;

                if (firstClearRoute(alone, blocked, l, from, to) != null) return true;
            }

            return false;
        }
        finally
        {
            this.movedAlong = was;
        }
    }

    /**
     * Why one locomotive cannot get home, a sentence per rule broken (FR-078), each naming squares; a home rule is
     * reported only when no copy a train can STOP at would take it.
     */
    private List<String> whyNotHome(Locomotive loc, Point from, Point home)
    {
        List<String> out = new ArrayList<>();

        if (!from.isActive()) out.add(I18n.f("autolayout.whyHomeStartOutOfService", Layout.placeNameOf(from)));

        // A placement turns the train round, so "place it on a station first" would loop the operator.
        if (this.layout.journeys().isABarredCopyOfAStation(from))
        {
            // Without "open that side" where every train turns: that is the terminus error.
            out.add(this.layout.journeys().turnsEveryTrainAt(from)
                ? I18n.f("autolayout.whyHomeStartFacingBarredMustTurn", Layout.placeNameOf(from))
                : I18n.f("autolayout.whyHomeStartFacingBarred", Layout.placeNameOf(from),
                    I18n.t("autosetup.ui.menuArrivalsGroup")));
        }
        else if (!from.isDestination())
        {
            out.add(I18n.f("autolayout.whyHomeStartNotAStation", Layout.placeNameOf(from)));
        }

        // The copies it may come home on, as `canGetHome` asks them - so the sentence describes the rule that refused.
        List<Point> copies = homeCopiesOf(home);

        boolean anyActive = false, anyAdmits = false, anyLongEnough = false, anyStation = false;

        // Only copies a train can stop at: `validateTrainLength` says yes for a non-destination copy.
        for (Point copy : copies)
        {
            if (!copy.isDestination()) continue;

            anyStation = true;
            anyActive |= copy.isActive();
            anyAdmits |= !copy.excludes(loc);
            anyLongEnough |= copy.validateTrainLength(loc);
        }

        if (!anyStation)
        {
            // Nothing else about the home is worth a sentence: the other rules are about a place a train could stop.
            out.add(I18n.f("autolayout.whyHomeNotAStation", Layout.placeNameOf(home)));
        }
        else
        {
            if (!anyActive) out.add(I18n.f("autolayout.whyHomeOutOfService", Layout.placeNameOf(home)));

            if (!anyAdmits) out.add(I18n.f("autolayout.whyHomeExcludesIt", Layout.placeNameOf(home)));

            if (!anyLongEnough)
            {
                out.add(I18n.f("autolayout.whyHomeTooShort", Layout.placeNameOf(home),
                    String.valueOf(loc.getTrainLength()), String.valueOf(home.getMaxTrainLength())));
            }
        }

        // THE ROUTE, asked only when the home would take the train: otherwise a second sentence about the first
        // problem.
        if (out.isEmpty())
        {
            boolean reachable = false;

            for (Point copy : copies)
            {
                if (canRest(loc, copy) && connected(from, copy)) reachable = true;
            }

            if (!reachable)
            {
                out.add(I18n.f("autolayout.whyHomeNoRoute", Layout.placeNameOf(from), Layout.placeNameOf(home)));
            }
        }

        // Never an empty answer for a train the plan refused: that would read as "nothing is wrong".
        if (out.isEmpty()) out.add(I18n.f("autolayout.whyHomeNoRoute", Layout.placeNameOf(from), Layout.placeNameOf(home)));

        return out;
    }

    /**
     * What can be seen in the way when the search found no arrangement (FR-078): NO_PLAN_FOUND proves nothing, so only
     * which homes another train stands on.
     */
    private Map<Locomotive, List<String>> whatCanBeSeen()
    {
        Map<Locomotive, List<String>> out = new LinkedHashMap<>();

        for (Locomotive l : this.start.values())
        {
            Point home = this.homes.get(l);

            if (home == null || out.containsKey(l) || atHome(home, locationOf(this.start, l))) continue;

            for (Point copy : copiesOf(home))
            {
                Locomotive there = this.start.get(copy);

                if (there != null && !there.equals(l))
                {
                    reason(out, l, I18n.f("autolayout.whyHomeOccupied", Layout.placeNameOf(home),
                        there.getName()));

                    break;
                }
            }

            if (!out.containsKey(l))
            {
                reason(out, l, I18n.f("autolayout.whyHomeNoArrangement", Layout.placeNameOf(home)));
            }
        }

        return out;
    }

    /** The copies of a square: itself when it has no block, else every point sharing its block. */
    private static List<Point> copiesOf(Point square)
    {
        List<Point> out = new ArrayList<>();

        if (square.getBlock() != null && square.getLayout() != null)
        {
            for (Point copy : square.getLayout().getPoints())
            {
                if (square.getBlock().equals(copy.getBlock())) out.add(copy);
            }
        }

        if (out.isEmpty()) out.add(square);

        return out;
    }

    /** The copies of a home square a train may come home on: all, or those facing the home's way (OB-282). */
    private static List<Point> homeCopiesOf(Point home)
    {
        List<Point> all = copiesOf(home);

        if (!home.isHomeFacingFixed()) return all;

        List<Point> facing = new ArrayList<>();

        for (Point copy : all)
        {
            if (Objects.equals(copy.getCopyFacing(), home.getCopyFacing())) facing.add(copy);
        }

        return facing.isEmpty() ? all : facing;
    }

    private static void reason(Map<Locomotive, List<String>> into, Locomotive loc, String sentence)
    {
        List<String> list = into.get(loc);

        if (list == null)
        {
            list = new ArrayList<>();
            into.put(loc, list);
        }

        if (!list.contains(sentence)) list.add(sentence);
    }

    /** Whether this locomotive could get home over any copy of the home square, blind to occupancy. */
    private boolean canGetHome(Locomotive loc, Point from, Point home)
    {
        return homeCopiesOf(home).stream().anyMatch(copy -> canRest(loc, copy) && connected(from, copy));
    }

    /** Whether a locomotive could stand on any copy of this square: a HOME is a square, not one Point. */
    private static boolean canRestOnSquare(Locomotive loc, Point at)
    {
        return at != null && copiesOf(at).stream().anyMatch(copy -> canRest(loc, copy));
    }

    /**
     * The planner's answer to "who stands on the same piece of track as this square", reading the PLAN: the square, its
     * copies by BLOCK as the runtime does (OB-073), and the points reporting the same SENSOR, which the runtime does
     * NOT (fails safe).
     */
    private Point.Occupancy plannedOccupancy(final Map<Point, Locomotive> state)
    {
        return (track, exempt) ->
        {
            if (heldBySomebodyElse(track, exempt, state)) return true;

            for (Point sibling : sameTrackAs(track))
            {
                if (heldBySomebodyElse(sibling, exempt, state)) return true;
            }

            return false;
        };
    }

    /** Whether a point holds a locomotive that is not the one being planned. */
    private static boolean heldBySomebodyElse(Point p, Locomotive loc, Map<Point, Locomotive> state)
    {
        Locomotive there = state.get(p);

        return there != null && !there.equals(loc);
    }

    /** The other points the planner treats as one piece of track with this one: block copies and sensor siblings. */
    private List<Point> sameTrackAs(Point track)
    {
        List<Point> out = new ArrayList<>(copiesOf(track));

        out.remove(track);

        if (track.getS88() != null)
        {
            for (Point sibling : this.pointsBySensor.getOrDefault(track.getS88(),
                Collections.<Point>emptyList()))
            {
                // A copy that is both a block sibling and a sensor sibling is asked once.
                if (!sibling.equals(track) && !out.contains(sibling)) out.add(sibling);
            }
        }

        return out;
    }

    /**
     * Whether a locomotive may come to rest on a station: its length and the station's exclusions; not reversibility (a
     * route question).
     */
    private static boolean canRest(Locomotive loc, Point at)
    {
        // Not the terminus rule: it refused most places a train is parked.  Whether it can GET there is a route
        // question (Layout.isPathClear).

        return at.isDestination()
            && at.isActive()
            && !at.excludes(loc)
            && at.validateTrainLength(loc);
    }

    // There is no two-argument `connected`: which value the second argument takes is the caller's to make.

    /**
     * Whether a route exists from one square to another, ignoring who is standing where.
     *
     * No reversal parameter: Return Home is manual operation (Adam: "Return home is manual, take the rule out and say
     * why").  `firstClearRoute` still tracks `turned`: collapsing ITS key changes which route comes first.
     */
    private boolean connected(Point from, Point to)
    {
        if (from == null || to == null) return false;
        if (from.equals(to)) return true;

        Set<String> seen = new HashSet<>();
        Deque<Point> queue = new ArrayDeque<>();

        // No reversal state.  `plan()` calls a locomotive UNREACHABLE from this, so a proof may be looser than the
        // search it guards, never tighter.
        seen.add(from.getUniqueId());
        queue.add(from);

        while (!queue.isEmpty())
        {
            Point at = queue.poll();

            for (Edge e : this.layout.getNeighbors(at))
            {
                Point next = e.getEnd();

                // Arriving is checked before the visited set: the destination may be a terminus, which this search will
                // not travel THROUGH.
                if (next.equals(to)) return true;

                if (seen.contains(next.getUniqueId())) continue;

                seen.add(next.getUniqueId());

                // A terminus is traveled through here by stopping at it: `plan()` ends a move at any station and starts
                // the next from there.  Only a terminus a move could END at (a destination in service) counts.
                //
                // Still tighter than the search: a graph whose only route home passes through an out-of-service or
                // non-destination terminus is proved IMPOSSIBLE though a two-move plan exists; the safe direction.
                if (!next.isTerminus() || (next.isDestination() && next.isActive())) queue.add(next);
            }
        }

        return false;
    }

    // State helpers

    /**
     * Whether two points are one detection section: both active, and reporting the same sensor.  It asks the SENSOR,
     * not the block, and keeping it is Adam's decision (MT-187).
     *
     * @return true when the planner treats a train at one as a train at the other
     */
    private boolean sharesSection(Point a, Point b)
    {
        return a != null && b != null && !a.equals(b)
            && a.isActive() && b.isActive()
            && a.getS88() != null && a.getS88().equals(b.getS88());
    }

    /**
     * Whether a locomotive standing here is at its home (MT-165): any copy of a split square is the same platform, by
     * `Point.isSamePlaceAs`, shared with `Layout.claimHome`.
     */
    public static boolean atHome(Point home, Point where)
    {
        if (home == null || !home.isSamePlaceAs(where)) return false;

        // A home set facing a way (OB-282) is met only by a copy facing that way; not the same arrival side, which
        // includes the turning twin.
        return !home.isHomeFacingFixed() || Objects.equals(home.getCopyFacing(), where.getCopyFacing());
    }

    /** Whether the run turns a train round when a leg ends here (`ALWAYS_REVERSE`: a terminus or reversing point). */
    private static boolean turnsATrainArrivingAt(Point where)
    {
        return where != null && (where.isTerminus() || where.isReversing());
    }

    /**
     * Whether the only way between two squares doubles back through a copy of either; `Layout.bfs` will not walk such a
     * route, so the menu offers no such destination while the planner may (Adam chose "menu and autonomy only").
     */
    private boolean onlyALapReachesIt(Point from, Point to)
    {
        if (this.layout == null) return false;

        try
        {
            if (this.layout.routes().bfsGoingHome(from, to, null) != null) return false;

            return this.layout.routes().anyTrackRouteBetween(from, to);
        }
        catch (Exception unsearchable)
        {
            return false;
        }
    }

    /**
     * Whether a route turned the train on its way, short of where it ends (the end is `turnsATrainArrivingAt`, MT-245).
     */
    private static boolean turnedOnTheWay(List<Edge> route)
    {
        if (route == null) return false;

        for (int at = 0; at + 1 < route.size(); at++)
        {
            if (route.get(at).getEnd().isReversing()) return true;
        }

        return false;
    }

    private static Point locationOf(Map<Point, Locomotive> state, Locomotive l)
    {
        for (Map.Entry<Point, Locomotive> e : state.entrySet())
        {
            if (e.getValue().equals(l)) return e.getKey();
        }

        return null;
    }

    private static void apply(Map<Point, Locomotive> state, Locomotive l, Point to)
    {
        Point at = locationOf(state, l);

        if (at != null) state.remove(at);

        state.put(to, l);
    }

    /** A lower bound on the moves still needed, the A*'s estimate (OB-230); never more than the true number. */
    private int movesStillNeeded(Map<Point, Locomotive> state)
    {
        int needed = misplaced(state);

        // Who stands on the home of each homed train that is still away from it.
        Map<Locomotive, Locomotive> onMyHome = new HashMap<>();
        Set<Locomotive> homelessInTheWay = new HashSet<>();

        for (Map.Entry<Locomotive, Point> homed : this.homes.entrySet())
        {
            Point at = locationOf(state, homed.getKey());

            if (at == null || atHome(homed.getValue(), at)) continue;

            for (Map.Entry<Point, Locomotive> standing : state.entrySet())
            {
                if (standing.getValue().equals(homed.getKey()) || !atHome(homed.getValue(), standing.getKey())) continue;

                if (this.homes.get(standing.getValue()) == null) homelessInTheWay.add(standing.getValue());
                else onMyHome.put(homed.getKey(), standing.getValue());
            }
        }

        needed += homelessInTheWay.size();

        // The rings: follow each train to whoever stands on its home, until the chain ends or closes.
        Set<Locomotive> seen = new HashSet<>();

        for (Locomotive start : onMyHome.keySet())
        {
            if (seen.contains(start)) continue;

            List<Locomotive> chain = new ArrayList<>();
            Locomotive at = start;

            while (at != null && !seen.contains(at) && !chain.contains(at))
            {
                chain.add(at);
                at = onMyHome.get(at);
            }

            if (at != null && chain.contains(at)) needed++;

            seen.addAll(chain);
        }

        return needed;
    }

    /** Homed locomotives that are not on their home.  Free agents are never counted - they may end
     *  anywhere, which is what makes them useful for breaking a deadlock. */
    private int misplaced(Map<Point, Locomotive> state)
    {
        int count = 0;

        for (Map.Entry<Point, Locomotive> e : state.entrySet())
        {
            Point home = this.homes.get(e.getValue());

            if (home != null && !atHome(home, e.getKey())) count++;
        }

        return count;
    }

    /**
     * An arrangement's key: where the trains stand and the track the moved trains lie across.  Two orders reaching the
     * same squares are one arrangement only with the same tails, else NO_PLAN_FOUND may hide a plan; keyed by covered
     * edges (`Layout.edgesATailWouldCover`), not the route.
     */
    private String tailKey(Map<Point, Locomotive> state, Map<Locomotive, List<Edge>> routes)
    {
        if (routes.isEmpty() || this.layout == null) return key(state);

        List<String> tails = new ArrayList<>();

        // Also what the plan did to each moved train: `turnedByThePlan` reads from `movedAlong` whether it is in it and
        // whether its route passed a reversing point, and `key(state)` carries neither.  A finer key can cost
        // SEARCH_LIMIT but cannot lose a plan.
        List<String> turned = new ArrayList<>();

        for (Map.Entry<Locomotive, List<Edge>> moved : routes.entrySet())
        {
            Locomotive train = moved.getKey();
            List<Edge> road = moved.getValue();

            if (road == null || road.isEmpty()) continue;

            turned.add(train.getName() + (turnedOnTheWay(road) ? "/turned" : "/straight"));

            Map<Edge, Locomotive> covered = tailOfAMove(train, road, state);

            if (covered == null || covered.isEmpty()) continue;

            List<String> legs = new ArrayList<>();

            for (Edge leg : covered.keySet()) legs.add(leg.getStart().getName() + ">" + leg.getEnd().getName());

            Collections.sort(legs);

            tails.add(train.getName() + ":" + String.join(",", legs));
        }

        StringBuilder out = new StringBuilder(key(state));

        if (!tails.isEmpty())
        {
            Collections.sort(tails);

            out.append('#').append(String.join("|", tails));
        }

        if (!turned.isEmpty())
        {
            Collections.sort(turned);

            out.append('/').append(String.join(",", turned));
        }

        return out.toString();
    }

    /** Identifies a configuration for the search's visited set. */
    private static String key(Map<Point, Locomotive> state)
    {
        List<String> parts = new ArrayList<>();

        for (Map.Entry<Point, Locomotive> e : state.entrySet())
        {
            parts.add(e.getKey().getName() + "=" + e.getValue().getName());
        }

        Collections.sort(parts);

        return String.join("|", parts);
    }

    private static List<Move> empty()
    {
        return new ArrayList<>();
    }

    private static List<Locomotive> noLocs()
    {
        return new ArrayList<>();
    }

    /**
     * Reports one disagreement between the staging planner and the runtime's own path check.
     * @param runtimeAllowsIt - true when the runtime would allow the move and the planner would not
     */
    private void logStagingAudit(String loc, String destination, boolean runtimeAllowsIt)
    {
        this.layout.control.logf(
            runtimeAllowsIt ? "autolayout.warnStagingPlannerTooStrict" : "autolayout.warnStagingPlannerTooLoose",
            loc, destination
        );
    }
}
