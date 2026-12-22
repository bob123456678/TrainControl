package org.traincontrol.automationui;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.LayoutFile;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.model.ViewListener;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;

/**
 * The settings Station Settings and the Autonomy tab show, for a program, through the editor's session (FR-327).
 * Reading never refuses; a write or `save` throws `IllegalStateException` while the editor is open or a run holds the
 * setup, and `IllegalArgumentException` for a bad value, each with the editor's sentence.  Only `save` writes the disk,
 * besides what opening the setup saves, as the editor's open does.
 */
public final class AutonomySetup
{
    /** The window's answers, or a station's alone without one. */
    public interface Host
    {
        /** Why a setup edit in progress holds every write, as it holds a run (the window's run gate), or null. */
        String whyAnEditHoldsTheSetup();

        /** Whether a run holds the setup. */
        boolean running();

        /** Why Atomic Routes may not be switched off, or null; null without a window. */
        String whyNonAtomicRoutesAreRefused();

        /** Whether the locomotive database has a locomotive of this name. */
        boolean isLocomotive(String name);

        /** Whether the railway is simulated. */
        boolean simulating();

        /** Before a global is read or written: the window folds what the railway's settings changed since its build. */
        void foldTheRailway();

        /** After a save: the window rebuilds the railway, leaving the locomotives in `placementsEdited` off it. */
        void saved(Set<String> placementsEdited);

        /** The control station, for its accessory list and its log; null where there is none. */
        ViewListener model();

        /** Before a configuration is copied or exported: the window folds its railway into the one it runs. */
        default void captureRunningLayout()
        {
        }
        /** The configuration the window runs, or null; null without a window. */
        default String runningConfiguration()
        {
            return null;
        }
        /** After a rename: the window follows the name of the configuration it runs. */
        default void configurationRenamed(String from, String to)
        {
        }
        /** After a delete leaves the window's railway nothing to save into: the window lets it go. */
        default void configurationDeleted()
        {
        }
        /** After each configuration step: the window shows the configurations as they are now. */
        default void configurationsChanged()
        {
        }
        /** Inside `write`: loads a configuration quietly, as the Autonomy tab's choice; false without a window. */
        default boolean load(String name, boolean imported)
        {
            return false;
        }
        /** Runs a read or write of the session and answers it: with a window, on its event thread (directly when already there). */
        default <T> T write(Supplier<T> task)
        {
            return task.get();
        }
        /** Inside `write`: pauses a train or sets it going as its Is Active tick does; without a window, the setup's record. */
        default void setActive(AutonomySession s, String locomotive, boolean active)
        {
            try
            {
                s.fold().setLocomotivePaused(locomotive, !active);
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
        }
    }

    /** A host with the window open: the setup is the window's own. */
    public interface Window extends Host
    {
        /** The window's session as it is now, built on the event thread where it has none yet; refused where it has none. */
        AutonomySession session();
    }

    private static final Layout DEFAULTS = Layout.forSettings();

    private final Supplier<AutonomySession> sessions;
    private final Host host;

    /** A setup over the open session `sessions` answers at each call, so a held setup follows the window's. */
    public static AutonomySetup over(Supplier<AutonomySession> sessions, Host host)
    {
        return new AutonomySetup(sessions, host);
    }

    private AutonomySetup(Supplier<AutonomySession> sessions, Host host)
    {
        this.sessions = sessions;
        this.host = host;
    }

    /** The session, refused while a setup edit is in progress or a run holds the setup. */
    private AutonomySession editable()
    {
        AutonomySession s = unheld();
        if (host.running()) throw new IllegalStateException(I18n.t("ui.main.errorNoEditsWhileRunning"));
        return s;
    }

    /** The session, refused while a setup edit is in progress; a run does not hold it, as it does not hold Is Active. */
    private AutonomySession unheld()
    {
        String editing = host.whyAnEditHoldsTheSetup();
        if (editing != null) throw new IllegalStateException(editing);
        return sessions.get();
    }

    /** Runs `read` on the session fetched once, where writes run, so an edit made meanwhile cannot change what it walks. */
    private <T> T read(Function<AutonomySession, T> read)
    {
        return host.write(() -> read.apply(sessions.get()));
    }

    /** Runs `write` on the session as `editable` allows it, through `Host.write`, so the check and the write are one step. */
    private <T> T answer(Function<AutonomySession, T> write)
    {
        return host.write(() ->
        {
            AutonomySession s = editable();
            final int before = s.changes.get();
            T answered = write.apply(s);
            s.programWrote |= s.isDirty();
            // Told to the window at the program's save, not by a gesture going on meanwhile (FR-345)
            s.changes.set(before);
            return answered;
        });
    }

    private void edit(Consumer<AutonomySession> write)
    {
        answer(editing ->
        {
            write.accept(editing);
            return null;
        });
    }

    /** Throws a refusal sentence, if any. */
    private static void refuse(String why)
    {
        if (why != null) throw new IllegalArgumentException(why);
    }

    /** @return the names of every named square, sorted, as the editor shows them */
    public List<String> getStationNames()
    {
        return read(s ->
        {
            Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (TileKey tile : s.getStore().getNamedTiles())
            {
                String name = s.getStore().getPointName(tile);
                if (name != null) names.add(name.trim());
            }
            return new ArrayList<>(names);
        });
    }

    /** One station, by name, trimmed, case ignored; refused where no square or two have it. */
    public Station station(String name)
    {
        read(s -> find(s, name));
        return new Station(name);
    }

    private static TileKey find(AutonomySession s, String name)
    {
        String wanted = name == null ? "" : name.trim();
        TileKey found = null;

        for (TileKey tile : s.getStore().getNamedTiles())
        {
            String named = s.getStore().getPointName(tile);
            if (named == null || !named.trim().equalsIgnoreCase(wanted)) continue;
            if (found != null) throw new IllegalArgumentException(I18n.f("autosetup.api.errorTwoStationsOneName", wanted,
                squareName(found), squareName(tile)));
            found = tile;
        }

        if (found == null) throw new IllegalArgumentException(I18n.f("autosetup.api.errorNoSuchStation", wanted));
        return found;
    }

    private static final Pattern SQUARE = Pattern.compile("(.+) (-?\\d+),(-?\\d+)");

    /** A square as the editor's messages show it: "page x,y". */
    private static String squareName(TileKey tile)
    {
        return tile.getPage() + " " + tile.getX() + "," + tile.getY();
    }

    /** The square a program names as `squareName` writes it; refused where the form or the page is unknown. */
    private static TileKey square(AutonomySession s, String name)
    {
        Matcher named = SQUARE.matcher(name == null ? "" : name.trim());
        refuse(named.matches() ? null : I18n.f("autosetup.api.errorNoSuchSquare", name));
        return new TileKey(page(s, named.group(1)), Integer.parseInt(named.group(2)), Integer.parseInt(named.group(3)));
    }

    /** The link or tunnel at a square a program names; refused where there is none. */
    private static TileKey link(AutonomySession s, String name)
    {
        TileKey tile = square(s, name);
        refuse(s.isLink(tile) ? null : I18n.f("autosetup.api.errorNotALink", name));
        return tile;
    }

    private void knownLocomotives(Collection<String> names)
    {
        for (String name : names)
        {
            if (!host.isLocomotive(name)) throw new IllegalArgumentException(I18n.f("route.ui.frameNoSuchLocomotive", name));
        }
    }

    /** Captions a station no square names, as the editor does; `refused` says why there was no room. */
    private static void caption(AutonomySession s, TileKey tile, boolean refused)
    {
        String why = s.captions().lacksACaption(tile) ? s.captions().placeCaption(tile) : null;
        if (refused && why != null) refuse(I18n.f(why, s.getStore().getPointName(tile)));
    }
    /** One station's Station Settings rows. */
    public final class Station
    {
        private String name;
        private Station(String name)
        {
            this.name = name;
        }

        /** The square the open session gives this station's name now, found as `station` found it; refused where none or two have it. */
        private TileKey tile(AutonomySession s)
        {
            try
            {
                return find(s, name);
            }
            catch (IllegalArgumentException e)
            {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }

        private <T> T ask(BiFunction<SetupStations, TileKey, T> question)
        {
            return read(s -> question.apply(s.stations(), tile(s)));
        }

        /** @return the name the editor shows */
        public String getName()
        {
            return read(s -> s.getStore().getPointName(tile(s)));
        }

        /** Renames the station as its Name row does; this `Station` follows the name. */
        public void setName(String newName)
        {
            edit(s ->
            {
                TileKey tile = tile(s);
                String typed = SetupStations.asAName(newName);
                refuse(s.stations().whyNotNamed(tile, typed));
                s.stations().setPointName(tile, typed);
                caption(s, tile, false);
                name = typed;
            });
        }
        /** @return whether a square of some page shows this station's name */
        public boolean hasCaption()
        {
            return read(s -> s.captions().getLabelledStationTiles().contains(tile(s)));
        }
        /** Captions a station that has none, where the editor would; refused where there is no room. */
        public void showCaption()
        {
            edit(s ->
            {
                refuse(s.getStore().isStation(tile(s)) ? null : I18n.t("autolayout.rules.notAStation"));
                caption(s, tile(s), true);
            });
        }
        /** Takes the station's name off every square showing it; @return how many squares showed it */
        public int removeCaptions()
        {
            return answer(s ->
            {
                Set<TileKey> shown = new LinkedHashSet<>(s.captions().captionsFor(tile(s)));
                for (TileKey square : shown) s.captions().setCaption(square, null);
                return shown.size();
            });
        }
        /** @return whether trains may stop here */
        public boolean getStops()
        {
            return read(s -> StationBoxes.of(s, tile(s)).stops);
        }

        /** @return whether trains may run through */
        public boolean getRunsThrough()
        {
            return read(s -> StationBoxes.of(s, tile(s)).runsThrough);
        }

        /** @return whether trains stop here and none runs through */
        public boolean isStopOnly()
        {
            return ask(SetupStations::isStopOnly);
        }

        /** Sets the two boxes: both a station, only `stops` stop only, only `runsThrough` pass through. */
        public void setStopsAndRunsThrough(boolean stops, boolean runsThrough)
        {
            edit(s ->
            {
                s.stations().setStopsAndRunsThrough(tile(s), stops, runsThrough);
                if (stops) caption(s, tile(s), false);
            });
        }

        /** @return the preset these settings match, or null */
        public StationPreset getPreset()
        {
            return read(s -> StationPreset.matching(s, tile(s)));
        }

        /** @param preset as the window's buttons set it */
        public void setPreset(StationPreset preset)
        {
            edit(s ->
            {
                s.stations().applyPreset(tile(s), preset);
                caption(s, tile(s), false);
            });
        }

        /** @return whether full autonomy may choose this station */
        public boolean getMayChoose()
        {
            return ask(SetupStations::isAutoDestination);
        }

        /** @param on as the getter reads it */
        public void setMayChoose(boolean on)
        {
            edit(s -> s.stations().setAutoDestination(tile(s), on));
        }

        /** @return whether trains may change direction here */
        public boolean getMayTurn()
        {
            return read(s -> s.stations().isTurnAround(tile(s)) && !s.stations().isMustTurnAround(tile(s)));
        }

        /** @return whether trains must change direction here */
        public boolean getMustTurn()
        {
            return ask(SetupStations::isMustTurnAround);
        }

        /** Sets whether trains may, and must, change direction here. */
        public void setTurning(boolean may, boolean must)
        {
            edit(s -> s.stations().setTurning(tile(s), may, must));
        }

        private int number(String key)
        {
            Object value = read(s -> s.stations().getPointProperty(tile(s), key));
            return value instanceof Number ? ((Number) value).intValue() : 0;
        }

        /** @return the maximum train length, 0 for any */
        public int getMaxTrainLength()
        {
            return number("maxTrainLength");
        }

        /** @param length the maximum train length, 0 for any; a negative one is refused */
        public void setMaxTrainLength(int length)
        {
            refuse(answer(s -> s.stations().setPointNumber(tile(s), "maxTrainLength", length, 0)));
        }

        /** @return the importance, 0 when unset */
        public int getPriority()
        {
            return number("priority");
        }

        /** @param priority the importance, 0 for none */
        public void setPriority(int priority)
        {
            refuse(answer(s -> s.stations().setPointNumber(tile(s), "priority", priority, 0)));
        }

        /** @return the speed into here, in percent of the train's own */
        public int getSpeedPercent()
        {
            return ask(SetupStations::getSpeedPercent);
        }

        /** @param percent the speed into here, 1 to 200 percent */
        public void setSpeedPercent(int percent)
        {
            refuse(answer(s -> s.stations().setSpeedPercent(tile(s), percent)));
        }

        /** @return the home locomotive, or null */
        public String getHome()
        {
            return ask(SetupStations::getHome);
        }

        /** @param locomotive the home locomotive, null for none */
        public void setHome(String locomotive)
        {
            edit(s ->
            {
                if (locomotive != null) knownLocomotives(Collections.singleton(locomotive));
                s.trains().setHome(tile(s), locomotive);
            });
        }

        /** @return which trains the whole station lets in */
        public WhichTrains getWhichTrains()
        {
            return ask(SetupStations::getWhichTrains);
        }

        /** @return the station's list of trains */
        public List<String> getTrainList()
        {
            return ask(SetupStations::getTrainList);
        }

        /** @return whether the allowed trains differ by side */
        public boolean hasTrainsBySide()
        {
            return ask(SetupStations::hasTrainsBySide);
        }

        /** Sets Allowed trains for the whole station, by locomotive name. */
        public void setAllowedTrains(WhichTrains which, Collection<String> names)
        {
            edit(s ->
            {
                knownLocomotives(names);
                s.stations().setWhichTrains(tile(s), which, names);
            });
        }

        /** @return which trains this side lets in, stopping or (`through`) running through */
        public WhichTrains getWhichTrains(Side side, boolean through)
        {
            return read(s -> s.stations().getWhichTrains(tile(s), side, through));
        }

        /** @return this side's list of trains, stopping or (`through`) running through */
        public List<String> getTrainList(Side side, boolean through)
        {
            return read(s -> s.stations().getTrainList(tile(s), side, through));
        }

        /** Sets Allowed trains for one side, stopping or (`through`) running through. */
        public void setAllowedTrains(Side side, boolean through, WhichTrains which, Collection<String> names)
        {
            edit(s ->
            {
                knownLocomotives(names);
                s.stations().setWhichTrains(tile(s), side, through, which, names);
            });
        }

        /** @return the sides a train can arrive by */
        public List<Side> getArrivalSides()
        {
            return ask(SetupStations::arrivalSides);
        }

        /** @return the sides trains may not arrive by */
        public Set<Side> getBarredArrivals()
        {
            return ask(SetupStations::getBarredArrivals);
        }

        /** Sets May arrive from for one of a station's ways in; the last one cannot be shut. */
        public void setArrivalAllowed(Side side, boolean allowed)
        {
            edit(s ->
            {
                refuse(!s.getStore().isStation(tile(s)) ? I18n.t("autolayout.rules.notAStation")
                    : !s.stations().arrivalSides(tile(s)).contains(side) ? I18n.t("autosetup.ui.stationPicCannot")
                    : allowed || s.stations().getBarredArrivals(tile(s)).contains(side)
                        || s.checks().arrivalsCanBeClosed(tile(s), Collections.singleton(side)) ? null
                    : I18n.f("autosetup.ui.hintOneWayIn", I18n.t("autosetup.ui.side" + side.name())));
                s.stations().setArrivalAllowed(tile(s), side, allowed);
            });
        }

        /** @return the roads through the station, each by its two compass ends, as `May depart` lists them */
        public List<List<Side>> getRoads()
        {
            return read(s ->
            {
                List<List<Side>> roads = new ArrayList<>();
                for (Route road : s.directions().getRoutes(tile(s)).values()) roads.add(Arrays.asList(road.getA(), road.getB()));
                return roads;
            });
        }
        /** The road with these two ends; refused where the station has none. */
        private Map.Entry<RouteId, Route> road(AutonomySession s, Side end, Side otherEnd)
        {
            for (Map.Entry<RouteId, Route> road : s.directions().getRoutes(tile(s)).entrySet())
            {
                Route ends = road.getValue();
                if (end != otherEnd && EnumSet.of(end, otherEnd).equals(EnumSet.of(ends.getA(), ends.getB()))) return road;
            }
            throw new IllegalArgumentException(I18n.t("autosetup.ui.stationPicCannot"));
        }
        /** @return the ends trains may leave this road by, as `May depart` shows: both, one, or none (shut in an old version) */
        public List<Side> getDepartToward(Side end, Side otherEnd)
        {
            return read(s ->
            {
                Map.Entry<RouteId, Route> road = road(s, end, otherEnd);
                Direction forced = s.directions().departForced(tile(s), road.getKey());
                Direction way = forced != null ? forced
                    : TileGraph.inForce(s.directions().directionAsDrawn(tile(s), road.getKey()), road.getValue());
                List<Side> ends = new ArrayList<>();
                if (way == Direction.BOTH || way == Direction.TOWARD_A) ends.add(road.getValue().getA());
                if (way == Direction.BOTH || way == Direction.TOWARD_B) ends.add(road.getValue().getB());
                return ends;
            });
        }
        /** Sets the way trains leave by one road, as `May depart` does: toward `toward`, one of its ends, or both ways for null. */
        public void setDepartToward(Side end, Side otherEnd, Side toward)
        {
            edit(s ->
            {
                TileKey tile = tile(s);
                Map.Entry<RouteId, Route> road = road(s, end, otherEnd);
                Route route = road.getValue();
                Direction way = toward == null ? Direction.BOTH : toward == route.getA() ? Direction.TOWARD_A
                    : toward == route.getB() ? Direction.TOWARD_B : Direction.NONE;
                refuse(!s.getStore().isStation(tile) ? I18n.t("autolayout.rules.notAStation")
                    : s.directions().departForced(tile, road.getKey()) != null
                        ? I18n.f("autosetup.ui.flyDepartForced", I18n.t("autosetup.ui.side" + s.directions().deadEndSide(tile).name()))
                    : !s.directions().canCarryDirection(tile) || way == Direction.NONE || !TileGraph.directionIsPossible(way, route)
                        ? I18n.t("autosetup.ui.stationPicCannot") : null);
                s.directions().setRunDirection(tile, road.getKey(), way, false);
            });
        }

        /** @return the stations that make this one unavailable while occupied, by name; one with no name is left out */
        public List<String> getUnavailableWhileOccupied()
        {
            return read(s ->
            {
                List<String> names = new ArrayList<>();
                for (TileKey each : s.getStore().getBlockingPoints(tile(s)))
                {
                    String name = s.getStore().getPointName(each);
                    if (name != null) names.add(name);
                }
                return names;
            });
        }

        /** @param stations the stations that make this one unavailable while occupied, by name */
        public void setUnavailableWhileOccupied(Collection<String> stations)
        {
            edit(s ->
            {
                List<TileKey> blockers = new ArrayList<>();
                for (String name : stations) blockers.add(find(s, name));
                s.stations().setBlockingPoints(tile(s), blockers);
            });
        }

        /** @return the exit guards, as the guard window takes them typed: "88", "88 DCC" */
        public List<String> getExitGuards()
        {
            return guards(false);
        }

        /** @return the entry guards, as the guard window takes them typed: "88", "88 DCC" */
        public List<String> getEntryGuards()
        {
            return guards(true);
        }

        /** Adds an exit guard by address, with the protocol of the signals on the diagram carrying it, else MM2. */
        public void addExitGuard(int address)
        {
            addGuard(false, address, null);
        }

        /** Adds an exit guard by address and protocol. */
        public void addExitGuard(int address, Accessory.accessoryDecoderType protocol)
        {
            addGuard(false, address, protocol);
        }

        /** Adds an entry guard by address, with the protocol of the signals on the diagram carrying it, else MM2. */
        public void addEntryGuard(int address)
        {
            addGuard(true, address, null);
        }

        /** Adds an entry guard by address and protocol. */
        public void addEntryGuard(int address, Accessory.accessoryDecoderType protocol)
        {
            addGuard(true, address, protocol);
        }

        /** @return whether the exit guard on this address was removed, whatever its protocol; both listed: as an add reads it */
        public boolean removeExitGuard(int address)
        {
            return removeGuard(false, address);
        }

        /** @return whether an exit guard on this address and protocol was removed */
        public boolean removeExitGuard(int address, Accessory.accessoryDecoderType protocol)
        {
            return answer(s -> s.guards().removeGuard(tile(s), false, s.guards().typedGuard(address, protocol)));
        }

        /** @return whether the entry guard on this address was removed, whatever its protocol; both listed: as an add reads it */
        public boolean removeEntryGuard(int address)
        {
            return removeGuard(true, address);
        }

        /** @return whether an entry guard on this address and protocol was removed */
        public boolean removeEntryGuard(int address, Accessory.accessoryDecoderType protocol)
        {
            return answer(s -> s.guards().removeGuard(tile(s), true, s.guards().typedGuard(address, protocol)));
        }

        public void clearExitGuards()
        {
            edit(s -> s.guards().setGuards(tile(s), false, null));
        }

        public void clearEntryGuards()
        {
            edit(s -> s.guards().setGuards(tile(s), true, null));
        }

        private boolean removeGuard(boolean entry, int address)
        {
            return answer(s ->
            {
                List<GuardSignal> listed = s.guards().getGuards(tile(s), entry);
                listed.removeIf(guard -> guard.address != address);
                return s.guards().removeGuard(tile(s), entry, listed.size() == 1 ? listed.get(0) : s.guards().typedGuard(address, null));
            });
        }

        private List<String> guards(boolean entry)
        {
            return read(s ->
            {
                List<String> labels = new ArrayList<>();
                for (GuardSignal guard : s.guards().getGuards(tile(s), entry)) labels.add(guard.label());
                return labels;
            });
        }

        /** As the guard window's typed entry: a switch's address is kept, and its warning logged (D381). */
        private void addGuard(boolean entry, int address, Accessory.accessoryDecoderType protocol)
        {
            edit(s ->
            {
                refuse(!s.getStore().isStation(tile(s)) ? I18n.t("autolayout.rules.notAStation")
                    : address <= 0 ? I18n.f("autosetup.ui.errorSignalAddressNotANumber", address) : null);
                GuardSignal guard = s.guards().typedGuard(address, protocol);
                refuse(s.guards().addGuard(tile(s), entry, guard));
                if (host.model() != null && s.guards().isSwitchAddress(guard))
                {
                    host.model().log(I18n.f("autosetup.ui.warnGuardIsASwitch", guard.label()));
                }
            });
        }
    }

    /** @return the track diagram's pages, in layout order */
    public List<String> getPageNames()
    {
        return read(s ->
        {
            List<String> names = new ArrayList<>();
            for (LayoutDiagram page : s.getPages()) names.add(page.getName());
            return names;
        });
    }
    private static String page(AutonomySession s, String name)
    {
        for (LayoutDiagram page : s.getPages()) if (page.getName().equals(name)) return name;
        throw new IllegalArgumentException(I18n.f("layout.ui.errorLayoutPageDoesNotExist", name));
    }
    /** @return whether autonomy uses this page */
    public boolean isPageEnabled(String page)
    {
        return read(s -> !s.getStore().getExcludedPages().contains(page(s, page)));
    }
    /** As the editor's Exclude Page box, turned. */
    public void setPageEnabled(String page, boolean enabled)
    {
        edit(s -> s.setPageExcluded(page(s, page), !enabled));
    }
    /** As Allow Every Path; @return how many squares opened */
    public int allowEveryPath()
    {
        return answer(s -> s.directions().allowEveryPath());
    }
    /** Forgets every track length on every page; @return how many squares had one */
    public int clearEveryTrackLength()
    {
        return answer(s -> s.lengths().clearEveryTileLength());
    }
    /** Takes the maximum train length off every station; @return how many had one */
    public int clearEveryMaxTrainLength()
    {
        return answer(s -> s.lengths().clearEveryMaxTrainLength());
    }
    /** Takes the home locomotive off every station; @return how many had one */
    public int clearEveryHome()
    {
        return answer(s -> s.trains().clearEveryHome());
    }
    /** As Clear Locomotives: every train off the setup, and off the railway at the next save; @return how many */
    public int clearEveryPlacement()
    {
        return answer(s ->
        {
            s.trains().notePlacementsEdited(s.trains().placementsAutonomyWillWrite().values());
            return s.trains().clearEveryPlacement();
        });
    }
    /** Makes the square each placed train stands on its home; @return how many homes changed */
    public int homeEveryPlacedTrain()
    {
        return answer(s -> s.trains().homeEveryPlacedTrain());
    }
    /** What a step of Mass Assign Lengths measures: track between two fixed points, or a page's switches or crossings */
    public enum PieceKind
    {
        TRACK, SWITCHES, CROSSINGS
    }
    /** One step of Mass Assign Lengths on a page. */
    public final class Piece
    {
        private final PieceKind kind;
        private final String page;
        private final SetupLengths.Stretch stretch;
        private final List<String> squares = new ArrayList<>();
        private Piece(PieceKind kind, String page, SetupLengths.Stretch stretch, Collection<TileKey> tiles)
        {
            this.kind = kind;
            this.page = page;
            this.stretch = stretch;
            for (TileKey tile : tiles) squares.add(squareName(tile));
        }
        /** @return what this step measures */
        public PieceKind getKind()
        {
            return kind;
        }
        /** @return its squares, as "page x,y" */
        public List<String> getSquares()
        {
            return Collections.unmodifiableList(squares);
        }
        /** @return the fixed point (a sensor, or a switch) a piece of track runs from, as "page x,y"; else null */
        public String getFrom()
        {
            return stretch == null || stretch.getFrom() == null ? null : squareName(stretch.getFrom());
        }
        /** @return the fixed point a piece of track runs to, as "page x,y"; null for the others */
        public String getTo()
        {
            return stretch == null || stretch.getTo() == null ? null : squareName(stretch.getTo());
        }
        /**
         * Answers this step as Mass Assign Lengths does: a piece of track's whole length shared over its squares, or one
         * length for each switch or crossing still without one.  0 is an answer: measured track of no length.
         * @return whether anything was written; a piece measured meanwhile is left as it is
         */
        public boolean setLength(int length)
        {
            refuse(length < 0 || length > 999 ? I18n.t("autosetup.api.errorLengthOutOfRange") : null);
            return answer(s -> kind == PieceKind.TRACK
                ? s.lengths().needsALength(stretch) && s.lengths().assignStretchLength(stretch, length)
                : s.lengths().assignSwitchLength(kind == PieceKind.SWITCHES ? s.lengths().switchesNeedingALengthOn(page)
                    : s.lengths().sharedSquaresNeedingALengthOn(page), length));
        }
    }
    /** @return Mass Assign Lengths' steps on a page, in order: each piece of track with no length, switches, crossings */
    public List<Piece> getPiecesNeedingALength(String page)
    {
        return read(s ->
        {
            String on = page(s, page);
            List<Piece> pieces = new ArrayList<>();
            for (SetupLengths.Stretch piece : s.lengths().stretchesNeedingALengthOn(on))
                pieces.add(new Piece(PieceKind.TRACK, on, piece, piece.getTiles()));
            Set<TileKey> switches = s.lengths().switchesNeedingALengthOn(on);
            Set<TileKey> crossings = s.lengths().sharedSquaresNeedingALengthOn(on);
            if (!switches.isEmpty()) pieces.add(new Piece(PieceKind.SWITCHES, on, null, switches));
            if (!crossings.isEmpty()) pieces.add(new Piece(PieceKind.CROSSINGS, on, null, crossings));
            return pieces;
        });
    }
    /** @return every link and tunnel on the pages autonomy uses, as "page x,y" */
    public List<String> getLinks()
    {
        return read(s ->
        {
            List<String> links = new ArrayList<>();
            if (s.getGraph() == null) return links;
            for (TileKey tile : s.getGraph().getTiles().keySet()) if (s.isLink(tile)) links.add(squareName(tile));
            return links;
        });
    }
    /** @return the link's name, or null where it has none */
    public String getLinkName(String link)
    {
        return read(s -> s.getStore().getLinkName(link(s, link)));
    }
    /** Names a link as its `Name...` item does; a blank name takes it away. */
    public void setLinkName(String link, String name)
    {
        edit(s -> s.setLinkName(link(s, link), name));
    }
    /** @return whether autonomy uses this link */
    public boolean isLinkUsed(String link)
    {
        return read(s -> !s.getStore().isPortalDisabled(link(s, link)));
    }
    /** As the link's `Autonomy Uses This Link` tick; its partner follows. */
    public void setLinkUsed(String link, boolean used)
    {
        edit(s -> s.directions().setPortalDisabled(link(s, link), !used));
    }
    /** @return the link this one is paired with, as "page x,y", or null */
    public String getLinkPartner(String link)
    {
        return read(s ->
        {
            TileKey partner = s.getStore().getPortalPartner(link(s, link));
            return partner == null ? null : squareName(partner);
        });
    }
    /** Pairs two links as `Pair with a Link...` offers them, and uses both; what either was paired with is let go. */
    public void pairLinks(String link, String partner)
    {
        edit(s ->
        {
            TileKey one = link(s, link);
            TileKey other = link(s, partner);
            refuse(s.pairable(one, other) ? null : I18n.f("autosetup.api.errorLinksDoNotPair", link, partner));
            s.pairPortals(one, other);
        });
    }
    /** Unpairs a link and its partner, as `Unpair This Link` does. */
    public void unpairLink(String link)
    {
        edit(s -> s.unpairPortal(link(s, link)));
    }
    /**
     * As One-Way Run: trains may run along the track joining two squares only from `from` toward `to`.
     * @return how many squares changed
     */
    public int setOneWayRun(String from, String to)
    {
        return answer(s ->
        {
            TileKey start = square(s, from);
            TileKey end = square(s, to);
            refuse(s.ignores(start) ? I18n.t("autosetup.ui.infoTileIgnored")
                : start.equals(end) ? I18n.t("autosetup.ui.oneWaySameSquare") : null);
            int changed = s.directions().setOneWayRun(start, end);
            refuse(changed < 0 ? I18n.t("autosetup.ui.oneWayNoPath") : null);
            return changed;
        });
    }
    /** @return the trains the configuration in use pauses (`Is Active` off), with the railway's and a run's pauses */
    public Set<String> getPausedLocomotives()
    {
        host.foldTheRailway();
        return read(s ->
        {
            Set<String> paused = s.fold().getPausedLocomotives();
            // The fold waits for the run's end, so each train the railway knows is read off its own pause, as its tick is
            if (host.running() && host.model() != null)
            {
                paused.removeIf(name -> host.model().getLocByName(name) != null);
                paused.addAll(LayoutFile.pausedNamesOf(host.model()));
            }
            return paused;
        });
    }
    /**
     * Pauses a train or sets it going, as its `Is Active` tick does, saved as the tick saves it.  Unlike the other
     * writes it goes through while a run holds the setup, as the tick does; an open editor still refuses it.
     */
    public void setLocomotiveActive(String locomotive, boolean active) throws IOException
    {
        knownLocomotives(Collections.singleton(locomotive));
        try
        {
            host.write(() ->
            {
                host.setActive(unheld(), locomotive, active);
                return null;
            });
        }
        catch (UncheckedIOException e)
        {
            throw e.getCause();
        }
    }
    /** @return the configurations, as the Autonomy tab lists them */
    public List<String> getConfigurationNames()
    {
        return read(s -> new ArrayList<>(s.getStore().getConfigurationNames()));
    }
    /** @return the configuration in use, which the other calls change and the next start loads */
    public String getActiveConfiguration()
    {
        return read(s -> s.getStore().getActiveConfiguration());
    }
    /** A step of the Autonomy tab's configuration list, which saves at once. */
    private interface Configure
    {
        void on(AutonomySession s) throws IOException;
    }
    /** Runs `write` as `edit` does, after `saveFirst`; a name the store refuses is its sentence, `named` the one typed. */
    private void configure(String named, Configure write) throws IOException
    {
        saveFirst();
        try
        {
            edit(s ->
            {
                try
                {
                    write.on(s);
                }
                catch (IOException e)
                {
                    refuse(ConfigurationFiles.nameRefused(e, named, null));
                    throw new UncheckedIOException(e);
                }
                finally
                {
                    host.configurationsChanged();
                }
            });
        }
        catch (UncheckedIOException e)
        {
            throw e.getCause();
        }
    }
    /** As `configure`, then logs what the step's save queued (OB-611); without the window, not what its open queued. */
    private void configureAndSay(String named, Configure step) throws IOException
    {
        configureAndSay(named, step, false);
    }
    /** Import's save runs while the configuration in use is still active, so what the open queued is owed there. */
    private void configureAndSay(String named, Configure step, boolean saysTheOpen) throws IOException
    {
        configure(named, s ->
        {
            boolean fresh = !saysTheOpen && !(host instanceof Window);
            List<String> opened = fresh ? s.migration().takeSquaresBroughtToTheirArrows() : Collections.emptyList();
            String inUse = s.getStore().getActiveConfiguration();
            step.on(s);
            // the open's lines are this save's own while the same configuration stays in use (vob611b C1)
            List<String> said = new ArrayList<>(inUse != null && inUse.equals(s.getStore().getActiveConfiguration()) ? opened
                : Collections.emptyList());
            said.addAll(s.migration().takeSquaresBroughtToTheirArrows());
            if (host.model() != null) for (String line : said) host.model().log(line);
        });
    }
    /** Saves and builds the program's changes not yet built as `save` does, so a step's fold of the railway cannot undo them. */
    private void saveFirst() throws IOException
    {
        if (read(s -> s.isDirty() || s.holdsAProgramsWrites())) save();
    }
    private static String named(String name)
    {
        String typed = name == null ? "" : name.trim();
        refuse(typed.isEmpty() ? I18n.t("autosetup.api.errorConfigurationNameEmpty") : null);
        return typed;
    }
    private static void known(AutonomySession s, String name)
    {
        boolean listed = s.getStore().getConfigurationNames().contains(name);
        refuse(listed ? null : I18n.f("autosetup.api.errorNoSuchConfiguration", name));
    }
    /** New Configuration: the one in use without its trains or timetable, saved at once; a name in use is refused. */
    public void newConfiguration(String name) throws IOException
    {
        copyConfiguration(named(name), false);
    }
    /** Save As: a copy of the one in use with its trains and timetable, saved at once; a name in use is refused. */
    public void saveConfigurationAs(String name) throws IOException
    {
        copyConfiguration(named(name), true);
    }
    /** As the tab's copy: the window's running configuration stays in use; with none running, the copy is. */
    private void copyConfiguration(String name, boolean withTrains) throws IOException
    {
        configureAndSay(name, s ->
        {
            host.captureRunningLayout();
            String from = s.getStore().getActiveConfiguration();
            s.getStore().configurationFiles().createConfiguration(name, from, withTrains || from == null);
            String inUse = host.runningConfiguration();
            s.getStore().setActiveConfiguration(inUse != null ? inUse : name);
            s.save();
        });
    }
    /** Renames a configuration and saves at once, as the Autonomy tab's Rename; a name in use is refused. */
    public void renameConfiguration(String from, String to) throws IOException
    {
        String typed = named(to);
        configureAndSay(typed, s ->
        {
            known(s, from);
            s.getStore().configurationFiles().renameConfiguration(from, typed);
            s.save();
            host.configurationRenamed(from, typed);
        });
    }
    /** Deletes a configuration and saves at once, as the Autonomy tab's Delete; the last one may go too. */
    public void deleteConfiguration(String name) throws IOException
    {
        configureAndSay(name, s ->
        {
            known(s, name);
            boolean wasRunning = name.equals(host.runningConfiguration());
            s.getStore().configurationFiles().deleteConfiguration(name);
            s.save();
            boolean none = s.getStore().getConfigurationNames().isEmpty();
            if (none || wasRunning && host.runningConfiguration() != null) host.configurationDeleted();
        });
    }
    /** Writes a configuration with the track decisions it uses to a file Import takes, as the Autonomy tab's Export. */
    public void exportConfiguration(String name, File file) throws IOException
    {
        saveFirst();
        JSONObject bundle = answer(s ->
        {
            known(s, name);
            host.captureRunningLayout();
            return s.getStore().bundles().exportBundle(name);
        });
        Files.write(file.toPath(), bundle.toString(4).getBytes(StandardCharsets.UTF_8));
    }
    /**
     * Chooses the configuration in use, as the Autonomy tab does, and saves at once.  With the window it is loaded and
     * runs; one that cannot be built is refused, and the one in use stays.  Without one, the next start loads it.
     */
    public void setActiveConfiguration(String name) throws IOException
    {
        configureAndSay(name, s ->
        {
            known(s, name);
            if (host.load(name, false))
            {
                boolean loaded = name.equals(s.getStore().getActiveConfiguration());
                refuse(loaded ? null : I18n.f("autosetup.api.errorConfigurationNotLoaded", name));
                return;
            }
            s.getStore().setActiveConfiguration(name);
            s.save();
        });
    }
    /**
     * Reads a file Export wrote in as a new configuration and saves at once, as the Autonomy tab's Import does; what it
     * says goes to the log.  What is in use is loaded again; with nothing running, the import is.
     * @return how many settings the file filled in
     */
    public int importConfiguration(String name, File file) throws IOException
    {
        String typed = named(name);
        JSONObject read = importable(file);
        int[] filled = new int[1];
        configureAndSay(typed, s ->
        {
            String inUse = host.runningConfiguration();
            refuse(typed.equals(inUse) ? I18n.f("autosetup.ui.errorImportIntoConfigurationInUse", inUse,
                I18n.t("autosetup.ui.menuAutonomy") + " > " + I18n.f("autosetup.ui.menuConfigurations", inUse)) : null);
            boolean taken = s.getStore().getConfigurationNames().contains(typed);
            refuse(taken ? I18n.f("autosetup.ui.errorNameInUse", typed) : null);
            filled[0] = s.imports().importBundle(typed, read);
            List<String> said = new ArrayList<>(s.migration().takeSquaresBroughtToTheirArrows());
            List<String> notHere = s.imports().getPagesLeftOutOfLastImport();
            if (!notHere.isEmpty()) said.add(I18n.f("autosetup.ui.warnImportPagesNotHere", String.join(", ", notHere)));
            if (host.model() != null) for (String line : said) host.model().log(line);
            s.trains().forgetLocomotivesNotInTheDatabase(typed, host.model());
            s.save();
            String toLoad = SessionImport.configurationToLoadAfterImport(inUse, typed);
            s.getStore().setActiveConfiguration(toLoad);
            if (!host.load(toLoad, true)) s.save();
        }, true);
        return filled[0];
    }
    /** A file the Import takes; one unreadable or of another kind is refused, and an old autonomy.json is the menu's. */
    private JSONObject importable(File file) throws IOException
    {
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        JSONObject read;
        try
        {
            read = new JSONObject(text);
        }
        catch (RuntimeException e)
        {
            throw new IllegalArgumentException(I18n.f("autosetup.ui.errorImportUnreadable", e.getMessage()), e);
        }
        SessionImport.ImportFormat format = SessionImport.detectImportFormat(read);
        refuse(format == SessionImport.ImportFormat.UNKNOWN ? I18n.t("autosetup.ui.errorImportUnrecognised") : null);
        // The Autonomy menu has Manage Configurations only once there is a configuration
        String manage = getConfigurationNames().isEmpty() ? "" : I18n.t("autosetup.ui.btnManage") + " > ";
        refuse(format == SessionImport.ImportFormat.LEGACY_GRAPH ? I18n.f("autosetup.api.errorImportLegacy",
            I18n.t("autosetup.ui.menuAutonomy") + " > " + manage + I18n.t("autosetup.ui.btnImportConfiguration")) : null);
        return read;
    }
    private Object global(String key)
    {
        host.foldTheRailway();
        return read(s -> s.fold().activeGlobals() == null ? null : s.fold().activeGlobals().opt(key));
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

    /** A setting checked by its Layout setter on a scratch Layout. */
    private interface Check<E extends Exception>
    {
        Object on(Layout layout) throws E;
    }

    /** The value `check` answers; what its setter refuses is an `IllegalArgumentException`. */
    private static Object checked(Check<?> check)
    {
        try
        {
            return check.on(Layout.forSettings());
        }
        catch (Exception e)
        {
            throw e instanceof IllegalArgumentException ? (IllegalArgumentException) e
                : new IllegalArgumentException(e.getMessage(), e);
        }
    }

    private void putGlobal(String key, Check<?> check)
    {
        host.write(this::editable);
        host.foldTheRailway();
        Object value = checked(check);
        boolean active = answer(s ->
        {
            if (!s.fold().putGlobal(key, value)) return false;
            s.touched();
            return true;
        });
        if (!active) throw new IllegalStateException(I18n.t("autosetup.ui.errorNoSetupToEdit"));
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
        putGlobal("defaultLocSpeed", layout ->
        {
            layout.setDefaultLocSpeed(percent);
            return percent;
        });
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

    /** @param minutes as the getter reads them */
    public void setPrioritizeAfterMinutes(int minutes)
    {
        putGlobal("maxLocInactiveSeconds", layout ->
        {
            layout.setMaxLocInactiveSeconds(minutes * 60);
            return minutes * 60;
        });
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

    /** Sets whether a route holds all its track until it finishes; switching it off is checked only with a window. */
    public void setAtomicRoutes(boolean atomic)
    {
        host.write(this::editable);
        if (!atomic) refuse(host.write(host::whyNonAtomicRoutesAreRefused));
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
        putGlobal("maxLatency", layout ->
        {
            layout.setMaxLatency(milliseconds);
            return layout.getMaxLatency();
        });
    }

    /** @return whether functions are switched on as a train departs */
    public boolean isTurnOnFunctionsOnDeparture()
    {
        return globalFlag("turnOnFunctionsOnDeparture", DEFAULTS.isTurnOnFunctionsOnDeparture());
    }

    /** @param on as the getter reads it */
    public void setTurnOnFunctionsOnDeparture(boolean on)
    {
        putGlobal("turnOnFunctionsOnDeparture", layout -> on);
    }

    /** @return whether functions are switched off as a train arrives */
    public boolean isTurnOffFunctionsOnArrival()
    {
        return globalFlag("turnOffFunctionsOnArrival", DEFAULTS.isTurnOffFunctionsOnArrival());
    }

    /** @param off as the getter reads it */
    public void setTurnOffFunctionsOnArrival(boolean off)
    {
        putGlobal("turnOffFunctionsOnArrival", layout -> off);
    }

    /** @return whether the chosen routes are switched as autonomy starts */
    public boolean isActivateRoutes()
    {
        return globalFlag("activateRoutes", DEFAULTS.isActivateRoutes());
    }

    /** @param on as the getter reads it */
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

    /** @param ids as the getter reads them */
    public void setActivateRouteIDs(List<Integer> ids)
    {
        putGlobal("activateRouteIDs", layout ->
        {
            layout.setActivateRouteIDs(ids);
            return new JSONArray(layout.getActivateRouteIDs());
        });
    }

    /** @return whether the railway is simulated; read only, as on the tab */
    public boolean isSimulate()
    {
        return host.simulating();
    }

    /** Writes the setup as the editor's Save does, returning what it tidied away. */
    public AutonomyCompanionStore.Reconciliation save() throws IOException
    {
        try
        {
            Set<String> lifted = new LinkedHashSet<>();
            AutonomyCompanionStore.Reconciliation tidied = answer(s ->
            {
                try
                {
                    AutonomyCompanionStore.Reconciliation done = s.save();
                    s.programWrote = false;
                    lifted.addAll(s.trains().takePlacementsEdited());
                    return done;
                }
                catch (IOException e)
                {
                    throw new UncheckedIOException(e);
                }
            });
            host.saved(lifted);
            return tidied;
        }
        catch (UncheckedIOException e)
        {
            throw e.getCause();
        }
    }
}
