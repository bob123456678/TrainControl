package org.traincontrol.automationui;

import java.util.Arrays;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import static org.testng.Assert.*;

/**
 * `SetupStations` on its own (FR-343).  The same rules through the program's doors are claimed in
 * `core.testAutonomySetupThroughTheStation`, and through the window in `ui.testStationSettingsWindow`.
 */
public class testSetupStations
{
    private static final TileKey STATION = new TileKey("only", 1, 2);
    private static final TileKey OTHER = new TileKey("only", 5, 2);

    /**
     * A list keeps its mode when only its names change, and one list is not a list by side.
     *
     * MUTATION: in `setWhichTrains` with a list, store the names under `WhichTrains.ALL`, and this fails.
     */
    @Test
    public void testATrainListKeepsItsModeWhenItsNamesChange() throws Exception
    {
        SetupStations stations = testSetupDirections.aRunOfThree().stations();

        stations.setWhichTrains(STATION, WhichTrains.WHITELIST, Arrays.asList("ICE", "BR 103"));
        assertEquals(stations.getWhichTrains(STATION), WhichTrains.WHITELIST);
        assertEquals(stations.getTrainList(STATION), Arrays.asList("ICE", "BR 103"));

        stations.setWhichTrains(STATION, WhichTrains.WHITELIST, Arrays.asList("BR 111"));

        assertEquals(stations.getTrainList(STATION), Arrays.asList("BR 111"));
        assertEquals(stations.getWhichTrains(STATION), WhichTrains.WHITELIST, "a new list let every train in");
        assertFalse(stations.hasTrainsBySide(STATION), "one list reads as a list by side");
    }

    /**
     * A side the track does not bring trains in by still keeps the list given to it.
     *
     * MUTATION: in `setWhichTrains` by side, do not add a side missing from `arrivalSidesAt`, and this fails.
     */
    @Test
    public void testASideTheTrackDoesNotOfferKeepsItsList() throws Exception
    {
        SetupStations stations = testSetupDirections.aRunOfThree().stations();

        assertFalse(stations.arrivalSides(STATION).contains(Side.N), "precondition: trains arrive from the north");

        stations.setWhichTrains(STATION, Side.N, false, WhichTrains.BLACKLIST, Arrays.asList("ICE"));

        assertEquals(stations.getTrainList(STATION, Side.N, false), Arrays.asList("ICE"));
    }

    /**
     * Parking is a station full autonomy never chooses.
     *
     * MUTATION: in `applyPreset`, leave out `setAutoDestination`, and this fails.
     */
    @Test
    public void testTheParkingPresetLeavesFullAutonomyOut() throws Exception
    {
        SetupStations stations = testSetupDirections.aRunOfThree().stations();

        assertTrue(stations.isAutoDestination(STATION), "precondition: autonomy does not choose the station");

        stations.applyPreset(STATION, StationPreset.PARKING);

        assertFalse(stations.isAutoDestination(STATION), "full autonomy still chooses a parking station");
    }

    /**
     * Must turn implies may turn, and turning both off leaves neither; stop-only is a station no train runs through.
     *
     * MUTATION: in `setTurning`, leave out the MUST_REVERSE write, and this fails.
     */
    @Test
    public void testTurningAndStoppingReadBackAsSet() throws Exception
    {
        SetupStations stations = testSetupDirections.aRunOfThree().stations();

        stations.setTurning(STATION, true, false);
        assertTrue(stations.isTurnAround(STATION) && !stations.isMustTurnAround(STATION), "may turn did not read back");

        stations.setTurning(STATION, true, true);
        assertTrue(stations.isTurnAround(STATION) && stations.isMustTurnAround(STATION), "must turn did not read back");

        stations.setTurning(STATION, false, false);
        assertFalse(stations.isTurnAround(STATION) || stations.isMustTurnAround(STATION), "turning stayed on");

        stations.setStopsAndRunsThrough(STATION, true, false);
        assertTrue(stations.isStopOnly(STATION), "a station no train runs through is not stop-only");

        stations.setStopsAndRunsThrough(STATION, true, true);
        assertFalse(stations.isStopOnly(STATION), "a station trains run through is stop-only");
    }

    /**
     * A name is taken only by another square, whatever its case and spaces; quotation marks are not part of a name.
     *
     * MUTATION: in `isPointNameTaken`, drop the `except` test, and this fails.
     */
    @Test
    public void testANameIsTakenOnlyByAnotherSquare() throws Exception
    {
        SetupStations stations = testSetupDirections.aRunOfThree().stations();

        stations.setPointName(STATION, "Ashby");

        assertTrue(stations.isPointNameTaken(" ashby ", OTHER), "another square's name is free");
        assertFalse(stations.isPointNameTaken("Ashby", STATION), "a square's own name is taken from it");
        assertNotNull(stations.whyNotNamed(OTHER, "Ashby"), "a second square may take the name");
        assertNull(stations.whyNotNamed(STATION, "Ashby"), "the square may not keep its own name");
        assertEquals(SetupStations.asAName(" \"Ashby\" "), "Ashby");
    }

    /**
     * A speed out of range is refused and changes nothing; 100% is stored as nothing.
     *
     * MUTATION: in `setSpeedPercent`, drop the `percent <= 0` bound, and this fails.
     */
    @Test
    public void testASpeedOutOfRangeIsRefused() throws Exception
    {
        SetupStations stations = testSetupDirections.aRunOfThree().stations();

        assertNull(stations.setSpeedPercent(STATION, 80));
        assertEquals(stations.getSpeedPercent(STATION), 80);
        assertNotNull(stations.setSpeedPercent(STATION, 0), "a speed of 0% was taken");
        assertEquals(stations.getSpeedPercent(STATION), 80, "a refused speed was stored");
        assertNull(stations.setSpeedPercent(STATION, 100));
        assertNull(stations.getPointProperty(STATION, "speedMultiplier"), "100% is stored");
        assertNotNull(stations.setPointNumber(STATION, "maxTrainLength", -1, 0), "a negative length was taken");
    }

    /**
     * A locomotive's saved record changed on a station marks the setup edited, so closing asks to save it.
     *
     * MUTATION: in `updateStoredRecord`, leave out `owner.noteEdited()`, and this fails.
     */
    @Test
    public void testAChangedRecordMarksTheSetupEdited() throws Exception
    {
        AutonomySession session = testSetupDirections.aRunOfThree();

        session.stations().setPointProperty(STATION, "loc", new JSONObject().put("name", "BR 111").put("speed", 50));
        session.save();

        assertFalse(session.stations().updateStoredRecord("ICE", "speed", 80), "another locomotive's record changed");
        assertFalse(session.isDirty(), "nothing changed and the setup reads as edited");
        assertTrue(session.stations().updateStoredRecord("BR 111", "speed", 80), "the record did not change");
        assertTrue(session.isDirty(), "a changed record leaves the setup reading as saved");
        assertEquals(((JSONObject) session.stations().getPointProperty(STATION, "loc")).getInt("speed"), 80);
    }
}
