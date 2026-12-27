package org.traincontrol.automationui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONString;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * `EditNote` on its own, over a store in a scratch folder: the pre-edit note written, read back, rewritten by repairs and
 * forgotten.  Its integration claims are `regression.testCancelRestoresPlacements`,
 * `regression.testCancelUndoesAutonomyEdits` and `ui.testChangeRouteIdPaysWhatItCouldNotWrite`.
 */
public class testEditNote
{
    private File layout;
    private AutonomyCompanionStore store;

    @BeforeMethod
    public void setUp() throws Exception
    {
        layout = Files.createTempDirectory("editnote").toFile();
        store = new AutonomyCompanionStore(layout);
        store.configurations.put("Main", new JSONObject().put("globals", new JSONObject()
            .put("timetable", new JSONArray().put(new JSONObject().put("loc", "Old")))
            .put("activateRouteIDs", new JSONArray().put(3))));
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(layout.toPath()))
        {
            walk.sorted(Collections.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private JSONObject globalsInTheNote()
    {
        return store.editNote().unfinishedEdit().getJSONObject("configurations").getJSONObject("Main")
            .getJSONObject("globals");
    }

    /**
     * The note written before an edit reads back until the edit ends properly, and then it is gone, also one that a save
     * cut off had left beside its place (OB-811).
     *
     * MUTATION: make `EditNote.forgetTheNote` answer GONE without deleting the file, or drop its sweep, and this fails.
     */
    @Test
    public void testTheNoteLastsUntilTheEditEnds() throws Exception
    {
        assertNull(store.editNote().unfinishedEdit());
        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));
        assertTrue(store.editNote().hasUnfinishedEditNote());
        assertEquals(globalsInTheNote().getJSONArray("timetable").getJSONObject(0).getString("loc"), "Old");

        assertTrue(store.editNote().forgetBeforeEdit());
        assertFalse(store.editNote().hasUnfinishedEditNote(), "the note outlived a proper end of the edit");
        assertEquals(store.editNote().forgetTheNote(), EditNote.Note.GONE);

        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));
        File note = store.editNote().beforeEditFile();
        Files.copy(note.toPath(), new File(note.getPath() + ".tmp811.part").toPath());
        Files.move(note.toPath(), new File(note.getPath() + ".tmp811.part.old").toPath());
        assertTrue(store.editNote().forgetBeforeEdit());
        org.traincontrol.util.Util.sweepStaleStaging(note.getParentFile());
        assertFalse(store.editNote().hasUnfinishedEditNote(), "the next layout read would undo the saved edit");
    }

    /**
     * A note that is not snapshotSetup's shape, or from a newer build, is refused but kept on disk.
     *
     * MUTATION: in `EditNote.unfinishedEdit`, leave out the version check, and this fails.
     */
    @Test
    public void testANoteFromANewerBuildIsRefusedAndKept() throws Exception
    {
        JSONObject newer = store.snapshotSetup();
        newer.getJSONObject("shared").put("version", AutonomyCompanionStore.VERSION + 1);
        assertTrue(store.editNote().rememberBeforeEdit(newer));

        assertNull(store.editNote().unfinishedEdit());
        assertTrue(store.editNote().hasUnfinishedEditNote());

        Files.write(store.editNote().beforeEditFile().toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        assertNull(store.editNote().unfinishedEdit());
        assertTrue(store.editNote().hasUnfinishedEditNote());
    }

    /**
     * A locomotive renamed and a route renumbered during the edit reach the note, so a crash revert keeps them.
     *
     * MUTATION: in `EditNote.repairTheUnfinishedEditNote`, return before the rewrite, and this fails.
     */
    @Test
    public void testRepairsDuringAnEditReachTheNote()
    {
        assertTrue(store.editNote().routeRenumberedInTheNote(3, 4), "no note is no failure");
        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));

        store.repairs().locomotiveRenamed("Old", "New");
        assertTrue(store.editNote().routeRenumberedInTheNote(3, 4));

        assertEquals(globalsInTheNote().getJSONArray("timetable").getJSONObject(0).getString("loc"), "New");
        assertEquals(globalsInTheNote().getJSONArray("activateRouteIDs").toList(), Collections.singletonList(4));
        assertFalse(store.editNote().didTheNoteRepairFail());
    }

    /**
     * A rewrite that cannot be written is said once: the flag clears when it is read.
     *
     * MUTATION: in `EditNote.didTheNoteRepairFail`, read the flag without clearing it, and this fails.
     */
    @Test
    public void testAFailedRewriteIsSaidOnce()
    {
        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));

        store.editNote().rewriteTheUnfinishedEditNote(note ->
        {
            note.put("unwritable", (JSONString) () ->
            {
                throw new IllegalStateException("cannot be written");
            });
            return true;
        });

        assertTrue(store.editNote().didTheNoteRepairFail());
        assertFalse(store.editNote().didTheNoteRepairFail(), "the same miss was said twice");
        assertNotNull(store.editNote().unfinishedEdit(), "the failed rewrite damaged the note");
    }

    /**
     * A note that can be neither deleted nor rewritten in place is STALE, the one outcome the editor warns about.
     *
     * MUTATION: empty the catch in `EditNote.forgetTheNote`, and this fails.
     */
    @Test
    public void testANoteThatCannotGoIsStale() throws Exception
    {
        // Only Windows refuses to delete an open file; elsewhere the note goes, and this would say nothing true
        if (!System.getProperty("os.name").startsWith("Windows"))
            throw new org.testng.SkipException("a note cannot be held undeletable here: only Windows refuses to delete an open file");

        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));
        File note = store.editNote().beforeEditFile();

        store.configurations.get("Main").put("unwritable", (JSONString) () ->
        {
            throw new IllegalStateException("cannot be written");
        });

        // Open, the note cannot be deleted (Windows)
        try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(note, "r"))
        {
            assertEquals(store.editNote().forgetTheNote(), EditNote.Note.STALE);
        }

        assertTrue(note.isFile(), "the note went");
    }
}
