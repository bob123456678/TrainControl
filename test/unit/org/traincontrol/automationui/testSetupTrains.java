package org.traincontrol.automationui;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import static org.testng.Assert.*;

/**
 * `SetupTrains` on its own, with no railway running (FR-343).  The same rules on a running railway are claimed in
 * `core.testATrainIsPlacedOnceAndKeepsItsFacing`, `core.testAPastedTrainKeepsItsDirection` and `core.testHomeStaging`.
 */
public class testSetupTrains
{
    private static final TileKey WEST = new TileKey("line", 3, 1);
    private static final TileKey EAST = new TileKey("line", 5, 1);

    /** A saved setup of one straight line of sensors at 1, 3, 5 and 7, with stations at 3 and 5. */
    public static AutonomySession aLine() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("line", 8, 2, null, null);

        for (int x = 1; x < 8; x += 2) page.addComponent(componentType.FEEDBACK, x, 1, 0, 0, x, x + 8, accessoryDecoderType.MM2, null);
        for (int x = 2; x < 8; x += 2) page.addComponent(componentType.STRAIGHT, x, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);

        AutonomySession session = new AutonomySession(Files.createTempDirectory("fr343t").toFile());
        session.open(Collections.singletonList(page));
        session.initialize("Trains");
        session.stations().setStation(WEST, true);
        session.stations().setStation(EAST, true);
        session.save();
        return session;
    }

    /**
     * A train is on one square: put down elsewhere, it leaves the first with its facing and takes its settings along.
     *
     * MUTATION: in `placeLocomotive`, leave out `forgetPlacementsElsewhere`, and this fails.
     */
    @Test
    public void testATrainPutDownElsewhereLeavesItsFirstSquare() throws Exception
    {
        AutonomySession session = aLine();
        SetupTrains trains = session.trains();

        trains.placeLocomotive(WEST, "ICE");
        trains.setFacing(WEST, Side.E);
        session.stations().setPointProperty(WEST, "loc", new JSONObject().put("name", "ICE").put("trainLength", 4));

        trains.placeLocomotive(EAST, "ICE");

        assertNull(trains.getLocomotiveNameAt(WEST), "the train is still on the square it left");
        assertNull(trains.getFacing(WEST), "the square kept the facing of the train that left it");
        assertEquals(trains.tilesWithALocomotive(), Collections.singletonList(EAST));
        assertEquals(((JSONObject) session.stations().getPointProperty(EAST, "loc")).optInt("trainLength"), 4,
            "the train lost its length on the way");
    }

    /**
     * A new occupant does not inherit the tail of the train before it; the same train put down again keeps its own.
     *
     * MUTATION: in `placeLocomotive`, clear the arrival side whoever is put down, or never, and this fails.
     */
    @Test
    public void testOnlyANewOccupantLosesTheTail() throws Exception
    {
        AutonomySession session = aLine();
        SetupTrains trains = session.trains();

        trains.placeLocomotive(WEST, "ICE");
        session.setArrivedFrom(WEST, "W");
        trains.setArrivedAlong(WEST, "[[\"a\",\"b\"]]");

        trains.placeLocomotive(WEST, "ICE");
        assertEquals(session.getArrivedFrom(WEST), "W", "the same train lost its arrival side");
        assertEquals(trains.getArrivedAlong(WEST), "[[\"a\",\"b\"]]", "the same train lost its road");

        trains.placeLocomotive(WEST, "BR 103");
        assertNull(session.getArrivedFrom(WEST), "the new train took the last one's arrival side");
        assertNull(trains.getArrivedAlong(WEST), "the new train took the last one's road");

        trains.setArrivedAlong(WEST, "[[\"c\",\"d\"]]");
        trains.placeLocomotive(WEST, null);
        assertNull(trains.getArrivedAlong(WEST), "the lifted train left its road behind");
    }

    /**
     * A train turns to the square's other facing; where the facing is not known, or the train is nowhere, nothing is.
     *
     * MUTATION: in `otherOf`, return the choice it was given, and this fails.
     */
    @Test
    public void testATrainTurnsToTheOtherWay() throws Exception
    {
        SetupTrains trains = aLine().trains();

        assertEquals(new HashSet<>(trains.facingChoices(WEST)), new HashSet<>(Arrays.asList(Side.E, Side.W)), "precondition");

        trains.placeLocomotive(WEST, "ICE");
        assertNull(trains.flipFacing("ICE", null), "a train of no known facing was turned");

        trains.setFacing(WEST, Side.E);

        assertEquals(trains.flipFacing("ICE", null), WEST);
        assertEquals(trains.getFacing(WEST), Side.W);
        assertNull(trains.flipFacing("BR 103", null), "a train the setup does not have was turned");
        assertEquals(trains.theOtherFacing(EAST, Side.W), Side.E);
        assertNull(trains.theOtherFacing(EAST, Side.N), "a facing the square cannot hold has another");
    }

    /**
     * A lifted train is remembered facing as it left, turned when it was turned an odd number of times since.
     *
     * MUTATION: in `headingOfALiftedTrain`, answer `was[0]` always, and this fails.
     */
    @Test
    public void testALiftedTrainKeepsItsHeading() throws Exception
    {
        SetupTrains trains = aLine().trains();

        trains.placeLocomotive(WEST, "ICE");
        trains.setFacing(WEST, Side.E);
        assertNull(trains.headingOfALiftedTrain("ICE"), "a train never lifted has a heading");

        trains.placeLocomotive(WEST, null);
        assertEquals(trains.headingOfALiftedTrain("ICE"), Side.E);

        trains.turned("ICE");
        assertEquals(trains.headingOfALiftedTrain("ICE"), Side.W, "a train turned once since faces as it left");
    }

    /**
     * The turns since a picture name the trains turned an odd number of times, and turn them in a setup snapshot.
     *
     * MUTATION: in `turnedSince`, drop the `% 2`, and this fails.
     */
    @Test
    public void testTheTrainsTurnedSinceAPicture() throws Exception
    {
        AutonomySession session = aLine();
        SetupTrains trains = session.trains();

        trains.placeLocomotive(WEST, "ICE");
        trains.setFacing(WEST, Side.E);
        trains.turned("BR 111");

        Object then = trains.turnsSoFar();
        JSONObject picture = session.edits().snapshotSetup();

        for (String turned : new String[] {"ICE", "BR 103", "BR 103"}) trains.turned(turned);

        assertEquals(trains.turnedSince(then), Collections.singleton("ICE"));

        JSONObject after = trains.withTheseTrainsTurned(picture, trains.turnedSince(then), trains.choicesWhereTrainsStand());

        assertEquals(after.getJSONObject("configurations").getJSONObject("Trains").getJSONObject("points")
            .getJSONObject(WEST.toString()).getString(AutonomyBuilder.FACING), "W", "the picture's train was not turned");
        assertTrue(session.edits().restoreSetup(picture) && trains.getFacing(WEST) == Side.E, "the picture itself was turned");
    }

    /**
     * One locomotive has one home, and its home's facing is the one given, or the way it stands there.
     *
     * MUTATION: in `writeHome`, leave the homes elsewhere, and this fails.
     */
    @Test
    public void testALocomotiveHasOneHome() throws Exception
    {
        AutonomySession session = aLine();
        SetupTrains trains = session.trains();

        trains.placeLocomotive(EAST, "ICE");
        trains.setFacing(EAST, Side.W);

        trains.setHome(WEST, "ICE", Side.E);
        assertEquals(trains.homesToPlace(), Collections.singletonMap(WEST, "ICE"));
        assertEquals(trains.homeElsewhere(EAST, "ICE"), WEST);
        assertEquals(session.stations().getPointProperty(WEST, AutonomyBuilder.HOME_FACING), "E");

        assertEquals(trains.homeEveryPlacedTrain(), 1);
        assertEquals(trains.homeTiles(), Collections.singleton(EAST), "the first home stayed");
        assertEquals(session.stations().getPointProperty(EAST, AutonomyBuilder.HOME_FACING), "W");

        assertEquals(trains.clearEveryHome(), 1);
        assertTrue(trains.tilesWithAHome().isEmpty(), "a home was left");
    }

    /**
     * Every homed train goes to its home facing as it was homed, and every other leaves the setup.
     *
     * MUTATION: in `placeEveryTrainAtHome`, take no train off its station, and this fails.
     */
    @Test
    public void testEveryTrainGoesHomeAndTheRestLeave() throws Exception
    {
        SetupTrains trains = aLine().trains();

        trains.placeLocomotive(WEST, "BR 103");
        trains.setFacing(WEST, Side.W);
        trains.setHome(EAST, "ICE", Side.E);

        assertEquals(trains.placeEveryTrainAtHome(new HashMap<>()), new HashSet<>(Arrays.asList("ICE", "BR 103")));
        assertEquals(trains.placementsAutonomyWillWrite(), Collections.singletonMap(EAST, "ICE"));
        assertEquals(trains.getFacing(EAST), Side.E);
        assertNull(trains.getFacing(WEST), "the train taken off left its facing behind");
    }

    /**
     * A locomotive the database lacks leaves the setup, which is then edited; an empty database takes nothing.
     *
     * MUTATION: in `forgetLocomotivesNotIn`, drop `owner.noteEdited()`, and this fails.
     */
    @Test
    public void testLocomotivesNotInTheDatabaseLeave() throws Exception
    {
        AutonomySession session = aLine();
        SetupTrains trains = session.trains();

        trains.placeLocomotive(WEST, "ICE");
        trains.placeLocomotive(EAST, "BR 103");
        trains.setHome(EAST, "ICE");
        session.save();

        assertTrue(trains.forgetLocomotivesNotIn("Trains", Collections.<String>emptySet()).isEmpty()
            && trains.forgetLocomotivesNotIn("Trains", Arrays.asList("ICE", "BR 103")).isEmpty() && !session.isDirty(),
            "nothing to take out, and the setup was edited");

        List<SetupTrains.LocomotiveLeftOut> left = trains.forgetLocomotivesNotIn("Trains", Collections.singleton("BR 103"));

        assertEquals(left.size(), 2, "its place and its home: " + left);
        assertEquals(trains.placementsAutonomyWillWrite(), Collections.singletonMap(EAST, "BR 103"));
        assertEquals(trains.leftOutLines(left).size(), 1, "one line a locomotive");
        assertTrue(session.isDirty(), "the setup changed and is not marked edited");
    }

    /**
     * A train taken off by a program stays off at its save, unless a door has placed it again.
     *
     * MUTATION: in `placementsStillLifted`, keep the trains placed again, and this fails.
     */
    @Test
    public void testATrainPlacedAgainIsNotStillLifted() throws Exception
    {
        SetupTrains trains = aLine().trains();

        trains.notePlacementsEdited(Arrays.asList("ICE", "BR 103"));
        trains.placeLocomotive(WEST, "ICE");

        assertEquals(trains.placementsStillLifted(), Collections.singleton("BR 103"));
        assertEquals(trains.takePlacementsEdited(), Collections.singleton("BR 103"));
        assertTrue(trains.placementsStillLifted().isEmpty(), "asked twice, the save named the train again");
    }
}
