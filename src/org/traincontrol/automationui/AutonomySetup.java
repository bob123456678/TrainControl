package org.traincontrol.automationui;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.model.ViewListener;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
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
        String editing = host.whyAnEditHoldsTheSetup();
        if (editing != null) throw new IllegalStateException(editing);
        if (host.running()) throw new IllegalStateException(I18n.t("ui.main.errorNoEditsWhileRunning"));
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
        return host.write(() -> write.apply(editable()));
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
                found.getPage() + " " + found.getX() + "," + found.getY(),
                tile.getPage() + " " + tile.getX() + "," + tile.getY()));
            found = tile;
        }

        if (found == null) throw new IllegalArgumentException(I18n.f("autosetup.api.errorNoSuchStation", wanted));
        return found;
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
        String why = s.lacksACaption(tile) ? s.placeCaption(tile) : null;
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
                String typed = AutonomySession.asAName(newName);
                refuse(s.whyNotNamed(tile, typed));
                s.setPointName(tile, typed);
                caption(s, tile, false);
                name = typed;
            });
        }
        /** @return whether a square of some page shows this station's name */
        public boolean hasCaption()
        {
            return read(s -> s.getLabelledStationTiles().contains(tile(s)));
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
                Set<TileKey> shown = new LinkedHashSet<>(s.captionsFor(tile(s)));
                for (TileKey square : shown) s.setCaption(square, null);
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
            return read(s -> s.isStopOnly(tile(s)));
        }

        /** Sets the two boxes: both a station, only `stops` stop only, only `runsThrough` pass through. */
        public void setStopsAndRunsThrough(boolean stops, boolean runsThrough)
        {
            edit(s ->
            {
                s.setStopsAndRunsThrough(tile(s), stops, runsThrough);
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
                s.applyPreset(tile(s), preset);
                caption(s, tile(s), false);
            });
        }

        /** @return whether full autonomy may choose this station */
        public boolean getMayChoose()
        {
            return read(s -> s.isAutoDestination(tile(s)));
        }

        /** @param on as the getter reads it */
        public void setMayChoose(boolean on)
        {
            edit(s -> s.setAutoDestination(tile(s), on));
        }

        /** @return whether trains may change direction here */
        public boolean getMayTurn()
        {
            return read(s -> s.isTurnAround(tile(s)) && !s.isMustTurnAround(tile(s)));
        }

        /** @return whether trains must change direction here */
        public boolean getMustTurn()
        {
            return read(s -> s.isMustTurnAround(tile(s)));
        }

        /** Sets whether trains may, and must, change direction here. */
        public void setTurning(boolean may, boolean must)
        {
            edit(s -> s.setTurning(tile(s), may, must));
        }

        private int number(String key)
        {
            Object value = read(s -> s.getPointProperty(tile(s), key));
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
            refuse(answer(s -> s.setPointNumber(tile(s), "maxTrainLength", length, 0)));
        }

        /** @return the importance, 0 when unset */
        public int getPriority()
        {
            return number("priority");
        }

        /** @param priority the importance, 0 for none */
        public void setPriority(int priority)
        {
            refuse(answer(s -> s.setPointNumber(tile(s), "priority", priority, 0)));
        }

        /** @return the speed into here, in percent of the train's own */
        public int getSpeedPercent()
        {
            return read(s -> s.getSpeedPercent(tile(s)));
        }

        /** @param percent the speed into here, 1 to 200 percent */
        public void setSpeedPercent(int percent)
        {
            refuse(answer(s -> s.setSpeedPercent(tile(s), percent)));
        }

        /** @return the home locomotive, or null */
        public String getHome()
        {
            return read(s -> s.getHome(tile(s)));
        }

        /** @param locomotive the home locomotive, null for none */
        public void setHome(String locomotive)
        {
            edit(s ->
            {
                if (locomotive != null) knownLocomotives(Collections.singleton(locomotive));
                s.setHome(tile(s), locomotive);
            });
        }

        /** @return which trains the whole station lets in */
        public WhichTrains getWhichTrains()
        {
            return read(s -> s.getWhichTrains(tile(s)));
        }

        /** @return the station's list of trains */
        public List<String> getTrainList()
        {
            return read(s -> s.getTrainList(tile(s)));
        }

        /** @return whether the allowed trains differ by side */
        public boolean hasTrainsBySide()
        {
            return read(s -> s.hasTrainsBySide(tile(s)));
        }

        /** Sets Allowed trains for the whole station, by locomotive name. */
        public void setAllowedTrains(WhichTrains which, Collection<String> names)
        {
            edit(s ->
            {
                knownLocomotives(names);
                s.setWhichTrains(tile(s), which, names);
            });
        }

        /** @return which trains this side lets in, stopping or (`through`) running through */
        public WhichTrains getWhichTrains(Side side, boolean through)
        {
            return read(s -> s.getWhichTrains(tile(s), side, through));
        }

        /** @return this side's list of trains, stopping or (`through`) running through */
        public List<String> getTrainList(Side side, boolean through)
        {
            return read(s -> s.getTrainList(tile(s), side, through));
        }

        /** Sets Allowed trains for one side, stopping or (`through`) running through. */
        public void setAllowedTrains(Side side, boolean through, WhichTrains which, Collection<String> names)
        {
            edit(s ->
            {
                knownLocomotives(names);
                s.setWhichTrains(tile(s), side, through, which, names);
            });
        }

        /** @return the sides a train can arrive by */
        public List<Side> getArrivalSides()
        {
            return read(s -> s.arrivalSides(tile(s)));
        }

        /** @return the sides trains may not arrive by */
        public Set<Side> getBarredArrivals()
        {
            return read(s -> s.getBarredArrivals(tile(s)));
        }

        /** Sets May arrive from for one of a station's ways in; the last one cannot be shut. */
        public void setArrivalAllowed(Side side, boolean allowed)
        {
            edit(s ->
            {
                refuse(!s.getStore().isStation(tile(s)) ? I18n.t("autolayout.rules.notAStation")
                    : !s.arrivalSides(tile(s)).contains(side) ? I18n.t("autosetup.ui.stationPicCannot")
                    : allowed || s.getBarredArrivals(tile(s)).contains(side)
                        || s.arrivalsCanBeClosed(tile(s), Collections.singleton(side)) ? null
                    : I18n.f("autosetup.ui.hintOneWayIn", I18n.t("autosetup.ui.side" + side.name())));
                s.setArrivalAllowed(tile(s), side, allowed);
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
                s.getStore().setBlockingPoints(tile(s), blockers);
                s.touched();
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
            return answer(s -> s.removeGuard(tile(s), false, s.typedGuard(address, protocol)));
        }

        /** @return whether the entry guard on this address was removed, whatever its protocol; both listed: as an add reads it */
        public boolean removeEntryGuard(int address)
        {
            return removeGuard(true, address);
        }

        /** @return whether an entry guard on this address and protocol was removed */
        public boolean removeEntryGuard(int address, Accessory.accessoryDecoderType protocol)
        {
            return answer(s -> s.removeGuard(tile(s), true, s.typedGuard(address, protocol)));
        }

        public void clearExitGuards()
        {
            edit(s -> s.setGuards(tile(s), false, null));
        }

        public void clearEntryGuards()
        {
            edit(s -> s.setGuards(tile(s), true, null));
        }

        private boolean removeGuard(boolean entry, int address)
        {
            return answer(s ->
            {
                List<GuardSignal> listed = s.getGuards(tile(s), entry);
                listed.removeIf(guard -> guard.address != address);
                return s.removeGuard(tile(s), entry, listed.size() == 1 ? listed.get(0) : s.typedGuard(address, null));
            });
        }

        private List<String> guards(boolean entry)
        {
            return read(s ->
            {
                List<String> labels = new ArrayList<>();
                for (GuardSignal guard : s.getGuards(tile(s), entry)) labels.add(guard.label());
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
                GuardSignal guard = s.typedGuard(address, protocol);
                refuse(s.addGuard(tile(s), entry, guard));
                if (host.model() != null && s.isSwitchAddress(guard))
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
        return answer(AutonomySession::allowEveryPath);
    }
    /** Forgets every track length on every page; @return how many squares had one */
    public int clearEveryTrackLength()
    {
        return answer(AutonomySession::clearEveryTileLength);
    }
    /** Takes the maximum train length off every station; @return how many had one */
    public int clearEveryMaxTrainLength()
    {
        return answer(AutonomySession::clearEveryMaxTrainLength);
    }
    /** Takes the home locomotive off every station; @return how many had one */
    public int clearEveryHome()
    {
        return answer(AutonomySession::clearEveryHome);
    }
    /** Makes the square each placed train stands on its home; @return how many homes changed */
    public int homeEveryPlacedTrain()
    {
        return answer(AutonomySession::homeEveryPlacedTrain);
    }
    /** As Clear Locomotives: every train off the setup, and off the railway at the next save; @return how many */
    public int clearEveryPlacement()
    {
        return answer(s ->
        {
            s.notePlacementsEdited(s.placementsAutonomyWillWrite().values());
            return s.clearEveryPlacement();
        });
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
                    refuse(AutonomyCompanionStore.nameRefused(e, named, null));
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
    /** Saves and builds the program's unsaved changes as `save` does, so a step's fold of the railway cannot undo them. */
    private void saveFirst() throws IOException
    {
        if (read(AutonomySession::isDirty)) save();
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
        configure(name, s ->
        {
            host.captureRunningLayout();
            String from = s.getStore().getActiveConfiguration();
            s.getStore().createConfiguration(name, from, withTrains || from == null);
            String inUse = host.runningConfiguration();
            s.getStore().setActiveConfiguration(inUse != null ? inUse : name);
            s.save();
        });
    }
    /** Renames a configuration and saves at once, as the Autonomy tab's Rename; a name in use is refused. */
    public void renameConfiguration(String from, String to) throws IOException
    {
        String typed = named(to);
        configure(typed, s ->
        {
            known(s, from);
            s.getStore().renameConfiguration(from, typed);
            s.save();
            host.configurationRenamed(from, typed);
        });
    }
    /** Deletes a configuration and saves at once, as the Autonomy tab's Delete; the last one may go too. */
    public void deleteConfiguration(String name) throws IOException
    {
        configure(name, s ->
        {
            known(s, name);
            boolean wasRunning = name.equals(host.runningConfiguration());
            s.getStore().deleteConfiguration(name);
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
            return s.getStore().exportBundle(name);
        });
        Files.write(file.toPath(), bundle.toString(4).getBytes(StandardCharsets.UTF_8));
    }
    /**
     * Chooses the configuration in use, as the Autonomy tab does, and saves at once.  With the window it is loaded and
     * runs; one that cannot be built is refused, and the one in use stays.  Without one, the next start loads it.
     */
    public void setActiveConfiguration(String name) throws IOException
    {
        configure(name, s ->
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
        configure(typed, s ->
        {
            String inUse = host.runningConfiguration();
            refuse(typed.equals(inUse) ? I18n.f("autosetup.ui.errorImportIntoConfigurationInUse", inUse,
                I18n.t("autosetup.ui.menuAutonomy") + " > " + I18n.f("autosetup.ui.menuConfigurations", inUse)) : null);
            boolean taken = s.getStore().getConfigurationNames().contains(typed);
            refuse(taken ? I18n.f("autosetup.ui.errorNameInUse", typed) : null);
            filled[0] = s.importBundle(typed, read);
            List<String> said = new ArrayList<>(s.takeSquaresBroughtToTheirArrows());
            List<String> notHere = s.getPagesLeftOutOfLastImport();
            if (!notHere.isEmpty()) said.add(I18n.f("autosetup.ui.warnImportPagesNotHere", String.join(", ", notHere)));
            if (host.model() != null) for (String line : said) host.model().log(line);
            s.forgetLocomotivesNotInTheDatabase(typed, host.model());
            s.save();
            String toLoad = AutonomySession.configurationToLoadAfterImport(inUse, typed);
            s.getStore().setActiveConfiguration(toLoad);
            if (!host.load(toLoad, true)) s.save();
        });
        return filled[0];
    }
    /** A file the Import takes; one unreadable or of another kind is refused, and an old autonomy.json is the tab's. */
    private static JSONObject importable(File file) throws IOException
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
        AutonomySession.ImportFormat format = AutonomySession.detectImportFormat(read);
        refuse(format == AutonomySession.ImportFormat.UNKNOWN ? I18n.t("autosetup.ui.errorImportUnrecognised") : null);
        refuse(format == AutonomySession.ImportFormat.LEGACY_GRAPH ? I18n.t("autosetup.api.errorImportLegacy") : null);
        return read;
    }
    private Object global(String key)
    {
        host.foldTheRailway();
        return read(s -> s.activeGlobals() == null ? null : s.activeGlobals().opt(key));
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
            if (!s.putGlobal(key, value)) return false;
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
                    lifted.addAll(s.takePlacementsEdited());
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
