package org.traincontrol.gui.route;

import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableColumn;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.util.I18n;
import org.traincontrol.gui.route.RouteEditorWindow.Entry;
import org.traincontrol.gui.route.RouteEditorWindow.History;
import static org.traincontrol.gui.route.RouteEditorWindow.COPY_ROW;
import static org.traincontrol.gui.route.RouteEditorWindow.DELETE;
import static org.traincontrol.gui.route.RouteEditorWindow.DELETE_ROW;
import static org.traincontrol.gui.route.RouteEditorWindow.DUPLICATE;
import static org.traincontrol.gui.route.RouteEditorWindow.POSITION;
import static org.traincontrol.gui.route.RouteEditorWindow.chooseFrom;
import static org.traincontrol.gui.route.RouteEditorWindow.chooseSetting;
import static org.traincontrol.gui.route.RouteEditorWindow.delayOf;
import static org.traincontrol.gui.route.RouteEditorWindow.delayTheRailwayWillUse;
import static org.traincontrol.gui.route.RouteEditorWindow.digitsOnly;
import static org.traincontrol.gui.route.RouteEditorWindow.functionNumberOf;
import static org.traincontrol.gui.route.RouteEditorWindow.functionStateOf;
import static org.traincontrol.gui.route.RouteEditorWindow.kindTip;
import static org.traincontrol.gui.route.RouteEditorWindow.protocolOf;
import static org.traincontrol.gui.route.RouteEditorWindow.narrow;
import static org.traincontrol.gui.route.RouteEditorWindow.withTheCellsOwn;

/**
 * The columns every command shares.  Protocol and delay are columns rather than assumptions: an assumed MM2 is a
 * DIFFERENT address space from DCC.  A cell the kind cannot use is grayed rather than hidden, so the table stays
 * one shape.
 */
final class CommandTable extends HandledTable
{
    static final int KIND = 2;
    static final int TARGET = 3;
    static final int NUMBER = 4;
    static final int SETTING = 5;
    static final int PROTOCOL = 6;
    static final int DELAY = 7;

    final List<Entry> rows = new ArrayList<>();

    /**
     * Why each row cannot be saved, for the mark beside it (OB-246).  Held, not asked per paint: `problemsWith`
     * asks the layout about every name, and a renderer runs once per cell.
     */
    private final Map<Integer, String> wrongRows = new LinkedHashMap<>();

    private final AbstractTableModel model = new AbstractTableModel()
    {
        @Override
        public int getRowCount()
        {
            return rows.size();
        }

        @Override
        public int getColumnCount()
        {
            return 10;
        }

        @Override
        public String getColumnName(int column)
        {
            switch (column)
            {
                // The position: order is the whole meaning of a route.
                case POSITION: return "#";
                case KIND: return I18n.t("route.ui.frameColKind");
                case TARGET: return I18n.t("route.ui.frameColTarget");

                // The function NUMBER, which only one kind has; kept out of the "3:on" cell so on/off can be a
                // dropdown.
                case NUMBER: return I18n.t("route.ui.frameColNumber");

                case SETTING: return I18n.t("route.ui.frameColSetting");
                case PROTOCOL: return I18n.t("route.ui.frameColProtocol");
                case DELAY: return I18n.t("route.ui.frameColDelay");
                default: return "";
            }
        }

        @Override
        public Object getValueAt(int row, int column)
        {
            Entry entry = rows.get(row);

            // No marks on a route that is not ours to change: a mark that declines reads as a fault.
            if (column == HANDLE) return "";
            if (column == DELETE) return window.locked ? "" : DELETE_ROW;
            if (column == DUPLICATE) return window.locked ? "" : COPY_ROW;

            if (column == POSITION) return String.valueOf(row + 1);

            // A kept command has no columns to fill, so it reads as its own stored line in the
            // first one.  Better an unfamiliar line than a blank row doing something unexplained.
            if (!entry.isEditable()) return column == KIND ? entry.describe() : "";

            CommandRow at = entry.getRow();

            switch (column)
            {
                case KIND: return CommandRow.labelFor(at.getKind());

                // Blank where the kind has no such thing: a grayed cell with a stale address reads as a value in
                // use.
                case TARGET: return CommandRow.hasTarget(at.getKind()) ? at.getTarget() : "";

                case NUMBER: return CommandRow.isFunction(at.getKind())
                    ? functionNumberOf(at.getSetting()) : "";

                case SETTING:
                    if (!CommandRow.hasSetting(at.getKind())) return "";

                    return CommandRow.isFunction(at.getKind())
                        ? functionStateOf(at.getSetting()) : at.getSetting();

                case PROTOCOL:
                    if (!CommandRow.hasProtocol(at.getKind())) return "";
                    return (at.getProtocol() == null
                        ? Accessory.DEFAULT_IMPLICIT_PROTOCOL : at.getProtocol()).toString();

                default:
                    if (!CommandRow.hasDelay(at.getKind())) return "";

                    // The number the railway will wait: routes saved before the floor was visible, and imports, can
                    // hold less.
                    int shown = delayTheRailwayWillUse(at.getDelay());

                    return shown == 0 ? "" : String.valueOf(shown);
            }
        }

        @Override
        public boolean isCellEditable(int row, int column)
        {
            if (window.locked) return false;

            // The columns that are pressed or read rather than typed in
            if (row >= rows.size()) return false;

            if (column == HANDLE || column == DELETE || column == DUPLICATE || column == POSITION) return false;

            Entry entry = rows.get(row);

            if (!entry.isEditable()) return false;

            CommandRow at = entry.getRow();

            // A kind the dropdown does not offer (OB-141 excludes FEEDBACK) cannot be edited: a non-editable
            // JComboBox refuses an item not in its model, so one click would write another kind back.  Read-only,
            // so the guard and the affordance ask one question.
            if (column == KIND) return CommandRow.canBeACommand(at.getKind());

            if (column == TARGET) return CommandRow.hasTarget(at.getKind());
            if (column == NUMBER) return CommandRow.isFunction(at.getKind());
            if (column == SETTING) return CommandRow.hasSetting(at.getKind());
            if (column == PROTOCOL) return CommandRow.hasProtocol(at.getKind());

            return column != DELAY || CommandRow.hasDelay(at.getKind());
        }

        @Override
        public void setValueAt(Object value, int row, int column)
        {
            if (row >= rows.size()) return;

            Entry entry = rows.get(row);

            if (!entry.isEditable()) return;

            CommandRow at = entry.getRow();

            String text = value == null ? "" : value.toString().trim();

            CommandRow.Kind kind = column == KIND ? CommandRow.kindFor(text) : at.getKind();

            // A different kind starts empty: carrying it over would turn "Accessory 3" into a command for a
            // locomotive called "3".
            boolean became = column == KIND && kind != at.getKind();

            String target = column == TARGET ? text : at.getTarget();

            // Changing the kind replaces the setting with one the new kind accepts, or Save would refuse a cell the
            // user never touched.
            String setting = at.getSetting();

            if (column == KIND && kind != at.getKind()) setting = CommandRow.defaultSettingFor(kind);
            else if (column == NUMBER) setting = text + ":" + functionStateOf(at.getSetting());
            else if (column == SETTING) setting = CommandRow.isFunction(kind)
                ? functionNumberOf(at.getSetting()) + ":" + text : text;

            // Every rebuild carries protocol and delay forward, or editing a DCC accessory's SETTING would move it
            // to MM2.
            Accessory.accessoryDecoderType protocol = at.getProtocol();
            int delay = at.getDelay();

            if (column == PROTOCOL) protocol = protocolOf(text);
            if (column == DELAY) delay = delayOf(text, at.getDelay());

            if (became)
            {
                target = CommandRow.hasProtocol(kind) ? "0" : "";
                protocol = null;
                delay = CommandRow.defaultDelayFor(kind);
            }

            // The address decides which of the two it is, since only the layout knows which stands there.  Not done
            // when the user has just chosen the kind by hand, nor for an address the layout has never heard of.
            if (column == TARGET && (kind == CommandRow.Kind.ACCESSORY
                || kind == CommandRow.Kind.SIGNAL))
            {
                CommandRow.Kind resolved = window.kindAtAddress(target, protocol, kind);

                if (resolved != kind)
                {
                    kind = resolved;
                    setting = CommandRow.defaultSettingFor(kind);
                }
            }

            // A kind that takes no target or setting does not keep the ones it had, so the blank
            // the table shows and the row underneath it say the same thing
            if (!CommandRow.hasTarget(kind)) target = "";
            if (!CommandRow.hasSetting(kind)) setting = "";

            // A kind that cannot hold one does not keep it, so changing an accessory into a stop
            // and back does not smuggle a stale decoder type through
            if (!CommandRow.hasProtocol(kind)) protocol = null;
            if (!CommandRow.hasDelay(kind)) delay = 0;

            rows.set(row, Entry.of(new CommandRow(kind, target, setting, protocol, delay)));

            // Judged as it is typed (OB-246), and every row: a locomotive command's target can make a later row
            // wrong.
            settle();
            noteEdit();

            fireTableRowsUpdated(row, row);

            // The whole table repaints: settle may have marked another row, and fireTableRowsUpdated repaints one.
            CommandTable.this.repaint();
        }
    };

    CommandTable(RouteEditorWindow window)
    {
        super(window);
        setModel(model);
        setRowHeight(24);
        setBackground(Color.WHITE);

        // Same as the conditions: the marks down either side are controls, not data
        setShowVerticalLines(false);
        setGridColor(new Color(228, 228, 228));

        JComboBox<String> kinds = new JComboBox<>();

        // Only what a route can DO; "train at a sensor" is a fact, so only a condition.
        for (CommandRow.Kind kind : CommandRow.Kind.values())
        {
            if (CommandRow.canBeACommand(kind)) kinds.addItem(CommandRow.labelFor(kind));
        }

        final javax.swing.ListCellRenderer<? super String> plain = kinds.getRenderer();
        kinds.setRenderer((list, value, index, selected, focused) ->
        {
            Component out = plain.getListCellRendererComponent(list, value, index, selected, focused);
            if (out instanceof JComponent) ((JComponent) out).setToolTipText(kindTip(value));
            return out;
        });
        getColumnModel().getColumn(KIND).setCellEditor(new DefaultCellEditor(kinds));

        JComboBox<String> protocols = new JComboBox<>();

        for (Accessory.accessoryDecoderType type : Accessory.accessoryDecoderType.values())
        {
            protocols.addItem(type.toString());
        }

        getColumnModel().getColumn(PROTOCOL).setCellEditor(new DefaultCellEditor(protocols));

        narrow(this, DELETE);
        narrow(this, DUPLICATE);

        handleColumn();

        TableColumn positionColumn = getColumnModel().getColumn(POSITION);
        positionColumn.setPreferredWidth(30);
        positionColumn.setMaxWidth(40);

        // The open drop-down needs room for its widest kind in this language and its arrow (OB-550)
        TableColumn kindColumn = getColumnModel().getColumn(KIND);
        kindColumn.setMinWidth(kinds.getPreferredSize().width + getIntercellSpacing().width);
        kindColumn.setPreferredWidth(kindColumn.getMinWidth());

        getColumnModel().getColumn(NUMBER).setPreferredWidth(60);
        getColumnModel().getColumn(PROTOCOL).setPreferredWidth(70);
        getColumnModel().getColumn(DELAY).setPreferredWidth(70);

        // Both marks in one call: a second would register a second mouse listener, and both would act on every click.
        window.actOnRowMarks(this, DELETE, DUPLICATE);

        // Kept commands are drawn grayed, so "you cannot edit this one" is something the table
        // says rather than something the user discovers by clicking
        setDefaultRenderer(Object.class, new DefaultTableCellRenderer()
        {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                boolean selected, boolean focused, int row, int column)
            {
                Component c = super.getTableCellRendererComponent(table, value, selected, focused, row, column);

                // Both kinds of "you cannot type here": a kept command row, and a cell whose kind has no such thing
                // (a stop has no address).
                boolean editable = row < rows.size() && rows.get(row).isEditable()
                    && model.isCellEditable(row, column);

                c.setEnabled(editable);

                // The refusal mark is not set here (OB-246): greyWhatCannotBeEdited wraps this renderer and would
                // overwrite the ink, so the mark lives there.
                if (!selected)
                {
                    c.setForeground(editable ? table.getForeground() : Color.GRAY);
                }

                return c;
            }
        });

        // Wrapped around the renderer above, after it, because setDefaultRenderer replaces what was set: gray text
        // in an empty cell shows nothing, so it adds a wash.
        window.greyWhatCannotBeEdited(this);

        listen();
    }

    /**
     * The words this row's setting may take (turn or straight, on or off, forward or backward), or null for a
     * number or a name.
     */
    @Override
    public TableCellEditor getCellEditor(int row, int column)
    {
        if (row < 0 || row >= rows.size() || !rows.get(row).isEditable()) return super.getCellEditor(row, column);

        if (column == SETTING)
        {
            String[] words = window.settingWords(rows.get(row).getRow());

            if (words != null) return chooseSetting(words);
        }

        // A number where a number is meant: refused as typed, not at Save.
        if (column == DELAY) return digitsOnly();

        // And the functions that locomotive actually has (MT-464: "there is no validation of the function count on
        // mm2 locomotives in the route view, F32 was accepted").  The control that offers a value asks the guard's
        // question (OB-057, OB-090); a locomotive the database lacks takes a typed number.
        if (column == NUMBER)
        {
            String[] functions = window.functionsOffered(rows.get(row).getRow());

            return functions == null ? digitsOnly() : chooseFrom(functions);
        }

        // And the target, wherever the answer comes from a list this application already has: typing invites a typo
        // found only when the route misbehaves.
        if (column == TARGET)
        {
            CommandRow.Kind kind = rows.get(row).getRow().getKind();

            if (kind == CommandRow.Kind.ACCESSORY || kind == CommandRow.Kind.FEEDBACK) return digitsOnly();

            if (kind == CommandRow.Kind.ROUTE)
            {
                // Not this route: Save refuses a route that calls itself (frameRouteCallsItself).  A cell already
                // holding it keeps it (withTheCellsOwn), so the gate still names it.
                List<String> others = new ArrayList<>(window.parent.getModel().getRouteList());

                others.remove(window.originalName);

                return chooseFrom(withTheCellsOwn(others, rows.get(row).getRow().getTarget()));
            }

            if (kind == CommandRow.Kind.LOCOMOTIVE_SPEED
                || kind == CommandRow.Kind.LOCOMOTIVE_DIRECTION
                || kind == CommandRow.Kind.LOCOMOTIVE_REVERSE
                || kind == CommandRow.Kind.FUNCTION
                || CommandRow.asksWhereATrainIs(kind))
            {
                return chooseFrom(withTheCellsOwn(window.parent.getModel().getLocList(),
                    rows.get(row).getRow().getTarget()));
            }
        }

        return super.getCellEditor(row, column);
    }

    /** A kept command is copied as it stands, not turned into something shown. */
    private Entry copyOf(Entry was)
    {
        return was.isEditable()
            ? Entry.of(new CommandRow(was.getRow().getKind(), was.getRow().getTarget(),
                was.getRow().getSetting(), was.getRow().getProtocol(), was.getRow().getDelay()))
            : Entry.of(was.toCommand());
    }

    @Override
    void duplicateRows(SortedSet<Integer> chosen)
    {
        if (window.locked || chosen.isEmpty() || chosen.last() >= rows.size()) return;

        List<Entry> copies = new ArrayList<>();

        for (int at : chosen) copies.add(copyOf(rows.get(at)));

        int first = chosen.last() + 1;

        rows.addAll(first, copies);
        fireTableDataChanged();

        // Selected and scrolled into view, as an added command is (OB-551)
        setRowSelectionInterval(first, first + copies.size() - 1);
        scrollRectToVisible(getCellRect(first, 0, true).union(getCellRect(first + copies.size() - 1, 0, true)));
    }

    @Override
    boolean handlesWork()
    {
        return !window.locked;
    }

    @Override
    boolean notUsed(int line, int column)
    {
        return super.notUsed(line, column) && rows.get(line).isEditable();
    }

    @Override
    int rowOf(int line)
    {
        return line >= 0 && line < rows.size() ? line : -1;
    }

    @Override
    int lineOf(int row)
    {
        return rowOf(row);
    }

    @Override
    boolean isMark(int column)
    {
        return column == DELETE || column == DUPLICATE;
    }

    @Override
    SortedSet<Integer> chosenRows()
    {
        SortedSet<Integer> out = new TreeSet<>();

        for (int line : getSelectedRows())
        {
            if (rowOf(line) >= 0) out.add(line);
        }

        return out;
    }

    @Override
    String handleTip()
    {
        return I18n.t("route.ui.tooltipCommandHandle");
    }

    @Override
    String[] menuKeys()
    {
        return new String[]{"route.ui.menuInsertCommandAbove", "route.ui.menuInsertCommandBelow",
            "route.ui.menuAddCommand"};
    }

    /** The gap between the rows nearest a point; below the last row, after it. */
    @Override
    Drop dropAt(Point point)
    {
        if (rows.isEmpty()) return null;

        int gap = rows.size();

        for (int at = 0; at < rows.size(); at++)
        {
            Rectangle row = getCellRect(at, POSITION, true);

            if (point.y < row.y + row.height / 2)
            {
                gap = at;
                break;
            }
        }

        Rectangle edge = getCellRect(Math.min(gap, rows.size() - 1), POSITION, true);

        return new Drop(null, gap, 0, Math.max(1, gap < rows.size() ? edge.y : edge.y + edge.height));
    }

    /** The dragged rows go, in their order, into the gap the drop names. */
    @Override
    void land(Set<Integer> moving, Drop landing)
    {
        if (window.locked) return;

        List<Entry> taken = new ArrayList<>();
        List<Entry> after = new ArrayList<>();
        int to = 0;

        for (int at = 0; at < rows.size(); at++)
        {
            if (moving.contains(at)) taken.add(rows.get(at));
            else
            {
                if (at < landing.at) to++;

                after.add(rows.get(at));
            }
        }

        after.addAll(to, taken);

        if (after.equals(rows)) return;

        rows.clear();
        rows.addAll(after);
        fireTableDataChanged();

        setRowSelectionInterval(to, to + taken.size() - 1);
    }

    @Override
    int dropLeft(Drop landing)
    {
        return columnX(POSITION) + 6;
    }

    @Override
    int dropRight(Drop landing)
    {
        return columnX(DELETE) - 6;
    }

    /** A new command above or below a row (FR-162), selected. */
    @Override
    void insertBeside(int row, int by)
    {
        if (window.locked || row < 0 || row >= rows.size()) return;

        place(by < 0 ? row : row + 1, null, true);
    }

    /** Whether the selected rows can move one place that way: none moves where the leading one cannot. */
    @Override
    boolean canShiftChosen(int by)
    {
        SortedSet<Integer> chosen = chosenRows();

        return !window.locked && !chosen.isEmpty() && (by < 0 ? chosen.first() > 0 : chosen.last() < rows.size() - 1);
    }

    @Override
    void shiftChosen(int by)
    {
        if (!canShiftChosen(by)) return;

        List<Integer> order = new ArrayList<>(chosenRows());

        // The one leading the way first, so each passes the row beside the run rather than another chosen one.
        if (by > 0) Collections.reverse(order);

        for (int at : order) rows.add(at + by, rows.remove(at));

        fireTableDataChanged();

        for (int at : order) addRowSelectionInterval(at + by, at + by);
    }

    @Override
    void removeRows(Set<Integer> chosen, int near)
    {
        List<Integer> going = new ArrayList<>(new TreeSet<>(chosen));

        Collections.reverse(going);

        for (int at : going)
        {
            if (at >= 0 && at < rows.size()) rows.remove(at);
        }

        fireTableDataChanged();

        if (near >= 0 && !rows.isEmpty()) setRowSelectionInterval(Math.min(near, rows.size() - 1),
            Math.min(near, rows.size() - 1));
    }

    void addRow()
    {
        place(rows.size(), null, true);
    }

    /** Puts a row in, a fresh one for null, selected as a click on it would; a capture leaves the focus (OB-551). */
    void place(int at, Entry added, boolean focus)
    {
        rows.add(at, added != null ? added : Entry.of(new CommandRow(CommandRow.Kind.ACCESSORY, "0", "straight")));
        fireTableDataChanged();
        if (focus) pick(at);
        else changeSelection(at, TARGET, false, false);
    }

    void removeAt(int at)
    {
        if (at < 0 || at >= rows.size()) return;

        rows.remove(at);
        fireTableDataChanged();
    }

    void move(int by)
    {
        shift(getSelectedRow(), by);
    }

    /** Not "move": Component.move(int, int) exists, and overriding it by accident repositions the window. */
    void shift(int at, int by)
    {
        int to = at + by;

        if (at < 0 || at >= rows.size() || to < 0 || to >= rows.size()) return;

        rows.add(to, rows.remove(at));
        fireTableDataChanged();
        setRowSelectionInterval(to, to);
    }

    /**
     * Works out which rows Save would refuse, and why (OB-246).  A row nobody has filled in yet is not marked: it
     * would be red before a character was typed; Save still refuses it, naming its number.
     */
    private void settle()
    {
        wrongRows.clear();

        for (int at = 0; at < rows.size(); at++)
        {
            Entry entry = rows.get(at);

            if (!entry.isEditable()) continue;

            CommandRow row = entry.getRow();

            // An address of 0 is how a new row starts (OB-487), so it counts as not filled in
            boolean named = !CommandRow.hasTarget(row.getKind())
                || (row.getTarget() != null && !row.getTarget().trim().isEmpty()
                && !(CommandRow.hasProtocol(row.getKind()) && "0".equals(row.getTarget().trim())));

            if (!named) continue;

            List<String> problems = window.problemsWith(row);

            if (!problems.isEmpty()) wrongRows.put(at, problems.get(0));
        }
    }

    /**
     * @param row which row
     * @return why Save would refuse it, or null
     */
    String whyWrong(int row)
    {
        return wrongRows.get(row);
    }

    void fireTableDataChanged()
    {
        settle();
        noteEdit();
        model.fireTableDataChanged();
    }

    /** The rows before each edit, for Undo (FR-163). */
    private final History<Entry> history = new History<>();

    /** The rows as the last edit left them: every edit tells the table, so what it told last is what Undo restores. */
    private List<Entry> shown = new ArrayList<>();

    @Override
    History<?> history()
    {
        return history;
    }

    /** Keeps the rows as they were before an edit that changed them, so Undo can put them back. */
    private void noteEdit()
    {
        boolean same = shown.size() == rows.size();

        for (int at = 0; same && at < rows.size(); at++) same = shown.get(at).sameAs(rows.get(at));

        if (!same) history.remember(shown);

        shown = new ArrayList<>(rows);
        window.refreshCommandActions();
    }

    @Override
    void forget()
    {
        super.forget();

        shown = new ArrayList<>(rows);
        window.refreshCommandActions();
    }

    /** The rows put back that the rows replaced did not hold are selected; where none, those that moved. */
    @Override
    void step(boolean undo)
    {
        history.step(undo, rows, back ->
        {
            Set<Entry> before = Collections.newSetFromMap(new IdentityHashMap<>());
            List<Entry> was = new ArrayList<>(rows);

            before.addAll(rows);
            rows.clear();
            rows.addAll(back);
            fireTableDataChanged();

            for (int pass = 0; pass < 2 && getSelectedRowCount() == 0; pass++)
            {
                for (int at = 0; at < rows.size(); at++)
                {
                    boolean differs = pass == 0 ? !before.contains(rows.get(at))
                        : at >= was.size() || was.get(at) != rows.get(at);

                    if (differs) addRowSelectionInterval(at, at);
                }
            }
        });
    }
}
