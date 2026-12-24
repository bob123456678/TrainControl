package core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.LayoutSandbox;
import support.Scenario;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * What routes does a configuration actually OFFER?
 *
 * Adam: what matters is the routing, not the graph.  Reachability says two stations are connected but not whether the
 * journey between them is one a train could make (on this layout every station pair is reachable).
 *
 * So this asks the running model the question a train asks - getPossiblePaths - and writes down every answer with its
 * intermediate points, for a person to check.  Mostly a REPORT: it fails if a configuration will not build, and each
 * method asserts the floor it can state without pre-judging Adam's layout: the configuration is valid and, for the
 * live derived configuration, offers at least one route.  It uses the real control station in simulation, so the
 * accessories are the layout's own (a hand-built graph has a switch with no accessory, which autonomy refuses to route
 * over).  Nothing here is worth reading unless the edge count is plausible.
 *
 * @author Adam
 *
 * <p><b>A missing input is a failure, not a pass or a skip.</b> The three bundles are copies of Adam's, kept in
 * {@code test/layouts/autonomy-bundles}, so the claims run on every machine.
 */
public class testRouteInventory
{
    private static MarklinControlStation model;

    private static final File OUT = new File(System.getProperty("java.io.tmpdir"), "route-inventory");

    private static LayoutSandbox sandbox;

    /** The tracked fixture's autonomy files as they were found, to prove none is written (C6). */
    private static final Map<String, byte[]> TRACKED_AT_REST = new LinkedHashMap<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        try
        {
            // A COPY OF THE FIXTURE, not the tracked folder: opening a setup can save one that was brought to its arrows
            // (OB-351), and this class opens it many times
            sandbox = null;

            File[] tracked = new File("test/test_layout/config/autonomy").listFiles();

            if (tracked != null)
            {
                for (File file : tracked) TRACKED_AT_REST.put(file.getName(), Files.readAllBytes(file.toPath()));
            }

            sandbox = LayoutSandbox.open(new File("test/test_layout"));

            model = TestStation.simulatedInDebug();
        }
        catch (Throwable t)
        {
            System.out.println("SETUP FAILED: " + t);
            t.printStackTrace(System.out);
            throw t;
        }

        OUT.mkdirs();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            // NOTHING TRACKED WAS WRITTEN
            for (Map.Entry<String, byte[]> found : TRACKED_AT_REST.entrySet())
            {
                assertEquals(Files.readAllBytes(new File("test/test_layout/config/autonomy", found.getKey()).toPath()),
                    found.getValue(), "test/test_layout/config/autonomy/" + found.getKey() + " was written by this class");
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    @Test
    public void testDerivedRoutes() throws Exception
    {
        RouteInventoryResult result = report("1-derived-active", liveSession().buildConfiguration());

        assertTrue(result.valid,
            "the live, currently-active derived configuration must build into a valid layout");

        // The one floor this report-generator can assert without pre-judging Adam's routing: the live setup is not a
        // degenerate one, so SOME route must be offered, or a getPossiblePaths (or config-building) regression would
        // leave every method green.
        assertTrue(result.hasLocomotive,
            "precondition: no locomotive found in the database to probe with");
        assertTrue(result.offered > 0,
            "the live active configuration offered zero routes from any of its "
                + result.destinations + " destinations - either the router or the derived "
                + "configuration is broken, since this layout has always offered routes");
    }

    /** Each of Adam's exported setups, by the name of its report. */
    @DataProvider(name = "bundles")
    public static Object[][] bundles()
    {
        return new Object[][]
        {
            {"2-stuck-1b", "Autonomy 1b.json"},
            {"4-bundle-1d", "Autonomy 1d.json"},
            {"5-bundle-1e", "Autonomy 1e.json"},
        };
    }

    @Test(dataProvider = "bundles")
    public void testBundleRoutes(String label, String name) throws Exception
    {
        File bundle = new File(Scenario.folderFor("autonomy-bundles"), name);
        assertTrue(bundle.isFile(), "no " + bundle + " to read");

        RouteInventoryResult result = report(label, imported(bundle));

        assertTrue(result.valid, bundle + " must build into a valid layout");
    }

    @Test
    public void testHandAuthoredRoutes() throws Exception
    {
        File hand = new File("test/test_layout/config/autorun/autonomy.json");

        if (!hand.isFile())
        {
            throw new AssertionError("no test/test_layout/config/autorun/autonomy.json to read");
        }

        RouteInventoryResult result = report("3-hand-authored-2.8.1",
            new String(Files.readAllBytes(hand.toPath()), StandardCharsets.UTF_8));

        assertTrue(result.valid,
            "test/test_layout/config/autorun/autonomy.json must build into a valid layout");
    }

    /**
     * The configuration derived from the live diagram with this bundle as its setup.  Imported into an EMPTY store:
     * importBundle merges rather than adopts, so over the live setup a bundle changes nothing at all.
     */
    private static String imported(File bundle) throws Exception
    {
        AutonomySession session = opened(scratchLayout());

        int filled = session.imports().importBundle("probe", new JSONObject(
            new String(Files.readAllBytes(bundle.toPath()), StandardCharsets.UTF_8)));
        System.out.println("  imported " + filled + " values from " + bundle.getName());

        return session.buildConfiguration();
    }

    /** The live setup, opened against the model's own pages. */
    private static AutonomySession liveSession() throws Exception
    {
        return opened(sandbox.getFolder());
    }

    /** The setup in this folder, on the model's own pages. */
    private static AutonomySession opened(File folder) throws Exception
    {
        List<LayoutDiagram> pages = new ArrayList<>();
        for (String name : model.getLayoutList()) pages.add(model.getLayout(name));

        AutonomySession session = new AutonomySession(folder);
        session.open(pages);

        return session;
    }

    /** A folder with no autonomy setup in it, so an imported bundle has nothing to merge against. */
    private static File scratchLayout() throws Exception
    {
        File scratch = new File(System.getProperty("java.io.tmpdir"),
            "tc-scratch-" + System.nanoTime());

        assertTrue(scratch.mkdirs(), "could not make " + scratch);

        scratch.deleteOnExit();

        return scratch;
    }

    /**
     * What one call to {@link #report} found, so a caller can assert on it instead of only writing it to a file for a
     * person to read.
     */
    private static final class RouteInventoryResult
    {
        final boolean valid;
        final boolean hasLocomotive;
        final int destinations;
        final int offered;

        RouteInventoryResult(boolean valid, boolean hasLocomotive, int destinations, int offered)
        {
            this.valid = valid;
            this.hasLocomotive = hasLocomotive;
            this.destinations = destinations;
            this.offered = offered;
        }
    }

    /**
     * Places one locomotive at each destination in turn and writes down every route offered from there.  One at a time
     * on purpose: with several placed, every answer also depends on where the others stand, and the question here is
     * what the TRACK allows.
     */
    private RouteInventoryResult report(String label, String configuration) throws Exception
    {
        StringBuilder out = new StringBuilder("# ").append(label).append("\n\n");

        // the configuration itself, so it can be read alongside the routes.  Written from the
        // real-model path deliberately: a config dumped from a hand-built graph is not the one that
        // runs, and reading one while believing it is the other has wasted a whole afternoon.
        Files.write(new File(OUT, label + ".json").toPath(),
            configuration.getBytes(StandardCharsets.UTF_8));

        model.parseAuto(configuration);

        Layout layout = model.getAutoLayout();

        if (layout == null || !layout.isValid())
        {
            out.append("CONFIGURATION IS INVALID - nothing can run.\n");

            if (layout != null) out.append("reason: ").append(layout.getInvalidReason()).append("\n");

            write(label, out);

            return new RouteInventoryResult(false, false, 0, 0);
        }

        List<Point> destinations = new ArrayList<>();

        for (Point p : layout.getPoints())
        {
            if (autonomyMayChoose(p)) destinations.add(p);
        }

        out.append("points ").append(layout.getPoints().size())
           .append("   edges ").append(layout.getEdges().size())
           .append("   destinations ").append(destinations.size()).append("\n\n");

        Locomotive loc = model.getLocList().stream().map(model::getLocByName).filter(Objects::nonNull)
            .findFirst().orElse(null);

        if (loc == null)
        {
            write(label, out.append("no locomotive in the database\n"));
            return new RouteInventoryResult(true, false, destinations.size(), 0);
        }

        out.append("probe locomotive: ").append(loc.getName()).append("\n\n");

        int offered = 0;
        int barren = 0;

        for (Point from : destinations)
        {
            layout.moveLocomotive(loc.getName(), from.getName(), false);

            List<List<Edge>> paths = layout.getPossiblePaths(loc, true);

            if (paths == null || paths.isEmpty())
            {
                barren++;
                out.append("FROM ").append(from.getName()).append("   -> nothing offered\n");
                continue;
            }

            out.append("FROM ").append(from.getName()).append("\n");

            for (List<Edge> path : paths)
            {
                offered++;
                out.append("    -> ").append(path.get(path.size() - 1).getEnd().getName())
                   .append("   via ").append(via(path)).append("\n");
            }
        }

        out.append("\ntotals: ").append(offered).append(" routes offered from ")
           .append(destinations.size() - barren).append(" stations; ")
           .append(barren).append(" stations offer nothing\n");

        write(label, out);

        return new RouteInventoryResult(true, true, destinations.size(), offered);
    }

    private static boolean autonomyMayChoose(Point point)
    {
        return point.isDestination() && point.isAutoDestination() && !point.isReversing();
    }

    /** The active stations autonomy may choose that there is any track to from here, in the railway's order. */
    private static List<Point> stationsReachedFrom(Layout layout, Point from) throws Exception
    {
        List<Point> reached = new ArrayList<>();

        for (Point to : layout.getPoints())
        {
            if (to != from && autonomyMayChoose(to) && to.isActive() && layout.bfs(from, to, null) != null) reached.add(to);
        }

        return reached;
    }

    /**
     * Every candidate route between the two WITH the reason it was refused: an occupied platform is traffic and clears
     * itself, a refused lock edge is a fault in this program.
     */
    private static void appendCandidates(StringBuilder out, Layout layout, Locomotive loc, Point from, Point to)
        throws Exception
    {
        for (Map.Entry<List<Edge>, String> tried : layout.debugPath(loc, from, to).entrySet())
        {
            out.append("        via ").append(via(tried.getKey())).append("\n")
               .append("            ").append(tried.getValue() == null ? "CLEAR" : tried.getValue()).append("\n");
        }
    }

    /**
     * Why does one station offer nothing when the station beside it, with the same successor, offers three?  Asks the
     * model step by step.
     */
    @Test
    public void testWhyBottomMainAOffersNothing() throws Exception
    {
        model.parseAuto(liveSession().buildConfiguration());

        Layout layout = model.getAutoLayout();

        assertTrue(layout.isValid(), "the live setup must load for this probe to mean anything");

        Locomotive loc = model.getLocByName(model.getLocList().get(0));

        // Nothing else standing anywhere.  The question is what the TRACK allows, and with the setup's
        // own three locomotives still placed every answer is also a statement about where they are.
        for (Locomotive other : layout.getLocomotivesToRun())
        {
            Point where = layout.getLocomotiveLocation(other);

            if (where != null && !other.equals(loc)) layout.moveLocomotive(null, where.getName(), false);
        }

        StringBuilder out = new StringBuilder("# why BottomSecondary offers nothing\n\n");

        for (String start : new String[]{"BottomSecondary", "LowerBack", "LowerFront", "ParkingTrack6", "BottomMainC (eastbound)"})
        {
            Point from = layout.getPoint(start);

            if (from == null)
            {
                out.append(start).append(": NOT A POINT\n");
                continue;
            }

            boolean moved = layout.moveLocomotive(loc.getName(), start, false);

            Point actually = layout.getLocomotiveLocation(loc);

            out.append("\n== ").append(start)
               .append("\n   moveLocomotive returned ").append(moved)
               .append(", locomotive is at ")
               .append(actually == null ? "NOWHERE" : actually.getName()).append("\n");

            int reachable = 0;
            int blocked = 0;

            for (Point to : stationsReachedFrom(layout, from))
            {
                reachable++;

                if (layout.isPathClear(layout.bfs(from, to, null), loc, true))
                {
                    out.append("   CLEAR   -> ").append(to.getName()).append("\n");
                }
                else
                {
                    blocked++;
                    out.append("   BLOCKED -> ").append(to.getName()).append("\n");
                    appendCandidates(out, layout, loc, from, to);
                }
            }

            out.append("   reachable by bfs: ").append(reachable)
               .append(", blocked by isPathClear: ").append(blocked).append("\n");
        }

        write("6-probe-bottommaina", out);
    }

    /**
     * Exactly what the application shows: the locomotives the configuration places, where it places them, asked for
     * their own paths with nothing moved.  Every other probe here moves a locomotive, which changes the occupancy and
     * therefore the answer; this one touches nothing.
     */
    @Test
    public void testWhatTheUiWouldShow() throws Exception
    {
        // The LIVE setup, not a bundle: pointed at an export, this harness answers a question about a snapshot somebody
        // took hours ago.
        model.parseAuto(liveSession().buildConfiguration());

        Layout layout = model.getAutoLayout();

        StringBuilder out = new StringBuilder("# what the UI would show, live setup\n\n");

        assertTrue(layout != null && layout.isValid(),
            "the live derived configuration must build into a valid layout: "
                + (layout == null ? "no layout" : layout.getInvalidReason()));

        // how many edges carry a length at all - the tile lengths are supposed to feed these
        int withLength = 0;

        for (Edge e : layout.getEdges())
        {
            if (e.getLength() > 0) withLength++;
        }

        out.append("edges ").append(layout.getEdges().size())
           .append(", of which carry a length: ").append(withLength).append("\n\n");

        for (Locomotive loc : layout.getLocomotivesToRun())
        {
            Point at = layout.getLocomotiveLocation(loc);

            out.append("== ").append(loc.getName())
               .append("  at ").append(at == null ? "NOWHERE" : at.getName())
               .append("  (train length ").append(loc.getTrainLength()).append(")\n");

            List<List<Edge>> paths = layout.getPossiblePaths(loc, true);

            if (paths == null || paths.isEmpty())
            {
                out.append("   NO PATHS OFFERED\n");

                // and why: every destination bfs can reach, with the refusal logged
                if (at != null)
                {
                    for (Point to : stationsReachedFrom(layout, at))
                    {
                        out.append("     bfs reaches ").append(to.getName()).append("\n");
                        appendCandidates(out, layout, loc, at, to);
                    }
                }
            }
            else
            {
                for (List<Edge> path : paths)
                {
                    out.append("   -> ").append(path.get(path.size() - 1).getEnd().getName()).append("\n");
                }
            }
        }

        write("7-as-the-ui-sees-it", out);
    }

    /**
     * The refusal says "lock edge ... -> BottomInnerOtherside occupied".  A lock edge is meant to hold a shared THROAT
     * clear, and the sensor at its far end is not the throat, but that is intent written in a comment and the question
     * here is what the tiles say.
     */
    @Test
    public void testWhatTheLockEdgeActuallyShares() throws Exception
    {
        AutonomySession session = liveSession();

        GraphReducer reducer = session.getReducer();

        // Reducer.getEdges() is the whole reason this test exists: if the reducer stops producing lock edges for the
        // live layout, there is nothing left to write down or debug.
        assertFalse(reducer.getEdges().isEmpty(),
            "the live layout's reducer produced no edges at all - nothing to report on");

        StringBuilder out = new StringBuilder("# what the lock edge shares\n");

        for (GraphReducer.ReducedEdge edge : reducer.getEdges())
        {
            out.append(edge.getStart()).append("  ->  ").append(edge.getEnd()).append("\n");

            for (GraphReducer.TileStep step : edge.getPath())
            {
                out.append("        ").append(step.getTile()).append("\n");
            }
        }

        write("8-edge-tiles", out);
    }

    private static String via(List<Edge> path)
    {
        return TrackPlan.spelled(path, " > ");
    }

    private void write(String label, StringBuilder body) throws Exception
    {
        File file = new File(OUT, label + ".txt");

        Files.write(file.toPath(), body.toString().getBytes(StandardCharsets.UTF_8));

        System.out.println("WROTE " + file.getAbsolutePath());

        int head = body.indexOf("\n\ntotals");

        System.out.println(body.substring(0, Math.min(body.length(), 700)));

        if (head > 0) System.out.println("..." + body.substring(head));
    }
}
