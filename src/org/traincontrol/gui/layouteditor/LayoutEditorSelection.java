package org.traincontrol.gui.layouteditor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import javax.swing.JOptionPane;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.TileSelection;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.util.I18n;

/**
 * What the track editor does with the squares it is pointed at or has picked: the single-tile clipboard (copy, move
 * and the tool a palette tile arms), the group clipboard (copy, cut and paste), and moving, filling, deleting and
 * rotating a selection or one square.
 *
 * The state stays on the editor: the selection, the clipboards, `pauseRepaint` and the layout are read and written
 * through `editor`, so a test that reflects on those fields finds them there.  The editor's `synchronized` methods
 * stay on the editor and call in here, so the monitor is the editor's; a call from here to one of them goes back
 * through the editor so that the lock is taken again (it is re-entrant) whatever the caller held.
 */
final class LayoutEditorSelection
{
    private final LayoutEditor editor;

    LayoutEditorSelection(LayoutEditor editor)
    {
        this.editor = editor;
    }

    /**
     * Tells the setup these squares have been built over, once for the whole gesture: per square, each call rebuilt the
     * whole graph twice and wrote every file of the setup to disk, thousands of times on a select-all paste.  Saves
     * only if anything changed.
     */
    private void forgetBuiltOver(Collection<TileGraph.TileKey> builtOver)
    {
        if (!builtOver.isEmpty()) this.editor.undoOps.tellTheSetup(autonomy -> autonomy.forgetTiles(builtOver));
    }

    /**
     * Copies lastComponent on the clipboard to the location designated by destLabel.  Under the editor's monitor:
     * `LayoutEditor.executeTool` is `synchronized`, and any other caller must take it first.
     */
    void execCopy(LayoutLabel destLabel, boolean move)
    {        
        try
        {
            // We need to duplicate the component, otherwise its coordinates won't actually change
            LayoutDiagramComponent newComponent = new LayoutDiagramComponent(this.editor.lastComponent);
            newComponent.setX(this.editor.getX(destLabel));
            newComponent.setY(this.editor.getY(destLabel));

            // A new straight from the palette between two pieces of track lies along them (OB-292: *"when new straight
            // tracks are placed ... and they would connect two other tracks, they are automatically oriented to connect
            // rather than not."*).  A move is the same piece of track and a pasted copy keeps the orientation the user
            // gave it (OB-360).
            if (placingFromPalette())
            {
                newComponent.setOrientation(LayoutEditor.orientationThatJoins(this.editor.layout, newComponent,
                    this.editor.getX(destLabel), this.editor.getY(destLabel)));
            }

            if (newComponent.isText() && this.editor.layout.getEditHideText()) this.editor.toggleText();

            TileGraph.TileKey landing = square(this.editor.getX(destLabel), this.editor.getY(destLabel));
            boolean itsOwn = keepsItsOwn(square(this.editor.lastX, this.editor.lastY), landing, newComponent, false);
   
            if (move) this.editor.layout.addComponent(null, this.editor.lastX, this.editor.lastY);
            
            this.editor.layout.addComponent(newComponent, this.editor.getX(destLabel), this.editor.getY(destLabel));

            // Everything autonomy wrote about a square (station, name, facings, arrival restrictions, length, caption)
            // is keyed by the SQUARE, so a moved tile must carry it (below), or the next reconcile finds a station on a
            // square with no sensor and drops it.  Only on a MOVE: two squares cannot both be one station.  A copy
            // still has to clear the square it lands ON, which a move does through moveTile: reconcile cannot find a
            // stale station there because the square is not empty.
            if (!move && !itsOwn) forgetBuiltOver(Collections.singleton(landing));
            if (itsOwn) this.editor.undoOps.turnTiles();

            if (move && this.editor.lastX >= 0 && this.editor.lastY >= 0)
            {
                TileGraph.TileKey from = square(this.editor.lastX, this.editor.lastY);
                this.editor.undoOps.tellTheSetup(autonomy -> autonomy.moveTile(from, landing));
            }
            
            // Avoid clearing if we are placing new items
            if (this.editor.lastX != -1 || this.editor.lastY != -1)
            {
                this.editor.clearBordersFromChildren(this.editor.newComponents());
                
                if (move)
                {
                    this.editor.resetClipboard();
                    // reset tool now in clipboard
                }
            }
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex.getMessage());
            this.editor.parent.getModel().log(ex);
        }
                        
        // Re-highlight copied tile
        this.editor.clearBordersFromChildren(this.editor.grid.getContainer());
        
        this.editor.refreshGrid();
    }

    /** Moves the piece and group held where an edit took them; lets go of a piece gone and squares changed (OB-642). */
    void follow(Map<TileGraph.TileKey, TileGraph.TileKey> moves)
    {
        UnaryOperator<TileGraph.TileKey> now = at -> moves.getOrDefault(at, at);
        TileGraph.TileKey held = now.apply(square(this.editor.lastX, this.editor.lastY));
        this.editor.lastX = held.getX();
        this.editor.lastY = held.getY();

        // The piece as it is now, as an undo may have turned it
        LayoutDiagramComponent there = this.editor.layout.getComponent(this.editor.lastX, this.editor.lastY);
        if (this.editor.toolFlag == LayoutEditor.tool.MOVE && samePiece(this.editor.lastComponent, there))
            this.editor.lastComponent = there;
        else if (this.editor.toolFlag == LayoutEditor.tool.MOVE) this.editor.toolFlag = null;

        // Also where an undo made the page smaller than what is picked
        if (this.editor.selection.all().stream().map(at -> square(at.getX(), at.getY()))
            .anyMatch(at -> moves.containsKey(at) || moves.containsValue(at)) || !this.editor.selection.fitsAfterMove(0, 0,
                this.editor.layout.getSx(), this.editor.layout.getSy())) this.editor.selection.clear();

        if (this.editor.groupClipboard != null)
            this.editor.groupClipboard.tiles.forEach(tile -> tile.from = now.apply(tile.from));
    }

    /** A square of the page being edited, or a place off it. */
    private TileGraph.TileKey square(int x, int y)
    {
        return new TileGraph.TileKey(x < 0 ? LayoutEditorUndo.AWAY : this.editor.layout.getName(), x, y);
    }

    /** Whether a square gets back the piece it holds, or was cut from it; asked before the piece is placed (OB-643). */
    private boolean keepsItsOwn(TileGraph.TileKey origin, TileGraph.TileKey landing, LayoutDiagramComponent placing,
        boolean wasCut)
    {
        LayoutDiagramComponent there = this.editor.layout.getComponent(landing.getX(), landing.getY());
        return landing.equals(origin) && (there == null && wasCut || samePiece(placing, there));
    }

    /** Whether two squares' contents are the same piece, however it is turned; an empty square is like another. */
    static boolean samePiece(LayoutDiagramComponent a, LayoutDiagramComponent b)
    {
        return a == null || b == null ? a == b : a.getType() == b.getType() && a.getRawAddress() == b.getRawAddress();
    }

    /** Resets the contents of the clipboard. */
    void resetClipboard()
    {
        this.editor.lastX = -1;
        this.editor.lastY = -1;
        this.editor.lastComponent = null;
        this.editor.toolFlag = null;

        // The group goes too: paste prefers it, so a stale group copy would hijack every later paste of a single tile.
        this.editor.undoOps.holdInstead(null);
        this.editor.clearBordersFromChildren(this.editor.newComponents());
    }

    /**
     * Whether a tile picked out of the palette is waiting to be placed (the palette's labels report -1,-1: they are not
     * on the grid).  A COPY armed from a diagram tile is deliberately not this: pressing on track after copying a tile
     * still picks that track up.
     */
    boolean placingFromPalette()
    {
        return this.editor.toolFlag == LayoutEditor.tool.COPY && this.editor.lastX == -1 && this.editor.lastY == -1;
    }

    /**
     * Adds this label's location to the clipboard; `component` is the component at the label location, or one that's
     * specified.  A blank square picks nothing up, and nor does a null label (the pointer off the squares): what is held
     * stays held (OB-667).
     */
    void initCopy(LayoutLabel label, LayoutDiagramComponent component, boolean move)
    {
        // -1 for a palette tile, which placingFromPalette is built on
        int x = this.editor.getX(label);
        int y = this.editor.getY(label);

        if (component == null) component = this.editor.layout.getComponent(x, y);
        if (component == null) return;

        // Picking up a single tile puts the group down: paste prefers the group, and resetClipboard does not run on cut or
        // copy, so a stale group would otherwise be stamped over the layout.
        this.editor.undoOps.holdInstead(null);

        this.editor.lastX = x;
        this.editor.lastY = y;
        this.editor.lastComponent = component;
        this.editor.pauseRepaint = false;
        this.editor.toolFlag = move ? LayoutEditor.tool.MOVE : LayoutEditor.tool.COPY;
        
        // For colored border highlight
        this.editor.clearBordersFromChildren(this.editor.grid.getContainer());
        
        this.editor.clearBordersFromChildren(this.editor.newComponents());
    }

    /** Takes a copy of everything picked, as the rectangle it occupies; true if there was something to copy. */
    boolean copySelection()
    {
        int[] bounds = this.editor.selection.bounds();

        if (bounds == null) return false;

        // A copy until `cutSelection` says otherwise: the original keeps its setup
        LayoutEditor.HeldGroup taken = new LayoutEditor.HeldGroup();

        try
        {
            for (int x = bounds[0]; x <= bounds[2]; x++)
            {
                for (int y = bounds[1]; y <= bounds[3]; y++)
                {
                    LayoutDiagramComponent lc = this.editor.layout.getComponent(x, y);

                    taken.tiles.add(new LayoutEditor.CarriedTile(x - bounds[0], y - bounds[1],
                        lc == null ? null : new LayoutDiagramComponent(lc), square(x, y)));
                }
            }
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
            return false;
        }

        this.editor.undoOps.holdInstead(taken);
        return true;
    }

    /**
     * Which of the squares of the cut held are still empty, on their page, or built over since, each with the piece that
     * stood there; never null.  Asked BEFORE an edit: the paste refills any origin that is also a landing, and one read as "full" after that would be skipped
     * and then forgotten as built over.
     */
    Map<TileGraph.TileKey, LayoutDiagramComponent> emptyCutOrigins()
    {
        Map<TileGraph.TileKey, LayoutDiagramComponent> empty = new LinkedHashMap<>();
        LayoutEditor.HeldGroup held = this.editor.groupClipboard;

        if (held == null || !held.cut) return empty;

        for (LayoutEditor.CarriedTile tile : held.tiles)
        {
            if (!tile.emptied) continue;

            LayoutDiagram page = tile.from.getX() < 0 || tile.from.getPage().equals(this.editor.layout.getName())
                ? this.editor.layout : this.editor.parent.getModel().getLayout(tile.from.getPage());

            if (page != null && page.getComponent(tile.from.getX(), tile.from.getY()) == null) empty.put(tile.from, tile.component);
            // One the cut emptied OF A TILE is full: pasted, or redrawn by hand, and the setup stays where it is; or its
            // page is gone, or has another name
            else if (tile.component != null) return Collections.emptyMap();
        }

        return empty;
    }

    /**
     * Pastes a copied group with its top left corner at (atX, atY), as ONE undoable step; true if anything was pasted.
     * OVERWRITES what is there: merging would mean deciding per square whether the copy or the original wins, and
     * overwriting is the answer the user can predict and undo takes back in one step.
     */
    boolean pasteSelection(int atX, int atY)
    {
        if (!this.editor.hasGroupClipboard() || atX < 0 || atY < 0) return false;

        int width = 0;
        int height = 0;

        LayoutEditor.HeldGroup held = this.editor.groupClipboard;

        for (LayoutEditor.CarriedTile tile : held.tiles)
        {
            width = Math.max(width, tile.dx);
            height = Math.max(height, tile.dy);
        }

        // Squares, not pixels - see moveSelection
        if (atX + width >= this.editor.layout.getSx() || atY + height >= this.editor.layout.getSy())
        {
            JOptionPane.showMessageDialog(this.editor, I18n.t("layout.ui.errorPasteWouldLeaveTheDiagram"));
            return false;
        }

        Set<TileGraph.TileKey> vacated = emptyCutOrigins().keySet();

        this.editor.snapshotLayout();

        // Every square this writes over, told to the setup once when the gesture is done (see forgetBuiltOver).
        Set<TileGraph.TileKey> builtOver = new LinkedHashSet<>();

        // Where each cut square is landing: none for a copy, nor for a square pasted back where it was
        Map<TileGraph.TileKey, TileGraph.TileKey> moves = new LinkedHashMap<>();

        boolean was = this.editor.pauseRepaint;

        this.editor.pauseRepaint = true;

        try
        {
            for (LayoutEditor.CarriedTile tile : held.tiles)
            {
                int x = atX + tile.dx;
                int y = atY + tile.dy;

                LayoutDiagramComponent placing = tile.component == null
                    ? null : new LayoutDiagramComponent(tile.component);

                if (placing != null)
                {
                    placing.setX(x);
                    placing.setY(y);
                }

                // Collected, not announced (see forgetBuiltOver).  Per index: the origins are the bounding BOX, and only
                // the picked squares moved.
                if (!keepsItsOwn(tile.from, square(x, y), placing, held.cut)) builtOver.add(square(x, y));
                if (vacated.contains(tile.from) && !square(x, y).equals(tile.from)) moves.put(tile.from, square(x, y));

                this.editor.layout.addComponent(placing, x, y);
            }

            // When the track was cut rather than copied, the setup follows it.  moveTiles is given what was built over as
            // well and does both jobs in one write, so calling forgetBuiltOver too would clear the setup just delivered.
            this.editor.undoOps.moveTiles(moves, builtOver);
            this.editor.undoOps.turnTiles();

            // Blank squares alone are never full, so their second paste is made a copy here
            if (!moves.isEmpty() && held.tiles.stream().noneMatch(tile -> tile.emptied && tile.component != null))
                held.cut = false;

            // What was just pasted becomes the selection, so it can be nudged into place
            this.editor.selection.clear();

            for (LayoutEditor.CarriedTile tile : held.tiles)
            {
                this.editor.selection.add(atX + tile.dx, atY + tile.dy);
            }
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
        finally
        {
            this.editor.pauseRepaint = was;
        }

        this.editor.refreshGrid();

        this.editor.refreshSelectionBorders();
        return true;
    }

    /**
     * Moves every picked square by a delta, as ONE undoable step; true if the move happened.  Reads everything first,
     * then clears, then writes: a group that overlaps where it is going (every short drag) would otherwise erase tiles
     * it had already placed.  Refused WHOLE if any square would land off the diagram, rather than clipped, which would
     * drop a column of track off the side with nothing on screen saying so.
     */
    boolean moveSelection(int dx, int dy)
    {
        if (this.editor.selection.isEmpty() || (dx == 0 && dy == 0)) return false;

        // The DIAGRAM's size in squares: LayoutGrid.maxWidth and maxHeight are PIXELS.  The move clears every source
        // square before writing, so a refusal that never fired left the group deleted by the first write past the edge.
        if (!this.editor.selection.fitsAfterMove(dx, dy, this.editor.layout.getSx(), this.editor.layout.getSy()))
        {
            JOptionPane.showMessageDialog(this.editor, I18n.t("layout.ui.errorSelectionWouldLeaveTheDiagram"));
            return false;
        }

        this.editor.snapshotLayout();

        boolean was = this.editor.pauseRepaint;

        this.editor.pauseRepaint = true;

        try
        {
            // Read
            List<TileSelection.At> from = this.editor.selection.all();
            List<LayoutDiagramComponent> carried = new ArrayList<>();

            for (TileSelection.At at : from)
            {
                LayoutDiagramComponent lc = this.editor.layout.getComponent(at.getX(), at.getY());

                carried.add(lc == null ? null : new LayoutDiagramComponent(lc));
            }

            // What autonomy holds about these squares moves with them, ALL of it and all at once, not per tile in the
            // loops below: a group dragged one square right has every source square landing on another source square,
            // so a per-tile move reads a store the previous iteration already wrote.  The whole setup, not the caption
            // alone.
            Map<TileGraph.TileKey, TileGraph.TileKey> moving = new LinkedHashMap<>();

            for (TileSelection.At at : from)
            {
                moving.put(
                    new TileGraph.TileKey(
                        this.editor.layout.getName(), at.getX(), at.getY()),
                    new TileGraph.TileKey(
                        this.editor.layout.getName(), at.getX() + dx, at.getY() + dy));
            }

            // Clear
            for (TileSelection.At at : from)
            {
                this.editor.layout.addComponent(null, at.getX(), at.getY());
            }

            // Write
            for (int i = 0; i < from.size(); i++)
            {
                TileSelection.At at = from.get(i);

                int toX = at.getX() + dx;
                int toY = at.getY() + dy;

                LayoutDiagramComponent carrying = carried.get(i);

                if (carrying != null)
                {
                    carrying.setX(toX);
                    carrying.setY(toY);
                }

                this.editor.layout.addComponent(carrying, toX, toY);
            }

            // The setup follows the track, and only once the track has moved: moveTiles rebuilds the graph from the pages,
            // which until then hold every tile at its old square while the store already says the new one.
            this.editor.undoOps.moveTiles(moving, null);

            // The move is finished, so the selection is finished with: one left armed aims the next Delete or Control+X
            // at squares the user has stopped thinking about.
            this.editor.selection.clear();
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
        finally
        {
            this.editor.pauseRepaint = was;
        }

        this.editor.refreshGrid();

        this.editor.refreshSelectionBorders();
        return true;
    }

    /**
     * Picks out a whole row, or adds it to what is already picked: naming it is exact where dragging a box across sixty
     * squares is not.
     */
    void selectRow(int y)
    {
        if (y < 0 || y >= this.editor.layout.getSy()) return;

        this.editor.selection.addRectangle(0, y, this.editor.layout.getSx() - 1, y);

        this.editor.refreshSelectionBorders();
    }

    /** Picks out a whole column. */
    void selectColumn(int x)
    {
        if (x < 0 || x >= this.editor.layout.getSx()) return;

        this.editor.selection.addRectangle(x, 0, x, this.editor.layout.getSy() - 1);

        this.editor.refreshSelectionBorders();
    }

    /** Picks out everything on the page. */
    void selectAll()
    {
        this.editor.selection.addRectangle(0, 0, this.editor.layout.getSx() - 1, this.editor.layout.getSy() - 1);

        this.editor.refreshSelectionBorders();
    }

    /**
     * Copies the picked squares and then clears them, as one step; true if anything was cut.  Copy first and only
     * delete if it took, because a cut that lost the tiles and kept nothing on the clipboard is the one outcome pasting
     * cannot undo.
     */
    boolean cutSelection()
    {
        if (this.editor.selection.isEmpty()) return false;

        if (!this.editor.copySelection()) return false;

        // Held across the delete and put back afterwards: delete() ends by resetting the clipboard, which would wipe the
        // copy taken one line above and leave a cut with nothing to paste.
        LayoutEditor.HeldGroup carried = this.editor.groupClipboard;

        // Taken BEFORE the delete, which clears the selection
        for (LayoutEditor.CarriedTile tile : carried.tiles)
        {
            tile.emptied = this.editor.selection.contains(tile.from.getX(), tile.from.getY());
        }

        // FALSE: the paste carries the setup, captions included, and forgetting them here would
        // delete the one part of it that is drawn on the diagram.
        boolean cut = this.editor.deleteSelection(false);

        this.editor.groupClipboard = carried;
        carried.cut = cut;
        return cut;
    }

    /**
     * Puts the armed tile on every picked square, as ONE undoable step; true if anything was filled.  With nothing
     * armed it says so rather than clearing: "fill with nothing" is Delete, and the two should not be one gesture.
     */
    boolean fillSelection()
    {
        if (this.editor.selection.isEmpty()) return false;

        if (!this.editor.hasToolFlag())
        {
            JOptionPane.showMessageDialog(this.editor, I18n.t("layout.ui.errorNothingToFillWith"));
            return false;
        }

        this.editor.snapshotLayout();

        // Every square this writes over, told to the setup once when the gesture is done (see forgetBuiltOver).
        Set<TileGraph.TileKey> builtOver = new LinkedHashSet<>();

        boolean was = this.editor.pauseRepaint;

        this.editor.pauseRepaint = true;

        try
        {
            for (TileSelection.At at : this.editor.selection.all())
            {
                LayoutDiagramComponent placing = new LayoutDiagramComponent(this.editor.lastComponent);

                placing.setX(at.getX());
                placing.setY(at.getY());

                TileGraph.TileKey landing = square(at.getX(), at.getY());

                // Collected, not announced - see pasteSelection
                if (!keepsItsOwn(square(this.editor.lastX, this.editor.lastY), landing, placing, false))
                {
                    builtOver.add(landing);
                }

                this.editor.layout.addComponent(placing, at.getX(), at.getY());
            }

            forgetBuiltOver(builtOver);
            this.editor.undoOps.turnTiles();
        }
        catch (IOException ex)
        {
            this.editor.parent.getModel().log(ex);
        }
        finally
        {
            this.editor.pauseRepaint = was;
        }

        this.editor.refreshGrid();

        this.editor.refreshSelectionBorders();
        return true;
    }

    /**
     * Deletes every picked square, as ONE undoable step; true if anything was picked to delete.  One snapshot for the
     * group rather than one per square: a user who erases a yard means the yard, not the last tile of it.
     */
    boolean deleteSelection()
    {
        return this.editor.deleteSelection(true);
    }

    /**
     * Empties every picked square; true if anything was picked to delete.
     *
     * @param tellAutonomy whether the setup should forget what was on those squares: TRUE for a plain delete, FALSE for
     *        a CUT, where the paste that follows carries the setup and forgetting the captions here (the caption on
     *        the square AND every caption naming it) would destroy the one part of it drawn on the diagram
     */
    boolean deleteSelection(boolean tellAutonomy)
    {
        if (this.editor.selection.isEmpty()) return false;

        this.editor.snapshotLayout();

        // Suppressed so the per-tile delete does not take a snapshot of its own inside the group one
        boolean was = this.editor.pauseRepaint;

        this.editor.pauseRepaint = true;

        // Autonomy is told once, about the whole selection: every per-square delete rebuilds the tile graph over every
        // page.  The keys come from the SELECTION, not the labels: the grid is rebuilt on every repaint, so a label
        // held across the loop reports -1,-1 and the edit lands on the wrong square or none.
        List<TileGraph.TileKey> emptied = new ArrayList<>();

        // What the setup says of a cut's empty squares is its paste's; asked first, as the delete empties others (OB-829)
        Set<TileGraph.TileKey> cut = emptyCutOrigins().keySet();

        try
        {
            for (TileSelection.At at : this.editor.selection.all())
            {
                LayoutLabel label = this.editor.grid.getValueAt(at.getX(), at.getY());

                if (label == null) continue;

                TileGraph.TileKey square = square(at.getX(), at.getY());
                if (!cut.contains(square)) emptied.add(square);

                this.editor.delete(label, false);
            }
        }
        finally
        {
            this.editor.pauseRepaint = was;
        }

        // ASKED ONLY WHEN IT WILL BE TOLD (OB-236): a cut is not, and asking builds the session where there is none
        if (tellAutonomy && this.editor.parent.getAutonomySession() != null) forgetBuiltOver(emptied);

        this.editor.clearSelection();

        this.editor.refreshGrid();
        return true;
    }

    /**
     * Rotates every picked square where it stands, as one undoable step; true if anything was picked to rotate.  In
     * place, not around the group: turning a yard through ninety degrees would move every tile of it, a different
     * operation.
     */
    boolean rotateSelection()
    {
        if (this.editor.selection.isEmpty()) return false;

        this.editor.snapshotLayout();

        boolean was = this.editor.pauseRepaint;

        this.editor.pauseRepaint = true;

        try
        {
            for (TileSelection.At at : this.editor.selection.all())
            {
                LayoutDiagramComponent lc = this.editor.layout.getComponent(at.getX(), at.getY());

                if (lc == null) continue;

                lc.rotate();

                try
                {
                    this.editor.layout.addComponent(lc, at.getX(), at.getY());
                }
                catch (IOException ex)
                {
                    this.editor.parent.getModel().log(ex);
                }
            }

            this.editor.undoOps.turnTiles();
        }
        finally
        {
            this.editor.pauseRepaint = was;
        }

        this.editor.refreshGrid();

        this.editor.refreshSelectionBorders();
        return true;
    }

    /** Deletes this label from the layout. */
    void delete(LayoutLabel label)
    {
        this.editor.delete(label, true);
    }

    /**
     * Deletes this label from the layout.
     *
     * @param tellAutonomy false when the CALLER tells the setup what happened.  A cut empties its squares one at a time
     *        and the paste that follows tells the setup where the block went (deleteSelection); announcing each delete
     *        would say the track is gone while it is on its way elsewhere.
     */
    void delete(LayoutLabel label, boolean tellAutonomy)
    {
        LayoutDiagramComponent lc = this.editor.layout.getComponent(this.editor.getX(label), this.editor.getY(label));

        if (lc != null)
        {       
            try
            {
                if (!this.editor.pauseRepaint) this.editor.snapshotLayout();

                // Once pasted it is a copy, and let go of as one
                boolean waits = !emptyCutOrigins().isEmpty();
                this.editor.layout.addComponent(null, this.editor.getX(label), this.editor.getY(label));

                // What autonomy had written about the square goes with it, and so does any caption elsewhere naming it:
                // one left behind would name nothing and look like the label of the next tile put there.
                // The whole square, not just its caption (forgetTiles, as execCopy, pasteSelection, fillSelection and
                // clear do): forgetCaptionsAt would leave a deleted platform's station membership, point name, length,
                // facing, signal pairing and the rest keyed to a square that holds nothing.  Only when something was
                // forgotten, so deleting an empty square writes nothing.  This is the single-square door:
                // deleteSelection makes ONE forgetTiles call and passes tellAutonomy=false to each per-square delete.
                if (tellAutonomy)
                {
                    forgetBuiltOver(Collections.singletonList(square(this.editor.getX(label), this.editor.getY(label))));
                }

                letGoUnlessCut(label, waits);
            }
            catch (IOException ex)
            {
                // Logged rather than shown as a dialog: the editor calls this per placement.
                this.editor.parent.getModel().log(ex);
            }

            this.editor.refreshGrid();
        }
    }

    /**
     * After an edit of this square: what is cut stays held for its paste (OB-829), but for a single piece that this was;
     * `waits` says whether the group held is a cut not yet pasted, asked before the edit.
     */
    void letGoUnlessCut(LayoutLabel label, boolean waits)
    {
        if (this.editor.groupClipboard != null ? !waits : this.editor.toolFlag != LayoutEditor.tool.MOVE
            || this.editor.getX(label) == this.editor.lastX && this.editor.getY(label) == this.editor.lastY)
            this.editor.resetClipboard();
    }

    /** Rotates the specified label. */
    void rotate(LayoutLabel label)
    {       
        LayoutDiagramComponent lc = this.editor.layout.getComponent(this.editor.getX(label), this.editor.getY(label));
        
        if (lc != null)
        {    
            this.editor.snapshotLayout();

            lc.rotate();

            try
            {
                this.editor.layout.addComponent(lc, this.editor.grid.getCoordinates(label)[0], this.editor.grid.getCoordinates(label)[1]);
                this.editor.undoOps.turnTiles();
            }
            catch (IOException ex)
            {
                // Logged rather than shown as a dialog: the editor calls this per placement.
                this.editor.parent.getModel().log(ex);
            }

            this.editor.refreshGrid();
        }
    }
}
