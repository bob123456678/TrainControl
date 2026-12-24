package org.traincontrol.gui.autonomyeditor;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.AncestorEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.util.Preference;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.SetupStations;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.util.MenuClosingClick;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.layout.DiagramHighlights;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.autonomy.AutonomyReport;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.TypedText;
import org.traincontrol.util.I18n;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.StandingTrains;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.StationIndex;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;

/**
 * Setting autonomy up by clicking on the track it runs over.  Hand written, mounted into a container the editor
 * already has; the editor hands a clicked tile here and the selected tool treats it.
 *
 * @author Adam
 */
public class AutonomyEditorPanel extends JPanel implements LayoutEditor.AutonomyMode
{
    /** What the editor and its windows ask of the main window, each documented where `TrainControlUI` implements it. */
    public interface Main extends DiagramHighlights.Diagrams, TailCrossedPrompt.Main
    {
        boolean aRunHoldsTheSetup();
        void applyTrainLength(Locomotive l, int units);
        boolean canTrainLandOn(String locomotive, TileKey to);
        boolean dropTrainByPaste(String locomotive, TileKey to);
        void flashSquare(TileKey tile);
        java.awt.Frame frame();
        Locomotive getActiveLoc();
        boolean isActivePausesAlone();
        boolean isAutonomyBusy();
        void openAutonomyEditor(TileKey station, Consumer<AutonomyEditorPanel> then);
        void openLocomotiveAutonomySettings(Locomotive l);
        void pressIsActive(AutonomySession setup, Locomotive train, boolean active);
        void rebuildRunningLayoutFromSetup(boolean sayIfDeclined, Set<String> placementsJustEdited);
        boolean refuseWhileARunHoldsTheSetup(Component source);
        boolean refuseWhileEditorOpen(Window asked);
        void setLocomotivesActive(AutonomySession setup, Collection<Locomotive> trains, boolean active);
        LayoutLabel squareAtRest(LayoutDiagramComponent c, java.awt.Container parent, int size);
        Map<String, Integer> trainLengths();
        List<String> trainsWithoutALength();
        String whyTheTrainsCannotBePlacedAtTheirHomes();
    }

    /** What a click on a tile does. */
    public static enum Tool
    {
        /** Clicking does nothing; everything is set from the right-click menu.  The ordinary state. */
        NONE,

        /**
         * Ask why a particular TRAIN is not going anywhere, and see where it can go.
         *
         * TEST asks about the track; this asks about a locomotive now: every station it might go to, and why not.
         */
        WHY,

        /** Ask whether a train could get from one sensor to another: two clicks, so a tool and not a menu item. */
        TEST,

        /**
         * Close a run of track in one direction between two squares; it writes, so it asks which direction first.
         */
        ONE_WAY,

        /** Pick stations, and set them together in one Station Settings window (FR-052); a click picks or drops one. */
        STATIONS
    }

    /** The setup being edited, package-private for the editor's helpers; writes go through the panel. */
    final AutonomySession session;
    private final Runnable onChanged;

    final EditorTileMenus tileMenus = new EditorTileMenus(this);

    final EditorPrompts prompts = new EditorPrompts(this);

    final EditorSignals signalPairing = new EditorSignals(this);

    final EditorMassAssign massAssignment = new EditorMassAssign(this);

    final EditorWhy whyAnswers = new EditorWhy(this);

    final EditorBulkTools bulk = new EditorBulkTools(this);

    final EditorClicks clicks = new EditorClicks(this);

    final EditorAnnotations annotations = new EditorAnnotations(this);

    // The page shown, so findings can be about it
    final String page;

    // Scrolls to and flashes a tile when a finding is clicked
    Consumer<TileKey> onReveal;

    /** What to do about a finding on another page: open an editor that shows it. */
    private Consumer<TileKey> onJumpToPage;

    private Consumer<Collection<TileKey>> onShowAboveTheNotice;
    /** @param action scrolls the squares a pick waits for into view above the notice that asks for them */
    void setOnShowAboveTheNotice(Consumer<Collection<TileKey>> action)
    {
        this.onShowAboveTheNotice = action;
    }

    /** @param action given the square of a finding on another page */
    public void setOnJumpToPage(Consumer<TileKey> action)
    {
        this.onJumpToPage = action;
    }

    // A finding on another page naming squares beside its own (a guard's signal) goes there with them.
    private BiConsumer<TileKey, List<TileKey>> onJumpToNotice;

    /** @param action given the square of a finding on another page, and the squares it names beside it */
    public void setOnJumpToNotice(BiConsumer<TileKey, List<TileKey>> action)
    {
        this.onJumpToNotice = action;
    }

    // Which tile each findings row is about; null for a heading or a finding with no tile
    private final List<TileKey> findingTiles = new ArrayList<>();

    /** For each row of the findings list, the squares it is about beyond its own - a guard notice's signal (MT-505). */
    private final List<List<TileKey>> findingRelated = new ArrayList<>();

    // Each row's severity, colored as the Auto tab colors its own list
    private final List<AutonomyChecks.Severity> findingSeverity = new ArrayList<>();

    Tool tool = Tool.NONE;

    /** The column width: its own widest text, until the window widens it with its own (`setColumnWidth`). */
    private int width;

    private final List<AbstractButton> stretched = new ArrayList<>();

    // The editor window's conventions: headings Semibold 13 in rgb(0,0,155), buttons bold 12.
    static final Font FONT_HEADING = new Font("Segoe UI Semibold", Font.PLAIN, 13);

    static final Font FONT_BUTTON = UiStyle.BUTTON_FONT;

    static final Font FONT_CONTROL = new Font("Segoe UI", Font.PLAIN, 14);

    static final Color HEADING_COLOUR = new Color(0, 0, 155);

    /** The banner's green for a setup that is ready, and Station Settings' for the stations picked. */
    static final Color READY_GREEN = new Color(214, 245, 214);

    /** The findings list and the sentences beside it, one size down to fit the column. */
    static final Font FONT_HINT = new Font("Segoe UI", Font.PLAIN, 12);

    static <T extends JComponent> T control(T component)
    {
        component.setFont(FONT_CONTROL);
        return component;
    }

    private static <T extends AbstractButton> T button(T component)
    {
        component.setFont(FONT_BUTTON);
        component.setFocusable(false);
        return component;
    }

    /** The verdict and count under the findings, no minimum width (OB-342): cut with an ellipsis, the tooltip whole. */
    private final JLabel banner = new JLabel()
    {
        @Override
        public Dimension getMinimumSize()
        {
            return new Dimension(0, super.getMinimumSize().height);
        }
    };
    final JLabel hint = new JLabel();
    private final DefaultListModel<String> findingsModel = new DefaultListModel<>();
    private final JList<String> findings = new JList<>(findingsModel);

    /** The box above the list (FR-073); the one control that may take the keyboard. */
    private final JTextField findingFilter = new FilterField();

    /** The last check's rows by severity, unfiltered; the filter reshapes the list from these without a new check. */
    private List<Object[]> errorFindings = new ArrayList<>();
    private List<Object[]> warningFindings = new ArrayList<>();
    private List<Object[]> noticeFindings = new ArrayList<>();

    /** How much direction information is drawn: one control, as the answers are exclusive. */
    private final JComboBox<String> directions = new WideListBox(new String[]
    {
        I18n.t("autosetup.ui.directionsAll"),
        I18n.t("autosetup.ui.directionsRestrictions"),
        I18n.t("autosetup.ui.directionsAllowed"),
        I18n.t("autosetup.ui.directionsNone"),
        I18n.t("autosetup.ui.directionsArrivals")
    });

    /** A dropdown whose open list is wide enough for every phrase, while the box keeps the column's width. */
    private static class WideListBox extends JComboBox<String>
    {
        WideListBox(String[] items)
        {
            super(items);
        }

        private boolean laidOut;

        @Override
        public void doLayout()
        {
            laidOut = true;

            try
            {
                super.doLayout();
            }
            finally
            {
                laidOut = false;
            }
        }

        /** The popup takes its width from this call; the box keeps its real width. */
        @Override
        public Dimension getSize()
        {
            Dimension size = super.getSize();

            if (!laidOut)
            {
                int widest = 0;

                for (int i = 0; i < getItemCount(); i++)
                {
                    widest = Math.max(widest, getFontMetrics(getFont()).stringWidth(getItemAt(i)));
                }

                size.width = Math.max(size.width, widest + POPUP_PADDING);
            }

            return size;
        }
    }

    /** Room beyond the widest phrase for the list's border, cell insets and a scroll bar. */
    private static final int POPUP_PADDING = 32;

    /** The view showing only where trains may pull in, on its own, as its marks sit where the arrows are. */
    static final int VIEW_ARRIVALS = 3;

    /** The view that shows only the directions trains may run: the green arrows, none of the red. */
    static final int VIEW_ALLOWED = 4;

    /** What each entry of the directions box means, by place; the meaning is what is remembered. */
    private static final int[] DIRECTIONS_BY_ENTRY = {0, 1, VIEW_ALLOWED, 2, VIEW_ARRIVALS};

    /** The view boxes' remembered ticks: a person's taste, not exported; the window's node, where they were saved. */
    private static final java.util.prefs.Preferences VIEW_PREFS = Preference.node();

    /**
     * What the captions say, one choice (`Preference.EDITOR_CAPTIONS`), not three switches that could contradict.  This
     * one, the default, names the station: this window is where a railway is named.
     */
    public static final int CAPTIONS_STATIONS = 0;

    public static final int CAPTIONS_PARKED = 1;

    public static final int CAPTIONS_HOMES = 2;

    /** No captions at all, the dropdown's Hide (FR-133). */
    public static final int CAPTIONS_NONE = 3;

    /** The stored Labels Only (OB-272), no longer offered: opens as Station Names with Text Labels ticked (FR-133). */
    private static final int LEGACY_LABELS_ONLY = 4;

    private static final int DIRECTIONS_DEFAULT = (Integer) Preference.EDITOR_DIRECTIONS.fallback;
    final JCheckBox showLengths = new JCheckBox(I18n.t("autosetup.ui.btnShowLengths"), false);

    final JCheckBox showUnmeasured = new JCheckBox(I18n.t("autosetup.ui.btnShowUnmeasured"), false);

    /** Draws the trains on this editor's diagram, or hides them (FR-119). */
    private final JCheckBox showTrains = new JCheckBox(I18n.t("autosetup.ui.btnShowTrains"), true);

    /** Shows the diagram's text, or hides it (FR-133); station captions are the dropdown's. */
    private final JCheckBox showText = new JCheckBox(I18n.t("layout.ui.textLabels"), false);

    /** Draws the squares autonomy ignores grayed out, or leaves them empty (FR-197). */
    final JCheckBox showIgnored = new JCheckBox(I18n.t("autosetup.ui.btnShowIgnored"), true);

    /** The squares it highlights, worked out once per refresh; null until asked. */
    Set<TileKey> unmeasuredSquares = null;

    /** Why not Moving?'s answer on the stations and the train's square (FR-159), installed with its lines. */
    final Map<TileKey, TileAnnotation.ToolMark> whyMarks = new HashMap<>();

    /** The keys `LayoutEditor` binds to this panel's actions, as their tooltips name them (OB-214). */
    public static final String SHORTCUT_HOME = "Control+H";

    public static final String SHORTCUT_NAME = "Control+S";

    public static final String SHORTCUT_LENGTHS = "Control+G";

    /** Names the parked train instead of the station (FR-030); off by default. */
    private final JCheckBox showParkedTrains =
        new JCheckBox(I18n.t("autosetup.ui.btnShowParkedTrains"), false);

    /** Names each square's home locomotive (MT-261); off by default. */
    private final JCheckBox showHomeLocomotives =
        new JCheckBox(I18n.t("autosetup.ui.btnShowHomeLocomotives"), false);

    /** The one control deciding what a caption says (FR-061), its index the remembered mode; the boxes above draw. */
    private final JComboBox<String> captions = new WideListBox(new String[]
    {
        I18n.t("autosetup.ui.captionsStations"),
        I18n.t("autosetup.ui.captionsParked"),
        I18n.t("autosetup.ui.captionsHomes"),
        I18n.t("autosetup.ui.captionsNone")
    });

    // Built here, mounted by the window across the bottom of the diagram
    private JScrollPane findingsPanel;
    private JPanel findingsBox;

    // Offered only while something is unnamed
    JButton nameAll;
    private JCheckBox excludePage;

    // The first click of a portal pairing
    private TileKey pendingPortal;

    // Bulk selection, so a run is set in one gesture
    final Set<TileKey> selection = new LinkedHashSet<>();

    /** Run after this window has written to a track diagram page, to rebuild the grid it is drawn on. */
    private Runnable onDiagramChanged;

    // The first end of a path test
    TileKey testFrom;

    /** The last path test's squares, which stay marked while its answer shows (OB-395); gone with the route. */
    TileKey lastTestFrom;
    TileKey lastTestTo;

    /** The last Why Not Moving? square, whose answer the marks show. */
    TileKey lastWhyTile;

    /** The one-way run tool, a button and not a menu item (OB-006). */
    JToggleButton oneWayButton;

    private JToggleButton whyButton;

    private JToggleButton pickButton;

    /** The stations Bulk Edit... has picked, in the order picked. */
    final Set<TileKey> stationPicks = new LinkedHashSet<>();

    /**
     * How the panel reaches the running layout, for the "why" test.
     *
     * A supplier rather than the Layout itself, because the layout is replaced wholesale when a
     * configuration is loaded and a held reference would go stale without saying so.
     */
    Supplier<Layout> layoutSource;

    /**
     * Where the "why" test looks for the running layout.
     */
    public void setLayoutSource(Supplier<Layout> source)
    {
        this.layoutSource = source;
    }

    /** Held so a gesture can be called off from elsewhere: a tool left pressed with nothing waiting lies. */
    private JToggleButton testButton;
    // The squares a tested path runs through, and which way; cleared with the tool or a new test.
    final Map<TileKey, List<TileAnnotation.Trace>> traces = new LinkedHashMap<>();

    TileKey oneWayFrom;

    // The station whose protecting signal is being picked by clicking one
    TileKey signalFor;

    // And which of its two lists (FR-096)
    Guard signalForGuard = Guard.EXIT;

    /** Which of a station's two signal lists a pairing works on (FR-096), so one dialog serves both. */
    enum Guard
    {
        /** Red while the platform is claimed: the menu's "Exit Guard Signal...". */
        EXIT("autosetup.ui.menuPairSignal", "autosetup.ui.promptSignalHow", "autosetup.ui.promptSignalsPaired",
            "autosetup.ui.promptClickSignal", "autosetup.ui.setSignal", "autosetup.ui.addedSignal",
            "autosetup.ui.removedSignal", "autosetup.ui.clearedSignal"),

        /** Red when a train arrives at the station as the end of its journey (FR-096). */
        ENTRY("autosetup.ui.menuPairEntrySignal", "autosetup.ui.promptEntrySignalHow",
            "autosetup.ui.promptEntrySignalsPaired", "autosetup.ui.promptClickEntrySignal",
            "autosetup.ui.setEntrySignal", "autosetup.ui.addedEntrySignal", "autosetup.ui.removedEntrySignal",
            "autosetup.ui.clearedEntrySignal");

        final String title;
        final String how;
        final String paired;
        final String click;
        final String set;
        final String added;
        final String removed;
        final String cleared;

        Guard(String title, String how, String paired, String click, String set, String added, String removed,
            String cleared)
        {
            this.title = title;
            this.how = how;
            this.paired = paired;
            this.click = click;
            this.set = set;
            this.added = added;
            this.removed = removed;
            this.cleared = cleared;
        }
    }

    /** The station waiting to be told which square holds it back (FR-025), handled as `signalFor` is. */
    TileKey blockingFor;

    /** Whether the "which signals protect this station" window is on screen - see isFocusedOnSignals */
    boolean signalWindowOpen;

    // The signals drawn outlined, so a pairing can be pointed at
    final Set<TileKey> highlightedSignals = new LinkedHashSet<>();

    // The squares a clicked finding is about, outlined (MT-505); not the bulk selection.  Cleared by the next click,
    // finding, Escape or tool.
    final Set<TileKey> noticeOutline = new LinkedHashSet<>();

    // The locomotive roster, supplied, as the session is headless
    private Supplier<List<String>> locomotiveNames;

    // One arrow per run between sensors, recomputed on refresh from the whole reduction
    Map<TileKey, TileAnnotation.Mark> flowMarks = new LinkedHashMap<>();

    // Which tile speaks for each run; the rest follow and are drawn grayed
    Map<TileKey, TileKey> runLeaders = new LinkedHashMap<>();

    /**
     * @param session the setup being edited
     * @param page the diagram page this editor window is showing
     * @param onChanged run after every edit, so the diagram can redraw itself
     */
    public AutonomyEditorPanel(AutonomySession session, String page, Runnable onChanged)
    {
        this.session = session;
        this.page = page;
        this.onChanged = onChanged;
        this.stationWindows = new StationWindows(this, session);

        // A window about a square goes when the editor does, or leaves Autonomy Setup: an edit there can move every square
        addHierarchyListener(e ->
        {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && !isShowing())
            {
                stationWindows.closeAll();
            }
        });

        setLayout(new BorderLayout(4, 4));
        // No inset either side, to stay in step with the heading and buttons that run edge to edge; none on top, as the
        // form's gap under the heading is the only one there.
        setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));

        JPanel tools = buildTools();

        add(tools, BorderLayout.NORTH);

        setColumnWidth(UiStyle.widestText(tools));

        // Escape is not bound here (FR-065): it would disarm the tool first and the frame's handler would then close
        // the window.  `LayoutEditor.letGoOfWhateverIsHeld` calls `putToolsDown`.

        // Built here, mounted by the window across the bottom.
        findingsPanel = buildFindings();

        // Nothing here is worked by keyboard, and a focusable control swallows the window's keys.
        AutonomyConfigurationsPanel.unfocusable(this);

        // After the sweep: the filter box is the one exception, and the window mounts it, not this panel.
        findingsBox = buildFindingsBox(findingsPanel);

        refresh();
    }

    /** Wraps a sentence to the panel's width. */
    void say(JLabel label, String text)
    {
        answering = false;

        // To the window's banner, which has the width; the label is the fallback for a panel mounted without one.
        if (messageBanner != null && label == hint)
        {
            messageBanner.show(text);
            return;
        }

        label.setText("<html><body style='width:" + (width - 30) + "px'>"
            + text.replace("&", "&amp;").replace("<", "&lt;") + "</body></html>");
    }

    /** A refusal that leaves a pick on: once it fades, the pick's prompt comes back while `prompt` gives one (FR-283). */
    void refuseAndAskAgain(String refusal, java.util.function.Supplier<String> prompt)
    {
        if (messageBanner == null) say(hint, refusal);
        else messageBanner.showThen(refusal, prompt);
    }

    /** Says something that must stay until the user acts, such as a prompt for a second click. */
    void waitFor(String text)
    {
        answering = false;

        if (messageBanner != null) messageBanner.showUntilChanged(text);
        else say(hint, text);
    }

    /** @param messageBanner the strip across the top of the editor, where messages go */
    public void setBanner(AutonomyBanner messageBanner)
    {
        this.messageBanner = messageBanner;
    }

    // The strip across the top: what just happened, not what the setup is
    private AutonomyBanner messageBanner;

    /** @return this panel, for the editor to mount */
    public JComponent view()
    {
        return this;
    }

    /** @return the notice strip this panel writes to, for the editor to float over its diagram */
    public JComponent notice()
    {
        return messageBanner;
    }

    /** Floats the notice strip over the editor's diagram (`AutonomyBanner.floatOver`). */
    public JComponent floatOver(JScrollPane diagram)
    {
        return messageBanner.floatOver(diagram);
    }

    /** Takes the notice strip off the editor's diagram, as the editor leaves this mode. */
    public void letGoOfTheDiagram()
    {
        messageBanner.letGoOfTheDiagram();
    }

    /**
     * @param editor a track editor
     * @return its autonomy tools, or null while it edits the diagram
     */
    public static AutonomyEditorPanel of(LayoutEditor editor)
    {
        return (AutonomyEditorPanel) editor.autonomyMode();
    }

    /** A track editor's autonomy tools, wired to it (`EditorAutonomyMode`), with the notice strip they write to. */
    public static <W extends Main & LayoutEditor.Main> LayoutEditor.AutonomyMode forEditor(W window,
        LayoutEditor editor, LayoutEditor.ModeHost host, AutonomySession session, String page,
        String findingFilter)
    {
        EditorAutonomyMode mode = new EditorAutonomyMode(window, editor, host, session, page, findingFilter);

        mode.panel.editorMode = mode;

        return mode.panel;
    }

    /** Its track editor's side, for tools built by `forEditor`. */
    private EditorAutonomyMode editorMode;

    /** LayoutEditor's door to `EditorAutonomyMode.showWhatAClickDoes`. */
    public void showWhatAClickDoes(LayoutLabel label)
    {
        editorMode.showWhatAClickDoes(label);
    }

    /** LayoutEditor's door to `EditorAutonomyMode.receiveClick`. */
    public void receiveClick(java.awt.event.MouseEvent e, LayoutLabel label)
    {
        editorMode.receiveClick(e, label);
    }

    /** LayoutEditor's door to `EditorAutonomyMode.sizeTheFindings`. */
    public void sizeTheFindings()
    {
        editorMode.sizeTheFindings();
    }

    /** The same, for mark-up this class builds itself, never user text (say() escapes it). */
    private void sayRich(JLabel label, String html)
    {
        answering = false;

        if (messageBanner != null && label == hint)
        {
            messageBanner.show("<html>" + html + "</html>");
            return;
        }

        label.setText("<html><body style='width:" + (width - 30) + "px'>" + html + "</body></html>");
    }

    /**
     * An answer to a click, staying until the next notice or the strip's X (MT-864); `rich` for this class's mark-up.
     */
    void answer(String text, boolean rich)
    {
        if (messageBanner != null) messageBanner.showUntilChanged(rich ? "<html>" + text + "</html>" : text);
        else if (rich) sayRich(hint, text);
        else say(hint, text);

        answering = messageBanner != null;
    }

    /** Whether the strip shows an answer, which no notice has replaced since. */
    private boolean answering;

    /**
     * Back to editing with no tool down: an answer closes with its tool (MT-864), else the strip says what clicks do.
     */
    private void backToEditing()
    {
        boolean showing = answering && messageBanner.isVisible();

        answering = false;

        if (showing) messageBanner.hideUntilNextNotice();
        else say(hint, I18n.t("autosetup.ui.hintClickToCycle"));
    }

    /** The tools column, a BoxLayout: a GridLayout gives every row the tallest one's height. */
    private JPanel buildTools()
    {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        // No heading: the editor prints one.  Stacked, as two buttons in a row would set the column's width.
        testButton = toolButton(Tool.TEST, I18n.t("autosetup.ui.toolTest"));

        whyButton = toolButton(Tool.WHY, I18n.t("autosetup.ui.toolWhy"));
        whyButton.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipWhy")));

        oneWayButton = toolButton(Tool.ONE_WAY, I18n.t("autosetup.ui.toolOneWay"));
        oneWayButton.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipOneWay")));

        pickButton = toolButton(Tool.STATIONS, I18n.t("autosetup.ui.toolPickStations"));
        pickButton.setName("autonomy.pickStations");
        pickButton.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipPickStations")));

        nameAll = new JButton(I18n.t("autosetup.ui.btnNameEverything"));
        nameAll.addActionListener(e -> gesture(this::nameEverything));
        button(nameAll);

        // Leaving the page out, from the page itself; ticked, it grays at once and waits for Save.
        excludePage = newExcludePage();
        excludePage.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintExcludeThisPage")));
        excludePage.setFocusable(false);
        excludePage.addActionListener(e -> gesture(() -> setPageExcluded(excludePage.isSelected())));

        fillWidth(testButton, whyButton, oneWayButton, nameAll, pickButton);

        // Flush under the heading, with 1 px below it for the gap to the next row.
        JPanel first = row(testButton);
        ((FlowLayout) first.getLayout()).setVgap(0);
        first.setBorder(BorderFactory.createEmptyBorder(0, 0, 1, 0));

        panel.add(first);

        panel.add(row(whyButton));

        // A section of its own, headed as the Visible Elements column's headings are (MT-890)
        JLabel stationTools = UiStyle.heading(I18n.t("autosetup.ui.headingStationTools"));

        stationTools.setBorder(BorderFactory.createEmptyBorder(
            LayoutEditor.HEADING_GAP + 6, 0,
            LayoutEditor.HEADING_GAP, 0));

        panel.add(row(stationTools));
        panel.add(row(pickButton));

        // One-Way Run and Name Everything are in Bulk Tools (OB-217); the disarm path still un-presses One-Way Run
        // (MT-098).  Exclude Page is the window's (`getExcludePage`).

        // The toggles only redraw; restored before anything listens, as a combo box redraws a half-built panel.
        showDirectionsView(Preference.EDITOR_DIRECTIONS.number(VIEW_PREFS));

        showLengths.setSelected(Preference.EDITOR_LENGTHS.flag(VIEW_PREFS));

        showUnmeasured.setSelected(Preference.EDITOR_UNMEASURED.flag(VIEW_PREFS));

        showTrains.setSelected(Preference.EDITOR_TRAINS.flag(VIEW_PREFS));

        showIgnored.setSelected(Preference.EDITOR_IGNORED.flag(VIEW_PREFS));

        // One remembered setting, which the two boxes follow (FR-061); the older preferences could contradict it.
        int rememberedMode = Preference.EDITOR_CAPTIONS.number(VIEW_PREFS);
        boolean rememberedText = Preference.EDITOR_TEXT_LABELS.flag(VIEW_PREFS);

        // A remembered Labels Only opens as Station Names with Text Labels ticked, stored so (FR-133).
        if (rememberedMode == LEGACY_LABELS_ONLY)
        {
            rememberedMode = CAPTIONS_STATIONS;
            rememberedText = true;

            VIEW_PREFS.putInt(Preference.EDITOR_CAPTIONS.key, rememberedMode);
            VIEW_PREFS.putBoolean(Preference.EDITOR_TEXT_LABELS.key, rememberedText);
        }

        captions.setSelectedIndex(Math.max(CAPTIONS_STATIONS, Math.min(CAPTIONS_NONE, rememberedMode)));

        showText.setSelected(rememberedText);

        captions.setFocusable(false);

        // Control+L steps through these (OB-272).
        captions.setToolTipText("Control+L");

        showParkedTrains.setFocusable(false);
        showHomeLocomotives.setFocusable(false);

        applyCaptionMode();

        // Not focusable (OB-019): the frame's shortcuts would go dead.
        showLengths.setFocusable(false);

        // Control+G, bound by `LayoutEditor` (OB-214)
        showLengths.setToolTipText(SHORTCUT_LENGTHS);

        // Not focusable either (OB-019).
        showUnmeasured.setFocusable(false);
        showUnmeasured.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipShowUnmeasured")));

        showTrains.setFocusable(false);
        showTrains.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipShowTrains")));

        showText.setFocusable(false);
        showText.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipShowTextLabels")));

        showIgnored.setFocusable(false);
        showIgnored.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipShowIgnored")));

        directions.setFocusable(false);

        directions.addActionListener(e ->
        {
            VIEW_PREFS.putInt(Preference.EDITOR_DIRECTIONS.key, directionsView());
            refresh();
        });

        remembers(showLengths, Preference.EDITOR_LENGTHS.key);
        remembers(showUnmeasured, Preference.EDITOR_UNMEASURED.key);
        remembers(showIgnored, Preference.EDITOR_IGNORED.key);

        // Redrawn, and the whole window, as train icons come from the railway, which may hold trains the setup lacks.
        showTrains.addActionListener(e ->
        {
            VIEW_PREFS.putBoolean(Preference.EDITOR_TRAINS.key, showTrains.isSelected());
            refresh();

            javax.swing.JRootPane window = SwingUtilities.getRootPane(this);

            if (window != null) window.repaint();
        });

        // The text follows the box alone (FR-133); captions are the dropdown's.
        showText.addActionListener(e ->
        {
            VIEW_PREFS.putBoolean(Preference.EDITOR_TEXT_LABELS.key, showText.isSelected());

            applyTextLabels();
        });

        captions.addActionListener(e ->
        {
            VIEW_PREFS.putInt(Preference.EDITOR_CAPTIONS.key, captions.getSelectedIndex());

            applyCaptionMode();

            // The grid, not a repaint: a caption's text is decided when the diagram is built.
            if (onDiagramChanged != null) onDiagramChanged.run();
        });

        hint.setFont(FONT_HINT);
        hint.setAlignmentX(LEFT_ALIGNMENT);
        panel.add(hint);

        // Mounted by the window, under the findings, where it is a total.
        banner.setOpaque(true);
        banner.setFont(FONT_HEADING);
        banner.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));

        return panel;
    }

    /** @return the "so many things to fix" summary, for the window to put under the findings */
    public JLabel getBanner()
    {
        return banner;
    }

    /** Stretches buttons to the column's width, as the window's Save and Cancel are (`setColumnWidth`). */
    private void fillWidth(AbstractButton... buttons)
    {
        for (AbstractButton button : buttons) stretched.add(button);
    }

    /**
     * Pins the column, and the buttons stretched across it, to a width: a long sentence cannot widen it.
     * @param width from {@link #widestText}, so it ends where its words end (MT-825)
     */
    public void setColumnWidth(int width)
    {
        this.width = width;

        for (AbstractButton button : stretched)
        {
            button.setPreferredSize(new Dimension(width, button.getPreferredSize().height));
        }

        setMaximumSize(new Dimension(width, Integer.MAX_VALUE));

        revalidate();
    }

    /** The column's width, and the height its tools need: no more is asked of the window (OB-399). */
    @Override
    public Dimension getPreferredSize()
    {
        return new Dimension(width, super.getPreferredSize().height);
    }

    @Override
    public Dimension getMinimumSize()
    {
        return new Dimension(width, super.getPreferredSize().height);
    }

    /** One control on its own line, flush left and no taller than it needs to be. */
    private JPanel row(Component component)
    {
        // Capped at 30 px, unless the control needs more: a heading with air above it does (OB-342)
        JPanel holder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 1))
        {
            @Override
            public Dimension getMaximumSize()
            {
                return new Dimension(Short.MAX_VALUE, Math.max(30, getPreferredSize().height));
            }
        };
        holder.setOpaque(false);
        holder.setAlignmentX(LEFT_ALIGNMENT);
        holder.add(component);

        return holder;
    }

    /** Puts One-Way Run down, half-made run included, and leaves every other tool as it is. */
    void putOneWayRunDown()
    {
        if (tool == Tool.ONE_WAY || oneWayFrom != null) cancelPendingGesture();
    }

    /** Drops any half-made multi-click gesture and un-presses its tool, silently (the right-click menu follows). */
    void cancelPendingGesture()
    {
        if (!anythingIsArmed()) return;

        tool = Tool.NONE;
        testFrom = null;
        lastTestFrom = null;
        lastTestTo = null;
        lastWhyTile = null;
        oneWayFrom = null;
        pendingPortal = null;
        signalFor = null;
        blockingFor = null;
        dropTailPick();
        highlightedSignals.clear();
        traces.clear();
        whyMarks.clear();

        // An answer still on its way is to a question no longer asked
        whyAsked.incrementAndGet();

        if (testButton != null) testButton.setSelected(false);
        if (whyButton != null) whyButton.setSelected(false);
        if (oneWayButton != null) oneWayButton.setSelected(false);
        if (pickButton != null) pickButton.setSelected(false);

        dropStationPicks();

        backToEditing();

        refresh();
    }

    /**
     * Every tool toggle, so arming one disarms the rest.  Not a ButtonGroup, whose selection cannot be undone.
     */
    private final List<JToggleButton> toolButtons = new ArrayList<>();

    private JToggleButton toolButton(final Tool which, String text)
    {
        final JToggleButton button = new JToggleButton(text, false);

        toolButtons.add(button);

        button(button);

        button.addActionListener(e ->
        {
            // Every other tool comes up, or a stale one un-pressed would leave the next click to cycle(), which edits.
            for (JToggleButton other : toolButtons)
            {
                if (other != button) other.setSelected(false);
            }

            tool = button.isSelected() ? which : Tool.NONE;

            clearGesture();

            if (tool == Tool.NONE) backToEditing();
            else say(hint, whatAClickDoes());

            refresh();
        });

        return button;
    }

    /** What the next click does: the armed tool's prompt, or how directions change. */
    String whatAClickDoes()
    {
        return I18n.t(tool == Tool.TEST ? "autosetup.ui.promptTestStart"
            : tool == Tool.WHY ? "autosetup.ui.promptWhy"
            : tool == Tool.STATIONS ? "autosetup.ui.promptPickStations"
            : tool == Tool.ONE_WAY ? "autosetup.ui.promptOneWayFrom" : "autosetup.ui.hintClickToCycle");
    }

    /** Lets go of any half-made gesture, keeping the tool armed; a waiting one-way run would swallow the next click. */
    private void clearGesture()
    {
        pendingPortal = null;
        selection.clear();
        noticeOutline.clear();
        testFrom = null;
        lastTestFrom = null;
        lastTestTo = null;
        lastWhyTile = null;
        whyMarks.clear();

        // An answer still on its way is to a question no longer asked
        whyAsked.incrementAndGet();
        traces.clear();
        oneWayFrom = null;
        signalFor = null;
        blockingFor = null;

        dropTailPick();

        dropStationPicks();
    }

    /** Whether Bulk Edit... is armed, whose own mark outlines what the window is about. */
    boolean isPickingStations()
    {
        return tool == Tool.STATIONS;
    }

    /** Lets go of the picked stations, closing the window that was about them. */
    private void dropStationPicks()
    {
        if (stationPicks.isEmpty()) return;

        stationPicks.clear();

        if (stationWindows.stationWindow() != null) stationWindows.stationWindow().closeWindow();
    }

    /** Drops the picks that are not among these, which Station Settings found gone, and redraws the marks. */
    void keepOnlyTheseStationPicks(Collection<TileKey> left)
    {
        if (stationPicks.retainAll(left)) redrawTheMarks();
    }

    /** Picks a station to set with the others, or drops it (FR-052); Station Settings follows the picks. */
    void pickStation(TileKey tile)
    {
        if (!offersStationSettings(tile))
        {
            say(hint, I18n.t("autosetup.ui.infoNoStationSettings"));

            return;
        }

        TileKey square = annotations.leaderOf(tile);

        if (!stationPicks.remove(square)) stationPicks.add(square);

        // Bulk Edit sets settings: never the Train tab one station's window was left on (FR-195)
        if (!stationPicks.isEmpty()) stationWindows.stations(new ArrayList<>(stationPicks)).showTab(false);
        else if (stationWindows.stationWindow() != null) stationWindows.stationWindow().closeWindow();
    }

    /**
     * Puts every tool and its button down (OB-119): a button left looking armed sends the next click to `cycle()`,
     * which edits.  Says whether anything was down (FR-065), as Escape otherwise closes the editor.
     */
    public boolean putToolsDown()
    {
        if (!anythingIsArmed()) return false;

        askAgainOnceDone(signalFor, signalForGuard, blockingFor);
        for (JToggleButton other : toolButtons) other.setSelected(false);

        tool = Tool.NONE;
        clearGesture();

        backToEditing();
        refresh();

        return true;
    }

    /** From a pick ended by a right-click or Escape until its window, posted back, closes: clicks wait as in a pick. */
    volatile boolean pickReturning;

    /** Reopens a pick's window once the key or click is done (OB-562), only over the Station Settings it left. */
    private void askAgainOnceDone(TileKey guarded, Guard guard, TileKey held)
    {
        TileKey station = guarded != null ? guarded : held;
        if (station == null) return;
        StationSettingsWindow settings = stationWindows.openOn(station);
        pickReturning = true;
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                if (settings == null || stationWindows.openOn(station) != settings) return;
                if (guarded != null) signalPairing.pairGuardSignals(guard, guarded);
                else gesture(() -> prompts.promptBlockingPoints(held));
            }
            finally
            {
                pickReturning = false;
            }
        });
    }

    /**
     * Whether a click on a drawn train is a click on its station: while Test a Path, Why Not Moving? or Bulk Edit...
     * waits for one (OB-354).
     */
    public boolean takesATrainForItsStation()
    {
        return (tool == Tool.TEST || tool == Tool.WHY || tool == Tool.STATIONS) && tailFor == null && oneWayFrom == null
            && signalFor == null && blockingFor == null;
    }

    /** Whether a guard or Unavailable while pick waits for a click, or its window is on its way back (fix315k). */
    public boolean pickOrReturnInProgress()
    {
        return signalFor != null || blockingFor != null || pickReturning;
    }

    /** Whether a guard, Unavailable while or tail pick waits for a click on the diagram, Station Settings aside for it. */
    boolean awaitsAPick()
    {
        return signalFor != null || blockingFor != null || tailFor != null;
    }

    /** Whether a tool is armed or a gesture half made: one definition for `putToolsDown` and `cancelPendingGesture`. */
    boolean anythingIsArmed()
    {
        return tool != Tool.NONE || testFrom != null || oneWayFrom != null
            || pendingPortal != null || signalFor != null || blockingFor != null || tailFor != null;
    }

    private JScrollPane buildFindings()
    {
        findings.setVisibleRowCount(8);

        // Not focusable (OB-200): a finding taking the keyboard would never give the window's shortcuts back.
        findings.setFocusable(false);

        findings.setFont(FONT_CONTROL);

        // The Auto tab's colors: red must be fixed, amber worth checking, gray headings.
        findings.setCellRenderer(new AutonomyConfigurationsPanel.FindingRenderer(findingSeverity, findingTiles, FONT_CONTROL,
            AutonomyConfigurationsPanel.FONT_GROUP));

        // A double-click, or Control+O, opens the station's settings; one click stays as it is (FR-072).
        findings.addMouseListener(OnMouse.clicked(e ->
        {
            if (e.getClickCount() == 2) openStationSettingsForTheFinding();
        }));

        // Clicking a finding goes to its tile.
        findings.addListSelectionListener(e ->
        {
            if (e.getValueIsAdjusting()) return;

            int row = findings.getSelectedIndex();

            // Kept, as going to it refreshes the list, which loses the selection
            if (row >= 0) chosenFinding = row < findingTiles.size() ? findingTiles.get(row) : null;

            // And its text onto the clipboard (MT-767), for a notice, not a heading
            if (row >= 0 && row < findingSeverity.size() && findingSeverity.get(row) != null)
            {
                AutonomyConfigurationsPanel.copyNoticeToClipboard(findingsModel.get(row));
            }

            if (row >= 0 && row < findingTiles.size() && findingTiles.get(row) != null)
            {
                TileKey at = findingTiles.get(row);

                // And the squares it names beside its own (MT-505), outlined and flashed alike (OB-352).
                List<TileKey> related = row < findingRelated.size() && findingRelated.get(row) != null
                    ? findingRelated.get(row) : Collections.<TileKey>emptyList();

                goToNotice(at, related);
            }
        });

        JScrollPane scroll = new JScrollPane(findings);

        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setPreferredSize(new Dimension(width - 20, 160));

        return scroll;
    }

    /** Opens Station Settings on the square of the finding chosen in the list, or the station a caption names (FR-072). */
    public StationSettingsWindow openStationSettingsForTheFinding()
    {
        if (chosenFinding == null) return null;

        TileKey shows = session.captions().getCaptionTarget(chosenFinding);

        return openStationSettings(shows != null ? shows : chosenFinding);
    }

    /** The square of the finding last clicked, or null. */
    private TileKey chosenFinding;

    /** The framed list with the filter box under it (FR-073, FR-217); the box narrows the list, never selects. */
    private JPanel buildFindingsBox(JScrollPane list)
    {
        JPanel box = new JPanel(new BorderLayout());

        box.setOpaque(false);
        // Edge to edge with the list over it, and a little air between it and the list and the banner (FR-217)
        box.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));

        findingFilter.setFont(FONT_CONTROL);
        // Painted by the look and feel while the box is empty, never part of its text
        findingFilter.putClientProperty("JTextField.placeholderText", I18n.t("autosetup.ui.captionFilterFindings"));
        findingFilter.getAccessibleContext().setAccessibleName(I18n.t("autosetup.ui.captionFilterFindings"));
        findingFilter.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipFilterFindings")));

        // Inside the field's right end, as a search field has it, and shown while there is text to clear
        JButton clear = new JButton("×");

        clear.setFont(FONT_CONTROL);
        clear.setFocusable(false);
        clear.putClientProperty("JButton.buttonType", "toolBarButton");
        clear.setMargin(new Insets(0, 6, 0, 6));
        clear.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipClearFilterFindings")));
        clear.addActionListener(e -> findingFilter.setText(""));
        clear.setVisible(false);

        findingFilter.putClientProperty("JTextField.trailingComponent", clear);

        // Reshaped from the last check's rows, so typing costs no new check and leaves the banner alone.
        ((FilterField) findingFilter).onChange = () ->
        {
            clear.setVisible(!findingFilter.getText().isEmpty());
            showFindings();
        };

        box.add(findingFilter, BorderLayout.CENTER);

        JPanel whole = new JPanel(new BorderLayout());

        whole.setOpaque(false);

        javax.swing.border.TitledBorder titled =
            BorderFactory.createTitledBorder(I18n.t("autosetup.ui.colWarnings"));

        titled.setTitleFont(AutonomyConfigurationsPanel.FONT_GROUP);
        titled.setTitleColor(new Color(0, 0, 155));
        whole.setBorder(titled);
        whole.add(list, BorderLayout.CENTER);
        whole.add(box, BorderLayout.SOUTH);

        return whole;
    }

    /** The filter box: unfocusable until clicked, so the window's keys work; Escape, Enter or a click away let go. */
    private static final class FilterField extends JTextField
    {
        private final java.awt.event.AWTEventListener clickAway = event ->
        {
            if (event.getID() != java.awt.event.MouseEvent.MOUSE_PRESSED || !isFocusable()) return;

            Object source = event.getSource();

            if (source != this && source instanceof Component
                && SwingUtilities.getWindowAncestor((Component) source)
                    == SwingUtilities.getWindowAncestor(this))
            {
                letGo();
            }
        };

        /** Run after the text changes. */
        Runnable onChange;

        @Override
        protected javax.swing.text.Document createDefaultModel()
        {
            return new javax.swing.text.PlainDocument()
            {
                @Override
                protected void fireInsertUpdate(DocumentEvent e)
                {
                    super.fireInsertUpdate(e);
                    if (onChange != null) onChange.run();
                }

                @Override
                protected void fireRemoveUpdate(DocumentEvent e)
                {
                    super.fireRemoveUpdate(e);
                    if (onChange != null) onChange.run();
                }
            };
        }

        FilterField()
        {
            setFocusable(false);

            addMouseListener(OnMouse.pressed(e ->
            {
                setFocusable(true);
                requestFocusInWindow();
            }));

            addKeyListener(new java.awt.event.KeyAdapter()
            {
                @Override
                public void keyPressed(KeyEvent e)
                {
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE)
                    {
                        setText("");
                        letGo();
                        e.consume();
                    }
                    else if (e.getKeyCode() == KeyEvent.VK_ENTER)
                    {
                        letGo();
                        e.consume();
                        // Control+Enter is Save (FR-200) and the editor hears it on its frame, so hand it up.
                        java.awt.Window frame = SwingUtilities.getWindowAncestor(FilterField.this);
                        if (e.isControlDown() && frame != null)
                        {
                            frame.dispatchEvent(new KeyEvent(frame, e.getID(), e.getWhen(), e.getModifiers(),
                                e.getKeyCode(), e.getKeyChar()));
                        }
                    }
                }
            });
        }

        /** Unfocusable again, which hands the keyboard back to the window as it is with no text box. */
        void letGo()
        {
            setFocusable(false);
        }

        @Override
        public void addNotify()
        {
            super.addNotify();

            Toolkit.getDefaultToolkit().addAWTEventListener(clickAway, java.awt.AWTEvent.MOUSE_EVENT_MASK);
        }

        @Override
        public void removeNotify()
        {
            Toolkit.getDefaultToolkit().removeAWTEventListener(clickAway);

            super.removeNotify();
        }
    }

    /**
     * Everything that can be set on a tile, on one menu built like LayoutEditorContextMenu's, items in the graph
     * window's order and wording.
     */
    public void tileRightClicked(TileKey tile, LayoutDiagramComponent component,
        Component invoker, int x, int y)
    {
        // Only ends a guard or Unavailable while pick, whose window comes back with no menu over it (OB-562)
        if (pickOrReturnInProgress() && (pickReturning || putToolsDown())) return;
        stationWindowsFollow(tile);

        JPopupMenu menu = buildTileMenu(tile, component);
        if (menu != null) MenuClosingClick.show(menu, invoker, x, y);
    }

    /** A right-click on another square moves a window already open there (FR-111). */
    public void stationWindowsFollow(TileKey tile)
    {
        if (tile != null) stationWindows.rightClicked(annotations.leaderOf(tile));
    }

    /**
     * The same menu, handed back for the main window's right-click menu to carry, so the two cannot drift.
     * @param component what is drawn there, or null to read it off the page
     * @return the menu, or null where this square has nothing to offer
     */
    public JPopupMenu buildTileMenu(TileKey tile, LayoutDiagramComponent component)
    {
        return tileMenus.buildTileMenu(tile, component);
    }

    /**
     * Takes the gaps out of a menu built in sections (OB-054), repeated until nothing changes: no divider at either
     * end or twice in a row, no heading over an empty section; public to be tested on menus the real ones never make.
     */
    public static void tidy(JPopupMenu menu)
    {
        boolean again = true;

        while (again)
        {
            again = false;

            for (int at = 0; at < menu.getComponentCount(); at++)
            {
                Component here = menu.getComponent(at);

                boolean separator = here instanceof JSeparator;

                // A heading is a disabled non-separator item from title(); a disabled ordinary item is a real offer.
                boolean heading = here instanceof JMenuItem && !here.isEnabled();

                Component next = at + 1 < menu.getComponentCount() ? menu.getComponent(at + 1) : null;

                // Past the divider (OB-112): title() writes heading and divider together, so an empty section is a
                // heading, a divider and then nothing (OB-054).
                Component afterNext = at + 2 < menu.getComponentCount() ? menu.getComponent(at + 2) : null;

                // Two tests, not one variable: a divider looks one ahead, a heading two (OB-054).
                boolean nothingAfterTheDivider = next == null || next instanceof JSeparator;

                boolean nothingAfterTheHeading = next == null
                    || (next instanceof JSeparator
                        && (afterNext == null || afterNext instanceof JSeparator));

                if (separator && (at == 0 || nothingAfterTheDivider))
                {
                    menu.remove(at);
                    again = true;
                    break;
                }

                if (heading && nothingAfterTheHeading)
                {
                    menu.remove(at);
                    again = true;
                    break;
                }
            }
        }
    }

    /** Flashes the square the open menu belongs to, so a menu edit is as visible as a click. */
    private void flashMenuTarget()
    {
        if (menuTarget != null && onReveal != null) onReveal.accept(menuTarget);
    }

    /** Flashes the square this one is joined to, when it is on this page (FR-056). */
    void highlightPartnerOf(TileKey tile)
    {
        if (tile == null || onReveal == null || menuOnly) return;

        LayoutDiagramComponent here = componentAt(tile);

        if (here == null) return;

        if (!here.isLink() && here.getType() != LayoutDiagramComponent.componentType.TUNNEL) return;

        TileKey partner = session.getStore().getPortalPartner(tile);

        if (partner == null || !onThisPage(partner)) return;

        onReveal.accept(partner);
    }

    // Square numbers follow the grid (OB-179, `LayoutGrid.coordinatesVisible`); Control+K toggles both.

    /** A door to `EditorBulkTools.clearLocomotivesWarning`, for tests outside the package. */
    public String clearLocomotivesWarning()
    {
        return bulk.clearLocomotivesWarning();
    }

    /** For tests: the Bulk Tools menu as the right-click menu builds it, through `bulkTools()` itself (OB-194). */
    public JMenu buildBulkMenuForTest()
    {
        return bulk.bulkTools();
    }

    TileKey menuTarget;

    /** What the menu calls this point: its name, else what it is. */
    String pointTitle(TileKey tile)
    {
        String name = session.getStore().getPointName(tile);
        return name == null || name.trim().isEmpty() ? describeTile(tile) : name.trim();
    }

    /** A square's menu heading on either surface: a Point's name, else what is drawn there (OB-451). */
    public String menuHeading(TileKey target)
    {
        return menuHeading(target, componentAt(target));
    }

    String menuHeading(TileKey target, LayoutDiagramComponent component)
    {
        boolean isPoint = session.getReducer() != null && session.getReducer().getPoints().containsKey(target);
        return isPoint ? pointTitle(target) : component == null ? target.getX() + "," + target.getY()
            : component.getUserFriendlyTypeName();
    }

    /** A bold, disabled heading at the top of a menu. */
    void title(JMenu menu, String text)
    {
        title(menu.getPopupMenu(), text);
    }

    void title(JPopupMenu menu, String text)
    {
        JMenuItem titleItem = new JMenuItem(text);
        titleItem.setEnabled(false);
        titleItem.setFont(titleItem.getFont().deriveFont(Font.BOLD));

        menu.add(titleItem);
        menu.addSeparator();
    }

    /** Whether a submenu holds anything but its own heading, which title() adds (OB-032). */
    boolean hasItemsBesidesTitle(JMenu menu)
    {
        for (int i = 0; i < menu.getItemCount(); i++)
        {
            JMenuItem child = menu.getItem(i);

            // A separator is null from getItem, and no content
            if (child != null && child.isEnabled()) return true;
        }

        return false;
    }

    /** Whether the editor is between pages: the two checks below then refuse without a word, as a click is (OB-612). */
    BooleanSupplier changingPage = () -> false;

    /** Whether a setup edit is refused, having said so (Adam: *"There should be no setup edit possible during a run"*):
     * a menu opened at rest can be clicked after a run begins (OB-047). */
    boolean refusedWhileRunning()
    {
        return refusedWhileRunning(owner());
    }

    /** The same, said over the window whose answer is about to be stored. */
    boolean refusedWhileRunning(Component over)
    {
        Main window = parentWindow();
        return changingPage.getAsBoolean() || window != null && window.refuseWhileARunHoldsTheSetup(over);
    }

    /**
     * The same refusal for a diagram gesture or key, said on the strip: an editor opened at rest stays open in a run.
     */
    boolean heldByARun()
    {
        Main window = parentWindow();
        if (changingPage.getAsBoolean()) return true;
        if (window == null || !window.aRunHoldsTheSetup()) return false;

        say(hint, I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING));

        return true;
    }

    /** A menu item that runs something, redraws, and flashes the square changed, which the menu was covering. */
    JMenuItem item(String text, final Runnable action)
    {
        JMenuItem menuItem = new JMenuItem(text);

        menuItem.addActionListener(e ->
        {
            // Not while trains run
            if (refusedWhileRunning()) return;

            final boolean announced = gesture(() ->
            {
                try
                {
                    action.run();
                }
                catch (RuntimeException ex)
                {
                    reportFailedDoor(ex);
                }
            });
            if (!announced) refresh();
            flashMenuTarget();
        });

        return menuItem;
    }

    /**
     * A compass word inside a menu item: capitalized in English, whose menus are title case (Adam: "now facing East").
     * English is the base bundle, whose locale is the root one; a side that is not N, S, E or W reads as north.
     */
    public static String menuSide(String side)
    {
        String word = I18n.t("autosetup.ui.side" + ArrivalSidePrompt.recognized(side));
        String language = I18n.getLocale().getLanguage();

        return (language.isEmpty() || "en".equals(language)) && !word.isEmpty()
            ? Character.toUpperCase(word.charAt(0)) + word.substring(1) : word;
    }

    /** Compass letters ("NW-SE", "N, W") as the bundle writes them; saved data and logs keep N, E, S, W. */
    static String compass(Object letters)
    {
        String[] keys = {"autosetup.ui.compassN", "autosetup.ui.compassE", "autosetup.ui.compassS", "autosetup.ui.compassW"};
        StringBuilder out = new StringBuilder();
        for (char c : String.valueOf(letters).toCharArray())
            out.append("NESW".indexOf(c) < 0 ? String.valueOf(c) : I18n.t(keys["NESW".indexOf(c)]));
        return out.toString();
    }

    /** For the generated code alone; the rest call TooltipText. */
    public static String wrapped(String text)
    {
        return TooltipText.wrapped(text);
    }

    /** @param tooltipKey the graph window's own tooltip for this setting */
    JCheckBoxMenuItem toggle(String text, String tooltipKey, boolean on,
        final Consumer<Boolean> action)
    {
        final JCheckBoxMenuItem menuItem = new JCheckBoxMenuItem(text, on);

        if (tooltipKey != null) menuItem.setToolTipText(TooltipText.wrapped(I18n.t(tooltipKey)));

        menuItem.addActionListener(e ->
        {
            // Not while trains run
            if (refusedWhileRunning()) return;

            // Guarded, as `item` is, so a throw cannot skip placementChanged and leave box and setup apart; redrawn
            // either way.
            try
            {
                action.accept(menuItem.isSelected());
            }
            catch (RuntimeException ex)
            {
                // Said as item() says it, class included.
                String said = ex.getMessage() == null || ex.getMessage().trim().isEmpty()
                    ? ex.getClass().getSimpleName() : ex.getMessage();

                JOptionPane.showMessageDialog(owner(), I18n.f("error.generic", said));

                say(hint, said);
            }

            // placementChanged, not refresh: these write the setup, some from the track diagram's menu, and an arrival
            // side decides how a square splits.
            placementChanged(null);

            flashMenuTarget();
        });

        return menuItem;
    }

    /** Whether a station's name may go on this square: not a switch or signal, whose click acts (OB-042, OB-044). */
    boolean mayCarryACaption(LayoutDiagramComponent component)
    {
        if (component == null) return true;

        // Not everything isClickable() covers: a sensor is the platform road, the commonest place for a name.
        return !component.isSwitch() && !component.isSignal();
    }

    /** Whether a dragged station label may land here (FR-035), asked while dragging and on release. */
    public boolean canDropCaption(TileKey from, TileKey to, LayoutDiagramComponent onTarget)
    {
        return refuseCaptionDrop(from, to, onTarget) == null;
    }

    /**
     * Why a dragged label may not land here, or null when it may; "" is a silent no, for a drop back where it began.
     */
    private String refuseCaptionDrop(TileKey from, TileKey to, LayoutDiagramComponent onTarget)
    {
        if (session == null || from == null) return "";

        if (session.captions().getCaptionTarget(from) == null) return "";

        // Dropped outside the diagram: a slip.
        if (to == null) return I18n.t("autosetup.ui.errorDropOffDiagram");

        if (to.equals(from)) return "";

        if (from.getPage() == null || !from.getPage().equals(to.getPage()))
        {
            return I18n.t("autosetup.ui.errorDropOffDiagram");
        }

        // Outside what the running diagram draws
        if (!session.captions().isInTheDrawnArea(to)) return I18n.t("autosetup.ui.captionOutsideTheDrawnArea");

        // On a control, in the way of its click.
        if (!mayCarryACaption(onTarget)) return I18n.t("autosetup.ui.errorDropOnControl");

        // Refused, not replaced: the name there would vanish without trace.
        if (session.captions().getCaptionTarget(to) != null) return I18n.f("autosetup.ui.errorDropOccupied", describeTile(to));

        return null;
    }

    /**
     * Moves a station label (FR-035): the caption command run twice, so no stored position needs carrying.  Every
     * refusal is spoken.
     */
    public boolean moveCaption(TileKey from, TileKey to, LayoutDiagramComponent onTarget)
    {
        if (heldByARun()) return false;

        String refused = refuseCaptionDrop(from, to, onTarget);

        if (refused != null)
        {
            if (!refused.isEmpty()) say(hint, refused);
            return false;
        }

        TileKey station = session.captions().getCaptionTarget(from);

        // One move through the session: two calls could leave the station uncaptioned between them.
        if (!gesture(() -> session.captions().moveCaption(from, to))) return false;

        say(hint, I18n.f("autosetup.ui.setStationLabel", describeTile(station)));

        return true;
    }

    /** The station last clicked or right-clicked, so a label offered next defaults to it. */
    private TileKey lastStationTouched;

    /** The station nearest this square on this page by tile distance (FR-034); ties go to the store's order. */
    private TileKey nearestStation(TileKey from)
    {
        if (from == null || session == null || session.getReducer() == null) return null;

        List<TileKey> stations = new ArrayList<>();

        for (GraphReducer.ReducedPoint point
            : session.getReducer().getPoints().values())
        {
            if (point.isStation() && point.getName() != null && point.getTile() != null) stations.add(point.getTile());
        }

        return nearestOf(from, stations);
    }

    /**
     * The nearest of a set of squares on the same page (FR-034), public and session-free so the rule can be tested
     * alone.
     * @return the nearest on the same page, or null when there is none
     */
    public static TileKey nearestOf(TileKey from, Collection<TileKey> stations)
    {
        if (from == null || from.getPage() == null || stations == null) return null;

        TileKey best = null;
        long closest = Long.MAX_VALUE;

        for (TileKey at : stations)
        {
            if (at == null || !from.getPage().equals(at.getPage())) continue;

            long dx = at.getX() - from.getX();
            long dy = at.getY() - from.getY();

            long away = dx * dx + dy * dy;

            if (away < closest)
            {
                closest = away;
                best = at;
            }
        }

        return best;
    }

    /** Notes a square if it is a station, so the next label defaults to it. */
    void rememberIfStation(TileKey tile)
    {
        if (tile != null && session != null && session.getStore().isStation(tile)) lastStationTouched = tile;
    }

    /** The answer to the take-another-station's-name question for tests, or null to ask. */
    private static volatile Boolean takeAnotherNameAnswerForTests;

    /** @param answer true for Yes, false for No, null to ask again */
    public static void answerTakeAnotherNameForTests(Boolean answer)
    {
        takeAnotherNameAnswerForTests = answer;
    }

    /** The question last put about taking another station's only name (OB-341). */
    private static volatile String takeAnotherNameQuestion;

    /** @return the words of the last such question, for a test (OB-341) */
    public static String takeAnotherNameQuestionForTests()
    {
        return takeAnotherNameQuestion;
    }

    /** Whether a station may show its own name where it shows another station's only caption here, asked (OB-341). */
    private boolean mayTakeAnotherStationsOnlyName(TileKey tile)
    {
        TileKey other = session.captions().getCaptionTarget(tile);

        if (other == null || other.equals(tile) || !session.getStore().isStation(other)) return true;

        Set<TileKey> elsewhere = new LinkedHashSet<>(session.captions().captionsFor(other));

        elsewhere.remove(tile);

        boolean shownOnOtherPages = !elsewhere.isEmpty();

        elsewhere.removeIf(where -> !tile.getPage().equals(where.getPage()));

        if (!elsewhere.isEmpty()) return true;

        String question = I18n.f(shownOnOtherPages ? "autosetup.ui.confirmTakeAnotherStationsName"
            : "autosetup.ui.confirmTakeAnotherStationsOnlyName", describeTile(other), describeTile(tile));

        takeAnotherNameQuestion = question;

        Boolean given = takeAnotherNameAnswerForTests;

        if (given != null) return given;

        // No is the default: Yes takes a name off the diagram.
        return JOptionPane.showOptionDialog(owner(), question,
            I18n.t("autosetup.ui.titleStationLabel"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) == 0;
    }

    void promptStationLabel(TileKey tile, LayoutDiagramComponent component)
    {
        // The user's own text here is replaced only if they say so, named in the question.
        String standing = component == null || component.getLabel() == null
            ? "" : component.getLabel().trim();

        if (!standing.isEmpty() && session.captions().getCaptionTarget(tile) == null)
        {
            // showOptionDialog for TrainControl's button text
            int answer = JOptionPane.showOptionDialog(owner(),
                I18n.f("autosetup.ui.confirmReplaceText", standing),
                I18n.t("autosetup.ui.titleStationLabel"),
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]);

            if (answer != 0) return;
        }

        // A station labeling itself has nothing to ask.
        if (session.getStore().isStation(tile))
        {
            if (!mayTakeAnotherStationsOnlyName(tile)) return;

            applyCaption(tile, tile);
            return;
        }

        // By the name listed, which is made up for a station without one
        Map<String, TileKey> stations = new java.util.TreeMap<>();

        if (session.getReducer() != null)
        {
            for (GraphReducer.ReducedPoint point
                : session.getReducer().getPoints().values())
            {
                if (point.isStation() && point.getName() != null) stations.put(point.getName(), point.getTile());
            }
        }

        List<String> names = new ArrayList<>(stations.keySet());

        if (names.isEmpty())
        {
            say(hint, I18n.t("autosetup.ui.errorNoStationsToLabel"));
            return;
        }

        JComboBox<String> choice = new JComboBox<>(names.toArray(new String[0]));

        // What the square shows, else the station last looked at, not the first name alphabetically.
        TileKey showing = session.captions().getCaptionTarget(tile);

        // The station just clicked, for the next square only (FR-034): consumed here either way.
        if (showing == null)
        {
            showing = lastStationTouched;

            lastStationTouched = null;
        }

        if (showing == null) showing = nearestStation(tile);

        // By square, not name: the list's reduced names differ per way in from the authored one.
        String named = nameInListFor(showing, names);

        if (named != null) choice.setSelectedItem(named);

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.add(new JLabel(I18n.t("autosetup.ui.promptStationLabel")), BorderLayout.NORTH);
        panel.add(choice, BorderLayout.CENTER);

        if (JOptionPane.showConfirmDialog(owner(), panel, I18n.t("autosetup.ui.titleStationLabel"),
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
        {
            return;
        }

        applyCaption(tile, stations.get(choice.getSelectedItem()));
    }

    /** Shows a station's name on a square, or stops, and says so; the caption is the setup's, not the layout file's. */
    void applyCaption(TileKey tile, TileKey station)
    {
        session.captions().setCaption(tile, station);

        say(hint, station == null ? I18n.t("autosetup.ui.clearedStationLabel")
            : I18n.f("autosetup.ui.setStationLabel", describeTile(station)));

        flashMenuTarget();
    }

    /** Which entry of a name list stands for a square (a split station has a name per way in, any will do), or null. */
    private String nameInListFor(TileKey tile, List<String> names)
    {
        if (tile == null) return null;

        // The stored name first, exact for an unsplit station.
        String authored = session.getStore().getPointName(tile);

        if (authored != null && names.contains(authored)) return authored;

        for (String name : names)
        {
            if (tile.equals(session.stations().tileForPointName(name))) return name;
        }

        return null;
    }

    /**
     * Writes a station's name onto the diagram, rebuilding the grid if it went anywhere; no room is the check's to say.
     */
    private void placeLabelFor(TileKey tile)
    {
        String why = session.captions().placeCaption(tile);

        // Says why nothing happened.
        if (why != null)
        {
            say(hint, I18n.f(why, describeTile(tile)));
            return;
        }

        if (onDiagramChanged != null) onDiagramChanged.run();
    }

    /** The window this panel's dialogs belong to (MT-182): `owner()` itself where it is one; null when in none. */
    Window ownerWindow()
    {
        Component anchor = owner();

        if (anchor instanceof Window) return (Window) anchor;

        return SwingUtilities.getWindowAncestor(anchor);
    }

    /** The window this panel lives in, for parenting dialogs: JOptionPane centers over its component, a side strip. */
    Component owner()
    {
        if (askingWindow != null && askingWindow.isShowing()) return askingWindow;

        Window window = SwingUtilities.getWindowAncestor(this);

        if (window != null) return window;

        // A dialog on a menu-only panel can hide behind the main window, which knows whose door is pressed (OB-324).
        if (dialogOwner instanceof Main) return ((Main) dialogOwner).dialogParent();

        return dialogOwner == null ? this : dialogOwner;
    }

    /** This surface's Station Settings window (FR-111). */
    final StationWindows stationWindows;

    /**
     * Opens Station Settings on a square from outside its menu: Control+O, a finding, the track diagram.
     * @param tile the square; somewhere that has no settings is said on the message strip
     * @return the window, or null where there is none to show
     */
    public StationSettingsWindow openStationSettings(TileKey tile)
    {
        if (!offersStationSettings(tile))
        {
            if (tile != null && session.getGraph() != null)
            {
                say(hint, session.getStore().getExcludedPages().contains(tile.getPage()) ? session.whyIgnored(tile)
                    : I18n.t("autosetup.ui.infoNoStationSettings"));
            }
            return null;
        }

        cancelPendingGesture();

        flashSquare(annotations.leaderOf(tile));

        return showTab(stationWindows.station(annotations.leaderOf(tile)), false);
    }

    /**
     * Opens Station Settings on its Train tab (FR-195), from the square's Change Train at... or Place a Locomotive Here...
     * @return the window, or null where there is none to show
     */
    public StationSettingsWindow openTrainTab(TileKey tile)
    {
        if (!offersStationSettings(tile)) return null;

        cancelPendingGesture();

        if (saidThereAreNoLocomotives()) return null;

        return showTab(stationWindows.station(annotations.leaderOf(tile)), true);
    }

    /** No locomotive anywhere: says so, for a door whose window would have none to offer (D443 A, OB-672). */
    private boolean saidThereAreNoLocomotives()
    {
        if (!allLocomotives().isEmpty() || !placedLocomotives().isEmpty()) return false;

        JOptionPane.showMessageDialog(owner(), I18n.t("error.noLocs"));

        return true;
    }

    private static StationSettingsWindow showTab(StationSettingsWindow window, boolean train)
    {
        if (window != null) window.showTab(train);
        return window;
    }

    /** Station Settings..., for the track diagram's menu to carry. */
    public JMenuItem stationSettingsItem(TileKey tile)
    {
        return tileMenus.settingsItem(tile);
    }

    /** Change Train at Bramley... or Place a Locomotive Here..., for the track diagram's menu; null for neither. */
    public JMenuItem trainWindowItem(TileKey tile)
    {
        return tileMenus.trainItem(tile);
    }

    /** @return whether this square has Station Settings: a sensor square autonomy takes notice of */
    public boolean offersStationSettings(TileKey tile)
    {
        if (tile == null || session == null || session.getGraph() == null || session.getReducer() == null) return false;

        if (session.ignores(tile)) return false;

        return session.getReducer().getPoints().containsKey(annotations.leaderOf(tile));
    }

    /** The Station Settings window on screen for this surface, or null. */
    public StationSettingsWindow stationSettingsWindow()
    {
        return stationWindows.stationWindow();
    }

    /** The setup put back under the panel by the editor's undo or redo: read again, Station Settings too (OB-533). */
    public void setupPutBack()
    {
        // Different per side ticked over lists that agree goes with it: the setup put back decides the box
        if (stationWindows.stationWindow() != null) stationWindows.stationWindow().perSideAsked = false;
        refresh();
    }

    /**
     * Whether an editor may open over this surface's Station Settings: what it holds typed applies first, and a refused
     * value keeps it open, saying why.
     */
    public boolean stationSettingsLetGo()
    {
        StationSettingsWindow open = stationWindows.stationWindow();
        return open == null || open.settled();
    }

    /** Closes this surface's windows, whose square may be about to move. */
    public void closeStationWindows()
    {
        stationWindows.closeAll();
    }

    /** A control of a window hit a failure: said, and logged with its stack, as the menus' items do. */
    void reportFailedDoor(RuntimeException ex)
    {
        // The class too: a NullPointerException has no message.
        String said = ex.getMessage() == null || ex.getMessage().trim().isEmpty()
            ? ex.getClass().getSimpleName() : ex.getMessage();

        JOptionPane.showMessageDialog(owner(), I18n.f("error.generic", said));

        if (parentWindow() != null && parentWindow().getModel() != null) parentWindow().getModel().log(ex);
    }

    /**
     * Sets a preset's settings (FR-176) through the window's own doors; false where a new station's name was canceled.
     */
    boolean applyPreset(TileKey tile, StationPreset preset)
    {
        if (!setUsage(tile, preset.stops, preset.runsThrough)) return false;

        session.stations().applyPreset(tile, preset);

        return true;
    }

    /** Flashes a square, where the window could not otherwise show what it is about. */
    void flashSquare(TileKey tile)
    {
        if (tile == null) return;

        if (menuOnly && parentWindow() != null) parentWindow().flashSquare(tile);
        else if (onReveal != null) onReveal.accept(tile);
    }

    /** Draws the marks again, for an outline that changed; nothing about the setup has. */
    void redrawTheMarks()
    {
        if (onAnnotationsChanged != null) onAnnotationsChanged.run();
    }

    /** @return the railway this setup was last built into, which Why Not Moving? asks too, or null */
    Layout builtRailway()
    {
        return layoutSource == null ? null : layoutSource.get();
    }

    /** Runs a question for the railway on the worker Why Not Moving? uses (OB-192). */
    void offTheEventThread(Runnable question)
    {
        WhyRenderer.execute(question);
    }

    /** Why this square stops all, as the check says: a must-turn station with two sides open to arrivals, or null. */
    String whyTheSetupStopsThisSquare(TileKey tile)
    {
        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            if (AutonomyChecks.TERMINUS_WITH_TWO_WAYS_IN.equals(finding.getMessageKey()) && tile.equals(finding.getTile()))
            {
                return I18n.t("autosetup.ui.stationMatrixMustTwoSides");
            }
        }

        return null;
    }

    /** The setup check's findings that say a train at a station could not leave it again (OB-441). */
    private static final Set<String> CANNOT_LEAVE = new HashSet<>(Arrays.asList(
        AutonomyChecks.STATION_REACHES_NOTHING, AutonomyChecks.TERMINUS_STRANDED, AutonomyChecks.COPY_NO_WAY_OUT,
        AutonomyChecks.STATION_AT_THE_END_OF_A_LINE, AutonomyChecks.ARRIVAL_TRAPPED, AutonomyChecks.ARRIVAL_TRAPPED_NO_CLOSING));

    /** What the setup check says, in the findings' words, where a train at this square could not leave again; else null. */
    String whyTrainsCannotLeave(TileKey tile)
    {
        List<AutonomyChecks.Finding> about = new ArrayList<>();

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            if (CANNOT_LEAVE.contains(finding.getMessageKey()) && tile.equals(finding.getTile())) about.add(finding);
        }

        List<String> said = new ArrayList<>();

        for (List<Object[]> rows : AutonomyConfigurationsPanel.findingRows(about, this::describeTile).values())
        {
            for (Object[] row : rows) said.add((String) row[1]);
        }

        return said.isEmpty() ? null : String.join("  ", said);
    }

    /** The window whose control is being pressed (`pressedFrom`), or null. */
    private Window askingWindow;

    /** Runs a window's press: a gesture, whose questions hang off that window while it runs (OB-324). */
    void pressedFrom(Window from, Runnable door)
    {
        askedFrom(from, () -> gesture(door));
    }

    /** The same for a question that waits with the whole program live: what is edited meanwhile is not its to say. */
    private void askedFrom(Window from, Runnable door)
    {
        final Window before = askingWindow;

        askingWindow = from;

        try
        {
            if (parentWindow() != null) parentWindow().pressFromWindow(from, door);
            else door.run();
        }
        finally
        {
            askingWindow = before;
        }
    }

    /** `AutonomySession.changesSoFar` when the setup's changes were last announced (FR-345). */
    final AtomicInteger changesSaid = new AtomicInteger();
    /** Whether a door is running inside `gesture`: one begun in it, as under a question, adds to it. */
    private boolean inGesture;

    /** Runs a gesture's door; where it changed the setup and nothing said so, says so once and answers true (FR-345). */
    boolean gesture(Runnable door)
    {
        final boolean outer = inGesture;
        boolean unsaid = false;
        if (!outer) changesSaid.set(session.changesSoFar());
        inGesture = true;
        try
        {
            door.run();
        }
        finally
        {
            inGesture = outer;
            unsaid = changesSaid.get() != session.changesSoFar();
            // The track diagram says and saves nothing while an editor holds the setup: the edits are the editor's
            if (unsaid && !(menuOnly && parentWindow() != null && parentWindow().isLayoutEditorOpen())) placementChanged(null);
        }
        return unsaid;
    }

    /** A key's door as a gesture; a change the door announced itself still brings the findings up to date (OB-634). */
    private void key(Runnable door)
    {
        final int before = session.changesSoFar();

        if (!gesture(door) && session.changesSoFar() != before) refresh();
    }

    /** Where to parent dialogs when this panel is not in a window of its own. */
    private Component dialogOwner;

    public void setDialogOwner(Component dialogOwner)
    {
        this.dialogOwner = dialogOwner;
    }

    /** Whether this panel only builds menus, with no diagram: a second click's item opens the editor at that square. */
    boolean menuOnly;

    /**
     * Where to find the running layout, when there is one.
     *
     * A supplier rather than a reference, for the reason the session keeps one: `parseAuto` replaces
     * the layout object, and a field captured once goes stale at the first rebuild.
     */
    Supplier<Layout> runningLayout;

    /**
     * Tells this panel where the running layout is.
     *
     * @param source how to fetch it, or null when there is none
     */
    public void setRunningLayoutSource(
        Supplier<Layout> source)
    {
        this.runningLayout = source;
    }
    /**
     * The "arrived from" sides as a list: where the tail of the train standing here lies, offering the railway's sides
     * (`ArrivalSidePrompt.sidesOf`).  The station menu shows it where one click cannot change the side.
     *
     * @param target the square
     * @return the menu, or null when no train is standing here
     */
    public JMenu buildArrivedFromMenu(final TileKey target)
    {
        return tileMenus.buildArrivedFromMenu(target);
    }

    /**
     * Delegates to `EditorTileMenus.addFacingItems`, for the editor's menu and the track diagram's (FR-181).
     * @return whether a locomotive stands here, so anything was added
     */
    public boolean addFacingItems(JPopupMenu menu, final TileKey target)
    {
        return tileMenus.addFacingItems(menu, target);
    }

    /** Writes the road the tail lies along (null for Not Known) to the setup and to the train on the railway. */
    void recordTailRoad(TileKey target, List<Edge> road)
    {
        String names = StandingTrains.namesOfRoad(road);

        session.trains().setArrivedAlong(target, names);

        Layout now = runningLayout == null ? null : runningLayout.get();

        if (now != null)
        {
            org.traincontrol.automation.Point on = pointOnTheLayout(now, target);

            if (on != null) on.setArrivedAlong(names == null ? null : now.standingTrains().roadNamed(names));
        }
    }

    /**
     * Hands the next click to the tail of the train at `target`: its crossable sensors outlined; a click picks a road.
     */
    void armTailPick(TileKey target)
    {
        // Handed over, Station Settings comes back on Train Placement, where the pick began
        if (handedToTheEditor(target, panel ->
        {
            panel.openTrainTab(target);
            panel.armTailPick(target);
        })) return;

        Layout running = runningLayout == null ? null : runningLayout.get();

        if (running == null || session.getStationIndex() == null) return;

        org.traincontrol.automation.Point point = pointOnTheLayout(running, target);

        if (point == null || point.getCurrentLocomotive() == null) return;

        String side = point.getArrivedFrom() != null ? point.getArrivedFrom() : session.getArrivedFrom(target);

        tailPicks.clear();

        for (TailCrossedPrompt.Choice choice : TailCrossedPrompt.choicesFor(running, point, side,
            point.getCurrentLocomotive().getTrainLength(), session.stations()::baseNameOf))
        {
            TileKey square = session.getStationIndex().squareOf(choice.getFarthest());

            if (square == null) continue;

            tailPicks.computeIfAbsent(square, k -> new ArrayList<>()).add(choice);
        }

        if (tailPicks.isEmpty()) return;

        tailFor = target;

        highlightedSignals.clear();
        highlightedSignals.addAll(tailPicks.keySet());

        waitFor(I18n.f("autosetup.ui.promptClickTailCrossed", describeTile(target)));
        refresh();
        // After this turn, once the prompt has its lines (two in German)
        final List<TileKey> outlined = new ArrayList<>(tailPicks.keySet());
        if (onShowAboveTheNotice != null) SwingUtilities.invokeLater(() -> onShowAboveTheNotice.accept(outlined));
    }

    /**
     * Ends the tail pick for `station` and its outlines (MT-959), keeping a road already picked; whether one waited.
     */
    boolean endTailPick(TileKey station)
    {
        if (station == null || !station.equals(tailFor)) return false;

        dropTailPick();

        backToEditing();

        refresh();

        return true;
    }

    /** Lets go of the tail pick and what it outlined: every way it ends comes here. */
    void dropTailPick()
    {
        if (tailFor != null) highlightedSignals.clear();

        tailFor = null;
        tailPicks.clear();
    }

    TileKey tailFor;

    /** The sensors that click may land on, with the road each means. */
    final Map<TileKey, List<TailCrossedPrompt.Choice>> tailPicks = new LinkedHashMap<>();

    /** The square whose tail a click is awaited for, or null. */
    public TileKey tailPickFor()
    {
        return tailFor;
    }

    /** For tests: the squares outlined for that click, in order found. */
    public Set<TileKey> tailPickSquares()
    {
        return Collections.unmodifiableSet(tailPicks.keySet());
    }

    /** Goes to a link's other end: a scroll and flash on this page, else the jump hook; the deep menu always jumps. */
    void goToLink(TileKey partner)
    {
        if (partner == null) return;

        if (!menuOnly && onThisPage(partner))
        {
            if (onReveal != null) onReveal.accept(partner);

            return;
        }

        if (onJumpToLink != null) onJumpToLink.accept(partner);
        else if (onJumpToPage != null) onJumpToPage.accept(partner);
    }

    String linkLabel(TileKey tile)
    {
        if (tile == null) return "";

        String named = session.getStore().getLinkName(tile);

        return named == null || named.trim().isEmpty() ? tile.toString() : named;
    }

    /**
     * Leaving the page for a link's other end: the user's choice, so unsaved work is asked about (unlike onJumpToPage).
     */
    private Consumer<TileKey> onJumpToLink;

    void setOnJumpToLink(Consumer<TileKey> action)
    {
        this.onJumpToLink = action;
    }

    public void setMenuOnly(boolean menuOnly)
    {
        this.menuOnly = menuOnly;
    }

    /**
     * How many things must be fixed, in words agreeing with the number.
     * @return the line under the findings
     */
    public static String blockingCountText(int errors)
    {
        return errors == 1 ? I18n.t("autosetup.ui.labelBlockingCountOne") : I18n.f("autosetup.ui.labelBlockingCount", errors);
    }

    /** @return whether this had to be handed to the editor, and so must not be started here */
    boolean needsTheGrid(TileKey tile)
    {
        if (!menuOnly) return false;

        if (onJumpToPage != null) onJumpToPage.accept(tile);

        return true;
    }

    /**
     * Hands a pick to the editor from the track diagram (OB-571), opened on the station with its Station Settings.
     */
    boolean handedToTheEditor(TileKey station, Consumer<AutonomyEditorPanel> then)
    {
        if (!menuOnly) return false;
        final Main main = parentWindow();
        final StationSettingsWindow here = stationWindows.openOn(station);
        if (main == null) return true;
        if (here != null) here.handedOver = true;
        // The opening settles and closes this window, as every door into the editor does
        main.openAutonomyEditor(station, panel ->
        {
            panel.openStationSettings(station);
            then.accept(panel);
        });
        return true;
    }

    /** An exclusive answer to a square's question as a radio item; with no group a plain item, as Change Direction. */
    JMenuItem radio(ButtonGroup group, String text, String tooltipKey,
        boolean on, final Runnable action)
    {
        JMenuItem menuItem = group == null ? new JMenuItem(text) : new JRadioButtonMenuItem(text, on);

        if (tooltipKey != null) menuItem.setToolTipText(TooltipText.wrapped(I18n.t(tooltipKey)));

        if (group != null) group.add(menuItem);

        menuItem.addActionListener(e ->
        {
            if (refusedWhileRunning()) return;

            // Said whatever was written: a facing may turn the train on the railway alone
            if (!gesture(action)) placementChanged(null);

            flashMenuTarget();
        });

        return menuItem;
    }

    /** Applies the turning answer, clearing both flags and writing only what is meant, so "may" and "must" agree. */
    void setTurning(TileKey tile, boolean may, boolean must)
    {
        session.stations().setTurning(tile, may, must);
    }

    /** Opens or shuts one side of a station to arriving trains (`SetupStations.setArrivalAllowed`). */
    void setArrivalAllowed(TileKey tile, TilePorts.Side side, boolean allowed)
    {
        session.stations().setArrivalAllowed(tile, side, allowed);
    }

    /** Applies Station Settings' two boxes (FR-111) as the station's kind; false where its new name was canceled. */
    boolean setUsage(TileKey tile, boolean stops, boolean runsThrough)
    {
        // A nameless sensor is named as it becomes a station (FR-120); Cancel or blank changes nothing.
        if (stops && !session.getStore().isStation(tile) && !hasAName(tile) && !askTheNewStationsName(tile))
        {
            return false;
        }

        session.stations().setStopsAndRunsThrough(tile, stops, runsThrough);

        // A new station gets its name on the diagram at once (OB-310).
        if (stops) captionIfNone(tile);

        // A demoted sensor keeps its "terminus" flag, read only of stations, and its active state.

        return true;
    }

    /** True while Station Settings sets several stations in turn (FR-052): a question then names its square. */
    boolean oneOfSeveral;

    /** Asks for a new station's name (FR-120): message and text so far to the answer, null for Cancel. */
    private java.util.function.BiFunction<String, String, String> askForAName =
        (message, typed) -> JOptionPane.showInputDialog(owner(), message, typed);

    private boolean hasAName(TileKey tile)
    {
        String name = session.getStore().getPointName(tile);
        return name != null && !name.trim().isEmpty();
    }

    /** Asks a sensor becoming a station for its name (FR-120) until usable, and names it; false for Cancel or blank. */
    private boolean askTheNewStationsName(TileKey tile)
    {
        String prompt = oneOfSeveral ? I18n.f("autosetup.ui.promptNewStationNameAt", describeTile(tile))
            : I18n.t("autosetup.ui.promptNewStationName");
        String message = prompt;
        String typed = "";

        while (true)
        {
            String answer = askForAName.apply(message, typed);

            if (answer == null || SetupStations.asAName(answer).isEmpty()) return false;

            String refused = applyName(tile, answer);

            if (refused == null) return true;

            message = refused + "  " + prompt;
            typed = SetupStations.asAName(answer);
        }
    }

    void setAllBranches(TileKey tile, Direction direction)
    {
        session.directions().setDirection(new LinkedHashSet<>(Arrays.asList(tile)), direction);

        // The arrows, not the diagram (MT-334): rebuilding every label for a restriction flashes.
        annotationsChanged();
    }

    /** A stored number for a point, or the value meaning "not set". */
    int number(TileKey tile, String key, int fallback)
    {
        Object value = session.stations().getPointProperty(tile, key);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    /** Sets the speed multiplier from what was typed (`SetupStations.setSpeedPercent`); why refused, or null. */
    String applyPercent(TileKey tile, String entered)
    {
        try
        {
            String refused = session.stations().setSpeedPercent(tile, Integer.parseInt(entered.trim()));

            if (refused != null) return refused;
        }
        catch (NumberFormatException e)
        {
            return I18n.t("autolayout.ui.errorInvalidSpeedMultiplier");
        }

        return null;
    }

    /** One station's row height in the blocked-points picker, and so one wheel notch. */
    static final int BLOCKED_ROW_HEIGHT = 24;

    /**
     * The Pick on the Diagram button as the "nothing to list" message shows it, grayed (MT-376), for a test.
     * @return a disabled button carrying the option's own words
     */
    public static JButton nothingToPickButton()
    {
        JButton button = new JButton(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"));

        button.setEnabled(false);

        return button;
    }

    /**
     * `whyNotABlocker`, for a test (MT-376).
     * @return the refusal, or null when the square would be accepted
     */
    public String whyNotABlockerForTest(TileKey station, TileKey tile)
    {
        return whyNotABlocker(station, tile);
    }

    /** Hands the next click to this station's blocking list (FR-025): one method for both doors into the gesture. */
    void armBlockerPick(TileKey station)
    {
        if (handedToTheEditor(station, panel -> panel.armBlockerPick(station))) return;
        // One-Way Run down first, or it would take the pick's clicks
        putOneWayRunDown();
        blockingFor = station;
        waitFor(I18n.f("autosetup.ui.promptClickBlocker", describeTile(station)));

        refresh();
    }

    /** Why a clicked square cannot hold this station back (FR-025): unrouted, or the station (OB-083); or null. */
    String whyNotABlocker(TileKey station, TileKey tile)
    {
        if (tile == null || station == null) return I18n.t("autosetup.ui.errorNotABlockablePoint");

        if (tile.equals(station) || station.equals(session.captions().getCaptionTarget(tile)))
        {
            return I18n.f("autosetup.ui.errorBlockerIsTheStation", describeTile(station));
        }

        if (session.getReducer() == null
            || !session.getReducer().getPoints().containsKey(tile))
        {
            return I18n.t("autosetup.ui.errorNotABlockablePoint");
        }

        // A station, as the list offers (MT-376), so both doors refuse alike; a stored entry is accepted.
        if (!session.getStore().isStation(tile)
            && !session.getStore().getBlockingPoints(station).contains(tile))
        {
            return I18n.f("autosetup.ui.errorBlockerNotAStation", describeTile(tile));
        }

        return null;
    }

    /**
     * Control+H: the square's Station Settings with its Home list dropped open (FR-337).
     * @param tile the square to set a home on, ignored when null
     */
    public void promptHomeFor(TileKey tile)
    {
        if (tile == null || session == null || session.getGraph() == null) return;

        if (heldByARun()) return;

        // A gesture in progress is put down first, as the menu does.
        cancelPendingGesture();

        // Only where the menu offers a home (`offersAHome`), or the key would home a train on a non-station.
        if (!offersAHome(tile))
        {
            // Its own reason
            say(hint, session.ignores(tile) ? session.whyIgnored(tile)
                : I18n.t("autosetup.ui.infoNotAStationForAHome"));

            return;
        }

        if (saidThereAreNoLocomotives()) return;

        StationSettingsWindow settings = openStationSettings(tile);
        if (settings != null) settings.dropHomeOpen();
    }

    /**
     * Whether the right-click menu offers a home here, asking the menu's questions in its order; public so a test can
     * compare key and menu (`regression.testControlNAsksTheMenusQuestion`).
     * @return whether the menu offers the item
     */
    public boolean offersAHome(TileKey tile)
    {
        // The squares that take a maximum train length: a station's Point.
        return offersAMaximumTrainLength(tile);
    }

    /** Makes this locomotive the square's home, or none for null, after the warnings a home can raise. */
    void applyHome(TileKey tile, String picked)
    {
        // A home it cannot rest at is warned about, not refused (OB-022): the track may not be finished.
        if (picked != null && !mayRestHere(tile, picked) && !confirmedAnyway(picked, tile)) return;

        // A locomotive at home elsewhere is warned about: setting this one moves it, never silently.
        TileKey already = picked == null ? null : session.trains().homeElsewhere(tile, picked);

        if (already != null && JOptionPane.showOptionDialog(owner(),
            I18n.f("autolayout.ui.confirmHomeIsAlreadySet", picked, describeTile(already)),
            I18n.t("autolayout.ui.dialogSetHomeLocomotive"),
            JOptionPane.YES_NO_OPTION, JOptionPane.PLAIN_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[0]) != JOptionPane.YES_OPTION)
        {
            return;
        }

        // Which way it should face there, where unknown (OB-282: *"prompt the user for the direction"*); dismissed sets
        // no home.
        TilePorts.Side facing = null;

        // Asked exactly when the session has no answer (the railway first).
        if (picked != null && session.trains().knownHomeFacing(tile, picked) == null)
        {
            Set<TilePorts.Side> canHold = session.trains().homeFacingsFor(tile);

            if (FacingPrompt.wouldAsk(canHold))
            {
                facing = FacingPrompt.forHome(canHold, picked, describeTile(tile), owner());

                if (facing == null) return;
            }
        }

        // Through setHome, which sweeps the locomotive's other homes.
        session.trains().setHome(tile, picked, facing);
    }

    /** Whether this locomotive could come to rest here, by the running layout; yes before one is loaded. */
    private boolean mayRestHere(TileKey tile, String locomotive)
    {
        Layout layout = layoutSource == null ? null : layoutSource.get();

        if (layout == null || parentWindow() == null) return true;

        org.traincontrol.automation.Point point = pointOnTheLayout(layout, tile);

        if (point == null) return true;

        Locomotive loc = parentWindow().getModel() == null ? null : parentWindow().getModel().getLocByName(locomotive);

        if (loc == null) return true;

        // Only the cannot-rest reason, so a new reason does not start warning here.
        return !"autolayout.errorHomeCannotRestHere".equals(
            org.traincontrol.automation.HomeStaging.whyNotAHome(loc, point));
    }

    /** Asks whether to set an unreachable home, defaulting to No. */
    private boolean confirmedAnyway(String locomotive, TileKey tile)
    {
        return JOptionPane.showOptionDialog(owner(),
            I18n.f("autolayout.ui.confirmCannotBeHomeHere", locomotive, describeTile(tile)),
            I18n.t("autolayout.ui.dialogSetHomeLocomotive"),
            JOptionPane.YES_NO_OPTION, JOptionPane.PLAIN_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) == JOptionPane.YES_OPTION;
    }

    /** Every locomotive the control station knows about. */
    List<String> allLocomotives()
    {
        return locomotiveNames == null ? Collections.<String>emptyList() : locomotiveNames.get();
    }

    /**
     * The layout's trains, for the Home list; its picker has the roster, and an unplaced train's home acts once placed.
     */
    List<String> placedLocomotives()
    {
        List<String> out = new ArrayList<>();

        if (session.getReducer() == null) return out;

        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            String at = locomotiveAt(tile);

            if (at != null && !out.contains(at)) out.add(at);
        }

        return out;
    }

    /** The running layout's Point for a square, preferring the copy holding a train. */
    org.traincontrol.automation.Point pointOnTheLayout(
        Layout layout, TileKey tile)
    {
        org.traincontrol.automation.Point first = null;

        for (String name : session.getStationIndex().pointNamesAt(tile))
        {
            org.traincontrol.automation.Point one = layout.getPoint(name);

            if (one == null) continue;

            if (one.getCurrentLocomotive() != null) return one;

            if (first == null) first = one;
        }

        return first;
    }

    /** The main window: told by setMainWindow inside the layout editor's JFrame, else found up the tree. */
    Main parentWindow()
    {
        if (mainWindow != null) return mainWindow;

        Window window = SwingUtilities.getWindowAncestor(this);

        while (window != null && !(window instanceof Main)) window = window.getOwner();

        return window instanceof Main ? (Main) window : null;
    }

    /** @param window the main window, for the surfaces that are not inside it */
    public void setMainWindow(Main window)
    {
        this.mainWindow = window;
    }

    private Main mainWindow;

    /**
     * The Is Active tick (FR-117): train and setup through the window's door, else the setup alone; then the railway.
     */
    void setActive(String name, boolean active)
    {
        Main window = parentWindow();

        Locomotive train = window == null || window.getModel() == null ? null : window.getModel().getLocByName(name);

        if (window != null && train != null)
        {
            window.pressIsActive(session, train, active);
        }
        else
        {
            try
            {
                session.fold().setLocomotivePaused(name, !active);
            }
            catch (IOException cannotSave)
            {
                throw new IllegalStateException(cannotSave.getMessage(), cannotSave);
            }
        }

        setupChanged();
    }

    public String locomotiveAt(TileKey tile)
    {
        return session == null ? null : session.trains().getLocomotiveNameAt(tile);
    }

    /** Puts this locomotive on the square: the one placement door, whichever control chose it (OB-373). */
    void placeLocomotive(TileKey tile, String name)
    {
        // Lifted off everywhere, excluded pages too; heading read first, else the facing is the last occupant's.
        TilePorts.Side heading = session.facingOf(name);

        if (heading == null) heading = session.trains().headingOfALiftedTrain(name);

        Layout running = layoutSource == null ? null : layoutSource.get();

        // What it had on the railway, which the tail question starts from
        org.traincontrol.automation.Point wasOn = standingOn(running, name);
        final List<Edge> roadBefore = wasOn == null ? null : wasOn.getArrivedAlong();
        final String sideBefore = wasOn == null ? null : wasOn.getArrivedFrom();
        final boolean sameSquare = wasOn != null && session.getStationIndex() != null
            && tile.equals(session.getStationIndex().squareOf(wasOn));

        // The trains standing here leave with this placement, and the setup's other squares for them
        Set<String> leaving = trainsLeaving(tile, name);

        for (TileKey stale : otherSquaresOf(leaving, tile)) session.trains().placeLocomotive(stale, null);

        final Set<String> named = new LinkedHashSet<>(Collections.singleton(name));

        named.addAll(leaving);

        session.trains().placeLocomotive(tile, name);

        // Over the copies it could leave (OB-284), as a paste records it.
        session.trains().setFacing(tile, AutonomySession.facingAfterAPaste(
            session.trains().departableFacingsFor(tile, running), heading, null));

        // Every hand-placement door records the side it came in by (`behaviour/facing.md`); the rebuild carries it onto
        // the railway
        final String side = arrivalSideFor(tile, running, heading);

        if (side != null) session.setArrivedFrom(tile, side);

        // Named (MT-337): only the rebuild puts the train on the railway.  The displaced ones too, as Remove names its
        // train, or the rebuild puts them back over this one (OB-416).
        placementChanged(named);

        if (side != null && trainBeingDropped == null) askWhereTheTailIsOnceBuilt(tile, name, side, roadBefore, sameSquare,
            sideBefore);
    }

    /**
     * The side a train put here by hand came in by: `ArrivalSidePrompt.suggestedFor`, else the square's first; or null.
     */
    private String arrivalSideFor(TileKey tile, Layout running,
        TilePorts.Side heading)
    {
        org.traincontrol.automation.Point point = running == null ? null : pointOnTheLayout(running, tile);

        if (point == null) return null;

        List<TilePorts.Side> sides = session.stations().unbarredArrivalSides(tile);

        String side = ArrivalSidePrompt.suggestedFor(running, point,
            heading == null ? null : heading.name(), false, sides);

        List<String> all = ArrivalSidePrompt.choicesFor(running, point, sides);

        return side != null || all.isEmpty() ? side : all.get(0);
    }

    /**
     * Asks where the tail lies (`TailCrossedPrompt.recordTheTail`) once the rebuild placed the train, off the asker.
     */
    private void askWhereTheTailIsOnceBuilt(final TileKey tile, final String name, final String side,
        final List<Edge> roadBefore, final boolean sameSquare, final String sideBefore)
    {
        final Window asker = askingWindow;
        final AutonomySession asked = session;

        SwingUtilities.invokeLater(() -> askedFrom(asker, () ->
        {
            Main ui = parentWindow();
            Layout running = layoutSource == null ? null : layoutSource.get();
            org.traincontrol.automation.Point point = standingOn(running, name);

            if (ui == null || session != asked || ui.aRunHoldsTheSetup() || point == null
                || session.getStationIndex() == null || !tile.equals(session.getStationIndex().squareOf(point)))
            {
                return;
            }

            boolean stands = TailCrossedPrompt.recordTheTail(session, tile, running, point, side, name, roadBefore,
                sameSquare, sideBefore, ui, menuOnly ? ui.frame() : owner(),
                saved -> AutonomyReport.show(owner(), saved));

            // Nothing was written in a run, whose declined rebuild would report an edit not applied
            if (stands && !ui.isAutonomyBusy()) placementChanged(null);
        }));
    }

    /** The copy this train stands on in the railway, or null. */
    private static org.traincontrol.automation.Point standingOn(Layout running, String name)
    {
        if (running == null || name == null) return null;

        for (org.traincontrol.automation.Point each : running.getPoints())
        {
            if (each.getCurrentLocomotive() != null && name.equals(each.getCurrentLocomotive().getName())) return each;
        }

        return null;
    }

    /**
     * The trains leaving a square but `arriving`: the railway's there, and the setup's unless a run moved it (OB-416).
     */
    private Set<String> trainsLeaving(TileKey tile, String arriving)
    {
        Layout running = layoutSource == null ? null : layoutSource.get();

        String inTheSetup = locomotiveAt(tile);
        org.traincontrol.automation.Point itsCopy = standingOn(running, inTheSetup);

        Set<String> leaving = new LinkedHashSet<>(Arrays.asList(
            session.trains().trainOnTheRailway(tile, running), itsCopy == null || session.getStationIndex() == null
                || tile.equals(session.getStationIndex().squareOf(itsCopy)) ? inTheSetup : null));

        leaving.remove(null);
        leaving.remove(arriving);

        return leaving;
    }

    /** The other squares the setup still places these trains on, cleared by the doors so the rebuild takes them off. */
    private List<TileKey> otherSquaresOf(Set<String> trains, TileKey tile)
    {
        List<TileKey> out = new ArrayList<>();

        for (Map.Entry<TileKey, String> placed : session.trains().placementsAutonomyWillWrite().entrySet())
        {
            if (!placed.getKey().equals(tile) && trains.contains(placed.getValue())) out.add(placed.getKey());
        }

        return out;
    }

    /** Control+V places the main window's selected locomotive on the square, Delete removes its train (FR-200). */
    public void placeOrRemoveByKey(TileKey tile, boolean place)
    {
        tileMenus.clickByKey(tile, place);
    }

    /** Takes the trains leaving a square off it (`trainsLeaving`). */
    void removeLocomotive(TileKey tile)
    {
        Set<String> named = trainsLeaving(tile, null);

        for (TileKey stale : otherSquaresOf(named, tile)) session.trains().placeLocomotive(stale, null);

        session.trains().placeLocomotive(tile, null);

        // Unnamed, the rebuild puts them straight back.
        placementChanged(named);
    }

    /** The train being dragged onto a square, for the length of `dropTrain`; null otherwise. */
    private String trainBeingDropped;

    /** Station Settings' Train tab's list: "none", the train here, then those autonomy runs elsewhere, marked (OB-574). */
    List<String> trainChoices(TileKey tile, String none)
    {
        List<String> names = new ArrayList<>();
        String here = locomotiveAt(tile);

        names.add(none);
        if (here != null) names.add(here);

        for (String name : placedLocomotives())
        {
            if (!name.equals(here)) names.add(I18n.f("autosetup.ui.locomotiveElsewhere", name));
        }

        return names;
    }

    /** The rest of the roster, which that list leaves to its Another Locomotive... picker. */
    List<String> trainsLeftOut(TileKey tile)
    {
        List<String> out = new ArrayList<>(allLocomotives());

        out.removeAll(placedLocomotives());
        out.remove(locomotiveAt(tile));

        return out;
    }

    /** The plain name behind a row of that list. */
    String withoutMark(String chosen)
    {
        return unmark(chosen, placedLocomotives());
    }

    /**
     * Whether a train may be dragged from one square to another (FR-160): a square autonomy does not ignore, a station,
     * nothing running or armed, and what the window's paste asks (`canTrainLandOn`), so a green mark means the train
     * lands on that square.
     */
    public boolean canDropTrain(TileKey from, TileKey to)
    {
        if (session == null || from == null || to == null || to.equals(from)) return false;

        if (from.getPage() == null || !from.getPage().equals(to.getPage())) return false;

        if (locomotiveAt(from) == null || !session.getStore().isStation(to) || session.ignores(from) || session.ignores(to))
        {
            return false;
        }

        if (anythingIsArmed() || setupIsHeldByARun()) return false;

        // Without a railway to paste onto the editor's Place does the placing, and asks the railway nothing
        Main window = parentWindow();

        return window == null || window.getModel() == null || !window.getModel().hasAutoLayout()
            || window.canTrainLandOn(locomotiveAt(from), to);
    }

    /** Whether a tool or a half-made gesture is waiting for a click, which a press on a train then belongs to. */
    public boolean isAToolArmed()
    {
        return anythingIsArmed() || pickReturning;
    }

    /** Whether a run holds the setup, asked without saying anything: a drag is simply not offered then (FR-160). */
    public boolean setupIsHeldByARun()
    {
        Main window = parentWindow();
        return window != null && window.aRunHoldsTheSetup();
    }

    /**
     * Moves the train standing on a square to another station as a copy and paste of it does (FR-160): through the
     * window's paste, which walks the road, picks the copy and records the facing and the tail.  Where no railway is
     * loaded to paste onto, through the editor's Place, with no tail question.  Nothing happens, and nothing is said,
     * where `canDropTrain` says no, and the drag never waits on a question a paste would ask.
     */
    public boolean dropTrain(TileKey from, TileKey to)
    {
        if (!canDropTrain(from, to)) return false;

        String name = locomotiveAt(from);

        Main window = parentWindow();

        if (window != null && window.getModel() != null && window.getModel().hasAutoLayout())
        {
            boolean landed = window.dropTrainByPaste(name, to);

            // Whatever the paste did to the setup is drawn and rebuilt, landed or not
            placementChanged(Collections.singletonList(name));

            return landed;
        }

        trainBeingDropped = name;

        try
        {
            placeLocomotive(to, name);
        }
        finally
        {
            trainBeingDropped = null;
        }

        return true;
    }

    /** Redraws a placement, grid and running layout (OB-034, OB-035); `placementsEdited` wrote the setup only. */
    void placementChanged(Collection<String> placementsEdited)
    {
        // Which trains the setup has a newer answer about; a required argument, so every call site decides.
        if (placementsEdited != null)
        {
            for (String name : placementsEdited)
            {
                if (name != null) placementsJustEdited.add(name);
            }
        }

        // Both, as both are on screen (MT-125); the rebuild declines while autonomy is busy.
        setupChanged();

        refresh();
    }

    /** The plain name behind a marked row, matched against the names, not parsed (a name may hold a mark); or null. */
    private String unmark(String chosen, List<String> placed)
    {
        for (String name : placed)
        {
            if (chosen.equals(I18n.f("autosetup.ui.locomotiveElsewhere", name))) return name;
        }

        return chosen;
    }

    /** Allowed trains (FR-111), the square's list or one cell, asking about a home it would break; false where kept. */
    boolean setWhichTrains(TileKey tile, TilePorts.Side side, boolean through, AutonomySession.WhichTrains which)
    {
        List<String> listed = side == null ? session.stations().getTrainList(tile) : session.stations().getTrainList(tile, side, through);
        if (which != AutonomySession.WhichTrains.ALL && !through && !prompts.homeMayBeBroken(tile, listed, which))
        {
            return false;
        }

        if (side == null) session.stations().setWhichTrains(tile, which);
        else session.stations().setWhichTrains(tile, side, through, which, listed);

        return true;
    }

    /**
     * The home this train list would break, or null: allowed, but shown rather than found at the end of a run.  Read in
     * the list's mode (FR-121): a named home where it shuts out, an unnamed one where it allows only.
     */
    public static String homeBrokenBy(String home, List<String> chosen, boolean allowOnly)
    {
        if (home == null || chosen == null) return null;
        return chosen.contains(home) != allowOnly ? home : null;
    }

    /**
     * What the home list offers (MT-112): "None", the station's current home if autonomy no longer runs it (or OK would
     * clear it unasked, a combo cannot preselect what it lacks), then the locomotives autonomy runs.
     */
    public static List<String> homeChoices(String none, List<String> placed, String current)
    {
        List<String> names = new ArrayList<>();

        names.add(none);
        if (placed != null) names.addAll(placed);
        names.subList(1, names.size()).sort(String.CASE_INSENSITIVE_ORDER);

        if (current != null && !names.contains(current)) names.add(1, current);

        return names;
    }

    /**
     * Names a square from outside its menu, for the editor's Control+S (MT-257).
     * @param tile the square to name, ignored when null
     */
    public void promptNameFor(TileKey tile)
    {
        if (heldByARun()) return;

        // A gesture in progress is put down first.
        cancelPendingGesture();

        if (canBeNamed(tile)) key(() -> promptName(tile));
    }

    /**
     * Whether the menu offers Show a Station Name Here, live, on this square (FR-086), by the menu's own questions;
     * public so a test can compare key and menu (`regression.testControlNAsksTheMenusQuestion`).
     * @return whether the menu offers the item, enabled
     */
    public boolean offersAStationName(TileKey tile)
    {
        if (tile == null || session == null || session.getGraph() == null) return false;

        LayoutDiagramComponent onPage = componentAt(tile);

        // Only where the running diagram draws
        if (pageOf(tile) != null && (onPage == null || onPage.isText())) return session.captions().isInTheDrawnArea(tile);

        if (session.ignores(tile)) return false;

        if (menuOnly || !mayCarryACaption(onPage) || !session.captions().isInTheDrawnArea(tile)) return false;

        return !(session.getStore().isStation(tile) && tile.equals(session.captions().getCaptionTarget(tile)));
    }

    /**
     * Control+N: shows a station's name on a square where `offersAStationName` says the menu would (FR-086; MT-397:
     * *"let's add a hotkey for 'show station name here' too"*).
     * @param tile the square under the pointer, ignored when null
     */
    public void showStationNameFor(TileKey tile)
    {
        if (tile == null || menuOnly || session == null || session.getGraph() == null) return;

        if (heldByARun()) return;

        cancelPendingGesture();

        if (!offersAStationName(tile))
        {
            if (session.ignores(tile)) say(hint, session.whyIgnored(tile));

            return;
        }

        key(() -> promptStationLabel(tile, componentAt(tile)));
    }

    /**
     * Control+E: the length of the square under the pointer (FR-066), asked by `offersALength` and written where the
     * menu writes, the run's leader, or a run would be counted twice.  Where the menu offers nothing it says so
     * (MT-313).
     * @param tile the square to measure, ignored when null
     */
    public void promptLengthFor(TileKey tile)
    {
        key(() -> prompts.promptLengthFor(tile));
    }

    /**
     * Where a length typed for this square lands with nothing selected, or null: the menu's target, the run's leader,
     * not the pointer's (`regression.testControlEAsksTheMenusQuestion`).
     * @return the square the length would be written to, or null when nothing would be asked
     */
    public TileKey squareTheLengthWouldGoOn(TileKey tile)
    {
        return offersALength(tile) ? annotations.leaderOf(tile) : null;
    }

    /**
     * Whether Set Length... is on this square's menu, and so whether Control+E means anything: `buildTileMenu`'s early
     * returns, asked rather than repeated (`regression.testControlEAsksTheMenusQuestion`).
     */
    public boolean offersALength(TileKey tile)
    {
        if (tile == null || session == null || session.getGraph() == null) return false;

        LayoutDiagramComponent onPage = componentAt(tile);

        if (pageOf(tile) != null && (onPage == null || onPage.isText())) return false;

        return !session.ignores(tile);
    }

    /**
     * Control+B: the maximum train length of the station under the pointer (Adam: *"map it to the station maximum train
     * length, and add a tooltip."*), where `offersAMaximumTrainLength` allows; a refusal says which reason.
     */
    public void promptMaxTrainLengthFor(TileKey tile)
    {
        if (!keyActsOn(tile, this::offersAMaximumTrainLength, "autosetup.ui.infoNotAStationHere")) return;

        key(() -> prompts.promptNumber(squareTheMaximumWouldGoOn(tile), "maxTrainLength",
            "autolayout.ui.promptEnterMaxTrainLength", 0));
    }

    /** Whether a key may ask the menu's question `offers`; where it may not, it says why (else `nothingHere`). */
    boolean keyActsOn(TileKey tile, Predicate<TileKey> offers, String nothingHere)
    {
        if (heldByARun()) return false;

        cancelPendingGesture();

        if (offers.test(tile)) return true;

        if (tile != null && session != null && session.getGraph() != null)
        {
            say(hint, session.ignores(tile) ? session.whyIgnored(tile) : I18n.t(nothingHere));
        }

        return false;
    }

    /**
     * Where a maximum typed for this square lands, or null: the menu's target
     * (`regression.testControlBAsksTheMenusQuestion`).
     * @param tile the square under the pointer
     * @return the square the maximum would be written to, or null when nothing would be asked
     */
    public TileKey squareTheMaximumWouldGoOn(TileKey tile)
    {
        return offersAMaximumTrainLength(tile) ? annotations.leaderOf(tile) : null;
    }

    /**
     * Whether Maximum Train Length is on this square's menu (MT-313): `offersALength`, a Point, and a station.
     */
    public boolean offersAMaximumTrainLength(TileKey tile)
    {
        if (!offersALength(tile)) return false;

        TileKey target = annotations.leaderOf(tile);

        return session.getReducer() != null
            && session.getReducer().getPoints().containsKey(target)
            && session.getStore().isStation(target);
    }

    /**
     * Whether this square can be named: the menu's own question (MT-313).
     */
    public boolean canBeNamed(TileKey tile)
    {
        return session != null && session.trains().canBeNamed(tile);
    }

    /** Asks for a square's name and writes it (MT-257); others go through `promptNameFor`. */
    void promptName(TileKey tile)
    {
        String current = session.getStore().getPointName(tile);

        String name = JOptionPane.showInputDialog(owner(),
            I18n.t("autosetup.ui.promptPointName"), current == null ? "" : current);

        if (name == null) return;

        if (name.contains("\""))
        {
            JOptionPane.showMessageDialog(owner(), I18n.t("autosetup.ui.warnQuotesStrippedFromName"));
        }

        // A name ending like a builder copy's, or another square's, is refused, and said.
        String refused = applyName(tile, name);

        if (refused != null) JOptionPane.showMessageDialog(owner(), refused);
    }

    /** Names the square as typed, every naming door's one path (OB-578); why the name is refused, or null. */
    String applyName(TileKey tile, String typed)
    {
        String name = SetupStations.asAName(typed);
        String refused = session.stations().whyNotNamed(tile, name);

        if (refused != null) return refused;

        // Cannot fail: captions point at the square.
        session.stations().setPointName(tile, name);
        captionIfNone(tile);

        return null;
    }

    /** A station's name goes on the diagram only where it has no caption (MT-116): `placeCaption` would move one. */
    private void captionIfNone(TileKey tile)
    {
        if (session.captions().lacksACaption(tile)) placeLabelFor(tile);
    }

    /** Pairs a link by choosing its partner from a list: its partner is usually on another page. */
    void pairFromList(TileKey tile)
    {
        List<TileKey> candidates = new ArrayList<>();
        List<String> labels = new ArrayList<>();

        // Like pairs with like: a link with a tunnel would draw a train out of the wrong symbol.
        LayoutDiagramComponent from =
            session.getGraph() == null ? null : session.getGraph().getTiles().get(tile);

        if (from == null) return;

        for (Map.Entry<TileKey, LayoutDiagramComponent> entry
            : session.getGraph().getTiles().entrySet())
        {
            if (!session.pairable(tile, entry.getKey())) continue;

            String named = session.getStore().getLinkName(entry.getKey());

            candidates.add(entry.getKey());
            labels.add(named == null || named.trim().isEmpty()
                ? I18n.f("autosetup.ui.labelUnnamedLink", entry.getKey().toString())
                : named + "  -  " + entry.getKey().toString());
        }

        if (candidates.isEmpty())
        {
            JOptionPane.showMessageDialog(owner(), I18n.t("autosetup.ui.errorNoOtherLinks"));
            return;
        }

        // The diagram follows the dropdown, not OK, so the square is shown while choosing; by hand for the combo box.
        final JComboBox<String> choice = new JComboBox<>(labels.toArray(new String[0]));

        choice.addActionListener(e ->
        {
            int at = choice.getSelectedIndex();

            if (at >= 0 && at < candidates.size() && onReveal != null) onReveal.accept(candidates.get(at));
        });

        JPanel panel = new JPanel(new BorderLayout(0, 6));

        panel.add(new JLabel(I18n.t("autosetup.ui.promptPickPartner")), BorderLayout.NORTH);
        panel.add(choice, BorderLayout.CENTER);

        if (onReveal != null) onReveal.accept(candidates.get(0));

        if (JOptionPane.showConfirmDialog(owner(), panel, I18n.t("autosetup.ui.toolPortals"),
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
        {
            return;
        }

        int at = choice.getSelectedIndex();

        if (at < 0) return;

        TileKey partner = candidates.get(at);
        StringBuilder alone = new StringBuilder();

        // The links these two led to until now
        for (TileKey left : Arrays.asList(session.getStore().getPortalPartner(tile), session.getStore().getPortalPartner(partner)))
        {
            if (left != null && !left.equals(tile) && !left.equals(partner))
            {
                alone.append(I18n.f("autosetup.ui.warnLinkNeverPaired", linkLabel(left))).append(" ");
            }
        }

        session.pairPortals(tile, partner);

        if (alone.length() > 0) say(hint, alone.toString().trim());
    }

    /** Station Settings closed: a guard or Unavailable while pick waiting for a click for its square ends as if
     * canceled, and Escape afterward brings no window back (MT-948). */
    void endGuardPick(TileKey station)
    {
        if (station.equals(blockingFor)) blockingFor = null;
        else if (station.equals(signalFor)) signalFor = null;
        else return;

        highlightedSignals.clear();

        backToEditing();

        refresh();
    }

    /**
     * Where a dialog of this size goes, its top left on the screen, so it does not cover the middle of the window with
     * these screen bounds: up and left of center; public so it can be tested without a dialog.
     */
    public static java.awt.Point besideOwner(Rectangle parent, Dimension dialog)
    {
        // A fraction of the slack, with a floor.
        int x = parent.x + Math.max(12, (parent.width - dialog.width) / 8);
        int y = parent.y + Math.max(12, (parent.height - dialog.height) / 6);

        // Never off the parent's bottom or right; a dialog larger than its parent overhangs the bottom right instead.
        x = Math.min(x, Math.max(parent.x, parent.x + parent.width - dialog.width));
        y = Math.min(y, Math.max(parent.y, parent.y + parent.height - dialog.height));

        return new java.awt.Point(x, y);
    }

    /**
     * Where Station Settings first opens, off the diagram (MT-948): right of `window` where the screen has room, else
     * inside its right edge from `top` down, over the editor's right-hand column; on the screen either way.
     */
    public static java.awt.Point besideTheWindow(Rectangle window, int top, Dimension dialog,
        Rectangle screen)
    {
        boolean room = window.x + window.width + dialog.width <= screen.x + screen.width;
        return onScreen(new java.awt.Point(window.x + window.width - (room ? 0 : dialog.width), room ? window.y : top), dialog, screen);
    }

    private static java.awt.Point onScreen(java.awt.Point at, Dimension dialog, Rectangle screen)
    {
        at.x = Math.max(screen.x, Math.min(at.x, screen.x + screen.width - dialog.width));
        at.y = Math.max(screen.y, Math.min(at.y, screen.y + screen.height - dialog.height));

        return at;
    }

    /** The usable part of the screen a window is on: the taskbar left out. */
    public static Rectangle screenOf(Window window)
    {
        java.awt.GraphicsConfiguration screen = window.getGraphicsConfiguration();
        Rectangle bounds = screen.getBounds();
        Insets taken = window.getToolkit().getScreenInsets(screen);

        return new Rectangle(bounds.x + taken.left, bounds.y + taken.top,
            bounds.width - taken.left - taken.right, bounds.height - taken.top - taken.bottom);
    }

    /**
     * Where Station Settings first opens over `window`: `besideTheWindow`, else `besideOwner` where there is no room.
     */
    java.awt.Point whereStationSettingsOpens(Window window, Dimension size)
    {
        Rectangle bounds = window.getBounds();
        Rectangle screen = screenOf(window);

        if (SwingUtilities.getWindowAncestor(this) == window)
        {
            return besideTheWindow(bounds, bounds.y + SwingUtilities.convertPoint(this, 0, 0, window).y, size, screen);
        }

        return bounds.x + bounds.width + size.width <= screen.x + screen.width
            ? besideTheWindow(bounds, bounds.y, size, screen) : besideOwner(bounds, size);
    }

    String signalAddresses(List<AutonomyCompanionStore.GuardSignal> signals)
    {
        return signalPairing.signalAddresses(signals);
    }

    /** A digits-only text field; empty stays reachable, as clearing it removes a length. */
    JTextField digitsOnly(String initial)
    {
        // Three digits, 0 to 999 (OB-048).
        return TypedText.digitsOnlyField(initial, 8, MAX_LENGTH_DIGITS);
    }

    /**
     * Applies the remembered caption mode and Text Labels once this panel is in a window (MT-292, FR-133), as the
     * diagram half goes through `owner()`, null until then.  Called by `LayoutEditor.setAutonomyMode`; idempotent.
     */
    public void applyRememberedCaptionMode()
    {
        applyCaptionMode();
        applyTextLabels();
    }

    /**
     * Makes the two internal boxes agree with the caption choice (FR-061, OB-174); Text Labels is `applyTextLabels`'s.
     */
    private void applyCaptionMode()
    {
        int mode = captions.getSelectedIndex();

        showParkedTrains.setSelected(mode == CAPTIONS_PARKED);
        showHomeLocomotives.setSelected(mode == CAPTIONS_HOMES);
    }

    /**
     * Whether the Text Labels box opens ticked (FR-133), a stored Labels Only included: the window gives an arriving
     * diagram this before its first drawing, so the page's own writing does not show for a moment first.
     */
    public static boolean rememberedTextLabels()
    {
        return Preference.EDITOR_TEXT_LABELS.flag(VIEW_PREFS)
            || Preference.EDITOR_CAPTIONS.number(VIEW_PREFS) == LEGACY_LABELS_ONLY;
    }

    /** Makes the diagram's text switch agree with the remembered Text Labels box (FR-133), at open and on a click. */
    private void applyTextLabels()
    {
        if (showText.isSelected()) turnTextLabelsOn();
        else turnTextLabelsOff();
    }

    /**
     * Whether the diagram draws station captions: under the three caption modes, whatever Text Labels says (OB-272).
     * @return true under a caption mode
     */
    public boolean isDrawingCaptions()
    {
        return isACaptionMode(captions.getSelectedIndex());
    }

    private static boolean isACaptionMode(int mode)
    {
        return mode == CAPTIONS_STATIONS || mode == CAPTIONS_PARKED || mode == CAPTIONS_HOMES;
    }

    /**
     * Control+L: the next of the dropdown's four caption options, wrapping (OB-272), through its own listener.
     */
    public void cycleCaptionMode()
    {
        if (captions == null || captions.getItemCount() == 0) return;

        captions.setSelectedIndex((captions.getSelectedIndex() + 1) % captions.getItemCount());
    }

    /** @return the caption option chosen, one of the `CAPTIONS_` constants */
    public int getCaptionMode()
    {
        return captions.getSelectedIndex();
    }

    /**
     * Told the diagram's text switch moved on its own, so the Text Labels box agrees and is stored (FR-133).
     * @param shown whether the labels are now displayed
     */
    public void textLabelsChanged(boolean shown)
    {
        if (showText == null || showText.isSelected() == shown) return;

        showText.setSelected(shown);

        VIEW_PREFS.putBoolean(Preference.EDITOR_TEXT_LABELS.key, shown);
    }

    /** Turns the editor's text switch off for an unticked box (FR-133); idempotent, unlike `toggleText`. */
    private void turnTextLabelsOff()
    {
        Component where = owner();

        if (where instanceof LayoutEditor) ((LayoutEditor) where).hideTextLabels();
    }
    /** Turns the diagram's text labels on for a ticked box (FR-133), if in an editor that has them. */
    private void turnTextLabelsOn()
    {
        Component where = owner();

        if (where instanceof LayoutEditor) ((LayoutEditor) where).showTextLabels();
    }

    /** The gray of a square autonomy never chooses in the blocker list (FR-074): a shade of text, not disabled gray. */
    static final Color NOT_CHOSEN_BY_AUTONOMY = new Color(120, 120, 120);

    /** 0 to 999 (OB-048) */
    private static final int MAX_LENGTH_DIGITS = 3;

    /**
     * Asks for a length and writes it to the squares picked with it, or its leader (FR-066); others use `promptLengthFor`.
     */
    void applyLength(TileKey tile)
    {
        Set<TileKey> targets = pickedWith(tile);

        // Digits only (OB-043).  Read from a square that will change, which with a selection need not be the clicked one.
        final JTextField field = digitsOnly(segmentLengthPrefill(targets.isEmpty() ? tile : targets.iterator().next(),
            targets.isEmpty()));

        // Selected, so it can be typed over (OB-176), once the dialog is showing.
        field.addAncestorListener(new javax.swing.event.AncestorListener()
        {
            @Override
            public void ancestorAdded(AncestorEvent event)
            {
                SwingUtilities.invokeLater(() ->
                {
                    field.requestFocusInWindow();
                    field.selectAll();
                });
            }

            @Override
            public void ancestorMoved(AncestorEvent event) { }

            @Override
            public void ancestorRemoved(AncestorEvent event) { }
        });

        // OK, Clear, Cancel: a 0 is an answer, so clearing needs its own button.
        Object ok = UIManager.getString("OptionPane.okButtonText");
        Object clear = I18n.t("autosetup.ui.optionClearLength");
        Object cancel = UIManager.getString("OptionPane.cancelButtonText");

        int chose = JOptionPane.showOptionDialog(owner(),
            new Object[] {I18n.t("autosetup.ui.promptTileLength"), field},
            I18n.t("autosetup.ui.menuSetLength"),
            JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, new Object[] {ok, clear, cancel}, ok);

        if (chose == 1)
        {
            applyLengthAnswer(tile, null);

            return;
        }

        if (chose != 0) return;

        String entered = field.getText().trim();

        // Empty and submitted still means none (OB-043).
        applyLengthAnswer(tile, entered.isEmpty() ? null : Integer.valueOf(entered));
    }

    /** The picked squares, where this one or its run is among them (OB-652); none where it stands apart from them. */
    private Set<TileKey> pickedWith(TileKey tile)
    {
        return Collections.disjoint(selection, annotations.runTilesOf(tile)) ? Collections.<TileKey>emptySet()
            : new LinkedHashSet<>(selection);
    }

    /**
     * What Segment Length's box opens holding.
     * @param sample the square read: the one clicked, or the first of a selection
     * @param wholeRun whether the answer is for the run the square is in, rather than for each selected square
     * @return the text to prefill
     */
    public String segmentLengthPrefill(TileKey sample, boolean wholeRun)
    {
        int measured = wholeRun ? annotations.lengthShownFor(sample) : session.getStore().getTileLength(sample);

        // Empty where nothing was said, or OK would write a deliberate 0 nobody gave.
        if (measured <= 0 && !session.getStore().isTileLengthAnswered(sample)) return "";

        return String.valueOf(measured);
    }

    /**
     * What Segment Length does with an answer: a length for the run or each selected square; 0 is an answer (OB-274),
     * null clears.  Apart from the dialog, to run without a display.
     * @param length the length typed, or null to clear
     */
    public void applyLengthAnswer(TileKey tile, Integer length)
    {
        Set<TileKey> targets = pickedWith(tile);

        if (length != null && length == 0)
        {
            session.lengths().answerTileLengthsZero(targets.isEmpty() ? annotations.runTilesOf(tile) : targets);

            selection.clear();

            setupChanged();

            return;
        }

        int typed = length == null ? 0 : length;

        if (targets.isEmpty())
        {
            // One square speaks for the run, which measures what was typed; this announces itself.
            annotations.setRunLength(tile, typed);
            selection.clear();

            return;
        }
        else
        {
            // A selection is squares, not runs: each gets the number, in one re-derivation.
            Map<TileKey, Integer> lengths = new LinkedHashMap<>();

            for (TileKey target : targets) lengths.put(target, typed);

            session.lengths().setTileLengths(lengths);
        }

        selection.clear();

        // The reversal guard asks the running layout (MT-246).
        setupChanged();
    }

    /** LayoutEditor's door to `EditorClicks.tileClicked`. */
    public void tileClicked(TileKey tile, LayoutDiagramComponent component, boolean addToSelection)
    {
        gesture(() -> clicks.tileClicked(tile, component, addToSelection));
    }

    /** LayoutEditor's door to `EditorClicks.clickChangesDirections`. */
    public boolean clickChangesDirections(TileKey tile)
    {
        return clicks.clickChangesDirections(tile);
    }

    /** The last ask's, forgotten with every edit as `unmeasuredSquares` is: a full builder is not cheap. */
    EditorWhy.WhySetup whySetup = null;

    /** The why thread: daemon, idle timeout; not coalesced, the latest ask wins (`whyAsked`). */
    final ThreadPoolExecutor WhyRenderer = whyRenderer();

    /** The current ask, so a slow answer to an abandoned one is discarded. */
    final AtomicLong whyAsked = new AtomicLong();

    /** Builds the pool above; `allowCoreThreadTimeOut` is called after construction. */
    private static ThreadPoolExecutor whyRenderer()
    {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
            1, 1, 10, java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.LinkedBlockingQueue<Runnable>(), runnable ->
            {
                Thread worker = new Thread(runnable, "WhyRenderer");

                worker.setDaemon(true);
                worker.setUncaughtExceptionHandler(org.traincontrol.marklin.MarklinControlStation.THREAD_ERRORS);

                return worker;
            });

        pool.allowCoreThreadTimeOut(true);

        return pool;
    }

    /** The address written on a signal, which is how anybody refers to one. */
    String addressOf(TileKey tile)
    {
        LayoutDiagramComponent component = componentAt(tile);

        return component == null ? describeTile(tile) : String.valueOf(component.getAddress());
    }

    /** What a square is, for a message that would otherwise be a coordinate. */
    String describeTile(TileKey tile)
    {
        return session.stations().describeTile(tile);
    }

    public Tool getTool()
    {
        return tool;
    }

    public boolean isShowingDirections()
    {
        int view = directionsView();

        return view == 0 || view == 1 || view == VIEW_ALLOWED;
    }

    /** The directions view by meaning: 0 all, 1 restrictions, 2 none, `VIEW_ARRIVALS`, `VIEW_ALLOWED`. */
    int directionsView()
    {
        int entry = directions.getSelectedIndex();

        return entry < 0 || entry >= DIRECTIONS_BY_ENTRY.length ? DIRECTIONS_DEFAULT : DIRECTIONS_BY_ENTRY[entry];
    }

    /** Puts the directions box on a view by meaning, the default for one it lacks. */
    void showDirectionsView(int view)
    {
        int entry = -1;
        int fallback = 0;

        for (int i = 0; i < DIRECTIONS_BY_ENTRY.length; i++)
        {
            if (DIRECTIONS_BY_ENTRY[i] == view) entry = i;

            if (DIRECTIONS_BY_ENTRY[i] == DIRECTIONS_DEFAULT) fallback = i;
        }

        directions.setSelectedIndex(entry >= 0 ? entry : fallback);
    }

    /**
     * Whether the diagram is pointing at signals, while the protecting-signals window is up or its click awaited
     * (OB-040), so everything that is not a signal gets out of the way.
     * @return whether everything that is not a signal should get out of the way
     */
    public boolean isFocusedOnSignals()
    {
        return signalFor != null || signalWindowOpen;
    }

    public Set<TileKey> getSelection()
    {
        return Collections.unmodifiableSet(selection);
    }

    /** Whether there are unsaved edits, which decides whether closing asks. */
    public boolean isDirty()
    {
        return session.isDirty();
    }

    /**
     * Throws away everything done in this editor since the last save.
     * @return null when it worked, or the reason it did not
     */
    public String discardEdits()
    {
        try
        {
            session.discardEdits();

            return null;
        }
        catch (IOException e)
        {
            return String.valueOf(e.getMessage());
        }
    }

    /** LayoutEditor's door to `EditorAnnotations.annotationFor`. */
    public TileAnnotation annotationFor(TileKey tile)
    {
        return annotations.annotationFor(tile);
    }

    /** A door to `EditorAnnotations.lengthShownFor`, for tests outside the package. */
    public int lengthShownFor(TileKey tile)
    {
        return annotations.lengthShownFor(tile);
    }

    /** A door to `EditorAnnotations.setRunLength`, for tests outside the package. */
    public void setRunLength(TileKey tile, int length)
    {
        annotations.setRunLength(tile, length);
    }

    /** The diagram square at a key, from the page: the graph omits excluded pages. */
    LayoutDiagramComponent componentAt(TileKey tile)
    {
        LayoutDiagram page = pageOf(tile);

        return page == null ? null : page.getComponent(tile.getX(), tile.getY());
    }

    LayoutDiagram pageOf(TileKey tile)
    {
        for (LayoutDiagram diagram : session.getPages())
        {
            if (diagram.getName().equals(tile.getPage())) return diagram;
        }

        return null;
    }

    /** Run when only the arrows need redrawing (OB-185), `LayoutEditor.refreshAutonomyAnnotations`; null elsewhere. */
    private Runnable onAnnotationsChanged;

    /** @param listener what to run when only the arrows need redrawing */
    void setOnAnnotationsChanged(Runnable listener)
    {
        this.onAnnotationsChanged = listener;
    }

    /** A change moving only the arrows (OB-185): the railway still rebuilt, the tiles left; else the full redraw. */
    void annotationsChanged()
    {
        changesSaid.set(session.changesSoFar());
        // The wash depends on directions (MT-455): a closed run is no longer unmeasured track.
        unmeasuredSquares = null;
        whySetup = null;

        if (onAnnotationsChanged == null)
        {
            setupChanged();

            return;
        }

        onAnnotationsChanged.run();

        rebuildRunningLayoutSoon();
    }

    /** Says the setup changed, as `gesture` does for a door (MT-246): rebuilds its railway and redraws; `refresh()` saves. */
    void setupChanged()
    {
        changesSaid.set(session.changesSoFar());
        // Forgotten here too: Control+E arrives without refresh().
        unmeasuredSquares = null;
        whySetup = null;

        if (onDiagramChanged != null) onDiagramChanged.run();

        // One rebuild per gesture, coalesced, as doors nest; no rebuild sees a half-applied edit.
        rebuildRunningLayoutSoon();

        stationWindows.changed();
    }

    /** The coalesced rebuild half, also asked by an annotations-only change (OB-185). */
    private void rebuildRunningLayoutSoon()
    {
        if (setupChangePending) return;

        setupChangePending = true;

        SwingUtilities.invokeLater(() ->
        {
            setupChangePending = false;

            // Told if it is declined (a run may start in between); the edited placements are drained so each is claimed
            // once.
            Set<String> edited = new LinkedHashSet<>(placementsJustEdited);

            placementsJustEdited.clear();

            final int before = session.changesSoFar();
            if (parentWindow() != null) parentWindow().rebuildRunningLayoutFromSetup(true, edited);
            // The rebuild's own writes, of a train it could not put back, are not a gesture's to announce
            changesSaid.addAndGet(session.changesSoFar() - before);
            // An open Station Settings asks the rebuilt railway, as an arrow change reloads it before the rebuild
            stationWindows.changed();
        });
    }

    private boolean setupChangePending;

    /** Locomotives whose placement went into the setup alone since the last rebuild (`placementChanged`). */
    private final Set<String> placementsJustEdited = new LinkedHashSet<>();
    /** Re-reads the setup and shows what it says, after every edit. */
    public final void refresh()
    {
        flowMarks = session.directions().flowMarks();

        // Forgotten, worked out again only when asked with the display on.
        unmeasuredSquares = null;
        whySetup = null;
        runLeaders = session.directions().runLeaders();

        // The box says what the setup says.
        boolean ignored = page != null && session.getStore().getExcludedPages().contains(page);

        if (excludePage != null) excludePage.setSelected(ignored);

        // Nothing else here works on an ignored page: grayed, not hidden, so the column keeps its shape.
        if (testButton != null) testButton.setEnabled(!ignored);
        if (whyButton != null) whyButton.setEnabled(!ignored);
        if (oneWayButton != null) oneWayButton.setEnabled(!ignored);

        // An armed one is put down here (OB-235), not through cancelPendingGesture, which refreshes; Mass Edit goes on
        // for stations picked on other pages.
        if (ignored && tool != Tool.NONE && stationPicks.stream().allMatch(this::onThisPage))
        {
            for (JToggleButton each : toolButtons) each.setSelected(false);

            tool = Tool.NONE;
            clearGesture();
            backToEditing();
        }

        if (pickButton != null) pickButton.setEnabled(!ignored || tool == Tool.STATIONS);

        // Findings over the whole layout, as a load refuses on any problem; the count adds errors and warnings only.
        Map<AutonomyChecks.Severity, List<Object[]>> sorted =
            AutonomyConfigurationsPanel.findingRows(session.checks().check(), this::describeTile);

        // Severity first everywhere, this page first within each, to agree with the count; rows elsewhere say where.
        for (List<Object[]> rows : sorted.values())
        {
            List<Object[]> elsewhere = new ArrayList<>();

            for (java.util.Iterator<Object[]> each = rows.iterator(); each.hasNext(); )
            {
                Object[] row = each.next();
                TileKey tile = (TileKey) row[0];

                if (onThisPage(tile)) continue;

                row[1] = I18n.f("autosetup.ui.findingOnPage", tile.getPage(), row[1]);
                elsewhere.add(row);
                each.remove();
            }

            rows.addAll(elsewhere);
        }

        List<Object[]> errorRows = sorted.get(AutonomyChecks.Severity.ERROR);
        List<Object[]> warningRows = sorted.get(AutonomyChecks.Severity.WARNING);
        List<Object[]> noticeRows = sorted.get(AutonomyChecks.Severity.NOTICE);

        // The banner and the diagram's count below read these, never the filtered list.
        int errors = errorRows.size();

        errorFindings = errorRows;
        warningFindings = warningRows;
        noticeFindings = noticeRows;

        showFindings();

        // Unnamed points are already errors in the list.
        int unnamed = unnamedPoints().size();

        // Grayed, never hidden, as Test a path.
        if (nameAll != null)
        {
            nameAll.setEnabled(unnamed > 0 && !ignored);

            nameAll.setToolTipText(unnamed > 0
                ? null : TooltipText.wrapped(I18n.t("autosetup.ui.hintNothingToName")));
        }

        if (errors > 0)
        {
            banner.setText(blockingCountText(errors));
            banner.setBackground(new Color(255, 210, 210));
        }
        else
        {
            // How many places autonomy will send a train, against every station: the difference is held back.
            int stations = 0;
            int choosable = 0;

            for (GraphReducer.ReducedPoint point
                : session.getReducer().getPoints().values())
            {
                if (!point.isStation()) continue;

                stations++;

                if (session.stations().isAutoDestination(point.getTile())
                    && !Boolean.FALSE.equals(
                        session.stations().getPointProperty(point.getTile(), "active"))) choosable++;
            }

            banner.setText(I18n.f(warningRows.size() > 0
                    ? "autosetup.ui.labelValidWithWarnings" : "autosetup.ui.labelValid",
                choosable, stations));

            banner.setBackground(warningRows.size() > 0 ? new Color(255, 240, 200) : READY_GREEN);
        }

        // The whole sentence, for a narrow window (OB-342)
        banner.setToolTipText(banner.getText());

        if (!selection.isEmpty()) say(hint, I18n.f("autosetup.ui.labelTilesSelected", selection.size()));

        if (onChanged != null) onChanged.run();

        stationWindows.followTheGuardPick();
        stationWindows.changed();
    }

    /** Rebuilds the list from the last check's rows through the filter (FR-073), its four parallel lists together. */
    private void showFindings()
    {
        findingsModel.clear();
        findingTiles.clear();
        findingRelated.clear();
        findingSeverity.clear();

        String wanted = findingFilter.getText().trim().toLowerCase(Locale.ROOT);

        section("autosetup.ui.headingErrors", "autosetup.ui.headingErrorsOf", errorFindings, wanted,
            AutonomyChecks.Severity.ERROR);
        section("autosetup.ui.headingWarningsShort", "autosetup.ui.headingWarningsShortOf", warningFindings, wanted,
            AutonomyChecks.Severity.WARNING);
        section("autosetup.ui.headingNotices", "autosetup.ui.headingNoticesOf", noticeFindings, wanted,
            AutonomyChecks.Severity.NOTICE);

        // A line that is not a finding: no tile, no severity, so a click on it does nothing
        if (!wanted.isEmpty() && findingsModel.isEmpty())
        {
            findingsModel.addElement(I18n.f("autosetup.ui.findingsNoMatch", findingFilter.getText().trim()));
            findingTiles.add(null);
            findingRelated.add(null);
            findingSeverity.add(null);
        }

        // Control+O off the diagram opens only a finding still listed
        if (!findingTiles.contains(chosenFinding)) chosenFinding = null;
    }

    /** @return the filter box's text, to carry across a page change */
    public String getFindingFilter()
    {
        return findingFilter.getText();
    }

    /** @param text what to put in the filter box; the list follows */
    public void setFindingFilter(String text)
    {
        findingFilter.setText(text == null ? "" : text);
    }

    /** Adds one severity section, headed as the Auto tab's, with only the rows that contain {@code wanted}. */
    private void section(String headingKey, String filteredHeadingKey, List<Object[]> all, String wanted,
        AutonomyChecks.Severity severity)
    {
        List<Object[]> rows = new ArrayList<>();

        for (Object[] row : all)
        {
            if (wanted.isEmpty() || String.valueOf(row[1]).toLowerCase(Locale.ROOT).contains(wanted)) rows.add(row);
        }

        if (rows.isEmpty()) return;

        String heading = wanted.isEmpty()
            ? I18n.f(headingKey, rows.size()) : I18n.f(filteredHeadingKey, rows.size(), all.size());

        findingsModel.addElement(heading);
        findingTiles.add(null);
        findingRelated.add(null);
        findingSeverity.add(null);

        for (Object[] row : rows)
        {
            findingsModel.addElement("   " + row[1]);
            findingTiles.add((TileKey) row[0]);

            @SuppressWarnings("unchecked")
            List<TileKey> related = row.length > 2 && row[2] != null ? (List<TileKey>) row[2] : null;

            findingRelated.add(related);
            findingSeverity.add(severity);
        }
    }

    private boolean onThisPage(TileKey tile)
    {
        return tile == null || page == null || page.equals(tile.getPage());
    }

    /** The sensors on this page nobody has named, in reading order. */
    private List<TileKey> unnamedPoints()
    {
        List<TileKey> out = new ArrayList<>();

        if (session.getReducer() == null) return out;

        for (GraphReducer.ReducedPoint point
            : session.getReducer().getPoints().values())
        {
            if (!onThisPage(point.getTile())) continue;

            String named = session.getStore().getPointName(point.getTile());

            if (named == null || named.trim().isEmpty()) out.add(point.getTile());
        }

        Collections.sort(out, new java.util.Comparator<TileKey>()
        {
            @Override
            public int compare(TileKey a, TileKey b)
            {
                return a.getY() != b.getY() ? a.getY() - b.getY() : a.getX() - b.getX();
            }
        });

        return out;
    }

    /**
     * Takes this page out of autonomy or puts it back, confirming only on the way out; unsaved, so Cancel undoes it.
     */
    private void setPageExcluded(boolean excluded)
    {
        if (page == null) return;

        // Not while a run holds the setup; the box goes back
        if (heldByARun())
        {
            excludePage.setSelected(!excluded);

            return;
        }

        if (excluded)
        {
            int answer = JOptionPane.showOptionDialog(owner(),
                I18n.f("autosetup.ui.confirmExcludePage", page),
                I18n.t("autosetup.ui.btnExcludeThisPage"),
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]);

            if (answer != 0)
            {
                excludePage.setSelected(false);
                return;
            }
        }

        session.setPageExcluded(page, excluded);

        // Or the strip still says that the page is left out
        if (!excluded) say(hint, whatAClickDoes());
    }

    /** Walks this page's unnamed sensors, one highlighted prompt each: a generated name surfaces in a timetable. */
    void nameEverything()
    {
        // A new round opens afresh, each prompt where the last was left.
        walkPromptAt = null;

        List<TileKey> unnamed = unnamedPoints();

        if (unnamed.isEmpty())
        {
            say(hint, I18n.t("autosetup.ui.infoEverythingNamed"));
            return;
        }

        for (int i = 0; i < unnamed.size(); i++)
        {
            TileKey tile = unnamed.get(i);

            // Shown first, outlined as well as flashed, as the walk lasts minutes.
            selection.clear();
            selection.add(tile);
            refresh();

            if (onReveal != null) onReveal.accept(tile);

            String question = I18n.f("autosetup.ui.promptNameEverything", i + 1, unnamed.size());
            String name = askForName(question);
            String refused;

            // Named as asked, or asked again on a refusal; a name given earlier in this walk counts as taken.
            while (name != null && !SetupStations.asAName(name).isEmpty()
                && (refused = applyName(tile, name)) != null)
            {
                JOptionPane.showMessageDialog(owner(), refused);

                name = askForName(question);
            }

            // Cancel stops the walk; Skip skips.
            if (name == null) break;
        }

        selection.clear();
    }

    static final String LENGTHS_TITLE = "autosetup.ui.menuMassAssignLengths";
    static final String MAXIMA_TITLE = "autosetup.ui.menuMassAssignMaxTrainLengths";
    static final String TRAINS_TITLE = "autosetup.ui.menuMassAssignTrainLengths";

    /** Whether a typed train length is one the railway takes: 1 to the locomotive menu's maximum. */
    public static boolean acceptsATrainLength(int units)
    {
        return units >= 1 && units <= AutonomySession.ROUTE_TRAIN_LENGTH_MAX;
    }

    /**
     * Where Mass Assign Train Lengths finds trains and writes answers (FR-094): the main window, which this panel may
     * lack.
     */
    public interface TrainLengthDoor
    {
        /** @return the locomotives autonomy would run that have no train length, in the order to ask them */
        List<String> trainsWithoutALength();

        /** Gives one locomotive its train length. */
        void applyTrainLength(String train, int units);

        /** @return every locomotive autonomy would run, to its length, for a walk with none missing (MT-533) */
        default Map<String, Integer> trainLengths()
        {
            return new LinkedHashMap<>();
        }
    }

    private TrainLengthDoor trainLengthDoor;

    /** @param door stands in for the main window's two halves, or null to go back to the window */
    public void setTrainLengthDoorForTest(TrainLengthDoor door)
    {
        this.trainLengthDoor = door;
    }

    TrainLengthDoor trainLengthDoor()
    {
        if (trainLengthDoor != null) return trainLengthDoor;

        return new TrainLengthDoor()
        {
            @Override
            public List<String> trainsWithoutALength()
            {
                Main window = parentWindow();

                return window == null ? new ArrayList<String>() : window.trainsWithoutALength();
            }

            @Override
            public Map<String, Integer> trainLengths()
            {
                Main window = parentWindow();

                return window == null ? new LinkedHashMap<String, Integer>() : window.trainLengths();
            }

            @Override
            public void applyTrainLength(String train, int units)
            {
                Main window = parentWindow();

                if (window == null) return;

                window.applyTrainLength(window.getModel().getLocByName(train), units);
            }
        };
    }

    /**
     * The door a finding and Find a Point (FR-055) share: a square on another page goes to the main window, which opens
     * an editor there that outlines it; one on this page is outlined and shown.
     */
    public void goToNotice(TileKey at, List<TileKey> related)
    {
        if (!onThisPage(at))
        {
            if (onJumpToNotice != null)
            {
                onJumpToNotice.accept(at, related);
            }
            else if (onJumpToPage != null)
            {
                onJumpToPage.accept(at);
            }

            return;
        }

        outlineTheNotice(at, related);
    }

    /** Every square with a name, on any page, with that name, for Find a Point (FR-055). */
    public Map<TileKey, String> namedPoints()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        for (TileKey tile : session.getStore().getNamedTiles())
        {
            String name = session.getStore().getPointName(tile);

            if (name != null && !name.trim().isEmpty()) out.put(tile, name);
        }

        return out;
    }

    /**
     * Outlines the squares a clicked finding is about and shows its own (MT-505).  Outlined, not selected: the
     * selection is where the next length or direction is written.
     * @param related the squares it names beside it
     */
    public void outlineTheNotice(TileKey at, Collection<TileKey> related)
    {
        noticeOutline.clear();

        if (at != null && onThisPage(at)) noticeOutline.add(at);

        for (TileKey square : related == null ? Collections.<TileKey>emptyList() : related)
        {
            if (square != null && onThisPage(square)) noticeOutline.add(square);
        }

        refresh();

        if (at != null && onThisPage(at) && onReveal != null) onReveal.accept(at);
    }

    /**
     * Whether a square is drawn outlined: the selection, a finding's squares or a menu's signals.
     */
    public boolean isOutlined(TileKey tile)
    {
        return selection.contains(tile) || noticeOutline.contains(tile) || highlightedSignals.contains(tile)
            || stationWindows.outlines(tile);
    }

    void outlineAndReveal(Collection<TileKey> squares)
    {
        selection.clear();
        selection.addAll(squares);
        refresh();

        for (TileKey square : squares)
        {
            if (onReveal != null && page != null && page.equals(square.getPage()))
            {
                onReveal.accept(square);

                return;
            }
        }
    }

    /** Where the walk's last prompt was left, for the next to open there; null at a round's start (MT-454). */
    java.awt.Point walkPromptAt;

    void placeWalkPrompt(JDialog dialog)
    {
        if (walkPromptAt != null) dialog.setLocation(walkPromptAt);
    }

    /** The walk dialogs' answers: OK, Skip, or stop the walk. */
    public static final int ANSWER_OK = 0;
    public static final int ANSWER_SKIP = 1;
    public static final int ANSWER_STOP = -1;

    /**
     * What an OK / Skip / Cancel walk dialog was answered with: only OK and Skip are answers, as JDK 8 answers Escape
     * with `CLOSED_OPTION`, not null.
     * @param chosen the option pane's value
     * @param answers OK, Skip and Cancel, in that order
     * @return ANSWER_OK, ANSWER_SKIP or ANSWER_STOP
     */
    public static int dialogAnswer(Object chosen, Object[] answers)
    {
        if (chosen != null && chosen.equals(answers[0])) return ANSWER_OK;
        if (chosen != null && chosen.equals(answers[1])) return ANSWER_SKIP;

        return ANSWER_STOP;
    }

    /** Asks for one name in the walks' prompt: "" skips this one, null stops. */
    private String askForName(String question)
    {
        return massAssignment.askInWalkPrompt(new JTextField(18), question, "autosetup.ui.btnNameEverything");
    }

    /** @param onDiagramChanged run after a track diagram page is written, so the grid can be rebuilt */
    public void setOnDiagramChanged(Runnable onDiagramChanged)
    {
        this.onDiagramChanged = onDiagramChanged;
    }

    /** @param onReveal called with a tile that should be scrolled to and flashed */
    public void setOnReveal(Consumer<TileKey> onReveal)
    {
        this.onReveal = onReveal;
    }

    /** @return the Unmeasured Track display choice, for the window to mount under Track Lengths */
    public JCheckBox getShowUnmeasured()
    {
        return control(showUnmeasured);
    }

    /** @return the Show Trains switch, for the window to mount under Unmeasured Track (FR-119) */
    public JCheckBox getShowTrains()
    {
        return control(showTrains);
    }

    /** @return the Text Labels switch, for the window to mount under Show Trains (FR-133) */
    public JCheckBox getShowTextLabels()
    {
        return control(showText);
    }

    /** A display box whose tick is remembered and redraws the diagram. */
    private void remembers(JCheckBox box, String pref)
    {
        box.addActionListener(e ->
        {
            VIEW_PREFS.putBoolean(pref, box.isSelected());
            refresh();
        });
    }

    /** @return the Grayed-out Icons box, for the window to mount under Text Labels (FR-197) */
    public JCheckBox getShowIgnored()
    {
        return control(showIgnored);
    }

    /** @return an Exclude Page box as the panel shows it, its text and font, for the window to measure */
    public static JCheckBox newExcludePage()
    {
        JCheckBox box = new JCheckBox(I18n.t("autosetup.ui.btnExcludeThisPage"));
        box.setFont(FONT_CONTROL);
        return box;
    }

    /** @return the Exclude Page box, for the window to mount under its Page Settings heading, below the mode buttons */
    public JCheckBox getExcludePage()
    {
        return excludePage;
    }

    /** @return whether this editor's diagram draws its trains (FR-119) */
    public boolean isShowingTrains()
    {
        return showTrains.isSelected();
    }

    /** @return the track-lengths toggle, so the window can keep it exclusive with its own Addresses box */
    public JCheckBox getShowLengths()
    {
        return control(showLengths);
    }

    /** @return the caption choice, for the window's visibility box (FR-061) */
    public JComboBox<String> getCaptionChoice()
    {
        return control(captions);
    }

    /** @return whether captions name the parked train rather than the station (FR-030) */
    public boolean isShowingParkedTrains()
    {
        return showParkedTrains.isSelected();
    }

    /** @return the home-locomotive toggle, for the window's Toggle visibility box */
    public JCheckBox getShowHomeLocomotives()
    {
        return control(showHomeLocomotives);
    }

    /** @return whether captions name each square's home locomotive (MT-261) */
    public boolean isShowingHomeLocomotives()
    {
        return showHomeLocomotives.isSelected();
    }

    /** @return the arrows toggle, for the window's Toggle visibility box */
    public JComboBox<String> getShowDirections()
    {
        return control(directions);
    }

    /** @return the findings list, for the window to put across the bottom */
    public JScrollPane getFindingsPanel()
    {
        return findingsPanel;
    }

    /** @return the findings list under its filter box, for the window to put across the bottom */
    public JComponent getFindingsBox()
    {
        return findingsBox;
    }

    /** @return the height of a findings row: the taller of a notice and a heading, the same for every row */
    int getFindingRowHeight()
    {
        Component probe = findings.getCellRenderer()
            .getListCellRendererComponent(findings, "Ag", Integer.MAX_VALUE, false, false);

        int notice = probe.getPreferredSize().height;

        probe.setFont(AutonomyConfigurationsPanel.FONT_GROUP);

        return Math.max(notice, probe.getPreferredSize().height);
    }

    /**
     * Shows that many findings at a time, the list scrolling past them (OB-399).
     */
    void setFindingRows(int rows)
    {
        findings.setFixedCellHeight(getFindingRowHeight());
        findings.setVisibleRowCount(rows);

        Insets frame = findingsPanel.getInsets();

        findingsPanel.setPreferredSize(new Dimension(100, frame.top + frame.bottom
            + findings.getPreferredScrollableViewportSize().height
            + findingsPanel.getHorizontalScrollBar().getPreferredSize().height));

        findingsPanel.revalidate();
    }

    /** @param locomotiveNames supplies the roster, for exclusion and home lists */
    public void setLocomotiveNames(Supplier<List<String>> locomotiveNames)
    {
        this.locomotiveNames = locomotiveNames;
    }

    /**
     * Writes the setup.
     * @return whether it was written; the caller closes the editor on it, so a failed save must not
     */
    public boolean save()
    {
        try
        {
            // Through the one display every door uses.
            AutonomyReport.show(owner(), session.save());

            refresh();

            return true;
        }
        catch (IOException e)
        {
            JOptionPane.showMessageDialog(owner(), String.valueOf(e.getMessage()));

            return false;
        }
    }
}
