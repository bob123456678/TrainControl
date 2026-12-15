package regression;

import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import java.awt.Window;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Components;
import support.Display;
import support.Reflect;
import support.Teardown;

/**
 * Cancel in the autonomy editor undoes the setup edits made in it (MT-406).  Every setup gesture rebuilds the running
 * layout through `AutonomyConfigurationsPanel.load`, which SAVES the setup and clears the unsaved flag, so Cancel's `mayLeave`
 * must consult the snapshot `LayoutEditor` takes when it opens (`autonomyAsOpened`), not that flag.  On the frozen
 * railway, never `cs2_sample_layout` (OB-111); each claim puts the setup back as it found it.
 *
 * @author Adam
 */
public class testCancelUndoesAutonomyEdits
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static LayoutDiagram page;

    private static final String PAGE = "1 - Main";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the editor and its Cancel button need a display");

        support.FrozenEditor frozen = support.FrozenEditor.window("live-snapshot");

        sandbox = frozen.sandbox;
        model = frozen.model;
        ui = frozen.ui;

        session = frozen.sessionOrFail("no autonomy configuration, so there is no autonomy mode to open");

        page = frozen.pageOrFail(PAGE);

        // A CONFIGURATION LOADED, as on Adam's railway: the rebuild each gesture asks for, and the save inside it, run
        // only then.
        if (ui.getActiveDiagramConfiguration() == null)
        {
            final String active = session.getStore().getActiveConfiguration();

            assertNotNull(ui.getAutonomyViewerPanel(), "there is no autonomy panel to load a configuration through");

            SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(active, false));
        }

        // The refresh a load posts, the window's own at its start too, before the first claim
        Components.drain(8);

        assertNotNull(ui.getActiveDiagramConfiguration(),
            "precondition: no configuration is loaded, so the per-gesture rebuild never runs and this class"
            + " would test an editor Adam does not use");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Teardown.close(sandbox, model, ui);
    }

    /** An arrow changed in the autonomy editor is put back by Cancel, in the session and in the file. */
    @Test
    public void testCancelPutsTheArrowsBack() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        Answerer answerer = null;

        try
        {
            TileKey square = aSquareWithOneRoute();

            Map<String, String> before = directions(session);

            click(editor, square);

            Map<String, String> edited = directions(session);

            assertNotEquals(edited, before, "precondition: clicking " + square + " changed no arrow, so there is"
                + " nothing for Cancel to undo");

            assertNotEquals(directions(fromDisk()), before, "precondition: the arrow did not reach the file, so the"
                + " per-gesture save that hid it from Cancel did not run and this is not Adam's editor");

            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));

            cancel(editor);

            answerer.stop();

            assertEquals(directions(session).toString(), before.toString(),
                "Cancel did not put the arrow back in the setup.  Adam, MT-406: 'a one-way run (or any other"
                + " edits to arrows) persist after I press cancel.  They are not undone by cancelling.'"
                + "  Asked before closing: " + answerer.answered());

            assertEquals(directions(fromDisk()).toString(), before.toString(),
                "Cancel put the arrow back in memory but the file still has the edit, so the next start brings"
                + " it back");
        }
        finally
        {
            if (answerer != null) answerer.stop();

            dispose(editor);

            putBack(asFound);
        }
    }

    /**
     * And Cancel asks first, because there is something to throw away: `mayLeave` asks whenever the setup has unsaved
     * edits.
     */
    @Test
    public void testCancelAsksBeforeThrowingTheEditAway() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        Answerer answerer = null;

        try
        {
            click(editor, aSquareWithOneRoute());

            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));

            cancel(editor);

            answerer.stop();

            assertTrue(answerer.answered(),
                "Cancel closed the autonomy editor without asking, with an arrow changed in it - the"
                + " unsaved-work question is never put, because the setup has already been saved by the"
                + " time Cancel looks");
        }
        finally
        {
            if (answerer != null) answerer.stop();

            dispose(editor);

            putBack(asFound);
        }
    }

    /**
     * Cancel puts back the track lengths a bulk clear took, which is what its confirmation says (OB-223): `tileLengths`
     * is in the setup snapshot the editor takes when it opens.  A sentence nobody has run can be wrong, so this runs
     * it.
     */
    @Test
    public void testCancelPutsTheLengthsBack() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        TileKey square = aSquareWithOneRoute();

        // MEASURED BEFORE THE EDITOR OPENS, because what Cancel puts back is the setup as the window found
        // it: a length typed after it opened is an edit, and discarding it is the same mechanism working.
        SwingUtilities.invokeAndWait(() -> session.lengths().setTileLength(square, 4));

        final LayoutEditor editor = opened();

        Answerer answerer = null;

        try
        {
            assertEquals(session.getStore().getTileLength(square), 4, "precondition: the length was not written");

            int cleared = Components.onTheEventThread(() -> session.lengths().clearEveryTileLength());

            assertTrue(cleared > 0, "precondition: the clear took nothing, so Cancel has nothing to put back");
            assertEquals(session.getStore().getTileLength(square), 0, "precondition: the clear left the length");

            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));

            cancel(editor);

            answerer.stop();

            Components.drain(8);

            assertEquals(session.getStore().getTileLength(square), 4,
                "Cancel did not put back the length a bulk clear took, although the confirmation says it does"
                + " - the sentence and the behaviour have to agree (AUS-C2)");
        }
        finally
        {
            if (answerer != null) answerer.stop();

            dispose(editor);

            putBack(asFound);
        }
    }

    /** Save keeps the arrow - the control for the two above. */
    @Test
    public void testSaveKeepsTheArrows() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        Answerer answerer = null;

        try
        {
            TileKey square = aSquareWithOneRoute();

            Map<String, String> before = directions(session);

            click(editor, square);

            Map<String, String> edited = directions(session);

            assertNotEquals(edited, before, "precondition: clicking " + square + " changed no arrow");

            // Any report the save puts up is dismissed - its first button.
            answerer = Answerer.start(null);

            save(editor);

            answerer.stop();

            assertEquals(directions(session), edited, "Save did not keep the arrow in the setup");
            assertEquals(directions(fromDisk()), edited, "Save did not keep the arrow in the file");
        }
        finally
        {
            if (answerer != null) answerer.stop();

            dispose(editor);

            putBack(asFound);
        }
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
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final List<TileKey> picked = new ArrayList<>();

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (PAGE.equals(tile.getPage()) && session.directions().getRoutes(tile).size() == 1 && session.directions().canCarryDirection(tile)
                && !org.traincontrol.automationui.TilePorts.hasPortal(session.getGraph().getTiles().get(tile).getType()))
            {
                picked.add(tile);
            }

            if (picked.size() == 2) break;
        }

        assertEquals(picked.size(), 2, "precondition: no two plain track squares on " + PAGE);

        final Map<TileKey, Integer> before = new LinkedHashMap<>();

        for (TileKey square : picked) before.put(square, session.getStore().getTileLength(square));

        final LayoutEditor editor = opened();

        Answerer answerer = null;

        try
        {
            final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

            // Picked out with a shift-click, and the length typed
            SwingUtilities.invokeAndWait(() ->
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

            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));

            cancel(editor);

            answerer.stop();

            Components.drain(8);

            for (TileKey square : picked)
            {
                assertEquals(session.getStore().getTileLength(square), (int) before.get(square), "Cancel did not put"
                    + " back " + square + "'s length after a length was typed for a selection holding it");
            }
        }
        finally
        {
            if (answerer != null) answerer.stop();

            dispose(editor);

            putBack(asFound);
        }
    }

    /**
     * And the locomotives a bulk clear took off come back with Cancel (OB-194), so the clear must not say "Cancel will
     * not put them back".  Asked through the real Bulk Tools door and the real Cancel.
     */
    @Test
    public void testCancelPutsBackTheLocomotivesABulkClearTook() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        Answerer answerer = null;

        try
        {
            Map<String, String> before = placements();

            assertFalse(before.isEmpty(), "precondition: no locomotive stands anywhere on the snapshot, so a bulk"
                + " clear takes nothing and Cancel has nothing to put back");

            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));

            clearAllPlacements(editor);

            Components.drain(8);

            answerer.stop();

            assertTrue(placements().isEmpty(), "precondition: the bulk clear left " + placements() + " on the setup,"
                + " so there is nothing for Cancel to put back");

            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));

            cancel(editor);

            answerer.stop();

            Components.drain(8);

            assertEquals(placements(), before,
                "Cancel did not put back the locomotives the bulk clear took off the setup");

            java.util.Set<String> running = new java.util.TreeSet<>();

            for (org.traincontrol.automation.Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() != null) running.add(point.getCurrentLocomotive().getName());
            }

            assertTrue(running.containsAll(before.values()),
                "Cancel put the locomotives back in the setup but not on the running railway: standing now "
                + running + ", before the clear " + before.values());
        }
        finally
        {
            if (answerer != null) answerer.stop();

            dispose(editor);

            putBack(asFound);
        }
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
        org.json.JSONObject asFound = session.edits().snapshotSetup();
        final LayoutEditor editor = opened();
        Answerer answerer = null;
        try
        {
            Map<String, String> before = placements();
            assertFalse(before.isEmpty(), "precondition: no locomotive stands anywhere on the snapshot");
            answerer = Answerer.start(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));
            clearAllPlacements(editor);
            Components.drain(8);
            answerer.stop();
            assertTrue(placements().isEmpty(), "precondition: the bulk clear left " + placements() + " on the setup");
            answerer = Answerer.start(org.traincontrol.util.I18n.t("layout.ui.switchDiscard"));
            final boolean[] mayExit = new boolean[1];
            SwingUtilities.invokeAndWait(() -> mayExit[0] = editor.maySettleBeforeExit());
            Components.drain(8);
            answerer.stop();
            assertTrue(answerer.answered(), "precondition: the exit did not ask about the unsaved clear");
            assertTrue(mayExit[0], "precondition: Discard did not let the exit go ahead");
            foldTheRunningLayout();
            Components.drain(8);
            assertEquals(placements(), before,
                "Discard on the way out restored the setup, and the save on the way out then folded the running"
                + " layout - still without the cleared locomotives - back over it");
            Map<String, String> onDisk = new java.util.TreeMap<>();
            AutonomySession reread = fromDisk();
            for (TileKey tile : reread.getReducer().getPoints().keySet())
            {
                String name = reread.trains().getLocomotiveNameAt(tile);
                if (name != null) onDisk.put(tile.toString(), name);
            }
            assertEquals(onDisk, before, "the file does not hold the locomotives Discard put back, so the next start"
                + " opens without them");
        }
        finally
        {
            if (answerer != null) answerer.stop();
            dispose(editor);
            putBack(asFound);
        }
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
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");

        Object was = open.get(ui);

        Answerer answerer = null;

        try
        {
            open.set(ui, editor);

            java.util.Map<String, String> before = directions(session);

            click(editor, aSquareWithOneRoute());

            // THE PRECONDITION IS THE EDIT, not `canUndo()`, which is the TRACK-mode undo: in autonomy mode
            // the editor is asked on the strength of the autonomy snapshot it took when it opened.
            assertNotEquals(directions(session), before,
                "precondition: the click changed no arrow, so the exit has nothing to ask about");

            answerer = Answerer.start(org.traincontrol.util.I18n.t("layout.ui.switchDiscard"));

            final boolean[] mayExit = new boolean[1];

            SwingUtilities.invokeAndWait(() -> mayExit[0] = ui.editorWindows().everyOpenWindowMaySettle());

            Components.drain(8);

            int asked = answerer.answered(true);

            answerer.stop();

            assertTrue(mayExit[0], "precondition: Discard did not let the exit go ahead");

            assertEquals(asked, 1,
                "the exit asked " + asked + " questions about one page of unsaved work.  None means it stopped"
                + " asking at all (OB-070); two means the editor is asked twice, and a Discard followed by a"
                + " Save then writes the discarded work to disk on the way out (VB2-B1)");
        }
        finally
        {
            open.set(ui, was);

            if (answerer != null) answerer.stop();

            putBack(asFound);
        }
    }

    /**
     * And an arrow changed in the editor is put back by Discard on the way out - the control for the claim above.  The
     * exit's fold does not carry arrows; kept so the rebuild cannot bring one back without this saying so.
     */
    @Test
    public void testDiscardOnTheWayOutPutsTheArrowsBack() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();
        final LayoutEditor editor = opened();
        Answerer answerer = null;
        try
        {
            TileKey square = aSquareWithOneRoute();
            Map<String, String> before = directions(session);
            click(editor, square);
            assertNotEquals(directions(session), before, "precondition: clicking " + square + " changed no arrow");
            answerer = Answerer.start(org.traincontrol.util.I18n.t("layout.ui.switchDiscard"));
            final boolean[] mayExit = new boolean[1];
            SwingUtilities.invokeAndWait(() -> mayExit[0] = editor.maySettleBeforeExit());
            Components.drain(8);
            answerer.stop();
            assertTrue(mayExit[0], "precondition: Discard did not let the exit go ahead");
            foldTheRunningLayout();
            Components.drain(8);
            assertEquals(directions(session).toString(), before.toString(),
                "Discard on the way out did not keep the arrow put back in the setup");
            assertEquals(directions(fromDisk()).toString(), before.toString(),
                "Discard on the way out did not keep the arrow put back in the file");
        }
        finally
        {
            if (answerer != null) answerer.stop();
            dispose(editor);
            putBack(asFound);
        }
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
        org.json.JSONObject asFound = session.edits().snapshotSetup();
        final LayoutEditor editor = opened();
        Answerer answerer = null;
        try
        {
            final Map.Entry<TileKey, String> standing = aLocomotiveWithNoHome();
            final TileKey at = standing.getKey();
            final String name = standing.getValue();
            Map<String, String> before = homes(session);
            giveAHomeAndRebuild(at, name, before);
            assertTrue(theRunningLayoutCarriesTheHomeOf(name),
                "precondition: the running layout does not carry the home given to " + name
                + ", so the exit's fold has nothing to write back and this claim cannot fail");
            answerer = Answerer.start(org.traincontrol.util.I18n.t("layout.ui.switchDiscard"));
            final boolean[] mayExit = new boolean[1];
            SwingUtilities.invokeAndWait(() -> mayExit[0] = editor.maySettleBeforeExit());
            Components.drain(8);
            answerer.stop();
            assertTrue(mayExit[0], "precondition: Discard did not let the exit go ahead");
            foldTheRunningLayout();
            Components.drain(8);
            assertEquals(homes(session), before,
                "Discard on the way out restored the setup, and the save on the way out then folded the running"
                + " layout - still carrying the home given to " + name + " - back over it");
            assertEquals(homes(fromDisk()), before, "the file keeps the home Discard threw away");
        }
        finally
        {
            if (answerer != null) answerer.stop();
            dispose(editor);
            putBack(asFound);
        }
    }

    /**
     * A setup edit declined during a run is not removed by the next door that folds the running layout back: the exit
     * save skips its fold while the flag is set, and `captureRunningLayout` must too.  The state is set up as the race
     * leaves it and the fold called directly, not through `openLayoutEditor`.
     */
    @Test
    public void testADeclinedEditSurvivesTheNextCapture() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();
        final Reflect.RunField declined = Reflect.runField("setupEditDeclinedDuringRun");
        try
        {
            final Map.Entry<TileKey, String> standing = aLocomotiveWithNoHome();
            final TileKey at = standing.getKey();
            final String name = standing.getValue();
            SwingUtilities.invokeAndWait(() ->
            {
                session.trains().setHome(at, name);
                try
                {
                    session.saveWithoutReconciling();
                }
                catch (java.io.IOException failed)
                {
                    throw new RuntimeException(failed);
                }
            });
            Components.drain(8);
            Map<String, String> edited = homes(session);
            assertEquals(edited.get(at.toString()), name, "precondition: the home did not reach the setup");
            assertEquals(homes(fromDisk()).get(at.toString()), name, "precondition: the home did not reach the file");
            // The running layout was not rebuilt after the write, so it does not carry the home: the fold removed it.
            declined.setBoolean(ui, true);
            foldTheRunningLayout();
            Components.drain(8);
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
            SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup());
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
        final org.json.JSONObject asFound = session.edits().snapshotSetup();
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
            final org.json.JSONObject standing = new org.json.JSONObject().put("name", twice);
            SwingUtilities.invokeAndWait(() ->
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
        java.io.File note = new java.io.File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");

        assertFalse(note.exists(), "precondition: a pre-edit note is in the sandbox already");

        org.json.JSONObject written = session.edits().snapshotSetup();

        org.json.JSONObject shared = written.getJSONObject("shared");

        org.json.JSONObject pages = shared.optJSONObject("pages");

        if (pages == null)
        {
            pages = new org.json.JSONObject();

            shared.put("pages", pages);
        }

        pages.put("GSP-C4", new org.json.JSONArray());

        try
        {
            java.nio.file.Files.write(note.toPath(), written.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));

            AutonomySession restarted = fromDisk();

            assertNotNull(restarted.getStore().editNote().unfinishedEdit(), "precondition: the note failed the shape check, so it is"
                + " refused before anything reads it and this is not the case GSP-C4 is about");

            org.json.JSONObject before = restarted.edits().snapshotSetup();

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
            java.nio.file.Files.deleteIfExists(note.toPath());
        }
    }
    /** How the note stands when a Save from the leave or exit question renews it. */
    private enum Held { OPEN, LOCKED }

    /** Makes one edit, then Saves with the note held as asked; returns what the Save logged. */
    private List<String> logOfASaveWithTheNote(Held held) throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        final LayoutEditor editor = opened();

        java.io.File note = new java.io.File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");

        List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();

        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        java.util.logging.Handler tap = support.LogTap.messagesInto(logged);

        try
        {
            Map<String, String> before = directions(session);

            click(editor, aSquareWithOneRoute());

            Map<String, String> edited = directions(session);

            assertNotEquals(edited, before, "precondition: the click changed no arrow");

            assertTrue(note.isFile(), "precondition: the editor wrote no crash note");

            logger.addHandler(tap);

            // Open allows writing but not deleting; a lock on top of it stops the write as well
            try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(note, "rw"))
            {
                java.nio.channels.FileLock lock = held == Held.LOCKED ? holding.getChannel().lock() : null;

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

            return logged;
        }
        finally
        {
            logger.removeHandler(tap);

            dispose(editor);

            putBack(asFound);

            session.edits().endEditSession();

            java.nio.file.Files.deleteIfExists(note.toPath());
        }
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

        assertEquals(said.stream().filter(m -> m.equals(org.traincontrol.util.I18n.f("autosetup.log.noteRenewalFailed"))).count(), 1L,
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
        java.io.File note = new java.io.File(sandbox.getFolder(), "config/autonomy/setup-before-edit.json");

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
        final org.json.JSONObject opened = session.edits().snapshotSetup();
        final org.traincontrol.automationui.TilePorts.Side before = session.trains().getFacing(square);
        final org.traincontrol.automationui.TilePorts.Side turned = session.trains().facingChoices(square).get(0) == before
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

            java.nio.file.Files.deleteIfExists(note.toPath());
        }
    }

    /**
     * Puts the setup back, on the event thread as every write to it here: a refresh the window has posted walks the same
     * maps there.
     */
    private static void putBack(org.json.JSONObject setup) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> session.edits().restoreSetup(setup));
    }

    /** Every home the setup records, square by square, as a session holds it. */
    private static Map<String, String> homes(AutonomySession of)
    {
        Map<String, String> out = new java.util.TreeMap<>();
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
        Map<String, String> out = new java.util.TreeMap<>();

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
                return new java.util.AbstractMap.SimpleEntry<>(tile, name);
            }
        }

        fail("precondition: no square with a locomotive and no home to give it one");

        return null;
    }

    /** Gives the locomotive a home through the session and rebuilds the running layout, as the editor's home door does. */
    private static void giveAHomeAndRebuild(final TileKey at, final String name, Map<String, String> before) throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            session.trains().setHome(at, name);
            ui.rebuildRunningLayoutFromSetup();
        });
        Components.drain(8);
        assertNotEquals(homes(session), before, "precondition: making " + at + " home to " + name + " changed nothing");
    }

    /** Whether the running layout has a square whose home is the named locomotive. */
    private static boolean theRunningLayoutCarriesTheHomeOf(String name)
    {
        for (org.traincontrol.automation.Point point : model.getAutoLayout().getPoints())
        {
            if (point.getHomeLoc() != null && name.equals(point.getHomeLoc().getName())) return true;
        }

        return false;
    }

    /** Runs the autonomy panel's bulk clear of every placement on the event thread. */
    private static void clearAllPlacements(final LayoutEditor editor) throws Exception
    {
        final java.lang.reflect.Method clear =
            Reflect.method(Class.forName("org.traincontrol.gui.autonomyeditor.EditorBulkTools"), "clearAllPlacements");

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                clear.invoke(Reflect.get(AutonomyEditorPanel.of(editor).getClass(), AutonomyEditorPanel.of(editor), "bulk"));
            }
            catch (Exception failed)
            {
                throw new RuntimeException(failed);
            }
        });
    }

    /** Calls the exit's fold of the running layout back into the setup (`captureRunningLayout`) on the event thread. */
    private static void foldTheRunningLayout() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ((AutonomyLifecycle.Main) ui).captureRunningLayout());
    }

    /**
     * Cancel in the TRACK editor puts the setup back as it was when the window opened, whatever wrote it since (a
     * delete there, or the main window): no autonomy mode is ever built, so the undo point the window took on opening
     * is all Cancel has.
     *
     * MUTATION: take the undo point where the autonomy mode is built instead of in `LayoutEditor`'s constructor, or
     * skip `restoreSetup` in `EditorUndoPoint.undoAutonomyEdits`, and this fails.
     */
    // Last: the track editor's exit re-reads the pages, and the page and session the other claims hold go stale.
    @Test(priority = 1)
    public void testCancelInTheTrackEditorPutsTheSetupBackAsOpened() throws Exception
    {
        org.json.JSONObject asFound = session.edits().snapshotSetup();
        final TileKey square = aSquareWithOneRoute();
        final int asOpened = session.getStore().getTileLength(square);
        final LayoutEditor[] built = new LayoutEditor[1];
        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                built[0] = new LayoutEditor(page, 30, ui, 0);
                built[0].render();
            });
            Components.drain(8);
            assertFalse(built[0].isAutonomyMode(), "precondition: the editor opened in autonomy mode");

            // The diagram is left alone, so Cancel asks nothing and the page stays as the other claims find it.
            SwingUtilities.invokeAndWait(() -> session.getStore().setTileLength(square, asOpened + 7));
            cancel(built[0]);
            assertEquals(session.getStore().getTileLength(square), asOpened,
                "Cancel in the track editor left the setup as it was changed since the window opened on it");
        }
        finally
        {
            if (built[0] != null) dispose(built[0]);
            putBack(asFound);
        }
    }

    // ---------------------------------------------------------------- the fixture

    /** A fresh autonomy editor on the frozen railway's first page. */
    private static LayoutEditor opened() throws Exception
    {
        final LayoutEditor[] built = new LayoutEditor[1];

        SwingUtilities.invokeAndWait(() ->
        {
            built[0] = new LayoutEditor(page, 30, ui, 0);

            built[0].render();

            built[0].setAutonomyMode(session);
        });

        Components.drain(8);

        assertTrue(built[0].isAutonomyMode(), "the editor did not open in autonomy mode");

        return built[0];
    }

    /** A plain track square on the page: one route, able to carry a direction, not a link. */
    private static TileKey aSquareWithOneRoute()
    {
        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (!PAGE.equals(tile.getPage())) continue;

            if (session.directions().getRoutes(tile).size() != 1 || !session.directions().canCarryDirection(tile)) continue;

            if (org.traincontrol.automationui.TilePorts.hasPortal(session.getGraph().getTiles().get(tile).getType()))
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

        List<LayoutDiagram> pages = new ArrayList<>();

        for (String name : model.getLayoutList()) pages.add(model.getLayout(name));

        reread.open(pages);

        return reread;
    }

    /** A click on a square with no tool armed, through the panel's own door. */
    private static void click(final LayoutEditor editor, final TileKey square) throws Exception
    {
        final java.lang.reflect.Method cycle =
            Reflect.method(Class.forName("org.traincontrol.gui.autonomyeditor.EditorClicks"), "cycle", TileKey.class);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                cycle.invoke(Reflect.get(AutonomyEditorPanel.of(editor).getClass(), AutonomyEditorPanel.of(editor), "clicks"), square);
            }
            catch (Exception failed)
            {
                throw new RuntimeException(failed);
            }
        });

        // The rebuild of the running layout is posted, and so is anything it posts
        Components.drain(8);
    }

    /** The Cancel button's action. */
    private static void cancel(final LayoutEditor editor) throws Exception
    {
        press(editor, "confirmExit");
    }

    /** The Save button's action. */
    private static void save(final LayoutEditor editor) throws Exception
    {
        final java.lang.reflect.Method pressed =
            Reflect.method(LayoutEditor.class, "saveButtonActionPerformed", java.awt.event.ActionEvent.class);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                pressed.invoke(editor, new Object[] { null });
            }
            catch (Exception failed)
            {
                throw new RuntimeException(failed);
            }
        });

        Components.drain(8);
    }

    private static void press(final LayoutEditor editor, String method) throws Exception
    {
        final java.lang.reflect.Method pressed = Reflect.method(LayoutEditor.class, method);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                pressed.invoke(editor);
            }
            catch (Exception failed)
            {
                throw new RuntimeException(failed);
            }
        });

        Components.drain(8);
    }

    /** @param editor a window that may already have closed itself */
    private static void dispose(final LayoutEditor editor) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> editor.dispose());

        Components.drain(8);
    }

    /**
     * Presses a button in whatever modal dialog comes up, from outside the event thread: a dialog put up inside an
     * `invokeAndWait` runs its own event loop, so the button is pressed through `invokeLater`.  Gives up after a few
     * seconds.
     */
    private static final class Answerer implements Runnable
    {
        private final String label;
        private volatile boolean running = true;
        private volatile boolean answered = false;
        private volatile int answers = 0;
        private volatile Window lastAnswered;
        private final Thread thread;

        private Answerer(String label)
        {
            this.label = label;
            this.thread = new Thread(this, "MT-406 dialog answerer");
            this.thread.setDaemon(true);
        }

        /** @param label the button to press, or null for the first one */
        static Answerer start(String label)
        {
            Answerer out = new Answerer(label);

            out.thread.start();

            return out;
        }

        boolean answered()
        {
            return answered;
        }

        /**
         * How many dialogs this answerer has pressed a button on; the argument is unused, there to keep the boolean
         * overload.
         */
        int answered(boolean count)
        {
            return answers;
        }

        void stop() throws InterruptedException
        {
            running = false;

            thread.join(2000);
        }

        @Override
        public void run()
        {
            long until = System.currentTimeMillis() + 15000;

            while (running && System.currentTimeMillis() < until)
            {
                for (Window window : Window.getWindows())
                {
                    if (!(window instanceof JDialog) || !window.isShowing()) continue;

                    final AbstractButton button = find(window);

                    if (button == null) continue;

                    answered = true;

                    // COUNTED ONCE PER DIALOG, not once per scan: the dialog is still showing at the next scan 50 ms
                    // later.
                    if (window != lastAnswered)
                    {
                        lastAnswered = window;
                        answers++;
                    }

                    SwingUtilities.invokeLater(() -> button.doClick());
                }

                try
                {
                    Thread.sleep(50);
                }
                catch (InterruptedException stopped)
                {
                    return;
                }
            }
        }

        private AbstractButton find(java.awt.Container in)
        {
            for (java.awt.Component child : in.getComponents())
            {
                if (child instanceof AbstractButton
                    && (label == null || label.equals(((AbstractButton) child).getText())))
                {
                    return (AbstractButton) child;
                }

                if (child instanceof java.awt.Container)
                {
                    AbstractButton found = find((java.awt.Container) child);

                    if (found != null) return found;
                }
            }

            return null;
        }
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
        org.json.JSONObject asFound = session.edits().snapshotSetup();
        final LayoutEditor editor = opened();
        try
        {
            final Map.Entry<TileKey, String> standing = aLocomotiveWithNoHome();
            final TileKey at = standing.getKey();
            final String name = standing.getValue();
            Map<String, String> before = homes(session);
            giveAHomeAndRebuild(at, name, before);
            assertTrue(theRunningLayoutCarriesTheHomeOf(name),
                "precondition: the running layout does not carry the home given to " + name
                + ", so a fold has nothing to write back and this claim cannot fail");
            final java.lang.reflect.Method discard = LayoutEditor.class.getDeclaredMethod("discardAutonomyWork");
            final java.lang.reflect.Method close = LayoutEditor.class.getDeclaredMethod("closeAutonomyMode");
            discard.setAccessible(true);
            close.setAccessible(true);
            final Object[] said = {"not run", "not run"};
            SwingUtilities.invokeAndWait(() ->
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
                try
                {
                    // CANCEL'S TAIL once "exit without saving" is answered: mayLeave's discard, then the close
                    said[0] = discard.invoke(editor);
                    close.invoke(editor);
                }
                catch (ReflectiveOperationException failed)
                {
                    throw new RuntimeException(failed);
                }
            });
            Components.drain(8);
            assertNull(said[0], "precondition: the discard failed: " + said[0]);
            assertEquals(said[1], "folded", "precondition: the fold did not run between the close and the hand-over");
            assertEquals(homes(session), before, "a fold between Cancel's discard and the hand-over behind it wrote the"
                + " home given to " + name + " back into the setup (RSA26-C1)");
            assertEquals(homes(fromDisk()), before, "the file keeps the home Cancel threw away (RSA26-C1)");
        }
        finally
        {
            dispose(editor);
            putBack(asFound);
        }
    }
}
