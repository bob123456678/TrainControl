package org.traincontrol.automation;

import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * Represent stations/stops as graph points
 * @author Adam
 */
public class Point
{
    /**
     * The side a train standing here came IN by, which is where its tail lies.
     *
     * Facing cannot answer this: a train faces the way it will leave, so inferring the tail from the heading finds the
     * wrong track.  A compass side, not an edge, because a tail is not directional.  Null when nothing has said.
     */
    private String arrivedFrom;

    /** The route the standing train arrived along, or null (MT-335).  See `getArrivedAlong`. */
    private java.util.List<Edge> arrivedAlong;

    // volatile: setLocomotive is synchronized but getCurrentLocomotive is not, and both are called
    // across autonomy/UI threads.  volatile gives the unsynchronized reader visibility of the latest write.
    private volatile Locomotive currentLoc;
    private boolean isDestination;
    private String name;
    private String s88;
    private boolean isTerminus;
    private boolean isReversing;
    private Integer x;
    private Integer y;
    private Integer maxTrainLength = 0;
    private Integer priority = 0;
    private Integer uniqueId;
    private boolean active;

    /** Whether full autonomy may CHOOSE this station as a destination; picked routes and Return Home still reach it. */
    private boolean autoDestination = true;

    /** Whether a trip must end here rather than run through (FR-111); see `isStopOnly`. */
    private volatile boolean stopOnly = false;

    /** The key a stop-only station is written under, as false, and only then: absent means a trip may run through. */
    public static final String RUN_THROUGH = "runThrough";

    private Set<Locomotive> excludedLocs;

    /**
     * Whether `excludedLocs` names the ONLY locomotives allowed here, not the ones kept out (FR-121); `excludes` reads
     * it.
     */
    private boolean allowOnlyListed = false;

    /** The key the mode is written under, beside `excludedLocs` - only when the list names the locomotives allowed. */
    public static final String EXCLUDED_LOCS_MODE = "excludedLocsMode";

    /** The value of `EXCLUDED_LOCS_MODE` that makes the list the locomotives allowed (Adam's word for it). */
    public static final String ALLOW_ONLY_LISTED = "whitelist";

    /**
     * The square's Allowed trains per arrival side (FR-260), written only while its cells differ from the one list:
     * side name to `stop` and `through` cells, each in the list's own keys.  `arrivalSide` names this copy's row.
     */
    public static final String TRAINS_BY_SIDE = "trainsBySide";
    public static final String ARRIVAL_SIDE = "arrivalSide";
    public static final String STOP = "stop";
    public static final String THROUGH = "through";

    private JSONObject trainsBySide = null;
    private String arrivalSide = null;

    /** This copy's two cells from `trainsBySide`; null where the one list rules. */
    private Allowed stopCell = null;
    private Allowed throughCell = null;

    /** A setup's square and each of its cells per side: every place it keeps a list of locomotives by name. */
    public static List<JSONObject> listsIn(JSONObject point)
    {
        List<JSONObject> out = new ArrayList<>(Collections.singletonList(point));
        JSONObject bySide = point.optJSONObject(TRAINS_BY_SIDE);
        for (String side : bySide == null ? Collections.<String>emptySet() : bySide.keySet())
        {
            JSONObject row = bySide.optJSONObject(side);
            for (String action : new String[] {STOP, THROUGH})
            {
                if (row != null && row.optJSONObject(action) != null) out.add(row.getJSONObject(action));
            }
        }
        return out;
    }

    /** One Allowed trains cell (FR-260): the locomotives listed, and whether they are the only ones allowed. */
    public static final class Allowed
    {
        public static final Allowed ALL = new Allowed(Collections.<Locomotive>emptySet(), false);

        private final Set<Locomotive> listed;
        private final boolean only;

        public Allowed(Set<Locomotive> listed, boolean only)
        {
            this.listed = Collections.unmodifiableSet(new HashSet<>(listed));
            this.only = only;
        }

        public boolean excludes(Locomotive loc)
        {
            return loc != null && listed.contains(loc) != only;
        }

        public Set<Locomotive> getListed()
        {
            return listed;
        }

        public boolean isOnly()
        {
            return only;
        }

        /** The trains both cells allow, as one cell: a whitelist less a blacklist is still a whitelist. */
        public Allowed and(Allowed other)
        {
            Set<Locomotive> out = new HashSet<>(only || !other.only ? listed : other.listed);
            if (only && other.only) out.retainAll(other.listed);
            else if (only) out.removeAll(other.listed);
            else if (other.only) out.removeAll(listed);
            else out.addAll(other.listed);
            return new Allowed(out, only || other.only);
        }

        /** This cell without a locomotive the database no longer holds. */
        public Allowed without(Locomotive loc)
        {
            Set<Locomotive> out = new HashSet<>(listed);
            out.remove(loc);
            return new Allowed(out, only);
        }
    }

    private double speedMultiplier = 1.0;

    /**
     * The locomotive this station is the home of, or null.  Held as the object; the file holds its name (the boundary
     * is `Layout.parseAuto` and `toJSON`).  An assignment outlives placement: an absent locomotive keeps its station.
     */
    private Locomotive homeLoc;

    /** Whether the home was set facing the way this copy faces, so Return Home uses a copy facing that way (OB-282). */
    private boolean homeFacingFixed;

    /**
     * On a split square, the way a train standing on this copy points; null on a square that is one Point (OB-282).
     * The facing and not the arrival side: a turning copy shares its plain twin's arrival and faces the other way.
     */
    private String copyFacing;

    // Unique ID for any new node
    /** The id allocator; atomic because `++` on a static is not, and `uniqueId` keys every stored setting. */
    private static final java.util.concurrent.atomic.AtomicInteger ID_ALLOCATOR =
        new java.util.concurrent.atomic.AtomicInteger(0);
  
    public Point(String name, boolean isDestination, String s88) throws Exception
    {
        this.name = name.replace("\"", "");
        this.isDestination = isDestination;
        this.s88 = s88;
        this.currentLoc = null;
        this.isTerminus = false;
        this.isReversing = false;
        this.active = true;
        this.excludedLocs = new HashSet<>();

        if (isDestination && !hasS88())
        {
            throw new Exception(
                I18n.f("autolayout.errorDestinationPointMustHaveS88")
            );
        }

        // Refuse a non-numeric s88 here: toJSON does Integer.valueOf(s88), and save time is far from the cause.
        if (s88 != null)
        {
            try
            {
                Integer.parseInt(s88.trim());
            }
            catch (NumberFormatException e)
            {
                throw new Exception(
                    I18n.f("autolayout.errorStationMustHaveValidS88Address")
                );
            }
        }
        // Save the immutable unique ID
        this.uniqueId = ID_ALLOCATOR.incrementAndGet();
    }
    
    /**
     * Get the speed multiplier for this point
     */
    public double getSpeedMultiplier()
    {
        return speedMultiplier;
    }
    
    /**
     * Get the speed multiplier for this point
     */
    public int getSpeedMultiplierPercent()
    {
        return (int) (100.0 * speedMultiplier);
    }
        
    /**
     * Change how much locomotives are slowed when this point is traversed
     * @throws java.lang.Exception 
     */
    public void setSpeedMultiplier(double speedMultiplier) throws Exception
    {
        if (speedMultiplier > 0 && speedMultiplier <= 2)
        {
            this.speedMultiplier = speedMultiplier;
        }
        else
        {
            throw new Exception(
                I18n.f("autolayout.errorSpeedMultiplierRange")
            );
        }
    }
    
    /**
     * Sets the point as active or inactive
     */
    public void setActive(boolean status)
    {
        this.active = status;
    }
    
    /** Whether full autonomy may choose this station as a destination. */
    public boolean isAutoDestination()
    {
        return autoDestination;
    }

    /**
     * @param status false to keep autonomy from choosing this station; picked routes and Return Home are unaffected.
     */
    public void setAutoDestination(boolean status)
    {
        this.autoDestination = status;
    }

    /**
     * Returns if the point is active.
     * Active means the point will be selected by autonomous logic
     * `isPathClear` refuses a path THROUGH an inactive point whatever it is (the editor's Out of service).
     */
    public boolean isActive()
    {        
        return this.active;
    }
    
    /**
     * Returns this node's unique ID
     */
    public String getUniqueId()
    {
        return Integer.toString(uniqueId);
    }
    
    /**
     * Sets an S88 value for this point
     */
    public Point setS88(Integer value)
    {
        if (value == null && this.isDestination()) // || this.isReversing()))
        {
            throw new NumberFormatException(
                I18n.f("autolayout.errorStationMustHaveValidS88Address")
            );
        }
        if (value != null)
        {
            this.s88 = Integer.toString(Math.abs(value));
        }
        else
        {
            this.s88 = null;
        }
        return this;
    }
    
    /**
     * Sets the point's priority
     */
    public Point setPriority(Integer value)
    {
        // Null means "no priority" (0): the dialog sends null when cleared.
        this.priority = (value == null) ? 0 : value;

        return this;
    }

    public Set<Locomotive> getExcludedLocs()
    {
        return excludedLocs;
    }

    public void setExcludedLocs(Set<Locomotive> excludedLocs)
    {
        if (excludedLocs != null)
        {
            this.excludedLocs = excludedLocs;
        }
    }

    /**
     * Whether this point keeps a locomotive out: one its list names or, in allow-only mode (FR-121), any it does not.
     * Every exclusion rule asks this rather than the list.
     *
     * @param loc the locomotive, or null
     * @return true where it is excluded; false for null
     */
    public boolean excludes(Locomotive loc)
    {
        if (loc == null) return false;

        // With cells per side, a train barred from running through may not stop on a copy it would carry on out of
        if (stopCell != null) return stopCell.excludes(loc) || barsPassingBySide(loc);
        boolean listed = excludedLocs.contains(loc);

        return allowOnlyListed ? !listed : listed;
    }

    /** Whether this copy has its own cells (FR-260); without, `Journeys.barsPassing` reads the one list. */
    public boolean hasCellsBySide()
    {
        return stopCell != null;
    }

    /** Whether this copy's through cell bars a train from running over it or carrying on out of it; never a turn. */
    public boolean barsPassingBySide(Locomotive loc)
    {
        return throughCell != null && !isTerminus && !isReversing && throughCell.excludes(loc);
    }

    /** The cell a train ending here meets: the one list, or this copy's stop cell and, on a plain copy, its through. */
    public Allowed allowedToStop()
    {
        if (stopCell == null) return new Allowed(excludedLocs, allowOnlyListed);
        return isTerminus || isReversing ? stopCell : stopCell.and(throughCell);
    }

    /** The cell a train running over this copy meets: its through cell, or null where the one list rules. */
    public Allowed allowedToPass()
    {
        if (throughCell == null) return null;
        return isTerminus || isReversing ? Allowed.ALL : throughCell;
    }

    /**
     * The square's cells per side as the setup wrote them, kept for `toJSON`, and this copy's own two: where `stop` is
     * null the one list rules.
     */
    public void setCellsBySide(JSONObject bySide, String side, Allowed stop, Allowed through)
    {
        this.trainsBySide = bySide == null ? null : new JSONObject(bySide.toString());
        this.arrivalSide = side;
        this.stopCell = stop;
        this.throughCell = stop == null ? null : through;
    }

    /** Whether the list names the only locomotives allowed here (FR-121), rather than the ones kept out. */
    public boolean isAllowOnlyListed()
    {
        return allowOnlyListed;
    }

    /** Reads the list as the only locomotives allowed here, or (false, the default) as the ones kept out (FR-121). */
    public void setAllowOnlyListed(boolean allowOnlyListed)
    {
        this.allowOnlyListed = allowOnlyListed;
    }

    /** The side this copy's trains arrive by, its row of the cells per side (FR-260); null without cells. */
    public String getArrivalSide()
    {
        return arrivalSide;
    }

    /**
     * Lets go of a deleted locomotive in this copy's cells per side, and in the cells `toJSON` writes, as
     * `removeExcludedLoc` does in its one list.
     */
    public void removeListedLoc(Locomotive l)
    {
        if (stopCell != null) stopCell = stopCell.without(l);
        if (throughCell != null) throughCell = throughCell.without(l);
        listedLocRenamed(l.getName(), null);
    }

    /** Follows a locomotive's rename, or with `to` null its deletion, into the cells `toJSON` writes. */
    public void listedLocRenamed(String from, String to)
    {
        for (JSONObject cell : trainsBySide == null ? Collections.<JSONObject>emptyList()
            : listsIn(new JSONObject().put(TRAINS_BY_SIDE, trainsBySide)))
        {
            JSONArray names = cell.optJSONArray("excludedLocs");
            for (int at = names == null ? -1 : names.length() - 1; at >= 0; at--)
            {
                if (!names.optString(at).equals(from)) continue;
                if (to == null) names.remove(at);
                else names.put(at, to);
            }
        }
    }

    /**
     * Removes a locomotive from the exclusion set, if present.  Plain removal is safe: MarklinLocomotive hashes by
     * identity.
     *
     * @param l the locomotive to stop excluding
     * @return true if it was excluded and no longer is
     */
    synchronized public boolean removeExcludedLoc(Locomotive l)
    {
        if (l == null) return false;

        return this.excludedLocs.remove(l);
    }

    /**
     * Returns the point's priority
     */
    public int getPriority()
    {
        return this.priority;
    }
    
    /**
     * Changes the state of this station
     * @throws Exception 
     */
    public Point setDestination(boolean state) throws Exception
    {
        if (state && !hasS88())
        {
            throw new Exception(
                I18n.f("autolayout.errorStationMustHaveS88SensorSetAddressFirst")
            );
        }
        this.isDestination = state;
        // Reset terminus status
        if (!this.isDestination) this.isTerminus = false;
        return this;
    }
    
    /**
     * A terminus station will require the departing train to change direction
     * @throws Exception 
     */
    public Point setTerminus(boolean state) throws Exception
    {
        if (!isDestination && state)
        {
            throw new Exception(
                I18n.f("autolayout.errorOnlyDestinationPointsCanBeTerminus")
            );
        }
        else if (isReversing && state)
        {
            throw new Exception(
                I18n.f("autolayout.errorReversingPointsCannotBeTerminus")
            );
        }
        else
        {
            this.isTerminus = state;
        }
        return this;
    }
    
    /**
     * A reversing station will require the departing train to change direction, as part of shunting operations
     * @throws Exception 
     */
    public Point setReversing(boolean state) throws Exception
    {
        if (isTerminus && state)
        {
            throw new Exception(
                I18n.f("autolayout.errorTerminusStationsCannotBeSetAsReversing")
            );
        }
        else
        {
            this.isReversing = state;
        }
        return this;
    }
    
    public boolean isReversing()
    {
        return isReversing;
    }
    
    public boolean isTerminus()
    {
        return isTerminus;
    }
    
    @Override
    public boolean equals(Object other)
    {
        if (!(other instanceof Point))
        {
            return false;
        }
        return this.name.equals(((Point) other).getName());
    }

    @Override
    public int hashCode()
    {
        int hash = 5;
        hash = 59 * hash + Objects.hashCode(this.name);
        return hash;
    }
    
    /**
     * Renames the point
     */
    public void rename(String newName)
    {
        this.name = newName;
    }
      
    public String getName()
    {
        return this.name;
    }
    
    synchronized public boolean isOccupied()
    {
        return this.currentLoc != null;
    }
    
    public boolean isDestination()
    {
        return this.isDestination;
    }
    
    public Locomotive getCurrentLocomotive()
    {
        return this.currentLoc;
    }
    
    /**
     * @return the side a standing train arrived by, or null when nothing has said
     */
    public String getArrivedFrom()
    {
        return this.arrivedFrom;
    }

    /**
     * Records which side a train came in by, so its tail can be found.
     *
     * @param side the compass side, or null to forget
     */
    public void setArrivedFrom(String side)
    {
        this.arrivedFrom = side;
    }

    /**
     * The route the standing train arrived along, which its tail follows back past a junction (MT-335); cleared with
     * `arrivedFrom`, saved with the point.
     *
     * @return the edges in the order they were driven, or null when nothing was driven here
     */
    public java.util.List<Edge> getArrivedAlong()
    {
        return this.arrivedAlong;
    }

    /**
     * @param path the edges in the order they were driven, or null to forget
     */
    public void setArrivedAlong(java.util.List<Edge> path)
    {
        this.arrivedAlong = path == null ? null
            : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(path));
    }

    public Point setLocomotive(Locomotive l)
    {
        final Locomotive previousOccupant = this.getCurrentLocomotive();
        // One locomotive, one place, enforced at this only door: swept off every other Point BEFORE this Point's
        // monitor is taken (holding two Point locks can deadlock).  Sweep and assignment are not atomic; if that
        // matters, add a placement lock, not a wider monitor.
        if (l != null && this.layout != null) this.layout.standingTrains().clearLocomotiveExcept(l, this);

        assign(l);

        // The signal follows the platform through this one door: red while claimed (OB-315,
        // `StandingTrains.onlyPassing`), green when not, never red while an active path holds it green (OB-340).
        if (this.layout != null) this.layout.locks().refreshProtectingSignal(this);

        // AND THE TAIL BELONGS TO THE TRAIN THAT LEFT.
        //
        // `arrivedFrom` describes which way the occupant came in.  A different occupant did not come
        // in that way, and an empty platform has no tail at all - so leaving the old value standing
        // makes the walk block the rail behind whoever was here BEFORE, which is now clear, while
        // leaving the rail the new train is actually lying across open.
        //
        // Cleared on every change of occupant rather than only on removal: a platform handed straight
        // from one train to another is where the stale value is least visible and most wrong.
        if (l != previousOccupant) this.arrivedFrom = null;

        // The route goes with the side (MT-335); a train placed by hand has none.
        if (l != previousOccupant) this.arrivedAlong = null;
        return this;
    }

    /**
     * Puts a locomotive on this Point without taking it off elsewhere, for RESERVING: a locked path holds every point
     * at once and `setLocomotive`'s sweep would tear it down.  Package-private: only the layout locks and unlocks
     * paths.
     */
    Point reserve(Locomotive l)
    {
        assign(l);

        if (this.layout != null) this.layout.locks().refreshProtectingSignal(this);

        return this;
    }

    synchronized private Point assign(Locomotive l)
    {
        Locomotive previousOccupant = this.currentLoc;

        this.currentLoc = l;

        // Both clear on a change of occupant, as in setLocomotive; a locomotive reserving its own square keeps its
        // tail.
        if (l != previousOccupant)
        {
            this.arrivedFrom = null;
            this.arrivedAlong = null;
        }

        return this;
    }

    /**
     * Which physical piece of track this Point is part of, or null when alone: the copies of a square share one block,
     * so a train on one copy occupies its twins.  Not the s88 (places legitimately share a sensor).  Set by the
     * builder.
     */
    private String block;

    /**
     * The square of the diagram this Point is a copy of, as the build names it, or null; a rebuild carries trains by
     * it.
     */
    private String square;

    /**
     * The accessories thrown red while this platform is claimed; the same on every copy of a square.  A list because a
     * platform reachable from two directions needs a signal on each approach.  Never null.
     */
    private final List<String> protectingSignals = new ArrayList<>();

    /**
     * Accessories thrown red when a train arrives here as the end of its journey: the entry guard (FR-096).  Never
     * turned green here.  Carried by every copy of the square.  Never null.
     */
    private final List<String> entrySignals = new ArrayList<>();

    /** @return every entry-guard signal of this platform, in the order they were paired (FR-096) */
    public List<String> getEntrySignals()
    {
        return Collections.unmodifiableList(this.entrySignals);
    }

    /**
     * Replaces the entry guard (FR-096).
     *
     * @param accessories the signals, or null to clear
     * @return this
     */
    public Point setEntrySignals(List<String> accessories)
    {
        this.entrySignals.clear();

        if (accessories != null)
        {
            for (String one : accessories) if (one != null && !this.entrySignals.contains(one)) this.entrySignals.add(one);
        }

        return this;
    }

    /**
     * Points whose occupancy makes this station unavailable to autonomy (FR-001).  The Points themselves, not names:
     * `Layout.parseAuto` resolves names once every point exists.  Never null.
     */
    private final List<Point> blockedBy = new ArrayList<>();

    /** @return the points that make this station unavailable while they are occupied */
    public List<Point> getBlockedBy()
    {
        return Collections.unmodifiableList(this.blockedBy);
    }

    /**
     * Replaces the list of points that hold this station back.
     *
     * @param points the points, or null to clear
     * @return this
     */
    public Point setBlockedBy(List<Point> points)
    {
        this.blockedBy.clear();

        if (points != null)
        {
            for (Point one : points)
            {
                // De-duplicated, and a point never blocks itself (that would shut the station to everything).
                if (one != null && one != this && !this.blockedBy.contains(one)) this.blockedBy.add(one);
            }
        }

        return this;
    }

    /**
     * Where the FR-001 rule looks for who is standing on a watched square: the LIVE railway (`onTheLiveBlock`) or a
     * PLANNED state the staging planner answers from its shadow occupancy.
     */
    public interface Occupancy
    {
        /**
         * @param track a square this station is held back by
         * @param exempt the locomotive being routed, which does not count as an occupant of it
         * @return whether anybody OTHER than exempt is standing on the same piece of track
         */
        boolean heldBySomebodyOtherThan(Point track, Locomotive exempt);
    }

    /** The live railway's answer: the whole BLOCK, since a train on another copy of the watched square is on it. */
    public static Occupancy onTheLiveBlock()
    {
        return (track, exempt) ->
        {
            Locomotive standing = track.getBlockLocomotive();

            return standing != null && !standing.equals(exempt);
        };
    }

    /**
     * The square holding this one back, or null (FR-001), asked of every square a route arrives at (OB-295).  Callers
     * supply only where to look for occupancy; the train LEAVING the watched square is exempt.
     *
     * @param destination the square being arrived at, or any square on the way; null is held back by nothing
     * @param arriving the locomotive arriving, exempt where it is itself the occupant
     * @param occupancy where to look for who is standing where
     * @return the watched square somebody else is standing on, or null when nobody else stands on any it watches
     */
    public static Point heldBackBy(Point destination, Locomotive arriving, Occupancy occupancy)
    {
        if (destination == null) return null;

        for (Point watched : destination.getBlockedBy())
        {
            // Never null in practice (setBlockedBy drops nulls); guarded once here so no caller has to.
            if (watched == null) continue;

            if (occupancy.heldBySomebodyOtherThan(watched, arriving)) return watched;
        }

        return null;
    }

    /**
     * The rule asked of the live railway, which is what everything outside the staging planner wants.
     *
     * @param destination the square being arrived at - a route's destination or any square on the way (OB-295)
     * @param arriving the locomotive arriving, exempt where it is itself the occupant
     * @return the watched square somebody else is standing on, or null
     */
    public static Point heldBackBy(Point destination, Locomotive arriving)
    {
        return heldBackBy(destination, arriving, onTheLiveBlock());
    }

    /** @return the first signal protecting this platform, or null */
    public String getProtectingSignal()
    {
        return this.protectingSignals.isEmpty() ? null : this.protectingSignals.get(0);
    }

    /** @return every signal protecting this platform, in the order they were paired */
    public List<String> getProtectingSignals()
    {
        return Collections.unmodifiableList(this.protectingSignals);
    }

    /**
     * Replaces the protection with one accessory, or none.
     *
     * @param accessory the signal, or null to clear
     * @return this
     */
    public Point setProtectingSignal(String accessory)
    {
        this.protectingSignals.clear();

        if (accessory != null) this.protectingSignals.add(accessory);

        return this;
    }

    /**
     * Replaces the protection with a list.
     *
     * @param accessories the signals, or null to clear
     * @return this
     */
    public Point setProtectingSignals(List<String> accessories)
    {
        this.protectingSignals.clear();

        if (accessories != null)
        {
            for (String one : accessories)
            {
                if (one != null && !this.protectingSignals.contains(one)) this.protectingSignals.add(one);
            }
        }

        return this;
    }

    /**
     * Whether this and another Point are the same piece of track (MT-165): a train on any copy of a square is standing
     * on that platform, so a rule about the square must not compare Points.
     *
     * @param other the other Point, or null
     * @return true when a train on one is standing where a train on the other is standing
     */
    public boolean isSamePlaceAs(Point other)
    {
        if (other == null) return false;

        if (this.equals(other)) return true;

        return this.block != null && this.block.equals(other.getBlock());
    }

    /** @return the block this Point shares with the other copies of its square, or null */
    public String getBlock()
    {
        return this.block;
    }

    /**
     * @param block the shared identity, from the builder
     * @return this
     */
    public Point setBlock(String block)
    {
        if (this.layout != null) this.layout.standingTrains().reblock(this, this.block, block);
        this.block = block;

        return this;
    }

    /**
     * The locomotive standing anywhere on this Point's piece of track: its own, else one on another copy of the square.
     *
     * @return the locomotive, or null when the whole block is clear
     */
    public Locomotive getBlockLocomotive()
    {
        Locomotive mine = this.currentLoc;

        if (mine != null) return mine;

        if (this.block == null || this.layout == null) return null;

        return this.layout.standingTrains().locomotiveInBlock(this.block);
    }

    /** The layout this Point belongs to, set as the layout takes it; null on a Point built and not added. */
    private Layout layout;

    /** The layout this Point belongs to, or null.  Package-private: for rules that ask about a Point's neighbors. */
    Layout getLayout()
    {
        return this.layout;
    }

    /** @param layout the layout taking ownership of this Point */
    void setLayout(Layout layout)
    {
        this.layout = layout;
    }
    
    public String getS88()
    {
        return this.s88;
    }
    
    public final boolean hasS88()
    {
        return this.s88 != null;
    }
    
    @Override
    public String toString()
    {
        return this.getName();
    }

    public int getX()
    {
        // 0 when no coordinates have been assigned, rather than unboxing a null Integer into a
        // NullPointerException carrying no message.  0 is already this codebase's "not positioned"
        // value - TrainControlUI treats (0,0) exactly like !coordinatesSet() when deciding whether to
        // auto-lay-out the graph - so a caller that forgets the check lands on that same path instead
        // of crashing.  Anything needing to tell "at the origin" from "unset" must ask coordinatesSet().
        return this.x == null ? 0 : this.x;
    }

    public void setX(int x)
    {
        this.x = x;
    }

    public int getY()
    {
        // See getX - 0 means "not positioned", not "at the origin"
        return this.y == null ? 0 : this.y;
    }

    public void setY(int y)
    {
        this.y = y;
    } 
    
    public boolean coordinatesSet()
    {
        return this.x != null && this.y != null;
    }
    
    public Integer getMaxTrainLength()
    {
        return maxTrainLength;
    }

    /**
     * Sets the maximum train length allowed at this point
     */
    public Point setMaxTrainLength(Integer maxTrainLength)
    {
        // Null and negative both mean "no limit", the meaning 0 already has.  The assert this
        // replaces was inert at runtime, so a null was stored and validateTrainLength later
        // threw NullPointerException unboxing it.
        this.maxTrainLength = (maxTrainLength == null || maxTrainLength < 0) ? 0 : maxTrainLength;

        return this;
    }
    
    /**
     * Checks if this station's train length is long enough for the passed locomotive to stop there
     * @return (true if OK to proceed)
     */
    public boolean validateTrainLength(Locomotive loc)
    {
        if (!this.isDestination) return true;
        if (this.getMaxTrainLength() == 0) return true;

        // A train of unknown length is not too long.
        if (loc.getTrainLength() == null) return true;
        return loc.getTrainLength() <= this.getMaxTrainLength();   
    }
    
    /**
     * Whether a trip may end here but not run through (FR-111).  Every copy of a square says the same; nothing turns a
     * train round here.  Return Home alone is exempt: `RouteSearch.stopOnlyStationRunThrough`.
     */
    public boolean isStopOnly()
    {
        return stopOnly;
    }

    /** @param stopOnly true where a trip must end here rather than run through (FR-111) */
    public void setStopOnly(boolean stopOnly)
    {
        this.stopOnly = stopOnly;
    }

    /** The locomotive assigned to this station, or null. */
    public Locomotive getHomeLoc()
    {
        return this.homeLoc;
    }

    /**
     * Assigns this station to a locomotive, or clears it with null.  Not validated here: a name that matches nothing is
     * reported on load.
     *
     * @param homeLoc the locomotive, or null
     */
    public void setHomeLoc(Locomotive homeLoc)
    {
        this.homeLoc = homeLoc;

        // A facing belongs to a home; taking the home away takes it too.
        if (homeLoc == null) this.homeFacingFixed = false;
    }

    /** @return whether this Point's home was set facing the way this copy faces (OB-282) */
    public boolean isHomeFacingFixed()
    {
        return this.homeLoc != null && this.homeFacingFixed;
    }

    /** @param fixed whether this Point's home was set facing the way this copy faces (OB-282) */
    public void setHomeFacingFixed(boolean fixed)
    {
        this.homeFacingFixed = fixed;
    }

    /** @return the square of the diagram this Point is a copy of, or null where no build said */
    public String getSquare()
    {
        return this.square;
    }

    /** @param square the square of the diagram this Point is a copy of, or null */
    public void setSquare(String square)
    {
        this.square = square;
    }

    /** @return the way a train standing on this copy points, or null on a square that is one Point (OB-282) */
    public String getCopyFacing()
    {
        return this.copyFacing;
    }

    /** @param side the way a train standing on this copy points, or null */
    public void setCopyFacing(String side)
    {
        this.copyFacing = side;
    }

    /**
     * Converts this point to a JSON representation
     * @throws java.lang.IllegalAccessException 
     * @throws java.lang.NoSuchFieldException 
     */
    public JSONObject toJSON() throws IllegalArgumentException, IllegalAccessException, NoSuchFieldException
    {
        return toJSON(this.currentLoc);
    }

    /**
     * The same, writing the given locomotive as the one standing here (or none, for null) rather than the one this
     * point records: a fold writes a train under way on the one point it is kept at.  The arrival side and road are
     * written only for the train this point records.
     *
     * @param standing the locomotive to write as standing here, or null
     * @return the point
     */
    public JSONObject toJSON(Locomotive standing) throws IllegalArgumentException, IllegalAccessException,
        NoSuchFieldException
    {		
        JSONObject jsonObj = Util.orderedJSON();
        jsonObj.put("name", this.getName());
        jsonObj.put("station", this.isDestination);
        if (!this.isActive())
        {
            jsonObj.put("active", this.active);
        }
        if (this.hasS88())
        {
            jsonObj.put("s88", Integer.valueOf(this.s88));
        }
        if (this.isDestination || this.maxTrainLength > 0)
        {
            jsonObj.put("maxTrainLength", this.maxTrainLength);
        }
        if (this.isTerminus)
        {
            jsonObj.put("terminus", this.isTerminus);
        }
        if (this.isReversing)
        {
            jsonObj.put("reversing", this.isReversing);
        }

        putOneOrMany(jsonObj, "protectingSignal", this.protectingSignals);

        // The entry guard (FR-096), in the same two shapes.
        putOneOrMany(jsonObj, "entrySignal", this.entrySignals);

        // Without it a re-imported graph splits every square into independent Points.
        if (this.block != null) jsonObj.put("block", this.block);

        // Read back by parseAuto too
        if (this.square != null) jsonObj.put("square", this.square);

        // Only when it differs from the default.
        if (!this.autoDestination) jsonObj.put("autoDestination", this.autoDestination);

        if (this.stopOnly) jsonObj.put(RUN_THROUGH, false);

        if (this.priority != 0)
        {
            jsonObj.put("priority", this.priority);
        }
        
        if (this.speedMultiplier != 1.0)
        {
            jsonObj.put("speedMultiplier", this.speedMultiplier);
        }
        
        if (this.homeLoc != null)
        {
            // By NAME, because a file has to (the other side is Layout.parseAuto).
            jsonObj.put("home", this.homeLoc.getName());

            if (this.homeFacingFixed) jsonObj.put("homeFacingFixed", true);
        }

        if (this.copyFacing != null) jsonObj.put("copyFacing", this.copyFacing);
        
        if (standing != null)
        {
            JSONObject locObj = Util.orderedJSON();
            
            locObj.put("name", standing.getName());
            locObj.put("reversible", standing.isReversible());
            // Only when it is a speed (MT-233): zero means "not set" to parseAuto.
            if (standing.getPreferredSpeed() > 0) locObj.put("speed", standing.getPreferredSpeed());
            
            if (standing.getArrivalFunc() != null)
            {
                locObj.put("arrivalFunc", standing.getArrivalFunc());
            }
        
            if (standing.getDepartureFunc() != null)
            {
                locObj.put("departureFunc", standing.getDepartureFunc());
            }
            
            // A length nobody has set is null.
            Integer trainLength = standing.getTrainLength();

            if (trainLength != null && trainLength > 0)
            {
                locObj.put("trainLength", trainLength);
            }
            
            jsonObj.put("loc", locObj);
        }
        
        if (!this.excludedLocs.isEmpty())
        {
            List<String> locNames = new ArrayList<>();
            for (Locomotive l : excludedLocs)
            {
                locNames.add(l.getName());
            }

            // SORTED so an unchanged layout saves the same file: Locomotive has no hashCode, so set order varies per
            // run.
            java.util.Collections.sort(locNames);

            jsonObj.put("excludedLocs", locNames);
        }

        // Only where it names the locomotives allowed (FR-121): an empty list then keeps every locomotive out.
        if (this.allowOnlyListed) jsonObj.put(EXCLUDED_LOCS_MODE, ALLOW_ONLY_LISTED);

        if (this.trainsBySide != null) jsonObj.put(TRAINS_BY_SIDE, this.trainsBySide);
        if (this.arrivalSide != null) jsonObj.put(ARRIVAL_SIDE, this.arrivalSide);
        if (!this.blockedBy.isEmpty())
        {
            // By NAME, because a file has to; Layout.parseAuto resolves them once every point exists.
            List<String> named = new ArrayList<>();

            for (Point blocker : this.blockedBy) named.add(blocker.getName());

            jsonObj.put("blockedBy", new JSONArray(named));
        }

        // Only beside an occupant: a side with nobody on the square records a train the database no longer has.
        if (this.arrivedFrom != null && standing != null && standing == this.currentLoc)
        {
            jsonObj.put("arrivedFrom", this.arrivedFrom);
        }

        // And the road it came in on, which the side cannot say past a junction: name pairs (`StandingTrains.roadNamed`).
        String road = StandingTrains.namesOfRoad(this.arrivedAlong);

        if (road != null && standing != null && standing == this.currentLoc)
        {
            jsonObj.put("arrivedAlong", new JSONArray(road));
        }
                
        if (this.coordinatesSet())
        {
            jsonObj.put("x", this.getX());
            jsonObj.put("y", this.getY());
        }
        
        return jsonObj;
    }

    /** One signal as a bare string, which is what older versions read, and several as an array; none writes nothing. */
    private static void putOneOrMany(JSONObject json, String key, List<String> signals)
    {
        if (signals.size() == 1)
        {
            json.put(key, signals.get(0));
        }
        else if (!signals.isEmpty())
        {
            json.put(key, new JSONArray(signals));
        }
    }
}
