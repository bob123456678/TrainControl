package org.traincontrol.automationui;

import org.traincontrol.util.I18n;
import org.traincontrol.base.LayoutDiagram;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.json.JSONObject;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.DirectionKey;
import org.traincontrol.automationui.TileGraph.SquareKeyed;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.StoreCollections.DirectionMapKept;
import org.traincontrol.automationui.StoreCollections.GuardMapKept;
import org.traincontrol.automationui.StoreCollections.Kept;
import org.traincontrol.automationui.StoreCollections.ListMapKept;
import org.traincontrol.automationui.StoreCollections.MapKept;
import org.traincontrol.automationui.StoreCollections.PageSetKept;
import org.traincontrol.automationui.StoreCollections.PairMapKept;
import org.traincontrol.automationui.StoreCollections.SquareSetKept;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.Util;
import org.json.JSONException;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;

/**
 * What the diagram cannot say: names, stations, lengths, directions, and where the locomotives go.  Geometry is
 * re-derived from the track on every build, so this holds only the decisions a person made that reading the diagram
 * would not recover.  The files live in the track diagram folder, so the setup travels with its layout:
 * config/autonomy/setup.json (one per layout: names, stations, lengths, directions, portal pairings, excluded pages,
 * the active configuration) and config/autonomy/configuration-<name>.json (one per configuration, so duplicating one is
 * a file copy and it can be handed on alone: point properties, placements, homes, exclusions, globals, timetable).
 *
 * @author Adam
 */
public class AutonomyCompanionStore
{
    /** The highest schema readable; a newer file is refused, as a partial read would drop fields on the next save. */
    public static final int VERSION = 2;

    public static final String ERROR_VERSION = "autosetup.ui.errorCompanionVersion";
    public static final String ERROR_NOT_LOCAL = "autosetup.ui.errorAutonomyNeedsLocalLayout";
    public static final String ERROR_NAME_IN_USE = "autosetup.ui.errorNameInUse";

    /** The message for a refused configuration name (in use, or saved in another's file), else `otherwise`. */
    public static String nameRefused(Exception e, String name, String otherwise)
    {
        String typed = name == null ? "" : name.trim();

        if (e instanceof NameSharesAFile)
        {
            return I18n.f("autosetup.ui.errorNameSharesAFile", typed,
                ((NameSharesAFile) e).getSharedWith());
        }

        return ERROR_NAME_IN_USE.equals(e.getMessage())
            ? I18n.f("autosetup.ui.errorNameInUse", typed) : otherwise;
    }

    /** A name refused because it would be saved in another configuration's file - see `NameSharesAFile`. */
    public static final String ERROR_NAME_SHARES_A_FILE = "autosetup.ui.errorNameSharesAFile";

    /**
     * A configuration name refused because it would be saved in another configuration's file (sanitizing is many to
     * one).  The message is a key, as in every refusal here; the colliding configuration travels beside it.
     */
    public static final class NameSharesAFile extends IOException
    {
        private static final long serialVersionUID = 1L;

        private final String sharedWith;

        /** @param sharedWith the configuration already saved in that file */
        public NameSharesAFile(String sharedWith)
        {
            super(ERROR_NAME_SHARES_A_FILE);

            this.sharedWith = sharedWith;
        }

        /** @return the configuration already saved in that file */
        public String getSharedWith()
        {
            return sharedWith;
        }
    }

    /** A repair of a setup nothing has open that left these configurations as they were on disk. */
    public static final class NotWritten extends IOException
    {
        private static final long serialVersionUID = 1L;
        public final List<String> configurations;

        NotWritten(List<String> configurations, IOException cause)
        {
            super(cause.getMessage(), cause);
            this.configurations = configurations;
        }
    }

    /** A file of the setup that does not parse, so the setup cannot be read. */
    public static final class Unreadable extends IOException
    {
        private static final long serialVersionUID = 1L;
        public final File file;
        Unreadable(File file, String message, JSONException cause)
        {
            super(message, cause);
            this.file = file;
        }
    }

    private static final String FOLDER = "config/autonomy";
    private static final String SETUP_FILE = "setup.json";
    static final String CONFIGURATION_PREFIX = "configuration-";

    /** Where an earlier build kept a configuration's timetable entries set aside; read only, to bring them back. */
    static final String ENTRIES_SET_ASIDE = "timetableAside";

    private final File layoutFolder;

    // shared: one copy per layout, describing the physical diagram
    private final Map<TileKey, String> pointNames = new LinkedHashMap<>();
    private final Set<TileKey> stations = new LinkedHashSet<>();
    private final Map<TileKey, Integer> tileLengths = new LinkedHashMap<>();
    private final Map<DirectionKey, String> tileDirections = new LinkedHashMap<>();

    /** The sides a station refuses ARRIVALS by (comma-separated names); an unrestricted station stores nothing. */
    private final Map<TileKey, String> barredArrivals = new LinkedHashMap<>();

    /** Which sides trains may not arrive by; empty when the station takes trains from anywhere. */
    public Set<TilePorts.Side> getBarredArrivals(TileKey tile)
    {
        Set<TilePorts.Side> out = new LinkedHashSet<>();

        String stored = tile == null ? null : barredArrivals.get(tile);

        if (stored == null) return out;

        for (String name : stored.split(","))
        {
            if (name.trim().isEmpty()) continue;

            try
            {
                out.add(TilePorts.Side.valueOf(name.trim()));
            }
            catch (IllegalArgumentException e)
            {
                // A side name this build does not have is skipped: the rest of the setting is still good.
            }
        }

        return out;
    }

    /** @param barred the sides trains may not arrive by; empty or null takes them from anywhere */
    public void setBarredArrivals(TileKey tile, Set<TilePorts.Side> barred)
    {
        if (tile == null) return;

        if (barred == null || barred.isEmpty())
        {
            // Nothing is stored for the default, so an untouched setup has nothing to reconcile.
            barredArrivals.remove(tile);

            return;
        }

        StringBuilder text = new StringBuilder();

        for (TilePorts.Side side : barred)
        {
            if (text.length() > 0) text.append(",");

            text.append(side.name());
        }

        barredArrivals.put(tile, text.toString());
    }

    /** Every square carrying an arrival restriction, against the sides it bars. */
    public Map<TileKey, Set<TilePorts.Side>> getBarredArrivals()
    {
        Map<TileKey, Set<TilePorts.Side>> out = new LinkedHashMap<>();

        for (TileKey key : barredArrivals.keySet())
        {
            TileKey tile = key;

            if (tile != null) out.put(tile, getBarredArrivals(tile));
        }

        return out;
    }
    private final Map<TileKey, TileKey> portals = new LinkedHashMap<>();

    /**
     * The signals protecting each station, paired by hand (the nearest is not always the protecting one); several per
     * station, kept by address so a guard outlives its square (FR-326).
     */
    private final Map<TileKey, List<GuardSignal>> stationSignals = new LinkedHashMap<>();

    /** Squares whose occupancy makes a station unavailable (FR-001), resolved to a Point name only when built. */
    private final Map<TileKey, List<TileKey>> blockedPoints = new LinkedHashMap<>();

    /** Signals set red as a train ARRIVES at a station ending its journey (FR-096); only the next route clears one. */
    private final Map<TileKey, List<GuardSignal>> entrySignals = new LinkedHashMap<>();

    /** How a square's signal is found on the diagram, for guards known by square alone; null until the diagram is. */
    private Function<TileKey, GuardSignal> signalLookup;

    /** The squares that make a station unavailable while occupied, in the order they were added. */
    public List<TileKey> getBlockingPoints(TileKey station)
    {
        return SquareMaps.listOf(blockedPoints, station);
    }

    /** Replaces the squares that hold a station back; empty or null clears the restriction. */
    public void setBlockingPoints(TileKey station, List<TileKey> blockers)
    {
        // De-duplicated here, not in the picker, and never the station itself: standing at a station already decides
        // whether it is free, so watching itself would leave nothing to send there.
        SquareMaps.putList(blockedPoints, station, blockers, blocker -> blocker.equals(station));
    }

    /** Every station held back by something, against the squares watched for it. */
    public Map<TileKey, List<TileKey>> getBlockingPoints()
    {
        return SquareMaps.listsOf(blockedPoints);
    }

    /**
     * A guard signal (FR-326): address and protocol pick the decoder; the square it was picked on is shown, and gives
     * the address where none is recorded.
     */
    public static final class GuardSignal
    {
        /** The address on the diagram, counting from 1; 0 while only the square is known. */
        public final int address;
        final Accessory.accessoryDecoderType protocol;
        /** Where it was picked, or null: deleted since, or typed in. */
        public final TileKey square;

        public GuardSignal(int address, Accessory.accessoryDecoderType protocol, TileKey square)
        {
            this.address = Math.max(0, address);
            this.protocol = protocol == null ? Accessory.accessoryDecoderType.MM2 : protocol;
            this.square = square;
        }

        /** Whether both throw one decoder: by address once both have one, else by square. */
        boolean sameDecoder(GuardSignal other)
        {
            if (address > 0 && other.address > 0) return address == other.address && protocol == other.protocol;
            return square != null && square.equals(other.square);
        }

        /** The name the running layout commands it by, as accessories are named: "Signal 88", "Signal 88 DCC". */
        String accessoryName()
        {
            return Accessory.accessoryTypeToPrettyString(Accessory.accessoryType.SIGNAL) + " " + address
                + Accessory.getProtocolStringForName(protocol.name());
        }

        /** The same signal picked on another square, or on none. */
        GuardSignal at(TileKey to)
        {
            return new GuardSignal(address, protocol, to);
        }

        /** The address as typed, its protocol named only for DCC: "88", "88 DCC"; "?" while only the square is known. */
        public String label()
        {
            return address <= 0 ? "?" : address + Accessory.getProtocolStringForName(protocol.name());
        }
    }

    /** The square of the first signal protecting a station, or null. */
    public TileKey getProtectingSignal(TileKey station)
    {
        List<TileKey> all = getProtectingSignals(station);

        return all.isEmpty() ? null : all.get(0);
    }

    /** The squares the signals protecting a station were picked on, in pairing order; a guard on none is left out. */
    public List<TileKey> getProtectingSignals(TileKey station)
    {
        return squaresOf(getGuards(station, false));
    }

    /** Pairs one signal with a station; a null signal unpairs everything. */
    public void setProtectingSignal(TileKey station, TileKey signal)
    {
        setProtectingSignals(station, signal == null
            ? Collections.<TileKey>emptyList() : Collections.singletonList(signal));
    }

    /** Replaces every signal protecting a station by the squares picked; empty or null unpairs. */
    public void setProtectingSignals(TileKey station, List<TileKey> signals)
    {
        setGuards(station, false, guardsAt(signals));
    }

    /** Every station that has protecting signals on squares, against those squares. */
    public Map<TileKey, List<TileKey>> getProtectingSignals()
    {
        return squaresOf(stationSignals);
    }

    /** The squares of every signal guarding the way into a station (FR-096), in the order they were paired. */
    public List<TileKey> getEntrySignals(TileKey station)
    {
        return squaresOf(getGuards(station, true));
    }

    /** Replaces every signal guarding the way into a station (FR-096) by the squares picked; empty or null unpairs. */
    public void setEntrySignals(TileKey station, List<TileKey> signals)
    {
        setGuards(station, true, guardsAt(signals));
    }

    /** Every station with entry-guard signals on squares, against those squares (FR-096). */
    public Map<TileKey, List<TileKey>> getEntrySignals()
    {
        return squaresOf(entrySignals);
    }

    /** A station's entry guards (FR-096) or exit guards, by address (FR-326), in pairing order. */
    List<GuardSignal> getGuards(TileKey station, boolean entry)
    {
        List<GuardSignal> guards = station == null ? null : guards(entry).get(station);
        return guards == null ? new ArrayList<>() : new ArrayList<>(guards);
    }

    /** Every station with entry or exit guards, against them; a view that cannot be changed. */
    Map<TileKey, List<GuardSignal>> getGuards(boolean entry)
    {
        return Collections.unmodifiableMap(guards(entry));
    }

    /** Replaces a station's entry or exit guards, each decoder once, never one the other list has; empty or null unpairs. */
    void setGuards(TileKey station, boolean entry, List<GuardSignal> given)
    {
        if (station == null) return;
        List<GuardSignal> refused = getGuards(station, !entry);
        List<GuardSignal> guards = distinct(given == null ? Collections.<GuardSignal>emptyList() : given);
        guards.removeIf(guard -> refused.stream().anyMatch(guard::sameDecoder));
        if (guards.isEmpty()) guards(entry).remove(station);
        else guards(entry).put(station, guards);
    }

    private Map<TileKey, List<GuardSignal>> guards(boolean entry)
    {
        return entry ? entrySignals : stationSignals;
    }

    /** Tells the store how a square's signal is found, and fills in the address of every guard known by square alone. */
    void setSignalLookup(Function<TileKey, GuardSignal> lookup)
    {
        signalLookup = lookup;
        if (lookup != null) eachGuard(guard -> guard.address <= 0 || guardAt(guard.square).address > 0 ? guardAt(guard.square)
            : guard);
    }

    /** Every guard picked on this square takes the signal's new address and protocol (FR-326); true if any did. */
    boolean readdressSignal(TileKey square, int address, Accessory.accessoryDecoderType protocol)
    {
        return eachGuard(guard -> square.equals(guard.square) && (guard.address != address || guard.protocol != protocol)
            ? new GuardSignal(address, protocol, square) : guard);
    }

    /** `eachGuard` over both guard maps. */
    private boolean eachGuard(UnaryOperator<GuardSignal> to)
    {
        return eachGuard(stationSignals, to) | eachGuard(entrySignals, to);
    }

    /** Maps every guard, then keeps each decoder once and drops lists left empty; true if any guard changed. */
    static boolean eachGuard(Map<TileKey, List<GuardSignal>> map, UnaryOperator<GuardSignal> to)
    {
        boolean any = false;
        for (Iterator<Map.Entry<TileKey, List<GuardSignal>>> entries = map.entrySet().iterator(); entries.hasNext();)
        {
            Map.Entry<TileKey, List<GuardSignal>> entry = entries.next();
            List<GuardSignal> mapped = distinct(entry.getValue().stream().map(to).collect(Collectors.toList()));
            any |= !mapped.equals(entry.getValue());
            if (mapped.isEmpty()) entries.remove();
            else entry.setValue(mapped);
        }
        return any;
    }

    /** Clears a guard's square where `gone` names it: the guard keeps its address (FR-326), and goes if it has none. */
    static UnaryOperator<GuardSignal> clearing(Predicate<TileKey> gone)
    {
        return guard -> guard.square != null && gone.test(guard.square) ? guard.at(null) : guard;
    }

    /** The squares guards were picked on, each once, without the guards on none. */
    static List<TileKey> squaresOf(List<GuardSignal> guards)
    {
        return guards.stream().map(guard -> guard.square).filter(java.util.Objects::nonNull).distinct()
            .collect(Collectors.toList());
    }

    static Map<TileKey, List<TileKey>> squaresOf(Map<TileKey, List<GuardSignal>> map)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();
        map.forEach((station, guards) ->
        {
            if (!squaresOf(guards).isEmpty()) out.put(station, squaresOf(guards));
        });
        return out;
    }

    /** Squares as guards, each with the address the diagram gives it, or none yet. */
    List<GuardSignal> guardsAt(List<TileKey> squares)
    {
        return squares == null ? new ArrayList<>()
            : squares.stream().map(this::guardAt).collect(Collectors.toCollection(ArrayList::new));
    }

    private GuardSignal guardAt(TileKey square)
    {
        GuardSignal found = signalLookup == null || square == null ? null : signalLookup.apply(square);
        return found != null ? found.at(square) : new GuardSignal(0, null, square);
    }

    /** Each decoder once, the first kept, without a guard that has neither address nor square. */
    static List<GuardSignal> distinct(List<GuardSignal> guards)
    {
        List<GuardSignal> out = new ArrayList<>();
        for (GuardSignal guard : guards)
        {
            if (guard != null && (guard.address > 0 || guard.square != null)
                && out.stream().noneMatch(guard::sameDecoder)) out.add(guard);
        }
        return out;
    }

    /** The square a held list member names: the member itself, or a guard's "square" (FR-326); null for none. */
    static String memberSquare(Object member)
    {
        return member instanceof JSONObject ? ((JSONObject) member).optString("square", null) : String.valueOf(member);
    }

    /** Caption square to its sensor square; kept here as a label bound to a Point BY NAME broke on rename. */
    private final Map<TileKey, TileKey> captions = new LinkedHashMap<>();
    private final Map<TileKey, String> linkNames = new LinkedHashMap<>();
    private final Set<String> excludedPages = new LinkedHashSet<>();

    /** Pages the operator turned back on after the repeated-sensor rule shut them. */
    private final Set<String> keptDespiteRepeats = new LinkedHashSet<>();

    private String activeConfiguration = null;

    // Fields a newer version wrote that this one does not understand, kept so a round trip here does not delete them.
    private final Map<String, Object> unknownSharedFields = new LinkedHashMap<>();

    final Map<String, JSONObject> configurations = new LinkedHashMap<>();

    // Pages are keyed on disk by the Central Station's page id, not name, so a rename orphans no entry on the page.
    final Map<String, String> pageNameToId = new LinkedHashMap<>();
    final Map<String, String> pageIdToName = new LinkedHashMap<>();

    // The name each page id had when the setup was last written, so a renumber can be told from a rename
    final Map<String, String> pageNamesWhenWritten = new LinkedHashMap<>();
    final Map<String, String> pageIdConflicts = new LinkedHashMap<>();

    /** Entries for pages the index cannot resolve, held as the JSON they came as and merged back on save (OB-067). */
    final Map<String, Object> heldForAbsentPages = new LinkedHashMap<>();
    private final PageIndex pageIndex = new PageIndex(this);
    private final SetupBundles bundles = new SetupBundles(this);
    private final SetupRepairs repairs = new SetupRepairs(this);
    private final EditNote editNote = new EditNote(this);

    /** @param layoutFolder the local layout folder, the one holding config/gleisbilder */
    public AutonomyCompanionStore(File layoutFolder)
    {
        this.layoutFolder = layoutFolder;
    }

    /** The page index: page ids, keys as stored, and what is held for absent pages. */
    public PageIndex pages()
    {
        return pageIndex;
    }

    public SetupBundles bundles()
    {
        return bundles;
    }

    public SetupRepairs repairs()
    {
        return repairs;
    }

    public EditNote editNote()
    {
        return editNote;
    }

    /**
     * Whether this layout can hold a setup: the files live beside the diagram, so a layout read from the CS has none.
     */
    public boolean isUsable()
    {
        return layoutFolder != null && layoutFolder.isDirectory();
    }

    /** Whether a setup has been created for this layout yet. */
    public boolean exists()
    {
        return isUsable() && setupFile().isFile();
    }

    // loading and saving

    /**
     * Reads the setup and every configuration beside it.  A layout with no setup loads as empty rather than failing.
     *
     * @throws IOException if a file exists but cannot be read or understood
     */
    public void load() throws IOException
    {
        if (!exists())
        {
            // A folder that reads with no setup owes it nothing
            if (isUsable() && new File(layoutFolder, "config").isDirectory()) lacking.folders.remove(folder());
            clear();
            return;
        }

        // Read and parse BEFORE anything is thrown away: a failed load must leave the setup as it was.
        String contents = new String(
            Files.readAllBytes(setupFile().toPath()), StandardCharsets.UTF_8);

        JSONObject root;

        try
        {
            root = new JSONObject(contents);
        }
        catch (JSONException e)
        {
            throw new Unreadable(setupFile(), String.valueOf(e.getMessage()), e);
        }

        int version = root.optInt("version", VERSION);

        if (version > VERSION) throw new IOException(ERROR_VERSION + " (" + version + " > " + VERSION + ")");

        // Parsed before anything is dropped too; a bare JSONException is unchecked and escapes the IOException catches.
        Map<String, JSONObject> loaded = new LinkedHashMap<>();

        File[] files = folder().listFiles();

        if (files != null)
        {
            for (File file : files)
            {
                String name = file.getName();

                if (!name.startsWith(CONFIGURATION_PREFIX) || !name.endsWith(".json")) continue;

                JSONObject configuration;

                try
                {
                    configuration = new JSONObject(
                        new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                }
                catch (JSONException e)
                {
                    // Named, as an IOException, so the user learns which file is unreadable.
                    throw new Unreadable(file,
                        I18n.f("autosetup.ui.errorConfigurationUnreadable", name,
                            String.valueOf(e.getMessage())), e);
                }

                SetupRepairs.bringBackTheEntriesSetAside(configuration);

                loaded.put(
                    configuration.optString("name",
                        name.substring(CONFIGURATION_PREFIX.length(), name.length() - 5)),
                    configuration);
            }
        }

        // What is here now, so a failure in the READ can put it back.
        JSONObject wasThere = snapshotSetup();

        clear();

        try
        {
            readShared(root);

            activeConfiguration = root.optString("activeConfiguration", null);

            configurations.putAll(loaded);
            // What a folder out of reach at a rename owes every configuration in it comes before each file's own
            List<String[]> owed = lacking.folders.remove(folder());
            for (String name : owed == null ? Collections.<String>emptyList() : configurations.keySet())
            {
                lacking.files.computeIfAbsent(configurationFile(name), k -> new ArrayList<>()).addAll(0, owed);
            }
            for (Map.Entry<String, JSONObject> c : configurations.entrySet())
            {
                for (String[] r : lacking.files.getOrDefault(configurationFile(c.getKey()), Collections.emptyList()))
                {
                    if (r.length > 2) SetupRepairs.renumberRouteIn(c.getValue(), Integer.parseInt(r[0]), Integer.parseInt(r[1]));
                    else SetupRepairs.repairLocomotiveIn(c.getValue(), r[0], r[1]);
                }
            }
            // The pre-edit note was out of reach with its folder, so it owes the same, once
            if (owed != null) editNote.rewriteTheUnfinishedEditNote(note ->
            {
                for (String[] r : owed)
                {
                    if (r.length > 2) SetupRepairs.renumberRouteInSetup(note, Integer.parseInt(r[0]), Integer.parseInt(r[1]));
                    else SetupRepairs.repairLocomotiveInSetup(note, r[0], r[1]);
                }
                return true;
            });
        }
        catch (RuntimeException e)
        {
            restoreSetup(wasThere);

            throw e;
        }

        if (activeConfiguration != null && !configurations.containsKey(activeConfiguration)) activeConfiguration = null;

        if (activeConfiguration == null && !configurations.isEmpty())
        {
            activeConfiguration = configurations.keySet().iterator().next();
        }
        lacking.read.put(folder(), new ArrayList<>(configurations.keySet()));
    }

    /** Writes the setup and every configuration through Util.writeAtomically, so no half-written file is left. */
    public void save() throws IOException
    {
        unwritten.clear();
        unwritten.addAll(configurations.keySet());
        if (!isUsable()) throw new IOException(I18n.t(ERROR_NOT_LOCAL));

        folder().mkdirs();

        final JSONObject root = sharedFields();

        // written first so a human opening the file meets the readable part before the coordinate maps
        if (activeConfiguration != null) root.put("activeConfiguration", activeConfiguration);

        writeJson(setupFile(), root);

        for (Map.Entry<String, JSONObject> entry : configurations.entrySet())
        {
            JSONObject configuration = entry.getValue();
            configuration.put("name", entry.getKey());

            writeJson(configurationFile(entry.getKey()), configuration);
            unwritten.remove(entry.getKey());
            lacking.files.remove(configurationFile(entry.getKey()));
        }
        // Every configuration the folder has is written: a file that is not one of them is gone
        lacksNothing(false);
        lacking.read.put(folder(), new ArrayList<>(configurations.keySet()));
    }

    /** Drops what `lacking` says this folder's files lack, and with `all` what the folder itself owes. */
    private void lacksNothing(boolean all)
    {
        synchronized (lacking.files)
        {
            lacking.files.keySet().removeIf(file -> folder().equals(file.getParentFile()));
        }
        if (all) lacking.folders.remove(folder());
    }

    /** The configurations the last save left as they were on disk (it stops at the first write that fails). */
    final List<String> unwritten = new ArrayList<>();
    public List<String> getUnwritten()
    {
        return new ArrayList<>(unwritten);
    }

    SetupRepairs.Lacking lacking = new SetupRepairs.Lacking();

    // shared data

    public String getPointName(TileKey tile)
    {
        return pointNames.get(tile);
    }

    /** Every named square, in naming order, for POINT pickers (an unnamed square cannot be recognized in a list). */
    public List<TileKey> getNamedTiles()
    {
        List<TileKey> out = new ArrayList<>();

        for (TileKey key : pointNames.keySet())
        {
            TileKey tile = key;

            if (tile != null) out.add(tile);
        }

        return out;
    }

    /** Every named square, in the PRINTED form (FR-013): callers key their own maps by these strings. */
    public Map<String, String> getPointNames()
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, String> named : pointNames.entrySet())
        {
            out.put(named.getKey().toString(), named.getValue());
        }

        return Collections.unmodifiableMap(out);
    }

    public void setPointName(TileKey tile, String name)
    {
        if (name == null || name.trim().isEmpty())
        {
            pointNames.remove(tile);
        }
        else
        {
            pointNames.put(tile, name.trim());
        }
    }

    public boolean isStation(TileKey tile)
    {
        return stations.contains(tile);
    }

    public void setStation(TileKey tile, boolean station)
    {
        if (station)
        {
            stations.add(tile);
        }
        else
        {
            stations.remove(tile);
        }
    }

    /** Whether this layout records any track length; asked of what was RECORDED, as most squares carry no point. */
    public boolean measuresAnyTrack()
    {
        for (Integer length : tileLengths.values())
        {
            if (length != null && length > 0) return true;
        }

        return false;
    }

    /** The length assigned to this tile, 0 if none. */
    public int getTileLength(TileKey tile)
    {
        Integer value = tileLengths.get(tile);

        return value == null ? 0 : value;
    }

    /** Every square with a length recorded (FR-069), in the order they were measured. */
    public List<TileKey> tilesWithALength()
    {
        List<TileKey> out = new ArrayList<>();

        for (Map.Entry<TileKey, Integer> each : tileLengths.entrySet())
        {
            if (each.getValue() != null && each.getValue() > 0) out.add(each.getKey());
        }

        return out;
    }

    /** Forgets every length on every page (FR-069), answering how many squares had one. */
    public int clearEveryTileLength()
    {
        int had = tilesWithALength().size();

        tileLengths.clear();

        return had;
    }

    /**
     * Records a square's length answered 0 on purpose (OB-274): unlike `setTileLength` the 0 is KEPT, read by the
     * reducer as measured track of no length (OB-300).
     */
    public void answerTileLengthZero(TileKey tile)
    {
        if (tile == null) return;

        Integer had = tileLengths.get(tile);

        if (had != null && had > 0) return;

        tileLengths.put(tile, 0);
    }

    /** Whether a square's length has been answered at all: a length, or a deliberate 0 (OB-274). */
    public boolean isTileLengthAnswered(TileKey tile)
    {
        return tile != null && tileLengths.containsKey(tile);
    }

    /** 0 means unassigned and is not stored: writing 0 CLEARS a square; `answerTileLengthZero` keeps one (OB-274). */
    public void setTileLength(TileKey tile, int length)
    {
        if (length <= 0)
        {
            tileLengths.remove(tile);
        }
        else
        {
            tileLengths.put(tile, length);
        }
    }

    /** Whether any direction has been set on this diagram; a fresh one has none, since a default is never stored. */
    public boolean hasTileDirections()
    {
        return !tileDirections.isEmpty();
    }

    public Direction getTileDirection(TileKey tile, RouteId routeId)
    {
        String value = tileDirections.get(new DirectionKey(tile, routeId));

        if (value == null) return null;

        try
        {
            return Direction.valueOf(value);
        }
        catch (IllegalArgumentException e)
        {
            return null;
        }
    }

    /** Records a direction; null clears it back to the graph's default (not always BOTH), which is never written. */
    public void setTileDirection(TileKey tile, RouteId routeId, Direction direction)
    {
        if (direction == null)
        {
            tileDirections.remove(new DirectionKey(tile, routeId));
        }
        else
        {
            tileDirections.put(new DirectionKey(tile, routeId), direction.name());
        }
    }

    public String getLinkName(TileKey tile)
    {
        return linkNames.get(tile);
    }

    public void setLinkName(TileKey tile, String name)
    {
        if (name == null || name.trim().isEmpty())
        {
            linkNames.remove(tile);
        }
        else
        {
            linkNames.put(tile, name.trim());
        }
    }

    /** Links autonomy is to ignore, by tile; a fact about the diagram, stored with the track, not a configuration. */
    private final Set<TileKey> disabledPortals = new LinkedHashSet<>();

    public boolean isPortalDisabled(TileKey tile)
    {
        if (tile == null) return false;

        if (disabledPortals.contains(tile)) return true;

        // The PARTNER too, as TileGraph.portalClosed asks: one end off, one on, would draw a live door over dead track.
        TileKey partner = getPortalPartner(tile);

        return partner != null && disabledPortals.contains(partner);
    }

    /** Switches a link and its partner in or out of the railway (OB-041); a pair shut at one end is a one-way route. */
    public void setPortalDisabled(TileKey tile, boolean disabled)
    {
        set(tile, disabled);

        TileKey partner = getPortalPartner(tile);

        // Directly: the pairing is mutual, so calling this again would recurse back.
        if (partner != null) set(partner, disabled);
    }

    private void set(TileKey tile, boolean disabled)
    {
        if (disabled)
        {
            disabledPortals.add(tile);
        }
        else
        {
            disabledPortals.remove(tile);
        }
    }

    public TileKey getPortalPartner(TileKey tile)
    {
        return portals.get(tile);
    }

    /** Pairs two portals, mutually and exclusively: whatever either was paired with before is released. */
    public void pairPortals(TileKey a, TileKey b)
    {
        unpairPortal(a);
        unpairPortal(b);

        portals.put(a, b);
        portals.put(b, a);
    }

    public void unpairPortal(TileKey tile)
    {
        TileKey partner = portals.remove(tile);

        if (partner != null) portals.remove(partner);
    }

    public Set<String> getExcludedPages()
    {
        return Collections.unmodifiableSet(excludedPages);
    }

    /** The pages the operator turned back on after `excludeRepeatedSensorPages` shut them, unmodifiable. */
    public Set<String> getPagesKeptDespiteRepeats()
    {
        return Collections.unmodifiableSet(keptDespiteRepeats);
    }

    public void setPageExcluded(String page, boolean excluded)
    {
        if (excluded)
        {
            excludedPages.add(page);

            // Excluding it again withdraws the decision: a page cannot be both excluded and kept.
            keptDespiteRepeats.remove(page);
        }
        else
        {
            // Only when it really was off: un-ticking a box never ticked is not a decision about repeated sensors.
            if (excludedPages.remove(page)) keptDespiteRepeats.add(page);
        }
    }

    // configurations

    public List<String> getConfigurationNames()
    {
        return new ArrayList<>(configurations.keySet());
    }

    public String getActiveConfiguration()
    {
        return activeConfiguration;
    }

    /** Records which configuration is in use: what loads on the next start, so set whenever one is loaded. */
    public void setActiveConfiguration(String name)
    {
        if (name == null || configurations.containsKey(name)) activeConfiguration = name;
    }

    public JSONObject getConfiguration(String name)
    {
        return configurations.get(name);
    }

    /** All the setup holds outside its configurations: the decisions about the TRACK; exporting needs the same set. */
    JSONObject sharedFields()
    {
        JSONObject root = new JSONObject();

        root.put("version", versionWritten());

        // what each id was called when this was written, so a renumber can be told from a rename
        Map<String, String> pages = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : pageIdToName.entrySet()) pages.put(entry.getKey(), entry.getValue());

        // Also what the file knew of ids NOT in the index now, never over a live id, or a renumber looks like a rename.
        for (Map.Entry<String, String> entry : pageNamesWhenWritten.entrySet())
        {
            if (!pages.containsKey(entry.getKey())) pages.put(entry.getKey(), entry.getValue());
        }

        root.put("pages", new JSONObject(pages));

        // Each collection writes under its FILE name (stated once in the registry), keyed by page ID.
        for (Kept k : kept()) k.write(root);

        // Held-back entries for unloaded pages go back as they came (OB-067), or one save deletes that page's setup.
        for (String field : HELD_FIELDS.keySet()) pageIndex.mergeHeld(root, field);

        // written back last, so a field this build does not model survives a round trip
        for (Map.Entry<String, Object> entry : unknownSharedFields.entrySet())
        {
            root.put(entry.getKey(), entry.getValue());
        }

        return root;
    }

    /** The key an exported file carries its configuration under; its presence tells the two formats apart. */
    public static final String EXPORT_CONFIGURATION = "configuration";

    /** The key an exported file carries the track decisions under. */
    public static final String EXPORT_SHARED = "shared";

    /** Everything this store holds, as deep-copied JSON, for a caller that may put it back (the editor's Cancel). */
    public JSONObject snapshotSetup()
    {
        JSONObject out = new JSONObject();

        out.put("shared", sharedFields());

        JSONObject copies = new JSONObject();

        for (Map.Entry<String, JSONObject> entry : configurations.entrySet())
        {
            copies.put(entry.getKey(), new JSONObject(entry.getValue().toString()));
        }

        out.put("configurations", copies);
        out.put("active", activeConfiguration == null ? JSONObject.NULL : activeConfiguration);

        return out;
    }

    /** Puts back what snapshotSetup took; a snapshot that will not read leaves the setup as it was and throws. */
    public void restoreSetup(JSONObject was)
    {
        if (was == null) return;

        // Taken FIRST, so an unreadable snapshot (a note from another build) changes nothing, as `load()` promises.
        JSONObject wasThere = snapshotSetup();

        try
        {
            readSnapshot(was);
        }
        catch (RuntimeException unreadable)
        {
            readSnapshot(wasThere);

            throw unreadable;
        }
    }

    /** Replaces the whole setup with a snapshot; empties before reading, so only safe beside a snapshot taken first. */
    void readSnapshot(JSONObject was)
    {
        clearShared();
        readShared(was.getJSONObject("shared"));

        configurations.clear();

        JSONObject copies = was.getJSONObject("configurations");

        for (String name : copies.keySet())
        {
            configurations.put(name, new JSONObject(copies.getJSONObject(name).toString()));
        }

        activeConfiguration = was.isNull("active") ? null : was.getString("active");
    }

    /** Empties the shared half, leaving the configurations alone. */
    void clearShared()
    {
        for (Kept k : kept()) k.clear();

        unknownSharedFields.clear();
        pageNamesWhenWritten.clear();
        heldForAbsentPages.clear();
        pageIdConflicts.clear();
    }

    /** Creates a configuration, optionally as a copy of one (null copyFrom for empty); a copy takes everything. */
    public void createConfiguration(String name, String copyFrom) throws IOException
    {
        createConfiguration(name, copyFrom, true);
    }

    /**
     * The same, choosing whether the copy takes where the trains stand and the timetable.
     *
     * @throws IOException when the name is in use
     */
    public void createConfiguration(String name, String copyFrom, boolean withTrains) throws IOException
    {
        // Duplicating onto an existing name would replace it silently.
        if (configurations.containsKey(name)) throw new IOException(ERROR_NAME_IN_USE);

        // ANOTHER CONFIGURATION'S FILE, refused as that and naming it
        refuseASharedFile(name, null);

        JSONObject source = copyFrom == null ? null : configurations.get(copyFrom);

        JSONObject created = source == null
            ? new JSONObject()
            : new JSONObject(source.toString());

        created.put("name", name);

        if (source != null && !withTrains) withoutTrains(created);

        configurations.put(name, created);

        if (activeConfiguration == null) activeConfiguration = name;
    }

    /** Replaces the saved configuration of this name with a full copy of another, in one step. */
    public void replaceConfiguration(String name, String copyFrom)
    {
        JSONObject copy = new JSONObject(configurations.get(copyFrom).toString());
        copy.put("name", name);
        configurations.put(name, copy);
    }

    /** Takes every train and the timetable out of a configuration, in place, with entries an older build set aside. */
    private static void withoutTrains(JSONObject configuration)
    {
        JSONObject points = configuration.optJSONObject("points");

        if (points != null)
        {
            for (String key : points.keySet())
            {
                JSONObject point = points.optJSONObject(key);

                if (point == null) continue;

                point.remove(AutonomyBuilder.LOCOMOTIVE);
                point.remove(AutonomyBuilder.FACING);
                point.remove("arrivedFrom");
                point.remove("arrivedAlong");
            }
        }

        JSONObject globals = configuration.optJSONObject("globals");

        if (globals != null)
        {
            globals.remove("timetable");
            globals.remove(Layout.PAUSED_LOCOMOTIVES);
        }

        configuration.remove(ENTRIES_SET_ASIDE);
    }

    /**
     * Brings in a configuration from an exported file under the given name; a name sharing another configuration's file
     * is refused, as in `createConfiguration`.
     *
     * @throws IOException when the name would share a file with a configuration already here
     */
    public void importConfiguration(String name, JSONObject configuration) throws IOException
    {
        // ANOTHER CONFIGURATION'S FILE, refused as that and naming it
        refuseASharedFile(name, null);

        JSONObject imported = new JSONObject(configuration.toString());

        imported.put("name", name);

        configurations.put(name, imported);

        if (activeConfiguration == null) activeConfiguration = name;
    }

    public void renameConfiguration(String from, String to) throws IOException
    {
        // Refused, not overwritten: renaming A onto B would replace B and delete B's file.
        if (!from.equals(to) && configurations.containsKey(to)) throw new IOException(ERROR_NAME_IN_USE);

        // ANOTHER CONFIGURATION'S FILE, refused as that and naming it
        if (!from.equals(to)) refuseASharedFile(to, from);

        JSONObject configuration = configurations.remove(from);

        if (configuration == null) return;

        configuration.put("name", to);
        configurations.put(to, configuration);

        if (from.equals(activeConfiguration)) activeConfiguration = to;

        File old = configurationFile(from);
        File now = configurationFile(to);

        // MOVED and rewritten, not deleted first (the configuration would be on disk nowhere, and load() scans the
        // folder); the rewrite makes the file agree with its name.  A failure is raised, so memory and disk agree.
        if (old.isFile())
        {
            try
            {
                // Only if there is somewhere to go (File.equals ignores case on Windows); the REWRITE still happens.
                if (!old.equals(now)) Files.move(old.toPath(), now.toPath(), StandardCopyOption.REPLACE_EXISTING);

                writeJson(now, configuration);
                lacking.files.remove(old);
                lacking.files.remove(now);
            }
            catch (IOException e)
            {
                // Back to where we were, on disk and in memory, or load() would find the configuration twice.
                if (now.isFile() && !old.isFile())
                {
                    try
                    {
                        Files.move(now.toPath(), old.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    }
                    catch (IOException hopeless)
                    {
                        // nothing further can be done here; the data is still on disk under one name
                    }
                }

                configurations.remove(to);
                configurations.put(from, configuration);
                configuration.put("name", from);

                if (to.equals(activeConfiguration)) activeConfiguration = from;

                throw new IOException(I18n.f("autosetup.ui.errorRenameConfigurationFailed", from));
            }
        }
    }

    /**
     * Deletes a configuration, refusing the last: a setup with no configuration is a state no UI acts on.
     *
     * @throws IOException if it is the only configuration left
     */
    public void deleteConfiguration(String name) throws IOException
    {
        if (!configurations.containsKey(name)) return;

        // The FILE decides, as load() scans the folder: a file held open by a sync client would return next session.
        File file = configurationFile(name);

        if (file.isFile() && !file.delete())
        {
            // A sentence, because the caller shows this as the whole dialog.
            throw new IOException(I18n.f("autosetup.ui.errorDeleteConfigurationFailed", name));
        }

        lacking.files.remove(file);
        configurations.remove(name);

        if (name.equals(activeConfiguration))
        {
        // The last may go; with none left nothing is active, as every layout starts.
            activeConfiguration = configurations.isEmpty()
                ? null : configurations.keySet().iterator().next();
        }
    }

    /**
     * Removes the whole setup: every configuration, decision and file; the diagram is untouched (captions live here).
     *
     * @throws IOException if a file could not be removed; memory is cleared either way
     */
    public void deleteEverything() throws IOException
    {
        List<String> failed = new ArrayList<>();

        for (String name : new ArrayList<>(configurations.keySet()))
        {
            File file = configurationFile(name);

            if (file.isFile() && !file.delete()) failed.add(file.getName());
        }

        File setup = setupFile();

        if (setup.isFile() && !setup.delete()) failed.add(setup.getName());

        // And the pre-edit note: left behind, the next session build would find it and restore the whole deleted setup.
        File note = editNote.beforeEditFile();

        if (note.isFile() && !note.delete()) failed.add(note.getName());

        clear();
        lacksNothing(true);

        // Only if it is now empty: a folder somebody keeps something else in is not this method's to remove.
        File folder = folder();

        String[] left = folder.list();

        if (folder.isDirectory() && left != null && left.length == 0) folder.delete();

        if (!failed.isEmpty()) throw new IOException(String.join(", ", failed));
    }

    // keeping up with the diagram

    /** Follows a page rename across the shared file and every configuration, as every key begins with a page name. */
    public void renamePage(String from, String to)
    {
        // Each collection knows which halves name squares (a caption: its text's square AND a station's).
        for (Kept k : kept()) k.renamePage(from, to);

        // AND the numbering (OB-092), or the next save finds no id and writes the bare NAME into excludedPages, read
        // back as an ID; a rename moves the name, not the number.
        String renamedId = pageNameToId.remove(from);

        if (renamedId != null)
        {
            pageNameToId.put(to, renamedId);
            pageIdToName.put(renamedId, to);

            // And what that id was CALLED when written, or saves before the next load warn of a stale name; transient.
            pageNamesWhenWritten.put(renamedId, to);
        }

        // Configurations key by tile too, or a rename drops every placement, home, terminus and length.
        for (JSONObject configuration : configurations.values())
        {
            if (!configuration.has("points")) continue;

            JSONObject points = configuration.getJSONObject("points");
            JSONObject renamedPoints = new JSONObject();

            for (String key : points.keySet()) renamedPoints.put(SquareMaps.rekeyOne(key, from, to), points.get(key));

            configuration.put("points", renamedPoints);
        }

        // AND the names made from the page's name (timetable legs, a train's road): an unnamed square is "page x,y".
        final Pattern made = Pattern.compile("^" + Pattern.quote(from) + " (\\d+,\\d+)( \\(.*)?$");

        for (JSONObject configuration : configurations.values())
        {
            SquareMaps.renameStoredPoints(configuration, name ->
            {
                java.util.regex.Matcher m = made.matcher(name);

                return m.matches() ? to + " " + m.group(1) + (m.group(2) == null ? "" : m.group(2)) : name;
            });
        }
    }

    /**
     * Forgets all about a deleted page (renamePage's counterpart), even names for its squares held on OTHER pages;
     * returns the squares forgotten.
     */
    public int deletePage(String page)
    {
        if (page == null) return 0;

        Set<TileKey> squares = new LinkedHashSet<>();

        // Every square the page names, key OR value (a signal, blocker or portal far end may have no entry of its own).
        for (Kept k : kept()) k.squaresOn(page, squares);

        forgetSquares(squares);

        // Keyed by PAGE, not square, so forgetSquares misses it; a later page of that name would start excluded.
        excludedPages.remove(page);

        // A page that is gone cannot be one the operator is keeping; the name would apply to the next page created.
        keptDespiteRepeats.remove(page);

        // And its name's record: `pagesNotLoaded` walks it, warning at every editor save (FR-018 cannot clear it).
        pageNamesWhenWritten.values().remove(page);

        // And out of the index `sharedFields` builds "pages" from; safe for the id floor: the page's settings are gone.
        String deletedId = pageNameToId.remove(page);

        if (deletedId != null) pageIdToName.remove(deletedId);

        // And the configurations, which key by square too (see renamePage).
        for (JSONObject configuration : configurations.values())
        {
            if (!configuration.has("points")) continue;

            JSONObject points = configuration.getJSONObject("points");

            for (String key : new LinkedHashSet<>(points.keySet()))
            {
                int at = key.lastIndexOf('#');

                if (SquareMaps.isOnPage(at >= 0 ? key.substring(0, at) : key, page)) points.remove(key);
            }
        }

        return squares.size();
    }

    /** Squares built over, their setup about track now gone: paste, copy and palette drops (moveTiles covers moves). */
    public void forgetTiles(Collection<TileKey> tiles)
    {
        moveTiles(null, tiles);
    }

    /**
     * Follows moved tiles, which would otherwise leave their setup behind (everything is keyed by SQUARE).  The whole
     * set in one call: in a group dragged one square right every source lands on another, so moving them in sequence
     * destroys data the next read needs.  A moving square takes what is written about it; a square only NAMED by
     * something else is repointed where it stands; a tile moved onto a non-moving square replaces what was there.
     */
    public void moveTiles(Map<TileKey, TileKey> moves)
    {
        moveTiles(moves, null);
    }

    /**
     * One diagram edit: moves and built-over squares (either may be null) at once, so no caller gets the ORDER wrong.
     */
    public boolean moveTiles(Map<TileKey, TileKey> moves, Collection<TileKey> builtOver)
    {
        Map<TileKey, TileKey> byKey = new LinkedHashMap<>();

        if (moves != null)
        {
            for (Map.Entry<TileKey, TileKey> move : moves.entrySet())
            {
                if (move.getKey() == null || move.getValue() == null) continue;

                if (move.getKey().equals(move.getValue())) continue;

                byKey.put(move.getKey(), move.getValue());
            }
        }

        // Every square LANDED ON and not moving away, which the arriving tile overwrites: the loops below overwrite
        // only where the source had something, so plain track dragged onto a station would keep its name and signals.
        // A landing square that is also a source travels with its entry.
        Set<TileKey> landing = new LinkedHashSet<>();

        for (TileKey to : byKey.values())
        {
            if (!byKey.containsKey(to)) landing.add(to);
        }

        // And the squares built over by something other than a move: a bulk column edit clears the whole destination.
        for (TileKey over : SquareMaps.asKeys(builtOver))
        {
            if (!byKey.containsKey(over)) landing.add(over);
        }

        // Sparing arriving tiles' labels (see forgetSquares): a platform nudged down lands ON its own label.  The
        // answer is WHETHER ANYTHING WAS FOUND, for the caller's "did this change something".
        boolean changed = forgetSquares(landing, byKey);

        if (byKey.isEmpty()) return changed;

        // Both halves follow, the value REPOINTED (a caption on a square that stayed names the station that moved);
        // moveKeys asks a key its square (FR-013).
        for (Kept k : kept()) k.move(byKey);

        // The configurations key by tile as well (see renamePage).
        for (JSONObject configuration : configurations.values())
        {
            if (!configuration.has("points")) continue;

            JSONObject points = configuration.getJSONObject("points");
            JSONObject moved = new JSONObject();

            // The ones staying put first, so an arriving tile replaces what was there.  Keys are the PRINTED form, so
            // each is parsed before asking `byKey` (FR-013): containsKey(aString) compiles but is always false.
            for (String key : points.keySet())
            {
                TileKey tile = parseTileKey(key);

                if (tile == null || !byKey.containsKey(tile)) moved.put(key, points.get(key));
            }

            for (String key : points.keySet())
            {
                TileKey tile = parseTileKey(key);

                if (tile != null && byKey.containsKey(tile)) moved.put(byKey.get(tile).toString(), points.get(key));
            }

            configuration.put("points", moved);
        }

        // AND names made from a moved square's place (timetable legs, a train's road): an unnamed square is "page x,y"
        for (JSONObject configuration : configurations.values())
        {
            SquareMaps.renameStoredPoints(configuration, name ->
            {
                for (Map.Entry<TileKey, TileKey> move : byKey.entrySet())
                {
                    String was = GraphReducer.generatedName(move.getKey());

                    if (name.equals(was) || name.startsWith(was + " ("))
                    {
                        return GraphReducer.generatedName(move.getValue()) + name.substring(was.length());
                    }
                }

                return name;
            });
        }

        // A real move always changes the keys it is given; the answer above matters only for the built-over half.
        return true;
    }

    /** Everything held about one page, as something restorePage (only) can put back for the editor's undo. */
    public Map<String, Object> snapshotPage(String page)
    {
        Map<String, Object> out = new LinkedHashMap<>();

        if (page == null) return out;

        // Keyed by file name; a collection with nothing to snapshot (`excludedPages`) puts null.  Lists are COPIED, or
        // editing them changes the snapshot.
        for (Kept k : kept()) out.put(k.json, k.snapshotOf(page));

        // The configurations key by tile too: a snapshot without them restores half a station.
        Map<String, JSONObject> points = new LinkedHashMap<>();

        for (Map.Entry<String, JSONObject> entry : configurations.entrySet())
        {
            if (!entry.getValue().has("points")) continue;

            JSONObject from = entry.getValue().getJSONObject("points");
            JSONObject kept = new JSONObject();

            for (String key : from.keySet())
            {
                // Deep: setPointProperty writes straight into the object a shared snapshot would hold.
                if (!SquareMaps.isOnPage(key, page)) continue;

                Object value = from.get(key);

                kept.put(key, value instanceof JSONObject
                    ? new JSONObject(((JSONObject) value).toString()) : value);
            }

            points.put(entry.getKey(), kept);
        }

        out.put("configurations", points);

        return out;
    }

    /** Puts a page back as snapshotPage found it: everything keyed to that page is dropped first; null does nothing. */
    @SuppressWarnings("unchecked")
    public void restorePage(String page, Map<String, Object> snapshot)
    {
        if (page == null || snapshot == null) return;

        // By the names snapshotPage wrote; an older build's snapshot lacks collections added since, read as "none".
        for (Kept k : kept()) k.restoreTo(page, snapshot.get(k.json));

        Map<String, JSONObject> points = (Map<String, JSONObject>) snapshot.get("configurations");

        if (points == null) return;

        for (Map.Entry<String, JSONObject> entry : configurations.entrySet())
        {
            if (!entry.getValue().has("points")) continue;

            JSONObject live = entry.getValue().getJSONObject("points");
            JSONObject rebuilt = new JSONObject();

            for (String key : live.keySet())
            {
                if (!SquareMaps.isOnPage(key, page)) rebuilt.put(key, live.get(key));
            }

            JSONObject was = points.get(entry.getKey());

            if (was != null)
            {
                // Copied on the way back too: the editor may undo again, and the next edit would write through it.
                for (String key : was.keySet())
                {
                    Object value = was.get(key);

                    rebuilt.put(key, value instanceof JSONObject
                        ? new JSONObject(((JSONObject) value).toString()) : value);
                }
            }

            entry.getValue().put("points", rebuilt);
        }
    }

    /** The same for a set PAIRED ACROSS PAGES (`disabledPortals`): either end counts, or undo restores half a pair. */
    Set<TileKey> membersOnPageEitherEnd(Set<TileKey> from, String page)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey key : from)
        {
            if (SquareMaps.isOnPage(key, page) || SquareMaps.isOnPage(getPortalPartner(key), page)) out.add(key);
        }

        return out;
    }

    /** Puts a paired set's page back, both ends of each pair, per the pairing NOW: `portals` is restored first. */
    void putPairedMembersBack(Set<TileKey> into, String page, Set<TileKey> was)
    {
        for (Iterator<TileKey> keys = into.iterator(); keys.hasNext();)
        {
            TileKey key = keys.next();

            if (SquareMaps.isOnPage(key, page) || SquareMaps.isOnPage(getPortalPartner(key), page)) keys.remove();
        }

        if (was != null) into.addAll(was);
    }

    /** Lets go of everything held ABOUT a set of squares and what POINTS AT them. */
    private boolean forgetSquares(Set<TileKey> squares)
    {
        return forgetSquares(squares, null);
    }

    /** As above; `arriving` (MOVING squares to their destinations) spares a label to be built over by what it names. */
    private boolean forgetSquares(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
    {
        if (squares == null || squares.isEmpty()) return false;

        boolean any = false;

        for (Kept k : kept()) any |= k.forget(squares, arriving);

        // The configurations key by square as well - facings, placements, homes, lengths
        for (JSONObject configuration : configurations.values())
        {
            if (!configuration.has("points")) continue;

            JSONObject points = configuration.getJSONObject("points");

            for (TileKey key : squares) any |= points.remove(key.toString()) != null;
        }

        return any;
    }

    /** What a reconciliation found.  Nothing is acted on silently: a changing diagram should be visible. */
    public static class Reconciliation
    {
        /** Nothing was reconciled, for callers that decline to prune (AutonomySession.save, mid-renumber). */
        public Reconciliation()
        {
        }

        private final List<String> droppedTileProperties = new ArrayList<>();
        private final List<String> forgottenNames = new ArrayList<>();
        private final Map<String, List<String>> namesStillReferenced = new LinkedHashMap<>();
        private final List<String> declinedBecauseAbsent = new ArrayList<>();

        /**
         * A reconciliation not done, with the pages that stopped it: put one back before its id is retired.
         *
         * @param absent the pages the setup knows about that are not loaded; empty when a suspect numbering refused
         */
        public static Reconciliation declined(List<String> absent)
        {
            Reconciliation out = new Reconciliation();

            if (absent != null) out.declinedBecauseAbsent.addAll(absent);

            return out;
        }

        /** Pages not loaded when a save declined to reconcile; empty if none was or a suspect numbering refused. */
        public List<String> getDeclinedBecauseAbsent()
        {
            return Collections.unmodifiableList(this.declinedBecauseAbsent);
        }

        /** Whether this reconciliation was refused rather than simply finding nothing. */
        public boolean wasDeclined()
        {
            return !this.declinedBecauseAbsent.isEmpty();
        }

        /** Lengths and directions removed with their tile: a deleted tile starts over. */
        public List<String> getDroppedTileProperties()
        {
            return Collections.unmodifiableList(droppedTileProperties);
        }

        /** Names dropped because their tile is gone and nothing referred to them; reported so the loss is visible. */
        public List<String> getForgottenNames()
        {
            return Collections.unmodifiableList(forgottenNames);
        }

        /** Gone tiles' names still referenced (timetable, home, placement), to referrers; for a person to resolve. */
        public Map<String, List<String>> getNamesStillReferenced()
        {
            return Collections.unmodifiableMap(namesStillReferenced);
        }

        public boolean isClean()
        {
            return droppedTileProperties.isEmpty() && forgottenNames.isEmpty()
                && namesStillReferenced.isEmpty();
        }
    }

    /**
     * Brings the setup into line with a changed diagram: lengths and directions go with their tile, a NAME stays only
     * while referred to; all is reported.
     */
    public Reconciliation reconcile(Set<TileKey> existing)
    {
        Reconciliation report = new Reconciliation();

        Set<TileKey> keys = new LinkedHashSet<>();

        for (TileKey tile : existing) keys.add(tile);

        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(tileLengths, keys)));
        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(tileDirections, keys)));
        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(barredArrivals, keys)));
        // dropMissing tests the KEY, but VALUES are squares too: else the next tile drawn there INHERITS the pairing.
        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(stationSignals, keys)));
        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(blockedPoints, keys)));
        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(entrySignals, keys)));

        // A guard whose square is gone keeps its address, unreported (FR-326); one known by square alone goes, reported
        for (boolean entry : new boolean[] {true, false}) guards(entry).values().forEach(list -> list.stream()
            .filter(guard -> guard.address <= 0 && guard.square != null && !keys.contains(guard.square))
            .forEach(guard -> report.droppedTileProperties.add((entry ? "entry guard" : "protecting")
                + " signal at " + guard.square)));
        eachGuard(clearing(signal -> !keys.contains(signal)));

        // And squares holding a station back: one that is gone cannot be satisfied, and would be INHERITED.
        SquareMaps.dropPointers(blockedPoints, blocker -> !keys.contains(blocker),
            blocker -> report.droppedTileProperties.add("restriction watching " + blocker));

        // linkNames and disabledPortals, kept BY SQUARE, would be INHERITED by the next link drawn there; reported.
        report.droppedTileProperties.addAll(SquareMaps.asStrings(SquareMaps.dropMissing(linkNames, keys)));

        for (TileKey key : SquareMaps.dropMissingMembers(disabledPortals, keys))
        {
            report.droppedTileProperties.add("link switched off at " + key);
        }

        // A caption goes when either end of it does: the square it is drawn on, or the sensor it is about.
        report.droppedTileProperties.addAll(reconcileCaptions(keys));

        List<TileKey> goneTiles = new ArrayList<>();

        for (TileKey key : pointNames.keySet())
        {
            if (!keys.contains(key)) goneTiles.add(key);
        }

        // Squares, not printed forms (FR-013): `pointNames.get(aString)` compiles (it takes Object) and does nothing.
        for (TileKey key : goneTiles)
        {
            String name = pointNames.get(key);

            List<String> referrers = whatReferences(name);

            if (referrers.isEmpty())
            {
                pointNames.remove(key);
                stations.remove(key);
                report.forgottenNames.add(name + " (" + key + ")");
            }
            else
            {
                report.namesStillReferenced.put(name, referrers);
            }
        }

        // Stations never NAMED, which the loop above (over names) misses: left behind, a sensor drawn there later is
        // silently a station and checkNames raises a blocking UNNAMED_STATION.  A named one is kept above while
        // referenced.
        List<TileKey> orphanStations = new ArrayList<>();

        for (TileKey key : stations)
        {
            if (!keys.contains(key) && !pointNames.containsKey(key)) orphanStations.add(key);
        }

        // Squares here too, as with goneTiles above.
        for (TileKey key : orphanStations)
        {
            stations.remove(key);
            report.droppedTileProperties.add("station at " + key);
        }

        // a portal whose partner is gone is half a pairing, which is worse than none
        List<String> brokenPairings = new ArrayList<>();

        for (Map.Entry<TileKey, TileKey> entry : portals.entrySet())
        {
            if (!keys.contains(entry.getKey()) || !keys.contains(entry.getValue()))
            {
                brokenPairings.add(entry.getKey().toString());
            }
        }

        for (String key : brokenPairings)
        {
            unpairPortal(parseTileKey(key));
            report.droppedTileProperties.add("pairing at " + key);
        }

        return report;
    }

    /** All in the configurations naming this Point; deliberately textual, as this class does not know their schemas. */
    private List<String> whatReferences(String pointName)
    {
        List<String> out = new ArrayList<>();

        if (pointName == null || pointName.isEmpty()) return out;

        String quoted = JSONObject.quote(pointName);

        for (Map.Entry<String, JSONObject> entry : configurations.entrySet())
        {
            if (entry.getValue().toString().contains(quoted)) out.add(entry.getKey());
        }

        return out;
    }

    /** Adapts this store to what the reducer asks for. */
    public GraphReducer.Authored asAuthored()
    {
        return new GraphReducer.Authored()
        {
            @Override
            public String getPointName(TileKey tile)
            {
                return AutonomyCompanionStore.this.getPointName(tile);
            }

            @Override
            public boolean isStation(TileKey tile)
            {
                return AutonomyCompanionStore.this.isStation(tile);
            }

            @Override
            public int getTileLength(TileKey tile)
            {
                return AutonomyCompanionStore.this.getTileLength(tile);
            }

            @Override
            public boolean isTileLengthAnswered(TileKey tile)
            {
                return AutonomyCompanionStore.this.isTileLengthAnswered(tile);
            }
        };
    }

    /** Applies everything stored here to a tile graph: the portal pairings and the directions. */
    public void applyTo(TileGraph graph)
    {
        for (Map.Entry<TileKey, TileKey> entry : portals.entrySet())
        {
            TileKey from = entry.getKey();
            TileKey to = entry.getValue();

            if (from != null && to != null) graph.pairPortals(from, to);
        }

        for (TileKey id : disabledPortals)
        {
            TileKey tile = id;

            if (tile != null) graph.disablePortal(tile);
        }

        for (Map.Entry<DirectionKey, String> entry : tileDirections.entrySet())
        {
            try
            {
                graph.setDirection(entry.getKey().square(), entry.getKey().getRouteId(),
                    Direction.valueOf(entry.getValue()));
            }
            catch (RuntimeException e)
            {
                // a direction naming a route the tile no longer has is simply not applied
            }
        }

        // AND A CROSSING'S TWO HALVES AGREE: a direction on one half of an ex-turnout crossing ran one way there alone
        graph.settleCrossingHalves();

        // EVERY SQUARE RUNS AS ITS ARROWS SHOW (OB-351): a road shut under an open arrow opens; the session saves it.
        graph.normalizeToArms();

        // EVERY RUN RUNS ONE WAY ALONG ITS LENGTH (OB-361): a square saying more than its run gets the run's narrowest
        // direction; written back likewise.
        graph.normalizeRuns();
    }

    // internals

    /**
     * Every shared field this version writes.  A field NOT listed is treated as a newer build's, kept aside on load and
     * written back after the real one, reverting edits to it: anything added to save() has to be added here.
     */
    private static final Set<String> KNOWN_SHARED_NOT_A_COLLECTION =
        new LinkedHashSet<>(Arrays.asList("version", "activeConfiguration", "pages"));

    /**
     * Every shared field name this build knows, by its name in the FILE; others are a NEWER build's (a LOAD keeps them,
     * an id-translating import leaves them out).  Derived from the registry, so no collection reads as unknown.
     */
    Set<String> knownShared()
    {
        Set<String> known = new LinkedHashSet<>(KNOWN_SHARED_NOT_A_COLLECTION);

        for (Kept k : kept())
        {
            known.add(k.json);
            if (k instanceof GuardMapKept) known.add(((GuardMapKept) k).addresses);
        }

        return known;
    }

    /** What a held field's values are made of; an entry is held when ANY square it names is on a page not loaded. */
    enum Held
    {
        /** keyed by a square; the value is not one */
        PLAIN,
        /** keyed by a square; the value is a square */
        SQUARE_VALUE,
        /** keyed by a square; the value is one square or an array of them */
        SQUARE_LIST_VALUE,
        /** a bare list of squares */
        SQUARE_LIST,
        /** a bare list of whole PAGES, so the element is the page part itself */
        PAGE_LIST
    }

    /**
     * Every shared field that can be held for an absent page, and what its values are made of.  ONE list for hold and
     * merge, or a field in only one comes back with an ID where a NAME belongs, or a save deletes it (OB-067).
     */
    static final Map<String, Held> HELD_FIELDS = heldFields();

    /**
     * Collections held back while their page is not loaded, with their FILE shape; a METHOD for the guard to name;
     * static, so the OB-025 registry does not cover it.
     */
    private static Map<String, Held> heldFields()
    {
        Map<String, Held> fields = new LinkedHashMap<>();

        fields.put("pointNames", Held.PLAIN);
        fields.put("tileLengths", Held.PLAIN);
        fields.put("tileDirections", Held.PLAIN);
        fields.put("barredArrivals", Held.PLAIN);
        fields.put("linkNames", Held.PLAIN);
        fields.put("portals", Held.SQUARE_VALUE);
        fields.put("captions", Held.SQUARE_VALUE);
        fields.put("stationSignals", Held.SQUARE_LIST_VALUE);
        fields.put("entrySignals", Held.SQUARE_LIST_VALUE);
        fields.put("stationSignalAddresses", Held.SQUARE_LIST_VALUE);
        fields.put("entrySignalAddresses", Held.SQUARE_LIST_VALUE);
        fields.put("blockedPoints", Held.SQUARE_LIST_VALUE);
        fields.put("stations", Held.SQUARE_LIST);
        fields.put("disabledLinks", Held.SQUARE_LIST);
        fields.put("excludedPages", Held.PAGE_LIST);
        fields.put("keptDespiteRepeats", Held.PAGE_LIST);

        return Collections.unmodifiableMap(fields);
    }

    /**
     * Reads the shared half of a setup object in, over a store already emptied of it; split from load() so importing
     * can put a MERGED object through the same reading.  The active configuration is not read.
     *
     * @param wholeRoot the shared object as it came off disk, NOT the local `root` (the copy with absent pages
     *     filtered out); the difference is load-bearing
     */
    void readShared(JSONObject wholeRoot)
    {
        // FIRST: everything below is translated out of page ids and needs what they were called when written.
        PageIndex.readStringMap(wholeRoot, "pages", pageNamesWhenWritten);

        // Entries naming a page not loaded are held, not read with the file's id standing in for a name (OB-067).
        JSONObject root = pageIndex.withoutAbsentPages(wholeRoot);

        // Read AND translated per field (FR-013), so no stored keys sit in a field read as memory keys (OB-067);
        // `excludedPages` holds page NAMES and says why itself.
        for (Kept k : kept()) k.read(root);

        pageIdConflicts.clear();

        for (Map.Entry<String, String> entry : pageNamesWhenWritten.entrySet())
        {
            String nowCalled = pageIdToName.get(entry.getKey());

            if (nowCalled == null || nowCalled.equals(entry.getValue())) continue;

            // The id now carries a different name: renamed (same page, old name gone from the index) or renumbered (a
            // DIFFERENT page holds this id, so adopting its settings would attach them to the wrong track).
            if (pageNameToId.containsKey(entry.getValue())) pageIdConflicts.put(entry.getValue(), nowCalled);
        }

        // From the whole object, not the filtered copy: an unmodeled field is written back verbatim.
        for (String key : wholeRoot.keySet())
        {
            if (!knownShared().contains(key)) unknownSharedFields.put(key, wholeRoot.get(key));
        }
    }

    // The kept collections (OB-025)

    /** Built on first use: a field initializer would hold nulls for the collections declared below it. */
    private List<Kept> kept;

    /** Every collection of settings the store keeps: the list a new one is added to. */
    private List<Kept> kept()
    {
        if (kept != null) return kept;

        List<Kept> all = new ArrayList<>();

        all.add(new MapKept<>(this, "pointNames", pointNames, pageIndex::translateKeys, pageIndex::readSquareMap));
        all.add(new SquareSetKept(this, "stations", stations));
        all.add(new MapKept<>(this, "tileLengths", tileLengths, pageIndex::translateLengths,
            pageIndex::readSquareIntMap));
        all.add(new DirectionMapKept(this, "tileDirections", tileDirections));
        all.add(new MapKept<>(this, "barredArrivals", barredArrivals, pageIndex::translateKeys,
            pageIndex::readSquareMap));
        all.add(new GuardMapKept(this, "stationSignals", "stationSignalAddresses", stationSignals));
        all.add(new GuardMapKept(this, "entrySignals", "entrySignalAddresses", entrySignals));
        all.add(new ListMapKept(this, "blockedPoints", blockedPoints));
        all.add(new PairMapKept(this, "portals", portals, false));
        all.add(new PairMapKept(this, "captions", captions, true));
        all.add(new MapKept<>(this, "linkNames", linkNames, pageIndex::translateKeys, pageIndex::readSquareMap));
        all.add(new PageSetKept(this, "excludedPages", excludedPages));

        // Page NAMES, translated on write like `excludedPages`, so a rename carries the decision with it.
        all.add(new PageSetKept(this, "keptDespiteRepeats", keptDespiteRepeats));
        // Called disabledLinks in the file and disabledPortals in the code.  Named once, here.
        all.add(new SquareSetKept(this, "disabledLinks", disabledPortals, true));

        kept = all;

        return kept;
    }

    private void clear()
    {
        // One list, walked by clear and clearShared alike, or a pairing made since the last save survives a discard.
        for (Kept k : kept()) k.clear();

        unknownSharedFields.clear();
        pageNamesWhenWritten.clear();
        heldForAbsentPages.clear();
        pageIdConflicts.clear();
        configurations.clear();
        activeConfiguration = null;
    }

    File folder()
    {
        return new File(layoutFolder, FOLDER);
    }

    /**
     * The lowest version that can read what is about to be written: 2 where a station carries several signals, else 1,
     * so most setups stay readable by the previous build.
     */
    int versionWritten()
    {
        for (List<GuardSignal> signals : stationSignals.values())
        {
            if (squaresOf(signals).size() > 1) return 2;
        }

        return 1;
    }

    private File setupFile()
    {
        return new File(folder(), SETUP_FILE);
    }

    File configurationFile(String name)
    {
        return new File(folder(), CONFIGURATION_PREFIX + CS2File.sanitizeFilename(name) + ".json");
    }

    /**
     * The configuration (other than `except`) whose file this name would be written to, or null; sanitizing is many to
     * one ("Night: Yard" and "Night_ Yard").  Checked at create, import and rename.
     */
    private String fileNameTaken(String name, String except)
    {
        File wanted = configurationFile(name);

        for (String existing : configurations.keySet())
        {
            if (existing.equals(name) || existing.equals(except)) continue;

            if (configurationFile(existing).equals(wanted)) return existing;
        }

        return null;
    }

    /**
     * Refuses a name saved in another configuration's file, naming it (not `ERROR_NAME_IN_USE`, which would mislead).
     *
     * @throws IOException a `NameSharesAFile`, naming the configuration that already owns that file
     */
    private void refuseASharedFile(String name, String except) throws IOException
    {
        String owner = fileNameTaken(name, except);

        if (owner != null) throw new NameSharesAFile(owner);
    }

    void writeJson(File target, final JSONObject json) throws IOException
    {
        final byte[] bytes = json.toString(2).getBytes(StandardCharsets.UTF_8);

        Util.writeAtomically(target, new Util.StreamWriter()
        {
            @Override
            public void write(java.io.OutputStream out) throws IOException
            {
                out.write(bytes);
            }
        });
    }

    // captions

    /** The square a caption is about: the sensor's square, or null when no caption is drawn on `captionTile`. */
    public TileKey getCaptionTarget(TileKey captionTile)
    {
        if (captionTile == null) return null;

        return captions.get(captionTile);
    }

    /**
     * Draws a station's caption on a square (null stationTile clears).  One caption per square; the session removes old
     * ones when a new one is chosen (OB-256), and the setup check reports a station drawn twice on a page (OB-341).
     */
    public void setCaption(TileKey captionTile, TileKey stationTile)
    {
        if (captionTile == null) return;

        if (stationTile == null)
        {
            captions.remove(captionTile);
            return;
        }

        captions.put(captionTile, stationTile);
    }

    /** Every square carrying a caption about this sensor; possibly none. */
    public Set<TileKey> captionsFor(TileKey stationTile)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        if (stationTile == null) return out;

        // As SQUARES (FR-013): `wanted.equals(entry.getValue())` on printed forms compiles and is always false.
        for (Map.Entry<TileKey, TileKey> entry : captions.entrySet())
        {
            if (stationTile.equals(entry.getValue()))
            {
                TileKey where = entry.getKey();

                if (where != null) out.add(where);
            }
        }

        return out;
    }

    /** Every caption, as caption square to sensor square. */
    public Map<TileKey, TileKey> getCaptions()
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, TileKey> entry : captions.entrySet())
        {
            TileKey where = entry.getKey();
            TileKey what = entry.getValue();

            if (where != null && what != null) out.put(where, what);
        }

        return out;
    }

    /** Forgets each caption whose station or page went, returning which; its text's square need NOT hold anything. */
    private List<String> reconcileCaptions(Set<TileKey> existing)
    {
        Set<String> pagesLeft = new LinkedHashSet<>();

        for (TileKey tile : existing)
        {
            if (tile != null) pagesLeft.add(tile.getPage());
        }

        List<String> dropped = new ArrayList<>();

        for (Map.Entry<TileKey, TileKey> entry : new LinkedHashMap<>(captions).entrySet())
        {
            TileKey where = entry.getKey();

            boolean pageLeft = where != null && pagesLeft.contains(where.getPage());

            if (pageLeft && existing.contains(entry.getValue())) continue;

            captions.remove(entry.getKey());
            dropped.add(entry.getKey().toString());
        }

        return dropped;
    }

    // Public: the session prunes stale point data by tile and must read a stored key's page to tell "this square is
    // gone" from "this square is on a page autonomy ignores".
    public static TileKey parseTileKey(String key)
    {
        if (key == null) return null;

        int colon = key.lastIndexOf(':');
        int comma = key.lastIndexOf(',');

        if (colon < 0 || comma < colon) return null;

        try
        {
            return new TileKey(key.substring(0, colon),
                Integer.parseInt(key.substring(colon + 1, comma)),
                Integer.parseInt(key.substring(comma + 1)));
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }
}
