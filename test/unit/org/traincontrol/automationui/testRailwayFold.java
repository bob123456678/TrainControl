package org.traincontrol.automationui;

import java.util.Arrays;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;
import static org.testng.Assert.*;

/**
 * `RailwayFold` on its own, fed a railway's JSON by hand (FR-343).  The same rules from a running railway are claimed in
 * `core.testAPausedTrainStaysPaused` and `regression.testAnEditedPlacementSurvivesTheRebuild`.
 */
public class testRailwayFold
{
    private static final TileKey WEST = testSessionEdits.WEST;
    private static final TileKey EAST = testSessionEdits.EAST;

    /** The setup's ICE on West, while the railway has it on East facing west, at priority 1. */
    private static AutonomySession theIceOnWest() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.trains().placeLocomotive(WEST, "ICE");
        session.trains().setFacing(WEST, Side.E);
        session.stations().setPointProperty(EAST, "priority", 3);
        return session;
    }

    private static String theRailwaysIceOnEast()
    {
        JSONObject west = new JSONObject().put("name", "w").put("square", WEST.toString());
        JSONObject east = new JSONObject().put("name", "e").put("square", EAST.toString()).put("priority", 1)
            .put(AutonomyBuilder.COPY_FACING, "W").put("loc", new JSONObject().put("name", "ICE").put("trainLength", 9));

        return new JSONObject().put("points", new JSONArray().put(west).put(east)).put("pace", 2).toString();
    }

    /**
     * A fold puts each train where the railway has it, facing as it stands there, takes only its name, and brings the
     * record of how the railway was built up to date.
     *
     * MUTATION: in `capture`, leave what the railway no longer carries (drop `before.remove(key)`), and this fails.
     */
    @Test
    public void testAFoldPutsEachTrainWhereTheRailwayHasIt() throws Exception
    {
        AutonomySession session = theIceOnWest();
        JSONObject asBuilt = new JSONObject().put("pace", 1).put("gone", true);

        session.fold().captureFromLayout(theRailwaysIceOnEast(), "Trains", asBuilt);

        assertNull(session.trains().getLocomotiveNameAt(WEST), "the train is on two squares");
        assertEquals(session.trains().getLocomotiveNameAt(EAST), "ICE");
        assertEquals(session.trains().getFacing(EAST), Side.W, "the train does not face as it stands on the railway");
        assertFalse(((JSONObject) session.stations().getPointProperty(EAST, "loc")).has("trainLength"),
            "the fold took the train's length, which is the database's");
        assertEquals(session.stations().getPointProperty(EAST, "priority"), 1);
        assertTrue(asBuilt.similar(new JSONObject().put("pace", 2)), "the record is not the railway's settings: " + asBuilt);
        assertTrue(session.isDirty(), "the fold left the setup marked saved");
    }

    /**
     * The fold of a setup newer than its railway takes the trains and settings, not what the setup gained since.
     *
     * MUTATION: in `captureWhatTheRailwayOwns`, fold every key, not placements only, and this fails; so it does with the
     * `return` taken out of `capture`'s `placementsOnly` branch.
     */
    @Test
    public void testTheRailwaysOwnFoldLeavesTheSetupsSettings() throws Exception
    {
        AutonomySession session = theIceOnWest();
        session.fold().setGlobal("ours", 5);

        session.fold().captureWhatTheRailwayOwns(theRailwaysIceOnEast(), "Trains", new JSONObject().put("pace", 1));

        assertEquals(session.trains().getLocomotiveNameAt(EAST), "ICE");
        assertEquals(session.stations().getPointProperty(EAST, "priority"), 3, "the fold wrote over a setup edit");
        assertEquals(session.fold().getGlobal("pace"), "2");
        assertEquals(session.fold().getGlobal("ours"), "5", "the fold wrote over a setting the railway does not have");
    }

    /**
     * A train whose stored facing no copy can hold stays where the setup has it, unless the railway has it elsewhere.
     *
     * MUTATION: in `capture`, leave out `capturedTrains.add(there)`, and the train is on two squares.
     */
    @Test
    public void testATrainNoCopyCanHoldIsNotOnTwoSquares() throws Exception
    {
        for (String train : new String[] {"ICE", "BR 103"})
        {
            AutonomySession session = testSetupTrains.aLine();
            session.trains().placeLocomotive(WEST, train);
            session.writePointProperty(WEST, AutonomyBuilder.FACING, "N");
            assertTrue(session.guards().facingsThatCannotBeHeld().containsKey(WEST), "precondition: a copy holds N");

            session.fold().captureFromLayout(theRailwaysIceOnEast());

            assertEquals(session.trains().getLocomotiveNameAt(WEST), "ICE".equals(train) ? null : train);
            assertEquals(session.trains().getLocomotiveNameAt(EAST), "ICE");
        }
    }

    /**
     * A home keeps the way its train faces there where the railway's home records none, and loses it with the home.
     *
     * MUTATION: in `capture`, drop `!before.has("home")`, or the `HOME_FACING` removal it guards, and this fails.
     */
    @Test
    public void testAHomeKeepsItsFacingThroughAFold() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.stations().setPointProperty(EAST, "home", "ICE");
        session.writePointProperty(EAST, AutonomyBuilder.HOME_FACING, "W");

        JSONObject railway = new JSONObject(theRailwaysIceOnEast());
        railway.getJSONArray("points").getJSONObject(1).put("home", "ICE");
        session.fold().captureFromLayout(railway.toString());
        assertEquals(session.stations().getPointProperty(EAST, AutonomyBuilder.HOME_FACING), "W", "the fold took it");

        session.fold().captureFromLayout(theRailwaysIceOnEast());
        assertNull(session.stations().getPointProperty(EAST, AutonomyBuilder.HOME_FACING), "left with no home");
    }

    /**
     * No train is folded by a railway older than a page's new name or a square moved or turned, whether anything is kept
     * of it or not (OB-720), until the pages are read again, nor while the track editor holds a cut.
     *
     * MUTATION: in `AutonomySession.railwayHasOtherSquares`, drop any of the three, and this fails; in `turnTiles`, set
     * `squaresMoved` only where the store kept something, and it does.
     */
    @Test
    public void testNoTrainIsFoldedOnceAPageOrASquareMoved() throws Exception
    {
        AutonomySession session = theIceOnWest();

        session.markPagesStale();
        session.fold().captureFromLayout(theRailwaysIceOnEast());
        assertNull(session.trains().getLocomotiveNameAt(EAST), "folded under a stale page");

        session.save();
        session.open(session.getPages());
        session.moveTile(new TileKey("line", 7, 1), new TileKey("line", 7, 0));
        session.fold().captureFromLayout(theRailwaysIceOnEast());
        assertNull(session.trains().getLocomotiveNameAt(EAST), "folded after a square moved");

        session.save();
        session.open(session.getPages());
        assertFalse(session.turnTiles(Collections.singletonMap(new TileKey("line", 7, 1), 1)), "precondition: 7,1 has settings");
        session.fold().captureFromLayout(theRailwaysIceOnEast());
        assertNull(session.trains().getLocomotiveNameAt(EAST), "folded after a square turned");

        session.save();
        session.open(session.getPages());
        session.setSquaresCutSource(() -> Collections.singletonMap(WEST, null));
        session.fold().captureFromLayout(theRailwaysIceOnEast());
        assertNull(session.trains().getLocomotiveNameAt(EAST), "folded with a cut held");

        session.setSquaresCutSource(Collections::emptyMap);
        session.fold().captureFromLayout(theRailwaysIceOnEast());
        assertEquals(session.trains().getLocomotiveNameAt(EAST), "ICE", "control: the pages were read again");
    }

    /**
     * The settings the railway changed are folded all the same (OB-657).  The timetable has its own claim below.
     *
     * MUTATION: in `capture`, leave out `captureTheRailwaysSettings`, and this fails; so it does with `!placementsOnly`
     * left out, as a setup newer than its railway would then take every setting.
     */
    @Test
    public void testTheSettingsAreFoldedOnceAPageOrASquareMoved() throws Exception
    {
        for (boolean page : new boolean[] {true, false})
        {
            AutonomySession session = theIceOnWest();
            session.fold().setGlobal("ours", 5);

            if (page) session.markPagesStale();
            else session.moveTile(new TileKey("line", 7, 1), new TileKey("line", 7, 0));

            JSONObject railway = new JSONObject(theRailwaysIceOnEast()).put("timetable", new JSONArray().put("a leg"));
            JSONObject asBuilt = new JSONObject().put("pace", 1).put("timetable", new JSONArray());
            session.fold().captureFromLayout(railway.toString(), "Trains", asBuilt);

            String when = page ? " under a stale page" : " after a square moved";
            assertEquals(session.fold().getGlobal("pace"), "2", "a setting was lost" + when);
            assertEquals(session.fold().getGlobal("ours"), "5", "the setup's own setting was lost" + when);
            assertNull(session.fold().getGlobal("timetable"), "the timetable was folded" + when);
            assertEquals(session.trains().getLocomotiveNameAt(WEST), "ICE", "a train was folded" + when);

            // The setup's own, newer than the railway, which has not changed since it was built
            session.fold().setGlobal("pace", 7);
            session.fold().captureWhatTheRailwayOwns(railway.toString(), "Trains", asBuilt);
            assertEquals(session.fold().getGlobal("pace"), "7", "the older railway's setting was taken" + when);
        }
    }

    /** A timetable of one entry for each road of one leg, delayed by its place in the list unless given as "road+delay". */
    private static JSONArray timetable(String... roads)
    {
        JSONArray table = new JSONArray();

        for (String road : roads)
        {
            String[] parts = road.split("[+]");
            table.put(new JSONObject().put("loc", "ICE").put("secondsToNext", parts.length > 1 ? parts[1] : "0")
                .put("path", new JSONArray().put(new JSONObject().put("start", parts[0]).put("end", "end of " + parts[0]))));
        }

        return table;
    }

    /**
     * After a square moved, an entry taken out of the railway's timetable or changed there is so in the setup's, in the
     * names the setup has for its road (OB-659); a timetable the setup's cannot be matched with is left alone.
     *
     * MUTATION: in `takeTheTimetableInTheSetupsNames`, take the road from `entry`, or leave out the test of
     * the lengths or of the roads.
     */
    @Test
    public void testATimetableChangedAfterASquareMovedIsFoldedInTheSetupsNames() throws Exception
    {
        JSONArray built = timetable("a", "b", "a");
        JSONArray three = timetable("A", "B", "A");

        Object[][] cases = {
            {"an entry deleted", built, three, timetable("a", "a+5"), timetable("A", "A+5")},
            {"a delay changed", built, three, timetable("a", "b+5", "a"), timetable("A", "B+5", "A")},
            {"cleared", built, three, timetable(), timetable()},
            {"cleared, the setup's not as built", built, timetable("A"), timetable(), timetable()},
            {"an entry captured", built, three, timetable("a", "b", "a", "b"), three},
            {"an entry deleted and one captured", built, three, timetable("a", "a", "c"), timetable("A", "A")},
            {"the setup's not as built", built, timetable("A"), timetable("a", "b"), timetable("A")},
            {"no record as built", null, three, timetable(), three},
        };

        for (Object[] each : cases)
        {
            AutonomySession session = theIceOnWest();
            JSONObject asBuilt = each[1] == null ? null : new JSONObject().put("timetable", each[1]);

            session.fold().setGlobal("timetable", new JSONArray(each[2].toString()));
            session.moveTile(new TileKey("line", 7, 1), new TileKey("line", 7, 0));
            session.fold().captureFromLayout(new JSONObject(theRailwaysIceOnEast()).put("timetable", each[3]).toString(),
                "Trains", asBuilt);

            assertTrue(new JSONArray(session.fold().getGlobal("timetable")).similar(each[4]), each[0] + ": "
                + session.fold().getGlobal("timetable"));
        }
    }

    /**
     * Only a setting the railway changed since it was built is taken: the setup's own newer one stays.
     *
     * MUTATION: in `captureTheRailwaysSettings`, drop the `sameSetting` check, and this fails; so it does without the
     * loop over what the railway stopped writing.
     */
    @Test
    public void testOnlyWhatTheRailwayChangedIsTaken() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.fold().setGlobal("kept", 9);
        session.fold().setGlobal("flag", true);

        JSONObject asBuilt = new JSONObject().put("kept", 1).put("pace", 1).put("flag", true);
        JSONObject now = new JSONObject().put("kept", 1).put("pace", 4);
        session.fold().captureTheRailwaysSettings(now.toString(), "Trains", asBuilt);

        assertEquals(session.fold().getGlobal("kept"), "9", "the fold wrote over a setting the railway had not changed");
        assertEquals(session.fold().getGlobal("pace"), "4");
        assertNull(session.fold().getGlobal("flag"), "a setting the railway stopped writing is still on");
        assertTrue(asBuilt.similar(now), "the record is not the railway's settings: " + asBuilt);

        session.save();
        session.fold().captureTheRailwaysSettings(now.toString(), "Trains", asBuilt);
        assertFalse(session.isDirty(), "a fold that changed nothing marked the setup unsaved");
    }

    /**
     * A train and the configuration's list are paused together, the list written while it names anybody.
     *
     * MUTATION: in `setTrainsActive`, leave the train itself alone, and this fails.
     */
    @Test
    public void testATrainAndTheListArePausedTogether() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        Locomotive ice = new MarklinLocomotive(null, 3141, Locomotive.decoderType.MM2, "ICE");
        Locomotive br = new MarklinLocomotive(null, 3142, Locomotive.decoderType.MM2, "BR 103");

        session.fold().setTrainsActive(Arrays.asList(ice, null, br), false);
        assertTrue(ice.isAutonomyPaused() && br.isAutonomyPaused(), "a train was left going");
        assertEquals(testSessionEdits.theNextStart(session).fold().getPausedLocomotives().toString(), "[BR 103, ICE]");

        session.fold().setActive(ice, true);
        session.fold().setLocomotivePaused("BR 103", false);
        assertFalse(ice.isAutonomyPaused(), "the train was left paused");
        assertNull(session.fold().getGlobal(Layout.PAUSED_LOCOMOTIVES), "an empty list was written");
    }

    /**
     * A run-wide setting is in the file as soon as it is set; with no configuration in use the answer is no.
     *
     * MUTATION: in `setGlobal`, leave out the save, and this fails.
     */
    @Test
    public void testARunWideSettingIsSavedAtOnce() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();

        assertTrue(session.fold().setGlobal("pace", 3));
        assertTrue(session.fold().clearTheTimetable());
        assertEquals(testSessionEdits.theNextStart(session).fold().getGlobal("pace"), "3");
        assertEquals(testSessionEdits.theNextStart(session).fold().getGlobal("timetable"), "[]");

        AutonomySession none = new AutonomySession(java.nio.file.Files.createTempDirectory("fr343f").toFile());
        assertFalse(none.fold().setGlobal("pace", 3), "a setting with nowhere to go was said to be kept");
        assertNull(none.fold().getGlobal("pace"));
    }
}
