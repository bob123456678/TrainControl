package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import support.Components;

/**
 * `EditorClicks` on fixture sessions, its panel never shown: what a click with no tool armed does to a crossing, a
 * switch and a station's sensor.  Its integration claims are `core.testTwoYsMakeACrossing`'s clicks.
 */
public class testEditorClicks
{
    private File folder;
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("tc-editor-clicks").toFile();
        session = new AutonomySession(folder);
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        deleteAll(folder);
    }

    /**
     * A click on either square of a crossing steps both its tracks together: from both open, one track one way with
     * the other still both ways, and the next click on the other square carries on from there.
     *
     * MUTATION: in `EditorClicks.cycle`, drop the crossing's branch (`crossingPartner(target) != null`), so the
     * crossing steps its arms as a switch would, and this fails.
     */
    @Test
    public void testAClickOnACrossingStepsBothTracksTogether() throws Exception
    {
        LayoutDiagram page = page();

        // Two permanent Ys toe to toe (OB-320), a sensor at each of the four ends
        put(page, componentType.CUSTOM_PERM_Y, 5, 5, 0, 0);
        put(page, componentType.CUSTOM_PERM_Y, 5, 6, 2, 0);
        sensors(page, new int[][] {{4, 5, 0}, {6, 5, 0}, {4, 6, 0}, {6, 6, 0}});
        open(page);

        AutonomyEditorPanel panel = panel();

        assertEquals(edges(), set("4,5>6,6", "6,6>4,5", "6,5>4,6", "4,6>6,5"), "precondition: both tracks run both ways");

        click(panel, new TileKey("main", 5, 5));
        assertEquals(edges(), set("4,5>6,6", "6,5>4,6", "4,6>6,5"),
            "the first click on the crossing does not leave one track one way and the other both ways");

        click(panel, new TileKey("main", 5, 6));
        assertEquals(edges(), set("6,6>4,5", "6,5>4,6", "4,6>6,5"),
            "a click on the crossing's other square does not carry on from where the first left it");
    }

    /**
     * A click on a switch steps the arms it lets trains leave by, round again to where they began, passing every arm
     * shut on the way.
     *
     * MUTATION: in `EditorClicks.cycleBranching`, take `states.get(at)` as the next state, and this fails.
     */
    @Test
    public void testAClickOnASwitchStepsThroughItsArms() throws Exception
    {
        LayoutDiagram page = page();

        // A Y, toe south at 5,5, a sensor off each of its three arms
        page.addComponent(componentType.SWITCH_Y, 5, 5, 0, 10, 10, 10,
            org.traincontrol.base.Accessory.accessoryDecoderType.MM2, null);
        sensors(page, new int[][] {{4, 5, 0}, {6, 5, 0}, {5, 6, 1}});
        open(page);

        AutonomyEditorPanel panel = panel();
        TileKey y = new TileKey("main", 5, 5);
        Map<RouteId, TilePorts.Route> routes = session.directions().getRoutes(y);
        List<TilePorts.Side> arms = EditorClicks.armsOf(routes);

        assertEquals(routes.size(), 2, "precondition: the Y is not two roads");

        int untouched = mask(panel, y, routes, arms);
        List<Integer> seen = new ArrayList<>();

        for (int click = 0; click < 16; click++)
        {
            click(panel, y);
            seen.add(mask(panel, y, routes, arms));

            if (seen.get(seen.size() - 1) == untouched) break;
        }

        assertNotEquals(seen.get(0).intValue(), untouched, "the first click left the arms as they were: " + seen);
        assertEquals(seen.get(seen.size() - 1).intValue(), untouched,
            "the clicks never came back to where they began: " + seen);
        assertTrue(seen.contains(0), "the clicks never shut every arm: " + seen);
    }

    /**
     * A station's sensor square only opens Station Settings, changing no direction, while the track beside it turns.
     *
     * MUTATION: in `EditorClicks.clickChangesDirections`, drop `panel.session.stations().isSensorSquare(target) ||`, and this fails.
     */
    @Test
    public void testASensorsClickOnlyOpensWhileItsTrackTurns() throws Exception
    {
        session = aStationRun(folder, "Clicks", 3);

        AutonomyEditorPanel panel = panel();
        TileKey sensor = new TileKey("main", 1, 1), track = new TileKey("main", 3, 1);

        assertFalse(Components.onTheEventThread(() -> panel.clicks.clickChangesDirections(sensor)),
            "a click on a station's sensor is offered as changing a direction, though it only opens Station Settings");
        assertTrue(Components.onTheEventThread(() -> panel.clicks.clickChangesDirections(track)),
            "a click on plain track between two stations is not offered as changing its direction");

        Set<String> before = edges();

        click(panel, track);

        assertNotEquals(edges(), before, "a click on plain track between two stations changed no direction");
    }

    /** A session on one page, "main": station sensors 64 at (1,1) and 65 east of `straights` plain squares. */
    static AutonomySession aStationRun(File folder, String name, int straights) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", straights + 4, 3, null, null);

        for (int x = 1; x <= straights + 2; x++)
        {
            boolean end = x == 1 || x == straights + 2;

            put(page, end ? componentType.FEEDBACK : componentType.STRAIGHT, x, 1, 0, end ? (x == 1 ? 64 : 65) : 0);
        }
        page.setPageId("1");

        AutonomySession made = new AutonomySession(folder);

        made.open(Arrays.asList(page));
        made.initialize(name);
        made.stations().setStation(new TileKey("main", 1, 1), true);
        made.stations().setStation(new TileKey("main", straights + 2, 1), true);

        return made;
    }

    /** Deletes a fixture's folder and everything in it. */
    static void deleteAll(File folder) throws IOException
    {
        try (Stream<Path> each = Files.walk(folder.toPath()))
        {
            each.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    /** A square at (x, y): MM2, no text, its raw address its address. */
    private static void put(LayoutDiagram page, componentType type, int x, int y, int orientation, int address)
        throws IOException
    {
        page.addComponent(type, x, y, orientation, 0, address, address, accessoryDecoderType.MM2, null);
    }
    private static LayoutDiagram page()
    {
        LayoutDiagram page = new LayoutDiagram("main", 12, 12, null, null);

        page.setPageId("1");

        return page;
    }

    /** Sensors at {x, y, orientation}: east-west at 0, north-south at 1. */
    private static void sensors(LayoutDiagram page, int[][] at) throws IOException
    {
        int n = 64;

        for (int[] each : at) put(page, componentType.FEEDBACK, each[0], each[1], each[2], n++);
    }

    private void open(LayoutDiagram page) throws Exception
    {
        session.open(Arrays.asList(page));
        session.initialize("Clicks");
    }

    private AutonomyEditorPanel panel()
    {
        return Components.onTheEventThread(() -> new AutonomyEditorPanel(session, "main", () -> { }));
    }

    /** A click with no tool armed, through the door the diagram calls. */
    private void click(AutonomyEditorPanel panel, TileKey square)
    {
        Components.onTheEventThread(() ->
        {
            panel.clicks.tileClicked(square, session.getGraph().getTiles().get(square), false);
            return null;
        });
    }

    private static int mask(AutonomyEditorPanel panel, TileKey y, Map<RouteId, TilePorts.Route> routes,
        List<TilePorts.Side> arms)
    {
        return Components.onTheEventThread(() -> panel.clicks.armMask(y, routes, arms));
    }

    /** Every edge of the reduction, as "x,y>x,y" from its start to its end. */
    private Set<String> edges()
    {
        Set<String> out = new TreeSet<>();

        for (GraphReducer.ReducedEdge edge : session.getReducer().getEdges())
        {
            out.add(at(edge.getStart()) + ">" + at(edge.getEnd()));
        }

        return out;
    }

    private static String at(TileKey square)
    {
        return square.getX() + "," + square.getY();
    }

    private static Set<String> set(String... edges)
    {
        return new TreeSet<>(Arrays.asList(edges));
    }
}
