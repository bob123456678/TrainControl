package org.traincontrol.automationui;

import java.nio.file.Files;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import static org.testng.Assert.*;

/**
 * `SetupDirections` on its own (FR-343).  The arrows a run draws and a direction carried along the line are claimed on
 * the diagram in `core.testTheDiagramDrawsWhatTrainsMayDo` and `ui.testADirectionCarriesOnAlongTheLine`.
 */
public class testSetupDirections
{
    /** A row of three plain squares between two stations' sensors, at 1 and 5. */
    static AutonomySession aRunOfThree() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("only", 8, 5, null, null);

        for (int x = 1; x <= 5; x++)
        {
            componentType type = x % 4 == 1 ? componentType.FEEDBACK : componentType.STRAIGHT;

            page.addComponent(type, x, 2, 0, 0, type == componentType.FEEDBACK ? x : 0,
                type == componentType.FEEDBACK ? x + 6 : 0, accessoryDecoderType.MM2, null);
        }

        page.setPageId("2");

        AutonomySession session = new AutonomySession(Files.createTempDirectory("fr343d").toFile());

        session.open(java.util.Arrays.asList(page));
        session.initialize("Directions");

        for (int x : new int[] {1, 5}) session.stations().setStation(new TileKey("only", x, 2), true);

        session.save();
        return session;
    }

    /**
     * The three squares are one run, spoken for by one of them: the others follow it and draw no arrows of their own.
     *
     * MUTATION: in `followsItsRun`, let the run's first square follow it too, and this fails.
     */
    @Test
    public void testARunSpeaksThroughOneSquare() throws Exception
    {
        AutonomySession session = aRunOfThree();
        Map<TileKey, TileKey> leaders = session.directions().runLeaders();

        assertEquals(leaders.size(), 3, "the plain squares are not one run: " + leaders);
        assertEquals(new HashSet<>(leaders.values()).size(), 1, "the run has more than one first square: " + leaders);

        TileKey leader = leaders.values().iterator().next();

        for (TileKey square : leaders.keySet())
        {
            assertEquals(session.directions().followsItsRun(square), !square.equals(leader), square + " of " + leader);
        }

        assertTrue(session.directions().canRunOneWay(leader), "a run of three cannot be made one way");
    }

    /**
     * An unrestricted run draws one arrow, in its middle, so it is not crowded against either sensor.
     *
     * MUTATION: in `flowMarks`, put the arrow on the run's first step, and this fails.
     */
    @Test
    public void testTheRunsArrowIsInItsMiddle() throws Exception
    {
        AutonomySession session = aRunOfThree();

        assertEquals(session.directions().flowMarks().keySet(), Collections.singleton(new TileKey("only", 3, 2)),
            "the run's arrow is not on its middle square");
    }

    /**
     * A direction set on a run goes on its three squares and marks the session edited.
     *
     * MUTATION: in `directionsTouched`, drop `owner.touched()`, and this fails.
     */
    @Test
    public void testADirectionOnARunMarksTheSessionEdited() throws Exception
    {
        AutonomySession session = aRunOfThree();
        TileKey leader = session.directions().runLeaders().values().iterator().next();
        RouteId road = session.directions().getRoutes(leader).keySet().iterator().next();

        assertFalse(session.isDirty(), "precondition: the session starts edited");
        assertEquals(session.directions().setRunDirection(leader, road, Direction.TOWARD_A), 3, "squares changed");
        assertTrue(session.isDirty(), "a direction set on a run left the session unedited");
        assertEquals(session.directions().directionAsDrawn(leader, road), Direction.TOWARD_A, "the run's direction");
    }
}
