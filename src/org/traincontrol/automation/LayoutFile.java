package org.traincontrol.automation;

import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessorySetting;
import org.traincontrol.base.Locomotive;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import org.traincontrol.model.ViewListener;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * Layout's configuration file (FR-343): `Layout.toJSON` writes it and `Layout.fromJSON` reads it back, through
 * ConfigurationFile's readers.  Every method is static; the toJSON door holds the layout's monitor.
 */
public final class LayoutFile
{
    private LayoutFile()
    {
    }

    /** The body of `Layout.toJSON(Map)`, run under the layout's monitor. */
    static String toJSON(Layout layout, Map<Locomotive, Point> keptAt) throws IllegalArgumentException,
        IllegalAccessException, NoSuchFieldException
    {
        List<JSONObject> pointJson = new LinkedList<>();
        List<JSONObject> edgeJson = new LinkedList<>();
        List<JSONObject> timeTableJson = new LinkedList<>();

        // Sort station names alphabetically
        List<Point> pointList = new ArrayList<>(layout.getPoints());
        List<Edge> edgeList = new ArrayList<>(layout.getEdges());

        Collections.sort(pointList, 
                (Point p1, Point p2) -> p1.getName().compareTo(p2.getName())
        );
        Collections.sort(edgeList, 
                (Edge p1, Edge p2) -> p1.getName().compareTo(p2.getName())
        );
        
        // Each kept point, with the train kept on it - a train the railway still shows somewhere, and the database has
        Set<Locomotive> onTheRailway = new HashSet<>();

        for (Point p : pointList)
        {
            if (p.getCurrentLocomotive() != null) onTheRailway.add(p.getCurrentLocomotive());
        }

        Map<Point, Locomotive> keptHere = new HashMap<>();

        for (Entry<Locomotive, Point> kept : keptAt.entrySet())
        {
            Locomotive train = kept.getKey();

            if (kept.getValue() == null || !onTheRailway.contains(train) || train.getName() == null
                || layout.control.getLocByName(train.getName()) == null)
            {
                continue;
            }

            keptHere.put(kept.getValue(), train);
        }

        for (Point p : pointList)
        {
            Locomotive here = p.getCurrentLocomotive();

            // A train kept elsewhere is only on its way through here
            Locomotive standing = here != null && keptAt.containsKey(here) && keptAt.get(here) != p ? null : here;

            if (standing == null && keptHere.containsKey(p)) standing = keptHere.get(p);

            JSONObject json = p.toJSON(standing);

            // A train under way with the side and road it has there, which no point records yet (OB-718)
            if (standing != null && keptAt.get(standing) == p)
            {
                Entry<String, List<Edge>> tail = layout.standingTrains().tailAt(standing, p);
                String road = StandingTrains.namesOfRoad(tail.getValue());
                json.put("arrivedFrom", tail.getKey()).put("arrivedAlong", road == null ? null : new JSONArray(road));
            }

            pointJson.add(json);
        }
        
        for (Edge e : edgeList)
        {
            edgeJson.add(e.toJSON());
        }
        
        // The owner's timetable, not a staging plan borrowing it: a fold during Return Home must not save the plan.
        List<TimetablePath> owners = layout.timetableOnLoan;

        for (TimetablePath p : owners != null ? owners : layout.timetable)
        {
            timeTableJson.add(p.toJSON());
        }
        
        JSONObject jsonObj = Util.orderedJSON();

        jsonObj.put("points", pointJson);
        jsonObj.put("edges", edgeJson);
        jsonObj.put("minDelay", layout.getMinDelay());
        jsonObj.put("maxDelay", layout.getMaxDelay());
        jsonObj.put("defaultLocSpeed", layout.getDefaultLocSpeed());
        jsonObj.put("preArrivalSpeedReduction", layout.preArrivalSpeedReduction);
        jsonObj.put("maxLatency", layout.getMaxLatency());
        jsonObj.put("turnOffFunctionsOnArrival", layout.isTurnOffFunctionsOnArrival());
        jsonObj.put("pathPreference", layout.pathPreference.name());
        jsonObj.put("turnOnFunctionsOnDeparture", layout.isTurnOnFunctionsOnDeparture());
        jsonObj.put("atomicRoutes", layout.isAtomicRoutes());
        jsonObj.put("maxActiveTrains", layout.maxActiveTrains);
        jsonObj.put("maxLocInactiveSeconds", layout.maxLocInactiveSeconds);
        jsonObj.put("timetable", timeTableJson);

        // Written only when set and no plan has the timetable on loan, or a folded plan would reload as an ordinary
        // timetable.
        if (layout.timetableSequential && owners == null) jsonObj.put("timetableSequential", true);
        jsonObj.put("activateRoutes", layout.isActivateRoutes());
        jsonObj.put("activateRouteIDs", new JSONArray(layout.activateRouteIDs));

        // The trains paused (FR-117), by name and sorted so an unchanged file is the same file; only when there are
        // any.
        List<String> paused = pausedNamesOf(layout.control);

        if (!paused.isEmpty()) jsonObj.put(Layout.PAUSED_LOCOMOTIVES, new JSONArray(paused));

        return jsonObj.toString(4);
    }

    /**
     * Every train the database has paused, by name and sorted (FR-117): what toJSON writes under PAUSED_LOCOMOTIVES.
     * Empty for a null `control`.
     */
    public static List<String> pausedNamesOf(ViewListener control)
    {
        List<String> paused = new ArrayList<>();

        for (Locomotive l : control == null ? Collections.<Locomotive>emptyList() : control.getLocomotives())
        {
            if (l != null && l.getName() != null && l.isAutonomyPaused()) paused.add(l.getName());
        }

        Collections.sort(paused);

        return paused;
    }

    /** A point's field written as a bare string or as an array of them, read as a list either way. */
    private static List<String> oneOrMany(JSONObject point, String key)
    {
        List<String> values = new ArrayList<>();

        JSONArray several = point.optJSONArray(key);

        if (several != null)
        {
            for (int at = 0; at < several.length(); at++) values.add(several.getString(at));
        }
        else if (point.optString(key, null) != null)
        {
            values.add(point.getString(key));
        }

        return values;
    }

    /** A setter, which may refuse its value by throwing. */
    private interface Setter<T, E extends Exception>
    {
        void set(T value) throws E;
    }

    /** A point's setter, likewise. */
    private interface PointSetter<T, E extends Exception>
    {
        void set(Point at, T value) throws E;
    }

    /** The body of `Layout.fromJSON`. */
    static Layout fromJSON(String config, ViewListener control)
    {
        Layout layout = new Layout(control);
        JSONObject o;
        
        try
        {
            o = new JSONObject(config);
        }
        catch (JSONException e)
        {
            layout.invalidate(
                I18n.f("autolayout.errorJsonParsing")
            );
            return layout;
        }
               
        ConfigurationFile file = new ConfigurationFile(layout, control, o);
        if (file.readSettings())
        {
            file.readPoints();
            file.readEdges();
            file.readTimetable();
            file.resolve();
        }
        layout.standingTrains().reindexBlocks();

        return layout;
    }

    /** The readers fromJSON runs in turn, and what they defer until every point exists. */
    private static final class ConfigurationFile
    {
        private final Layout layout;
        private final ViewListener control;
        private final JSONObject o;
        private final List<String> locomotives = new LinkedList<>();
        private JSONArray points;
        private JSONArray edges;
        private Integer defaultLocSpeed;

        // Each point's restrictions by name, until every point exists.
        private final java.util.Map<String, List<String>> blockersByPoint = new java.util.LinkedHashMap<>();

        // Arrival sides, applied after the trains are placed: setLocomotive drops the side.
        private final java.util.Map<String, String> arrivalSideByPoint = new java.util.LinkedHashMap<>();

        // The roads, likewise.
        private final java.util.Map<String, Object> arrivalRoadByPoint = new java.util.LinkedHashMap<>();

        // Trains placed off a station, warned about once every copy is read.
        private final List<String[]> placedOffAStation = new ArrayList<>();

        // One log line per station and maximum (OB-362).
        private final Set<String> maximumsSaid = new HashSet<>();

        ConfigurationFile(Layout layout, ViewListener control, JSONObject o)
        {
            this.layout = layout;
            this.control = control;
            this.o = o;
            this.points = null;
            this.edges = null;
            this.defaultLocSpeed = null;
        }

        /** An optional value; where `get` cannot read it or `set` refuses it, invalidates the layout: false. */
        private <T> boolean read(JSONObject json, String key, java.util.function.BiFunction<JSONObject, String, T> get,
            Setter<T, ?> set, String invalid)
        {
            if (!json.has(key)) return true;

            try
            {
                set.set(get.apply(json, key));
                return true;
            }
            catch (Exception e)
            {
                layout.invalidate(invalid);
                return false;
            }
        }

        /** An optional value of this type, or null; another type invalidates the layout. */
        private <T> T typed(JSONObject json, String key, Class<T> type, String invalidKey, Object... args)
        {
            if (!json.has(key)) return null;
            if (type.isInstance(json.get(key))) return type.cast(json.get(key));

            layout.invalidate(I18n.f(invalidKey, args));
            return null;
        }

        /** A whole number of at least 0, `absent` without the key, or null where refused. */
        private Integer count(JSONObject json, String key, Integer absent, String invalidKey, String whose)
        {
            if (!json.has(key)) return absent;
            Integer n = typed(json, key, Integer.class, invalidKey, whose);
            if (n == null || n >= 0) return n;

            layout.invalidate(I18n.f(invalidKey, whose));
            return null;
        }

        /** One optional setting of a point, `typed`; a setter that throws invalidates the layout with the failure. */
        private <T> void readSetting(JSONObject point, String key, Class<T> type, String invalidKey,
            PointSetter<T, ?> set)
        {
            T value = typed(point, key, type, invalidKey, point.toString());
            if (value == null) return;

            try
            {
                set.set(layout.getPoint(point.getString("name")), value);
            }
            catch (Exception e)
            {
                layout.invalidate(I18n.f("autolayout.errorSettingValueFailed", point.toString(), e.getMessage()));
            }
        }

        /** False where a setting refused the file. */
        boolean readSettings()
        {
            Integer minDelay;
            Integer maxDelay;
            try
            {
                points = o.getJSONArray("points");
                edges = o.getJSONArray("edges");
                minDelay  = o.getInt("minDelay");
                maxDelay  = o.getInt("maxDelay");
                defaultLocSpeed  = o.getInt("defaultLocSpeed");
            }
            catch (JSONException e)
            {
                layout.invalidate(
                    I18n.f("autolayout.errorMissingOrInvalidKeys")
                );
                return false;
            }

            try
            {
                layout.setDefaultLocSpeed(defaultLocSpeed);
                // From 0, so the file's pair is judged alone.
                layout.setMinDelay(0);
                layout.setMaxDelay(maxDelay);
                layout.setMinDelay(minDelay);
                layout.setTurnOffFunctionsOnArrival(o.has("turnOffFunctionsOnArrival") && o.getBoolean("turnOffFunctionsOnArrival"));

                // Absent, the model's default routing stays.
                if (o.has("pathPreference"))
                {
                    try
                    {
                        layout.setPathPreference(Layout.PathPreference.valueOf(o.getString("pathPreference")));
                    }
                    catch (IllegalArgumentException | JSONException e)
                    {
                        // A newer version's choice keeps the default, rather than refusing the railway.
                    }
                }
            
                layout.setTurnOnFunctionsOnDeparture(o.has("turnOnFunctionsOnDeparture")
                    ? o.getBoolean("turnOnFunctionsOnDeparture") : Layout.DEFAULT_FUNCTIONS_ON_DEPARTURE);
            }
            catch (Exception e)
            {
                layout.invalidate(
                    I18n.f("autolayout.errorGenericWithMessage", e.getMessage())
                );
                return false;   
            }
                
            if (!read(o, "preArrivalSpeedReduction", JSONObject::getDouble, layout::setPreArrivalSpeedReduction,
                    I18n.f("autolayout.errorPreArrivalSpeedReductionInvalid"))
                || !read(o, "maxLatency", JSONObject::getInt, layout::setMaxLatency,
                    I18n.f("autolayout.errorMaxLatencyInvalid"))
                || !read(o, "maxActiveTrains", JSONObject::getInt, most ->
                {
                    if (most < 0) control.logf("autolayout.warnMaxActiveTrainsNegative", most);
                    layout.setMaxActiveTrains(Math.max(most, 0));
                    if (most > 0) control.logf("autolayout.infoSetMaxActiveTrains", most);
                }, I18n.f("autolayout.errorMaxActiveTrainsNotANumber"))
                || !read(o, "maxLocInactiveSeconds", JSONObject::getInt, seconds ->
                {
                    layout.setMaxLocInactiveSeconds(seconds);
                    if (seconds > 0) control.logf("autolayout.infoYieldToInactiveTrains", seconds);
                }, I18n.f("autolayout.errorMaxLocInactiveSecondsInvalid")))
            {
                return false;
            }
        
            // Every train told whether it is paused (FR-117): the pause lives on the locomotive.
            java.util.Set<String> pausedNames = new java.util.HashSet<>();

            JSONArray pausedList = o.optJSONArray(Layout.PAUSED_LOCOMOTIVES);

            for (int i = 0; pausedList != null && i < pausedList.length(); i++)
            {
                Object name = pausedList.opt(i);

                if (name instanceof String) pausedNames.add((String) name);
            }

            List<String> nowPaused = new ArrayList<>();

            for (Locomotive l : control.getLocomotives())
            {
                if (l == null || l.getName() == null) continue;

                boolean paused = pausedNames.contains(l.getName());

                l.setAutonomyPaused(paused);

                if (paused) nowPaused.add(l.getName());
            }

            if (!nowPaused.isEmpty())
            {
                Collections.sort(nowPaused);

                control.logf("autolayout.infoPausedLocomotives", String.join(", ", nowPaused));
            }
            return read(o, "atomicRoutes", JSONObject::getBoolean, atomic ->
            {
                layout.setAtomicRoutes(atomic);
                if (!atomic) control.logf("autolayout.infoAtomicRoutesDisabled");
            }, I18n.f("autolayout.errorAtomicRoutesInvalid"));
        }

        /** Every point, then the warnings that need all of a square's copies. */
        void readPoints()
        {
            points.forEach(pnt -> readPoint((JSONObject) pnt));
            // Not for a barred copy of a station, where a turned train can stand.
            for (String[] placed : placedOffAStation)
            {
                Point on = layout.getPoint(placed[1]);

                if (on != null && (layout.journeys().isABarredCopyOfAStation(on) || layout.journeys().startableTwinOf(on) != null)) continue;

                control.logf("autolayout.warnLocomotivePlacedOnNonStation", placed[0]);
            }
        }

        /** The locomotives a list in `holder` names, any the database lacks logged and left out. */
        private Set<Locomotive> listed(JSONObject holder, JSONObject point)
        {
            Set<Locomotive> out = new HashSet<>();
            JSONArray locs = holder.optJSONArray("excludedLocs");
            for (int at = 0; locs != null && at < locs.length(); at++)
            {
                try
                {
                    String locName = (String) locs.get(at);
                    // Named in the log when dropped (OB-349).
                    Locomotive excluded = control.getLocByName(locName);
                    if (excluded != null) out.add(excluded);
                    else control.logf("autolayout.warnExcludedLocomotiveNotInDatabase", locName);
                }
                catch (Exception e)
                {
                    layout.invalidate(
                        I18n.f("autolayout.errorInvalidExcludedLocomotive", point.toString(), e.getMessage()));
                }
            }
            return out;
        }

        /** One cell of the cells per side (FR-260), in the list's own keys; none is All. */
        private Point.Allowed cell(JSONObject cell, JSONObject point)
        {
            if (cell == null) return Point.Allowed.ALL;
            return new Point.Allowed(listed(cell, point),
                Point.ALLOW_ONLY_LISTED.equals(cell.optString(Point.EXCLUDED_LOCS_MODE, null)));
        }

        /** A point's guards, each accessory created where the program has none yet (D380); one it cannot read is logged and left out. */
        private List<String> guards(JSONObject point, String key) throws Exception
        {
            List<String> names = new ArrayList<>();
            for (String name : oneOrMany(point, key))
            {
                try
                {
                    Edge.validateConfigCommand(name, Accessory.accessorySetting.GREEN.toString(), control);
                    names.add(name);
                }
                catch (Exception e)
                {
                    control.logf("autolayout.errorEdgeAccessoryCouldNotBeAdded", name, e.getMessage());
                }
            }
            return names;
        }

        private void readPoint(JSONObject point)
        {
            String s88 = null;
            if (point.has("s88"))
            {
                if (point.get("s88") instanceof Integer)
                {
                    s88 = Integer.toString(point.getInt("s88"));

                    if (!control.isFeedbackSet(s88))
                    {
                        control.logf(
                            "autolayout.warnFeedbackDoesNotExistInCs2Layout",
                            s88
                        );
                        control.newFeedback(point.getInt("s88"), null);
                    }
                }
                else if (!point.isNull("s88"))
                {
                    layout.invalidate(
                        I18n.f("autolayout.errorS88NotValidInteger", point.toString())
                    );
                }
            }
            Integer x = typed(point, "x", Integer.class, "autolayout.errorNotValidInteger", "x", point.toString());
            Integer y = typed(point, "y", Integer.class, "autolayout.errorNotValidInteger", "y", point.toString());
            try 
            {
                // A missing "station" defaults like every other optional field.
                layout.createPoint(point.getString("name"), point.optBoolean("station", false), s88);

                // The piece of track this Point is part of; absent, it stands alone.
                if (point.has("block"))
                {
                    layout.getPoint(point.getString("name")).setBlock(point.optString("block", null));
                }

                // The square it is a copy of, which a rebuild carries a train by.
                if (point.has("square"))
                {
                    layout.getPoint(point.getString("name")).setSquare(point.optString("square", null));
                }

                // Signals thrown to red while this platform is claimed.
                if (point.has("protectingSignal"))
                {
                    layout.getPoint(point.getString("name")).setProtectingSignals(guards(point, "protectingSignal"));
                }

                // The entry guard (FR-096), read in the same two shapes.
                if (point.has("entrySignal"))
                {
                    layout.getPoint(point.getString("name")).setEntrySignals(guards(point, "entrySignal"));
                }

                // Where the tail is, applied after the trains are placed.
                if (point.has("arrivedFrom"))
                {
                    arrivalSideByPoint.put(point.getString("name"),
                        point.optString("arrivedFrom", null));
                }

                if (point.has("arrivedAlong"))
                {
                    arrivalRoadByPoint.put(point.getString("name"), point.get("arrivedAlong"));
                }

                if (point.has("blockedBy"))
                {
                    // Points whose occupancy blocks this station (FR-001), resolved after the loop.
                    blockersByPoint.put(point.getString("name"), oneOrMany(point, "blockedBy"));
                }

                if (point.has("home"))
                {
                    // An unknown home is reported and dropped, not refused.
                    String named = point.optString("home", null);

                    if (named != null && !named.trim().isEmpty())
                    {
                        Locomotive home = control.getLocByName(named);

                        if (home == null)
                        {
                            control.logf("autolayout.warnHomeLocomotiveNotInDatabase", named,
                                point.getString("name"));
                        }

                        Point homeAt = layout.getPoint(point.getString("name"));

                        // Taken as written: the home is the square, on the copy AutonomyBuilder.homeCopy chose.
                        homeAt.setHomeLoc(home);

                        // And whether it was set facing this copy's way (OB-282).
                        if (homeAt != null && home != null)
                        {
                            homeAt.setHomeFacingFixed(point.optBoolean("homeFacingFixed", false));
                        }
                    }
                }

                // Which way a train on this copy points, on a split square (OB-282).
                if (point.has("copyFacing") && layout.getPoint(point.getString("name")) != null)
                {
                    layout.getPoint(point.getString("name")).setCopyFacing(point.optString("copyFacing", null));
                }
                // Only a boolean false: anything else, or nothing, is a station trips may run through (FR-111).
                if (Boolean.FALSE.equals(point.opt(Point.RUN_THROUGH)))
                {
                    layout.getPoint(point.getString("name")).setStopOnly(true);
                }

                if (point.has("excludedLocs") && point.get("excludedLocs") instanceof JSONArray)
                {
                    layout.getPoint(point.getString("name")).setExcludedLocs(listed(point, point));
                }

                // The list's mode (FR-121): the locomotives allowed rather than the ones kept out
                if (point.has(Point.EXCLUDED_LOCS_MODE) && layout.getPoint(point.getString("name")) != null)
                {
                    layout.getPoint(point.getString("name")).setAllowOnlyListed(
                        Point.ALLOW_ONLY_LISTED.equals(point.optString(Point.EXCLUDED_LOCS_MODE, null)));
                }
                Integer longest = count(point, "maxTrainLength", 0, "autolayout.errorMaxTrainLengthInvalid",
                    point.getString("name"));

                if (longest != null)
                {
                    layout.getPoint(point.getString("name")).setMaxTrainLength(longest);

                    String place = Layout.placeNameOf(layout.getPoint(point.getString("name")));

                    if (longest > 0 && maximumsSaid.add(place + "\u0000" + longest))
                    {
                        control.logf("autolayout.infoSetMaxTrainLength", longest, place);
                    }
                }
                if (x != null && y != null)
                {
                    layout.getPoint(point.getString("name")).setX(x);
                    layout.getPoint(point.getString("name")).setY(y);
                }
                readSetting(point, "terminus", Boolean.class, "autolayout.errorTerminusInvalidValue",
                    Point::setTerminus);
                readSetting(point, "active", Boolean.class, "autolayout.errorActiveInvalidValue", Point::setActive);
                readSetting(point, "autoDestination", Boolean.class, "autolayout.errorAutoDestinationInvalidValue",
                    Point::setAutoDestination);
                readSetting(point, "reversing", Boolean.class, "autolayout.errorReversingInvalidValue",
                    Point::setReversing);
                // This copy's row of the square's cells per side (FR-260)
                JSONObject bySide = point.optJSONObject(Point.TRAINS_BY_SIDE);
                String arrival = point.optString(Point.ARRIVAL_SIDE, null);
                JSONObject row = bySide == null || arrival == null ? null : bySide.optJSONObject(arrival);
                if (bySide != null)
                {
                    layout.getPoint(point.getString("name")).setCellsBySide(bySide, arrival,
                        row == null ? null : cell(row.optJSONObject(Point.STOP), point),
                        row == null ? null : cell(row.optJSONObject(Point.THROUGH), point));
                }
                readSetting(point, "speedMultiplier", Number.class, "autolayout.errorSpeedMultiplierInvalidValue",
                    (at, n) -> at.setSpeedMultiplier(n.doubleValue()));
                readSetting(point, "priority", Integer.class, "autolayout.errorPriorityInvalidValue",
                    Point::setPriority);
            } 
            catch (Exception ex)
            {
                control.log(ex);
                layout.invalidate(
                    I18n.f("autolayout.errorPointErrorWithMessage", point.toString(), ex.getMessage())
                );
                return;
            }
            placeLocomotive(point);
        }

        private void placeLocomotive(JSONObject point)
        {
            if (point.has("loc") && !point.isNull("loc"))
            {
                if (point.get("loc") instanceof JSONObject)
                {
                    JSONObject locInfo = point.getJSONObject("loc");
                    if (locInfo.has("name") && locInfo.get("name") instanceof String)
                    {
                        String loc = locInfo.getString("name");

                        if (control.getLocByName(loc) != null)
                        {
                            Locomotive l = control.getLocByName(loc);

                            Integer length = count(locInfo, "trainLength", null, "autolayout.errorTrainLengthInvalid",
                                loc);

                            if (length != null)
                            {
                                l.setTrainLength(length);
                                control.logf("autolayout.infoSetTrainLength", length, loc);
                            }
                            // Absent keeps the live length (MT-233); 0 clears it.

                            Boolean reversible = typed(locInfo, "reversible", Boolean.class,
                                "autolayout.errorLocomotiveReversibleInvalid", loc);

                            if (reversible != null) l.setReversible(reversible);
                            if (Boolean.TRUE.equals(reversible))
                            {
                                control.logf("autolayout.infoLocomotiveFlaggedReversible", loc);
                            }
                            // Absent keeps the live flag: read as false, a reversible EMU would be refused a terminus.

                            // Warned after the loop, once the square's other copies are read.
                            if (!point.optBoolean("station", false))
                            {
                                placedOffAStation.add(new String[] {loc, point.getString("name")});
                            }

                            // De-conflict with other multi-units, before it is put down, as a placement does.
                            layout.clearMultiUnitConflictsWith(l);

                            Point placeOn = layout.getPoint(point.getString("name"));

                            // And with anything on the same square, or every load reinstates two trains on one track.
                            layout.standingTrains().clearBlockExcept(placeOn);

                            placeOn.setLocomotive(l);
                            // Not reset: a function set in the locomotive window survives.

                            read(locInfo, "speed", JSONObject::getInt, speed ->
                            {
                                if (speed > 0 && speed <= 100) l.setPreferredSpeed(speed);
                            }, I18n.f("autolayout.errorSpeedInvalidValue", loc));

                            read(locInfo, "departureFunc", JSONObject::getInt, l::setDepartureFunc,
                                I18n.f("autolayout.errorDepartureFuncInvalidValue", loc));

                            layout.applyDefaultLocCallbacks(l);

                            // Not reset, as for departureFunc above.

                            read(locInfo, "arrivalFunc", JSONObject::getInt, l::setArrivalFunc,
                                I18n.f("autolayout.errorArrivalFuncInvalidValue", loc));

                            if (l.getPreferredSpeed() == 0)
                            {
                                l.setPreferredSpeed(defaultLocSpeed);
                                control.logf(
                                    "autolayout.warnLocomotiveDefaultSpeedApplied",
                                    loc,
                                    defaultLocSpeed
                                );
                            }

                            if (locomotives.contains(loc))
                            {
                                layout.invalidate(
                                    I18n.f("autolayout.errorDuplicateLocomotive", loc.toString(), point.getString("name"))
                                );
                            }
                            else
                            {
                                locomotives.add(loc);
                            }
                        }
                        else
                        {
                            // Dropped and named, not refused (Adam: "drop the train and keep the rest.") (OB-349).
                            control.logf("autolayout.warnPlacedLocomotiveNotInDatabase", loc,
                                point.getString("name"));
                        }
                    }
                    else
                    {
                        layout.invalidate(
                            I18n.f("autolayout.errorLocomotiveConfigMissingName", point.getString("name"))
                        );
                    }
                }
                else
                {
                    control.logf(
                        "autolayout.warnInvalidLocValue",
                        point.get("loc").toString()
                    );
                }
            }
        }

        /** The lock edges once every edge exists. */
        void readEdges()
        {
            edges.forEach(edg -> readEdge((JSONObject) edg));
            edges.forEach(edg -> readLockEdges((JSONObject) edg));
        }

        private void readEdge(JSONObject edge)
        {
            try 
            {
                String start = edge.getString("start");
                String end = edge.getString("end");

                if (edge.has("commands") && !edge.isNull("commands"))
                {
                    JSONArray commands = edge.getJSONArray("commands");

                    commands.forEach((cmd) ->
                    {
                        JSONObject command = (JSONObject) cmd;
                        
                        if (command.has("acc") && !command.isNull("acc"))
                        {
                            String accessory = command.getString("acc");
                            if (null == control.getAccessoryByName(accessory))
                            {
                                // This ADDS the accessory: failing, the edge can never be actuated, so it is fatal.
                                try
                                {
                                    Edge.validateConfigCommand(accessory, Accessory.accessorySetting.GREEN.toString(), control);
                                }
                                catch (Exception e)
                                {
                                    // Unchecked inside forEach; the outer catch makes it the message.
                                    throw new RuntimeException(
                                        I18n.f("autolayout.errorEdgeAccessoryCouldNotBeAdded", accessory, e.getMessage())
                                    );
                                }
                            }
                        }
                        else
                        {
                            layout.invalidate(
                                I18n.f("autolayout.errorEdgeMissingAccessoryDefinition", start, end, command.toString())
                            );
                        }

                        if (command.has("state") && !command.isNull("state"))
                        {            
                            String action = command.getString("state");

                            if (null == Accessory.stringToAccessorySetting(action))
                            {
                                layout.invalidate(
                                    I18n.f("autolayout.errorEdgeInvalidAction", start, end, command.toString())
                                );
                            }
                        }
                        else
                        {
                            layout.invalidate(
                                I18n.f("autolayout.errorEdgeMissingState", start, end, command.toString())
                            );
                        }
                    });
                }
                
                Edge e = layout.createEdge(start, end); 
                
                if (edge.has("commands") && !edge.isNull("commands"))
                {
                    JSONArray commands = edge.getJSONArray("commands");
                    commands.forEach((cmd) -> 
                    {
                        JSONObject command = (JSONObject) cmd;
                        accessorySetting setting = Accessory.stringToAccessorySetting(command.getString("state"));
                        String acc = command.getString("acc");

                        // A state that did not parse was refused above; storing it would leave a null setting.
                        if (setting != null) e.addConfigCommand(acc, setting);
                    });                    
                }            
                
                // The room after the last switch; an older file may lack it.
                if (edge.has("roomAtTheEnd") && edge.get("roomAtTheEnd") instanceof Integer)
                {
                    e.setRoomAtTheEnd(edge.getInt("roomAtTheEnd"));
                }

                // The side the track comes in by (OB-182); missing, readers use the geometry.
                if (edge.has("entrySide") && edge.get("entrySide") instanceof String)
                {
                    e.setEntrySide(edge.getString("entrySide"));
                }

                // Where this edge runs, place by place (OB-207); missing, the covered-track sweep uses the whole edge.
                if (edge.has("places") && edge.get("places") instanceof JSONArray)
                {
                    List<String> ids = new LinkedList<>();

                    List<Integer> spans = new LinkedList<>();

                    List<String> answered = new LinkedList<>();

                    // What Mass Assign asks a length for, place by place (OB-297).
                    java.util.Map<String, String> asked = new java.util.LinkedHashMap<>();

                    JSONArray places = edge.getJSONArray("places");

                    // All or none, as they are read by position: a bad one falls back to the whole edge.
                    boolean whole = true;

                    for (int at = 0; at < places.length(); at++)
                    {
                        JSONObject place = places.optJSONObject(at);

                        if (place == null || !place.has("at"))
                        {
                            whole = false;

                            break;
                        }

                        ids.add(place.getString("at"));

                        spans.add(Math.max(0, place.optInt("length", 0)));

                        if (place.optBoolean("answered", false)) answered.add(place.getString("at"));

                        if (place.optBoolean("neverSet", false)) e.neverSet.add(place.getString("at"));
                        if (place.has("toMeasure")) asked.put(place.getString("at"), place.getString("toMeasure"));
                    }

                    if (whole)
                    {
                        e.setPlaces(ids, spans);

                        e.setAnsweredPlaces(answered);

                        if (edge.optBoolean("lengthsAsked", false)) e.setPiecesToMeasure(asked);
                    }
                    else
                    {
                        control.logf("autolayout.warnEdgePlacesIncomplete", e.getName());
                    }
                }

                Integer length = count(edge, "length", 0, "autolayout.errorEdgeLengthInvalid", e.getName());

                if (length != null) e.setLength(length);
                if (length != null && length > 0 && control.isDebug())
                {
                    control.logf("autolayout.infoSetEdgeLength", length, e.getName());
                }
            } 
            catch (Exception ex)
            {
                layout.invalidate(
                    I18n.f("autolayout.errorInvalidEdgeWithMessage", edge.toString(), ex.getMessage())
                );
            }
        }

        private void readLockEdges(JSONObject edge)
        {
            try 
            { 
                String start = edge.getString("start");
                String end = edge.getString("end");  
                
                if (layout.getEdge(start, end) != null && edge.has("lockedges"))
                {
                    edge.getJSONArray("lockedges").forEach(lckedg -> {
                        JSONObject lockEdge = (JSONObject) lckedg;

                        if (layout.getEdge(lockEdge.getString("start"), lockEdge.getString("end")) == null)
                        {
                            // Dropped, and said loudly (Adam: "drop the lock edge with a loud log line too."): a
                            // misspelt lock may let two trains onto one piece of metal.  The other locks still apply.
                            control.logf("autolayout.warnLockEdgeNotInGraph", start + " -> " + end,
                                lockEdge.getString("start") + " -> " + lockEdge.getString("end"));
                        }
                        else
                        {
                            layout.getEdge(start, end).addLockEdge(
                                layout.getEdge(lockEdge.getString("start"), lockEdge.getString("end"))
                            );
                        }
                    });
                }
            } 
            catch (JSONException | ClassCastException ex)
            {
                layout.invalidate(
                    I18n.f("autolayout.errorLockEdgeGeneric", edge.toString())
                );
            }
        }

        /** And the routes to activate. */
        void readTimetable()
        {
            try
            {
                JSONArray timetable = o.getJSONArray("timetable");
                List<TimetablePath> timetableList = new LinkedList<>();
            
                for (Object tt : timetable)
                {
                    // Each entry on its own: a stale one must not discard the whole timetable.
                    try
                    {
                        timetableList.add(TimetablePath.fromJSON(tt.toString(), control, layout));
                    }
                    catch (Exception entry)
                    {
                        control.logf("autolayout.warnTimetableEntry", entry.getMessage());
                    }
                }
            
                layout.setTimetable(timetableList);

                // After setTimetable, which clears it.
                layout.timetableSequential = o.optBoolean("timetableSequential", false);
            }
            catch (Exception e)
            {
                control.logf(
                    "autolayout.warnTimetable",
                    e.getMessage()
                );
            }
        
            if (o.has("activateRoutes"))
            {
                layout.setActivateRoutes(o.optBoolean("activateRoutes", false));
            }
        
            if (o.has("activateRouteIDs"))
            {
                JSONArray arr = o.optJSONArray("activateRouteIDs");
                List<Integer> ids = new ArrayList<>();

                try
                {
                    if (arr != null)
                    {
                        for (int i = 0; i < arr.length(); i++)
                        {
                            ids.add(arr.getInt(i));
                        }   
                    }
                }
                catch (Exception e)
                {
                    control.logf(
                        "autolayout.warnRouteConfig",
                        "activateRouteIDs",
                        e.getMessage()
                    );
                }
            
                layout.setActivateRouteIDs(ids);
            }
        }

        /** What waits for every point: trains to run, restrictions, arrival sides and roads, homes. */
        void resolve()
        {
            /*if (locomotives.isEmpty())
            {
                control.log("Auto layout error: No locomotives placed.");
                layout.invalidate();
            }*/
        
            List<Locomotive> locsToRun = new LinkedList<>();

            for (String s : locomotives)
            {
                // A name that no longer resolves is skipped: a null would NPE in checkForSlowerLoc.
                Locomotive loc = control.getLocByName(s);

                if (loc != null)
                {
                    locsToRun.add(loc);
                }
                else
                {
                    // Said out loud: dropped in silence, the train would simply never move.
                    control.logf("autolayout.warnRunLocomotiveNotInDatabase", s);
                }
            }

            layout.setLocomotivesToRun(locsToRun);

            // The FR-001 restrictions; a name matching no point is logged and dropped, not refused.
            for (java.util.Map.Entry<String, List<String>> entry : blockersByPoint.entrySet())
            {
                Point held = layout.getPoint(entry.getKey());

                if (held == null) continue;

                List<Point> watching = new ArrayList<>();

                for (String name : entry.getValue())
                {
                    Point watched = layout.getPoint(name);

                    if (watched == null)
                    {
                        control.logf("autolayout.warnBlockingPointNotFound", name, entry.getKey());
                        continue;
                    }

                    watching.add(watched);
                }

                held.setBlockedBy(watching);
            }

            // The arrival sides, now every train stands where the file says; an unknown name is dropped silently.
            for (java.util.Map.Entry<String, String> entry : arrivalSideByPoint.entrySet())
            {
                Point landed = layout.getPoint(entry.getKey());

                // Only onto a square whose placement was honored, or the next train to reserve it inherits the tail.
                if (landed != null && landed.getCurrentLocomotive() != null) landed.setArrivedFrom(entry.getValue());
            }

            // And the roads, likewise; a road naming a missing edge keeps the part after it (see roadNamed).
            for (java.util.Map.Entry<String, Object> entry : arrivalRoadByPoint.entrySet())
            {
                Point landed = layout.getPoint(entry.getKey());

                if (landed != null && landed.getCurrentLocomotive() != null)
                {
                    landed.setArrivedAlong(layout.standingTrains().roadNamed(entry.getValue()));
                }
            }

            // Only now can an honored home be told from one whose locomotive is unread.
            layout.rebuildHomeStations();
        }
    }
}
