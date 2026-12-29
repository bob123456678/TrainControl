package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicComboPopup;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.DiagramColours;
import org.traincontrol.automationui.DiagramMonitor;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.autonomy.CoveredTrackView;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.AddressLabel;
import org.traincontrol.gui.layout.DiagramExport;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.ClosingTest;
import support.Components;
import support.Diagrams;
import support.Display;
import support.FrozenEditor;
import support.LayoutSandbox;
import support.MainWindow;
import support.PageWindow;
import support.Pixels;
import support.ProgramConstants;
import support.Reflect;
import support.Rendered;
import support.SandboxedWindow;
import support.Settle;
import support.SourceOf;
import support.StationDoors;
import support.TestStation;

/**
 * Renders the real diagram to a picture (`DiagramExport.render`, the export feature's own path, through the same
 * LayoutGrid and TileAnnotation as the window), so that how it LOOKS is answered by looking.
 *
 * **This is a tool as much as a test.** The assertions are deliberately weak, because their job is to keep the
 * harness working; the value is the PNG it leaves in the build folder.
 *
 * @author Adam
 */
public class testDiagramLooksRight extends ClosingTest
{
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    /** Where the pictures land, for anybody who wants to look at them */
    private static final File OUT = new File(System.getProperty("java.io.tmpdir"), "tc-diagram-shots");

    @BeforeClass
    public void setUpClass() throws Exception
    {
        Display.needed("rendering a diagram needs a display");

        // BEFORE THE MODEL, not just before the window (OB-111): MarklinControlStation.init reads the layout
        // preference too, so the model would stay on the operator's real railway.
        closing(LayoutSandbox.open());

        model = TestStation.simulatedInDebug();

        Components.run(() -> ui = new TrainControlUI());

        SandboxedWindow.wire(ui, model);

        OUT.mkdirs();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        // THE WINDOW TOO: a real top-level window with its listeners and grid, so it is disposed here.
        if (ui != null)
        {
            final TrainControlUI closing = ui;

            Components.run(() -> closing.dispose());
        }

        if (model != null) model.stop();
    }

    /**
     * Every page of the sample layout, at two tile sizes, written out as PNGs.  Some defects depend on size: a mark
     * floored at a fixed stroke width vanishes at 30px (OB-037).
     */
    @Test
    public void testEveryPageRendersToAPictureWorthLooking()
    throws Exception
    {
        assertFalse(SwingUtilities.isEventDispatchThread(),
            "the export waits for tile images, so it cannot run on the event thread");

        List<String> pages = model.getLayoutList();

        assertFalse(pages.isEmpty(), "no pages to render - is test/test_layout present?");

        int written = 0;

        for (String name : pages)
        {
            LayoutDiagram page = model.getLayout(name);

            if (page == null) continue;

            for (int size : new int[] {30, 60})
            {
                BufferedImage shot = DiagramExport.render(page, size, ui);

                assertNotNull(shot, name + " at " + size + "px rendered nothing");

                assertTrue(shot.getWidth() > 0 && shot.getHeight() > 0,
                    name + " at " + size + "px rendered an empty picture");

                assertTrue(colours(shot) > 2,
                    name + " at " + size + "px is all one colour, so nothing was drawn on it - the "
                    + "same failure testDiagramExport exists to catch");

                File to = new File(OUT,
                    name.replaceAll("[^A-Za-z0-9]+", "-") + "-" + size + ".png");

                ImageIO.write(shot, "png", to);

                written++;
            }
        }

        assertTrue(written > 0, "nothing was written");

        System.out.println("diagram pictures written to " + OUT.getAbsolutePath()
            + " (" + written + " files)");
    }

    /**
     * A REAL autonomy path, ending at a curved station, drawn the way the running diagram draws it (OB-026: the red
     * trace must follow the station's shape, not draw a straight line).  The path comes from `getPossiblePaths`, as the
     * right-click menu offers; `DiagramMonitor.lay` lays and publishes the run as the monitor would.
     */
    @Test
    public void testARealPathToACurvedStationIsDrawn() throws Exception
    {
        List<TileGraph.TileKey> run = realRunEndingOnACurve();

        System.out.println("placed " + runLocomotive.getName() + " for a run of " + run.size()
            + " squares ending at " + run.get(run.size() - 1));

        draw(runLocomotive, run, run.get(run.size() - 1), "curve-arrival");
    }

    /**
     * Every pixel the run paints lands on track (OB-026, MT-124, MT-127): an INVARIANT rather than a golden image.
     * Render the page bare and with a real run laid on it, and look only at the pixels that CHANGED to a run color;
     * each must be within `TOLERANCE` of dark ink in the bare image.
     *
     * MUTATION: let `DiagramTileRegistry.register` hand a square with no overlay its left neighbor's, and the stray
     * count fails.
     */
    @Test
    public void testEveryPixelOfARunLandsOnTrack() throws Exception
    {
        List<TileGraph.TileKey> run = realRunEndingOnACurve();

        LayoutDiagram page = model.getLayout(run.get(0).getPage());

        assertNotNull(page, "the run is on a page that is not loaded");

        final BufferedImage bare;
        final BufferedImage drawn;

        // ADDRESSES OFF, whatever the operator's Show Addresses says: an address label covers the line in front of
        // its square (OB-259), which is not what this measures
        final boolean addressesWere = page.getShowAddress();

        page.setShowAddress(false);

        try
        {
            publish(new LinkedHashMap<TileGraph.TileKey, TileOverlay>());

            bare = DiagramExport.render(page, 60, ui);

            publish(halfDriven(run));

            drawn = DiagramExport.render(page, 60, ui);
        }
        finally
        {
            page.setShowAddress(addressesWere);
        }

        // Both pictures kept, always: when this fails the first question is "show me".
        ImageIO.write(bare, "png", new File(OUT, "run-bare.png"));
        ImageIO.write(drawn, "png", new File(OUT, "run-drawn.png"));

        assertEquals(drawn.getWidth(), bare.getWidth(), "the two renders are different sizes");
        assertEquals(drawn.getHeight(), bare.getHeight(), "the two renders are different sizes");

        Map<String, Integer> inkPerSquare = new LinkedHashMap<>();

        int offArt = 0;
        int strayed = 0;

        Set<String> onTheRun = new HashSet<>();

        for (TileGraph.TileKey tile : run)
        {
            onTheRun.add(tile.getX() + "," + tile.getY());
        }

        // The export lays its grid out in a plain panel, whose flow layout sets it in by its gaps (OB-607)
        FlowLayout flow = (FlowLayout) new JPanel().getLayout();

        for (int y = 0; y < drawn.getHeight(); y++)
        {
            for (int x = 0; x < drawn.getWidth(); x++)
            {
                int now = drawn.getRGB(x, y);

                if (now == bare.getRGB(x, y) || !isRunInk(now)) continue;

                String square = Math.floorDiv(x - flow.getHgap(), 60) + "," + Math.floorDiv(y - flow.getVgap(), 60);

                if (!onTheRun.contains(square)) strayed++;

                Integer had = inkPerSquare.get(square);
                inkPerSquare.put(square, had == null ? 1 : had + 1);

                if (!nearTrack(bare, x, y)) offArt++;
            }
        }

        // 1. It was drawn at all.
        int total = 0;

        for (int count : inkPerSquare.values()) total += count;

        assertTrue(total > 200, "only " + total + " pixels of route ink over " + run.size()
            + " squares - the run was barely drawn, so nothing below would mean anything");

        // 2. Every square of the run carries some: a square the line skips is a gap in a route.
        List<String> blank = new ArrayList<>();

        // A STATION'S SQUARE ANYWHERE ON THE RUN, as the run's ends below: its icon is painted over the line there
        // (MT-076), covering most of a curve's short chord.
        Set<String> stations = new HashSet<>();

        for (TileGraph.TileKey tile : run)
        {
            BufferedImage square = bare.getSubimage(tile.getX() * 60, tile.getY() * 60, 60, 60);

            int blue = Pixels.count(square, rgb -> blue(rgb) > 150 && red(rgb) < 90 && green(rgb) < 90);

            if (blue >= 20) stations.add(tile.getX() + "," + tile.getY());
        }

        for (TileGraph.TileKey tile : run)
        {
            String square = tile.getX() + "," + tile.getY();

            // The two ENDS may be hidden: a station's badge is painted over the line there (MT-076).
            if (tile.equals(run.get(0)) || tile.equals(run.get(run.size() - 1))) continue;

            if (stations.contains(square)) continue;

            Integer here = inkPerSquare.get(square);

            // A REAL segment's worth, not a few pixels: a neighbor's segment bleeds single figures over the
            // shared edge, a full segment is several hundred.
            if (here == null || here < MINIMUM_INK_PER_SQUARE) blank.add(square + "=" + here);
        }

        assertEquals(blank, new ArrayList<String>(),
            "the route line is missing from squares it runs over: " + blank);

        // 3. And none of it landed anywhere else: ink outside the run is a line drawn where no train is going.
        assertEquals(strayed, 0,
            strayed + " pixels of route ink were painted on squares the run does not use");

        // NOT asserted: "every pixel lies on track art".  The line is a straight chord between edge midpoints on
        // purpose, so on switches, crossings and scissors it legitimately cuts across the art, and rails are
        // outlines with a pale interior.  That leaves only a tolerance, and one tuned until green checks nothing,
        // so the number is REPORTED, not asserted: a few hundred pixels of sixteen thousand, all on multi-road
        // squares.
        System.out.println("run ink: " + total + " pixels over " + inkPerSquare.size()
            + " squares, " + offArt + " of them not within " + TOLERANCE + "px of tile art");
    }

    /** The window's session, for asking a square how many roads it has */
    private AutonomySession session()
    {
        return ui.getAutonomySession();
    }

    /** The run as the monitor lays it for a train half way along: the first half reached, the rest still claimed. */
    private static Map<TileGraph.TileKey, TileOverlay> halfDriven(List<TileGraph.TileKey> run)
    {
        List<TileOverlay.State> states = new ArrayList<>();

        for (int i = 0; i < run.size(); i++)
        {
            states.add(i < run.size() / 2 ? TileOverlay.State.REACHED : TileOverlay.State.ACTIVE);
        }

        Map<TileGraph.TileKey, TileOverlay> overlays = new LinkedHashMap<>();

        DiagramMonitor.lay(overlays, run, states);

        return overlays;
    }

    private static void publish(Map<TileGraph.TileKey, TileOverlay> overlays)
    {
        Components.run(() -> ui.getDiagramTileRegistry().publish(overlays));
    }

    /**
     * Whether this pixel is a run color (the path ahead or the track driven, from `DiagramColours`, FR-106): loose,
     * since stroke edges blend, but tight enough to exclude the white chevrons and the black and white train dot.
     */
    private static boolean isRunInk(int rgb)
    {
        return Pixels.within(rgb, DiagramColours.PATH_AHEAD.getRGB(), 59)
            || Pixels.within(rgb, DiagramColours.PATH_DRIVEN.getRGB(), 59);
    }

    /** Whether the UNDRAWN page has track ink within a few pixels of here. */
    private static boolean nearTrack(BufferedImage bare, int atX, int atY)
    {
        for (int y = Math.max(0, atY - TOLERANCE); y <= Math.min(bare.getHeight() - 1, atY + TOLERANCE); y++)
        {
            for (int x = Math.max(0, atX - TOLERANCE); x <= Math.min(bare.getWidth() - 1, atX + TOLERANCE); x++)
            {
                int rgb = bare.getRGB(x, y);

                // Any art at all, not just the black rails: a switch draws its other road in pale gray,
                // and gray is still track. The background is what the line must not be drawn on.
                if (red(rgb) < 236 || green(rgb) < 236 || blue(rgb) < 236) return true;
            }
        }

        return false;
    }

    /**
     * How far route ink may sit from its rail, in pixels of a 60px tile: the stroke is a seventh of a tile and
     * anti-aliased.
     */
    private static final int TOLERANCE = 3;

    /**
     * The least route ink a square the run crosses may carry: a full segment is several hundred pixels, a neighbor's
     * bleed single figures.
     */
    private static final int MINIMUM_INK_PER_SQUARE = 50;

    /** The locomotive the last call to realRunEndingOnACurve placed, for messages */
    private Locomotive runLocomotive;

    /**
     * A real autonomy path, over real track, ending on a curved square; shared so two copies cannot conclude different
     * things about one railway.  The layout is left exactly as found.
     *
     * @return the squares of the run, never empty
     */
    private List<TileGraph.TileKey> realRunEndingOnACurve()
        throws Exception
    {
        // THE START-UP RESUME AND THE CAPTION ANSWER IT ASKS FOR, waited out (OB-608): a claim run on its own reached
        // them first, and the captions vanished between its two renders, uncovering art counted as stray route ink.
        assertNotNull(theResumedConfiguration(), "precondition: the start-up resume loaded no configuration");

        ExecutorService captions = (ExecutorService) Reflect.get(
            CoveredTrackView.class, MainWindow.part(ui, "coveredTrackView"), "CoveredTrackRenderer");

        for (int round = 0; round < 3; round++)
        {
            Components.drain(1);

            captions.submit(() -> { }).get(30, TimeUnit.SECONDS);
        }

        Components.drain(1);

        AutonomySession session = ui.getAutonomySession();

        if (session == null || session.getStore().getActiveConfiguration() == null)
        {
            throw new AssertionError("no active autonomy configuration to derive a graph from");
        }

        // The diagram's graph has to be PARSED before it is a railway: `getAutoLayout` stays empty until then.
        model.parseAuto(session.buildConfiguration());

        Layout auto = model.getAutoLayout();

        if (auto == null) throw new AssertionError("no autonomy configuration on this layout");

        // The squares each edge covers, which turns a path between STATIONS into a line along TRACK; read through
        // the session as DiagramMonitorDriver reads it.
        Map<String, GraphReducer.ReducedEdge> edges = session.builder(null).edgesByName();

        assertFalse(auto.getPoints().isEmpty(), "the diagram produced a graph with no points");

        Map<String, TileGraph.TileKey> tiles = pointTiles();

        assertFalse(tiles.isEmpty(), "no derived graph to map Points onto tiles");

        Set<String> curved = new HashSet<>();

        for (Map.Entry<String, TileGraph.TileKey> e
            : tiles.entrySet())
        {
            if (isCurveAt(e.getValue())) curved.add(e.getKey());
        }

        assertFalse(curved.isEmpty(), "no Point on this layout sits on a curve");

        runLocomotive = model.getLocByName(model.getLocList().get(0));

        assertNotNull(runLocomotive, "no locomotive to place");

        // Every train taken off first, and put back afterwards: a start with a locomotive on it is skipped and an
        // occupied destination is not offered, so parked trains would silently decide whether this test runs.
        Map<Point, Locomotive> parked = new LinkedHashMap<>();

        for (Point p : auto.getPoints())
        {
            if (p.getCurrentLocomotive() != null) parked.put(p, p.getCurrentLocomotive());
        }

        for (Point p : parked.keySet()) p.setLocomotive(null);

        try
        {
            return searchForARun(auto, edges, tiles, curved);
        }
        finally
        {
            for (Map.Entry<Point,
                Locomotive> was : parked.entrySet())
            {
                was.getKey().setLocomotive(was.getValue());
            }
        }
    }

    /** The search itself, on a railway with nothing standing on it. */
    private List<TileGraph.TileKey> searchForARun(
        Layout auto,
        Map<String, GraphReducer.ReducedEdge> edges,
        Map<String, TileGraph.TileKey> tiles,
        Set<String> curved)
    {
        int busy = 0, unmapped = 0;

        for (Point from : starts(auto))
        {
            if (from.isOccupied()) { busy++; continue; }

            if (!tiles.containsKey(from.getName())) { unmapped++; continue; }

            if (curved.contains(from.getName())) continue;

            try
            {
                from.setLocomotive(runLocomotive);

                for (List<Edge> path
                    : auto.getPossiblePaths(runLocomotive, true))
                {
                    if (path.isEmpty()) continue;

                    if (!curved.contains(path.get(path.size() - 1).getEnd().getName())) continue;

                    List<TileGraph.TileKey> run = asTiles(path, edges);

                    if (run.size() >= 2) return run;
                }
            }
            finally
            {
                from.setLocomotive(null);
            }
        }

        throw new AssertionError("no start can reach a curved station - " + auto.getPoints().size()
            + " points, " + busy + " occupied, " + unmapped + " not on a tile, " + curved.size()
            + " curved");
    }

    /** Candidate starting squares, the BottomMain ones first: they are known to reach the curved stations. */
    private List<Point> starts(
        Layout auto)
    {
        List<Point> out = new ArrayList<>();

        for (Point p : auto.getPoints())
        {
            if (p.getName().startsWith("BottomMain")) out.add(p);
        }

        for (Point p : auto.getPoints())
        {
            if (!out.contains(p)) out.add(p);
        }

        return out;
    }

    /** Lays the run, publishes it, renders the page and says where the picture went. */
    private void draw(Locomotive loc,
        List<TileGraph.TileKey> run,
        TileGraph.TileKey last, String called) throws Exception
    {
        Map<TileGraph.TileKey, TileOverlay> overlays = halfDriven(run);

        // Neighbors, or the line has nothing to be drawn along: a run mapped from Points to squares gives scattered
        // marks that look healthy in everything but the picture.
        for (int i = 1; i < run.size(); i++)
        {
            TileGraph.TileKey a = run.get(i - 1), b = run.get(i);

            assertEquals(a.getPage(), b.getPage(), "the run steps between pages at " + i);

            assertEquals(Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY()), 1,
                "the run jumps from " + a + " to " + b + ", which are not neighbours");
        }

        int blank = 0;

        for (TileOverlay o : overlays.values())
        {
            if (o.isBlank()) blank++;
        }

        // A blank overlay is dropped by the label, so a run of blanks renders an empty picture with no complaint.
        assertEquals(blank, 0, "the run laid " + blank + " blank overlays of " + overlays.size());

        assertEquals(overlays.size(), run.size(), "a square of the run was not laid");

        publish(overlays);

        LayoutDiagram page = model.getLayout(last.getPage());

        assertNotNull(page, "the run ends on a page that is not loaded: " + last);

        BufferedImage shot = DiagramExport.render(page, 60, ui);

        File to = new File(OUT, called + ".png");

        ImageIO.write(shot, "png", to);

        System.out.println("REAL path: " + loc.getName() + " over " + run.size()
            + " squares, ending on the curve at " + last + " -> " + to);
    }

    /**
     * Which tile each Point of the derived graph sits on: the station index inverted, apart from the running monitor.
     */
    private Map<String, TileGraph.TileKey> pointTiles()
    {
        Map<String, TileGraph.TileKey> out = new LinkedHashMap<>();

        AutonomySession session = ui.getAutonomySession();

        if (session == null || session.getReducer() == null) return out;

        for (TileGraph.TileKey tile
            : session.getReducer().getPoints().keySet())
        {
            for (String name : session.getStationIndex().pointNamesAt(tile))
            {
                out.put(name, tile);
            }
        }

        return out;
    }

    /**
     * A path as the squares it runs over, in order and without repeats.
     *
     * Mapping each Edge's two POINTS to squares would give unconnected stubs: the track between two stations is
     * everything the edge steps over, and a line needs neighbors.  This walks the reduced edges as
     * `DiagramMonitor.append` does: start Point, every step, end Point.
     */
    private List<TileGraph.TileKey> asTiles(
        List<Edge> path,
        Map<String, GraphReducer.ReducedEdge> edges)
    {
        List<TileGraph.TileKey> out = new ArrayList<>();

        // append() colors as it goes; this test decides the states later, by position
        List<TileOverlay.State> ignored = new ArrayList<>();

        for (Edge edge : path)
        {
            if (edge == null) continue;

            GraphReducer.ReducedEdge reduced = edges.get(edge.getName());

            if (reduced == null) continue;

            DiagramMonitor.append(out, ignored, reduced.getStart(), TileOverlay.State.ACTIVE);

            for (GraphReducer.TileStep step : reduced.getPath())
            {
                DiagramMonitor.append(out, ignored, step.getTile(), TileOverlay.State.ACTIVE);
            }

            DiagramMonitor.append(out, ignored, reduced.getEnd(), TileOverlay.State.ACTIVE);
        }

        return out;
    }

    /** Whether the square carries curved track. */
    private boolean isCurveAt(TileGraph.TileKey tile)
    {
        LayoutDiagram page = model.getLayout(tile.getPage());

        if (page == null) return false;

        LayoutDiagramComponent c = page.getComponent(tile.getX(), tile.getY());

        return c != null && isCurve(c.getType());
    }

    private boolean isCurve(LayoutDiagramComponent.componentType type)
    {
        return type == LayoutDiagramComponent.componentType.CURVE
            || type == LayoutDiagramComponent.componentType.FEEDBACK_CURVE
            || type == LayoutDiagramComponent.componentType.DOUBLE_CURVE
            || type == LayoutDiagramComponent.componentType.FEEDBACK_DOUBLE_CURVE;
    }

    /**
     * Station captions are blue or light gray, as the operator asked, and readable either way (FR-031): the text color
     * follows the fill's brightness.  The operator's own setting is put back at the end.
     *
     * MUTATION: making restingFill ignore the preference fails the second assertion; making readableOn return WHITE
     * always fails the fourth.
     */
    @Test
    public void testStationLabelsFollowTheColourPreference()
    {
        // WHETHER IT WAS STORED, not what the accessor answers: writing back a captured default would materialize the
        // preference on a machine that never set it.
        boolean had = TrainControlUI.getPrefs().get(Preference.GRAY_STATION_LABELS.key, null) != null;

        boolean was = Preference.GRAY_STATION_LABELS.flag();

        try
        {
            // GRAY WHEN NOTHING HAS BEEN CHOSEN, blue being the optional setting via the existing preference
            TrainControlUI.getPrefs().remove(Preference.GRAY_STATION_LABELS.key);

            assertEquals(StationCaption.restingFill(),
                StationCaption.PILL_GREY,
                "with nothing chosen the station labels are not grey, which is the default now");

            TrainControlUI.getPrefs().putBoolean(Preference.GRAY_STATION_LABELS.key, false);

            assertEquals(StationCaption.restingFill(),
                StationCaption.PILL_AT_REST,
                "the preference switched off and the captions are not blue, so blue cannot be chosen");

            assertEquals(StationCaption.readableOn(
                StationCaption.restingFill()), Color.WHITE,
                "white text on the blue is the look that was asked for");

            TrainControlUI.getPrefs().putBoolean(Preference.GRAY_STATION_LABELS.key, true);

            assertEquals(StationCaption.restingFill(),
                StationCaption.PILL_GREY,
                "the preference was set and the captions are still blue, so the menu switch changes a "
                + "stored value and nothing on the diagram");

            assertEquals(StationCaption.readableOn(
                StationCaption.restingFill()), Color.BLACK,
                "white text on the light grey, which cannot be read. The text colour is worked out "
                + "from the fill for exactly this reason, and a grey this light has to take black");
        }
        finally
        {
            // Put back as it was, INCLUDING never having been set.
            if (had) TrainControlUI.getPrefs().putBoolean(Preference.GRAY_STATION_LABELS.key, was);
            else TrainControlUI.getPrefs().remove(Preference.GRAY_STATION_LABELS.key);
        }

        // The finally above has just written this, so this guards only that the RESTORE ran.
        assertEquals(Preference.GRAY_STATION_LABELS.flag(), was,
            "this test left the operator's own preference changed");
    }

    /**
     * A placeholder is drawn dimmer than a name, on either pill: `onPill` must not fall through to `readableOn`, which
     * answers by the FILL.  On navy dimming moves white DOWN, on pale gray black UP; asserted as a distance.
     *
     * MUTATION: returning `readableOn(fill)` for gray fails the first assertion on both fills.
     */
    @Test
    public void testAPlaceholderStaysDimmerThanAName()
    {
        // The gray LayoutGrid writes out longhand wherever it means "placeholder".
        Color placeholder = new Color(150, 150, 150);

        for (Color fill : new Color[] {
            StationCaption.PILL_AT_REST,
            StationCaption.PILL_GREY })
        {
            Color name = StationCaption.onPill(fill, Color.BLACK);

            Color dim = StationCaption.onPill(fill, placeholder);

            assertNotEquals(dim, name,
                "a placeholder and a name came back the same colour on " + fill + ", so the two "
                + "states the editor draws are one state on the screen");

            // Dimmer means NEARER THE PILL (darker on navy, lighter on pale gray); distance to the fill is true of
            // both.
            assertTrue(distance(dim, fill) < distance(name, fill),
                "the placeholder is further from the pill than the name is on " + fill + ", which is "
                + "the opposite of dim");

            // And still readable: dimming all the way to the fill would erase an unnamed station.
            assertTrue(distance(dim, fill) > 40,
                "the placeholder is within 40 of the pill colour on " + fill + " and has effectively "
                + "disappeared into it");
        }

        // The ANSWER colors are not dimmed: a rule keyed on "all three channels equal" catches black and white too.
        assertEquals(
            StationCaption.onPill(
                StationCaption.PILL_AT_REST, Color.BLACK),
            StationCaption.readableOn(
                StationCaption.PILL_AT_REST),
            "a plain caption was dimmed, so every station name on the diagram is now a placeholder");

        // And red still means red, which is the distinction that already worked.
        Color notReached = StationCaption.onPill(StationCaption.PILL_AT_REST, new Color(255, 0, 0));

        assertTrue(notReached.getRed() > notReached.getGreen() + 60,
            "red stopped being red on the pill - that is the timetable's \"not reached yet\", and it "
            + "was working before this rule was added beside it");
    }

    /**
     * An old "Point:" label is drawn as written, prefix and all (OB-344), unless autonomy has a caption for its square.
     *
     * MUTATION: putting back the branch that stripped the "Point:" prefix fails this with "Bahnhof".
     */
    @Test
    public void testAnOldPointLabelIsDrawnAsWritten() throws Exception
    {
        final String written = "Point:Bahnhof";

        LayoutDiagram page = new LayoutDiagram("OB-344 scratch page", 1, 1, null, null);

        LayoutDiagramComponent label =
            new LayoutDiagramComponent(LayoutDiagramComponent.componentType.TEXT, 0, 0, 0, 0, 0, 0, null);

        label.setLabel(written);

        page.addComponent(label, 0, 0);

        assertNull(ui.stationCaptions().autonomyCaptions().apply(new TileGraph.TileKey(page.getName(), 0, 0)),
            "the square has an autonomy caption, so this is not the case the claim is about");

        Container box = laidOut(page, 30);

        List<String> drawn = new ArrayList<>();

        for (StationCaption one : Components.all(box, StationCaption.class, null)) drawn.add(one.getText());

        assertEquals(drawn.size() == 1 ? drawn.get(0) : String.valueOf(drawn), written,
            "an old Point: label is drawn without its prefix (OB-344)");
    }

    /**
     * How far apart two colors are, plainly.
     *
     * @param one a color
     * @param other another
     * @return the straight-line distance between them in RGB
     */
    private double distance(Color one, Color other)
    {
        int r = one.getRed() - other.getRed();
        int g = one.getGreen() - other.getGreen();
        int b = one.getBlue() - other.getBlue();

        return Math.sqrt(r * r + g * g + b * b);
    }

    /**
     * The four facing arrows are rotations of each other, not two pairs of different shapes (OB-116): a left or right
     * arrow about as tall as an up or down one, not the code points.  SKIPPED where the matched font is not installed,
     * the same condition the code uses.
     *
     * MUTATION: putting U+25BA and U+25C4 back fails the height comparison at better than three to one.
     */
    @Test
    public void testTheFourFacingArrowsAreOneMatchedSet()
    {
        if (!"Segoe UI Symbol".equals(StationCaption.LABEL_FONT))
        {
            throw new SkipException("Segoe UI Symbol is not installed, so the pointers are correct "
                + "here - the arrows only have to match on a machine that can draw the triangles");
        }

        Font font = new Font(StationCaption.LABEL_FONT, Font.PLAIN, 100);

        FontRenderContext frc = new FontRenderContext(null, true, true);

        double up = height(font, frc, StationCaption.ARROW_N);
        double down = height(font, frc, StationCaption.ARROW_S);
        double east = height(font, frc, StationCaption.ARROW_E);
        double west = height(font, frc, StationCaption.ARROW_W);

        assertTrue(up > 1 && down > 1 && east > 1 && west > 1,
            "one of the arrows has no shape at all, which is what an empty box measures as: "
            + up + " " + down + " " + east + " " + west);

        assertEquals(east, west, 0.01, "the left and right arrows are different sizes");
        assertEquals(up, down, 0.01, "the up and down arrows are different sizes");

        // The complaint, as a number: a horizontal arrow half the height of a vertical one; a fifth either way is
        // allowed.
        assertTrue(east > up * 0.8 && east < up * 1.25,
            "the sideways arrow is " + east + " tall against the up arrow's " + up + ", which is the "
            + "mismatch OB-116 was filed for - it reads as too wide for its height");
    }

    /** How tall a string is drawn, ignoring the space the font reserves around it. */
    private double height(Font font, FontRenderContext frc, String text)
    {
        return font.createGlyphVector(frc, text.trim()).getVisualBounds().getHeight();
    }

    /**
     * A square with a train running on it stays below the station captions and the address label over it (OB-117,
     * OB-259): the panel paints every train after all its components (OB-159), and this holds the order a running train
     * leaves.
     *
     * MUTATION: lift the square of a running train again, and this fails.
     */
    @Test
    public void testTheTrainIconDoesNotPaintOutACaption() throws Exception
    {
        JPanel grid = new JPanel(null);

        // THREE captions, so an order among them that changed would show
        StationCaption caption = new StationCaption();
        StationCaption second = new StationCaption();
        StationCaption third = new StationCaption();

        LayoutLabel tile = new LayoutLabel(null, null, 30, null, false);
        JLabel address = new JLabel("86");

        grid.add(caption);
        grid.add(tile);
        grid.add(second);
        grid.add(address);
        grid.add(third);

        grid.setComponentZOrder(caption, 0);
        grid.setComponentZOrder(second, 1);
        grid.setComponentZOrder(third, 2);
        grid.setComponentZOrder(address, 3);

        tile.setAutonomyOverlay(new TileOverlay(TileOverlay.State.IDLE, true, true, null));

        Components.drain(1);

        assertTrue(grid.getComponentZOrder(caption) < grid.getComponentZOrder(tile)
                && grid.getComponentZOrder(second) < grid.getComponentZOrder(tile)
                && grid.getComponentZOrder(third) < grid.getComponentZOrder(tile),
            "a square with a train running on it came in front of a station caption, and a tile is opaque: it paints the"
            + " name out and leaves its own background, the blank white space of OB-117");

        assertTrue(grid.getComponentZOrder(address) < grid.getComponentZOrder(tile), "a square with a train running on it"
            + " came in front of its address label, painting the number out (OB-259)");

        assertTrue(grid.getComponentZOrder(caption) < grid.getComponentZOrder(second)
                && grid.getComponentZOrder(second) < grid.getComponentZOrder(third),
            "the captions are no longer in the order they were built");
    }

    /**
     * An empty caption sits over the middle of its square, not at the left of it (OB-118): the placement shift is
     * NEGATIVE for a caption narrower than its square and must not be clamped to zero.
     *
     * MUTATION: restoring `Math.max(0, (wide - tile) / 2)` and subtracting it fails the dash case while the long-name
     * case still passes.
     */
    @Test
    public void testAnEmptyCaptionIsCentredOnItsSquare()
    {
        int tile = 60;
        int backShift = tile;

        StationCaption caption = new StationCaption();

        caption.setPill(true);
        caption.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, tile / 2));

        caption.setText(LayoutGrid.LAYOUT_STATION_EMPTY);
        caption.setTileGeometry(tile, backShift, 0, 0);

        int dash = caption.getBorder().getBorderInsets(caption).left;

        assertTrue(dash > backShift,
            "an empty caption starts at " + dash + " with its square beginning at " + backShift
            + ", so it is hard against the left edge of the square rather than over the middle of it");

        // And a LONG name still behaves as it did: centered by pulling left, clamped at the cell.
        caption.setText("Hauptbahnhof Nord 12");

        int name = caption.getBorder().getBorderInsets(caption).left;

        assertTrue(name < dash,
            "a caption too wide for its square is placed further right than a narrow one, which is "
            + "backwards - a wide one has to pull LEFT to stay centred");

        assertTrue(name >= 0, "a caption was placed before the start of its own cell");
    }

    /**
     * Captions are left off the track editor and nowhere else (FR-030): three of four combinations must keep them.
     *
     * MUTATION: dropping either half of the condition fails a row of this table.
     */
    @Test
    public void testCaptionsAreHiddenOnlyInTheTrackEditor()
    {
        assertTrue(LayoutGrid.hidesStationCaptions(true, false, false),
            "the track diagram editor still draws station captions over the track being edited, "
            + "which is the window they are most in the way of");

        assertFalse(LayoutGrid.hidesStationCaptions(true, true, false),
            "the AUTONOMY editor lost its captions. That is the window where stations are named, so "
            + "hiding them there removes the thing being worked on");

        assertFalse(LayoutGrid.hidesStationCaptions(false, false, false),
            "the running diagram lost its captions, which is where they say what is standing where");

        assertFalse(LayoutGrid.hidesStationCaptions(false, true, false),
            "a diagram outside any editor lost its captions");

        // And a page left out of autonomy overrides all of the above: it has no Point behind its caption, and neither
        // visibility switch reached it because both walk the registry, where an excluded page's caption is never
        // registered.
        for (boolean inEditor : new boolean[] { true, false })
        {
            for (boolean autonomyMode : new boolean[] { true, false })
            {
                assertTrue(
                    LayoutGrid.hidesStationCaptions(inEditor, autonomyMode, true),
                    "a page excluded from autonomy still draws captions (inEditor=" + inEditor
                    + ", autonomyMode=" + autonomyMode + "). There is no Point behind them and no "
                    + "switch that can reach them");
            }
        }
    }

    /**
     * The caption choice remembers itself and rebuilds the diagram (FR-061): a caption's text is decided when the grid
     * is BUILT, so a control that only repainted would appear to do nothing.
     *
     * MUTATION: dropping the onDiagramChanged call from the listener fails the rebuild assertion; dropping the
     * preference write fails the last one.
     */
    @Test
    public void testTheCaptionChoiceRemembersItselfAndRebuilds() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();

        if (session == null) throw new AssertionError("no autonomy setup in the fixture layout");

        final int[] rebuilds = {0};

        final AutonomyEditorPanel panel = Components.onTheEventThread(
            () -> new AutonomyEditorPanel(session, null, () -> {}));

        panel.setOnDiagramChanged(() -> rebuilds[0]++);

        // WHETHER IT WAS STORED, not what the accessor answers: putting the old value back writes the default, which
        // is not the same as leaving it alone.  The key lives in the panel's own node.
        Preferences viewPrefs = TrainControlUI.getPrefs();

        boolean modeStored = viewPrefs.get("autonomyEditorCaptionMode", null) != null;

        final JComboBox<String> choice = panel.getCaptionChoice();

        final int was = choice.getSelectedIndex();

        // Any option but the current one; Parked rather than None, so the box the drawing code reads changes too.
        final int wanted = was == AutonomyEditorPanel.CAPTIONS_PARKED
            ? AutonomyEditorPanel.CAPTIONS_HOMES
            : AutonomyEditorPanel.CAPTIONS_PARKED;

        Components.run(() -> choice.setSelectedIndex(wanted));

        assertEquals(choice.getSelectedIndex(), wanted,
            "selecting a caption option did not take");

        assertEquals(panel.isShowingParkedTrains(),
            wanted == AutonomyEditorPanel.CAPTIONS_PARKED,
            "the choice did not reach the flag the drawing code reads, so the menu says one thing and"
            + " the captions draw another");

        assertTrue(rebuilds[0] > 0,
            "the choice changed the setting without rebuilding the diagram. A caption's text is"
            + " decided when the grid is built, so it would appear to do nothing at all until"
            + " something else happened to rebuild it");

        final AutonomyEditorPanel again = Components.onTheEventThread(
            () -> new AutonomyEditorPanel(session, null, () -> {}));

        int remembered = again.getCaptionChoice().getSelectedIndex();

        // Put it back before asserting, so a failure here does not leave the operator's setting changed.
        Components.run(() -> choice.setSelectedIndex(was));

        if (!modeStored) viewPrefs.remove("autonomyEditorCaptionMode");

        assertEquals(remembered, wanted,
            "a new editor came up with the old choice, so it is not persisted and has to be set again"
            + " every time the window is opened");
    }

    /**
     * Parked Locs labels only the stations a locomotive is parked at (OB-312).
     *
     * MUTATION: put the placeholder back, or in `LayoutGrid` name the station whatever the tools answer, and this fails.
     */
    @Test
    public void testParkedLocsLabelsOnlyWhereATrainIsParked() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();

        assertNotNull(session, "precondition: no autonomy setup in the fixture layout");

        String pageName = null;

        for (TileGraph.TileKey station : session.captions().getLabelledStationTiles())
        {
            if (pageName == null && session.trains().getLocomotiveNameAt(station) == null) pageName = station.getPage();
        }

        assertNotNull(pageName, "precondition: every captioned station has a locomotive parked at it");

        final LayoutDiagram page = model.getLayout(pageName);

        Preferences viewPrefs = TrainControlUI.getPrefs();

        final boolean modeStored = viewPrefs.get("autonomyEditorCaptionMode", null) != null;

        final LayoutEditor editor = aSettledEditorOn(page);
        final JComboBox<String> choice = AutonomyEditorPanel.of(editor).getCaptionChoice();
        final int was = choice.getSelectedIndex();

        try
        {
            Components.run(() -> choice.setSelectedIndex(AutonomyEditorPanel.CAPTIONS_PARKED));

            settleTheEditor();

            final List<String> drawn = new ArrayList<>();

            for (StationCaption pill : Components.all(editor.getContentPane(), StationCaption.class,
                StationCaption::isPill))
            {
                drawn.add(pill.getText());
            }

            assertFalse(drawn.isEmpty(), "precondition: the editor drew no station labels at all");
            assertFalse(drawn.contains(LayoutGrid.LAYOUT_STATION_EMPTY), "Parked Locs labels a station"
                + " with no locomotive parked at it (OB-312): " + drawn);

            for (TileGraph.TileKey station : session.captions().getLabelledStationTiles())
            {
                assertFalse(drawn.contains(ui.autonomyStationNameAt(station)), "Parked Locs names a station: " + drawn);
            }
        }
        finally
        {
            Components.run(() -> choice.setSelectedIndex(was));

            if (!modeStored) viewPrefs.remove("autonomyEditorCaptionMode");

            FrozenEditor.dispose(editor);
        }
    }

    /**
     * The Track Directions box is as wide as the Station Labels box in every language, and its widest item does not
     * widen the editor (OB-368).
     *
     * MUTATION: dropping the `choice.setMaximumSize` line in LayoutEditor fails the width assertion.
     */
    @Test
    public void testTheDirectionsBoxKeepsTheLabelsBoxWidthInEveryLanguage() throws Exception
    {
        final Locale was = Locale.getDefault();

        try
        {
            final EditorWidths english = editorWidths(new Locale("en"));
            final EditorWidths danish = editorWidths(new Locale("da"));

            assertEquals(english.directions, english.labels, "precondition: the two boxes differ in English");
            assertEquals(danish.directions, danish.labels,
                "the Track Directions box is not as wide as the Station Labels"
                + " box above it in Danish, so its widest phrase stretches the column");
            assertEquals(danish.window, english.window, "the editor window is wider in Danish than in English");
            assertTrue(danish.list > danish.directions, "the opened popup's list is no wider than the box, so a long"
                + " phrase cannot be read in full");
        }
        finally
        {
            useLanguage(was);
        }
    }

    /** Presses the Medium pop-up button and returns the window it opens, or fails with the message. */
    private static LayoutPopupWindow openedByTheMediumButton(String notOpened) throws Exception
    {
        Set<Window> before = new HashSet<>(Arrays.asList(Window.getWindows()));

        Components.press(MainWindow.part(ui, "mediumButton"));

        return PageWindow.opened(before, notOpened);
    }

    /** A diagram container of the side on white, laid out by hand. */
    private static JPanel aWhiteDiagramContainer(int side)
    {
        JPanel grid = aDiagramContainer(side);

        grid.setBackground(Color.WHITE);

        return grid;
    }

    /** The container the grid itself builds its squares in, of the side, laid out by hand. */
    private static JPanel aDiagramContainer(int side)
    {
        JPanel grid = LayoutGrid.newDiagramContainer();

        grid.setLayout(null);
        grid.setSize(side, side);

        return grid;
    }

    /** Switches the default locale and the program's language to the locale. */
    private static void useLanguage(Locale locale)
    {
        Locale.setDefault(locale);
        I18n.setLocale(locale);
    }

    /** The page of the first captioned station of the fixture's autonomy setup. */
    private LayoutDiagram theFirstStationsPage()
    {
        final AutonomySession session = ui.getAutonomySession();

        assertNotNull(session, "precondition: no autonomy setup in the fixture layout");

        String pageName = null;

        for (TileGraph.TileKey station : session.captions().getLabelledStationTiles())
        {
            if (pageName == null) pageName = station.getPage();
        }

        assertNotNull(pageName, "precondition: no station in the fixture layout");

        return model.getLayout(pageName);
    }

    /** The autonomy editor's widths in a language. */
    private EditorWidths editorWidths(Locale locale) throws Exception
    {
        useLanguage(locale);

        final LayoutEditor editor = aSettledEditorOn(theFirstStationsPage());

        try
        {
            return Components.onTheEventThread(() -> new EditorWidths(editor));
        }
        finally
        {
            FrozenEditor.dispose(editor);
        }
    }

    /** How wide the packed editor window is, its two boxes, and the list the Track Directions box opens. */
    private static final class EditorWidths
    {
        private final int labels;
        private final int directions;
        private final int window;
        private final int list;

        private EditorWidths(LayoutEditor editor)
        {
            editor.pack();
            editor.validate();

            AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);
            JComboBox<String> box = panel.getShowDirections();

            labels = panel.getCaptionChoice().getWidth();
            directions = box.getWidth();
            window = editor.getWidth();

            box.showPopup();

            try
            {
                BasicComboPopup popup = (BasicComboPopup) box.getAccessibleContext().getAccessibleChild(0);

                popup.validate();

                // The list's own width follows its widest phrase; the user sees the window it scrolls in
                list = popup.getList().getParent().getWidth();
            }
            finally
            {
                box.hidePopup();
            }
        }
    }

    /**
     * The editor's right column is as wide as its dropdowns in English and Danish: both boxes, Save, Cancel and the
     * tool buttons share one left and one right edge (OB-375).
     *
     * MUTATION: dropping `choice.setMinimumSize` in LayoutEditor widens Save and Cancel past the boxes in Danish.
     */
    @Test
    public void testTheRightColumnIsAsWideAsItsDropdowns() throws Exception
    {
        inEnglishAndDanish((language, column) ->
        {
            Rectangle labels = column.places.get("Station Labels");

            assertTrue(column.places.size() >= 6,
                "precondition: the column holds the two boxes, Save, Cancel and the tool"
                + " buttons, found " + column.places.keySet() + " in " + language);

            for (Map.Entry<String, Rectangle> control : column.places.entrySet())
            {
                Rectangle r = control.getValue();

                assertEquals(r.x, labels.x, control.getKey() + " starts at " + r.x + ", not at the Station Labels"
                    + " box's left edge " + labels.x + ", in " + language + ": " + column.places);
                assertEquals(r.x + r.width, labels.x + labels.width, control.getKey() + " ends at "
                    + (r.x + r.width) + ", not at the Station Labels box's right edge " + (labels.x + labels.width)
                    + ", in " + language + ", so the column is wider than its dropdowns: " + column.places);
            }
        });
    }

    /**
     * The tool buttons and Save and Cancel read in full in English and in Danish: none is narrower than its text needs
     * (OB-377).
     *
     * MUTATION: put `autosetup.ui.toolWhy` in messages_da.properties back to "Hvorfor kører det ikke?": red in
     * Danish.
     */
    @Test
    public void testTheRightColumnsButtonsReadInFull() throws Exception
    {
        inEnglishAndDanish((language, column) ->
        {
            assertTrue(column.needs.size() >= 4, "precondition: Save, Cancel and the tool buttons were not found in "
                + language + ": " + column.needs.keySet());

            for (Map.Entry<String, Integer> button : column.needs.entrySet())
            {
                int has = column.places.get(button.getKey()).width;

                assertTrue(button.getValue() <= has, "\"" + button.getKey() + "\" needs " + button.getValue()
                    + " pixels and has " + has + " in " + language + ", so it is cut short with \"...\"");
            }
        });
    }

    /**
     * The right column ends where its widest text ends, in English and Danish, plus {@code TEXT_ALLOWANCE} (MT-825);
     * the dropdowns' phrases do not count.
     *
     * MUTATION: pin the column in `LayoutEditor.setAutonomyMode` to 150 pixels again: red, English needs 144.
     */
    @Test
    public void testTheRightColumnEndsWhereItsTextEnds() throws Exception
    {
        inEnglishAndDanish((language, column) ->
        {
            assertTrue(column.texts.size() >= 12, "precondition: the column's headings, check boxes, radio buttons and"
                + " buttons were not found in " + language + ": " + column.texts.keySet());

            int widest = Collections.max(column.texts.values());
            int width = column.places.get("Station Labels").width;

            assertTrue(width <= widest + TEXT_ALLOWANCE, "the right column is " + width + " pixels wide in "
                + language + " and its widest text needs " + widest + ", so it runs past its words: " + column.texts);
        });
    }

    /** How far past its widest text the right column may run: a border's rounding, not a gap anyone sees. */
    private static final int TEXT_ALLOWANCE = 4;

    /** Opens the autonomy editor in each language and makes the claim of its right column; the language is put back. */
    private void inEnglishAndDanish(ColumnClaim claim) throws Exception
    {
        final Locale was = Locale.getDefault();

        try
        {
            for (String language : new String[] {"en", "da"})
            {
                useLanguage(new Locale(language));

                LayoutEditor editor = aSettledEditorOn(theFirstStationsPage());
                RightColumn column;

                try
                {
                    column = Components.onTheEventThread(() -> new RightColumn(editor));
                }
                finally
                {
                    FrozenEditor.dispose(editor);
                }

                claim.of(language, column);
            }
        }
        finally
        {
            useLanguage(was);
        }
    }

    private interface ColumnClaim
    {
        void of(String language, RightColumn column);
    }

    /** What stands in the packed editor's right column, by what each thing says. */
    private static final class RightColumn
    {
        /** Where the two dropdowns, Save, Cancel and the tool buttons are in the window. */
        private final Map<String, Rectangle> places = new LinkedHashMap<>();

        /** How wide each button has to be for its text. */
        private final Map<String, Integer> needs = new LinkedHashMap<>();

        /** How wide each heading, box and button has to be for its text. */
        private final Map<String, Integer> texts = new LinkedHashMap<>();

        private final Container pane;

        private RightColumn(LayoutEditor editor)
        {
            editor.pack();
            editor.validate();

            pane = editor.getContentPane();

            AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);
            Container column = panel.getCaptionChoice().getParent();
            Container form = column.getParent();

            places.put("Station Labels", inPane(panel.getCaptionChoice()));
            places.put("Track Directions", inPane(panel.getShowDirections()));

            // Save and Cancel: the visible push buttons of the form that holds the boxes' column
            for (Component c : form.getComponents())
            {
                if (c instanceof JButton && c.isVisible()) add((JButton) c);
            }

            addTheToolButtonsIn(panel);

            for (Component c : form.getComponents())
            {
                if (c.getX() >= column.getX() - 2) addTheTextsIn(c);
            }
        }

        private Rectangle inPane(Component c)
        {
            return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), pane);
        }

        private void add(AbstractButton button)
        {
            places.put(button.getText(), inPane(button));
            needs.put(button.getText(), button.getMinimumSize().width);
        }

        private void addTheToolButtonsIn(Container in)
        {
            for (Component c : in.getComponents())
            {
                if (!c.isVisible()) continue;

                if (c instanceof JButton || c.getClass() == JToggleButton.class) add((AbstractButton) c);
                else if (c instanceof Container && !(c instanceof JComboBox)) addTheToolButtonsIn((Container) c);
            }
        }

        private void addTheTextsIn(Component c)
        {
            if (!c.isVisible() || c instanceof JComboBox) return;

            String text = c instanceof AbstractButton ? ((AbstractButton) c).getText()
                : c instanceof JLabel ? ((JLabel) c).getText() : null;

            if (text != null && !text.isEmpty()) texts.put(text, c.getMinimumSize().width);
            else if (c instanceof Container && !(c instanceof JScrollPane))
            {
                for (Component child : ((Container) c).getComponents()) addTheTextsIn(child);
            }
        }
    }

    /** The page's autonomy editor, once its posted builds and its tiles have finished. */
    private static LayoutEditor aSettledEditorOn(LayoutDiagram page) throws Exception
    {
        LayoutEditor editor = FrozenEditor.editorOn(model, ui, ui.getAutonomySession(), page.getName());

        settleTheEditor();

        return editor;
    }

    private static void settleTheEditor() throws Exception
    {
        Components.drain(10);
        Rendered.tilesSettled(ui);
        Thread.sleep(500);
        Components.drain(10);
    }

    /**
     * A caption may move itself, nothing else (OB-115): the text labels' vertical alignment must not drift when a
     * caption becomes a pill.  Changes only the caption's TEXT and insists nothing else moved a pixel, no golden file.
     *
     * MUTATION: anchoring captions BASELINE_LEADING again.
     */
    @Test
    public void testACaptionNeverMovesAnythingElse() throws Exception
    {
        List<String> pages = model.getLayoutList();

        assertFalse(pages.isEmpty(), "no pages - is test/test_layout present?");

        Container box = null;
        StationCaption caption = null;

        // The first page that has a caption on it: a page with none cannot fail this.
        for (String name : pages)
        {
            if (caption != null) break;

            box = laidOut(model.getLayout(name), 30);
            caption = Components.find(box, StationCaption.class, StationCaption::isPill);
        }

        assertNotNull(caption,
            "no page in the fixture layout draws a station caption, so this test is not exercising "
            + "the thing it is about");

        Map<Component, Rectangle> was = new LinkedHashMap<>();

        for (Component one : box.getComponents())
        {
            if (!(one instanceof StationCaption && ((StationCaption) one).isPill())) was.put(one, one.getBounds());
        }

        assertTrue(was.size() > 10, "only " + was.size() + " components to watch, which is too few "
            + "for this page to be the diagram it is meant to be");

        // The dash becomes a train and the caption gets wide, and TALLER, which is the half that matters: OB-115 was a
        // caption whose HEIGHT changed, and with a baseline anchor a height is a vote on where the row sits.  Widening
        // alone passes with the old anchor, so the font changes too.
        final StationCaption changing = caption;
        final Container laid = box;

        Components.run(() ->
        {
            changing.setText("065 001-0 \u25BA");
            changing.setFont(changing.getFont().deriveFont(
                changing.getFont().getSize2D() * 2f));

            laid.doLayout();
            laid.doLayout();
        });

        int moved = 0;

        StringBuilder detail = new StringBuilder();

        for (Map.Entry<Component, Rectangle> one : was.entrySet())
        {
            if (one.getKey().getBounds().equals(one.getValue())) continue;

            moved++;

            if (moved <= 5)
            {
                String text = one.getKey() instanceof JLabel ? ((JLabel) one.getKey()).getText() : "(a tile)";

                detail.append("\n  ").append(text).append(": ").append(one.getValue())
                    .append(" -> ").append(one.getKey().getBounds());
            }
        }

        assertEquals(moved, 0,
            "putting a train's name on one caption moved " + moved + " other things on the diagram. "
            + "A caption is drawn on top of a railway somebody has arranged; it does not get to "
            + "rearrange it." + detail);
    }

    /**
     * Changing what trains may do at a station leaves its caption where it is (OB-310): both Station Settings boxes go
     * through `setUsage`, which places a caption only where the station has none.
     *
     * MUTATION: dropping the "has none" test from `AutonomyEditorPanel.captionIfNone` fails both halves.
     */
    @Test
    public void testChangingWhatTrainsMayDoLeavesTheCaptionWhereItIs() throws Exception
    {
        final AutonomySession session = ui.getAutonomySession();

        assertNotNull(session, "no autonomy session over the fixture layout");

        final String neither = "both boxes off";
        final String stop = "both boxes on";

        final JSONObject asItWas = session.edits().snapshotSetup();

        List<String> moved = new ArrayList<>();
        List<String> said = new ArrayList<>();

        int stations = 0;

        TileGraph.TileKey onEnd = null;
        TileGraph.TileKey onEndCaption = null;

        for (TileGraph.TileKey station : session.captions().getLabelledStationTiles())
        {
            if (onEnd != null || !session.getStore().isStation(station)) continue;

            LayoutDiagram page = model.getLayout(station.getPage());

            for (TileGraph.TileKey where : session.captions().captionsFor(station))
            {
                if (page != null && !where.equals(station) && LayoutGrid.runsNorthSouth(
                    page.getComponent(where.getX(), where.getY())))
                {
                    onEnd = station;
                    onEndCaption = where;
                }
            }
        }

        assertNotNull(onEnd, "precondition: no station in the fixture is captioned beside itself on north-south rails,"
            + " which is the shape of TopMainR1");

        String drawnFirst = drawnOnEnd(onEnd);

        assertEquals(drawnFirst, "on end", "precondition: " + onEnd + "'s caption on " + onEndCaption + " is not drawn"
            + " on end to begin with");

        String drawnShut = null;

        try
        {
            for (TileGraph.TileKey station
                : new ArrayList<>(session.captions().getLabelledStationTiles()))
            {
                String name = session.getStore().getPointName(station);

                if (!session.getStore().isStation(station) || name == null || name.trim().isEmpty()) continue;

                stations++;

                final Set<TileGraph.TileKey> was = new LinkedHashSet<>(session.captions().captionsFor(station));

                choose(station, false, said);

                if (!session.captions().captionsFor(station).equals(was))
                {
                    moved.add(name + ": " + was + " -> " + session.captions().captionsFor(station) + " at " + neither);
                }

                if (station.equals(onEnd)) drawnShut = drawnOnEnd(station);

                choose(station, true, said);

                if (!session.captions().captionsFor(station).equals(was))
                {
                    moved.add(name + ": " + was + " -> " + session.captions().captionsFor(station) + " at " + stop);
                }
            }
        }
        finally
        {
            session.edits().restoreSetup(asItWas);
        }

        assertTrue(stations > 5, "precondition: only " + stations + " named stations with a caption in the fixture");

        assertEquals(said, new ArrayList<String>(), "choosing under Station put up a dialog");

        assertEquals(drawnShut, "on end", onEnd + "'s caption is not drawn on end once it is set to " + neither
            + " (OB-310)");

        assertEquals(moved, new ArrayList<String>(), "changing what trains may do at a station moved its"
            + " caption to another square - so a name drawn on end beside north-south rails lies flat on the next"
            + " square, and goes back on the next change (OB-310)");
    }

    /**
     * Sets both boxes of Station Settings, opened from a square's right-click menu as the track diagram builds it.
     *
     * @param station the square
     * @param open the boxes' state
     * @param said the text of any dialog that came up, which is closed
     */
    private void choose(final TileGraph.TileKey station, final boolean open,
        final List<String> said) throws Exception
    {
        final String[] missing = new String[1];

        final Runnable click = () ->
        {
            JPopupMenu menu = ui.buildAutonomyTileMenu(station);

            AbstractButton opens = menu == null ? null : Components.withText(menu,
                I18n.t("autosetup.ui.menuStationSettings"));

            if (opens == null)
            {
                missing[0] = "no Station Settings for " + station;

                return;
            }

            opens.doClick();

            StationSettingsWindow window = StationDoors.showing(StationSettingsWindow.class);

            for (String box : open ? new String[] {"station.stops", "station.runsThrough"}
                : new String[] {"station.runsThrough", "station.stops"})
            {
                AbstractButton each = StationDoors.part(window, box, AbstractButton.class);

                if (each.isSelected() != open) each.doClick();
            }

            StationDoors.part(window, "station.close", AbstractButton.class).doClick();
        };

        final AtomicBoolean done = new AtomicBoolean();

        Thread closer = new Thread(() ->
        {
            while (!done.get())
            {
                try
                {
                    Thread.sleep(200);
                }
                catch (InterruptedException e)
                {
                    return;
                }

                for (Window w : Window.getWindows())
                {
                    if (w instanceof JDialog && w.isShowing()
                        && !(w instanceof StationSettingsWindow))
                    {
                        said.add(String.valueOf(((JDialog) w).getTitle()));

                        SwingUtilities.invokeLater(w::dispose);
                    }
                }
            }
        }, "OB-310 dialog closer");

        closer.setDaemon(true);
        closer.start();

        try
        {
            Components.run(click::run);
        }
        finally
        {
            done.set(true);
        }

        assertNull(missing[0], missing[0]);
    }

    /**
     * How a station's caption is drawn on a freshly built grid of its page.
     *
     * @param station the square
     * @return "on end", "flat", or what was found instead
     */
    private String drawnOnEnd(TileGraph.TileKey station) throws Exception
    {
        List<String> found = new ArrayList<>();

        for (StationCaption one : Components.all(laidOut(model.getLayout(station.getPage()), 30), StationCaption.class,
            ui.getLayoutStations(station)::contains))
        {
            found.add(one.isRotated() ? "on end" : "flat");
        }

        return found.size() == 1 ? found.get(0) : String.valueOf(found);
    }

    /**
     * A grid for one page, built and laid out, with its tile images waited for: a tile's preferred size depends on
     * whether its icon has arrived, so an unwaited grid measures differently every time.
     */
    private static Container laidOut(final LayoutDiagram page, final int size) throws Exception
    {
        final Container box = Rendered.grid(page, size, new JPanel(), null, ui).getContainer();

        assertTrue(Rendered.tilesSettled(ui),
            "the tiles never finished decoding, so the bounds below are of a half-built grid");

        Components.run(() ->
        {
            box.setSize(box.getPreferredSize());
            box.doLayout();
            box.doLayout();
        });

        return box;
    }

    /**
     * A caption sits clear of its rail at every tile size, but not so far that it stops reading as that track's label.
     *
     * MUTATION: returning a fixed pixel count from captionOffset fails this at every size but one; dropping the nudge
     * fails the first assertion at 20px.
     */
    @Test
    public void testACaptionSitsRightAtEveryTileSize()
    {
        for (int tile : new int[] { 20, 30, 40, 60, 80 })
        {
            int line = Math.round(tile * 0.6f);

            int rail = tile / 2;

            int offset = StationCaption.captionOffset(tile, line);

            // PAST the rail, so the caption is beside the track rather than on it.
            assertTrue(offset > rail,
                "at " + tile + "px a caption starts at " + offset + " and the rail is at " + rail
                + ", so it is drawn over the track it names rather than beside it");

            // And not so far past that it has left its own square behind.  A cap, not a restatement of the offset: a
            // test computing the code's own expression agrees with it by construction.
            assertTrue(offset <= tile + line,
                "at " + tile + "px a caption starts " + offset + " past its square's edge, which is "
                + "far enough from the tile it belongs to that it reads as a label for the next one");

            assertTrue(offset >= 0,
                "at " + tile + "px a caption is pushed off the leading edge of its own square");
        }

        // And the degenerate case: a caption whose font has not been set yet asks this.
        assertEquals(StationCaption.captionOffset(40, 0), 0,
            "a caption with no line height is given an offset, which is an opinion about a label "
            + "whose size is not known yet");
    }

    /**
     * The four arrows a caption can end in can all be drawn in the caption font.  It asks StationCaption for both
     * halves: a test naming its own font watches something other than the code.
     *
     * MUTATION: setting either arrow constant to a codepoint LABEL_FONT cannot draw.
     */
    @Test
    public void testCaptionArrowsCanBeDrawn()
    {
        Font font = new Font(StationCaption.LABEL_FONT, Font.PLAIN, 20);

        String[] arrows = {
            StationCaption.ARROW_N,
            StationCaption.ARROW_S,
            StationCaption.ARROW_E,
            StationCaption.ARROW_W
        };

        for (String arrow : arrows)
        {
            assertTrue(font.canDisplay(arrow.codePointAt(0)),
                "the caption font " + StationCaption.LABEL_FONT + " has no glyph "
                + "for U+" + Integer.toHexString(arrow.codePointAt(0)) + ", so every train facing that "
                + "way draws a tofu box on the diagram");
        }
    }

    /**
     * A rotated caption's arrow still points where the train is going: the GLYPH is chosen for where it ends up.
     * Decided by painting and reading the ink (a triangle pointing up has its widest row at the BOTTOM).
     *
     * MUTATION: cycling the arrows the other way, or not rotating them at all, fails both halves.
     */
    @Test
    public void testARotatedArrowStillPointsWhereTheTrainIsGoing() throws Exception
    {
        int up = widestInkRow(StationCaption.ARROW_N);
        int down = widestInkRow(StationCaption.ARROW_S);

        // 0 is the top of the ink, 100 the bottom.
        assertTrue(up > 55,
            "a caption meaning NORTH draws an arrow whose widest part is " + up + "% down its ink, so "
            + "it is not a triangle pointing up - the rotation has been applied to the arrow the "
            + "wrong way round, or not at all, and every train on a vertical track now appears to be "
            + "running the other way");

        assertTrue(down < 45,
            "a caption meaning SOUTH draws an arrow whose widest part is " + down + "% down its ink, "
            + "so it is not a triangle pointing down");

        assertTrue(up > down,
            "north and south draw the same arrow once rotated, so the caption says nothing about "
            + "which way the train is going");
    }

    /**
     * A rotated caption is stood on end and takes the mouse only where it is drawn: painting, sizing and hit-testing
     * all ask `pillBounds`, or a rotated caption eats the click on the square above.
     *
     * MUTATION: having `contains` fall back to `super.contains` fails the last assertion; returning the flat preferred
     * size when rotated fails the first.
     */
    @Test
    public void testARotatedCaptionStandsOnEnd() throws Exception
    {
        StationCaption pill = onEnd("Ostbahnhof");

        Dimension size = pill.getPreferredSize();

        assertTrue(size.height > size.width,
            "a rotated caption asks for a box " + size.width + " by " + size.height + ", which is "
            + "wider than it is tall - it is being measured along its text as though it were flat, "
            + "and will draw itself straight out of the bottom of the room it was given");

        StationCaption flat = new StationCaption();

        flat.setPill(true);
        flat.setFont(pill.getFont());
        flat.setText("Ostbahnhof");

        Dimension across = flat.getPreferredSize();

        assertTrue(across.width > across.height,
            "a caption that was NOT rotated is taller than it is wide, so the rotation is being "
            + "applied to every caption rather than to the ones on north-south track");

        // The pill is one line THICK, wherever the insets put it: a point well past that is the diagram's.
        int left = pill.getInsets().left;

        assertTrue(pill.contains(left + pill.lineHeight() / 2, pill.getInsets().top + 5),
            "the middle of the drawn pill does not take the mouse, so a caption cannot be clicked");

        assertFalse(pill.contains(left + pill.lineHeight() + 8, pill.getInsets().top + 5),
            "a rotated caption takes the mouse well past the pill it draws, on track that belongs to "
            + "the diagram underneath - which is how a switch stops throwing when it is clicked");
    }

    /**
     * A rotated caption carrying one arrow, painted.
     *
     * @param arrow the direction the caption means
     * @return where the widest row of ink falls, 0 at the top of the ink and 100 at the bottom
     */
    private static int widestInkRow(String arrow)
    {
        StationCaption pill = onEnd(arrow);

        pill.setSize(pill.getPreferredSize());

        BufferedImage image = painted(null, pill);

        // The TEXT, which is white on a navy pill, not the pill itself.
        IntPredicate text = argb -> alpha(argb) > 200 && isWhite(argb);
        Rectangle ink = Pixels.bounds(image, text);

        assertTrue(ink != null && ink.height > 1,
            "nothing was drawn for " + arrow + " at all, so this measures an empty picture");

        int widest = 0;
        int most = 0;

        for (int row = 0; row < ink.height; row++)
        {
            int here = Pixels.count(image.getSubimage(0, ink.y + row, image.getWidth(), 1), text);

            if (here > most)
            {
                widest = row;
                most = here;
            }
        }

        return widest * 100 / (ink.height - 1);
    }

    /** A caption stood on end, colored so its text can be told from its pill. */
    private static StationCaption onEnd(String text)
    {
        StationCaption pill = new StationCaption();

        pill.setPill(true);
        pill.setRotated(true);
        pill.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, 24));
        pill.setBackground(StationCaption.PILL);
        pill.setForeground(Color.WHITE);
        pill.setText(text);
        pill.setTileGeometry(60, 0, 60, StationCaption.captionOffset(60, pill.lineHeight()));

        return pill;
    }

    /** A pill with black writing in a square of this size as the grid places it, flat or on end, as big as it asks. */
    private static StationCaption aPill(String text, float points, Color fill, int tile, boolean onEnd)
    {
        StationCaption pill = new StationCaption();

        pill.setPill(true);
        pill.setRotated(onEnd);
        pill.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, 1).deriveFont(points));
        pill.setBackground(fill);
        pill.setForeground(Color.BLACK);
        pill.setText(text);
        pill.setTileGeometry(tile, 0, 0, StationCaption.captionOffset(tile, pill.lineHeight()));
        pill.setSize(pill.getPreferredSize());

        return pill;
    }

    /** The size of the grid's own captions in a square of this size. */
    private static float gridPoints(int tile)
    {
        return tile / 2 * StationCaption.FONT_SCALE;
    }

    /** A component as it paints at the size it has. */
    private static BufferedImage painted(Color background, Component what)
    {
        return Pixels.on(background, what, what.getWidth(), what.getHeight());
    }

    /** A pill as a screen of this scale paints it, with a pixel or two to spare. */
    private static BufferedImage paintedAtScale(Color background, StationCaption pill, double scale)
    {
        return Pixels.on(background, (int) Math.ceil(pill.getWidth() * scale) + 2,
            (int) Math.ceil(pill.getHeight() * scale) + 2, g ->
            {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.scale(scale, scale);
                g.setClip(0, 0, pill.getWidth(), pill.getHeight());
                pill.paint(g);
            });
    }

    /**
     * A caption is an oval, not a rectangle of color (FR-028): the label stays TRANSPARENT, or the rounded shape is
     * drawn inside a square of the same color.  The corner is the assertion.
     *
     * MUTATION: setting the label opaque, or filling a rectangle instead of a round one.
     */
    @Test
    public void testACaptionIsAnOval() throws Exception
    {
        StationCaption pill = new StationCaption();

        pill.setPill(true);
        pill.setFont(new Font("Segoe UI", Font.PLAIN, 20));
        pill.setText("EN57-203");
        pill.setBackground(StationCaption.PILL_AT_REST);
        pill.setForeground(Color.WHITE);

        pill.setSize(pill.getPreferredSize());

        BufferedImage image = painted(null, pill);

        assertEquals(alpha(image.getRGB(0, 0)), 0,
            "the top left corner is painted, so the caption is a rectangle with rounded ends drawn "
            + "inside it rather than an oval - which is what a JLabel does when it is left opaque");

        assertTrue(alpha(image.getRGB(image.getWidth() / 2, image.getHeight() / 2)) > 0,
            "nothing is painted in the middle of the caption, so there is no pill at all");

        assertFalse(pill.isOpaque(),
            "the caption is opaque, so Swing fills its rectangle before the pill is drawn - the "
            + "corner check above only passes today because the fill happens to be transparent");
    }

    /**
     * Which way the rails run, for the square a caption lands on (FR-028), decided from the tile's geometry; not
     * asserting WHICH orientation is which (the rotation convention is the layout format's).
     *
     * MUTATION: making runsNorthSouth return a constant.
     */
    @Test
    public void testACaptionKnowsWhichWayTheRailsRun() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("orientation", 4, 4, null, null);

        Diagrams.straight(page, 1, 1);

        Diagrams.straight(page, 2, 2, 1);

        boolean flat = LayoutGrid.runsNorthSouth(page.getComponent(1, 1));
        boolean turned = LayoutGrid.runsNorthSouth(page.getComponent(2, 2));

        assertNotEquals(flat, turned,
            "a straight rail and the same rail turned a quarter are given the same answer, so the "
            + "caption lands in the same place on both - and one of those two is wrong");

        assertFalse(LayoutGrid.runsNorthSouth(null),
            "a square with nothing on it is reported as running north to south, which is an opinion "
            + "about a square that has no rails at all");
    }

    /**
     * A sensor's caption knows which way its rails run whatever the sensor was reporting when the layout was saved
     * (OB-263): the state a Central Station saves for a sensor tile is whether a train stood on it, and state 1 found
     * no ports at all, so a vertical station saved occupied lay flat.
     *
     * MUTATION: ask the port table with the sensor's saved state again, and this fails.
     */
    @Test
    public void testASensorSavedOccupiedKnowsWhichWayItsRailsRun() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("occupied", 4, 4, null, null);

        LayoutDiagramComponent.componentType sensor = LayoutDiagramComponent.componentType.FEEDBACK;

        for (int o = 0; o < 2; o++)
        {
            for (int state = 0; state < 2; state++)
            {
                page.addComponent(sensor, o, state, o, state, 0, 0, Accessory.accessoryDecoderType.MM2, null);
            }
        }

        boolean flatFree = LayoutGrid.runsNorthSouth(page.getComponent(0, 0));
        boolean turnedFree = LayoutGrid.runsNorthSouth(page.getComponent(1, 0));

        assertNotEquals(flatFree, turnedFree, "precondition: a free sensor and the same sensor turned a quarter are given"
            + " the same answer, so this cannot tell the two apart");

        assertEquals(LayoutGrid.runsNorthSouth(page.getComponent(0, 1)), flatFree, "a sensor saved"
            + " occupied is said to run a different way from the same sensor saved free (OB-263)");

        assertEquals(LayoutGrid.runsNorthSouth(page.getComponent(1, 1)), turnedFree, "a turned"
            + " sensor saved occupied is said to run a different way from the same sensor saved free, so its station's"
            + " caption lies flat (OB-263)");
    }

    /**
     * The autonomy menu for a square opens with that square's name, disabled (OB-112): the FIRST component, since a
     * heading not at the top is not a heading.
     *
     * MUTATION: removing the `title` call from buildTileMenu.
     */
    @Test
    public void testTheAutonomyMenuOpensWithTheSquaresName() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();

        if (session == null || session.getReducer() == null)
        {
            throw new AssertionError("the fixture layout has no autonomy setup loaded");
        }

        TileGraph.TileKey point = null;
        String expectedName = null;

        for (TileGraph.TileKey tile
            : session.getReducer().getPoints().keySet())
        {
            String name = session.getStore().getPointName(tile);

            if (name != null && !name.trim().isEmpty())
            {
                point = tile;
                expectedName = name.trim();
                break;
            }
        }

        assertNotNull(point, "no named point in the fixture, so there is nothing to head a menu with");

        final TileGraph.TileKey square = point;
        final JPopupMenu menu = Components.onTheEventThread(() -> ui.buildAutonomyTileMenu(square));

        assertNotNull(menu, "no menu at all for a named point");
        assertTrue(menu.getComponentCount() > 0, "the menu came out empty");

        Component first = menu.getComponent(0);

        assertTrue(first instanceof JMenuItem,
            "the first thing on the menu is a " + first.getClass().getSimpleName()
            + ", not an item - so whatever heads this menu, it is not a heading");

        JMenuItem heading = (JMenuItem) first;

        assertFalse(heading.isEnabled(),
            "the first item on the menu is live, so it is a command and not a name. A heading has to "
            + "be unclickable or it is one more thing to press by accident");

        // Compared against the name read independently above, not against stations().describeTile(square): both sides
        // would come from the method under test, so a broken describeTile would move with the heading and still match.
        assertEquals(heading.getText(), expectedName,
            "the menu does not open with the name of the square it is about. That is OB-112, and it "
            + "is the assertion that says whether the fault is in this code or in the build that was "
            + "running when it was reported");

        // And the shape tidy() is otherwise there for (OB-054): a menu of independent blocks, each leaving its divider
        // behind when it has nothing to offer, reads "a heading, a divider, nothing at all, another divider".
        Component last = menu.getComponent(menu.getComponentCount() - 1);

        assertFalse(menu.getComponent(0) instanceof JSeparator,
            "the menu starts with a divider, which has nothing above it to separate");

        assertFalse(last instanceof JSeparator, "the menu ends with a divider, which has nothing below it to separate");

        for (int at = 1; at < menu.getComponentCount(); at++)
        {
            boolean two = menu.getComponent(at) instanceof JSeparator
                && menu.getComponent(at - 1) instanceof JSeparator;

            assertFalse(two, "two dividers in a row at item " + at + " - an empty band between two "
                + "lines, which is the shape a section with nothing to offer leaves behind");
        }
    }

    /**
     * A diagram already drawn is not taken away 120ms later either (MT-273): a rebuild at the SAME tile size is all
     * cache hits, at a DIFFERENT size (part of the cache key) it is an arrival.  The second half is the control.
     *
     * MUTATION: remove the `sameSizeRebuild` early return and the first assertion fails; make it unconditional on
     * `replacing` and the control fails.
     */
    @Test
    public void testARebuiltDiagramIsNotTakenAwayAMomentLater() throws Exception
    {
        final LayoutDiagram layout = model.getLayout(model.getLayoutList().get(0));

        final JPanel panel = new JPanel();

        Rendered.grid(layout, 30, panel, null, ui);

        assertTrue(Rendered.tilesSettled(ui),
            "the tiles never finished decoding, so nothing below is a check");

        // Held open for both halves, as a placement does with one tile of a type not yet drawn: it keeps the timer
        // armed.
        ui.tileDecodeStarted();

        final boolean[] sameSize = {false};
        final int[] sameSizeChildren = {0};
        final boolean[] newSize = {true};

        try
        {
            final LayoutGrid built = Rendered.grid(layout, 30, panel, null, ui);

            // PAST THE GRACE TIMER, which is the whole point: the assertion above reads visibility in the same pass
            // that built the grid, and cannot see this.
            Thread.sleep(400);

            Components.run(() ->
            {
                sameSize[0] = built.getContainer().isVisible();
                sameSizeChildren[0] = panel.getComponentCount();
            });

            // THE CONTROL: a different size IS an arrival and must still be held back; else "never hide anything"
            // passes.
            final JPanel resized = new JPanel();

            Rendered.grid(layout, 30, resized, null, ui);

            final LayoutGrid bigger = Rendered.grid(layout, 37, resized, null, ui);

            Thread.sleep(400);

            Components.run(() -> newSize[0] = bigger.getContainer().isVisible());
        }
        finally
        {
            ui.tileDecodeFinished();
        }

        assertTrue(sameSize[0],
            "a rebuild at the same tile size was taken off the screen 120ms after it went up.  "
            + "OB-109 stopped the immediate hide and never told the grace timer, so the blink moved "
            + "rather than went - and it fires on every tile placement in the editor, which is where "
            + "Adam still saw it after the fix (MT-273)");

        assertEquals(sameSizeChildren[0], 1,
            "the panel holds " + sameSizeChildren[0] + " children.  A spinner was mounted over a page "
            + "that was already complete - and `parent` is a FlowLayout, so it does not sit behind "
            + "the diagram, it sits beside it and pushes the tiles along");

        assertFalse(newSize[0],
            "a rebuild at a DIFFERENT tile size was left up.  The size is part of the image cache "
            + "key, so nothing is cached and the page really does arrive square by square - that is "
            + "the case the hold-back exists for, and it must keep it");
    }

    /**
     * A diagram already drawn is not taken off the screen to be rebuilt (OB-109): a new grid that hid itself until its
     * tiles decoded would blink.  Nothing pending, nothing to hide; a replacement is not an arrival (MT-194).  Both
     * assertions read `isVisible` inside the event-thread block that built the grid, which makes them deterministic.
     *
     * MUTATION: removing the `tilesAreSettled` early return fails the first; removing `replacing` the second; hiding
     * NOTHING fails the control at the end of the second.
     */
    @Test
    public void testARebuiltDiagramIsNotTakenOffTheScreen() throws Exception
    {
        List<String> pages = model.getLayoutList();

        assertFalse(pages.isEmpty(), "no pages to build - is test/test_layout present?");

        final LayoutDiagram layout = model.getLayout(pages.get(0));

        Rendered.grid(layout, 30, new JPanel(), null, ui);

        assertTrue(Rendered.tilesSettled(ui),
            "the tiles never finished decoding, so nothing below is a check");

        assertTrue(ui.tilesAreSettled(), "precondition: the cache is warm at this size");

        // One: a fresh panel, warm cache.  Nothing is pending, so nothing may be hidden.
        final JPanel fresh = new JPanel();

        assertTrue(isUpAsItIsBuilt(layout, 30, fresh),
            "a grid built with no decode outstanding hid itself anyway. It is given back on the next "
            + "event-thread pass, which is a hide and a show one frame apart - the blink OB-109 is "
            + "about, and the commonest case in the editor because every rebuild after the first is "
            + "a cache hit");

        // Two: a real wait, held open by the test.  tileDecodeStarted is what a LayoutLabel calls before it submits, so
        // this holds the grid in the state it asks about for as long as the test wants, not as long as a pool takes.
        ui.tileDecodeStarted();

        final boolean replacement;
        final boolean arrival;

        try
        {
            assertFalse(ui.tilesAreSettled(), "precondition: a decode is outstanding");

            // The SAME panel, which already has a diagram on it: a replacement, with a genuine wait.
            replacement = isUpAsItIsBuilt(layout, 37, fresh);

            // And the control: a BRAND NEW panel, same wait, must still be held back.
            arrival = isUpAsItIsBuilt(layout, 37, new JPanel());
        }
        finally
        {
            ui.tileDecodeFinished();
        }

        assertTrue(replacement,
            "a rebuild over a panel that already had a diagram on it took that diagram off the "
            + "screen. The hold-back is for a page ARRIVING; in the editor this is one placement, and "
            + "one uncached tile was blanking the whole page");

        assertFalse(arrival,
            "a diagram ARRIVING on a panel that had nothing on it was shown while its tiles were "
            + "still decoding. That is the staging the hold-back exists to hide - labels floating on "
            + "nothing - and giving it up would trade OB-109 for the report that came before it");
    }

    /** Whether a page built into this panel is visible in the event that builds it. */
    private static boolean isUpAsItIsBuilt(LayoutDiagram page, int size, JPanel panel)
    {
        return Components.onTheEventThread(() -> Rendered.grid(page, size, panel, null, ui).getContainer().isVisible());
    }

    /** How many distinct colors, up to the point where the answer stops mattering. */
    private int colours(BufferedImage image)
    {
        Set<Integer> seen = new HashSet<>();

        for (int x = 0; x < image.getWidth(); x += 2)
        {
            for (int y = 0; y < image.getHeight(); y += 2)
            {
                seen.add(image.getRGB(x, y));

                if (seen.size() > 3) return seen.size();
            }
        }

        return seen.size();
    }

    /**
     * The train is drawn over the station caption, and the caption is still there (OB-159, OB-117): asserted as a
     * DIFFERENCE, rendering the same arrangement with and without a train.
     *
     * MUTATION: drop the paintTrainOverCaptions loop from newDiagramContainer, or paint the train inside the tile.
     */
    @Test
    public void testTheTrainIsDrawnOverTheStationCaption() throws Exception
    {
        Display.needed("rendering a diagram needs a display");

        // A big tile, so there is room to sample the caption where the locomotive does not reach: the icon is drawn at
        // 76% of the square and the run outline is on the very edge.
        final int size = 120;

        LayoutLabel tile = new LayoutLabel(null, null, size, null, false);

        StationCaption caption = new StationCaption();

        caption.setText("Bottom Main C");
        caption.setOpaque(true);
        // OPAQUE, deliberately: the resting fill has an alpha, so an exact-RGB comparison would find the two pictures
        // different whichever way round they were painted.
        caption.setBackground(new Color(0, 0, 115));

        JPanel grid = aWhiteDiagramContainer(size);

        tile.setBounds(0, 0, size, size);

        caption.setBounds(0, size * 2 / 3, size, size / 4);

        grid.add(caption);
        grid.add(tile);

        grid.setComponentZOrder(caption, 0);

        BufferedImage empty = Pixels.paint(grid, size);

        tile.setAutonomyOverlay(new TileOverlay(TileOverlay.State.ACTIVE, true, true, null));

        BufferedImage withTrain = Pixels.paint(grid, size);

        ImageIO.write(empty, "png", new File(OUT, "train-over-caption-empty.png"));
        ImageIO.write(withTrain, "png", new File(OUT, "train-over-caption-train.png"));

        // SAMPLED WHERE THE CAPTION AND THE ICON OVERLAP, the only place the question can be asked: the middle of the
        // square is above the pill, so the pixel would be identical either way.
        //
        // THE CONTROL FIRST: if the icon file cannot be loaded the overlay draws a plain dot that does not reach the
        // pill, and the overlap assertion would confidently blame the caption order.
        assertNotEquals(withTrain.getRGB(size / 2, size / 2), empty.getRGB(size / 2, size / 2),
            "no train was drawn on the square at all, so nothing below this can mean anything");

        // Then the overlap (OB-159).  Two thirds of the way down: the pill runs from 2/3 to 11/12 of the square and the
        // icon's PAINTED extent ends around 0.765, so 3/4 sat about a pixel inside the art at every size.
        int overlapX = size / 2;
        int overlapY = size * 17 / 24;

        assertNotEquals(withTrain.getRGB(overlapX, overlapY), empty.getRGB(overlapX, overlapY),
            "the station caption is painted over the locomotive - which is what Adam reported, and "
            + "what the third painting pass exists to stop");

        // AND THE CAPTION IS STILL THERE (OB-117): sampled inside the pill and outside both the icon and the run
        // outline.
        int atX = size / 12;
        int atY = size * 3 / 4;

        // AND THE CALL SITE, which the pixels cannot reach: the container photographed must come from
        // `LayoutGrid.newDiagramContainer()`, called by the grid's own constructor, the one place the application
        // builds its diagram (FR-136).
        String gridBuilt = SourceOf.withoutComments(SourceOf.body("public LayoutGrid(LayoutDiagram layout, int size,"
            + " JPanel parent, Container master, boolean popup, DiagramHost ui)"));

        assertTrue(gridBuilt.contains("newDiagramContainer()"),
            "the diagram is no longer built from newDiagramContainer(), so the third painting pass "
            + "that draws trains over captions is not in the container the application shows - and "
            + "every pixel this test compares came from a container it made itself");

        assertEquals(withTrain.getRGB(atX, atY), empty.getRGB(atX, atY),
            "the caption changed where the locomotive does not reach, so the train is painting over "
            + "more than itself - and a locomotive that paints out the name is OB-117 coming back "
            + "the other way");
    }

    /**
     * The locomotive on a square is drawn ten per cent clear, so a caption under it shows faintly (FR-130): a dark gray
     * a tenth of the way to white, never pure black; nothing adds a glow.
     *
     * MUTATION: draw the engine opaque again and its darkest pixel is the icon's own black.
     */
    @Test
    public void testTheLocomotiveIsTenPerCentClear() throws Exception
    {
        Display.needed("rendering a diagram needs a display");

        final int size = 120;

        LayoutLabel tile = new LayoutLabel(null, null, size, null, false);

        JPanel grid = aWhiteDiagramContainer(size);

        tile.setBounds(0, 0, size, size);
        grid.add(tile);

        tile.setAutonomyOverlay(new TileOverlay(TileOverlay.State.IDLE, true, true, null));

        int darkest = 255 * 3;

        for (int rgb : Pixels.colors(Pixels.paint(grid, size), rgb -> true).keySet())
        {
            darkest = Math.min(darkest, red(rgb) + green(rgb) + blue(rgb));
        }

        // THE CONTROL: the engine is there, and dark
        assertTrue(darkest < 3 * 90, "no locomotive was drawn on the square, so its transparency cannot be asked");

        // ten per cent of white is 25 in every channel
        assertTrue(darkest >= 3 * 20, "the locomotive is drawn solid: its darkest pixel is " + darkest / 3
            + " over a white ground, and a caption under it cannot be seen through it (FR-130)");
    }

    /**
     * A caption on a running route is in the route's colors: the blue of the path ahead until the train gets there
     * (FR-106), on both pills the operator can choose: the path's own blue on the pale gray, lifted to a light blue on
     * the blue pill, where it would disappear.
     *
     * MUTATION: let `onPill` answer the route's blue with plain black or white, and this fails.
     */
    @Test
    public void testARouteCaptionStaysInTheRoutesBlueOnEitherPill()
    {
        Color ahead = DiagramColours.PATH_AHEAD;

        for (Color fill : new Color[] {
            StationCaption.PILL_GREY, StationCaption.PILL_AT_REST })
        {
            Color drawn = StationCaption.onPill(fill, ahead);

            assertTrue(drawn.getBlue() > drawn.getRed() + 60 && drawn.getBlue() > drawn.getGreen() + 40,
                "a caption the train has not reached yet is drawn in " + drawn + " on " + fill + ", not the route's blue");

            assertTrue(distance(drawn, fill) > 90, "the route's blue cannot be read on " + fill + ": " + drawn);
        }

        assertEquals(StationCaption.onPill(StationCaption.PILL_GREY, ahead),
            ahead, "on the pale grey pill the caption is not the route's own blue but a cousin of it");
    }

    /**
     * The blue captions, the station badges, the route and the Auto tab's station badge are one blue: two blues a shade
     * apart look like a mistake.
     *
     * MUTATION: put the navy back and this fails.
     */
    @Test
    public void testTheCaptionsAreTheBadgesBlue()
    {
        assertEquals(StationCaption.PILL.getRGB() & 0xFFFFFF,
            DiagramColours.STATION.getRGB() & 0xFFFFFF,
            "the blue captions are " + StationCaption.PILL + " beside badges of "
            + DiagramColours.STATION + " - two blues a shade apart");
    }

    /**
     * A destination is ringed in a dark orange, not the route's blue: the fill says "destination" and the pill draws
     * the ring whenever it has that fill.
     *
     * MUTATION: drop the ring from the pill's painting, or draw it in the route's blue again, and this fails.
     */
    @Test
    public void testADestinationIsRingedInDarkOrange()
    {
        BufferedImage shot = destinationPill();

        int ring = Pixels.count(shot, argb -> alpha(argb) > 120 && red(argb) >= 170 && red(argb) <= 235
            && green(argb) >= 55 && green(argb) <= 115 && blue(argb) < 45);
        int blue = Pixels.count(shot, argb -> alpha(argb) > 120 && blue(argb) > 140 && red(argb) < 100
            && green(argb) < 110);

        assertTrue(ring > 60, "a destination caption has " + ring + " pixels of dark orange round it - it is not ringed"
            + " in the dark orange Adam asked for");
        assertEquals(blue, 0, "a destination caption still has " + blue + " pixels of the route's blue round it");
    }

    /** A destination's pill with a name on it, painted. */
    private static BufferedImage destinationPill()
    {
        return painted(null, aPill("Carlton", 20, StationCaption.DESTINATION_FILL, 60, false));
    }

    /**
     * A pill's text sits in the middle of it: painted at a larger scale (125, 150 per cent, or the 2x of the guide's
     * pictures) the glyphs come out wider than measured and must still sit centered.  Painted here at 2x, the arrow on
     * the left, on the right, and none.
     *
     * MUTATION: draw the text where the label's layout put it again.
     */
    @Test
    public void testAPillsTextSitsInTheMiddleOfIt()
    {
        String[] texts = {
            StationCaption.withArrow("ICE 3", " " + StationCaption.ARROW_W),
            StationCaption.withArrow("ICE 3", " " + StationCaption.ARROW_E),
            "Carlton", "75 407 DB" };

        for (double scale : new double[] {1.25, 1.5, 2.0})
        for (int points : new int[] {12, 15})
        {
            for (String text : texts)
            {
                StationCaption pill = aPill(text, points, StationCaption.PILL_GREY, 30, false);
                Rectangle drawn = pill.drawnBounds();
                BufferedImage shot = paintedAtScale(null, pill, scale);

                int mid = (int) ((drawn.y + drawn.height / 2.0) * scale);

                Rectangle ends = Pixels.bounds(shot.getSubimage(0, mid, shot.getWidth(), 1), argb -> alpha(argb) > 100);
                Rectangle whole = Pixels.bounds(shot, argb -> alpha(argb) > 100);
                Rectangle ink = Pixels.bounds(shot, argb -> alpha(argb) > 100 && isBlack(argb));

                assertTrue(ends != null && ink != null, "precondition: nothing was drawn for \"" + text + "\"");

                int before = ink.x - ends.x;
                int after = ends.x + ends.width - (ink.x + ink.width);

                assertTrue(Math.abs(before - after) <= 3, "\"" + text + "\" at " + points + " points, painted at " + scale
                    + "x, has " + before + " pixels of pill before its text and " + after + " after it - the text is not in"
                    + " the middle");

                // AND UP AND DOWN, asked of the two names without an arrow: neither has a letter that hangs below the
                // line, so their ink should sit in the middle of the pill.  An arrow comes from another font.
                int above = ink.y - whole.y;
                int below = whole.y + whole.height - (ink.y + ink.height);

                if (text.equals("Carlton") || text.equals("75 407 DB"))
                {
                    assertTrue(Math.abs(above - below) <= 2, "\"" + text + "\" at " + points + " points, painted at "
                        + scale + "x, has " + above + " pixels of pill above its text and " + below + " below it - the text"
                        + " sits" + (above > below ? " low" : " high") + " in the pill");
                }

                assertTrue(after >= 2 * scale, "\"" + text + "\" at " + points + " points runs to within " + after
                    + " pixels of the pill's right end");
            }
        }
    }

    /**
     * A caption that names a train has a faint edge, so it parts from a signal or a switch drawn under it; a
     * placeholder dash has none, so an empty station gets no louder.
     *
     * MUTATION: drop the edge, or draw it on the dash too, and this fails.
     */
    @Test
    public void testANamedCaptionHasAnEdgeAndADashHasNone()
    {
        Color fill = StationCaption.PILL_GREY;

        int named = edgeOf("Carlton", fill);
        int empty = edgeOf(LayoutGrid.LAYOUT_STATION_EMPTY, fill);

        assertTrue(named > 30,
            "a caption naming a train has no edge: its top is only " + named + " darker than its fill");

        assertTrue(empty < 15, "an empty station's dash pill has an edge " + empty + " darker than its fill - it is"
            + " louder, where D1 made it quieter");
    }

    /** How much darker a pill's top edge is than its fill. */
    private static int edgeOf(String text, Color fill)
    {
        StationCaption pill = aPill(text, 15, fill, 30, false);
        Rectangle drawn = pill.drawnBounds();

        return grey(fill.getRGB()) - grey(painted(null, pill).getRGB(drawn.x + drawn.width / 2, drawn.y));
    }

    /**
     * The curve and switch tiles are the mirror images their shapes say they are, at every size: a curve between south
     * and east mirrors across the diagonal, a left switch is a right switch turned over.  A pixel more than a shade out
     * (12 of 255) on either side is counted (icons come from `docs/tools/tile-icons.py`).
     *
     * MUTATION: put any one of the old icons back.
     */
    @Test
    public void testTheCurveAndSwitchTilesAreMirrorImages() throws Exception
    {
        // tile, what it is the mirror image of: "T" across its diagonal, "H" turned half round, "LR" left to right,
        // "TB" top to bottom, or another tile's name to be that tile turned over left to right
        String[][] checks = {
            {"curve", "T"}, {"curve_parallel", "H"}, {"curve_parallel", "T"}, {"s88_curve", "T"}, {"s88_curve_active", "T"},
            {"s88_double_curve", "T"}, {"s88_double_curve_active", "T"},
            {"switch_left", "switch_right"}, {"switch_left_active", "switch_right_active"}, {"switch_y", "switch_y_active"},
            {"threeway", "LR"}, {"threeway_active", "threeway_active2"},
            {"cross", "LR"}, {"cross", "TB"}, {"cross", "T"}, {"crossswitch", "H"}, {"crossswitch", "T"},
            {"crossswitch_active", "H"}, {"crossswitch_active", "T"},
            {"custom_scissors", "TB"}, {"custom_scissors_active", "TB"}, {"custom_perm_scissors", "TB"},
            {"custom_perm_left", "custom_perm_right"}, {"custom_perm_y", "LR"}, {"custom_perm_threeway", "LR"},
            {"s88", "LR"}, {"s88", "TB"}, {"s88_active", "LR"}, {"s88_active", "TB"}, {"end", "LR"},
            {"decouple", "LR"}, {"turntable", "LR"}, {"turntable", "TB"}};

        List<String> off = new ArrayList<>();

        for (int size : new int[] {30, 60, 120})
        {
            for (String[] check : checks)
            {
                BufferedImage a = icon(size, check[0]);
                String how = check[1];
                BufferedImage b = how.length() <= 2 ? a : icon(size, how);
                int n = a.getWidth(), wrong = 0;

                for (int y = 0; y < n; y++)
                {
                    for (int x = 0; x < n; x++)
                    {
                        int mx, my;

                        switch (how)
                        {
                            case "T": mx = y; my = x; break;
                            case "H": mx = n - 1 - x; my = n - 1 - y; break;
                            case "TB": mx = x; my = n - 1 - y; break;
                            default: mx = n - 1 - x; my = y;
                        }

                        if (!Pixels.within(a.getRGB(x, y), b.getRGB(mx, my), 12)) wrong++;
                    }
                }

                if (wrong > 0) off.add(check[0] + " at " + size + " vs " + how + ": " + wrong + " pixels");
            }
        }

        assertTrue(off.isEmpty(), "tiles that are not the mirror images their shapes say they are: " + off);
    }

    /** A tile's icon, as the diagram loads it. */
    private static BufferedImage icon(int size, String name) throws Exception
    {
        URL at = TrainControlUI.class.getResource("/org/traincontrol/gui/resources/icons" + size + "/" + name
            + (size == 120 ? ".png" : ".gif"));

        assertNotNull(at, "no icon " + name + " at " + size);

        return ImageIO.read(at);
    }

    /**
     * An active sensor's arrows stop short of its square's edge, so on two sensor tracks side by side the arrows of
     * neighbors never touch: no arrow red (red over green and blue by more than 24) in the outermost row or column of
     * any active sensor icon at Small and Large, nor at Medium, the Large art scaled down as `getImage` does.
     *
     * MUTATION: put a red pixel back on the edge row of any `s88*_active.gif`, and this fails.
     */
    @Test
    public void testNoSensorArrowReachesTheEdgeOfItsSquare() throws Exception
    {
        List<String> touching = new ArrayList<>();

        for (String name : new String[] {"s88_active", "s88_curve_active", "s88_double_curve_active"})
        {
            for (int size : new int[] {30, ProgramConstants.integer(TrainControlUI.class, "MEDIUM_TILE_SIZE"), 60})
            {
                BufferedImage art = icon(LayoutDiagramComponent.artSize(size), name);

                // ImageIcon waits for the scaled picture to arrive
                Image scaled = size == art.getWidth() ? art
                    : new ImageIcon(art.getScaledInstance(size, size, Image.SCALE_SMOOTH)).getImage();

                BufferedImage drawn = Pixels.on(Color.BLACK, size, size, g -> g.drawImage(scaled, 0, 0, null));

                for (int i = 0; i < size; i++)
                {
                    for (int[] at : new int[][] {{i, 0}, {i, size - 1}, {0, i}, {size - 1, i}})
                    {
                        Color c = new Color(drawn.getRGB(at[0], at[1]));

                        if (c.getRed() - Math.max(c.getGreen(), c.getBlue()) > 24)
                        {
                            touching.add(name + " at " + size + ": (" + at[0] + ", " + at[1] + ") " + c);
                        }
                    }
                }
            }
        }

        assertTrue(touching.isEmpty(), "sensor arrows reach the edge of their square: " + touching);
    }

    /**
     * A pill's edge and a destination's ring are as thick on the right and bottom as on the left and top:
     * `drawRoundRect(x, y, w - 1, h - 1)` with anti-aliasing puts left and top half outside the fill; checked at twice
     * the size.
     *
     * MUTATION: draw the outline the old way.
     */
    @Test
    public void testAPillsOutlineIsEvenAllRound()
    {
        Color[] fills = {StationCaption.PILL_GREY, StationCaption.DESTINATION_FILL};

        for (Color fill : fills)
        {
            StationCaption pill = aPill("Carlton", 15, fill, 30, false);
            Rectangle drawn = pill.drawnBounds();
            BufferedImage shot = paintedAtScale(Color.WHITE, pill, 2);

            int midRow = (drawn.y * 2 + (drawn.y + drawn.height) * 2) / 2;
            int left = drawn.x * 2, right = (drawn.x + drawn.width) * 2 - 1;
            int top = drawn.y * 2, bottom = (drawn.y + drawn.height) * 2 - 1;

            int col = left + (right - left) / 6;

            for (int in = 0; in < 3; in++)
            {
                int l = grey(shot.getRGB(left + in, midRow)), r = grey(shot.getRGB(right - in, midRow));
                int t = grey(shot.getRGB(col, top + in)), b = grey(shot.getRGB(col, bottom - in));

                assertTrue(Math.abs(l - r) <= 24, "a pill filled " + fill + " is not as dark " + in + " pixels in from its right"
                    + " end (" + r + ") as from its left (" + l + ") - its outline sits differently on the two sides");

                assertTrue(Math.abs(t - b) <= 24, "a pill filled " + fill + " is not as dark " + in + " pixels in from its"
                    + " bottom (" + b + ") as from its top (" + t + ") - its outline sits differently on the two sides");
            }
        }
    }

    private static int grey(int rgb)
    {
        return (red(rgb) + green(rgb) + blue(rgb)) / 3;
    }

    private static int red(int rgb)
    {
        return rgb >> 16 & 0xFF;
    }

    private static int green(int rgb)
    {
        return rgb >> 8 & 0xFF;
    }

    private static int blue(int rgb)
    {
        return rgb & 0xFF;
    }

    private static int alpha(int argb)
    {
        return argb >>> 24;
    }

    /** Whether a pixel is black writing, or its anti-aliased edge. */
    private static boolean isBlack(int rgb)
    {
        return red(rgb) < 90 && green(rgb) < 90 && blue(rgb) < 90;
    }

    /** Whether a pixel is white writing or a halo, or its anti-aliased edge. */
    private static boolean isWhite(int rgb)
    {
        return red(rgb) > 200 && green(rgb) > 200 && blue(rgb) > 200;
    }

    /** A color as the six digits an icon's palette is written in. */
    private static String hex(int rgb)
    {
        return String.format("%06X", rgb & 0xFFFFFF);
    }

    /**
     * A square's address is red letters with a white halo and no box behind: each label is painted alone onto black, so
     * a box would light its corners.
     *
     * MUTATION: put the box back.
     */
    @Test
    public void testAnAddressHasAHaloAndNoBox() throws Exception
    {
        LayoutDiagram page = model.getLayout(model.getLayoutList().get(0));

        final boolean addressesWere = page.getShowAddress();

        page.setShowAddress(true);

        try
        {
            Rendered drawn = Rendered.open(page, ui);

            drawn.snapshot();

            List<JLabel> addresses = Components.all(drawn.host(), JLabel.class, label -> isAnAddress(label));

            assertFalse(addresses.isEmpty(), "precondition: no address label on " + page.getName() + " with Show Addresses on");

            int checked = 0;

            for (JLabel label : addresses)
            {
                if (label.getWidth() < 4 || label.getHeight() < 4) continue;

                BufferedImage s = painted(Color.BLACK, label);

                // Red leads green and blue, not pure red: Java 9+ antialiases a thin "1" to pink at every pixel
                int red = Pixels.count(s, rgb -> red(rgb) > 180 && red(rgb) - green(rgb) > 60
                    && red(rgb) - blue(rgb) > 60);
                int white = Pixels.count(s, rgb -> isWhite(rgb));

                String what = "the address \"" + label.getText() + "\" on " + page.getName();

                for (int[] corner : new int[][] {{0, 0}, {s.getWidth() - 1, 0}, {0, s.getHeight() - 1},
                    {s.getWidth() - 1, s.getHeight() - 1}})
                {
                    int rgb = s.getRGB(corner[0], corner[1]);

                    int brightest = Math.max(red(rgb), Math.max(green(rgb), blue(rgb)));

                    assertTrue(brightest < 40, what + " paints its corner (" + corner[0] + "," + corner[1] + ") - a box"
                        + " behind the text, where Adam asked for a halo round the letters");
                }

                assertTrue(red > 0, what + " draws nothing red (red: a pixel whose red leads its green and blue by 60, as"
                    + " Java 9+ antialiases thin letters to pink)");

                assertTrue(white > 0, what + " has no white round its letters");

                checked++;
            }

            assertTrue(checked > 0, "precondition: no address label big enough to look at on " + page.getName());
        }
        finally
        {
            page.setShowAddress(addressesWere);
        }
    }

    /** Whether a label is a square's address: a plain label, not a square's tile or a station's caption. */
    private static boolean isAnAddress(JLabel label)
    {
        return !(label instanceof LayoutLabel) && !(label instanceof StationCaption) && label.getText() != null
            && label.getText().replaceAll("<[^>]*>", "").trim().matches("\\d+[rg]?(\\s.*)?");
    }

    /**
     * An address never widens its column: a DCC uncoupler's address (2048g) is wider than a square, and the editor
     * and the Layout tab with Show Addresses on drew a blank column after it, shifting the rest of the row right.
     *
     * MUTATION: give the address label `gbc.gridwidth = 1` in LayoutGrid.
     */
    @Test
    public void testAnAddressNeverWidensItsColumn() throws Exception
    {
        withAWideAddress(page ->
        {
            List<Integer> noneWide = new ArrayList<>();

            for (int size : new int[] {45, 60})
            {
                final Container box = laidOut(page, size);
                final LayoutGrid grid = LayoutGrid.of(box);

                // Only a page whose addresses are wider than a square can fail this.
                int wide = 0;

                for (Component one : box.getComponents())
                {
                    if (!(one instanceof AddressLabel) || one.getWidth() <= size) continue;

                    wide++;

                    assertTrue(one.getWidth() >= one.getPreferredSize().width, "the address \""
                        + ((JLabel) one).getText() + "\" is cut short at size " + size);
                }

                // Java 9+ at 125% measures text a little narrower, and at 60 the widest address (2048g) then fits a square
                if (wide == 0)
                {
                    noneWide.add(size);
                    continue;
                }

                StringBuilder moved = new StringBuilder();

                // The last column and row are the spacer (`LayoutLabel.markSpacer`), not squares.
                for (int y = 0; grid.getValueAt(0, y + 1) != null; y++)
                {
                    for (int x = 1; grid.getValueAt(x + 1, y) != null; x++)
                    {
                        Rectangle before = grid.getValueAt(x - 1, y).getBounds();
                        Rectangle here = grid.getValueAt(x, y).getBounds();

                        if (here.x != before.x + before.width && moved.length() < 400)
                        {
                            moved.append("\n  column ").append(x).append(" row ").append(y).append(" starts at ")
                                .append(here.x).append(", the square before it ends at ")
                                .append(before.x + before.width);
                        }
                    }
                }

                assertEquals(moved.toString(), "", "at size " + size + " with addresses shown, a square does not"
                    + " start where the one before it ends, so the diagram has a blank gap in it:" + moved);
            }

            assertTrue(noneWide.size() < 2, "precondition: no address on " + page.getName() + " is wider than a square"
                + " at sizes " + noneWide + ", so nothing here could widen a column (one size may be spared: on Java 9+ at"
                + " 125% text measures narrower, and 2048g fits a square at 60)");
        });
    }

    /**
     * A wide address runs on over the squares to its right but takes no clicks there: the mouse lands on the square
     * under it, whose own menu answers, where the address would take the click itself.
     *
     * MUTATION: drop `text.answerOnlyOver(outer)` in LayoutGrid, and the address takes the click.
     */
    @Test
    public void testAnAddressTakesNoClicksBeyondItsSquare() throws Exception
    {
        withAWideAddress(page ->
        {
            final Container box = laidOut(page, 45);
            final LayoutGrid grid = LayoutGrid.of(box);

            StringBuilder taken = new StringBuilder();
            int across = 0;

            for (int y = 0; grid.getValueAt(0, y + 1) != null; y++)
            {
                for (int x = 0; grid.getValueAt(x + 2, y) != null; x++)
                {
                    Rectangle square = grid.getValueAt(x, y).getBounds();
                    Rectangle next = grid.getValueAt(x + 1, y).getBounds();

                    for (Component one : box.getComponents())
                    {
                        Rectangle over = one.getBounds().intersection(next);

                        if (!(one instanceof AddressLabel) || !square.contains(one.getLocation())
                            || over.isEmpty()) continue;

                        across++;

                        // The label answers a click at the middle of the overlap, which is the next square's
                        if (one.contains(over.x + over.width / 2 - one.getX(), over.y + over.height / 2 - one.getY()))
                            taken.append("\n  \"").append(((JLabel) one).getText())
                                .append("\" over square ").append(x + 1).append(',').append(y);
                    }
                }
            }

            assertTrue(across > 0, "precondition: no address on " + page.getName() + " runs on over the next square");
            assertEquals(taken.toString(), "", "an address takes the clicks of the square to its right:" + taken);
        });
    }

    /**
     * Makes a claim of the page "1 - Main" with its addresses shown and its first uncoupler at the DCC address 2048,
     * whose "2048g" is wider than a square; then puts both back.
     */
    private static void withAWideAddress(PageClaim claim) throws Exception
    {
        LayoutDiagram page = model.getLayout("1 - Main");

        assertNotNull(page, "precondition: the fixture layout has no page \"1 - Main\"");

        LayoutDiagramComponent uncoupler = null;

        for (LayoutDiagramComponent c : page.getAll())
        {
            if (uncoupler == null && c.isUncoupler()) uncoupler = c;
        }

        assertNotNull(uncoupler, "precondition: " + page.getName() + " has no uncoupler to give a wide address");

        final boolean addressesWere = page.getShowAddress();
        final int was = uncoupler.getAddress();
        final Accessory.accessoryDecoderType protocol = uncoupler.getProtocol();
        final boolean green = uncoupler.isLogicalGreen();

        uncoupler.setLogicalAddress(2048, Accessory.accessoryDecoderType.DCC, true);
        page.setShowAddress(true);

        try
        {
            claim.on(page);
        }
        finally
        {
            page.setShowAddress(addressesWere);
            uncoupler.setLogicalAddress(was, protocol, green);
        }
    }

    private interface PageClaim
    {
        void on(LayoutDiagram page) throws Exception;
    }

    /**
     * A side trains may not arrive by is marked with the same gray chevron at the large size as at the small one
     * (OB-326): painted on a 30-pixel square and a 60-pixel one, the large one shrunk to half carries the ink the small
     * one does, a chevron whose arms scale with the square.
     *
     * MUTATION: put the old strokes or the old tan back and this fails.
     */
    @Test
    public void testABarredArrivalIsTheSameGreyChevronAtBothSizes()
    {
        TileAnnotation barred = new TileAnnotation(null, 0,
            false, null, false, false, false, null, false, Collections.singletonList(
                new TileAnnotation.Arrival(TilePorts.Side.N, false)));

        BufferedImage small = paintedOnWhite(barred, 30), large = paintedOnWhite(barred, 60);

        for (BufferedImage shot : new BufferedImage[] {small, large})
        {
            for (int y = 0; y < shot.getHeight(); y++)
            {
                for (int x = 0; x < shot.getWidth(); x++)
                {
                    int rgb = shot.getRGB(x, y), r = red(rgb), g = green(rgb), b = blue(rgb);
                    int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));

                    // the red direction arrow a barred side also carries is its own mark, not this one
                    if (isArrowRed(rgb)) continue;

                    assertTrue(255 - min < 30 || max - min <= 16, "the barred-arrival mark at " + shot.getWidth()
                        + " pixels is rgb(" + r + "," + g + "," + b + ") at " + x + "," + y + ", not grey");
                }
            }
        }

        double inkSmall = ink(small), inkLarge = ink(large) / 4.0;

        assertTrue(inkSmall > 0, "precondition: the barred-arrival mark drew nothing at 30 pixels");

        assertTrue(Math.abs(inkLarge - inkSmall) <= inkSmall * 0.12, "the barred-arrival mark at 60 pixels, taken to"
            + " half size, carries " + Math.round(inkLarge) + " of ink against " + Math.round(inkSmall) + " at 30 - not"
            + " the same shape scaled");
    }

    /** An annotation painted alone on a white square of this size. */
    private static BufferedImage paintedOnWhite(TileAnnotation annotation, int size)
    {
        return Pixels.on(Color.WHITE, size, size, g ->
        {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            annotation.paint(g, size, size);
        });
    }

    /** A pixel of a red direction arrow: more red than green or blue, which are alike. */
    private static boolean isArrowRed(int rgb)
    {
        int r = red(rgb), g = green(rgb), b = blue(rgb);

        // by hue, so its anti-aliased pink edge counts too; the old tan, rgb(150,140,100), is not red
        return r - g > 20 && r - b > 20 && Math.abs(g - b) <= 12;
    }

    /** How much darker than white a picture is, in all, leaving out a red direction arrow. */
    private static double ink(BufferedImage shot)
    {
        double sum = 0;

        for (Map.Entry<Integer, Integer> each : Pixels.colors(shot, rgb -> !isArrowRed(rgb)).entrySet())
        {
            int rgb = each.getKey();

            sum += each.getValue() * (255 - (red(rgb) + green(rgb) + blue(rgb)) / 3.0);
        }

        return sum;
    }

    /**
     * A caption stood on end beside a station's vertical track clears that station's badge and the next square's by a
     * pixel (OB-327).  The badge is MEASURED, the caption built and placed as the grid does, at both sizes.
     *
     * MUTATION: place it by the flat caption's offset again, or give it the full line height.
     */
    @Test
    public void testAPillOnEndClearsTheStationsBesideIt()
    {
        String[] texts = {LayoutGrid.LAYOUT_STATION_EMPTY, "75 407 DB",
            StationCaption.withArrow("EN57-947", " " + StationCaption.ARROW_W)};

        for (int tile : new int[] {30, 60})
        {
            BufferedImage square = paintedOnWhite(new TileAnnotation(null, 0, false,
                new TileAnnotation.Badge(true, false, false, false, true,
                    TilePorts.Side.N, TilePorts.Side.S),
                false, false, false, null, false, null), tile);

            // the badge's own ink across the middle of its square
            Rectangle badge = Pixels.bounds(square.getSubimage(0, tile / 2, tile, 1),
                rgb -> Math.min(red(rgb), Math.min(green(rgb), blue(rgb))) < 215);

            assertNotNull(badge, "precondition: no station badge drawn at " + tile + " pixels");

            int badgeLeft = badge.x;
            int badgeRight = badge.x + badge.width - 1;
            int margin = 1;

            for (String text : texts)
            {
                Rectangle drawn = aPill(text, gridPoints(tile), StationCaption.PILL_GREY, tile, true).drawnBounds();

                int near = drawn.x, far = drawn.x + drawn.width - 1;

                assertTrue(near >= badgeRight + 1 + margin, "\"" + text + "\" stood on end at " + tile + " pixels starts"
                    + " at " + near + ", on or against its own station's badge, which reaches " + badgeRight);

                assertTrue(far <= tile + badgeLeft - 1 - margin, "\"" + text + "\" stood on end at " + tile + " pixels"
                    + " reaches " + far + ", on or against the badge of a station one square over, which starts at "
                    + (tile + badgeLeft));
            }
        }
    }

    /**
     * A caption stood on end is drawn at the size of one lying flat (FR-118).  OB-327 drew it 15% smaller to clear the
     * station badges; the new badges leave room (`testAPillOnEndClearsTheStationsBesideIt`).  Measured as painted: the
     * letters across their line, flat and on end.
     *
     * MUTATION: put the 0.85 back and this fails.
     */
    @Test
    public void testAPillOnEndIsFullSize()
    {
        for (int tile : new int[] {30, 60})
        {
            int flat = lettersAcross(tile, false), onEnd = lettersAcross(tile, true);

            assertTrue(flat > 0, "precondition: no letters painted on a flat caption at " + tile + " pixels");

            assertTrue(Math.abs(flat - onEnd) <= 1, "a caption's letters stood on end at " + tile + " pixels are " + onEnd
                + " across, against " + flat + " lying flat - Adam: \"the small font on the vertical labels is really"
                + " hard to read\"");
        }
    }

    /** How many pixels across its line a caption's letters span, painted flat or stood on end, as the grid builds one. */
    private static int lettersAcross(int tile, boolean rotated)
    {
        StationCaption pill = aPill("Hgjy Halt", gridPoints(tile), StationCaption.PILL_GREY, tile, rotated);

        Rectangle letters = Pixels.bounds(painted(Color.WHITE, pill), rgb -> isBlack(rgb));

        return letters == null ? 0 : rotated ? letters.width : letters.height;
    }

    /**
     * A square's address is drawn over the locomotive standing on it (FR-116): the container paints every tile's train
     * over its children (OB-159), so an address would be painted over by the icon.  Its red letters must all remain.
     *
     * MUTATION: drop the last pass that paints the addresses over the trains.
     */
    @Test
    public void testAnAddressIsDrawnOverTheTrain() throws Exception
    {
        Display.needed("rendering a diagram needs a display");

        final int size = 120;

        LayoutLabel tile = new LayoutLabel(null, null, size, null, false);

        AddressLabel address = new AddressLabel();

        address.setForeground(Color.RED);
        address.setFont(new Font("Segoe UI", Font.PLAIN, size / 3));
        address.setLines("88");

        JPanel grid = aWhiteDiagramContainer(size);

        tile.setBounds(0, 0, size, size);

        Dimension d = address.getPreferredSize();

        address.setBounds((size - d.width) / 2, (size - d.height) / 2, d.width, d.height);

        grid.add(address);
        grid.add(tile);

        grid.setComponentZOrder(address, 0);

        BufferedImage alone = Pixels.paint(grid, size);

        tile.setAutonomyOverlay(new TileOverlay(TileOverlay.State.ACTIVE, true, true, null));

        BufferedImage withTrain = Pixels.paint(grid, size);

        // CONTROL: the train is drawn where the address is, or nothing below could tell the orders apart
        Rectangle at = address.getBounds();

        assertTrue(Pixels.differing(alone.getSubimage(at.x, at.y, at.width, at.height),
            withTrain.getSubimage(at.x, at.y, at.width, at.height)) > 0,
            "precondition: the train's icon does not reach the"
            + " address in the middle of the square, so the order they are drawn in cannot show");

        int red = 0, kept = 0;

        for (int y = at.y; y < at.y + at.height; y++)
        {
            for (int x = at.x; x < at.x + at.width; x++)
            {
                if (isAddressRed(alone.getRGB(x, y)))
                {
                    red++;

                    if (isAddressRed(withTrain.getRGB(x, y))) kept++;
                }
            }
        }

        assertTrue(red > 0, "precondition: the address drew nothing red");

        assertTrue(kept == red, "with a train on the square, " + (red - kept) + " of the address's " + red + " red pixels are"
            + " painted over - the locomotive's icon is drawn on top of the address");
    }

    private static boolean isAddressRed(int rgb)
    {
        return red(rgb) > 200 && green(rgb) < 60 && blue(rgb) < 60;
    }

    /**
     * The mark beside "No available paths" on the Auto tab is the light gray every (i) mark wears, not blue: the card's
     * own icon, read off the class that draws it.
     */
    @Test
    public void testTheNoPathsMarkIsTheInfoMarksGray() throws Exception
    {
        ImageIcon mark = (ImageIcon) Reflect.get(AutonomyLocomotiveStatus.class, null, "INFO_ICON");

        assertNotNull(mark, "precondition: the Auto tab has no info mark to draw");

        int ink = commonestInk(Pixels.of(mark));
        int marks = ProgramConstants.integer(InfoMark.class, "GRAY") & 0xFFFFFF;

        assertEquals(Integer.toHexString(ink & 0xFFFFFF), Integer.toHexString(marks), "the mark beside \"No available"
            + " paths\" is not the (i) marks' gray");
    }

    /** The commonest opaque color in a picture that is not white. */
    private static int commonestInk(BufferedImage image)
    {
        Map<Integer, Integer> inks = Pixels.colors(image, argb -> alpha(argb) >= 200 && (argb & 0xFFFFFF) != 0xFFFFFF);

        assertFalse(inks.isEmpty(), "precondition: a picture with nothing drawn in it");

        return Pixels.commonest(inks) & 0xFFFFFF;
    }

    /**
     * A running train's destination is the orange the train's line shows on white, solid: the pill's commonest color,
     * the fill between ring and letters, is that orange exactly.
     *
     * MUTATION: put the bright orange or the warm yellow back, or draw the destination see-through.
     */
    @Test
    public void testADestinationIsTheLineAsItLooksOnWhite()
    {
        Color fill = StationCaption.DESTINATION_FILL;
        Color line = DiagramColours.TRAIN_SEE_THROUGH;

        double a = line.getAlpha() / 255.0;

        int expected = (int) Math.round(line.getRed() * a + 255 * (1 - a)) << 16
            | (int) Math.round(line.getGreen() * a + 255 * (1 - a)) << 8
            | (int) Math.round(line.getBlue() * a + 255 * (1 - a));

        assertEquals(Integer.toHexString(fill.getRGB() & 0xFFFFFF), Integer.toHexString(expected), "a destination is "
            + fill + ", not the train's line as it shows on white");

        assertEquals(fill.getAlpha(), 255, "a destination is drawn faded, at " + fill.getAlpha() + " of 255");

        BufferedImage shot = destinationPill();

        int commonest = commonestInk(Pixels.on(Color.WHITE, shot.getWidth(), shot.getHeight(),
            g -> g.drawImage(shot, 0, 0, null)));

        assertEquals(Integer.toHexString(commonest), Integer.toHexString(expected), "a destination's pill painted on white"
            + " is mostly rgb(" + red(commonest) + "," + green(commonest) + "," + blue(commonest)
            + "), not the train's line as it shows on white");
    }

    /** An address that counts its paints. */
    public static final class CountingAddress extends AddressLabel
    {
        static int painted;

        @Override
        protected void paintComponent(Graphics g)
        {
            painted++;

            super.paintComponent(g);
        }
    }

    /**
     * A repaint of a corner of the diagram paints the addresses in that corner and no others: the pass that draws the
     * addresses over the trains must take only those inside the clip.  Forty addresses, a repaint clipped to the first
     * one's corner: it is painted, by the ordinary pass and the one over the trains, and nothing else is.
     *
     * MUTATION: paint every address in the pass over the trains, whatever the clip, and this fails.
     */
    @Test
    public void testASmallRepaintPaintsOnlyTheAddressesInIt()
    {
        Display.needed("painting a diagram needs a display");

        JPanel grid = aDiagramContainer(1200);

        for (int i = 0; i < 40; i++)
        {
            CountingAddress address = new CountingAddress();

            address.setForeground(Color.RED);
            address.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            address.setLines(String.valueOf(100 + i));

            Dimension d = address.getPreferredSize();

            address.setBounds((i % 8) * 150, (i / 8) * 150, d.width, d.height);

            grid.add(address);
        }

        CountingAddress.painted = 0;

        Pixels.on(null, 1200, 1200, g ->
        {
            g.setClip(0, 0, 60, 60);
            grid.paint(g);
        });

        assertTrue(CountingAddress.painted >= 1, "precondition: the address in the corner repainted was not painted");

        assertTrue(CountingAddress.painted <= 2, "a repaint of one corner of the diagram painted addresses "
            + CountingAddress.painted + " times, where one address lies in it - the pass over the trains painted every"
            + " address on the page (RSA60-C1)");
    }

    /**
     * Writing of the user's own has a white halo, thinner than an address's (no wider than a sixth of its size), so it
     * reads over black track, at 30 and 60 pixels.
     *
     * MUTATION: draw the label without its halo.
     */
    @Test
    public void testTheDiagramsOwnWritingHasAHalo()
    {
        for (int size : new int[] {30, 60})
        {
            StationCaption text = new StationCaption();

            text.setText("Yard");
            text.setForeground(Color.BLACK);
            text.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, size / 2));
            text.setHalo(true);
            text.setSize(text.getPreferredSize());

            BufferedImage shot = painted(Color.BLACK, text);

            int widest = 0;

            for (int y = 0; y < shot.getHeight(); y++)
            {
                int run = 0;

                for (int x = 0; x < shot.getWidth(); x++)
                {
                    run = isWhite(shot.getRGB(x, y)) ? run + 1 : 0;
                    widest = Math.max(widest, run);
                }
            }

            int white = Pixels.count(shot, rgb -> isWhite(rgb));

            assertTrue(white > 20, "the diagram's own writing at " + size + " pixels showed " + white + " pixels of white"
                + " over black - no halo, so it cannot be read over track (Adam: \"Give regular text labels on the track"
                + " diagram (.text) the same halo as address labels\")");

            // a halo stroke round a letter: its two sides and the thickness between - well under a whole word's width
            assertTrue(widest < text.getWidth() / 2, "the halo at " + size + " pixels ran " + widest + " pixels across in"
                + " one row - a box behind the writing rather than a halo round its letters");
        }
    }

    /**
     * The Medium size is between Small and Large in the size list, 46 pixels a square (FR-122): the list names Small,
     * Medium and Large in that order, and they are 30, 46 and 60.
     *
     * MUTATION: give Medium Large's size, and this fails.
     */
    @Test
    public void testTheMediumSizeIsBetweenSmallAndLarge() throws Exception
    {
        Map<String, Integer> sizes = MainWindow.part(ui, "layoutSizes");

        assertEquals(new ArrayList<>(sizes.keySet()), Arrays.asList(
            I18n.t("layout.ui.small"), I18n.t("layout.ui.medium"),
            I18n.t("layout.ui.large")), "the sizes are not Small, Medium and Large, in that order");

        assertEquals(new ArrayList<>(sizes.values()), Arrays.asList(30, 46, 60),
            "Small, Medium and Large are not 30, 46 and 60 pixels a square - Adam: \"Let's implement the 46px diagram\"");

        JComboBox<?> list = MainWindow.part(ui, "SizeList");

        List<String> offered = new ArrayList<>();

        for (int i = 0; i < list.getItemCount(); i++) offered.add(String.valueOf(list.getItemAt(i)));

        assertEquals(offered, new ArrayList<>(sizes.keySet()), "the size list does not offer the three sizes");
    }

    /**
     * A square at the Medium size is the Large art scaled down (FR-122), 46 pixels across, cached apart from the Large
     * one; checked for a sensor, a switch, a curve and a signal.
     *
     * MUTATION: look for a 46 pixel icon set, or cache a Medium picture under its Large one's key.
     */
    @Test
    public void testAMediumSquareIsTheLargeArtScaledDown() throws Exception
    {
        LayoutDiagramComponent.componentType[] kinds = {
            LayoutDiagramComponent.componentType.FEEDBACK,
            LayoutDiagramComponent.componentType.SWITCH_LEFT,
            LayoutDiagramComponent.componentType.CURVE,
            LayoutDiagramComponent.componentType.SIGNAL};

        for (LayoutDiagramComponent.componentType kind : kinds)
        {
            LayoutDiagramComponent c = new LayoutDiagramComponent(kind, 0, 0,
                1, 0, kind == LayoutDiagramComponent.componentType.CURVE ? 0 : 5, 10,
                Accessory.accessoryDecoderType.MM2);

            // loaded before it is measured: a scaled picture may still be arriving
            Image image = new ImageIcon(c.getImage(46, true)).getImage();

            BufferedImage drawn = Pixels.on(Color.WHITE, 46, 46, g -> g.drawImage(image, 0, 0, null));

            assertEquals(image.getWidth(null), 46, kind + " at the Medium size is not 46 pixels across");

            int dark = Pixels.count(drawn, rgb -> red(rgb) + green(rgb) + blue(rgb) < 200);

            assertTrue(dark > 46, kind + " at the Medium size drew no track: " + dark + " dark pixels");

            assertTrue(c.getImageName(46, true).contains("icons60"), kind + " at the Medium size is not drawn from the"
                + " Large art: " + c.getImageName(46, true));

            assertFalse(c.getImageKey(46, true).equals(c.getImageKey(60, true)), kind + " at the Medium size is cached"
                + " under its Large picture's key, so one size draws the other's picture");
        }
    }

    /**
     * The Medium pop-up button opens the page in a window at the Medium size (FR-122): its squares 46 pixels across.
     *
     * MUTATION: leave the button's handler empty again, and this fails.
     */
    @Test
    public void testTheMediumButtonOpensAMediumPopUp() throws Exception
    {
        final LayoutPopupWindow popup = openedByTheMediumButton("the Medium button opened no pop-up window");

        try
        {
            Components.waitFor(() -> widthOfASquareOf(popup) > 0, 10000);

            int width = widthOfASquareOf(popup);

            assertEquals(width, 46, "the Medium button's pop-up draws its squares " + width + " pixels across");
        }
        finally
        {
            Components.run(popup::dispose);
        }
    }

    /** How wide a pop-up draws the first square with something on it; 0 while it draws none. */
    private static int widthOfASquareOf(LayoutPopupWindow popup)
    {
        LayoutLabel square = Components.find(popup.getContentPane(), LayoutLabel.class,
            each -> each.getComponent() != null);

        return square == null ? 0 : square.getWidth();
    }

    /**
     * A pop-up's title names the loaded configuration beside the page and follows it (FR-127), asked after unloaded,
     * loaded, switched, renamed and unloaded.  Run last (priority 1): unloading rebuilds the session the others use.
     *
     * MUTATION: build the title from the page alone, or leave a rename or an unload out of the places that set it.
     */
    @Test(priority = 1)
    public void testAPopUpTitleNamesTheLoadedConfiguration() throws Exception
    {
        final String first = theResumedConfiguration();

        assertNotNull(first, "precondition: the start-up resume loaded no configuration, so there is none to name");

        final LayoutPopupWindow popup = openedByTheMediumButton("the Medium button opened no pop-up window");

        try
        {
            // OPENED WITH IT LOADED: named from the start
            popUpTitleIs(popup, first, "of a pop-up opened with " + first + " loaded");

            // UNLOADED: today's title
            unloadAutonomy();

            popUpTitleIs(popup, null, "after " + first + " was unloaded");

            // LOADED again: the title names it
            loadConfiguration(first);

            assertEquals(ui.getActiveDiagramConfiguration(), first, "precondition: " + first + " did not load");

            popUpTitleIs(popup, first, "after " + first + " was loaded");

            // SWITCHED to another configuration
            final String other = "FR-127 Yard";

            ui.getAutonomySession().getStore().configurationFiles().createConfiguration(other, first, true);
            ui.getAutonomySession().save();

            loadConfiguration(other);

            assertEquals(ui.getActiveDiagramConfiguration(), other, "precondition: " + other + " did not load");

            popUpTitleIs(popup, other, "after switching to " + other);

            // RENAMED while loaded, the way the Rename door does it
            final String renamed = "FR-127 Siding";

            ui.getAutonomySession().getStore().configurationFiles().renameConfiguration(other, renamed);

            Components.run(() -> ui.autonomySetupRenamed(other, renamed));

            popUpTitleIs(popup, renamed, "after " + other + " was renamed");

            // UNLOADED: today's title again
            unloadAutonomy();

            popUpTitleIs(popup, null, "after autonomy was unloaded");
        }
        finally
        {
            Components.run(popup::dispose);

            // As the window started: the configuration loaded
            if (ui.getActiveDiagramConfiguration() == null) loadConfiguration(first);
        }
    }

    /**
     * The window's own render of the active locomotive keeps the configuration in a pop-up's title (FR-127): the render
     * with a locomotive active adds its text after the page, the one with none takes it off.  The title is set to
     * something else first, and the render waited for through the window's futures.
     *
     * MUTATION: set either title from the page alone in the render.
     */
    @Test(priority = 1)
    public void testALocomotiveRenderKeepsTheConfigurationInAPopUpTitle() throws Exception
    {
        final String loaded = theResumedConfiguration();

        assertNotNull(loaded, "precondition: the start-up resume loaded no configuration, so there is none to keep");

        final JCheckBoxMenuItem tick = MainWindow.part(ui, "activeLocInTitle");
        final Locomotive was = MainWindow.part(ui, "activeLoc");
        final boolean ticked = tick.isSelected();

        final Locomotive loc = was != null || model.getLocList().isEmpty() ? was
            : model.getLocByName(model.getLocList().get(0));

        if (loc == null) throw new AssertionError("the fixture has no locomotive to make active");

        final LayoutPopupWindow popup = openedByTheMediumButton("the Medium button opened no pop-up window");

        try
        {
            // The tick set, and not toggled: the setting is the operator's
            Components.run(() -> tick.setSelected(true));

            final String page = popup.getLayoutTitle();

            // WITH A LOCOMOTIVE: the page, the configuration, then the locomotive's text
            drawTheLocomotive(loc, popup);

            final String[] title = new String[2];

            Components.run(() ->
            {
                title[0] = popup.getTitle();
                title[1] = ui.getWindowTitleString();
            });

            assertTrue(title[1].contains(loc.getName()), "precondition: the window's title text does not carry the active"
                + " locomotive " + loc.getName() + ": '" + title[1] + "'");

            assertEquals(title[0], I18n.f("app.ui.windowPopupTitleConfiguration", page, loaded)
                + title[1], "the pop-up's title after the render with " + loc.getName() + " active");

            // WITH NONE: the locomotive's text off, the configuration still in
            drawTheLocomotive(null, popup);

            Components.run(() -> title[0] = popup.getTitle());

            assertEquals(title[0], I18n.f("app.ui.windowPopupTitleConfiguration", page, loaded),
                "the pop-up's title after the render with no locomotive active");
        }
        finally
        {
            Components.run(() -> tick.setSelected(ticked));
            drawTheLocomotive(was, popup);
            Components.run(popup::dispose);
        }
    }

    /** Draws the main window's locomotive again with this one active, or none, over a stale title of the pop-up. */
    private static void drawTheLocomotive(Locomotive active, LayoutPopupWindow popup) throws Exception
    {
        Components.waitForTheLocRender(ui);
        MainWindow.set(ui, "activeLoc", active);

        Components.run(() ->
        {
            popup.setTitle("stale");
            ui.repaintLoc(true, null);
        });

        Components.waitForTheLocRender(ui);
    }

    /**
     * The configuration the start-up resume loaded, waited for: it is posted behind the window's set-up, and a claim
     * run on its own reaches it first.
     *
     * @return its name, or null if nothing loaded in fifteen seconds
     */
    private static String theResumedConfiguration() throws Exception
    {
        Components.waitFor(() -> ui.getActiveDiagramConfiguration() != null, 15000);
        Components.drain(1);

        return ui.getActiveDiagramConfiguration();
    }

    /**
     * Stops using autonomy, the way the Autonomy menu does.
     */
    private void unloadAutonomy() throws Exception
    {
        final boolean unloaded = Components.onTheEventThread(() -> ui.autonomyLifecycle().unloadAutonomy());

        Components.drain(10);

        assertTrue(unloaded, "precondition: Stop Using Autonomy was declined");

        assertNull(ui.getActiveDiagramConfiguration(), "precondition: a configuration is still loaded");
    }

    /**
     * Loads a configuration the way the Autonomy menu does.
     *
     * @param name the configuration
     */
    private void loadConfiguration(final String name) throws Exception
    {
        Components.run(() -> ui.getAutonomyViewerPanel().load(name, false));

        Components.drain(10);
    }

    /**
     * What a pop-up's title says about the configuration (FR-127).
     *
     * @param popup the window
     * @param configuration the one loaded, or null for none
     * @param when what has just happened, for the message
     */
    private void popUpTitleIs(final LayoutPopupWindow popup, String configuration, String when)
        throws Exception
    {
        Components.drain(10);

        final String[] title = new String[2];

        Components.run(() ->
        {
            title[0] = popup.getTitle();
            title[1] = popup.getLayoutTitle();
        });

        if (configuration != null)
        {
            // The page taken out first: a configuration called "Main" is in every title of the page "1 - Main"
            assertTrue(title[0].contains(title[1]) && title[0].replace(title[1], "").contains(configuration), "the"
                + " pop-up's title '" + title[0] + "' does not name both the page " + title[1] + " and the configuration "
                + configuration + " " + when + " (FR-127)");
        }

        String expected = configuration == null ? title[1]
            : I18n.f("app.ui.windowPopupTitleConfiguration", title[1], configuration);

        assertEquals(title[0], expected + ui.getWindowTitleString(), "the pop-up's title " + when);
    }

    /**
     * The main window's diagram scrolls half a square at a time on both axes, at each of the three sizes (MT-726,
     * MT-727): each scroll bar steps half the shown size, and a notch of the wheel moves the diagram three of those
     * steps.
     *
     * MUTATION: leave the main window's scroll bars at their pixel step, step a whole square, or step every size as
     * Small, and this fails.
     */
    @Test
    public void testTheDiagramScrollsHalfASquareAtATime() throws Exception
    {
        final JComboBox<Object> list = MainWindow.part(ui, "SizeList");
        final Map<String, Integer> sizes = MainWindow.part(ui, "layoutSizes");
        final JScrollPane area = MainWindow.part(ui, "LayoutArea");

        final Object was = list.getSelectedItem();

        try
        {
            for (int i = 0; i < list.getItemCount(); i++)
            {
                final Object choice = list.getItemAt(i);

                final int size = sizes.get(String.valueOf(choice));

                Components.run(() -> list.setSelectedItem(choice));

                Settle.theDiagram(ui);

                final int[] seen = new int[4];

                Components.run(() ->
                {
                    JScrollBar down = area.getVerticalScrollBar();

                    seen[0] = down.getUnitIncrement(1);
                    seen[1] = area.getHorizontalScrollBar().getUnitIncrement(1);

                    // and a notch of the wheel, where the diagram runs on below the window
                    seen[2] = -1;

                    if (down.isVisible() && down.getBlockIncrement(1) >= 3 * (size / 2))
                    {
                        down.setValue(0);

                        area.dispatchEvent(new MouseWheelEvent(area, MouseEvent.MOUSE_WHEEL,
                            System.currentTimeMillis(), 0, 10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL,
                            3, 1));

                        seen[2] = down.getValue();
                        seen[3] = Math.min(3 * (size / 2), down.getMaximum() - down.getVisibleAmount());

                        down.setValue(0);
                    }
                });

                assertEquals(seen[0], size / 2, "at " + choice + " the diagram scrolls down " + seen[0] + " pixels a step,"
                    + " not half a square - Adam: \"Make it half a square at a time\"");

                assertEquals(seen[1], size / 2, "at " + choice + " the diagram scrolls across " + seen[1] + " pixels a"
                    + " step, not half a square");

                if (seen[2] >= 0)
                {
                    assertEquals(seen[2], seen[3], "at " + choice + " a notch of the wheel moved the diagram " + seen[2]
                        + " pixels, not three half squares");
                }
            }
        }
        finally
        {
            Components.run(() -> list.setSelectedItem(was));

            Settle.theDiagram(ui);
        }
    }

    /**
     * A diagram popped out of the main window scrolls half a square at a time on both axes too (MT-726, MT-727): the
     * Medium button's window steps 23 pixels each way.
     *
     * MUTATION: leave the pop-up's scroll bars at their pixel step, or step it down only, and this fails.
     */
    @Test
    public void testAPoppedOutDiagramScrollsHalfASquareAtATime() throws Exception
    {
        final LayoutPopupWindow popup = openedByTheMediumButton(
            "precondition: the Medium button opened no pop-up window");

        try
        {
            final int half = ProgramConstants.integer(TrainControlUI.class, "MEDIUM_TILE_SIZE") / 2;
            final JScrollPane pane = Components.find(popup.getContentPane(), JScrollPane.class, null);

            final int[] seen = new int[2];

            Components.run(() ->
            {
                seen[0] = pane.getVerticalScrollBar().getUnitIncrement(1);
                seen[1] = pane.getHorizontalScrollBar().getUnitIncrement(1);
            });

            assertEquals(seen[0], half, "the Medium pop-up scrolls down " + seen[0]
                + " pixels a step, not half a square");

            assertEquals(seen[1], half, "the Medium pop-up scrolls across " + seen[1]
                + " pixels a step, not half a square");
        }
        finally
        {
            Components.run(popup::dispose);
        }
    }

    /**
     * The autonomy editor's Show Trains switch hides the trains on its diagram (FR-119), independently of the viewer: a
     * square with a train standing on it draws it while its switch says yes and not while it says no, and a square no
     * switch was given, as on the track diagram, draws it.
     *
     * MUTATION: let a square draw its train whatever its switch says, and this fails.
     */
    @Test
    public void testTheEditorsShowTrainsSwitchHidesItsTrains() throws Exception
    {
        Display.needed("rendering a diagram needs a display");

        for (int size : new int[] {30, 60})
        {
            int drawn = trainInk(size, null);

            assertTrue(drawn > 0, "precondition: a square with a train standing on it at " + size + " pixels drew nothing");
            assertEquals(trainInk(size, () -> true), drawn, "a square whose"
                + " switch says to show the trains drew them differently at " + size + " pixels");
            assertEquals(trainInk(size, () -> false), 0, "a square whose switch"
                + " says to hide the trains still drew its train at " + size + " pixels - Adam: \"have a \"show trains\""
                + " checkbox that toggles the locomotive icons\"");
        }
    }

    /**
     * The non-white pixels of a diagram of one square with a train standing on it, the square given this switch, or none.
     */
    private static int trainInk(int size, BooleanSupplier switched)
    {
        JPanel grid = aWhiteDiagramContainer(size * 3);
        LayoutLabel square = new LayoutLabel(null, null, size, null, false);

        square.setBounds(size, size, size, size);
        square.setAutonomyOverlay(TileOverlay.parked(TilePorts.Side.E));

        if (switched != null) square.setTrainsShown(switched);

        grid.add(square);

        return Pixels.count(painted(Color.WHITE, grid), rgb -> (rgb & 0xFFFFFF) != 0xFFFFFF);
    }

    /**
     * The halo is drawn round writing that shares its square with track (MT-716).
     *
     * Such writing is set as HTML (`<html><br>` and the words) to stand a line below the square, so the halo has to be
     * drawn from the words inside the HTML too: white on black, and the words' own blue inside it, a line down.
     *
     * MUTATION: skip HTML again, and this fails.
     */
    @Test
    public void testWritingThatSharesItsSquareHasAHaloToo()
    {
        for (int size : new int[] {30, 60})
        {
            StationCaption text = new StationCaption();

            text.setText("<html><br>Yard&nbsp;Two</html>");
            text.setForeground(Color.BLUE);
            text.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, size / 2));
            text.setHalo(true);
            text.setSize(text.getPreferredSize());

            BufferedImage shot = painted(Color.BLACK, text);

            int white = Pixels.count(shot, rgb -> isWhite(rgb));
            int blue = Pixels.count(shot, rgb -> isBlueWriting(rgb));

            Rectangle halo = Pixels.bounds(shot, rgb -> isWhite(rgb));
            Rectangle words = Pixels.bounds(shot, rgb -> isBlueWriting(rgb));

            assertTrue(blue > 10, "precondition: the writing's own blue does not show at " + size + " pixels");

            assertTrue(words.y > text.getHeight() / 3, "precondition: the HTML did not put the writing a line down at "
                + size + " pixels - its top is at " + words.y + " of " + text.getHeight());

            assertTrue(white > 20, "writing that shares its square with track, at " + size + " pixels, showed " + white
                + " pixels of white over black - no halo (Adam: \"Check tiles that are not just only text, but have"
                + " something else on them plus text.\")");

            // round the words where they are drawn: its top and bottom a stroke beyond theirs, its left beside theirs
            int reach = Math.max(2, size / 6) + 2;

            int above = words.y - halo.y;
            int below = halo.y + halo.height - (words.y + words.height);

            assertTrue(above >= 0 && above <= reach && below >= 0 && below <= reach
                && Math.abs(halo.x - words.x) <= reach,
                "the halo at " + size + " pixels is not round the words: white rows " + halo.y + "-"
                + (halo.y + halo.height - 1) + " from column " + halo.x + ", the words' rows " + words.y + "-"
                + (words.y + words.height - 1) + " from column " + words.x);
        }
    }

    private static boolean isBlueWriting(int rgb)
    {
        return blue(rgb) > 200 && red(rgb) < 90 && green(rgb) < 90;
    }

    /**
     * A train standing at its home is shown by a little house on the Auto tab, not by a teal badge (MT-709), in the
     * same spot as the (i): `AutonomyLocomotiveStatus.markFor` chooses the card's mark.
     *
     * MUTATION: put the house away, and this fails.
     */
    @Test
    public void testATrainAtHomeShowsAHouseNotTeal() throws Exception
    {
        Icon house = markFor(true, false);
        Icon info = markFor(false, true);
        Icon both = markFor(true, true);

        assertNull(markFor(false, false), "a card with nothing to say carries a mark");

        assertNotNull(house, "a train at its home carries no mark - Adam: \"put a little house icon below it\"");
        assertNotNull(info, "a card with a reason to hover for lost its (i)");
        assertNotNull(both, "a train at its home with a reason to hover for carries no mark");

        assertTrue(both.getIconWidth() > Math.max(house.getIconWidth(), info.getIconWidth()),
            "a train at its home with a reason to hover for does not show both the house and the (i)");

        assertTrue(house.getIconHeight() <= 16 && house.getIconHeight() >= 10, "the house is " + house.getIconHeight()
            + " pixels tall, not the (i)'s size");

        // drawn, and in the tab's blue
        int ink = Pixels.count(Pixels.of(house), argb -> alpha(argb) > 200 && blue(argb) > red(argb) + 60);

        assertTrue(ink > 20, "the house draws " + ink + " pixels of blue");
    }

    /** The mark an Auto tab card carries for a train at its home, or with a reason to hover for. */
    private static Icon markFor(boolean atHome, boolean reason)
    {
        return Reflect.call(AutonomyLocomotiveStatus.class, null, "markFor", atHome, reason);
    }

    /**
     * The grid gives the halo to every label it does not make a pill - the user's own writing, and an old file's
     * station label autonomy cannot act on - and to no pill, which has its own fill.  Asked of the grid's source, where
     * every label on the diagram is built.
     *
     * MUTATION: build the labels without the halo, and this fails.
     */
    @Test
    public void testTheGridGivesEveryLabelThatIsNotAPillAHalo() throws Exception
    {
        assertTrue(SourceOf.allCode().contains("text.setHalo(!text.isPill());"), "the grid builds its labels without a halo - Adam:"
            + " \"Give regular text labels on the track diagram (.text) the same halo as address labels\"");
    }

    /**
     * The tunnel portal's wall is near white, #EEEEEE, one pixel wider each side at 30 and two at 60, and the arch is
     * still the track's width, 8 and 16 (FR-134).  Read below the arch's curve, row 12 at 30, row 25 at 60.
     *
     * MUTATION: put the old tunnel art back.
     */
    @Test
    public void testTheTunnelsWallIsWider() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            BufferedImage art = icon(size, "tunnel");

            int row = size >= 60 ? 25 : 12, wall = size >= 60 ? 7 : 3, arch = size >= 60 ? 16 : 8;

            List<int[]> runs = new ArrayList<>();

            for (int x = 0; x < size; x++)
            {
                int kind = (art.getRGB(x, row) & 0xFFFFFF) == 0xEEEEEE ? 1 : (art.getRGB(x, row) & 0xFFFFFF) == 0 ? 2 : 0;

                if (!runs.isEmpty() && runs.get(runs.size() - 1)[0] == kind) runs.get(runs.size() - 1)[1]++;
                else runs.add(new int[] {kind, 1});
            }

            StringBuilder said = new StringBuilder();

            for (int[] run : runs) said.append(run[0] == 1 ? "L" : run[0] == 2 ? "#" : ".").append(run[1]).append(' ');

            List<Integer> walls = new ArrayList<>();

            for (int[] run : runs) if (run[0] == 1) walls.add(run[1]);

            assertEquals(walls, Arrays.asList(wall, wall), "the tunnel's wall at " + size + " pixels, across row "
                + row + ": " + said + "- Adam asked for it #EEEEEE, and a pixel wider each side again at 30, two at 60 (\"Go for"
                + " C at +1\")");

            int between = 0;

            for (int i = 0; i < runs.size(); i++)
            {
                if (runs.get(i)[0] == 1 && i + 2 < runs.size() && runs.get(i + 2)[0] == 1) between = runs.get(i + 1)[1];
            }

            assertEquals(between, arch, "the tunnel's arch at " + size + " pixels is no longer the track's width: " + said);
        }
    }

    /**
     * The turntable's bridge carries the straight's own dash: down its middle column, every row between the edges of
     * the straight's band is the straight's, so the gray is as high as on every other track (Adam, MT-1071: "make the
     * gray inside the middle track the same thickness (height) as other gray").
     *
     * MUTATION: draw the bridge's dash 2.8 units high again, as D192 first did, and this fails.
     */
    @Test
    public void testTheTurntablesDashIsAsHighAsTheStraights() throws Exception
    {
        for (int size : new int[] {30, 60, 120})
        {
            BufferedImage straight = icon(size, "straight"), turntable = icon(size, "turntable");

            List<Integer> band = bandOf(straight);

            assertTrue(band.size() > 4, "precondition: the straight at " + size + " has no band at its west edge");

            // the band's gray edge, a row at 30 and 60 and two at 120, is the bridge's black on the turntable
            int edge = 0;

            while (straight.getRGB(0, band.get(edge)) == straight.getRGB(0, band.get(0))) edge++;

            for (int y = band.get(edge); y <= band.get(band.size() - 1 - edge); y++)
            {
                assertEquals(hex(turntable.getRGB(size / 2, y)), hex(straight.getRGB(size / 2, y)),
                    "the turntable's dash at " + size
                    + " is not the straight's at row " + y + " (MT-1071)");
            }
        }
    }

    /** The rows a straight's track covers at its west edge. */
    private static List<Integer> bandOf(BufferedImage straight)
    {
        List<Integer> band = new ArrayList<>();

        for (int y = 0; y < straight.getHeight(); y++)
        {
            if ((straight.getRGB(0, y) & 0xFFFFFF) != 0xFFFFFF) band.add(y);
        }

        return band;
    }

    /**
     * The link, the two signal tiles, the uncoupler and the turntable's four straight tracks meet the straight beside
     * them with no seam: the band's rows where the track comes in are the straight's own, at both sizes (FR-135, D192),
     * since an edge row of another shade would be a stripe between two straights.
     *
     * MUTATION: put the old Large signal back, or draw the link's shaft, the uncoupler's band or the turntable's tracks
     * pure black to the edge, and this fails.
     */
    @Test
    public void testTheLinkAndTheSignalsMeetTheStraightWithNoSeam() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            BufferedImage straight = icon(size, "straight");

            List<Integer> band = bandOf(straight);

            assertFalse(band.isEmpty(), "precondition: the straight at " + size + " has no band at its west edge");

            BufferedImage link = icon(size, "link"), turntable = icon(size, "turntable");
            BufferedImage uncoupler = icon(size, "decouple");

            for (int y : band)
            {
                String want = hex(straight.getRGB(0, y));
                assertEquals(hex(link.getRGB(0, y)), want, "the link at " + size
                    + " meets the track with a seam at row " + y + ": its shaft is not the straight's band there (FR-135)");

                for (int[] at : new int[][] {{0, y}, {size - 1, y}, {y, 0}, {y, size - 1}})
                {
                    assertEquals(hex(turntable.getRGB(at[0], at[1])), want, "the turntable at "
                        + size + " meets a straight with a seam at " + at[0] + "," + at[1] + " (D192)");
                }

                for (int x : new int[] {0, size - 1})
                {
                    assertEquals(hex(uncoupler.getRGB(x, y)), want, "the uncoupler at "
                        + size + " meets a straight with a seam at " + x + "," + y);
                }
            }

            int top = band.get(0), bottom = band.get(band.size() - 1);

            for (String name : new String[] {"signal", "signal_active"})
            {
                BufferedImage signal = icon(size, name);

                for (int edge : new int[] {top, bottom})
                {
                    for (int x = 0; x < size; x++)
                    {
                        assertEquals(hex(signal.getRGB(x, edge)), hex(straight.getRGB(0, edge)),
                            "the " + name + " tile at " + size + " has its band's"
                            + " edge row " + edge + " in another shade at column " + x + " - a stripe against the"
                            + " straights either side (FR-135)");
                    }
                }
            }
        }
    }

    /**
     * The link's arrow is the same drawing above and below the track, and a signal's bar is centered with both its ends
     * alike: the drawn art is symmetric (FR-135).
     *
     * MUTATION: put the old Small link or signal art back, and this fails.
     */
    @Test
    public void testTheLinkAndTheSignalsBarAreSymmetric() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            BufferedImage link = icon(size, "link");

            for (int x = 0; x < size; x++)
            {
                for (int y = 0; y < size / 2; y++)
                {
                    assertEquals(link.getRGB(x, y) & 0xFFFFFF, link.getRGB(x, size - 1 - y) & 0xFFFFFF, "the link at "
                        + size + " is not the same above the track as below it, at column " + x + ", rows " + y + " and "
                        + (size - 1 - y) + " (FR-135)");
                }
            }

            BufferedImage straight = icon(size, "straight");

            for (String name : new String[] {"signal", "signal_active"})
            {
                BufferedImage signal = icon(size, name);

                for (int y : bandOf(straight))
                {
                    for (int x = 0; x < size / 2; x++)
                    {
                        assertEquals(signal.getRGB(x, y) & 0xFFFFFF, signal.getRGB(size - 1 - x, y) & 0xFFFFFF, "the "
                            + name + " tile's bar at " + size + " is not centred, or its two ends differ, at row " + y
                            + ", columns " + x + " and " + (size - 1 - x) + " (FR-135)");
                    }
                }
            }
        }
    }

    /**
     * Green is the head's right-hand lamp and red its left, as the two lamps of a signal head - the redrawing kept them
     * where the shipped art had them (FR-135).
     *
     * MUTATION: draw both lamps in the same end, and this fails.
     */
    @Test
    public void testTheSignalsLampsAreInTheirOwnEnds() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            for (String[] lamp : new String[][] {{"signal", "G", "right"}, {"signal_active", "R", "left"}})
            {
                BufferedImage signal = icon(size, lamp[0]);

                long sum = 0, count = 0;

                // the head, above the band
                for (int y = 0; y < size / 3; y++)
                {
                    for (int x = 0; x < size; x++)
                    {
                        int rgb = signal.getRGB(x, y);

                        boolean lit = "G".equals(lamp[1]) ? green(rgb) > 200 && red(rgb) < 60
                            : red(rgb) > 200 && green(rgb) < 60;

                        if (lit)
                        {
                            sum += x;
                            count++;
                        }
                    }
                }

                assertTrue(count > 0, "precondition: no lamp in the " + lamp[0] + " head at " + size);

                double centre = sum / (double) count;

                assertTrue("right".equals(lamp[2]) ? centre > size * 0.5 : centre < size * 0.5, "the " + lamp[0]
                    + " lamp at " + size + " is not in the head's " + lamp[2] + " end: its middle is at " + centre
                    + " (FR-135)");
            }
        }
    }

    /**
     * No caption hides a way into a station (OB-607): a straight and a curve station turned every way, at 30 and 60
     * pixels, each end alone and both, open, barred and mixed, drawn as the editor's Arrivals view (no arrows), its
     * Show All (every road's arrows) and the track diagram (its own) draw them, under a caption flat or on end on the
     * station's square or any square round it.  Every pixel a way in paints solid keeps its color.
     *
     * MUTATION: drop the pass in `LayoutGrid.newDiagramContainer` that draws the ways in over the captions, and this
     * fails.
     */
    @Test(timeOut = 240000)
    public void testNoCaptionHidesAWayIn() throws Exception
    {
        Display.needed("painting a diagram needs a display");

        List<String> hidden = new ArrayList<>();

        for (componentType type : new componentType[] {componentType.FEEDBACK, componentType.FEEDBACK_CURVE})
        {
            for (int turned : new int[] {0, 1, 2, 3})
            {
                for (int size : new int[] {30, 60})
                {
                    LayoutLabel station = aStation(type, turned, size);

                    hidden.addAll(Components.onTheEventThread(() -> hiddenWaysIn(station, size)));
                }
            }
        }

        assertTrue(hidden.isEmpty(), "a caption hides part of a way into a station - the yellow arrow under"
            + " TopMainR1Inter's name (OB-607)\n  " + String.join("\n  ", hidden.subList(0, Math.min(8, hidden.size())))
            + "\n  (" + hidden.size() + " in all)");
    }

    /** A sensor's square, with its picture on it. */
    private static LayoutLabel aStation(componentType type, int turned, int size) throws Exception
    {
        LayoutDiagramComponent c = new LayoutDiagramComponent(
            type, 2, 2, turned, 0, 12, 11, Accessory.accessoryDecoderType.MM2);

        LayoutLabel.imageCache().putIfAbsent(c.getImageKey(size, false), c.getImage(size, false));

        LayoutLabel station = Components.onTheEventThread(() -> new LayoutLabel(c, null, size, null, false));

        // its picture is set in an invokeLater
        Components.drain(5);

        return station;
    }

    /** Five squares by five with the station on the middle one. */
    private static JPanel aGridAround(LayoutLabel station, int size)
    {
        JPanel grid = aDiagramContainer(5 * size);

        station.setBounds(2 * size, 2 * size, size, size);
        grid.add(station);

        return grid;
    }

    /** Whether a pixel is in a color of a way in: its open yellow, that arrow's edge, or a barred one's gray. */
    private static boolean isAWayIn(int rgb)
    {
        return Pixels.within(rgb, 0xFFCD00, 8) || Pixels.within(rgb, 0x3C2D00, 8) || Pixels.within(rgb, 0x8C8C8C, 8);
    }

    /** What each caption hides of this station's ways in, as one line a case; a case with no solid pixel says so. */
    private static List<String> hiddenWaysIn(LayoutLabel station, int size)
    {
        LayoutDiagramComponent c = station.getComponent();
        List<String> out = new ArrayList<>();
        List<TilePorts.Route> roads = TilePorts.ports(c.getType(), c.getOrientation(), 0);
        TilePorts.Route road = roads.get(0);
        TileAnnotation.Badge badge =
            new TileAnnotation.Badge(true, false, false, false, true, road.getA(), road.getB());

        JPanel grid = aGridAround(station, size);

        StationCaption caption = aLongCaption(size);

        for (int view = 0; view < 3; view++)
        {
            List<TileAnnotation.Mark> marks = new ArrayList<>();

            for (TilePorts.Route each : roads)
            {
                marks.add(new TileAnnotation.Mark(each.getA(), each.getB(), view == 1
                    ? TileGraph.Direction.TOWARD_A
                    : TileGraph.Direction.BOTH));
            }

            for (int open = 0; open < 8; open++)
            {
                // both ends, open, barred and mixed; then each end alone, open and barred
                List<TileAnnotation.Arrival> ways = open < 4
                    ? Arrays.asList(new TileAnnotation.Arrival(road.getA(), (open & 1) == 1),
                        new TileAnnotation.Arrival(road.getB(), (open & 2) == 2))
                    : Collections.singletonList(
                        new TileAnnotation.Arrival(open < 6 ? road.getA() : road.getB(), open % 2 == 1));

                String name = c.getType() + " turned " + c.getOrientation() + " at " + size + ", view " + view + ", "
                    + ways;

                station.setAutonomyAnnotation(new TileAnnotation(view == 0 ? null : marks, -1, false, badge, false,
                    c.getType() != componentType.FEEDBACK, false, null, view == 2, null));
                BufferedImage bare = painted(Color.WHITE, grid);

                station.setAutonomyAnnotation(new TileAnnotation(view == 0 ? null : marks, -1, false, badge, false,
                    c.getType() != componentType.FEEDBACK, false, null, view == 2, ways));
                BufferedImage drawn = painted(Color.WHITE, grid);

                // the pixels a way in paints solid: in one of its colors, where the square alone is not
                List<java.awt.Point> solid = new ArrayList<>();

                for (int x = 2 * size; x < 3 * size; x++)
                {
                    for (int y = 2 * size; y < 3 * size; y++)
                    {
                        int rgb = drawn.getRGB(x, y);

                        if (!isAWayIn(rgb) || Pixels.within(rgb, bare.getRGB(x, y), 64)) continue;

                        solid.add(new java.awt.Point(x, y));
                    }
                }

                if (solid.isEmpty()) out.add("precondition: no solid pixel of a way in, " + name);

                for (int square = 0; square < 18; square++)
                {
                    int cx = 1 + square % 3, cy = 1 + square / 3 % 3;
                    boolean onEnd = square >= 9;

                    placeCaption(caption, size, square);
                    grid.add(caption, 0);

                    BufferedImage under = painted(Color.WHITE, grid);

                    grid.remove(caption);

                    int lost = 0;

                    for (java.awt.Point at : solid)
                    {
                        if (!Pixels.within(under.getRGB(at.x, at.y), drawn.getRGB(at.x, at.y), 16)) lost++;
                    }

                    if (lost > 0)
                    {
                        out.add(name + ": " + lost + " of " + solid.size() + " pixels under a caption "
                            + (onEnd ? "on end" : "flat") + " on the square " + (cx - 2) + "," + (cy - 2) + " from it");
                    }
                }
            }
        }

        return out;
    }

    /**
     * A train on a station's square is drawn over its ways in where a caption lies over both (OB-610): trains cover
     * arrows, also over a caption.  Every pixel where the train's solid ink meets a solid arrow under the pill keeps
     * the train's color.
     *
     * MUTATION: swap the arrivals-over-captions and trains-over-captions loops in `LayoutGrid.newDiagramContainer`,
     * and this fails.
     */
    @Test(timeOut = 240000)
    public void testATrainCoversTheWaysInUnderACaption() throws Exception
    {
        Display.needed("painting a diagram needs a display");

        int[] counts = new int[5];

        // a straight station: on a curve the icon meets no arrow
        for (int turned : new int[] {0, 1, 2, 3})
        {
            for (int size : new int[] {30, 60})
            {
                LayoutLabel station = aStation(componentType.FEEDBACK, turned, size);

                int[] each = Components.onTheEventThread(() -> arrowsOverTheTrain(station, size));

                for (int i = 0; i < counts.length; i++) counts[i] += each[i];
            }
        }

        // each train on its own: one the pass stopped drawing would otherwise just leave the count (vob610 V1)
        for (int train = 2; train < counts.length; train++)
        {
            assertTrue(counts[train] > 0, "precondition: no caption placement put train " + (train - 2)
                + "'s ink on an arrow under the pill, so nothing below can mean anything for it");
        }

        assertEquals(counts[1], 0, "an arrow into the station is drawn over the train where a caption lies over both:"
            + " " + counts[1] + " of " + counts[0] + " pixels lost the train's color (OB-610)");
    }

    /**
     * For a train parked facing either way or running on a station with one way in barred, under the caption on each
     * square round it: {pixels where the train's ink meets an arrow under the pill, those not in the train's color,
     * the first count for each of the three trains}.
     */
    private static int[] arrowsOverTheTrain(LayoutLabel station, int size)
    {
        LayoutDiagramComponent c = station.getComponent();
        TilePorts.Route road = TilePorts.ports(c.getType(), c.getOrientation(), 0).get(0);
        TileAnnotation.Badge badge =
            new TileAnnotation.Badge(true, false, false, false, true, road.getA(), road.getB());
        List<TileAnnotation.Arrival> ways = Arrays.asList(
            new TileAnnotation.Arrival(road.getA(), true), new TileAnnotation.Arrival(road.getB(), false));

        JPanel grid = aGridAround(station, size);

        StationCaption caption = aLongCaption(size);
        int[] counts = new int[5];
        TileOverlay[] trains = {
            TileOverlay.parked(road.getA()),
            TileOverlay.parked(road.getB()),
            new TileOverlay(TileOverlay.State.ACTIVE, true, true, null)};

        for (int square = 0; square < 18 * trains.length; square++)
        {
            placeCaption(caption, size, square % 18);
            grid.add(caption, 0);

            // none, arrows only, train only, both
            BufferedImage[] shots = new BufferedImage[4];

            for (int shot = 0; shot < 4; shot++)
            {
                station.setAutonomyAnnotation(new TileAnnotation(null, -1, false, badge, false, false, false, null,
                    false, (shot & 1) == 1 ? ways : null));
                station.setAutonomyOverlay((shot & 2) == 2 ? trains[square / 18] : null);
                shots[shot] = painted(Color.WHITE, grid);
            }

            grid.remove(caption);

            // the train alone, as the container draws it over the captions
            BufferedImage icon = Pixels.on(null, 5 * size, 5 * size, station::paintTrainOverCaptions);

            Rectangle pill = caption.drawnBounds();
            pill.translate(caption.getX(), caption.getY());
            pill = pill.intersection(station.getBounds());

            for (int x = pill.x; x < pill.x + pill.width; x++)
            {
                for (int y = pill.y; y < pill.y + pill.height; y++)
                {
                    int none = shots[0].getRGB(x, y), arrow = shots[1].getRGB(x, y), train = shots[2].getRGB(x, y);

                    // the icon's solid ink, not a wash or an edge an arrow shows through
                    boolean ink = alpha(icon.getRGB(x, y)) >= 220;

                    if (!isAWayIn(arrow) || Pixels.within(arrow, none, 64) || !ink
                        || Pixels.within(arrow, train, 64)) continue;

                    counts[0]++;
                    counts[2 + square / 18]++;

                    if (!Pixels.within(shots[3].getRGB(x, y), train, 32)) counts[1]++;
                }
            }
        }

        return counts;
    }

    /** The long resting pill caption hiddenWaysIn puts round a station, at this square size. */
    private static StationCaption aLongCaption(int size)
    {
        return aPill("TopMainR1Inter", gridPoints(size), StationCaption.restingFill(), size, false);
    }

    /** Places the caption as LayoutGrid places one on a square round (2, 2): 0-8 flat, 9-17 on end, row by row. */
    private static void placeCaption(StationCaption caption, int size, int square)
    {
        int cx = 1 + square % 3, cy = 1 + square / 3 % 3;
        boolean onEnd = square >= 9;
        int back = onEnd ? 0 : size, up = onEnd ? size : 0;

        caption.setRotated(onEnd);
        caption.setTileGeometry(size, back, up, StationCaption.captionOffset(size, caption.lineHeight()));

        Dimension wide = caption.getPreferredSize();

        caption.setBounds(cx * size - back, cy * size - up, wide.width, wide.height);
    }

}
