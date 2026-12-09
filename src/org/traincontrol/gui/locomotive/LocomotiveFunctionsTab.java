package org.traincontrol.gui.locomotive;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.AbstractCellEditor;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.MenuSelectionManager;
import javax.swing.MutableComboBoxModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.PopupMenuEvent;
import javax.swing.plaf.basic.BasicComboPopup;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.LocomotiveIconActions;
import org.traincontrol.gui.Preference;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.widgets.HandPointer;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.util.I18n;

/**
 * The Functions tab of the Locomotive Settings window: one table of a locomotive's functions (icon, behavior, whether
 * on now, whether in the preset) held in a buffer that is written only by {@link #apply}.
 */
public final class LocomotiveFunctionsTab extends JPanel
{
    /** Toggle, Momentary, then 1s to 30s. */
    private static final int BEHAVIORS = 32;

    /** One function as the table holds it, and as the locomotive held it when the tab was built (its preset: when
     * last read). */
    static final class Row
    {
        final int function;
        int icon;
        int behavior;
        String custom;
        boolean preset;

        final int icon0;
        final int behavior0;
        final String custom0;
        boolean preset0;
        /** The operator's own tick, which a preset saved elsewhere does not take back. */
        boolean presetChosen;

        Row(int function, int icon, int behavior, String custom)
        {
            this.function = function;
            this.icon = this.icon0 = icon;
            this.behavior = this.behavior0 = behavior;
            this.custom = this.custom0 = custom;
        }

        boolean differs()
        {
            return icon != icon0 || behavior != behavior0 || !Objects.equals(custom, custom0) || preset != preset0;
        }

        void choosePreset(boolean on)
        {
            preset = on;
            presetChosen = on != preset0;
        }
    }

    /** What the tab asks of the main window (FR-259). */
    public interface Main
    {
        org.traincontrol.model.ViewListener getModel();
        Locomotive getCopyTarget();
        java.util.concurrent.ExecutorService getImageLoader();
        ImageIcon getLocIcon(String url, int size) throws java.io.IOException;
        void fireFunction(Locomotive l, int fn, boolean state);
    }
    private final TrainControlUI ui;
    private final Locomotive loc;
    private final Runnable onChange;
    private final List<Row> rows = new ArrayList<>();
    private final List<Row> setAside = new ArrayList<>();
    private final String[] behaviorNames = new String[BEHAVIORS];

    /** The standard icons, null until loaded. */
    private final ImageIcon[] standardIcons;

    private JPanel buttonRow;
    private final JTable table;
    private final TableModel model = new TableModel();
    private final IconCell iconRenderer;
    private final IconCell iconEditor;
    private final JButton copyIcons = button("");
    private final JButton resetAll = revertButton("functions.resetAll", "loc.ui.resetAllCustomizations", 18);
    private final JButton clearPreset = revertButton("functions.clearPreset", "loc.ui.settingsClearPreset", 14);
    private final JLabel presetMark = InfoMark.label(I18n.t("loc.ui.settingsFunctionsHint"));
    private final Timer spinner = new Timer(100, e -> turn());
    private int phase;
    private boolean reset;
    private boolean copied;

    /** Set by Clear Preset, which says what every row holds: Save then writes every row's tick. */
    private boolean wholePreset;

    /** What Copy Icons took, for the rows a bigger decoder type adds afterwards. */
    private Locomotive.Customizations copiedFrom;
    private boolean blocked;
    /** The row whose wrench is under the pointer, drawn rolled over; -1 for none. */
    private int wrenchRow = -1;

    public LocomotiveFunctionsTab(TrainControlUI ui, Locomotive loc, Runnable onChange)
    {
        super(new BorderLayout(0, 6));

        this.ui = ui;
        this.loc = loc;
        this.onChange = onChange;

        behaviorNames[0] = I18n.t("function.ui.toggle");
        behaviorNames[1] = I18n.t("function.ui.momentary");

        for (int i = 2; i < BEHAVIORS; i++) behaviorNames[i] = (i - 1) + "s";

        this.standardIcons = new ImageIcon[loc.getNumFnIcons() + 1];

        for (int f = 0; f < loc.getNumF(); f++)
        {
            rows.add(new Row(f, loc.sanitizeFIconIndex(loc.getFunctionType(f)), behaviorShownFor(loc, f),
                loc.getLocalFunctionImageURL(f)));
        }
        followThePreset();

        this.iconRenderer = new IconCell(false);
        this.iconEditor = new IconCell(true);

        table = new JTable(model);
        table.setName("functions.table");
        // The Preset heading holds Clear Preset and the (i), right of its name (FR-293); its height is the renderer's
        table.setTableHeader(new javax.swing.table.JTableHeader(table.getColumnModel())
        {
            @Override
            public void doLayout()
            {
                java.awt.Rectangle cell = getHeaderRect(3);
                Dimension size = clearPreset.getPreferredSize(), mark = presetMark.getPreferredSize();
                int x = cell.x + (cell.width + presetHeadingWidth()) / 2 + gap;

                clearPreset.setBounds(x, cell.y + (cell.height - size.height) / 2, size.width, size.height);
                presetMark.setBounds(x + size.width + gap, cell.y + (cell.height - mark.height) / 2, mark.width, mark.height);
            }
        });
        table.getTableHeader().add(clearPreset);
        table.getTableHeader().add(presetMark);
        table.setRowHeight(TrainControlUI.BUTTON_ICON_WIDTH + 8);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setFont(UiStyle.LABEL_FONT);
        table.getTableHeader().setForeground(UiStyle.TEXT);
        table.getColumnModel().getColumn(1).setCellRenderer(iconRenderer);
        table.getColumnModel().getColumn(1).setCellEditor(iconEditor);
        table.getColumnModel().getColumn(TEST).setCellRenderer(new TestCell());
        JComboBox<String> behaviorBox = new JComboBox<>(behaviorNames);
        behaviorBox.setName("functions.behaviorCombo");

        DefaultCellEditor behaviorEditor = new DefaultCellEditor(behaviorBox);
        behaviorEditor.setClickCountToStart(1);
        table.getColumnModel().getColumn(2).setCellEditor(behaviorEditor);
        table.getColumnModel().getColumn(3).setCellEditor(presetEditor());

        fixTheFnColumn();
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(110);
        table.getColumnModel().getColumn(3).setPreferredWidth(70);
        // A drag on the heading's edge stops where the name, the arrow and the (i) still fit
        table.getColumnModel().getColumn(3).setMinWidth(presetHeadingWidth()
            + 2 * (clearPreset.getPreferredSize().width + presetMark.getPreferredSize().width + 2 * gap));
        table.getColumnModel().getColumn(TEST).setPreferredWidth(70);
        // A drag stops the Test column where its heading still fits
        table.getColumnModel().getColumn(TEST).setMinWidth(table.getFontMetrics(table.getTableHeader().getFont())
            .stringWidth(model.getColumnName(TEST)) + com.formdev.flatlaf.util.UIScale.scale(20));

        // The Test column's cell is the target: a press anywhere in it switches the function
        table.addMouseListener(OnMouse.released(e ->
        {
            int row = playRowAt(e);

            if (row >= 0 && SwingUtilities.isLeftMouseButton(e)) press(row);
        }));

        // A drawn row's wrench is a stamp that never gets the mouse: the table gives it the hand and its rollover (OB-543)
        java.awt.event.MouseAdapter pointer = new java.awt.event.MouseAdapter()
        {
            @Override
            public void mouseMoved(MouseEvent e)
            {
                boolean over = playRowAt(e) >= 0;
                int wrench = wrenchRowAt(e);

                if (wrench != wrenchRow) table.repaint();
                wrenchRow = wrench;
                table.setCursor(over || wrench >= 0 ? HandPointer.cursor() : null);
                table.setToolTipText(over ? I18n.t("loc.ui.settingsSwitchFunction") : null);
            }

            @Override
            public void mouseExited(MouseEvent e)
            {
                if (wrenchRow >= 0) table.repaint();
                wrenchRow = -1;
                table.setCursor(null);
            }
        };
        table.addMouseMotionListener(pointer);
        table.addMouseListener(pointer);

        table.addMouseListener(new PopupMenuTrigger()
        {
            @Override
            protected void showPopup(MouseEvent e)
            {
                int row = table.rowAtPoint(e.getPoint());

                if (row < 0) return;

                table.setRowSelectionInterval(row, row);

                rowMenu(rows.get(row)).show(table, e.getX(), e.getY());
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(560, 280));

        add(scroll, BorderLayout.CENTER);
        buttonRow = buttons();
        add(buttonRow, BorderLayout.SOUTH);

        loadStandardIcons();
    }

    private static JButton button(String text)
    {
        JButton b = new JButton(text);

        b.setFont(new Font("Segoe UI", Font.BOLD, 12));
        b.setFocusable(false);

        return b;
    }

    /** The Preset box shows its row's selection color, which the press sets after it starts the editor (OB-561). */
    private static DefaultCellEditor presetEditor()
    {
        javax.swing.JCheckBox box = new javax.swing.JCheckBox()
        {
            @Override
            public java.awt.Color getBackground()
            {
                Component table = getParent();
                return table instanceof JTable ? ((JTable) table).getSelectionBackground() : super.getBackground();
            }
        };
        box.setHorizontalAlignment(javax.swing.JCheckBox.CENTER);
        return new DefaultCellEditor(box)
        {
            @Override
            public Component getTableCellEditorComponent(JTable t, Object value, boolean selected, int r, int c)
            {
                return super.getTableCellEditorComponent(t, value, true, r, c);
            }
        };
    }

    /** Where the behavior list shows a function's stored trigger: its timing, momentary, or toggle. */
    private static int behaviorShownFor(Locomotive l, int function)
    {
        if (l.isFunctionTimed(function) > 0) return Math.min(l.isFunctionTimed(function) + 1, BEHAVIORS - 1);

        return l.isFunctionPulse(function) ? 1 : 0;
    }

    /** The stored trigger a place in the behavior list means. */
    private static int triggerFor(int behavior)
    {
        if (behavior == 0) return Locomotive.FUNCTION_TOGGLE;
        if (behavior == 1) return Locomotive.FUNCTION_PULSE;

        return behavior - 1;
    }

    /** The place in the behavior list a stored trigger shows at. */
    private static int behaviorOfTrigger(int trigger)
    {
        if (trigger > 0) return Math.min(trigger + 1, BEHAVIORS - 1);

        return trigger == Locomotive.FUNCTION_PULSE ? 1 : 0;
    }

    /** Between the Preset column's name and Clear Preset. */
    private final int gap = com.formdev.flatlaf.util.UIScale.scale(2);

    /** The width of the Preset column's name in the heading, which Clear Preset sits right of. */
    private int presetHeadingWidth()
    {
        return table.getFontMetrics(table.getTableHeader().getFont()).stringWidth(model.getColumnName(3));
    }

    private JPanel buttons()
    {
        copyIcons.setName("functions.copyIcons");

        clearPreset.addActionListener(e ->
        {
            for (Row r : everyRow()) r.preset = false;

            wholePreset = true;
            changed();
        });

        fitCopyIcons();
        copyIcons.setToolTipText(I18n.t("loc.ui.toolip.copyIconHelp"));
        copyIcons.addActionListener(e -> copyFrom(ui.getCopyTarget()));

        refreshReverts();
        resetAll.addActionListener(e -> resetEverything());

        // One row, on the left: the copy and its revert
        JPanel copyGroup = group(copyIcons, resetAll);

        copyGroup.setName("functions.copyGroup");

        return copyGroup;
    }

    /** Components side by side with a 4 pixel gap and none at the ends, so the row's edges line up with the table's. */
    private static JPanel group(Component... parts)
    {
        JPanel panel = new JPanel();

        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));

        for (int i = 0; i < parts.length; i++)
        {
            if (i > 0) panel.add(javax.swing.Box.createHorizontalStrut(4));

            panel.add(parts[i]);
        }

        return panel;
    }

    /** The Copy Icons button names, and is lit by, the locomotive on the clipboard now. */
    private void fitCopyIcons()
    {
        Locomotive from = ui.getCopyTarget();

        copyIcons.setEnabled(from != null);
        copyIcons.setText(from == null ? I18n.t("loc.ui.copyIconsFromClipboardLocomotive")
            : I18n.f("loc.ui.copyIconsFromLocomotive", from.getName()));
    }

    /** The standard icons are fetched on a thread of their own, so they do not hold up the main window's pictures. */
    private static final java.util.concurrent.ExecutorService ICON_LOADER =
        java.util.concurrent.Executors.newSingleThreadExecutor(r ->
        {
            Thread t = new Thread(r, "function-icons");

            t.setDaemon(true);

            return t;
        });

    /** Shows each standard icon as it arrives. */
    private void loadStandardIcons()
    {
        boolean active = ui.getModel().isCS3() || !ui.getModel().getNetworkCommState();

        for (int i = 0; i < standardIcons.length; i++)
        {
            final int which = i;

            ICON_LOADER.submit(() ->
            {
                ImageIcon loaded = null;

                try
                {
                    loaded = ui.getLocIcon(loc.getFunctionIconUrl(which, active, true),
                        TrainControlUI.BUTTON_ICON_WIDTH);
                }
                catch (Exception e)
                {
                    ui.getModel().logf("loc.ui.errorLoadingFunctionIcon", which);
                }

                final ImageIcon shown = loaded;

                SwingUtilities.invokeLater(() ->
                {
                    standardIcons[which] = shown;
                    table.repaint();
                    iconEditor.combo.repaint();
                });
            });
        }
    }

    private void changed()
    {
        model.fireTableRowsUpdated(0, Math.max(0, rows.size() - 1));
        refreshReverts();

        if (onChange != null) onChange.run();
    }

    /** Puts the functions of another locomotive into the table; written at Save. */
    private void copyFrom(Locomotive from)
    {
        if (from == null) return;

        copiedFrom = from.captureCustomizations();

        for (Row r : everyRow()) takeTheCopy(r);

        copied = true;

        changed();
    }

    private void takeTheCopy(Row r)
    {
        int[] types = copiedFrom.getTypes();
        int[] triggers = copiedFrom.getTriggers();

        if (r.function < types.length) r.icon = loc.sanitizeFIconIndex(types[r.function]);

        if (r.function < triggers.length) r.behavior = behaviorOfTrigger(triggers[r.function]);

        r.custom = copiedFrom.getIcons().get(r.function);
    }

    /** Asks, then marks every customization to go at Save and shows the table without them. */
    private void resetEverything()
    {
        // NOT [0]: Yes here throws away every custom function and icon on this locomotive, so it is not the answer a
        // reflexive Enter should give.
        int answer = JOptionPane.showOptionDialog(
            this,
            I18n.t("loc.ui.confirmResetFunctionsToCentralStation"),
            I18n.t("loc.ui.dialogConfirmReset"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            TrainControlUI.YES_NO_OPTS,
            TrainControlUI.YES_NO_OPTS[1]
        );

        if (answer != JOptionPane.YES_OPTION) return;

        reset = true;
        copied = false;
        copiedFrom = null;

        for (Row r : everyRow())
        {
            r.icon = r.icon0;
            r.behavior = r.behavior0;
            r.custom = null;
        }

        changed();
    }

    /** Whether anything in the table differs from what the locomotive held when the tab was built. */
    public boolean isDirty()
    {
        if (reset || copied || wholePreset) return true;

        for (Row r : rows)
        {
            if (r.differs()) return true;
        }

        return false;
    }

    /** Shows which function is the one being looked at. */
    public void select(int function)
    {
        if (function < 0 || function >= rows.size()) return;

        table.setRowSelectionInterval(function, function);
        table.scrollRectToVisible(table.getCellRect(function, 0, true));
    }

    /**
     * Shows as many functions as the chosen decoder type has, before Save: rows it has no room for are set aside and
     * come back as they were when the type is chosen again.
     */
    public void showCount(int count)
    {
        commitEdit();

        while (rows.size() > count) setAside.add(0, rows.remove(rows.size() - 1));

        while (rows.size() < count)
        {
            if (!setAside.isEmpty())
            {
                rows.add(setAside.remove(0));

                continue;
            }

            // A stored image outlives a smaller decoder and comes back with a bigger one, unless Reset All or Copy
            // Icons has since said what the rows are to hold
            Row added = new Row(rows.size(), loc.sanitizeFIconIndex(0), 0,
                reset ? null : loc.getLocalFunctionImageURLs().get(rows.size()));

            if (copiedFrom != null) takeTheCopy(added);

            rows.add(added);
        }

        model.fireTableDataChanged();
        refreshReverts();
    }

    /** The rows shown and the rows a smaller decoder type has set aside: the table's actions reach both. */
    private List<Row> everyRow()
    {
        List<Row> all = new ArrayList<>(rows);

        all.addAll(setAside);

        return all;
    }

    /** Ends a cell edit in progress, as Enter would, so what it shows is in the buffer. */
    public void commitEdit()
    {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
    }

    /** The width the button row needs, inside the tab's border. */
    public int buttonRowWidth()
    {
        return buttonRow.getPreferredSize().width + getInsets().left + getInsets().right;
    }

    /** Redraws the table and the revert icons from the locomotive. */
    public void refresh()
    {
        followThePreset();
        table.repaint();
        refreshReverts();
        fitCopyIcons();
        keepTurning();
    }

    /** Takes a preset saved elsewhere (Alt+S, the key menu) into every tick the user has not changed here, which after
     * Clear Preset is none. */
    private void followThePreset()
    {
        boolean[] held = loc.getPreferredFunctions();
        for (Row r : everyRow())
        {
            boolean stored = held != null && r.function < held.length && held[r.function];
            if (!r.presetChosen && !wholePreset) r.preset = stored;
            r.preset0 = stored;
        }
    }

    /** Clear Preset shows only while a function is in the preset; Reset All is lit when there is a customization. */
    private void refreshReverts()
    {
        boolean preset = false;

        for (Row r : everyRow()) preset |= r.preset;

        clearPreset.setVisible(preset);
        resetAll.setEnabled(loc.isCustomFunctions() || reset);
    }

    private static JButton revertButton(String name, String tipKey, int unscaled)
    {
        int size = com.formdev.flatlaf.util.UIScale.scale(unscaled);
        JButton b = new JButton(RowIcons.revert(size, UiStyle.BLUE));

        b.setDisabledIcon(RowIcons.revert(size, new java.awt.Color(175, 175, 175)));
        b.putClientProperty("JButton.buttonType", "toolBarButton");
        b.setFocusable(false);
        b.setCursor(HandPointer.cursor());
        b.setToolTipText(I18n.t(tipKey));
        b.setName(name);

        return b;
    }

    /** The row whose play icon the pointer is over, or -1. */
    private int playRowAt(MouseEvent e)
    {
        int row = table.rowAtPoint(e.getPoint());
        return row >= 0 && table.columnAtPoint(e.getPoint()) == TEST ? row : -1;
    }

    /** The row whose wrench the pointer is over, or -1, with its Icon cell laid out as the renderer draws it. */
    private int wrenchRowAt(MouseEvent e)
    {
        int row = table.rowAtPoint(e.getPoint());
        java.awt.Rectangle cell = table.getCellRect(row, 1, false);
        iconRenderer.panel.setBounds(0, 0, cell.width, cell.height);
        iconRenderer.panel.doLayout();
        return iconRenderer.wrench.getBounds().contains(e.getX() - cell.x, e.getY() - cell.y) ? row : -1;
    }

    /**
     * The Fn column is as wide as its heading and the highest function number, and stays so: minimum, maximum and
     * preferred together, so a resized window gives its room to the other columns.
     */
    private void fixTheFnColumn()
    {
        Font heading = table.getTableHeader().getFont();
        int widest = Math.max(table.getFontMetrics(table.getFont()).stringWidth("F" + Math.max(0, loc.getNumF() - 1)),
            table.getFontMetrics(heading).stringWidth(model.getColumnName(0)));
        int width = widest + com.formdev.flatlaf.util.UIScale.scale(20);
        javax.swing.table.TableColumn column = table.getColumnModel().getColumn(0);

        column.setMinWidth(width);
        column.setMaxWidth(width);
        column.setPreferredWidth(width);
        column.setResizable(false);
    }

    /** The Test column's place in the table. */
    private static final int TEST = 4;

    /** Whether a momentary or timed function is running its course, which the play icon shows as a turning arc. */
    private boolean firing(Row row)
    {
        return row.function < loc.getNumF() && loc.getF(row.function)
            && (loc.isFunctionPulse(row.function) || loc.isFunctionTimed(row.function) > 0);
    }

    /** A press on a play icon: a command to the railway now, not part of Save. */
    private void press(int row)
    {
        Row r = rows.get(row);

        if (blocked || r.function >= loc.getNumF()) return;

        // The cached flag is up to a second old: a train that has just started must not fire from Test
        if (LocomotiveEditRule.whyNotEditable(ui, loc) != null) return;

        ui.fireFunction(loc, r.function, !loc.getF(r.function));

        // The railway answers on its own thread: shown again once it has, and turning while a pulse runs
        Timer later = new Timer(300, e ->
        {
            table.repaint();
            keepTurning();
        });

        later.setRepeats(false);
        later.start();
    }

    /** Runs the spinner only while some function is firing, never on a closed tab (a press checks again later). */
    private void keepTurning()
    {
        boolean any = false;

        if (isDisplayable()) for (Row r : rows) any |= firing(r);

        if (any && !spinner.isRunning()) spinner.start();
        else if (!any && spinner.isRunning()) spinner.stop();
    }

    private void turn()
    {
        phase = (phase + 40) % 360;
        table.repaint();
        keepTurning();
    }

    @Override
    public void removeNotify()
    {
        spinner.stop();
        super.removeNotify();
    }

    /** Whether the moving rule locks the window: the Now boxes then do nothing, as they send at once. */
    public void setBlocked(boolean b)
    {
        blocked = b;
        table.repaint();
    }

    /** What the tab means to write, for the window to know whether the Central Station is to be asked again. */
    public boolean resets()
    {
        return reset;
    }

    /**
     * Writes onto the locomotive only what the table changed from its loaded values (Copy writes every row): a sync or
     * a key-menu preset made while the window was open keeps the rest.
     */
    public void apply()
    {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();

        if (reset)
        {
            loc.setCustomFunctions(false);
            loc.unsetLocalFunctionImageURLs();
        }

        boolean[] held = loc.getPreferredFunctions();
        boolean[] preset = held == null ? new boolean[loc.getNumF()] : Arrays.copyOf(held, loc.getNumF());

        for (Row r : rows)
        {
            int f = r.function;

            // A decoder change in the same Save can leave the locomotive with fewer functions than the table has
            if (f >= preset.length) continue;

            if (copied || r.icon != r.icon0 || r.behavior != r.behavior0)
            {
                loc.setFunctionType(f, r.icon, triggerFor(r.behavior));
            }

            String stored = loc.getLocalFunctionImageURL(f);
            boolean touched = copied || !Objects.equals(r.custom, r.custom0);

            if (touched && r.custom == null)
            {
                if (stored != null) loc.unsetLocalFunctionImageURL(f);
            }
            else if (touched && !r.custom.equals(stored))
            {
                loc.setLocalFunctionImageURL(f, r.custom);

                ui.getModel().logf("loc.ui.logSetCustomFunctionIcon", loc.getName(), f, loc.getLocalFunctionImageURL(f));
            }

            if (wholePreset || r.preset != r.preset0) preset[f] = r.preset;
        }

        // A copy leaves this locomotive customized even when its source was not: it now carries somebody else's functions.
        if (copied) loc.setCustomFunctions(true);

        loc.setPreferredFunctions(preset);
    }

    /** Each custom image by path: loaded off the event thread, and a file that would not load is held as null, tried once. */
    private final Map<String, ImageIcon> customPictures = new ConcurrentHashMap<>();

    private final Set<String> customRequested = ConcurrentHashMap.newKeySet();

    /** Images that were asked for and would not load: never offered in the dropdown. */
    private final Set<String> customBroken = ConcurrentHashMap.newKeySet();

    /** The picture for a row: its own image once it has loaded, else its standard icon. */
    private ImageIcon pictureOf(Row r)
    {
        if (r.custom != null) return pictureAt(r.custom);

        return r.icon >= 0 && r.icon < standardIcons.length ? standardIcons[r.icon] : null;
    }

    /** An image of the user's own, once it has loaded. */
    private ImageIcon pictureAt(final String path)
    {
        if (customRequested.add(path))
        {
            ui.getImageLoader().execute(() ->
            {
                ImageIcon loaded = null;

                try
                {
                    loaded = ui.getLocIcon(path, TrainControlUI.BUTTON_ICON_WIDTH);
                }
                catch (Exception ex)
                {
                    ui.getModel().logf("loc.ui.errorInvalidIconPath", path);
                }

                final boolean failed = loaded == null;

                if (failed) customBroken.add(path);
                else customPictures.put(path, loaded);

                SwingUtilities.invokeLater(() ->
                {
                    if (failed) iconEditor.dropBrokenImages();

                    table.repaint();
                    iconEditor.combo.repaint();
                    if (iconEditor.list != null) iconEditor.list.repaint();
                });
            });
        }

        return customPictures.get(path);
    }

    /**
     * Every image of the user's own in use on a function of this table or of any locomotive in the database, once each:
     * what the dropdown offers after the standard icons.  Images are the same by normalized file path (Windows ignores
     * case); contents are not compared.  A file that is missing, unreadable or failed to load is left out; nothing here
     * throws.
     */
    private List<String> customChoices()
    {
        Map<Object, String> found = new java.util.LinkedHashMap<>();

        for (Row r : rows) offerImage(found, r.custom);

        try
        {
            for (Locomotive other : ui.getModel().getLocomotives())
            {
                for (String url : new ArrayList<>(other.getLocalFunctionImageURLs().values())) offerImage(found, url);
            }
        }
        catch (RuntimeException ex)
        {
            // A database edited while it is read: the images found so far are offered
        }

        List<String> out = new ArrayList<>(found.values());

        out.sort(java.util.Comparator.comparing((String url) -> fileNameOf(url).toLowerCase()).thenComparing(url -> url));

        return out;
    }

    private void offerImage(Map<Object, String> found, String url)
    {
        if (url == null || url.isEmpty() || customBroken.contains(url)) return;

        Object key = imageKey(url);

        if (!found.containsKey(key) && readable(key)) found.put(key, url);
    }

    /** A stored image's identity: a file by its normalized path, anything else by its normalized address. */
    private static Object imageKey(String url)
    {
        try
        {
            URI uri = new URI(url);

            return "file".equalsIgnoreCase(uri.getScheme()) ? Paths.get(uri).toAbsolutePath().normalize()
                : uri.normalize().toString();
        }
        catch (Exception ex)
        {
            return url;
        }
    }

    private static boolean readable(Object key)
    {
        return !(key instanceof Path) || Files.isRegularFile((Path) key) && Files.isReadable((Path) key);
    }

    private static String fileNameOf(String url)
    {
        Object key = imageKey(url);

        if (key instanceof Path)
        {
            Path name = ((Path) key).getFileName();

            return name == null ? url : name.toString();
        }

        return url.substring(url.lastIndexOf('/') + 1);
    }

    /** Asks for one of the user's own images for a row; the table shows it at once and Save writes it. */
    void chooseOwnImage(Row r)
    {
        String currentPath = null;

        if (r.custom != null)
        {
            File currentIcon = TrainControlUI.fileOf(r.custom);

            if (currentIcon != null && currentIcon.exists()) currentPath = currentIcon.getParent();
        }

        JFileChooser fc = new QuickFileChooser(
            currentPath != null ? currentPath
                : Preference.LAST_USED_ICON_FOLDER.text()
        );

        fc.setFileSelectionMode(JFileChooser.FILES_ONLY);
        fc.setFileFilter(QuickFileChooser.imageFilter());
        fc.setAcceptAllFileFilterUsed(false);

        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
        {
            File f = fc.getSelectedFile();

            TrainControlUI.getPrefs().put(TrainControlUI.LAST_USED_ICON_FOLDER, f.getParent());

            useOwnImage(r.function, Paths.get(f.getAbsolutePath()).toUri().toString());
        }
    }

    /** Makes an image the icon of a function, in the table. */
    void useOwnImage(int function, String uri)
    {
        rows.get(function).custom = uri;

        changed();
    }

    /** Makes one of the standard icons the icon of a function, in the table, replacing an image of the user's own. */
    void useStandardIcon(int function, int icon)
    {
        Row r = rows.get(function);

        r.icon = icon;
        r.custom = null;

        changed();
    }

    /** Sets what a function does when pressed, in the table. */
    void useBehavior(int function, int behavior)
    {
        rows.get(function).behavior = behavior;

        changed();
    }

    /** The right-click menu of a row: its icon, its own image, whether it is in the preset, and what it does. */
    private JPopupMenu rowMenu(Row r)
    {
        JPopupMenu menu = new JPopupMenu();

        JMenu icon = new JMenu(I18n.t("loc.ui.settingsMenuIcon"));
        icon.setName("functions.menuIcon");

        JList<Integer> grid = new JList<>(iconNumbers());
        grid.setCellRenderer((list, value, index, selected, focus) ->
        {
            JLabel label = new JLabel(standardIcons[value] == null ? String.valueOf(value) : null, standardIcons[value],
                JLabel.CENTER);

            label.setOpaque(true);
            label.setBackground(selected ? list.getSelectionBackground() : list.getBackground());

            return label;
        });
        gridLayout(grid);
        grid.setName("functions.menuIconGrid");
        grid.setSelectedIndex(r.custom == null ? r.icon : -1);
        grid.addMouseListener(OnMouse.released(e ->
        {
            int i = grid.locationToIndex(e.getPoint());

            if (i < 0 || !grid.getCellBounds(i, i).contains(e.getPoint())) return;

            MenuSelectionManager.defaultManager().clearSelectedPath();
            menu.setVisible(false);

            useStandardIcon(r.function, i);
        }));

        JScrollPane gridScroll = new JScrollPane(grid);
        gridScroll.setPreferredSize(new Dimension(520, 300));
        icon.add(gridScroll);
        menu.add(icon);

        JMenuItem own = new JMenuItem(I18n.t("loc.ui.settingsMenuCustomIcon"));
        own.setName("functions.menuCustom");
        own.addActionListener(e -> chooseOwnImage(r));
        menu.add(own);

        menu.addSeparator();

        JCheckBoxMenuItem inPreset = new JCheckBoxMenuItem(I18n.t("loc.ui.settingsMenuInPreset"), r.preset);
        inPreset.setName("functions.menuPreset");
        inPreset.addActionListener(e ->
        {
            r.choosePreset(inPreset.isSelected());

            changed();
        });
        menu.add(inPreset);

        JMenu behavior = new JMenu(I18n.t("loc.ui.settingsColumnBehavior"));
        behavior.setName("functions.menuBehavior");
        ButtonGroup group = new ButtonGroup();

        for (int i = 0; i < BEHAVIORS; i++)
        {
            final int which = i;
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(behaviorNames[i], r.behavior == i);

            item.setName("functions.menuBehavior." + i);
            item.addActionListener(e -> useBehavior(r.function, which));
            group.add(item);
            behavior.add(item);
        }

        menu.add(behavior);

        return menu;
    }

    private Integer[] iconNumbers()
    {
        Integer[] out = new Integer[standardIcons.length];

        for (int i = 0; i < out.length; i++) out[i] = i;

        return out;
    }

    /**
     * Opens the dropdown's list six icons across at every opening (the dropdown is narrow, its list is not), with half
     * an icon to spare so a wider border or scroll bar costs no column.
     */
    private static void widen(BasicComboPopup popup, JScrollPane scroll, JList<?> list)
    {
        if (!popup.isVisible()) return;

        int cell = TrainControlUI.BUTTON_ICON_WIDTH + 12;
        Insets around = scroll.getInsets();
        int across = 6 * cell + cell / 2 + scroll.getVerticalScrollBar().getPreferredSize().width + around.left + around.right;
        Dimension wide = new Dimension(across, scroll.getPreferredSize().height);
        Insets in = popup.getInsets();

        scroll.setMaximumSize(wide);
        scroll.setPreferredSize(wide);
        popup.setPopupSize(wide.width + in.left + in.right, wide.height + in.top + in.bottom);

        // A popup that is a window of its own, opened the first time, keeps the size it opened with
        java.awt.Window own = SwingUtilities.getWindowAncestor(popup);

        if (own != null && own != SwingUtilities.getWindowAncestor(popup.getInvoker()))
        {
            java.awt.GraphicsConfiguration screen = own.getGraphicsConfiguration();
            java.awt.Rectangle room = screen.getBounds();
            Insets edge = Toolkit.getDefaultToolkit().getScreenInsets(screen);

            room.x += edge.left;
            room.y += edge.top;
            room.width -= edge.left + edge.right;
            room.height -= edge.top + edge.bottom;

            Dimension size = popup.getPreferredSize();

            own.setSize(Math.min(size.width, room.width), Math.min(size.height, room.height));
            own.setLocation(Math.max(room.x, Math.min(own.getX(), room.x + room.width - own.getWidth())),
                Math.max(room.y, Math.min(own.getY(), room.y + room.height - own.getHeight())));
        }

        // Reopened, the popup is already that wide and does not lay out again by itself
        popup.invalidate();
        popup.validate();
        scroll.doLayout();

        // The list laid its cells out for the narrow width: a changed cell width makes it do so again
        list.setFixedCellWidth(list.getFixedCellWidth() + 1);
        list.setFixedCellWidth(list.getFixedCellWidth() - 1);
    }

    /** Lays icons out across the width, in rows of equal cells. */
    private static void gridLayout(JList<?> list)
    {
        list.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        list.setVisibleRowCount(-1);
        list.setFixedCellWidth(TrainControlUI.BUTTON_ICON_WIDTH + 12);
        list.setFixedCellHeight(TrainControlUI.BUTTON_ICON_WIDTH + 12);
    }

    /** The Test column: the play icon, centered, filled when the function is on. */
    private final class TestCell extends JLabel implements TableCellRenderer
    {
        TestCell()
        {
            super("", JLabel.CENTER);

            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int r, int c)
        {
            Row row = (Row) value;

            setBackground(selected ? t.getSelectionBackground() : t.getBackground());

            RowIcons.PlayState state = blocked ? RowIcons.PlayState.DISABLED
                : firing(row) ? RowIcons.PlayState.FIRING
                : row.function < loc.getNumF() && loc.getF(row.function) ? RowIcons.PlayState.ON
                : RowIcons.PlayState.OFF;

            setIcon(RowIcons.play(com.formdev.flatlaf.util.UIScale.scale(16), state, phase));
            putClientProperty("playState", state);

            return this;
        }
    }

    /** The table's rows over the buffer. */
    private final class TableModel extends AbstractTableModel
    {
        private final String[] names = {
            I18n.t("loc.ui.settingsColumnFn"), I18n.t("loc.ui.settingsColumnIcon"),
            I18n.t("loc.ui.settingsColumnBehavior"), I18n.t("loc.ui.settingsColumnPreset"),
            I18n.t("loc.ui.settingsColumnTest") };

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return names.length; }
        @Override public String getColumnName(int c) { return names[c]; }

        @Override
        public Class<?> getColumnClass(int c)
        {
            return c == 1 || c == TEST ? Row.class : c == 3 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int r, int c)
        {
            return c == 1 || c == 2 || c == 3;
        }

        @Override
        public Object getValueAt(int r, int c)
        {
            Row row = rows.get(r);

            switch (c)
            {
                case 0: return "F" + row.function;
                case 1: return row;
                case 2: return behaviorNames[row.behavior];
                case 3: return row.preset;
                default: return row;
            }
        }

        @Override
        public void setValueAt(Object value, int r, int c)
        {
            Row row = rows.get(r);

            if (c == 2)
            {
                for (int i = 0; i < behaviorNames.length; i++)
                {
                    if (behaviorNames[i].equals(value)) row.behavior = i;
                }
            }
            else if (c == 3)
            {
                row.choosePreset(Boolean.TRUE.equals(value));
                refreshReverts();
            }

            if (onChange != null) onChange.run();
        }
    }

    /**
     * The Icon column: a dropdown of the standard icons with the wrench beside it for the user's own image.  One class
     * draws it and edits it, as two instances.
     */
    private final class IconCell extends AbstractCellEditor implements TableCellRenderer, TableCellEditor
    {
        final JComboBox<Integer> combo = new JComboBox<>(new DefaultComboBoxModel<>(iconNumbers()));
        final JButton wrench = new JButton(new LocomotiveIconActions.WrenchMark());
        final JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        private Row row;
        private boolean filling;
        JList<?> list;
        private Runnable widenAgain = () -> { };
        private List<String> customs = new ArrayList<>();

        IconCell(boolean editing)
        {
            combo.setPreferredSize(new Dimension(TrainControlUI.BUTTON_ICON_WIDTH + 34, TrainControlUI.BUTTON_ICON_WIDTH + 6));
            combo.setFocusable(false);

            // The row's own picture whenever the combo shows its value, which is its image when it has one.
            combo.setRenderer((list, value, index, selected, focus) ->
            {
                ImageIcon shown = index < 0 ? (row == null ? null : pictureOf(row)) : value == null ? null
                    : value < standardIcons.length ? standardIcons[value] : pictureAt(customs.get(value - standardIcons.length));

                String number = index < 0 ? (row == null || row.custom != null ? "" : String.valueOf(row.icon))
                    : value >= standardIcons.length ? "" : String.valueOf(value);

                JLabel label = new JLabel(shown == null ? number : null, shown, JLabel.CENTER);

                label.setOpaque(true);
                label.setBackground(selected ? list.getSelectionBackground() : list.getBackground());

                return label;
            });

            wrench.setFocusable(false);
            wrench.putClientProperty("JButton.buttonType", "toolBarButton");
            wrench.setMargin(new Insets(1, 1, 1, 1));
            wrench.setToolTipText(I18n.t("loc.ui.settingsMenuCustomIcon"));
            wrench.setPreferredSize(new Dimension(24, 24));
            wrench.setName("functions.wrench");
            wrench.setCursor(HandPointer.cursor());
            combo.setName("functions.iconCombo");

            panel.setOpaque(true);
            panel.add(combo);
            panel.add(wrench);

            if (editing)
            {
                // The dropdown's list as a grid of icons
                BasicComboPopup popup = (BasicComboPopup) combo.getAccessibleContext().getAccessibleChild(0);
                JScrollPane scrollPane = (JScrollPane) popup.getComponent(0);
                list = (JList<?>) scrollPane.getViewport().getView();

                gridLayout(list);
                popup.setMinimumSize(new Dimension(300, 400));

                widenAgain = () -> widen(popup, scrollPane, list);

                // The dropdown is narrow, its list is not: six icons across, with room for the scroll bar
                combo.addPopupMenuListener(new javax.swing.event.PopupMenuListener()
                {
                    @Override
                    public void popupMenuWillBecomeVisible(PopupMenuEvent e)
                    {
                        SwingUtilities.invokeLater(widenAgain);
                    }

                    @Override
                    public void popupMenuWillBecomeInvisible(PopupMenuEvent e)
                    {
                    }

                    @Override
                    public void popupMenuCanceled(PopupMenuEvent e)
                    {
                    }
                });

                combo.addActionListener(e ->
                {
                    if (filling || row == null || combo.getSelectedItem() == null) return;

                    int picked = (Integer) combo.getSelectedItem();

                    if (picked < standardIcons.length) useStandardIcon(row.function, picked);
                    else useOwnImage(row.function, customs.get(picked - standardIcons.length));

                    fireEditingStopped();
                });

                wrench.addActionListener(e ->
                {
                    Row editedRow = row;

                    fireEditingStopped();

                    if (editedRow != null) chooseOwnImage(editedRow);
                });
            }
        }

        /** Puts the images of the user's own on this locomotive after the standard icons, ahead of the list opening. */
        private void offerCustomImages()
        {
            MutableComboBoxModel<Integer> model = (MutableComboBoxModel<Integer>) combo.getModel();

            filling = true;

            while (model.getSize() > standardIcons.length) model.removeElementAt(model.getSize() - 1);

            customs = customChoices();

            for (int i = 0; i < customs.size(); i++) model.addElement(standardIcons.length + i);

            // The row's own image is marked in the list when it is one of those offered
            int own = row == null || row.custom == null ? -1 : indexOfImage(row.custom);

            combo.setSelectedIndex(row == null ? -1 : row.custom == null ? row.icon
                : own < 0 ? -1 : standardIcons.length + own);
            filling = false;
        }

        private int indexOfImage(String url)
        {
            Object key = imageKey(url);

            for (int i = 0; i < customs.size(); i++) if (imageKey(customs.get(i)).equals(key)) return i;

            return -1;
        }

        /** Takes an image that would not load out of the open list. */
        void dropBrokenImages()
        {
            if (!combo.isPopupVisible()) return;

            offerCustomImages();

            // A list that changes while open loses its width
            SwingUtilities.invokeLater(widenAgain);
        }

        private void show(Row r, boolean selected, JTable t)
        {
            filling = true;
            row = r;
            combo.setSelectedIndex(r.custom != null ? -1 : r.icon);
            filling = false;
            panel.setBackground(selected ? t.getSelectionBackground() : t.getBackground());
            // The toolbar rollover is about as dark as the selection, so on it the wrench rolls over darker still
            wrench.putClientProperty("FlatLaf.style", selected ? java.util.Collections.singletonMap("toolbar.hoverBackground",
                com.formdev.flatlaf.util.ColorFunctions.darken(t.getSelectionBackground(), 0.12f)) : null);
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int r, int c)
        {
            show((Row) value, selected, t);
            wrench.getModel().setRollover(r == wrenchRow);

            return panel;
        }

        @Override
        public Component getTableCellEditorComponent(JTable t, Object value, boolean selected, int r, int c)
        {
            show((Row) value, true, t);

            // Before the list opens: a list that changes as it opens does not take the six-column width
            offerCustomImages();

            return panel;
        }

        @Override
        public Object getCellEditorValue()
        {
            return row;
        }
    }

    /** For a test: the combo of the icon editor. */
    JComboBox<Integer> iconCombo()
    {
        return iconEditor.combo;
    }
}
