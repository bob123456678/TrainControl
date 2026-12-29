package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import support.Components;

/**
 * `EditorAnnotations` on a fixture session, its panel never shown: what it draws over a run of track between two
 * stations, their badges, and the length a run shows.  Its integration claims are
 * `core.testTheDiagramDrawsWhatTrainsMayDo`'s editor drawings.
 */
public class testEditorAnnotations
{
    private File folder;
    private AutonomySession session;
    private AutonomyEditorPanel panel;

    /** The four straights between the stations at 1,1 and 6,1. */
    private final List<TileKey> run = new ArrayList<>();

    @BeforeMethod
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("tc-editor-marks").toFile();
        session = testEditorClicks.aStationRun(folder, "Marks", 4);

        run.clear();

        for (int x = 2; x <= 5; x++) run.add(new TileKey("main", x, 1));

        panel = Components.onTheEventThread(() -> new AutonomyEditorPanel(session, "main", () -> { }));
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        testEditorClicks.deleteAll(folder);
    }

    /** A setup of this page alone, open in the editor in place of the run's. */
    private void openInTheEditor(LayoutDiagram page) throws Exception
    {
        page.setPageId("1");

        session = new AutonomySession(Files.createDirectories(new File(folder, page.getName()).toPath()).toFile());
        session.open(Collections.singletonList(page));
        session.initialize("Main");
        panel = Components.onTheEventThread(() -> new AutonomyEditorPanel(session, page.getName(), () -> { }));
    }

    /**
     * A one-way run draws its arrow once, on its leader, and every square of it answers to that leader.
     *
     * MUTATION: in `EditorAnnotations.annotationFor`, skip `marks.addAll(panel.session.directionMarks(tile))`, and
     * this fails.
     */
    @Test
    public void testAOneWayRunIsDrawnOnItsLeaderAlone()
    {
        assertTrue(session.directions().setOneWayRun(new TileKey("main", 1, 1), new TileKey("main", 6, 1)) > 0,
            "precondition: the run could not be made one-way");

        session.rebuild();

        TileKey leader = Components.onTheEventThread(() ->
        {
            panel.annotations.refreshRunLeaders();
            return panel.annotations.leaderOf(run.get(2));
        });

        assertTrue(run.contains(leader), "the run's leader " + leader + " is not one of its squares");
        assertEquals(Components.onTheEventThread(() -> panel.annotations.runTilesOf(run.get(0))),
            new LinkedHashSet<>(run), "the run's squares are not the four straights");

        for (TileKey square : run)
        {
            List<TileAnnotation.Mark> marks =
                Components.onTheEventThread(() -> panel.annotations.annotationFor(square).getMarks());

            if (square.equals(leader))
            {
                assertFalse(marks.isEmpty(), "the leader of a one-way run draws no arrow");
            }
            else
            {
                assertTrue(marks.isEmpty(), square + " draws arrows of its own, though its run's leader does: " + marks);
            }
        }
    }

    /**
     * A sensor's badge gives the same eleven answers in the autonomy editor and on the track diagram, whatever the
     * square is for; only a plain point is bare on the track diagram, and plain track is bare in both.
     *
     * MUTATION: change any one of the eleven answers in `SetupDirections.badgeOf`, or have either window hand
     * `TileAnnotation` a badge of its own (the editor's without the stop-only dot, say), and this fails.
     */
    @Test
    public void testBothWindowsDrawTheSameBadge() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("kinds", 5, 3, null, null);

        for (int x = 1; x <= 4; x++)
        {
            boolean sensor = x != 3;

            page.addComponent(sensor ? componentType.FEEDBACK : componentType.STRAIGHT, x, 1, 0, 0, sensor ? 70 + x : 0,
                sensor ? 70 + x : 0, accessoryDecoderType.MM2, null);
        }
        openInTheEditor(page);

        TileKey end = new TileKey("kinds", 1, 1), middle = new TileKey("kinds", 2, 1);

        bothDraw("plain track", new TileKey("kinds", 3, 1), null, null);

        TileAnnotation.Badge plain = badge(false, false, false, false, false, false, false, null, false);

        bothDraw("a plain point", middle, plain, null);

        use(middle, false, true, true, true, false);
        bothDraw("a point where trains may turn", middle, badge(false, false, true, false, false, true, false, null, false));

        use(middle, false, true, true, false, true);
        bothDraw("a point where trains must turn", middle, badge(false, false, true, false, false, false, false, null, false));

        use(middle, false, true, true, false, false);
        use(middle, false, false, true, false, false);
        bothDraw("a point nothing can pass", middle, badge(false, false, false, true, false, false, true, null, false));

        use(middle, true, true, true, false, false);
        bothDraw("a station without a name", middle, badge(true, false, false, false, false, false, false, null, false));

        session.getStore().setPointName(middle, "Middle");
        bothDraw("a station", middle, badge(true, false, false, false, true, false, false, null, false));

        use(middle, true, false, true, false, false);
        bothDraw("a stop-only station", middle, badge(true, false, false, false, true, false, false, null, true));

        use(middle, true, true, true, true, false);
        bothDraw("a station where trains may turn", middle, badge(true, true, false, false, true, true, false, null, false));

        use(middle, true, true, true, false, true);
        bothDraw("a station where trains must turn", middle, badge(true, true, false, false, true, false, false, null, false));

        use(middle, true, true, false, false, false);
        bothDraw("a parking berth", middle, badge(true, false, false, true, true, false, false, null, false));

        use(middle, true, true, true, false, false);
        use(middle, false, false, true, false, false);
        bothDraw("a station out of service", middle, badge(true, false, false, true, true, false, true, null, false));

        use(end, true, true, true, false, false);
        bothDraw("a station where the track ends", end, badge(true, false, false, false, false, false, false, Side.W, false));

        use(end, false, true, true, true, false);
        bothDraw("a turning point where the track ends", end, badge(false, false, true, false, false, true, false, null, false));
    }

    /**
     * A run's length typed on any square of it goes to the leader, its followers 0, and every square shows the whole.
     *
     * MUTATION: in `EditorAnnotations.setRunLength`, write `length` to `tile` alone, and this fails.
     */
    @Test
    public void testARunsLengthIsHeldByItsLeader()
    {
        TileKey leader = Components.onTheEventThread(() -> panel.annotations.leaderOf(run.get(0)));
        TileKey follower = run.get(0).equals(leader) ? run.get(3) : run.get(0);

        Components.run(() -> panel.annotations.setRunLength(follower, 8));

        int total = 0;

        for (TileKey square : run) total += session.getStore().getTileLength(square);

        assertEquals(total, 8, "the run of four does not measure the 8 typed");
        assertNotEquals(follower, leader, "precondition: the square typed on leads its run");
        assertEquals(session.getStore().getTileLength(leader), 8, "the run's leader does not hold its length");

        for (TileKey square : run)
        {
            assertEquals((int) Components.onTheEventThread(() -> panel.annotations.lengthShownFor(square)), 8,
                square + " does not show its run's whole length");
        }
    }

    /** What Station Settings writes for a square's use and its turning. */
    private void use(TileKey square, boolean stops, boolean runsThrough, boolean auto, boolean may, boolean must)
    {
        session.stations().setStopsAndRunsThrough(square, stops, runsThrough);
        session.stations().setAutoDestination(square, auto);
        session.stations().setTurning(square, may, must);
    }

    /** The badge these answers make on the straight road east to west. */
    private static TileAnnotation.Badge badge(boolean station, boolean terminus, boolean reversing, boolean parking,
        boolean named, boolean mayTurn, boolean shut, Side deadEnd, boolean stopOnly)
    {
        return new TileAnnotation.Badge(station, terminus, reversing, parking, named, Side.E, Side.W, mayTurn, shut, deadEnd,
            stopOnly);
    }

    private void bothDraw(String what, TileKey square, TileAnnotation.Badge badge)
    {
        bothDraw(what, square, badge, badge);
    }

    private void bothDraw(String what, TileKey square, TileAnnotation.Badge inTheEditor, TileAnnotation.Badge onTheDiagram)
    {
        session.rebuild();

        TileAnnotation diagram = session.directions().staticAnnotationFor(square);

        assertEquals(Components.onTheEventThread(() -> panel.annotations.annotationFor(square)).getBadge(), inTheEditor,
            what + ": the autonomy editor's badge");
        assertEquals(diagram == null ? null : diagram.getBadge(), onTheDiagram, what + ": the track diagram's badge");
    }

    /**
     * A link switched off is gray in the editor, without arrows, and on the track diagram; one that is on is not, nor is
     * plain track that carries the same flag.
     *
     * MUTATION: in `EditorAnnotations.annotationFor` or `SetupDirections.staticAnnotationOf`, drop the question
     * `isDisabledLink`, or `hasPortal` from it, and this fails.
     */
    @Test
    public void testALinkSwitchedOffIsGray() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("links", 5, 3, null, null);
        page.addComponent(componentType.LINK, 1, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.FEEDBACK, 2, 1, 0, 0, 71, 71, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.STRAIGHT, 3, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        openInTheEditor(page);

        for (int x : new int[] {1, 3})
        {
            TileKey square = new TileKey("links", x, 1);

            for (boolean off : new boolean[] {false, true})
            {
                session.directions().setPortalDisabled(square, off);

                TileAnnotation editor = Components.onTheEventThread(() -> panel.annotations.annotationFor(square));
                TileAnnotation diagram = session.directions().staticAnnotationFor(square);
                String which = (x == 1 ? "a link" : "plain track") + (off ? " switched off" : " not switched off");

                assertEquals(editor.isIgnored(), off && x == 1, which + ": gray in the editor");
                assertEquals(diagram != null && diagram.isIgnored(), off && x == 1, which + ": gray on the diagram");
                if (off && x == 1) assertTrue(editor.getMarks().isEmpty(), which + ": arrows in the editor");
            }
        }
    }
}
