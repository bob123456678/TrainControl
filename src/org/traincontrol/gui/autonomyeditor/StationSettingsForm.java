package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSeparator;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.StationBoxes;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.autonomyeditor.StationWindowBase.Choice;
import org.traincontrol.gui.autonomyeditor.StationWindowBase.RoomyLabel;
import org.traincontrol.gui.autonomyeditor.StationWindowBase.RoomyPanel;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.TypedText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;
import static org.traincontrol.gui.autonomyeditor.StationSettingsWindow.REGULAR;
import static org.traincontrol.gui.autonomyeditor.StationSettingsWindow.mixedLabel;
import static org.traincontrol.gui.autonomyeditor.StationSettingsWindow.mixedTip;
import static org.traincontrol.gui.autonomyeditor.StationWindowBase.CONTENT_MARGIN;
import static org.traincontrol.gui.autonomyeditor.StationWindowBase.PAD;
import static org.traincontrol.gui.autonomyeditor.StationWindowBase.at;
import static org.traincontrol.gui.autonomyeditor.StationWindowBase.formRow;
import static org.traincontrol.gui.autonomyeditor.StationWindowBase.styled;
import static org.traincontrol.gui.autonomyeditor.StationWindowBase.wrapWithin;

/** Station Settings' rows (FR-111): built once, then set from the setup on every fill; the controls are the window's. */
final class StationSettingsForm
{
    /** The widest one guard signal, as `GuardSignal.label` writes it. */
    private static final String GUARD_WIDEST = org.traincontrol.base.Accessory.MAX_DCC_ADDRESS + " "
        + org.traincontrol.base.Accessory.accessoryDecoderType.DCC;
    /** How to set every station where a blank, which leaves them as they are, cannot. */
    private static final String LENGTH_BLANK = "autosetup.ui.stationMixedLengthTip";
    private static final String PRIORITY_BLANK = "autosetup.ui.stationMixedPriorityTip";
    private static final int NEVER = 0;
    private static final int MAY = 1;
    private static final int MUST = 2;
    /** How far a heading's rows sit in from it, under its hairline (FR-256). */
    private static final int INDENT = 2 * PAD;
    /** How many stations the banner names before saying how many more. */
    private static final int NAMED = 4;

    private final StationSettingsWindow window;
    private int row;
    /** Rows from the first heading down are a heading's rows; Trains can pass through has rows only per side. */
    private boolean underHeading;
    /** Each row's (i), by the row's name, whose flyover follows the value. */
    private final Map<String, JLabel> marks = new LinkedHashMap<>();
    /** The Name row's label and field, left out for several stations. */
    private final List<JComponent> nameRow = new ArrayList<>();
    private final String noneShown = I18n.t("autosetup.ui.labelNone");
    /** Every label and control of the stop section, and those May Depart and Changing Direction gray with. */
    private final List<JComponent> stopSection = new ArrayList<>();
    private final List<JComponent> throughSection = new ArrayList<>();
    private final List<JComponent> otherControls = new ArrayList<>();
    private final Map<JTextField, JLabel> mixedMarks = new LinkedHashMap<>();
    /** The sides the arrival boxes were built for. */
    private List<TilePorts.Side> arriveSides;
    /** The rows the lists per side start at under each heading, the sides they were built for, and their refills. */
    private int stopSidesAt;
    private int throughSidesAt;
    private List<TilePorts.Side> sideRowsFor;
    private List<java.util.function.BiConsumer<Boolean, Boolean>> sideCells;
    /** The roads, with their sides, the May depart lists were built for. */
    private List<Object> departShape;

    StationSettingsForm(StationSettingsWindow window)
    {
        this.window = window;
    }

    void build()
    {
        window.severalLine.setName("station.several");
        window.severalLine.setFont(REGULAR);
        window.severalLine.setForeground(Color.BLACK);
        window.severalLine.setVisible(false);
        wide(window.severalLine);

        typedRow("autosetup.ui.stationName", null, window.name, window.name, otherControls, this::nameInStore, window.editor::applyName);

        nameRow.addAll(rowsFrom(row - 2));
        nameRow.remove(window.problems.get(window.name));

        JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));

        for (StationPreset preset : StationPreset.values())
        {
            JToggleButton button = new org.traincontrol.gui.widgets.PillButton(I18n.t(preset.labelKey));

            button.setName("station.preset." + preset.name());
            button.setToolTipText(TooltipText.wrapped(I18n.t(preset.tipKey)));
            button.addActionListener(e -> window.pressPreset(preset));

            if (!window.presets.isEmpty()) strip.add(Box.createHorizontalStrut(4));

            window.presets.put(preset, button);
            strip.add(button);
        }

        JLabel presetsHeading = UiStyle.heading(I18n.t("autosetup.ui.stationPresets"));

        presetsHeading.setName("station.presetsHeading");
        window.presetsPanel.add(presetsHeading, BorderLayout.NORTH);
        window.presetsPanel.add(strip, BorderLayout.CENTER);

        window.closedLine.setName("station.closedLine");
        window.closedLine.setFont(REGULAR);
        window.closedLine.setForeground(new Color(170, 0, 0));
        window.closedLine.setVisible(false);
        wide(window.closedLine);

        ActionListener turned = e -> window.pressTurning();

        window.turnNever.addActionListener(turned);
        window.turnMay.addActionListener(turned);
        window.turnMust.addActionListener(turned);

        JPanel turning = oneOf(throughSection, window.turnNever, window.turnMay, window.turnMust);

        turning.add(window.turnMixed);
        throughSection.add(window.turnMixed);

        // Above both sections, as each applies to either
        rowOf("autosetup.ui.stationTurning", "turning", turning, null, throughSection);

        rowOf("autosetup.ui.stationDepart", "depart", window.depart, null, throughSection);
        window.perStation.addAll(rowsFrom(row - 1));

        section(window.stops, mark("stops"), window.stopsMixed);
        window.stops.addActionListener(e -> window.pressBoxes(window.stops));

        JPanel autonomyRow = leftAligned(window.fullAutonomy);

        autonomyRow.add(window.autoMixed);

        rowOf("autosetup.ui.menuAutoDestination", "fullAutonomy", autonomyRow, null, stopSection);
        stopSection.add(window.fullAutonomy);
        stopSection.add(window.autoMixed);
        window.fullAutonomy.addActionListener(e ->
        {
            // Through `act` itself, which the editor's surface rules read as announcing the write
            if (!window.reading) window.act(() ->
            {
                for (TileKey each : window.targets()) window.editor.session.stations().setAutoDestination(each, window.fullAutonomy.isSelected());
                return true;
            });
        });

        JSpinner lengthArrows = lengthArrows();

        typedRow("autosetup.ui.stationMaxLength", "maxLength", window.maxLength, leftAligned(lengthArrows), stopSection,
            each -> EditorPrompts.lengthShown(window.editor.number(each, "maxTrainLength", 0)),
            (each, typed) -> window.editor.prompts.applyNumber(each, "maxTrainLength", typed, 0));
        stopSection.add(lengthArrows);
        mixedMarks.get(window.maxLength).setToolTipText(mixedTip(LENGTH_BLANK));

        rowOf("autosetup.ui.menuArrivalsGroup", "arrivals", window.arrivals, null, stopSection);
        window.perStation.addAll(rowsFrom(row - 1));

        guardRow(AutonomyEditorPanel.Guard.EXIT, "exitGuard", window.exitGuard, window.exitGuardReset,
            "autosetup.ui.stationExitGuard");
        guardRow(AutonomyEditorPanel.Guard.ENTRY, "entryGuard", window.entryGuard, window.entryGuardReset,
            "autosetup.ui.stationEntryGuard");
        // Each X's door is `act`'s own, so the write is announced as every control's is
        window.exitGuardReset.addActionListener(e -> window.act(() ->
        {
            if (!asked(I18n.f("autosetup.ui.stationClearExitGuard", window.exitGuard.getText()))) return false;
            window.editor.session.guards().setProtectingSignals(window.tile, Collections.emptyList());
            return true;
        }));
        window.entryGuardReset.addActionListener(e -> window.act(() ->
        {
            if (!asked(I18n.f("autosetup.ui.stationClearEntryGuard", window.entryGuard.getText()))) return false;
            window.editor.session.guards().setEntrySignals(window.tile, Collections.emptyList());
            return true;
        }));

        window.home.setName("station.home");
        rowOf("autosetup.ui.stationHome", "home", fitted(window.home, null), null, stopSection);
        stopSection.add(window.home);
        window.perStation.addAll(rowsFrom(row - 1));
        fly("home", TooltipText.wrapped(I18n.t("autosetup.ui.stationHomeTip")));
        stopSidesAt = row;
        row += TilePorts.Side.values().length;
        window.throughLine = section(window.runsThrough, mark("runsThrough"), window.throughMixed);
        window.runsThrough.addActionListener(e -> window.pressBoxes(window.runsThrough));
        throughSidesAt = row;
        row += TilePorts.Side.values().length;
        window.advanced.setName("station.advanced");
        window.advanced.setIcon(RowIcons.arrow(14, false));
        window.advanced.setFont(UiStyle.LABEL_FONT);
        window.advanced.setForeground(UiStyle.BLUE);
        window.advanced.setFocusable(false);

        // A heading that folds, not a button: no band behind it, hovered, pressed or open, and on the labels' left edge
        window.advanced.setContentAreaFilled(false);
        window.advanced.setBorderPainted(false);
        window.advanced.setRolloverEnabled(false);
        window.advanced.setBorder(BorderFactory.createEmptyBorder());
        window.advanced.setHorizontalAlignment(JButton.LEFT);
        window.advanced.addActionListener(e -> window.showAdvanced(!window.advancedOpen));

        GridBagConstraints heading = at(0, row++);

        heading.gridwidth = 4;
        heading.insets = new Insets(10, 0, 3, 0);

        window.form.add(window.advanced, heading);

        int first = row;

        hairline("station.advancedLine");
        numberRow("autosetup.ui.stationPriority", "priority", window.priority, otherControls, this::priorityInStore, "priority",
            PRIORITY_BLANK);

        JPanel speedRow = leftAligned(window.speed);

        speedRow.add(Box.createHorizontalStrut(4));
        speedRow.add(new JLabel("%"));

        typedRow("autosetup.ui.stationSpeed", "speed", window.speed, speedRow, otherControls,
            each -> String.valueOf(window.editor.session.stations().getSpeedPercent(each)), (each, typed) -> window.editor.applyPercent(each, typed));

        window.whichAll.addActionListener(e -> window.pressWhich(WhichTrains.ALL));
        window.whichBlack.addActionListener(e -> window.pressWhich(WhichTrains.BLACKLIST));
        window.whichWhite.addActionListener(e -> window.pressWhich(WhichTrains.WHITELIST));
        window.whichChoose.addActionListener(e -> window.pressChoose());

        window.whichRow = oneOf(otherControls, window.whichAll, window.whichBlack, window.whichWhite);
        window.whichRow.add(window.whichMixed);
        otherControls.add(window.whichMixed);
        window.whichPerSide.setFocusable(false);
        window.whichPerSide.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.stationWhichPerSideTip")));
        window.whichPerSide.addActionListener(e -> window.pressPerSide());
        // Every side back to one list of All, as a square never set has, writing only what is set; the box unticked
        window.whichSidesLine = withReset(window.whichSides, window.whichSidesReset, otherControls);
        window.whichSidesReset.addActionListener(e -> window.act(() ->
        {
            AutonomySession session = window.editor.session;
            if (!asked(I18n.f("autosetup.ui.stationWhichOneList", window.editor.describeTile(window.tile),
                I18n.t("autosetup.ui.stationWhichAll")))) return false;
            if (session.stations().hasTrainsBySide(window.tile))
            {
                session.stations().setPointProperty(window.tile, org.traincontrol.automation.Point.TRAINS_BY_SIDE, null);
            }
            if (session.stations().getWhichTrains(window.tile) != WhichTrains.ALL || !session.stations().getTrainList(window.tile).isEmpty())
            {
                session.stations().setWhichTrains(window.tile, WhichTrains.ALL, Collections.emptyList());
            }
            window.perSideAsked = false;
            return true;
        }));
        window.whichSidesLine.add(Box.createHorizontalStrut(8));
        window.whichSidesLine.setVisible(false);
        window.whichRow.add(window.whichSidesLine);
        window.whichChooseRoom = withReset(window.whichChoose, window.whichReset, otherControls);
        window.whichReset.addActionListener(e -> window.act(() ->
        {
            if (!asked(resetToAll(I18n.t("autosetup.ui.stationWhich"), window.editor.session.stations().getWhichTrains(window.tile),
                window.editor.session.stations().getTrainList(window.tile)))) return false;
            window.editor.session.stations().setWhichTrains(window.tile, WhichTrains.ALL, Collections.emptyList());
            return true;
        }));
        window.whichButtons.add(Box.createHorizontalStrut(4));
        window.whichButtons.add(window.whichChooseRoom);
        window.whichButtons.add(Box.createHorizontalStrut(4));
        window.whichButtons.add(window.whichPerSide);

        window.whichRow.add(window.whichButtons);
        rowOf("autosetup.ui.stationWhich", "which", window.whichRow, null, otherControls);
        // Each station's own list and its lists per side: several are given theirs by the radios, which open an empty one
        window.perStation.add(window.whichChooseRoom);
        window.perStation.add(window.whichPerSide);

        JButton unavailableChoose = window.flat("station.unavailableChoose", "autosetup.ui.stationChoose");

        unavailableChoose.addActionListener(e -> window.pressPencil(() -> window.editor.prompts.promptBlockingPoints(window.tile)));

        rowOf("autosetup.ui.stationUnavailable", "unavailable", fitted(window.unavailable, withReset(unavailableChoose,
            window.unavailableReset, otherControls)), null, otherControls);
        otherControls.add(window.unavailable);
        window.unavailableReset.addActionListener(e -> window.act(() ->
        {
            if (!asked(I18n.f("autosetup.ui.stationClearUnavailable",
                window.namesOf(window.editor.session.getStore().getBlockingPoints(window.tile), NAMED)))) return false;
            window.editor.session.stations().setBlockingPoints(window.tile, Collections.emptyList());
            return true;
        }));
        window.perStation.addAll(rowsFrom(row - 1));

        // Everything added since the heading folds with it
        for (JComponent part : rowsFrom(first))
        {
            if (part != window.advanced) window.advancedRows.add(part);
        }

        window.arrivals.setName("station.arrivals");
        window.depart.setName("station.depart");

        // The keys that do these without the window; the track diagram has none
        if (!window.editor.menuOnly)
        {
            window.name.setToolTipText(AutonomyEditorPanel.SHORTCUT_NAME);
            window.home.setToolTipText(AutonomyEditorPanel.SHORTCUT_HOME);
            window.maxLength.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipMaxTrainLengthKey")));
        }
    }

    /** A guard's row: its signals, the pencil that pairs them and the X that clears them. */
    private void guardRow(AutonomyEditorPanel.Guard guard, String markName, JLabel shown, JButton x, String labelKey)
    {
        JButton change = window.flat("station." + markName + "Change", "autosetup.ui.stationChange");
        rowOf(labelKey, markName, fitted(shown, withReset(change, x, stopSection)), null, stopSection);
        stopSection.add(shown);
        window.perStation.addAll(rowsFrom(row - 1));
        change.addActionListener(e -> window.pressGuard(guard));
    }

    /** A row's (i), made the first time it is asked for. */
    JLabel mark(String rowName)
    {
        return marks.computeIfAbsent(rowName, unused -> InfoMark.label(""));
    }

    private void fly(String rowName, String sentence)
    {
        mark(rowName).setToolTipText(sentence);
    }

    /** A label, its (i), a control and a flat button, in one row; the label and control gray with the section. */
    private void rowOf(String labelKey, String markName, JComponent control, JComponent button, List<JComponent> section)
    {
        JLabel label = UiStyle.blackLabel(I18n.t(labelKey));

        formRow(window.form, row, label, markName == null ? null : mark(markName), control, button == null ? 2 : 1);
        if (underHeading) indent(label);
        if (button != null) window.form.add(button, at(3, row));

        section.add(label);
        section.add(control);

        if (button != null) section.add(button);

        row++;
    }

    /** The form's parts from this row down. */
    private List<JComponent> rowsFrom(int first)
    {
        List<JComponent> out = new ArrayList<>();

        for (Component part : window.form.getComponents())
        {
            if (((GridBagLayout) window.form.getLayout()).getConstraints(part).gridy >= first) out.add((JComponent) part);
        }

        return out;
    }

    /** A typed whole-number property, blank meaning 0, whose triangle says how to set them all (`blankKey`). */
    private void numberRow(String labelKey, String markName, JTextField part, List<JComponent> section,
        Function<TileKey, String> stored, String property, String blankKey)
    {
        typedRow(labelKey, markName, part, leftAligned(part), section, stored,
            (each, typed) -> window.editor.prompts.applyNumber(each, property, blankIsZero(typed), 0));

        mixedMarks.get(part).setToolTipText(mixedTip(blankKey));
    }

    /**
     * A row whose field applies on Enter or leaving, a refusal shown under it; `door` answers why not, or null.
     */
    private void typedRow(String labelKey, String markName, JTextField part, JComponent shown, List<JComponent> section,
        Function<TileKey, String> stored, BiFunction<TileKey, String, String> door)
    {
        rowOf(labelKey, markName, shown, null, section);

        if (shown != part)
        {
            section.add(part);

            JLabel mixed = mixedLabel(part.getName() + "Mixed");

            shown.add(mixed);
            section.add(mixed);
            mixedMarks.put(part, mixed);
        }

        JLabel problem = problemLine(part.getName() + "Problem");

        GridBagConstraints c = at(2, row++);

        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 3, 0);

        window.form.add(problem, c);

        window.problems.put(part, problem);
        window.typedDoors.put(part, door);

        commitsOnLeaving(part, stored);
    }

    /** Radio buttons sharing a row, and graying with this section. */
    private static JPanel oneOf(List<JComponent> section, JRadioButton... answers)
    {
        ButtonGroup group = new ButtonGroup();

        JPanel out = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));

        for (JRadioButton each : answers)
        {
            group.add(each);
            out.add(each);
            section.add(each);
        }

        return out;
    }

    /** A heading's box, its (i) and triangle, then its hairline; the rows after it sit in. */
    private JSeparator section(JCheckBox box, JLabel sectionMark, JLabel mixed)
    {
        GridBagConstraints c = at(0, row);

        c.insets = new Insets(10, 0, 3, 8);

        window.form.add(box, c);

        GridBagConstraints m = at(1, row);

        m.insets = new Insets(10, 0, 3, 8);

        window.form.add(sectionMark, m);

        GridBagConstraints x = at(2, row);

        x.insets = m.insets;

        window.form.add(mixed, x);
        otherControls.add(mixed);
        row++;
        underHeading = true;
        return hairline(box.getName() + "Line");
    }

    /** A line across the form under a heading, in the look and feel's separator color; it does not gray. */
    private JSeparator hairline(String partName)
    {
        JSeparator out = new JSeparator();
        GridBagConstraints c = at(0, row++);
        out.setName(partName);
        c.gridwidth = GridBagConstraints.REMAINDER;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 0, 0);
        window.form.add(out, c);
        return out;
    }

    /** A heading's row label, one step in from the heading. */
    private void indent(JLabel label)
    {
        GridBagLayout grid = (GridBagLayout) window.form.getLayout();
        GridBagConstraints c = grid.getConstraints(label);
        c.insets.left = INDENT;
        grid.setConstraints(label, c);
    }

    private static JPanel leftAligned(JComponent part)
    {
        JPanel out = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));

        out.add(part);

        return out;
    }

    /**
     * The length box with arrows, stepping what it shows and applying as typing does, never under 0 (OB-442).
     */
    private JSpinner lengthArrows()
    {
        JSpinner out = UiStyle.arrows(window.maxLength, this::lengthNow, this::lengthStep,
            value -> EditorPrompts.lengthShown(((Number) value).intValue()));

        out.setName("station.maxLengthArrows");
        out.setEditor(window.maxLength);

        // FlatLaf rings a spinner's focus only for its own kind of editor
        out.putClientProperty("JComponent.focusOwner", (Predicate<JComponent>) spinner ->
            com.formdev.flatlaf.ui.FlatUIUtils.isPermanentFocusOwner(window.maxLength));
        window.maxLength.addFocusListener(repaints(out));

        java.awt.FontMetrics metrics = window.maxLength.getFontMetrics(REGULAR);

        // Room for Any in every language
        window.maxLength.setColumns(Math.max(5, metrics.stringWidth(I18n.t(EditorPrompts.ANY)) / metrics.charWidth('m') + 1));
        window.maxLength.setBorder(BorderFactory.createEmptyBorder(0, window.name.getInsets().left - out.getInsets().left, 0, 0));
        out.setPreferredSize(new Dimension(out.getPreferredSize().width, window.name.getPreferredSize().height));

        return out;
    }

    /** Repaints a part whenever the field listened to gains or loses the keyboard. */
    private static java.awt.event.FocusListener repaints(Component shown)
    {
        return new java.awt.event.FocusAdapter()
        {
            @Override
            public void focusGained(java.awt.event.FocusEvent e)
            {
                shown.repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e)
            {
                shown.repaint();
            }
        };
    }

    private void wide(JComponent part)
    {
        GridBagConstraints c = at(0, row++);

        c.gridwidth = 4;
        c.fill = GridBagConstraints.HORIZONTAL;

        window.form.add(part, c);
    }

    private static JLabel problemLine(String partName)
    {
        JLabel out = new RoomyLabel();

        out.setName(partName);
        out.setForeground(new Color(170, 0, 0));
        out.setVisible(false);

        return out;
    }

    /** A setting at its own width with its pencil right after, in a cell asking for no width (OB-555). */
    private static JPanel fitted(JComponent setting, JComponent after)
    {
        JPanel out = new RoomyPanel(null);
        out.setLayout(new javax.swing.BoxLayout(out, javax.swing.BoxLayout.X_AXIS));
        out.add(setting);
        if (after != null)
        {
            out.add(Box.createHorizontalStrut(4));
            out.add(after);
        }
        out.add(Box.createHorizontalGlue());

        return out;
    }

    private static JLabel value(String partName)
    {
        return styled(new RoomyLabel(), partName, REGULAR);
    }

    /** A pencil, a gap, and the X that resets its choice, keeping its room while hidden (FR-263). */
    private JPanel withReset(JComponent pencil, JButton x, List<JComponent> section)
    {
        JPanel room = new JPanel(new BorderLayout());
        JPanel out = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        room.setPreferredSize(x.getPreferredSize());
        room.add(x);
        out.add(pencil);
        out.add(Box.createHorizontalStrut(10));
        out.add(room);
        section.add(pencil);
        section.add(x);
        return out;
    }

    /** Yes to an X's question, which starts on No, with the window still free to change the square. */
    private boolean asked(String question)
    {
        return JOptionPane.showOptionDialog(window.editor.owner(), question, window.getTitle(), JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE, null, WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1])
            == JOptionPane.YES_OPTION && !window.refused();
    }

    /** Asks to set a list in force back to All, naming the row, the list's kind and its first names. */
    private static String resetToAll(String what, WhichTrains which, List<String> names)
    {
        String chosen = I18n.t(which == WhichTrains.WHITELIST ? "autosetup.ui.stationWhichWhite"
            : "autosetup.ui.stationWhichBlack");
        String shown = names.size() <= NAMED ? String.join(", ", names)
            : I18n.f("autolayout.ui.routeNamesAndMore", String.join(", ", names.subList(0, NAMED)), names.size() - NAMED);
        return I18n.f("autosetup.ui.stationResetAsk", what, names.isEmpty() ? chosen : chosen + " (" + shown + ")",
            I18n.t("autosetup.ui.stationWhichAll"));
    }

    private static String blankIsZero(String typed)
    {
        return typed.trim().isEmpty() ? "0" : typed;
    }

    /** The length the box shows, which the arrows step from; what is not a number counts as 0. */
    private int lengthNow()
    {
        try
        {
            return Math.max(0, Integer.parseInt(EditorPrompts.lengthTyped(window.maxLength.getText()).trim()));
        }
        catch (NumberFormatException notANumber)
        {
            return 0;
        }
    }

    /** One arrow's step, or null past the largest length. */
    private Object lengthStep(int by)
    {
        long next = window.maxLength.getText().trim().isEmpty() ? 0 : (long) lengthNow() + by;
        return next > Integer.MAX_VALUE ? null : (int) Math.max(next, 0);
    }

    /** Enter or leaving applies; Escape puts back what it held.  Never per keystroke, as each change rebuilds the railway. */
    private void commitsOnLeaving(JTextField part, Function<TileKey, String> stored)
    {
        window.storedValues.put(part, stored);

        part.addActionListener(e -> window.commit(part, true));

        part.addFocusListener(new java.awt.event.FocusAdapter()
        {
            @Override
            public void focusLost(java.awt.event.FocusEvent e)
            {
                if (!e.isTemporary()) window.commit(part, false);
            }

        });

        part.registerKeyboardAction(e ->
        {
            // Several squares' names, shown, are not a value to put back
            if (!part.isEditable()) return;

            TypedText.showAsIs(part, window.shown(part));
            window.showProblem(part, null);
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_FOCUSED);
    }

    /** A typed field's value, and its triangle where the squares differ. */
    private void showTyped(JTextField part)
    {
        mixedMarks.get(part).setVisible(window.agreed(window.storedValues.get(part)) == null);

        keepTyping(part, window.shown(part));
    }

    private String nameInStore(TileKey square)
    {
        String stored = window.editor.session.getStore().getPointName(square);
        return stored == null ? "" : stored;
    }

    private String priorityInStore(TileKey square)
    {
        return String.valueOf(window.editor.number(square, "priority", 0));
    }

    private int turningOf(TileKey square)
    {
        return window.editor.session.stations().isMustTurnAround(square) ? MUST : window.editor.session.stations().isTurnAround(square) ? MAY : NEVER;
    }

    void fill(boolean readOnly)
    {
        AutonomySession session = window.editor.session;

        boolean many = window.isSeveral();

        window.setTitle(I18n.f("autosetup.ui.titleStationSettings", many
            ? I18n.f("autosetup.ui.stationsPicked", window.several.size()) : window.editor.describeTile(window.tile)));

        window.sayWhichArePicked(many ? I18n.f("autosetup.ui.stationsPickedNamed", window.namesOf(window.several, NAMED)) : null,
            many && window.several.size() > NAMED ? TooltipText.wrapped(I18n.f("autosetup.ui.stationsPickedNamed",
            window.namesOf(window.several))) : null);

        window.severalLine.setText(many ? TooltipText.wrappedAt(I18n.f("autosetup.ui.stationSeveral", window.several.size()),
            wrapWithin(window.formWidth - 8)) : "");

        StationBoxes boxes = StationBoxes.of(session, window.tile);

        // Each null where the squares differ, which only several can
        Boolean stopping = window.agreed(each -> StationBoxes.of(session, each).stops);
        Boolean through = window.agreed(each -> StationBoxes.of(session, each).runsThrough);
        Integer turning = window.agreed(this::turningOf);

        boolean must = Integer.valueOf(MUST).equals(turning);
        boolean may = Integer.valueOf(MAY).equals(turning);

        if (many)
        {
            window.name.setText(window.namesOf(window.several));
            window.name.setCaretPosition(0);
        }
        else keepTyping(window.name, nameInStore(window.tile));

        StationPreset lit = window.agreed(each -> StationPreset.matching(session, each));

        for (Map.Entry<StationPreset, JToggleButton> each : window.presets.entrySet())
        {
            each.getValue().setSelected(each.getKey() == lit);
            each.getValue().setEnabled(!readOnly);
        }

        window.closedLine.setVisible(Boolean.FALSE.equals(stopping) && Boolean.FALSE.equals(through));

        window.stops.setSelected(Boolean.TRUE.equals(stopping));
        window.stops.setEnabled(!readOnly);
        window.stopsMixed.setVisible(stopping == null);
        fly("stops", stopping == null ? mixedTip() : StationFlyovers.stops(stopping));

        window.runsThrough.setSelected(Boolean.TRUE.equals(through));
        window.runsThrough.setEnabled(!readOnly);
        window.throughMixed.setVisible(through == null);
        fly("runsThrough", stopping == null || through == null || turning == null ? mixedTip()
            : StationFlyovers.through(boxes, must));

        Boolean autonomy = window.agreed(session.stations()::isAutoDestination);

        window.fullAutonomy.setSelected(Boolean.TRUE.equals(autonomy));
        window.autoMixed.setVisible(autonomy == null);
        fly("fullAutonomy", autonomy == null ? mixedTip() : StationFlyovers.fullAutonomy(autonomy));

        showTyped(window.maxLength);

        Integer length = window.agreed(each -> window.editor.number(each, "maxTrainLength", 0));

        fly("maxLength", length == null ? mixedTip(LENGTH_BLANK) : StationFlyovers.maxLength(length));

        if (!many)
        {
            fillArrivals(boxes.stops && !readOnly);

            fillGuard(window.exitGuard, window.exitGuardReset, "exitGuard", session.guards().getGuards(window.tile, false), true);
            fillGuard(window.entryGuard, window.entryGuardReset, "entryGuard", session.guards().getGuards(window.tile, true), false);
            // Both at the wider, so several or long signals still line up (OB-601)
            int wide = Math.max(window.exitGuard.getPreferredSize().width, window.entryGuard.getPreferredSize().width);
            for (JLabel shown : new JLabel[] {window.exitGuard, window.entryGuard})
            {
                shown.setPreferredSize(new Dimension(wide, shown.getPreferredSize().height));
                shown.revalidate();
            }

            fillHome();

            fillDepart(!readOnly && (boxes.stops || boxes.runsThrough));
        }

        if (turning == null) clearOneOf(window.turnNever);

        window.turnNever.setSelected(Integer.valueOf(NEVER).equals(turning));
        window.turnMay.setSelected(may);
        window.turnMust.setSelected(must);
        window.turnMixed.setVisible(turning == null);
        fly("turning", turning == null ? mixedTip() : StationFlyovers.turning(may, must));

        showTyped(window.priority);

        Integer rank = window.agreed(each -> window.editor.number(each, "priority", 0));

        fly("priority", rank == null ? mixedTip(PRIORITY_BLANK) : StationFlyovers.priority(rank));

        showTyped(window.speed);

        Integer pace = window.agreed(session.stations()::getSpeedPercent);

        fly("speed", pace == null ? mixedTip() : StationFlyovers.speed(pace));

        // Squares agree only where their whole grids per side do (FR-260); a grid they share has no one radio, and its
        // (i) says it is set per side
        Object allowed = window.agreed(session.stations()::trainsRule);
        WhichTrains which = allowed instanceof WhichTrains ? (WhichTrains) allowed : null;
        Integer listed = window.agreed(each -> session.stations().getTrainList(each).size());
        // Lists per side keep the box ticked until the user unticks it, though a cell edit makes them agree again
        if (!many && session.stations().hasTrainsBySide(window.tile)) window.perSideAsked = true;
        boolean bySide = !many && window.perSideAsked;

        if (which == null) clearOneOf(window.whichAll);

        window.whichAll.setSelected(which == WhichTrains.ALL);
        window.whichBlack.setSelected(which == WhichTrains.BLACKLIST);
        window.whichWhite.setSelected(which == WhichTrains.WHITELIST);
        window.whichMixed.setVisible(allowed == null);
        window.whichPerSide.setSelected(bySide);
        fly("which", bySide || allowed instanceof Map ? StationFlyovers.whichBySide(session.getStore().isStation(window.tile))
            : which == null || listed == null ? mixedTip()
            : StationFlyovers.whichTrains(which, listed, StationFlyovers.keptOut(session, window.targets())));

        if (bySide) fillSides(!readOnly && Boolean.TRUE.equals(stopping), !readOnly && Boolean.TRUE.equals(through));
        String blockers = many ? null : window.namesOf(session.getStore().getBlockingPoints(window.tile));

        if (!many)
        {
            window.unavailable.setText(blockers == null ? noneShown : blockers);
            window.unavailableReset.setVisible(blockers != null);
            fly("unavailable", StationFlyovers.unavailable(blockers));
        }

        // A * while a setting under Advanced is not its default, a mixed one included (FR-226)
        boolean altered = !Integer.valueOf(0).equals(rank) || !Integer.valueOf(100).equals(pace) || which != WhichTrains.ALL
            || blockers != null;

        window.advanced.setText(I18n.t("autosetup.ui.stationSectionAdvanced") + (altered ? " *" : ""));
        window.advanced.setToolTipText(altered ? TooltipText.wrapped(I18n.t("autosetup.ui.stationAdvancedSet")) : null);

        enable(stopSection, Boolean.TRUE.equals(stopping) && !readOnly);
        enable(throughSection, !readOnly && Boolean.TRUE.equals(window.agreed(each ->
            StationBoxes.of(session, each).stops || StationBoxes.of(session, each).runsThrough)));
        enable(otherControls, !readOnly);

        // Several have no one name to change
        if (many) window.name.setEditable(false);

        // A field grayed by a section still shows its value
        window.whichChoose.setEnabled(!readOnly && which != WhichTrains.ALL);
        window.whichReset.setVisible(which != null && which != WhichTrains.ALL);
        window.whichPerSide.setEnabled(!readOnly);

        showForHowMany(many);
        window.showWhich();

        if (many)
        {
            // No matrix to wait for, and an answer still coming for one square is dropped
            window.matrixPainted = window.matrixAsked.incrementAndGet();

            return;
        }

        window.trainTab.fill(readOnly);

        window.picture.show(session, window.tile, window.editor.parentWindow(), window.pictureDoors);

        window.askTheRailway();
    }

    /** Shows the rows one station has, or the line that says several are set. */
    private void showForHowMany(boolean many)
    {
        window.severalLine.setVisible(many);
        window.rightColumn.setVisible(!many);

        window.middle.setBorder(many ? CONTENT_MARGIN : BorderFactory.createEmptyBorder());

        if (many && window.columns.getParent() != window.middle)
        {
            window.middle.removeAll();
            window.middle.add(window.columns, BorderLayout.CENTER);
        }
        else if (!many && window.columns.getParent() != window.settingsTab)
        {
            window.settingsTab.add(window.columns, BorderLayout.CENTER);
            window.middle.removeAll();
            window.middle.add(window.tabs, BorderLayout.CENTER);
        }

        window.trainTab.settings.setVisible(!many && window.tabs.getSelectedComponent() == window.trainTab);

        // Several keep the form's width: their presets stand over it
        JPanel presetsGo = many ? window.leftColumn : window.rightColumn;

        if (window.presetsPanel.getParent() != presetsGo) presetsGo.add(window.presetsPanel, BorderLayout.NORTH);

        for (JComponent part : nameRow) part.setVisible(!many);

        for (JComponent part : window.perStation) part.setVisible(!many && (window.advancedOpen || !window.advancedRows.contains(part)));
    }

    /** Leaves none of a row's radios chosen, which a group allows only by being told. */
    private static void clearOneOf(JRadioButton any)
    {
        ((javax.swing.DefaultButtonModel) any.getModel()).getGroup().clearSelection();
    }

    /** A value read from the setup, except over a field showing a refusal, which keeps what was typed. */
    private void keepTyping(JTextField part, String stored)
    {
        if (!window.problems.get(part).isVisible()) TypedText.showAsIs(part, stored);
    }

    private static void enable(List<JComponent> parts, boolean on)
    {
        for (JComponent part : parts)
        {
            part.setEnabled(on);

            if (part instanceof JTextField) ((JTextField) part).setEditable(on);
        }
    }

    private void fillArrivals(boolean live)
    {
        AutonomySession session = window.editor.session;

        List<TilePorts.Side> ways = session.stations().arrivalSides(window.tile);
        Set<TilePorts.Side> barred = session.stations().getBarredArrivals(window.tile);

        // The boxes stay while the sides do: one rebuilt under a press would never see its release (OB-436)
        boolean same = !ways.isEmpty() && ways.equals(arriveSides);

        if (!same)
        {
            window.arrivals.removeAll();
            window.arriveBoxes.clear();
        }

        arriveSides = new ArrayList<>(ways);

        List<String> open = new ArrayList<>();
        List<String> all = new ArrayList<>();

        for (final TilePorts.Side side : ways)
        {
            String sideName = I18n.t("autosetup.ui.side" + side.name());

            all.add(sideName);

            if (!barred.contains(side)) open.add(sideName);

            JCheckBox allow = same ? window.arriveBoxes.get(side) : arriveBox(side, sideName);

            allow.setSelected(!barred.contains(side));

            // The last way in cannot be shut: unticking one at a time is the same as barring a single-sided station.  A
            // closed one can always be opened (OB-730)
            allow.setEnabled(live && (barred.contains(side) || ways.size() > 1
                && session.checks().arrivalsCanBeClosed(window.tile, Collections.singleton(side))));

            allow.setToolTipText(ways.size() != 1 || barred.contains(side) ? null : TooltipText.wrapped(I18n.f("autosetup.ui.hintOneWayIn", sideName)));

            if (same) continue;

            window.arrivals.add(allow);
            window.arriveBoxes.put(side, allow);
        }

        // No track leads a train onto the square: no side to show, so the row says none and its (i) says why
        if (ways.isEmpty())
        {
            JLabel none = value("station.arriveNone");

            none.setText(I18n.t("autosetup.ui.labelNone"));
            none.setEnabled(live);
            window.arrivals.add(none);
        }

        fly("arrivals", StationFlyovers.arrivals(open, all));

        window.arrivals.revalidate();
    }

    private JCheckBox arriveBox(final TilePorts.Side side, String sideName)
    {
        final JCheckBox allow = new JCheckBox(I18n.f("autosetup.ui.stationArriveFrom", sideName));

        allow.setName("station.arrive." + side.name());
        allow.setFont(new Font("Segoe UI", Font.PLAIN, 14));

        allow.addActionListener(e ->
        {
            if (!window.reading) window.act(() -> { window.editor.setArrivalAllowed(window.tile, side, allow.isSelected()); return true; });
        });

        return allow;
    }

    private void fillGuard(JLabel shown, JButton reset, String markName, List<AutonomyCompanionStore.GuardSignal> signals,
        boolean exit)
    {
        String addresses = signals.isEmpty() ? null : window.editor.signalAddresses(signals);
        List<String> rows = new ArrayList<>();
        for (AutonomyCompanionStore.GuardSignal one : signals) rows.add(window.editor.signalPairing.describe(one, window.tile));
        shown.setText(addresses == null ? noneShown : addresses);
        // At the widest one address or None, so both rows' pencils and Xs line up (OB-601)
        shown.setPreferredSize(null);
        Dimension wide = shown.getPreferredSize();
        for (String each : new String[] {GUARD_WIDEST, noneShown})
        {
            wide.width = Math.max(wide.width, shown.getFontMetrics(shown.getFont()).stringWidth(each)
                + shown.getInsets().left + shown.getInsets().right);
        }
        shown.setPreferredSize(wide);
        // Where each is, on every page or none (FR-326)
        shown.setToolTipText(rows.isEmpty() ? null : String.join("; ", rows));
        reset.setVisible(addresses != null);
        fly(markName, exit ? StationFlyovers.exitGuard(addresses) : StationFlyovers.entryGuard(addresses));
    }

    private void fillHome()
    {
        String current = window.editor.session.stations().getHome(window.tile);

        List<String> names = AutonomyEditorPanel.homeChoices(I18n.t("autosetup.ui.labelNone"), window.editor.placedLocomotives(), current);
        Set<String> offered = new LinkedHashSet<>(names.subList(1, names.size()));
        offered.addAll(window.editor.allLocomotives());
        window.homeOffered = new ArrayList<>(offered);
        window.endWithAnother(names, window.homeOffered);

        window.home.setModel(new DefaultComboBoxModel<>(names.toArray(new String[0])));
        window.home.setSelectedItem(current == null ? names.get(0) : current);
    }

    private void fillDepart(boolean live)
    {
        AutonomySession session = window.editor.session;

        Map<RouteId, TilePorts.Route> routes = session.directions().getRoutes(window.tile);

        // The lists stay while the roads do, as the arrival boxes (OB-436); a run starting or ending builds them again,
        // dropping a choice stepped to but not made
        List<Object> shape = new ArrayList<>(Collections.singleton(live));

        for (Map.Entry<RouteId, TilePorts.Route> entry : routes.entrySet())
        {
            shape.add(entry.getKey());
            shape.add(String.valueOf(entry.getValue().getA()) + entry.getValue().getB());
        }

        boolean same = shape.equals(departShape);

        departShape = shape;

        if (!same)
        {
            window.depart.removeAll();
            window.departChoices.clear();
            window.departAnswers.clear();
        }

        boolean carries = session.directions().canCarryDirection(window.tile);

        // Where the track on one side runs out, trains can only leave the other way (OB-472)
        TilePorts.Side end = session.directions().deadEndSide(window.tile);

        int y = 0;

        String said = null, why = null;

        for (final Map.Entry<RouteId, TilePorts.Route> entry : routes.entrySet())
        {
            final TilePorts.Route route = entry.getValue();

            final List<Direction> answers = new ArrayList<>();
            final List<String> labels = new ArrayList<>();

            if (TileGraph.directionIsPossible(Direction.BOTH, route))
            {
                answers.add(Direction.BOTH);
                labels.add(I18n.t("autosetup.ui.menuRouteBoth"));
            }

            if (TileGraph.directionIsPossible(Direction.TOWARD_A, route))
            {
                answers.add(Direction.TOWARD_A);
                labels.add(I18n.f("autosetup.ui.menuRouteToward", AutonomyEditorPanel.compass(route.getA())));
            }

            if (TileGraph.directionIsPossible(Direction.TOWARD_B, route))
            {
                answers.add(Direction.TOWARD_B);
                labels.add(I18n.f("autosetup.ui.menuRouteToward", AutonomyEditorPanel.compass(route.getB())));
            }

            Direction current = TileGraph.inForce(session.directions().directionAsDrawn(window.tile, entry.getKey()), route);

            Direction forced = session.directions().departForced(window.tile, entry.getKey());

            if (forced != null)
            {
                current = forced;
                why = I18n.f("autosetup.ui.flyDepartForced", I18n.t("autosetup.ui.side" + end.name()));
            }

            final JComboBox<String> choice = same ? window.departChoices.get(entry.getKey())
                : window.new Choice(at -> window.actAlone(() -> window.editor.annotations.setRunDirection(window.tile, entry.getKey(), answers.get(at), false)),
                    labels.toArray(new String[0]));

            choice.setName("station.depart." + y);
            choice.setEnabled(live && carries && forced == null);

            // Closed, from an older version, shows as no pick: the list only offers ways to leave (D144)
            choice.setSelectedIndex(answers.indexOf(current));

            if (said == null && current != Direction.NONE) said = String.valueOf(choice.getSelectedItem());

            if (same) { y++; continue; }

            GridBagConstraints c = at(0, y++);

            c.weightx = 1;
            c.insets = new Insets(0, 0, 0, 0);

            window.depart.add(choice, c);

            window.departChoices.put(entry.getKey(), choice);
            window.departAnswers.put(entry.getKey(), answers);
        }

        fly("depart", StationFlyovers.depart(said == null ? I18n.t("autosetup.ui.labelNone") : said, why));
        window.departWhy = why;

        window.depart.revalidate();
    }

    /** A row per side trains arrive from under each heading: stopping under the first, running through the second (FR-263). */
    private void fillSides(boolean stopLive, boolean throughLive)
    {
        List<TilePorts.Side> sides = window.editor.session.stations().arrivalSides(window.tile);
        // The rows stay while the sides do, as the arrival boxes (OB-436)
        if (!sides.equals(sideRowsFor))
        {
            for (JComponent part : window.sideRows) window.form.remove(part);
            window.sideRows.clear();
            sideCells = new ArrayList<>();
            for (int i = 0; i < sides.size(); i++)
            {
                sideRow(sides.get(i), false, stopSidesAt + i);
                sideRow(sides.get(i), true, throughSidesAt + i);
            }
            sideRowsFor = new ArrayList<>(sides);
            window.form.revalidate();
        }
        for (java.util.function.BiConsumer<Boolean, Boolean> cell : sideCells) cell.accept(stopLive, throughLive);
    }

    /** A side's list: its label, the choice, the pencil, then its names in the room left. */
    private void sideRow(TilePorts.Side side, boolean through, int y)
    {
        String part = "station.which." + side.name() + (through ? ".through" : ".stop");
        JLabel label = UiStyle.blackLabel(I18n.f("autosetup.ui.stationWhichFrom", I18n.t("autosetup.ui.side" + side.name())));
        Choice choice = window.new Choice(at -> window.pressCell(side, through, WhichTrains.values()[at]),
            I18n.t("autosetup.ui.stationWhichAll"), I18n.t("autosetup.ui.stationWhichBlack"),
            I18n.t("autosetup.ui.stationWhichWhite"));
        JButton pencil = window.flat(part + ".choose", "autosetup.ui.stationChoose");
        JLabel names = value(part + ".names");
        JLabel mark = InfoMark.label(I18n.t(through ? "autosetup.ui.stationWhichSideThroughTip"
            : "autosetup.ui.stationWhichSideStopTip"));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JPanel cell = new JPanel(new BorderLayout(8, 0));
        label.setName(part + ".label");
        choice.setName(part);
        pencil.addActionListener(e ->
        {
            WhichTrains now = window.editor.session.stations().getWhichTrains(window.tile, side, through);
            window.act(() -> window.editor.prompts.promptTrainList(window.tile, side, through, now));
        });
        controls.add(choice);
        controls.add(Box.createHorizontalStrut(4));
        controls.add(pencil);
        cell.add(controls, BorderLayout.WEST);
        cell.add(names, BorderLayout.CENTER);
        formRow(window.form, y, label, mark, cell, 2);
        indent(label);
        window.sideRows.add(label);
        window.sideRows.add(mark);
        window.sideRows.add(cell);
        sideCells.add((stopLive, throughLive) ->
        {
            // A side trains cannot arrive from grays its stop row, list kept; its run-through list still applies (FR-291)
            boolean shut = !through && window.editor.session.stations().getBarredArrivals(window.tile).contains(side);
            boolean live = (through ? throughLive : stopLive) && !shut;
            String why = shut ? TooltipText.wrapped(I18n.f("autosetup.ui.stationWhichSideShut",
                I18n.t("autosetup.ui.side" + side.name()), I18n.t("autosetup.ui.menuArrivalsGroup"))) : null;
            label.setToolTipText(why);
            choice.setToolTipText(why);
            WhichTrains which = window.editor.session.stations().getWhichTrains(window.tile, side, through);
            List<String> listed = window.editor.session.stations().getTrainList(window.tile, side, through);
            String said = which == WhichTrains.ALL ? "" : listed.isEmpty() ? noneShown : String.join(", ", listed);
            choice.setSelectedIndex(which.ordinal());
            choice.setEnabled(live);
            pencil.setEnabled(live && which != WhichTrains.ALL);
            label.setEnabled(live);
            names.setEnabled(live);
            names.setText(said);
            names.setToolTipText(said.isEmpty() ? null : said);
        });
    }
}
