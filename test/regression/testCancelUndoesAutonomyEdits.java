package regression;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.LayoutSandbox;
import support.LogTap;
import support.MainWindow;
import support.Questions;
import support.Reflect;

/**
 * Cancel in the autonomy editor undoes the setup edits made in it (MT-406).  Every setup gesture rebuilds the running
 * layout through `AutonomyConfigurationsPanel.load`, which SAVES the setup and clears the unsaved flag, so Cancel's `mayLeave`
 * must consult the snapshot `LayoutEditor` takes when it opens (`autonomyAsOpened`), not that flag.  On the frozen
 * railway, never `cs2_sample_layout` (OB-111); each claim puts the setup back as it found it.
 *
 * @author Adam
 */
public class testCancelUndoesAutonomyEdits extends FrozenWindowTest
{
    private static LayoutDiagram page;

    private static final String PAGE = "1 - Main";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"),
            "no autonomy configuration, so there is no autonomy mode to open");

        page = frozen.pageOrFail(PAGE);

        // A CONFIGURATION LOADED, as on Adam's railway: the rebuild each gesture asks for, and the save inside it, run
        // only then.
        loadTheConfiguration();
    }

    /** An arrow changed in the autonomy editor is put back by Cancel, in the session and in the file. */
    @Test
    public void testCancelPutsTheArrowsBack() throws Exception
    {
        inTheEditor(editor ->
        {
            TileKey square = aSquareWithOneRoute();

            Map<String, String> before = directions(session);

            click(editor, square);

            Map<String, String> edited = directions(session);

            assertNotEquals(edited, before, "precondition: clicking " + square + " changed no arrow, so there is"
                + " nothing for Cancel to undo");

            assertNotEquals(directions(fromDisk()), before, "precondition: the arrow did not reach the file, so the"
                + " per-gesture save that hid it from Cancel did not run and this is not Adam's editor");

            int asked = cancel(editor);

            assertEquals(directions(session).toString(), before.toString(),
                "Cancel did not put the arrow back in the setup.  Adam, MT-406: 'a one-way run (or any other"
                + " edits to arrows) persist after I press cancel.  They are not undone by cancelling.'"
                + "  Questions asked before closing: " + asked);

            assertEquals(directions(fromDisk()).toString(), before.toString(),
                "Cancel put the arrow back in memory but the file still has the edit, so the next start brings"
                + " it back");
        });
    }

    /**
     * And Cancel asks first, because there is something to throw away: `mayLeave` asks whenever the setup has unsaved
     * edits.
     */
    @Test
    public void testCancelAsksBeforeThrowingTheEditAway() throws Exception
    {
        inTheEditor(editor ->
        {
            click(editor, aSquareWithOneRoute());

            assertTrue(cancel(editor) > 0,
                "Cancel closed the autonomy editor without asking, with an arrow changed in it - the"
                + " unsaved-work question is never put, because the setup has already been saved by the"
                + " time Cancel looks");
        });
    }

    /**
     * Cancel puts back the track lengths a bulk clear took, which is what its confirmation says (OB-223): `tileLengths`
     * is in the setup snapshot the editor takes when it opens.  A sentence nobody has run can be wrong, so this runs
     * it.
     */
    @Test
    public void testCancelPutsTheLengthsBack() throws Exception
    {
        JSONObject asFound = session.edits().snapshotSetup();

        TileKey square = aSquareWithOneRoute();

        // MEASURED BEFORE THE EDITOR OPENS, because what Cancel puts back is the setup as the window found
        // it: a length typed after it opened is an edit, and discarding it is the same mechanism working.
        Components.run(() -> session.lengths().setTileLength(square, 4));

        try
        {
            inTheEditor(editor ->
            {
                assertEquals(session.getStore().getTileLength(square), 4, "precondition: the length was not written");

                int cleared = Components.onTheEventThread(() -> session.lengths().clearEveryTileLength());

                assertTrue(cleared > 0, "precondition: the clear took nothing, so Cancel has nothing to put back");
                assertEquals(session.getStore().getTileLength(square), 0, "precondition: the clear left the length");

                cancel(editor);

                Components.drain(8);

                assertEquals(session.getStore().getTileLength(square), 4,
                    "Cancel did not put back the length a bulk clear took, although the confirmation says it does"
                    + " - the sentence and the behaviour have to agree (AUS-C2)");
            });
        }
        finally
        {
            putBack(asFound);
        }
    }

    /** Save keeps the arrow - the control for the two above. */
    @Test
    public void testSaveKeepsTheArrows() throws Exception
    {
        inTheEditor(editor ->
        {
            TileKey square = aSquareWithOneRoute();

            Map<String, String> before = directions(session);

            click(editor, square);

            Map<String, String> edited = directions(session);

            assertNotEquals(edited, before, "precondition: clicking " + square + " changed no arrow");

            // Any report the save puts up is dismissed - its first button.
            answering(null, () -> press(editor, "saveButtonActionPerformed", (Object) null));

            assertEquals(directions(session), edited, "Save did not keep the arrow in the setup");
            assertEquals(directions(fromDisk()), edited, "Save did not keep the arrow in the file");
        });
    }

    /**
     * A length typed for a selection is one edit to Cancel, which puts every square back: the selection's squares are
     * written in one re-derivation, still inside the setup the editor opened on.
     *
     * MUTATION: have `discardAutonomyWork` skip `restoreSetup` when the window has its opening snapshot, and this fails.
     */
    @Test
    public void testCancelPutsBackALengthGivenToASelection() throws Exception
    {
        final List<TileKey> picked = new ArrayList<>();

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (PAGE.equals(tile.getPage()) && session.directions().getRoutes(tile).size() == 1 && session.directions().canCarryDirection(tile)
                && !TilePorts.hasPortal(session.getGraph().getTiles().get(tile).getType()))
            {
                picked.add(tile);
            }

            if (picked.size() == 2) break;
        }

        assertEquals(picked.size(), 2, "precondition: no two plain track squares on " + PAGE);

        final Map<TileKey, Integer> before = new LinkedHashMap<>();

        for (TileKey square : picked) before.put(square, session.getStore().getTileLength(square));

        inTheEditor(editor ->
        {
            final AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

            // Picked out with a shift-click, and the length typed
            Components.run(() ->
            {
                for (TileKey square : picked) panel.tileClicked(square, null, true);

                panel.applyLengthAnswer(picked.get(1), 37);
            });

            Components.drain(8);

            for (TileKey square : picked)
            {
                assertEquals(session.getStore().getTileLength(square), 37, "precondition: " + square
                    + " did not get the length typed for the selection");
            }

            cancel(editor);

            Components.drain(8);

            for (TileKey square : picked)
            {
                assertEquals(session.getStore().getTileLength(square), (int) before.get(square), "Cancel did not put"
                    + " back " + square + "'s length after a length was typed for a selection holding it");
            }
        });
    }

    /**
     * And the locomotives a bulk clear took off come back with Cancel (OB-194), so the clear must not say "Cancel will
     * not put them back".  Asked through the real Bulk Tools door and the real Cancel.
     */
    @Test
    public void testCancelPutsBackTheLocomotivesABulkClearTook() throws Exception
    {
        inTheEditor(editor ->
        {
            Map<String, String> before = placements();

            assertFalse(before.isEmpty(), "precondition: no locomotive stands anywhere on the snapshot, so a bulk"
                + " clear takes nothing and Cancel has nothing to put back");

            clearAllPlacements(editor);

            assertTrue(placements().isEmpty(), "precondition: the bulk clear left " + placements() + " on the setup,"
                + " so there is nothing for Cancel to put back");

            cancel(editor);

            Components.drain(8);

            assertEquals(placements(), before,
                "Cancel did not put back the locomotives the bulk clear took off the setup");

            Set<String> running = new TreeSet<>();

            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() != null) running.add(point.getCurrentLocomotive().getName());
            }

            assertTrue(running.containsAll(before.values()),
                "Cancel put the locomotives back in the setup but not on the running railway: standing now "
                + running + ", before the clear " + before.values());
        });
    }

    /**
     * Discard on the way out of the application puts back the locomotives a bulk clear took, as Cancel does.  The exit
     * ends in `System.exit`, so it is asked in two parts: the real `LayoutEditor.maySettleBeforeExit` answered Discard,
     * then the fold (`captureRunningLayout`) without writing the operator's `UIState.data`.  The running layout was
     * rebuilt after the clear and the exit's fold would otherwise put it back over the setup.
     */
    @Test
    public void testDiscardOnTheWayOutPutsBackTheLocomotivesABulkClearTook() throws Exception
    {
        inTheEditor(editor ->
        {
            Map<String, String> before = placements();
            assertFalse(before.isEmpty(), "precondition: no locomotive stands anywhere on the snapshot");
            clearAllPlacements(editor);
            assertTrue(placements().isEmpty(), "precondition: the bulk clear left " + placements() + " on the setup");
            assertTrue(discardOnTheWayOut(editor) > 0, "precondition: the exit did not ask about the unsaved clear");
            assertEquals(placements(), before,
                "Discard on the way out restored the setup, and the save on the way out then folded the running"
                + " layout - still without the cleared locomotives - back over it");
            Map<String, String> onDisk = new TreeMap<>();
            AutonomySession reread = fromDisk();
            for (TileKey tile : reread.getReducer().getPoints().keySet())
            {
                String name = reread.trains().getLocomotiveNameAt(tile);
                if (name != null) onDisk.put(tile.toString(), name);
            }
            assertEquals(onDisk, before, "the file does not hold the locomotives Discard put back, so the next start"
                + " opens without them");
        });
    }

    /**
     * The exit asks each open window ONCE: a page with unsaved work asked twice would let Discard and then Save write
     * the discarded work on the way out, since `settleUnsavedWork` decides from `canUndo()`, which a Save does not
     * clear.
     * Asked of `everyOpenWindowMaySettle` by counting the dialogs it raises; a source-shape rule cannot see this.
     */
    @Test
    public void testTheExitAsksOneQuestionPerEditor() throws Exception
    {
        final LayoutEditor was = MainWindow.openEditor(ui);

        inTheEditor(editor ->
        {
            MainWindow.set(ui, "openEditor", editor);

            Map<String, String> before = directions(session);

            click(editor, aSquareWithOneRoute());

            // THE PRECONDITION IS THE EDIT, not `canUndo()`, which is the TRACK-mode undo: in autonomy mode
            // the editor is asked on the strength of the autonomy snapshot it took when it opened.
            assertNotEquals(directions(session), before,
                "precondition: the click changed no arrow, so the exit has nothing to ask about");

            final boolean[] mayExit = new boolean[1];

            int asked = answering(I18n.t("layout.ui.switchDiscard"), () ->
            {
                Components.run(() -> mayExit[0] = ui.editorWindows().everyOpenWindowMaySettle());
                Components.drain(8);
            });

            assertTrue(mayExit[0], "precondition: Discard did not let the exit go ahead");

            assertEquals(asked, 1,
                "the exit asked " + asked + " questions about one page of unsaved work.  None means it stopped"
                + " asking at all (OB-070); two means the editor is asked twice, and a Discard followed by a"
                + " Save then writes the discarded work to disk on the way out (VB2-B1)");
        }, () -> MainWindow.set(ui, "openEditor", was));
    }

    /**
     * And an arrow changed in the editor is put back by Discard on the way out - the control for the claim above.  The
     * exit's fold does not carry arrows; kept so the rebuild cannot bring one back without this saying so.
     */
    @Test
    public void testDiscardOnTheWayOutPutsTheArrowsBack() throws Exception
    {
        inTheEditor(editor ->
        {
            TileKey square = aSquareWithOneRoute();
            Map<String, String> before = directions(session);
            click(editor, square);
            assertNotEquals(directions(session), before, "precondition: clicking " + square + " changed no arrow");
            discardOnTheWayOut(editor);
            assertEquals(directions(session).toString(), before.toString(),
                "Discard on the way out did not keep the arrow put back in the setup");
            assertEquals(directions(fromDisk()).toString(), before.toString(),
                "Discard on the way out did not keep the arrow put back in the file");
        });
    }

    /**
     * And a home set in the editor is put back by Discard on the way out.  The exit's fold carries more than placements
     * (`active`, `maxTrainLength`, `speedMultiplier`, `priority`, `home`, `excludedLocs`), so a discarded home would be
     * written back too, which the arrow claim cannot show.  The home is set through the session and the running layout
     * rebuilt, as the editor's home door does.
     */
    @Test
    public void testDiscardOnTheWayOutPutsTheHomeBack() throws Exception
    {
        inTheEditor(editor ->
        {
            final Map.Entry<TileKey, String> standing = aLocomotiveWithNoHome();
            final TileKey at = standing.getKey();
            final String name = standing.getValue();
            Map<String, String> before = homes(session);
            giveAHomeAndRebuild(at, name, before);
            discardOnTheWayOut(editor);
            assertEquals(homes(session), before,
                "Discard on the way out restored the setup, and the save on the way out then folded the running"
                + " layout - still carrying the home given to " + name + " - back over it");
            assertEquals(homes(fromDisk()), before, "the file keeps the home Discard threw away");
        });
    }

    /**
     * A setup edit declined during a run is not removed by the next door that folds the running layout back: the exit
     * save skips its fold while the flag is set, and `captureRunningLayout` must too.  The state is set up as the race
     * leaves it and the fold called directly, not through `openLayoutEditor`.
     */
    @Test
    public void testADeclinedEditSurvivesTheNextCapture() throws Exception
    {
        JSONObject asFound = session.edits().snapshotSetup();
        final Reflect.RunField declined = Reflect.runField("setupEditDeclinedDuringRun");
        try
        {
            final Map.Entry<TileKey, String> standing = aLocomotiveWithNoHome();
            final TileKey at = standing.getKey();
            final String name = standing.getValue();
            Components.run(() ->
            {
                session.trains().setHome(at, name);
                session.saveWithoutReconciling();
            });
            Components.drain(8);
            Map<String, String> edited = homes(session);
            assertEquals(edited.get(at.toString()), name, "precondition: the home did not reach the setup");
            assertEquals(homes(fromDisk()).get(at.toString()), name, "precondition: the home did not reach the file");
            // The running layout was not rebuilt after the write, so it does not carry the home: the fold removed it.
            declined.setBoolean(ui, true);
            foldTheRunningLayout();
            assertEquals(homes(session).get(at.toString()), name,
                "the fold removed the home that was declined during the run - the layout it folded was built"
                + " before the edit - so the promise that the edit is picked up at the next load is broken"
                + " before the exit can keep it (ACC-B3)");
            assertEquals(homes(fromDisk()).get(at.toString()), name, "the file lost the declined home");
        }
        finally
        {
            declined.setBoolean(ui, false);
            putBack(asFound);
        }
    }

    /**
     * The declined-edit guard ends once a rebuild has carried the edit (OB-183): `setupEditDeclinedDuringRun` stops
     * every fold of the running layout back into the setup.  Cleared only by a rebuild that REPLACED the running
     * layout: `load` can decline, and a declined load has carried nothing.
     */
    @Test
    public void testTheDeclinedEditGuardEndsWhenARebuildCarriesTheEdit() throws Exception
    {
        final Reflect.RunField declined = Reflect.runField("setupEditDeclinedDuringRun");
        try
        {
            declined.setBoolean(ui, true);
            final Object before = model.getAutoLayout();
            Components.run(ui::rebuildRunningLayoutFromSetup);
            Components.drain(8);
            assertNotSame(model.getAutoLayout(), before,
                "precondition: the rebuild did not replace the running layout, so it carried nothing and the guard"
                + " is right to stay");
            assertFalse(declined.getBoolean(ui),
                "the running layout was rebuilt from the setup - the declined edit with it - and the guard is still"
                + " up, so no door folds the railway back for the rest of the session and the next start puts every"
                + " train back where it stood before the run (AMS-B1)");
        }
        finally
        {
            declined.setBoolean(ui, false);
        }
    }

    /**
     * A rebuild that did NOT replace the running layout leaves the guard up: the control on the claim above, which
     * clearing the flag unconditionally would pass.  A declined load has carried no edit, so the fold it would allow
     * would write the pre-edit layout back over the setup.
     */
    @Test
    public void testADeclinedRebuildLeavesTheDeclinedEditGuardUp() throws Exception
    {
        final Reflect.RunField declined = Reflect.runField("setupEditDeclinedDuringRun");
        final JSONObject asFound = session.edits().snapshotSetup();
        try
        {
            declined.setBoolean(ui, true);
            // A SETUP THAT WILL NOT BUILD, so `load` reverts before it replaces the running layout: a locomotive
            // recorded on two squares is refused outright.
            TileKey first = null;
            TileKey second = null;
            String twice = null;
            for (TileKey tile : session.getReducer().getPoints().keySet())
            {
                String standing = session.trains().getLocomotiveNameAt(tile);
                if (standing != null && first == null)
                {
                    first = tile;
                    twice = standing;
                }
                else if (standing == null && first != null)
                {
                    second = tile;
                    break;
                }
            }
            if (second == null) throw new AssertionError("no square to record a second copy of a placed train on");
            final TileKey copy = second;
            final JSONObject standing = new JSONObject().put("name", twice);
            Components.run(() ->
            {
                session.stations().setPointProperty(copy, "loc", standing);
                ui.rebuildRunningLayoutFromSetup();
            });
            Components.drain(8);
            // WHAT "DECLINED" MEANS HERE: the load ran and produced nothing usable.  A locomotive on two squares does
            // not stop the GRAPH being built (`hasBlockingProblems` asks the graph), so the rebuild reaches the
            // railway, which refuses it; an invalid railway has carried no edit, so the guard must stay up.
            assertFalse(model.getAutoLayout() != null && model.getAutoLayout().isValid(),
                "precondition: the rebuild produced a valid railway from a setup holding " + twice + " on two squares, so"
                + " this is not the declined case and the claim below proves nothing");
            assertTrue(declined.getBoolean(ui),
                "the rebuild was declined - nothing carried the edit - and the guard came down anyway, so the next fold"
                + " writes the layout from before the edit back over it (AMV-C7)");
        }
        finally
        {
            putBack(asFound);
            declined.setBoolean(ui, false);
        }
    }

    /**
     * A pre-edit note with a value of the wrong type inside it (a page name that is a list) is refused, and the setup
     * and the session survive: `restoreSetup` reads with strict accessors and must not throw part way with nothing to
     * put back.  The revert says it did nothing, and the note is kept and reported as unusable.
     *
     * MUTATION: let the throw out of `SessionEdits.revertUnfinishedEdit` again, and this fails.
     */
    @Test
    public void testANoteThatWillNotReadLeavesTheSetupAndTheSession() throws Exception
    {
        File note = new File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");

        assertFalse(note.exists(), "precondition: a pre-edit note is in the sandbox already");

        JSONObject written = session.edits().snapshotSetup();

        JSONObject shared = written.getJSONObject("shared");

        JSONObject pages = shared.optJSONObject("pages");

        if (pages == null)
        {
            pages = new JSONObject();

            shared.put("pages", pages);
        }

        pages.put("GSP-C4", new JSONArray());

        try
        {
            Files.write(note.toPath(), written.toString(2).getBytes(StandardCharsets.UTF_8));

            AutonomySession restarted = fromDisk();

            assertNotNull(restarted.getStore().editNote().unfinishedEdit(), "precondition: the note failed the shape check, so it is"
                + " refused before anything reads it and this is not the case GSP-C4 is about");

            JSONObject before = restarted.edits().snapshotSetup();

            boolean reverted;

            try
            {
                reverted = restarted.edits().revertUnfinishedEdit();
            }
            catch (RuntimeException thrown)
            {
                fail("a note with a value of the wrong type threw out of revertUnfinishedEdit, so the window opens no"
                    + " setup - at every start, because the note is never forgotten (GSP-C4): " + thrown);

                return;
            }

            assertFalse(reverted, "a note that would not read was reported as put back");

            assertTrue(restarted.edits().snapshotSetup().similar(before), "a note that would not read changed the setup it was"
                + " refused over (GSP-C4)");

            assertTrue(note.isFile(), "a note this build could not read was deleted rather than left for the build that"
                + " can");

            assertTrue(restarted.edits().unusableEditNote(), "a note refused for a value of the wrong type is not reported, so it"
                + " is refused at every start in silence");
        }
        finally
        {
            Files.deleteIfExists(note.toPath());
        }
    }
    /** How the note stands when a Save from the leave or exit question renews it. */
    private enum Held { OPEN, LOCKED }

    /** Makes one edit, then Saves with the note held as asked; returns what the Save logged. */
    private List<String> logOfASaveWithTheNote(Held held) throws Exception
    {
        File note = new File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");

        List<String> logged = new CopyOnWriteArrayList<>();

        Logger logger = Logger.getLogger(MarklinControlStation.class.getName());

        Handler tap = LogTap.messagesInto(logged);

        inTheEditor(editor ->
        {
            Map<String, String> before = directions(session);

            click(editor, aSquareWithOneRoute());

            Map<String, String> edited = directions(session);

            assertNotEquals(edited, before, "precondition: the click changed no arrow");

            assertTrue(note.isFile(), "precondition: the editor wrote no crash note");

            logger.addHandler(tap);

            // Open allows writing but not deleting; a lock on top of it stops the write as well
            try (RandomAccessFile holding = new RandomAccessFile(note, "rw"))
            {
                FileLock lock = held == Held.LOCKED ? holding.getChannel().lock() : null;

                press(editor, "saveBeforeLeaving");
            }

            logger.removeHandler(tap);

            AutonomySession restarted = fromDisk();

            restarted.edits().revertUnfinishedEdit();

            if (held != Held.LOCKED)
            {
                assertEquals(directions(restarted).toString(), edited.toString(), "after a Save whose note could not be"
                    + " renewed, the next start put the setup back to before the Save");
            }

        }, () -> logger.removeHandler(tap));

        return logged;
    }

    /**
     * A Save from the leave or exit question renews the crash note; when the note is held open (a OneDrive upload, a
     * scanner) and cannot be replaced, the old one must not survive to undo the Save at the next start, and nothing the
     * user must act on is logged: the note was rewritten with the saved setup.
     *
     * MUTATION: ignore the result of `beginEditSession` in `takeTheUndoPoint` again, and the next start undoes the Save;
     * log the warning for every outcome, and the log has it.
     */
    @Test
    public void testASaveWhoseNoteIsHeldOpenLeavesNoStaleNoteAndNoWarning() throws Exception
    {
        assertEquals(logOfASaveWithTheNote(Held.OPEN).stream().filter(m -> m.contains("setup-before-edit")).count(), 0L,
            "a note rewritten with the saved setup was reported as a problem");
    }

    /**
     * A note that can be neither removed nor rewritten is reported, with the file to delete.
     *
     * MUTATION: leave out the `logf("autosetup.log.noteRenewalFailed")` in `takeTheUndoPoint`, and this fails.
     */
    @Test
    public void testASaveWhoseNoteCanBeNeitherRemovedNorRewrittenLogsTheWarning() throws Exception
    {
        List<String> said = logOfASaveWithTheNote(Held.LOCKED);

        assertEquals(said.stream().filter(m -> m.equals(I18n.f("autosetup.log.noteRenewalFailed"))).count(), 1L,
            "a note that stays stale was not reported: " + said);
    }

    /**
     * The crash note puts each train back where the editor opened it, turned as often as it was turned since.
     *
     * MUTATION: leave the note out of `SetupTrains.turned`, and the train comes back facing as at opening.
     */
    @Test
    public void testACrashRevertKeepsATurnMadeAfterAMove() throws Exception
    {
        File note = new File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");

        assertFalse(note.exists(), "precondition: a pre-edit note is in the sandbox already");

        TileKey placed = null;
        TileKey empty = null;

        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            if (session.trains().facingChoices(tile).size() != 2) continue;

            if (session.trains().getLocomotiveNameAt(tile) != null && session.trains().getFacing(tile) != null) placed = tile;
            else if (session.trains().getLocomotiveNameAt(tile) == null && session.getStore().isStation(tile)) empty = tile;
        }

        assertNotNull(placed, "precondition: no placed train on a square with two facings");
        assertNotNull(empty, "precondition: no empty station with two facings");

        final TileKey square = placed;
        final TileKey to = empty;
        final String name = session.trains().getLocomotiveNameAt(square);
        final JSONObject opened = session.edits().snapshotSetup();
        final TilePorts.Side before = session.trains().getFacing(square);
        final TilePorts.Side turned = session.trains().facingChoices(square).get(0) == before
            ? session.trains().facingChoices(square).get(1) : session.trains().facingChoices(square).get(0);

        try
        {
            // As an editor opening takes it, with the build the note goes back to
            assertTrue(Components.onTheEventThread(session.edits()::beginEditSession), "precondition: the crash note was not"
                + " written");

            assertEquals(Components.onTheEventThread(() ->
            {
                session.trains().placeLocomotive(to, name);
                session.trains().setFacing(to, session.trains().facingChoices(to).get(0));
                return session.trains().flipFacing(name, null);
            }), to, "precondition: " + name + " was not turned on " + to);

            assertTrue(Components.onTheEventThread(() ->
            {
                // And counted, as `TrainControlUI.followTheTurn` counts every reversal it follows
                session.trains().turned(name);
                return session.saveQuietly();
            }), "precondition: the setup was not written");

            AutonomySession restarted = fromDisk();

            assertTrue(restarted.edits().revertUnfinishedEdit(), "precondition: the crash note was not put back");
            assertEquals(restarted.trains().getLocomotiveNameAt(square) + " facing " + restarted.trains().getFacing(square),
                name + " facing " + turned, "after a restart, " + name + " moved to " + empty + " and reversed there"
                + " came back to " + square + " facing as at opening (" + before + ")");
        }
        finally
        {
            putBack(opened);

            session.edits().endEditSession();

            Files.deleteIfExists(note.toPath());
        }
    }

    /**
     * Puts the setup back, on the event thread as every write to it here: a refresh the window has posted walks the same
     * maps there.
     */
    private static void putBack(JSONObject setup) throws Exception
    {
        Components.run(() -> session.edits().restoreSetup(setup));
    }

    /** Every home the setup records, square by square, as a session holds it. */
    private static Map<String, String> homes(AutonomySession of)
    {
        Map<String, String> out = new TreeMap<>();
        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            Object home = of.stations().getPointProperty(tile, "home");
            if (home != null) out.put(tile.toString(), String.valueOf(home));
        }
        return out;
    }

    /** Every placement the setup records, square by square. */
    private static Map<String, String> placements()
    {
        Map<String, String> out = new TreeMap<>();

        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            String name = session.trains().getLocomotiveNameAt(tile);

            if (name != null) out.put(tile.toString(), name);
        }

        return out;
    }

    /** A square whose locomotive has no home yet, with the locomotive's name. */
    private static Map.Entry<TileKey, String> aLocomotiveWithNoHome()
    {
        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            String name = session.trains().getLocomotiveNameAt(tile);

            if (name != null && session.stations().getPointProperty(tile, "home") == null)
            {
                return new AbstractMap.SimpleEntry<>(tile, name);
            }
        }

        fail("precondition: no square with a locomotive and no home to give it one");

        return null;
    }

    /** Gives the locomotive a home through the session and rebuilds the running layout, as the editor's home door does. */
    private static void giveAHomeAndRebuild(final TileKey at, final String name, Map<String, String> before) throws Exception
    {
        Components.run(() ->
        {
            session.trains().setHome(at, name);
            ui.rebuildRunningLayoutFromSetup();
        });
        Components.drain(8);
        assertNotEquals(homes(session), before, "precondition: making " + at + " home to " + name + " changed nothing");
        assertTrue(theRunningLayoutCarriesTheHomeOf(name), "precondition: the running layout does not carry the home given"
            + " to " + name + ", so a fold has nothing to write back and this claim cannot fail");
    }

    /** Whether the running layout has a square whose home is the named locomotive. */
    private static boolean theRunningLayoutCarriesTheHomeOf(String name)
    {
        for (Point point : model.getAutoLayout().getPoints())
        {
            if (point.getHomeLoc() != null && name.equals(point.getHomeLoc().getName())) return true;
        }

        return false;
    }

    /** Bulk Tools' clear of every placement, answered Yes. */
    private static void clearAllPlacements(LayoutEditor editor) throws Exception
    {
        AbstractButton clear = AutonomyPanel.bulkItem(AutonomyEditorPanel.of(editor),
            I18n.f("autolayout.ui.menuClearLocomotives", placements().size()));

        answering(Questions.YES, () -> Components.run(clear::doClick));

        Components.drain(8);
    }

    /** Calls the exit's fold of the running layout back into the setup (`captureRunningLayout`) on the event thread. */
    private static void foldTheRunningLayout() throws Exception
    {
        Components.run(() -> ((AutonomyLifecycle.Main) ui).captureRunningLayout());
        Components.drain(8);
    }

    /**
     * Leaves the application with the question about the editor's work answered Discard, then folds the running layout
     * back into the setup as the exit does; how many questions were asked.
     */
    private static int discardOnTheWayOut(LayoutEditor editor) throws Exception
    {
        final boolean[] mayExit = new boolean[1];

        int asked = answering(I18n.t("layout.ui.switchDiscard"), () ->
        {
            Components.run(() -> mayExit[0] = editor.maySettleBeforeExit());
            Components.drain(8);
        });

        assertTrue(mayExit[0], "precondition: Discard did not let the exit go ahead");

        foldTheRunningLayout();

        return asked;
    }

    /**
     * Cancel in the TRACK editor puts the setup back as it was when the window opened, whatever wrote it since (a
     * delete there, or the main window): no autonomy mode is ever built, so the undo point the window took on opening
     * is all Cancel has.
     *
     * MUTATION: take the undo point where the autonomy mode is built instead of in `LayoutEditor`'s constructor, or
     * skip `restoreSetup` in `EditorUndoPoint.undoAutonomyEdits`, and this fails.
     */
    @Test
    public void testCancelInTheTrackEditorPutsTheSetupBackAsOpened() throws Exception
    {
        final TileKey square = aSquareWithOneRoute();
        final int asOpened = session.getStore().getTileLength(square);
        final LayoutEditor built = frozen.render(page, false);
        try
        {
            Components.drain(8);
            assertFalse(built.isAutonomyMode(), "precondition: the editor opened in autonomy mode");

            // The diagram is left alone, so Cancel asks nothing and the page stays as the other claims find it.
            Components.run(() -> session.getStore().setTileLength(square, asOpened + 7));
            press(built, "confirmExit");
            assertEquals(session.getStore().getTileLength(square), asOpened,
                "Cancel in the track editor left the setup as it was changed since the window opened on it");
        }
        finally
        {
            FrozenEditor.dispose(built);

            // The track editor's exit re-reads the pages and the page and session here go stale: a new window for the
            // other claims
            closeTheWindow();
            setUpClass();
        }
    }

    // ---------------------------------------------------------------- the fixture

    /** What a claim does with the autonomy editor it is given. */
    private interface InTheEditor
    {
        void run(LayoutEditor editor) throws Exception;
    }

    /** A claim on a fresh autonomy editor, closed after it and the setup put back as it was, whatever the claim does. */
    private static void inTheEditor(InTheEditor claim) throws Exception
    {
        inTheEditor(claim, () -> { });
    }

    /** The same, with the claim's own cleanup, run first. */
    private static void inTheEditor(InTheEditor claim, Components.Action cleanup) throws Exception
    {
        JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        try
        {
            claim.run(editor);
        }
        finally
        {
            cleanup.run();

            FrozenEditor.dispose(editor);

            putBack(asFound);
        }
    }

    /** Does this with every question answered by the button that says `button`, or by its first when null; how many. */
    private static int answering(String button, Components.Action gesture) throws Exception
    {
        try (Answering answering = Answering.start(message -> button == null ? null : Answering.press(button)))
        {
            gesture.run();

            return answering.asked().size();
        }
    }

    /** A fresh autonomy editor on the frozen railway's first page. */
    private static LayoutEditor opened() throws Exception
    {
        LayoutEditor built = frozen.render(page, true);

        Components.drain(8);

        assertTrue(built.isAutonomyMode(), "the editor did not open in autonomy mode");

        return built;
    }

    /** A plain track square on the page: one route, able to carry a direction, not a link. */
    private static TileKey aSquareWithOneRoute()
    {
        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (!PAGE.equals(tile.getPage())) continue;

            if (session.directions().getRoutes(tile).size() != 1 || !session.directions().canCarryDirection(tile)) continue;

            if (TilePorts.hasPortal(session.getGraph().getTiles().get(tile).getType()))
            {
                continue;
            }

            return tile;
        }

        fail("no plain track square on " + PAGE + " to change an arrow on");

        return null;
    }

    /** Every recorded direction on the page, by square and route, as a store holds it. */
    private static Map<String, String> directions(AutonomySession of)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (!PAGE.equals(tile.getPage())) continue;

            for (RouteId route : session.directions().getRoutes(tile).keySet())
            {
                Object direction = of.getStore().getTileDirection(tile, route);

                if (direction != null) out.put(tile + "/" + route, String.valueOf(direction));
            }
        }

        return out;
    }

    /** The setup as the file holds it, read by a session of its own. */
    private static AutonomySession fromDisk() throws Exception
    {
        AutonomySession reread = new AutonomySession(sandbox.getFolder());

        reread.open(LayoutSandbox.wiredPages(model));

        return reread;
    }

    /** A click on a square with no tool armed, through the panel's own door. */
    private static void click(final LayoutEditor editor, final TileKey square) throws Exception
    {
        AutonomyPanel.click(AutonomyEditorPanel.of(editor), square);

        // The rebuild of the running layout is posted, and so is anything it posts
        Components.drain(8);
    }

    /** The Cancel button's action, answered Yes to throwing the edits away; how many questions it asked. */
    private static int cancel(LayoutEditor editor) throws Exception
    {
        return answering(Questions.YES, () -> press(editor, "confirmExit"));
    }

    /** One of the editor's own actions on the event thread, with what it posts. */
    private static void press(LayoutEditor editor, String action, Object... args) throws Exception
    {
        Components.run(() -> EditorWindow.call(editor, action, args));
        Components.drain(8);
    }

    /**
     * A fold between Cancel's discard and the hand-over behind it keeps the setup as it was: a door that folds the
     * railway into the configuration while Cancel's handler ran (Export, the exit) must not find the window gone and
     * write the discarded edit back.  The fold is queued as such a click is, before Cancel's tail.
     *
     * MUTATION: leave the railway to the hand-over after a discard, and this fails.
     */
    @Test
    public void testAFoldBehindCancelKeepsTheHomeBack() throws Exception
    {
        inTheEditor(editor ->
        {
            final Map.Entry<TileKey, String> standing = aLocomotiveWithNoHome();
            final TileKey at = standing.getKey();
            final String name = standing.getValue();
            Map<String, String> before = homes(session);
            giveAHomeAndRebuild(at, name, before);
            final Object[] said = {"not run", "not run"};
            Components.run(() ->
            {
                // QUEUED BEFORE CANCEL'S TAIL, as a click on the main window is while its handler runs
                SwingUtilities.invokeLater(() ->
                {
                    try
                    {
                        ((AutonomyLifecycle.Main) ui).captureRunningLayout();
                        said[1] = editor.isDisplayable() ? "folded with the editor open" : "folded";
                    }
                    catch (RuntimeException failed)
                    {
                        said[1] = failed;
                    }
                });
                // CANCEL'S TAIL once "exit without saving" is answered: mayLeave's discard, then the close
                said[0] = EditorWindow.call(editor, "discardAutonomyWork");
                EditorWindow.call(editor, "closeUnread", false);
            });
            Components.drain(8);
            assertNull(said[0], "precondition: the discard failed: " + said[0]);
            assertEquals(said[1], "folded", "precondition: the fold did not run between the close and the hand-over");
            assertEquals(homes(session), before, "a fold between Cancel's discard and the hand-over behind it wrote the"
                + " home given to " + name + " back into the setup (RSA26-C1)");
            assertEquals(homes(fromDisk()), before, "the file keeps the home Cancel threw away (RSA26-C1)");
        });
    }
}
