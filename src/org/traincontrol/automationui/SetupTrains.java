package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;

/** A session's trains: where each stands, which way it faces and is turned, and its home. */
public final class SetupTrains
{
    private final AutonomySession owner;

    SetupTrains(AutonomySession owner)
    {
        this.owner = owner;
    }

    /**
     * Each copy of a square a train may be put down on (one trains may arrive at), with its facing (OB-270), in the
     * build's order.  The placement doors use `departableFacingsFor`.  With no running layout every copy is returned.
     */
    public Map<String, Side> placeableFacingsFor(TileKey square, Layout running)
    {
        return facingsWhere(square, running, point -> point.isDestination());
    }

    /** Each copy of a square, with its facing, whose running Point passes the test; all of them with no layout. */
    private Map<String, Side> facingsWhere(TileKey square, Layout running,
        java.util.function.Predicate<Point> test)
    {
        Map<String, Side> all = square == null ? new LinkedHashMap<String, Side>() : owner.stations().facingsFor(square);

        if (running == null) return all;

        Map<String, Side> out = new LinkedHashMap<>();

        for (Map.Entry<String, Side> copy : all.entrySet())
        {
            Point point = running.getPoint(copy.getKey());

            if (point != null && test.test(point)) out.put(copy.getKey(), copy.getValue());
        }

        return out;
    }

    /**
     * Each copy of a square a train standing on it could leave, with its facing (OB-284): barred departures are
     * checked, not barred arrivals.  With no running layout every copy is returned.
     */
    public Map<String, Side> departableFacingsFor(TileKey square, Layout running)
    {
        return facingsWhere(square, running, point -> !running.getNeighbors(point).isEmpty());
    }

    /**
     * The copy a train facing this way stands on: one trains may arrive at and not turning it, where there is one
     * (MT-368); else any copy facing that way, since the copy IS the direction.  Null when no copy faces that way.
     */
    public Point copyFacing(TileKey square, Side facing,
        Layout running)
    {
        if (square == null || facing == null || running == null) return null;

        Point arriving = plainFirst(placeableFacingsFor(square, running), facing, running);

        if (arriving != null) return arriving;

        // None a train may arrive at faces that way: any that does, the plain one first.
        return plainFirst(owner.stations().facingsFor(square), facing, running);
    }

    /** The first of these copies facing that way that does not turn trains, else the first that does; null if none. */
    private static Point plainFirst(Map<String, Side> copies, Side facing,
        Layout running)
    {
        Point turning = null;

        for (Map.Entry<String, Side> copy : copies.entrySet())
        {
            if (copy.getValue() != facing) continue;

            Point candidate = running.getPoint(copy.getKey());

            if (candidate == null) continue;

            if (!candidate.isTerminus() && !candidate.isReversing()) return candidate;

            if (turning == null) turning = candidate;
        }

        return turning;
    }

    /** The copy a train stands on when nothing says its facing: the build's `startableCopy` (OB-350); null if none. */
    public Point copyWithNoFacing(TileKey square, Layout running)
    {
        if (square == null || running == null || owner.getStationIndex() == null) return null;

        List<Point> all = owner.getStationIndex().pointsAt(running, square);

        for (Point copy : all)
        {
            if (copy.isDestination() && !copy.isTerminus() && !copy.isReversing()) return copy;
        }

        for (Point copy : all)
        {
            if (copy.isDestination()) return copy;
        }

        return all.isEmpty() ? null : all.get(0);
    }

    /** The copy of a square on the RAILWAY holding a train (the named one, or any for null), or null. */
    private Point copyHoldingATrain(TileKey square, String locomotive,
        Layout running)
    {
        if (square == null || running == null || owner.getStationIndex() == null) return null;

        for (String name : owner.getStationIndex().pointNamesAt(square))
        {
            Point copy = running.getPoint(name);

            if (copy == null || copy.getCurrentLocomotive() == null) continue;

            if (locomotive == null || locomotive.equals(copy.getCurrentLocomotive().getName())) return copy;
        }

        return null;
    }

    /**
     * Which way a train on a square faces on the RAILWAY (the named one, or any for null): the copy it is on IS its
     * direction, and on its way the copy it will stand on (OB-314).  Null when no copy holds it.
     */
    private Side facingOfTheTrainOn(TileKey square, String locomotive, Layout running)
    {
        Point copy = copyHoldingATrain(square, locomotive, running);

        if (copy == null) return null;

        // On its way, the copy it will stand on, or a train sent to turn reads backwards all journey.
        Point standing = running.standingTrains().copyItWillStandOn(copy.getCurrentLocomotive());

        if (standing != null && standing != copy && standing.isSamePlaceAs(copy))
        {
            Side will = owner.stations().facingsFor(square).get(standing.getName());

            if (will != null) return will;
        }

        return owner.stations().facingsFor(square).get(copy.getName());
    }

    /**
     * Stands a locomotive on the copy facing a given way.  Not `moveLocomotive`, which refuses while running, needs a
     * destination and adds to the run list.  Quiet about whatever it cannot do.
     */
    void moveOntoFacingCopy(Layout running, String locomotive,
        TileKey tile, Side facing)
    {
        if (running == null || locomotive == null || facing == null) return;

        Locomotive train = null;

        // Never a copy facing another way, even where only a barred copy faces this one (`copyFacing`)
        Point onto = copyFacing(tile, facing, running);

        Point from = null;

        List<Point> here = new ArrayList<>();

        for (Map.Entry<String, Side> copy : owner.stations().facingsFor(tile).entrySet())
        {
            Point point = running.getPoint(copy.getKey());

            if (point == null) continue;

            here.add(point);

            if (point.getCurrentLocomotive() != null
                && locomotive.equals(point.getCurrentLocomotive().getName()))
            {
                train = point.getCurrentLocomotive();

                from = point;
            }
        }

        if (onto == null || train == null) return;

        // Not a train under way: its locked path reads as standing on every square, and a move would sweep it off.
        if (running.runs().isAlreadyUnderway(train)) return;

        if (onto.getCurrentLocomotive() == train) return;

        // Already on an arrivable copy facing that way: left, or a train turned on a turning copy would lose its
        // timetable place (as `Journeys.copyAfterTheTurn`)
        if (from != null && facing == owner.stations().facingsFor(tile).get(from.getName()) && from.isDestination()) return;

        // And the tail comes with it, which `setLocomotive` clears (behaviour/facing.md 4: turning around at the
        // platform does not move the tail); read from the copy it was on.
        final String tail = from == null ? null : from.getArrivedFrom();

        // And the route it drove, which it follows back past a junction (MT-335)
        final List<Edge> along = from == null ? null : from.getArrivedAlong();

        // Cleared first, so the train is never on two copies at once.
        for (Point point : here)
        {
            if (point.getCurrentLocomotive() == train) point.setLocomotive(null);
        }

        onto.setLocomotive(train);

        if (tail != null) onto.setArrivedFrom(tail);

        if (along != null) onto.setArrivedAlong(along);

        // And the railway's watchers told (MT-759): the diagram redraws a standing train only then.
        running.refreshUI();
    }

    /**
     * Faces a train the way it came in, because the railway turned it round there: absolute, unlike `flipFacing`, whose
     * relative answer is untrustworthy when `reconcileFacingWhenIdle` runs (OB-190), so applying it twice is harmless.
     * Writes the setup and the running layout (null: setup only).  Null where it cannot answer; the caller retries.
     */
    public TileKey faceTheWayItCameIn(String locomotive, Point turnedAt,
        Layout running)
    {
        if (locomotive == null || turnedAt == null || owner.getStationIndex() == null) return null;

        // Still standing where it turned: any newer placement, paste or rebuild is somebody's newer answer.
        if (turnedAt.getCurrentLocomotive() == null
            || !locomotive.equals(turnedAt.getCurrentLocomotive().getName()))
        {
            return null;
        }

        // And not under way again, or the move would sweep it off its locked path.
        if (running != null && running.runs().isAlreadyUnderway(turnedAt.getCurrentLocomotive())) return null;

        String came = turnedAt.getArrivedFrom();

        if (came == null) return null;

        Side arrived = null;

        for (Side side : Side.values())
        {
            if (side.name().equals(came)) arrived = side;
        }

        if (arrived == null) return null;

        TileKey tile = owner.getStationIndex().squareOf(turnedAt.getName());

        if (tile == null) return null;

        // A side no copy can face (OB-177): the build cannot hold it.
        if (!facingChoices(tile).contains(arrived)) return null;

        recordTheTurn(tile, arrived);
        moveOntoFacingCopy(running, locomotive, tile, arrived);

        return tile;
    }
    /**
     * Turns a placed locomotive round on the graph and on the running layout, whose copy decides where the train can
     * go, because the railway turned it.  Emits no locomotive command; counts nothing (`turned`).  Flipping is "the
     * other choice" of `facingChoices`; null where the answer is not obvious.
     */
    public TileKey flipFacing(String locomotive, Layout running)
    {
        if (locomotive == null) return null;

        // The railway first: a reversal during a run is applied at its end, when the setup still names the start.  The
        // setup is still walked in full, so a train recorded on two squares is flipped on the decidable one.
        List<TileKey> candidates = new ArrayList<>();

        if (running != null && owner.getStationIndex() != null)
        {
            for (Point point : pointsHolding(locomotive, running))
            {
                TileKey where = owner.getStationIndex().squareOf(point.getName());

                if (where != null && !candidates.contains(where)) candidates.add(where);
            }
        }

        // The setup only when the railway does not know, or the platform the train left would be flipped.
        if (candidates.isEmpty())
        {
            for (Map.Entry<TileKey, String> placed : owner.placedLocomotives().entrySet())
            {
                if (!locomotive.equals(placed.getValue())) continue;

                if (!candidates.contains(placed.getKey())) candidates.add(placed.getKey());
            }
        }

        for (final TileKey tile : candidates)
        {
            // Its facing on the railway (the copy IS its facing); the setup's answers only where the railway does not.
            Side recorded = facingOfTheTrainOn(tile, locomotive, running);

            if (recorded == null) recorded = getFacing(tile);

            // Carry on: a train recorded on two squares still gets the decidable one.
            final Side now = theOtherFacing(tile, recorded);

            if (now == null) continue;

            recordTheTurn(tile, now);
            moveOntoFacingCopy(running, locomotive, tile, now);

            return tile;
        }

        return null;
    }

    /** The square a train stands on, the railway's answer before the setup's (FR-366); under way, the last it reached. */
    public TileKey squareOfTrain(String locomotive)
    {
        Layout running = running();
        List<Point> holding = running == null ? Collections.<Point>emptyList() : pointsHolding(locomotive, running);

        if (!holding.isEmpty())
        {
            return owner.getStationIndex().squareOf(
                running.standingTrains().whereTheTrainIs(holding.get(0).getCurrentLocomotive()));
        }

        for (Map.Entry<TileKey, String> placed : owner.placedLocomotives().entrySet())
        {
            if (locomotive.equals(placed.getValue()) && locomotive.equals(trainStanding(placed.getKey()))) return placed.getKey();
        }

        return null;
    }

    /** Writes a turn the railway made, which is no edit for the editor to announce (FR-345). */
    private void recordTheTurn(TileKey tile, Side facing)
    {
        final int before = owner.changes.get();
        setFacing(tile, facing);
        owner.changes.set(before);
    }

    /**
     * The other way a train on this square can face, from `was`; null where the square has not two, or cannot hold
     * `was` (OB-177).
     */
    public Side theOtherFacing(TileKey square, Side was)
    {
        return square == null ? null : otherOf(facingChoices(square), was);
    }

    /** The other of exactly two choices from `was`; null where there are not two, or `was` is not one of them. */
    private static Side otherOf(List<Side> choices, Side was)
    {
        if (choices == null || choices.size() != 2 || !choices.contains(was)) return null;

        return choices.get(0) == was ? choices.get(1) : choices.get(0);
    }

    /**
     * Each placed train's square with its facing choices now, for `withTheseTrainsTurned` after the build may have been
     * edited.
     */
    public Map<TileKey, List<Side>> choicesWhereTrainsStand()
    {
        Map<TileKey, List<Side>> out = new HashMap<>();

        for (TileKey square : owner.placedLocomotives().keySet()) out.put(square, new ArrayList<>(facingChoices(square)));

        return out;
    }

    /** Each lifted train's heading where it left the setup, the other way it could face there, and its turns then. */
    private final Map<Object, Object[]> lifted = new HashMap<>();

    /**
     * Which way a train no square holds faces, from where it was lifted (turned if turned an odd number of times
     * since); null where unknown.
     */
    public Side headingOfALiftedTrain(String locomotive)
    {
        Object[] was = locomotive == null ? null : lifted.get(turnKey(locomotive));

        if (was == null) return null;

        boolean turnedSince = (turnsMade.getOrDefault(turnKey(locomotive), 0) - (Integer) was[2]) % 2 != 0;

        return (Side) (turnedSince ? was[1] : was[0]);
    }

    /** Notes a train leaving a square (`was` to `now`, as stored under "loc") for `headingOfALiftedTrain`. */
    void noteALift(TileKey square, Object was, Object now)
    {
        String leaving = AutonomySession.nameOfPlacedLocomotive(was);

        if (leaving == null || leaving.equals(AutonomySession.nameOfPlacedLocomotive(now)) || owner.graph == null) return;

        // The railway's copy first, as it IS the train's facing
        Side heading = facingOfTheTrainOn(square, leaving, running());

        if (heading == null) heading = getFacing(square);

        lifted.put(turnKey(leaving), new Object[] {heading, theOtherFacing(square, heading),
            turnsMade.getOrDefault(turnKey(leaving), 0)});
    }

    /**
     * Turns made this session, by locomotive (identity) so a rename keeps its count; by name where no locomotive
     * answers.
     */
    private final Map<Object, Integer> turnsMade = new HashMap<>();

    private Object turnKey(String name)
    {
        Locomotive loc = owner.locomotives == null ? null : owner.locomotives.apply(name);

        return loc != null ? loc : name;
    }

    /** Each train's turns so far, for `turnedSince`: a discard keeps the turns made since the editor opened. */
    public Map<Object, Integer> turnsSoFar()
    {
        return new HashMap<>(turnsMade);
    }

    /**
     * The trains turned an odd number of times since `then` (a `turnsSoFar`), by their names now; a deleted one left
     * out.
     */
    public Set<String> turnedSince(Object then)
    {
        Set<String> out = new TreeSet<>();

        for (Map.Entry<Object, Integer> now : then instanceof Map ? turnsMade.entrySet()
            : Collections.<Map.Entry<Object, Integer>>emptySet())
        {
            Object was = ((Map<?, ?>) then).get(now.getKey());
            Object key = now.getKey();
            String name = key instanceof Locomotive ? ((Locomotive) key).getName() : (String) key;

            if (key instanceof Locomotive && owner.locomotives.apply(name) != key) continue;

            if ((now.getValue() - (was instanceof Integer ? (Integer) was : 0)) % 2 != 0) out.add(name);
        }

        return out;
    }

    /** Counts a turn of a train, written or not, and turns it in the crash note too, by the build as the edit began. */
    public void turned(String locomotive)
    {
        turnsMade.merge(turnKey(locomotive), 1, Integer::sum);

        owner.store.editNote().rewriteTheUnfinishedEditNote(note -> turnInSetup(note, locomotive, owner.edits().choicesAsTheEditBegan));
    }

    /** A setup snapshot with each of these trains turned where it places them, by `choices`; a copy if any. */
    public JSONObject withTheseTrainsTurned(JSONObject setup, Collection<String> trains,
        Map<TileKey, List<Side>> choices)
    {
        if (setup == null || trains.isEmpty()) return setup;

        JSONObject out = new JSONObject(setup.toString());

        for (String train : trains) turnInSetup(out, train, choices);

        return out;
    }

    /** Turns a train in a setup snapshot's active configuration, in place; true if it did. */
    private boolean turnInSetup(JSONObject setup, String locomotive, Map<TileKey, List<Side>> choices)
    {
        JSONObject copies = setup.optJSONObject("configurations");
        JSONObject copy = copies == null ? null : copies.optJSONObject(owner.store.getActiveConfiguration());
        JSONObject points = copy == null ? null : copy.optJSONObject("points");

        for (String key : points == null ? Collections.<String>emptySet() : points.keySet())
        {
            JSONObject point = points.optJSONObject(key);

            if (point == null || !locomotive.equals(AutonomySession.nameOfPlacedLocomotive(point.opt("loc")))) continue;

            Side was = AutonomySession.sideNamed(point.opt(AutonomyBuilder.FACING));
            Side other = otherOf(choices.get(AutonomyCompanionStore.parseTileKey(key)), was);

            if (other == null) return false;

            point.put(AutonomyBuilder.FACING, other.name());

            return true;
        }

        return false;
    }

    /** @return what `homeTiles()` answers, for a test that it matches `tilesWithAHome()` */
    public Set<TileKey> homesForFindings()
    {
        return homeTiles();
    }

    /** `homesElsewhere` under a name a test can call. */
    public List<TileKey> homesElsewhereForTest(TileKey tile, String locomotive)
    {
        return homesElsewhere(tile, locomotive);
    }
    /** Whether a stored point records a home locomotive (a blank is none). */
    private static boolean carriesAHome(JSONObject point)
    {
        return !point.optString("home", "").trim().isEmpty();
    }
    /** The squares an authored home lives at: `tilesWithAHome` as a set, so it cannot drift from `check()`. */
    Set<TileKey> homeTiles()
    {
        return new LinkedHashSet<>(tilesWithAHome());
    }

    /**
     * Trains the setup records on a square where the railway stands them on no Point, to their facing, drawn along the
     * track as `facingWhereNoCopySays` draws them.
     */
    public Map<TileKey, Side> trainsOnNoPoint()
    {
        Map<TileKey, Side> out = new LinkedHashMap<>();

        Set<String> onTheRailway = owner.railwayTrains().keySet();

        Map<TileKey, String> placed = owner.placedLocomotives();

        for (TileKey square : owner.guards().facingsThatCannotBeHeld().keySet())
        {
            String train = placed.get(square);

            if (train == null || onTheRailway.contains(train)) continue;

            Side drawn = facingWhereNoCopySays(square);

            out.put(square, drawn != null ? drawn : getFacing(square));
        }

        return out;
    }

    /** The squares of `trainsOnNoPoint` whose train this configuration pauses, by the setup's list. */
    public Set<TileKey> pausedTrainsOnNoPoint()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        Set<String> paused = owner.fold().getPausedLocomotives();

        if (paused.isEmpty()) return out;

        Map<TileKey, String> placed = owner.placedLocomotives();

        for (TileKey square : trainsOnNoPoint().keySet())
        {
            if (paused.contains(placed.get(square))) out.add(square);
        }

        return out;
    }

    /**
     * Records in the setup each railway train the setup now gives no copy facing its way: the rebuild cannot move it to
     * another copy, so the check reports it and the fold keeps it on its square.
     */
    void recordTrainsTheRailwayCannotHold()
    {
        Map<String, Object[]> railway = owner.railwayTrains();

        if (railway.isEmpty()) return;

        AutonomyBuilder after = trialNaming();

        for (Map.Entry<String, Object[]> train : railway.entrySet())
        {
            TileKey square = (TileKey) train.getValue()[0];
            Side facing = (Side) train.getValue()[1];

            if (facing == null || holds(after, square, facing)) continue;

            if (!train.getKey().equals(getLocomotiveNameAt(square))) placeLocomotive(square, train.getKey());

            setFacing(square, facing);

            if (train.getValue().length > 2 && train.getValue()[2] != null) owner.setArrivedFrom(square, (String) train.getValue()[2]);

            if (train.getValue().length > 3 && train.getValue()[3] != null)
            {
                owner.stations().setPointProperty(square, "arrivedAlong", new JSONArray((String) train.getValue()[3]));
            }
        }
    }

    /** Whether a naming has a copy a train facing that way can stand on, as `pointNamedNow` puts it back. */
    private static boolean holds(AutonomyBuilder naming, TileKey square, Side facing)
    {
        Map<String, Side> facings = naming.facingByName();

        int copies = 0;
        boolean recordsNone = false;

        for (Map.Entry<String, TileKey> copy : naming.tilesByName().entrySet())
        {
            if (!square.equals(copy.getValue())) continue;

            copies++;

            Side way = facings.get(copy.getKey());

            if (way == null) recordsNone = true;

            if (way == facing) return true;
        }

        return copies == 1 && recordsNone;
    }

    /** The trains standing, to square and facing (the railway's, else the setup's), or null. */
    Map<String, Object[]> standingTrains()
    {
        Map<String, Object[]> standing = owner.railwayTrains();

        JSONObject configuration = owner.activeConfiguration();

        JSONObject points = configuration == null ? null : configuration.optJSONObject("points");

        for (String id : points == null ? Collections.<String>emptySet() : points.keySet())
        {
            TileKey square = AutonomyCompanionStore.parseTileKey(id);

            String train = square == null ? null : getLocomotiveNameAt(square);

            if (train != null) standing.putIfAbsent(train, new Object[] {square, getFacing(square)});
        }

        return standing;
    }

    /** The naming of a trial reduction of the setup as it now stands, not installed. */
    private AutonomyBuilder trialNaming()
    {
        TileGraph trialGraph = new TileGraph(owner.pages, owner.store.getExcludedPages());

        owner.store.applyTo(trialGraph);

        trialGraph.validatePortals();

        GraphReducer trial = new GraphReducer(trialGraph, owner.store.asAuthored());

        trial.reduce();

        return owner.builder(trial, null);
    }

    /** The name of the locomotive this configuration puts on a square (see `nameOfPlacedLocomotive`), or null. */
    public String getLocomotiveNameAt(TileKey tile)
    {
        if (tile == null) return null;

        return AutonomySession.nameOfPlacedLocomotive(owner.stations().getPointProperty(tile, "loc"));
    }

    /** Whether this square can hold a name: only a Point of the reduced graph has one (MT-313). */
    public boolean canBeNamed(TileKey tile)
    {
        return tile != null && owner.getReducer() != null && owner.getReducer().getPoints().containsKey(tile);
    }

    /** Puts a locomotive on a point keeping what is known about it: parseAuto RESETS whatever a placement omits. */
    public void placeLocomotive(TileKey tile, String name)
    {
        if (name == null)
        {
            owner.stations().setPointProperty(tile, "loc", null);

            // The facing, arrival side and road described the train, not the square, and would pass to the next one.
            owner.stations().setPointProperty(tile, AutonomyBuilder.FACING, null);

            owner.stations().setPointProperty(tile, "arrivedFrom", null);

            owner.stations().setPointProperty(tile, "arrivedAlong", null);

            return;
        }

        Object existing = owner.stations().getPointProperty(tile, "loc");

        // The settings of the train standing here belong to it: a different train starts from none (FR-160).
        JSONObject loc = existing instanceof JSONObject && name.equals(AutonomySession.nameOfPlacedLocomotive(existing))
            ? new JSONObject(existing.toString()) : new JSONObject();

        loc.put("name", name);

        // And off every other square: a train at two Points invalidates the WHOLE running layout.
        forgetPlacementsElsewhere(tile, name, loc);

        owner.stations().setPointProperty(tile, "loc", loc);

        // A new occupant does not inherit the old one's tail; the doors that know the side write it after this.
        if (!name.equals(AutonomySession.nameOfPlacedLocomotive(existing)))
        {
            owner.stations().setPointProperty(tile, "arrivedFrom", null);
            owner.stations().setPointProperty(tile, "arrivedAlong", null);
        }
    }

    /** Takes every locomotive off the setup, re-deriving once, through the single-square door's writer. */
    public int clearEveryPlacement()
    {
        List<TileKey> placed = new ArrayList<>(owner.placedLocomotives().keySet());

        for (TileKey tile : placed)
        {
            owner.writePointProperty(tile, "loc", null);

            owner.writePointProperty(tile, AutonomyBuilder.FACING, null);

            owner.writePointProperty(tile, "arrivedFrom", null);
            owner.writePointProperty(tile, "arrivedAlong", null);
        }

        owner.deriveStationIndex();

        return placed.size();
    }

    /** Locomotives a program took off the setup since the last save, for that save's rebuild to leave off. */
    private final Set<String> placementsEdited = new LinkedHashSet<>();
    void notePlacementsEdited(Collection<String> names)
    {
        placementsEdited.addAll(names);
    }
    /** Those `notePlacementsEdited` named since the last call that no door has placed again since, then none. */
    Set<String> takePlacementsEdited()
    {
        Set<String> taken = placementsStillLifted();
        placementsEdited.clear();
        return taken;
    }
    Set<String> placementsStillLifted()
    {
        Set<String> lifted = new LinkedHashSet<>(placementsEdited);
        lifted.removeAll(owner.placedLocomotives().values());
        return lifted;
    }

    /** One thing a configuration held of a locomotive the database does not have, and let go of (OB-349). */
    public static final class LocomotiveLeftOut
    {
        /** What it held: the train on the square, its home there, or its name on the square's list. */
        public enum What { STANDING, HOME, EXCLUDED, ALLOWED }

        public final String locomotive;

        public final What what;

        public final TileKey square;

        public LocomotiveLeftOut(String locomotive, What what, TileKey square)
        {
            this.locomotive = locomotive;
            this.what = what;
            this.square = square;
        }

        @Override
        public String toString()
        {
            return locomotive + " " + what + " " + square;
        }
    }

    /**
     * Takes every locomotive the database lacks out of a configuration (OB-349): placements, homes, names on square
     * lists.  Returns what was let go of, by locomotive and then square.
     */
    public List<LocomotiveLeftOut> forgetLocomotivesNotIn(String configuration,
        Collection<String> known)
    {
        List<LocomotiveLeftOut> out = new ArrayList<>();

        // Nothing against an empty database, which would empty the setup and save it.
        if (known == null || known.isEmpty()) return out;

        JSONObject held = configuration == null ? null : owner.store.getConfiguration(configuration);

        JSONObject points = held == null ? null : held.optJSONObject("points");

        if (points == null) return out;

        boolean changed = false;

        for (String key : points.keySet())
        {
            JSONObject point = points.optJSONObject(key);

            TileKey square = AutonomyCompanionStore.parseTileKey(key);

            if (point == null || square == null) continue;

            String standing = AutonomySession.nameOfPlacedLocomotive(point.opt(AutonomyBuilder.LOCOMOTIVE));

            if (standing != null && !known.contains(standing))
            {
                point.remove(AutonomyBuilder.LOCOMOTIVE);
                point.remove(AutonomyBuilder.FACING);
                point.remove("arrivedFrom");
                point.remove("arrivedAlong");

                out.add(new LocomotiveLeftOut(standing, LocomotiveLeftOut.What.STANDING, square));
            }

            String home = point.optString("home", "").trim();

            if (!home.isEmpty() && !known.contains(home))
            {
                point.remove("home");
                point.remove(AutonomyBuilder.HOME_FACING);

                out.add(new LocomotiveLeftOut(home, LocomotiveLeftOut.What.HOME, square));
            }

            // The square's list and its cells per side, either mode (FR-121); emptied as the editor does, mode kept.
            for (JSONObject list : Point.listsIn(point))
            {
                JSONArray listed = list.optJSONArray("excludedLocs");

                if (listed != null)
                {
                    boolean allowOnly = Point.ALLOW_ONLY_LISTED.equals(list.optString(Point.EXCLUDED_LOCS_MODE, null));

                    JSONArray kept = new JSONArray();
                    for (int at = 0; at < listed.length(); at++)
                    {
                        Object name = listed.opt(at);
                        if (!(name instanceof String) || known.contains(name))
                        {
                            kept.put(name);
                        }
                        else if (!((String) name).trim().isEmpty())
                        {
                            out.add(new LocomotiveLeftOut((String) name,
                                allowOnly ? LocomotiveLeftOut.What.ALLOWED : LocomotiveLeftOut.What.EXCLUDED, square));
                        }
                    }

                    if (kept.length() != listed.length())
                    {
                        if (kept.length() == 0) list.remove("excludedLocs");
                        else list.put("excludedLocs", kept);

                        changed = true;
                    }
                }
            }
        }

        if (out.isEmpty() && !changed) return out;

        owner.noteEdited();

        if (configuration.equals(owner.store.getActiveConfiguration())) owner.deriveStationIndex();

        out.sort(Comparator.<LocomotiveLeftOut, String>comparing(left -> left.locomotive)
            .thenComparing(left -> left.what).thenComparing(left -> left.square.toString()));

        return out;
    }

    /** The same against the database of `model`, said in its log as one entry; nothing without a model. */
    public List<LocomotiveLeftOut> forgetLocomotivesNotInTheDatabase(String configuration,
        org.traincontrol.model.ViewListener model)
    {
        if (model == null) return Collections.emptyList();
        List<LocomotiveLeftOut> leftOut = forgetLocomotivesNotIn(configuration, new HashSet<>(model.getLocList()));
        logLocomotivesLeftOut(configuration, leftOut, model);
        return leftOut;
    }

    /** The locomotives a configuration was left without, as one log entry: a line each, saying what it lost where. */
    public void logLocomotivesLeftOut(String configuration, List<LocomotiveLeftOut> leftOut,
        org.traincontrol.model.ViewListener model)
    {
        if (leftOut.isEmpty() || model == null) return;
        model.log(listForTheLog(I18n.f("autosetup.ui.locomotivesLeftOut", configuration), leftOutLines(leftOut)));
    }

    /** One line for each locomotive, in name order: its name, and what it lost where. */
    public List<String> leftOutLines(List<LocomotiveLeftOut> leftOut)
    {
        Map<String, List<String>> lost = new TreeMap<>();

        for (LocomotiveLeftOut one : leftOut)
        {
            String where = owner.stations().describeTile(one.square);

            String what;

            switch (one.what)
            {
                case STANDING: what = I18n.f("autosetup.ui.leftOutStanding", where); break;
                case HOME: what = I18n.f("autosetup.ui.leftOutHome", where); break;
                case ALLOWED: what = I18n.f("autosetup.ui.leftOutAllowed", where); break;
                default: what = I18n.f("autosetup.ui.leftOutExcluded", where); break;
            }

            List<String> its = lost.computeIfAbsent(one.locomotive, name -> new ArrayList<>());

            if (!its.contains(what)) its.add(what);
        }

        List<String> lines = new ArrayList<>();

        for (Map.Entry<String, List<String>> one : lost.entrySet())
        {
            lines.add(I18n.f("autosetup.ui.leftOutLine", one.getKey(), String.join(", ", one.getValue())));
        }

        return lines;
    }

    /**
     * A list for the log as one entry (heading, then each line indented): the log puts its newest entry on top, so a
     * heading logged on its own would sit below its lines.  Plain spaces, so a typed search finds a listed name.
     */
    public static String listForTheLog(String heading, List<String> lines)
    {
        StringBuilder entry = new StringBuilder(heading);

        for (String line : lines) entry.append("\n  ").append(line);

        return entry.toString().replace('\u00A0', ' ');
    }

    /** Takes a locomotive off every other square, carrying what was recorded with it into the new placement `into`. */
    private void forgetPlacementsElsewhere(TileKey keep, String name, JSONObject into)
    {
        JSONObject points = owner.activeSection("points");

        if (points == null) return;

        boolean swept = false;

        for (String key : new LinkedHashSet<>(points.keySet()))
        {
            if (keep != null && key.equals(keep.toString())) continue;

            JSONObject extras = points.optJSONObject(key);

            if (extras == null) continue;

            JSONObject standing = extras.optJSONObject("loc");

            if (standing == null || !name.equals(standing.optString("name", null))) continue;

            for (String setting : standing.keySet())
            {
                if (!into.has(setting)) into.put(setting, standing.get(setting));
            }

            extras.remove("loc");
            extras.remove(AutonomyBuilder.FACING);

            extras.remove("arrivedFrom");
            extras.remove("arrivedAlong");

            swept = true;
        }

        // Once: `touched` rebuilds the whole graph.
        if (swept) owner.touched();
    }

    /**
     * The ways a train on this square could point: one per copy the build emits, the ONWARD side of its road, not the
     * opposite of its entry (on a curve they differ, MT-125).  None where the build emits the square whole.  The first
     * is not what an unrecorded placement gets (`startableCopy`).
     */
    public List<Side> facingChoices(TileKey tile)
    {
        // Asked of the build (`facingsFor`): a facing it cannot hold makes `placementCopy` quietly turn the train.  So:
        //
        // the onward side (MT-125); the arrival side on a turn-around square (OB-145); the plain copy first; nothing on
        // a square emitted whole.
        Set<Side> out = new LinkedHashSet<>(owner.stations().facingsFor(tile).values());

        // A held cut's station stands on no page to build: the two ways its own piece lies (OB-728)
        LayoutDiagramComponent held = out.isEmpty() ? owner.squaresCut.get().get(tile) : null;
        Route road = held == null ? null : TilePorts.contactRoad(held.getType(), held.getOrientation());
        if (road != null) Collections.addAll(out, road.getA(), road.getB());

        return new ArrayList<>(out);
    }

    /** The running Points whose locomotive has this name, in the layout's order. */
    static List<Point> pointsHolding(String locomotive,
        Layout running)
    {
        List<Point> out = new ArrayList<>();

        for (Point point : running.getPoints())
        {
            if (point.getCurrentLocomotive() != null && locomotive.equals(point.getCurrentLocomotive().getName()))
            {
                out.add(point);
            }
        }

        return out;
    }

    /**
     * The breadth-first half: from where this train stands to the nearest copy of the target a train could stand on.
     * `getNeighbors` shuffles, so ties are broken by rule: the plain copy over its turning twin, as a paste is no
     * decision to reverse.  A compulsory turn has no plain copy, so it still turns.
     *
     * @param running the layout
     * @param locomotive the train
     * @param target the square being walked to
     * @param copies the target's copies, by name, in build order, which makes the last tie-break repeatable
     */
    Side walkTo(Layout running, String locomotive,
        TileKey target, Map<String, Side> copies)
    {
        if (running == null || locomotive == null) return null;

        // Where the train IS, not every point of its locked path: an occupied square breaks the tie, else the first.
        Point from = null;

        for (Point point : pointsHolding(locomotive, running))
        {
            if (from == null) from = point;

            if (point.isOccupied())
            {
                from = point;

                break;
            }
        }

        if (from == null) return null;

        return walkFrom(running, from, copies);
    }

    /**
     * The walk itself, from a Point the caller names (OB-270), so a train Control+X took off can walk from its square.
     */
    private Side walkFrom(Layout running, Point from,
        Map<String, Side> copies)
    {
        // The whole walk, then the choice: breadth-first distances are true whatever order the shuffle gives.
        Map<String, Integer> away = new LinkedHashMap<>();
        Deque<Point> queue = new ArrayDeque<>();

        away.put(from.getName(), 0);
        queue.add(from);

        while (!queue.isEmpty())
        {
            Point here = queue.poll();

            List<Edge> out = running.getNeighbors(here);

            if (out == null) continue;

            for (Edge edge : out)
            {
                Point next = edge.getEnd();

                if (next == null || away.containsKey(next.getName())) continue;

                away.put(next.getName(), away.get(here.getName()) + 1);

                // Reached but not driven through: a route through a turning copy reverses mid-path, which the runtime
                // refuses (`reversesAlongTheWay`).
                if (next.isTerminus() || next.isReversing()) continue;

                queue.add(next);
            }
        }

        // The nearest copy; none reachable means no path, the caller's other arm.
        int nearest = Integer.MAX_VALUE;

        for (String name : copies.keySet())
        {
            Integer at = away.get(name);

            if (at != null && at < nearest) nearest = at;
        }

        if (nearest == Integer.MAX_VALUE) return null;

        Side turning = null;

        for (Map.Entry<String, Side> copy : copies.entrySet())
        {
            Integer at = away.get(copy.getKey());

            if (at == null || at != nearest) continue;

            Point point = running.getPoint(copy.getKey());

            // Standing beats turned around, at the same distance.
            if (point != null && !point.isTerminus() && !point.isReversing()) return copy.getValue();

            // The first turning copy, in build order, in case that is all there is (a compulsory turn).
            if (turning == null) turning = copy.getValue();
        }

        return turning;
    }

    /**
     * Which way a train cut from one square would face on another if it drove there (OB-270), walking from the square
     * it was cut from.  Null means no path, and the caller keeps the heading it was cut with (MT-368).
     */
    public Side facingByPathFrom(Layout running, String fromPoint, TileKey target)
    {
        if (running == null || fromPoint == null || target == null) return null;

        Map<String, Side> copies = owner.stations().facingsFor(target);

        if (copies.isEmpty()) return null;

        Point from = running.getPoint(fromPoint);

        if (from == null) return null;

        return walkFrom(running, from, copies);
    }

    /** The train standing on any copy of a square on the RAILWAY, or null; after a run the setup's need not be it. */
    public String trainOnTheRailway(TileKey square, Layout running)
    {
        Point copy = copyHoldingATrain(square, null, running);

        return copy == null ? null : copy.getCurrentLocomotive().getName();
    }

    /**
     * Records the road the tail of the train here lies along, as `StandingTrains.namesOfRoad` writes it: [start, end]
     * point-name pairs as a JSON array string, or null to forget.
     */
    public void setArrivedAlong(TileKey tile, String road)
    {
        owner.stations().setPointProperty(tile, "arrivedAlong", road == null ? null : new JSONArray(road));
    }

    /** The recorded road as a JSON array string, or null. */
    public String getArrivedAlong(TileKey tile)
    {
        Object value = owner.stations().getPointProperty(tile, "arrivedAlong");

        return value == null ? null : value.toString();
    }

    private Layout running()
    {
        return owner.runningLayout == null ? null : owner.runningLayout.get();
    }

    /**
     * The train the railway has standing here, and only then the setup's, which after a run names the one before it
     * (behaviour/editing-while-running.md 6a).
     */
    public String trainStanding(final TileKey target)
    {
        if (target == null) return null;

        String onTheRailway = trainOnTheRailway(target, running());

        return onTheRailway != null ? onTheRailway : getLocomotiveNameAt(target);
    }

    /** Whether no train stands here, on the railway or in the setup; one a run took elsewhere since is not here (FR-366). */
    public boolean isEmpty(TileKey target)
    {
        String inTheSetup = getLocomotiveNameAt(target);

        return trainOnTheRailway(target, running()) == null
            && (inTheSetup == null || !target.equals(squareOfTrain(inTheSetup)));
    }

    /** A square's facing question: the train it is about, what is offered, what is ticked. */
    public static final class FacingFacts
    {
        public final String standing;
        public final List<Side> facings;
        public final Side recorded;

        FacingFacts(String standing, List<Side> facings, Side recorded)
        {
            this.standing = standing;
            this.facings = facings;
            this.recorded = recorded;
        }

        public boolean isTicked(Side facing)
        {
            return facing == current();
        }

        public Side current()
        {
            return recorded != null ? recorded : facings.size() == 1 ? facings.get(0) : null;
        }

        /** The one other facing a click turns the train to; null where there is none, or a choice to make. */
        public Side other()
        {
            return otherOf(facings, current());
        }
    }

    /** What the facing question offers here, or null unless a locomotive is standing there. */
    public FacingFacts facingFacts(final TileKey target)
    {
        final String standing = trainStanding(target);

        if (standing == null) return null;

        // One way out: the train can only leave that way, so it is ticked, as the caption and icon point (OB-510)
        final Side only = owner.getStationIndex().onlyWayOutAt(target);
        if (only != null) return new FacingFacts(standing, Collections.singletonList(only), only);

        final List<Side> facings = new ArrayList<>(facingChoices(target));

        // The railway first (OB-181), as the station label; then the file, not a way the track does not run (OB-348)
        Side facingOnTheRailway = facingOnTheRailway(target, running());

        final Side recorded =
            facingOnTheRailway != null ? facingOnTheRailway : recordedFacingAlongTheTrack(target);

        // And what is recorded, even when this square cannot hold it (OB-177), or the train would read as having no facing;
        // not where no track leads out (OB-348).
        if (recorded != null && !facings.isEmpty() && !facings.contains(recorded)) facings.add(recorded);

        return new FacingFacts(standing, facings, recorded);
    }

    /**
     * Which way the train on this square faces according to the RAILWAY: the copy it is on IS its direction.  The label
     * and the facing menu both read it (OB-181).  Null when no copy holds a train; the caller falls back to the setup.
     */
    public Side facingOnTheRailway(TileKey square,
        Layout running)
    {
        return facingOfTheTrainOn(square, null, running);
    }

    /**
     * Which way the locomotive on this square is pointing, as recorded.
     *
     * @param tile
     * @return the side its front faces, or null when nobody has said and nothing has run
     */    public Side getFacing(TileKey tile)
    {
        Object value = owner.stations().getPointProperty(tile, AutonomyBuilder.FACING);

        if (value == null) return null;

        for (Side side : Side.values())
        {
            if (side.name().equals(value.toString())) return side;
        }

        return null;
    }

    /**
     * Which way to draw a train no copy holds a facing for (OB-348): the setup's record where the track runs that way,
     * else the square's first facing, else its first way along the track; null with no track.  The icon follows the
     * track: N/S on N/S, E/W on E/W, angled on a curve.
     */
    public Side facingWhereNoCopySays(TileKey square)
    {
        List<Side> track = waysTheTrackRuns(square);

        if (track.isEmpty()) return null;

        Side recorded = recordedFacingAlongTheTrack(square);

        if (recorded != null) return recorded;

        List<Side> offered = facingChoices(square);

        return offered.isEmpty() ? track.get(0) : offered.get(0);
    }

    /**
     * The setup's recorded facing for the train here where the track runs that way, else null (OB-348); the record as
     * it stands where the track cannot be asked.  What the icon and caption fall back to where neither a copy nor an
     * only way out says (`StationIndex.onlyWayOutAt`), and what Change Direction ticks.
     */
    public Side recordedFacingAlongTheTrack(TileKey square)
    {
        Side recorded = getFacing(square);

        if (recorded == null) return null;

        List<Side> track = waysTheTrackRuns(square);

        return track.isEmpty() || track.contains(recorded) ? recorded : null;
    }

    /** The sides a square's track runs to, in route order, no repeats; empty where it cannot be asked. */
    private List<Side> waysTheTrackRuns(TileKey square)
    {
        List<Side> track = new ArrayList<>();

        Map<RouteId, Route> routes = square == null ? null : owner.directions().getRoutes(square);

        for (Route route : routes == null ? Collections.<Route>emptyList() : routes.values())
        {
            for (Side end : new Side[] {route.getA(), route.getB()})
            {
                if (end != null && !track.contains(end)) track.add(end);
            }
        }

        return track;
    }

    /** Records which way the locomotive on this square is pointing (`facing` null to forget). */
    public void setFacing(TileKey tile, Side facing)
    {
        owner.stations().setPointProperty(tile, AutonomyBuilder.FACING, facing == null ? null : facing.name());
    }

    /**
     * Gives a square a home locomotive (null clears it), taking its home away from anywhere else: one locomotive, one
     * station, as the running layout enforces, or the next load drops one by iteration order.
     */
    public void setHome(TileKey tile, String locomotive)
    {
        writeHome(tile, locomotive);

        owner.deriveStationIndex();
    }

    /**
     * The same, facing the way the operator said (`facing`, or null for the standing train's, `knownHomeFacing`), for a
     * train not standing here (OB-282).  An impossible facing is not saved.
     */
    public void setHome(TileKey tile, String locomotive, Side facing)
    {
        writeHome(tile, locomotive);

        if (locomotive != null && facing != null && homeFacingsFor(tile).contains(facing))
        {
            owner.writePointProperty(tile, AutonomyBuilder.HOME_FACING, facing.name());
        }

        owner.deriveStationIndex();
    }

    /** The ways a locomotive may be homed facing here (OB-282, `AutonomyBuilder.homeFacingsAt`); empty if not split. */
    public Set<Side> homeFacingsFor(TileKey tile)
    {
        return owner.reducer == null ? Collections.<Side>emptySet() : owner.builder(null).homeFacingsAt(tile);
    }

    /** `setHome` without re-deriving, for callers making several (`homeEveryPlacedTrain`). */
    private void writeHome(TileKey tile, String locomotive)
    {
        if (tile == null) return;

        if (locomotive != null)
        {
            for (TileKey other : homesElsewhere(tile, locomotive))
            {
                owner.writePointProperty(other, "home", null);
                owner.writePointProperty(other, AutonomyBuilder.HOME_FACING, null);
            }
        }

        owner.writePointProperty(tile, "home", locomotive);

        // And its facing where it stands here, if a train may be brought home in it (OB-282)
        Side facing = knownHomeFacing(tile, locomotive);

        owner.writePointProperty(tile, AutonomyBuilder.HOME_FACING, facing == null ? null : facing.name());
    }

    /** The facing a home here would be saved with without asking, or null when only the operator can say. */
    public Side knownHomeFacing(TileKey tile, String locomotive)
    {
        String facing = homeFacingOf(tile, locomotive);

        if (facing == null) return null;

        for (Side each : Side.values())
        {
            if (each.name().equals(facing)) return homeFacingsFor(tile).contains(each) ? each : null;
        }

        return null;
    }

    /** The way a locomotive faces on a square if it stands there (OB-282). */
    private String homeFacingOf(TileKey tile, String locomotive)
    {
        if (locomotive == null) return null;

        Object loc = owner.stations().getPointProperty(tile, "loc");

        String standing = loc instanceof JSONObject ? ((JSONObject) loc).optString("name", null) : null;

        // The railway first, as `facingOf` reads it: after a run the setup's facing is the way it set off.
        Layout running = running();

        boolean onTheRailway = false;

        if (running != null && owner.getStationIndex() != null)
        {
            for (Point point : running.getPoints())
            {
                if (point.getCurrentLocomotive() == null || !locomotive.equals(point.getCurrentLocomotive().getName()))
                {
                    continue;
                }

                onTheRailway = true;

                if (!tile.equals(owner.getStationIndex().squareOf(point.getName()))) continue;

                Side onThisCopy = owner.stations().facingsFor(tile).get(point.getName());

                if (onThisCopy != null) return onThisCopy.name();
            }
        }

        // Elsewhere on the railway: the setup's facing is stale, so the editor asks.
        if (onTheRailway) return null;

        if (!locomotive.equals(standing)) return null;

        Object facing = owner.stations().getPointProperty(tile, AutonomyBuilder.FACING);

        return facing instanceof String ? (String) facing : null;
    }

    /** Takes the home off every square, re-deriving once, through the single-square writer. */
    public int clearEveryHome()
    {
        List<TileKey> homed = tilesWithAHome();

        for (TileKey tile : homed)
        {
            owner.writePointProperty(tile, "home", null);
            owner.writePointProperty(tile, AutonomyBuilder.HOME_FACING, null);
        }

        owner.deriveStationIndex();

        return homed.size();
    }

    /** Every placement the bulk doors act on (excluded pages skipped), so a menu's count matches the action. */
    public Map<TileKey, String> placementsAutonomyWillWrite()
    {
        return new LinkedHashMap<>(owner.placedLocomotives());
    }

    /**
     * Makes every placed train's square its home, re-deriving once (FR-075).  Through `writeHome`, so one locomotive,
     * one station holds.  Where the railway has the train, that is where it is homed.  A square homed to another train
     * is overwritten, and counted.
     */
    public int homeEveryPlacedTrain()
    {
        int assigned = 0;

        for (Map.Entry<TileKey, String> placed : owner.lengths().trainsWhereTheyStand().entrySet())
        {
            if (placed.getKey() == null || placed.getValue() == null) continue;

            writeHome(placed.getKey(), placed.getValue());

            assigned++;
        }

        owner.deriveStationIndex();

        return assigned;
    }

    /**
     * Every home the operator gave, square to locomotive, on pages autonomy runs (FR-115), for Place All Trains at
     * Their Homes.  A locomotive homed twice is offered once, on the square the loader keeps.
     */
    public Map<TileKey, String> homesToPlace()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        Map<String, List<TileKey>> squaresOf = new LinkedHashMap<>();

        for (TileKey tile : tilesWithAHome())
        {
            if (owner.store.getExcludedPages().contains(tile.getPage())) continue;

            Object home = owner.stations().getPointProperty(tile, "home");

            if (home == null || home.toString().trim().isEmpty()) continue;

            out.put(tile, home.toString());

            squaresOf.computeIfAbsent(home.toString(), name -> new ArrayList<>()).add(tile);
        }

        for (Map.Entry<String, List<TileKey>> homed : squaresOf.entrySet())
        {
            if (homed.getValue().size() < 2) continue;

            TileKey kept = squareTheLoaderKeeps(homed.getValue());

            for (TileKey tile : homed.getValue())
            {
                if (!tile.equals(kept)) out.remove(tile);
            }
        }

        return out;
    }

    /**
     * The square `Layout.rebuildHomeStations` keeps a twice-homed locomotive on: the first in HashMap order of the
     * built names, or the first given where the build does not say.
     */
    private TileKey squareTheLoaderKeeps(List<TileKey> squares)
    {
        try
        {
            JSONArray emitted = new JSONObject(owner.buildConfiguration()).getJSONArray("points");

            Map<String, JSONObject> byName = new HashMap<>();

            for (int at = 0; at < emitted.length(); at++)
            {
                JSONObject point = emitted.getJSONObject(at);

                byName.put(point.getString("name"), point);
            }

            for (JSONObject point : byName.values())
            {
                if (!point.has("home") || point.optString("home", "").trim().isEmpty()) continue;

                TileKey tile = AutonomyCompanionStore.parseTileKey(point.optString("square", ""));

                if (tile != null && squares.contains(tile)) return tile;
            }
        }
        catch (org.json.JSONException notBuilt)
        {
            // no build to read, so the first one given
        }

        return squares.get(0);
    }

    /**
     * Puts every homed locomotive on its home and takes every other off its station, in the SETUP only (FR-115).
     * Returns every locomotive put on a home or taken off a station.
     */
    public Set<String> placeEveryTrainAtHome(Map<TileKey, Side> fallbackFacings)
    {
        Map<TileKey, String> homes = homesToPlace();

        Set<String> touched = new LinkedHashSet<>();

        for (String standing : owner.lengths().trainsWhereTheyStand().values())
        {
            if (standing != null) touched.add(standing);
        }

        // Off every station, settings kept for the home
        Map<String, JSONObject> settings = new LinkedHashMap<>();

        for (Map.Entry<TileKey, String> placed : owner.placedLocomotives().entrySet())
        {
            Object loc = owner.stations().getPointProperty(placed.getKey(), "loc");

            if (loc instanceof JSONObject && placed.getValue() != null)
            {
                settings.putIfAbsent(placed.getValue(), new JSONObject(loc.toString()));
            }

            owner.writePointProperty(placed.getKey(), "loc", null);
            owner.writePointProperty(placed.getKey(), AutonomyBuilder.FACING, null);
            owner.writePointProperty(placed.getKey(), "arrivedFrom", null);
            owner.writePointProperty(placed.getKey(), "arrivedAlong", null);

            if (placed.getValue() != null) touched.add(placed.getValue());
        }

        for (Map.Entry<TileKey, String> home : homes.entrySet())
        {
            JSONObject loc = settings.containsKey(home.getValue()) ? settings.get(home.getValue()) : new JSONObject();

            loc.put("name", home.getValue());

            owner.writePointProperty(home.getKey(), "loc", loc);

            Side facing = AutonomySession.sideNamed(owner.stations().getPointProperty(home.getKey(), AutonomyBuilder.HOME_FACING));

            if (facing == null && fallbackFacings != null) facing = fallbackFacings.get(home.getKey());

            owner.writePointProperty(home.getKey(), AutonomyBuilder.FACING, facing == null ? null : facing.name());

            touched.add(home.getValue());
        }

        owner.deriveStationIndex();

        return touched;
    }

    /** Where this locomotive is already at home other than `tile`, for the menu's warning; null if nowhere. */
    public TileKey homeElsewhere(TileKey tile, String locomotive)
    {
        List<TileKey> found = homesElsewhere(tile, locomotive);

        return found.isEmpty() ? null : found.get(0);
    }

    /** Every other square homed to that locomotive: a hand-edited setup can hold several. */
    private List<TileKey> homesElsewhere(TileKey tile, String locomotive)
    {
        if (locomotive == null) return new ArrayList<>();

        return owner.tilesWhere((key, point) ->
            (tile == null || !tile.toString().equals(key))
                && locomotive.equals(point.optString("home", null)));
    }

    /** @return every square the active configuration homes a locomotive on, in no particular order; may be empty */
    public List<TileKey> tilesWithAHome()
    {
        return owner.tilesWhere((key, point) -> carriesAHome(point));
    }

    /** @return every square the active configuration places a locomotive on (MT-257), in no particular order */
    public List<TileKey> tilesWithALocomotive()
    {
        return owner.tilesWhere((key, point) -> AutonomySession.namedLocomotiveOn(point) != null);
    }
}
