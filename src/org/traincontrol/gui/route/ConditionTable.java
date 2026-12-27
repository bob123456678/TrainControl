package org.traincontrol.gui.route;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import javax.swing.BorderFactory;
import javax.swing.CellRendererPane;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.ConditionOutline;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.util.FallbackFonts;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.util.I18n;
import org.traincontrol.gui.route.RouteEditorWindow.History;
import static org.traincontrol.gui.route.RouteEditorWindow.CAPTION_EDGE;
import static org.traincontrol.gui.route.RouteEditorWindow.COPY_ROW;
import static org.traincontrol.gui.route.RouteEditorWindow.DELETE_ROW;
import static org.traincontrol.gui.route.RouteEditorWindow.OUTLINE;
import static org.traincontrol.gui.route.RouteEditorWindow.WRONG;
import static org.traincontrol.gui.route.RouteEditorWindow.chooseSetting;
import static org.traincontrol.gui.route.RouteEditorWindow.copied;
import static org.traincontrol.gui.route.RouteEditorWindow.digitsOnly;
import static org.traincontrol.gui.route.RouteEditorWindow.marked;
import static org.traincontrol.gui.route.RouteEditorWindow.menuItem;
import static org.traincontrol.gui.route.RouteEditorWindow.narrow;
import static org.traincontrol.gui.route.RouteEditorWindow.protocolOf;
import static org.traincontrol.gui.route.RouteEditorWindow.withTheCellsOwn;
import static org.traincontrol.gui.route.RouteEditorWindow.chooseFrom;

/**
 * The conditions as outlined groups (OB-396): each group of `ConditionOutline` inside a rounded outline with its
 * rule on the top edge, a nested group's outline inside its parent's, and no line for a joining word.  The outline
 * rows stay the model; the table's lines are made from them.
 */
final class ConditionTable extends HandledTable
{
    static final int KIND = 1;
    static final int TARGET = 2;
    static final int SETTING = 3;
    static final int PROTOCOL = 4;
    static final int TRASH = 5;
    static final int COPY = 6;

    /** A line where groups end is taller than LINE by GAP for each, for their bottom edges. */
    private static final int GAP = 4;
    private static final int CAPTION_LINE = 22;

    /** How far in a nested outline sits: on the left, and on the right. */
    private static final int INSET_LEFT = 14;
    private static final int INSET_RIGHT = 6;

    final List<ConditionOutline.Row> rows = new ArrayList<>();

    private ConditionOutline.Group top;
    private final List<ConditionLine> lines = new ArrayList<>();
    private final Map<ConditionOutline.Group, Integer> captionAt = new IdentityHashMap<>();
    private final Map<ConditionOutline.Group, Integer> endsAt = new IdentityHashMap<>();

    /** The word chosen for a group with nothing yet to join, by its first condition: it has no row to hold it. */
    private final Map<RouteCommand, ConditionOutline.Joiner> chosenWord = new IdentityHashMap<>();

    /** The lines whose word disagrees with its level, refreshed whenever anything changes. */
    private Set<Integer> flagged = new LinkedHashSet<>();

    /** Why each flagged line is flagged, for the warning on its group's caption. */
    private Map<Integer, ConditionOutline.Problem> why = new LinkedHashMap<>();

    /** The rows the last edit changed, by identity: their handles carry the mark until the next edit (OB-396). */
    private Set<ConditionOutline.Row> changed = Collections.newSetFromMap(
        new IdentityHashMap<ConditionOutline.Row, Boolean>());

    private final Caption caption = new Caption();
    private final CellRendererPane stamp = new CellRendererPane();

    /** Whether a line is a group's caption rather than a condition; asked by the renderers. */
    boolean isCaptionLine(int line)
    {
        return line >= 0 && line < lines.size() && lines.get(line).row < 0;
    }

    /** @return the outline row a table line shows, or -1 for a caption */
    @Override
    int rowOf(int line)
    {
        return line >= 0 && line < lines.size() ? lines.get(line).row : -1;
    }

    /** @return the table line showing an outline row, or -1 for a joining word, which has none */
    @Override
    int lineOf(int row)
    {
        for (int line = 0; line < lines.size(); line++)
        {
            if (lines.get(line).row == row) return line;
        }

        return -1;
    }

    @Override
    boolean handlesWork()
    {
        return !window.locked && window.conditionsEditable;
    }

    @Override
    boolean isMark(int column)
    {
        return column == TRASH || column == COPY;
    }

    @Override
    String handleTip()
    {
        return I18n.t("route.ui.tooltipConditionHandle");
    }

    @Override
    String[] menuKeys()
    {
        return new String[]{"route.ui.menuInsertConditionAbove", "route.ui.menuInsertConditionBelow",
            "route.ui.menuAddCondition"};
    }

    /** On a caption, its group (Add Condition goes into it); below the lines, nothing. */
    @Override
    void chooseOffARow(int line)
    {
        if (isCaptionLine(line)) selectGroup(line);
        else clearSelection();
    }

    @Override
    void addOwnItems(JPopupMenu menu)
    {
        menu.add(menuItem("route.ui.menuGroupSelected", canGroupSelected(), this::groupSelected));
        menu.add(menuItem("route.ui.menuUngroup", canUngroupSelected(), this::ungroupSelected));
        menu.add(menuItem("route.ui.menuSplitHere", canSplitHere(), this::splitHere));
    }

    /** The content of a condition line is its top LINE pixels: a group's bottom edge is drawn in the rest. */
    @Override
    public Rectangle getCellRect(int line, int column, boolean includeSpacing)
    {
        Rectangle out = super.getCellRect(line, column, includeSpacing);

        if (column != HANDLE && line >= 0 && line < lines.size() && lines.get(line).row >= 0)
        {
            out.height = Math.min(out.height, LINE);
        }

        return out;
    }

    /**
     * A condition's cells are filled only inside its group's outline: the gray, or the selection, would otherwise
     * run past the outline's right edge (OB-396), and down through the gap where a group's bottom edge is drawn
     * (MT-868).
     */
    @Override
    public Component prepareRenderer(TableCellRenderer renderer, int line, int column)
    {
        Component out = super.prepareRenderer(renderer, line, column);

        if (column != HANDLE && line >= 0 && line < lines.size() && lines.get(line).row >= 0
            && out instanceof JComponent)
        {
            JComponent cell = (JComponent) out;

            int beyond = column != PROTOCOL ? 0 : columnX(PROTOCOL) + getColumnModel().getColumn(PROTOCOL).getWidth()
                - outlineRight(levelOf(lines.get(line).group)) + 2;
            int below = Math.max(0, getRowHeight(line) - LINE);

            if (beyond > 0 || below > 0)
            {
                cell.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, below, beyond, getBackground()), cell.getBorder()));
            }
        }

        return out;
    }

    /**
     * Every repaint takes whole lines: the table paints a line in the rectangle of its first column painted, and
     * only the handle's is the full line that `prepareRenderer`'s bottom matte is measured for.
     */
    @Override
    public void repaint(long tm, int x, int y, int width, int height)
    {
        super.repaint(tm, 0, y, getWidth(), height);
    }

    /** Every change of the lines resets their heights, so they are set again. */
    @Override
    public void tableChanged(javax.swing.event.TableModelEvent e)
    {
        super.tableChanged(e);

        if (lines == null) return;

        for (int line = 0; line < lines.size() && line < getRowCount(); line++)
        {
            int height = lines.get(line).row < 0 ? CAPTION_LINE : LINE + GAP * endingAt(line);

            if (getRowHeight(line) != height) setRowHeight(line, height);
        }
    }

    /** How many groups end on this line. */
    private int endingAt(int line)
    {
        int out = 0;

        for (Integer end : endsAt.values()) if (end == line) out++;

        return out;
    }

    /**
     * What a cell shows, where that is more than what it holds (FR-141): a train-at-a-sensor line's setting is the
     * sensor's address, which a bare number under "Setting" would not say.  Only the painting changes.
     */
    Object shownAs(int line, int column, Object value)
    {
        return column == SETTING && asksWhereATrainIs(line)
            ? I18n.f("route.ui.frameSensorAddress", String.valueOf(value)) : value;
    }

    /** The tooltip a cell carries to say what it means, or null for none (FR-141). */
    String explains(int line, int column)
    {
        return column == SETTING && asksWhereATrainIs(line) ? I18n.t("route.ui.frameSensorAddressTip") : null;
    }

    private boolean asksWhereATrainIs(int line)
    {
        int row = rowOf(line);

        if (row < 0) return false;

        CommandRow term = CommandRow.of(rows.get(row).getCommand());

        return term != null && CommandRow.asksWhereATrainIs(term.getKind());
    }

    private final AbstractTableModel model = new AbstractTableModel()
    {
        @Override
        public int getRowCount()
        {
            return lines.size();
        }

        @Override
        public int getColumnCount()
        {
            return 7;
        }

        @Override
        public String getColumnName(int column)
        {
            switch (column)
            {
                case KIND: return I18n.t("route.ui.frameColKind");
                case TARGET: return I18n.t("route.ui.frameColTarget");
                case SETTING: return I18n.t("route.ui.frameColSetting");
                case PROTOCOL: return I18n.t("route.ui.frameColProtocol");
                default: return "";
            }
        }

        @Override
        public Object getValueAt(int line, int column)
        {
            int at = rowOf(line);

            if (at < 0 || column == HANDLE) return "";
            if (column == TRASH) return window.conditionsEditable ? DELETE_ROW : "";
            if (column == COPY) return window.conditionsEditable ? COPY_ROW : "";

            ConditionOutline.Row row = rows.get(at);
            CommandRow term = window.asShown(CommandRow.of(row.getCommand()));

            if (term == null) return column == KIND ? String.valueOf(row.getCommand()) : "";
            if (column == KIND) return CommandRow.labelFor(term.getKind());
            if (column == TARGET) return CommandRow.hasTarget(term.getKind()) ? term.getTarget() : "";
            if (column == SETTING) return CommandRow.hasSetting(term.getKind()) ? term.getSetting() : "";

            if (column == PROTOCOL)
            {
                if (!CommandRow.hasProtocol(term.getKind())) return "";

                return (term.getProtocol() == null
                    ? Accessory.DEFAULT_IMPLICIT_PROTOCOL : term.getProtocol()).toString();
            }

            return "";
        }

        @Override
        public boolean isCellEditable(int line, int column)
        {
            int at = rowOf(line);

            if (!window.conditionsEditable || at < 0 || column == HANDLE || isMark(column)) return false;

            // As shown, not stored (asShown): a cell whose editability is decided from another kind than the one on
            // screen argues with itself.
            CommandRow term = window.asShown(CommandRow.of(rows.get(at).getCommand()));

            if (term == null) return false;
            if (column == TARGET) return CommandRow.hasTarget(term.getKind());
            if (column == SETTING) return CommandRow.hasSetting(term.getKind());
            if (column == PROTOCOL) return CommandRow.hasProtocol(term.getKind());

            return true;
        }

        @Override
        public void setValueAt(Object value, int line, int column)
        {
            int at = rowOf(line);

            if (at < 0) return;

            ConditionOutline.Row row = rows.get(at);

            String text = value == null ? "" : value.toString();

            // As shown: picking "red" from a signal row must build a signal row, not an accessory row carrying
            // "red"; what is stored is the same either way.
            CommandRow term = window.asShown(CommandRow.of(row.getCommand()));

            if (term == null) return;

            CommandRow edited;

            if (column == KIND)
            {
                CommandRow.Kind became = CommandRow.kindFor(text);

                if (became == null) return;

                // Choosing the kind a line already is changes nothing: a drop-down commits on close, and the reset
                // below would put the line back to its starting address.
                if (became == term.getKind()) return;

                // A different kind does not keep the old target (a sensor number is a valid address of something
                // else).  Reset to something that builds, not blank: this table stores built commands, so an empty
                // address would throw in the rebuild below.
                String starting = CommandRow.asksWhereATrainIs(became)
                    ? window.firstLocomotive() : (CommandRow.hasTarget(became) ? "1" : "");

                String settingFor = CommandRow.asksWhereATrainIs(became)
                    ? "1" : CommandRow.defaultSettingFor(became);

                edited = new CommandRow(became, starting, settingFor,
                    null, CommandRow.defaultDelayFor(became));

                // Between at and not at (FR-141), one condition asked either way round: only the question turns.
                if (CommandRow.asksWhereATrainIs(became) && CommandRow.asksWhereATrainIs(term.getKind()))
                {
                    edited = new CommandRow(became, term.getTarget(), term.getSetting());
                }

                // Except between switch and signal, one command in two vocabularies: the line keeps its address and
                // says the same setting in the other words (turn is red, straight is green).  What it shows is the
                // layout's to say (asShown).
                boolean switchOrSignal = (became == CommandRow.Kind.ACCESSORY || became == CommandRow.Kind.SIGNAL)
                    && (term.getKind() == CommandRow.Kind.ACCESSORY || term.getKind() == CommandRow.Kind.SIGNAL);

                if (switchOrSignal)
                {
                    String said = term.getSetting() == null
                        ? "" : term.getSetting().trim().toLowerCase(java.util.Locale.ROOT);

                    boolean stop = "turn".equals(said) || "red".equals(said);
                    boolean go = "straight".equals(said) || "green".equals(said);
                    boolean signal = became == CommandRow.Kind.SIGNAL;

                    String inOtherWords = stop ? (signal ? "red" : "turn")
                        : go ? (signal ? "green" : "straight") : CommandRow.defaultSettingFor(became);

                    edited = new CommandRow(became, term.getTarget(), inOtherWords,
                        term.getProtocol(), term.getDelay());
                }
            }
            else
            {
                edited = new CommandRow(term.getKind(),
                    column == TARGET ? text : term.getTarget(),
                    column == SETTING ? text : term.getSetting(),
                    column == PROTOCOL ? protocolOf(text) : term.getProtocol(),
                    term.getDelay());

                // The address decides which of the two it is, as in the commands table.
                if (column == TARGET && (edited.getKind() == CommandRow.Kind.ACCESSORY
                    || edited.getKind() == CommandRow.Kind.SIGNAL))
                {
                    CommandRow.Kind resolved = window.kindAtAddress(edited.getTarget(),
                        edited.getProtocol(), edited.getKind());

                    if (resolved != edited.getKind())
                    {
                        edited = new CommandRow(resolved, edited.getTarget(),
                            CommandRow.defaultSettingFor(resolved),
                            edited.getProtocol(), edited.getDelay());
                    }
                }
            }

            List<ConditionOutline.Row> before = new ArrayList<>(rows);
            RouteCommand built;

            try
            {
                built = edited.toCommand();
            }
            catch (IllegalArgumentException e)
            {
                // A value no condition can be built from is refused: the cell shows the condition as it was,
                // which is what Save saves
                java.awt.Toolkit.getDefaultToolkit().beep();

                return;
            }

            // A cell left as it was is no edit, and Undo would have nothing to undo.
            if (row.getCommand() != null && built.toLine(null).equals(row.getCommand().toLine(null))) return;

            // A one-condition group's rule is kept by its condition, which is now this command; the old one keeps
            // it too, for an Undo.
            ConditionOutline.Joiner word = chosenWord.get(row.getCommand());

            if (word != null) chosenWord.put(built, word);

            rows.set(at, row.about(built));

            settle();
            fireTableRowsUpdated(line, line);
            showChanges(before);
        }
    };

    ConditionTable(RouteEditorWindow window)
    {
        super(window);
        setModel(model);
        setRowHeight(LINE);
        setBackground(Color.WHITE);

        // No rules: the outlines are the structure (OB-396).
        setShowGrid(false);
        setIntercellSpacing(new Dimension(0, 0));

        add(stamp);

        JComboBox<String> kinds = new JComboBox<>();

        for (CommandRow.Kind kind : CommandRow.Kind.values())
        {
            if (CommandRow.canBeACondition(kind)) kinds.addItem(CommandRow.labelFor(kind));
        }

        this.kindEditor = new DefaultCellEditor(kinds);

        JComboBox<String> protocols = new JComboBox<>();

        for (Accessory.accessoryDecoderType type : Accessory.accessoryDecoderType.values())
        {
            protocols.addItem(type.toString());
        }

        getColumnModel().getColumn(PROTOCOL).setCellEditor(new DefaultCellEditor(protocols));

        handleColumn();

        narrow(this, TRASH);
        narrow(this, COPY);

        getColumnModel().getColumn(KIND).setPreferredWidth(220);

        getColumnModel().getColumn(KIND).setCellRenderer(new DefaultTableCellRenderer()
        {
            @Override
            public Component getTableCellRendererComponent(JTable which, Object value,
                boolean selected, boolean focused, int line, int column)
            {
                JLabel out = (JLabel) super.getTableCellRendererComponent(which, value, selected,
                    focused, line, column);

                // Only the kind indents (OB-396): the other columns start at one x at every depth.
                int level = line < lines.size() ? levelOf(lines.get(line).group) : 0;

                out.setBorder(BorderFactory.createEmptyBorder(0, 4 + level * INSET_LEFT + 10, 0, 0));
                out.setFont(FallbackFonts.replacement(new Font("Segoe UI", Font.PLAIN, 14)));
                out.setIcon(null);
                out.setToolTipText(null);

                if (!selected) out.setForeground(which.getForeground());

                return out;
            }
        });

        UiStyle.plain((JComponent) getDefaultRenderer(Object.class));
        window.greyWhatCannotBeEdited(this);

        window.actOnRowMarks(this, TRASH, COPY);

        listen();

        keys("ctrl G", "group", this::groupSelected);
        keys("ctrl shift G", "ungroup", this::ungroupSelected);
        keys("ctrl shift S", "split", this::splitHere);
    }

    private final TableCellEditor kindEditor;

    @Override
    public TableCellEditor getCellEditor(int line, int column)
    {
        int at = rowOf(line);

        if (at < 0) return super.getCellEditor(line, column);
        if (column == KIND) return kindEditor;

        // As shown, not stored: a dropdown built from the stored kind would offer "straight" and "turn" for a cell
        // that displays "red", so a click in and out would commit its first entry.
        CommandRow term = window.asShown(CommandRow.of(rows.get(at).getCommand()));

        if (term == null) return super.getCellEditor(line, column);

        if (column == SETTING)
        {
            String[] words = window.settingWords(term);

            if (words != null) return chooseSetting(words);
            if (CommandRow.asksWhereATrainIs(term.getKind())) return digitsOnly();
        }

        if (column == TARGET)
        {
            if (CommandRow.asksWhereATrainIs(term.getKind()))
            {
                return chooseFrom(withTheCellsOwn(window.parent.getModel().getLocList(), term.getTarget()));
            }

            return digitsOnly();
        }

        return super.getCellEditor(line, column);
    }

    /** How many outlines a group sits inside. */
    private int levelOf(ConditionOutline.Group group)
    {
        int out = 0;

        for (ConditionOutline.Group up = group == null ? null : group.getParent(); up != null; up = up.getParent())
        {
            out++;
        }

        return out;
    }

    /** The word a group joins by: its own, else the one chosen for it, else the other word than its parent's. */
    ConditionOutline.Joiner wordOf(ConditionOutline.Group group)
    {
        if (group == null) return ConditionOutline.Joiner.AND;
        if (group.getWord() != null) return group.getWord();

        List<Integer> inside = group.getConditions();
        ConditionOutline.Joiner chosen = inside.isEmpty() ? null : chosenWord.get(rows.get(inside.get(0)).getCommand());

        if (chosen != null) return chosen;

        return group.getParent() == null ? ConditionOutline.Joiner.AND
            : ConditionOutline.opposite(wordOf(group.getParent()));
    }

    /** The table's lines, from the outline: a caption for each group that holds a condition, then its items. */
    private void layOut()
    {
        lines.clear();
        captionAt.clear();
        endsAt.clear();

        top = ConditionOutline.groupsOf(rows);

        if (top != null && top.holdsACondition()) layOut(top);
    }

    private void layOut(ConditionOutline.Group group)
    {
        captionAt.put(group, lines.size());
        lines.add(new ConditionLine(group, -1));

        for (Object item : group.getItems())
        {
            if (item instanceof Integer) lines.add(new ConditionLine(group, (Integer) item));
            else layOut((ConditionOutline.Group) item);
        }

        endsAt.put(group, lines.size() - 1);
    }

    /** The group drawn with a caption that holds an outline row, which a word nested where it joins nothing lacks. */
    private ConditionOutline.Group shownGroupOf(int row)
    {
        ConditionOutline.Group group = ConditionOutline.holding(top, Collections.singleton(row));

        while (group != null && !captionAt.containsKey(group)) group = group.getParent();

        return group;
    }

    /** What `whatIsWrong` says of a group's words, or null when nothing. */
    private ConditionOutline.Problem problemOf(ConditionOutline.Group group)
    {
        ConditionOutline.Problem out = null;

        for (Map.Entry<Integer, ConditionOutline.Problem> each : why.entrySet())
        {
            if (shownGroupOf(each.getKey()) == group && out != ConditionOutline.Problem.DISAGREES)
            {
                out = each.getValue();
            }
        }

        return out;
    }

    /** The caption of a caption line, as it is painted, tooltip included. */
    JLabel captionFor(int line)
    {
        ConditionOutline.Group group = lines.get(line).group;
        ConditionOutline.Problem problem = problemOf(group);

        caption.setText(captionText(wordOf(group)));
        caption.setEnabled(window.conditionsEditable);
        caption.setForeground(problem != null ? WRONG : window.conditionsEditable ? Color.BLACK : Color.GRAY);
        caption.setIcon(problem == null ? null : RowIcons.warning(14));
        caption.setToolTipText(problem == null ? null : "<html><p style='width:300px'>" + marked(I18n.t(problem == ConditionOutline.Problem.DISAGREES
                ? "route.ui.conditionWordDisagrees" : "route.ui.conditionWordJoinsNothing")) + "</p></html>");

        return caption;
    }

    private String captionText(ConditionOutline.Joiner word)
    {
        return I18n.t(word == ConditionOutline.Joiner.OR ? "route.ui.conditionCaptionAny"
            : "route.ui.conditionCaptionAll");
    }

    private int outlineLeft(int level)
    {
        return columnX(KIND) + 4 + level * INSET_LEFT;
    }

    private int outlineRight(int level)
    {
        return columnX(PROTOCOL) + getColumnModel().getColumn(PROTOCOL).getWidth() - 4 - level * INSET_RIGHT;
    }

    /** Where a caption line's caption is drawn, on its outline's top edge. */
    Rectangle captionBounds(int line)
    {
        Rectangle row = super.getCellRect(line, KIND, true);
        Dimension size = captionFor(line).getPreferredSize();
        int height = 18;

        return new Rectangle(outlineLeft(levelOf(lines.get(line).group)) + 8,
            row.y + (row.height - height) / 2, size.width, height);
    }

    /** A caption line picks its group's lines (OB-396), so Ungroup, Add Condition and a drag reach all of it. */
    void selectGroup(int line)
    {
        if (isCaptionLine(line)) setRowSelectionInterval(line, endsAt.get(lines.get(line).group));
    }

    /** The caption that shows an outline row's word, as painted. */
    JLabel captionOf(int row)
    {
        ConditionOutline.Group group = shownGroupOf(row);
        return group == null ? null : captionFor(captionAt.get(group));
    }

    /** @return the caption line whose caption is under a point, or -1 */
    private int captionUnder(Point point)
    {
        int line = rowAtPoint(point);
        return isCaptionLine(line) && captionBounds(line).contains(point) ? line : -1;
    }

    @Override
    public String getToolTipText(MouseEvent e)
    {
        int line = captionUnder(e.getPoint());
        return line >= 0 ? captionFor(line).getToolTipText() : super.getToolTipText(e);
    }

    /** The outlines and their captions, over the cells. */
    @Override
    void paintOver(Graphics2D g2)
    {
        for (Map.Entry<ConditionOutline.Group, Integer> each : captionAt.entrySet())
        {
            ConditionOutline.Group group = each.getKey();
            int level = levelOf(group);
            int last = endsAt.get(group);
            Rectangle first = super.getCellRect(each.getValue(), KIND, true);
            Rectangle end = super.getCellRect(last, KIND, true);
            int left = outlineLeft(level);
            int topEdge = first.y + first.height / 2;

            // Bottom edges apart where several groups end on one line, the innermost highest.
            int inner = 0;

            for (Map.Entry<ConditionOutline.Group, Integer> other : endsAt.entrySet())
            {
                if (other.getValue() == last && levelOf(other.getKey()) > level) inner++;
            }

            int bottom = end.y + LINE + 1 + GAP * inner;

            g2.setColor(OUTLINE);
            g2.drawRoundRect(left, topEdge, outlineRight(level) - left, bottom - topEdge, 6, 6);

            Rectangle at = captionBounds(each.getValue());

            stamp.paintComponent(g2, captionFor(each.getValue()), this, at.x, at.y, at.width, at.height, true);
        }
    }

    @Override
    int dropLeft(Drop landing)
    {
        return outlineLeft(landing.level) + 6;
    }

    @Override
    int dropRight(Drop landing)
    {
        return outlineRight(landing.level) - 6;
    }

    /** A press on a caption offers its words; on a caption line, it selects the group. */
    @Override
    boolean pressedBeside(MouseEvent e, int line)
    {
        if (captionUnder(e.getPoint()) >= 0)
        {
            offerWords(line);
            return true;
        }

        if (isCaptionLine(line) && !e.isShiftDown() && !e.isControlDown())
        {
            selectGroup(line);
            return true;
        }

        return false;
    }

    @Override
    Cursor cursorAt(Point point)
    {
        return captionUnder(point) >= 0 ? HandPointer.cursor() : super.cursorAt(point);
    }

    @Override
    void land(Set<Integer> moving, Drop landing)
    {
        dropInto(moving, landing.group, landing.at);
    }

    /**
     * Where a drag would land at a point (OB-396): the gap between the lines nearest it, and of the groups that
     * gap is the edge of, the deepest whose outline the pointer is inside, as in an outliner.
     *
     * @return the drop, or null where there is nowhere the dragged rows can go
     */
    @Override
    Drop dropAt(Point point)
    {
        if (top == null || lines.isEmpty()) return null;

        int gap = lines.size();

        for (int line = 0; line < lines.size(); line++)
        {
            Rectangle row = super.getCellRect(line, KIND, true);

            if (point.y < row.y + row.height / 2)
            {
                gap = line;
                break;
            }
        }

        List<Drop> candidates = new ArrayList<>();
        int y = gap < lines.size() ? super.getCellRect(gap, KIND, true).y
            : super.getCellRect(lines.size() - 1, KIND, true).y + LINE + 1;

        if (gap == 0)
        {
            candidates.add(new Drop(top, 0, 0, super.getCellRect(1, KIND, true).y));
        }
        else
        {
            ConditionOutline.Group inner = lines.get(gap - 1).group;

            for (ConditionOutline.Group group = inner; group != null; group = group.getParent())
            {
                if (gap < lines.size() && captionAt.get(group) < gap && endsAt.get(group) >= gap)
                {
                    // The group both sides of the gap are in: before the item that starts after it
                    int at = 0;

                    for (Object item : group.getItems())
                    {
                        int start = item instanceof Integer ? lineOf((Integer) item)
                            : captionAt.get((ConditionOutline.Group) item);

                        if (start < gap) at++;
                    }

                    candidates.add(new Drop(group, at, levelOf(group), y));
                    break;
                }

                candidates.add(new Drop(group, group.getItems().size(), levelOf(group), y));
            }
        }

        candidates.removeIf(candidate -> !canLandIn(candidate.group));

        if (candidates.isEmpty()) return null;

        for (Drop candidate : candidates)
        {
            if (point.x >= outlineLeft(candidate.level) + 6) return candidate;
        }

        return candidates.get(candidates.size() - 1);
    }

    /** A group can take the dragged rows unless it, or a group round it, is among them. */
    private boolean canLandIn(ConditionOutline.Group group)
    {
        for (ConditionOutline.Group at = group; at.getParent() != null; at = at.getParent())
        {
            if (dragging.containsAll(at.getConditions())) return false;
        }

        return true;
    }

    /**
     * Moves these conditions into a group before its item `at`, taking its word (OB-396), and leaves them selected.
     */
    void dropInto(Set<Integer> moving, ConditionOutline.Group group, int at)
    {
        if (window.locked || !window.conditionsEditable) return;

        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        List<RouteCommand> moved = commandsOf(moving);
        List<ConditionOutline.Row> after = ConditionOutline.dropped(rows, moving, group, at, wordOf(group));

        if (after == null || ConditionOutline.changed(before, after).isEmpty()) return;

        replaceWith(after, moved, before);
    }

    /** The rows an edit made become the outline, the given conditions are selected, and the change is marked. */
    private void replaceWith(List<ConditionOutline.Row> after, List<RouteCommand> chosen,
        List<ConditionOutline.Row> before)
    {
        rows.clear();
        rows.addAll(after);

        settle();
        model.fireTableDataChanged();
        select(chosen);
        showChanges(before);
    }

    private List<RouteCommand> commandsOf(java.util.Collection<Integer> outline)
    {
        List<RouteCommand> out = new ArrayList<>();

        for (int row : outline) out.add(rows.get(row).getCommand());

        return out;
    }

    /** The caption's menu: the two rules, the group's checked. */
    private void offerWords(int line)
    {
        if (isEditing()) getCellEditor().stopCellEditing();

        final ConditionOutline.Group group = lines.get(line).group;
        JPopupMenu menu = new JPopupMenu();

        for (final ConditionOutline.Joiner word : ConditionOutline.Joiner.values())
        {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(captionText(word),
                problemOf(group) == null && wordOf(group) == word);

            item.addActionListener(e -> reword(group, word));
            menu.add(item);
        }

        Rectangle at = captionBounds(line);

        menu.show(this, at.x, at.y + at.height);
    }

    /**
     * Every word of a group becomes this one (OB-396), and its conditions are selected.  A group with one item has
     * no word to change, so the choice is kept for the next condition it takes.
     */
    void reword(ConditionOutline.Group group, ConditionOutline.Joiner word)
    {
        if (window.locked || !window.conditionsEditable) return;

        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        List<RouteCommand> inside = commandsOf(group.getConditions());

        List<ConditionOutline.Row> after = ConditionOutline.reworded(rows, group, word);

        if (group.getWord() == null && !inside.isEmpty()) chosenWord.put(inside.get(0), word);
        else if (ConditionOutline.changed(before, after).isEmpty()) return;

        replaceWith(after, inside, before);
    }

    /** @return the outline rows of the selected conditions, in order */
    @Override
    SortedSet<Integer> chosenRows()
    {
        SortedSet<Integer> out = new TreeSet<>();

        for (int line : getSelectedRows())
        {
            if (rowOf(line) >= 0) out.add(rowOf(line));
        }

        return out;
    }

    /** Whether Group Selected applies (OB-396); `ConditionOutline.canGroup` holds the rule. */
    boolean canGroupSelected()
    {
        return !window.locked && window.conditionsEditable && ConditionOutline.canGroup(rows, chosenRows());
    }

    /** Whether Ungroup applies (OB-396): a selected condition is inside a nested group. */
    boolean canUngroupSelected()
    {
        return !window.locked && window.conditionsEditable && !ConditionOutline.ungroupables(rows, chosenRows()).isEmpty();
    }

    void groupSelected()
    {
        if (!canGroupSelected()) return;

        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        SortedSet<Integer> chosen = chosenRows();

        replaceWith(ConditionOutline.grouped(rows, chosen), commandsOf(chosen), before);
    }

    /** Whether Split Here applies (OB-396); `ConditionOutline.canSplit` holds the rule. */
    boolean canSplitHere()
    {
        return !window.locked && window.conditionsEditable && ConditionOutline.canSplit(rows, chosenRows());
    }

    /** Split Here (OB-396): the selected condition's group cut just above it, the condition kept selected. */
    void splitHere()
    {
        if (!canSplitHere()) return;

        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        SortedSet<Integer> chosen = chosenRows();

        replaceWith(ConditionOutline.split(rows, chosen), commandsOf(chosen), before);
    }

    /**
     * Ungroup (MT-868): every group `ConditionOutline.ungroupables` names is lifted into its parent, by the parent's
     * word, as one edit, and their conditions are selected.
     */
    void ungroupSelected()
    {
        if (!canUngroupSelected()) return;

        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        List<List<RouteCommand>> lifting = new ArrayList<>();
        List<ConditionOutline.Joiner> words = new ArrayList<>();
        List<RouteCommand> shown = new ArrayList<>();

        // The words first, from the outline as it stands: a lift moves the lines the next group is found by.
        for (ConditionOutline.Group group : ConditionOutline.ungroupables(rows, chosenRows()))
        {
            lifting.add(commandsOf(group.getConditions()));
            words.add(wordOf(group.getParent()));
            shown.addAll(commandsOf(group.getConditions()));
        }

        List<ConditionOutline.Row> after = new ArrayList<>(rows);

        for (int at = 0; at < lifting.size(); at++)
        {
            Set<Integer> lines = new TreeSet<>();

            for (int line = 0; line < after.size(); line++)
            {
                for (RouteCommand command : lifting.get(at))
                {
                    if (after.get(line).getCommand() == command) lines.add(line);
                }
            }

            after = ConditionOutline.ungrouped(after, lines, words.get(at));
        }

        replaceWith(after, shown, before);
    }

    /**
     * Add Condition (OB-396): a new condition at the end of the innermost group holding the selection, by that
     * group's word; with nothing selected, at the end of the outermost.
     */
    void addRow()
    {
        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        RouteCommand fresh = freshCondition();
        ConditionOutline.Group into = ConditionOutline.holding(top, chosenRows());

        if (into == null) into = top;

        replaceWith(ConditionOutline.appended(rows, into, wordOf(into), fresh),
            Collections.singletonList(fresh), before);
    }

    /**
     * Adds a condition and the word joining it to what is there, at the last condition's level and by that level's
     * word, as Insert Condition Below does: a capture.
     */
    void append(RouteCommand condition)
    {
        remember(new ArrayList<>(rows));

        int last = rows.size() - 1;

        while (last >= 0 && rows.get(last).isJoiner()) last--;

        int depth = last < 0 ? 0 : rows.get(last).getDepth();

        if (!rows.isEmpty()) rows.add(ConditionOutline.Row.joining(depth, last < 0 ? ConditionOutline.Joiner.AND
            : ConditionOutline.wordOfTheLevel(rows, last)));

        rows.add(ConditionOutline.Row.condition(depth, condition));
    }

    private RouteCommand freshCondition()
    {
        return RouteCommand.RouteCommandFeedback(1, true);
    }

    /** A new condition above or below an outline row (FR-147) as `ConditionOutline.inserted` places it; by is -1 or 1. */
    @Override
    void insertBeside(int row, int by)
    {
        if (row < 0 || row >= rows.size()) return;

        RouteCommand fresh = freshCondition();
        List<ConditionOutline.Row> before = new ArrayList<>(rows);

        replaceWith(ConditionOutline.inserted(rows, row, by, fresh), Collections.singletonList(fresh), before);
    }

    /**
     * Duplicate (FR-162): copies directly below the last selected piece, in its group and by that group's word, as
     * `ConditionOutline.duplicated` places them; a whole selected group is copied as a group.  One edit, for Undo.
     */
    @Override
    void duplicateRows(SortedSet<Integer> chosen)
    {
        if (window.locked || !window.conditionsEditable) return;

        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        List<RouteCommand> copies = new ArrayList<>();
        ConditionOutline.Joiner word = wordOf(ConditionOutline.copiedInto(top, chosen));

        List<ConditionOutline.Row> after = ConditionOutline.duplicated(rows, chosen, word, command ->
        {
            RouteCommand copy = copied(command);

            copies.add(copy);

            return copy;
        });

        if (after != null) replaceWith(after, copies, before);
    }

    /**
     * Selects the lines holding these very conditions, the first with the keyboard on its address (FR-151), so an
     * edit leaves what it changed picked.
     */
    private void select(List<RouteCommand> chosen)
    {
        boolean first = true;

        for (int line = 0; line < lines.size(); line++)
        {
            int row = rowOf(line);

            if (row < 0) continue;

            for (RouteCommand command : chosen)
            {
                if (rows.get(row).getCommand() != command) continue;

                if (first) pick(line);
                else addRowSelectionInterval(line, line);

                first = false;
            }
        }
    }

    /**
     * Marks the rows that differ from `before` (OB-396); the marks stay until the next edit.  A changed word marks
     * its group's caption only where no condition changed: beside a moved or made condition it is noise.
     */
    private void showChanges(List<ConditionOutline.Row> before)
    {
        if (before.size() != rows.size() || !ConditionOutline.changed(before, rows).isEmpty()) remember(before);

        changed.clear();

        Set<Integer> differ = ConditionOutline.changed(before, rows);
        boolean conditionsChanged = false;

        for (int at : differ) conditionsChanged |= !rows.get(at).isJoiner();

        for (int at : differ)
        {
            if (!conditionsChanged || !rows.get(at).isJoiner()) changed.add(rows.get(at));
        }

        repaint();
    }

    /** A condition line whose row the last edit changed, or a caption whose group's words it did. */
    @Override
    boolean isMarked(int line)
    {
        int row = rowOf(line);

        if (row >= 0) return changed.contains(rows.get(row));
        if (line < 0 || line >= lines.size()) return false;

        ConditionOutline.Group group = lines.get(line).group;

        for (int at = group.getFirst(); at <= group.getLast(); at++)
        {
            if (rows.get(at).isJoiner() && changed.contains(rows.get(at)) && shownGroupOf(at) == group) return true;
        }

        return false;
    }

    /** The conditions on the selected lines, by identity: two lines can ask the same thing. */
    Set<RouteCommand> chosenConditions()
    {
        Set<RouteCommand> out = Collections.newSetFromMap(new IdentityHashMap<RouteCommand, Boolean>());

        for (int row : chosenRows()) out.add(rows.get(row).getCommand());

        return out;
    }

    /** Removes one condition, by `removeRows`. */
    @Override
    void removeAt(int row)
    {
        if (row < 0 || row >= rows.size() || rows.get(row).isJoiner()) return;

        removeRows(Collections.singleton(row), -1);
    }

    /**
     * Takes conditions out as `ConditionOutline.removed` does, each with a word of its own group, so no other
     * group's word changes; then selects the condition nearest a line, unless that is -1.
     */
    @Override
    void removeRows(Set<Integer> conditions, int near)
    {
        List<ConditionOutline.Row> before = new ArrayList<>(rows);
        List<ConditionOutline.Row> after = ConditionOutline.removed(rows, conditions);

        rows.clear();
        rows.addAll(after);

        settle();
        model.fireTableDataChanged();

        if (near >= 0 && !lines.isEmpty()) pickNear(near);

        showChanges(before);
    }

    /** Picks the condition line at or nearest after a line, or before it at the end. */
    private void pickNear(int line)
    {
        int at = Math.min(Math.max(0, line), lines.size() - 1);

        for (int down = at; down < lines.size(); down++)
        {
            if (rowOf(down) >= 0)
            {
                pick(down);
                return;
            }
        }

        for (int up = at; up >= 0; up--)
        {
            if (rowOf(up) >= 0)
            {
                pick(up);
                return;
            }
        }
    }

    /**
     * Alt+Up and Alt+Down, and the menu's Move Up and Move Down: the selected conditions move together, by the rule
     * `ConditionOutline.movedTogether` holds (MT-868), and stay selected.
     */
    @Override
    void shiftChosen(int by)
    {
        if (!canShiftChosen(by)) return;

        SortedSet<Integer> chosen = chosenRows();
        List<ConditionOutline.Row> before = new ArrayList<>(rows);

        replaceWith(ConditionOutline.movedTogether(rows, chosen, by), commandsOf(chosen), before);
    }

    @Override
    boolean canShiftChosen(int by)
    {
        return !window.locked && window.conditionsEditable && ConditionOutline.movedTogether(rows, chosenRows(), by) != null;
    }

    /** The outline before each edit, for Undo (FR-161). */
    private final History<ConditionOutline.Row> history = new History<>();

    @Override
    History<?> history()
    {
        return history;
    }

    /** Keeps the outline as it was before an edit, so Undo can put it back. */
    private void remember(List<ConditionOutline.Row> before)
    {
        history.remember(before);
        window.refreshConditionActions();
    }

    /** The lines that differ from the outline replaced are marked and their conditions selected, as after any edit. */
    @Override
    void step(boolean undo)
    {
        history.step(undo, rows, back ->
        {
            List<ConditionOutline.Row> before = new ArrayList<>(rows);
            List<RouteCommand> differ = new ArrayList<>();

            for (int at : ConditionOutline.changed(before, back))
            {
                if (!back.get(at).isJoiner()) differ.add(back.get(at).getCommand());
            }

            replaceWith(back, differ, before);
        });
    }

    /** Works out which lines disagree with their level, lays the lines out, and says what the outline means. */
    private void settle()
    {
        why = ConditionOutline.whatIsWrong(rows);
        flagged = new LinkedHashSet<>(why.keySet());

        layOut();
        window.updateReadsAs();
        window.refreshConditionActions();
    }

    /**
     * @return whether anything is flagged, so Save can refuse
     */
    boolean hasProblems()
    {
        return !flagged.isEmpty();
    }

    void fireTableDataChanged()
    {
        settle();
        model.fireTableDataChanged();
    }

    /** One line of the condition table: a group's caption (row -1), or the outline row of one condition. */
    private static final class ConditionLine
    {
        final ConditionOutline.Group group;
        final int row;

        ConditionLine(ConditionOutline.Group group, int row)
        {
            this.group = group;
            this.row = row;
        }
    }

    /**
     * The caption on a group's outline (OB-396): the group's rule, drawn as a small combo box sitting on the outline's
     * top edge.  Painted, not placed: the table redraws its lines on every edit.
     */
    private static final class Caption extends JLabel
    {
        Caption()
        {
            setFont(new Font("Segoe UI", 0, 12));
            setBorder(BorderFactory.createEmptyBorder(0, 7, 0, 20));
            setIconTextGap(4);
        }

        @Override
        protected void paintComponent(Graphics g)
        {
            Graphics2D g2 = (Graphics2D) g.create();

            try
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g2.setColor(CAPTION_EDGE);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);

                int x = getWidth() - 13;
                int y = getHeight() / 2 - 1;

                g2.setColor(isEnabled() ? new Color(110, 110, 110) : Color.LIGHT_GRAY);
                g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawPolyline(new int[]{x - 3, x, x + 3}, new int[]{y - 1, y + 2, y - 1}, 3);
            }
            finally
            {
                g2.dispose();
            }

            super.paintComponent(g);
        }
    }
}
