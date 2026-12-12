package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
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
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSeparator;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.StandingRules;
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
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.widgets.TabIcons;
import org.traincontrol.gui.util.UiStyle;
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
    static final Font REGULAR = new Font("Segoe UI", Font.PLAIN, 14);

    /** The squares picked together, or empty for one; `tile` is the first of them. */
    List<TileKey> several = Collections.emptyList();

    final JPanel form = new JPanel(new GridBagLayout());
    private final transient StationSettingsForm stationForm = new StationSettingsForm(this);
    /** A pencil from the track diagram has put the editor on its way. */
    boolean handedOver;
    JSeparator throughLine;

    /** The form's width once locked, for a line across it. */
    int formWidth;

    final JLabel severalLine = new RoomyLabel();

    final JLabel stopsMixed = mixedLabel("station.stopsMixed");
    final JLabel throughMixed = mixedLabel("station.runsThroughMixed");
    final JLabel autoMixed = mixedLabel("station.fullAutonomyMixed");
    final JLabel turnMixed = mixedLabel("station.turningMixed");
    final JLabel whichMixed = mixedLabel("station.whichMixed");

    /** The rows that are about one station alone, left out for several: its ways, signals, home and blockers. */
    final List<JComponent> perStation = new ArrayList<>();

    /** The form's column, and the right one: the presets over the matrix and picture.  Several have no right column. */
    final JPanel leftColumn = new JPanel(new BorderLayout(0, 12));
    final JPanel rightColumn = new JPanel(new BorderLayout(0, 12));

    /** The presets' heading and buttons: at the top of the right column for one station, over the form for several. */
    final JPanel presetsPanel = new JPanel(new BorderLayout(0, 6));

    /** Both columns: the Settings tab for one station, the whole window for several, which have no Train tab (FR-195). */
    final JPanel columns = new JPanel(new BorderLayout(14, 0));
    final JPanel settingsTab = new JPanel(new BorderLayout());
    final TrainTab trainTab = new TrainTab(this);
    final JTabbedPane tabs = new JTabbedPane();
    final JPanel middle = new JPanel(new BorderLayout());

    /** Where the reason at the top wraps, with the side column and without. */
    private int stripWide;
    private int stripNarrow;

    /** Whether the last pack was for several squares; the width is kept only while that stays so. */
    private Boolean packedSeveral;
    /** The width the window fitted at, the least a drag may leave it, so the form is never cut (D400). */
    private volatile int leastWidth;

    final JTextField name = field("station.name", 16);

    final Map<StationPreset, JToggleButton> presets = new EnumMap<>(StationPreset.class);

    final JLabel closedLine = new RoomyLabel();

    final JCheckBox stops = sectionBox("station.stops", "autosetup.ui.stationSectionStop");
    final JCheckBox fullAutonomy = box("station.fullAutonomy", "autosetup.ui.stationMayChoose");
    final JTextField maxLength = styled(new JTextField(TypedText.digitsOnlyDocument(
        I18n.t(EditorPrompts.ANY), I18n.root(EditorPrompts.ANY)), null, 5), "station.maxLength", REGULAR);
    final JPanel arrivals = new RoomyPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    final JLabel exitGuard = setting("station.exitGuard");
    final JLabel entryGuard = setting("station.entryGuard");

    /** The X beside each pencil, shown while its choice is not the default (FR-263). */
    final JButton exitGuardReset = cross("station.exitGuardReset"), entryGuardReset = cross("station.entryGuardReset"),
        whichReset = cross("station.whichReset"), unavailableReset = cross("station.unavailableReset");
    /** What Home's Another Locomotive... offers: the list's trains and the rest of the roster (FR-338). */
    List<String> homeOffered = Collections.emptyList();
    final Choice home = new Choice(at -> pressHome())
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

    final JCheckBox runsThrough = sectionBox("station.runsThrough", "autosetup.ui.stationSectionThrough");
    final JPanel depart = new RoomyPanel(new GridBagLayout());
    final JRadioButton turnNever = radio("station.turnNever", "autosetup.ui.stationTurnNever");
    final JRadioButton turnMay = radio("station.turnMay", "autosetup.ui.stationTurnMay");
    final JRadioButton turnMust = radio("station.turnMust", "autosetup.ui.stationTurnMust");

    final JButton advanced = new JButton(I18n.t("autosetup.ui.stationSectionAdvanced"));
    boolean advancedOpen;
    final List<JComponent> advancedRows = new ArrayList<>();

    final JTextField priority = field("station.priority", 5);
    final JTextField speed = field("station.speed", 5);
    final JRadioButton whichAll = radio("station.whichAll", "autosetup.ui.stationWhichAll");
    final JRadioButton whichBlack = radio("station.whichBlack", "autosetup.ui.stationWhichBlack");
    final JRadioButton whichWhite = radio("station.whichWhite", "autosetup.ui.stationWhichWhite");
    final JButton whichChoose = flat("station.whichChoose", "autosetup.ui.stationChoose");
    final JCheckBox whichPerSide = box("station.whichPerSide", "autosetup.ui.stationWhichPerSide");
    final JLabel whichSides = styled(new JLabel(I18n.t("autosetup.ui.stationWhichSetPerSide")), "station.whichSides",
        REGULAR);
    final JButton whichSidesReset = cross("station.whichSidesReset");
    /** Allowed trains' one row: its radios and pencil, or while set per side, the line saying so with its X (FR-263). */
    JPanel whichRow;
    JPanel whichChooseRoom;
    JPanel whichSidesLine;
    final JPanel whichButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    /** Different per side is ticked: by the user, or by a setup with lists per side; it writes nothing alone. */
    volatile boolean perSideAsked;
    /** The form rows kept for the lists per side under each heading, the sides they were built for, and their refills. */
    volatile int stopSidesAt;
    volatile int throughSidesAt;
    transient List<TilePorts.Side> sideRowsFor;
    final List<JComponent> sideRows = new ArrayList<>();
    transient List<java.util.function.BiConsumer<Boolean, Boolean>> sideCells;
    final JLabel unavailable = setting("station.unavailable");

    /** Information for's pencil and X (FR-325). */
    private final JButton trainsFor = flat("station.trainsForPick", "autosetup.ui.stationInfoPick");
    private final JButton trainsForBack = cross("station.trainsForBack");

    private final StationMatrixPanel matrix = new StationMatrixPanel(trainsFor, trainsForBack);

    final StationPicture picture = new StationPicture();

    /** How wide what is under a control, and a line across the whole form, may be. */
    private int controlWidth;

    /** Numbers each matrix question, so only the latest paints; a change of mind on a worker is dropped. */
    final AtomicLong matrixAsked = new AtomicLong();
    volatile long matrixPainted;

    StationSettingsWindow(AutonomyEditorPanel editor, Window owner)
    {
        super(editor, owner);
        form.setName("station.form");

        trainsForBack.setToolTipText(I18n.t("autosetup.ui.stationInfoBack"));
        trainsFor.addActionListener(e -> pickTrains());
        trainsForBack.addActionListener(e -> trainsFor(new ArrayList<>()));
        stationForm.build();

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
    List<TileKey> targets()
    {
        return isSeveral() ? several : Collections.singletonList(tile);
    }

    /** The value every square has, or null where they differ. */
    <T> T agreed(Function<TileKey, T> read)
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

    /**
     * The warning triangle beside a control the squares picked disagree on; its tooltip says what that means.  It grays
     * with its row, drawn gray here as Swing grays only an ImageIcon, and at the screen's pixels on a scaled screen.
     */
    static JLabel mixedLabel(String partName)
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

    private static JTextField field(String partName, int columns)
    {
        return styled(new JTextField(columns), partName, REGULAR);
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
    JButton flat(String partName, String tipKey)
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

    // ----------------------------------------------------------------------------------------- fields apply on leaving

    final Map<JTextField, BiFunction<TileKey, String, String>> typedDoors = new LinkedHashMap<>();
    final Map<JTextField, Function<TileKey, String>> storedValues = new LinkedHashMap<>();
    final Map<JTextField, JLabel> problems = new LinkedHashMap<>();
    /** What a field shows: the squares' value, or nothing where they differ. */
    String shown(JTextField part)
    {
        String common = agreed(storedValues.get(part));
        return common == null ? "" : common;
    }

    /** @param entered whether Enter asked, which ends the typing though the field keeps the keyboard */
    void commit(JTextField part, boolean entered)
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

    void showProblem(JTextField part, String why)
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

    // ------------------------------------------------------------------------------------------------- reading

    @Override
    void fill(boolean readOnly)
    {
        stationForm.fill(readOnly);
    }

    /** Says they differ, wrapped as every (i) is; and how to set them all, for a field a blank leaves alone. */
    static String mixedTip()
    {
        return mixedTip(null);
    }

    static String mixedTip(String blankKey)
    {
        String said = I18n.t("autosetup.ui.stationMixedTip");
        return TooltipText.wrapped(blankKey == null ? said : said + "  " + I18n.t(blankKey));
    }

    /** The roads, with their sides, the May depart lists were built for; and why May depart is grayed, or null. */
    List<Object> departShape;
    String departWhy;

    String namesOf(List<TileKey> squares)
    {
        return namesOf(squares, Integer.MAX_VALUE);
    }

    /** The first `shown` names, then how many more; null for none. */
    String namesOf(List<TileKey> squares, int shown)
    {
        if (squares.isEmpty()) return null;

        List<String> names = new ArrayList<>();

        for (TileKey each : squares) names.add(editor.describeTile(each));

        if (names.size() <= shown) return String.join(", ", names);

        return I18n.f("autosetup.ui.stationsNamedMore", String.join(", ", names.subList(0, shown)), names.size() - shown);
    }

    // ------------------------------------------------------------------------------------------------- pressing

    void pressPreset(StationPreset preset)
    {
        if (reading) return;

        actOnEach(each -> editor.applyPreset(each, preset));
    }

    /** The box pressed is set on every square; the other box stays as each square has it. */
    void pressBoxes(JCheckBox pressed)
    {
        if (reading) return;

        final boolean wanted = pressed.isSelected();

        actOnEach(each ->
        {
            StationBoxes now = StationBoxes.of(editor.session, each);
            return editor.setUsage(each, pressed == stops ? wanted : now.stops, pressed == runsThrough ? wanted : now.runsThrough);
        });
    }

    void pressGuard(AutonomyEditorPanel.Guard guard)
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

    void pressTurning()
    {
        if (reading) return;

        final boolean may = turnMay.isSelected();
        final boolean must = turnMust.isSelected();

        actOnEach(each -> { editor.setTurning(each, may, must); return true; });
    }

    void pressWhich(WhichTrains which)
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

    void pressChoose()
    {
        final WhichTrains which = editor.session.getWhichTrains(tile);
        act(() -> editor.prompts.promptTrainList(tile, null, false, which));
    }

    /** Ticked shows the lists per side, writing nothing; unticked, lists that differ are put to the line's X first. */
    void pressPerSide()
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
    void pressCell(TilePorts.Side side, boolean through, WhichTrains which)
    {
        act(() -> which != WhichTrains.ALL && editor.session.getTrainList(tile, side, through).isEmpty()
            ? editor.prompts.promptTrainList(tile, side, through, which)
            : editor.setWhichTrains(tile, side, through, which));
    }

    /** The one row's radios and pencil, or while set per side, its line and the rows per side; one station only. */
    void showWhich()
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

    void showAdvanced(boolean open)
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
    final Map<RouteId, JComboBox<String>> departChoices = new LinkedHashMap<>();
    final Map<RouteId, List<Direction>> departAnswers = new LinkedHashMap<>();
    final Map<TilePorts.Side, JCheckBox> arriveBoxes = new EnumMap<>(TilePorts.Side.class);

    private transient StandingRules shownRules;

    /** A station's mark presses the form's control for it; a next square's arrow, its right-click menu's door. */
    final StationPicture.Doors pictureDoors = new StationPicture.Doors()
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
    void askTheRailway()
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
        return stationForm.mark(markName).getToolTipText();
    }
}
