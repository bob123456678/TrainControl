package ui;

import java.io.File;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JPanel;
import org.testng.annotations.AfterClass;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.file.CS2File;
import support.Components;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Display;
import support.LayoutSandbox;
import support.Reflect;
import support.Rendered;
import support.SandboxedWindow;
import support.TestStation;
import static support.Diagrams.wireAccessories;
import static support.Diagrams.accessory;

/**
 * What drawing the track diagram actually costs, measured rather than guessed.
 *
 * A MEASUREMENT, and deliberately generous about what it will accept. Its job is to keep the figures
 * of the rendering-cost report honest - a report saying "this is fast now" that is never
 * re-run stops being true the first time somebody puts a loop where a lookup should be. That report
 * was deleted with the review folder; the thresholds below are what is left of it, which is the half
 * that can fail.
 *
 * Thresholds are roughly ten times the measured cost. A tenfold regression is not a micro-optimization
 * anybody argues about - it is a loop that should not be there - and setting them near the real figure
 * would make this fail on a busy machine and teach everyone to ignore it.
 *
 * The numbers themselves are printed, so a run of this class is the report's evidence.
 */
public class testRenderingCost
{
    private static MarklinControlStation model;
    private static TileGraph graph;
    private static GraphReducer reducer;
    private static List<LayoutDiagram> parsed;
    private static Set<String> pageExclusions;

    private static LayoutSandbox sandbox;

    private static final File SAMPLE = new File("test/test_layout");

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (!SAMPLE.isDirectory()) throw new AssertionError("no sample layout to measure against");

        // BEFORE THE MODEL (OB-111), and this one also stops a MODAL dialog reaching the operator.
        //
        // `init` loads whatever layout the preference names. With none, `setViewListener` below offers
        // to create a track diagram - and waits for an answer no test will give, so the run stalls
        // with a window sitting on Adam’s screen. He watched it happen during a battery.
        sandbox = LayoutSandbox.open();
        model = TestStation.simulated();

        parsed = theSampleLayout();

        // The same wiring and the same exclusions testAutonomyDiagramSampleLayout uses.
        //
        // Without them the reduction produces NO points, and every timing below is zero - which is not
        // a fast layout, it is an empty one.  The first version of this class measured exactly that
        // and reported 0.00ms for everything, which is the failure mode a benchmark is most likely to
        // have and least likely to notice: it looks like good news.
        wireAccessories(parsed);

        Set<String> excluded = new LinkedHashSet<>();

        for (LayoutDiagram page : parsed)
        {
            String name = page.getName().toLowerCase();

            if (name.contains("combined") || name.contains("test") || name.contains("parking"))
            {
                excluded.add(page.getName());
            }
        }

        pageExclusions = excluded;

        graph = new TileGraph(parsed, excluded);

        reducer = new GraphReducer(graph, new GraphReducer.NothingAuthored());

        // reduce(), which is the work.  Constructing a GraphReducer does nothing but hold the graph -
        // the first version of this class timed the constructor and reported 0.00ms for a reduction
        // that had not happened, which is the benchmark failure mode that looks like good news.
        reducer.reduce();
    }

    /** The sample layout's pages, read afresh. */
    private static List<LayoutDiagram> theSampleLayout() throws Exception
    {
        String path = "file:///" + SAMPLE.getAbsolutePath().replace('\\', '/') + "/";

        CS2File parser = new CS2File(path, model);

        parser.setLayoutDataLoc(path);

        return LayoutSandbox.wired(model, parser);
    }

    /** Builds a page's labels in a main window of the claim's own, closed again whatever the claim finds. */
    private static void inAWindow(SandboxedWindow.OnTheWindow claim) throws Exception
    {
        Display.needed("building labels needs a display");

        final TrainControlUI ui = Components.onTheEventThread(() -> new TrainControlUI());

        try
        {
            SandboxedWindow.wire(ui, model);

            claim.run(ui);
        }
        finally
        {
            Components.run(ui::dispose);
        }
    }

    /**
     * How big the thing being measured is, so the numbers below mean something.
     */
    @Test
    public void testTheSampleLayoutIsWorthMeasuring()
    {
        System.out.println("RENDERCOST tiles=" + graph.getTiles().size()
            + " reducedPoints=" + reducer.getPoints().size());

        assertTrue(reducer.getPoints().size() > 10,
            "the sample layout has too few points for a timing to say anything - found "
            + reducer.getPoints().size());
    }

    /**
     * Naming every point, which is what a configuration load and every rebuild pay for.
     *
     * Allowed to be slow: it happens on load, not while trains are running. Measured so the report can
     * say which side of that line it is on, and so that it moving ONTO the running path is noticed.
     */
    @Test
    public void testNamingEveryPoint() throws Exception
    {
        AutonomyBuilder builder = new AutonomyBuilder(reducer, new AutonomyBuilder.Globals());

        // Warm, so the first-call class loading is not what gets timed
        builder.uniqueNames();

        double each = msEach("uniqueNames", 50, builder::uniqueNames);

        assertTrue(each < 250,
            "naming every point took " + each + "ms.  That is a load-time cost and may be slow, but at "
            + "this size it says the naming has become superlinear - and it is one refactor away from "
            + "the feedback path, where it would be felt at once");
    }

    /**
     * The name-to-tile map the diagram overlay is driven from.
     */
    @Test
    public void testMappingNamesBackToSquares() throws Exception
    {
        AutonomyBuilder builder = new AutonomyBuilder(reducer, new AutonomyBuilder.Globals());

        builder.tilesByName();

        double each = msEach("tilesByName", 50, builder::tilesByName);

        assertTrue(each < 250, "mapping names back to squares took " + each + "ms each");
    }

    /**
     * Reducing the tile graph, which is the expensive half of opening a diagram.
     */
    @Test
    public void testReducingTheGraph() throws Exception
    {
        double each = msEach("graphReduction", 10,
            () -> new GraphReducer(graph, new GraphReducer.NothingAuthored()).reduce());

        assertTrue(each < 2000, "reducing the graph took " + each + "ms each");
    }

    /**
     * Building the tile graph from the parsed pages.
     */
    @Test
    public void testBuildingTheTileGraph() throws Exception
    {
        double each = msEach("tileGraph", 10, () -> new TileGraph(parsed, pageExclusions));

        assertTrue(each < 2000, "building the tile graph took " + each + "ms each");
    }

    /** Does the work this many times over, prints what one took under this name, and gives it back in milliseconds. */
    private static double msEach(String name, int times, Components.Action work) throws Exception
    {
        long start = System.nanoTime();

        for (int i = 0; i < times; i++) work.run();

        double each = (System.nanoTime() - start) / 1000000.0 / times;

        System.out.println("RENDERCOST " + name + "=" + String.format("%.2f", each) + "ms each");

        return each;
    }

    /**
     * Decoding tile images, which is what a diagram actually spends its time on.
     *
     * The model side above is fast - a whole reduction is under two milliseconds. What a user waits
     * for when a page appears is several hundred PNGs being read off disk, scaled and rotated, and
     * this is the number that says how many of those there really are.
     *
     * The cache is keyed by type, state and orientation rather than by tile, so a page of five hundred
     * squares does NOT decode five hundred images - it decodes one per distinct appearance. Measuring
     * both is the point: the distinct count is what the first draw costs, and the total is what it
     * would cost without the cache.
     */
    @Test
    public void testDecodingTheTileImages() throws Exception
    {
        Set<String> distinct = new LinkedHashSet<>();

        int tiles = 0;

        for (LayoutDiagram page : parsed)
        {
            if (pageExclusions.contains(page.getName())) continue;

            for (LayoutDiagramComponent c : page.getAll())
            {
                if (c == null) continue;

                tiles++;
                distinct.add(c.getImageKey(30, false));
            }
        }

        // One decode per distinct appearance, which is what a cold cache pays
        long start = System.nanoTime();

        int decoded = 0;

        for (LayoutDiagram page : parsed)
        {
            if (pageExclusions.contains(page.getName())) continue;

            Set<String> seen = new LinkedHashSet<>();

            for (LayoutDiagramComponent c : page.getAll())
            {
                if (c == null || c.isText()) continue;

                if (!seen.add(c.getImageKey(30, false))) continue;

                try
                {
                    c.getImage(30, false);
                    decoded++;
                }
                catch (Exception e)
                {
                    // A tile whose icon is missing is not what this is measuring
                }
            }
        }

        double ms = (System.nanoTime() - start) / 1000000.0;

        System.out.println("RENDERCOST tilesOnLivePages=" + tiles
            + " distinctAppearances=" + distinct.size()
            + " coldDecodes=" + decoded
            + " coldDecodeTotal=" + String.format("%.1f", ms) + "ms"
            + " perDecode=" + String.format("%.2f", decoded == 0 ? 0 : ms / decoded) + "ms");

        // The decode loop swallows every exception, so a getImage that throws for EVERY tile leaves decoded at 0 and ms
        // near zero, which would read as a fast, passing test (the "0.00ms looks like good news" failure); the floor
        // below closes it for this loop too.
        assertTrue(decoded > 0,
            "not a single tile image decoded (coldDecodes=0 of " + tiles + " tiles on "
            + distinct.size() + " distinct appearances).  Either the fixture lost its icons or "
            + "getImage is throwing for every tile, and this loop's own catch block would hide "
            + "that - a near-zero decode time here is not a fast diagram, it is nothing measured");

        assertTrue(ms < 30000,
            "decoding one image per distinct tile appearance took " + ms + "ms.  That is the cold-cache "
            + "cost of opening a diagram, and it is what the spinner is covering");
    }

    /**
     * One accessory drawn on several squares keeps a label on every one of them: a real layout puts one address on
     * several tiles, and the control station gives all of them the SAME MarklinAccessory (resolved by address), so each
     * tile must stay registered with it or it stops being repainted when the accessory is thrown.
     *
     * A pruning rule keyed by SQUARE must not be reused on collections keyed by DEVICE: `LayoutGrid` registers every
     * label in its build loop and attaches the container afterwards, so during a build none is displayable and only the
     * last label would survive.  A fresh parse is used, since the fixture gives each tile its own accessory.
     */
    @Test
    public void testEveryTileOfOneAccessoryStaysRegistered() throws Exception
    {
        List<LayoutDiagram> fresh = theSampleLayout();

        // Wired by ADDRESS, one accessory object however many tiles carry it - which is what
        // MarklinControlStation.syncLayouts does through accDB.getById
        Map<Integer, MarklinAccessory> byAddress = new HashMap<>();

        LayoutDiagram page = null;
        MarklinAccessory shared = null;
        int squares = 0;

        for (LayoutDiagram candidate : fresh)
        {
            if (pageExclusions.contains(candidate.getName())) continue;

            Map<Integer, Integer> seen = new HashMap<>();

            for (LayoutDiagramComponent c : candidate.getAll())
            {
                if (!c.isSwitch() && !c.isSignal()) continue;

                if (c.getAddress() <= 0) continue;

                Accessory.accessoryType type = c.isSignal() ? Accessory.accessoryType.SIGNAL
                    : Accessory.accessoryType.SWITCH;

                MarklinAccessory one = byAddress.get(c.getAddress());

                if (one == null)
                {
                    one = accessory(c.getAddress(), type, c.getProtocol());
                    byAddress.put(c.getAddress(), one);
                }

                c.setAccessory(one);

                Integer count = seen.get(c.getAddress());

                seen.put(c.getAddress(), count == null ? 1 : count + 1);

                if (seen.get(c.getAddress()) > squares)
                {
                    squares = seen.get(c.getAddress());
                    shared = one;
                    page = candidate;
                }
            }
        }

        if (page == null || squares < 2)
        {
            throw new AssertionError(
                "no page in the sample layout draws one accessory on two squares");
        }

        System.out.println("SHARED ACCESSORY page=" + page.getName()
            + " accessory=" + shared.getName() + " squares=" + squares);

        final LayoutDiagram drawing = page;
        final MarklinAccessory drawnTwice = shared;
        final int on = squares;

        inAWindow(ui ->
        {
            Rendered.grid(drawing, Rendered.TILE, new JPanel(), null, ui);

            assertEquals(registeredTiles(drawnTwice), on,
                "the accessory is drawn on " + on + " squares of " + drawing.getName()
                + " and kept " + registeredTiles(drawnTwice) + " of them.  The others will not be "
                + "repainted when it is thrown - the diagram will show them in whatever state they "
                + "were drawn in, for the rest of the session");
        });
    }

    /**
     * How many labels an accessory holds.  Private in the model, and rightly: nothing in the
     * application has any business reading it, and a test is not the application.
     */
    private static int registeredTiles(MarklinAccessory accessory) throws Exception
    {
        return ((Collection<?>) Reflect.get(MarklinAccessory.class, accessory, "tiles")).size();
    }

    /**
     * How many LayoutLabels a grid builds, against how many cells it has.
     *
     * Needs a display, and is skipped without one.  The point is a ratio, not a duration: if a grid
     * builds more labels than it keeps, that is the largest lever on this page and no amount of
     * tuning anything else matters.
     */
    @Test
    public void testLabelsBuiltPerCell() throws Exception
    {
        LayoutDiagram page = null;

        for (LayoutDiagram p : parsed)
        {
            if (!pageExclusions.contains(p.getName())) { page = p; break; }
        }

        final LayoutDiagram drawing = page;
        // Counted ON the thread that builds, between the reset and the constructor returning (OB-084): read from the
        // test thread, the count would pass or fail on timing, since invokeLater work cannot run inside one EDT
        // runnable.
        final long[] built = new long[1];
        final long[] applied = new long[1];

        inAWindow(ui -> Components.run(() ->
        {
            LayoutLabel.COUNT_CONSTRUCTED.set(0);
            LayoutLabel.COUNT_APPLIED.set(0);

            Rendered.grid(drawing, Rendered.TILE, new JPanel(), null, ui);

            built[0] = LayoutLabel.COUNT_CONSTRUCTED.get();
            applied[0] = LayoutLabel.COUNT_APPLIED.get();
        }));

        int cells = (drawing.getMaxx() - drawing.getMinx() + 2)
            * (drawing.getMaxy() - drawing.getMiny() + 2);

        System.out.println("RENDERCOST page=" + drawing.getName()
            + " cells=" + cells
            + " labelsBuilt=" + built[0]
            + " iconApplications=" + applied[0]);

        // Exactly ONE label per cell, bound a quarter above (OB-084).  Not measured after construction: the diagram
        // goes on rebuilding labels (OB-053).  MUTATION: a second LayoutLabel per populated cell in LayoutGrid takes
        // the count to 729 and fails this.
        assertTrue(built[0] <= cells * 5 / 4,
            "the grid built " + built[0]
            + " labels for " + cells + " cells.  Building it constructs exactly one label per cell, "
            + "measured six times; anything materially above that means the grid has started building "
            + "itself more than once");
    }

    @AfterClass(alwaysRun = true)
    public static void putTheLayoutPreferenceBack()
    {
        if (sandbox != null) sandbox.close();
    }
}
