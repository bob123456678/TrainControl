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
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;

/**
 * The track editor's undo and redo: taking a snapshot of the page and of its station captions before an edit, and
 * stepping back and forward through them (FR-136 Phase 4).
 *
 * The two stacks stay on the editor (`previousLayoutComponents`, `previousLayoutComponentsRedo`), because a test reflects
 * on them.  `snapshotLayout`, `undo` and `redo` are `synchronized` on the editor and stay so there; their bodies here run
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
     * @return caption square to station square, or null when there is no setup to ask
     */
    private Map<String, Object> captionSnapshot()
    {
        AutonomySession autonomy = this.editor.parent.getAutonomySession();
        return autonomy == null ? null : autonomy.edits().snapshotPage(this.editor.layout.getName());
    }

    /**
     * Puts this page's captions back as a snapshot found them.
     *
     * @param captions a snapshot, or null, taken with no setup, to do nothing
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
        /** What the setup held of this page, captions with it: the names on the squares travel with the squares. */
        private Map<String, Object> captions;
        private int columns, rows;
        private final List<Map<String, String>> unmodelled;
        private Map<TileGraph.TileKey, TileGraph.TileKey> moved = Collections.emptyMap();
        private Set<TileGraph.TileKey> emptied;
        /** The group held then, if it was cut, and what waited with it: undoing the cut makes it a copy. */
        private LayoutEditor.HeldGroup cut;
        private Map<String, Object> waiting;

        /** The page as it is now, on copies of its squares. */
        Step(LayoutDiagram of, Consumer<Exception> log)
        {
            this.columns = of.getSx();
            this.rows = of.getSy();
            this.unmodelled = of.getUnmodelledElements();
            for (LayoutDiagramComponent lc : of.getAll())
            {
                try
                {
                    this.page.add(new LayoutDiagramComponent(lc));
                }
                catch (IOException ex)
                {
                    log.accept(ex);
                }
            }
        }

        /** Puts the page back on `on`, its size too. */
        void putOn(LayoutDiagram on) throws IOException
        {
            for (LayoutDiagramComponent lc : on.getAll()) on.addComponent(null, lc.getX(), lc.getY());

            on.resize(this.columns, this.rows);
            on.setUnmodelledElements(this.unmodelled);

            for (LayoutDiagramComponent lc : this.page) on.addComponent(lc, lc.getX(), lc.getY());
        }
    }

    /** No page's name, for the squares off the page (`LayoutEditorSelection.square`). */
    static final String AWAY = "\n";

    /** Counts down, so each square built over has a place of its own off the page. */
    private int away = 0;

    /** The page the squares built over were on; a setup is not carried to another. */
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

    /** Has the setup follow the pieces the edit just made turned where they stand, and no piece it moved (OB-689). */
    void turnTiles()
    {
        Step step = this.editor.previousLayoutComponents.peek();
        Map<TileGraph.TileKey, Integer> turns = new HashMap<>();

        for (LayoutDiagramComponent was : step.page)
        {
            TileGraph.TileKey at = new TileGraph.TileKey(this.editor.layout.getName(), was.getX(), was.getY());
            LayoutDiagramComponent now = this.editor.layout.getComponent(was.getX(), was.getY());

            if (now == null || !LayoutEditorSelection.samePiece(was, now) || step.moved.containsKey(at)
                || step.moved.containsValue(at) || TilePorts.quarterTurns(was, now) == 0) continue;

            turns.put(at, TilePorts.quarterTurns(was, now));
        }

        if (!turns.isEmpty()) tellTheSetup(autonomy -> autonomy.turnTiles(turns));
    }

    /** Makes an edit's change to the setup, and saves the setup if it says something changed. */
    boolean tellTheSetup(Predicate<AutonomySession> change)
    {
        AutonomySession autonomy = this.editor.parent.getAutonomySession();
        if (autonomy == null) return false;

        AutonomyCompanionStore store = autonomy.getStore();
        LayoutEditor.HeldGroup held = this.editor.groupClipboard;
        boolean changed;
        // What is waiting is in the setup for the change alone, to follow it: nothing off the page is ever written
        if (held != null) store.restorePage(AWAY, held.waiting);
        try
        {
            changed = change.test(autonomy);
        }
        finally
        {
            if (held != null) held.waiting = store.snapshotPage(AWAY);
            store.deletePage(AWAY);
        }

        if (changed) this.editor.rememberAutonomy(autonomy);
        return changed;
    }

    /** Every snapshot of the setup held here, for a repair of what they name. */
    List<Map<String, Object>> snapshots()
    {
        List<Map<String, Object>> held = new ArrayList<>();
        List<Step> steps = new ArrayList<>(this.editor.previousLayoutComponents);

        steps.addAll(this.editor.previousLayoutComponentsRedo);
        for (Step step : steps)
        {
            held.add(step.captions);
            held.add(step.waiting);
        }
        if (this.editor.groupClipboard != null) held.add(this.editor.groupClipboard.waiting);
        return held;
    }

    /** A copy of the current layout, of the edit that moved these squares. */
    private Step deepCopyLayout(Map<TileGraph.TileKey, TileGraph.TileKey> moved)
    {
        Step history = new Step(this.editor.layout, ex -> this.editor.parent.getModel().log(ex));
        history.moved = moved;
        history.captions = captionSnapshot();
        history.emptied = this.editor.selectionOps.emptyCutOrigins();
        LayoutEditor.HeldGroup held = this.editor.groupClipboard;
        if (held != null && held.cut)
        {
            history.cut = held;
            history.waiting = held.waiting;
        }

        return history;
    }

    /** Saves the page before an edit; any caller but `LayoutEditor.snapshotLayout` takes the editor's monitor first. */
    void snapshotLayout()
    {
        // Enforce size limit
        if (this.editor.previousLayoutComponents.size() >= LayoutEditor.MAX_UNDO_HISTORY)
        {
            this.editor.previousLayoutComponents.removeLast();
            this.stepLetGo = true;
        }
                
        this.editor.previousLayoutComponents.push(deepCopyLayout(Collections.emptyMap()));
        this.editor.previousLayoutComponentsRedo.clear();
    }

    /** Steps back one entry; a caller other than `LayoutEditor.undo` takes the editor's monitor first. */
    void undo()
    {
        step(this.editor.previousLayoutComponents, this.editor.previousLayoutComponentsRedo, true);
    }

    /** Steps forward one entry; a caller other than `LayoutEditor.redo` takes the editor's monitor first. */
    void redo()
    {
        step(this.editor.previousLayoutComponentsRedo, this.editor.previousLayoutComponents, false);
    }

    /** Puts `from`'s last page back, and the page as it is now on `to`, of the same edit. */
    private void step(Deque<Step> from, Deque<Step> to, boolean back)
    {
        if (from.isEmpty()) return;

        try
        {
            Step history = from.pop();
            to.push(deepCopyLayout(history.moved));

            Map<TileGraph.TileKey, TileGraph.TileKey> moves = new HashMap<>();
            history.moved.forEach((was, is) -> moves.put(back ? is : was, back ? was : is));
            show(history, moves);
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
    }

    /** Puts a page from history on screen, then its captions, as restoreCaptions rebuilds the graph from the pages. */
    private void show(Step history, Map<TileGraph.TileKey, TileGraph.TileKey> moves) throws IOException
    {
        history.putOn(this.editor.layout);

        this.editor.selectionOps.follow(moves);

        LayoutEditor.HeldGroup held = this.editor.groupClipboard;
        if (held != null)
        {
            held.cut = held == history.cut;
            held.waiting = held.cut ? history.waiting : null;
        }
        restoreCaptions(history.captions);

        if (this.editor.autonomyMode() != null) this.editor.autonomyMode().setupPutBack();
        this.editor.refreshGrid();
    }
}
