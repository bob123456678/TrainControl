package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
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
     * A station's sensor wears a station badge, in its drawing too; plain track wears none.
     *
     * MUTATION: have `EditorAnnotations.badgeFor` return null for every square, and this fails.
     */
    @Test
    public void testAStationWearsItsBadge()
    {
        TileKey station = new TileKey("main", 1, 1);

        TileAnnotation.Badge badge = Components.onTheEventThread(() -> badgeFor(station));

        assertNotNull(badge, "a station's sensor has no badge");
        assertTrue(badge.isStation(), "a station's badge does not say it is a station");
        assertEquals(Components.onTheEventThread(() -> panel.annotations.annotationFor(station).getBadge()), badge,
            "the station's drawing does not carry its badge");
        assertNull(Components.onTheEventThread(() -> badgeFor(run.get(1))),
            "plain track wears a badge");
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

        Components.onTheEventThread(() ->
        {
            panel.annotations.setRunLength(follower, 8);
            return null;
        });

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

    private TileAnnotation.Badge badgeFor(TileKey square) throws Exception
    {
        java.lang.reflect.Method door = EditorAnnotations.class.getDeclaredMethod("badgeFor", TileKey.class);

        door.setAccessible(true);
        return (TileAnnotation.Badge) door.invoke(panel.annotations, square);
    }
}
