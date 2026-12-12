package org.traincontrol.gui.layouteditor;

import java.awt.AWTEvent;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.border.Border;
import javax.swing.border.LineBorder;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.GroupLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.JToolTip;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.PopupMenuEvent;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.MenuClosingClick;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layout.DiagramEditing;
import org.traincontrol.gui.layout.DiagramHost;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.gui.widgets.PositionAwareJFrame;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.util.I18n;
import org.traincontrol.util.SharpIcon;
import org.json.JSONObject;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.TileSelection;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;

/**
 * Track diagram editor
 * @author Adam
 */
public class LayoutEditor extends PositionAwareJFrame implements DiagramEditing
{
    public static enum tool {MOVE, COPY};

    /** The window as the track editor sees it: the diagram's host, and what the editor asks of it besides. */
    public interface Main extends DiagramHost
    {
        AutonomySession getAutonomySession();
        void autonomySetupChanged();
        void rebuildRunningLayoutFromSetup(Map<String, String[]> standingBefore);
        void standTheTrainsBack(Map<String, String[]> standing);
        Map<String, String[]> whereTheTrainsAre();
        void refreshStaticAutonomyLayer();
        String getEditedConfiguration();
        boolean aRunHoldsTheSetup();
        boolean refuseWhileARunHoldsTheSetup(Component source);
        void repaintLayout();
        void layoutEditingCompleteThen(Runnable after);
        void layoutEditingCompleteFromTheEditor();
        void addBlankPageFromTheEditor(LayoutEditor editor);
        void renamePageFromTheEditor(LayoutEditor editor);
        void duplicatePageFromTheEditor(LayoutEditor editor);
        void deletePageFromTheEditor(LayoutEditor editor);
        void combinePagesFromTheEditor(LayoutEditor editor);
        void sortPagesByName(DiagramEditing from);
        void movePage(int by, DiagramEditing from);
        void editRoute(String name);
        void pressFromWindow(java.awt.Window from, Runnable handler);
        void openAutonomyEditor(TileGraph.TileKey where);
        void openAutonomyEditor(TileGraph.TileKey where, List<TileGraph.TileKey> related);
        void openCarryingTheClick(boolean clicked, String findingFilter, Runnable open);
        AutonomySession editableAutonomySession();
        void editorWindowClosed();
        void autonomyEditorClosed();
        void autonomyEditorClosedFromTheEditor(Runnable then);
        void selectLayoutPage(String page);
        void rememberEditorChoice(boolean autonomy);
        void setEditLayoutEnabled(boolean enabled);
    }

    final Main parent;
    private final int size;
    /**
     * The page being edited: not final, as switching pages keeps the window (OB-005); only `arriveAt` assigns it,
     * rebuilding whatever was cached from it.  Read live, also by `LayoutEditorSelection`.
     */
    LayoutDiagram layout;
    LayoutGrid grid;
    
    int lastX = -1;
    int lastY = -1;
    LayoutDiagramComponent lastComponent = null;
    tool toolFlag = null;
    
    int lastHoveredX = -1;
    int lastHoveredY = -1;
    //private LayoutLabel lastHoveredLabel = null;

    /**
     * The square under the pointer in autonomy mode (MT-258), apart from `lastHoveredX/Y`, which are where a paste
     * lands; Control+S, the hover outline and the menu all use it.
     */
    private LayoutLabel autonomyHover = null;
    
    // Floating ghost for drag and drop
    private JWindow dragWindow; 
    private JLabel ghostLabel;
    
    // Default size of new layouts
    public static final int DEFAULT_NEW_SIZE_ROWS = 16;
    public static final int DEFAULT_NEW_SIZE_COLS = 21;
    
    // New tile borders
    private static final int NEW_COMPONENT_BORDER_WIDTH = 2;
    private static final Color NEW_COMPONENT_BORDER_ACTIVE_COLOR = Color.RED;
    
    // Layout tile borders
    private static final int COMPONENT_BORDER_WIDTH = 1;
    private static final Color COMPONENT_BORDER_COPIED_COLOR = Color.RED;
    private static final Color COMPONENT_BORDER_HOVERED_COLOR = Color.BLUE;
    private static final Color COMPONENT_BORDER_DEFAULT_COLOR = Color.LIGHT_GRAY;

    /** A highlight's record in `borderState` starts with this, then color, width and whether it reserves room. */
    private static final String HIGHLIGHT_KEY_PREFIX = "hl:";

    /**
     * The color a picked square is outlined in.
     *
     * Red, the strongest line on the diagram, as a selection says what the next key press acts on.
     */
    private static final Color COMPONENT_BORDER_SELECTED_COLOR = new Color(210, 0, 0);

    /**
     * Where a dragged group would land: blue, a different color from the selection, as twenty tiles cannot follow the
     * cursor as one does.
     */
    private static final Color COMPONENT_BORDER_LANDING_COLOR = new Color(0, 90, 220);

    /** The wash over the grip: the application's "look here" yellow. */
    private static final Color HANDLE_FILL = new Color(255, 214, 0);

    /**
     * The grip's mark, a yellow wash and a four-way arrow: a Border, the only thing painted after the opaque tile; it
     * reserves no space.
     */
    private static final class SelectionGrip implements Border
    {
        @Override
        public boolean isBorderOpaque()
        {
            return false;
        }

        @Override
        public Insets getBorderInsets(Component on)
        {
            // Nothing: drawn over the tile
            return new Insets(0, 0, 0, 0);
        }

        @Override
        public void paintBorder(Component on, Graphics g, int x, int y,
            int width, int height)
        {
            Graphics2D g2 = (Graphics2D) g.create();

            try
            {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                // Translucent, so the track still reads
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.55f));

                g2.setColor(HANDLE_FILL);
                g2.fillRect(x, y, width, height);

                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1f));

                arrows(g2, x, y, width, height);
            }
            finally
            {
                g2.dispose();
            }
        }

        private void arrows(Graphics2D g, int x, int y, int width, int height)
        {
            int middleX = x + width / 2;
            int middleY = y + height / 2;

            // Short of the edges, so it reads as one glyph
            int reach = Math.max(4, Math.min(width, height) / 2 - 3);
            int head = Math.max(2, reach / 3);

            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(Math.max(1.6f, reach / 6f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            g.drawLine(middleX - reach, middleY, middleX + reach, middleY);
            g.drawLine(middleX, middleY - reach, middleX, middleY + reach);

            head(g, middleX - reach, middleY, head, -1, 0);
            head(g, middleX + reach, middleY, head, 1, 0);
            head(g, middleX, middleY - reach, head, 0, -1);
            head(g, middleX, middleY + reach, head, 0, 1);
        }

        private void head(Graphics2D g, int tipX, int tipY, int size, int dx, int dy)
        {
            int[] xs = {tipX, tipX - dx * size - dy * size, tipX - dx * size + dy * size};
            int[] ys = {tipY, tipY - dy * size - dx * size, tipY - dy * size + dx * size};

            g.fillPolygon(xs, ys, 3);
        }
    }

    /**
     * The squares picked out for a group operation.
     *
     * A state, not a key held, so a group can be dragged with both hands free.  Shift-click picks and unpicks, Escape
     * lets go; the geometry is TileSelection's.
     */
    final TileSelection selection = new TileSelection();

    /** True while a drag that began on a picked square is in progress. */
    private boolean groupDragging = false;

    /**
     * Where a shift-drag started, or -1 when one is not in progress.
     *
     * Picking a row of sixty one shift-click at a time is not a feature.
     */
    private int boxAnchorX = -1;
    private int boxAnchorY = -1;

    /** Whether dragging picks squares rather than moving them: shift-drag does too, but a button is discoverable. */
    private boolean selectMode = false;

    /** The rectangle being dragged out now, apart from the real selection so letting go elsewhere changes nothing. */
    private final TileSelection previewSelection = new TileSelection();

    /** Where the dragged group would land, outlined, or empty when nothing is dragged. */
    private final TileSelection landingSelection = new TileSelection();

    /**
     * What a group copy took: one entry per square of the BOUNDING BOX, holes included.
     *
     * A piece of railway with holes is not what the user pointed at, and pasting it would show old tiles through them.
     */
    List<CarriedTile> groupClipboard;

    /**
     * One square of a copied group, by its offset from the top left of what was copied.
     */
    static final class CarriedTile
    {
        final int dx;
        final int dy;
        final LayoutDiagramComponent component;

        CarriedTile(int dx, int dy, LayoutDiagramComponent component)
        {
            this.dx = dx;
            this.dy = dy;
            this.component = component;
        }
    }
    
    /** Where each carried tile came from, for moving a cut's setup; recorded by a copy too, to keep one shape. */
    List<TileGraph.TileKey> clipboardOrigins;

    /**
     * Whether the clipboard was CUT: a cut's setup follows the track, a copy's stays.  Cleared after one paste, or a
     * second would put one station's setup on two squares.
     */
    boolean clipboardWasCut = false;

    /**
     * The squares a cut actually emptied, the picked ones, not the clipboard's bounding box: only these may have their
     * setup moved.
     */
    Set<TileGraph.TileKey> clipboardCutSquares;

    /**
     * The cut squares that held a tile, so `emptyCutOrigins` tells an undone cut from an outstanding one (an empty
     * square is empty either way).
     */
    Set<TileGraph.TileKey> clipboardCutHadTiles;

    /** The generated `newComponents`, for `LayoutEditorSelection`. */
    JPanel newComponents()
    {
        return this.newComponents;
    }

    /**
     * The group and single-tile operations (FR-136): clipboard, paste, move, fill, delete, rotate.  Several fields and
     * methods here are package-private for it.
     */
    final LayoutEditorSelection selectionOps = new LayoutEditorSelection(this);

    /** Shifting the page's contents and resizing it (FR-136); reads the hovered square at the moment of a gesture. */
    final LayoutEditorReshape reshapeOps = new LayoutEditorReshape(this);

    // When true, the diagram does not get repainted, i.e. during bulk operations
    boolean pauseRepaint = false;
    
    // Undo history
    Deque<List<LayoutDiagramComponent>> previousLayoutComponents = new ConcurrentLinkedDeque<>();
    Deque<List<LayoutDiagramComponent>> previousLayoutComponentsRedo = new ConcurrentLinkedDeque<>();

    /**
     * The captions, one snapshot per component snapshot, pushed and popped together: a caption is the setup's, not the
     * tile's.  This page's only, so an undo touches nothing elsewhere.
     */
    Deque<Map<String, Object>> previousCaptions = new ConcurrentLinkedDeque<>();

    Deque<Map<String, Object>> previousCaptionsRedo = new ConcurrentLinkedDeque<>();

    /** Undo and redo (FR-136). */
    final LayoutEditorUndo undoOps = new LayoutEditorUndo(this);

    /** The setup as this window opened, for Cancel; null with no session, cleared once the edits are kept. */
    private JSONObject autonomyAsOpened;

    /**
     * Where each train stood on the railway when this window opened or last saved, by locomotive so a rename keeps it;
     * Cancel and Discard stand them back so.
     */
    private final Map<Locomotive, String[]> railwayAsOpened = new java.util.IdentityHashMap<>();

    /** The session's `turnsSoFar` as the picture was taken: a discard keeps the turns made since. */
    private Map<Object, Integer> turnsAsOpened;

    /** The facing choices where each train stood as the picture was taken: the build a discard restores. */
    private Map<TileGraph.TileKey, List<TilePorts.Side>> choicesAsOpened = java.util.Collections.emptyMap();

    /** Each pictured place turned round, by that build (`turnedRound`). */
    private final Map<Locomotive, String[]> turnedAsOpened = new java.util.IdentityHashMap<>();

    /** How many trains the discard question names before "and N more". */
    private static final int TRAINS_NAMED = 5;

    /**
     * Whether the last `settleUnsavedWork` ended in Discard; its true answer also means nothing to settle, and undoing
     * on that would rewind work autonomy did since.
     */
    private boolean settledByDiscarding;

    /** The session the disk undo note was written through, so dispose can give it back. */
    private AutonomySession autonomySessionForTheNote;

    /**
     * Follows a route's new id into the snapshots Cancel and Ctrl+Z put back (OB-577).
     * @param from the old id
     * @param to the new id
     */
    public void routeRenumbered(int from, int to)
    {
        AutonomyCompanionStore.renumberRouteInSetup(this.autonomyAsOpened, from, to);
        try
        {
            List<List<LayoutDiagramComponent>> steps = new ArrayList<>(this.previousLayoutComponents);
            steps.addAll(this.previousLayoutComponentsRedo);
            for (List<LayoutDiagramComponent> was : steps) LayoutDiagram.renumber(was, from, to);
        }
        catch (Exception e)
        {
            parent.getModel().log(e);
        }
    }

    /**
     * Follows a locomotive's rename into the snapshot Cancel would put back, or a restored name missing from the
     * database would invalidate the whole layout.
     * @param from the old name
     * @param to the new name, or null when it was deleted
     */
    public void autonomyLocomotiveRenamed(String from, String to)
    {
        AutonomyCompanionStore.repairLocomotiveInSetup(this.autonomyAsOpened, from, to);

        // And every undo snapshot, as restoring one writes and saves the page's point properties.
        for (Map<String, Object> was : this.previousCaptions)
        {
            AutonomyCompanionStore.repairLocomotiveInPageSnapshot(was, from, to);
        }

        for (Map<String, Object> was : this.previousCaptionsRedo)
        {
            AutonomyCompanionStore.repairLocomotiveInPageSnapshot(was, from, to);
        }
    }

    /**
     * Puts a value saved for a locomotive (its preset speed) into the snapshots Cancel and Ctrl+Z put back, as the
     * setup's own copies took it: it is the train's, not this window's work, so neither undoes it nor asks about it.
     */
    public void autonomyRecordUpdated(String locomotive, String key, Object value)
    {
        AutonomyCompanionStore.updateRecordInSetup(this.autonomyAsOpened, locomotive, key, value);

        List<Map<String, Object>> held = new ArrayList<>(this.previousCaptions);

        held.addAll(this.previousCaptionsRedo);

        for (Map<String, Object> was : held)
        {
            AutonomyCompanionStore.updateRecordInPageSnapshot(was, locomotive, key, value);
        }
    }

    /**
     * Takes the undo point, in memory (for Cancel) and on disk (OB-108, for a restart after the process dies with an
     * editor open), always together: a page or mode switch moves both.
     * @param live the session to snapshot, or null when there is none
     */
    private void takeTheUndoPoint(AutonomySession live)
    {
        this.autonomyAsOpened = live == null ? null : live.snapshotSetup();

        this.autonomySessionForTheNote = live;

        // A note that cannot be renewed is stale, so it goes; said only when it could neither go nor be made harmless
        if (live != null && !live.beginEditSession() && live.getStore().hasUnfinishedEditNote()
            && live.getStore().forgetTheNote() == AutonomyCompanionStore.Note.STALE)
        {
            parent.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.noteRenewalFailed");
        }

        pictureTheRailway(live);
    }

    /** Takes `railwayAsOpened` and `turnsAsOpened` again. */
    private void pictureTheRailway(AutonomySession live)
    {
        this.turnsAsOpened = live == null ? null : live.turnsSoFar();

        this.choicesAsOpened = live == null ? java.util.Collections.emptyMap() : live.choicesWhereTrainsStand();

        this.railwayAsOpened.clear();
        this.turnedAsOpened.clear();

        for (Map.Entry<String, String[]> each : railwayNow().entrySet())
        {
            Locomotive loc = parent.getModel().getLocByName(each.getKey());

            if (loc != null) this.railwayAsOpened.put(loc, each.getValue());

            if (loc != null && live != null) this.turnedAsOpened.put(loc, turnedRound(each.getValue(), live));
        }
    }

    /** Where the railway has each train now, by name (the window's `whereTheTrainsAre`). */
    private Map<String, String[]> railwayNow()
    {
        return parent == null ? new java.util.LinkedHashMap<>() : parent.whereTheTrainsAre();
    }

    /**
     * The picture by each train's name now, a deleted one left out, and null for a train the railway has now and had
     * not then.  With `keepingTheTurns`, a train turned since faces the other way there, by the build as pictured.
     */
    private Map<String, String[]> railwayAsPictured(boolean keepingTheTurns)
    {
        Map<String, String[]> back = new java.util.TreeMap<>();
        Set<String> turned = keepingTheTurns ? trainsTurnedSince(parent.getAutonomySession())
            : java.util.Collections.<String>emptySet();

        for (String now : railwayNow().keySet()) back.put(now, null);

        for (Map.Entry<Locomotive, String[]> each : this.railwayAsOpened.entrySet())
        {
            String name = each.getKey().getName();

            if (parent.getModel().getLocByName(name) != each.getKey()) continue;

            back.put(name, turned.contains(name) ? this.turnedAsOpened.getOrDefault(each.getKey(), each.getValue())
                : each.getValue());
        }

        return back;
    }

    /** The trains turned an odd number of times since the picture, by name (`AutonomySession.turnedSince`). */
    private Set<String> trainsTurnedSince(AutonomySession autonomy)
    {
        return autonomy == null ? java.util.Collections.<String>emptySet() : autonomy.turnedSince(this.turnsAsOpened);
    }

    /** A pictured place on the copy of its square facing the other way, or as pictured where the square has none. */
    private String[] turnedRound(String[] was, AutonomySession autonomy)
    {
        TilePorts.Side facing = null;

        for (TilePorts.Side side : TilePorts.Side.values()) if (side.name().equals(was[4])) facing = side;

        TileGraph.TileKey square = was[3] == null ? null : AutonomyCompanionStore.parseTileKey(was[3]);
        TilePorts.Side other = autonomy.theOtherFacing(square, facing);
        Point copy = other == null ? null
            : autonomy.copyFacing(square, other, parent.getModel().getAutoLayoutIfLoaded());

        if (copy == null) return was;

        String[] turned = was.clone();

        turned[0] = copy.getName();
        turned[4] = other.name();

        return turned;
    }

    /** The setup as this window opened it, each train turned since turned there too, by the build as pictured. */
    private JSONObject asOpenedKeepingTheTurns(AutonomySession autonomy)
    {
        return autonomy.withTheseTrainsTurned(this.autonomyAsOpened, trainsTurnedSince(autonomy), this.choicesAsOpened);
    }

    /** The question, with a sentence naming the trains a discard moves; word for word where there are none. */
    private String withTheTrainsMovingBack(String question)
    {
        Map<String, String[]> now = railwayNow();
        List<String> moving = new ArrayList<>();

        for (Map.Entry<String, String[]> was : railwayAsPictured(true).entrySet())
        {
            // Not a train deleted meanwhile, which only stands on the railway until the rebuild
            if (parent.getModel().getLocByName(was.getKey()) != null
                && !java.util.Objects.equals(placeOf(was.getValue()), placeOf(now.get(was.getKey()))))
            {
                moving.add(was.getKey());
            }
        }

        if (moving.isEmpty()) return question;

        String names = WrappingOptionPaneUI.names(moving.subList(0, Math.min(TRAINS_NAMED, moving.size())));

        if (moving.size() > TRAINS_NAMED)
        {
            names = I18n.f("autolayout.ui.routeNamesAndMore", names, moving.size() - TRAINS_NAMED);
        }

        return question + "\n\n" + I18n.f("autosetup.ui.trainsGoBackOnDiscard", names);
    }

    /** A place `whereTheTrainsAre` read, by squares rather than Point names, which a station's rename changes. */
    private static List<Object> placeOf(String[] at)
    {
        if (at == null) return null;

        Set<String> road = new java.util.TreeSet<>();
        JSONObject squares = at[5] == null ? new JSONObject() : new JSONObject(at[5]);

        for (String point : squares.keySet()) road.add(String.valueOf(squares.get(point)));

        return java.util.Arrays.asList(at[3] == null ? at[0] : at[3], at[4], at[1], road);
    }

    /**
     * Gives the disk note back in dispose, the one thing every way of closing passes through; a left note would revert
     * saved work at the next session build.  A page or mode switch keeps the frame, and `arriveAt` re-takes the note.
     */
    @Override
    public void dispose()
    {
        this.trainDrag.abandon();

        Toolkit.getDefaultToolkit().removeAWTEventListener(this.pointerWatch);

        if (this.autonomySessionForTheNote != null)
        {
            // Said when it fails (a sync client can win the delete); the note left is harmless.
            if (!this.autonomySessionForTheNote.endEditSession() && parent.getModel() != null)
            {
                parent.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.editSessionNotCleared");
            }

            this.autonomySessionForTheNote = null;
        }

        super.dispose();

        // And Edit asked again
        if (parent != null) parent.editorWindowClosed();
    }

    /**
     * @param ui a main window
     * @return whether this is that window's editor
     */
    public boolean isEditorOf(Main ui)
    {
        return this.parent == ui;
    }

    /**
     * Whether the setup changed since this window opened, which closing must ask (MT-406): the per-gesture rebuild
     * saves and clears the session's flag, so the opening snapshot is compared too.
     * @return true when there is something Cancel would throw away
     */
    private boolean hasUnsavedAutonomyWork()
    {
        if (autonomyPanel.isDirty()) return true;

        AutonomySession autonomy = parent.getAutonomySession();

        return this.autonomyAsOpened != null && autonomy != null
            && (autonomy.aGestureOvertookTheRailwaysPause()
                || !asOpenedKeepingTheTurns(autonomy).similar(autonomy.snapshotSetup()));
    }

    /**
     * Throws away this window's autonomy edits, putting the opening setup back in memory and on disk (MT-406), and
     * every train back where `railwayAsOpened` has it, keeping its turns.
     * @return null when it worked, or the reason it did not
     */
    private String discardAutonomyWork()
    {
        AutonomySession autonomy = parent.getAutonomySession();

        String failed;

        // By the names now, read before the setup is restored
        Map<String, String[]> standingBefore = railwayAsPictured(false);
        Set<String> turned = trainsTurnedSince(autonomy);

        if (this.autonomyAsOpened == null || autonomy == null) failed = autonomyPanel.discardEdits();
        else if (!autonomy.restoreSetup(this.autonomyAsOpened)) failed = I18n.t("autosetup.log.restoreFailedAfterCancel");
        else failed = null;

        // The railway follows at once, before the window goes, or a fold would write the discarded edit back.  Declines
        // while autonomy runs.
        if (failed == null && autonomy != null)
        {
            Object before = parent.getModel().getAutoLayoutIfLoaded();

            parent.rebuildRunningLayoutFromSetup(standingBefore);

            org.traincontrol.automation.Layout rebuilt = parent.getModel().getAutoLayoutIfLoaded();

            turnAgain(autonomy, turned, rebuilt != before ? rebuilt : null);
        }

        return failed;
    }

    /**
     * Puts the setup back as the window opened it, with the page re-read beside it; each train turned since is turned
     * by the build as pictured and stood so on the railway, whose facing the reset's fold writes over the setup's.
     */
    private void undoAutonomyEdits()
    {
        if (this.autonomyAsOpened == null) return;

        AutonomySession autonomy = parent.getAutonomySession();
        Map<String, String[]> standing = railwayAsPictured(true);

        if (autonomy != null && !autonomy.restoreSetup(asOpenedKeepingTheTurns(autonomy)) && parent.getModel() != null)
        {
            parent.getModel().logf(java.util.logging.Level.SEVERE, "autosetup.log.restoreFailedAfterCancel");
        }
        else if (autonomy != null)
        {
            parent.standTheTrainsBack(standing);
        }

        this.autonomyAsOpened = null;
    }

    /**
     * Turns each train turned since the picture where the restored setup (and the railway if given) now has it, and
     * saves.
     */
    private void turnAgain(AutonomySession autonomy, Set<String> trains,
        org.traincontrol.automation.Layout railway)
    {
        if (trains.isEmpty()) return;

        for (String train : trains) autonomy.flipFacing(train, railway);

        rememberAutonomy(autonomy);

        parent.autonomySetupChanged();
    }

    void rememberAutonomy(AutonomySession autonomy)
    {
        if (autonomy == null) return;

        if (!autonomy.saveQuietly() && parent.getModel() != null)
        {
            parent.getModel().logf(java.util.logging.Level.SEVERE, "autosetup.log.saveFailedAfterEdit");
        }
    }

    /**
     * Added to the window's base floor of 630 so Cancel is never cut off at any diagram size (OB-342): 80 leaves it 5
     * pixels clear at 125%.  `sizeForDiagram` also never goes below what the layout asks for, which differs at 150%.
     */
    private static final int EXTRA_MINIMUM_HEIGHT = 80;

    public static final int MAX_UNDO_HISTORY = 100;
    
    // Repaint state
    private final ReentrantLock lock = new ReentrantLock();
    private boolean isRunning = false;
    private boolean needsRerun = false;

    /** Whether the pending redraw has begun reading; a request before that is part of it. */
    private boolean redrawStarted = false;
    
    // Reference to the right click menu
    LayoutEditorContextMenu popup;

    /**
     * `FlowLayout`'s gap around the diagram, included in the panel's size, or a CENTER layout puts the diagram at a
     * negative x no scroll reaches.
     */
    private static final int DIAGRAM_GAP = 5;

    /** Slack beyond the diagram's width, so it can be scrolled past its edges. */
    private static final int DIAGRAM_SLACK_COLUMNS = 1;

    /**
     * Popup window showing editable train layouts
     * @param l reference to the layout
     * @param size size of each tile, in pixels
     */
    public LayoutEditor(LayoutDiagram l, int size, Main ui, int pageIndex)
    {
        initComponents();
        ApplicationLook.applyWindowIcon(this);

        // Bold 12 like every other button; the designer drew these at 11.
        UiStyle.button(saveButton);
        UiStyle.button(cancelButton);

        // After the layout has settled, so the content's height is the new one (OB-399).
        addComponentListener(new ComponentAdapter()
        {
            @Override
            public void componentResized(ComponentEvent e)
            {
                SwingUtilities.invokeLater(() -> sizeTheFindings());
            }
        });

        // The designer's panel, kept before the sidebar wraps it: three places swap controls in its GroupLayout.
        this.formPane = getContentPane();

        // Centered, with gaps this class sizes the panel by (OB-172), so the left edge can be scrolled to.
        this.ExtLayoutPanel.setLayout(new FlowLayout(FlowLayout.CENTER, DIAGRAM_GAP, DIAGRAM_GAP));
        this.parent = ui;
        this.size = size;
        this.layout = l;

        // A failed build disposes its frame, or an invisible editor would gray Edit for the session.
        try
        {
            // The setup as it stands, before anything here touches it: gestures write it as they go, so Cancel needs
            // this snapshot.
            AutonomySession opened = ui == null ? null : ui.getAutonomySession();

            takeTheUndoPoint(opened);
        
            // Mirror address preference
            this.showAddressCheckbox.setSelected(l.getShowAddress());

            // The box says what the page shows: it may arrive with text hidden (FR-133, OB-364)
            this.showTextCheckbox.setSelected(!l.getEditHideText());

            mountGridToggle();
        
            this.setFocusable(true);
            this.requestFocusInWindow();
        
            // The form's palette heading, read before autonomy mode renames it.
            this.paletteHeading = this.jLabel1.getText();

            buildPalette();

            showDiagramSize();

        // The pointer, watched wherever it arrives; removed in dispose
            Toolkit.getDefaultToolkit().addAWTEventListener(this.pointerWatch, AWTEvent.MOUSE_EVENT_MASK);
        }
        catch (RuntimeException | Error failed)
        {
            dispose();

            throw failed;
        }
    }

    /**
     * Control+G: shows or hides the track lengths (OB-019), in autonomy mode only, silently otherwise; through doClick
     * so the preference is written.
     */
    private void toggleTrackLengths()
    {
        if (autonomyPanel == null) return;

        autonomyPanel.getShowLengths().doClick();
    }

    /**
     * The palette of track pieces (OB-017), rebuilt when leaving autonomy mode, which emptied the panel and changed its
     * layout.
     */
    private void buildPalette()
    {
        this.newComponents.removeAll();

        // Display the items in a grid
        this.newComponents.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.NONE; // Prevent scaling
        gbc.weightx = 0; // Components won't stretch horizontally
        gbc.weighty = 0; // Components won't stretch vertically
        gbc.gridx = 0; // Starting column
        gbc.gridy = 0; // Starting row
        gbc.anchor = GridBagConstraints.NORTH; // Anchor to top
        gbc.insets = new Insets(2, 2, 2, 2); // Top, left, bottom, right padding

        int cols = 3;
        
        // Initialize components we can place
        for (LayoutDiagramComponent.componentType type : LayoutDiagramComponent.componentType.values())
        {
            this.newComponents.add(this.getLabel(type, "text"), gbc);

            // Move to the next grid position
            gbc.gridx++;
            if (gbc.gridx >= cols)
            {
                gbc.gridx = 0;
                gbc.gridy++;
            }
        }
        
        // Add a filler at the bottom to push everything up
        gbc.gridx = 0;
        gbc.gridy++;
        gbc.gridwidth = cols;
        gbc.weighty = 1; // absorbs vertical space
        
        JPanel filler = new JPanel();
        filler.setOpaque(false);                // transparent
        filler.setPreferredSize(new Dimension(0, 0)); // no default height
        filler.setMinimumSize(new Dimension(0, 0));   // no minimum height
        this.newComponents.add(filler, gbc);

        if (this.paletteHeading != null) this.jLabel1.setText(this.paletteHeading);

        this.newComponents.revalidate();
        this.newComponents.repaint();
    }

    /** The palette heading in a track diagram editor. */
    private String paletteHeading;

    public boolean hasToolFlag()
    {
        return this.toolFlag != null;
    }
    
    /**
     * The column a label sits in, for callers outside this class.
     */
    public int getGridX(LayoutLabel label)
    {
        return getX(label);
    }

    /**
     * The row a label sits in.
     */
    public int getGridY(LayoutLabel label)
    {
        return getY(label);
    }

    int getX(LayoutLabel label)
    {
        return grid.getCoordinates(label)[0];
    }
    
    int getY(LayoutLabel label)
    {
        return grid.getCoordinates(label)[1];
    }
    
    /**
     * Generates a new label based on the specified type, so that it can be placed on the diagram
     */
    private LayoutLabel getLabel(LayoutDiagramComponent.componentType type, String defaultText)
    {
        try
        {
            LayoutDiagramComponent component = new LayoutDiagramComponent(type, 0, 0, 0, 0, 0, 0, Accessory.accessoryDecoderType.MM2);
            
            // Set a default address, otherwise switches will become unclickable after saving
            if (component.isClickable())
            {
                component.setLogicalAddress(1, Accessory.accessoryDecoderType.MM2, false);
            }
            
            if (type == LayoutDiagramComponent.componentType.TEXT)
            {
                component.setLabel(defaultText);   
            }
            
            LayoutLabel newLabel = new LayoutLabel(component, this, this.size, parent, true);
            
            // We need to add the text back on top of the icon
            if (type == LayoutDiagramComponent.componentType.TEXT)
            {
                newLabel.setText(defaultText);
            
                newLabel.setForeground(Color.black);
                newLabel.setFont(new Font("Sans Serif", Font.PLAIN, this.size / 2));
                newLabel.setVerticalTextPosition(JLabel.CENTER); 
                newLabel.setHorizontalTextPosition(JLabel.CENTER);
            }
            
            newLabel.setCursor(HandPointer.cursor());
            
            newLabel.setBorder(BorderFactory.createLineBorder(COMPONENT_BORDER_DEFAULT_COLOR, NEW_COMPONENT_BORDER_WIDTH));
            
            return newLabel;
        }
        catch (Exception e)
        {
            this.parent.getModel().log(e.toString());
            this.parent.getModel().log(e);
        }
        
        return null;
    }
    
    /**
     * Key press on a tile
     */
    public void receiveKeyEvent(KeyEvent e, LayoutLabel label)
    {
        // A key listener wired here later would paste tiles in autonomy mode unnoticed.
        if (isAutonomyMode()) return;
        
        if (is(e, PASTE_KEY))
        {
            if (this.hasToolFlag())
            {
                this.executeTool(label);
            }
        }
    }
    
    /**
     * The station on a square, from the session, for the autonomy editor's tooltip; null for no tooltip.
     * @param label the square under the pointer
     * @return the station's name, or null
     */
    private String stationNameOn(LayoutLabel label)
    {
        if (label == null || this.parent == null || this.layout == null) return null;

        int x = getX(label);
        int y = getY(label);

        // The palette.
        if (x < 0 || y < 0) return null;

        return this.parent.autonomyStationNameAt(new TileGraph.TileKey(this.layout.getName(), x, y));
    }

    /**
     * What the square under the pointer says in autonomy mode: its station, and a hand with one short line where a
     * click changes directions, by the panel's own rule (FR-112).
     * @param label the square under the pointer
     */
    private void showWhatAClickDoes(LayoutLabel label)
    {
        String name = stationNameOn(label);

        int x = getX(label);
        int y = getY(label);

        boolean turns = autonomyPanel != null && x >= 0 && y >= 0 && autonomyPanel.clickChangesDirections(
            new TileGraph.TileKey(this.layout.getName(), x, y));

        label.setCursor(turns ? HandPointer.cursor() : null);

        // The line only until a square has been clicked (MT-697); the hand stays
        String says = turns && !squareClicked ? I18n.t("autosetup.ui.tooltipClickToChangeDirections") : null;

        label.setToolTipText(name == null ? says : says == null ? name
            : "<html>" + escaped(name) + "<br>" + escaped(says) + "</html>");
    }

    /** Text as HTML shows it literally. */
    private static String escaped(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * The square under the pointer in autonomy mode, or null (OB-198), for Control+H, S and E.  A stale label from a
     * page left behind is forgotten, not merely refused.
     * @return the square, or null when the pointer is over none this window can answer about
     */
    public TileGraph.TileKey hoveredSquare()
    {
        LayoutLabel over = autonomyHover;

        if (over == null || layout == null) return null;

        int x = getX(over);
        int y = getY(over);

        // A label left by a page change, or the palette's.
        if (x < 0 || y < 0)
        {
            autonomyHover = null;

            return null;
        }

        return new TileGraph.TileKey(layout.getName(), x, y);
    }

    /** A Control shortcut's prompt, given `hoveredSquare` where there is one and an autonomy panel to ask. */
    private void onTheHoveredSquare(Consumer<TileGraph.TileKey> prompt)
    {
        TileGraph.TileKey over = hoveredSquare();

        // Not while a page switch is under way: the setup is being read again.
        if (over != null && autonomyPanel != null && !switching && !changingPage) prompt.accept(over);
    }

    public void receiveMoveEvent(MouseEvent e, LayoutLabel label)
    {
        // No placement preview in autonomy mode, but the blue outline (OB-091) says which square a right-click acts on.
        // `lastHoveredX/Y` stay unset: they are where a paste would land.
        if (isAutonomyMode())
        {
            if (label == null || (this.popup != null && this.popup.isVisible())) return;

            // Kept where a shortcut can find it (MT-258): `lastHoveredX/Y` hold -1,-1 and a null label here.
            autonomyHover = label;
            this.pointerOnGrid = true;

            // The square's name and the click hand (FR-112); set outside the invokeLater, as a tooltip is read when the
            // pointer settles.
            showWhatAClickDoes(label);

            SwingUtilities.invokeLater(() ->
            {
                this.clearBordersFromChildren(this.grid.getContainer());
                this.highlightLabel(label, COMPONENT_BORDER_HOVERED_COLOR);
            });

            return;
        }

        if (this.popup != null && this.popup.isVisible()) return;

        lastHoveredX = getX(label);
        lastHoveredY = getY(label);

        this.pointerOnGrid = lastHoveredX != -1;
     
        if (label != null)
        {
            //label.setBackground(Color.red);
            
            if (lastHoveredX == -1)
            {
                label.setToolTipText(
                    I18n.f("layout.ui.tooltipPlaceNewComponent", label.getComponent().getUserFriendlyTypeName())
                );
            }
            else
            {
                String toolTipText = I18n.t("layout.ui.tooltipRightClickOptions");

                String componentString = "";

                if (this.hasToolFlag())
                {
                    if (lastComponent != null)
                    {
                        componentString = lastComponent.getUserFriendlyTypeName();
                    }
                    
                    if (!componentString.isEmpty())
                    {
                        label.setToolTipText(
                            I18n.f("layout.ui.tooltipPasteTile", componentString, toolTipText)
                        );
                    }
                }
                else if (this.layout.getComponent(lastHoveredX, lastHoveredY) != null)
                {
                    componentString = this.layout.getComponent(lastHoveredX, lastHoveredY).getUserFriendlyTypeName();
                    if (!componentString.isEmpty())
                    {
                        label.setToolTipText(
                            I18n.f("layout.ui.tooltipCutTile", componentString, toolTipText)
                        );
                    }
                }
                else if (this.canUndo())
                {
                    label.setToolTipText(toolTipText);
                }
            }
                
            if (lastHoveredX != -1 && lastHoveredY != -1)
            {
                if (isSelectionHandle(label))
                {
                    label.setCursor(new Cursor(Cursor.MOVE_CURSOR));
                }
                else if (this.hasToolFlag() && !this.selectMode)
                {
                    label.setCursor(HandPointer.cursor());
                }
                else
                {
                    // Inherited, not copied: a crosshair while a drag picks (setSelectMode), else the arrow.
                    label.setCursor(null);
                }

                SwingUtilities.invokeLater(() ->
                {
                    this.clearBordersFromChildren(this.grid.getContainer());
                    this.highlightLabel(label, COMPONENT_BORDER_HOVERED_COLOR);

                    // The hover cleared every border, the selection, grip, box and landing too: drawn back.
                    if (!this.selection.isEmpty() || this.boxAnchorX >= 0 || !this.landingSelection.isEmpty())
                    {
                        this.refreshSelectionBorders();
                    }
                });
            }
        }
        
        // lastHoveredLabel = label;
    }
    
    /** The square a drag started on, so a click can be told from a drag on release. */
    private LayoutLabel dragSource = null;

    /**
     * The square of a box Escape dropped with the button down: its release's click is ignored, once.  Forgotten by the
     * next press, and by any release that makes no click.
     */
    private LayoutLabel clickToIgnore = null;

    /** The train being dragged from station to station in the autonomy editor (FR-160). */
    private final LayoutEditorTrainDrag trainDrag = new LayoutEditorTrainDrag(this);

    /**
     * A press that may begin dragging the train drawn under it (FR-160), for a station's caption sitting over it.
     * @return whether the press landed on a train that can be dragged
     */
    public boolean pressTrain(MouseEvent e)
    {
        return isAutonomyMode() && this.trainDrag.press(e);
    }

    /** The pointer moved with the button down after `pressTrain` said yes (FR-160). */
    public void dragTrain(MouseEvent e)
    {
        this.trainDrag.move(e);
    }

    /** The button went up after `pressTrain` said yes (FR-160). */
    public void releaseTrain(MouseEvent e)
    {
        this.trainDrag.release(e);
    }

    /** Ignores the click that ends the current press, once, as for a box Escape dropped. */
    void ignoreTheClickOf(LayoutLabel label)
    {
        this.clickToIgnore = label;
    }

    /** Whether the pointer moved with the button down since the last left press; AWT then makes no click. */
    private boolean pressMoved = false;

    /**
     * Whether the pointer is over this grid, which the selection's redraw asks before drawing the hover outline back.
     */
    private boolean pointerOnGrid = false;

    private boolean isSelectionHandle(LayoutLabel label)
    {
        if (label == null) return false;

        int[] handle = this.selection.handle();

        return handle != null && getX(label) == handle[0] && getY(label) == handle[1];
    }

    public void beginDrag(MouseEvent e, LayoutLabel label)
    {
        // A new press: any click to ignore was the last press's
        this.clickToIgnore = null;

        this.pressMoved = false;

        // Nothing is picked up between a switch's Discard and its arrival (`receiveClickEvent`).
        if (switching || changingPage) return;

        // Dragging moves track; in autonomy mode that would be a silent accident.  A train is the one thing it drags
        // there (FR-160).
        if (isAutonomyMode())
        {
            this.trainDrag.press(e);

            return;
        }

        // The grip first, or picking mode would swallow it.
        if (label != null && isSelectionHandle(label))
        {
            beginGroupDrag(label);

            return;
        }

        // Shift held: a box, picked on release.
        if (label != null && (e.isShiftDown() || this.selectMode)
            && getX(label) >= 0 && getY(label) >= 0)
        {
            this.boxAnchorX = getX(label);
            this.boxAnchorY = getY(label);
            this.dragSource = label;
            this.groupDragging = false;

            return;
        }

        this.boxAnchorX = -1;
        this.boxAnchorY = -1;

        // From a picked square the whole selection moves; from an unpicked one only that tile, keeping the selection.
        if (label != null && !this.selection.isEmpty()
            && this.selection.contains(getX(label), getY(label)))
        {
            beginGroupDrag(label);

            return;
        }

        this.groupDragging = false;

        if (label != null && label.getComponent() != null)
        {
            // Placing is not dragging (OB-169): with a palette tile held a press starts nothing, and the click places.
            if (selectionOps.placingFromPalette() && (getX(label) != -1 || getY(label) != -1)) return;

            this.dragSource = label;

            if (getX(label) == -1 && getY(label) == -1)
            {
                this.initCopy(label, label.getComponent(), false);
                this.highlightLabel(label, NEW_COMPONENT_BORDER_ACTIVE_COLOR);
            }
            else
            {
                this.initCopy(label, null, true);
            }

            dragWindow = new JWindow();

            // A text tile is carried as the diagram draws it, under the pointer (OB-478)
            if (label.getComponent().isText() && pickUpText(label, e.getPoint())) return;

            // Create a floating window with a copy of the label
            ghostLabel = new JLabel(label.getIcon());
            ghostLabel.setText(label.getComponent().getLabel());
            ghostLabel.setSize(label.getSize());
            
            // Only show border if there is no label
            if ("".equals(label.getComponent().getLabel()))
            {
                ghostLabel.setBorder(new LineBorder(Color.BLACK, 1));
            }
            
            dragWindow.setBackground(new Color(0,0,0,0)); // transparent
            dragWindow.getContentPane().add(ghostLabel);
            dragWindow.pack();
            dragWindow.setVisible(false);
        }
    }

    /**
     * Carries a text tile's words as the diagram draws them (its font at this zoom, its white halo), held where pressed.
     * @return false where the diagram draws none (Text Labels off)
     */
    private boolean pickUpText(LayoutLabel label, java.awt.Point pressed)
    {
        for (Component c : label.getParent().getComponents())
        {
            if (!(c instanceof StationCaption) || ((StationCaption) c).getText().isEmpty() || c.getX() != label.getX()
                || c.getY() >= label.getY() + label.getHeight() || c.getY() + c.getHeight() <= label.getY()) continue;

            java.awt.Point grab = SwingUtilities.convertPoint(label, pressed, c);

            showCaptionGhost(SharpIcon.painted(this, Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), c::paint),
                grab.x, grab.y);
            moveCaptionGhost(SwingUtilities.convertPoint(label, pressed, getLayeredPane()));

            return true;
        }

        return false;
    }

    /** Picks the whole selection up, from a square inside it or from its grip. */
    private void beginGroupDrag(LayoutLabel label)
    {
        this.dragSource = label;
        this.groupDragging = true;

        // The tiles themselves, not a count: the eye checks the shape against the gap.
        Icon carried = selectionPreview();

        ghostLabel = carried == null
            ? new JLabel(I18n.f("layout.ui.dragGroup", this.selection.size())) : new JLabel(carried);

        ghostLabel.setOpaque(true);
        ghostLabel.setBackground(Color.WHITE);
        ghostLabel.setBorder(new LineBorder(COMPONENT_BORDER_SELECTED_COLOR, 2));

        dragWindow = new JWindow();
        dragWindow.getContentPane().add(ghostLabel);
        dragWindow.pack();
        dragWindow.setVisible(false);
    }

    /**
     * The picked squares as one picture laid out as on the diagram, scaled down for a large group.
     * @return the picture, or null where there is nothing to draw
     */
    private Icon selectionPreview()
    {
        int[] bounds = this.selection.bounds();

        if (bounds == null || grid == null) return null;

        int across = bounds[2] - bounds[0] + 1;
        int down = bounds[3] - bounds[1] + 1;

        double scale = Math.min(1.0, MAX_DRAG_PREVIEW / (double) (Math.max(across, down) * size));

        int cell = Math.max(4, (int) Math.round(size * scale));

        // Each square through an image at its place's size in the picture's pixels: an icon paints at its own size
        return SharpIcon.painted(this, Math.max(1, across * cell), Math.max(1, down * cell), g ->
        {
            double s = g.getTransform().getScaleX();

            g.setTransform(new java.awt.geom.AffineTransform());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

            for (TileSelection.At at : this.selection.all())
            {
                LayoutLabel from = grid.getValueAt(at.getX(), at.getY());

                if (from == null || from.getIcon() == null) continue;

                int x = (int) Math.round((at.getX() - bounds[0]) * cell * s);
                int y = (int) Math.round((at.getY() - bounds[1]) * cell * s);
                int w = (int) Math.round((at.getX() - bounds[0] + 1) * cell * s) - x;
                int h = (int) Math.round((at.getY() - bounds[1] + 1) * cell * s) - y;
                BufferedImage one = new BufferedImage(
                    Math.max(1, (int) Math.round(from.getIcon().getIconWidth() * w / (double) cell)),
                    Math.max(1, (int) Math.round(from.getIcon().getIconHeight() * h / (double) cell)),
                    BufferedImage.TYPE_INT_ARGB);
                Graphics2D oneG = one.createGraphics();

                try
                {
                    oneG.scale(w / (double) cell, h / (double) cell);
                    from.getIcon().paintIcon(from, oneG, 0, 0);
                }
                finally
                {
                    oneG.dispose();
                }

                g.drawImage(one, x, y, w, h, null);
            }
        });
    }

    /** The longest side a dragged group is drawn at, in pixels, so it does not hide the diagram. */
    private static final int MAX_DRAG_PREVIEW = 260;

    public void updateDrag(MouseEvent e, LayoutLabel label)
    {
        // A move with the button down: the release makes no click
        this.pressMoved = true;

        if (isAutonomyMode())
        {
            this.trainDrag.move(e);

            return;
        }

        if (this.groupDragging && this.dragSource != null)
        {
            LayoutLabel over = getLastHoveredLabel();

            if (over != null && getX(over) >= 0 && getY(over) >= 0)
            {
                this.landingSelection.clear();

                for (TileSelection.At at
                    : this.selection.movedBy(getX(over) - getX(this.dragSource),
                        getY(over) - getY(this.dragSource)))
                {
                    this.landingSelection.add(at.getX(), at.getY());
                }

                this.refreshSelectionBorders();
            }
        }

        if (this.boxAnchorX >= 0 && this.boxAnchorY >= 0)
        {
            LayoutLabel over = getLastHoveredLabel();

            if (over != null && getX(over) >= 0 && getY(over) >= 0)
            {
                this.previewSelection.clear();
                this.previewSelection.addRectangle(this.boxAnchorX, this.boxAnchorY,
                    getX(over), getY(over));

                this.refreshSelectionBorders();
            }

            return;
        }

        if (this.captionGhost != null)
        {
            moveCaptionGhost(SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), getLayeredPane()));
        }
        else if (dragWindow != null)
        {
            java.awt.Point screenPoint = e.getLocationOnScreen();
            dragWindow.setLocation(screenPoint.x + 10, screenPoint.y + 10);
            dragWindow.setVisible(true);
        }
    }

    public void endDrag(MouseEvent e, LayoutLabel label)
    {
        // A drag begun before a switch's Discard is put down nowhere after it, as `beginDrag` starts none then.
        if (switching || changingPage)
        {
            this.trainDrag.abandon();

            if (dragWindow != null) dragWindow.dispose();

            hideCaptionGhost();

            this.dragWindow = null;
            this.dragSource = null;
            this.groupDragging = false;

            return;
        }

        if (isAutonomyMode())
        {
            this.trainDrag.release(e);

            return;
        }

        // The click to ignore goes if this release makes none, or the square's next click would be swallowed.
        if (this.clickToIgnore != null && (this.pressMoved || this.getLastHoveredLabel() != this.clickToIgnore))
        {
            this.clickToIgnore = null;
        }

        // A box closes here, and never opened a drag window - so this is checked before that branch
        // rather than inside it.
        if (this.boxAnchorX >= 0 && this.boxAnchorY >= 0)
        {
            LayoutLabel to = getLastHoveredLabel();

            int anchorX = this.boxAnchorX;
            int anchorY = this.boxAnchorY;

            this.boxAnchorX = -1;
            this.boxAnchorY = -1;
            this.dragSource = null;

            this.previewSelection.clear();

            // Released on the square it started on is a shift-CLICK, and receiveClickEvent toggles
            // that one.  Handling it here as well would toggle it twice, which is to say not at all.
            if (to == null || (getX(to) == anchorX && getY(to) == anchorY))
            {
                this.refreshSelectionBorders();

                return;
            }

            this.selection.addRectangle(anchorX, anchorY, getX(to), getY(to));

            if (this.selectOnce) setSelectMode(false);

            this.refreshSelectionBorders();

            return;
        }

        if (dragWindow != null)
        {
            dragWindow.dispose();
            dragWindow = null;

            hideCaptionGhost();
            
            LayoutLabel target = getLastHoveredLabel();

            LayoutLabel source = this.dragSource;

            this.dragSource = null;

            if (this.groupDragging)
            {
                this.groupDragging = false;

                this.landingSelection.clear();

                if (target != null && source != null
                    && !moveSelection(getX(target) - getX(source), getY(target) - getY(source)))
                {
                    // A refused move repaints too (OB-161), or the landing outlines stay behind its dialog.
                    this.refreshSelectionBorders();
                }

                return;
            }

            // Nothing under the pointer (the palette is -1,-1): executing would throw on the event thread.
            if (target == null) return;

            // A press and release on one square is a click: executing would push an undo entry and mark the page
            // unsaved for nothing.
            if (source != null && target == source)
            {
                resetClipboard();
                return;
            }

            // Snap to grid logic
            executeTool(target);
        }
    }
    
    /**
     * The autonomy tools, mounted in place of the palette in newComponents, whose layout is already hand-set; not
     * ExtLayoutPanel, which LayoutGrid re-lays out on every redraw.
     */
    private AutonomyEditorPanel autonomyPanel;

    // The diagram with the findings beneath, once fitted; kept so a second call does not stack a copy.
    private JPanel autonomyFindings;

    private AutonomyBanner autonomyBanner;

    // The column holding Addresses and the lengths toggle in autonomy mode
    private JPanel autonomyVisibility;

    /**
     * Turns autonomy setup on or off, without layout.setEdit(), so labels and text stay as when trains run.
     * @param session the setup to edit, or null to go back to editing the diagram
     */
    public void setAutonomyMode(AutonomySession session)
    {
        // Resizing the page is editing the diagram, so its buttons go with the palette; Toggle Visibility stays.
        if (this.diagramSize != null) this.diagramSize.setVisible(session == null);
        if (this.plusButton != null) this.plusButton.setVisible(session == null);
        if (this.minusButton != null) this.minusButton.setVisible(session == null);

        // And the Text Labels box, which the autonomy editor has its own copy of (FR-133): hidden, as it is the form's.
        if (this.showTextCheckbox != null) this.showTextCheckbox.setVisible(session == null);

        if (this.gapUnderTextLabels != null) this.gapUnderTextLabels.setVisible(session == null);

        if (session == null)
        {
            if (autonomyPanel != null)
            {
                findingFilter = autonomyPanel.getFindingFilter();

                this.newComponents.remove(autonomyPanel);
                autonomyPanel = null;

                buildPalette();
            }

            if (autonomyBanner != null) autonomyBanner.letGoOfTheDiagram();

            autonomyBanner = null;

            sizeTheDiagram();

            // The Addresses box back where the form had it
            if (autonomyVisibility != null && formPane.getLayout() instanceof GroupLayout)
            {
                ((GroupLayout) formPane.getLayout()).replace(autonomyVisibility, this.showAddressCheckbox);

                autonomyVisibility = null;
            }

            // And the findings come out from under the diagram, and the field is cleared, or coming back would skip the
            // mount and show the previous session's frozen list.
            if (autonomyFindings != null)
            {
                if (this.jScrollPane1.getParent() != null) this.jScrollPane1.getParent().remove(this.jScrollPane1);

                if (formPane.getLayout() instanceof GroupLayout)
                {
                    ((GroupLayout) formPane.getLayout()).replace(autonomyFindings, this.jScrollPane1);
                }

                autonomyFindings = null;
            }
        }
        else if (autonomyPanel == null)
        {
            // Before render()'s queued drawing
            takeTheSetupsTextLabels(this.layout);

            // The panel needs the running layout for Why Not Moving?, a question the setup cannot answer.
            autonomyPanel = new AutonomyEditorPanel(session, layout.getName(), () ->
            {
                refreshAutonomyAnnotations();

                // The main window draws the same setup and must be told of each edit.
                parent.refreshStaticAutonomyLayer();
            });

            // The main window cannot be found from a JFrame, which has no owner.
            autonomyPanel.setMainWindow((AutonomyEditorPanel.Main) parent);

            // The filter box's text stays across a page change (FR-073).
            autonomyPanel.setFindingFilter(findingFilter);

            // Where the railway is, so the arrived-from menu and `setFacingAndMove` work here as on the track diagram.
            autonomyPanel.setRunningLayoutSource(
                () -> parent == null || parent.getModel() == null
                    ? null : parent.getModel().getAutoLayoutIfLoaded());

            if (session != null)
            {
                session.setRunningLayoutSource(
                    () -> parent == null || parent.getModel() == null
                        ? null : parent.getModel().getAutoLayoutIfLoaded());
            }

            // Asked on every use: a load replaces the Layout wholesale.
            autonomyPanel.setLayoutSource(() -> parent.getModel().getAutoLayoutIfLoaded());

            // A caption is tile art, so the grid is rebuilt, the annotations laid back on top.
            autonomyPanel.setOnDiagramChanged(() ->
            {
                refreshGrid();

                SwingUtilities.invokeLater(() -> refreshAutonomyAnnotations());
            });

            // And the light door (OB-185): only the arrows re-set, no flashing rebuild.
            autonomyPanel.setOnAnnotationsChanged(() -> refreshAutonomyAnnotations());
            autonomyPanel.setOnShowAboveTheNotice(this::showAboveTheNotice);
            autonomyPanel.setOnReveal(new Consumer<
                TileGraph.TileKey>()
            {
                @Override
                public void accept(TileGraph.TileKey tile)
                {
                    reveal(tile);
                }
            });

            // A finding on another page: close and reopen there; every edit is already in the shared session.
            autonomyPanel.setOnJumpToPage(new Consumer<
                TileGraph.TileKey>()
            {
                @Override
                public void accept(TileGraph.TileKey tile)
                {
                    reopenInAutonomyEditor(() -> parent.openAutonomyEditor(tile));
                }
            });

            // And the finding's other squares, outlined there as here; it asks first, as a link does
            autonomyPanel.setOnJumpToNotice((at, named) ->
            {
                if (!settleUnsavedWork()) return;

                reopenInAutonomyEditor(() -> parent.openAutonomyEditor(at, named));
            });

            // A link's other end: the same close-and-reopen, but it asks first, as the user chose to leave.
            autonomyPanel.setOnJumpToLink(new Consumer<
                TileGraph.TileKey>()
            {
                @Override
                public void accept(TileGraph.TileKey tile)
                {
                    jumpToSquare(tile);
                }
            });

            autonomyPanel.setLocomotiveNames(new java.util.function.Supplier<List<String>>()
            {
                @Override
                public List<String> get()
                {
                    return parent.getModel() == null ? new ArrayList<String>() : parent.getModel().getLocList();
                }
            });

            this.newComponents.removeAll();
            this.newComponents.setLayout(new BorderLayout());
            this.newComponents.add(autonomyPanel, BorderLayout.CENTER);

            autonomyBanner = new AutonomyBanner();

            autonomyPanel.setBanner(autonomyBanner);

            // The column heading is the window's, and "New Components" would be wrong here; set first, as the column's
            // width is measured from it.
            this.jLabel1.setText(I18n.t("autosetup.ui.titleCap"));

            // The lengths toggle under Addresses, swapped for a column holding both.
            if (formPane.getLayout() instanceof GroupLayout)
            {
                JPanel visibility = new JPanel();
                visibility.setLayout(new BoxLayout(visibility, BoxLayout.Y_AXIS));
                visibility.setOpaque(false);

                ((GroupLayout) formPane.getLayout()).replace(this.showAddressCheckbox, visibility);

                this.showAddressCheckbox.setAlignmentX(Component.LEFT_ALIGNMENT);
                autonomyPanel.getShowLengths().setAlignmentX(Component.LEFT_ALIGNMENT);

                visibility.add(this.showAddressCheckbox);

                // The form's gap, or the two would read as one control.
                visibility.add(Box.createVerticalStrut(CHECKBOX_GAP));

                visibility.add(autonomyPanel.getShowLengths());

                // Under Track Lengths, at the same gap as every other pair: one subject, not one control.
                visibility.add(Box.createVerticalStrut(CHECKBOX_GAP));

                autonomyPanel.getShowUnmeasured().setAlignmentX(Component.LEFT_ALIGNMENT);
                visibility.add(autonomyPanel.getShowUnmeasured());

                // And the trains (FR-119), a subject of their own
                visibility.add(Box.createVerticalStrut(CHECKBOX_GAP));

                autonomyPanel.getShowTrains().setAlignmentX(Component.LEFT_ALIGNMENT);
                visibility.add(autonomyPanel.getShowTrains());

                // And the diagram's text (FR-133, OB-312)
                visibility.add(Box.createVerticalStrut(CHECKBOX_GAP));

                autonomyPanel.getShowTextLabels().setAlignmentX(Component.LEFT_ALIGNMENT);
                visibility.add(autonomyPanel.getShowTextLabels());

                // And the squares autonomy ignores (FR-197)
                visibility.add(Box.createVerticalStrut(CHECKBOX_GAP));

                autonomyPanel.getShowIgnored().setAlignmentX(Component.LEFT_ALIGNMENT);
                visibility.add(autonomyPanel.getShowIgnored());

                // What the captions say, as one choice (FR-061)
                visibility.add(sideHeading("autosetup.ui.captionsHeading"));

                JComboBox<String> captionChoice = autonomyPanel.getCaptionChoice();
                captionChoice.setAlignmentX(Component.LEFT_ALIGNMENT);

                visibility.add(captionChoice);

                JLabel directionsLabel = sideHeading("autosetup.ui.labelDirections");
                visibility.add(directionsLabel);

                JComboBox<String> choice = autonomyPanel.getShowDirections();
                choice.setAlignmentX(Component.LEFT_ALIGNMENT);

                visibility.add(choice);

                // The column ends where its widest text ends (MT-825), the window's and the panel's alike; the boxes
                // take that width, preferred too, as the column takes its children's preferred width.
                int column = AutonomyEditorPanel.widestText(autonomyPanel, visibility, this.jLabel1,
                    this.toggleVisibility, this.showGridCheckbox, this.saveButton, this.cancelButton);

                autonomyPanel.setColumnWidth(column);

                captionChoice.setPreferredSize(new Dimension(column, 24));
                captionChoice.setMinimumSize(new Dimension(column, captionChoice.getMinimumSize().height));
                captionChoice.setMaximumSize(new Dimension(column, 24));

                // The Station Labels box's width in every language (OB-368): a long phrase clips, the popup shows it.
                // Minimum width too (OB-375): GroupLayout never lays the column narrower than a child's minimum, which
                // a combo takes from its widest phrase.  The height is left as it was.
                choice.setPreferredSize(captionChoice.getPreferredSize());
                choice.setMinimumSize(new Dimension(captionChoice.getPreferredSize().width,
                    choice.getMinimumSize().height));
                choice.setMaximumSize(captionChoice.getMaximumSize());

                autonomyVisibility = visibility;
            }

            // Lengths and addresses exclude each other (two numbers on a tile are unreadable); applied once now, as
            // both can arrive on.  Before the grid exists the flag alone, as the coming build draws it once.
            if (autonomyPanel.getShowLengths().isSelected() && this.showAddressCheckbox.isSelected())
            {
                this.showAddressCheckbox.setSelected(false);

                if (grid == null) this.layout.setShowAddress(false);
                else toggleAddresses();
            }

            autonomyPanel.getShowLengths().addActionListener(e ->
            {
                if (autonomyPanel.getShowLengths().isSelected()
                    && this.showAddressCheckbox.isSelected())
                {
                    this.showAddressCheckbox.setSelected(false);
                    toggleAddresses();
                }
            });

            // The findings across the bottom, full width, as sentences: GroupLayout.replace swaps the grid's scroll
            // pane for a panel of grid and list.
            if (autonomyFindings == null)
            {
                JPanel stack = new JPanel(new BorderLayout());
                stack.setOpaque(false);

                // Guarded as the two above: all reach for the generated form's layout.
                if (formPane.getLayout() instanceof GroupLayout)
                {
                    ((GroupLayout) formPane.getLayout()).replace(this.jScrollPane1, stack);
                }

                // The notices float over the diagram, which keeps its size (OB-366)
                stack.add(autonomyBanner.floatOver(this.jScrollPane1), BorderLayout.CENTER);

                // Its height below the diagram, for as long as it shows
                autonomyBanner.addComponentListener(new ComponentAdapter()
                {
                    @Override
                    public void componentResized(ComponentEvent e)
                    {
                        sizeTheDiagram();
                    }

                    @Override
                    public void componentShown(ComponentEvent e)
                    {
                        sizeTheDiagram();
                    }

                    @Override
                    public void componentHidden(ComponentEvent e)
                    {
                        sizeTheDiagram();
                    }
                });

                JPanel foot = new JPanel(new BorderLayout());
                foot.setOpaque(false);

                JComponent list = autonomyPanel.getFindingsBox();

                if (list != null) foot.add(list, BorderLayout.CENTER);

                // The count under the list: it is a total.
                foot.add(autonomyPanel.getBanner(), BorderLayout.SOUTH);

                stack.add(foot, BorderLayout.SOUTH);

                autonomyFindings = stack;

                sizeTheFindings();
            }

            // Said in the title; posted, as render()'s own invokeLater would overwrite it.
            SwingUtilities.invokeLater(() -> setTitle(titleFor(true)));

            // The remembered caption mode, now the panel has a window (MT-292), before the grid is drawn.
            autonomyPanel.applyRememberedCaptionMode();

            // Drawn again only over a grid drawn before this mode was known.  On opening and on a page switch the grid
            // is built after this, once, in this mode.
            if (grid != null)
            {
                SwingUtilities.invokeLater(() ->
                {
                    refreshGrid();

                    SwingUtilities.invokeLater(() -> refreshAutonomyAnnotations());
                });
            }
        }

        this.newComponents.revalidate();
        this.newComponents.repaint();

        showPageSettings();

        refreshAutonomyAnnotations();

        // And the pointer says whether a drag picks
        this.showWhetherADragPicks();

        refreshFindPointItem();
    }

    /** A side-column heading, in jLabel1's style with the form's air under it. */
    private JLabel sideHeading(String key)
    {
        JLabel heading = new JLabel(I18n.t(key));
        heading.setFont(this.jLabel1.getFont());
        heading.setForeground(this.jLabel1.getForeground());
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setBorder(BorderFactory.createEmptyBorder(HEADING_GAP + 6, 0, HEADING_GAP, 0));

        return heading;
    }

    /**
     * Closes an autonomy-mode editor and puts the shared diagram back: render() set edit mode on the LayoutDiagram the
     * main window paints too, and the window's always-on-top state.
     */
    private void closeAutonomyMode()
    {
        layout.setEdit(false);

        // The main window puts back what opening this changed (always-on-top, Edit), which autonomy mode's path skips.
        parent.autonomyEditorClosedFromTheEditor(null);

        dispose();
    }

    /** Whether this editor is setting autonomy up: the one question every mouse path asks. */
    public boolean isAutonomyMode()
    {
        return autonomyPanel != null && autonomyPanel.isVisible();
    }

    /** Scrolls a square into view and flashes it, for a finding or a prompt. */
    public void reveal(TileGraph.TileKey tile)
    {
        reveal(tile, 0);
    }

    /** Scrolls these squares of the page into view above the notice floating over the diagram, laid out as it is now. */
    private void showAboveTheNotice(Collection<TileGraph.TileKey> tiles)
    {
        validate();
        sizeTheDiagram();
        validate();
        JComponent view = (JComponent) jScrollPane1.getViewport().getView();
        Rectangle all = null;
        for (TileGraph.TileKey tile : tiles)
        {
            LayoutLabel label = grid != null && layout.getName().equals(tile.getPage()) ? grid.getValueAt(tile.getX(), tile.getY()) : null;
            if (label == null) continue;
            Rectangle at = SwingUtilities.convertRectangle(label, new Rectangle(label.getSize()), view);
            all = all == null ? at : all.union(at);
        }
        if (all == null) return;
        if (autonomyBanner != null && autonomyBanner.isVisible()) all.height += autonomyBanner.getHeight();
        view.scrollRectToVisible(all);
    }

    /** How many times a reveal waits for a freshly opened editor to draw the square, and how long between tries. */
    private static final int REVEAL_TRIES = 20;
    private static final int REVEAL_WAIT_MS = 50;

    /** A square of a window that has just opened has no picture yet, and a flash needs one: wait for it (FR-055). */
    private void reveal(final TileGraph.TileKey tile, final int tried)
    {
        if (grid == null || tile == null || !layout.getName().equals(tile.getPage())) return;

        final LayoutLabel label = grid.getValueAt(tile.getX(), tile.getY());

        if (label == null) return;

        label.scrollRectToVisible(new Rectangle(0, 0, label.getWidth(), label.getHeight()));

        if (label.getIcon() == null && tried < REVEAL_TRIES && isDisplayable())
        {
            Timer wait = new Timer(REVEAL_WAIT_MS, e -> reveal(tile, tried + 1));

            wait.setRepeats(false);
            wait.start();

            return;
        }

        // One flash at a time (MT-454), or a walk leaves a trail of yellow squares.
        if (lastRevealed != null && lastRevealed != label) lastRevealed.endFlash();

        lastRevealed = label;

        // The diagram's flash, not a border, which would take the grid line with it.
        label.flashHighlight();
    }

    /**
     * Whether a square has been clicked in this visit, after which the click tooltip's line is not said (MT-697): the
     * window's, so the next opening starts afresh; reopenings hand it on (`carryTheClick`).
     */
    private boolean squareClicked = false;

    /** The findings filter's text between autonomy panels, which a page change rebuilds (FR-073). */
    private String findingFilter = "";

    private String currentFindingFilter()
    {
        return autonomyPanel != null ? autonomyPanel.getFindingFilter() : findingFilter;
    }

    /** Starts this editor's findings filter with what the editor it replaces held; not saved anywhere. */
    public void carryTheFindingFilter(String text)
    {
        findingFilter = text == null ? "" : text;

        if (autonomyPanel != null) autonomyPanel.setFindingFilter(findingFilter);
    }

    /** The next editor opened by one of this window's reopenings starts knowing a square was clicked. */
    public void carryTheClick()
    {
        squareClicked = true;
    }

    private LayoutLabel lastRevealed;

    /**
     * Redraws the autonomy annotations over every tile, the editor asking the panel per label; grid indexes are diagram
     * coordinates in edit mode (LayoutDiagram.checkBounds).
     */
    public void refreshAutonomyAnnotations()
    {
        if (grid == null) return;

        boolean active = autonomyPanel != null && autonomyPanel.isVisible();

        for (int x = 0; grid.getValueAt(x, 0) != null; x++)
        {
            for (int y = 0; grid.getValueAt(x, y) != null; y++)
            {
                grid.getValueAt(x, y).setAutonomyAnnotation(!active ? null
                    : autonomyPanel.annotationFor(
                        new TileGraph.TileKey(layout.getName(), x, y)));
            }
        }

        // And the square under the pointer asked again (FR-112): an armed tool changes what a click does.
        if (active && hoveredSquare() != null) showWhatAClickDoes(autonomyHover);
    }

    /** @return the autonomy tools, or null when the editor is editing the diagram */
    public AutonomyEditorPanel getAutonomyPanel()
    {
        return autonomyPanel;
    }

    /** This editor, as the parent of the dialogs the diagram's actions ask over it. */
    @Override
    public java.awt.Frame frame()
    {
        return this;
    }

    @Override
    public boolean hasAutonomyPanel()
    {
        return autonomyPanel != null;
    }

    /** The panel's Trains switch, bound to the panel open now. */
    @Override
    public java.util.function.BooleanSupplier trainsSwitch()
    {
        return autonomyPanel::isShowingTrains;
    }

    @Override
    public boolean showsParkedTrains()
    {
        return autonomyPanel.isShowingParkedTrains();
    }

    @Override
    public boolean showsHomeLocomotives()
    {
        return autonomyPanel.isShowingHomeLocomotives();
    }

    @Override
    public boolean drawsCaptions()
    {
        return autonomyPanel.isDrawingCaptions();
    }

    @Override
    public boolean pickOrReturnInProgress()
    {
        return autonomyPanel.pickOrReturnInProgress();
    }

    @Override
    public org.traincontrol.automationui.TileGraph.TileKey tailPickFor()
    {
        return autonomyPanel.tailPickFor();
    }

    @Override
    public boolean canDropCaption(org.traincontrol.automationui.TileGraph.TileKey from,
        org.traincontrol.automationui.TileGraph.TileKey to, LayoutDiagramComponent onTarget)
    {
        return autonomyPanel.canDropCaption(from, to, onTarget);
    }

    @Override
    public boolean moveCaption(org.traincontrol.automationui.TileGraph.TileKey from,
        org.traincontrol.automationui.TileGraph.TileKey to, LayoutDiagramComponent onTarget)
    {
        return autonomyPanel.moveCaption(from, to, onTarget);
    }

    /**
     * The square of the train drawn under a click, for Test a Path and Why Not Moving? (OB-354): a drawn train covers
     * captions and reaches past its tile on a curve.
     * @param e the click, in its own component's coordinates
     * @return the square the train stands on, or null where none is drawn there or the tool does not ask
     */
    public LayoutLabel trainClicked(MouseEvent e)
    {
        if (autonomyPanel == null || !autonomyPanel.takesATrainForItsStation()) return null;

        return trainDrawnUnder(e);
    }

    /**
     * The square a press lands on a train of, for dragging it (FR-160): the one whose drawn train covers the point, else
     * the square pressed near its middle while the setup stands a train there that the picture has not drawn, as
     * happens between a wipe of the diagram and the next picture.  Else a press there would fall to the caption.  Null
     * where there is none.
     */
    LayoutLabel trainStandingUnder(MouseEvent e)
    {
        LayoutLabel drawn = trainDrawnUnder(e);

        if (drawn != null || autonomyPanel == null || !(e.getComponent() instanceof LayoutLabel)) return drawn;

        LayoutLabel pressed = (LayoutLabel) e.getComponent();

        int x = getX(pressed);
        int y = getY(pressed);

        if (x < 0 || y < 0 || layout == null || !pressed.trainPictureIsMissing()) return null;

        int reach = Math.min(pressed.getWidth(), pressed.getHeight()) * 35 / 100;

        boolean near = e.getPoint().distance(pressed.getWidth() / 2.0, pressed.getHeight() / 2.0) <= reach;

        return near && autonomyPanel.locomotiveAt(
            new TileGraph.TileKey(layout.getName(), x, y)) != null ? pressed : null;
    }

    /**
     * The square whose drawn train covers a mouse event's point, whatever tool is armed.
     * @param e the event, in its own component's coordinates
     * @return the square, or null where no train is drawn
     */
    LayoutLabel trainDrawnUnder(MouseEvent e)
    {
        if (e == null || e.getComponent() == null || grid == null) return null;

        if (e.getComponent() instanceof LayoutLabel && ((LayoutLabel) e.getComponent()).trainDrawnAt(e.getPoint()))
        {
            return (LayoutLabel) e.getComponent();
        }

        for (int x = 0; grid.getValueAt(x, 0) != null; x++)
        {
            for (int y = 0; grid.getValueAt(x, y) != null; y++)
            {
                LayoutLabel square = grid.getValueAt(x, y);

                if (square.getParent() != null && square.trainDrawnAt(
                    SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), square)))
                {
                    return square;
                }
            }
        }

        return null;
    }

    public void receiveClickEvent(MouseEvent e, LayoutLabel label)
    {
        // The click of a box Escape dropped, ignored once, if a left click; any other click finds it gone.
        LayoutLabel ignore = this.clickToIgnore;

        this.clickToIgnore = null;

        if (ignore != null && label == ignore && e != null && e.getButton() == MouseEvent.BUTTON1) return;

        // Between a switch's Discard and its arrival a click, its menu included, would write the page being left, as
        // the keys would (`formKeyPressed`).
        if (switching || changingPage) return;

        // In autonomy mode a click configures the track; LayoutLabel already routes it here.
        if (isAutonomyMode())
        {
            // A train clicked is its station (OB-354)
            LayoutLabel train = SwingUtilities.isRightMouseButton(e) ? null : trainClicked(e);

            int x = getX(train != null ? train : label);
            int y = getY(train != null ? train : label);

            if (x >= 0 && y >= 0)
            {
                TileGraph.TileKey tile = new TileGraph.TileKey(layout.getName(), x, y);

                // Right-click opens the menu and must not run the tool too.
                if (SwingUtilities.isRightMouseButton(e))
                {
                    autonomyPanel.tileRightClicked(tile, layout.getComponent(x, y),
                        label, e.getX(), e.getY());
                }
                else
                {
                    // Any square clicked (MT-697)
                    squareClicked = true;

                    autonomyPanel.tileClicked(tile, layout.getComponent(x, y), e.isShiftDown());
                }
            }

            return;
        }

        // New label to place
        if (getX(label) == -1 && getY(label) == -1)
        {
            this.initCopy(label, label.getComponent(), false);
            this.highlightLabel(label, NEW_COMPONENT_BORDER_ACTIVE_COLOR);
            return;
        }

        // Shift-click toggles a square's pick, before anything that would change the diagram.
        if (e.isShiftDown() && SwingUtilities.isLeftMouseButton(e))
        {
            this.selection.toggle(getX(label), getY(label));

            this.refreshSelectionBorders();

            return;
        }
               
        LayoutDiagramComponent lc = layout.getComponent(getX(label), getY(label));
        
        // Support double clicks
        if (e.getClickCount() == 2 && e.getButton() == MouseEvent.BUTTON1)
        {
            this.resetClipboard();
            if (lc != null && lc.isClickable())
            {
                this.editAddress(label);
            }
            else if (lc != null && lc.isText())
            {
                this.editText(label);
            }
            
            // Propagate the hover event.  Should be done for BUTTON3 at minimum
            receiveMoveEvent(e, label);
        }
        else if (e.getButton() == MouseEvent.BUTTON3)
        {
            // Propagate the hover event.  Should be done for BUTTON3 at minimum
            receiveMoveEvent(e, label);
        
            SwingUtilities.invokeLater(() ->
            {
                // A page switch begun since the click: the menu's Undo, Paste and Delete would write the page being left
                if (switching || changingPage) return;

                popup = menuFor(label, lc);
                MenuClosingClick.show(popup, e.getComponent(), e.getX(), e.getY());
            });
        }
        else if (e.getButton() == MouseEvent.BUTTON2)
        {
            this.rotate(label);
            
            // Propagate the hover event.  Should be done for BUTTON3 at minimum
            receiveMoveEvent(e, label);
        }
        else 
        {
            if (this.hasToolFlag())
            {
                executeTool(label);
                
                // Propagate the hover event.  Should be done for BUTTON3 at minimum
                receiveMoveEvent(e, label);
            }
            else
            {
                // Click to cut
                if (label != null && label.getComponent() != null)
                {
                    this.initCopy(label, null, true);
                }
                else
                {
                    // Propagate the hover event.  Should be done for BUTTON3 at minimum
                    receiveMoveEvent(e, label);
                }
            }
        }
    }
        
    /**
     * Executes the currently active tool
     * @param label where the tool is used
     */
    synchronized public void executeTool(LayoutLabel label)
    {
        this.snapshotLayout();

        this.selectionOps.execCopy(label, toolFlag == tool.MOVE);
        
        // Tile is on the main diagram- update borders
        if (lastX != -1 || lastY != -1)
        {
            this.clearBordersFromChildren(this.newComponents);
        }
    }
    
    /**
     * Which way round a track tile put down should lie to join the track beside it (OB-292), by the port table the
     * autonomy graph uses.
     */
    static int orientationThatJoins(LayoutDiagram layout, LayoutDiagramComponent placing, int x,
        int y)
    {
        int held = placing.getOrientation();

        if (layout == null || !TilePorts.isRoutable(placing.getType())
            || TilePorts.isTransparent(placing.getType())) return held;

        int ways = LayoutDiagramComponent.getNumOrientations(placing.getType());
        int best = held;
        int bestScore = joinScore(layout, placing.getType(), held, x, y);

        // The held way first, then a quarter turn either way, then the half: the first of equals stays.
        for (int turn : new int[] { 1, ways - 1, 2 })
        {
            int way = (held + turn) % ways;

            if (way == held) continue;

            int score = joinScore(layout, placing.getType(), way, x, y);

            if (score > bestScore)
            {
                best = way;
                bestScore = score;
            }
        }

        return best;
    }

    /**
     * How much track this tile meets this way round: 1000 if its switch's base is on track, 10 per road with every end
     * on track, 1 per side with an end that is.
     */
    private static int joinScore(LayoutDiagram layout,
        LayoutDiagramComponent.componentType type, int orientation, int x, int y)
    {
        TilePorts.Side toe = TilePorts.deriveToe(type, orientation);

        int score = toe != null && meetsTrack(layout, x, y, toe) ? 1000 : 0;

        Set<TilePorts.Side> met = java.util.EnumSet.noneOf(TilePorts.Side.class);

        for (int state = 0; state < TilePorts.getStateCount(type); state++)
        {
            for (TilePorts.Route road
                : TilePorts.ports(type, orientation, state))
            {
                boolean a = meetsTrack(layout, x, y, road.getA());
                boolean b = meetsTrack(layout, x, y, road.getB());

                if (a && b) score += 10;

                if (a) met.add(road.getA());
                if (b) met.add(road.getB());
            }
        }

        return score + met.size();
    }

    /** Whether the square beside this one, on this side, has a road reaching the edge between them. */
    private static boolean meetsTrack(LayoutDiagram layout, int x, int y,
        TilePorts.Side side)
    {
        int nx = x + (side == TilePorts.Side.E ? 1 : side == TilePorts.Side.W ? -1 : 0);
        int ny = y + (side == TilePorts.Side.S ? 1 : side == TilePorts.Side.N ? -1 : 0);

        LayoutDiagramComponent beside = layout.getComponent(nx, ny);

        if (beside == null) return false;

        TilePorts.Side back = side.opposite();

        for (int state = 0; state < TilePorts.getStateCount(beside.getType()); state++)
        {
            for (TilePorts.Route road
                : TilePorts.ports(beside.getType(), beside.getOrientation(), state))
            {
                if (road.touches(back)) return true;
            }
        }

        return false;
    }

    public LayoutDiagram getMarklinLayout()
    {
        return layout;
    }
    
    synchronized void resetClipboard()
    {
        this.selectionOps.resetClipboard();
    }

    /**
     * Adds this label's location to the clipboard
     *
     * Delegates to `LayoutEditorSelection.initCopy`.
     *
     * @param component - the component at the label location, or one that's specified
     */
    synchronized public void initCopy(LayoutLabel label, LayoutDiagramComponent component, boolean move)
    {
        this.selectionOps.initCopy(label, component, move);
    }
    
    /**
     * The squares currently picked out.
     */
    public TileSelection getSelection()
    {
        return this.selection;
    }

    /**
     * Lets everything go.  What Escape does.
     */
    public void clearSelection()
    {
        if (this.selection.isEmpty()) return;

        this.selection.clear();

        this.refreshSelectionBorders();
    }

    /**
     * Draws the outline round every picked square, and takes it off the rest.
     */
    void refreshSelectionBorders()
    {
        this.clearBordersFromChildren(this.grid.getContainer());

        // The square under the pointer keeps its outline, if the pointer is still on this grid; drawn before the picked
        // squares, so a picked one still shows picked.
        LayoutLabel hovered = this.pointerOnGrid ? this.getLastHoveredLabel() : null;

        if (hovered != null) this.highlightLabel(hovered, COMPONENT_BORDER_HOVERED_COLOR);

        for (TileSelection.At at : this.selection.all())
        {
            LayoutLabel label = this.grid.getValueAt(at.getX(), at.getY());

            if (label != null) this.highlightLabel(label, COMPONENT_BORDER_SELECTED_COLOR);
        }

        // The box being dragged, after, so a square already picked and inside it looks picked.
        for (TileSelection.At at : this.previewSelection.all())
        {
            LayoutLabel label = this.grid.getValueAt(at.getX(), at.getY());

            if (label != null) this.highlightLabel(label, COMPONENT_BORDER_SELECTED_COLOR);
        }

        // And where a dragged group would land, in blue, last: the live answer.
        for (TileSelection.At at : this.landingSelection.all())
        {
            LayoutLabel label = this.grid.getValueAt(at.getX(), at.getY());

            if (label != null) this.highlightLabel(label, COMPONENT_BORDER_LANDING_COLOR);
        }

        // The grip last of all, visible even on a picked square.
        int[] handle = this.selection.handle();

        LayoutLabel grip = handle == null || !this.landingSelection.isEmpty()
            ? null : this.grid.getValueAt(handle[0], handle[1]);

        // The old grip stops saying so, or its tooltip would offer the wrong drag.
        if (this.handleLabel != null && this.handleLabel != grip) this.handleLabel.setToolTipText(null);

        this.handleLabel = grip;

        if (grip != null)
        {
            // A border, painted after the opaque tile art and taking no space, where a background would be hidden.
            grip.setBorder(new SelectionGrip());

        // Set directly, so the record is dropped (OB-157).
        forgetBorderState(grip);

            grip.setToolTipText(I18n.t("layout.ui.tooltipSelectionHandle"));
        }
    }

    /** The square drawn as the grip, so it can be told when it stops being one. */
    private LayoutLabel handleLabel;

    /** The key for Select by Dragging a Box (FR-107): M for marquee; the main window's Control+M never reaches it. */
    public static final KeyStroke SELECT_BY_DRAGGING_KEY = control(KeyEvent.VK_M);

    /** The keys the track editor's key handler acts on, which its right-click menu shows. */
    public static final KeyStroke PASTE_KEY = control(KeyEvent.VK_V), CUT_KEY = control(KeyEvent.VK_X),
        COPY_KEY = control(KeyEvent.VK_C), ROTATE_KEY = control(KeyEvent.VK_R), TEXT_KEY = control(KeyEvent.VK_T),
        ADDRESS_KEY = control(KeyEvent.VK_A), GROW_KEY = control(KeyEvent.VK_I), UNDO_KEY = control(KeyEvent.VK_Z),
        REDO_KEY = control(KeyEvent.VK_Y), DELETE_KEY = KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0);

    private static KeyStroke control(int key)
    {
        return KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK);
    }

    /** Whether a press is this key: its key, and Control when the key has it; other keys held do not matter. */
    static boolean is(KeyEvent evt, KeyStroke key)
    {
        return evt.getKeyCode() == key.getKeyCode()
            && (evt.isControlDown() || (key.getModifiers() & InputEvent.CTRL_DOWN_MASK) == 0);
    }

    /**
     * Turns picking on for one box, then off, for the right-click menu: a drag on track must move it, so picking by
     * drag is a mode, and this spares remembering to turn it off.
     */
    public void selectOnce()
    {
        setSelectMode(true);

        this.selectOnce = true;
    }

    /** Whether the picking mode on is the one-box kind. */
    private boolean selectOnce = false;

    /** Turns picking-by-drag on or off. */
    public void setSelectMode(boolean on)
    {
        // Off, by any route, cancels the one-box promise
        if (!on) this.selectOnce = false;

        this.selectMode = on;

        this.showWhetherADragPicks();
    }

    /**
     * The pointer says whether a drag picks: a crosshair while it does (MT-661).  Squares inherit it; the grip keeps
     * its own.  None picks in Autonomy Setup.
     */
    private void showWhetherADragPicks()
    {
        if (this.grid != null && this.grid.getContainer() != null)
        {
            boolean picks = this.selectMode && !this.isAutonomyMode();

            this.grid.getContainer().setCursor(picks ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) : null);
        }
    }

    /** @return whether a drag currently picks squares */
    public boolean isSelectMode()
    {
        return this.selectMode;
    }

    /**
     * Takes a copy of everything picked, as the rectangle it occupies.
     *
     * Delegates to `LayoutEditorSelection.copySelection`.
     * @return true if there was something to copy
     */
    synchronized public boolean copySelection()
    {
        return this.selectionOps.copySelection();
    }

    /**
     * Whether a group copy is waiting to be pasted.
     */
    public boolean hasGroupClipboard()
    {
        return this.groupClipboard != null && !this.groupClipboard.isEmpty();
    }

    /**
     * Pastes a copied group with its top left corner at a square, as ONE undoable step.
     *
     * Delegates to `LayoutEditorSelection.pasteSelection`.
     *
     * @param atX the column to put the top left corner on
     * @param atY the row
     * @return true if anything was pasted
     */
    synchronized public boolean pasteSelection(int atX, int atY)
    {
        return this.selectionOps.pasteSelection(atX, atY);
    }

    /**
     * Moves every picked square by a delta, as ONE undoable step.
     *
     * Delegates to `LayoutEditorSelection.moveSelection`.
     *
     * @param dx columns to move by
     * @param dy rows to move by
     * @return true if the move happened
     */
    synchronized public boolean moveSelection(int dx, int dy)
    {
        return this.selectionOps.moveSelection(dx, dy);
    }

    /**
     * Picks out a whole row, or adds it to what is already picked.
     *
     * Delegates to `LayoutEditorSelection.selectRow`.
     *
     * @param y the row
     */
    public void selectRow(int y)
    {
        this.selectionOps.selectRow(y);
    }

    /**
     * Picks out a whole column.
     *
     * Delegates to `LayoutEditorSelection.selectColumn`.
     *
     * @param x the column
     */
    public void selectColumn(int x)
    {
        this.selectionOps.selectColumn(x);
    }

    /**
     * Copies the picked squares and then clears them, as one step; delegates to `LayoutEditorSelection.cutSelection`.
     * @return true if anything was cut
     */
    synchronized public boolean cutSelection()
    {
        return this.selectionOps.cutSelection();
    }

    /**
     * Puts the armed tile on every picked square, as ONE undoable step.
     *
     * Delegates to `LayoutEditorSelection.fillSelection`.
     *
     * @return true if anything was filled
     */
    synchronized public boolean fillSelection()
    {
        return this.selectionOps.fillSelection();
    }

    /**
     * Deletes every picked square, as ONE undoable step.
     *
     * Delegates to `LayoutEditorSelection.deleteSelection`.
     *
     * @return true if anything was picked to delete
     */
    synchronized public boolean deleteSelection()
    {
        return this.selectionOps.deleteSelection();
    }

    /**
     * Empties every picked square; delegates to `LayoutEditorSelection.deleteSelection`.
     * @param tellAutonomy true for a plain delete, so the setup forgets the squares; false for a cut, whose paste
     *        carries the setup on (forgetCaptionsAt would destroy the captions)
     * @return true if anything was picked to delete
     */
    synchronized public boolean deleteSelection(boolean tellAutonomy)
    {
        return this.selectionOps.deleteSelection(tellAutonomy);
    }

    /**
     * Rotates every picked square where it stands, as one undoable step.
     *
     * Delegates to `LayoutEditorSelection.rotateSelection`.
     *
     * @return true if anything was picked to rotate
     */
    synchronized public boolean rotateSelection()
    {
        return this.selectionOps.rotateSelection();
    }

    /**
     * Deletes this label from the layout
     *
     * Delegates to `LayoutEditorSelection.delete`.
     */
    synchronized public void delete(LayoutLabel label)
    {
        this.selectionOps.delete(label);
    }

    /**
     * Delegates to `LayoutEditorSelection.delete`.
     * @param tellAutonomy false when the caller tells the setup: a cut's paste says where the block went, and
     *        forgetCaptionsAt would delete captions it cannot bring back
     */
    synchronized public void delete(LayoutLabel label, boolean tellAutonomy)
    {
        this.selectionOps.delete(label, tellAutonomy);
    }
        
    /**
     * Rotates the specified label
     *
     * Delegates to `LayoutEditorSelection.rotate`.
     */
    synchronized public void rotate(LayoutLabel label)
    {
        this.selectionOps.rotate(label);
    }
    
    /**
     * Changes the text
     */
    public void editText(LayoutLabel label)
    {       
        LayoutDiagramComponent lc = layout.getComponent(getX(label), getY(label));
                            
        if (lc != null)
        {       
            String newText = (String) JOptionPane.showInputDialog(
                this,
                I18n.t("layout.ui.promptEnterTileLabel"),
                I18n.t("layout.ui.dialogEditLabel"),
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                lc.getLabel() // Default value
            );
            
            if (newText != null)
            {
                this.snapshotLayout();

                lc.setLabel(newText);
            }

            try
            {
                layout.addComponent(lc, grid.getCoordinates(label)[0], grid.getCoordinates(label)[1]);

                // Only when something was edited: a cancel must not disarm the tool.  The re-add above is a no-op then.
                if (newText != null) this.resetClipboard();
            }
            catch (IOException ex)
            {
                // Logged, not a dialog per failed tile.
                this.parent.getModel().log(ex);
            }

            refreshGrid();
        }
    }
    
     /**
     * Changes the address
     */
    public void editAddress(LayoutLabel label)
    {               
        LayoutDiagramComponent lc = layout.getComponent(getX(label), getY(label));
                    
        // Only where double-click and the right-click menu offer it: Control+A comes here over any square
        if (lc != null && lc.isClickable())
        {     
            try
            {
                // Create and display the JPanel LayoutEditorAddressPopup
                // Told the page, so a link is not offered it.
                LayoutEditorAddressPopup addressPopup = new LayoutEditorAddressPopup(lc, parent,
                    layout == null ? null : layout.getName());
                addressPopup.setAddress(Integer.toString(lc.getLogicalAddress()));
                addressPopup.getGreenButton().setSelected(lc.isLogicalGreen());
                
                if (!lc.isUncoupler())
                {
                    addressPopup.getGreenButton().setVisible(false);
                    addressPopup.getGreenButton().setSelected(false);
                }
                
                // Process the input when OK is clicked
                if (addressPopup.ask(this))
                {
                    this.snapshotLayout();
                    
                    // Retrieve the address from LayoutEditorAddressPopup and use it
                    int newAddress = Integer.parseInt(addressPopup.getAddress());

                    // A link may be aimed at nothing, which setLogicalAddress cannot express; picking the first page
                    // would be the operator's choice made silently.
                    if (lc.isLink())
                    {
                        // By the page picked, not its ID, which another page may share
                        parent.getModel().aimLink(lc, addressPopup.getLinkedPage());
                    }
                    else
                    {
                        lc.setLogicalAddress(newAddress, addressPopup.getProtocol(), addressPopup.getGreenButton().isSelected());
                    }
                    
                    layout.addComponent(lc, grid.getCoordinates(label)[0], grid.getCoordinates(label)[1]);
                    lc.setProtocol(addressPopup.getProtocol());
                    // A guard picked on this square follows its new address (FR-326), warned about at a switch's (D381)
                    AutonomySession autonomy = parent.getAutonomySession();
                    if (autonomy != null && !lc.isLink() && autonomy.signalReaddressed(new TileGraph.TileKey(layout.getName(),
                        grid.getCoordinates(label)[0], grid.getCoordinates(label)[1]), lc.getAddress(), lc.getProtocol()))
                    {
                        rememberAutonomy(autonomy);
                        if (autonomy.isSwitchAddress(new AutonomyCompanionStore.GuardSignal(lc.getAddress(), lc.getProtocol(),
                            null)))
                        {
                            JOptionPane.showMessageDialog(this, I18n.f("autosetup.ui.warnGuardFollowsASwitch", lc.getAddress()
                                + Accessory.getProtocolStringForName(lc.getProtocol().name())));
                        }
                    }
                    
                    this.resetClipboard();
                }
            }
            catch (Exception ex)
            {
                JOptionPane.showMessageDialog(this, I18n.f("error.generic", ex.getMessage()));
                this.parent.getModel().log(ex);
            }

            refreshGrid();
        }
    }
    
    /**
     * A tile's resting border (OB-028): none in autonomy mode, so tiles sit flush; the palette keeps its border in both
     * modes.
     */
    public static Border restingBorder(boolean palette, boolean autonomy)
    {
        return restingBorder(palette, autonomy, LayoutGrid.showGrid());
    }

    /**
     * What a square's border looks like when nothing is hovering it.
     * @param palette a tile in the toolbox rather than on the diagram, which keeps its thicker line
     * @param autonomy the autonomy editor, which draws its grid ON the squares rather than around them
     * @param grid whether the gray grid is being drawn
     * @return the border, or null when the grid is off: an empty border's room shows the panel through (MT-127)
     */
    public static Border restingBorder(boolean palette, boolean autonomy, boolean grid)
    {
        if (palette)
        {
            return BorderFactory.createLineBorder(COMPONENT_BORDER_DEFAULT_COLOR,
                NEW_COMPONENT_BORDER_WIDTH);
        }

        // Null when the grid is off (MT-127, testEditorSurfaceRules); the hover answers with overlayLine (FR-006).
        if (!grid) return null;

        // Both editors reserve the room with the grid on (OB-091), so enabling the grid truncates no tile.
        return BorderFactory.createLineBorder(COMPONENT_BORDER_DEFAULT_COLOR, COMPONENT_BORDER_WIDTH);
    }

    /**
     * A line drawn ON a component, reserving no space, so the hover outline on a borderless square moves nothing
     * (FR-006); a border may paint outside what it reserves.
     */
    private static Border overlayLine(final Color color, final int width)
    {
        return new javax.swing.border.AbstractBorder()
        {
            @Override
            public void paintBorder(Component c, Graphics g,
                int x, int y, int w, int h)
            {
                Color was = g.getColor();

                g.setColor(color);

                for (int ring = 0; ring < width; ring++)
                {
                    g.drawRect(x + ring, y + ring, w - 1 - ring * 2, h - 1 - ring * 2);
                }

                g.setColor(was);
            }

            @Override
            public Insets getBorderInsets(Component c)
            {
                return new Insets(0, 0, 0, 0);
            }

            @Override
            public Insets getBorderInsets(Component c, Insets insets)
            {
                insets.set(0, 0, 0, 0);

                return insets;
            }
        };
    }

    /**
     * Puts the grid switch into Toggle Visibility (FR-006) by replacing Text Labels with a column of both; not
     * Addresses, which autonomy mode replaces.
     */
    private void mountGridToggle()
    {
        if (!(formPane.getLayout() instanceof GroupLayout)) return;

        showGridCheckbox = new JCheckBox(I18n.t("layout.ui.grid"), LayoutGrid.showGrid());

        showGridCheckbox.setFont(this.showTextCheckbox.getFont());
        showGridCheckbox.setFocusable(false);
        showGridCheckbox.setOpaque(false);
        showGridCheckbox.setToolTipText(TooltipText.wrapped(I18n.t("layout.ui.tooltipGrid")));

        showGridCheckbox.addActionListener(e -> setShowGrid(showGridCheckbox.isSelected()));

        JPanel column = new JPanel();

        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setOpaque(false);

        ((GroupLayout) formPane.getLayout()).replace(this.showTextCheckbox, column);

        this.showTextCheckbox.setAlignmentX(Component.LEFT_ALIGNMENT);
        showGridCheckbox.setAlignmentX(Component.LEFT_ALIGNMENT);

        column.add(this.showTextCheckbox);

        gapUnderTextLabels = Box.createVerticalStrut(CHECKBOX_GAP);
        gapUnderTextLabels.setVisible(this.showTextCheckbox.isVisible());

        column.add(gapUnderTextLabels);
        column.add(showGridCheckbox);
    }

    private JCheckBox showGridCheckbox;

    /** The gap under Text Labels, hidden with it in the autonomy editor (OB-289). */
    private Component gapUnderTextLabels;

    /**
     * Remembers the choice and redraws every square to it.
     * @param show whether to draw the grid
     */
    public void setShowGrid(boolean show)
    {
        if (Preference.node() != null)
        {
            Preference.node().putBoolean(Preference.EDITOR_GRID.key, show);
        }

        // And the box says so, whoever asked (OB-179): Control+K is the other door.
        if (showGridCheckbox != null) showGridCheckbox.setSelected(show);

        // Every border is the old answer, so all are put back, the palette's too.
        clearBordersFromChildren(this.newComponents);

        if (this.grid != null) clearBordersFromChildren(this.grid.getContainer());

        // And the axis numbers, which follow the grid (OB-172): a full redraw, as the ruler is built in `drawGrid`.
        drawGrid();

        // And the outlines drawn back, as after every redraw
        drawTheOutlinesBack();
    }

    /**
     * After a redraw, the track editor's outlines drawn back (selection, grip, box, landing, the pointer's blue), or
     * they look gone until the pointer moves; the autonomy editor gets the border pass alone.
     */
    private void drawTheOutlinesBack()
    {
        if (this.grid == null) return;

        if (isAutonomyMode()) this.clearBordersFromChildren(this.grid.getContainer());
        else refreshSelectionBorders();
    }

    /**
     * The pointer gone off the squares: its blue comes off, the rest is drawn back.  Posted, after any outline the last
     * square's hover posted.
     */
    private void pointerOffTheSquares()
    {
        this.pointerOnGrid = false;

        SwingUtilities.invokeLater(this::drawTheOutlinesBack);
    }

    /**
     * The pointer left a square: onto another, whose hover answers, or off the squares altogether,
     * which the margin does not always see.
     * @param e the exit, in the square's coordinates
     * @param label the square left
     */
    public void receiveExitEvent(MouseEvent e, LayoutLabel label)
    {
        if (this.grid == null || label == null || getX(label) < 0) return;

        JPanel squares = this.grid.getContainer();

        // From the square, or an address label on it that passed its exit on
        Component from = e.getComponent() != null ? e.getComponent() : label;

        java.awt.Point to = SwingUtilities.convertPoint(from, e.getPoint(), squares);

        // Onto a square (or something over one) and in view
        if (squares.contains(to) && squares.getVisibleRect().contains(to) && aSquareAt(squares, to)) return;

        // In autonomy mode too, as the margin does: Place and Remove's keys then wait for the squares (FR-200), while
        // the hovered square stays for Control+H, S and E
        pointerOffTheSquares();
    }

    /**
     * Whether a square of the grid, not its padding, lies under a point of its panel, whatever is drawn over it.
     * @param squares the grid's panel
     * @param at a point of it
     * @return whether a square is there
     */
    private static boolean aSquareAt(JPanel squares, java.awt.Point at)
    {
        Component top = squares.getComponentAt(at);

        if (top instanceof LayoutLabel) return !((LayoutLabel) top).isSpacer();

        for (Component c : squares.getComponents())
        {
            if (c instanceof LayoutLabel && !((LayoutLabel) c).isSpacer() && c.getBounds().contains(at)) return true;
        }

        return false;
    }

    /**
     * Hears the pointer arrive anywhere in this window, so it is found off the squares even where a menu or dialog took
     * the square's exit.  Holds the window weakly, as the toolkit keeps it for life; removed in `dispose` too.
     */
    private static final class PointerWatch implements java.awt.event.AWTEventListener
    {
        private final WeakReference<LayoutEditor> editor;

        PointerWatch(LayoutEditor editor)
        {
            this.editor = new WeakReference<>(editor);
        }

        @Override
        public void eventDispatched(AWTEvent event)
        {
            if (event.getID() != MouseEvent.MOUSE_ENTERED) return;

            LayoutEditor watching = this.editor.get();

            if (watching == null)
            {
                Toolkit.getDefaultToolkit().removeAWTEventListener(this);

                return;
            }

            watching.pointerArrived(((MouseEvent) event).getComponent());
        }
    }

    /**
     * The right-click menu for a square, asking where the pointer is once it goes: it took the square's exit, so
     * nothing else would ask.
     * @param label the square
     * @param lc what is drawn on it, or null
     * @return the menu, not yet shown
     */
    LayoutEditorContextMenu menuFor(LayoutLabel label, LayoutDiagramComponent lc)
    {
        LayoutEditorContextMenu menu = new LayoutEditorContextMenu(this, parent, label, lc);

        menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener()
        {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e)
            {
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e)
            {
                SwingUtilities.invokeLater(LayoutEditor.this::askWhereThePointerIs);
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e)
            {
                SwingUtilities.invokeLater(LayoutEditor.this::askWhereThePointerIs);
            }
        });

        return menu;
    }

    /** Where the pointer is, once what covered the squares has gone: over one in view, the outline stays. */
    private void askWhereThePointerIs()
    {
        if (!this.pointerOnGrid || isAutonomyMode() || this.grid == null) return;

        if (this.popup != null && this.popup.isVisible()) return;

        JPanel squares = this.grid.getContainer();

        java.awt.Point at = this.pointerOver.apply(squares);

        if (at != null && squares.getVisibleRect().contains(at) && aSquareAt(squares, at)) return;

        pointerOffTheSquares();
    }

    /** Where the pointer is over the squares' panel, or null: a field, so a claim can say where without moving it. */
    private java.util.function.Function<JPanel, java.awt.Point> pointerOver = squares -> squares.getMousePosition(true);

    private final PointerWatch pointerWatch = new PointerWatch(this);

    /**
     * The pointer arrived on something in this window: off the squares, unless on a square, something over one, or a
     * menu or tooltip, which are about that square.
     * @param on what the pointer arrived on
     */
    void pointerArrived(Component on)
    {
        if (!this.pointerOnGrid || isAutonomyMode() || this.grid == null || on == null) return;

        // This window or anything in it; the window's own entry is the pointer over a quiet part.
        if (on != this && SwingUtilities.getWindowAncestor(on) != this) return;

        if (this.popup != null && this.popup.isVisible()) return;

        if (on instanceof JPopupMenu || on instanceof JToolTip
            || SwingUtilities.getAncestorOfClass(JPopupMenu.class, on) != null
            || SwingUtilities.getAncestorOfClass(JToolTip.class, on) != null) return;

        if (on.getParent() == this.grid.getContainer() && !(on instanceof LayoutLabel && ((LayoutLabel) on).isSpacer()))
        {
            return;
        }

        pointerOffTheSquares();
    }

    /**
     * Picks a station label up for the drag (FR-035), on the layered pane's drag layer, hanging at the grab offset.
     * @param shot a picture of the caption
     * @param grabX where in that picture the pointer took hold
     * @param grabY likewise
     */
    public void showCaptionGhost(Icon shot, int grabX, int grabY)
    {
        hideCaptionGhost();

        if (shot == null) return;

        this.captionGhost = new JLabel(shot);
        this.captionGhost.setSize(this.captionGhost.getPreferredSize());
        this.captionGrab = new java.awt.Point(grabX, grabY);

        getLayeredPane().add(this.captionGhost, javax.swing.JLayeredPane.DRAG_LAYER);
    }

    /**
     * Moves the picked-up label to the pointer (FR-035).
     * @param at where the pointer is, in this window's coordinates
     */
    public void moveCaptionGhost(java.awt.Point at)
    {
        if (this.captionGhost == null || at == null) return;

        Rectangle was = this.captionGhost.getBounds();

        this.captionGhost.setLocation(at.x - this.captionGrab.x, at.y - this.captionGrab.y);

        // Both rectangles: where it was and where it is.
        getLayeredPane().repaint(was);
        getLayeredPane().repaint(this.captionGhost.getBounds());
    }

    /** Puts the picked-up label down (FR-035); safe with nothing picked up, as every release calls it. */
    public void hideCaptionGhost()
    {
        if (this.captionGhost == null) return;

        Rectangle was = this.captionGhost.getBounds();

        getLayeredPane().remove(this.captionGhost);

        this.captionGhost = null;

        getLayeredPane().repaint(was);
    }

    /** The floating copy of a caption being dragged, or null when nothing is. */
    private JLabel captionGhost;

    /** Where in that copy the pointer took hold of it. */
    private java.awt.Point captionGrab = new java.awt.Point();

    /**
     * Marks where a dragged station label would land (FR-035): green where it will take, red where it will refuse.
     * @param label the square under the pointer, or null for none
     * @param allowed whether dropping there would work
     */
    public void showCaptionDropTarget(LayoutLabel label, boolean allowed)
    {
        clearCaptionDropTarget();

        if (label == null) return;

        this.captionDropTarget = label;

        highlightLabel(label, allowed ? new Color(0, 150, 0) : NEW_COMPONENT_BORDER_ACTIVE_COLOR);
    }

    /** Takes the drag mark off whichever square wears it (FR-035). */
    public void clearCaptionDropTarget()
    {
        if (this.captionDropTarget == null) return;

        LayoutLabel was = this.captionDropTarget;

        // Cleared before the border is put back, so a repaint between finds no half-restored target.
        this.captionDropTarget = null;

        was.setBorder(restingBorder(false, isAutonomyMode()));

        // Set directly, so the record is dropped (OB-157).
        forgetBorderState(was);
    }

    /** The square wearing the drag mark, so it can be given its own border back. */
    private LayoutLabel captionDropTarget;

    /**
     * The border each tile wears, as a key (OB-157), since borders do not compare equal.  Weak, so a rebuilt grid takes
     * its records with it.
     */
    private final Map<JLabel, String> borderState = new java.util.WeakHashMap<>();

    /**
     * Sets a tile's border unless it already wears that one (OB-157): setBorder always repaints, and this runs per
     * mouse move.  The key must name everything the border depends on (palette, autonomy mode, grid), or a stale
     * outline stays.
     * @param label the tile
     * @param border what it should wear
     * @param key what that border IS, for comparing against next time
     */
    private void applyBorder(JLabel label, Border border, String key)
    {
        if (label == null) return;

        if (key.equals(this.borderState.get(label))) return;

        label.setBorder(border);

        this.borderState.put(label, key);
    }

    /**
     * Forgets a tile's border key, for the paths setting a border without applyBorder (OB-157), or the next refresh
     * skips a repaint.
     * @param label the tile whose border something else has just changed
     */
    private void forgetBorderState(JLabel label)
    {
        if (label != null) this.borderState.remove(label);
    }

    private void highlightLabel(JLabel label, Color color)
    {
        if (label != null)
        {
            // Never the grid's padding row and column (OB-161, OB-055): nothing would clear an outline there.
            if (label instanceof LayoutLabel && ((LayoutLabel) label).isSpacer()) return;

            boolean palette = this.getX((LayoutLabel) label) == -1;

            int width = palette ? NEW_COMPONENT_BORDER_WIDTH : COMPONENT_BORDER_WIDTH;

            // Sized as the resting border's room, so hovering moves nothing (OB-056).
            Border resting = restingBorder(palette, isAutonomyMode());

            boolean reservesRoom = resting != null
                && resting.getBorderInsets(label).left > 0;

            applyBorder(label,
                reservesRoom
                    ? BorderFactory.createLineBorder(color, width) : overlayLine(color, width),
                HIGHLIGHT_KEY_PREFIX + color.getRGB() + ":" + width + ":" + reservesRoom);
        }
    }
    
    void clearBordersFromChildren(JPanel panel)
    {
        if (panel != null)
        {
            // Asked once per pass: each preference read is a registry round trip on Windows.
            final boolean palette = newComponents.equals(panel);
            final boolean autonomy = isAutonomyMode();
            final boolean grid = LayoutGrid.showGrid();
            final Border resting = restingBorder(palette, autonomy, grid);
            final String restingKey = "rest:" + palette + ":" + autonomy + ":" + grid;

            for (Component component : panel.getComponents())
            {
                if (component instanceof JLabel)
                {
                    JLabel label = (JLabel) component;

                    // Every tile but spacers (OB-055), by what it is, not whether it has a border, or a hover leaves a
                    // line.
                    if (label instanceof LayoutLabel && !((LayoutLabel) label).isSpacer())
                    {
                        applyBorder(label, resting, restingKey);
                    }
                }
            }
            
            // Highlight copied tile border
            if (this.hasToolFlag() && layout.getComponent(lastX, lastY) != null)
            {
                this.highlightLabel(this.grid.getValueAt(lastX, lastY), COMPONENT_BORDER_COPIED_COLOR);
            }

            // And the picked squares, or a hover would hide a selection Delete still acts on.
            if (panel == this.grid.getContainer())
            {
                for (TileSelection.At at : this.selection.all())
                {
                    LayoutLabel picked = this.grid.getValueAt(at.getX(), at.getY());

                    if (picked != null) this.highlightLabel(picked, COMPONENT_BORDER_SELECTED_COLOR);
                }
            }
        }
    }
    /** Whether the page can grow by this much within MAX_SIZE (`LayoutEditorReshape.roomToGrow`). */
    public boolean roomToGrow(int rows, int columns)
    {
        return this.reshapeOps.roomToGrow(rows, columns);
    }

    /** Whether shiftDown would do anything (`LayoutEditorReshape.canShiftDown`). */
    public boolean canShiftDown()
    {
        return this.reshapeOps.canShiftDown();
    }

    /** Whether shiftRight would do anything (`LayoutEditorReshape.canShiftRight`). */
    public boolean canShiftRight()
    {
        return this.reshapeOps.canShiftRight();
    }
    /** Inserts a row at the hovered square, pushing the rest along (`LayoutEditorReshape.shiftUp`). */
    public void shiftUp()
    {
        this.reshapeOps.shiftUp();
    }
    
    public void shiftDown()
    {
        this.reshapeOps.shiftDown();
    }
    
    public void shiftLeft()
    {
        this.reshapeOps.shiftLeft();
    }
    
    public void shiftRight()
    {
        this.reshapeOps.shiftRight();
    }

    /** Writes the page's size into the Diagram Size heading's tooltip, re-read after every grow and shrink. */
    void showDiagramSize()
    {
        if (this.diagramSize == null) return;

        // The heading's text too, which the generated form points at the visibility key.
        this.diagramSize.setText(I18n.t("layout.ui.sectionDiagramSize"));

        this.diagramSize.setToolTipText(I18n.f("layout.ui.tooltipDiagramSize",
            layout.getSx() + " x " + layout.getSy()));

        // And the two buttons' tooltips, which the generated form leaves empty.
        if (this.plusButton != null) this.plusButton.setToolTipText(I18n.t("layout.ui.tooltipGrowDiagram"));

        if (this.minusButton != null) this.minusButton.setToolTipText(I18n.t("layout.ui.tooltipShrinkDiagram"));
    }

    /** Grows the diagram by one: a column on the right and a row at the bottom (`LayoutEditorReshape.growEdges`). */
    public void growEdges()
    {
        this.reshapeOps.growEdges();
    }

    /**
     * Shrinks the diagram by one, undoing exactly what growEdges adds.
     *
     * Delegates to `LayoutEditorReshape.shrinkEdges`.
     */
    public void shrinkEdges()
    {
        this.reshapeOps.shrinkEdges();
    }

    public void addRowsAndColumns(int rows, int cols)
    {
        this.reshapeOps.addRowsAndColumns(rows, cols);
    }
    
    /**
     * Turns the diagram's text labels on, idempotently (OB-174), unlike `toggleText`; for a ticked Text Labels box in
     * the autonomy editor (FR-133).  Costs no rebuild when nothing changes.
     */
    public void showTextLabels()
    {
        if (!this.layout.getEditHideText()) return;

        toggleText();
    }

    /**
     * Gives a diagram Autonomy Setup's remembered Text Labels before it is drawn in that mode, or its own writing shows
     * in black until the panel turns it off; the track diagram's box follows, as `toggleText` keeps it.
     */
    private void takeTheSetupsTextLabels(LayoutDiagram diagram)
    {
        diagram.setEditHideText(!AutonomyEditorPanel.rememberedTextLabels());

        this.showTextCheckbox.setSelected(!diagram.getEditHideText());
    }

    /** Hides the diagram's writing, idempotently (FR-061, FR-133); the captions stay (OB-272). */
    public void hideTextLabels()
    {
        if (this.layout.getEditHideText()) return;

        toggleText();
    }
    /**
     * Toggles the display of text
     */
    public void toggleText()
    {
        try
        {
            this.layout.setEditHideText(!this.layout.getEditHideText());
            
            this.showTextCheckbox.setSelected(!this.layout.getEditHideText());

            refreshGrid();

            // And the autonomy panel's Text Labels box, this switch's visible state there (FR-133), after the rebuild.
            if (autonomyPanel != null && autonomyPanel.isVisible())
            {
                autonomyPanel.textLabelsChanged(!this.layout.getEditHideText());
            }
        }
        catch (Exception e)
        {
            this.parent.getModel().log(e.getMessage());
            this.parent.getModel().log(e);
        }
    }
    
    /**
     * Threaded version of drawGrid
     */
    void refreshGrid()
    {
        if (!pauseRepaint)
        {
            lock.lock();
            try
            {
                // Rerun only once it has begun: a request before then is part of the pending redraw.
                if (isRunning)
                {
                    if (redrawStarted) needsRerun = true;
                    return;
                }

                isRunning = true; // Mark as running
                redrawStarted = false;

                // Execute the method logic
                SwingUtilities.invokeLater(() ->
                {
                    lock.lock();
                    try
                    {
                        redrawStarted = true;
                    }
                    finally
                    {
                        lock.unlock();
                    }

                    try
                    {
                        drawGrid();

                        // The track editor's outlines drawn back (`drawTheOutlinesBack`)
                        drawTheOutlinesBack();
                    }
                    finally
                    {
                        lock.lock();
                        try
                        {
                            isRunning = false; // Reset running state
                            if (needsRerun) // Check if another execution is needed
                            {
                                needsRerun = false;
                                refreshGrid(); // Execute again
                            }
                        }
                        finally
                        {
                            lock.unlock();
                        }
                    }
                });
            }
            finally
            {
                lock.unlock();
            }
        }
    }
    
    /** Tells the setup every square of this page has gone, in one call (`forgetBuiltOver` says why). */
    private void forgetWholePage()
    {
        AutonomySession autonomy = parent.getAutonomySession();

        if (autonomy == null) return;

        List<TileGraph.TileKey> everywhere = new ArrayList<>();

        for (int x = 0; x < layout.getSx(); x++)
        {
            for (int y = 0; y < layout.getSy(); y++)
            {
                everywhere.add(new TileGraph.TileKey(layout.getName(), x, y));
            }
        }

        if (autonomy.forgetTiles(everywhere)) rememberAutonomy(autonomy);
    }
    /**
     * Toggles the display of text
     */
    public void toggleAddresses()
    {
        try
        {
            this.layout.setShowAddress(!this.layout.getShowAddress());
            
            this.showAddressCheckbox.setSelected(this.layout.getShowAddress());
            
            refreshGrid();
        }
        catch (Exception e)
        {
            this.parent.getModel().log(e.getMessage());
            this.parent.getModel().log(e);
        }
    }

    // No coordinates toggle (OB-179): `LayoutGrid.coordinatesVisible` holds the rule, `setShowGrid` the switch.

    public void clear()
    {
        try
        {
            int confirmation = JOptionPane.showOptionDialog(
                this,
                I18n.t("layout.ui.confirmDeleteTrackDiagram"),
                I18n.t("layout.ui.dialogPleaseConfirm"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                WrappingOptionPaneUI.YES_NO_OPTS[1] // NOT [0]: a reflexive Enter on this one destroys something // default selection = "Yes"
            );

            if (confirmation == JOptionPane.YES_OPTION)
            {
                this.snapshotLayout();
                
                // The setup forgets the page too, or its entries outlive the squares and the exit's unreconciled save
                // writes them.  Emptied first, then forgotten: forgetWholePage rebuilds from the squares.
                layout.clear();

                forgetWholePage();
                this.resetClipboard();

                refreshGrid();
            }
        }
        catch (Exception e)
        {
            this.parent.getModel().log(e.getMessage());
            this.parent.getModel().log(e);
        }   
    }
    
    /**
     * Sizes the panel the grid sits in, with slack so the last row and a wide CENTER row stay reachable, and room below
     * for a notice floating over the diagram (OB-389).
     */
    private void sizeTheDiagram()
    {
        if (grid == null) return;

        int notice = autonomyBanner != null && autonomyBanner.isVisible() ? autonomyBanner.getHeight() : 0;

        this.ExtLayoutPanel.setPreferredSize(new Dimension(
            grid.maxWidth + 2 * DIAGRAM_GAP + DIAGRAM_SLACK_COLUMNS * size,
            grid.maxHeight + size + 2 * DIAGRAM_GAP + notice));

        this.ExtLayoutPanel.revalidate();
    }

    /** `drawGrid` for a window's arrival: a page it grows to the floor is drawn by that call, not again by the growing. */
    private void drawGridOnce()
    {
        boolean was = pauseRepaint;

        pauseRepaint = true;

        try
        {
            drawGrid();
        }
        finally
        {
            pauseRepaint = was;
        }
    }

    /**
     * Refreshes the layout
     */
    synchronized private void drawGrid()
    {
        // Ensures the grid is a minimum size.  This will automatically initialize the grid if the track diagram is blank
        if (this.layout.getSx() < DEFAULT_NEW_SIZE_COLS || this.layout.getSy() < DEFAULT_NEW_SIZE_ROWS)
        {
            this.addRowsAndColumns(DEFAULT_NEW_SIZE_ROWS - this.layout.getSy(),
                    DEFAULT_NEW_SIZE_COLS - this.layout.getSx());            
        }
        
        try
        {       
            // The old grid lets go first, or its armed reveal timers drop a spinner into the new one.
            if (grid != null) grid.discard();

            grid = new LayoutGrid(this.layout, size,
                this.ExtLayoutPanel,
                this,
                true, parent);

            // A new panel, so it is told whether a drag picks
            this.showWhetherADragPicks();

            sizeTheDiagram();

            grid.getContainer().revalidate();
            this.ExtLayoutPanel.revalidate();
            grid.getContainer().repaint();
            this.ExtLayoutPanel.repaint();

            // New labels know nothing of the autonomy annotations
            refreshAutonomyAnnotations();
        }
        catch (Exception e)
        {
            this.parent.getModel().log(e.getMessage());
            this.parent.getModel().log(e);
        }
    }
    
    /**
     * Checks if there is any history to undo
     *
     * Delegates to `LayoutEditorUndo.canUndo`.
     */
    public boolean canUndo()
    {
        return this.undoOps.canUndo();
    }
    
    synchronized void snapshotLayout()
    {
        this.undoOps.snapshotLayout();
    }
    
    /**
     * Restores previous layout state
     *
     * Delegates to `LayoutEditorUndo.undo`.
     */
    synchronized public void undo()
    {
        this.undoOps.undo();
    }
    
    /**
     * Restores previous layout state
     *
     * Delegates to `LayoutEditorUndo.redo`.
     */
    synchronized public void redo()
    {
        this.undoOps.redo();
    }
    
    /**
     * Sizes the window to its diagram, capped to the screen, when the user has no preference (OB-003).  Never below
     * what shows every control at any size, scale and language (OB-342).
     */
    private void sizeForDiagram()
    {
        int sideways = sidebar == null ? 0 : sidebar.getPreferredSize().width;

        Rectangle usable = usableScreen();

        this.setMinimumSize(new Dimension(
            // In proportion, Small to Large (FR-122)
            Math.min(550 + sideways + Math.max(0, (this.size - 30) * 200 / 30), usable.width),
            // The autonomy editor's column does not grow with the diagram: its own height is the floor (OB-399).
            isAutonomyMode() ? 0
                : Math.min(630 + EXTRA_MINIMUM_HEIGHT + Math.max(0, (this.size - 30) * 320 / 30), usable.height)));

        // Never smaller than the window is (MT-096): a size the user chose is a floor.
        int wide = Math.max(getWidth(), grid.maxWidth + 210 + sideways);
        int high = Math.max(getHeight(), grid.maxHeight + 160);

        this.setPreferredSize(new Dimension(
            Math.min(wide, usable.width),
            Math.min(high, usable.height)));

        pack();

        // Never below the layout's own minimum plus chrome (OB-342).
        int asked = heightForTheColumn();

        if (asked > getMinimumSize().height)
        {
            setMinimumSize(new Dimension(getMinimumSize().width, Math.min(asked, usable.height)));
        }

        // Back on screen if the fit pushed it off an edge.
        int x = Math.max(usable.x, Math.min(getX(), usable.x + usable.width - getWidth()));
        int y = Math.max(usable.y, Math.min(getY(), usable.y + usable.height - getHeight()));

        if (x != getX() || y != getY()) setLocation(x, y);
    }

    /**
     * The window height that shows the right-hand column whole, Cancel included: the content's own minimum, which the
     * column sets, and the frame around it (OB-399).
     */
    private int heightForTheColumn()
    {
        return getContentPane().getMinimumSize().height + getHeight() - getContentPane().getHeight();
    }

    /** The findings list's rows where the window has room, and where it is short (OB-399). */
    private static final int FINDINGS_ROWS_TALL = 7;
    private static final int FINDINGS_ROWS_SHORT = 5;

    /**
     * Shows the findings at 7 rows, or 5 when the content is under its minimum height plus the two rows' worth: the
     * diagram never has less room at 7 rows than at the smallest window with 5.  Asked again at every resize.
     */
    private void sizeTheFindings()
    {
        if (autonomyPanel == null) return;

        Container content = getContentPane();

        int tall = content.getMinimumSize().height
            + (FINDINGS_ROWS_TALL - FINDINGS_ROWS_SHORT) * autonomyPanel.getFindingRowHeight();

        autonomyPanel.setFindingRows(content.getHeight() >= tall ? FINDINGS_ROWS_TALL : FINDINGS_ROWS_SHORT);
    }

    /**
     * A remembered size on a bigger screen, or a screen with a taller taskbar, can leave the autonomy editor taller
     * than the work area: brought down to it (OB-399).
     */
    private void keepTheAutonomyEditorOnTheScreen()
    {
        Rectangle usable = usableScreen();

        if (!isAutonomyMode() || getHeight() <= usable.height || isMaximized()) return;

        setSize(getWidth(), usable.height);

        setLocation(getX(), Math.max(usable.y, Math.min(getY(), usable.y + usable.height - getHeight())));
    }

    /**
     * The window's title for its page and mode (MT-669), with the configuration the track editor has loaded or the
     * autonomy editor edits (FR-127).
     * @param autonomy whether the window is the autonomy editor
     * @return the title
     */
    private String titleFor(boolean autonomy)
    {
        String configuration = this.parent == null ? null
            : autonomy ? this.parent.getEditedConfiguration() : this.parent.getActiveDiagramConfiguration();

        if (configuration == null)
        {
            return I18n.f(autonomy ? "autosetup.ui.windowTitle" : "app.ui.windowLayoutEditorTitle", this.layout.getName());
        }

        return I18n.f(autonomy ? "autosetup.ui.windowTitleConfiguration" : "app.ui.windowLayoutEditorTitleConfiguration",
            this.layout.getName(), configuration);
    }

    /** Sets the title again after a configuration change (FR-127); event thread only. */
    public void refreshTitle()
    {
        setTitle(titleFor(isAutonomyMode()));
    }

    public void render()
    {        
        SwingUtilities.invokeLater(() ->
        {
          try
          {
            layout.setEdit();
            this.setAlwaysOnTop(parent.isAlwaysOnTop());

            // Before the grid and pack(), so the size includes the bar and the sidebar; here, as setAutonomyMode has
            // run by now.
            mountPageMenu();

            mountSidebar();

            drawGridOnce();

            // The mode's own title (MT-669)
            setTitle(titleFor(isAutonomyMode()));

            // The index first: one remembered entry for the window, whatever the page (MT-095).
            this.setWindowIndex(EDITOR_WINDOW_KEY);

            if (!this.isLoaded())
            {
                sizeForDiagram();

                // Over the top, only if the user set one.
                loadWindowBounds();

                keepTheAutonomyEditorOnTheScreen();
            }
            else
            {
                // A remembered size keeps the form's floor plus the sidebar, once (OB-342).
                int sideways = sidebar == null ? 0 : sidebar.getPreferredSize().width;

                this.setMinimumSize(new Dimension(Math.max(getMinimumSize().width, 550 + sideways),
                    Math.max(getMinimumSize().height, 650 + EXTRA_MINIMUM_HEIGHT)));
            }

            saveWindowBounds();
            
            setVisible(true);

            // And in front of the window that opened it (OB-173), as `showOpenEditor` does.
            toFront();

            requestFocus();

            // Hide the window on close so that LayoutLabels know they can be deleted
            addWindowListener(new WindowAdapter()
            {
                @Override
                public void windowClosing(WindowEvent e)
                {
                    confirmExit();
                }
            });            
          }
          catch (RuntimeException | Error failed)
          {
            // Edit is handed back on any failure here, error or exception, as this runs outside openLayoutEditor's
            // catch.
            parent.autonomyEditorClosed();

            if (failed instanceof RuntimeException && parent.getModel() != null)
            {
                parent.getModel().log((RuntimeException) failed);
            }

            dispose();

            if (failed instanceof Error) throw (Error) failed;
          }
        });
    }
    
    /**
     * Closes this page and opens another at a square, asking about unsaved work first (the window disappears); nothing
     * is lost, as edits are in the shared session.
     * @param tile the square to open on
     */
    public void jumpToSquare(TileGraph.TileKey tile)
    {
        if (tile == null) return;

        // The sidebar's question and three answers (OB-046).
        if (settleUnsavedWork()) reopenInAutonomyEditor(() -> parent.openAutonomyEditor(tile));
    }

    /** Closes this window and reopens the autonomy editor by `open`, carrying the clicked square and the filter. */
    private void reopenInAutonomyEditor(Runnable open)
    {
        layout.setEdit(false);

        final boolean clicked = squareClicked;
        final String typed = currentFindingFilter();

        parent.autonomyEditorClosedFromTheEditor(
            () -> parent.openCarryingTheClick(clicked, typed, open));

        dispose();
    }

    /**
     * Whether this window may be left, asking about unsaved work: closing can only offer to discard (`leaveFor` can
     * save).  In autonomy mode it asks about the setup, discarding it here on yes, as it lives in the shared session.
     *
     * @return true when the window may go
     */
    private boolean mayLeave()
    {
        if (isAutonomyMode())
        {
            if (!hasUnsavedAutonomyWork()) return true;

            int result = JOptionPane.showOptionDialog(
                this,
                withTheTrainsMovingBack(I18n.t("autosetup.ui.confirmExitWithoutSaving")),
                I18n.t("layout.ui.dialogExitConfirmation"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                WrappingOptionPaneUI.YES_NO_OPTS[1] // NOT [0]: a reflexive Enter on this one destroys something
            );

            if (result != JOptionPane.YES_OPTION) return false;

            String failed = discardAutonomyWork();

            if (failed != null)
            {
                JOptionPane.showMessageDialog(this,
                    I18n.f("autosetup.ui.errorDiscardFailed", failed));

                return false;
            }

            return true;
        }

        if (!canUndo()) return true;

        int result = JOptionPane.showOptionDialog(
            this,
            I18n.t("layout.ui.confirmExitWithoutSaving"),
            I18n.t("layout.ui.dialogExitConfirmation"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            WrappingOptionPaneUI.YES_NO_OPTS,
            WrappingOptionPaneUI.YES_NO_OPTS[1] // NOT [0]: a reflexive Enter on this one destroys something // default selection = "Yes"
        );

        return result == JOptionPane.YES_OPTION;
    }

    /**
     * The save / discard / cancel question, asked by the main window before exiting (OB-070): the exit capture would
     * commit work the user meant to Cancel.
     * @return true when it is all right to proceed - saved, discarded, or nothing to settle
     */
    public boolean maySettleBeforeExit()
    {
        // Restored and in front first (MT-703), or the exit waits on a hidden question
        if ((getExtendedState() & Frame.ICONIFIED) != 0)
        {
            setExtendedState(getExtendedState() & ~Frame.ICONIFIED);
        }

        toFront();

        if (!settleUnsavedWork()) return false;

        // A Discard has already rebuilt the railway from the restored setup.
        return true;
    }

    /**
     * Completes a track-mode Discard once the exit is certain: `undoAutonomyEdits` puts back the setup the gestures
     * wrote.  On `settledByDiscarding`, as a clean editor settles too, and only after everything that can refuse the
     * exit has said yes, or Cancel would have nothing left to put back.
     */
    public void completeExitDiscard()
    {
        if (this.settledByDiscarding && !isAutonomyMode()) undoAutonomyEdits();
    }

    /**
     * Save, discard or stay, wherever a page is left with work on it: leaving is not final, so Save is offered, and
     * is the default (OB-046).
     * @return whether the caller may go ahead; false means the user chose to stay, or the save or the discard failed
     *         and said so
     */
    private boolean settleUnsavedWork()
    {
        return settleUnsavedWork("layout.ui.confirmSwitchWithUnsavedWork");
    }

    /**
     * `settleUnsavedWork` with the question's key: a page action keeps the window, so it does not ask about a switch.
     */
    private boolean settleUnsavedWork(String question)
    {
        boolean unsaved = isAutonomyMode() ? hasUnsavedAutonomyWork() : canUndo();

        // Cleared first, so no Discard from last time stands.
        this.settledByDiscarding = false;

        if (unsaved)
        {
            Object[] answers = {
                I18n.t("layout.ui.switchSave"),
                I18n.t("layout.ui.switchDiscard"),
                I18n.t("layout.ui.switchCancel")
            };

            int answer = JOptionPane.showOptionDialog(
                this,
                isAutonomyMode() ? withTheTrainsMovingBack(I18n.t(question)) : I18n.t(question),
                I18n.t("layout.ui.dialogSwitchConfirmation"),
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                answers,
                answers[0]
            );

            // Canceled or closed: the sidebar goes back to what is on screen.
            if (answer != 0 && answer != 1)
            {
                syncSidebar();
                return false;
            }

            if (answer == 0 && !saveBeforeLeaving())
            {
                syncSidebar();
                return false;
            }

            // The setup is discarded here, as it is shared with the window that opens next; the diagram is re-read
            // anyway.
            this.settledByDiscarding = answer == 1;

            if (answer == 1 && isAutonomyMode())
            {
                String failed = discardAutonomyWork();

                if (failed != null)
                {
                    JOptionPane.showMessageDialog(this,
                        I18n.f("autosetup.ui.errorDiscardFailed", failed));

                    syncSidebar();
                    return false;
                }
            }
        }

        return true;
    }

    /**
     * Closes and reopens the editor on another page or mode, for the sidebar: as heavy as closing, so it asks the same.
     * @param page the page to open
     * @param autonomy whether to open the setup rather than the track
     */
    private void leaveFor(String page, boolean autonomy)
    {
        // Nobody points at the old page now (OB-198).
        autonomyHover = null;

        if (!settleUnsavedWork(pageAction != null
            ? "layout.ui.confirmPageActionWithUnsavedWork" : "layout.ui.confirmSwitchWithUnsavedWork")) return;

        // A menu a key switch left open would undo, paste or delete on the page being left.
        if (popup != null) popup.setVisible(false);

        // Committed (FR-036), after the question: nothing else starts a switch until this one arrives.  Only the frame
        // survives; the teardown runs in full.  Posted (OB-016), as LayoutGrid asks whether its grid is in an editor.
        if (isAutonomyMode())
        {
            layout.setEdit(false);

            // Raised just before posting, or a throw before it would leave every switch refused.
            changingPage = true;

            SwingUtilities.invokeLater(() ->
            {
                // Posted from a finally, as the other branch is, so a throw cannot leave the latch up.
                try
                {
                    parent.autonomyEditorClosed();
                }
                finally
                {
                    SwingUtilities.invokeLater(() -> arriveAt(page, autonomy));
                }
            });

            return;
        }

        // Both halves of the edit, or neither
        undoAutonomyEdits();

        changingPage = true;

        SwingUtilities.invokeLater(() ->
            parent.layoutEditingCompleteThen(() ->
                SwingUtilities.invokeLater(() -> arriveAt(page, autonomy))));
    }

    /**
     * Steps aside for one of the main window's page actions as a switch does (`leaveFor`), and runs `work` where the
     * switch would arrive; `work` must end in `arriveOn` however it ends.  Called once nothing can refuse the action,
     * so unsaved work is asked about only for an action that will go ahead (FR-109).  Nothing runs where the user
     * chooses to stay.
     *
     * @param work the action, from where it writes
     */
    public void stepOutFor(Runnable work)
    {
        if (switching || changingPage) return;

        arrivalInAutonomy = isAutonomyMode();

        pageAction = work;

        leaveFor(layout.getName(), arrivalInAutonomy);

        // Stayed: the latch was not raised, and nothing will run it
        if (!changingPage) pageAction = null;
    }

    /**
     * Shows a page once a page action has ended, in the mode it started in.
     *
     * @param page the page, or null for the one it stepped out of
     */
    public void arriveOn(String page)
    {
        final String to = page != null ? page : layout.getName();

        SwingUtilities.invokeLater(() -> arriveAt(to, arrivalInAutonomy));
    }

    /** Whether the page action `stepOutFor` began arrives in the setup editor. */
    private boolean arrivalInAutonomy;

    /** The page action `stepOutFor` left for `arriveAt` to run in place of arriving, or null. */
    private Runnable pageAction;

    /**
     * Re-points this window at another page or mode without closing it, with openLayoutEditor's checks: an impossible
     * mode falls back to the track.
     * @param page the page to show
     * @param autonomy whether to show the setup rather than the track
     */
    private void arriveAt(String page, boolean wanted)
    {
        // A train carried across a page or mode switch is put down where it was
        this.trainDrag.abandon();

        // A page action's turn: the latch stays up until its `arriveOn` comes back here
        if (pageAction != null)
        {
            Runnable action = pageAction;

            pageAction = null;

            action.run();

            return;
        }

        // Cleared first, so a failure here cannot leave every switch refused.
        changingPage = false;

        // Closed on the way (MT-649): the close already gave Edit back.
        if (!isDisplayable()) return;

        // The square under the pointer is forgotten on a page switch.
        this.lastHoveredX = -1;
        this.lastHoveredY = -1;
        this.autonomyHover = null;
        this.pointerOnGrid = false;

        try
        {
            boolean autonomy = wanted;

            // Still editable?  Asked again: it can change while a save dialog is up.
            AutonomySession session = autonomy ? parent.editableAutonomySession() : null;

            if (autonomy && session == null)
            {
                JOptionPane.showMessageDialog(this, I18n.t("autosetup.ui.errorNoSetupToEdit"));

                autonomy = false;
            }
            else if (autonomy && parent.refuseWhileARunHoldsTheSetup(this))
            {
                autonomy = false;
                session = null;
            }

            // The main window's idea of the page, which the editor takes from it.
            parent.selectLayoutPage(page);

            LayoutDiagram arriving = parent.getModel().getLayout(page);

            if (arriving == null)
            {
                // The page went away while the dialog was up.
                confirmExitWithoutAsking();

                return;
            }

            // Everything about squares on the page left is cleared before the diagram changes.  A pending cut is kept:
            // `cutMoves` asks per square and skips other pages, so coming back keeps it.

            this.selection.clear();
            this.previewSelection.clear();
            this.landingSelection.clear();

            this.toolFlag = null;

            // And the palette's outline, or it shows a piece armed
            this.clearBordersFromChildren(this.newComponents);

            // The undo history goes with the page: its snapshots name no page, and describe files since re-read.
            this.previousLayoutComponents.clear();
            this.previousLayoutComponentsRedo.clear();

            this.layout = arriving;

            this.showTextCheckbox.setSelected(!arriving.getEditHideText());

            // Out of the mode before the new diagram is drawn, or its teardown would hit controls the grid wired.
            setAutonomyMode(null);

            // The parts of render() about which diagram this is, not about being a window.
            layout.setEdit();

            // The old page's diagram let go, so the mode is entered over none and the new page is built once, in it.
            if (grid != null) grid.discard();

            grid = null;

            if (session != null) setAutonomyMode(session);

            mountSidebar();

            drawGridOnce();

            // The arriving mode's title from the start (MT-669), or the old mode's shows for a moment.
            setTitle(titleFor(session != null));

            // Remembered only when arrived at as asked: a fallback is no choice.
            if (autonomy == (session != null)) parent.rememberEditorChoice(session != null);

            // The same entry (EDITOR_WINDOW_KEY): the window does not move, and only grows.
            setWindowIndex(EDITOR_WINDOW_KEY);

            sizeForDiagram();

            saveWindowBounds();

            // Edit stays shut: both teardowns handed it back as if the editor had closed.
            parent.setEditLayoutEnabled(false);

            // The undo point moves with the switch, both halves (`takeTheUndoPoint`): leaveFor settled the previous
            // page, so Cancel here puts back what this page found.
            takeTheUndoPoint(parent.getAutonomySession());

            syncSidebar();

            revalidate();
            repaint();
        }
        catch (RuntimeException | Error failed)
        {
            // A half-switched window is worse than none, for an Error too.
            if (failed instanceof RuntimeException && parent.getModel() != null)
            {
                parent.getModel().log((RuntimeException) failed);
            }

            confirmExitWithoutAsking();

            if (failed instanceof Error) throw (Error) failed;
        }
    }

    /** Gives up on this window when a switch cannot complete, without asking: the questions were answered. */
    private void confirmExitWithoutAsking()
    {
        layout.setEdit(false);

        parent.setEditLayoutEnabled(true);

        // Every door out pairs setEditLayoutEnabled(true) with repaintLayout, which re-decides the Central Station
        // menus.
        parent.repaintLayout();

        dispose();
    }

    /**
     * Writes what this window edits before a switch, with the Save button's refusal while trains run; not through its
     * handler, which closes the window.
     * @return true when it was written, so the caller may leave
     */
    private boolean saveBeforeLeaving()
    {
        try
        {
            if (parent.refuseWhileARunHoldsTheSetup(this)) return false;

            // And the undo point taken again, both halves, or a Cancel after an exit refused later would put back what the
            // railway changed before the save (OB-346)
            if (isAutonomyMode())
            {
                if (!autonomyPanel.save()) return false;

                takeTheUndoPoint(parent.getAutonomySession());

                return true;
            }

            layout.saveChanges(null, false);

            // Dropped, so undoAutonomyEdits cannot put back what was just saved.
            this.autonomyAsOpened = null;

            // And the undo history, for the same reason
            this.previousLayoutComponents.clear();
            this.previousLayoutComponentsRedo.clear();
            this.previousCaptions.clear();
            this.previousCaptionsRedo.clear();

            return true;
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, I18n.f("error.generic", ex.getMessage()));

            return false;
        }
    }

    /**
     * Escape: let go of whatever is held, and close only when nothing is (FR-065).  Letting go first spares a user
     * rethinking an armed tool the unsaved-work question; closing is `confirmExit`, the button's path.
     */
    private void escapePressed()
    {
        if (letGoOfWhateverIsHeld()) return;

        confirmExit();
    }

    /**
     * Drops the gesture in progress and says whether there was one, by each mode's own let-go method; the track editor
     * lets go of the picked squares, the group, the tool and the picking mode.
     * @return whether anything was let go of
     */
    private boolean letGoOfWhateverIsHeld()
    {
        // A pick's window on its way back holds Escape too, or a second one queued would reach confirmExit
        if (isAutonomyMode()) return this.trainDrag.cancel() || autonomyPanel.putToolsDown()
            || autonomyPanel.pickOrReturnInProgress();

        // A tile being dragged on its own stays where it was, and the release that follows drops nothing (OB-478)
        if (this.dragWindow != null && !this.groupDragging)
        {
            hideCaptionGhost();
            this.dragWindow.dispose();

            this.dragWindow = null;
            this.clickToIgnore = this.dragSource;
            this.dragSource = null;
            this.resetClipboard();

            if (this.grid != null) this.refreshSelectionBorders();

            return true;
        }

        // A box being drawn is held too, or Escape would close the editor with the button down.
        boolean boxOpen = this.boxAnchorX >= 0 && this.boxAnchorY >= 0;

        boolean holding = boxOpen || !this.selection.isEmpty() || this.hasGroupClipboard()
            || this.hasToolFlag() || this.isSelectMode();

        if (!holding) return false;

        if (boxOpen)
        {
            // And the click its press would end in
            this.clickToIgnore = this.dragSource;

            this.boxAnchorX = -1;
            this.boxAnchorY = -1;
            this.dragSource = null;
            this.previewSelection.clear();
        }

        this.clearSelection();
        this.resetClipboard();
        this.setSelectMode(false);

        // And the diagram's borders put back, which neither call does here; the pointer's square keeps its blue.
        if (this.grid != null) this.refreshSelectionBorders();

        return true;
    }

    /** If there are unsaved changes, checks with the user prior to closing the window. */
    private void confirmExit()
    {
        if (!mayLeave()) return;

        if (isAutonomyMode())
        {
            closeAutonomyMode();
            return;
        }
        
        // Both halves of the edit, or neither: the pages are re-read, and this undoes the setup.
        undoAutonomyEdits();

        // Counted before the editor closes
        parent.layoutEditingCompleteFromTheEditor();

        this.dispose();
    }
    
    /**
     * Tools: the page actions that have no icon in the sidebar's strip, run by the main window's handlers on the page
     * being edited (FR-109).  Built once; it stays across page and mode switches.
     */
    private void mountPageMenu()
    {
        if (getJMenuBar() != null) return;

        JMenu menu = new JMenu(I18n.t("layout.ui.menuTools"));

        // Acts on no page, so a Sort that changes nothing leaves the main window where it was
        JMenuItem sort = new JMenuItem(I18n.t("ui.main.toolbar.sortPages"));

        sort.setFocusable(false);
        sort.addActionListener(e -> runPageAction(() -> parent.sortPagesByName(this), false));

        menu.add(sort);
        menu.addSeparator();

        JMenuItem combine = pageMenuItem("layout.ui.menuCombineLinkedPages",
            () -> parent.combinePagesFromTheEditor(this));

        combine.setToolTipText(I18n.t("layout.ui.tooltipCombineLinkedPages"));

        menu.add(combine);
        menu.addSeparator();

        // Hidden with its item in Track Diagram mode, so no separator hangs under nothing
        findPointSeparator = menu.getMenuComponent(menu.getMenuComponentCount() - 1);

        // Beside the page actions, not in the sidebar (FR-055)
        findPointItem = new JMenuItem(I18n.t("layout.ui.menuFindAPoint"));

        findPointItem.setFocusable(false);
        findPointItem.addActionListener(e -> findAPoint());

        // The key the editor's key handler acts on, shown and not bound again; the tooltip keeps its sentence.
        ControlHints.showShortcut(findPointItem, FIND_A_POINT_KEY);
        findPointItem.setToolTipText(I18n.t("layout.ui.tooltipFindAPoint"));

        menu.add(findPointItem);

        refreshFindPointItem();

        JMenuBar bar = new JMenuBar();

        bar.add(menu);

        // Nothing here takes the keyboard from the window's shortcuts (OB-019)
        bar.setFocusable(false);
        menu.setFocusable(false);

        setJMenuBar(bar);
    }

    private JMenuItem findPointItem;

    /** Find a Point's key (FR-055): what the key handler acts on and what the Tools item shows. */
    public static final KeyStroke FIND_A_POINT_KEY = KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK);
    private Component findPointSeparator;

    /** Find a Point... is the autonomy editor's: not shown at all in Track Diagram mode (FR-055). */
    private void refreshFindPointItem()
    {
        if (findPointItem == null) return;

        boolean autonomy = isAutonomyMode();

        findPointItem.setVisible(autonomy);
        findPointSeparator.setVisible(autonomy);
    }

    /** Control+F and the Tools menu: asks for a point's name, then goes through the finding's door to its square. */
    private void findAPoint()
    {
        if (!isAutonomyMode() || switching || changingPage || parent == null || parent.getModel() == null) return;

        // One prompt at a time
        for (java.awt.Window owned : getOwnedWindows())
        {
            if (owned instanceof FindAPointPrompt && owned.isShowing())
            {
                owned.toFront();

                return;
            }
        }

        new FindAPointPrompt(this, this::findablePoints, tile ->
        {
            if (!isAutonomyMode() || switching || changingPage) return;

            autonomyPanel.goToNotice(tile, new ArrayList<>());
        }).setVisible(true);
    }

    /** The named points as they are now; one on a page that is not there to open is left out. */
    private List<FindAPointPrompt.Entry> findablePoints()
    {
        List<FindAPointPrompt.Entry> points = new ArrayList<>();

        if (!isAutonomyMode() || parent == null || parent.getModel() == null) return points;

        List<String> pages = parent.getModel().getLayoutList();

        for (Map.Entry<TileGraph.TileKey, String> named
            : autonomyPanel.namedPoints().entrySet())
        {
            if (pages.contains(named.getKey().getPage()))
            {
                points.add(new FindAPointPrompt.Entry(named.getKey(), named.getValue()));
            }
        }

        return points;
    }

    private JMenuItem pageMenuItem(String key, Runnable action)
    {
        JMenuItem item = new JMenuItem(I18n.t(key));

        item.setFocusable(false);

        item.addActionListener(e -> runPageAction(action));

        return item;
    }

    /** The check the Tools menu and the strip's icons share before a page action runs. */
    private void runPageAction(Runnable action)
    {
        runPageAction(action, true);
    }

    /** `onThisPage`: whether the action is about the edited page, which the main window is then put on. */
    private void runPageAction(Runnable action, boolean onThisPage)
    {
        if (switching || changingPage || parent == null || parent.getModel() == null) return;

        // A run refuses before the name is asked for, in one dialog
        if (parent.refuseWhileARunHoldsTheSetup(this)) return;

        // The handlers act on the main window's page, which may be another
        if (onThisPage) parent.selectLayoutPage(layout.getName());

        action.run();
    }

    /**
     * The icons under the Page heading (FR-174): add, rename, duplicate, move up, move down, and delete apart at the
     * end.  Flat, as the route editor's are.
     */
    private JComponent buildPageStrip(List<String> pages)
    {
        int at = pages.indexOf(layout.getName());

        Color gray = new Color(175, 175, 175);

        JPanel strip = new JPanel();

        strip.setLayout(new BoxLayout(strip, BoxLayout.X_AXIS));
        strip.setOpaque(false);
        strip.setAlignmentX(Component.LEFT_ALIGNMENT);

        strip.add(pageIcon(RowIcons.plus(14), RowIcons.plus(14, gray), I18n.t("ui.main.toolbar.addBlackPage"), true,
            () -> parent.addBlankPageFromTheEditor(this)));
        strip.add(pageIcon(RowIcons.pencil(14), RowIcons.pencil(14, gray), I18n.t("ui.main.toolbar.renameCurrentPage"),
            true, () -> parent.renamePageFromTheEditor(this)));
        strip.add(pageIcon(RowIcons.copy(14), RowIcons.copy(14, gray), I18n.t("ui.main.toolbar.duplicateCurrentPage"),
            true, () -> parent.duplicatePageFromTheEditor(this)));

        boolean first = at <= 0;
        boolean last = at < 0 || at >= pages.size() - 1;

        strip.add(pageIcon(RowIcons.arrow(14, true), RowIcons.arrow(14, true, gray),
            I18n.t(first ? "layout.ui.tooltipPageIsFirst" : "layout.ui.tooltipMovePageUp"), !first,
            () -> parent.movePage(-1, this)));
        strip.add(pageIcon(RowIcons.arrow(14, false), RowIcons.arrow(14, false, gray),
            I18n.t(last ? "layout.ui.tooltipPageIsLast" : "layout.ui.tooltipMovePageDown"), !last,
            () -> parent.movePage(1, this)));

        strip.add(Box.createHorizontalGlue());

        // The handler refuses the last page on the same count
        boolean onlyOne = pages.size() <= 1;

        strip.add(pageIcon(RowIcons.trash(14), RowIcons.trash(14, gray),
            I18n.t(onlyOne ? "layout.ui.errorCannotDeleteOnlyRemainingPage" : "ui.main.toolbar.deleteCurrentPage"),
            !onlyOne, () -> parent.deletePageFromTheEditor(this)));

        return strip;
    }

    /** One flat icon button of the strip: no border until pointed at, out of the tab order. */
    private JButton pageIcon(Icon icon, Icon grayed, String tip, boolean enabled,
        Runnable action)
    {
        JButton button = new JButton(icon);

        button.setDisabledIcon(grayed);
        button.putClientProperty("JButton.buttonType", "toolBarButton");
        button.setFocusable(false);
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setToolTipText(tip);
        button.setEnabled(enabled);
        button.addActionListener(e -> runPageAction(action));

        return button;
    }

    /**
     * The strip down the side: the page icons and list, and which editor.  The editor choice is left out when it would
     * offer one choice.
     */
    private void mountSidebar()
    {
        List<String> pages = parent.getModel() == null ? new ArrayList<String>() : parent.getModel().getLayoutList();

        boolean offersModes = pages.size() > 1 || parent.editableAutonomySession() != null
            || isAutonomyMode();

        // As wide as its widest control in the font in use, never narrower than SIDEBAR_WIDTH (FR-279: Linux cut Exclude
        // Page); the page list keeps its width, its names truncating with the whole name in a tooltip.  Page Settings
        // counts in both modes, though Autonomy Setup alone shows it, so a mode switch never moves the diagram.
        sidebar = new JPanel()
        {
            @Override
            public Dimension getPreferredSize()
            {
                Dimension wants = super.getPreferredSize();
                int wide = Math.max(SIDEBAR_WIDTH, wants.width);
                for (JComponent ruler : pageSettingsRulers)
                    wide = Math.max(wide, ruler.getPreferredSize().width + getInsets().left + getInsets().right);
                return new Dimension(wide, wants.height);
            }
            @Override
            public Dimension getMinimumSize()
            {
                return new Dimension(getPreferredSize().width, 0);
            }
            @Override
            public Dimension getMaximumSize()
            {
                return new Dimension(getPreferredSize().width, Short.MAX_VALUE);
            }
        };
        sidebar.setLayout(new BoxLayout(sidebar, BoxLayout.Y_AXIS));
        // Less on the right (MT-097): a list has its own inset.
        sidebar.setBorder(new EmptyBorder(8, 8, 8, 2));

        sidebar.add(heading(I18n.t("layout.ui.sidebarPages")));
        sidebar.add(buildPageStrip(pages));
        sidebar.add(Box.createVerticalStrut(CHECKBOX_GAP));
        sidebar.add(scrollable(buildPageControl(pages)));
        sidebar.add(Box.createVerticalStrut(12));

        if (offersModes)
        {
            sidebar.add(heading(I18n.t("layout.ui.sidebarMode")));
            sidebar.add(buildModeControl());
        }

        pageSettings = new JPanel();
        pageSettings.setLayout(new BoxLayout(pageSettings, BoxLayout.Y_AXIS));
        pageSettings.setAlignmentX(Component.LEFT_ALIGNMENT);

        sidebar.add(pageSettings);
        showPageSettings();
        sidebar.add(Box.createVerticalGlue());

        // Wrapped, as the generated form has nowhere to put this.
        JPanel wrapper = new JPanel(new BorderLayout());

        wrapper.add(sidebar, BorderLayout.WEST);
        wrapper.add(formPane, BorderLayout.CENTER);

        setContentPane(wrapper);
    }

    /**
     * Moves to the next page or the previous, wrapping (FR-036), through `leaveFor`, which reuses the existing guards.
     * Silent with nowhere to go.
     * @param by 1 for the next page, -1 for the one before
     */
    private void stepPage(int by)
    {
        // `changingPage` too: auto-repeat's in-flight switch, which `switching` cannot see.
        if (switching || changingPage || parent == null || parent.getModel() == null) return;

        List<String> pages = parent.getModel().getLayoutList();

        if (pages == null || pages.size() < 2) return;

        int at = pages.indexOf(layout.getName());

        if (at < 0) return;

        int next = (at + by + pages.size()) % pages.size();

        leaveFor(pages.get(next), isAutonomyMode());
    }

    /** Which page, as a list of rows; the control type lives here alone. */
    private JComponent buildPageControl(List<String> pages)
    {
        // A list (OB-004): rows read as pages, buttons as things to press.
        // As wide as the strip, so a long name ends in "..." rather than at its edge.
        pageList = new JList<String>(pages.toArray(new String[0]))
        {
            @Override
            public boolean getScrollableTracksViewportWidth()
            {
                return true;
            }

            /** Fills the strip's fixed height, so a short list ends in empty rows. */
            @Override
            public boolean getScrollableTracksViewportHeight()
            {
                return getParent() instanceof javax.swing.JViewport && getParent().getHeight() > getPreferredSize().height;
            }

            /** -1 in the empty rows, not the last page: the look and feel selects a pressed row through this. */
            @Override
            public int locationToIndex(java.awt.Point location)
            {
                int row = super.locationToIndex(location);

                return row >= 0 && getCellBounds(row, row).contains(location) ? row : -1;
            }
        };

        pageList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        pageList.setSelectedValue(layout.getName(), true);

        // docs/UI-standards.md: regular text is Segoe UI Plain 14 (OB-014).
        pageList.setFont(new Font("Segoe UI", 0, 14));
        pageList.setForeground(Color.BLACK);
        pageList.setFixedCellHeight(24);
        pageList.setAlignmentX(Component.LEFT_ALIGNMENT);
        pageList.setFocusable(false);

        // The whole name for the row under the pointer, cut off by the fixed width.
        pageList.addMouseMotionListener(new java.awt.event.MouseMotionAdapter()
        {
            @Override
            public void mouseMoved(MouseEvent e)
            {
                int row = pageRowAt(e.getPoint());

                pageList.setToolTipText(row < 0 ? null : pageList.getModel().getElementAt(row));
            }
        });

        // On the click, not the selection change, which code and arrow keys fire too.
        pageList.addMouseListener(OnMouse.clicked(e ->
        {
            int row = pageRowAt(e.getPoint());

            // Not while one is in flight.
            if (row < 0 || switching || changingPage) return;

            String page = pageList.getModel().getElementAt(row);

            if (page.equals(layout.getName())) return;

            leaveFor(page, isAutonomyMode());
        }));

        return pageList;
    }

    /** @return the page row under the point, or -1 in the empty rows below the last page */
    private int pageRowAt(java.awt.Point point)
    {
        return pageList.locationToIndex(point);
    }

    /**
     * Which editor, as two radio buttons, the control type confined here.  The setup half is disabled with a tooltip,
     * not hidden, when there is nothing to set up.
     */
    private JComponent buildModeControl()
    {
        JPanel column = new JPanel();
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));

        trackModeButton = modeTab(I18n.t("layout.ui.sidebarTrack"), false);
        autonomyModeButton = modeTab(I18n.t("layout.ui.sidebarAutonomy"), true);

        ButtonGroup group = new ButtonGroup();

        group.add(trackModeButton);
        group.add(autonomyModeButton);

        column.add(trackModeButton);
        column.add(autonomyModeButton);

        if (parent.editableAutonomySession() == null)
        {
            autonomyModeButton.setEnabled(false);
            autonomyModeButton.setToolTipText(
                TooltipText.wrapped(I18n.t("layout.ui.hintNoAutonomyToEdit")));
        }
        else if (parent.aRunHoldsTheSetup())
        {
            autonomyModeButton.setEnabled(false);
            autonomyModeButton.setToolTipText(
                TooltipText.wrapped(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)));
        }

        return column;
    }

    private JToggleButton modeTab(String text, final boolean autonomy)
    {
        // A radio button (OB-004); a JRadioButton is a JToggleButton.
        JToggleButton tab = new javax.swing.JRadioButton(text);

        // docs/UI-standards.md: Segoe UI Plain 14 (OB-015).
        tab.setFont(new Font("Segoe UI", 0, 14));
        tab.setForeground(Color.BLACK);

        tab.setAlignmentX(Component.LEFT_ALIGNMENT);
        tab.setFocusable(false);
        tab.setOpaque(false);

        tab.setSelected(isAutonomyMode() == autonomy);

        tab.addActionListener(e ->
        {
            if (switching || changingPage || isAutonomyMode() == autonomy)
            {
                syncSidebar();
                return;
            }

            leaveFor(layout.getName(), autonomy);
        });

        return tab;
    }

    /**
     * The page list, borderless with no horizontal bar: as tall as its rows, between `SIDEBAR_ROWS_AT_LEAST` and `SIDEBAR_TABS_BEFORE_SCROLLING`, and
     * shorter, scrolling, when the window is too short for it and the controls under it.  No taller in either mode
     * (OB-383): the strip's spare room goes below it.
     */
    private JComponent scrollable(JComponent column)
    {
        JScrollPane scroll = new JScrollPane(column,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        scroll.getVerticalScrollBar().setUnitIncrement(24);

        // 24, as pageList.setFixedCellHeight, so whole rows show.
        int rows = Math.max(column.getPreferredSize().height, SIDEBAR_ROWS_AT_LEAST * 24);
        int height = Math.min(rows, SIDEBAR_TABS_BEFORE_SCROLLING * 24);

        scroll.setPreferredSize(new Dimension(SIDEBAR_WIDTH - 16, height));
        scroll.setMaximumSize(new Dimension(SIDEBAR_WIDTH - 16, height));
        scroll.setMinimumSize(new Dimension(SIDEBAR_WIDTH - 16, Math.min(height, 3 * 24)));

        return scroll;
    }

    private JLabel heading(String text)
    {
        JLabel label = new JLabel(text);

        label.setAlignmentX(Component.LEFT_ALIGNMENT);

        // docs/UI-standards.md: section headings are Segoe UI Semibold 13 in 0,0,155
        label.setFont(new Font("Segoe UI Semibold", 0, 13));
        label.setForeground(new Color(0, 0, 155));

        // The form's air under a heading (HEADING_GAP)
        label.setBorder(new EmptyBorder(0, 0, HEADING_GAP, 0));

        return label;
    }

    /** The strip's width, wider only for a control's text: a long page name cannot take it off the diagram. */
    private static final int SIDEBAR_WIDTH = 150;

    /** One remembered position and size for the editor, whatever its page (MT-095). */
    private static final String EDITOR_WINDOW_KEY = "editor";

    /** How many pages the strip shows before scrolling (MT-056). */
    private static final int SIDEBAR_TABS_BEFORE_SCROLLING = 20;

    /** The strip's height in rows however few pages there are; the rows past the last page stay empty. */
    public static final int SIDEBAR_ROWS_AT_LEAST = 8;

    /** The air under a blue heading, as the form leaves. */
    public static final int HEADING_GAP = 6;

    /** The air between Visible Elements checkboxes, as the form leaves (OB-312). */
    static final int CHECKBOX_GAP = 4;

    /** Puts the sidebar back to what is on screen: a refused switch must not leave it showing elsewhere. */
    private void syncSidebar()
    {
        switching = true;

        try
        {
            if (pageList != null) pageList.setSelectedValue(layout.getName(), true);

            if (trackModeButton != null) trackModeButton.setSelected(!isAutonomyMode());
            if (autonomyModeButton != null) autonomyModeButton.setSelected(isAutonomyMode());
        }
        finally
        {
            switching = false;
        }
    }

    /**
     * Page Settings and the autonomy panel's Exclude Page box, under the mode buttons; shown in Autonomy Setup only, so
     * Layout mode has neither.
     */
    private void showPageSettings()
    {
        if (pageSettings == null) return;

        pageSettings.removeAll();

        if (autonomyPanel != null)
        {
            pageSettings.add(Box.createVerticalStrut(12));
            pageSettings.add(heading(I18n.t("autosetup.ui.labelPageSettings")));

            JCheckBox exclude = autonomyPanel.getExcludePage();

            exclude.setAlignmentX(Component.LEFT_ALIGNMENT);

            pageSettings.add(exclude);
        }

        pageSettings.setVisible(autonomyPanel != null);

        pageSettings.revalidate();
        pageSettings.repaint();
    }

    /** Page Settings' heading and Exclude Page box, never shown: the sidebar's width counts them in both modes. */
    private final JComponent[] pageSettingsRulers = {heading(I18n.t("autosetup.ui.labelPageSettings")),
        AutonomyEditorPanel.newExcludePage()};
    /** The panel the form built, which the sidebar wraps. */
    private Container formPane;

    private JPanel sidebar;

    /** Under the mode buttons: Autonomy Setup's Page Settings (`showPageSettings`). */
    private JPanel pageSettings;

    private JList<String> pageList;

    private JToggleButton trackModeButton;

    private JToggleButton autonomyModeButton;

    /** Set while the sidebar is being put back, so that does not read as a click. */
    private boolean switching;

    /**
     * Set from a switch's answered question until `arriveAt`: `leaveFor` posts and returns before the page changes, so
     * holding + would otherwise queue a teardown per auto-repeat.
     */
    private boolean changingPage;

    public int getLayoutSize()
    {
        return this.size;
    }
    
    /**
     * Gets the last label that was hovered by the user
     */
    private LayoutLabel getLastHoveredLabel()
    {
        return grid.getValueAt(this.lastHoveredX, this.lastHoveredY);
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jScrollPane1 = new javax.swing.JScrollPane();
        ExtLayoutPanel = new javax.swing.JPanel();
        newComponents = new javax.swing.JPanel();
        saveButton = new javax.swing.JButton();
        cancelButton = new javax.swing.JButton();
        jLabel1 = new javax.swing.JLabel();
        showTextCheckbox = new javax.swing.JCheckBox();
        showAddressCheckbox = new javax.swing.JCheckBox();
        toggleVisibility = new javax.swing.JLabel();
        jSeparator1 = new javax.swing.JSeparator();
        diagramSize = new javax.swing.JLabel();
        plusButton = new javax.swing.JButton();
        minusButton = new javax.swing.JButton();

        setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
        setIconImage(Toolkit.getDefaultToolkit().getImage(TrainControlUI.class.getResource("resources/locicon.png")));
        setMinimumSize(new java.awt.Dimension(750, 650));
        addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyPressed(java.awt.event.KeyEvent evt) {
                formKeyPressed(evt);
            }
        });

        ExtLayoutPanel.setBackground(new java.awt.Color(255, 255, 255));
        ExtLayoutPanel.setPreferredSize(new java.awt.Dimension(750, 474));
        ExtLayoutPanel.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseEntered(java.awt.event.MouseEvent evt) {
                ExtLayoutPanelMouseEntered(evt);
            }
        });

        javax.swing.GroupLayout ExtLayoutPanelLayout = new javax.swing.GroupLayout(ExtLayoutPanel);
        ExtLayoutPanel.setLayout(ExtLayoutPanelLayout);
        ExtLayoutPanelLayout.setHorizontalGroup(
            ExtLayoutPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 750, Short.MAX_VALUE)
        );
        ExtLayoutPanelLayout.setVerticalGroup(
            ExtLayoutPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 474, Short.MAX_VALUE)
        );

        jScrollPane1.setViewportView(ExtLayoutPanel);

        newComponents.setBackground(new java.awt.Color(255, 255, 255));

        javax.swing.GroupLayout newComponentsLayout = new javax.swing.GroupLayout(newComponents);
        newComponents.setLayout(newComponentsLayout);
        newComponentsLayout.setHorizontalGroup(
            newComponentsLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 182, Short.MAX_VALUE)
        );
        newComponentsLayout.setVerticalGroup(
            newComponentsLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 0, Short.MAX_VALUE)
        );

        saveButton.setFont(new java.awt.Font("Segoe UI", 1, 11)); // NOI18N
        java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("org/traincontrol/resources/messages"); // NOI18N
        saveButton.setText(bundle.getString("layout.ui.saveChanges")); // NOI18N
        saveButton.setFocusable(false);
        saveButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                saveButtonActionPerformed(evt);
            }
        });

        cancelButton.setFont(new java.awt.Font("Segoe UI", 1, 11)); // NOI18N
        cancelButton.setText(bundle.getString("ui.cancel")); // NOI18N
        cancelButton.setFocusable(false);
        cancelButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                cancelButtonActionPerformed(evt);
            }
        });

        jLabel1.setFont(new java.awt.Font("Segoe UI Semibold", 0, 13)); // NOI18N
        jLabel1.setForeground(new java.awt.Color(0, 0, 155));
        jLabel1.setText(bundle.getString("layout.ui.newComponents")); // NOI18N

        showTextCheckbox.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        showTextCheckbox.setSelected(true);
        showTextCheckbox.setText(bundle.getString("layout.ui.textLabels")); // NOI18N
        showTextCheckbox.setToolTipText("Control+L");
        showTextCheckbox.setFocusable(false);
        showTextCheckbox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                showTextCheckboxActionPerformed(evt);
            }
        });

        showAddressCheckbox.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        showAddressCheckbox.setText(bundle.getString("layout.ui.addresses")); // NOI18N
        showAddressCheckbox.setToolTipText("Control+D");
        showAddressCheckbox.setFocusable(false);
        showAddressCheckbox.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                showAddressCheckboxActionPerformed(evt);
            }
        });

        toggleVisibility.setFont(new java.awt.Font("Segoe UI Semibold", 0, 13)); // NOI18N
        toggleVisibility.setForeground(new java.awt.Color(0, 0, 155));
        toggleVisibility.setText(bundle.getString("layout.ui.toggleVisibility")); // NOI18N

        diagramSize.setFont(new java.awt.Font("Segoe UI Semibold", 0, 13)); // NOI18N
        diagramSize.setForeground(new java.awt.Color(0, 0, 155));
        diagramSize.setText(bundle.getString("layout.ui.toggleVisibility")); // NOI18N

        plusButton.setFont(new java.awt.Font("Segoe UI Black", 0, 11)); // NOI18N
        plusButton.setText("+");
        plusButton.setToolTipText("");
        plusButton.setFocusable(false);
        plusButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                plusButtonActionPerformed(evt);
            }
        });

        minusButton.setFont(new java.awt.Font("Segoe UI Black", 0, 11)); // NOI18N
        minusButton.setText("-");
        minusButton.setFocusable(false);
        minusButton.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                minusButtonActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 675, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING, false)
                        .addComponent(newComponents, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(saveButton, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(cancelButton, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(jLabel1, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(showTextCheckbox, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(showAddressCheckbox, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(toggleVisibility, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(jSeparator1)
                        .addComponent(diagramSize, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(plusButton)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(minusButton)))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(jLabel1)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(newComponents, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(diagramSize)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                            .addComponent(plusButton)
                            .addComponent(minusButton))
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(toggleVisibility)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(showTextCheckbox)
                        .addGap(4, 4, 4)
                        .addComponent(showAddressCheckbox)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(jSeparator1, javax.swing.GroupLayout.PREFERRED_SIZE, 10, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(saveButton)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(cancelButton))
                    .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 449, Short.MAX_VALUE))
                .addContainerGap())
        );

        pack();
    }// </editor-fold>//GEN-END:initComponents

    private void formKeyPressed(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_formKeyPressed

        // Escape lets go at once, so a click or release queued behind it finds nothing held; only closing waits.
        if (evt.getKeyCode() == KeyEvent.VK_ESCAPE && letGoOfWhateverIsHeld()) return;
        // Handle key shortcuts
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            // The keys that show or hide something, and so work in autonomy mode too, come before the guard below.
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_G)
            {
                toggleTrackLengths();

                return;
            }

            // Control+L and Control+D, for the same reason (MT-109).
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_L)
            {
                // In the autonomy editor, the next caption option (OB-272, FR-133); in the track editor, the text
                // switch.
                if (autonomyPanel != null && autonomyPanel.isVisible()) autonomyPanel.cycleCaptionMode();
                else toggleText();

                return;
            }

            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_D)
            {
                toggleAddresses();

                return;
            }

            // Control+F finds a point by name, in the autonomy editor only (FR-055)
            if (is(evt, FIND_A_POINT_KEY))
            {
                findAPoint();

                return;
            }

            // Control+K toggles the grid and its coordinates (OB-179), in both modes: warnings are written in
            // coordinates.
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_K)
            {
                setShowGrid(!LayoutGrid.showGrid());

                return;
            }

            // Control+H sets the home of the square under the pointer, by `hoveredSquare`, as the placement variables
            // are unset in this mode (MT-258).
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_H)
            {
                onTheHoveredSquare(over -> autonomyPanel.promptHomeFor(over));

                return;
            }

            // Control+S names the square under the pointer (MT-257), as the menu's Rename.
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_S)
            {
                // `hoveredSquare` (MT-258), which refuses a label a page change left (OB-198).
                onTheHoveredSquare(over -> autonomyPanel.promptNameFor(over));

                return;
            }

            // Control+E measures the square under the pointer (FR-066); the main window's key chain filters Control
            // (OB-197, `regression.testNoTwoShortcutsShareAKey`).
            if (is(evt, AutonomyEditorPanel.LENGTH_KEY))
            {
                onTheHoveredSquare(over -> autonomyPanel.promptLengthFor(over));

                return;
            }

            // Control+N shows a station's name on the square under the pointer (FR-086, MT-397).
            if (is(evt, AutonomyEditorPanel.STATION_KEY))
            {
                onTheHoveredSquare(over -> autonomyPanel.showStationNameFor(over));

                return;
            }

            // Control+O opens Station Settings on the square under the pointer (FR-111), or, with the pointer off the
            // diagram, on the finding chosen in the list (FR-072).
            if (is(evt, AutonomyEditorPanel.SETTINGS_KEY))
            {
                org.traincontrol.automationui.TileGraph.TileKey over = hoveredSquare();

                if (autonomyPanel != null && !switching && !changingPage)
                {
                    if (over != null) autonomyPanel.openStationSettings(over);
                    else autonomyPanel.openStationSettingsForTheFinding();
                }

                return;
            }

            // Control+B, B for berth: the station's maximum train length (`regression.testNoTwoShortcutsShareAKey`
            // lists what is free).
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_B)
            {
                onTheHoveredSquare(over -> autonomyPanel.promptMaxTrainLengthFor(over));

                return;
            }

            // Plus and minus walk the pages in both editors (FR-036, MT-109).  Four keycodes: VK_EQUALS without shift,
            // VK_ADD on the numpad, and other layouts may report either.
            if (!evt.isControlDown())
            {
                int code = evt.getKeyCode();

                if (code == KeyEvent.VK_PLUS || code == KeyEvent.VK_ADD
                    || code == KeyEvent.VK_EQUALS)
                {
                    stepPage(1);

                    return;
                }

                if (code == KeyEvent.VK_MINUS || code == KeyEvent.VK_SUBTRACT)
                {
                    stepPage(-1);

                    return;
                }
            }

            // Escape, above the guard (FR-065).
            if (evt.getKeyCode() == KeyEvent.VK_ESCAPE)
            {
                escapePressed();

                return;
            }

            // Control+Enter is Save in both modes (FR-200).
            if (evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_ENTER)
            {
                if (!switching && !changingPage) saveButton.doClick(0);

                return;
            }

            // Control+V places the main window's selected locomotive on the square under the pointer and Delete takes
            // its train off (FR-200), but never Control+Delete, the main window's database delete.  Above the guard,
            // whose Control+V is the track editor's paste.  Only with the pointer on the squares.
            if (isAutonomyMode() && (is(evt, PASTE_KEY) || is(evt, DELETE_KEY) && !evt.isControlDown()))
            {
                boolean place = is(evt, PASTE_KEY);

                if (this.pointerOnGrid) onTheHoveredSquare(over -> autonomyPanel.placeOrRemoveByKey(over, place));

                return;
            }

            // Every shortcut below places, cuts, rotates or retextures a tile, which autonomy mode must not, nor a
            // window between a switch's Discard and its arrival, which would write the page being left.
            if (isAutonomyMode() || switching || changingPage) return;

            // Selection shortcuts live here: key bindings are dead in this window, as the unfocusable controls leave
            // the frame the focus owner.  Selection first, then the single tile.
            if (is(evt, PASTE_KEY))
            {
                if (this.hasGroupClipboard() && getLastHoveredLabel() != null)
                {
                    this.pasteSelection(getX(getLastHoveredLabel()), getY(getLastHoveredLabel()));
                }
                else if (this.hasToolFlag() && getLastHoveredLabel() != null)
                {
                    this.executeTool(getLastHoveredLabel());
                }
            }
            else if (is(evt, CUT_KEY))
            {
                // Cut, so a group can move to another page.
                if (!this.selection.isEmpty())
                {
                    this.cutSelection();
                }
                else
                {
                    this.initCopy(getLastHoveredLabel(), null, true);
                }
            }
            else if (is(evt, COPY_KEY))
            {
                if (!this.selection.isEmpty())
                {
                    this.copySelection();
                }
                else
                {
                    this.initCopy(getLastHoveredLabel(), null, false);
                }
            }
            else if (is(evt, ROTATE_KEY))
            {
                if (!this.selection.isEmpty())
                {
                    this.rotateSelection();
                }
                else
                {
                    this.rotate(getLastHoveredLabel());
                }
            }
            // No Shift+C or Shift+R: a mis-aimed one would overwrite a whole row.
            else if (is(evt, TEXT_KEY))
            {
                this.editText(getLastHoveredLabel());
            }
            else if (is(evt, ADDRESS_KEY))
            {
                this.editAddress(getLastHoveredLabel());
            }
            else if (is(evt, GROW_KEY))
            {
                // growEdges, as the menu does.
                this.growEdges();
            }
            else if (is(evt, UNDO_KEY))
            {
                this.undo();
            }
            else if (is(evt, REDO_KEY))
            {
                this.redo();
            }
            // Select by Dragging a Box (FR-107)
            else if (is(evt, SELECT_BY_DRAGGING_KEY))
            {
                this.selectOnce();
            }
            else if (is(evt, DELETE_KEY))
            {
                if (!this.selection.isEmpty())
                {
                    this.deleteSelection();
                }
                else
                {
                    this.delete(getLastHoveredLabel());
                }
            }
        });
    }//GEN-LAST:event_formKeyPressed
    
    private void saveButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_saveButtonActionPerformed
        try
        {
            if (parent.refuseWhileARunHoldsTheSetup(this)) return;

            // In autonomy mode Save means the setup, the only thing edited.
            if (isAutonomyMode())
            {
                // Closed only on a save that happened, or it would contradict the failure dialog.
                if (autonomyPanel.save()) closeAutonomyMode();

                return;
            }

            layout.saveChanges(null, false);

            // Dropped: the snapshot exists only for Cancel.
            this.autonomyAsOpened = null;

            // Counted before the editor closes
            parent.layoutEditingCompleteFromTheEditor();

            dispose();
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, I18n.f("error.generic", ex.getMessage()));
        }        
    }//GEN-LAST:event_saveButtonActionPerformed

    private void cancelButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_cancelButtonActionPerformed
        confirmExit();
    }//GEN-LAST:event_cancelButtonActionPerformed

    private void ExtLayoutPanelMouseEntered(java.awt.event.MouseEvent evt) {//GEN-FIRST:event_ExtLayoutPanelMouseEntered
        // The margin: over no square; the grip stays
        pointerOffTheSquares();
    }//GEN-LAST:event_ExtLayoutPanelMouseEntered

    private void showAddressCheckboxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_showAddressCheckboxActionPerformed

        // Addresses on turns lengths off: two numbers on a square cannot be read.
        if (this.showAddressCheckbox.isSelected() && autonomyPanel != null
            && autonomyPanel.getShowLengths().isSelected())
        {
            autonomyPanel.getShowLengths().setSelected(false);
            autonomyPanel.refresh();
        }

        toggleAddresses();
    }//GEN-LAST:event_showAddressCheckboxActionPerformed

    private void showTextCheckboxActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_showTextCheckboxActionPerformed
        toggleText();
    }//GEN-LAST:event_showTextCheckboxActionPerformed

    private void plusButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_plusButtonActionPerformed
        growEdges();
    }//GEN-LAST:event_plusButtonActionPerformed

    private void minusButtonActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_minusButtonActionPerformed
        shrinkEdges();
    }//GEN-LAST:event_minusButtonActionPerformed

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JPanel ExtLayoutPanel;
    private javax.swing.JButton cancelButton;
    private javax.swing.JLabel diagramSize;
    private javax.swing.JLabel jLabel1;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JSeparator jSeparator1;
    private javax.swing.JButton minusButton;
    private javax.swing.JPanel newComponents;
    private javax.swing.JButton plusButton;
    private javax.swing.JButton saveButton;
    private javax.swing.JCheckBox showAddressCheckbox;
    private javax.swing.JCheckBox showTextCheckbox;
    private javax.swing.JLabel toggleVisibility;
    // End of variables declaration//GEN-END:variables
}
