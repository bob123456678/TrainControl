package org.traincontrol.automationui;

import org.traincontrol.util.I18n;
import org.traincontrol.base.LayoutDiagram;

import java.io.File;
import java.io.FileOutputStream;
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
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.DirectionKey;
import org.traincontrol.automationui.TileGraph.SquareKeyed;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.Util;
import org.json.JSONException;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Accessory;

/**
 * What the diagram cannot say: names, stations, lengths, directions, and where the locomotives go.  Geometry is
 * re-derived from the track on every build, so this holds only the decisions a person made that reading the diagram
 * would not recover.
 *
 * The files live inside the track diagram folder, so the setup travels with its layout:
 *
 *   config/autonomy/setup.json                 one per layout: names, stations, lengths, directions,
 *                                              portal pairings, excluded pages, the active configuration
 *   config/autonomy/configuration-<name>.json  one per configuration: point properties, placements,
 *                                              homes, exclusions, globals, timetable
 *
 * One file per configuration makes duplicating one a file copy and lets it be handed on alone.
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

    /**
     * What to tell somebody whose configuration name the store refused (a name another configuration has, or one saved
     * in another's file), or `otherwise` for any other failure.
     */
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
    private static final String CONFIGURATION_PREFIX = "configuration-";

    /** Where an earlier build kept a configuration's timetable entries set aside; read only, to bring them back. */
    private static final String ENTRIES_SET_ASIDE = "timetableAside";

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
     * The signals protecting each station, paired by hand (the nearest signal is not always the protecting one); several
     * per station, kept by address so a guard outlives its square (FR-326).
     */
    private final Map<TileKey, List<GuardSignal>> stationSignals = new LinkedHashMap<>();

    /** Squares whose occupancy makes a station unavailable (FR-001), resolved to a Point name only when built. */
    private final Map<TileKey, List<TileKey>> blockedPoints = new LinkedHashMap<>();

    /**
     * Signals thrown red when a train ARRIVES at a station ending its journey (FR-096); only the next route clears one.
     */
    private final Map<TileKey, List<GuardSignal>> entrySignals = new LinkedHashMap<>();

    /** How a square's signal is found on the diagram, for guards known by square alone; null until the diagram is. */
    private Function<TileKey, GuardSignal> signalLookup;

    /** The squares that make a station unavailable while occupied, in the order they were added. */
    public List<TileKey> getBlockingPoints(TileKey station)
    {
        return listOf(blockedPoints, station);
    }

    /** A station's list in one of the square-to-squares maps, as a copy without nulls; empty for none. */
    private static List<TileKey> listOf(Map<TileKey, List<TileKey>> map, TileKey station)
    {
        List<TileKey> out = new ArrayList<>();

        if (station == null) return out;

        List<TileKey> keys = map.get(station);

        if (keys != null) for (TileKey key : keys) if (key != null) out.add(key);

        return out;
    }

    /** Every station with a list in one of the square-to-squares maps, against that list as `listOf` gives it. */
    private static Map<TileKey, List<TileKey>> listsOf(Map<TileKey, List<TileKey>> map)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        for (TileKey station : map.keySet())
        {
            if (station == null) continue;

            List<TileKey> squares = listOf(map, station);

            if (!squares.isEmpty()) out.put(station, squares);
        }

        return out;
    }

    /** Replaces the squares that hold a station back; empty or null clears the restriction. */
    public void setBlockingPoints(TileKey station, List<TileKey> blockers)
    {
        // De-duplicated here rather than in the picker, and never the station itself: standing at a station already
        // decides whether it is free, so watching it from itself would leave nothing able to be sent there.
        putList(blockedPoints, station, blockers, blocker -> blocker.equals(station));
    }

    /**
     * Stores a station's list in one of the square-to-squares maps, de-duplicated, without nulls or what `refused`
     * turns away; an empty list clears the station's entry.
     */
    private static void putList(Map<TileKey, List<TileKey>> into, TileKey station, List<TileKey> given,
        Predicate<TileKey> refused)
    {
        if (station == null) return;

        List<TileKey> keys = new ArrayList<>();

        if (given != null)
        {
            for (TileKey one : given) if (one != null && !keys.contains(one) && !refused.test(one)) keys.add(one);
        }

        if (keys.isEmpty()) into.remove(station);
        else into.put(station, keys);
    }

    /** Every station held back by something, against the squares watched for it. */
    public Map<TileKey, List<TileKey>> getBlockingPoints()
    {
        return listsOf(blockedPoints);
    }

    /**
     * A guard signal (FR-326): its address and protocol say which decoder is thrown; the square it was picked on is shown,
     * and gives the address where none is recorded.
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
    private static boolean eachGuard(Map<TileKey, List<GuardSignal>> map, UnaryOperator<GuardSignal> to)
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
    private static UnaryOperator<GuardSignal> clearing(Predicate<TileKey> gone)
    {
        return guard -> guard.square != null && gone.test(guard.square) ? guard.at(null) : guard;
    }

    /** The squares guards were picked on, each once, without the guards on none. */
    private static List<TileKey> squaresOf(List<GuardSignal> guards)
    {
        return guards.stream().map(guard -> guard.square).filter(java.util.Objects::nonNull).distinct()
            .collect(Collectors.toList());
    }

    private static Map<TileKey, List<TileKey>> squaresOf(Map<TileKey, List<GuardSignal>> map)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();
        map.forEach((station, guards) ->
        {
            if (!squaresOf(guards).isEmpty()) out.put(station, squaresOf(guards));
        });
        return out;
    }

    /** Squares as guards, each with the address the diagram gives it, or none yet. */
    private List<GuardSignal> guardsAt(List<TileKey> squares)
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
    private static List<GuardSignal> distinct(List<GuardSignal> guards)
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
    private static String memberSquare(Object member)
    {
        return member instanceof JSONObject ? ((JSONObject) member).optString("square", null) : String.valueOf(member);
    }

    /**
     * Caption square to the sensor square it is about; kept here because a label bound to a Point BY NAME broke on
     * rename.
     */
    private final Map<TileKey, TileKey> captions = new LinkedHashMap<>();
    private final Map<TileKey, String> linkNames = new LinkedHashMap<>();
    private final Set<String> excludedPages = new LinkedHashSet<>();

    /** Pages the operator turned back on after the repeated-sensor rule shut them. */
    private final Set<String> keptDespiteRepeats = new LinkedHashSet<>();

    private String activeConfiguration = null;

    // Anything a newer version wrote that this one does not understand, kept so a round trip through an
    // older TrainControl does not quietly delete it
    private final Map<String, Object> unknownSharedFields = new LinkedHashMap<>();

    private final Map<String, JSONObject> configurations = new LinkedHashMap<>();

    // Pages are keyed on disk by the id the Central Station gave them, not by name, so a rename does not orphan every
    // entry on the page.
    private final Map<String, String> pageNameToId = new LinkedHashMap<>();
    private final Map<String, String> pageIdToName = new LinkedHashMap<>();

    /** The pages the last `importBundle` left out because this layout does not have them (MT-380). */
    private final List<String> pagesLeftOutOfLastImport = new ArrayList<>();

    /** The pages the last import left out because this layout does not have them; empty before any import. */
    public List<String> getPagesLeftOutOfLastImport()
    {
        return Collections.unmodifiableList(new ArrayList<>(pagesLeftOutOfLastImport));
    }

    // The name each page id had when the setup was last written, so a renumber can be told from a rename
    private final Map<String, String> pageNamesWhenWritten = new LinkedHashMap<>();
    private final Map<String, String> pageIdConflicts = new LinkedHashMap<>();

    /**
     * Entries for pages the index cannot resolve, held as the JSON they arrived as and merged back on save (OB-067).
     */
    private final Map<String, Object> heldForAbsentPages = new LinkedHashMap<>();

    /** @param layoutFolder the local layout folder, the one holding config/gleisbilder */
    public AutonomyCompanionStore(File layoutFolder)
    {
        this.layoutFolder = layoutFolder;
    }

    /**
     * Tells the store which page id belongs to which page name.  Entries are stored against the id, which alone is not
     * trusted (a reorder could reattach settings), so the name each id had is recorded and a mismatch reported at load.
     */
    public void setPageIds(Map<String, String> nameToId)
    {
        pageNameToId.clear();
        pageIdToName.clear();

        if (nameToId == null) return;

        for (Map.Entry<String, String> entry : nameToId.entrySet())
        {
            if (entry.getValue() == null) continue;

            pageNameToId.put(entry.getKey(), entry.getValue());
            pageIdToName.put(entry.getValue(), entry.getKey());
        }
    }

    /**
     * The highest page id ever recorded, live or absent, so a new page never reuses a retired one (OB-067); 0 if none.
     */
    public int highestPageIdSeen()
    {
        int highest = 0;

        for (Collection<String> ids
            : Arrays.asList(pageNamesWhenWritten.keySet(), pageIdToName.keySet()))
        {
            for (String id : ids)
            {
                try
                {
                    highest = Math.max(highest, Integer.parseInt(id.trim()));
                }
                catch (NumberFormatException ignored)
                {
                    // Not a number, so not an id this method can reason about.
                }
            }
        }

        return highest;
    }

    /** The known page names not in `loaded`.  A caller with an incomplete picture must save but not prune (OB-068). */
    public List<String> pagesNotLoaded(Collection<String> loaded)
    {
        List<String> missing = new ArrayList<>();

        if (loaded == null) return missing;

        for (Map.Entry<String, String> written : pageNamesWhenWritten.entrySet())
        {
            String name = written.getValue();

            if (name == null || loaded.contains(name)) continue;

            // Ask by id too, as `resolvePage` does: a page renamed outside TrainControl keeps its id (MT-135).
            String nowCalled = resolvePage(written.getKey());

            if (nowCalled != null && loaded.contains(nowCalled)) continue;

            missing.add(name);
        }

        return missing;
    }

    /**
     * Drops everything held for pages the operator said are gone for good (FR-018), never inferred (OB-067); returns
     * the count.
     */
    public int forgetHeldPages(Collection<String> goneByName)
    {
        if (goneByName == null || goneByName.isEmpty()) return 0;

        // The ids, not the names: a page may legally be called "5" (OB-092).
        Set<String> parts = new LinkedHashSet<>();

        for (Map.Entry<String, String> was : pageNamesWhenWritten.entrySet())
        {
            if (goneByName.contains(was.getValue())) parts.add(was.getKey());
        }

        int dropped = 0;

        for (Map.Entry<String, Object> field : new LinkedHashMap<>(heldForAbsentPages).entrySet())
        {
            Object holding = field.getValue();

            if (holding instanceof JSONObject)
            {
                JSONObject src = (JSONObject) holding;
                JSONObject keep = new JSONObject();

                for (String key : src.keySet())
                {
                    if (mentionsAny(key, parts) || mentionsAny(src.get(key), parts))
                    {
                        dropped++;
                    }
                    else
                    {
                        keep.put(key, src.get(key));
                    }
                }

                if (keep.length() > 0) heldForAbsentPages.put(field.getKey(), keep);
                else heldForAbsentPages.remove(field.getKey());
            }
            else if (holding instanceof JSONArray)
            {
                JSONArray src = (JSONArray) holding;
                JSONArray keep = new JSONArray();

                for (int at = 0; at < src.length(); at++)
                {
                    if (mentionsAny(src.get(at), parts)) dropped++;
                    else keep.put(src.get(at));
                }

                if (keep.length() > 0) heldForAbsentPages.put(field.getKey(), keep);
                else heldForAbsentPages.remove(field.getKey());
            }
        }

        // Removed by value because the caller knows names and the map is keyed by id.
        pageNamesWhenWritten.values().removeAll(goneByName);

        return dropped;
    }

    /** Whether a stored key, or a value that may be one or a list of them, names a page in {@code parts}. */
    private boolean mentionsAny(Object held, Set<String> parts)
    {
        if (held instanceof JSONArray)
        {
            JSONArray each = (JSONArray) held;

            for (int at = 0; at < each.length(); at++)
            {
                if (mentionsAny(each.get(at), parts)) return true;
            }

            return false;
        }

        if (held instanceof JSONObject) return mentionsAny(((JSONObject) held).opt("square"), parts);
        if (!(held instanceof String)) return false;

        String stored = (String) held;

        int colon = stored.lastIndexOf(':');

        // A bare page name, for excludedPages, which is a list of whole pages rather than of squares.
        return parts.contains(colon < 0 ? stored : stored.substring(0, colon));
    }

    /**
     * Whether keys can be trusted to mean the pages they name; false while a renumber is outstanding: nothing may
     * delete.
     */
    public boolean isPageNumberingSuspect()
    {
        return !pageIdConflicts.isEmpty();
    }

    /**
     * Pages whose id now belongs to a different name than when the setup was written, recorded name to current name.
     * Empty in normal use: a rename keeps the id; only a renumbered page appears.
     */
    public Map<String, String> getPageIdConflicts()
    {
        return Collections.unmodifiableMap(pageIdConflicts);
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

        // Parsed before anything is thrown away too; a bare JSONException is unchecked and would escape the IOException
        // catches.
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

                bringBackTheEntriesSetAside(configuration);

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
                    if (r.length > 2) renumberRouteIn(c.getValue(), Integer.parseInt(r[0]), Integer.parseInt(r[1]));
                    else repairLocomotiveIn(c.getValue(), r[0], r[1]);
                }
            }
            // The pre-edit note was out of reach with its folder, so it owes the same, once
            if (owed != null) rewriteTheUnfinishedEditNote(note ->
            {
                for (String[] r : owed)
                {
                    if (r.length > 2) renumberRouteInSetup(note, Integer.parseInt(r[0]), Integer.parseInt(r[1]));
                    else repairLocomotiveInSetup(note, r[0], r[1]);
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
    private final List<String> unwritten = new ArrayList<>();
    public List<String> getUnwritten()
    {
        return new ArrayList<>(unwritten);
    }

    /** Per configuration file, the locomotive repairs ({from, to}, to null: deleted) and route renumbers ({from, to,
     * ROUTE}) a failed save left it lacking, in order; one per window, shared by its stores, so a load applies them and
     * a write of the file clears them.  Also the configurations each setup folder held when last read or written, to
     * name when it cannot be reached. */
    public static final class Lacking
    {
        private final Map<File, List<String[]>> files = Collections.synchronizedMap(new LinkedHashMap<>());
        private final Map<File, List<String>> read = Collections.synchronizedMap(new LinkedHashMap<>());
        /** Per setup folder out of reach at a rename (D224's held folder), the repairs all its configurations lack. */
        private final Map<File, List<String[]>> folders = Collections.synchronizedMap(new LinkedHashMap<>());
    }
    private Lacking lacking = new Lacking();
    /** Uses a window's record of what its files lack (see `Lacking`); null keeps this store's own. */
    public void shareLacking(Lacking record)
    {
        if (record != null) lacking = record;
    }

    /** Notes in `record` that these configurations' files lack a repair. */
    public void lacks(Lacking record, List<String> configurations, String from, String to)
    {
        for (String name : configurations)
        {
            record.files.computeIfAbsent(configurationFile(name), k -> new ArrayList<>()).add(new String[] {from, to});
        }
    }
    /** Notes in `record` that these configurations' files lack a route's new id (OB-579); null: every configuration in
     * this setup, whose folder cannot be read now. */
    public void lacks(Lacking record, List<String> configurations, int from, int to)
    {
        String[] renumber = {String.valueOf(from), String.valueOf(to), ROUTE};
        if (configurations == null) record.folders.computeIfAbsent(folder(), k -> new ArrayList<>()).add(renumber);
        for (String name : configurations == null ? Collections.<String>emptyList() : configurations)
        {
            record.files.computeIfAbsent(configurationFile(name), k -> new ArrayList<>()).add(renumber);
        }
    }
    private static final String ROUTE = "route";
    /** The configuration files, and setup folders, `record` says lack a route's new id. */
    public static List<String> routesLacking(Lacking record)
    {
        List<String> out = new ArrayList<>();
        for (Map<File, List<String[]>> kind : Arrays.asList(record.files, record.folders))
        {
            synchronized (kind)
            {
                kind.forEach((file, owed) ->
                {
                    if (owed.stream().anyMatch(r -> r.length > 2)) out.add(file.getPath());
                });
            }
        }
        return out;
    }
    /** Notes in `record` that every configuration in this setup lacks a repair (its folder cannot be read now). */
    public void lacksAll(Lacking record, String from, String to)
    {
        record.folders.computeIfAbsent(folder(), k -> new ArrayList<>()).add(new String[] {from, to});
    }
    /** The layout folders whose setups `record` says still lack a repair. */
    public static Set<File> layoutsLacking(Lacking record)
    {
        Set<File> out = new LinkedHashSet<>();
        // FOLDER is two deep: a configuration file is three below its layout folder
        synchronized (record.files)
        {
            for (File file : record.files.keySet()) out.add(file.getParentFile().getParentFile().getParentFile());
        }
        synchronized (record.folders)
        {
            for (File folder : record.folders.keySet()) out.add(folder.getParentFile().getParentFile());
        }
        return out;
    }
    /** Per file (or folder) whose setup `record` says lacks a rename, the new names (FR-261), as `joined` lists them. */
    public static Map<File, String> renamesLacking(Lacking record, Function<List<String>, String> joined)
    {
        Map<File, List<String[]>> all = new LinkedHashMap<>();
        synchronized (record.files)
        {
            all.putAll(record.files);
        }
        synchronized (record.folders)
        {
            all.putAll(record.folders);
        }
        Map<File, String> out = new LinkedHashMap<>();
        for (Map.Entry<File, List<String[]>> e : all.entrySet())
        {
            String names = joined.apply(e.getValue().stream().filter(r -> r.length == 2).map(r -> r[1])
                .filter(java.util.Objects::nonNull)
                .distinct().collect(Collectors.toList()));
            if (!names.isEmpty()) out.put(e.getKey(), names);
        }
        return out;
    }
    /** Those of these configurations whose files `record` says lack a repair. */
    public List<String> lacking(Lacking record, List<String> configurations)
    {
        List<String> out = new ArrayList<>(configurations);
        out.removeIf(name -> !record.files.containsKey(configurationFile(name)));
        return out;
    }

    // shared data

    public String getPointName(TileKey tile)
    {
        return pointNames.get(tile);
    }

    /**
     * Every named square, in naming order, for pickers of POINTS (an unnamed square cannot be recognized in a list).
     */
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
     * Records that a square's length was answered 0 on purpose (OB-274): unlike `setTileLength` the 0 is KEPT, and the
     * reducer reads it as measured track of no length (OB-300).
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

    /**
     * Repairs a setup nothing has open, on disk, so a locomotive rename reaches the placement, home and exclusions
     * (OB-062).  A bare store, not a session, which would fabricate a setup.json.
     *
     * @param to the new name, or null when the locomotive is being deleted
     * @return true when a setup was found and rewritten, false when there was nothing to repair
     * @throws IOException if the setup exists but cannot be read or written
     */
    public static boolean repairLocomotiveOnDisk(File layoutFolder, String from, String to,
        Lacking lacking) throws IOException
    {
        if (from == null) return false;

        return repairOnDisk(layoutFolder, lacking, store ->
        {
            if (to == null) store.locomotiveDeleted(from);
            else store.locomotiveRenamed(from, to);
        });
    }

    /** Carries a page rename into a setup nothing has open, through a bare store (see repairLocomotiveOnDisk). */
    public static boolean renamePageOnDisk(File layoutFolder, String from, String to)
        throws IOException
    {
        if (from == null || to == null) return false;

        return repairOnDisk(layoutFolder, null, store -> store.renamePage(from, to));
    }

    /** A route's new id into a setup nothing has open, after what `lacking` says it lacks (see renamePageOnDisk). */
    public static boolean renumberRouteOnDisk(File layoutFolder, int from, int to, Lacking lacking) throws IOException
    {
        return repairOnDisk(layoutFolder, lacking, store ->
        {
            store.routeRenumbered(from, to);
            store.routeRenumberedInTheNote(from, to);
        });
    }

    /** Forgets a deleted page in a setup nothing has open (see renamePageOnDisk). */
    public static boolean deletePageOnDisk(File layoutFolder, String page) throws IOException
    {
        if (page == null) return false;

        return repairOnDisk(layoutFolder, null, store -> store.deletePage(page));
    }

    /** Writes a setup nothing has open again, with what its files lack (see `Lacking`). */
    public static boolean saveOnDisk(File layoutFolder, Lacking lacking) throws IOException
    {
        return repairOnDisk(layoutFolder, lacking, store -> { });
    }

    /** Something that can be done to a store. */
    private interface Repair
    {
        void apply(AutonomyCompanionStore store);
    }

    /** Opens a setup nothing has open, changes one thing about it, and puts it back; true when one was rewritten. */
    private static boolean repairOnDisk(File layoutFolder, Lacking lacking, Repair what)
        throws IOException
    {
        if (layoutFolder == null) return false;

        AutonomyCompanionStore store = new AutonomyCompanionStore(layoutFolder);
        store.shareLacking(lacking);

        // Nothing is created for a layout that has never had a setup; one out of reach now is left, by its
        // configurations when read before, or by its folder when none was read this run (it may hold one)
        if (!store.exists())
        {
            List<String> held = store.lacking.read.get(store.folder());
            boolean noSetup = new File(layoutFolder, "config").isDirectory();
            if (noSetup) store.lacking.folders.remove(store.folder());
            if (noSetup || held != null && held.isEmpty()) return false;
            throw new NotWritten(held != null ? held : Collections.singletonList(layoutFolder.getPath()),
                new IOException(I18n.t(ERROR_NOT_LOCAL)));
        }

        try
        {
            store.load();
            // Restore the numbering the FILE was written under, or saving replaces its id-to-name record with {}.
            Map<String, String> nameToId = new LinkedHashMap<>();
            for (Map.Entry<String, String> page : store.pageNamesWhenWritten.entrySet())
            {
                nameToId.put(page.getValue(), page.getKey());
            }
            store.setPageIds(nameToId);
            // Read AGAIN now that pages have names: the first read returned id-form keys that name-based edits ignore.
            store.load();
            what.apply(store);
            store.save();
        }
        catch (IOException e)
        {
            // A read that failed wrote nothing, so every configuration in the folder is left
            throw new NotWritten(store.unwritten.isEmpty() ? store.namesOnDisk() : store.getUnwritten(), e);
        }
        return true;
    }

    /** The configurations in the folder, by their file names. */
    private List<String> namesOnDisk()
    {
        List<String> out = new ArrayList<>();
        File[] files = folder().listFiles();
        for (File file : files == null ? new File[0] : files)
        {
            String name = file.getName();
            if (name.startsWith(CONFIGURATION_PREFIX) && name.endsWith(".json"))
                out.add(name.substring(CONFIGURATION_PREFIX.length(), name.length() - 5));
        }
        return out;
    }

    /**
     * Follows a locomotive's new name into every configuration, inactive ones too; a stale name voids the layout in
     * parseAuto.
     */
    public void locomotiveRenamed(String from, String to)
    {
        if (from == null || to == null || from.equals(to)) return;

        repairLocomotive(from, to);
    }

    /**
     * Takes a deleted locomotive out of every configuration (placement, home, exclusion), as each would name nothing.
     */
    public void locomotiveDeleted(String name)
    {
        if (name == null) return;

        repairLocomotive(name, null);
    }

    /** Renames the locomotive in every configuration; a null `to` removes it. */
    private void repairLocomotive(String from, String to)
    {
        for (JSONObject configuration : configurations.values()) repairLocomotiveIn(configuration, from, to);

        repairTheUnfinishedEditNote(from, to);
    }

    /**
     * Follows a route's new id into every configuration's activation list (OB-577); the pre-edit note is
     * `routeRenumberedInTheNote`.
     *
     * @return whether a configuration here named the route
     */
    public boolean routeRenumbered(int from, int to)
    {
        boolean named = false;
        for (JSONObject configuration : configurations.values()) named |= renumberRouteIn(configuration, from, to);
        return named;
    }

    /** The same into the pre-edit note; false only when its rewrite failed, which is left to the caller to say. */
    public boolean routeRenumberedInTheNote(int from, int to)
    {
        return rewroteTheNote(note -> renumberRouteInSetup(note, from, to));
    }

    /** The same over a setup in snapshotSetup's shape: an editor's Cancel snapshot, the pre-edit note. */
    public static boolean renumberRouteInSetup(JSONObject setup, int from, int to)
    {
        JSONObject copies = setup == null ? null : setup.optJSONObject("configurations");
        boolean named = false;
        for (String name : copies == null ? Collections.<String>emptySet() : copies.keySet())
        {
            named |= renumberRouteIn(copies.optJSONObject(name), from, to);
        }
        return named;
    }

    /** One list; an entry already naming `to` names a deleted route (the database refused a taken id) and goes. */
    private static boolean renumberRouteIn(JSONObject configuration, int from, int to)
    {
        JSONObject globals = configuration == null ? null : configuration.optJSONObject("globals");
        JSONArray ids = globals == null ? null : globals.optJSONArray("activateRouteIDs");
        boolean changed = false;
        for (int i = ids == null ? -1 : ids.length() - 1; i >= 0; i--)
        {
            if (ids.optInt(i, -1) == to) ids.remove(i);
            else if (ids.optInt(i, -1) == from) ids.put(i, to);
            else continue;
            changed = true;
        }
        return changed;
    }

    /**
     * Whether a rewrite of the pre-edit note failed since it was last asked, so a later revert would restore a stale
     * name or route id; no logger here.
     */
    private final java.util.concurrent.atomic.AtomicBoolean noteRepairFailed =
        new java.util.concurrent.atomic.AtomicBoolean();

    /** Whether the pre-edit note missed a rewrite since the last call, which clears it, so each miss is logged once. */
    public boolean didTheNoteRepairFail()
    {
        return noteRepairFailed.getAndSet(false);
    }

    /** Follows a locomotive's new name into `config/autonomy/setup-before-edit.json`, so a crash revert keeps it. */
    private void repairTheUnfinishedEditNote(String from, String to)
    {
        if (from == null || from.equals(to)) return;

        rewriteTheUnfinishedEditNote(note -> { repairLocomotiveInSetup(note, from, to); return true; });
    }

    /** Puts a value saved for a locomotive over its copies in the pre-edit note, so a revert after a crash keeps it. */
    public void updateRecordInTheUnfinishedEditNote(String locomotive, String key, Object value)
    {
        rewriteTheUnfinishedEditNote(note -> updateRecordInSetup(note, locomotive, key, value));
    }

    /** The same as `rewroteTheNote`, its failure recorded for `didTheNoteRepairFail`. */
    void rewriteTheUnfinishedEditNote(Predicate<JSONObject> change)
    {
        if (!rewroteTheNote(change)) noteRepairFailed.set(true);
    }

    /** Applies a change to the pre-edit note, if one reads, and writes it back when the change says it changed. */
    private boolean rewroteTheNote(Predicate<JSONObject> change)
    {
        if (!beforeEditFile().isFile()) return true;

        JSONObject note = unfinishedEdit();

        if (note == null || !change.test(note)) return true;

        // Serialized BEFORE any stream is opened, as the in-place write below truncates.
        byte[] bytes;

        try
        {
            bytes = note.toString(2).getBytes(StandardCharsets.UTF_8);
        }
        catch (RuntimeException couldNotSerialise)
        {
            return false;
        }

        try
        {
            Util.writeAtomically(beforeEditFile(), out -> out.write(bytes));

            return true;
        }
        catch (IOException staged)
        {
            // In place only when the staged move is refused (a OneDrive lock withholds the DELETE access it needs)
        }

        try (FileOutputStream out = new FileOutputStream(beforeEditFile()))
        {
            out.write(bytes);
            return true;
        }
        catch (IOException | RuntimeException couldNotWrite)
        {
            // A half-written note fails `unfinishedEdit`'s shape check.
            return false;
        }
    }

    /**
     * The same repair over the editor's Cancel snapshot (snapshotSetup's shape); public and static because the holder
     * is in another package.
     *
     * @param setup changed in place
     */
    public static void repairLocomotiveInSetup(JSONObject setup, String from, String to)
    {
        if (setup == null || from == null || from.equals(to)) return;

        JSONObject copies = setup.optJSONObject("configurations");

        if (copies == null) return;

        for (String name : copies.keySet())
        {
            JSONObject configuration = copies.optJSONObject(name);

            if (configuration != null) repairLocomotiveIn(configuration, from, to);
        }
    }

    /**
     * `AutonomySession.updateStoredRecord`'s write over a snapshot in snapshotSetup's shape, in place; true if changed.
     */
    public static boolean updateRecordInSetup(JSONObject setup, String locomotive, String key, Object value)
    {
        JSONObject copies = setup == null ? null : setup.optJSONObject("configurations");

        if (copies == null) return false;

        boolean changed = false;

        for (String name : copies.keySet())
        {
            JSONObject configuration = copies.optJSONObject(name);

            if (configuration == null) continue;

            changed |= updateRecordInPoints(configuration.optJSONObject("points"), locomotive, key, value);
        }

        return changed;
    }

    /** The same over a page snapshot (what snapshotPage returns and the editor's undo holds), changed in place. */
    @SuppressWarnings("unchecked")
    public static void updateRecordInPageSnapshot(Map<String, Object> snapshot, String locomotive, String key,
        Object value)
    {
        Object configurations = snapshot == null ? null : snapshot.get("configurations");

        if (!(configurations instanceof Map)) return;

        for (Object points : ((Map<String, JSONObject>) configurations).values())
        {
            if (points instanceof JSONObject) updateRecordInPoints((JSONObject) points, locomotive, key, value);
        }
    }

    /**
     * Puts `value` under `key` in each standing-train record of `points` naming `locomotive` that already stores that
     * key; null removes it.
     */
    public static boolean updateRecordInPoints(JSONObject points, String locomotive, String key, Object value)
    {
        if (points == null) return false;

        boolean changed = false;

        for (String id : new ArrayList<>(points.keySet()))
        {
            JSONObject point = points.optJSONObject(id);
            JSONObject stored = point == null ? null : point.optJSONObject("loc");

            if (stored == null || !locomotive.equals(stored.optString("name", null)) || !stored.has(key)) continue;

            if (value != null)
            {
                if (String.valueOf(stored.opt(key)).equals(String.valueOf(value))) continue;

                stored.put(key, value);
            }
            else
            {
                stored.remove(key);
            }

            changed = true;
        }

        return changed;
    }

    /** One configuration's placements, homes and exclusion lists. */
    private static void repairLocomotiveIn(JSONObject configuration, String from, String to)
    {
        if (configuration == null) return;

        if (configuration.has("points")) repairLocomotiveInPoints(configuration.getJSONObject("points"), from, to);

        repairLocomotiveInTimetable(configuration, from, to);

        repairLocomotiveInPausedTrains(configuration, from, to);
    }

    /**
     * The fifth holder of a locomotive's name: paused trains in "globals" (FR-117); rename carries across, delete
     * removes.
     */
    private static void repairLocomotiveInPausedTrains(JSONObject configuration, String from, String to)
    {
        repairLocomotiveInPausedList(configuration.optJSONObject("globals"), from, to);
    }

    /**
     * The same for any settings holding the list: a configuration's "globals" or the window's record of them (OB-343).
     */
    public static void repairLocomotiveInPausedList(JSONObject globals, String from, String to)
    {
        JSONArray list = globals == null ? null : globals.optJSONArray(Layout.PAUSED_LOCOMOTIVES);

        if (list == null) return;

        Set<String> names = new java.util.TreeSet<>();

        boolean named = false;

        for (Object name : list)
        {
            if (from.equals(name))
            {
                named = true;

                if (to != null) names.add(to);
            }
            else if (name instanceof String)
            {
                names.add((String) name);
            }
        }

        if (!named) return;

        if (names.isEmpty()) globals.remove(Layout.PAUSED_LOCOMOTIVES);
        else globals.put(Layout.PAUSED_LOCOMOTIVES, new JSONArray(names));
    }

    /**
     * The fourth holder: the captured timetable in "globals".  A rename is carried across every entry (OB-069), a
     * delete removes it; POINT names in entries are not repaired here.
     */
    private static void repairLocomotiveInTimetable(JSONObject configuration, String from, String to)
    {
        if (!configuration.has("globals")) return;

        JSONObject globals = configuration.optJSONObject("globals");

        if (globals == null || !globals.has("timetable")) return;

        JSONArray timetable = globals.optJSONArray("timetable");

        if (timetable == null) return;

        JSONArray kept = new JSONArray();

        for (int at = 0; at < timetable.length(); at++)
        {
            JSONObject entry = timetable.optJSONObject(at);

            if (entry == null) continue;

            if (from.equals(entry.optString(AutonomyBuilder.LOCOMOTIVE, null)))
            {
                if (to == null) continue;

                entry.put(AutonomyBuilder.LOCOMOTIVE, to);
            }

            kept.put(entry);
        }

        globals.put("timetable", kept);
    }

    /**
     * Follows a rename into one page snapshot (the editor's undo holds it): the holder that reaches DISK, as Ctrl+Z
     * saves.
     */
    @SuppressWarnings("unchecked")
    public static void repairLocomotiveInPageSnapshot(Map<String, Object> snapshot, String from,
        String to)
    {
        if (snapshot == null || from == null || from.equals(to)) return;

        Object configurations = snapshot.get("configurations");

        if (!(configurations instanceof Map)) return;

        for (Object points : ((Map<String, JSONObject>) configurations).values())
        {
            if (points instanceof JSONObject) repairLocomotiveInPoints((JSONObject) points, from, to);
        }
    }

    /** One square-keyed set of point properties: the placements, homes and exclusion lists in it. */
    private static void repairLocomotiveInPoints(JSONObject points, String from, String to)
    {
        if (points == null) return;

        for (String key : points.keySet())
        {
            JSONObject point = points.optJSONObject(key);

            if (point == null) continue;

            JSONObject placed = point.optJSONObject(AutonomyBuilder.LOCOMOTIVE);

            if (placed != null && from.equals(placed.optString("name", null)))
            {
                if (to == null) point.remove(AutonomyBuilder.LOCOMOTIVE);
                else placed.put("name", to);
            }

            if (from.equals(point.optString(HOME_KEY, null)))
            {
                if (to == null) point.remove(HOME_KEY);
                else point.put(HOME_KEY, to);
            }

            // The square's lists and its cells per side, with any remembered while one says All (FR-111)
            for (JSONObject list : org.traincontrol.automation.Point.listsIn(point))
            {
                renameInList(list, EXCLUDED_LOCS_KEY, from, to);
                renameInList(list, AutonomyBuilder.REMEMBERED_LOCS, from, to);
            }
        }
    }

    /** One square's list of locomotives under a key, with `from` renamed to `to`, or dropped for a null `to`. */
    private static void renameInList(JSONObject point, String key, String from, String to)
    {
        JSONArray listed = point.optJSONArray(key);

        if (listed == null) return;

        JSONArray kept = new JSONArray();

        for (int at = 0; at < listed.length(); at++)
        {
            String was = listed.optString(at, null);

            if (was == null) continue;

            if (!from.equals(was)) kept.put(was);
            else if (to != null) kept.put(to);
        }

        point.put(key, kept);
    }

    /** Named here rather than borrowed: AutonomyBuilder keeps its copy private. */
    private static final String HOME_KEY = "home";

    private static final String EXCLUDED_LOCS_KEY = "excludedLocs";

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

    /**
     * Everything this setup holds that is not one configuration: the decisions about the TRACK; exporting needs the
     * same set.
     */
    private JSONObject sharedFields()
    {
        JSONObject root = new JSONObject();

        root.put("version", versionWritten());

        // what each id was called when this was written, so a renumber can be told from a rename
        Map<String, String> pages = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : pageIdToName.entrySet()) pages.put(entry.getKey(), entry.getValue());

        // Also what the file knew about ids NOT in the index now, never over a live id, or a renumber looks like a
        // rename.
        for (Map.Entry<String, String> entry : pageNamesWhenWritten.entrySet())
        {
            if (!pages.containsKey(entry.getKey())) pages.put(entry.getKey(), entry.getValue());
        }

        root.put("pages", new JSONObject(pages));

        // Each collection writes under its FILE name (stated once in the registry), keyed by page ID.
        for (Kept k : kept()) k.write(root);

        // Held-back entries for unloaded pages go back as they came (OB-067), or one save deletes that page's setup.
        for (String field : HELD_FIELDS.keySet()) mergeHeld(root, field);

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

    /** A configuration with the track decisions it refers to, ready to write to a file; null when there is none. */
    public JSONObject exportBundle(String name)
    {
        JSONObject configuration = configurations.get(name);

        if (configuration == null) return null;

        JSONObject bundle = new JSONObject();

        bundle.put("version", versionWritten());
        bundle.put(EXPORT_CONFIGURATION, new JSONObject(configuration.toString()));
        bundle.put(EXPORT_SHARED, sharedFields());

        return bundle;
    }

    /**
     * Brings in an exported file, bundled or the bare older configuration.  The shared half is merged, filling only
     * gaps, so a working setup's stations are not renamed.  Left out: pages this layout lacks
     * (`getPagesLeftOutOfLastImport`) and fields a NEWER build wrote.  Returns the shared entries filled in.  An import
     * that fails anywhere leaves the setup, its configurations included, as it was.
     */
    public int importBundle(String name, JSONObject file) throws IOException
    {
        JSONObject was = snapshotSetup();
        Map<String, String> conflicts = new LinkedHashMap<>(pageIdConflicts);
        try
        {
            return mergeBundle(name, file);
        }
        catch (IOException | RuntimeException e)
        {
            readSnapshot(was);
            // The renumber warning is not in the snapshot: put back as it was, so a save still declines to tidy
            pageIdConflicts.clear();
            pageIdConflicts.putAll(conflicts);
            throw e;
        }
    }

    private int mergeBundle(String name, JSONObject file) throws IOException
    {
        pagesLeftOutOfLastImport.clear();

        JSONObject configuration = file.optJSONObject(EXPORT_CONFIGURATION);

        // The bare form, written before exporting carried the shared half
        if (configuration == null)
        {
            importConfiguration(name, file);
            return 0;
        }

        importConfiguration(name, configuration);

        JSONObject incoming = file.optJSONObject(EXPORT_SHARED);

        if (incoming == null) return 0;

        // THEIR PAGE IDS, TRANSLATED INTO MINE BY NAME, before merging: an export keys squares by the EXPORTER's ids,
        // so their "Yard" (1) would land on my "Main" (1).  A name not here maps to nothing.  Only when both sides have
        // a numbering (a OneDrive start has an empty index).
        JSONObject theirPages = incoming.optJSONObject("pages");

        boolean iKnowMyPages = !pageIdToName.isEmpty() || !pageNamesWhenWritten.isEmpty();

        Map<String, String> theirIdToMine = theirPages == null || !iKnowMyPages
            ? null : new java.util.HashMap<String, String>();

        if (theirIdToMine != null)
        {
            for (String id : theirPages.keySet())
            {
                Object called = theirPages.get(id);

                if (!(called instanceof String)) continue;

                String mine = pageNameToId.get(called);

                if (mine == null)
                {
                    for (Map.Entry<String, String> known : pageNamesWhenWritten.entrySet())
                    {
                        if (called.equals(known.getValue())) mine = known.getKey();
                    }
                }

                // A null value is a page this layout does not have: `containsKey` still answers true.
                theirIdToMine.put(id, mine);

                if (mine == null && !pagesLeftOutOfLastImport.contains(called))
                {
                    pagesLeftOutOfLastImport.add((String) called);
                }
            }
        }

        JSONObject merged = sharedFields();
        // A station guarded here keeps its guards each way, those typed by address too, as 3.1.5 kept its square guards
        Map<String, Set<String>> guardedHere = new java.util.HashMap<>();
        Set<String> exitFilled = new LinkedHashSet<>();
        Set<String> entryFilled = new LinkedHashSet<>();
        for (String field : new String[] {"stationSignal", "entrySignal"})
        {
            JSONObject mine = merged.optJSONObject(field + "Addresses");
            Set<String> stations = mine == null ? Collections.<String>emptySet() : new LinkedHashSet<>(mine.keySet());
            guardedHere.put(field + "s", stations);
            guardedHere.put(field + "Addresses", stations);
        }
        int filled = 0;

        for (String key : incoming.keySet())
        {
            if ("version".equals(key)) continue;

            // Their page record is how their ids were translated, not a setting to adopt.
            if (theirIdToMine != null && "pages".equals(key)) continue;

            // A field this version does not model is left out when translating: its shape is unknown.
            if (theirIdToMine != null && !knownShared().contains(key)) continue;

            Object value = intoThisLayoutsPages(key, incoming.get(key), theirIdToMine);

            // THEIR PAGE RECORD, ADOPTED: only for a store that knows no page by number, so theirs wins per id.
            if ("pages".equals(key) && value instanceof JSONObject)
            {
                JSONObject mine = merged.optJSONObject(key);

                if (mine == null)
                {
                    merged.put(key, value);
                }
                else
                {
                    for (String id : ((JSONObject) value).keySet()) mine.put(id, ((JSONObject) value).get(id));
                }

                continue;
            }

            if (value instanceof JSONObject)
            {
                JSONObject mine = merged.optJSONObject(key);

                if (mine == null)
                {
                    merged.put(key, value);
                    filled += ((JSONObject) value).length();
                    continue;
                }

                // ONE CAPTION PER STATION PER PAGE (OB-341): take only stations not yet captioned ON THEIR PAGE.
                Set<String> captioned = null;

                List<String> inners = new ArrayList<>(((JSONObject) value).keySet());

                if ("captions".equals(key))
                {
                    captioned = new LinkedHashSet<>();

                    for (String held : mine.keySet()) captioned.add(captionedOnItsPage(held, mine.get(held)));

                    inners.sort(AutonomyCompanionStore::bySquare);
                }

                for (String inner : inners)
                {
                    // Kept, not replaced: this is a merge.
                    if (mine.has(inner) || guardedHere.getOrDefault(key, Collections.<String>emptySet()).contains(inner))
                    {
                        continue;
                    }

                    if (captioned != null && !captioned.add(captionedOnItsPage(inner, ((JSONObject) value).get(inner))))
                    {
                        continue;
                    }

                    mine.put(inner, ((JSONObject) value).get(inner));
                    filled++;
                    if (guardedHere.containsKey(key)) (key.startsWith("entry") ? entryFilled : exitFilled).add(inner);
                }
            }
            else if (value instanceof JSONArray)
            {
                JSONArray mine = merged.optJSONArray(key);

                if (mine == null)
                {
                    merged.put(key, value);
                    filled += ((JSONArray) value).length();
                    continue;
                }

                Set<Object> already = new LinkedHashSet<>();

                for (int i = 0; i < mine.length(); i++) already.add(mine.get(i));

                for (int i = 0; i < ((JSONArray) value).length(); i++)
                {
                    Object entry = ((JSONArray) value).get(i);

                    if (already.contains(entry)) continue;

                    mine.put(entry);
                    filled++;
                }
            }
            else if (!merged.has(key))
            {
                merged.put(key, value);
                filled++;
            }
        }

        if (filled > 0)
        {
            // Through the same door load() uses, so the page-id translation happens once and here.
            clearShared();
            readShared(merged);
            // One decoder never guards a station both ways: a list filled from the file gives way to the other list
            for (boolean entry : new boolean[] {false, true})
            {
                for (String stored : entry ? entryFilled : exitFilled)
                {
                    TileKey station = parseTileKey(fromStored(stored));
                    setGuards(station, entry, getGuards(station, entry));
                }
            }
        }

        return filled;
    }

    /**
     * One incoming shared field, rewritten from the exporter's page ids into this layout's, with only the PIECES naming
     * a page this layout lacks taken out.  Read by the field's shape in `HELD_FIELDS` (a station named "2" is not a
     * page id): keyed fields drop an entry with a foreign KEY; square and page lists translate each member and drop a
     * foreign one.  A square whose page the file's record does not name is left as is.
     *
     * @param theirIdToMine their id to this layout's, a null value for a page not here; null to translate nothing
     */
    private static Object intoThisLayoutsPages(String field, Object value, Map<String, String> theirIdToMine)
    {
        Held shape = theirIdToMine == null ? null : HELD_FIELDS.get(field);

        if (shape == null) return value;

        if (shape == Held.SQUARE_LIST || shape == Held.PAGE_LIST)
        {
            if (!(value instanceof JSONArray)) return value;

            JSONArray src = (JSONArray) value;
            JSONArray keep = new JSONArray();

            for (int at = 0; at < src.length(); at++)
            {
                String each = String.valueOf(src.get(at));

                String mine = shape == Held.PAGE_LIST
                    ? pageIntoMine(each, theirIdToMine) : squareIntoMine(each, theirIdToMine);

                if (mine != null) keep.put(mine);
            }

            return keep;
        }

        if (!(value instanceof JSONObject)) return value;

        JSONObject src = (JSONObject) value;
        JSONObject keep = new JSONObject();

        for (String key : src.keySet())
        {
            String mineKey = squareIntoMine(key, theirIdToMine);

            if (mineKey == null) continue;

            Object entry = src.get(key);

            if (shape == Held.SQUARE_VALUE && entry instanceof String)
            {
                entry = squareIntoMine((String) entry, theirIdToMine);

                if (entry == null) continue;
            }
            else if (shape == Held.SQUARE_LIST_VALUE)
            {
                if (entry instanceof String)
                {
                    entry = squareIntoMine((String) entry, theirIdToMine);

                    if (entry == null) continue;
                }
                else if (entry instanceof JSONArray)
                {
                    JSONArray members = new JSONArray();

                    for (int at = 0; at < ((JSONArray) entry).length(); at++)
                    {
                        Object raw = ((JSONArray) entry).get(at);
                        String member = squareIntoMine(memberSquare(raw), theirIdToMine);

                        // A guard by address (FR-326) keeps its address where its square is not here
                        if (raw instanceof JSONObject) members.put(new JSONObject(raw.toString()).put("square", member));
                        else if (member != null) members.put(member);
                    }

                    if (members.length() == 0) continue;

                    entry = members;
                }
            }

            keep.put(mineKey, entry);
        }

        return keep;
    }

    /** A stored square in their numbering, in mine; null for none or when its page is not here; as it was when unknown. */
    private static String squareIntoMine(String stored, Map<String, String> theirIdToMine)
    {
        if (stored == null) return null;

        int colon = stored.lastIndexOf(':');

        if (colon < 0) return stored;

        String page = pageIntoMine(stored.substring(0, colon), theirIdToMine);

        return page == null ? null : page + stored.substring(colon);
    }

    /** A page id in their numbering, in mine; null when the page is not here; as it was when the file's record does not name it. */
    private static String pageIntoMine(String theirs, Map<String, String> theirIdToMine)
    {
        return theirIdToMine.containsKey(theirs) ? theirIdToMine.get(theirs) : theirs;
    }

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

        // What is here now FIRST, so an unreadable snapshot (the pre-edit note may come from another build) changes
        // nothing, as `load()` promises.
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

    /**
     * Replaces the whole setup with a snapshot; empties before it reads, so only safe beside a snapshot taken first.
     */
    private void readSnapshot(JSONObject was)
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
    private void clearShared()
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

    /**
     * Takes every train and the timetable out of a configuration, in place, including entries an older build set aside.
     */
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
                // Only when there is somewhere to move TO (File.equals is case-insensitive on Windows); the REWRITE
                // still happens.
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
        File note = beforeEditFile();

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

    /**
     * Follows a page being renamed: every key begins with a page name, so it is rewritten across the shared file and
     * every configuration.
     */
    public void renamePage(String from, String to)
    {
        // Each collection knows which of its halves name a square (a caption is keyed by its text's square AND points
        // at a station's).
        for (Kept k : kept()) k.renamePage(from, to);

        // AND the numbering (OB-092): else the next save finds no id and writes the bare NAME into excludedPages, which
        // reads back as an ID.  A rename moves the name, not the number.
        String renamedId = pageNameToId.remove(from);

        if (renamedId != null)
        {
            pageNameToId.put(to, renamedId);
            pageIdToName.put(renamedId, to);

            // And what that id was CALLED when written, or saves before the next load warn under a stale name;
            // transient.
            pageNamesWhenWritten.put(renamedId, to);
        }

        // Configurations key by tile too, or a rename drops every placement, home, terminus and length.
        for (JSONObject configuration : configurations.values())
        {
            if (!configuration.has("points")) continue;

            JSONObject points = configuration.getJSONObject("points");
            JSONObject renamedPoints = new JSONObject();

            for (String key : points.keySet()) renamedPoints.put(rekeyOne(key, from, to), points.get(key));

            configuration.put("points", renamedPoints);
        }

        // AND the names made from the page's name (timetable legs, a train's road): an unnamed square is "page x,y".
        final Pattern made = Pattern.compile("^" + Pattern.quote(from) + " (\\d+,\\d+)( \\(.*)?$");

        for (JSONObject configuration : configurations.values())
        {
            renameStoredPoints(configuration, name ->
            {
                java.util.regex.Matcher m = made.matcher(name);

                return m.matches() ? to + " " + m.group(1) + (m.group(2) == null ? "" : m.group(2)) : name;
            });
        }
    }

    /**
     * Every Point name a configuration stores by name (timetable legs, standing trains' roads) through a rename, in
     * place; the rest is keyed by square.
     */
    static void renameStoredPoints(JSONObject configuration, java.util.function.UnaryOperator<String> rename)
    {
        for (AutonomySession.NamedLeg leg : AutonomySession.legsOf(configuration))
        {
            for (int end = 0; end < 2; end++)
            {
                String name = leg.get(end), renamed = rename.apply(name);

                if (!renamed.equals(name)) leg.set(end, renamed);
            }
        }
    }

    /**
     * Forgets everything about a deleted page (renamePage's counterpart), including names for its squares held on OTHER
     * pages; returns the squares forgotten.
     */
    public int deletePage(String page)
    {
        if (page == null) return 0;

        Set<TileKey> squares = new LinkedHashSet<>();

        // Every square this page names, as a key OR a value (a signal, blocker or portal far end can have no entry of
        // its own).
        for (Kept k : kept()) k.squaresOn(page, squares);

        forgetSquares(squares);

        // Keyed by PAGE, not square, so forgetSquares misses it; a later page of that name would start excluded.
        excludedPages.remove(page);

        // A page that is gone cannot be one the operator is keeping; the name would apply to the next page created.
        keptDespiteRepeats.remove(page);

        // And the record of its name: `pagesNotLoaded` walks it, so a stale entry would warn on every editor save
        // (FR-018 cannot clear it).
        pageNamesWhenWritten.values().remove(page);

        // And out of the index `sharedFields` rebuilds "pages" from; safe for the id floor, as this page's settings are
        // forgotten.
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

                if (isOnPage(at >= 0 ? key.substring(0, at) : key, page)) points.remove(key);
            }
        }

        return squares.size();
    }

    /**
     * Squares built over, whose setup is about track that is gone: paste, copy and palette drops (moveTiles covers
     * moves).
     */
    public void forgetTiles(Collection<TileKey> tiles)
    {
        moveTiles(null, tiles);
    }

    private static Set<TileKey> asKeys(Collection<TileKey> tiles)
    {
        Set<TileKey> keys = new LinkedHashSet<>();

        if (tiles == null) return keys;

        for (TileKey tile : tiles)
        {
            if (tile != null) keys.add(tile);
        }

        return keys;
    }

    /**
     * Follows tiles being moved: everything is keyed by SQUARE, so a moved tile would otherwise leave its setup behind.
     *
     * The whole set in one call: in a group dragged one square right every source lands on another source, so moving
     * them in sequence destroys data the next read needs.  A moving square takes what is written about it; a square
     * only NAMED by something else is repointed where it stands; a tile moved onto a non-moving square replaces what
     * was there.
     */
    public void moveTiles(Map<TileKey, TileKey> moves)
    {
        moveTiles(moves, null);
    }

    /**
     * One diagram edit: what moved and what was built over (either may be null) in one call, so no caller gets the
     * ORDER wrong.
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

        // Every square LANDED ON that is not moving away: the arriving tile overwrites it, but the loops below only
        // overwrite when the source had something, so plain track dragged onto a station would keep its name and
        // signals.  A landing square that is also a source travels with its own entry.
        Set<TileKey> landing = new LinkedHashSet<>();

        for (TileKey to : byKey.values())
        {
            if (!byKey.containsKey(to)) landing.add(to);
        }

        // And the squares built over by something other than a move: a bulk column edit clears the whole destination.
        for (TileKey over : asKeys(builtOver))
        {
            if (!byKey.containsKey(over)) landing.add(over);
        }

        // Sparing the labels of arriving tiles (see forgetSquares): a platform nudged down lands ON its own label.
        // The answer is WHETHER ANYTHING WAS FOUND, for the caller's "did this change something".
        boolean changed = forgetSquares(landing, byKey);

        if (byKey.isEmpty()) return changed;

        // Both halves follow, the value REPOINTED (a caption on a square that stayed still names the station that
        // moved); moveKeys asks a key which square it is on (FR-013).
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

        // AND the names made from where a moved square was (timetable legs, a train's road): an unnamed square is "page
        // x,y"
        for (JSONObject configuration : configurations.values())
        {
            renameStoredPoints(configuration, name ->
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

        // Keyed by the collections' file names; a collection with nothing to snapshot (`excludedPages`) puts null.
        // Lists are COPIED, or editing them would change the snapshot.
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
                if (!isOnPage(key, page)) continue;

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
                if (!isOnPage(key, page)) rebuilt.put(key, live.get(key));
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

    /** Whether a square is on a page (FR-013): a field comparison, not a split of the string on a colon (OB-071). */
    private static boolean isOnPage(TileKey key, String page)
    {
        return key != null && key.getPage().equals(page);
    }

    /** Adds the squares of `from` on this page to `into`, read from a copy of `from`. */
    private static void addOnPage(Collection<TileKey> from, String page, Set<TileKey> into)
    {
        for (TileKey key : new ArrayList<>(from)) if (isOnPage(key, page)) into.add(key);
    }

    /**
     * Whether a stored key belongs to this page by what it PARSES to: a page may be called "Yard: Upper"; parseTileKey
     * splits on the LAST colon.
     */
    private static boolean isOnPage(String key, String page)
    {
        TileKey parsed = key == null ? null : parseTileKey(key);

        // A suffixed direction key ("page:x,y#state,index") belongs to the page of its square.
        if (parsed == null && key != null && key.lastIndexOf('#') > 0)
        {
            parsed = parseTileKey(key.substring(0, key.lastIndexOf('#')));
        }

        return parsed != null && parsed.getPage().equals(page);
    }

    /** The same map with each list copied, so that nothing which edits a list in place can reach it. */
    private static Map<TileKey, List<TileKey>> copyLists(Map<TileKey, List<TileKey>> from)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        if (from == null) return out;

        for (Map.Entry<TileKey, List<TileKey>> entry : from.entrySet())
        {
            out.put(entry.getKey(), entry.getValue() == null
                ? null : new ArrayList<>(entry.getValue()));
        }

        return out;
    }

    /** The entries of one collection on one page. */
    private static <K extends SquareKeyed<K>, T> Map<K, T> onPage(Map<K, T> from, String page)
    {
        Map<K, T> out = new LinkedHashMap<>();

        for (Map.Entry<K, T> entry : from.entrySet())
        {
            if (isOnPage(entry.getKey().square(), page)) out.put(entry.getKey(), entry.getValue());
        }

        return out;
    }

    /**
     * One page's entries from a map whose VALUES are squares too: portals, signals and blocked points cross pages, so
     * every entry that MENTIONS the page is captured.
     */
    private static Map<TileKey, TileKey> onPageEitherEnd(Map<TileKey, TileKey> from, String page)
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, TileKey> entry : from.entrySet())
        {
            if (isOnPage(entry.getKey(), page)
                || (entry.getValue() != null && isOnPage(entry.getValue(), page)))
            {
                out.put(entry.getKey(), entry.getValue());
            }
        }

        return out;
    }

    /** Whether a square, or any square on its list, is on the page. */
    private static boolean mentionsPage(TileKey key, List<TileKey> held, String page)
    {
        if (isOnPage(key, page)) return true;

        if (held != null) for (TileKey one : held) if (isOnPage(one, page)) return true;

        return false;
    }

    /** The same, for a map of squares to LISTS of squares. */
    private static Map<TileKey, List<TileKey>> onPageEitherEnd(
        Map<TileKey, List<TileKey>> from, String page, boolean lists)
    {
        Map<TileKey, List<TileKey>> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, List<TileKey>> entry : from.entrySet())
        {
            if (mentionsPage(entry.getKey(), entry.getValue(), page)) out.put(entry.getKey(), entry.getValue());
        }

        return out;
    }

    /**
     * Puts back a page's entries where values are squares too: everything MENTIONING the page goes, then the snapshot
     * returns, so no entry dangles.
     */
    private static void putBackEitherEnd(Map<TileKey, TileKey> into, String page,
        Map<TileKey, TileKey> was)
    {
        for (Iterator<Map.Entry<TileKey, TileKey>> pairs = into.entrySet().iterator();
            pairs.hasNext();)
        {
            Map.Entry<TileKey, TileKey> pair = pairs.next();

            if (isOnPage(pair.getKey(), page)
                || (pair.getValue() != null && isOnPage(pair.getValue(), page)))
            {
                pairs.remove();
            }
        }

        if (was != null) into.putAll(was);
    }

    /** The same, for a map of squares to LISTS of squares. */
    private static void putBackEitherEnd(Map<TileKey, List<TileKey>> into, String page,
        Map<TileKey, List<TileKey>> was, boolean lists)
    {
        for (Iterator<Map.Entry<TileKey, List<TileKey>>> pairs
            = into.entrySet().iterator(); pairs.hasNext();)
        {
            Map.Entry<TileKey, List<TileKey>> pair = pairs.next();

            if (mentionsPage(pair.getKey(), pair.getValue(), page)) pairs.remove();
        }

        if (was != null) into.putAll(was);
    }

    private static Set<TileKey> membersOnPage(Set<TileKey> from, String page)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey key : from)
        {
            if (isOnPage(key, page)) out.add(key);
        }

        return out;
    }

    /** Replaces one page's entries with what a snapshot remembered of them (null leaves it empty). */
    private static <K extends SquareKeyed<K>, T> void putBack(Map<K, T> into, String page,
        Map<K, T> was)
    {
        for (Iterator<K> keys = into.keySet().iterator(); keys.hasNext();)
        {
            if (isOnPage(keys.next().square(), page)) keys.remove();
        }

        if (was != null) into.putAll(was);
    }

    private static void putMembersBack(Set<TileKey> into, String page, Set<TileKey> was)
    {
        for (Iterator<TileKey> keys = into.iterator(); keys.hasNext();)
        {
            if (isOnPage(keys.next(), page)) keys.remove();
        }

        if (was != null) into.addAll(was);
    }

    /**
     * The same for a set PAIRED ACROSS PAGES (`disabledPortals`): capture at either end, or undo restores half a pair.
     */
    private Set<TileKey> membersOnPageEitherEnd(Set<TileKey> from, String page)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey key : from)
        {
            if (isOnPage(key, page) || isOnPage(getPortalPartner(key), page)) out.add(key);
        }

        return out;
    }

    /**
     * Puts a paired set's page back, both ends of every pair; the pairing is read as it stands NOW, as `portals` is
     * restored first.
     */
    private void putPairedMembersBack(Set<TileKey> into, String page, Set<TileKey> was)
    {
        for (Iterator<TileKey> keys = into.iterator(); keys.hasNext();)
        {
            TileKey key = keys.next();

            if (isOnPage(key, page) || isOnPage(getPortalPartner(key), page)) keys.remove();
        }

        if (was != null) into.addAll(was);
    }

    /** Lets go of everything held ABOUT a set of squares and what POINTS AT them. */
    private boolean forgetSquares(Set<TileKey> squares)
    {
        return forgetSquares(squares, null);
    }

    /**
     * As above; `arriving` (each MOVING square and its destination) spares a label about to be built over by what it
     * names.
     */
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

    /**
     * Follows squares dragged to new coordinates, moved keys winning over ones that stayed; the rest of a key travels
     * unchanged (FR-013).  Two passes, so an entry moving ONTO a square being vacated is not overwritten.
     */
    private static <K extends SquareKeyed<K>, T> void moveKeys(Map<K, T> map,
        Map<TileKey, TileKey> moves)
    {
        Map<K, T> out = new LinkedHashMap<>();

        for (Map.Entry<K, T> entry : map.entrySet())
        {
            if (!moves.containsKey(entry.getKey().square())) out.put(entry.getKey(), entry.getValue());
        }

        for (Map.Entry<K, T> entry : map.entrySet())
        {
            TileKey to = moves.get(entry.getKey().square());

            if (to != null) out.put(entry.getKey().withSquare(to), entry.getValue());
        }

        map.clear();
        map.putAll(out);
    }

    /** The same for a set of squares. */
    private static void moveMembers(Set<TileKey> set, Map<TileKey, TileKey> moves)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey key : set)
        {
            TileKey moved = moves.get(key);

            out.add(moved == null ? key : moved);
        }

        set.clear();
        set.addAll(out);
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
         * A reconciliation that did not happen, with the pages that stopped it, so the missing page can be put back
         * before its id is retired.
         *
         * @param absent the pages the setup knows about that are not loaded; empty when a suspect numbering refused
         */
        public static Reconciliation declined(List<String> absent)
        {
            Reconciliation out = new Reconciliation();

            if (absent != null) out.declinedBecauseAbsent.addAll(absent);

            return out;
        }

        /**
         * Pages not loaded when a save declined to reconcile; empty when nothing was declined or a suspect numbering
         * refused.
         */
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

        /**
         * Names whose tile is gone but still referenced (timetable, home, placement), name to referrers; kept for a
         * person to resolve.
         */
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
     * Brings the setup into line with a changed diagram: lengths and directions go with their tile; a NAME is kept only
     * if something refers to it.  All is reported.
     */
    public Reconciliation reconcile(Set<TileKey> existing)
    {
        Reconciliation report = new Reconciliation();

        Set<TileKey> keys = new LinkedHashSet<>();

        for (TileKey tile : existing) keys.add(tile);

        report.droppedTileProperties.addAll(asStrings(dropMissing(tileLengths, keys)));
        report.droppedTileProperties.addAll(asStrings(dropMissing(tileDirections, keys)));
        report.droppedTileProperties.addAll(asStrings(dropMissing(barredArrivals, keys)));
        // dropMissing tests the KEY; the VALUES are squares too, or a plain deletion leaves a pairing for whatever is
        // drawn there next to INHERIT.
        report.droppedTileProperties.addAll(asStrings(dropMissing(stationSignals, keys)));
        report.droppedTileProperties.addAll(asStrings(dropMissing(blockedPoints, keys)));
        report.droppedTileProperties.addAll(asStrings(dropMissing(entrySignals, keys)));

        // A guard whose square is gone keeps its address, unreported (FR-326); one known by square alone goes, reported
        for (boolean entry : new boolean[] {true, false}) guards(entry).values().forEach(list -> list.stream()
            .filter(guard -> guard.address <= 0 && guard.square != null && !keys.contains(guard.square))
            .forEach(guard -> report.droppedTileProperties.add((entry ? "entry guard" : "protecting")
                + " signal at " + guard.square)));
        eachGuard(clearing(signal -> !keys.contains(signal)));

        // And the squares a station is held back by: a restriction on a gone square cannot be satisfied and would be
        // INHERITED.
        dropPointers(blockedPoints, blocker -> !keys.contains(blocker),
            blocker -> report.droppedTileProperties.add("restriction watching " + blocker));

        // linkNames and disabledPortals, remembered BY SQUARE, would be INHERITED by the next link drawn there;
        // reported.
        report.droppedTileProperties.addAll(asStrings(dropMissing(linkNames, keys)));

        for (TileKey key : dropMissingMembers(disabledPortals, keys))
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

        // Squares, not their printed form (FR-013): `pointNames.get(aString)` compiles (it takes Object) and does
        // nothing.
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

        // A station never NAMED is not covered by the loop above (it walks names).  Left behind, a sensor drawn there
        // later is silently a station and checkNames raises a blocking UNNAMED_STATION.  Only unnamed ones: a named
        // station is kept above while referenced.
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

    /**
     * Everything in the configurations that names this Point; deliberately textual, as this class does not know those
     * schemas.
     */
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

        // AND A CROSSING'S TWO HALVES AGREE: a direction stored on one square of a crossing that was once a turnout ran
        // one way there alone
        graph.settleCrossingHalves();

        // EVERY SQUARE RUNS AS ITS ARROWS SHOW (OB-351): a road shut where its arrow draws open is opened; the session
        // writes changes back here.
        graph.normalizeToArms();

        // EVERY RUN RUNS ONE WAY ALONG ITS LENGTH (OB-361): a square saying more than its run is given the run's
        // narrowest direction.  Written back likewise.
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
     * Every shared field name this build understands, by its name in the FILE; anything else was written by a NEWER
     * build (a LOAD keeps it, an id-translating import leaves it out).  Derived from the registry so a collection
     * cannot be read as unknown.
     */
    private Set<String> knownShared()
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
    private enum Held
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
     * Every shared field that can be held for an absent page, and what its values are made of.  ONE list, read by both
     * hold and merge, or a field in only one comes back with an ID where a NAME belongs, or is deleted by a save
     * (OB-067).
     */
    private static final Map<String, Held> HELD_FIELDS = heldFields();

    /**
     * Which collections are held back when their page is not loaded, and their shape in the FILE.  A METHOD so the
     * guard can address it by name; static, so the OB-025 registry does not cover it.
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
     * The shared object with every entry naming an absent page taken out and held; only when the numbering is known at
     * all (the on-disk repair path's first read knows no page).  Returns a copy safe to read into the live collections.
     */
    private JSONObject withoutAbsentPages(JSONObject root)
    {
        heldForAbsentPages.clear();

        if (pageIdToName.isEmpty()) return root;

        JSONObject out = new JSONObject();

        for (String field : root.keySet()) out.put(field, root.get(field));

        for (Map.Entry<String, Held> field : HELD_FIELDS.entrySet())
        {
            switch (field.getValue())
            {
                case PLAIN:
                    holdEntries(out, field.getKey(), false, false);
                    break;

                case SQUARE_VALUE:
                    holdEntries(out, field.getKey(), true, false);
                    break;

                case SQUARE_LIST_VALUE:
                    holdEntries(out, field.getKey(), false, true);
                    break;

                case SQUARE_LIST:
                    holdElements(out, field.getKey(), false);
                    break;

                case PAGE_LIST:
                    holdElements(out, field.getKey(), true);
                    break;
            }
        }

        return out;
    }

    /** Moves the entries of one keyed field whose squares are not all here into the held set. */
    private void holdEntries(JSONObject root, String field, boolean valueIsASquare,
        boolean valueIsSquares)
    {
        JSONObject src = root.optJSONObject(field);

        if (src == null) return;

        JSONObject keep = new JSONObject();
        JSONObject held = new JSONObject();

        for (String key : src.keySet())
        {
            Object value = src.get(key);

            boolean here = allHere(key);

            if (here && valueIsASquare && value instanceof String) here = allHere((String) value);

            if (here && valueIsSquares)
            {
                if (value instanceof String)
                {
                    here = allHere((String) value);
                }
                else if (value instanceof JSONArray)
                {
                    JSONArray each = (JSONArray) value;

                    for (int at = 0; here && at < each.length(); at++) here = allHere(memberSquare(each.get(at)));
                }
            }

            if (here) keep.put(key, value); else held.put(key, value);
        }

        if (held.length() > 0) heldForAbsentPages.put(field, held);

        root.put(field, keep);
    }

    /** The same for a bare-list field; `wholePages` is true when the elements are page names, not squares. */
    private void holdElements(JSONObject root, String field, boolean wholePages)
    {
        JSONArray src = root.optJSONArray(field);

        if (src == null) return;

        JSONArray keep = new JSONArray();
        JSONArray held = new JSONArray();

        for (int at = 0; at < src.length(); at++)
        {
            String element = String.valueOf(src.get(at));

            boolean here = wholePages ? pageIsHere(element) : allHere(element);

            if (here) keep.put(src.get(at)); else held.put(src.get(at));
        }

        if (held.length() > 0) heldForAbsentPages.put(field, held);

        root.put(field, keep);
    }

    /**
     * Puts a field's held entries back into what is about to be written, never over a live one: a returned page is
     * authoritative.
     */
    private void mergeHeld(JSONObject root, String field)
    {
        Object held = heldForAbsentPages.get(field);

        if (held instanceof JSONObject && root.optJSONObject(field) != null)
        {
            JSONObject into = root.getJSONObject(field);
            JSONObject from = (JSONObject) held;

            for (String key : from.keySet())
            {
                if (!into.has(key)) into.put(key, from.get(key));
            }
        }
        else if (held instanceof JSONArray && root.optJSONArray(field) != null)
        {
            JSONArray into = root.getJSONArray(field);
            JSONArray from = (JSONArray) held;

            Set<String> seen = new LinkedHashSet<>();

            for (int at = 0; at < into.length(); at++) seen.add(String.valueOf(into.get(at)));

            for (int at = 0; at < from.length(); at++)
            {
                if (seen.add(String.valueOf(from.get(at)))) into.put(from.get(at));
            }
        }
    }

    /**
     * Reads the shared half of a setup object in, over a store already emptied of it; split from load() so importing
     * can put a MERGED object through the same reading.  The active configuration is not read.
     *
     * @param wholeRoot the shared object as it came off disk, NOT the local `root` (the copy with absent pages
     *     filtered out); the difference is load-bearing
     */
    private void readShared(JSONObject wholeRoot)
    {
        // FIRST: everything below is translated out of page ids and needs what they were called when written.
        readStringMap(wholeRoot, "pages", pageNamesWhenWritten);

        // Entries naming a page not loaded are held, not read with the file's id standing in for a name (OB-067).
        JSONObject root = withoutAbsentPages(wholeRoot);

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

    /**
     * One collection of settings the store keeps, with everything the bookkeeping sites need of it.
     * `testStoreCollectionsAreHandledEverywhere` makes an omission loud; `reconcile` and `applyTo` stay written by hand.
     */
    private abstract class Kept
    {
        /** The name this collection has in the file, which is not always its name in the code. */
        final String json;

        Kept(String json)
        {
            this.json = json;
        }

        abstract void clear();

        /** Writes it into the shared file's root object, translated to stored keys. */
        abstract void write(JSONObject root);

        /** Reads it back out, translating as it goes. */
        abstract void read(JSONObject root);

        /** Follows a page rename, on both halves of a collection that names squares twice. */
        abstract void renamePage(String from, String to);

        /** Follows squares being dragged somewhere else. */
        abstract void move(Map<TileKey, TileKey> byKey);

        /**
         * Drops everything about gone squares and everything POINTING at them; true if anything was removed (four
         * callers write the setup to disk on true).
         *
         * @param arriving the moves in progress, so a label landed on by its own tile is spared
         */
        abstract boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving);

        /** Everything on one page, in a form restore can put back. */
        abstract Object snapshotOf(String page);

        /** Puts one page back as snapshotOf found it. */
        abstract void restoreTo(String page, Object snapshot);

        /** Adds every square on this page that this collection names, as a key OR a value. */
        abstract void squaresOn(String page, Set<TileKey> into);
    }

    private interface Reader<C>
    {
        void read(JSONObject root, String field, C into);
    }

    /** A map keyed by squares, written through `stored` and read through `reader`. */
    private class MapKept<K extends SquareKeyed<K>, V> extends Kept
    {
        final Map<K, V> map;
        private final Function<Map<K, V>, Map<String, ?>> stored;
        private final Reader<Map<K, V>> reader;

        MapKept(String json, Map<K, V> map, Function<Map<K, V>, Map<String, ?>> stored, Reader<Map<K, V>> reader)
        {
            super(json);
            this.map = map;
            this.stored = stored;
            this.reader = reader;
        }

        @Override void clear() { map.clear(); }

        @Override void write(JSONObject root) { root.put(json, new JSONObject(stored.apply(map))); }

        @Override void read(JSONObject root) { reader.read(root, json, map); }

        /** Rewrites the squares the values name; most values name none. */
        void followValues(UnaryOperator<TileKey> to) { }

        @Override void renamePage(String from, String to)
        {
            followValues(square -> rekeyOne(square, from, to));
            rekey(map, from, to);
        }

        @Override void move(Map<TileKey, TileKey> byKey)
        {
            followValues(square ->
            {
                TileKey moved = byKey.get(square);

                return moved == null ? square : moved;
            });
            moveKeys(map, byKey);
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = false;

            for (TileKey key : squares) any |= map.remove(key) != null;

            return any;
        }

        @Override Object snapshotOf(String page) { return onPage(map, page); }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            putBack(map, page, (Map<K, V>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            for (K key : new ArrayList<>(map.keySet()))
            {
                TileKey bare = key == null ? null : key.square();

                if (isOnPage(bare, page)) into.add(bare);
            }
        }
    }

    /**
     * A square AND a route across it, to the way the track faces on that route; ask the key which square it is on
     * (FR-013).
     */
    private class DirectionMapKept extends MapKept<DirectionKey, String>
    {
        DirectionMapKept(String json, Map<DirectionKey, String> map)
        {
            super(json, map, AutonomyCompanionStore.this::translateKeys, AutonomyCompanionStore.this::readDirectionMap);
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = false;

            for (Iterator<DirectionKey> keys = map.keySet().iterator(); keys.hasNext();)
            {
                if (squares.contains(keys.next().square()))
                {
                    keys.remove();
                    any = true;
                }
            }

            return any;
        }
    }

    /**
     * A square to another square (a portal to its far end, a caption to its station); both halves follow a rename and a
     * move.
     */
    private class PairMapKept extends MapKept<TileKey, TileKey>
    {
        /** Whether a landing square keeps its entry when the arriving tile is what it points at: captions only. */
        final boolean spareArriving;

        PairMapKept(String json, Map<TileKey, TileKey> map, boolean spareArriving)
        {
            super(json, map, AutonomyCompanionStore.this::translateTileMap,
                AutonomyCompanionStore.this::readSquarePairMap);
            this.spareArriving = spareArriving;
        }

        @Override void followValues(UnaryOperator<TileKey> to) { map.replaceAll((key, value) -> to.apply(value)); }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = false;

            for (TileKey key : squares)
            {
                if (spareArriving)
                {
                    TileKey names = map.get(key);

                    if (names != null && arriving != null && key.equals(arriving.get(names))) continue;
                }

                any |= map.remove(key) != null;
            }

            // And anything pointing AT a gone square; no arriving exception, as a vacated square is never in this set.
            for (Iterator<Map.Entry<TileKey, TileKey>> pairs = map.entrySet().iterator();
                pairs.hasNext();)
            {
                if (squares.contains(pairs.next().getValue()))
                {
                    pairs.remove();
                    any = true;
                }
            }

            return any;
        }

        // BOTH ends: a portal's two halves are normally on different pages.
        @Override Object snapshotOf(String page) { return onPageEitherEnd(map, page); }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            putBackEitherEnd(map, page, (Map<TileKey, TileKey>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            super.squaresOn(page, into);
            addOnPage(map.values(), page, into);
        }
    }

    /**
     * A square to a list of squares (signals protecting a station, squares holding it back); the snapshot copies the
     * lists.
     */
    private class ListMapKept extends MapKept<TileKey, List<TileKey>>
    {
        ListMapKept(String json, Map<TileKey, List<TileKey>> map)
        {
            super(json, map, AutonomyCompanionStore.this::translateTileListMap,
                AutonomyCompanionStore.this::readSquareListMap);
        }

        @Override void followValues(UnaryOperator<TileKey> to)
        {
            map.replaceAll((key, squares) -> squares.stream().map(to).collect(Collectors.toCollection(ArrayList::new)));
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = super.forget(squares, arriving);

            // A pointer at track that has been built over is one nothing can satisfy or clear.
            return dropPointers(map, squares::contains, gone -> { }) | any;
        }

        // BOTH ends: a station's protecting signal and a blocking point are routinely on another page.
        @Override Object snapshotOf(String page)
        {
            return copyLists(onPageEitherEnd(map, page, true));
        }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            putBackEitherEnd(map, page, copyLists((Map<TileKey, List<TileKey>>) snapshot), true);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            super.squaresOn(page, into);

            for (List<TileKey> pointed : new ArrayList<>(map.values()))
            {
                for (TileKey one : pointed) if (isOnPage(one, page)) into.add(one);
            }
        }
    }

    /** Guards (FR-326): square lists for older builds under `json`; address, protocol and square under `addresses`. */
    private class GuardMapKept extends MapKept<TileKey, List<GuardSignal>>
    {
        final String addresses;

        GuardMapKept(String json, String addresses, Map<TileKey, List<GuardSignal>> map)
        {
            super(json, map, null, null);
            this.addresses = addresses;
        }

        @Override void write(JSONObject root)
        {
            root.put(json, new JSONObject(translateTileListMap(squaresOf(map))));
            JSONObject out = new JSONObject();
            map.forEach((station, guards) -> out.put(toStored(station.toString()), new JSONArray(guards.stream()
                .map(guard -> new JSONObject().put("address", guard.address > 0 ? (Object) guard.address : null)
                    .put("protocol", guard.address > 0 ? guard.protocol.name() : null)
                    .put("square", guard.square == null ? null : toStored(guard.square.toString())))
                .collect(Collectors.toList()))));
            root.put(addresses, out);
        }

        @Override void read(JSONObject root)
        {
            Map<TileKey, List<TileKey>> lists = new LinkedHashMap<>();
            Map<TileKey, List<GuardSignal>> recorded = new LinkedHashMap<>();
            JSONObject object = root.optJSONObject(addresses);
            readSquareListMap(root, json, lists);
            for (String key : object == null ? Collections.<String>emptySet() : object.keySet())
            {
                TileKey station = parseTileKey(fromStored(key));
                JSONArray guards = object.optJSONArray(key);
                if (station == null || guards == null) continue;
                List<GuardSignal> read = new ArrayList<>();
                for (int at = 0; at < guards.length(); at++)
                {
                    JSONObject one = guards.optJSONObject(at);
                    String square = one == null ? null : one.optString("square", null);
                    if (one != null) read.add(new GuardSignal(one.optInt("address", 0), Accessory
                        .determineAccessoryDecoderType(one.optString("protocol", null)), square == null ? null
                        : parseTileKey(fromStored(square))));
                }
                recorded.put(station, read);
            }
            Set<TileKey> stations = new LinkedHashSet<>(lists.keySet());
            stations.addAll(recorded.keySet());
            for (TileKey station : stations)
            {
                List<TileKey> squares = lists.getOrDefault(station, Collections.<TileKey>emptyList());
                List<GuardSignal> guards = recorded.get(station);
                // Unrecorded (an older setup) or changed by an older build: the square list, plus the guards on no square
                if (guards == null || !squaresOf(guards).equals(squares))
                {
                    List<GuardSignal> rebuilt = guardsAt(squares);
                    if (guards != null) guards.stream().filter(guard -> guard.square == null).forEach(rebuilt::add);
                    guards = rebuilt;
                }
                if (!distinct(guards).isEmpty()) map.put(station, distinct(guards));
            }
        }

        @Override void followValues(UnaryOperator<TileKey> to)
        {
            map.replaceAll((key, guards) -> guards.stream().map(guard -> guard.square == null ? guard
                : guard.at(to.apply(guard.square))).collect(Collectors.toCollection(ArrayList::new)));
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            return super.forget(squares, arriving) | eachGuard(map, clearing(squares::contains));
        }

        // BOTH ends, as `ListMapKept`: a guard is routinely on another page.  Lists are replaced, never changed in place.
        @Override Object snapshotOf(String page)
        {
            Map<TileKey, List<GuardSignal>> out = new LinkedHashMap<>(map);
            out.entrySet().removeIf(entry -> !mentionsPage(entry.getKey(), squaresOf(entry.getValue()), page));
            return out;
        }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            map.entrySet().removeIf(entry -> mentionsPage(entry.getKey(), squaresOf(entry.getValue()), page));
            if (snapshot != null) map.putAll((Map<TileKey, List<GuardSignal>>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            super.squaresOn(page, into);
            map.values().forEach(guards -> squaresOf(guards).stream().filter(one -> isOnPage(one, page)).forEach(into::add));
        }
    }

    /** A set the store keeps; subclasses say what its members are. */
    private abstract class SetKept<T> extends Kept
    {
        final Set<T> set;

        SetKept(String json, Set<T> set)
        {
            super(json);
            this.set = set;
        }

        @Override void clear() { set.clear(); }
    }

    /** A plain set of squares: which are stations, which links are switched off. */
    private class SquareSetKept extends SetKept<TileKey>
    {
        /** Whether the members are paired across pages, which only `disabledLinks` is. */
        final boolean paired;

        SquareSetKept(String json, Set<TileKey> set)
        {
            this(json, set, false);
        }

        SquareSetKept(String json, Set<TileKey> set, boolean paired)
        {
            super(json, set);
            this.paired = paired;
        }

        @Override void write(JSONObject root) { root.put(json, new JSONArray(translateSet(set))); }

        @Override void read(JSONObject root) { readSquareSet(root, json, set); }

        @Override void renamePage(String from, String to)
        {
            Set<TileKey> renamed = new LinkedHashSet<>();

            for (TileKey key : set) renamed.add(rekeyOne(key, from, to));

            set.clear();
            set.addAll(renamed);
        }

        @Override void move(Map<TileKey, TileKey> byKey) { moveMembers(set, byKey); }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            return set.removeAll(squares);
        }

        @Override Object snapshotOf(String page)
        {
            return paired ? membersOnPageEitherEnd(set, page) : membersOnPage(set, page);
        }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            if (paired) putPairedMembersBack(set, page, (Set<TileKey>) snapshot);

            else putMembersBack(set, page, (Set<TileKey>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            addOnPage(set, page, into);
        }
    }

    /**
     * A set of whole PAGES (which pages autonomy ignores); square-level sites do nothing here, by decision.  Translated
     * by page id on write.
     */
    private class PageSetKept extends SetKept<String>
    {
        PageSetKept(String json, Set<String> set) { super(json, set); }

        @Override void write(JSONObject root) { root.put(json, new JSONArray(translatePages(set))); }

        @Override void read(JSONObject root)
        {
            // Read raw and translated afterwards: it holds page names, not squares.
            readStringSet(root, json, set);
            untranslatePages(set);
        }

        @Override void renamePage(String from, String to)
        {
            if (set.remove(from)) set.add(to);
        }

        @Override void move(Map<TileKey, TileKey> byKey) { }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving) { return false; }

        @Override Object snapshotOf(String page) { return null; }

        @Override void restoreTo(String page, Object snapshot) { }

        @Override void squaresOn(String page, Set<TileKey> into) { }
    }

    /** Built on first use: a field initializer would hold nulls for the collections declared below it. */
    private List<Kept> kept;

    /** Every collection of settings the store keeps: the list a new one is added to. */
    private List<Kept> kept()
    {
        if (kept != null) return kept;

        List<Kept> all = new ArrayList<>();

        all.add(new MapKept<>("pointNames", pointNames, this::translateKeys, this::readSquareMap));
        all.add(new SquareSetKept("stations", stations));
        all.add(new MapKept<>("tileLengths", tileLengths, this::translateLengths, this::readSquareIntMap));
        all.add(new DirectionMapKept("tileDirections", tileDirections));
        all.add(new MapKept<>("barredArrivals", barredArrivals, this::translateKeys, this::readSquareMap));
        all.add(new GuardMapKept("stationSignals", "stationSignalAddresses", stationSignals));
        all.add(new GuardMapKept("entrySignals", "entrySignalAddresses", entrySignals));
        all.add(new ListMapKept("blockedPoints", blockedPoints));
        all.add(new PairMapKept("portals", portals, false));
        all.add(new PairMapKept("captions", captions, true));
        all.add(new MapKept<>("linkNames", linkNames, this::translateKeys, this::readSquareMap));
        all.add(new PageSetKept("excludedPages", excludedPages));

        // Page NAMES, translated on write like `excludedPages`, so a rename carries the decision with it.
        all.add(new PageSetKept("keptDespiteRepeats", keptDespiteRepeats));
        // Called disabledLinks in the file and disabledPortals in the code.  Named once, here.
        all.add(new SquareSetKept("disabledLinks", disabledPortals, true));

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

    private File folder()
    {
        return new File(layoutFolder, FOLDER);
    }

    /** Where the setup as it stood before an editing session is kept (OB-108); exists only during an edit. */
    private File beforeEditFile()
    {
        return new File(folder(), "setup-before-edit.json");
    }

    /**
     * Writes down the setup as it was before the layout editor started changing it (OB-108), so a dying process loses
     * nothing; put back if still there next time.  Returns whether it reached disk.
     */
    public boolean rememberBeforeEdit(JSONObject was)
    {
        if (!isUsable() || was == null) return false;

        try
        {
            folder().mkdirs();

            writeJson(beforeEditFile(), was);

            return true;
        }
        catch (IOException couldNotWrite)
        {
            // The edit goes ahead either way: a safety net that cannot be written is no reason to refuse.
            return false;
        }
    }

    /**
     * Forgets the pre-edit snapshot when the editing session ended properly (Save, or Cancel after the editor put the
     * setup back); "still here" means the last session did not finish.  Returns whether the note is gone.
     */
    public boolean forgetBeforeEdit()
    {
        return forgetTheNote() == Note.GONE;
    }

    /** What is left of the note: nothing, a copy of the setup, or the old note. */
    public enum Note { GONE, REWRITTEN, STALE }

    /** `forgetBeforeEdit`, saying which outcome it reached. */
    public Note forgetTheNote()
    {
        File was = beforeEditFile();
        if (!was.isFile() || was.delete()) return Note.GONE;
        // The delete failed (not exotic under OneDrive), and a note that cannot be removed will be APPLIED, undoing the
        // saved work.  So it is overwritten with the current setup IN PLACE, not through writeAtomically (its move
        // needs the DELETE access that just failed); a torn write fails unfinishedEdit's shape check and is kept and
        // reported.
        try (FileOutputStream out = new FileOutputStream(was))
        {
            out.write(snapshotSetup().toString(2).getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        catch (IOException | RuntimeException norThat)
        {
            return Note.STALE;
        }

        return Note.REWRITTEN;
    }

    /**
     * Whether a pre-edit note is on disk, whatever this build makes of it: `unfinishedEdit` returns null for none or an
     * unusable one, and the latter deserves a log line.
     */
    public boolean hasUnfinishedEditNote()
    {
        return beforeEditFile().isFile();
    }

    /** The setup as it stood before an editing session that never ended; null when the last session closed properly. */
    public JSONObject unfinishedEdit()
    {
        File was = beforeEditFile();

        if (!was.isFile()) return null;

        JSONObject note;

        try
        {
            note = new JSONObject(new String(Files.readAllBytes(was.toPath()),
                StandardCharsets.UTF_8));
        }
        catch (IOException | RuntimeException unreadable)
        {
            // Unreadable is not absent, but the answer is the same: leave the setup alone.
            return null;
        }

        // The same checks `load()` makes: `restoreSetup` is safe for snapshotSetup's output, not for a note off disk
        // from another run or build (`{}`, version 99).  Refused and KEPT, as it may belong to the newer build run
        // next.
        if (!(note.opt("shared") instanceof JSONObject)
            || !(note.opt("configurations") instanceof JSONObject)
            || note.getJSONObject("shared").optInt("version", VERSION) > VERSION)
        {
            return null;
        }

        return note;
    }

    /**
     * The lowest version that can read what is about to be written: 2 where a station carries several signals, else 1,
     * so most setups stay readable by the previous build.
     */
    private int versionWritten()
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

    private File configurationFile(String name)
    {
        return new File(folder(), CONFIGURATION_PREFIX + CS2File.sanitizeFilename(name) + ".json");
    }

    /**
     * Whether another configuration would be written to the same file as this name (sanitizing is many to one: "Night:
     * Yard" and "Night_ Yard"); checked at create, import and rename.  Returns the owner of that file or null; `except`
     * may share it.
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
     * Refuses a name that would be saved in another configuration's file, naming it (not `ERROR_NAME_IN_USE`, which
     * would mislead).
     *
     * @throws IOException a `NameSharesAFile`, naming the configuration that already owns that file
     */
    private void refuseASharedFile(String name, String except) throws IOException
    {
        String owner = fileNameTaken(name, except);

        if (owner != null) throw new NameSharesAFile(owner);
    }

    private void writeJson(File target, final JSONObject json) throws IOException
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

    /**
     * A key as it is stored: the page id where known, else the name, so a page added since the index was read still
     * round trips.  A page NAME equal to another's ID misroutes this and pageOf (OB-067); FR-013 replaces these keys.
     */
    private String toStored(String key)
    {
        // The LAST colon, as parseTileKey, isOnPage and rekeyOne do (OB-071): a page name may contain one ("Yard:
        // Upper").
        int colon = key.lastIndexOf(':');

        if (colon < 0) return key;

        // Every in-memory key belongs to a loaded page (the rest was held back at read time, OB-067).
        String id = pageNameToId.get(key.substring(0, colon));

        return id == null ? key : id + key.substring(colon);
    }

    private String fromStored(String key)
    {
        // The LAST colon - see toStored above.
        int colon = key.lastIndexOf(':');

        if (colon < 0) return key;

        return pageOf(key.substring(0, colon)) + key.substring(colon);
    }

    /**
     * The page a stored key's page part (an id, or an old file's name) names, or null; the ONE place that answers
     * "which page is this".
     */
    private String resolvePage(String stored)
    {
        String whenWritten = pageNamesWhenWritten.get(stored);

        // RENUMBERED: the name the file recorded is still in the index, under whatever number.
        if (whenWritten != null && pageNameToId.containsKey(whenWritten)) return whenWritten;

        // RENAMED, or simply unmoved: the index knows this id (leaving it out would hold back a renamed page, MT-135).
        return pageIdToName.get(stored);
    }

    /**
     * What page a stored id means: if the name this id used to carry still exists (see pageIdConflicts) the page was
     * RENUMBERED and the NAME is followed; otherwise renamed and the index is right.  Returns the id when nothing is
     * known.
     */
    private String pageOf(String id)
    {
        String resolved = resolvePage(id);

        // The id itself when nothing resolves it; pageIsHere exists because an id is a legal page name.
        return resolved == null ? id : resolved;
    }

    /**
     * Whether a stored page part names a page that is here, which `pageOf` cannot say by return value (an id is a legal
     * page name).
     */
    private boolean pageIsHere(String stored)
    {
        if (resolvePage(stored) != null) return true;

        // The file names this id and neither question found it: the page is genuinely not loaded.
        if (pageNamesWhenWritten.get(stored) != null) return false;

        // Otherwise it is an unambiguous NAME: older files, or a page added since the index was read, have no id.
        return true;
    }

    /**
     * Whether every square a stored entry names (`parts`) is on a page that is here; the VALUE side matters as much as
     * the key.
     */
    private boolean allHere(String... parts)
    {
        for (String part : parts)
        {
            if (part == null) continue;

            int colon = part.lastIndexOf(':');

            if (!pageIsHere(colon < 0 ? part : part.substring(0, colon))) return false;
        }

        return true;
    }

    /** A collection's keys as they go on disk (page ID, not name); generic over {@link SquareKeyed} (FR-013). */
    private <K extends SquareKeyed<K>> Map<String, String> translateKeys(Map<K, String> map)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (Map.Entry<K, String> entry : map.entrySet())
        {
            out.put(toStored(entry.getKey().toString()), entry.getValue());
        }

        return out;
    }

    /**
     * Reads the directions in, translating each key as it is read: the one collection keyed by a square AND a route.
     * One pass, since `Map.get` takes Object and a stored key in a memory-keyed field silently misses; a key that will
     * not parse is dropped.
     */
    private void readDirectionMap(JSONObject root, String field, Map<DirectionKey, String> into)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet())
        {
            String memory = fromStored(key);

            int hash = memory.lastIndexOf('#');

            if (hash < 0) continue;

            TileKey tile = parseTileKey(memory.substring(0, hash));

            if (tile == null) continue;

            String[] route = memory.substring(hash + 1).split(",");

            if (route.length != 2) continue;

            try
            {
                into.put(new DirectionKey(tile,
                    new RouteId(Integer.parseInt(route[0]), Integer.parseInt(route[1]))),
                    object.getString(key));
            }
            catch (NumberFormatException notARoute)
            {
                // A key whose route part is not two numbers is not one this build wrote.
            }
        }
    }

    private Map<String, Object> translateTileListMap(Map<TileKey, List<TileKey>> map)
    {
        Map<String, Object> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, List<TileKey>> entry : map.entrySet())
        {
            List<String> values = new ArrayList<>();

            for (TileKey value : entry.getValue()) values.add(toStored(value.toString()));

            // A bare string, as every earlier version wrote; an array only where a second signal is paired.
            out.put(toStored(entry.getKey().toString()), values.size() == 1 ? values.get(0) : new JSONArray(values));
        }

        return out;
    }

    private Map<String, String> translateTileMap(Map<TileKey, TileKey> map)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, TileKey> entry : map.entrySet())
        {
            out.put(toStored(entry.getKey().toString()), toStored(entry.getValue().toString()));
        }

        return out;
    }

    /**
     * The same for a set of whole PAGES; a bare page name passes unchanged, as does a page the index has not heard of.
     */
    private Set<String> translatePages(Set<String> pages)
    {
        Set<String> out = new LinkedHashSet<>();

        for (String page : pages)
        {
            String id = pageNameToId.get(page);

            out.add(id == null ? page : id);
        }

        return out;
    }

    private void untranslatePages(Set<String> pages)
    {
        Set<String> out = new LinkedHashSet<>();

        for (String stored : pages)
        {
            // As fromStored: excluded pages are named by id, but ONLY when the file recorded that id (OB-092), as
            // `translatePages` falls back to a bare NAME that may look like a number.
            out.add(pageNamesWhenWritten.containsKey(stored) ? pageOf(stored) : stored);
        }

        pages.clear();
        pages.addAll(out);
    }

    private Set<String> translateSet(Set<TileKey> set)
    {
        Set<String> out = new LinkedHashSet<>();

        for (TileKey key : set) out.add(toStored(key.toString()));

        return out;
    }

    /**
     * Takes the map rather than reaching for the field, so a second int-valued collection is not written under the
     * first one's name.
     */
    private Map<String, Integer> translateLengths(Map<TileKey, Integer> lengths)
    {
        Map<String, Integer> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, Integer> entry : lengths.entrySet())
        {
            out.put(toStored(entry.getKey().toString()), entry.getValue());
        }

        return out;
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

        // Compared as SQUARES (FR-013): `wanted.equals(entry.getValue())` on printed forms compiles and is always
        // false.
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

    /**
     * Forgets every caption whose station or page is gone, returning which; the square the text sits on is NOT required
     * to hold anything.
     */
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

    /** A station together with the page a caption of it sits on, as one value to be compared. */
    private static String captionedOnItsPage(String captionKey, Object station)
    {
        TileKey square = parseTileKey(captionKey);

        return station + "\n" + (square == null ? "" : square.getPage());
    }

    /**
     * Two file keys in square order: page id as text ("10" before "2"), then row, then column; a non-square key comes
     * after.
     */
    private static int bySquare(String a, String b)
    {
        TileKey first = parseTileKey(a);
        TileKey second = parseTileKey(b);

        if (first == null || second == null)
        {
            return first == null && second == null ? a.compareTo(b) : first == null ? 1 : -1;
        }

        int byPage = first.getPage().compareTo(second.getPage());

        if (byPage != 0) return byPage;

        int byRow = Integer.compare(first.getY(), second.getY());

        return byRow != 0 ? byRow : Integer.compare(first.getX(), second.getX());
    }

    // Public: the session prunes stale point data by tile, and has to be able to read the page out of a stored key to tell
    // "this square is gone" from "this square is on a page autonomy was told to ignore".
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

    /** The same square on a renamed page, or the square unchanged (FR-013). */
    private static TileKey rekeyOne(TileKey key, String fromPage, String toPage)
    {
        if (key == null) return null;

        return key.getPage().equals(fromPage) ? new TileKey(toPage, key.getX(), key.getY()) : key;
    }

    /**
     * The same key on a renamed page, by isOnPage's rule: renaming "Yard" must not rewrite the keys of "Yard: Upper".
     */
    private static String rekeyOne(String key, String fromPage, String toPage)
    {
        if (key == null) return null;

        // The suffix, where there is one, is carried across untouched
        int hash = key.lastIndexOf('#');

        String square = hash > 0 ? key.substring(0, hash) : key;
        String suffix = hash > 0 ? key.substring(hash) : "";

        TileKey parsed = parseTileKey(square);

        if (parsed == null || !parsed.getPage().equals(fromPage)) return key;

        return toPage + ":" + parsed.getX() + "," + parsed.getY() + suffix;
    }

    /** Moves a collection's entries from one page name to another. */
    private static <K extends SquareKeyed<K>, T> void rekey(Map<K, T> map, String fromPage,
        String toPage)
    {
        Map<K, T> renamed = new LinkedHashMap<>();

        for (Map.Entry<K, T> entry : map.entrySet())
        {
            renamed.put(
                entry.getKey().withSquare(rekeyOne(entry.getKey().square(), fromPage, toPage)),
                entry.getValue());
        }

        map.clear();
        map.putAll(renamed);
    }

    /** Keys, as the strings a report shows a person (FR-013): the one door where a key becomes its printed form. */
    private static <K> List<String> asStrings(List<K> keys)
    {
        List<String> out = new ArrayList<>();

        for (K key : keys) out.add(key.toString());

        return out;
    }

    /** The same, for a plain set of squares: the ones that were dropped. */
    private static List<TileKey> dropMissingMembers(Set<TileKey> members, Set<TileKey> existing)
    {
        List<TileKey> gone = new ArrayList<>();

        for (TileKey key : members)
        {
            if (!existing.contains(key)) gone.add(key);
        }

        members.removeAll(gone);

        return gone;
    }

    /** Forgets a collection's entries whose square is no longer on the diagram, answering the keys dropped. */
    private static <K extends SquareKeyed<K>, T> List<K> dropMissing(Map<K, T> map,
        Set<TileKey> existing)
    {
        List<K> gone = new ArrayList<>();

        for (K key : map.keySet())
        {
            if (!existing.contains(key.square())) gone.add(key);
        }

        for (K key : gone) map.remove(key);

        return gone;
    }

    /**
     * Drops pointers at gone squares from each list of a square-to-squares collection, and entries left empty, telling
     * `dropped` each; true if anything went.  A NEW list each time.
     */
    private static boolean dropPointers(Map<TileKey, List<TileKey>> map,
        Predicate<TileKey> gone, java.util.function.Consumer<TileKey> dropped)
    {
        boolean any = false;

        for (Iterator<Map.Entry<TileKey, List<TileKey>>> pairs
            = map.entrySet().iterator(); pairs.hasNext();)
        {
            Map.Entry<TileKey, List<TileKey>> pair = pairs.next();

            List<TileKey> kept = new ArrayList<>();

            for (TileKey pointer : pair.getValue())
            {
                if (!gone.test(pointer)) kept.add(pointer);
                else
                {
                    dropped.accept(pointer);
                    any = true;
                }
            }

            if (kept.isEmpty())
            {
                pairs.remove();
                any = true;
            }
            else pair.setValue(kept);
        }

        return any;
    }

    /**
     * Reads a square-keyed field, translating each key as it arrives (FR-013, OB-067); a key that will not parse is
     * dropped.
     */
    private void readSquareMap(JSONObject root, String field, Map<TileKey, String> into)
    {
        readSquareValues(root, field, into, JSONObject::getString);
    }

    /** The same, for the one field whose values are numbers. */
    private void readSquareIntMap(JSONObject root, String field, Map<TileKey, Integer> into)
    {
        readSquareValues(root, field, into, JSONObject::getInt);
    }

    /** The square-keyed readers but the pair map: a value read only where its key parses; null drops the entry. */
    private <V> void readSquareValues(JSONObject root, String field, Map<TileKey, V> into,
        java.util.function.BiFunction<JSONObject, String, V> value)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet())
        {
            TileKey tile = parseTileKey(fromStored(key));
            V read = tile == null ? null : value.apply(object, key);

            if (read != null) into.put(tile, read);
        }
    }

    /** The same for a square VALUE, dropped where it will not parse; read even under a bad key, as it always was. */
    private void readSquarePairMap(JSONObject root, String field, Map<TileKey, TileKey> into)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet())
        {
            TileKey tile = parseTileKey(fromStored(key));
            TileKey value = parseTileKey(fromStored(object.getString(key)));

            if (tile != null && value != null) into.put(tile, value);
        }
    }

    /** The same where the value is one square or an array; a bad member is dropped and the rest kept. */
    private void readSquareListMap(JSONObject root, String field, Map<TileKey, List<TileKey>> into)
    {
        readSquareValues(root, field, into, (object, key) ->
        {
            List<TileKey> values = new ArrayList<>();

            Object raw = object.get(key);

            if (raw instanceof JSONArray)
            {
                JSONArray each = (JSONArray) raw;

                for (int i = 0; i < each.length(); i++)
                {
                    TileKey member = parseTileKey(fromStored(each.getString(i)));

                    if (member != null) values.add(member);
                }
            }
            else
            {
                TileKey only = parseTileKey(fromStored(String.valueOf(raw)));

                if (only != null) values.add(only);
            }

            // An entry whose members ALL failed is dropped, not stored empty: `"key": []` is the array form gained at
            // version 2.
            return values.isEmpty() ? null : values;
        });
    }

    /** A set of squares, translated as it is read. */
    private void readSquareSet(JSONObject root, String field, Set<TileKey> into)
    {
        JSONArray array = root.optJSONArray(field);

        if (array == null) return;

        for (int i = 0; i < array.length(); i++)
        {
            TileKey tile = parseTileKey(fromStored(array.getString(i)));

            if (tile != null) into.add(tile);
        }
    }

    private static void readStringMap(JSONObject root, String field, Map<String, String> into)
    {
        JSONObject object = root.optJSONObject(field);

        if (object == null) return;

        for (String key : object.keySet()) into.put(key, object.getString(key));
    }

    private static void readStringSet(JSONObject root, String field, Set<String> into)
    {
        JSONArray array = root.optJSONArray(field);

        if (array == null) return;

        for (int i = 0; i < array.length(); i++) into.add(array.getString(i));
    }

    /**
     * Folds the timetable entries an earlier build set aside back into the timetable, each after the entry it followed
     * (first if none, last if that is gone), and forgets the list.
     */
    static void bringBackTheEntriesSetAside(JSONObject configuration)
    {
        JSONArray aside = configuration.optJSONArray(ENTRIES_SET_ASIDE);

        configuration.remove(ENTRIES_SET_ASIDE);

        if (aside == null || aside.length() == 0) return;

        JSONObject globals = AutonomySession.storedGlobals(configuration);

        JSONArray table = globals.optJSONArray("timetable");

        List<Object> kept = new ArrayList<>();

        for (int i = 0; table != null && i < table.length(); i++) kept.add(table.get(i));

        Set<Object> broughtBack = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

        for (int i = 0; i < aside.length(); i++)
        {
            JSONObject item = aside.optJSONObject(i);

            JSONObject entry = item == null ? null : item.optJSONObject("entry");

            if (entry == null) continue;

            JSONObject after = item.optJSONObject("after");

            int at = after == null ? 0 : kept.size();

            for (int j = 0; after != null && j < kept.size(); j++)
            {
                Object candidate = kept.get(j);

                if (candidate instanceof JSONObject && !broughtBack.contains(candidate)
                    && sameRun(after, (JSONObject) candidate))
                {
                    at = j + 1;

                    break;
                }
            }

            while (at < kept.size() && broughtBack.contains(kept.get(at))) at++;

            kept.add(at, entry);

            broughtBack.add(entry);
        }

        globals.put("timetable", new JSONArray(kept));
    }

    /** Whether two timetable entries send the same train the same way. */
    private static boolean sameRun(JSONObject a, JSONObject b)
    {
        if (a == null || b == null || !a.optString("loc").equals(b.optString("loc"))) return false;

        JSONArray p = a.optJSONArray("path");
        JSONArray q = b.optJSONArray("path");

        if (p == null || q == null || p.length() != q.length()) return false;

        for (int i = 0; i < p.length(); i++)
        {
            JSONObject x = p.optJSONObject(i);
            JSONObject y = q.optJSONObject(i);

            if (x == null || y == null || !x.optString("start").equals(y.optString("start"))
                || !x.optString("end").equals(y.optString("end")))
            {
                return false;
            }
        }

        return true;
    }
}
