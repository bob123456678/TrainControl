package org.traincontrol.automationui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;

/**
 * The autonomy editor's setup for a program (FR-327): the settings Station Settings and the Autonomy tab show, read and
 * written through the session the editor uses, so the editor shows a change when it next opens.  Get one from
 * `MarklinControlStation.getAutonomySetup()`.
 *
 * Reading never refuses.  A write, and `save`, throw `IllegalStateException` with the editor's own sentence while the
 * editor is open or a run holds the setup, and `IllegalArgumentException` with the editor's message for a bad value or
 * an unknown station or locomotive.  Nothing reaches the disk until `save`.
 */
public final class AutonomySetup
{
    /** What the facade asks of the program around it: the window's answers, or a station's alone without one. */
    public interface Host
    {
        /** Whether the autonomy editor is open or on its way. */
        boolean editorOpen();

        /** Whether a run (autonomy, a route, Return Home) holds the setup. */
        boolean running();

        /** Why Atomic Routes may not be switched off, or null; always null without a window, which has no such check. */
        String whyNonAtomicRoutesAreRefused();

        /** Whether the locomotive database has a locomotive of this name. */
        boolean isLocomotive(String name);

        /** Whether the railway is simulated. */
        boolean simulating();

        /** Called after a save: the window rebuilds the running railway from the setup. */
        void saved();
    }

    private static final Layout DEFAULTS = Layout.forSettings();

    private final AutonomySession session;
    private final Host host;

    /**
     * A setup over an open session.
     * @param session the session the editor uses, or one opened on the layout folder
     * @param host the program's answers
     */
    public AutonomySetup(AutonomySession session, Host host)
    {
        this.session = session;
        this.host = host;
    }

    /** Refuses a write while the editor is open or a run holds the setup, with the editor's sentence. */
    private void editable()
    {
        if (host.editorOpen()) throw new IllegalStateException(I18n.t("autosetup.ui.menuEditorOpen"));
        if (host.running()) throw new IllegalStateException(I18n.t("ui.main.errorNoEditsWhileRunning"));
    }

    /**
     * The names of every named square, sorted, as the editor shows them.
     * @return the names
     */
    public List<String> getStationNames()
    {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (TileKey tile : session.getStore().getNamedTiles()) names.add(session.getStore().getPointName(tile).trim());
        return new ArrayList<>(names);
    }

    /**
     * One station, by the name the editor shows, trimmed, case ignored.
     * @param name the station's name
     * @return the station
     * @throws IllegalArgumentException where no square has this name, or two have
     */
    public Station station(String name)
    {
        return new Station(find(name));
    }

    private TileKey find(String name)
    {
        String wanted = name == null ? "" : name.trim();
        TileKey found = null;

        for (TileKey tile : session.getStore().getNamedTiles())
        {
            String named = session.getStore().getPointName(tile);
            if (named == null || !named.trim().equalsIgnoreCase(wanted)) continue;
            if (found != null) throw new IllegalArgumentException(I18n.f("autosetup.api.errorTwoStationsOneName", wanted,
                where(found), where(tile)));
            found = tile;
        }

        if (found == null) throw new IllegalArgumentException(I18n.f("autosetup.api.errorNoSuchStation", wanted));
        return found;
    }

    private static String where(TileKey tile)
    {
        return tile.getPage() + " " + tile.getX() + "," + tile.getY();
    }

    private void knownLocomotives(Collection<String> names)
    {
        for (String name : names)
        {
            if (!host.isLocomotive(name)) throw new IllegalArgumentException(I18n.f("route.ui.frameNoSuchLocomotive", name));
        }
    }

    /** One station's Station Settings rows; each setter refuses as the class says. */
    public final class Station
    {
        private final TileKey tile;

        private Station(TileKey tile)
        {
            this.tile = tile;
        }

        /** @return the name the editor shows */
        public String getName()
        {
            return session.getStore().getPointName(tile);
        }

        /** @return whether trains may stop here */
        public boolean getStops()
        {
            return StationBoxes.of(session, tile).stops;
        }

        /** @return whether trains may run through */
        public boolean getRunsThrough()
        {
            return StationBoxes.of(session, tile).runsThrough;
        }

        /** @return whether trains stop here and none runs through */
        public boolean isStopOnly()
        {
            return session.isStopOnly(tile);
        }

        /**
         * Sets the two boxes: both a station, only `stops` stop only, only `runsThrough` pass through.
         * @param stops trains may stop here
         * @param runsThrough trains may run through
         */
        public void setStopsAndRunsThrough(boolean stops, boolean runsThrough)
        {
            editable();
            session.setStopsAndRunsThrough(tile, stops, runsThrough);
        }

        /** @return the preset these settings match, or null */
        public StationPreset getPreset()
        {
            return StationPreset.matching(session, tile);
        }

        /** @param preset Station, Terminus, Parking, Reversing or Off, as the window's buttons set it */
        public void setPreset(StationPreset preset)
        {
            editable();
            session.applyPreset(tile, preset);
        }

        /** @return whether full autonomy may choose this station */
        public boolean isAutoDestination()
        {
            return session.isAutoDestination(tile);
        }

        /** @param on whether full autonomy may choose this station */
        public void setAutoDestination(boolean on)
        {
            editable();
            session.setAutoDestination(tile, on);
        }

        /** @return whether trains may change direction here */
        public boolean getMayTurn()
        {
            return session.isTurnAround(tile) && !session.isMustTurnAround(tile);
        }

        /** @return whether trains must change direction here */
        public boolean getMustTurn()
        {
            return session.isMustTurnAround(tile);
        }

        /**
         * Sets Changing direction.
         * @param may trains may change direction here
         * @param must trains must change direction here
         */
        public void setTurning(boolean may, boolean must)
        {
            editable();
            session.setTurning(tile, may, must);
        }

        private int number(String key)
        {
            Object value = session.getPointProperty(tile, key);
            return value instanceof Number ? ((Number) value).intValue() : 0;
        }

        private void setNumber(String key, int value)
        {
            editable();
            String refused = session.setPointNumber(tile, key, value, 0);
            if (refused != null) throw new IllegalArgumentException(refused);
        }

        /** @return the maximum train length, 0 for any */
        public int getMaxTrainLength()
        {
            return number("maxTrainLength");
        }

        /** @param length the maximum train length, 0 for any; a negative one is refused */
        public void setMaxTrainLength(int length)
        {
            setNumber("maxTrainLength", length);
        }

        /** @return the importance, 0 when unset */
        public int getPriority()
        {
            return number("priority");
        }

        /** @param priority the importance, 0 for none */
        public void setPriority(int priority)
        {
            setNumber("priority", priority);
        }

        /** @return the speed into here, in percent of the train's own */
        public int getSpeedPercent()
        {
            return session.getSpeedPercent(tile);
        }

        /** @param percent the speed into here, 1 to 200 percent */
        public void setSpeedPercent(int percent)
        {
            editable();
            String refused = session.setSpeedPercent(tile, percent);
            if (refused != null) throw new IllegalArgumentException(refused);
        }

        /** @return the home locomotive, or null */
        public String getHome()
        {
            return session.getHome(tile);
        }

        /** @param locomotive the home locomotive, null for none; its home anywhere else is taken away */
        public void setHome(String locomotive)
        {
            editable();
            if (locomotive != null) knownLocomotives(Collections.singleton(locomotive));
            session.setHome(tile, locomotive);
        }

        /** @return which trains the whole station lets in */
        public WhichTrains getWhichTrains()
        {
            return session.getWhichTrains(tile);
        }

        /** @return the station's list of trains */
        public List<String> getTrainList()
        {
            return session.getTrainList(tile);
        }

        /** @return whether the allowed trains differ by side */
        public boolean hasTrainsBySide()
        {
            return session.hasTrainsBySide(tile);
        }

        /**
         * Sets Allowed trains for the whole station.
         * @param which all, all but these, or only these
         * @param names the list, by locomotive name
         */
        public void setAllowedTrains(WhichTrains which, Collection<String> names)
        {
            editable();
            knownLocomotives(names);
            session.setWhichTrains(tile, which, names);
        }

        /**
         * @param side the side trains arrive by
         * @param through running through rather than stopping
         * @return which trains this side lets in
         */
        public WhichTrains getWhichTrains(Side side, boolean through)
        {
            return session.getWhichTrains(tile, side, through);
        }

        /**
         * @param side the side trains arrive by
         * @param through running through rather than stopping
         * @return this side's list of trains
         */
        public List<String> getTrainList(Side side, boolean through)
        {
            return session.getTrainList(tile, side, through);
        }

        /**
         * Sets Allowed trains for one side, stopping or running through.
         * @param side the side trains arrive by
         * @param through running through rather than stopping
         * @param which all, all but these, or only these
         * @param names the list, by locomotive name
         */
        public void setAllowedTrains(Side side, boolean through, WhichTrains which, Collection<String> names)
        {
            editable();
            knownLocomotives(names);
            session.setWhichTrains(tile, side, through, which, names);
        }

        /** @return the sides a train can arrive by */
        public List<Side> getArrivalSides()
        {
            return session.arrivalSides(tile);
        }

        /** @return the sides trains may not arrive by */
        public Set<Side> getBarredArrivals()
        {
            return session.getBarredArrivals(tile);
        }

        /**
         * Sets May arrive from for one side; the last way in cannot be shut.
         * @param side the side
         * @param allowed whether trains may arrive by it
         */
        public void setArrivalAllowed(Side side, boolean allowed)
        {
            editable();
            if (!allowed && !session.getBarredArrivals(tile).contains(side)
                && !session.arrivalsCanBeClosed(tile, Collections.singleton(side)))
            {
                throw new IllegalArgumentException(I18n.f("autosetup.ui.hintOneWayIn",
                    I18n.t("autosetup.ui.side" + side.name())));
            }
            session.setArrivalAllowed(tile, side, allowed);
        }

        /** @return the stations that make this one unavailable while occupied, by name */
        public List<String> getUnavailableWhileOccupied()
        {
            List<String> names = new ArrayList<>();
            for (TileKey each : session.getStore().getBlockingPoints(tile)) names.add(session.getStore().getPointName(each));
            return names;
        }

        /** @param stations the stations that make this one unavailable while occupied, by name; empty for none */
        public void setUnavailableWhileOccupied(Collection<String> stations)
        {
            editable();
            List<TileKey> blockers = new ArrayList<>();
            for (String name : stations) blockers.add(find(name));
            session.getStore().setBlockingPoints(tile, blockers);
        }
    }

    private Object global(String key)
    {
        JSONObject globals = session.activeGlobals();
        return globals == null ? null : globals.opt(key);
    }

    private int globalInt(String key, int fallback)
    {
        Object stored = global(key);
        return stored instanceof Number ? ((Number) stored).intValue() : fallback;
    }

    private boolean globalFlag(String key, boolean fallback)
    {
        Object stored = global(key);
        return stored instanceof Boolean ? (Boolean) stored : fallback;
    }

    /** A setting the Layout setter took on a scratch Layout, stored in the active configuration. */
    private interface Check
    {
        Object on(Layout layout) throws Exception;
    }

    private void putGlobal(String key, Check check)
    {
        editable();
        Object value;

        try
        {
            value = check.on(Layout.forSettings());
        }
        catch (IllegalArgumentException e)
        {
            throw e;
        }
        catch (Exception e)
        {
            throw new IllegalArgumentException(e.getMessage(), e);
        }

        if (!session.putGlobal(key, value)) throw new IllegalStateException(I18n.t("autosetup.ui.errorNoSetupToEdit"));
    }

    /** @return the least delay between journeys, in seconds */
    public int getMinDelay()
    {
        return globalInt("minDelay", DEFAULTS.getMinDelay());
    }

    /** @param seconds the least delay between journeys; from 0 to the most */
    public void setMinDelay(int seconds)
    {
        putGlobal("minDelay", layout ->
        {
            layout.setMinDelay(0);
            layout.setMaxDelay(getMaxDelay());
            layout.setMinDelay(seconds);
            return seconds;
        });
    }

    /** @return the most delay between journeys, in seconds */
    public int getMaxDelay()
    {
        return globalInt("maxDelay", DEFAULTS.getMaxDelay());
    }

    /** @param seconds the most delay between journeys; at least the least */
    public void setMaxDelay(int seconds)
    {
        putGlobal("maxDelay", layout ->
        {
            layout.setMinDelay(0);
            layout.setMaxDelay(Integer.MAX_VALUE);
            layout.setMinDelay(getMinDelay());
            layout.setMaxDelay(seconds);
            return seconds;
        });
    }

    /** @return the default locomotive speed, in percent */
    public int getDefaultLocSpeed()
    {
        return globalInt("defaultLocSpeed", DEFAULTS.getDefaultLocSpeed());
    }

    /** @param percent the default locomotive speed, 1 to 100 */
    public void setDefaultLocSpeed(int percent)
    {
        putGlobal("defaultLocSpeed", layout -> { layout.setDefaultLocSpeed(percent); return percent; });
    }

    /** @return how much trains slow before arriving, in percent, as the tab shows it */
    public int getPreArrivalSpeedReduction()
    {
        Object stored = global("preArrivalSpeedReduction");
        double factor = stored instanceof Number ? ((Number) stored).doubleValue() : DEFAULTS.getPreArrivalSpeedReduction();
        return (int) Math.round(factor * 100);
    }

    /** @param percent how much trains slow before arriving, 1 to 100 */
    public void setPreArrivalSpeedReduction(int percent)
    {
        putGlobal("preArrivalSpeedReduction", layout ->
        {
            layout.setPreArrivalSpeedReduction(percent / 100.0);
            return percent / 100.0;
        });
    }

    /** @return how many trains may run at once, 0 for no limit */
    public int getMaxActiveTrains()
    {
        return globalInt("maxActiveTrains", DEFAULTS.getMaxActiveTrains());
    }

    /** @param trains how many trains may run at once, 0 for no limit; a negative number keeps the setting */
    public void setMaxActiveTrains(int trains)
    {
        putGlobal("maxActiveTrains", layout ->
        {
            layout.setMaxActiveTrains(getMaxActiveTrains());
            layout.setMaxActiveTrains(trains);
            return layout.getMaxActiveTrains();
        });
    }

    /** @return after how many minutes standing a train is put first, 0 for never */
    public int getPrioritizeAfterMinutes()
    {
        return globalInt("maxLocInactiveSeconds", DEFAULTS.getMaxLocInactiveSeconds()) / 60;
    }

    /** @param minutes after how many minutes standing a train is put first, 0 for never */
    public void setPrioritizeAfterMinutes(int minutes)
    {
        putGlobal("maxLocInactiveSeconds", layout -> { layout.setMaxLocInactiveSeconds(minutes * 60); return minutes * 60; });
    }

    /** @return the routing logic */
    public Layout.PathPreference getPathPreference()
    {
        try
        {
            return Layout.PathPreference.valueOf(String.valueOf(global("pathPreference")));
        }
        catch (IllegalArgumentException e)
        {
            return DEFAULTS.getPathPreference();
        }
    }

    /** @param preference the routing logic */
    public void setPathPreference(Layout.PathPreference preference)
    {
        putGlobal("pathPreference", layout -> preference.name());
    }

    /** @return whether a route holds all its track until it finishes */
    public boolean isAtomicRoutes()
    {
        return globalFlag("atomicRoutes", DEFAULTS.isAtomicRoutes());
    }

    /**
     * Sets Atomic Routes.  Switching it off is checked against unmeasured track and trains without a length only when
     * a window is present (`Host.whyNonAtomicRoutesAreRefused`).
     * @param atomic whether a route holds all its track until it finishes
     */
    public void setAtomicRoutes(boolean atomic)
    {
        editable();
        String why = atomic ? null : host.whyNonAtomicRoutesAreRefused();
        if (why != null) throw new IllegalArgumentException(why);
        putGlobal("atomicRoutes", layout -> atomic);
    }

    /** @return the most network latency allowed, in milliseconds, 0 for no check */
    public int getMaxLatency()
    {
        return globalInt("maxLatency", DEFAULTS.getMaxLatency());
    }

    /** @param milliseconds the most network latency allowed; below 100 turns the check off */
    public void setMaxLatency(int milliseconds)
    {
        putGlobal("maxLatency", layout -> { layout.setMaxLatency(milliseconds); return layout.getMaxLatency(); });
    }

    /** @return whether functions are switched on as a train departs */
    public boolean isTurnOnFunctionsOnDeparture()
    {
        return globalFlag("turnOnFunctionsOnDeparture", DEFAULTS.isTurnOnFunctionsOnDeparture());
    }

    /** @param on whether functions are switched on as a train departs */
    public void setTurnOnFunctionsOnDeparture(boolean on)
    {
        putGlobal("turnOnFunctionsOnDeparture", layout -> on);
    }

    /** @return whether functions are switched off as a train arrives */
    public boolean isTurnOffFunctionsOnArrival()
    {
        return globalFlag("turnOffFunctionsOnArrival", DEFAULTS.isTurnOffFunctionsOnArrival());
    }

    /** @param off whether functions are switched off as a train arrives */
    public void setTurnOffFunctionsOnArrival(boolean off)
    {
        putGlobal("turnOffFunctionsOnArrival", layout -> off);
    }

    /** @return whether the chosen routes are switched as autonomy starts */
    public boolean isActivateRoutes()
    {
        return globalFlag("activateRoutes", DEFAULTS.isActivateRoutes());
    }

    /** @param on whether the chosen routes are switched as autonomy starts */
    public void setActivateRoutes(boolean on)
    {
        putGlobal("activateRoutes", layout -> on);
    }

    /** @return the routes switched as autonomy starts, by id */
    public List<Integer> getActivateRouteIDs()
    {
        List<Integer> ids = new ArrayList<>();
        Object stored = global("activateRouteIDs");
        if (stored instanceof JSONArray) for (Object id : (JSONArray) stored) if (id instanceof Number) ids.add(((Number) id).intValue());
        return ids;
    }

    /** @param ids the routes switched as autonomy starts, by id */
    public void setActivateRouteIDs(List<Integer> ids)
    {
        putGlobal("activateRouteIDs", layout ->
        {
            layout.setActivateRouteIDs(ids);
            return new JSONArray(layout.getActivateRouteIDs());
        });
    }

    /** @return whether the railway is simulated; shown, never chosen, as on the tab */
    public boolean isSimulate()
    {
        return host.simulating();
    }

    /**
     * Writes the setup out as the editor's Save does; in the app the running railway is then rebuilt from it.
     * @return what the save tidied away
     * @throws IOException where the setup could not be written
     */
    public AutonomyCompanionStore.Reconciliation save() throws IOException
    {
        editable();
        AutonomyCompanionStore.Reconciliation tidied = session.save();
        host.saved();
        return tidied;
    }
}
