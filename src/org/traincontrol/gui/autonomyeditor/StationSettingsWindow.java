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
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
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
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.StandingRules;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.StationBoxes;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.TypedText;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.widgets.TabIcons;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

/**
 * The Station Settings window (FR-111, FR-176): every setting of one sensor square, beside what they allow.  Its matrix
 * asks the railway off the event thread (OB-192).  About several squares picked together (FR-052) it has no matrix,
 * picture or per-station rows; a field they disagree on wears a warning triangle and is left alone, and a change goes to each
 * square through the door it takes for one.
 */
public final class StationSettingsWindow extends StationWindowBase
{
    private static final Color GRAY_ICON = new Color(170, 170, 170);
    private static final Font REGULAR = new Font("Segoe UI", Font.PLAIN, 14);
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

    /** The squares picked together, or empty for one; `tile` is the first of them. */
    private List<TileKey> several = Collections.emptyList();

    private final JPanel form = new JPanel(new GridBagLayout());
    private int row;
    /** Rows from the first heading down are a heading's rows; Trains can pass through has rows only per side. */
    private boolean underHeading;
    /** A pencil from the track diagram has put the editor on its way. */
    boolean handedOver;
    private JSeparator throughLine;

    /** The form's width once locked, for a line across it. */
    private int formWidth;

    private final JLabel severalLine = new RoomyLabel();

    private final JLabel stopsMixed = mixedLabel("station.stopsMixed");
    private final JLabel throughMixed = mixedLabel("station.runsThroughMixed");
    private final JLabel autoMixed = mixedLabel("station.fullAutonomyMixed");
    private final JLabel turnMixed = mixedLabel("station.turningMixed");
    private final JLabel whichMixed = mixedLabel("station.whichMixed");

    /** The rows that are about one station alone, left out for several: its ways, signals, home and blockers. */
    private final List<JComponent> perStation = new ArrayList<>();

    /** The form's column, and the right one: the presets over the matrix and picture.  Several have no right column. */
    private final JPanel leftColumn = new JPanel(new BorderLayout(0, 12));
    private final JPanel rightColumn = new JPanel(new BorderLayout(0, 12));

    /** The presets' heading and buttons: at the top of the right column for one station, over the form for several. */
    private final JPanel presetsPanel = new JPanel(new BorderLayout(0, 6));

    /** Both columns: the Settings tab for one station, the whole window for several, which have no Train tab (FR-195). */
    private final JPanel columns = new JPanel(new BorderLayout(14, 0));
    private final JPanel settingsTab = new JPanel(new BorderLayout());
    private final TrainTab trainTab = new TrainTab(this);
    private final JTabbedPane tabs = new JTabbedPane();
    private final JPanel middle = new JPanel(new BorderLayout());

    /** How many stations the banner names before saying how many more. */
    private static final int NAMED = 4;

    /** Where the reason at the top wraps, with the side column and without. */
    private int stripWide;
    private int stripNarrow;

    /** Whether the last pack was for several squares; the width is kept only while that stays so. */
    private Boolean packedSeveral;
    /** The width the window fitted at, the least a drag may leave it, so the form is never cut (D400). */
    private volatile int leastWidth;

    /** Each row's (i), by the row's name, whose flyover follows the value. */
    private final Map<String, JLabel> marks = new LinkedHashMap<>();

    private final JTextField name = field("station.name", 16);

    /** The Name row's label and field, left out for several stations. */
    private final List<JComponent> nameRow = new ArrayList<>();

    private final Map<StationPreset, JToggleButton> presets = new EnumMap<>(StationPreset.class);

    private final JLabel closedLine = new RoomyLabel();

    private final JCheckBox stops = sectionBox("station.stops", "autosetup.ui.stationSectionStop");
    private final JCheckBox fullAutonomy = box("station.fullAutonomy", "autosetup.ui.stationMayChoose");
    private final JTextField maxLength = styled(new JTextField(TypedText.digitsOnlyDocument(
        I18n.t(EditorPrompts.ANY), I18n.root(EditorPrompts.ANY)), null, 5), "station.maxLength", REGULAR);
    private final JPanel arrivals = new RoomyPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    private final JLabel exitGuard = setting("station.exitGuard");
    private final JLabel entryGuard = setting("station.entryGuard");

    /** The X beside each pencil, shown while its choice is not the default (FR-263). */
    private final JButton exitGuardReset = cross("station.exitGuardReset"), entryGuardReset = cross("station.entryGuardReset"),
        whichReset = cross("station.whichReset"), unavailableReset = cross("station.unavailableReset");
    private final String noneShown = I18n.t("autosetup.ui.labelNone");
    /** What Home's Another Locomotive... offers: the list's trains and the rest of the roster (FR-338). */
    private List<String> homeOffered = Collections.emptyList();
    private final Choice home = new Choice(at -> pressHome())
    {
        @Override
        public Dimension getMaximumSize()
        {
            return getPreferredSize();
        }

        @Override
        public Dimension getMinimumSize()
        {
            return noWidth(super.getMinimumSize());
        }
    };

    private final JCheckBox runsThrough = sectionBox("station.runsThrough", "autosetup.ui.stationSectionThrough");
    private final JPanel depart = new RoomyPanel(new GridBagLayout());
    private final JRadioButton turnNever = radio("station.turnNever", "autosetup.ui.stationTurnNever");
    private final JRadioButton turnMay = radio("station.turnMay", "autosetup.ui.stationTurnMay");
    private final JRadioButton turnMust = radio("station.turnMust", "autosetup.ui.stationTurnMust");

    private final JButton advanced = new JButton(I18n.t("autosetup.ui.stationSectionAdvanced"));
    private boolean advancedOpen;
    private final List<JComponent> advancedRows = new ArrayList<>();

    private final JTextField priority = field("station.priority", 5);
    private final JTextField speed = field("station.speed", 5);
    private final JRadioButton whichAll = radio("station.whichAll", "autosetup.ui.stationWhichAll");
    private final JRadioButton whichBlack = radio("station.whichBlack", "autosetup.ui.stationWhichBlack");
    private final JRadioButton whichWhite = radio("station.whichWhite", "autosetup.ui.stationWhichWhite");
    private final JButton whichChoose = flat("station.whichChoose", "autosetup.ui.stationChoose");
    private final JCheckBox whichPerSide = box("station.whichPerSide", "autosetup.ui.stationWhichPerSide");
    private final JLabel whichSides = styled(new JLabel(I18n.t("autosetup.ui.stationWhichSetPerSide")), "station.whichSides",
        REGULAR);
    private final JButton whichSidesReset = cross("station.whichSidesReset");
    /** Allowed trains' one row: its radios and pencil, or while set per side, the line saying so with its X (FR-263). */
    private JPanel whichRow;
    private JPanel whichChooseRoom;
    private JPanel whichSidesLine;
    private final JPanel whichButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    /** Different per side is ticked: by the user, or by a setup with lists per side; it writes nothing alone. */
    volatile boolean perSideAsked;
    /** The form rows kept for the lists per side under each heading, the sides they were built for, and their refills. */
    private volatile int stopSidesAt;
    private volatile int throughSidesAt;
    private transient List<TilePorts.Side> sideRowsFor;
    private final List<JComponent> sideRows = new ArrayList<>();
    private transient List<java.util.function.BiConsumer<Boolean, Boolean>> sideCells;
    private final JLabel unavailable = setting("station.unavailable");

    /** Every label and control of the stop section, and those May Depart and Changing Direction gray with. */
    private final List<JComponent> stopSection = new ArrayList<>();
    private final List<JComponent> throughSection = new ArrayList<>();
    private final List<JComponent> otherControls = new ArrayList<>();

    /** Information for's pencil and X (FR-325). */
    private final JButton trainsFor = flat("station.trainsForPick", "autosetup.ui.stationInfoPick");
    private final JButton trainsForBack = cross("station.trainsForBack");

    private final StationMatrixPanel matrix = new StationMatrixPanel(trainsFor, trainsForBack);

    private final StationPicture picture = new StationPicture();

    /** How wide what is under a control, and a line across the whole form, may be. */
    private int controlWidth;

    /** Numbers each matrix question, so only the latest paints; a change of mind on a worker is dropped. */
    private final AtomicLong matrixAsked = new AtomicLong();
    private volatile long matrixPainted;

    StationSettingsWindow(AutonomyEditorPanel editor, Window owner)
    {
        super(editor, owner);
        form.setName("station.form");

        trainsForBack.setToolTipText(I18n.t("autosetup.ui.stationInfoBack"));
        trainsFor.addActionListener(e -> pickTrains());
        trainsForBack.addActionListener(e -> trainsFor(new ArrayList<>()));
        buildForm();

        lockTheWidth();

        JPanel formTop = new JPanel(new BorderLayout());

        formTop.add(form, BorderLayout.NORTH);
        leftColumn.add(formTop, BorderLayout.CENTER);

        columns.add(leftColumn, BorderLayout.CENTER);

        // As tall as it asks even at the window's smallest, so the picture is never cut
        JPanel right = neverShorter(new BorderLayout(0, 12));
        right.add(matrix, BorderLayout.NORTH);
        right.add(picture, BorderLayout.CENTER);
        right.add(matrix.notices(), BorderLayout.SOUTH);

        JPanel sideColumn = new JPanel(new BorderLayout());

        sideColumn.add(right, BorderLayout.NORTH);

        // The room a taller picture or longer notices would take, under everything, so the window keeps its height on a
        // re-aim or a notice (MT-961); none at its least, or the least height passes the height it asks
        sideColumn.add(new JPanel(new BorderLayout())
        {
            @Override
            public Dimension getPreferredSize()
            {
                return new Dimension(0, Math.max(0, picture.spareHeight() - matrix.noticesOverflow()));
            }
        }, BorderLayout.CENTER);

        rightColumn.add(presetsPanel, BorderLayout.NORTH);
        rightColumn.add(sideColumn, BorderLayout.CENTER);

        columns.add(rightColumn, BorderLayout.EAST);

        settingsTab.setBorder(CONTENT_MARGIN);

        tabs.setName("station.tabs");
        tabs.putClientProperty("JTabbedPane.tabWidthMode", "preferred");
        // Icons drawn as Locomotive Settings' tabs are
        tabs.addTab(I18n.t("autosetup.ui.stationTabSettings"), TabIcons.station(), settingsTab);
        tabs.addTab(I18n.t("autosetup.ui.stationTabTrain"), TabIcons.locomotive(), trainTab);
        tabs.addChangeListener(e -> trainTab.settings.setVisible(tabs.getSelectedComponent() == trainTab));

        trainTab.settings.setVisible(false);

        // Locomotive Settings... sits on Done Editing's row, at the bottom left; its height is kept on the Settings tab
        // too, so Done Editing does not move between the tabs (OB-479)
        JPanel footer = assemble(middle);

        footer.add(trainTab.settings, BorderLayout.WEST);
        footer.add(Box.createVerticalStrut(trainTab.settings.getPreferredSize().height), BorderLayout.CENTER);

        int formOnly = form.getPreferredSize().width + 2 * PAD - 24;
        int presetsWidth = presetsPanel.getPreferredSize().width;

        stripNarrow = wrapWithin(Math.max(formOnly, presetsWidth + 2 * PAD - 24));
        stripWide = wrapWithin(formOnly + 14 + Math.max(presetsWidth, matrix.getPreferredSize().width));
        stripWrapsAt = stripWide;

        showAdvanced(false);
    }

    /**
     * Points the window at these squares: one is that station's window, several are set together (FR-052).  What was
     * being typed applies to the squares it was typed for, never to the next ones.
     */
    void aimAt(List<TileKey> squares)
    {
        commitFields();

        List<TileKey> before = tile == null ? Collections.<TileKey>emptyList() : new ArrayList<>(targets());

        several = squares.size() > 1 ? new ArrayList<>(squares) : Collections.<TileKey>emptyList();

        stripWrapsAt = isSeveral() ? stripNarrow : stripWide;

        // A refusal, and the text it kept, belong to the squares it was typed for (OB-415)
        if (!before.equals(squares))
        {
            perSideAsked = false;
            for (JTextField part : problems.keySet()) showProblem(part, null);

            sayOnTheStrip(null);
        }

        boolean was = reading;

        reading = true;

        try
        {
            aim(squares.get(0));
        }
        finally
        {
            reading = was;
        }
    }

    /** @return whether the window is about several squares */
    boolean isSeveral()
    {
        return !several.isEmpty();
    }

    /** The squares a change goes to. */
    private List<TileKey> targets()
    {
        return isSeveral() ? several : Collections.singletonList(tile);
    }

    /** The value every square has, or null where they differ. */
    private <T> T agreed(Function<TileKey, T> read)
    {
        T first = read.apply(tile);

        for (TileKey each : targets())
        {
            if (!Objects.equals(first, read.apply(each))) return null;
        }

        return first;
    }

    /** `actOnEach` for a change every square takes. */
    private void actOnEach(Predicate<TileKey> door)
    {
        actOnEach(each -> true, door);
    }

    /**
     * A press for every square, in one gesture: each through the door one square's press takes, those `needs` passes
     * over left as they are.  A door answering false was refused or canceled, which stops the rest; where some had
     * changed, the strip says how many.
     */
    private boolean actOnEach(Predicate<TileKey> needs, Predicate<TileKey> door)
    {
        return actOnEach(needs, door, true);
    }

    /** `actOnEach`, with `act`'s `putBack`; false where a door stopped the rest. */
    private boolean actOnEach(Predicate<TileKey> needs, Predicate<TileKey> door, boolean putBack)
    {
        final List<TileKey> squares = new ArrayList<>(targets());
        final int[] changed = {0};
        final boolean[] stopped = {false};

        sayOnTheStrip(null);

        act(() ->
        {
            editor.oneOfSeveral = squares.size() > 1;

            try
            {
                for (TileKey each : squares)
                {
                    if (!needs.test(each)) continue;

                    if (!door.test(each))
                    {
                        stopped[0] = true;

                        break;
                    }

                    changed[0]++;
                }
            }
            finally
            {
                editor.oneOfSeveral = false;
            }

            return changed[0] > 0;
        }, putBack);

        if (stopped[0] && changed[0] > 0 && squares.size() > 1)
        {
            sayOnTheStrip(I18n.f("autosetup.ui.stationPartlyChanged", changed[0], squares.size()));
        }
        return !stopped[0];
    }

    /**
     * Sizes the form once, for its widest state in this language and scale: Advanced open.  Whatever varies after this is
     * built to take the room it is given (`RoomyLabel`), so no edit moves the window's width.
     */
    private void lockTheWidth()
    {
        for (JComponent part : advancedRows) part.setVisible(true);

        // Room for the triangle of stations that differ, or it wraps out of sight
        whichMixed.setVisible(true);
        form.setSize(form.getPreferredSize());
        form.doLayout();

        GridBagLayout layout = (GridBagLayout) form.getLayout();

        int[] columns = layout.getLayoutDimensions()[0];

        layout.columnWidths = columns;

        controlWidth = columns[2] + columns[3];

        int whole = 0;
        for (int each : columns) whole += each;
        formWidth = whole;

        closedLine.setText(TooltipText.wrappedAt(I18n.t("autosetup.ui.stationNothingCanPass"), wrapWithin(whole - 8)));
    }

    /**
     * Keeps the width the window has while it is open, whatever it is asked to fit; only the height follows.  Going from
     * one square to several or back fits the width again, as the side column comes or goes.
     */
    @Override
    public void pack()
    {
        int kept = isVisible() && Boolean.valueOf(isSeveral()).equals(packedSeveral) ? getWidth() : 0;

        // A stale least size would hold the window taller or wider than it now asks
        if (kept == 0) leastWidth = 0;
        holdTheHeight(AutonomyEditorPanel.screenOf(this));
        super.pack();
        packedSeveral = isSeveral();
        if (kept > 0) setSize(kept, getHeight());
        else
        {
            leastWidth = getWidth();
            holdTheHeight(AutonomyEditorPanel.screenOf(this));
        }
    }

    /** Re-measured on every layout, so the least height follows whatever comes or goes. */
    @Override
    protected javax.swing.JRootPane createRootPane()
    {
        javax.swing.JRootPane pane = new javax.swing.JRootPane()
        {
            @Override
            public void doLayout()
            {
                super.doLayout();
                holdTheHeight(AutonomyEditorPanel.screenOf(StationSettingsWindow.this));
            }
        };
        pane.setOpaque(true);
        return pane;
    }

    /** A drag stops at the least width and the layout's least height, so nothing is cut, but `usable` caps both (D262). */
    void holdTheHeight(java.awt.Rectangle usable)
    {
        Dimension least = new Dimension(Math.min(leastWidth, usable.width),
            Math.min(getLayout().minimumLayoutSize(this).height, usable.height));
        if (!isMinimumSizeSet() || !getMinimumSize().equals(least)) setMinimumSize(least);
    }

    /** A picked square that has gone (its page left out, say) is dropped from the picks; the window goes with the last. */
    @Override
    boolean stillAbout()
    {
        List<TileKey> left = new ArrayList<>();

        for (TileKey each : targets())
        {
            if (editor.stationWindows.stillAbout(each)) left.add(each);
        }

        if (left.size() == targets().size()) return true;

        if (!isSeveral() || left.isEmpty())
        {
            editor.keepOnlyTheseStationPicks(left);
            return false;
        }

        several = left.size() > 1 ? left : Collections.<TileKey>emptyList();
        tile = left.get(0);

        editor.keepOnlyTheseStationPicks(left);

        return true;
    }

    @Override
    void watched()
    {
        int before = targets().size();

        super.watched();

        if (tile != null && targets().size() != before) reload();
        else if (tile != null && !isSeveral() && trainTab.stale())
        {
            // A train moved on the railway: the Train tab alone, so nothing being typed on the other is read over
            reading = true;

            try
            {
                trainTab.fill(isReadOnly());
            }
            finally
            {
                reading = false;
            }
        }
    }

    /** Shows the Train tab, or the Settings tab; one station's window has both (FR-195). */
    void showTab(boolean train)
    {
        if (isSeveral()) return;

        tabs.setSelectedComponent(train ? trainTab : settingsTab);

        if (train) trainTab.takeTheKeyboard();
    }

    // ------------------------------------------------------------------------------------------- building the form

    private void buildForm()
    {
        severalLine.setName("station.several");
        severalLine.setFont(REGULAR);
        severalLine.setForeground(Color.BLACK);
        severalLine.setVisible(false);
        wide(severalLine);

        typedRow("autosetup.ui.stationName", null, name, name, otherControls, this::nameInStore, editor::applyName);

        nameRow.addAll(rowsFrom(row - 2));
        nameRow.remove(problems.get(name));

        JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));

        for (StationPreset preset : StationPreset.values())
        {
            JToggleButton button = new org.traincontrol.gui.widgets.PillButton(I18n.t(preset.labelKey));

            button.setName("station.preset." + preset.name());
            button.setToolTipText(TooltipText.wrapped(I18n.t(preset.tipKey)));
            button.addActionListener(e -> pressPreset(preset));

            if (!presets.isEmpty()) strip.add(Box.createHorizontalStrut(4));

            presets.put(preset, button);
            strip.add(button);
        }

        JLabel presetsHeading = UiStyle.heading(I18n.t("autosetup.ui.stationPresets"));

        presetsHeading.setName("station.presetsHeading");
        presetsPanel.add(presetsHeading, BorderLayout.NORTH);
        presetsPanel.add(strip, BorderLayout.CENTER);

        closedLine.setName("station.closedLine");
        closedLine.setFont(REGULAR);
        closedLine.setForeground(new Color(170, 0, 0));
        closedLine.setVisible(false);
        wide(closedLine);

        ActionListener turned = e -> pressTurning();

        turnNever.addActionListener(turned);
        turnMay.addActionListener(turned);
        turnMust.addActionListener(turned);

        JPanel turning = oneOf(throughSection, turnNever, turnMay, turnMust);

        turning.add(turnMixed);
        throughSection.add(turnMixed);

        // Above both sections, as each applies to either
        rowOf("autosetup.ui.stationTurning", "turning", turning, null, throughSection);

        rowOf("autosetup.ui.stationDepart", "depart", depart, null, throughSection);
        perStation.addAll(rowsFrom(row - 1));

        section(stops, mark("stops"), stopsMixed);
        stops.addActionListener(e -> pressBoxes(stops));

        JPanel autonomyRow = leftAligned(fullAutonomy);

        autonomyRow.add(autoMixed);

        rowOf("autosetup.ui.menuAutoDestination", "fullAutonomy", autonomyRow, null, stopSection);
        stopSection.add(fullAutonomy);
        stopSection.add(autoMixed);
        fullAutonomy.addActionListener(e ->
        {
            // Through `act` itself, which the editor's surface rules read as announcing the write
            if (!reading) act(() ->
            {
                for (TileKey each : targets()) editor.session.setAutoDestination(each, fullAutonomy.isSelected());
                return true;
            });
        });

        JSpinner lengthArrows = lengthArrows();

        typedRow("autosetup.ui.stationMaxLength", "maxLength", maxLength, leftAligned(lengthArrows), stopSection,
            each -> EditorPrompts.lengthShown(editor.number(each, "maxTrainLength", 0)),
            (each, typed) -> editor.prompts.applyNumber(each, "maxTrainLength", typed, 0));
        stopSection.add(lengthArrows);
        mixedMarks.get(maxLength).setToolTipText(mixedTip(LENGTH_BLANK));

        rowOf("autosetup.ui.menuArrivalsGroup", "arrivals", arrivals, null, stopSection);
        perStation.addAll(rowsFrom(row - 1));

        guardRow(AutonomyEditorPanel.Guard.EXIT, "exitGuard", exitGuard, exitGuardReset,
            "autosetup.ui.stationExitGuard");
        guardRow(AutonomyEditorPanel.Guard.ENTRY, "entryGuard", entryGuard, entryGuardReset,
            "autosetup.ui.stationEntryGuard");
        // Each X's door is `act`'s own, so the write is announced as every control's is
        exitGuardReset.addActionListener(e -> act(() ->
        {
            if (!asked(I18n.f("autosetup.ui.stationClearExitGuard", exitGuard.getText()))) return false;
            editor.session.setProtectingSignals(tile, Collections.emptyList());
            return true;
        }));
        entryGuardReset.addActionListener(e -> act(() ->
        {
            if (!asked(I18n.f("autosetup.ui.stationClearEntryGuard", entryGuard.getText()))) return false;
            editor.session.setEntrySignals(tile, Collections.emptyList());
            return true;
        }));

        home.setName("station.home");
        rowOf("autosetup.ui.stationHome", "home", fitted(home, null), null, stopSection);
        stopSection.add(home);
        perStation.addAll(rowsFrom(row - 1));
        fly("home", TooltipText.wrapped(I18n.t("autosetup.ui.stationHomeTip")));
        stopSidesAt = row;
        row += TilePorts.Side.values().length;
        throughLine = section(runsThrough, mark("runsThrough"), throughMixed);
        runsThrough.addActionListener(e -> pressBoxes(runsThrough));
        throughSidesAt = row;
        row += TilePorts.Side.values().length;
        advanced.setName("station.advanced");
        advanced.setIcon(RowIcons.arrow(14, false));
        advanced.setFont(UiStyle.LABEL_FONT);
        advanced.setForeground(UiStyle.BLUE);
        advanced.setFocusable(false);

        // A heading that folds, not a button: no band behind it, hovered, pressed or open, and on the labels' left edge
        advanced.setContentAreaFilled(false);
        advanced.setBorderPainted(false);
        advanced.setRolloverEnabled(false);
        advanced.setBorder(BorderFactory.createEmptyBorder());
        advanced.setHorizontalAlignment(JButton.LEFT);
        advanced.addActionListener(e -> showAdvanced(!advancedOpen));

        GridBagConstraints heading = at(0, row++);

        heading.gridwidth = 4;
        heading.insets = new Insets(10, 0, 3, 0);

        form.add(advanced, heading);

        int first = row;

        hairline("station.advancedLine");
        numberRow("autosetup.ui.stationPriority", "priority", priority, otherControls, this::priorityInStore, "priority",
            PRIORITY_BLANK);

        JPanel speedRow = leftAligned(speed);

        speedRow.add(Box.createHorizontalStrut(4));
        speedRow.add(new JLabel("%"));

        typedRow("autosetup.ui.stationSpeed", "speed", speed, speedRow, otherControls,
            each -> String.valueOf(editor.session.getSpeedPercent(each)), (each, typed) -> editor.applyPercent(each, typed));

        whichAll.addActionListener(e -> pressWhich(WhichTrains.ALL));
        whichBlack.addActionListener(e -> pressWhich(WhichTrains.BLACKLIST));
        whichWhite.addActionListener(e -> pressWhich(WhichTrains.WHITELIST));
        whichChoose.addActionListener(e -> pressChoose());

        whichRow = oneOf(otherControls, whichAll, whichBlack, whichWhite);
        whichRow.add(whichMixed);
        otherControls.add(whichMixed);
        whichPerSide.setFocusable(false);
        whichPerSide.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.stationWhichPerSideTip")));
        whichPerSide.addActionListener(e -> pressPerSide());
        // Every side back to one list of All, as a square never set has, writing only what is set; the box unticked
        whichSidesLine = withReset(whichSides, whichSidesReset, otherControls);
        whichSidesReset.addActionListener(e -> act(() ->
        {
            AutonomySession session = editor.session;
            if (!asked(I18n.f("autosetup.ui.stationWhichOneList", editor.describeTile(tile),
                I18n.t("autosetup.ui.stationWhichAll")))) return false;
            if (session.hasTrainsBySide(tile))
            {
                session.setPointProperty(tile, org.traincontrol.automation.Point.TRAINS_BY_SIDE, null);
            }
            if (session.getWhichTrains(tile) != WhichTrains.ALL || !session.getTrainList(tile).isEmpty())
            {
                session.setWhichTrains(tile, WhichTrains.ALL, Collections.emptyList());
            }
            perSideAsked = false;
            return true;
        }));
        whichSidesLine.add(Box.createHorizontalStrut(8));
        whichSidesLine.setVisible(false);
        whichRow.add(whichSidesLine);
        whichChooseRoom = withReset(whichChoose, whichReset, otherControls);
        whichReset.addActionListener(e -> act(() ->
        {
            if (!asked(resetToAll(I18n.t("autosetup.ui.stationWhich"), editor.session.getWhichTrains(tile),
                editor.session.getTrainList(tile)))) return false;
            editor.session.setWhichTrains(tile, WhichTrains.ALL, Collections.emptyList());
            return true;
        }));
        whichButtons.add(Box.createHorizontalStrut(4));
        whichButtons.add(whichChooseRoom);
        whichButtons.add(Box.createHorizontalStrut(4));
        whichButtons.add(whichPerSide);

        whichRow.add(whichButtons);
        rowOf("autosetup.ui.stationWhich", "which", whichRow, null, otherControls);
        // Each station's own list and its lists per side: several are given theirs by the radios, which open an empty one
        perStation.add(whichChooseRoom);
        perStation.add(whichPerSide);

        JButton unavailableChoose = flat("station.unavailableChoose", "autosetup.ui.stationChoose");

        unavailableChoose.addActionListener(e -> pressPencil(() -> editor.prompts.promptBlockingPoints(tile)));

        rowOf("autosetup.ui.stationUnavailable", "unavailable", fitted(unavailable, withReset(unavailableChoose,
            unavailableReset, otherControls)), null, otherControls);
        otherControls.add(unavailable);
        unavailableReset.addActionListener(e -> act(() ->
        {
            if (!asked(I18n.f("autosetup.ui.stationClearUnavailable",
                namesOf(editor.session.getStore().getBlockingPoints(tile), NAMED)))) return false;
            editor.session.getStore().setBlockingPoints(tile, Collections.emptyList());
            return true;
        }));
        perStation.addAll(rowsFrom(row - 1));

        // Everything added since the heading folds with it
        for (JComponent part : rowsFrom(first))
        {
            if (part != advanced) advancedRows.add(part);
        }

        arrivals.setName("station.arrivals");
        depart.setName("station.depart");

        // The keys that do these without the window; the track diagram has none
        if (!editor.menuOnly)
        {
            name.setToolTipText(AutonomyEditorPanel.SHORTCUT_NAME);
            home.setToolTipText(AutonomyEditorPanel.SHORTCUT_HOME);
            maxLength.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipMaxTrainLengthKey")));
        }
    }

    /** A guard's row: its signals, the pencil that pairs them and the X that clears them. */
    private void guardRow(AutonomyEditorPanel.Guard guard, String markName, JLabel shown, JButton x, String labelKey)
    {
        JButton change = flat("station." + markName + "Change", "autosetup.ui.stationChange");
        rowOf(labelKey, markName, fitted(shown, withReset(change, x, stopSection)), null, stopSection);
        stopSection.add(shown);
        perStation.addAll(rowsFrom(row - 1));
        change.addActionListener(e -> pressGuard(guard));
    }

    /** A row's (i), made the first time it is asked for. */
    private JLabel mark(String rowName)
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

        formRow(form, row, label, markName == null ? null : mark(markName), control, button == null ? 2 : 1);
        if (underHeading) indent(label);
        if (button != null) form.add(button, at(3, row));

        section.add(label);
        section.add(control);

        if (button != null) section.add(button);

        row++;
    }

    /** The form's parts from this row down. */
    private List<JComponent> rowsFrom(int first)
    {
        List<JComponent> out = new ArrayList<>();

        for (Component part : form.getComponents())
        {
            if (((GridBagLayout) form.getLayout()).getConstraints(part).gridy >= first) out.add((JComponent) part);
        }

        return out;
    }

    /** A typed whole-number property, blank meaning 0, whose triangle says how to set them all (`blankKey`). */
    private void numberRow(String labelKey, String markName, JTextField part, List<JComponent> section,
        Function<TileKey, String> stored, String property, String blankKey)
    {
        typedRow(labelKey, markName, part, leftAligned(part), section, stored,
            (each, typed) -> editor.prompts.applyNumber(each, property, blankIsZero(typed), 0));

        mixedMarks.get(part).setToolTipText(mixedTip(blankKey));
    }

    /**
     * A row whose field applies on Enter or leaving, with a line under it for a refusal.  `stored` reads a square's
     * value as the field shows it; `door` writes what was typed to a square, answering why not or null.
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

        form.add(problem, c);

        problems.put(part, problem);
        typedDoors.put(part, door);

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

        form.add(box, c);

        GridBagConstraints m = at(1, row);

        m.insets = new Insets(10, 0, 3, 8);

        form.add(sectionMark, m);

        GridBagConstraints x = at(2, row);

        x.insets = m.insets;

        form.add(mixed, x);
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
        form.add(out, c);
        return out;
    }

    /** A heading's row label, one step in from the heading. */
    private void indent(JLabel label)
    {
        GridBagLayout grid = (GridBagLayout) form.getLayout();
        GridBagConstraints c = grid.getConstraints(label);
        c.insets.left = INDENT;
        grid.setConstraints(label, c);
    }

    /**
     * The warning triangle beside a control the squares picked disagree on; its tooltip says what that means.  It grays
     * with its row, drawn gray here as Swing grays only an ImageIcon, and at the screen's pixels on a scaled screen.
     */
    private static JLabel mixedLabel(String partName)
    {
        javax.swing.Icon triangle = RowIcons.warning(16);

        JLabel out = styled(new JLabel(triangle), partName, REGULAR);

        out.setDisabledIcon(new org.traincontrol.util.SharpIcon(grayed(triangle, 16, 16),
            (w, h) -> grayed(triangle, w, h)));
        out.setToolTipText(mixedTip());
        out.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        out.setVisible(false);

        return out;
    }

    /** `icon` drawn `width` by `height` pixels and grayed as Swing grays a picture. */
    private static java.awt.Image grayed(javax.swing.Icon icon, int width, int height)
    {
        BufferedImage drawn = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = drawn.createGraphics();

        g.scale(width / (double) icon.getIconWidth(), height / (double) icon.getIconHeight());
        icon.paintIcon(null, g, 0, 0);
        g.dispose();
        return new javax.swing.ImageIcon(javax.swing.GrayFilter.createDisabledImage(drawn)).getImage();
    }

    /** A panel whose smallest height is the height it asks for. */
    private static JPanel neverShorter(java.awt.LayoutManager layout)
    {
        return new JPanel(layout)
        {
            @Override
            public Dimension getMinimumSize()
            {
                return new Dimension(super.getMinimumSize().width, getPreferredSize().height);
            }
        };
    }

    private static JPanel leftAligned(JComponent part)
    {
        JPanel out = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));

        out.add(part);

        return out;
    }

    /**
     * The length box with arrows, which step what it shows and apply as typing does; never under 0, shown as Any, and a
     * blank, as several stations that differ show, steps to Any either way.  Its number starts as far in as the other
     * fields' do, and it is as tall (OB-442).
     */
    private JSpinner lengthArrows()
    {
        JSpinner out = UiStyle.arrows(maxLength, this::lengthNow, this::lengthStep,
            value -> EditorPrompts.lengthShown(((Number) value).intValue()));

        out.setName("station.maxLengthArrows");
        out.setEditor(maxLength);

        // FlatLaf rings a spinner's focus only for its own kind of editor
        out.putClientProperty("JComponent.focusOwner", (Predicate<JComponent>) spinner ->
            com.formdev.flatlaf.ui.FlatUIUtils.isPermanentFocusOwner(maxLength));
        maxLength.addFocusListener(repaints(out));

        java.awt.FontMetrics metrics = maxLength.getFontMetrics(REGULAR);

        // Room for Any in every language
        maxLength.setColumns(Math.max(5, metrics.stringWidth(I18n.t(EditorPrompts.ANY)) / metrics.charWidth('m') + 1));
        maxLength.setBorder(BorderFactory.createEmptyBorder(0, name.getInsets().left - out.getInsets().left, 0, 0));
        out.setPreferredSize(new Dimension(out.getPreferredSize().width, name.getPreferredSize().height));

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

        form.add(part, c);
    }

    private static JLabel problemLine(String partName)
    {
        JLabel out = new RoomyLabel();

        out.setName(partName);
        out.setForeground(new Color(170, 0, 0));
        out.setVisible(false);

        return out;
    }

    /** A setting's words at their width, giving way first where the row runs short. */
    private static JLabel setting(String partName)
    {
        return styled(new JLabel()
        {
            @Override
            public Dimension getMinimumSize()
            {
                return noWidth(super.getMinimumSize());
            }
        }, partName, REGULAR);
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

    private static JTextField field(String partName, int columns)
    {
        return styled(new JTextField(columns), partName, REGULAR);
    }

    private static JLabel value(String partName)
    {
        return styled(new RoomyLabel(), partName, REGULAR);
    }

    private static JCheckBox box(String partName, String key)
    {
        return styled(new JCheckBox(I18n.t(key)), partName, REGULAR);
    }

    private static JCheckBox sectionBox(String partName, String key)
    {
        JCheckBox out = styled(new JCheckBox(I18n.t(key)), partName, UiStyle.LABEL_FONT);

        out.setForeground(UiStyle.BLUE);

        return out;
    }

    private static JRadioButton radio(String partName, String key)
    {
        return styled(new JRadioButton(I18n.t(key)), partName, REGULAR);
    }

    /** A pencil with no border until hovered, as the route editor's strip; what it does is in its tooltip. */
    private JButton flat(String partName, String tipKey)
    {
        return flat(partName, tipKey, RowIcons.pencil(16), RowIcons.pencil(16, GRAY_ICON));
    }

    /** The X that resets a pencil's choice, drawn as the pencil is. */
    private JButton cross(String partName)
    {
        return flat(partName, "autosetup.ui.stationReset", RowIcons.cross(16),
            new javax.swing.ImageIcon(grayed(RowIcons.cross(16), 16, 16)));
    }

    private JButton flat(String partName, String tipKey, javax.swing.Icon icon, javax.swing.Icon grayIcon)
    {
        JButton out = new JButton(icon)
        {
            // Grayed by a run or an open editor, it says why, as the strip does
            @Override
            public String getToolTipText()
            {
                return isEnabled() || held == null ? super.getToolTipText() : held;
            }
        };

        out.setDisabledIcon(grayIcon);
        out.setCursor(HandPointer.cursor());
        out.setName(partName);
        out.putClientProperty("JButton.buttonType", "toolBarButton");
        out.setFocusable(false);
        out.setToolTipText(I18n.t(tipKey));

        return out;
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
        return JOptionPane.showOptionDialog(editor.owner(), question, getTitle(), JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE, null, WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1])
            == JOptionPane.YES_OPTION && !refused();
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
            return Math.max(0, Integer.parseInt(EditorPrompts.lengthTyped(maxLength.getText()).trim()));
        }
        catch (NumberFormatException notANumber)
        {
            return 0;
        }
    }

    /** One arrow's step, or null past the largest length. */
    private Object lengthStep(int by)
    {
        long next = maxLength.getText().trim().isEmpty() ? 0 : (long) lengthNow() + by;
        return next > Integer.MAX_VALUE ? null : (int) Math.max(next, 0);
    }

    // ----------------------------------------------------------------------------------------- fields apply on leaving

    private final Map<JTextField, BiFunction<TileKey, String, String>> typedDoors = new LinkedHashMap<>();
    private final Map<JTextField, Function<TileKey, String>> storedValues = new LinkedHashMap<>();
    private final Map<JTextField, JLabel> problems = new LinkedHashMap<>();
    private final Map<JTextField, JLabel> mixedMarks = new LinkedHashMap<>();

    /** Enter or leaving applies; Escape puts back what it held.  Never per keystroke, as each change rebuilds the railway. */
    private void commitsOnLeaving(JTextField part, Function<TileKey, String> stored)
    {
        storedValues.put(part, stored);

        part.addActionListener(e -> commit(part, true));

        part.addFocusListener(new java.awt.event.FocusAdapter()
        {
            @Override
            public void focusLost(java.awt.event.FocusEvent e)
            {
                if (!e.isTemporary()) commit(part, false);
            }

        });

        part.registerKeyboardAction(e ->
        {
            // Several squares' names, shown, are not a value to put back
            if (!part.isEditable()) return;

            TypedText.showAsIs(part, shown(part));
            showProblem(part, null);
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_FOCUSED);
    }

    /** What a field shows: the squares' value, or nothing where they differ. */
    private String shown(JTextField part)
    {
        String common = agreed(storedValues.get(part));
        return common == null ? "" : common;
    }

    /** A typed field's value, and its triangle where the squares differ. */
    private void showTyped(JTextField part)
    {
        mixedMarks.get(part).setVisible(agreed(storedValues.get(part)) == null);

        keepTyping(part, shown(part));
    }

    /** @param entered whether Enter asked, which ends the typing though the field keeps the keyboard */
    private void commit(JTextField part, boolean entered)
    {
        if (reading || tile == null || !part.isEditable() || !part.isEnabled()) return;

        String typed = part.getText();
        String was = shown(part);

        // A length is the number it means, so Any, 0 and a blank are one; where several differ, any change is one
        Function<String, String> means = part == maxLength && !was.isEmpty() ? EditorPrompts::lengthTyped : text -> text;

        // Unchanged writes nothing: an untouched station opened and closed changes no setup, nor a field they differ on.
        // On Enter or leaving, the field shows the value as it reads, so a 0 typed over no limit shows Any; not while it
        // keeps the keyboard, as a press away or another window does not end the typing.
        if (means.apply(typed).trim().equals(means.apply(was).trim()))
        {
            if (!typed.equals(was) && (entered || !part.isFocusOwner())) part.setText(was);

            showProblem(part, null);
            return;
        }

        final String[] refused = new String[1];

        actOnEach(each -> true, each ->
        {
            refused[0] = typedDoors.get(part).apply(each, typed);
            return refused[0] == null;
        }, false);

        showProblem(part, refused[0]);

        // Refused, the field keeps what was typed, so it can be fixed
        if (refused[0] != null) part.setText(typed);
    }

    private void showProblem(JTextField part, String why)
    {
        JLabel line = problems.get(part);

        if (line != null)
        {
            line.setText(why == null ? "" : TooltipText.wrappedAt(why, wrapWithin(controlWidth - 8)));
            line.setVisible(why != null);
        }

        // A field with arrows has no border of its own: the arrows' box wears the outline
        Component around = part.getParent();
        JComponent framed = around instanceof JSpinner ? (JSpinner) around : part;

        framed.putClientProperty("JComponent.outline", why == null ? null : "error");

        if (isVisible() && getPreferredSize().height > getHeight()) pack();
    }

    @Override
    void commitFields()
    {
        // The lists first: a refused field tries again and reads the setup back over a choice stepped
        super.commitFields();

        commitTypedFields();
    }

    @Override
    boolean refusesAValue()
    {
        // Only where `commit` can still reach: a refusal on a field grayed since cannot be fixed or written
        for (Map.Entry<JTextField, JLabel> each : problems.entrySet())
        {
            if (each.getValue().isVisible() && each.getKey().isEditable() && each.getKey().isEnabled()) return true;
        }

        return false;
    }

    /** Every typed field is on the Settings tab. */
    @Override
    void showTheRefusal()
    {
        showTab(false);
    }

    private void commitTypedFields()
    {
        if (tile == null) return;

        for (JTextField part : new ArrayList<>(storedValues.keySet())) commit(part, false);
    }

    /**
     * A press anywhere in the window but on a text field or its arrows applies what is typed, as leaving the field does:
     * most of the window cannot take the keyboard (OB-436).  A refusal rebuilds nothing, so the press still lands.
     */
    private final java.awt.event.AWTEventListener pressAway = event ->
    {
        if (event.getID() != java.awt.event.MouseEvent.MOUSE_PRESSED || !(event.getSource() instanceof Component))
        {
            return;
        }

        Component source = (Component) event.getSource();

        if (!(source instanceof javax.swing.text.JTextComponent) && !(source.getParent() instanceof JSpinner)
            && SwingUtilities.getWindowAncestor(source) == this) commitTypedFields();
    };

    @Override
    public void addNotify()
    {
        super.addNotify();

        Toolkit.getDefaultToolkit().addAWTEventListener(pressAway, java.awt.AWTEvent.MOUSE_EVENT_MASK);
    }

    @Override
    public void removeNotify()
    {
        Toolkit.getDefaultToolkit().removeAWTEventListener(pressAway);

        super.removeNotify();
    }

    private String nameInStore(TileKey square)
    {
        String stored = editor.session.getStore().getPointName(square);
        return stored == null ? "" : stored;
    }

    private String priorityInStore(TileKey square)
    {
        return String.valueOf(editor.number(square, "priority", 0));
    }

    private int turningOf(TileKey square)
    {
        return editor.session.isMustTurnAround(square) ? MUST : editor.session.isTurnAround(square) ? MAY : NEVER;
    }

    // ------------------------------------------------------------------------------------------------- reading

    @Override
    void fill(boolean readOnly)
    {
        AutonomySession session = editor.session;

        boolean many = isSeveral();

        setTitle(I18n.f("autosetup.ui.titleStationSettings", many
            ? I18n.f("autosetup.ui.stationsPicked", several.size()) : editor.describeTile(tile)));

        sayWhichArePicked(many ? I18n.f("autosetup.ui.stationsPickedNamed", namesOf(several, NAMED)) : null,
            many && several.size() > NAMED ? TooltipText.wrapped(I18n.f("autosetup.ui.stationsPickedNamed",
            namesOf(several))) : null);

        severalLine.setText(many ? TooltipText.wrappedAt(I18n.f("autosetup.ui.stationSeveral", several.size()),
            wrapWithin(formWidth - 8)) : "");

        StationBoxes boxes = StationBoxes.of(session, tile);

        // Each null where the squares differ, which only several can
        Boolean stopping = agreed(each -> StationBoxes.of(session, each).stops);
        Boolean through = agreed(each -> StationBoxes.of(session, each).runsThrough);
        Integer turning = agreed(this::turningOf);

        boolean must = Integer.valueOf(MUST).equals(turning);
        boolean may = Integer.valueOf(MAY).equals(turning);

        if (many)
        {
            name.setText(namesOf(several));
            name.setCaretPosition(0);
        }
        else keepTyping(name, nameInStore(tile));

        StationPreset lit = agreed(each -> StationPreset.matching(session, each));

        for (Map.Entry<StationPreset, JToggleButton> each : presets.entrySet())
        {
            each.getValue().setSelected(each.getKey() == lit);
            each.getValue().setEnabled(!readOnly);
        }

        closedLine.setVisible(Boolean.FALSE.equals(stopping) && Boolean.FALSE.equals(through));

        stops.setSelected(Boolean.TRUE.equals(stopping));
        stops.setEnabled(!readOnly);
        stopsMixed.setVisible(stopping == null);
        fly("stops", stopping == null ? mixedTip() : StationFlyovers.stops(stopping));

        runsThrough.setSelected(Boolean.TRUE.equals(through));
        runsThrough.setEnabled(!readOnly);
        throughMixed.setVisible(through == null);
        fly("runsThrough", stopping == null || through == null || turning == null ? mixedTip()
            : StationFlyovers.through(boxes, must));

        Boolean autonomy = agreed(session::isAutoDestination);

        fullAutonomy.setSelected(Boolean.TRUE.equals(autonomy));
        autoMixed.setVisible(autonomy == null);
        fly("fullAutonomy", autonomy == null ? mixedTip() : StationFlyovers.fullAutonomy(autonomy));

        showTyped(maxLength);

        Integer length = agreed(each -> editor.number(each, "maxTrainLength", 0));

        fly("maxLength", length == null ? mixedTip(LENGTH_BLANK) : StationFlyovers.maxLength(length));

        if (!many)
        {
            fillArrivals(boxes.stops && !readOnly);

            fillGuard(exitGuard, exitGuardReset, "exitGuard", session.getGuards(tile, false), true);
            fillGuard(entryGuard, entryGuardReset, "entryGuard", session.getGuards(tile, true), false);
            // Both at the wider, so several or long signals still line up (OB-601)
            int wide = Math.max(exitGuard.getPreferredSize().width, entryGuard.getPreferredSize().width);
            for (JLabel shown : new JLabel[] {exitGuard, entryGuard})
            {
                shown.setPreferredSize(new Dimension(wide, shown.getPreferredSize().height));
                shown.revalidate();
            }

            fillHome();

            fillDepart(!readOnly && (boxes.stops || boxes.runsThrough));
        }

        if (turning == null) clearOneOf(turnNever);

        turnNever.setSelected(Integer.valueOf(NEVER).equals(turning));
        turnMay.setSelected(may);
        turnMust.setSelected(must);
        turnMixed.setVisible(turning == null);
        fly("turning", turning == null ? mixedTip() : StationFlyovers.turning(may, must));

        showTyped(priority);

        Integer rank = agreed(each -> editor.number(each, "priority", 0));

        fly("priority", rank == null ? mixedTip(PRIORITY_BLANK) : StationFlyovers.priority(rank));

        showTyped(speed);

        Integer pace = agreed(session::getSpeedPercent);

        fly("speed", pace == null ? mixedTip() : StationFlyovers.speed(pace));

        // Squares agree only where their whole grids per side do (FR-260); a grid they share has no one radio, and its
        // (i) says it is set per side
        Object allowed = agreed(session::trainsRule);
        WhichTrains which = allowed instanceof WhichTrains ? (WhichTrains) allowed : null;
        Integer listed = agreed(each -> session.getTrainList(each).size());
        // Lists per side keep the box ticked until the user unticks it, though a cell edit makes them agree again
        if (!many && session.hasTrainsBySide(tile)) perSideAsked = true;
        boolean bySide = !many && perSideAsked;

        if (which == null) clearOneOf(whichAll);

        whichAll.setSelected(which == WhichTrains.ALL);
        whichBlack.setSelected(which == WhichTrains.BLACKLIST);
        whichWhite.setSelected(which == WhichTrains.WHITELIST);
        whichMixed.setVisible(allowed == null);
        whichPerSide.setSelected(bySide);
        fly("which", bySide || allowed instanceof Map ? StationFlyovers.whichBySide(session.getStore().isStation(tile))
            : which == null || listed == null ? mixedTip()
            : StationFlyovers.whichTrains(which, listed, StationFlyovers.keptOut(session, targets())));

        if (bySide) fillSides(!readOnly && Boolean.TRUE.equals(stopping), !readOnly && Boolean.TRUE.equals(through));
        String blockers = many ? null : namesOf(session.getStore().getBlockingPoints(tile));

        if (!many)
        {
            unavailable.setText(blockers == null ? noneShown : blockers);
            unavailableReset.setVisible(blockers != null);
            fly("unavailable", StationFlyovers.unavailable(blockers));
        }

        // A * while a setting under Advanced is not its default, a mixed one included (FR-226)
        boolean altered = !Integer.valueOf(0).equals(rank) || !Integer.valueOf(100).equals(pace) || which != WhichTrains.ALL
            || blockers != null;

        advanced.setText(I18n.t("autosetup.ui.stationSectionAdvanced") + (altered ? " *" : ""));
        advanced.setToolTipText(altered ? TooltipText.wrapped(I18n.t("autosetup.ui.stationAdvancedSet")) : null);

        enable(stopSection, Boolean.TRUE.equals(stopping) && !readOnly);
        enable(throughSection, !readOnly && Boolean.TRUE.equals(agreed(each ->
            StationBoxes.of(session, each).stops || StationBoxes.of(session, each).runsThrough)));
        enable(otherControls, !readOnly);

        // Several have no one name to change
        if (many) name.setEditable(false);

        // A field grayed by a section still shows its value
        whichChoose.setEnabled(!readOnly && which != WhichTrains.ALL);
        whichReset.setVisible(which != null && which != WhichTrains.ALL);
        whichPerSide.setEnabled(!readOnly);

        showForHowMany(many);
        showWhich();

        if (many)
        {
            // No matrix to wait for, and an answer still coming for one square is dropped
            matrixPainted = matrixAsked.incrementAndGet();

            return;
        }

        trainTab.fill(readOnly);

        picture.show(session, tile, editor.parentWindow(), pictureDoors);

        askTheRailway();
    }

    /** Shows the rows one station has, or the line that says several are set. */
    private void showForHowMany(boolean many)
    {
        severalLine.setVisible(many);
        rightColumn.setVisible(!many);

        middle.setBorder(many ? CONTENT_MARGIN : BorderFactory.createEmptyBorder());

        if (many && columns.getParent() != middle)
        {
            middle.removeAll();
            middle.add(columns, BorderLayout.CENTER);
        }
        else if (!many && columns.getParent() != settingsTab)
        {
            settingsTab.add(columns, BorderLayout.CENTER);
            middle.removeAll();
            middle.add(tabs, BorderLayout.CENTER);
        }

        trainTab.settings.setVisible(!many && tabs.getSelectedComponent() == trainTab);

        // Several keep the form's width: their presets stand over it
        JPanel presetsGo = many ? leftColumn : rightColumn;

        if (presetsPanel.getParent() != presetsGo) presetsGo.add(presetsPanel, BorderLayout.NORTH);

        for (JComponent part : nameRow) part.setVisible(!many);

        for (JComponent part : perStation) part.setVisible(!many && (advancedOpen || !advancedRows.contains(part)));
    }

    /** Says they differ, wrapped as every (i) is; and how to set them all, for a field a blank leaves alone. */
    private static String mixedTip()
    {
        return mixedTip(null);
    }

    private static String mixedTip(String blankKey)
    {
        String said = I18n.t("autosetup.ui.stationMixedTip");
        return TooltipText.wrapped(blankKey == null ? said : said + "  " + I18n.t(blankKey));
    }

    /** Leaves none of a row's radios chosen, which a group allows only by being told. */
    private static void clearOneOf(JRadioButton any)
    {
        ((javax.swing.DefaultButtonModel) any.getModel()).getGroup().clearSelection();
    }

    /** A value read from the setup, except over a field showing a refusal, which keeps what was typed. */
    private void keepTyping(JTextField part, String stored)
    {
        if (!problems.get(part).isVisible()) TypedText.showAsIs(part, stored);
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
        AutonomySession session = editor.session;

        List<TilePorts.Side> ways = session.arrivalSides(tile);
        Set<TilePorts.Side> barred = session.getBarredArrivals(tile);

        // The boxes stay while the sides do: one rebuilt under a press would never see its release (OB-436)
        boolean same = !ways.isEmpty() && ways.equals(arriveSides);

        if (!same)
        {
            arrivals.removeAll();
            arriveBoxes.clear();
        }

        arriveSides = new ArrayList<>(ways);

        List<String> open = new ArrayList<>();
        List<String> all = new ArrayList<>();

        for (final TilePorts.Side side : ways)
        {
            String sideName = I18n.t("autosetup.ui.side" + side.name());

            all.add(sideName);

            if (!barred.contains(side)) open.add(sideName);

            JCheckBox allow = same ? arriveBoxes.get(side) : arriveBox(side, sideName);

            allow.setSelected(!barred.contains(side));

            // The last way in cannot be shut: unticking one at a time is the same as barring a single-sided station
            allow.setEnabled(live && ways.size() > 1 && (barred.contains(side)
                || session.arrivalsCanBeClosed(tile, Collections.singleton(side))));

            allow.setToolTipText(ways.size() != 1 ? null : TooltipText.wrapped(I18n.f("autosetup.ui.hintOneWayIn", sideName)));

            if (same) continue;

            arrivals.add(allow);
            arriveBoxes.put(side, allow);
        }

        // No track leads a train onto the square: no side to show, so the row says none and its (i) says why
        if (ways.isEmpty())
        {
            JLabel none = value("station.arriveNone");

            none.setText(I18n.t("autosetup.ui.labelNone"));
            none.setEnabled(live);
            arrivals.add(none);
        }

        fly("arrivals", StationFlyovers.arrivals(open, all));

        arrivals.revalidate();
    }

    /** The sides the arrival boxes were built for. */
    private List<TilePorts.Side> arriveSides;

    private JCheckBox arriveBox(final TilePorts.Side side, String sideName)
    {
        final JCheckBox allow = new JCheckBox(I18n.f("autosetup.ui.stationArriveFrom", sideName));

        allow.setName("station.arrive." + side.name());
        allow.setFont(new Font("Segoe UI", Font.PLAIN, 14));

        allow.addActionListener(e ->
        {
            if (!reading) act(() -> { editor.setArrivalAllowed(tile, side, allow.isSelected()); return true; });
        });

        return allow;
    }

    private void fillGuard(JLabel shown, JButton reset, String markName, List<AutonomyCompanionStore.GuardSignal> signals,
        boolean exit)
    {
        String addresses = signals.isEmpty() ? null : editor.signalAddresses(signals);
        List<String> rows = new ArrayList<>();
        for (AutonomyCompanionStore.GuardSignal one : signals) rows.add(editor.signalPairing.describe(one, tile));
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
        String current = editor.session.getHome(tile);

        List<String> names = AutonomyEditorPanel.homeChoices(I18n.t("autosetup.ui.labelNone"), editor.placedLocomotives(), current);
        Set<String> offered = new LinkedHashSet<>(names.subList(1, names.size()));
        offered.addAll(editor.allLocomotives());
        homeOffered = new ArrayList<>(offered);
        endWithAnother(names, homeOffered);

        home.setModel(new DefaultComboBoxModel<>(names.toArray(new String[0])));
        home.setSelectedItem(current == null ? names.get(0) : current);
    }

    private void fillDepart(boolean live)
    {
        AutonomySession session = editor.session;

        Map<RouteId, TilePorts.Route> routes = session.getRoutes(tile);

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
            depart.removeAll();
            departChoices.clear();
            departAnswers.clear();
        }

        boolean carries = session.canCarryDirection(tile);

        // Where the track on one side runs out, trains can only leave the other way (OB-472)
        TilePorts.Side end = session.deadEndSide(tile);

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

            Direction current = TileGraph.inForce(session.directionAsDrawn(tile, entry.getKey()), route);

            Direction forced = session.departForced(tile, entry.getKey());

            if (forced != null)
            {
                current = forced;
                why = I18n.f("autosetup.ui.flyDepartForced", I18n.t("autosetup.ui.side" + end.name()));
            }

            final JComboBox<String> choice = same ? departChoices.get(entry.getKey())
                : new Choice(at -> actAlone(() -> editor.setRunDirection(tile, entry.getKey(), answers.get(at), false)),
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

            depart.add(choice, c);

            departChoices.put(entry.getKey(), choice);
            departAnswers.put(entry.getKey(), answers);
        }

        fly("depart", StationFlyovers.depart(said == null ? I18n.t("autosetup.ui.labelNone") : said, why));
        departWhy = why;

        depart.revalidate();
    }

    /** The roads, with their sides, the May depart lists were built for; and why May depart is grayed, or null. */
    private List<Object> departShape;
    private String departWhy;

    private String namesOf(List<TileKey> squares)
    {
        return namesOf(squares, Integer.MAX_VALUE);
    }

    /** The first `shown` names, then how many more; null for none. */
    private String namesOf(List<TileKey> squares, int shown)
    {
        if (squares.isEmpty()) return null;

        List<String> names = new ArrayList<>();

        for (TileKey each : squares) names.add(editor.describeTile(each));

        if (names.size() <= shown) return String.join(", ", names);

        return I18n.f("autosetup.ui.stationsNamedMore", String.join(", ", names.subList(0, shown)), names.size() - shown);
    }

    // ------------------------------------------------------------------------------------------------- pressing

    private void pressPreset(StationPreset preset)
    {
        if (reading) return;

        actOnEach(each -> editor.applyPreset(each, preset));
    }

    /** The box pressed is set on every square; the other box stays as each square has it. */
    private void pressBoxes(JCheckBox pressed)
    {
        if (reading) return;

        final boolean wanted = pressed.isSelected();

        actOnEach(each ->
        {
            StationBoxes now = StationBoxes.of(editor.session, each);
            return editor.setUsage(each, pressed == stops ? wanted : now.stops, pressed == runsThrough ? wanted : now.runsThrough);
        });
    }

    private void pressGuard(AutonomyEditorPanel.Guard guard)
    {
        final TileKey at = tile;
        // The track diagram has no grid to click a signal on: the editor opens on this station, its guard window on top
        pressPencil(() ->
        {
            java.util.function.Consumer<AutonomyEditorPanel> pair = panel -> panel.signalPairing.pairGuardSignals(guard, at);
            if (!editor.handedToTheEditor(at, pair)) pair.accept(editor);
        });
    }

    /** A pencil's press; a second one while this window's hand-over has the editor opening or open does nothing. */
    void pressPencil(Runnable door)
    {
        if (!handedOver || !editor.parentWindow().anEditorIsOpenOrOnItsWay()) actAlone(door);
    }

    private void pressHome()
    {
        final boolean another = anotherShown(home, homeOffered);
        final String chosen = home.getSelectedIndex() <= 0 ? null : (String) home.getSelectedItem();

        if (!another && Objects.equals(chosen, editor.session.getHome(tile))) return;

        // Cancel in the picker changes nothing, and the reload puts the list back
        act(() ->
        {
            String picked = another ? pickHome() : chosen;
            if (another && (picked == null || picked.equals(editor.session.getHome(tile)))) return false;
            editor.applyHome(tile, picked);
            return true;
        });
    }

    /** Home's picker (D438 A): the home chosen, and Use current and Use active for the trains here and in hand. */
    private String pickHome()
    {
        String current = editor.session.getHome(tile);
        String parked = editor.locomotiveAt(tile);
        TrainControlUI main = editor.parentWindow();
        String driving = main == null || main.getActiveLoc() == null ? null : main.getActiveLoc().getName();

        return pickAnother("home", homeOffered, picker -> picker.prompt(I18n.t("autosetup.ui.promptHomeFor"))
            .chosen(current == null ? Collections.<String>emptyList() : Collections.singletonList(current))
            .shortcut(I18n.f("autosetup.ui.btnUseParkedLocomotive", parked), parked)
            .shortcut(I18n.f("autosetup.ui.btnUseActiveLocomotive", driving), driving));
    }

    /** Control+H (FR-337): Home's list dropped open, so Up, Down and Enter pick at once. */
    void dropHomeOpen()
    {
        if (!home.isEnabled() || !home.isShowing()) return;

        home.requestFocusInWindow();
        SwingUtilities.invokeLater(() -> home.setPopupVisible(home.isShowing()));
    }

    private void pressTurning()
    {
        if (reading) return;

        final boolean may = turnMay.isSelected();
        final boolean must = turnMust.isSelected();

        actOnEach(each -> { editor.setTurning(each, may, must); return true; });
    }

    private void pressWhich(WhichTrains which)
    {
        AutonomySession session = editor.session;
        if (reading || which == agreed(each -> session.hasTrainsBySide(each) ? null : session.getWhichTrains(each))) return;
        List<TileKey> bySide = new ArrayList<>();
        for (TileKey each : targets()) if (session.hasTrainsBySide(each)) bySide.add(each);

        // Either list picked with nothing on it opens the list (FR-111), each square's own; a grid per side keeps the
        // column the one list does not stand for, and the strip says so (FR-260)
        boolean whole = actOnEach(each -> bySide.contains(each) || which != session.getWhichTrains(each),
            each -> which != WhichTrains.ALL && session.getTrainList(each).isEmpty()
                ? editor.prompts.promptTrainList(each, null, false, which)
                : editor.setWhichTrains(each, null, false, which));
        if (whole && !bySide.isEmpty()) sayOnTheStrip(I18n.f("autosetup.ui.stationWhichKeptSides", namesOf(bySide)));
    }

    private void pressChoose()
    {
        final WhichTrains which = editor.session.getWhichTrains(tile);
        act(() -> editor.prompts.promptTrainList(tile, null, false, which));
    }

    /** Ticked shows the lists per side, writing nothing; unticked, lists that differ are put to the line's X first. */
    private void pressPerSide()
    {
        if (reading) return;
        if (whichPerSide.isSelected() || !editor.session.hasTrainsBySide(tile))
        {
            perSideAsked = whichPerSide.isSelected();
            reload();
        }
        else whichSidesReset.doClick(0);
        if (isVisible()) pack();
    }

    /** One list per side, as the row's radios: either list with nothing on it opens the list (FR-260). */
    private void pressCell(TilePorts.Side side, boolean through, WhichTrains which)
    {
        act(() -> which != WhichTrains.ALL && editor.session.getTrainList(tile, side, through).isEmpty()
            ? editor.prompts.promptTrainList(tile, side, through, which)
            : editor.setWhichTrains(tile, side, through, which));
    }

    /** The one row's radios and pencil, or while set per side, its line and the rows per side; one station only. */
    private void showWhich()
    {
        boolean one = tile != null && !isSeveral();
        boolean bySide = one && perSideAsked;
        for (JRadioButton each : new JRadioButton[] {whichAll, whichBlack, whichWhite}) each.setVisible(!bySide);
        whichSidesLine.setVisible(bySide);
        whichChooseRoom.setVisible(one && !bySide);
        JPanel boxIn = bySide ? whichSidesLine : whichButtons;
        if (whichPerSide.getParent() != boxIn) boxIn.add(whichPerSide);
        for (JComponent part : sideRows) part.setVisible(bySide);
        throughLine.setVisible(bySide && !sideRows.isEmpty());
    }

    /** A row per side trains arrive from under each heading: stopping under the first, running through the second (FR-263). */
    private void fillSides(boolean stopLive, boolean throughLive)
    {
        List<TilePorts.Side> sides = editor.session.arrivalSides(tile);
        // The rows stay while the sides do, as the arrival boxes (OB-436)
        if (!sides.equals(sideRowsFor))
        {
            for (JComponent part : sideRows) form.remove(part);
            sideRows.clear();
            sideCells = new ArrayList<>();
            for (int i = 0; i < sides.size(); i++)
            {
                sideRow(sides.get(i), false, stopSidesAt + i);
                sideRow(sides.get(i), true, throughSidesAt + i);
            }
            sideRowsFor = new ArrayList<>(sides);
            form.revalidate();
        }
        for (java.util.function.BiConsumer<Boolean, Boolean> cell : sideCells) cell.accept(stopLive, throughLive);
    }

    /** A side's list: its label, the choice, the pencil, then its names in the room left. */
    private void sideRow(TilePorts.Side side, boolean through, int y)
    {
        String part = "station.which." + side.name() + (through ? ".through" : ".stop");
        JLabel label = UiStyle.blackLabel(I18n.f("autosetup.ui.stationWhichFrom", I18n.t("autosetup.ui.side" + side.name())));
        Choice choice = new Choice(at -> pressCell(side, through, WhichTrains.values()[at]),
            I18n.t("autosetup.ui.stationWhichAll"), I18n.t("autosetup.ui.stationWhichBlack"),
            I18n.t("autosetup.ui.stationWhichWhite"));
        JButton pencil = flat(part + ".choose", "autosetup.ui.stationChoose");
        JLabel names = value(part + ".names");
        JLabel mark = InfoMark.label(I18n.t(through ? "autosetup.ui.stationWhichSideThroughTip"
            : "autosetup.ui.stationWhichSideStopTip"));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JPanel cell = new JPanel(new BorderLayout(8, 0));
        label.setName(part + ".label");
        choice.setName(part);
        pencil.addActionListener(e ->
        {
            WhichTrains now = editor.session.getWhichTrains(tile, side, through);
            act(() -> editor.prompts.promptTrainList(tile, side, through, now));
        });
        controls.add(choice);
        controls.add(Box.createHorizontalStrut(4));
        controls.add(pencil);
        cell.add(controls, BorderLayout.WEST);
        cell.add(names, BorderLayout.CENTER);
        formRow(form, y, label, mark, cell, 2);
        indent(label);
        sideRows.add(label);
        sideRows.add(mark);
        sideRows.add(cell);
        sideCells.add((stopLive, throughLive) ->
        {
            // A side trains cannot arrive from grays its stop row, list kept; its run-through list still applies (FR-291)
            boolean shut = !through && editor.session.getBarredArrivals(tile).contains(side);
            boolean live = (through ? throughLive : stopLive) && !shut;
            String why = shut ? TooltipText.wrapped(I18n.f("autosetup.ui.stationWhichSideShut",
                I18n.t("autosetup.ui.side" + side.name()), I18n.t("autosetup.ui.menuArrivalsGroup"))) : null;
            label.setToolTipText(why);
            choice.setToolTipText(why);
            WhichTrains which = editor.session.getWhichTrains(tile, side, through);
            List<String> listed = editor.session.getTrainList(tile, side, through);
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

    private void showAdvanced(boolean open)
    {
        advancedOpen = open;

        advanced.setIcon(RowIcons.arrow(14, open));

        for (JComponent part : advancedRows) part.setVisible(open && !(isSeveral() && perStation.contains(part)));

        // A refusal line stays hidden until there is one
        if (open)
        {
            problems.get(priority).setVisible(false);
            problems.get(speed).setVisible(false);
        }

        showWhich();
        if (isVisible()) pack();
    }

    // ------------------------------------------------------------------------------------------- the picture's clicks

    /** The form's controls by what they set, so a click on the picture presses the same control. */
    private final Map<RouteId, JComboBox<String>> departChoices = new LinkedHashMap<>();
    private final Map<RouteId, List<Direction>> departAnswers = new LinkedHashMap<>();
    private final Map<TilePorts.Side, JCheckBox> arriveBoxes = new EnumMap<>(TilePorts.Side.class);

    private transient StandingRules shownRules;

    /** A station's mark presses the form's control for it; a next square's arrow, its right-click menu's door. */
    private final StationPicture.Doors pictureDoors = new StationPicture.Doors()
    {
        @Override
        public String tip(StationPicture.Mark mark)
        {
            return pictureClick(mark, false);
        }

        @Override
        public void press(StationPicture.Mark mark)
        {
            pictureClick(mark, true);
        }
    };

    /**
     * What a mark means and what a click on it does, and does it when pressed: one method, so the tooltip says what the
     * click does.  While a run holds the setup, the meaning and why nothing can change.
     */
    private String pictureClick(StationPicture.Mark mark, boolean press)
    {
        String held = whyHeld();

        String[] said = mark.kind == StationPicture.Mark.Kind.IN ? wayIn(mark, press && held == null)
            : mark.kind == StationPicture.Mark.Kind.DEPART ? departNext(press && held == null)
            : nextSquare(mark, press && held == null);

        String then = held != null ? held : said[1];

        return said[0] == null ? then : said[0] + "  " + then;
    }

    /** What a mark means, or null, and what its click does or why it can't. */
    private static String[] said(String means, String click)
    {
        return new String[] {means, click};
    }

    /** A way in ticks or unticks that side's May Arrive From box. */
    private String[] wayIn(StationPicture.Mark mark, boolean press)
    {
        boolean barred = editor.session.getBarredArrivals(tile).contains(mark.side);

        String means = I18n.t(barred || !mark.open ? "autosetup.ui.stationPicMeansInShut" : "autosetup.ui.stationPicMeansInOpen");

        // Open, and still no train may stop coming this way: the table's reason
        if (!barred && !mark.open)
        {
            StandingRules.Cell why = shownRules == null ? null : shownRules.cells(StandingRules.Row.SENT_HERE, true)
                .get(mark.side.name());

            return said(means, why == null ? I18n.t("autosetup.ui.stationPicCannot") : why.getWhy());
        }

        JCheckBox box = arriveBoxes.get(mark.side);

        if (box == null || !box.isEnabled())
        {
            return said(means, editor.session.arrivalSides(tile).size() == 1
                ? I18n.f("autosetup.ui.hintOneWayIn", I18n.t("autosetup.ui.side" + mark.side.name()))
                : I18n.t(box == null ? "autosetup.ui.stationPicCannot" : "autosetup.ui.stationPicInKept"));
        }

        if (press) box.doClick();

        return said(means, I18n.t(barred ? "autosetup.ui.stationPicInShut" : "autosetup.ui.stationPicInOpen"));
    }

    /** The station's square steps May depart to its list's next answer, through the list and its refusals (OB-511). */
    private String[] departNext(boolean press)
    {
        JComboBox<String> choice = departChoices.size() == 1 ? departChoices.values().iterator().next() : null;
        if (choice == null || !choice.isEnabled()) return said(departWhy, I18n.t("autosetup.ui.stationPicCannot"));
        if (press) choice.setSelectedIndex((choice.getSelectedIndex() + 1) % choice.getItemCount());
        return said(null, I18n.t("autosetup.ui.stationPicDepart"));
    }

    /** A next square's arrow, set as its right-click menu's Trains May Depart sets it: its one track, or that arm. */
    private String[] nextSquare(StationPicture.Mark mark, boolean press)
    {
        final TileKey square = mark.square;
        String name = editor.describeTile(square);
        Map<RouteId, TilePorts.Route> routes = editor.session.getRoutes(square);
        List<TilePorts.Side> arms = AutonomyEditorPanel.armsOf(routes);
        int at = arms.indexOf(mark.side);
        if (!editor.session.canCarryDirection(square) || at < 0) return said(null, I18n.f("autosetup.ui.stationPicNextCannot", name));

        // As the picture shows it: a run pointing opposite ways is drawn closed, whatever the square stores
        final boolean open = mark.open;
        int mask = !open && editor.session.getGraph().runsPointingOppositeWays().values().stream()
            .anyMatch(run -> run.getTiles().contains(square)) ? 0 : editor.armMask(square, routes, arms);

        if (routes.size() == 1)
        {
            final Map.Entry<RouteId, TilePorts.Route> only = routes.entrySet().iterator().next();
            final Direction wanted = TileGraph.answerFor(only.getValue(), arms, open ? mask & ~(1 << at) : mask | 1 << at);
            if (!TileGraph.directionIsPossible(wanted, only.getValue()))
            {
                return said(null, I18n.f("autosetup.ui.stationPicNextCannot", name));
            }

            if (press) actAlone(() -> editor.setRunDirection(square, only.getKey(), wanted, true));
        }
        else if (press)
        {
            actAlone(() -> editor.setArm(square, mark.side, !open));
        }

        return said(I18n.f(open ? "autosetup.ui.stationPicMeansNextOpen" : "autosetup.ui.stationPicMeansNextShut", name),
            I18n.t(open ? "autosetup.ui.stationPicNextOpen" : "autosetup.ui.stationPicNextShut"));
    }

    // ------------------------------------------------------------------------------------------------- the matrix

    /** Asks the railway what this square's settings allow, on a worker (OB-192), and paints the latest answer. */
    private void askTheRailway()
    {
        final long asked = matrixAsked.incrementAndGet();
        final Layout railway = editor.builtRailway();
        final List<String> copies = new ArrayList<>(editor.session.getStationIndex().pointNamesAt(tile));
        final String error = editor.whyTheSetupStopsThisSquare(tile);
        matrix.keepRoomFor(error != null || railway == null ? Collections.<StandingRules.Row, Integer>emptyMap() : railway.standingLinesAt(copies));
        final String stuck = editor.whyTrainsCannotLeave(tile);
        final List<org.traincontrol.base.Locomotive> trains = new ArrayList<>();
        final List<String> named = new ArrayList<>();
        for (String name : matrix.chosen())
        {
            if (editor.modelTrain(name) != null) trains.add(editor.modelTrain(name));
            if (editor.modelTrain(name) != null) named.add(name);
        }
        // A train renamed or deleted meanwhile leaves the line, which says whom the table answers for
        if (named.size() < matrix.chosen().size()) matrix.choose(named);

        editor.offTheEventThread(() ->
        {
            StandingRules general = null;
            StandingRules answer = null;

            try
            {
                // The picture always shows any train (D339); the table, the trains chosen
                general = error == null && railway != null ? railway.standingRulesAt(copies) : null;
                answer = general == null || trains.isEmpty() ? general : railway.standingRulesAt(copies, trains);
            }
            finally
            {
                final StandingRules rules = answer;
                final StandingRules anyTrain = general;

                SwingUtilities.invokeLater(() ->
                {
                    // Closed meanwhile: `pack()` would make the window displayable again, its pointer watch with it
                    if (asked != matrixAsked.get() || tile == null) return;

                    String shown = error != null || rules != null ? error : I18n.t("autosetup.ui.stationMatrixNotBuilt");

                    matrix.show(rules, shown, stuck);

                    shownRules = error == null ? anyTrain : null;

                    picture.showWays(shownRules);

                    matrixPainted = asked;

                    if (getPreferredSize().height > getHeight()) pack();
                });
            }
        });
    }

    /** Information for's pencil (FR-325): the trains the table answers for, picked in a window beside the table. */
    private void pickTrains()
    {
        List<String> placed = editor.placedLocomotives();
        List<String> others = new ArrayList<>(editor.allLocomotives());
        others.removeAll(placed);
        String another = I18n.t("autosetup.ui.trainsForAnother");
        List<String> picked = new LocomotivePicker("trainsFor", false)
            .prompt(TooltipText.wrappedAt(I18n.f("autosetup.ui.trainsForExplain", another), 270))
            .none(I18n.t("autosetup.ui.trainsForGeneral"))
            .group(I18n.t("autosetup.ui.trainsForPlaced"), placed)
            .group(I18n.t("autosetup.ui.trainsForOthers"), Collections.emptyList())
            .chosen(matrix.chosen())
            .extra("trainsFor.another", another, owner -> LocomotivePicker.several(owner, "trainsFor",
                I18n.t("autosetup.ui.trainsForAnotherTitle"), I18n.t("autosetup.ui.trainsForAnotherExplain"), others))
            .ask(this, I18n.t("autosetup.ui.trainsForTitle"), this::besideTheTable, java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
        if (picked != null) trainsFor(picked);
    }

    private void trainsFor(List<String> trains)
    {
        matrix.choose(trains);
        askTheRailway();
    }

    /** Left of the table, its top level with the Information for line, on the screen's usable area (D386). */
    private java.awt.Point besideTheTable(Dimension size)
    {
        java.awt.GraphicsConfiguration screen = getGraphicsConfiguration();
        return LocomotivePicker.within(screen.getBounds(), java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen),
            new java.awt.Point(matrix.getLocationOnScreen().x - 16 - size.width,
                matrix.informationLine().getLocationOnScreen().y), size);
    }

    // ------------------------------------------------------------------------------------------------- for tests

    /** @return whether the matrix shows the answer to the latest question */
    public boolean matrixIsCurrent()
    {
        return matrixPainted == matrixAsked.get();
    }

    /** @return what the picture of the station wears */
    public org.traincontrol.automationui.TileAnnotation pictureForTest()
    {
        return picture.drawnForTest();
    }

    /** @return the sides the picture draws a way into the station at */
    public Set<String> pictureWaysInForTest()
    {
        return picture.waysInForTest();
    }

    /**
     * @return in the picture's block's pixels: "IN.N" (a station's way in), "DEPART" (the station), "AXIS.N" (that
     *     side's axis), "NEXT.N.W" (the next square to the north's arrow at its west side), "SQUARE" and "SQUARE.N"
     *     (the squares)
     */
    public Map<String, Shape> pictureMarksForTest()
    {
        Map<String, Shape> out = new LinkedHashMap<>();

        for (Map.Entry<String, java.awt.Rectangle> each : picture.squaresForTest().entrySet())
        {
            out.put(each.getKey().isEmpty() ? "SQUARE" : "SQUARE." + each.getKey(), each.getValue());

            if (!each.getKey().isEmpty())
            {
                java.awt.geom.Line2D axis = picture.axisForTest(TilePorts.Side.valueOf(each.getKey()));

                if (axis != null) out.put("AXIS." + each.getKey(), axis);
            }
        }

        for (StationPicture.Mark mark : picture.marks()) out.put(keyOf(mark), mark.shape);

        return out;
    }

    /** @return every mark of the picture with its open state, to tell a press that changed something */
    public Set<String> pictureStateForTest()
    {
        return picture.stateForTest();
    }

    /** @return the mark, named as `pictureMarksForTest` names it, that a click at this point of the picture presses */
    public String pictureMarkAtForTest(java.awt.Point at)
    {
        StationPicture.Mark mark = picture.markAtForTest(at);
        return mark == null ? null : keyOf(mark);
    }

    private String keyOf(StationPicture.Mark mark)
    {
        boolean next = mark.kind == StationPicture.Mark.Kind.NEIGHBOR;

        if (mark.side == null) return mark.kind.name();
        return (next ? "NEXT." + sideOf(mark.square) : mark.kind.name()) + "." + mark.side.name();
    }

    private String sideOf(TileKey square)
    {
        for (TilePorts.Side side : TilePorts.Side.values())
        {
            if (square.equals(tile.beside(side))) return side.name();
        }

        return "?";
    }

    /** @return the square the window is about */
    public TileKey squareForTest()
    {
        return tile;
    }

    /** @return every square a change goes to, in the order picked */
    public List<TileKey> squaresForTest()
    {
        return tile == null ? Collections.<TileKey>emptyList() : new ArrayList<>(targets());
    }

    /** What the matrix draws for a row and tier ("auto" or "hand"): side to answer; empty where every cell says No. */
    public Map<String, StandingRules.Answer> drawnForTest(StandingRules.Row row, String tier)
    {
        return matrix.drawnFor(row, tier);
    }

    /** @return the preset lit now, or null */
    public StationPreset litPresetForTest()
    {
        for (Map.Entry<StationPreset, JToggleButton> each : presets.entrySet())
        {
            if (each.getValue().isSelected()) return each.getKey();
        }

        return null;
    }

    /** Opens Advanced, as its heading does. */
    public void openAdvancedForTest()
    {
        advanced.doClick();
    }

    /** @return the sentence the mark in this row says now, by the row's field */
    public String flyoverForTest(String markName)
    {
        return mark(markName).getToolTipText();
    }
}
