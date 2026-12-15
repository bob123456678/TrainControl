package regression;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import support.Diagrams;
import static support.Trees.delete;

/**
 * Cancel in the track diagram editor puts back everything the edit took, not most of it (MT-072): Cancel is two undos
 * that have to agree, the DIAGRAM re-read from disk and the SETUP restored from a snapshot taken when the window
 * opened.  This drives the session directly (the same forgetTiles the editor calls), so it needs no display and no
 * railway.
 *
 * @author Adam
 */
public class testCancelRestoresPlacements
{
    private File layout;
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws IOException
    {
        layout = Files.createTempDirectory("tc-cancel-restore").toFile();
        session = new AutonomySession(layout);
    }

    @AfterMethod
    public void tearDown()
    {
        delete(layout);
    }

    /** The whole of MT-072: delete a square that carries settings, cancel, and get all of it back. */
    @Test
    public void testCancelPutsBackTheStationAndTheLocomotive() throws IOException
    {
        TileKey sensor = furnished();

        // What the window remembers when it opens, and what Cancel restores
        org.json.JSONObject asOpened = session.edits().snapshotSetup();

        // The editor deleting that square
        session.forgetTiles(Collections.singletonList(sensor));

        assertNull(session.trains().getLocomotiveNameAt(sensor),
            "the delete did not take the placement, so this test is not exercising the case");

        // Cancel
        assertTrue(session.edits().restoreSetup(asOpened), "the restore did not reach the file");

        assertTrue(session.getStore().isStation(sensor),
            "the station did not come back - this half has always worked, so a failure here means "
            + "the restore did not run at all");

        assertEquals(session.trains().getLocomotiveNameAt(sensor), "BR 218",
            "the STATION came back and the LOCOMOTIVE did not, which is exactly what MT-072 "
            + "reports: the two halves of a square are stored in different files and only one of "
            + "them is being put back");

        assertEquals(session.getStore().getPointName(sensor), "Bahnhof",
            "the name did not come back");
    }

    /**
     * And what Cancel restores survives a reload: an in-memory restore that never reaches the configuration file would
     * pass the test above.
     */
    @Test
    public void testTheRestoreReachesTheFiles() throws IOException
    {
        TileKey sensor = furnished();

        org.json.JSONObject asOpened = session.edits().snapshotSetup();

        session.forgetTiles(Collections.singletonList(sensor));

        session.edits().restoreSetup(asOpened);

        // A second session over the same folder reads what is actually on disk
        AutonomySession reloaded = new AutonomySession(layout);

        reloaded.open(Arrays.asList(pageOnDisk()));

        assertTrue(reloaded.getStore().isStation(sensor), "the station is not in the files");

        assertEquals(reloaded.trains().getLocomotiveNameAt(sensor), "BR 218",
            "the placement is not in the files, so it comes back until the next reload and then "
            + "goes - which is what was reported on 18 August");
    }

    /**
     * The order Cancel actually happens in: Cancel re-reads the pages from disk into NEW objects, leaving the session
     * holding the discarded version (see testDiscardedEditsDoNotDeleteSetup); does a PLACEMENT survive that?  Place a
     * train, snapshot, empty the page as the editor's delete does, save, restore, read the answer off disk.
     */
    @Test
    public void testCancelSurvivesTheSessionHoldingTheEmptiedPage() throws IOException
    {
        LayoutDiagram page = pageOnDisk();

        session.open(Arrays.asList(page));

        session.getStore().configurationFiles().createConfiguration("Only", null);
        session.getStore().setActiveConfiguration("Only");

        TileKey sensor = new TileKey("main", 1, 1);

        session.stations().setPointName(sensor, "Bahnhof");
        session.getStore().setStation(sensor, true);
        session.trains().placeLocomotive(sensor, "BR 218");

        org.json.JSONObject asOpened = session.edits().snapshotSetup();

        // The editor deleting the squares: the setup is told, and the PAGE THE SESSION HOLDS is emptied
        session.forgetTiles(Collections.singletonList(sensor));

        // The same way testDiscardedEditsDoNotDeleteSetup empties one: a null component per square.
        for (org.traincontrol.base.LayoutDiagramComponent component
            : new java.util.LinkedList<>(page.getAll()))
        {
            page.addComponent((org.traincontrol.base.LayoutDiagramComponent) null,
                component.getX(), component.getY());
        }

        // Every gesture writes the setup as it goes - rememberAutonomy
        session.saveWithoutReconciling();

        // Cancel
        session.edits().restoreSetup(asOpened);

        AutonomySession reloaded = new AutonomySession(layout);

        reloaded.open(Arrays.asList(pageOnDisk()));

        assertTrue(reloaded.getStore().isStation(sensor),
            "the station did not survive Cancel with the session holding the emptied page");

        assertEquals(reloaded.trains().getLocomotiveNameAt(sensor), "BR 218",
            "the placement did not survive Cancel - MT-072 reports exactly this, stations staying "
            + "and locomotives going");
    }

    /**
     * An editing session that never ended is put back to how it was before it started (OB-108; Adam: "revert to pre
     * save state"): the setup is written after every gesture, the diagram only at Save, so a crash leaves a setup keyed
     * to squares the user dragged.  The crash is played by opening a new session on the same folder.
     *
     * MUTATION: making `rememberBeforeEdit` return false without writing the sidecar fails this test.  So does
     * dropping the `forgetBeforeEdit` from `endEditSession`, on the control below.
     */
    @Test
    public void testAnEditThatNeverFinishedIsPutBack() throws IOException
    {
        TileKey sensor = furnished();

        // The editor opening, which is where beginEditSession is called from
        assertTrue(session.edits().beginEditSession(), "the note was not written, so nothing below tests it");

        // The edit, written as it goes the way every gesture writes it
        session.forgetTiles(Collections.singletonList(sensor));
        session.saveWithoutReconciling();

        assertNull(session.trains().getLocomotiveNameAt(sensor),
            "the edit did not take, so this test is not exercising the case");

        // The crash: no Save, no Cancel, nothing.  A restart is a new session on the same folder.
        AutonomySession afterTheCrash = new AutonomySession(layout);

        afterTheCrash.open(Arrays.asList(pageOnDisk()));

        assertTrue(afterTheCrash.edits().revertUnfinishedEdit(),
            "the unfinished edit was not noticed, so the setup would be left describing squares the "
            + "diagram never moved and the next save would prune them");

        assertEquals(afterTheCrash.trains().getLocomotiveNameAt(sensor), "BR 218",
            "the placement did not come back after a crash mid-edit");

        assertTrue(afterTheCrash.getStore().isStation(sensor),
            "the station did not come back after a crash mid-edit");

        // And it is spent: a second start finds nothing to do, or every later start would drag the setup back again.
        AutonomySession startedAgain = new AutonomySession(layout);

        startedAgain.open(Arrays.asList(pageOnDisk()));

        assertFalse(startedAgain.edits().revertUnfinishedEdit(),
            "the note outlived the revert, so every subsequent start would undo the user again");
    }

    /**
     * A locomotive renamed while the note exists is renamed in the note too: the note on disk is the fourth holder
     * (beside the snapshot and both undo stacks) and survives a crash, and a configuration naming a locomotive not in
     * the database is refused by `parseAuto`, invalidating the whole layout.  The repair sits on `repairLocomotive`
     * because the note outlives the window that wrote it.
     *
     * MUTATION: dropping the `repairTheUnfinishedEditNote` call from `repairLocomotive` fails this.
     */
    @Test
    public void testARenameReachesTheNoteOnDisk() throws IOException
    {
        TileKey sensor = furnished();

        assertTrue(session.edits().beginEditSession(), "the note was not written, so nothing below tests it");

        assertEquals(session.trains().getLocomotiveNameAt(sensor), "BR 218",
            "precondition: the note has to name a locomotive for a rename to reach");

        // The rename, through the door TrainControlUI uses.
        session.getStore().repairs().locomotiveRenamed("BR 218", "BR 218 II");
        session.getStore().save();

        // The crash: no Save, no Cancel.  A restart is a new session on the same folder.
        AutonomySession afterTheCrash = new AutonomySession(layout);

        afterTheCrash.open(Arrays.asList(pageOnDisk()));

        assertTrue(afterTheCrash.edits().revertUnfinishedEdit(),
            "the unfinished edit was not noticed, so this test is not exercising the case");

        assertEquals(afterTheCrash.trains().getLocomotiveNameAt(sensor), "BR 218 II",
            "the revert put the PRE-RENAME name back on the square, and saved it.  A configuration "
            + "naming a locomotive that is not in the database is refused by parseAuto, which "
            + "invalidates the whole layout - so renaming a locomotive with the editor open armed "
            + "that, to go off whenever the process next died (SVN-B9)");
    }

    /**
     * The note is rewritten by a whole new file moved into place, not over itself: written in place, a write cut off
     * part way leaves a note that does not read, and the next start then keeps the editor's unsaved edits.  A reader
     * that opened the note before the rename still reads the old note through its handle only when a new file replaced
     * it.
     *
     * MUTATION: in `EditNote.rewriteTheUnfinishedEditNote`, drop the `Util.writeAtomically` attempt, and
     * the note is written in place.
     */
    @Test
    public void testARenameReplacesTheNoteRatherThanWritingOverIt() throws IOException
    {
        furnished();

        assertTrue(session.edits().beginEditSession(), "the note was not written, so nothing below tests it");

        File note;

        try (java.util.stream.Stream<java.nio.file.Path> found = Files.walk(layout.toPath()))
        {
            note = found.filter(path -> path.getFileName().toString().equals("setup-before-edit.json")).findFirst()
                .orElseThrow(() -> new AssertionError("no pre-edit note under " + layout)).toFile();
        }

        // NIO opens with delete sharing, so the handle does not stop a move over the file
        try (java.io.InputStream before = Files.newInputStream(note.toPath()))
        {
            session.getStore().repairs().locomotiveRenamed("BR 218", "BR 218 II");

            assertTrue(new String(Files.readAllBytes(note.toPath()), java.nio.charset.StandardCharsets.UTF_8)
                .contains("BR 218 II"), "precondition: the rename did not reach the note");

            String throughTheOldHandle = new java.util.Scanner(before, "UTF-8").useDelimiter("\\A").next();

            assertFalse(throughTheOldHandle.contains("BR 218 II"), "the note was written over itself, so a write cut"
                + " off part way leaves a note that does not read, and the next start keeps the unsaved edits");
        }
    }

    /**
     * An editing session that DID end leaves nothing behind to revert (OB-108).  The control for the test above: if a
     * clean Save left the note behind, the next start would throw away the edit the user just saved.  Both endings
     * are checked, because the editor wires them separately.
     */
    @Test
    public void testAnEditThatFinishedLeavesNothingBehind() throws IOException
    {
        TileKey sensor = furnished();

        // Ending one: Save.
        session.edits().beginEditSession();
        session.forgetTiles(Collections.singletonList(sensor));
        session.saveWithoutReconciling();
        session.edits().endEditSession();

        AutonomySession afterSave = new AutonomySession(layout);

        afterSave.open(Arrays.asList(pageOnDisk()));

        assertFalse(afterSave.edits().revertUnfinishedEdit(),
            "a saved edit was treated as unfinished, so the next start would undo what the user just "
            + "saved");

        assertNull(afterSave.trains().getLocomotiveNameAt(sensor),
            "the saved edit was reverted anyway");

        // Ending two: Cancel, which puts the setup back itself and then closes the session.
        org.json.JSONObject asOpened = afterSave.edits().snapshotSetup();

        afterSave.edits().beginEditSession();
        afterSave.stations().setPointName(new TileKey("main", 3, 1), "Somewhere");
        afterSave.saveWithoutReconciling();
        afterSave.edits().restoreSetup(asOpened);
        afterSave.edits().endEditSession();

        AutonomySession afterCancel = new AutonomySession(layout);

        afterCancel.open(Arrays.asList(pageOnDisk()));

        assertFalse(afterCancel.edits().revertUnfinishedEdit(),
            "a cancelled edit was treated as unfinished.  Cancel has already put the setup back, so a "
            + "second revert on top of it is undoing an undo");
    }

    /**
     * A pre-edit note that is not the right shape is refused, not applied: `restoreSetup` clears the store and then
     * reads, so a `{}` note threw after the clear and a version 99 note was accepted.  `unfinishedEdit` makes the same
     * checks `load()` makes.
     *
     * MUTATION: removing the shape and version checks from `unfinishedEdit` fails this test on the first note.
     */
    @Test
    public void testANoteThatCannotBeTrustedIsNotApplied() throws IOException
    {
        TileKey sensor = furnished();

        // On DISK, because everything below opens a fresh session that can only see what is there.
        session.saveWithoutReconciling();

        // "config/autonomy", the store's own FOLDER: one directory up, `unfinishedEdit` never sees the notes.
        java.io.File note = new java.io.File(new java.io.File(layout, "config/autonomy"),
            "setup-before-edit.json");

        // NOT in this list: a well-formed but EMPTY note.  A note is a snapshot taken when the editor opened, so an
        // empty one is what a setup that was empty at that moment produces, and reverting to empty is then correct;
        // nothing in the file tells that apart from a corrupt note.
        String[] rubbish =
        {
            "{}",
            "{\"shared\":{\"version\":99},\"configurations\":{}}",
            "not json at all",
        };

        for (String bad : rubbish)
        {
            note.getParentFile().mkdirs();

            java.nio.file.Files.write(note.toPath(),
                bad.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            AutonomySession restarted = new AutonomySession(layout);

            restarted.open(Arrays.asList(pageOnDisk()));

            assertFalse(restarted.edits().revertUnfinishedEdit(),
                "a note this build cannot use was applied anyway: " + bad);

            assertEquals(restarted.trains().getLocomotiveNameAt(sensor), "BR 218",
                "the setup was damaged by a note that could not be used: " + bad);

            assertTrue(restarted.getStore().isStation(sensor),
                "the station went with it: " + bad);

            // KEPT, not deleted: a note this build cannot read may belong to the newer TrainControl run next, and
            // deleting it would throw away that build's safety net.  What must not happen is silence, so the session
            // can tell "there was no note" from "there was one and it was refused", and the interface says the second.
            assertTrue(note.isFile(),
                "a note this build cannot read was deleted rather than left for the build that can: "
                + bad);

            assertTrue(restarted.edits().unusableEditNote(),
                "a refused note was indistinguishable from no note at all, so nothing can report it "
                + "and it is refused again at every start in silence: " + bad);
        }
    }

    /**
     * Deleting the whole setup deletes the note too, or the setup comes back: `deleteEverything` left the note, so the
     * next session build restored the whole deleted setup and saved it.
     *
     * MUTATION: dropping the note's delete from `ConfigurationFiles.deleteEverything` fails this test.
     */
    @Test
    public void testDeletingEverythingDeletesTheNoteToo() throws IOException
    {
        TileKey sensor = furnished();

        session.saveWithoutReconciling();

        // The precondition, stated rather than assumed: every assertion below says something is GONE.
        AutonomySession beforehand = new AutonomySession(layout);

        beforehand.open(Arrays.asList(pageOnDisk()));

        assertEquals(beforehand.trains().getLocomotiveNameAt(sensor), "BR 218",
            "the fixture did not reach the disk, so this test would pass without deleting anything");

        assertTrue(session.edits().beginEditSession(), "the note was not written, so nothing below tests it");

        session.getStore().configurationFiles().deleteEverything();

        AutonomySession restarted = new AutonomySession(layout);

        restarted.open(Arrays.asList(pageOnDisk()));

        assertFalse(restarted.edits().revertUnfinishedEdit(),
            "a deleted setup was put back by the note the editor left behind");

        assertNull(restarted.trains().getLocomotiveNameAt(sensor),
            "the deleted setup came back after a restart");

        assertFalse(restarted.getStore().isStation(sensor),
            "the deleted station came back after a restart");
    }

    /** A sensor square with everything on it a square can carry: a name, a station, a locomotive. */
    private TileKey furnished() throws IOException
    {
        session.open(Arrays.asList(pageOnDisk()));

        session.getStore().configurationFiles().createConfiguration("Only", null);
        session.getStore().setActiveConfiguration("Only");

        TileKey sensor = new TileKey("main", 1, 1);

        session.stations().setPointName(sensor, "Bahnhof");
        session.getStore().setStation(sensor, true);
        session.trains().placeLocomotive(sensor, "BR 218");

        assertEquals(session.trains().getLocomotiveNameAt(sensor), "BR 218", "the fixture did not take");

        return sensor;
    }

    private LayoutDiagram pageOnDisk() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.feedback(page, 3, 1, 6, 12);

        page.setPageId("1");

        return page;
    }
}
