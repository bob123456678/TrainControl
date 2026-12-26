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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONObject;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.StandingTrains;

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
    /** The edits made so far (FR-345). */
    final AtomicInteger changes = new AtomicInteger();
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
    /** The edits made so far, to tell whether something made one. */
    public int changesSoFar()
    {
        return changes.get();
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

    /** A page was renamed since these LayoutDiagrams were handed over: `RailwayFold.capture` refuses until `open`. */
    boolean pagesStale = false;

    /** Squares moved, turned, removed or built over since the railway was built: no fold until `open`. */
    volatile boolean squaresMoved = false;

    /** Whether the railway was built of other squares than these, a cut's on their way too: it folds no train. */
    boolean railwayHasOtherSquares()
    {
        return pagesStale || squaresMoved || !squaresCut.get().isEmpty();
    }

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
        this.turned.clear();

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
        store.configurationFiles().createConfiguration(
            configurationName == null || configurationName.trim().isEmpty()
                ? "Default" : configurationName.trim(),
            null);

        rebuild();
        save();
    }

    /** Re-derives everything from the diagram and the stored decisions; runs after every edit. */
    public final void rebuild()
    {
        List<Object> reads = whatARebuildReads();
        rebuiltFrom = null;

        // Not nulled: a feedback-thread reader (updateStationLabels) sees the old immutable index until the new one is
        // out
        graph = new TileGraph(pages, store.getExcludedPages());

        store.applyTo(graph);
        store.setSignalLookup(guards()::guardAt);

        // A square brought to its arrows is written back to the setup (OB-351), as is each square of a run (OB-361)
        Map<TileKey, Map<RouteId, Direction>> brought = graph.getNormalizedToArms();

        for (Map.Entry<TileKey, Map<TileKey, Map<RouteId, Direction>>> run : graph.getNormalizedRuns().entrySet())
        {
            if (Collections.disjoint(graph.runOf(run.getKey()).getTiles(), turned)) brought.putAll(run.getValue());
        }

        for (Map.Entry<TileKey, Map<RouteId, Direction>> square : brought.entrySet())
        {
            for (Map.Entry<RouteId, Direction> road : square.getValue().entrySet())
            {
                store.setTileDirection(square.getKey(), road.getKey(),
                    road.getValue() == graph.defaultDirection(square.getKey(), road.getKey()) ? null : road.getValue());
            }
        }

        // Said and marked unsaved whichever door brought them in (OB-351): an import waits for
        // `SetupMigration.takeSquaresBroughtToTheirArrows` like `open`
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

        reads.add(new SetupChecks.Same(stationIndex));
        rebuiltFrom = reads;
    }

    /** What the last rebuild read, taken before it wrote anything, and the station index it made. */
    private List<Object> rebuiltFrom;

    /** `rebuild`, unless all it reads, and the index, are as the last one had them: an edit's reload and save (OB-797). */
    public final void rebuildIfChanged()
    {
        List<Object> reads = whatARebuildReads();
        reads.add(new SetupChecks.Same(stationIndex));

        if (!reads.equals(rebuiltFrom)) rebuild();
    }

    /** Everything `rebuild` reads that can change; a new input to it belongs here too. */
    private List<Object> whatARebuildReads()
    {
        List<Object> key = checks().whatTheSetupAndTheSquaresSay();

        key.add(new HashSet<>(turned));

        for (LayoutDiagram page : pages)
        {
            for (LayoutDiagramComponent square : page.getAll())
            {
                // By identity, as the graph holds the piece itself
                key.add(Arrays.asList(square, square.getProtocol(),
                    square.getAccessory2() == null ? null : square.getAccessory2().getName()));
            }
        }

        return key;
    }

    /** Track no station can be reached along, as the latest build found it (OB-353). */
    volatile Set<TileKey> stationless = Collections.emptySet();

    /** Every square of a run to the square that speaks for it, as the latest build found them (OB-361). */
    volatile Map<TileKey, TileKey> leadersNow = Collections.emptyMap();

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

    /** What a caption looked like in the layout file; only `SetupMigration.migrateStationLabels` reads it. */
    public static final String STATION_LABEL_PREFIX = "Point:";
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

        // The railway's squares and the carry's memory move with the setup's (`SessionEdits.Remembered`)
        if (moved)
        {
            for (TileKey square : new ArrayList<>(turned)) turned.add(moves.getOrDefault(square, square));

            if (edits().asTheEditBegan == null) edits().asTheEditBegan = edits().remembered();

            edits().squareMovedInTheEdit = true;

            moveTheRailwaysSquares(square -> moves.get(square) != null ? moves.get(square) : square);

        // A name made from a moved square ("page x,y") is the store's to rename, not the memory's to carry
            edits().squareOfNameSeen.entrySet().removeIf(seen -> moves.get(seen.getValue()) != null
                && GraphReducer.generatedName(seen.getValue()).equals(edits().baseOfNameSeen.get(seen.getKey())));

            for (Map.Entry<String, TileKey> seen : edits().squareOfNameSeen.entrySet())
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

    /**
     * Turns the sides kept of squares whose pieces were turned where they stand, by quarters clockwise, in the setup and on
     * the railway (OB-689); true if any was kept.
     */
    public boolean turnTiles(Map<TileKey, Integer> turns)
    {
        // Set where nothing is kept of them too: track joined otherwise may hold a train the railway could not (OB-720)
        turned.addAll(turns.keySet());
        squaresMoved = true;

        if (!store.turnTiles(turns)) return false;

        edits().turnTheRailway(turns);
        touched();

        return true;
    }

    /** Squares turned since the pages were read: maybe half way round, so `rebuild` gives their runs no direction (OB-721). */
    private final Set<TileKey> turned = new LinkedHashSet<>();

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

    private final RailwayFold railwayFold = new RailwayFold(this);

    /** The running railway folded into the setup, and the run-wide settings the setup stores. */
    public RailwayFold fold()
    {
        return railwayFold;
    }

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

    private final SessionEdits sessionEdits = new SessionEdits(this);

    /** An editing session's undo, Cancel and unfinished-edit note, and the stored names carried across a rename. */
    public SessionEdits edits()
    {
        return sessionEdits;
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
        if (naming != null) edits().carryTheNamesAcross(naming);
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

    /** The same, given `SetupChecks.startingArrivals`, which builds the setup, so asked once for several searches. */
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

    /** The same, given `SetupChecks.startingArrivals`. */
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
            Side facing = SessionEdits.sideNamed(point.getCopyFacing());

            if (square == null) square = edits().squareOfNameNow.get(point.getName());
            if (facing == null) facing = edits().facingOfNameNow.get(point.getName());

            if (loc == null || loc.getName() == null || square == null) continue;

            standing.putIfAbsent(loc.getName(), new Object[] {square, facing, point.getArrivedFrom(),
                StandingTrains.namesOfRoad(point.getArrivedAlong())});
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
     * (`CoveredSquares.tilesBlockedByStandingTrains`).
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
     * Silently a plain `SetupTrains.setFacing` when no layout is running, which is every headless use.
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

        changes.incrementAndGet();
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
    /** Why, to a user: the page is left out, or the square itself. */
    public String whyIgnored(TileKey tile)
    {
        return I18n.t(store.getExcludedPages().contains(tile.getPage()) ? "autosetup.ui.infoPageIgnored"
            : "autosetup.ui.infoTileIgnored");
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
        changes.incrementAndGet();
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
            : store.reconcile(squaresThere());

        final int before = changes.get();
        if (!incomplete) migration().forgetArrivalsThatNoLongerExist();
        changes.set(before);

        store.save();

        dirty = false;

        rebuildIfChanged();
        return report;
    }

    /**
     * Writes the setup out without reconciling, for paths saving while the diagram is replaced: the pages may hold
     * edits the user canceled, and reconciling would delete what those squares had.
     */
    public void saveWithoutReconciling() throws IOException
    {
        saveWithoutReconciling(false);
    }

    /** The same for a write that is not an open editor's work, which stays `unsaved` as it was before it (OB-656). */
    public void saveWithoutReconciling(boolean unsaved) throws IOException
    {
        store.save();

        dirty = unsaved && edits().isUnderWay();
    }

    /** The squares of a cut the track editor holds, with their pieces, which count as there until pasted (FR-352). */
    Supplier<Map<TileKey, LayoutDiagramComponent>> squaresCut = Collections::emptyMap;

    public void setSquaresCutSource(Supplier<Map<TileKey, LayoutDiagramComponent>> source)
    {
        this.squaresCut = source;
    }

    /** The squares whose settings a save and a fold keep: every tile, of excluded pages too, and a held cut's. */
    Set<TileKey> squaresThere()
    {
        Set<TileKey> there = new LinkedHashSet<>(squaresCut.get().keySet());

        for (LayoutDiagram page : pages)
        {
            for (LayoutDiagramComponent component : page.getAll())
            {
                if (component != null) there.add(new TileKey(page.getName(), component.getX(), component.getY()));
            }
        }

        return there;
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
