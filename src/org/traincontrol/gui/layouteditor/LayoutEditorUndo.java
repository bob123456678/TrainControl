package org.traincontrol.gui.layouteditor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.JOptionPane;
import javax.swing.Timer;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.util.Dialogs;
import org.traincontrol.util.I18n;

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

    /** Puts the setup of a step's pages back; one taken with no setup does nothing. */
    private void restoreSetup(Step history)
    {
        if (history.captions == null) return;

        AutonomySession autonomy = this.editor.parent.getAutonomySession();
        if (autonomy == null) return;

        // Another page's first: the edited page's rebuilds the graph
        history.elsewhere.forEach(autonomy.getStore()::restorePage);
        autonomy.edits().restorePage(this.editor.layout.getName(), history.captions);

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

    /** Whether the page was edited since it was read, kept through an undo and a save. */
    boolean edited = false;

    /** A page before or after an edit, with its size, and the squares that edit moved, old to new. */
    static final class Step
    {
        final List<LayoutDiagramComponent> page = new ArrayList<>();
        /** What the setup held of this page, captions with it: the names on the squares travel with the squares. */
        private Map<String, Object> captions;
        /** The same of each other page a cut held here is from, whose setup its paste moves to this one (FR-352). */
        private final Map<String, Map<String, Object>> elsewhere = new HashMap<>();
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
            if (step.emptied.contains(to)) inSetup.put(to, step.moved.get(to));
        }

        // Nothing is kept of a page deleted but names made from its squares, as in a timetable: they go along
        if (this.editor.groupClipboard != null) for (LayoutEditor.CarriedTile tile : this.editor.groupClipboard.tiles)
            if (tile.gone != null && moves.containsKey(tile.from)) inSetup.put(tile.gone, moves.get(tile.from));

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
        Map<TileGraph.TileKey, String> lost = namesOnEmptySquares(store);
        try
        {
            changed = change.test(autonomy);
            lost.values().removeAll(store.getPointNames().values());
        }
        finally
        {
            if (held != null) held.waiting = store.snapshotPage(AWAY);
            store.deletePage(AWAY);
        }

        if (changed) this.editor.rememberAutonomy(autonomy);
        if (!lost.isEmpty()) new Timer(50, tick ->
        {
            if (this.editor.dragWindow != null) return; // The dialog would take the release
            ((Timer) tick.getSource()).stop();
            Dialogs.option(this.editor, this.editor.parent.frame(),
                I18n.t("autosetup.ui.infoNamesForgotten") + "\n\n    " + String.join("\n    ", lost.values()),
                I18n.t("autosetup.ui.titleSetupTidied"), JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, null);
        }).start();
        return changed;
    }

    /** Takes what is held to its page's new name; with none, the setup forgets the page (how much), not a cut (OB-759). */
    int followPage(String page, String to)
    {
        Map<TileGraph.TileKey, TileGraph.TileKey> moves = new HashMap<>();
        Set<TileGraph.TileKey> cut = this.editor.selectionOps.emptyCutOrigins().keySet();
        if (this.editor.groupClipboard != null) for (LayoutEditor.CarriedTile tile : this.editor.groupClipboard.tiles)
        {
            TileGraph.TileKey at = tile.from;
            if (!at.getPage().equals(page) || to == null && !cut.contains(at)) continue;
            if (to == null) tile.gone = at;
            moves.put(at, to == null ? new TileGraph.TileKey(AWAY, -2, --this.away) : new TileGraph.TileKey(to, at.getX(), at.getY()));
        }
        this.editor.selectionOps.follow(moves);
        if (to != null) return 0;
        // The page's edits go with it: no name of theirs is told
        this.editor.previousLayoutComponents.clear();
        int[] forgotten = new int[1];
        tellTheSetup(autonomy ->
        {
            autonomy.moveTiles(moves);
            forgotten[0] = autonomy.deletePage(page);
            return false;
        });
        if (this.editor.isAutonomyMode()) holdInstead(this.editor.groupClipboard);
        return forgotten[0];
    }

    /** Holds this group, or none, in place of the one held: what waits for that one's paste is lost, and told (OB-736). */
    void holdInstead(LayoutEditor.HeldGroup next)
    {
        if (this.editor.groupClipboard != null)
        {
            tellTheSetup(autonomy -> autonomy.getStore().deletePage(AWAY) < 0);
            this.editor.groupClipboard.tiles.forEach(tile -> tile.gone = null);
        }
        this.editor.groupClipboard = next;
    }

    /** The stations kept for squares empty before this edit, as a cut leaves them, or off the page: told once lost (OB-729). */
    private Map<TileGraph.TileKey, String> namesOnEmptySquares(AutonomyCompanionStore store)
    {
        Map<TileGraph.TileKey, String> names = new HashMap<>();
        Step before = this.editor.previousLayoutComponents.peek();
        for (TileGraph.TileKey at : store.getNamedTiles())
        {
            if (at.getPage().equals(AWAY) || before != null && at.getPage().equals(this.editor.layout.getName()) && before.page
                .stream().noneMatch(was -> was.getX() == at.getX() && was.getY() == at.getY())) names.put(at, store.getPointName(at));
        }
        return names;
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
            held.addAll(step.elsewhere.values());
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
        history.emptied = this.editor.selectionOps.emptyCutOrigins().keySet();
        LayoutEditor.HeldGroup held = this.editor.groupClipboard;
        if (held != null && held.cut)
        {
            history.cut = held;
            history.waiting = held.waiting;
        }

        Set<TileGraph.TileKey> squares = new HashSet<>(moved.keySet());
        squares.addAll(moved.values());
        if (history.cut != null) held.tiles.forEach(tile -> squares.add(tile.from));
        for (TileGraph.TileKey at : squares)
        {
            if (history.captions == null || at.getX() < 0 || at.getPage().equals(this.editor.layout.getName())) continue;

            history.elsewhere.computeIfAbsent(at.getPage(), this.editor.parent.getAutonomySession().getStore()::snapshotPage);
        }

        return history;
    }

    /** Saves the page before an edit; any caller but `LayoutEditor.snapshotLayout` takes the editor's monitor first. */
    void snapshotLayout()
    {
        this.edited = true;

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
            show(history, movesOf(history, back));
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
    }

    /** Takes what is held back with an edit, or along with it again: its squares, and whether it was cut. */
    private void hold(Step history, Map<TileGraph.TileKey, TileGraph.TileKey> moves)
    {
        this.editor.selectionOps.follow(moves);

        LayoutEditor.HeldGroup held = this.editor.groupClipboard;
        if (held == null) return;

        held.cut = held == history.cut;
        held.waiting = held.cut ? history.waiting : null;
    }

    /** Holds what was held before the page's first edit, as they are all thrown away: a cut on another page still is one. */
    void holdAsBeforeTheEdits()
    {
        for (Step step : this.editor.previousLayoutComponents) hold(step, movesOf(step, true));

        // The first of them let go of, where it was cut from is not known: a copy
        if (!this.stepLetGo || this.editor.groupClipboard == null) return;

        this.editor.groupClipboard.cut = false;
        this.editor.groupClipboard.waiting = null;
    }

    /** The squares an edit moved, back or forth. */
    private static Map<TileGraph.TileKey, TileGraph.TileKey> movesOf(Step history, boolean back)
    {
        Map<TileGraph.TileKey, TileGraph.TileKey> moves = new HashMap<>();
        history.moved.forEach((was, is) -> moves.put(back ? is : was, back ? was : is));
        return moves;
    }

    /** Puts a page from history on screen, then its setup, as restoreSetup rebuilds the graph from the pages. */
    private void show(Step history, Map<TileGraph.TileKey, TileGraph.TileKey> moves) throws IOException
    {
        history.putOn(this.editor.layout);

        hold(history, moves);
        restoreSetup(history);

        if (this.editor.autonomyMode() != null) this.editor.autonomyMode().setupPutBack();
        this.editor.refreshGrid();
    }
}
