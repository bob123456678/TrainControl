package org.traincontrol.automationui;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import static org.testng.Assert.*;

/**
 * `SessionEdits` on its own, with no window and no railway (FR-343).  The same rules through the editor are claimed in
 * `regression.testCancelUndoesAutonomyEdits` and `core.testAStationsTimetableFollowsItThroughRenamesAndEdits`.
 */
public class testSessionEdits
{
    static final TileKey WEST = new TileKey("line", 3, 1);
    static final TileKey EAST = new TileKey("line", 5, 1);

    /** Another session over the same folder and pages, as the next start reads them. */
    static AutonomySession theNextStart(AutonomySession session) throws Exception
    {
        AutonomySession next = new AutonomySession(session.store.folder().getParentFile().getParentFile());
        next.open(session.getPages());
        return next;
    }

    /** One timetable entry of one leg, West to East, by the names of the latest build. */
    private static JSONArray aLegEast(AutonomySession session)
    {
        for (String edge : session.builder(null).edgesByName().keySet())
        {
            String[] ends = edge.split(" -> ");
            Map<String, TileKey> squares = session.builder(null).tilesByName();

            if (WEST.equals(squares.get(ends[0])) && EAST.equals(squares.get(ends[1])))
            {
                return new JSONArray().put(new JSONObject().put("path",
                    new JSONArray().put(new JSONObject().put("start", ends[0]).put("end", ends[1]))));
            }
        }

        throw new AssertionError("precondition: no leg runs from " + WEST + " to " + EAST);
    }

    private static String startOf(JSONObject configuration)
    {
        return configuration.getJSONObject("globals").getJSONArray("timetable").getJSONObject(0).getJSONArray("path")
            .getJSONObject(0).getString("start");
    }

    /**
     * Cancel puts the whole setup back, in memory and in the file.
     *
     * MUTATION: in `restoreSetup`, answer true without `owner.saveQuietly()`, and this fails.
     */
    @Test
    public void testCancelPutsTheSetupBackInTheFileToo() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.stations().setPointName(WEST, "Alpha");
        session.save();

        JSONObject was = session.edits().snapshotSetup();
        assertTrue(session.edits().beginEditSession(), "the note did not reach the disk");

        session.stations().setPointName(WEST, "Omega");
        session.trains().placeLocomotive(EAST, "ICE");
        assertTrue(session.saveQuietly(), "precondition: the edit is in the file");

        assertTrue(session.edits().restoreSetup(was), "the setup put back did not reach the file");
        assertTrue(session.edits().endEditSession(), "the note was left behind");

        for (AutonomySession each : new AutonomySession[] {session, theNextStart(session)})
        {
            assertEquals(each.store.getPointName(WEST), "Alpha");
            assertNull(each.trains().getLocomotiveNameAt(EAST), "a train the edit placed is still there");
        }
    }

    /**
     * An edit whose program died is taken back at the next start, once; a note that cannot be read is said and kept.
     *
     * MUTATION: in `revertUnfinishedEdit`, leave out `restoreSetup`, and this fails; so it does with
     * `unusableEditNote` asking only `editNoteWouldNotRead`, and with `restoreSetup`'s plain `owner.rebuild()` left out.
     */
    @Test
    public void testAnEditThatNeverEndedIsTakenBackAtTheNextStart() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.edits().beginEditSession();
        session.stations().setPointName(WEST, "Omega");
        session.saveQuietly();

        AutonomySession next = theNextStart(session);
        assertEquals(next.store.getPointName(WEST), "Omega", "precondition: the dead edit is in the file");

        assertTrue(next.edits().revertUnfinishedEdit(), "the unfinished edit was not taken back");
        assertNull(next.store.getPointName(WEST), "the unfinished edit is still in the setup");
        assertFalse(next.buildConfiguration().contains("Omega"), "the railway is still built with the dead edit's name");
        assertFalse(next.edits().revertUnfinishedEdit(), "the note was used twice");
        assertFalse(next.edits().unusableEditNote(), "no note is left to complain about");

        Files.write(next.store.editNote().beforeEditFile().toPath(), "{".getBytes(StandardCharsets.UTF_8));

        assertFalse(next.edits().revertUnfinishedEdit(), "half a note was read as a setup");
        assertTrue(next.edits().unusableEditNote(), "a note nothing can read was not reported");
    }

    /**
     * What the railway changed alone during the edit outlives Cancel, a paused train under the name it has since been
     * given; a train the user then deleted is not paused.
     *
     * MUTATION: in `restoreSetup`, leave out `putBackWhatTheRailwayChangedAlone()`, and this fails; so it does with
     * `followALocomotiveName` not putting the new name.
     */
    @Test
    public void testCancelKeepsWhatTheRailwayChangedAlone() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.fold().setGlobal("pace", 1);

        JSONObject was = session.edits().snapshotSetup();
        session.edits().beginEditSession();
        session.fold().setGlobal("ours", 5);

        JSONObject railway = new JSONObject().put("pace", 2)
            .put(Layout.PAUSED_LOCOMOTIVES, new JSONArray().put("ICE").put("BR 103"));
        session.fold().captureTheRailwaysSettings(railway.toString(), "Trains", new JSONObject().put("pace", 1));

        assertFalse(session.edits().aGestureOvertookTheRailwaysPause(), "the setup already says what Cancel keeps");
        session.fold().setLocomotivePaused("ICE", false);
        assertTrue(session.edits().aGestureOvertookTheRailwaysPause(), "Cancel has the train set going to discard");

        session.edits().followALocomotiveName("ICE", "ICE 2");
        session.edits().followALocomotiveName("BR 103", null);
        session.edits().restoreSetup(was);

        assertEquals(session.fold().getGlobal("pace"), "2", "Cancel took back what the railway changed");
        assertNull(session.fold().getGlobal("ours"), "Cancel kept the edit's own setting");
        assertEquals(session.fold().getPausedLocomotives().toString(), "[ICE 2]");
    }

    /**
     * A renamed station keeps its timetable legs and its trains' roads, in the configuration in use and the others.
     *
     * MUTATION: in `carryTheNamesAcross`, carry only the configuration in use, and this fails; so it does with `carry`
     * answering false at once.
     */
    @Test
    public void testARenameCarriesTheStoredNames() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.stations().setPointName(WEST, "Alpha");

        JSONArray table = aLegEast(session);
        String end = table.getJSONObject(0).getJSONArray("path").getJSONObject(0).getString("end");
        session.store.configurationFiles().createConfiguration("Other", null);
        session.store.getConfiguration("Other").put("globals", new JSONObject().put("timetable", new JSONArray(table.toString())));
        session.fold().setGlobal("timetable", table);

        JSONObject inUse = session.activeConfiguration();
        String start = startOf(inUse);
        session.trains().placeLocomotive(EAST, "ICE");
        session.writePointProperty(EAST, "arrivedAlong", new JSONArray().put(new JSONArray().put(start).put(end)));

        session.stations().setPointName(WEST, "Omega");

        String now = "Omega" + start.substring("Alpha".length());
        assertEquals(startOf(inUse), now, "the configuration in use lost its leg");
        assertEquals(startOf(session.store.getConfiguration("Other")), now, "another configuration lost its leg");
        assertEquals(((JSONArray) session.stations().getPointProperty(EAST, "arrivedAlong")).getJSONArray(0).getString(0),
            now, "the train lost the road it came in by");
    }

    /**
     * An old Point is found by its square and the way it faces, not by its name, which another station may have now.
     *
     * MUTATION: in `pointNamedNow`, answer the name whenever this build still has it, and this fails.
     */
    @Test
    public void testAPointIsFoundByItsSquareNotItsName() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.stations().setPointName(WEST, "Alpha");
        String old = startOf(new JSONObject().put("globals", new JSONObject().put("timetable", aLegEast(session))));

        session.stations().setPointName(WEST, "Omega");
        session.stations().setPointName(EAST, "Alpha");

        assertEquals(session.edits().pointNamedNow(old, WEST.toString(), "E"), "Omega" + old.substring("Alpha".length()));
        assertNull(session.edits().pointNamedNow(old, new TileKey("line", 6, 0).toString(), "E"), "a square with no Point");
    }

    /**
     * An undone page goes back as it was, but a train turned since keeps its turn, once however often it is undone.
     *
     * MUTATION: drop the turning loop at the end of `restorePage`, and this fails; so it does with the turns not
     * noted in the snapshot again.
     */
    @Test
    public void testAnUndonePageKeepsATurnMadeSince() throws Exception
    {
        AutonomySession session = testSetupTrains.aLine();
        session.trains().placeLocomotive(WEST, "ICE");
        session.trains().setFacing(WEST, Side.E);

        Map<String, Object> page = session.edits().snapshotPage("line");

        session.stations().setPointName(WEST, "Omega");
        session.setFacingAndMove(WEST, Side.W);
        assertEquals(session.trains().getFacing(WEST), Side.W, "precondition: the train turned");

        session.edits().restorePage("line", page);

        assertNull(session.store.getPointName(WEST), "the page kept the edit");
        assertEquals(session.trains().getFacing(WEST), Side.W, "undoing the page turned the train back");

        session.edits().restorePage("line", page);
        assertEquals(session.trains().getFacing(WEST), Side.E, "the same turn was given twice");
    }
}
