package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;

/**
 * One layout's autonomy setup, from the files on disk to the graph a train can run on: store, tile graph, reduction
 * and generated configuration.  Every edit goes through here and re-derives, so a screen never disagrees with the
 * railway.  Headless, so the editor and the viewer share one object and it is testable without a screen.
 *
 * @author Adam
 */
public class AutonomySession
{
    /** The longest train the length dropdowns offer (OB-294), named so the two dropdowns cannot disagree. */
    public static final int ROUTE_TRAIN_LENGTH_MAX = 40;

    final AutonomyCompanionStore store;

    List<LayoutDiagram> pages = new ArrayList<>();
    TileGraph graph;
    volatile GraphReducer reducer;

    boolean dirty = false;
    /** Whether a program's writes through `AutonomySetup` wait for its save; set and cleared there. */
    volatile boolean programWrote;

    private final SessionImport sessionImport = new SessionImport(this);

    private final SetupCaptions setupCaptions = new SetupCaptions(this);

    private final SetupMigration setupMigration = new SetupMigration(this);

    private final SetupDirections setupDirections = new SetupDirections(this);

    private final SetupLengths setupLengths = new SetupLengths(this);

    private final SetupChecks setupChecks = new SetupChecks(this);

    private final SetupGuards setupGuards = new SetupGuards(this);

    private final CoveredSquares coveredSquares = new CoveredSquares(this);

    private final SetupStations setupStations = new SetupStations(this);

    private final SetupTrains setupTrains = new SetupTrains(this);

    public AutonomySession(File layoutFolder)
    {
        this.store = new AutonomyCompanionStore(layoutFolder);
    }

    /** Mass Assign Lengths, track and station lengths, and the berth and run-in checks on them. */
    public SetupLengths lengths()
    {
        return setupLengths;
    }

    /** The findings: the check, its counts and the inspections of the built setup. */
    public SetupChecks checks()
    {
        return setupChecks;
    }

    /** The station guards and protecting signals, and the notices about them. */
    public SetupGuards guards()
    {
        return setupGuards;
    }

    /** What standing trains cover and block, for the diagram's orange and gray. */
    public CoveredSquares covered()
    {
        return coveredSquares;
    }

    public AutonomyCompanionStore getStore()
    {
        return store;
    }

    /** Whether this layout can hold a setup: autonomy is local-layout only, its files live beside the diagram. */
    public boolean isUsable()
    {
        return store.isUsable();
    }

    public boolean exists()
    {
        return store.exists();
    }

    /** One-way runs, the directions of the roads, and the marks the diagrams draw for them. */
    public SetupDirections directions()
    {
        return setupDirections;
    }

    /** Station captions: which squares show a station's name, which of them are drawn, and placing them. */
    public SetupCaptions captions()
    {
        return setupCaptions;
    }

    /** What opening brought up to date in older files, and the sentences that say so. */
    public SetupMigration migration()
    {
        return setupMigration;
    }

    /** Imports: a legacy autonomy.json, an exported bundle, and telling the kinds of file apart. */
    public SessionImport imports()
    {
        return sessionImport;
    }

    /** Whether there are unsaved edits; the editor saves on close, so this decides whether closing asks. */
    public boolean isDirty()
    {
        return dirty;
    }
    /** Whether a program's setup writes wait for its save: a fold of the railway must save them first. */
    public boolean holdsAProgramsWrites()
    {
        return programWrote;
    }
    /**
     * A rebuild of the railway from this setup built the program's writes too, so no fold need save them first; not
     * while trains it lifted stay lifted, which a carry or a rebuild puts back on the railway and only its save leaves off.
     */
    public void programsWritesBuilt()
    {
        if (trains().placementsStillLifted().isEmpty()) programWrote = false;
    }

    /** A page was renamed since these LayoutDiagrams were handed over: `captureFromLayout` refuses until `open`. */
    boolean pagesStale = false;

    /** Squares moved, removed or built over since the railway was built: no fold until `open`. */
    private boolean squaresMoved = false;

    /** A page renamed: the setup's squares on it, and the railway's. */
    public void renamePage(String from, String to)
    {
        store.renamePage(from, to);

        markPagesStale();

        moveTheRailwaysSquares(square -> from.equals(square.getPage()) ? new TileKey(to, square.getX(), square.getY())
            : square);

        // Until the next `open` these pages still carry the old name (`pagesStale`).
    }

    /** Moves the railway's squares with the setup's: a load finds each train by its square. */
    private void moveTheRailwaysSquares(java.util.function.UnaryOperator<TileKey> to)
    {
        Layout running = runningLayout == null ? null : runningLayout.get();

        if (running == null) return;

        for (Point point : running.getPoints())
        {
            TileKey square = point.getSquare() == null ? null : AutonomyCompanionStore.parseTileKey(point.getSquare());

            TileKey now = square == null ? null : to.apply(square);

            if (now == null || now.equals(square)) continue;

            point.setSquare(now.toString());
        }
    }

    /** What an edit of the track changes outside its page's setup; each is put back with the setup (undo, Cancel). */
    private static final class Remembered
    {
        private final Map<String, TileKey> squares;
        private final Map<String, String> bases;
        private final Map<String, Side> facings;
        private final Map<Point, String> railway;
        private final Map<String, Map<String, String[]>> legs;

        Remembered(Map<String, TileKey> squares, Map<String, String> bases, Map<String, Side> facings,
            Map<Point, String> railway, Map<String, Map<String, String[]>> legs)
        {
            this.squares = squares;
            this.bases = bases;
            this.facings = facings;
            this.railway = railway;
            this.legs = legs;
        }
    }

    private static final String REMEMBERED = "session";

    /** A page snapshot's `turnsSoFar`. */
    private static final String TURNS = "turns";

    /** The carry and the railway's squares as the edit began, for a Cancel; taken at the first move only. */
    private Remembered asTheEditBegan;

    /** Whether a square moved since then, so the carry's memory no longer names the squares of the setup as it began. */
    private boolean squareMovedInTheEdit;

    private Remembered remembered()
    {
        Map<Point, String> railway = new IdentityHashMap<>();

        Layout running = runningLayout == null ? null : runningLayout.get();

        for (Point point : running == null
            ? Collections.<Point>emptyList() : running.getPoints())
        {
            if (point.getSquare() != null) railway.put(point, point.getSquare());
        }

        Map<String, Map<String, String[]>> legs = new LinkedHashMap<>();

        for (String name : store.getConfigurationNames())
        {
            JSONObject configuration = store.getConfiguration(name);

            if (configuration == null) continue;

            Map<String, String[]> names = new LinkedHashMap<>();

            for (Map.Entry<String, NamedLeg> leg : keyedLegsOf(configuration).entrySet())
            {
                names.put(leg.getKey(), new String[] {leg.getValue().get(0), leg.getValue().get(1)});
            }

            legs.put(name, names);
        }

        return new Remembered(new HashMap<>(squareOfNameSeen), new HashMap<>(baseOfNameSeen),
            new HashMap<>(facingOfNameSeen), railway, legs);
    }

    /**
     * Puts back what was remembered and, if asked, the stored legs: a road's by square and step, the timetable's by
     * entry and leg.  Never by position, which writes roads whose squares share a bucket into each other.
     */
    private void putBack(Remembered was, boolean legsToo)
    {
        squareOfNameSeen.clear();
        squareOfNameSeen.putAll(was.squares);

        baseOfNameSeen.clear();
        baseOfNameSeen.putAll(was.bases);

        facingOfNameSeen.clear();
        facingOfNameSeen.putAll(was.facings);

        for (Map.Entry<Point, String> said : was.railway.entrySet())
        {
            said.getKey().setSquare(said.getValue());
        }

        if (!legsToo) return;

        for (Map.Entry<String, Map<String, String[]>> each : was.legs.entrySet())
        {
            JSONObject configuration = store.getConfiguration(each.getKey());

            Map<String, NamedLeg> now = configuration == null ? Collections.<String, NamedLeg>emptyMap()
                : keyedLegsOf(configuration);

            boolean sameTimetable = timetableLegs(now.keySet()) == timetableLegs(each.getValue().keySet());

            for (Map.Entry<String, String[]> leg : each.getValue().entrySet())
            {
                NamedLeg there = now.get(leg.getKey());

                if (there == null || leg.getKey().startsWith("t") && !sameTimetable) continue;

                there.set(0, leg.getValue()[0]);
                there.set(1, leg.getValue()[1]);

                dirty = true;
            }
        }
    }

    /**
     * A page deleted: its squares forgotten in every configuration, and these pages marked stale so the next fold
     * cannot write the deleted page's trains back under its name.
     * @return how many entries were forgotten
     */
    public int deletePage(String page)
    {
        int forgotten = store.deletePage(page);

        markPagesStale();

        return forgotten;
    }

    /** Marks these page objects as no longer describing the setup (a page was renamed or deleted); `open` clears it. */
    public void markPagesStale()
    {
        this.pagesStale = true;
    }

    /** Reads the setup for these pages and derives everything from it; throws if it exists but cannot be read. */
    public void open(List<LayoutDiagram> diagrams) throws IOException
    {
        this.pagesStale = false;
        this.squaresMoved = false;

        this.pages = diagrams == null ? new ArrayList<LayoutDiagram>() : new ArrayList<>(diagrams);

        Map<String, String> pageIds = new LinkedHashMap<>();

        for (LayoutDiagram page : pages)
        {
            // Not offered to the store: a yes from `pageIsHere` would release the entries OB-067 holds, unwritten.
            if (page.isUnreadable()) continue;

            if (page.getPageId() != null) pageIds.put(page.getName(), page.getPageId());
        }

        store.pages().setPageIds(pageIds);
        store.load();

        rebuild();
        migration().describedConfigurations.clear();
        migration().offTheContact.clear();
        migration().describeTheOtherCurves();

        // Every square runs as its arrows show (OB-351), every run one way (OB-361); saved at once so each is said once
        migration().broughtToTheirArrows = migration().sentencesForWhatWasBrought();
        migration().arrowsSaveFailure = null;
        migration().arrowsSaveFailureToSay = false;

        if (!migration().broughtToTheirArrows.isEmpty())
        {
            try
            {
                store.save();

                for (Map.Entry<TileKey, String> said : migration().broughtToTheirArrows.entrySet())
                {
                    said.setValue(said.getValue() + "  " + I18n.t("autosetup.log.followsItsArrowsSaved"));
                }
            }
            catch (IOException e)
            {
                // Not saved: the next open brings them again and says so
                migration().arrowsSaveFailure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                migration().arrowsSaveFailureToSay = true;
            }
        }

        migration().foldedRouteTiles = migration().foldRouteTileLengths();

        if (!migration().foldedRouteTiles.isEmpty()) rebuild();

        // Failures are kept for the UI, not thrown: an unwritable page is no reason to refuse the setup.
        migration().migratedPages.clear();
        migration().migratedCaptions = 0;

        migration().migrationFailures = migration().migrateStationLabels();

        dirty = false;
    }
    /** Throws away every edit since the last save by re-reading the setup; nothing changes if it cannot be re-read. */
    public void discardEdits() throws IOException
    {
        store.load();

        rebuild();

        dirty = false;
    }

    /** Creates a configuration; the first one for a layout that has none. */
    public void initialize(String configurationName) throws IOException
    {
        // A name already in use throws; the caller says so.
        store.createConfiguration(
            configurationName == null || configurationName.trim().isEmpty()
                ? "Default" : configurationName.trim(),
            null);

        rebuild();
        save();
    }

    /** Re-derives everything from the diagram and the stored decisions; runs after every edit. */
    public final void rebuild()
    {
        // Not nulled: a feedback-thread reader (updateStationLabels) sees the old immutable index until the new one is
        // out
        graph = new TileGraph(pages, store.getExcludedPages());

        store.applyTo(graph);
        store.setSignalLookup(guards()::guardAt);

        // A square brought to its arrows is written back to the setup (OB-351), as is each square of a run (OB-361)
        Map<TileKey, Map<RouteId, Direction>> brought = graph.getNormalizedToArms();

        for (Map<TileKey, Map<RouteId, Direction>> run : graph.getNormalizedRuns().values()) brought.putAll(run);

        for (Map.Entry<TileKey, Map<RouteId, Direction>> square : brought.entrySet())
        {
            for (Map.Entry<RouteId, Direction> road : square.getValue().entrySet())
            {
                store.setTileDirection(square.getKey(), road.getKey(),
                    road.getValue() == graph.defaultDirection(square.getKey(), road.getKey()) ? null : road.getValue());
            }
        }

        // Said and marked unsaved whichever door brought them in (OB-351): an import waits for
        // `takeSquaresBroughtToTheirArrows` like `open`
        if (!brought.isEmpty())
        {
            migration().broughtToTheirArrows.putAll(migration().sentencesForWhatWasBrought());

            dirty = true;
        }

        graph.validatePortals();

        // Handed out only once reduced (OB-298): a build asking mid-reduce would walk half-filled lists.  Every rebuild
        // runs on the event thread.
        GraphReducer fresh = new GraphReducer(graph, store.asAuthored());

        fresh.reduce();

        reducer = fresh;

        deriveStationIndex();

        // Once a build, not once a square painted (OB-353)
        stationless = checks().squaresNoStationReaches(graph);

        leadersNow = directions().runLeaders();
    }

    /** Track no station can be reached along, as the latest build found it (OB-353). */
    volatile Set<TileKey> stationless = Collections.emptySet();

    /** Every square of a run to the square that speaks for it, as the latest build found them (OB-361). */
    volatile Map<TileKey, TileKey> leadersNow = Collections.emptyMap();

    /** Every Point name a build has emitted, to its square, so a leg naming one now gone can follow the square. */
    private final Map<String, TileKey> squareOfNameSeen = new HashMap<>();

    /** And the square's own name in that build, which the rest of the Point's name follows. */
    private final Map<String, String> baseOfNameSeen = new HashMap<>();

    /** And the way a train standing on it faced, where that build said. */
    private final Map<String, Side> facingOfNameSeen = new HashMap<>();

    private Map<String, TileKey> squareOfNameNow = Collections.emptyMap();

    private Map<TileKey, String> nameOfSquareNow = Collections.emptyMap();

    private Map<String, Side> facingOfNameNow = Collections.emptyMap();

    private Set<String> turningNow = Collections.emptySet();

    /** Its Points, to their squares' own names, which a carried leg follows (OB-343). */
    private Map<String, String> baseOfNameNow = Collections.emptyMap();

    /** Names of the edit's last build that Cancel put in the carry's memory (OB-343); forgotten when the edit ends. */
    private final Map<String, TileKey> keptSquares = new HashMap<>();

    private final Map<String, String> keptBases = new HashMap<>();

    /**
     * The name the latest build gives an old Point, found by its square and facing: the name itself if still that
     * square's, else the same copy under the square's name now, else the copy facing the same way, a turning copy last;
     * none if no copy faces that way.  By square, not name, as a renamed station can take another's name (OB-183).
     */
    public String pointNamedNow(String name, String square, String facing)
    {
        TileKey at = square == null ? null : AutonomyCompanionStore.parseTileKey(square);

        if (at == null) return pointNamedByName(name);

        if (name == null) return null;

        if (at.equals(squareOfNameNow.get(name))) return name;

        String own = nameOfSquareNow.get(at);

        // The square gone: none, and not the name, which may be another square's now
        if (own == null) return null;

        String base = baseOfNameSeen.get(name);

        if (base != null && name.startsWith(base))
        {
            String same = own + name.substring(base.length());

            if (at.equals(squareOfNameNow.get(same))) return same;
        }

        Side way = sideNamed(facing);

        if (way == null) way = facingOfNameSeen.get(name);

        String facingSo = null;
        String only = null;
        int copies = 0;

        for (Map.Entry<String, TileKey> copy : squareOfNameNow.entrySet())
        {
            if (!at.equals(copy.getValue())) continue;

            copies++;
            only = copy.getKey();

            if (way == null || way != facingOfNameNow.get(copy.getKey())) continue;

            if (facingSo == null || turningNow.contains(facingSo) && !turningNow.contains(copy.getKey()))
            {
                facingSo = copy.getKey();
            }
        }

        if (facingSo != null) return facingSo;

        // A square of one copy that records no facing: that copy
        if (copies == 1 && facingOfNameNow.get(only) == null) return only;

        // No copy faces its way: none, since the copy is the direction; the check reports the train as an error
        return null;
    }

    private static Side sideNamed(String name)
    {
        for (Side side : Side.values())
        {
            if (side.name().equals(name)) return side;
        }

        return null;
    }

    /** The same by name alone, for a railway that does not say which square each Point copies. */
    private String pointNamedByName(String name)
    {
        if (name == null || squareOfNameNow.containsKey(name)) return name;

        TileKey square = squareOfNameSeen.get(name);
        String base = baseOfNameSeen.get(name);
        String own = square == null ? null : nameOfSquareNow.get(square);

        if (own == null || base == null || !name.startsWith(base)) return name;

        String same = own + name.substring(base.length());

        if (square.equals(squareOfNameNow.get(same))) return same;

        Side facing = facingOfNameSeen.get(name);

        String facingSo = null;

        for (Map.Entry<String, TileKey> copy : squareOfNameNow.entrySet())
        {
            if (facing == null || !square.equals(copy.getValue()) || facing != facingOfNameNow.get(copy.getKey())) continue;

            if (facingSo == null || turningNow.contains(facingSo) && !turningNow.contains(copy.getKey()))
            {
                facingSo = copy.getKey();
            }
        }

        return facingSo != null ? facingSo : name;
    }

    /**
     * Carries stored names (timetable legs, trains' roads) to this build's Point names, so a rename or a changed copy
     * count drops no entry: the in-use configuration by its build, the others across a renamed square only.
     */
    private void carryTheNamesAcross(AutonomyBuilder naming)
    {
        if (store == null) return;

        Map<String, TileKey> tiles = naming.tilesByName();
        Map<TileKey, String> bases = naming.uniqueNames();

        try
        {
            String active = store.getActiveConfiguration();

            for (String name : store.getConfigurationNames())
            {
                JSONObject configuration = store.getConfiguration(name);

                if (configuration == null) continue;

                List<NamedLeg> legs = legsOf(configuration);

                if (name.equals(active) ? carry(legs, tiles, bases, naming.edgesByName().keySet(), squareOfNameSeen,
                    baseOfNameSeen) : rename(legs, tiles, bases, squareOfNameSeen, baseOfNameSeen))
                {
                    dirty = true;
                }

                // And the timetable legs the edit's folds took from the railway (OB-343), carried every build so they
                // name the latest Points when Cancel writes them back
                carryTheLegsTaken(name, naming, squareOfNameSeen, baseOfNameSeen);
            }
        }
        finally
        {
            squareOfNameSeen.putAll(tiles);
            baseOfNameSeen.putAll(naming.baseNames());

            Map<String, Side> facings = naming.facingByName();

            facingOfNameSeen.putAll(facings);

            squareOfNameNow = tiles;
            baseOfNameNow = naming.baseNames();
            nameOfSquareNow = bases;
            facingOfNameNow = facings;
            turningNow = naming.turningNames();
        }
    }

    /** The timetable legs the edit's folds took for one configuration, carried to this build's names, as read by `seen`. */
    private void carryTheLegsTaken(String configuration, AutonomyBuilder naming, Map<String, TileKey> seen,
        Map<String, String> basesSeen)
    {
        JSONObject taken = takenFromTheRailway == null ? null : takenFromTheRailway.get(configuration);

        if (taken == null || !taken.has("timetable")) return;

        List<NamedLeg> legs = legsOf(new JSONObject().put("globals", taken));

        if (configuration.equals(store.getActiveConfiguration()))
        {
            carry(legs, naming.tilesByName(), naming.uniqueNames(), naming.edgesByName().keySet(), seen, basesSeen);
        }
        else
        {
            rename(legs, naming.tilesByName(), naming.uniqueNames(), seen, basesSeen);
        }
    }

    /** A pair of stored Point names: a timetable leg's two ends, or one step of a train's road. */
    static final class NamedLeg
    {
        private final JSONObject leg;
        private final JSONArray step;

        NamedLeg(JSONObject leg, JSONArray step)
        {
            this.leg = leg;
            this.step = step;
        }

        /** @param end 0 for its start, 1 for its end */
        String get(int end)
        {
            return leg != null ? leg.optString(end == 0 ? "start" : "end") : step.optString(end);
        }

        void set(int end, String name)
        {
            if (leg != null) leg.put(end == 0 ? "start" : "end", name);
            else step.put(end, name);
        }
    }

    /** Every stored name pair; a load drops the entry whole where one names a Point it does not build. */
    static List<NamedLeg> legsOf(JSONObject configuration)
    {
        return new ArrayList<>(keyedLegsOf(configuration).values());
    }

    /** The same, keyed "t" + entry and leg of the timetable, or "r" + square and step of a road. */
    private static Map<String, NamedLeg> keyedLegsOf(JSONObject configuration)
    {
        Map<String, NamedLeg> legs = new LinkedHashMap<>();

        JSONObject globals = configuration.optJSONObject("globals");

        JSONArray table = globals == null ? null : globals.optJSONArray("timetable");

        for (int i = 0; table != null && i < table.length(); i++)
        {
            JSONObject entry = table.optJSONObject(i);

            JSONArray path = entry == null ? null : entry.optJSONArray("path");

            for (int j = 0; path != null && j < path.length(); j++)
            {
                JSONObject leg = path.optJSONObject(j);

                if (leg != null && leg.has("start") && leg.has("end")) legs.put("t" + i + "." + j, new NamedLeg(leg, null));
            }
        }

        JSONObject points = configuration.optJSONObject("points");

        for (String id : points == null ? Collections.<String>emptySet() : points.keySet())
        {
            JSONObject point = points.optJSONObject(id);

            JSONArray road = point == null ? null : point.optJSONArray("arrivedAlong");

            for (int j = 0; road != null && j < road.length(); j++)
            {
                JSONArray step = road.optJSONArray(j);

                if (step != null && step.length() == 2 && step.opt(0) instanceof String && step.opt(1) instanceof String)
                {
                    legs.put("r" + id + "." + j, new NamedLeg(null, step));
                }
            }
        }

        return legs;
    }

    private static int timetableLegs(Set<String> keys)
    {
        int legs = 0;

        for (String key : keys)
        {
            if (key.startsWith("t")) legs++;
        }

        return legs;
    }

    /** The square an older name stands for, with its name: the longest own name it is, whole or with a heading. */
    private static Map.Entry<TileKey, String> squareCalled(String name, Map<TileKey, String> bases)
    {
        Map.Entry<TileKey, String> best = null;

        for (Map.Entry<TileKey, String> own : bases.entrySet())
        {
            String called = own.getValue();

            if ((name.equals(called) || name.startsWith(called + " ("))
                && (best == null || called.length() > best.getValue().length()))
            {
                best = own;
            }
        }

        return best;
    }

    /**
     * Carries another configuration's names across a renamed square, in place, keeping the heading.  A name no build
     * gave is remembered by the square whose name it begins with, for a later rename.  Returns whether any changed.
     */
    private boolean rename(List<NamedLeg> legs, Map<String, TileKey> tiles, Map<TileKey, String> bases,
        Map<String, TileKey> seen, Map<String, String> basesSeen)
    {
        boolean changed = false;

        for (NamedLeg leg : legs)
        {
            for (int end = 0; end < 2; end++)
            {
                String name = leg.get(end);

                TileKey square = seen.get(name);
                String base = basesSeen.get(name);

                // Still built on the square it named, or on one no build of this session placed
                if (tiles.containsKey(name) && (square == null || square.equals(tiles.get(name)))) continue;

                if (square == null)
                {
                    Map.Entry<TileKey, String> called = squareCalled(name, bases);

                    if (called != null)
                    {
                        seen.put(name, called.getKey());
                        basesSeen.put(name, called.getValue());
                    }

                    continue;
                }

                String own = bases.get(square);

                if (own == null || base == null || own.equals(base) || !name.startsWith(base)) continue;

                leg.set(end, own + name.substring(base.length()));

                changed = true;
            }
        }

        return changed;
    }

    /** Carries the in-use configuration's names to this build's names, in place; returns whether any changed. */
    private boolean carry(List<NamedLeg> legs, Map<String, TileKey> tiles, Map<TileKey, String> bases,
        Set<String> edges, Map<String, TileKey> seen, Map<String, String> basesSeen)
    {
        // Every name this build lacks, or gives another square, traced to its square
        Map<String, TileKey> stale = new LinkedHashMap<>();
        Map<String, String> carried = new LinkedHashMap<>();

        for (NamedLeg leg : legs)
        {
            for (String name : new String[] {leg.get(0), leg.get(1)})
            {
                if (stale.containsKey(name)) continue;

                TileKey square = seen.get(name);
                String base = basesSeen.get(name);

                // Still built on the square it named, by the previous build's memory (written after this carry)
                if (tiles.containsKey(name) && (square == null || square.equals(tiles.get(name)))) continue;

                // Older than this session: the longest own name it is, whole or with a heading
                if (square == null)
                {
                    Map.Entry<TileKey, String> called = squareCalled(name, bases);

                    if (called != null)
                    {
                        square = called.getKey();
                        base = called.getValue();
                    }
                }

                if (square == null || base == null || !bases.containsKey(square) || !name.startsWith(base)) continue;

                stale.put(name, square);

                // The same copy under the square's name now
                String same = bases.get(square) + name.substring(base.length());

                if (square.equals(tiles.get(same))) carried.put(name, same);
            }
        }

        // That copy gone (a square split, or one copy fewer): the one copy every leg through it runs along
        for (Map.Entry<String, TileKey> each : stale.entrySet())
        {
            if (carried.containsKey(each.getKey())) continue;

            String fits = null;
            int fitting = 0;

            for (Map.Entry<String, TileKey> copy : tiles.entrySet())
            {
                if (!copy.getValue().equals(each.getValue())) continue;

                boolean every = true;

                for (NamedLeg leg : legs)
                {
                    String start = leg.get(0);
                    String end = leg.get(1);

                    if (!start.equals(each.getKey()) && !end.equals(each.getKey())) continue;

                    String from = start.equals(each.getKey()) ? copy.getKey() : carried.getOrDefault(start, start);
                    String to = end.equals(each.getKey()) ? copy.getKey() : carried.getOrDefault(end, end);

                    if (!edges.contains(from + " -> " + to)) every = false;
                }

                if (every)
                {
                    fits = copy.getKey();
                    fitting++;
                }
            }

            if (fitting == 1) carried.put(each.getKey(), fits);
        }

        boolean changed = false;

        for (NamedLeg leg : legs)
        {
            for (int end = 0; end < 2; end++)
            {
                String now = carried.get(leg.get(end));

                if (now != null)
                {
                    leg.set(end, now);

                    changed = true;
                }
            }
        }

        return changed;
    }

    public TileGraph getGraph()
    {
        return graph;
    }

    /**
     * The per-point settings of an old graph that the build still reads, carried verbatim.  A station's `active: false`
     * is written as `autoDestination: false`, switch left on.
     */
    static final List<String> CARRIED_SETTINGS =
        Arrays.asList("priority", "speedMultiplier", "excludedLocs", "active", "maxTrainLength");

    /** `choicesWhereTrainsStand` as the edit began: the build the crash note goes back to. */
    Map<TileKey, List<Side>> choicesAsTheEditBegan = Collections.emptyMap();

    /** The locomotives by name, for the turn counts; null in headless use. */
    Function<String, Locomotive> locomotives;

    /** @param source a function from locomotive name to locomotive, or null */
    public void setLocomotiveSource(Function<String, Locomotive> source)
    {
        this.locomotives = source;
    }

    /** The locomotive on a stored point, or null: the one spelling of what a blank name means. */
    static String namedLocomotiveOn(JSONObject point)
    {
        JSONObject standing = point == null ? null : point.optJSONObject("loc");

        if (standing == null) return null;

        String name = standing.optString("name", "");

        return name.trim().isEmpty() ? null : name;
    }

    /** The configuration in use, or null when there is none. */
    JSONObject activeConfiguration()
    {
        String active = store.getActiveConfiguration();

        return active == null ? null : store.getConfiguration(active);
    }

    /** The active configuration's section under this key ("points", "globals"), or null when there is none. */
    JSONObject activeSection(String key)
    {
        JSONObject configuration = activeConfiguration();

        return configuration == null || !configuration.has(key) ? null : configuration.getJSONObject(key);
    }

    private JSONObject pointOf(TileKey tile)
    {
        JSONObject points = activeSection("points");

        return points == null ? null : points.optJSONObject(tile.toString());
    }
    /**
     * Which locomotive the active configuration records on each square (what the next build reads).  Excluded pages
     * are left out: the duplicate finding this feeds is an ERROR and must not send the user to one.
     */
    Map<TileKey, String> placedLocomotives()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        // Excluded pages are filtered here, not in the shared walk: it belongs to this question
        for (TileKey tile : trains().tilesWithALocomotive())
        {
            if (store.getExcludedPages().contains(tile.getPage())) continue;

            JSONObject point = pointOf(tile);

            if (point == null) continue;

            out.put(tile, namedLocomotiveOn(point));
        }

        return out;
    }

    public GraphReducer getReducer()
    {
        return reducer;
    }

    /** What a caption looked like in the layout file; only the one-time `migrateStationLabels` reads it. */
    public static final String STATION_LABEL_PREFIX = "Point:";
    /** Everything the setup holds, for a caller that may have to put it all back (`restoreSetup`). */
    public JSONObject snapshotSetup()
    {
        return store.snapshotSetup();
    }

    /** Notes the setup now so a dead editing session can be undone (OB-108); true if the note reached the disk. */
    public boolean beginEditSession()
    {
        // Not the names a last edit's Cancel kept (`restoreSetup`)
        forgetTheNamesKept();

        asTheEditBegan = remembered();

        choicesAsTheEditBegan = trains().choicesWhereTrainsStand();

        squareMovedInTheEdit = false;

        // And what the railway changes alone from here, which Cancel keeps (OB-343)
        takenFromTheRailway = new LinkedHashMap<>();

        pausesTakenFromTheRailway = new LinkedHashMap<>();

        return store.editNote().rememberBeforeEdit(store.snapshotSetup());
    }

    /** The editing session ended properly, so there is nothing to undo. */
    public boolean endEditSession()
    {
        takenFromTheRailway = null;

        pausesTakenFromTheRailway = null;

        forgetTheNamesKept();

        return store.editNote().forgetBeforeEdit();
    }

    /**
     * What the settings folds took from the railway during an edit, by configuration (JSON null: the railway stopped
     * writing one); null while none is open.  The railway's facts, so Cancel keeps them (OB-343).
     */
    private Map<String, JSONObject> takenFromTheRailway;

    /**
     * The same for paused trains, by train: each one the railway's list gained or lost against the record as built
     * (OB-343).  By name, followed through renames (`followALocomotiveName`).
     */
    private Map<String, Map<String, Boolean>> pausesTakenFromTheRailway;

    /**
     * Follows a locomotive's rename or deletion (`to` null) into the trains the folds noted (OB-343), or it would come
     * out paused after Cancel.
     */
    public void followALocomotiveName(String from, String to)
    {
        if (pausesTakenFromTheRailway == null || from == null) return;

        for (Map<String, Boolean> pauses : pausesTakenFromTheRailway.values())
        {
            Boolean paused = pauses.remove(from);

            if (paused != null && to != null) pauses.put(to, paused);
        }
    }

    /**
     * Notes the pause of each of these trains that `asBuilt` does not hold: a card's, no fold has noted it, and the door
     * about to write the train would lose it from what Cancel keeps (OB-346).  Nothing while no edit is open.
     */
    public void noteTheCardsPausesADoorOvertakes(Collection<Locomotive> trains, String configurationName,
        JSONObject asBuilt)
    {
        if (pausesTakenFromTheRailway == null || configurationName == null || asBuilt == null) return;

        Set<String> held = namesIn(asBuilt.opt(Layout.PAUSED_LOCOMOTIVES));

        for (Locomotive train : trains)
        {
            if (train == null || train.getName() == null || train.isAutonomyPaused() == held.contains(train.getName())) continue;

            pausesTakenFromTheRailway.computeIfAbsent(configurationName, name -> new TreeMap<>())
                .put(train.getName(), train.isAutonomyPaused());
        }
    }

    /** A train's pause or going pressed alone (its card) over one already noted: Cancel keeps the last press (OB-346). */
    public void notePressAlone(Locomotive train)
    {
        if (pausesTakenFromTheRailway == null || train == null || train.getName() == null) return;

        for (Map<String, Boolean> pauses : pausesTakenFromTheRailway.values())
        {
            pauses.replace(train.getName(), train.isAutonomyPaused());
        }
    }

    /**
     * Whether the setup now says other than a pause Cancel would keep from the railway: a gesture overtook it, and
     * Cancel has that to discard even where the setup reads as the editor opened it (OB-346).
     */
    public boolean aGestureOvertookTheRailwaysPause()
    {
        if (pausesTakenFromTheRailway == null) return false;

        for (Map.Entry<String, Map<String, Boolean>> pauses : pausesTakenFromTheRailway.entrySet())
        {
            JSONObject configuration = store.getConfiguration(pauses.getKey());

            if (configuration == null) continue;

            JSONObject globals = configuration.optJSONObject("globals");

            Set<String> listed = namesIn(globals == null ? null : globals.opt(Layout.PAUSED_LOCOMOTIVES));

            for (Map.Entry<String, Boolean> pause : pauses.getValue().entrySet())
            {
                if (pause.getValue() != listed.contains(pause.getKey())) return true;
            }
        }

        return false;
    }

    private void forgetTheNamesKept()
    {
        for (Map.Entry<String, TileKey> kept : keptSquares.entrySet())
        {
            squareOfNameSeen.remove(kept.getKey(), kept.getValue());
        }

        for (Map.Entry<String, String> kept : keptBases.entrySet())
        {
            baseOfNameSeen.remove(kept.getKey(), kept.getValue());
        }

        keptSquares.clear();
        keptBases.clear();
    }

    private void putBackWhatTheRailwayChangedAlone()
    {
        if (takenFromTheRailway == null) return;

        for (Map.Entry<String, Map<String, Boolean>> pauses : pausesTakenFromTheRailway.entrySet())
        {
            JSONObject configuration = store.getConfiguration(pauses.getKey());

            if (configuration == null) continue;

            JSONObject globals = storedGlobals(configuration);

            Set<String> gained = new TreeSet<>();
            Set<String> lost = new TreeSet<>();

            for (Map.Entry<String, Boolean> pause : pauses.getValue().entrySet())
            {
                if (pause.getValue()) gained.add(pause.getKey());
                else lost.add(pause.getKey());
            }

            applyPauses(globals, gained, lost);
        }

        for (Map.Entry<String, JSONObject> taken : takenFromTheRailway.entrySet())
        {
            JSONObject configuration = store.getConfiguration(taken.getKey());

            if (configuration == null) continue;

            JSONObject globals = storedGlobals(configuration);

            for (String key : taken.getValue().keySet())
            {
                Object value = taken.getValue().get(key);

                if (JSONObject.NULL.equals(value)) globals.remove(key);
                else globals.put(key, copyOfSetting(value));
            }
        }
    }

    /** A pre-edit note of the right shape that still would not read (`unusableEditNote`). */
    private boolean editNoteWouldNotRead;

    /** Whether a pre-edit note on disk could not be used; asked after `revertUnfinishedEdit` returns false. */
    public boolean unusableEditNote()
    {
        return store.editNote().hasUnfinishedEditNote() && (editNoteWouldNotRead || store.editNote().unfinishedEdit() == null);
    }

    /**
     * Puts the setup back to before an editing session that never ended (the process died with the editor open).
     * Called whenever a session is built, never while an editor is open (`TrainControlUI.getAutonomySession`).
     */
    public boolean revertUnfinishedEdit()
    {
        JSONObject was = store.editNote().unfinishedEdit();

        if (was == null) return false;

        // A note that will not read inside (a wrong-typed value) is refused and kept, like one of the wrong shape:
        // letting it throw would leave autonomy unopenable at every start.
        try
        {
            restoreSetup(was);
        }
        catch (RuntimeException noteWillNotRead)
        {
            editNoteWouldNotRead = true;

            return false;
        }

        store.editNote().forgetBeforeEdit();

        return true;
    }

    /** Puts back a whole `snapshotSetup` and writes it out; returns whether it reached the file. */
    public boolean restoreSetup(JSONObject was)
    {
        if (was == null) return true;

        store.restoreSetup(was);

        // What the railway changed alone during the edit stays changed (OB-343)
        putBackWhatTheRailwayChangedAlone();

        // Its legs name the last build's squares, so they are read by the memory as the edit left it, not as it began
        // (OB-345).  Not after a move: that memory's squares are not the restored setup's.
        boolean legsBySquare = asTheEditBegan != null && !squareMovedInTheEdit && aTimetableWasTaken();

        Map<String, TileKey> squaresLeft = legsBySquare ? new HashMap<>(squareOfNameSeen) : null;
        Map<String, String> basesLeft = legsBySquare ? new HashMap<>(baseOfNameSeen) : null;

        // And the carry's memory and the railway's squares as before the first move.  But the names the edit's LAST
        // build gave are kept until the session ends (`keptSquares`, OB-343): the railway's timetable names them, and
        // forgetting them would make the next load drop those legs.
        if (asTheEditBegan != null)
        {
            Map<String, TileKey> lastSquares = squareOfNameNow;
            Map<String, String> lastBases = baseOfNameNow;

            putBack(asTheEditBegan, false);

            forgetTheNamesKept();

            for (Map.Entry<String, TileKey> named : lastSquares.entrySet())
            {
                if (squareOfNameSeen.containsKey(named.getKey())) continue;

                squareOfNameSeen.put(named.getKey(), named.getValue());
                keptSquares.put(named.getKey(), named.getValue());
            }

            for (Map.Entry<String, String> named : lastBases.entrySet())
            {
                if (baseOfNameSeen.containsKey(named.getKey())) continue;

                baseOfNameSeen.put(named.getKey(), named.getValue());
                keptBases.put(named.getKey(), named.getValue());
            }
        }

        asTheEditBegan = null;

        squareMovedInTheEdit = false;

        if (legsBySquare)
        {
            rebuildAndCarryTheLegsTaken(squaresLeft, basesLeft);
        }
        else
        {
            rebuild();
        }

        return saveQuietly();
    }

    /** Whether a fold of this edit took a timetable from the railway. */
    private boolean aTimetableWasTaken()
    {
        if (takenFromTheRailway == null) return false;

        for (JSONObject taken : takenFromTheRailway.values())
        {
            if (taken.has("timetable")) return true;
        }

        return false;
    }

    /** The rebuild of a Cancel, with the legs taken kept from its carry, then carried by the memory given and put back. */
    private void rebuildAndCarryTheLegsTaken(Map<String, TileKey> seen, Map<String, String> basesSeen)
    {
        Map<String, JSONObject> taken = takenFromTheRailway;

        takenFromTheRailway = null;

        try
        {
            rebuild();
        }
        finally
        {
            takenFromTheRailway = taken;
        }

        AutonomyBuilder naming = builder(null);

        for (String configuration : taken.keySet()) carryTheLegsTaken(configuration, naming, seen, basesSeen);

        putBackWhatTheRailwayChangedAlone();
    }

    /** Everything the setup holds about one page, for the diagram editor's undo (restorePage). */
    public Map<String, Object> snapshotPage(String page)
    {
        Map<String, Object> snapshot = store.snapshotPage(page);

        // And what an edit of the page changes outside it (`Remembered`)
        snapshot.put(REMEMBERED, remembered());

        snapshot.put(TURNS, trains().turnsSoFar());

        return snapshot;
    }

    /**
     * Puts a page back as `snapshotPage` found it, but each train turned since keeps its turns, as Cancel does: turned
     * after the rebuild, by the build the page goes back to, and stood so on the railway.
     */
    public void restorePage(String page, Map<String, Object> snapshot)
    {
        if (snapshot == null) return;

        Set<String> turned = trains().turnedSince(snapshot.get(TURNS));

        // Once, however often it is put back
        snapshot.put(TURNS, trains().turnsSoFar());

        store.restorePage(page, snapshot);

        Object remembered = snapshot.get(REMEMBERED);

        if (remembered instanceof Remembered) putBack((Remembered) remembered, true);

        touched();

        Layout running = runningLayout == null ? null : runningLayout.get();

        for (Map.Entry<TileKey, String> placed : placedLocomotives().entrySet())
        {
            TileKey square = placed.getKey();
            Side other = page.equals(square.getPage()) ? trains().theOtherFacing(square, trains().getFacing(square)) : null;

            if (other == null || !turned.remove(placed.getValue())) continue;

            trains().setFacing(square, other);

            trains().moveOntoFacingCopy(running, placed.getValue(), square, other);
        }
    }

    /**
     * Writes the setup out without reconciling it, for the diagram editor: its edits must reach disk as they happen,
     * and a reconcile would delete everything on the half of the diagram not yet caught up.
     */
    public boolean saveQuietly()
    {
        try
        {
            saveWithoutReconciling();

            return true;
        }
        catch (IOException e)
        {
            return false;
        }
    }

    /**
     * Moves everything written about these squares with them, or the next reconcile drops it; the whole group at once
     * (`AutonomyCompanionStore.moveTiles` says why).  True when anything moved.
     */
    public boolean moveTiles(Map<TileKey, TileKey> moves)
    {
        return moveTiles(moves, null);
    }

    /** One diagram edit: what moved (vacated square to destination), and what was built over; either may be null. */
    public boolean moveTiles(Map<TileKey, TileKey> moves, Collection<TileKey> builtOver)
    {
        boolean any = builtOver != null && !builtOver.isEmpty();

        if (moves != null)
        {
            for (Map.Entry<TileKey, TileKey> move : moves.entrySet())
            {
                if (move.getKey() != null && move.getValue() != null
                    && !move.getKey().equals(move.getValue()))
                {
                    any = true;
                }
            }
        }

        if (!any) return false;

        // Whether the store changed: callers read "something was forgotten, so write the setup"
        boolean changed = store.moveTiles(moves, builtOver);

        // No fold of a railway built before the move (`squaresMoved`)
        boolean moved = false;

        for (Map.Entry<TileKey, TileKey> move : moves == null ? Collections.<TileKey, TileKey>emptyMap().entrySet()
            : moves.entrySet())
        {
            if (move.getKey() != null && move.getValue() != null && !move.getKey().equals(move.getValue()))
            {
                moved = true;
            }
        }

        if (moved) squaresMoved = true;

        if (builtOver != null && !builtOver.isEmpty()) squaresMoved = true;

        // The railway's squares and the carry's memory move with the setup's (`Remembered`)
        if (moved)
        {
            if (asTheEditBegan == null) asTheEditBegan = remembered();

            squareMovedInTheEdit = true;

            moveTheRailwaysSquares(square -> moves.get(square) != null ? moves.get(square) : square);

        // A name made from a moved square ("page x,y") is the store's to rename, not the memory's to carry
            squareOfNameSeen.entrySet().removeIf(seen -> moves.get(seen.getValue()) != null
                && GraphReducer.generatedName(seen.getValue()).equals(baseOfNameSeen.get(seen.getKey())));

            for (Map.Entry<String, TileKey> seen : squareOfNameSeen.entrySet())
            {
                TileKey to = moves.get(seen.getValue());

                if (to != null) seen.setValue(to);
            }
        }

        // Unconditional: building over a blank square changes the graph though the store held nothing; writing is the
        // caller's call.  A square built over takes its run's direction silently (OB-361).
        joiningTheirRuns = builtOver == null ? Collections.<TileKey>emptySet() : new LinkedHashSet<>(builtOver);

        try
        {
            touched();
        }
        finally
        {
            joiningTheirRuns = Collections.emptySet();
        }

        // And what the rebuild gave them, or the next open would log the run as a correction
        return changed || !graph.getNormalizedRuns().isEmpty() || !graph.getNormalizedToArms().isEmpty();
    }

    /** Squares just built over, which take their runs' direction silently (OB-361). */
    Set<TileKey> joiningTheirRuns = Collections.emptySet();

    /** Forgets what was written about squares built over: it described the old tile; reconcile clears only EMPTY. */
    public boolean forgetTiles(Collection<TileKey> tiles)
    {
        return moveTiles(null, tiles);
    }

    /** One tile, for the single-tile drag. */
    public boolean moveTile(TileKey from, TileKey to)
    {
        Map<TileKey, TileKey> one = new LinkedHashMap<>();

        one.put(from, to);

        return moveTiles(one);
    }

    LayoutDiagram pageOf(TileKey tile)
    {
        for (LayoutDiagram page : pages)
        {
            if (page.getName().equals(tile.getPage())) return page;
        }

        return null;
    }

    public List<LayoutDiagram> getPages()
    {
        return Collections.unmodifiableList(pages);
    }

    /**
     * The per-point keys a configuration owns.  Terminus and reversing are absent: both are derived at build, and
     * capturing one would make a may-turn square reverse every train.
     */
    private static final List<String> POINT_OPERATIONAL_KEYS = Arrays.asList(
        "loc", "active", "maxTrainLength", "speedMultiplier",
        "priority", "home", "excludedLocs",
        // with its mode (FR-121), or a capture writes the list back read the other way
        "excludedLocsMode",
        // Where a standing train's tail lies, which a run writes only on the running layout
        "arrivedFrom", "arrivedAlong");

    /** The keys that say where a train stands: the train and its tail's side and road. */
    private static final List<String> PLACEMENT_KEYS = Arrays.asList("loc", "arrivedFrom", "arrivedAlong");

    /** The generated configuration, in the format the autonomy model already reads. */
    public String buildConfiguration()
    {
        return builder(globals()).build();
    }

    /** A builder configured from this setup, the one place that says what the railway is; null globals: naming only. */
    public AutonomyBuilder builder(AutonomyBuilder.Globals globals)
    {
        return builder(reducer, globals);
    }

    /** The same over a reduction tried and not installed. */
    AutonomyBuilder builder(GraphReducer reduction, AutonomyBuilder.Globals globals)
    {
        return new AutonomyBuilder(reduction, globals)
            .withPointExtras(pointExtras())
            .withReversibleTiles(stations().reversibleTiles())
            .withMandatoryTurns(stations().mandatoryTurnTiles())
            .withParkingTiles(stations().parkingTiles())
            .withBarredArrivals(stations().barredArrivals())
            .withProtectingSignals(guards().protectingSignalNames())
            .withEntrySignals(guards().entrySignalNames())
            .withBlockingPoints(store.getBlockingPoints())
            .withNamesOutOfPlay(namesOutOfPlay())
            .withPiecesToMeasure(lengths().piecesToMeasure());
    }

    // Emitted Point name to caption, asked on every feedback event; dropped on rebuild.  Volatile: the feedback thread
    // reads it while the event thread replaces it.
    volatile StationIndex stationIndex;

    /** Stations: their flags, presets, train lists and point properties, and the names the build gives them. */
    public SetupStations stations()
    {
        return setupStations;
    }

    /** The trains: where each stands, which way it faces and is turned, and its home. */
    public SetupTrains trains()
    {
        return setupTrains;
    }

    /** The translation between squares and their Points, derived once per setup change so answers cannot disagree. */
    public StationIndex getStationIndex()
    {
        StationIndex current = stationIndex;

        // Only before the first rebuild, when nothing runs; otherwise derived eagerly (`deriveStationIndex`).
        if (current == null) current = deriveStationIndex();

        return current;
    }

    /**
     * Derives the index now, on the event thread: the volatile field publishes the reference, not the derivation over
     * HashMap-backed JSON, so readers must see only a finished index.  Returns it, also stored.
     */
    StationIndex deriveStationIndex()
    {
        AutonomyBuilder naming = reducer == null ? null : builder(null);

        StationIndex derived = naming == null ? StationIndex.EMPTY : new StationIndex(naming);

        stationIndex = derived;

        // And the stored names carried to this build's: here, as not every renaming edit rebuilds (a may-turn mark adds
        // named turning copies).
        if (naming != null) carryTheNamesAcross(naming);

        return derived;
    }

    /** The build's squares that pass a test, in the build's order; empty before a build. */
    Set<TileKey> pointsWhere(Predicate<TileKey> wanted)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        if (reducer == null) return out;

        for (TileKey tile : reducer.getPoints().keySet())
        {
            if (wanted.test(tile)) out.add(tile);
        }

        return out;
    }

    /** Which trains a square's list applies to (FR-111); the three share one list. */
    public enum WhichTrains
    {
        /** Every train; the list is remembered and keeps nobody out. */
        ALL,
        /** Every train but those listed. */
        BLACKLIST,
        /** Only those listed; an empty list keeps every train out (`Point.excludes`). */
        WHITELIST
    }

    /** The keys a list is written under, the square's one list and each cell per side alike. */
    static final List<String> LIST_KEYS =
        Arrays.asList("excludedLocs", Point.EXCLUDED_LOCS_MODE, AutonomyBuilder.REMEMBERED_LOCS);

    /** The same, laid out like the track it came from, for looking at in the graph window. */
    public String buildConfigurationForInspection()
    {
        List<String> pageOrder = new ArrayList<>();

        for (LayoutDiagram page : pages)
        {
            if (!store.getExcludedPages().contains(page.getName())) pageOrder.add(page.getName());
        }

        return builder(globals()).withCoordinatesFromTiles(pageOrder).build();
    }

    /** The per-point operational data of the active configuration, for the builder to merge in. */
    private Map<String, JSONObject> pointExtras()
    {
        Map<String, JSONObject> out = new LinkedHashMap<>();

        JSONObject points = activeSection("points");

        if (points == null) return out;

        for (String key : points.keySet()) out.put(key, points.getJSONObject(key));

        return out;
    }

    /**
     * Lifts what the running layout knows into the active configuration (placements, homes, termini, pace), so what was
     * set while running loads next time.  Takes `toJSON`'s output, the trusted serialization.  Keyed by square, so a
     * renamed Point keeps its placements; names matching no square are dropped.
     */
    public void captureFromLayout(String layoutJson)
    {
        captureFromLayout(layoutJson, store.getActiveConfiguration());
    }

    /** The same, into a named configuration: after a refused load the store's active one never ran. */
    public void captureFromLayout(String layoutJson, String configurationName)
    {
        capture(layoutJson, configurationName, false, null);
    }

    /** The same, bringing `asBuilt` (the railway's settings as built, or null) up to what the fold wrote (OB-343). */
    public void captureFromLayout(String layoutJson, String configurationName, JSONObject asBuilt)
    {
        capture(layoutJson, configurationName, false, asBuilt);
    }

    /** `captureFromLayout`; with `placementsOnly`, just each square's train, tail and facing. */
    private void capture(String layoutJson, String configurationName, boolean placementsOnly, JSONObject asBuilt)
    {
        if (layoutJson == null || reducer == null || configurationName == null) return;

        // Not after a rename or move (MT-135): this session's naming is stale and would place every train twice.
        // Nothing is lost: the store was written and the session is about to be rebuilt.
        if (pagesStale || squaresMoved) return;

        JSONObject configuration = store.getConfiguration(configurationName);

        if (configuration == null) return;

        JSONObject root = new JSONObject(layoutJson);

        Map<String, TileKey> tilesByName = new LinkedHashMap<>();

        AutonomyBuilder naming = builder(null);

        tilesByName.putAll(naming.tilesByName());

        Map<String, TilePorts.Side> facings = naming.facingByName();

        Set<TileKey> diagram = squaresOfTheDiagram();
        Set<String> lifted = placementsOnly ? trains().placementsStillLifted() : Collections.<String>emptySet();

        JSONObject points = new JSONObject();

        if (root.has("points"))
        {
            for (Object o : root.getJSONArray("points"))
            {
                JSONObject point = (JSONObject) o;

                // By the square the running Point copies, not today's naming of its name, which may have moved.
                TileKey tile = squareOf(point, diagram);

                if (tile == null) tile = tilesByName.get(point.optString("name"));

                if (tile == null) continue;

                JSONObject extras = new JSONObject();

                for (String key : placementsOnly ? PLACEMENT_KEYS : POINT_OPERATIONAL_KEYS)
                {
                    if (!point.has(key) || point.isNull(key)) continue;

                    // Only WHICH locomotive: `Point.toJSON`'s length, speed and functions would revert LocDB edits.
                    if ("loc".equals(key) && point.get(key) instanceof JSONObject)
                    {
                        JSONObject loc = point.getJSONObject(key);

                        if (!loc.has("name")) continue;

                        extras.put(key, new JSONObject().put("name", loc.getString("name")));

                        continue;
                    }

                    // A tail belongs to the copy the train stands on; the other copies keep a departed train's.
                    if (("arrivedFrom".equals(key) || "arrivedAlong".equals(key)) && !point.has("loc")) continue;

                    extras.put(key, point.get(key));
                }

                // A train a program took off and has not saved yet stays off
                if (lifted.contains(nameOfPlacedLocomotive(extras.opt("loc"))))
                    for (String key : PLACEMENT_KEYS) extras.remove(key);
                // The facing: the copy's own where the railway says, else the naming's.
                TilePorts.Side facing = sideNamed(point.optString(AutonomyBuilder.COPY_FACING, null));

                if (facing == null && tile.equals(tilesByName.get(point.optString("name"))))
                {
                    facing = facings.get(point.optString("name"));
                }

                if (facing != null && extras.has("loc")) extras.put(AutonomyBuilder.FACING, facing.name());

                // And a home's facing where the railway holds the home to a copy (OB-282)
                if (facing != null && extras.has("home") && point.optBoolean(AutonomyBuilder.HOME_FACING_FIXED, false))
                {
                    extras.put(AutonomyBuilder.HOME_FACING, facing.name());
                }

                // Recorded even empty, so the merge removes a train that drove away.  Merged, not replaced: a split
                // square is visited once per copy and only one carries the locomotive.
                String id = tile.toString();

                JSONObject into = points.has(id) ? points.getJSONObject(id) : new JSONObject();

                for (String key : extras.keySet()) into.put(key, extras.get(key));

                points.put(id, into);
            }
        }

        // Merged per point: the running layout predates the editor's edits, which must survive.
        JSONObject existing = configuration.has("points") ? configuration.getJSONObject("points") : new JSONObject();

        // A train the railway cannot stand (its facing has no copy) stays where the setup has it, unless the railway
        // has it elsewhere.
        Set<TileKey> unheld = configurationName.equals(store.getActiveConfiguration())
            ? guards().facingsThatCannotBeHeld().keySet() : Collections.<TileKey>emptySet();

        Set<String> capturedTrains = new HashSet<>();

        for (String id : points.keySet())
        {
            String there = nameOfPlacedLocomotive(points.getJSONObject(id).opt("loc"));

            if (there != null) capturedTrains.add(there);
        }

        for (String id : points.keySet())
        {
            JSONObject captured = points.getJSONObject(id);
            JSONObject before = existing.has(id) ? existing.getJSONObject(id) : new JSONObject();

            String recorded = nameOfPlacedLocomotive(before.opt("loc"));

            if (!captured.has("loc") && recorded != null && !capturedTrains.contains(recorded)
                && unheld.contains(AutonomyCompanionStore.parseTileKey(id)))
            {
                continue;
            }

            // And an old occupant's tail leaves with it: read before `loc` is replaced.
            String occupantWas = nameOfPlacedLocomotive(before.opt("loc"));
            String occupantNow = nameOfPlacedLocomotive(captured.opt("loc"));

            if (occupantWas != null && !occupantWas.equals(occupantNow))
            {
                before.remove("arrivedFrom");
                before.remove("arrivedAlong");
            }

            // Replaced, or removed where the layout no longer carries them (back to default).
            for (String key : placementsOnly ? PLACEMENT_KEYS : POINT_OPERATIONAL_KEYS)
            {
                if (captured.has(key)) before.put(key, captured.get(key));
                else before.remove(key);
            }

            // Facing, from which copy the train was found on; never cleared, as the best guess for the next train.
            if (captured.has(AutonomyBuilder.FACING))
            {
                before.put(AutonomyBuilder.FACING, captured.get(AutonomyBuilder.FACING));
            }

            // And a home's facing (OB-282): kept where the layout's home has none, gone with the home.
            if (captured.has(AutonomyBuilder.HOME_FACING))
            {
                before.put(AutonomyBuilder.HOME_FACING, captured.get(AutonomyBuilder.HOME_FACING));
            }
            else if (!before.has("home") && !placementsOnly)
            {
                before.remove(AutonomyBuilder.HOME_FACING);
            }

            existing.put(id, before);
        }

        // Only a square whose TILE is gone loses its entry; a disconnected station keeps its placement for when the
        // track is joined again, and the check reports it.
        Set<String> stillThere = new LinkedHashSet<>();

        for (TileKey tile : graph.getTiles().keySet()) stillThere.add(tile.toString());

        // Squares on pages out of autonomy are not judged: excluding a page must be reversible.
        Set<String> pagesInPlay = new LinkedHashSet<>();

        for (LayoutDiagram page : pages)
        {
            // Nor a stand-in for an unreadable page, whose squares would all look gone (MT-135).
            if (page.isUnreadable()) continue;

            if (!store.getExcludedPages().contains(page.getName())) pagesInPlay.add(page.getName());
        }

        List<String> gone = new ArrayList<>();

        for (String id : existing.keySet())
        {
            if (stillThere.contains(id)) continue;

            TileKey tile = AutonomyCompanionStore.parseTileKey(id);

            if (tile == null || !pagesInPlay.contains(tile.getPage())) continue;

            gone.add(id);
        }

        if (!placementsOnly) for (String id : gone) existing.remove(id);

        configuration.put("points", existing);

        if (placementsOnly)
        {
            dirty = true;

            return;
        }

        JSONObject globals = globalsOf(root);

        configuration.put("globals", globals);

        // And the record of how the railway was built is the railway's settings now (OB-343)
        if (asBuilt != null)
        {
            for (String key : new ArrayList<>(asBuilt.keySet())) asBuilt.remove(key);

            for (String key : globals.keySet()) asBuilt.put(key, copyOfSetting(globals.get(key)));
        }

        dirty = true;
    }

    /** The top of a running layout's file: pace, speeds, the rest of the settings panel, and the timetable. */
    public static JSONObject globalsOf(JSONObject root)
    {
        JSONObject globals = new JSONObject();

        for (String key : root.keySet())
        {
            if (!"points".equals(key) && !"edges".equals(key)) globals.put(key, root.get(key));
        }

        return globals;
    }

    /** A stored configuration's globals, put in place empty when it has none. */
    static JSONObject storedGlobals(JSONObject configuration)
    {
        JSONObject globals = configuration.optJSONObject("globals");

        if (globals == null)
        {
            globals = new JSONObject();

            configuration.put("globals", globals);
        }

        return globals;
    }

    /**
     * Folds what the railway owns and nothing the setup gained since it was built: train placements and the settings
     * and timetable a run writes.  For a setup newer than the railway.  A null `asBuilt` takes every setting.
     */
    public void captureWhatTheRailwayOwns(String layoutJson, String configurationName, JSONObject asBuilt)
    {
        capture(layoutJson, configurationName, true, null);

        captureTheRailwaysSettings(layoutJson, configurationName, asBuilt);
    }

    /**
     * Folds the railway's settings and timetable alone, before a rebuild throws them away.  With a record of how the
     * railway was built, only those it changed since (OB-343); a null `asBuilt` takes every setting.
     */
    public void captureTheRailwaysSettings(String layoutJson, String configurationName, JSONObject asBuilt)
    {
        if (layoutJson == null || configurationName == null) return;

        JSONObject configuration = store.getConfiguration(configurationName);

        if (configuration == null) return;

        JSONObject root = new JSONObject(layoutJson);

        JSONObject now = globalsOf(root);

        JSONObject globals = storedGlobals(configuration);
        boolean changed = false;

        for (String key : now.keySet())
        {
            if (asBuilt != null && asBuilt.has(key) && sameSetting(asBuilt.get(key), now.get(key))) continue;

            // Not the timetable while pages are stale: the railway still has the old Point names.
            if ((pagesStale || squaresMoved) && "timetable".equals(key)) continue;

            changed = true;

            if (Layout.PAUSED_LOCOMOTIVES.equals(key))
            {
                takePausesByTrain(configurationName, globals, asBuilt == null ? null : asBuilt.opt(key), now.get(key),
                    asBuilt == null);
            }
            else
            {
                Object taken = "timetable".equals(key) ? inTheNamesNow(now.get(key), root) : now.get(key);

                globals.put(key, taken);

                takenFromTheRailway(configurationName, key, taken);
            }

            if (asBuilt != null) asBuilt.put(key, copyOfSetting(now.get(key)));
        }

        // And one the railway stopped writing (the sequential flag is written only while on)
        if (asBuilt != null)
        {
            for (String key : new ArrayList<>(asBuilt.keySet()))
            {
                if (now.has(key)) continue;

                changed = true;

                if (Layout.PAUSED_LOCOMOTIVES.equals(key))
                {
                    takePausesByTrain(configurationName, globals, asBuilt.opt(key), JSONObject.NULL, false);
                }
                else
                {
                    globals.remove(key);

                    takenFromTheRailway(configurationName, key, JSONObject.NULL);
                }

                asBuilt.remove(key);
            }
        }

        // Only a real change: a read's fold must not make the next configuration step rebuild the railway
        if (changed) dirty = true;
    }

    /**
     * The railway's timetable, as a copy, with each name the carry's memory would read as another square than the
     * railway's own Point stands on written in the latest build's name (OB-345).  Every other name is the carry's.
     */
    private Object inTheNamesNow(Object timetable, JSONObject railway)
    {
        Object table = copyOfSetting(timetable);

        JSONArray built = railway.optJSONArray("points");

        Map<String, JSONObject> points = new HashMap<>();

        for (int i = 0; built != null && i < built.length(); i++)
        {
            JSONObject point = built.optJSONObject(i);

            if (point != null) points.put(point.optString("name"), point);
        }

        JSONObject globals = new JSONObject().put("timetable", table);

        for (NamedLeg leg : legsOf(new JSONObject().put("globals", globals)))
        {
            for (int end = 0; end < 2; end++)
            {
                String name = leg.get(end);
                JSONObject point = points.get(name);
                String square = point == null ? null : point.optString("square", null);
                TileKey at = square == null ? null : AutonomyCompanionStore.parseTileKey(square);
                TileKey read = squareOfNameSeen.get(name);

                if (at == null || read == null || read.equals(at)) continue;

                String now = pointNamedNow(name, square, point.optString(AutonomyBuilder.COPY_FACING, null));

                if (now != null) leg.set(end, now);
            }
        }

        return table;
    }

    /**
     * Takes the railway's paused trains into the setup's list by train (OB-343); `wholesale` (no record) takes the
     * railway's list as it is.
     */
    private void takePausesByTrain(String configurationName, JSONObject globals, Object recorded, Object value,
        boolean wholesale)
    {
        Set<String> before = namesIn(recorded);
        Set<String> after = namesIn(value);

        Set<String> gained = new TreeSet<>(after);
        Set<String> lost = new TreeSet<>(before);

        gained.removeAll(before);
        lost.removeAll(after);

        if (wholesale) putPausedNames(globals, after);
        else applyPauses(globals, gained, lost);

        if (pausesTakenFromTheRailway == null) return;

        Map<String, Boolean> pauses = pausesTakenFromTheRailway.get(configurationName);

        if (pauses == null)
        {
            pauses = new TreeMap<>();

            pausesTakenFromTheRailway.put(configurationName, pauses);
        }

        for (String name : gained) pauses.put(name, Boolean.TRUE);

        for (String name : lost) pauses.put(name, Boolean.FALSE);
    }

    private static void applyPauses(JSONObject globals, Set<String> gained, Set<String> lost)
    {
        Set<String> names = namesIn(globals.opt(Layout.PAUSED_LOCOMOTIVES));

        names.addAll(gained);
        names.removeAll(lost);

        putPausedNames(globals, names);
    }

    /** The setup's list of the paused, as the railway writes it: sorted, and not at all while it names nobody. */
    private static void putPausedNames(JSONObject globals, Set<String> names)
    {
        if (names.isEmpty()) globals.remove(Layout.PAUSED_LOCOMOTIVES);
        else globals.put(Layout.PAUSED_LOCOMOTIVES, new JSONArray(names));
    }

    /** Notes a setting a fold took during an edit session; JSON null where the railway stopped writing it. */
    private void takenFromTheRailway(String configurationName, String key, Object value)
    {
        if (takenFromTheRailway == null) return;

        value = copyOfSetting(value);

        JSONObject taken = takenFromTheRailway.get(configurationName);

        if (taken == null)
        {
            taken = new JSONObject();

            takenFromTheRailway.put(configurationName, taken);
        }

        taken.put(key, value);
    }

    /** The names in a list of trains as the setup keeps it, sorted; none for anything else. */
    private static Set<String> namesIn(Object list)
    {
        Set<String> names = new TreeSet<>();

        if (list instanceof JSONArray)
        {
            for (Object name : (JSONArray) list)
            {
                if (name instanceof String) names.add((String) name);
            }
        }

        return names;
    }

    /** A setting's value as a copy, so the record never shares an array with the setup. */
    private static Object copyOfSetting(Object value)
    {
        if (value instanceof JSONObject) return new JSONObject(value.toString());

        if (value instanceof JSONArray) return new JSONArray(value.toString());

        return value;
    }

    private static boolean sameSetting(Object a, Object b)
    {
        if (a instanceof JSONObject && b instanceof JSONObject)
        {
            return ((JSONObject) a).similar(b);
        }

        if (a instanceof JSONArray && b instanceof JSONArray)
        {
            return ((JSONArray) a).similar(b);
        }

        return String.valueOf(a).equals(String.valueOf(b));
    }

    /** Named squares on pages out of autonomy: they still take their turn in the naming. */
    private Map<TileKey, String> namesOutOfPlay()
    {
        Set<String> out = new HashSet<>(store.getExcludedPages());

        if (out.isEmpty()) return Collections.emptyMap();

        Map<TileKey, String> names = new LinkedHashMap<>();

        for (LayoutDiagram page : pages)
        {
            if (!out.contains(page.getName())) continue;

            for (LayoutDiagramComponent component : page.getAll())
            {
                TileKey tile = new TileKey(page.getName(), component.getX(), component.getY());

                String name = store.getPointName(tile);

                if (name != null && !name.trim().isEmpty()) names.put(tile, name);
            }
        }

        return names;
    }

    /** The square of the diagram a running Point says it is a copy of, where the diagram has it, or null. */
    private static TileKey squareOf(JSONObject point, Set<TileKey> diagram)
    {
        String square = point.optString("square", null);

        TileKey tile = square == null ? null : AutonomyCompanionStore.parseTileKey(square);

        return tile != null && diagram.contains(tile) ? tile : null;
    }

    /** Every square of the diagram, including pages out of autonomy. */
    private Set<TileKey> squaresOfTheDiagram()
    {
        Set<TileKey> out = new HashSet<>();

        for (LayoutDiagram page : pages)
        {
            for (LayoutDiagramComponent component : page.getAll())
            {
                out.add(new TileKey(page.getName(), component.getX(), component.getY()));
            }
        }

        return out;
    }

    /** Clears the in-use configuration's timetable and saves; false if there was no configuration. */
    public boolean clearTheTimetable() throws IOException
    {
        return setGlobal("timetable", new JSONArray());
    }

    /**
     * Writes one run-wide setting into the active configuration and saves at once.  Targeted: `captureFromLayout` would
     * copy every train's place too.  False when there was no configuration to write to; callers must check the answer
     * before dropping their own copy.
     */
    public boolean setGlobal(String key, Object value) throws IOException
    {
        if (!putGlobal(key, value)) return false;
        saveWithoutReconciling();
        return true;
    }

    /** `setGlobal` without the save, for a caller that saves later; false when no configuration is active. */
    boolean putGlobal(String key, Object value)
    {
        JSONObject configuration = activeConfiguration();
        if (configuration == null) return false;
        storedGlobals(configuration).put(key, value);
        return true;
    }

    /** The active configuration's stored globals, or null when none is active. */
    JSONObject activeGlobals()
    {
        return activeSection("globals");
    }

    /**
     * The trains this configuration pauses, by name, sorted (FR-117).  Kept under `Layout.PAUSED_LOCOMOTIVES`, so build
     * and fold carry it like any setting.  Empty where no configuration is active or it pauses nobody.
     */
    public Set<String> getPausedLocomotives()
    {
        Set<String> names = new TreeSet<>();

        JSONObject configuration = activeConfiguration();

        JSONObject globals = configuration == null ? null : configuration.optJSONObject("globals");

        JSONArray list = globals == null ? null : globals.optJSONArray(Layout.PAUSED_LOCOMOTIVES);

        for (int i = 0; list != null && i < list.length(); i++)
        {
            Object name = list.opt(i);

            if (name instanceof String && !((String) name).trim().isEmpty()) names.add((String) name);
        }

        return names;
    }

    /** Records a train paused or going in the active configuration and saves (FR-117); false if none is active. */
    public boolean setLocomotivePaused(String name, boolean paused) throws IOException
    {
        if (name == null) return false;

        return setLocomotivesPaused(Collections.singletonList(name), paused);
    }

    /** The same for several trains, saved once (FR-126). */
    public boolean setLocomotivesPaused(Collection<String> names, boolean paused) throws IOException
    {
        Set<String> listed = getPausedLocomotives();

        for (String name : names)
        {
            if (name == null) continue;

            if (paused) listed.add(name);
            else listed.remove(name);
        }

        return setGlobal(Layout.PAUSED_LOCOMOTIVES, listed.isEmpty() ? null : new JSONArray(listed));
    }

    /**
     * Pauses a train or sets it going (FR-117): the train and this configuration's record together, so a fold between
     * them cannot take one for the other.
     */
    public void setActive(Locomotive train, boolean active) throws IOException
    {
        if (train == null) return;

        setTrainsActive(Collections.singletonList(train), active);
    }

    /** The same for several trains, saved once (FR-126). */
    public void setTrainsActive(Collection<Locomotive> trains, boolean active) throws IOException
    {
        List<String> names = new ArrayList<>();

        for (Locomotive train : trains)
        {
            if (train == null) continue;

            train.setAutonomyPaused(!active);

            names.add(train.getName());
        }

        setLocomotivesPaused(names, !active);
    }

    /**
     * What the active configuration STORES for a global as text, or null.  Not the live Layout, which answers with
     * whatever was last pushed into it, so a migration would be told yes by its own write.
     */
    public String getGlobal(String key)
    {
        JSONObject configuration = activeConfiguration();

        if (configuration == null) return null;

        JSONObject globals = configuration.optJSONObject("globals");

        if (globals == null) return null;

        return globals.optString(key, null);
    }

    private AutonomyBuilder.Globals globals()
    {
        AutonomyBuilder.Globals globals = new AutonomyBuilder.Globals();

        JSONObject stored = activeSection("globals");

        if (stored == null) return globals;

        for (String key : stored.keySet()) globals.set(key, stored.get(key));

        return globals;
    }

    /**
     * The editor's Test a Path from one square to another, or null where there is none: the search with the sets the
     * build reads, starting on the copies a train stands on, past no other copy of either end and throwing no switch two
     * ways, as the railway routes.  The findings' reach (`BuiltReach`) runs the same search over the build
     * (`GraphReducer.searchBySettings`), so the two agree (`testTheFindingsAgreeWithTestAPathOnTheFrozenRailway`).
     */
    public List<GraphReducer.ReducedEdge> testPath(TileKey from, TileKey to)
    {
        return testPath(from, to, checks().startingArrivals());
    }

    /** The same, given `startingArrivals`, which builds the setup, so asked once for several searches. */
    public List<GraphReducer.ReducedEdge> testPath(TileKey from, TileKey to, Map<TileKey, Set<Side>> arrivals)
    {
        return reducer == null ? null : reducer.findPath(from, to, stations().mayTurnTiles(), stations().mandatoryTurnTiles(), stations().barredArrivals(),
            guards().shutTiles(), stations().stopOnlyTiles(), arrivals.get(from));
    }

    /**
     * The same as autonomy would run it (FR-221): turning only where it stands, as a train that turned on arriving
     * there, never on the way, nor to a station it leaves alone; null where only a hand send gets there.
     */
    public List<GraphReducer.ReducedEdge> testPathForAutonomy(TileKey from, TileKey to)
    {
        return testPathForAutonomy(from, to, checks().startingArrivals());
    }

    /** The same, given `startingArrivals`. */
    public List<GraphReducer.ReducedEdge> testPathForAutonomy(TileKey from, TileKey to, Map<TileKey, Set<Side>> arrivals)
    {
        if (reducer == null || stations().manualOnlyStations().contains(to)) return null;

        Set<TileKey> noTurn = new HashSet<>(stations().mandatoryTurnTiles());

        noTurn.remove(to);
        noTurn.addAll(guards().shutTiles());

        Set<TileKey> turnAtTheStart = stations().isMayTurn(from) ? Collections.singleton(from)
            : Collections.<TileKey>emptySet();

        return reducer.findPath(from, to, turnAtTheStart, stations().mandatoryTurnTiles(), stations().barredArrivals(), noTurn,
            stations().stopOnlyTiles(), arrivals.get(from));
    }

    /**
     * The squares of the active configuration whose stored point passes a test: the one walk the home and shut queries
     * share, so they agree.  Keys split on the LAST colon (the store's rule), as page names may hold one.
     */
    List<TileKey> tilesWhere(
        java.util.function.BiPredicate<String, JSONObject> wanted)
    {
        List<TileKey> out = new ArrayList<>();

        JSONObject points = activeSection("points");

        if (points == null) return out;

        for (String key : points.keySet())
        {
            JSONObject point = points.optJSONObject(key);

            if (point == null || !wanted.test(key, point)) continue;

            TileKey tile = AutonomyCompanionStore.parseTileKey(key);

            if (tile != null) out.add(tile);
        }

        return out;
    }

    /** The railway's trains, each to its square and facing, or null: by the running Point's square, else its name. */
    Map<String, Object[]> railwayTrains()
    {
        Map<String, Object[]> standing = new LinkedHashMap<>();

        Layout running = runningLayout == null ? null : runningLayout.get();

        if (running == null) return standing;

        for (Point point : running.getPoints())
        {
            Locomotive loc = point.getCurrentLocomotive();

            TileKey square = point.getSquare() == null ? null : AutonomyCompanionStore.parseTileKey(point.getSquare());
            Side facing = sideNamed(point.getCopyFacing());

            if (square == null) square = squareOfNameNow.get(point.getName());
            if (facing == null) facing = facingOfNameNow.get(point.getName());

            if (loc == null || loc.getName() == null || square == null) continue;

            standing.putIfAbsent(loc.getName(), new Object[] {square, facing, point.getArrivedFrom(),
                Layout.namesOfRoad(point.getArrivedAlong())});
        }

        return standing;
    }

    /**
     * The locomotive named by a stored placement, or null: an object (parseAuto resets what it omits) or, in a
     * hand-edited or old file, a bare string, read too so a re-placement is no change of occupant.
     */
    static String nameOfPlacedLocomotive(Object placement)
    {
        if (placement == null) return null;

        String name;

        if (placement instanceof JSONObject)
        {
            // optString: a hand-edited file can omit the name.
            name = ((JSONObject) placement).optString("name", null);
        }
        else
        {
            // Nothing drawn on an occupied platform is the one wrong answer.
            name = String.valueOf(placement);
        }

        if (name == null) return null;

        name = name.trim();

        return name.isEmpty() ? null : name;
    }

    /**
     * The diagram tiles a standing train is lying across, for graying out.
     *
     * Asked of the railway: `Layout` decides which edges a train covers, joined back by square, both directions, end
     * squares excluded (the points are technically unoccupied).  Walked only as far as the train's length reaches
     * (MT-309), a subset of what the railway holds, the safe direction.  Where the train IS, not what is unavailable
     * (`tilesBlockedByStandingTrains`).
     *
     * @param running the layout, which is what knows where the trains are
     * @return the squares to draw as covered, empty when nothing is
     */
    public Set<TileKey> tilesCoveredByStandingTrains(Layout running)
    {
        return covered().routesCoveredByStandingTrains(running).keySet();
    }

    /**
     * Whether a train standing anywhere on this square could move at all.
     *
     * About the SQUARE, not one copy: a dead copy beside a live one must not decide it
     * (`DiagramTrainKeys.place` asks it).
     *
     * @param running the layout
     * @param tile the square
     * @return true when at least one copy of it has somewhere to go
     */
    public boolean canDepartFrom(Layout running, TileKey tile)
    {
        if (running == null || tile == null) return false;

        for (String name : stations().facingsFor(tile).keySet())
        {
            Point point = running.getPoint(name);

            if (point == null) continue;

            List<Edge> out = running.getNeighbors(point);

            if (out != null && !out.isEmpty()) return true;
        }

        return false;
    }

    /**
     * Which way a train ends up facing if it DRIVES from where it is to where it was dropped.
     *
     * The track decides the heading, so the train is driven: a shortest walk from its copy arrives at a copy of the
     * target, whose side is the answer.  With no path its heading is kept where the landing holds it, else the first
     * departable copy.  Deterministic (`core.testAPasteDoesNotTurnTheTrainRound`).
     *
     * @param running the layout to walk, which is the only thing that knows the track
     * @param locomotive the train being placed
     * @param target the square it is being placed on
     * @return the side to record, or null when the target has no named copies at all
     */
    public Side facingByPath(Layout running, String locomotive,
        TileKey target)
    {
        if (target == null) return null;

        Map<String, Side> copies = stations().facingsFor(target);

        if (copies.isEmpty()) return null;

        // ONE COPY, ONE ANSWER - and no walk needed to find it.  At a terminus this is the reversal
        // Adam asks for: the end of a line holds one heading and a train put there takes it.
        if (copies.size() == 1) return copies.values().iterator().next();

        Side arrived = trains().walkTo(running, locomotive, target, copies);

        if (arrived != null) return arrived;

        // NO WAY THERE FACING THIS WAY.  A legal heading, chosen without pretending it was derived.
        List<Side> departable = new ArrayList<>();

        for (Map.Entry<String, Side> copy : copies.entrySet())
        {
            Point point = running == null ? null : running.getPoint(copy.getKey());

            if (point == null) continue;

            List<Edge> out = running.getNeighbors(point);

            if (out != null && !out.isEmpty()) departable.add(copy.getValue());
        }

        if (departable.isEmpty()) return copies.values().iterator().next();

        // The heading it already has, where the landing holds it.
        Side already = facingOf(locomotive, running);

        if (already != null && departable.contains(already)) return already;

        // The first legal one, not a random one: state must not drift.
        return departable.get(0);
    }

    /**
     * Which way a train put down on a square should end up pointing.
     *
     * Adam: **"pasted locomotives pasted on the succeeding/preceding station to a given station on the same line face
     * into the station and away from that station, respectively"**, and **"for terminuses, they must reverse on
     * paste"**.  The first is one rule: the heading survives, so putting a train down must not turn it.  A terminus
     * holds one heading, so a train put down there takes it.
     *
     * @param held every copy the landing square builds to, by name, with the side each one faces
     * @param keep the heading the train had before it was moved (read beforehand), or null when not known
     * @param landedOn the copy the running layout chose; deliberately NOT used, because on an empty square any copy
     *        will do (`StationIndex.speakerAt`), so it is copy 0 and evidence of nothing
     * @return the side to record, or null to record nothing
     */
    public static Side facingAfterAPaste(Map<String, Side> held, Side keep, String landedOn)
    {
        // Nothing is known about this square - no copies, so no direction to record.  A guessed
        // heading is worse than none: an absent facing at least makes the menu ask.
        if (held == null || held.isEmpty()) return null;

        // ONE COPY MEANS ONE ANSWER.  At a terminus that answer IS the reversal; everywhere else it
        // is the only heading a train can have on that square, so it is right for the same reason.
        if (held.size() == 1) return held.values().iterator().next();

        // THE HEADING SURVIVES where the landing can hold it, which is Adam's rule proper.
        if (keep != null && held.containsValue(keep)) return keep;

        // Several copies and the heading lost: the layout's pick was arbitrary, so nothing is recorded and the menu
        // asks.
        return null;
    }

    /**
     * Which way the train of this name is currently recorded as pointing, wherever it is standing.
     *
     * Read BEFORE a move, because the move is what takes it off the square that knows.
     *
     * @param locomotive the train
     * @return its recorded heading, or null if it is not placed or has none
     */
    public Side facingOf(String locomotive)
    {
        return facingOf(locomotive, null);
    }

    /**
     * The same, asking the running layout first.
     *
     * The setup names the square a train set off from until a capture writes the arrival back.
     *
     * @param locomotive the train
     * @param running the layout, or null when there is none to ask
     * @return its heading, or null when nothing knows
     */
    public Side facingOf(String locomotive, Layout running)
    {
        if (locomotive == null) return null;

        // WHERE IT IS, from the thing that knows.
        if (running != null && getStationIndex() != null)
        {
            for (Point point : SetupTrains.pointsHolding(locomotive, running))
            {
                TileKey where = getStationIndex().squareOf(point.getName());

                if (where == null) continue;

                // The copy it stands on IS its direction; the square's stored facing is the setup's last word about the
                // platform, not this train.
                Side onThisCopy = getStationIndex().facingsAt(where).get(point.getName());

                if (onThisCopy != null) return onThisCopy;

                // A copy with no facing in the index: the square's, right when there is one copy.
                if (trains().getFacing(where) != null) return trains().getFacing(where);
            }
        }

        // And the setup, which is right whenever nothing has run since the last capture.
        for (Map.Entry<TileKey, String> placed : placedLocomotives().entrySet())
        {
            if (locomotive.equals(placed.getValue())) return trains().getFacing(placed.getKey());
        }

        return null;
    }

    /**
     * Where to find the running layout, if any.  A supplier because `parseAuto` replaces the layout object, so a field
     * captured once would go stale and quietly move trains on a graph nobody is looking at.  Null until the window sets
     * it, as in every headless use.
     */
    Supplier<Layout> runningLayout;

    /**
     * Tells this session where the running layout is, so that setup changes can reach it.
     *
     * @param source how to fetch the current layout, or null when there is none
     */
    public void setRunningLayoutSource(
        Supplier<Layout> source)
    {
        this.runningLayout = source;
    }

    /**
     * Records a facing AND stands the train on the copy that faces that way.
     *
     * The railway's train here first: after a run the setup names the pre-run occupant
     * (behaviour/editing-while-running.md 6a).  The setup's record is written only where the railway has that train, or
     * none.
     *
     * Silently a plain `setFacing` when no layout is running, which is every headless use.
     *
     * @param tile the square
     * @param facing the side its front faces
     */
    public void setFacingAndMove(TileKey tile, Side facing)
    {
        Layout running = runningLayout == null ? null : runningLayout.get();

        String inTheSetup = trains().getLocomotiveNameAt(tile);
        String onTheRailway = trains().trainOnTheRailway(tile, running);
        String name = onTheRailway != null ? onTheRailway : inTheSetup;
        Side was = onTheRailway != null ? trains().facingOnTheRailway(tile, running) : trains().getFacing(tile);

        if (onTheRailway == null || onTheRailway.equals(inTheSetup)) trains().setFacing(tile, facing);

        if (running != null && facing != null && name != null) trains().moveOntoFacingCopy(running, name, tile, facing);

        // A turn where it stands, as the throttle's is
        if (name != null && was != null && facing != null && was != facing) trains().turned(name);
    }

    /**
     * Records which side a train standing here came in by, so its tail can be found.
     *
     * Kept beside the placement and the facing, in the same point properties, so it travels with them
     * through a save and a load.
     *
     * @param tile the square
     * @param side the compass side, or null to forget
     */
    public void setArrivedFrom(TileKey tile, String side)
    {
        stations().setPointProperty(tile, "arrivedFrom", side);
    }

    /**
     * @param tile the square
     * @return the recorded arrival side, or null
     */
    public String getArrivedFrom(TileKey tile)
    {
        Object value = stations().getPointProperty(tile, "arrivedFrom");

        return value == null ? null : value.toString();
    }

    /** A side from its stored name, or null for none or a name that is not a side. */
    static Side sideNamed(Object name)
    {
        if (name == null) return null;

        try
        {
            return Side.valueOf(name.toString().trim());
        }
        catch (IllegalArgumentException notASide)
        {
            return null;
        }
    }

    /** The write alone, for a caller making several and re-deriving once. */
    void writePointProperty(TileKey tile, String key, Object value)
    {
        JSONObject configuration = activeConfiguration();

        if (configuration == null) return;

        if (!configuration.has("points")) configuration.put("points", new JSONObject());

        JSONObject points = configuration.getJSONObject("points");

        String id = tile.toString();

        if (!points.has(id)) points.put(id, new JSONObject());

        if ("loc".equals(key)) trains().noteALift(tile, points.getJSONObject(id).opt(key), value);

        if (value == null) points.getJSONObject(id).remove(key);
        else points.getJSONObject(id).put(key, value);

        dirty = true;
    }

    public void setPageExcluded(String page, boolean excluded)
    {
        store.setPageExcluded(page, excluded);
        touched();
    }

    /**
     * Whether autonomy ignores this square: an excluded page, an unroutable type (turntables, scissors), or a tile with
     * no line of its own; all drawn alike.
     */
    public boolean ignores(TileKey tile)
    {
        if (store.getExcludedPages().contains(tile.getPage())) return true;
        LayoutDiagramComponent component = graph == null ? null : graph.getTiles().get(tile);
        if (component == null || component.getType() == LayoutDiagramComponent.componentType.LAMP) return true;
        // A route button on a running line is track (OB-332): only one with no track through it is grayed.
        if (TilePorts.isTransparent(component.getType())) return directions().getRoutes(tile).isEmpty();
        return TilePorts.isDisqualified(component.getType());
    }
    /** Whether a square is a link or a tunnel. */
    boolean isLink(TileKey tile)
    {
        LayoutDiagramComponent component = graph == null ? null : graph.getTiles().get(tile);
        return component != null
            && (component.isLink() || component.getType() == LayoutDiagramComponent.componentType.TUNNEL);
    }
    /** Whether link `a` pairs with `b`: like with like, and a tunnel only within its own page (MT-047). */
    public boolean pairable(TileKey a, TileKey b)
    {
        if (!isLink(a) || !isLink(b) || a.equals(b)) return false;
        LayoutDiagramComponent.componentType type = graph.getTiles().get(a).getType();
        return type == graph.getTiles().get(b).getType()
            && (type != LayoutDiagramComponent.componentType.TUNNEL || a.getPage().equals(b.getPage()));
    }
    public void setLinkName(TileKey tile, String name)
    {
        store.setLinkName(tile, name);
        touched();
    }

    /** Pairs two portals and switches both on, so the target of an active link is active too (OB-031). */
    public void pairPortals(TileKey a, TileKey b)
    {
        store.pairPortals(a, b);

        store.setPortalDisabled(a, false);
        store.setPortalDisabled(b, false);

        touched();
    }

    public void unpairPortal(TileKey tile)
    {
        store.unpairPortal(tile);
        touched();
    }

    void touched()
    {
        dirty = true;

        rebuild();
    }

    void noteEdited()
    {
        dirty = true;
    }

    /**
     * Whether this session can safely judge what the diagram no longer has: every page loaded (an unhydrated OneDrive
     * placeholder is ordinary) and the numbering not mid-renumber (OB-068: save, but do not prune).  Every pruner here
     * must ask it.
     */
    public boolean pagesSafeToJudge()
    {
        Set<String> loadedNames = new LinkedHashSet<>();

        for (LayoutDiagram page : pages)
        {
            // A stand-in for an unreadable page is not loaded: it carries the real name, and a save would prune the
            // whole page against its one text tile (MT-135).
            if (page.isUnreadable()) continue;

            loadedNames.add(page.getName());
        }

        return !store.pages().isPageNumberingSuspect() && store.pages().pagesNotLoaded(loadedNames).isEmpty();
    }

    /**
     * Writes the setup out and forgets what the diagram no longer has, unless it cannot tell (`pagesSafeToJudge`): then
     * nothing is pruned and the Reconciliation reports a decline.
     */
    public AutonomyCompanionStore.Reconciliation save() throws IOException
    {
        // Every tile of every page, excluded ones too: excluding must be reversible.
        Set<TileKey> existing = new LinkedHashSet<>();

        for (LayoutDiagram page : pages)
        {
            for (LayoutDiagramComponent component : page.getAll())
            {
                if (component != null) existing.add(new TileKey(page.getName(), component.getX(), component.getY()));
            }
        }

        // Not while the numbering is suspect or a known page is missing (OB-068): its every entry would read as deleted
        // and be pruned.  Saving still happens; only the deleting waits.
        Set<String> loadedNames = new LinkedHashSet<>();

        for (LayoutDiagram page : pages)
        {
            // The same skip as `pagesSafeToJudge`: here too, or `absent` is empty and the decline silent.
            if (page.isUnreadable()) continue;

            loadedNames.add(page.getName());
        }

        List<String> absent = store.pages().pagesNotLoaded(loadedNames);

        boolean incomplete = !pagesSafeToJudge();

        // Callers are told through the Reconciliation; nothing is destroyed while it is non-empty.

        AutonomyCompanionStore.Reconciliation report = incomplete
            ? AutonomyCompanionStore.Reconciliation.declined(absent)
            : store.reconcile(existing);

        if (!incomplete) migration().forgetArrivalsThatNoLongerExist();

        store.save();

        dirty = false;

        rebuild();

        return report;
    }

    /**
     * Writes the setup out without reconciling, for paths saving while the diagram is replaced: the pages may hold
     * edits the user canceled, and reconciling would delete what those squares had.
     */
    public void saveWithoutReconciling() throws IOException
    {
        store.save();

        dirty = false;
    }
    /**
     * How to look a train's length up (FR-046): a function, as the length lives on the Locomotive.  Null until
     * installed, and the checks using it are silent meanwhile.
     */
    Function<String, Integer> trainLengths;

    /** @param lengths a function from locomotive name to length, or null to stop asking */
    public void setTrainLengthSource(Function<String, Integer> lengths)
    {
        this.trainLengths = lengths;
    }
}
