package org.traincontrol.gui.layouteditor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;

/**
 * The track editor's undo and redo: taking a snapshot of the page and of its station captions before an edit, and
 * stepping back and forward through them (FR-136 Phase 4).
 *
 * The four stacks stay on the editor (`previousLayoutComponents`, `previousLayoutComponentsRedo`, `previousCaptions`,
 * `previousCaptionsRedo`), because a test reflects on them and `autonomyLocomotiveRenamed` repairs the snapshots on
 * them.  `snapshotLayout`, `undo` and `redo` are `synchronized` on the editor and stay so there; their bodies here run
 * under that monitor and take no lock of their own, and nothing else here is `synchronized`.
 */
final class LayoutEditorUndo
{
    private final LayoutEditor editor;

    LayoutEditorUndo(LayoutEditor editor)
    {
        this.editor = editor;
    }

    /**
     * What the setup currently says about this page's captions.
     *
     * @return caption square to station square, or an empty map when there is no setup to ask
     */
    private Map<String, Object> captionSnapshot()
    {
        AutonomySession autonomy = this.editor.parent.getAutonomySession();

        return autonomy == null
            ? new java.util.LinkedHashMap<String, Object>()
            : autonomy.edits().snapshotPage(this.editor.layout.getName());
    }

    /**
     * Puts this page's captions back as a snapshot found them.
     *
     * @param captions a snapshot, or null to do nothing - a null means the stacks disagreed, and
     *        leaving the captions alone is a better answer than clearing them
     */
    private void restoreCaptions(Map<String, Object> captions)
    {
        if (captions == null) return;

        AutonomySession autonomy = this.editor.parent.getAutonomySession();
        if (autonomy == null) return;

        autonomy.edits().restorePage(this.editor.layout.getName(), captions);

        // Straight to disk, as the move itself is (see rememberAutonomy): an undo that only reached memory would be
        // forgotten by the reset after the next edit, and the thing it undid would come back.  The answer is read, as
        // rememberAutonomy reads it: disk is authoritative after the session rebuild, so a failed write would make the
        // undo not stick, silently.
        if (!autonomy.saveQuietly() && this.editor.parent.getModel() != null)
        {
            this.editor.parent.getModel().logf(java.util.logging.Level.SEVERE, "autosetup.log.saveFailedAfterUndo");
        }
    }

    boolean canUndo()
    {
        return !this.editor.previousLayoutComponents.isEmpty();
    }

    boolean canRedo()
    {
        return !this.editor.previousLayoutComponentsRedo.isEmpty();
    }

    /** Whether an unsaved edit is past undoing: with nothing left to undo, the page is not as on disk (OB-664). */
    boolean stepLetGo = false;

    /** A page before or after an edit, with its size, and the squares that edit moved, old to new. */
    static final class Step
    {
        final List<LayoutDiagramComponent> page = new ArrayList<>();
        private int columns, rows;
        private Map<TileGraph.TileKey, TileGraph.TileKey> moved = Collections.emptyMap();
        private Set<TileGraph.TileKey> emptied;
        private Map<String, Object> waiting;
    }

    /** No page's name, for the squares off the page (`LayoutEditorSelection.square`). */
    static final String AWAY = "\n";

    /** Counts down, so each square built over has a place of its own off the page. */
    private int away = 0;

    /** What the setup held of a cut group's squares built over since, as a snapshot of the page `AWAY` (OB-665). */
    Map<String, Object> waiting;

    /** The page that group was cut on; a setup is not carried to another. */
    String waitingFor;

    /**
     * Has the setup and what is held follow the edit just made, and its undo and redo too (OB-642).  What is held of a
     * square built over goes to a place off the page, for an undo to bring back; so does a cut group's setup, for its
     * paste (OB-665).
     */
    void moveTiles(Map<TileGraph.TileKey, TileGraph.TileKey> moves, Collection<TileGraph.TileKey> builtOver)
    {
        Step step = this.editor.previousLayoutComponents.peek();
        Map<TileGraph.TileKey, TileGraph.TileKey> inSetup = new HashMap<>(moves);
        step.moved = new HashMap<>(moves);

        for (TileGraph.TileKey to : moves.values())
        {
            if (moves.containsKey(to)) continue;

            step.moved.put(to, new TileGraph.TileKey(AWAY, -2, --this.away));
            if (!step.emptied.contains(to)) continue;

            inSetup.put(to, step.moved.get(to));
            this.waitingFor = to.getPage();
        }

        this.editor.selectionOps.follow(step.moved);
        tellTheSetup(autonomy -> autonomy.moveTiles(inSetup, builtOver));
    }

    /** Makes an edit's change to the setup, and saves the setup if it says something changed. */
    boolean tellTheSetup(Predicate<AutonomySession> change)
    {
        AutonomySession autonomy = this.editor.parent.getAutonomySession();
        if (autonomy == null) return false;

        AutonomyCompanionStore store = autonomy.getStore();
        boolean changed;
        // What is waiting is in the setup for the change alone, to follow it: nothing off the page is ever written
        store.restorePage(AWAY, this.waiting);
        try
        {
            changed = change.test(autonomy);
        }
        finally
        {
            this.waiting = store.snapshotPage(AWAY);
            store.deletePage(AWAY);
        }

        if (changed) this.editor.rememberAutonomy(autonomy);
        return changed;
    }

    /** Every snapshot of the setup held here, for a repair of what they name. */
    List<Map<String, Object>> snapshots()
    {
        List<Map<String, Object>> held = new ArrayList<>(this.editor.previousCaptions);
        List<Step> steps = new ArrayList<>(this.editor.previousLayoutComponents);

        held.addAll(this.editor.previousCaptionsRedo);
        steps.addAll(this.editor.previousLayoutComponentsRedo);
        for (Step step : steps) held.add(step.waiting);
        held.add(this.waiting);

        return held;
    }

    /** A copy of the current layout, of the edit that moved these squares. */
    private Step deepCopyLayout(Map<TileGraph.TileKey, TileGraph.TileKey> moved)
    {
        Step history = new Step();
        history.moved = moved;
        history.columns = this.editor.layout.getSx();
        history.rows = this.editor.layout.getSy();
        history.emptied = this.editor.selectionOps.emptyCutOrigins();
        history.waiting = this.waiting;
        for (LayoutDiagramComponent lc : this.editor.layout.getAll())
        {
            try
            {
                history.page.add(new LayoutDiagramComponent(lc));
            }
            catch (IOException ex)
            {
                this.editor.parent.getModel().log(ex);
            }
        }
        
        return history;
    }

    /** Saves the page before an edit; any caller but `LayoutEditor.snapshotLayout` takes the editor's monitor first. */
    void snapshotLayout()
    {
        // A pending cut is not stood down here.  clipboardWasCut says the squares the clipboard came from are EMPTY, a
        // claim about EACH square, and cutMoves asks it per origin square at the moment it matters (cut a set-up yard,
        // press "+" to make room, paste: the move must still be a move).
        
        // Enforce size limit
        if (this.editor.previousLayoutComponents.size() >= LayoutEditor.MAX_UNDO_HISTORY)
        {
            this.editor.previousLayoutComponents.removeLast();
            this.stepLetGo = true;
        }
                
        this.editor.previousLayoutComponents.push(deepCopyLayout(Collections.emptyMap()));
        this.editor.previousCaptions.push(captionSnapshot());

        while (this.editor.previousCaptions.size() > this.editor.previousLayoutComponents.size())
        {
            this.editor.previousCaptions.removeLast();
        }

        this.editor.previousLayoutComponentsRedo.clear();
        this.editor.previousCaptionsRedo.clear();
    }

    /** Steps back one entry; a caller other than `LayoutEditor.undo` takes the editor's monitor first. */
    void undo()
    {
        // A cut that has been undone is no longer a move, and cutMoves settles that per square: stepping through history
        // can restore the squares the clipboard came from (cut, Ctrl+Z, paste), and moving the setup off the restored
        // originals would strip squares that still hold track.  Redo empties them again, so there is nothing to undo of
        // an undoing.  The tiles stay on the clipboard either way; pasting them is still a good copy.

        try
        {     
            if (!this.editor.previousLayoutComponents.isEmpty())
            {         
                Step history = this.editor.previousLayoutComponents.pop();
                this.editor.previousLayoutComponentsRedo.push(deepCopyLayout(history.moved));

                Map<TileGraph.TileKey, TileGraph.TileKey> back = new HashMap<>();
                history.moved.forEach((from, to) -> back.put(to, from));

                // The names on the squares travel with the squares.  A caption belongs to the SETUP rather than the tile
                // (so a rename does not rewrite every page) and does not ride the component snapshot, but this editor moves
                // and deletes captions as it moves and deletes tiles, so Ctrl+Z must restore them too.
                show(history, swapCaptions(this.editor.previousCaptions, this.editor.previousCaptionsRedo), back);
            }
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
    }

    /** Steps forward one entry; a caller other than `LayoutEditor.redo` takes the editor's monitor first. */
    void redo()
    {
        // As in undo(): the cut flag is not stood down here, since cutMoves asks each square.

        try
        {     
            if (!this.editor.previousLayoutComponentsRedo.isEmpty())
            {         
                Step history = this.editor.previousLayoutComponentsRedo.pop();
                this.editor.previousLayoutComponents.push(deepCopyLayout(history.moved));

                // The captions go forward with it
                Map<String, Object> captions =
                    swapCaptions(this.editor.previousCaptionsRedo, this.editor.previousCaptions);

                show(history, captions, history.moved);
            }
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
    }

    /** The captions now go onto `to`, and `from`'s last comes off to be restored (null when the stacks disagree). */
    private Map<String, Object> swapCaptions(Deque<Map<String, Object>> from, Deque<Map<String, Object>> to)
    {
        Map<String, Object> captionsBefore = captionSnapshot();

        Map<String, Object> captionsToRestore = from.isEmpty() ? null : from.pop();

        to.push(captionsBefore);

        return captionsToRestore;
    }

    /** Puts a page from history on screen, then its captions, as restoreCaptions rebuilds the graph from the pages. */
    private void show(Step history, Map<String, Object> captions, Map<TileGraph.TileKey, TileGraph.TileKey> moves)
        throws IOException
    {
        for (LayoutDiagramComponent lc : this.editor.layout.getAll())
        {
            this.editor.layout.addComponent(null, lc.getX(), lc.getY());
        }

        this.editor.layout.resize(history.columns, history.rows);

        for (LayoutDiagramComponent lc : history.page) this.editor.layout.addComponent(lc, lc.getX(), lc.getY());

        this.editor.selectionOps.follow(moves);

        this.waiting = history.waiting;
        restoreCaptions(captions);

        if (this.editor.autonomyMode() != null) this.editor.autonomyMode().setupPutBack();
        this.editor.refreshGrid();
    }
}
