package org.traincontrol.gui.route;

import java.awt.Component;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.text.JTextComponent;
import org.traincontrol.base.ConditionOutline;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.route.RouteEditorWindow.History;
import static org.traincontrol.gui.route.RouteEditorWindow.CHANGED_MARK;
import static org.traincontrol.gui.route.RouteEditorWindow.HANDLE_EDGE;
import static org.traincontrol.gui.route.RouteEditorWindow.HANDLE_GROUND;

/**
 * What the command and condition tables share (FR-162): a drag handle down the left, a selection that a press on a
 * handle or a mark keeps, a drag by the handle that moves the selection, marks that act on the selection, and the
 * right-click menu.  Each table says what its rows are and how they move.
 */
abstract class HandledTable extends JTable
{
    static final int HANDLE = 0;

    static final int HANDLE_WIDTH = 36;

    /** A row's own height, which the grip is drawn for. */
    static final int LINE = 24;

    /** The rows a handle drag holds, from its press to its release; null when there is none. */
    Set<Integer> dragging;
    private Point pressedAt;
    private Drop drop;
    final RouteEditorWindow window;

    /** The line of a press that kept a selection of several for a drag; -1 once the pointer moves off. */
    private int held = -1;

    HandledTable(RouteEditorWindow window)
    {
        this.window = window;
    }

    /**
     * An address edit begun by a key replaces the cell's text, as a spreadsheet does, so 7 gives 7 (FR-151), and so
     * does one on the starting 0 (OB-487); a double-click on other text keeps it, to change part of it.
     */
    @Override
    public boolean editCellAt(int line, int column, java.util.EventObject e)
    {
        boolean editing = super.editCellAt(line, column, e);

        if (editing && column == address() && getEditorComponent() instanceof JTextComponent)
        {
            JTextComponent field = (JTextComponent) getEditorComponent();

            if (e instanceof KeyEvent || "0".equals(field.getText())) field.selectAll();
        }

        return editing;
    }

    private int address()
    {
        return this instanceof CommandTable ? CommandTable.TARGET : ConditionTable.TARGET;
    }

    /**
     * Selects a line with the keyboard on its address, as one click there does, scrolled into view, so a digit
     * starts editing it (FR-151): a refresh of the table forgets the column a key edits.
     */
    void pick(int line)
    {
        changeSelection(line, address(), false, false);
        requestFocusInWindow();
    }

    /** @return whether the rows may be changed */
    abstract boolean handlesWork();

    /** @return whether a cell of a row that can be changed has no use for its kind, so it reads as --- in gray */
    boolean notUsed(int line, int column)
    {
        return handlesWork() && rowOf(line) >= 0 && column != HANDLE && !isMark(column)
            && !getModel().isCellEditable(line, column);
    }

    /** @return the row a table line shows, or -1 for a line that shows none */
    abstract int rowOf(int line);

    /** @return the table line showing a row, or -1 */
    abstract int lineOf(int row);

    /** @return whether a column holds a mark that acts on its row */
    abstract boolean isMark(int column);

    /** @return the rows of the selected lines, in order */
    abstract SortedSet<Integer> chosenRows();

    abstract String handleTip();

    /** @return the menu's message keys for Insert Above, Insert Below and Add, in that order */
    abstract String[] menuKeys();

    /** @return where a drag would land at a point, or null where the dragged rows can go nowhere */
    abstract Drop dropAt(Point point);

    /** Moves the dragged rows to where the drag let go, and leaves them selected. */
    abstract void land(Set<Integer> moving, Drop landing);

    abstract int dropLeft(Drop landing);

    abstract int dropRight(Drop landing);

    /** A new row above or below a row; by is -1 or 1. */
    abstract void insertBeside(int row, int by);

    abstract boolean canShiftChosen(int by);

    /** The menu's Move Up and Move Down: the selected rows one place together, and still selected. */
    abstract void shiftChosen(int by);

    /** Copies these rows directly below the last of them, as one run in their order, and selects the copies. */
    abstract void duplicateRows(SortedSet<Integer> chosen);

    /** @return this table's own Undo and Redo, which no other table's edits reach */
    abstract History<?> history();

    /** Puts back the rows Undo (true) or Redo holds next, without recording that as an edit, and selects them. */
    abstract void step(boolean undo);

    boolean canUndo()
    {
        return handlesWork() && history().has(true);
    }

    boolean canRedo()
    {
        return handlesWork() && history().has(false);
    }

    void undo()
    {
        if (canUndo()) step(true);
    }

    void redo()
    {
        if (canRedo()) step(false);
    }

    /** A route loaded starts with nothing to undo. */
    void forget()
    {
        history().forget();
    }

    /** The Delete key (MT-868): every selected row goes, as the menu's Delete takes them. */
    void deleteSelected()
    {
        if (!handlesWork() || chosenRows().isEmpty()) return;

        removeLines(lineOf(chosenRows().first()));
    }

    /** A key the table answers while it or its cell editor has the keyboard; an open edit is committed first. */
    void keys(String stroke, String name, Runnable action)
    {
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(stroke), name);
        getActionMap().put(name, new AbstractAction()
        {
            @Override
            public void actionPerformed(ActionEvent e)
            {
                if (isEditing()) getCellEditor().stopCellEditing();

                action.run();
            }
        });
    }

    abstract void removeAt(int row);

    /** Takes these rows out as one edit, then selects the row nearest a line, unless that is -1. */
    abstract void removeRows(Set<Integer> chosen, int near);

    /** A right-click off every row: what it leaves selected. */
    void chooseOffARow(int line)
    {
        clearSelection();
    }

    /** The table's own items in its menu, after Move Down. */
    void addOwnItems(JPopupMenu menu)
    {
    }

    /** Whether a line's handle carries the mark of the last edit. */
    boolean isMarked(int line)
    {
        return false;
    }

    /** A press the table answers before its handles, as on a caption; true when it did. */
    boolean pressedBeside(MouseEvent e, int line)
    {
        return false;
    }

    /** @return the pointer over a point, or null to leave the one the marks set */
    Cursor cursorAt(Point point)
    {
        return rowOf(rowAtPoint(point)) >= 0 && columnAtPoint(point) == HANDLE
            ? Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR) : null;
    }

    /** Paints over the cells, under where a drag would drop. */
    void paintOver(Graphics2D g2)
    {
    }

    /** Selection paints a row's own cells only (OB-396): never the handle or a mark. */
    @Override
    public boolean isCellSelected(int line, int column)
    {
        return column != HANDLE && !isMark(column) && rowOf(line) >= 0 && super.isCellSelected(line, column);
    }

    /**
     * A press on a handle or a mark inside a selection of several lines keeps it, so the drag, or the mark, takes
     * them all (MT-868); a drag by the handle moves rows rather than selecting them.
     */
    @Override
    public void changeSelection(int line, int column, boolean toggle, boolean extend)
    {
        if (dragging != null && extend) return;

        if ((column == HANDLE || isMark(column)) && !toggle && !extend && getSelectedRowCount() > 1
            && isRowSelected(line)) return;

        super.changeSelection(line, column, toggle, extend);
    }

    @Override
    public void valueChanged(javax.swing.event.ListSelectionEvent e)
    {
        super.valueChanged(e);
        repaint();
    }

    /** The handle column, wide enough to grab (MT-869: 20% wider than its 30 pixels). */
    void handleColumn()
    {
        TableColumn handle = getColumnModel().getColumn(HANDLE);

        handle.setPreferredWidth(HANDLE_WIDTH);
        handle.setMinWidth(HANDLE_WIDTH);
        handle.setMaxWidth(HANDLE_WIDTH);

        handle.setCellRenderer(new DefaultTableCellRenderer()
        {
            @Override
            public Component getTableCellRendererComponent(JTable which, Object value,
                boolean selected, boolean focused, int line, int column)
            {
                JLabel out = (JLabel) super.getTableCellRendererComponent(which, "", false, false, line, column);

                boolean movable = rowOf(line) >= 0 && handlesWork();

                out.setOpaque(true);
                out.setBackground(HANDLE_GROUND);
                out.setHorizontalAlignment(JLabel.CENTER);
                out.setVerticalAlignment(JLabel.TOP);
                out.setIcon(movable ? RowIcons.grip(LINE) : null);
                out.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 0, 1, HANDLE_EDGE),
                    BorderFactory.createMatteBorder(0, isMarked(line) ? 3 : 0, 0, 0, CHANGED_MARK)));
                out.setToolTipText(movable ? handleTip() : null);

                return out;
            }
        });
    }

    /**
     * The right-click menu and the handles' drag, after the table's own listener so a press has selected first; and
     * the keys both tables answer (FR-163).
     */
    void listen()
    {
        keys("alt UP", "moveUp", () -> shiftChosen(-1));
        keys("alt DOWN", "moveDown", () -> shiftChosen(1));
        keys("ctrl Z", "undo", this::undo);
        keys("ctrl Y", "redo", this::redo);

        // On the table itself, not its editor: Delete in a cell being edited is the cell's own.
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DELETE"), "deleteSelected");
        getActionMap().put("deleteSelected", new AbstractAction()
        {
            // Not taken while a cell is edited, so the key goes on to the editor, even one begun by typing
            @Override
            public boolean isEnabled()
            {
                return !isEditing();
            }

            @Override
            public void actionPerformed(ActionEvent e)
            {
                if (!isEditing()) deleteSelected();
            }
        });

        addMouseListener(new PopupMenuTrigger()
        {
            @Override
            protected void showPopup(MouseEvent e)
            {
                window.offerRowMenu(HandledTable.this, e);
            }
        });

        MouseAdapter hands = new MouseAdapter()
        {
            @Override
            public void mousePressed(MouseEvent e)
            {
                pressed(e);
            }

            @Override
            public void mouseDragged(MouseEvent e)
            {
                dragged(e.getPoint());
            }

            @Override
            public void mouseReleased(MouseEvent e)
            {
                released();
            }

            @Override
            public void mouseMoved(MouseEvent e)
            {
                if (!handlesWork()) return;

                Cursor over = cursorAt(e.getPoint());

                if (over != null) setCursor(over);
            }
        };

        addMouseListener(hands);
        addMouseMotionListener(hands);
    }

    private void pressed(MouseEvent e)
    {
        if (!SwingUtilities.isLeftMouseButton(e) || !handlesWork()) return;

        int line = rowAtPoint(e.getPoint());

        if (pressedBeside(e, line)) return;

        if (rowOf(line) < 0 || columnAtPoint(e.getPoint()) != HANDLE) return;

        dragging = chosenRows();
        pressedAt = e.getPoint();
        held = dragging.size() > 1 && !e.isShiftDown() && !e.isControlDown() ? line : -1;
    }

    private void dragged(Point point)
    {
        if (dragging == null) return;

        if (drop == null && pressedAt.distance(point) < 4) return;

        held = -1;
        drop = dropAt(point);
        repaint();
    }

    private void released()
    {
        Drop landing = drop;
        Set<Integer> moving = dragging;
        int clicked = held;

        dragging = null;
        drop = null;
        held = -1;
        repaint();

        // No drag after all: the click selects its line alone, as a click anywhere else on a line does.
        if (clicked >= 0) super.changeSelection(clicked, HANDLE, false, false);

        if (landing != null && moving != null && !moving.isEmpty()) land(moving, landing);
    }

    /** The cells, what the table paints over them, and where a drag would drop. */
    @Override
    protected void paintComponent(Graphics g)
    {
        super.paintComponent(g);

        Graphics2D g2 = (Graphics2D) g.create();

        try
        {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            paintOver(g2);

            if (drop != null)
            {
                int left = dropLeft(drop);

                g2.setColor(getSelectionBackground());
                g2.fillRect(left, drop.y - 1, dropRight(drop) - left, 2);
                g2.fillOval(left - 3, drop.y - 3, 6, 6);
            }
        }
        finally
        {
            g2.dispose();
        }
    }

    int columnX(int column)
    {
        int x = 0;

        for (int at = 0; at < column; at++) x += getColumnModel().getColumn(at).getWidth();

        return x;
    }

    /**
     * The trash, and Delete from the menu (OB-382): inside a selection of several lines, every selected row goes as
     * one edit, and the line now where the first was is selected; elsewhere, `removeAt`.
     */
    void removeLines(int line)
    {
        SortedSet<Integer> chosen = chosenRows();

        if (chosen.size() < 2 || !isRowSelected(line))
        {
            removeAt(rowOf(line));
            return;
        }

        removeRows(chosen, getSelectedRows()[0]);
    }

    /** The copy mark (FR-162): on a line in the selection, every selected row; elsewhere, its own. */
    void duplicateLines(int line)
    {
        int row = rowOf(line);

        if (row < 0) return;

        duplicateRows(isRowSelected(line) ? chosenRows() : new TreeSet<>(Collections.singleton(row)));
    }

    /** Where a drag would put what it holds. */
    static final class Drop
    {
        final ConditionOutline.Group group;
        final int at;
        final int level;
        final int y;

        Drop(ConditionOutline.Group group, int at, int level, int y)
        {
            this.group = group;
            this.at = at;
            this.level = level;
            this.y = y;
        }
    }
}
