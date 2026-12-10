package org.traincontrol.gui.route;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultCellEditor;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.ConditionOutline;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.base.Route;
import org.traincontrol.base.ThreeWaySwitch;
import org.traincontrol.gui.layout.DiagramHighlights;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.widgets.DetailsArea;
import org.traincontrol.util.I18n;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.NodeAnd;
import org.traincontrol.base.NodeGroup;
import org.traincontrol.base.NodeOr;
import org.traincontrol.base.NodeRouteCommand;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.ImageUtil;

/**
 * Edits a route as two tables of dropdowns (commands; conditions) instead of text lines that have to be right.
 * The conversions live in CommandRow and ConditionOutline.  A command of a kind with no controls yet, and a
 * condition with a real bracket in it, are kept exactly as found and shown read-only: rendering them as something
 * that nearly means the same would rewrite somebody's railway on Save.
 */
public class RouteEditorWindow extends JFrame
{
    // A static block, not the constructor: JFrame's constructor creates the root pane before any constructor body
    // here, so a look and feel installed later leaves a cold-built window (a test's) with Metal's title bar instead
    // of FlatLaf's.  Headless-guarded: a static initializer that throws leaves the class unusable.
    static
    {
        if (!java.awt.GraphicsEnvironment.isHeadless()) TrainControlUI.installLookAndFeel();
    }

    /** What the editor asks of the main window (FR-259). */
    public interface Main
    {
        org.traincontrol.model.ViewListener getModel();
        void repaintLayout();
        int syncAfterAnEdit();
        DiagramHighlights diagramHighlights();
        RouteListPanel routeListPanel();
    }
    final TrainControlUI parent;

    /** The route being edited, or empty when this is a new one. */
    final String originalName;

    /**
     * What the route looked like in the database when this window opened, as one string.  Save compares it with the
     * route as it stands now, since Enable/Disable, a delete, an import or another editor can change it underneath.
     * Null for a new route.
     */
    private final String loadedFromDatabase;

    /**
     * The id of the route this window opened on, or null for a new one: the id is what the route is, a name only what
     * it is called.
     */
    private Integer loadedId;

    private final JTextField nameField = new JTextField(24);
    private final JTextField s88Field = AutonomyEditorPanel.digitsOnlyField(null, 6, 0);
    private final JComboBox<String> triggerBox = new JComboBox<>();
    private final JCheckBox enabledBox = new JCheckBox(I18n.t("route.ui.frameEnabled"));

    // Held so they can be raised and lowered with the tick beside them
    private final JLabel sensorLabel = label(I18n.t("route.ui.frameS88"));
    private final JLabel triggerLabelText = label(I18n.t("route.ui.frameTrigger"));

    private final CommandTable commands = new CommandTable(this);
    private final ConditionTable conditions = new ConditionTable(this);

    /** The condition expression as loaded, kept when the rows cannot express it. */
    private NodeExpression conditionsAsFound;

    boolean conditionsEditable = true;

    /** Whether this route came from the Central Station, and so may be read but not changed. */
    boolean locked = false;

    /**
     * @return whether this route belongs to the Central Station and is shown read-only
     */
    public boolean isLocked()
    {
        return this.locked;
    }

    /**
     * Whether this window will let the route be changed.  Asked before a mark is drawn and again before it acts:
     * the marks are painted values, and their click listener ignores a disabled table.
     *
     * @return true when the route is this window's to change
     */
    public boolean isEditable()
    {
        return !locked;
    }

    /** Held so a Central Station route can gray it. */
    private JButton saveButton;

    /** Held so a Central Station route can keep it: a locked route can still be tested. */
    private JButton testButton;

    /** While ticked, an accessory thrown on the layout adds itself to the command list. */
    private final JCheckBox captureBox = new JCheckBox(I18n.t("route.ui.frameCapture"));

    /**
     * Where a captured accessory goes: the command list, or the conditions.  Asked rather than guessed.  s88 is
     * deliberately absent: a layout with trains on it reports sensors constantly, so feedback would fill the table.
     */
    private final JComboBox<String> captureTarget = new JComboBox<>();

    /** Says which way the joins nest, in words. */
    private final JLabel readsAs = new JLabel(" ");

    /** In red on the conditions' heading line, while there are conditions and Automatically Fire is off. */
    private final JLabel unasked = new JLabel(I18n.t("route.ui.frameConditionsNeedAutomaticFire"));

    /** The row under the conditions (OB-396): Add Condition, the grouping actions, then Undo and Redo (FR-161). */
    private JPanel conditionActions;
    private JButton addConditionButton;
    private JButton groupButton;
    private JButton ungroupButton;
    private JButton splitButton;
    private JButton undoButton;
    private JButton redoButton;

    /** The row under the commands (FR-163): Add Command, then Undo and Redo. */
    private JPanel commandActions;
    private JButton addCommandButton;
    private JButton commandUndoButton;
    private JButton commandRedoButton;

    /** Name, Automatically Fire, S88 and Trigger: the line the window is never narrower than (OB-396). */
    private JPanel topLine;

    /**
     * @param parent the main window, which owns the model and the route list
     * @param routeName the route to edit, or null for a new one
     */
    public RouteEditorWindow(TrainControlUI parent, String routeName)
    {
        this(parent, routeName,
            parent == null || routeName == null ? null : parent.getModel().getRoute(routeName));
    }

    /**
     * The same window, handed the route rather than sent to look it up, so its read-only behavior can be exercised
     * without a running control station.  A null `route` is a new one.
     */
    public RouteEditorWindow(TrainControlUI parent, String routeName, Route route)
    {
        this.parent = parent;
        this.originalName = routeName == null ? "" : routeName;

        // WHAT THE DATABASE SAID WHEN THIS WINDOW OPENED, so Save can tell whether it still says it.
        this.loadedFromDatabase = signatureOf(route);

        // AND WHICH ROUTE IT WAS, which the name alone cannot say once somebody renames it.
        this.loadedId = route == null ? null : route.getId();

        setTitle(routeName == null ? I18n.t("route.ui.frameNewRoute")
            : I18n.f("route.ui.frameEditRoute", routeName));

        // DO_NOTHING, because the close has a question to ask first - see closeIfThrowingNothingAway
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e)
            {
                closeIfThrowingNothingAway();
            }
        });

        TrainControlUI.applyWindowIcon(this);

        // In words, not constants: CLEAR_THEN_OCCUPIED means nothing to somebody who has not read the code.
        for (Route.s88Triggers trigger : Route.s88Triggers.values()) triggerBox.addItem(triggerLabel(trigger));

        setContentPane(build());

        load(route);

        // After load(), which is what discovers whether the route is the station's
        if (locked) becomeReadOnly();

        // What closeIfThrowingNothingAway compares against.
        loadedSignature = stateSignature();

        // Above the main window if it is, as every child window is: capture is ticked here and the switches are thrown
        // there.  Null-checked: test classes build this window with a null parent.
        if (parent != null) setAlwaysOnTop(parent.isAlwaysOnTop());

        pack();

        // No narrower than the top line in full, the Trigger dropdown's longest choice included (OB-396), and no
        // shorter than shows a whole row in each table (MT-869).
        Dimension packed = getSize();
        int width = narrowest();
        int height = tallEnoughForARowInEachTable(width);

        setMinimumSize(new Dimension(width, height));
        setSize(packed.width, Math.max(packed.height, height));
        setLocationRelativeTo(parent);
    }

    /**
     * The least height, from the layout's own minimum, at which the commands' and the conditions' viewports each show
     * a whole row: laid out, measured, and raised by what the shorter one lacks, twice since the two share the extra.
     */
    private int tallEnoughForARowInEachTable(int width)
    {
        int height = getMinimumSize().height;

        for (int pass = 0; pass < 5; pass++)
        {
            setSize(width, height);
            validate();

            int lacks = Math.max(Math.max(0, commands.getRowHeight() - viewportHeight(commands)),
                Math.max(0, conditions.getRowHeight() - viewportHeight(conditions)));

            if (lacks == 0) break;

            height += 2 * lacks;
        }

        return height;
    }

    private static int viewportHeight(JTable table)
    {
        Container port = SwingUtilities.getAncestorOfClass(JViewport.class, table);

        return port == null ? 0 : port.getHeight();
    }

    /**
     * The window's width with the top line side by side at its preferred width, every field grayed or not, and no
     * narrower than the conditions' actions in one row: a FlowLayout would wrap the last of them out of sight.
     */
    private int narrowest()
    {
        Insets frame = getInsets();
        Insets content = ((JPanel) getContentPane()).getInsets();

        int actions = conditionActions.getPreferredSize().width;

        for (Container around = conditionActions.getParent(); around != null && around != getContentPane();
            around = around.getParent())
        {
            actions += around.getInsets().left + around.getInsets().right;
        }

        return Math.max(topLine.getPreferredSize().width, actions) + content.left + content.right
            + frame.left + frame.right;
    }

    /**
     * A section's heading with a notice at the right of its line, and the reading on a line of its own under them
     * (OB-396).  Where the line is too narrow for both, the notice goes under the heading, still at the right.
     */
    private static final class HeadingLine extends JPanel
    {
        private static final int GAP = 12;

        private final Component heading;
        private final Component notice;
        private final Component reading;

        HeadingLine(Component heading, Component notice, Component reading)
        {
            super(null);

            this.heading = heading;
            this.notice = notice;
            this.reading = reading;

            setOpaque(false);
            add(heading);
            add(notice);
            add(reading);
        }

        /** The width it is laid out at, a BorderLayout's NORTH: its holder's inside the holder's insets. */
        private int available()
        {
            Container holder = getParent();

            if (holder == null || holder.getWidth() <= 0) return Integer.MAX_VALUE;

            Insets in = holder.getInsets();

            return holder.getWidth() - in.left - in.right;
        }

        private boolean oneLine(int width)
        {
            return !notice.isVisible()
                || heading.getPreferredSize().width + GAP + notice.getPreferredSize().width <= width;
        }

        /** The height of the heading's line, or of the heading and the notice under it. */
        private int lineHeight(boolean one)
        {
            int noticed = notice.isVisible() ? notice.getPreferredSize().height : 0;

            return one ? Math.max(heading.getPreferredSize().height, noticed)
                : heading.getPreferredSize().height + noticed;
        }

        /** Asked afresh each time: the height follows the width, which a cached size would not. */
        @Override
        public Dimension getPreferredSize()
        {
            Dimension read = reading.isVisible() ? reading.getPreferredSize() : new Dimension();
            int widest = Math.max(heading.getPreferredSize().width, notice.getPreferredSize().width);

            return new Dimension(Math.max(widest, read.width + 2),
                lineHeight(oneLine(available())) + (reading.isVisible() ? read.height + 4 : 0));
        }

        @Override
        public Dimension getMinimumSize()
        {
            return getPreferredSize();
        }

        @Override
        public void doLayout()
        {
            int width = getWidth();
            boolean one = oneLine(width);
            int line = lineHeight(one);
            Dimension head = heading.getPreferredSize();
            Dimension note = notice.getPreferredSize();

            heading.setBounds(0, one ? (line - head.height) / 2 : 0, Math.min(head.width, width), head.height);
            notice.setBounds(Math.max(0, width - note.width), one ? (line - note.height) / 2 : head.height,
                Math.min(note.width, width), note.height);
            reading.setBounds(2, line + 2, Math.max(0, width - 2), reading.getPreferredSize().height);
        }
    }

    /**
     * Fills in a name for a route that does not exist yet.  Not the constructor's routeName: a non-empty originalName
     * makes Save an edit of an existing route, not an add.  The signature is re-taken so that closing straight away
     * still throws nothing away.
     */
    public void proposeName(String name)
    {
        nameField.setText(name);

        loadedSignature = stateSignature();
    }

    private JPanel build()
    {
        JPanel content = new JPanel(new BorderLayout(8, 8));

        // White to the edges, so the panels read as one window.
        content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        topLine = header();

        content.add(topLine, BorderLayout.NORTH);

        JPanel middle = new JPanel(new GridLayout(2, 1, 0, 8)
        {
            /** As a grid up to the packed height; past it the conditions take the extra (FR-152). */
            @Override
            public void layoutContainer(Container parent)
            {
                if (parent.getComponentCount() != 2)
                {
                    super.layoutContainer(parent);

                    return;
                }

                Insets in = parent.getInsets();
                int width = parent.getWidth() - in.left - in.right;
                int height = parent.getHeight() - in.top - in.bottom - getVgap();
                int packed = (preferredLayoutSize(parent).height - in.top - in.bottom - getVgap()) / 2;
                int top = Math.min(packed, height / 2);

                parent.getComponent(0).setBounds(in.left, in.top, width, top);
                parent.getComponent(1).setBounds(in.left, in.top + top + getVgap(), width, height - top);
            }
        });

        middle.setBackground(Color.WHITE);

        JPanel commandSection = section(I18n.t("route.ui.frameCommands"), commands);

        footed(commandSection, commandActions());

        // Below the rows, the commands' menu offers Add Command (FR-162).
        final Component belowCommands = commands.getParent();

        belowCommands.addMouseListener(new PopupMenuTrigger()
        {
            @Override
            protected void showPopup(MouseEvent e)
            {
                offerCommandMenu(SwingUtilities.convertMouseEvent(belowCommands, e, commands));
            }
        });

        captureBox.setToolTipText(I18n.t("route.ui.tooltipCapture"));

        // Not in the tab order (OB-271, from MT-446): clicking one of these mid-typing would take the keyboard, so the next Enter
        // would press it.  Save stays focusable: it is the button Enter should reach.
        captureBox.setFocusable(false);
        captureTarget.setFocusable(false);

        captureTarget.addItem(I18n.t("route.ui.frameCaptureIntoCommands"));
        captureTarget.addItem(I18n.t("route.ui.frameCaptureIntoConditions"));
        captureTarget.setToolTipText(I18n.t("route.ui.tooltipCaptureTarget"));

        buttonsOf(commandSection).add(captureBox);
        buttonsOf(commandSection).add(captureTarget);

        middle.add(commandSection);

        JPanel conditionSection = section(I18n.t("route.ui.frameConditions"), conditions);

        JScrollPane conditionScroll = (JScrollPane) ((BorderLayout) conditionSection.getLayout())
            .getLayoutComponent(BorderLayout.CENTER);

        conditionScroll.setViewportView(conditionArea());
        conditionScroll.setColumnHeaderView(conditions.getTableHeader());

        footed(conditionSection, conditionActions());

        readsAs.setFont(new Font("Segoe UI", 0, 14));
        readsAs.setForeground(new Color(90, 90, 90));

        readsAs.setVerticalAlignment(JLabel.TOP);

        unasked.setFont(new Font("Segoe UI", 0, 14));
        unasked.setForeground(new Color(0xC6, 0x28, 0x28));
        unasked.setIcon(RowIcons.warning(16));
        unasked.setIconTextGap(6);
        unasked.setVisible(false);

        // The selected condition is bold in the reading, so an edit shows where it now sits in the sentence (FR-147).
        conditions.getSelectionModel().addListSelectionListener(e ->
        {
            if (!locked && !e.getValueIsAdjusting()) updateReadsAs();

            if (!e.getValueIsAdjusting()) refreshConditionActions();
        });

        // Answers whether the route would fire right now, which a condition list cannot show.
        testButton = button(I18n.t("route.ui.testCondition"), this::testAgainstTheRailway);

        testButton.setToolTipText(I18n.t("route.ui.tooltipTestConditions"));

        // Out of the tab order with the capture controls above - see the note there (OB-271).
        testButton.setFocusable(false);

        buttonsOf(conditionSection).add(testButton);

        // Where the route is, drawn on the railway: yellow for what it commands, orange for what it checks first.
        highlightButton = button(I18n.t("route.ui.highlightOnDiagram"), this::highlightOnDiagram);

        // As the test button above (OB-271).
        highlightButton.setFocusable(false);

        highlightButton.setToolTipText(
            AutonomyEditorPanel.wrapped(I18n.t("route.ui.tooltipHighlightOnDiagram")));

        buttonsOf(conditionSection).add(highlightButton);

        // Help beside Test: most of it is about the conditions.
        buttonsOf(conditionSection).add(button(I18n.t("ui.help"), this::showHelp));

        // Stacked in the one slot at the bottom: a second component at SOUTH replaces the first, not sits under it.
        JPanel below = new JPanel(new BorderLayout(4, 0));

        below.setBackground(Color.WHITE);

        // The notice on the heading's line, at its right; the reading on a line of its own under them (OB-396).
        Component heading = ((BorderLayout) conditionSection.getLayout()).getLayoutComponent(BorderLayout.NORTH);

        conditionSection.add(new HeadingLine(heading, unasked, readsAs), BorderLayout.NORTH);

        below.add(buttonsOf(conditionSection), BorderLayout.SOUTH);

        conditionSection.add(below, BorderLayout.SOUTH);

        middle.add(conditionSection);

        content.add(middle, BorderLayout.CENTER);

        // Save, then Cancel, at the bottom right (OB-018): a right-aligned FlowLayout lays out left to right, so
        // Cancel, added last, sits in the corner.
        JPanel buttons = new JPanel(new BorderLayout());

        buttons.setBackground(Color.WHITE);

        // No rule above them (MT-108): they sit at the opposite end from the buttons that act on a row.
        buttons.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));

        right.setBackground(Color.WHITE);

        // Save, then Cancel: the Windows order.
        saveButton = button(I18n.t("route.ui.frameSave"), this::onSave);

        right.add(saveButton);

        // Through the question Escape asks, so Cancel does not skip the discard prompt.
        right.add(button(I18n.t("route.ui.frameCancel"), this::closeIfThrowingNothingAway));

        buttons.add(right, BorderLayout.EAST);

        content.add(buttons, BorderLayout.SOUTH);

        // Escape is Cancel; a cell being edited gets its Escape first, as WHEN_IN_FOCUSED_WINDOW is checked last.
        getRootPane().registerKeyboardAction(e -> closeIfThrowingNothingAway(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);

        // Control+Enter is Save (FR-200)
        getRootPane().registerKeyboardAction(e -> saveButton.doClick(0), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,
            java.awt.event.InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);

        return content;
    }

    /** The head both signatures start with: name, sensor, trigger and Automatically Fire. */
    private static StringBuilder head(String name, Object s88, String trigger, boolean enabled)
    {
        return new StringBuilder().append(name).append('\u0001').append(s88).append('\u0001').append(trigger)
            .append('\u0001').append(enabled).append('\u0002');
    }

    /** Everything a route says about itself, as one string, tolerant like `stateSignature`. */
    private static String signatureOf(Route route)
    {
        if (route == null) return null;

        StringBuilder out = head(route.getName(), route.getS88(), String.valueOf(route.getTriggerType()),
            route.isEnabled());

        for (RouteCommand command : route.getRoute())
        {
            out.append(String.valueOf(command)).append('\u0003');
        }

        // Conditions by content: NodeExpression has no toString, and Route.locomotiveRenamed rewrites them in place.
        for (RouteCommand condition
            : NodeExpression.toList(route.getConditions()))
        {
            out.append(String.valueOf(condition)).append('\u0004');
        }

        return out.toString();
    }

    /**
     * Whether the route this window is editing has changed in the database since it opened.  Renamed is not gone:
     * looking up by name alone would offer save as new, leaving a second route with a fresh id that no route tile or
     * autonomy selection follows.
     *
     * @return "gone", "renamed", "changed", or null
     */
    public String howTheRouteMoved()
    {
        if (originalName == null || originalName.isEmpty() || parent == null || parent.getModel() == null) return null;

        Route now = parent.getModel().getRoute(originalName);

        if (now == null) return nameNowHeldById() != null ? "renamed" : "gone";

        // The name may be held by another route now: saving onto it would overwrite a stranger.
        if (loadedId == null || now.getId() != loadedId) return nameNowHeldById() != null ? "renamed" : "gone";

        return signatureOf(now).equals(loadedFromDatabase) ? null : "changed";
    }

    /** Follows Change Route ID, so this window still knows its route (OB-577). */
    public void routeRenumbered(int from, int to)
    {
        if (loadedId != null && loadedId == from) loadedId = to;
    }

    /** Follows a delete, so Save offers a new route rather than the one that takes the id next (OB-580). */
    public void routeDeleted(int id)
    {
        if (loadedId != null && loadedId == id) loadedId = null;
    }

    /**
     * Which name a save onto a renamed route should use.  The name field still holds the opening name unless the
     * operator typed in it; passing that would rename the route back over somebody else's rename.
     */
    public String nameToSaveAs(String typed, String nowCalled)
    {
        if (nowCalled == null) return typed;

        return typed != null && typed.equals(originalName) ? nowCalled : typed;
    }

    /**
     * What the route this window opened on is called now, or null if no route carries that id (found by walking the
     * list; the view interface has no lookup by id).
     */
    public String nameNowHeldById()
    {
        if (loadedId == null || parent == null || parent.getModel() == null) return null;

        for (String name : parent.getModel().getRouteList())
        {
            Route candidate = parent.getModel().getRoute(name);

            if (candidate != null && candidate.getId() == loadedId) return candidate.getName();
        }

        return null;
    }

    /**
     * Whether closing this window now would throw away work: the question `closeIfThrowingNothingAway` asks, without
     * a dialog.  Compared against what was loaded, not a flag, since six paths change things here.
     */
    public boolean hasUnsavedWork()
    {
        return !locked && !stateSignature().equals(loadedSignature);
    }

    /** What a test answers the discard question with, or null to ask the operator (the dialog is modal). */
    public static Boolean discardAnswerForTest;

    /**
     * Asked by the application's exit, which is a door out of this window too (OB-070).  Answering No leaves the
     * application open.
     */
    public boolean maySettleBeforeExit()
    {
        commitOpenEdits();

        if (!hasUnsavedWork()) return true;

        // Out of the taskbar before it asks (MT-703): toFront does not restore a minimized window.
        if ((getExtendedState() & Frame.ICONIFIED) != 0)
        {
            setExtendedState(getExtendedState() & ~Frame.ICONIFIED);
        }

        toFront();

        if (discardAnswerForTest != null) return discardAnswerForTest;

        return JOptionPane.showOptionDialog(this,
            I18n.t("route.ui.confirmDiscardChanges"),
            I18n.t("route.ui.titleDiscardChanges"),
            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
            TrainControlUI.YES_NO_OPTS, TrainControlUI.YES_NO_OPTS[1]) == 0;
    }
    /** Ends a cell edit in either table as Enter would, so what it shows is in the route. */
    private void commitOpenEdits()
    {
        if (conditions.isEditing()) conditions.getCellEditor().stopCellEditing();
        if (commands.isEditing()) commands.getCellEditor().stopCellEditing();
    }

    /**
     * Closes, asking first only if there is something to lose, compared against what was loaded rather than a flag:
     * a flag must be set by every path that changes anything, and a prompt that does not appear teaches that closing
     * is safe.
     */
    private void closeIfThrowingNothingAway()
    {
        // A value typed into a cell and not yet committed is work too
        commitOpenEdits();

        if (!hasUnsavedWork())
        {
            dispose();
            return;
        }

        int answer = JOptionPane.showOptionDialog(this,
            I18n.t("route.ui.confirmDiscardChanges"),
            I18n.t("route.ui.titleDiscardChanges"),
            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
            TrainControlUI.YES_NO_OPTS, TrainControlUI.YES_NO_OPTS[1]);

        if (answer == 0) dispose();
    }

    /**
     * Everything the window is currently saying, as one string.  Tolerant: it is compared, never parsed, so a
     * half-typed row still contributes its text.
     */
    private String stateSignature()
    {
        StringBuilder out = head(nameField.getText(), s88Field.getText(), String.valueOf(triggerBox.getSelectedItem()),
            enabledBox.isSelected());

        for (Entry entry : commands.rows)
        {
            if (entry.isEditable())
            {
                CommandRow row = entry.getRow();

                out.append(row.getKind()).append(',')
                   .append(row.getTarget()).append(',')
                   .append(row.getSetting()).append(',')
                   .append(row.getProtocol()).append(',')
                   .append(row.getDelay());
            }
            else
            {
                out.append(entry.toCommand().toLine(null));
            }

            out.append('\u0002');
        }

        out.append('\u0003');

        for (ConditionOutline.Row row : conditions.rows)
        {
            out.append(row.getDepth()).append(',');

            if (row.isJoiner()) out.append(row.getJoiner());
            else out.append(row.getCommand() == null ? "" : row.getCommand().toLine(null));

            out.append('\u0002');
        }

        return out.toString();
    }

    /** What the window said when it finished loading, for closeIfThrowingNothingAway to compare with. */
    private String loadedSignature = "";

    /**
     * Whether any route in the database was imported from the Central Station.  Without one, a new route's id cannot
     * collide with the station's, which is all the sync after a save checks.
     */
    private boolean anyRouteCameFromTheStation()
    {
        for (String name : parent.getModel().getRouteList())
        {
            Route route = parent.getModel().getRoute(name);

            if (route instanceof MarklinRoute
                && ((MarklinRoute) route).isLocked())
            {
                return true;
            }
        }

        return false;
    }

    /**
     * Shows the sensor and the trigger only when the route fires by itself.
     */
    private void showSensorIfAutomatic()
    {
        boolean automatic = enabledBox.isSelected();

        // Grayed, not hidden: hiding made the window rearrange itself as the tick was pressed.
        sensorLabel.setEnabled(automatic);
        s88Field.setEnabled(automatic);
        triggerLabelText.setEnabled(automatic);
        triggerBox.setEnabled(automatic);

        sensorLabel.setForeground(automatic ? HEADING_BLUE : Color.GRAY);
        triggerLabelText.setForeground(automatic ? HEADING_BLUE : Color.GRAY);
    }

    /** What a trigger means, in words. */
    private static String triggerLabel(Route.s88Triggers trigger)
    {
        return trigger == Route.s88Triggers.OCCUPIED_THEN_CLEAR
            ? I18n.t("route.ui.triggerLeaves") : I18n.t("route.ui.triggerArrives");
    }

    /**
     * The trigger behind a line of words, matched against the labels so the two directions cannot disagree; falls
     * back to the arrival trigger, which every older route had.
     */
    private static Route.s88Triggers triggerFor(String label)
    {
        return I18n.t("route.ui.triggerLeaves").equals(label)
            ? Route.s88Triggers.OCCUPIED_THEN_CLEAR : Route.s88Triggers.CLEAR_THEN_OCCUPIED;
    }

    private JPanel header()
    {
        // No leading gap: FlowLayout puts its hgap before the first component too, so struts separate the fields.
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));

        row.setBackground(Color.WHITE);

        row.add(label(I18n.t("route.ui.frameName")));
        row.add(Box.createHorizontalStrut(8));
        row.add(nameField);
        row.add(Box.createHorizontalStrut(8));

        // The tick first, and the sensor only when ticked: a sensor box beside an unticked box asks a question with
        // no bearing yet.
        // Out of the tab order, as Capture is: clicked, not typed into
        enabledBox.setFocusable(false);

        row.add(enabledBox);
        row.add(Box.createHorizontalStrut(8));

        row.add(sensorLabel);
        row.add(Box.createHorizontalStrut(8));
        row.add(s88Field);
        row.add(Box.createHorizontalStrut(8));
        row.add(triggerLabelText);
        row.add(Box.createHorizontalStrut(8));
        row.add(triggerBox);

        enabledBox.addActionListener(e -> showSensorIfAutomatic());

        // AND THE CONDITIONS SAY WHETHER THEY ARE ASKED AT ALL
        enabledBox.addActionListener(e -> updateReadsAs());

        showSensorIfAutomatic();

        return row;
    }

    /**
     * A titled table with the buttons that act on it.
     */
    private JPanel section(String title, JTable table)
    {
        JPanel panel = new JPanel(new BorderLayout(4, 4));

        // A panel with a line round it, like the rest of the application (docs/UI-standards.md).
        panel.setBackground(Color.WHITE);
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(204, 204, 204), 1),
            BorderFactory.createEmptyBorder(6, 8, 8, 8)));

        // A heading, not a nested frame: styled as GraphEdgeEdit's, indented like the panel's contents.
        JLabel heading = new JLabel(title);

        heading.setFont(new Font("Segoe UI Semibold", 0, 13));
        heading.setForeground(HEADING_BLUE);
        heading.setBorder(BorderFactory.createEmptyBorder(2, 0, 4, 0));

        panel.add(heading, BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(640, 180));

        // White, with a single line round it (docs/UI-standards.md).
        table.setBackground(Color.WHITE);
        scroll.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204), 1));

        panel.add(scroll, BorderLayout.CENTER);

        // The section's own controls, under its frame: the table's actions are in `footed`'s row, inside it.
        JPanel below = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));

        below.setOpaque(false);
        below.setBackground(Color.WHITE);

        panel.add(below, BorderLayout.SOUTH);

        return panel;
    }

    /**
     * The conditions' white area (OB-396): the table, and white to the bottom, where a press selects nothing and a
     * right-click offers Add Condition.
     */
    private JPanel conditionArea()
    {
        final JPanel area = new ScrollingArea();

        area.setBackground(Color.WHITE);

        area.add(conditions, BorderLayout.NORTH);

        area.addMouseListener(OnMouse.pressed(e ->
        {
            if (conditions.isEditing()) conditions.getCellEditor().stopCellEditing();

            conditions.clearSelection();
        }));

        area.addMouseListener(new PopupMenuTrigger()
        {
            @Override
            protected void showPopup(MouseEvent e)
            {
                offerConditionMenu(SwingUtilities.convertMouseEvent(area, e, conditions));
            }
        });

        return area;
    }

    /** As wide as the scroll pane, and as tall as it where the conditions are fewer. */
    private static final class ScrollingArea extends JPanel implements javax.swing.Scrollable
    {
        ScrollingArea()
        {
            super(new BorderLayout());
        }

        @Override
        public Dimension getPreferredScrollableViewportSize()
        {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
        {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
        {
            return Math.max(24, (orientation == javax.swing.SwingConstants.VERTICAL ? visible.height : visible.width) - 24);
        }

        @Override
        public boolean getScrollableTracksViewportWidth()
        {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight()
        {
            return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
        }
    }

    /**
     * Add Condition, a divider, Group Selected, Ungroup and Split Here (OB-396), a divider, Undo and Redo (FR-161), flat
     * as the table is, so they do not read as the buttons under the section.
     */
    private JPanel conditionActions()
    {
        Color gray = new Color(175, 175, 175);

        addConditionButton = flatButton("route.ui.menuAddCondition", RowIcons.plus(16), RowIcons.plus(16, gray),
            "route.ui.tooltipAddCondition", () -> addTo(conditions));

        groupButton = flatButton("route.ui.menuGroupSelected", RowIcons.group(16), RowIcons.group(16, gray),
            "route.ui.tooltipGroupSelected", conditions::groupSelected);

        ungroupButton = flatButton("route.ui.menuUngroup", RowIcons.ungroup(16), RowIcons.ungroup(16, gray),
            "route.ui.tooltipUngroup", conditions::ungroupSelected);

        splitButton = flatButton("route.ui.menuSplitHere", RowIcons.split(16), RowIcons.split(16, gray),
            "route.ui.tooltipSplitHere", conditions::splitHere);

        undoButton = undoOrRedo(true, "route.ui.tooltipUndo", conditions);
        redoButton = undoOrRedo(false, "route.ui.tooltipRedo", conditions);

        conditionActions = actionRow(new JButton[]{addConditionButton},
            new JButton[]{groupButton, ungroupButton, splitButton}, new JButton[]{undoButton, redoButton});

        refreshConditionActions();

        return conditionActions;
    }

    /** One table's Undo (true) or Redo button (FR-161, FR-163), its tooltip naming what Undo takes back. */
    private JButton undoOrRedo(boolean undo, String tip, HandledTable table)
    {
        Color ink = new Color(110, 110, 110);
        Color gray = new Color(175, 175, 175);

        return flatButton(undo ? "route.ui.menuUndo" : "route.ui.menuRedo",
            undo ? RowIcons.undo(16, ink) : RowIcons.redo(16, ink),
            undo ? RowIcons.undo(16, gray) : RowIcons.redo(16, gray), tip, undo ? table::undo : table::redo);
    }

    /** Add Command, a divider, Undo and Redo (FR-163): the commands' row, as the conditions' is. */
    private JPanel commandActions()
    {
        addCommandButton = flatButton("route.ui.menuAddCommand", RowIcons.plus(16),
            RowIcons.plus(16, new Color(175, 175, 175)), "route.ui.tooltipAddCommand", () -> addTo(commands));

        commandUndoButton = undoOrRedo(true, "route.ui.tooltipUndoCommands", commands);
        commandRedoButton = undoOrRedo(false, "route.ui.tooltipRedo", commands);

        commandActions = actionRow(new JButton[]{addCommandButton}, new JButton[]{commandUndoButton, commandRedoButton});

        refreshCommandActions();

        return commandActions;
    }

    void refreshCommandActions()
    {
        if (addCommandButton == null) return;

        refreshActions(commandActions, !locked, addCommandButton, commandUndoButton, commandRedoButton, commands);
    }

    /** A table's flat actions (OB-396, FR-163): each group of buttons, a divider between groups. */
    private static JPanel actionRow(JButton[]... groups)
    {
        JPanel out = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2));

        out.setOpaque(false);

        for (JButton[] group : groups)
        {
            if (out.getComponentCount() > 0) out.add(divider());

            for (JButton each : group) out.add(each);
        }

        return out;
    }

    /**
     * A row of actions at the foot of a section's frame, inside its border, under the table: it stays put as rows come
     * and go, and in sight when they scroll.
     */
    private static void footed(JPanel section, JPanel foot)
    {
        JScrollPane scroll = (JScrollPane) ((BorderLayout) section.getLayout()).getLayoutComponent(BorderLayout.CENTER);
        JPanel framed = new JPanel(new BorderLayout());

        framed.setBorder(scroll.getBorder());
        scroll.setBorder(BorderFactory.createEmptyBorder());
        foot.setOpaque(true);
        foot.setBackground(Color.WHITE);
        foot.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xE0, 0xE0, 0xE0)));

        framed.add(scroll, BorderLayout.CENTER);
        framed.add(foot, BorderLayout.SOUTH);
        section.add(framed, BorderLayout.CENTER);
    }

    /** Hides a table's actions where its rows cannot change, and grays Add, Undo and Redo as they apply. */
    private static void refreshActions(JPanel row, boolean editable, JButton add, JButton undo, JButton redo,
        HandledTable table)
    {
        row.setVisible(editable);
        add.setEnabled(editable);
        undo.setEnabled(table.canUndo());
        redo.setEnabled(table.canRedo());
    }

    /** A thin upright line between the condition row's kinds of action. */
    private static JPanel divider()
    {
        JPanel out = new JPanel();

        out.setBackground(new Color(0xE0, 0xE0, 0xE0));
        out.setPreferredSize(new Dimension(1, 18));

        return out;
    }

    /** A toolbar button: no border until hovered (FlatLaf's toolBarButton), out of the tab order. */
    private JButton flatButton(String key, Icon icon, Icon grayed, String tip,
        final Runnable action)
    {
        JButton out = new JButton(I18n.t(key), icon);

        out.setDisabledIcon(grayed);
        out.putClientProperty("JButton.buttonType", "toolBarButton");
        out.setFont(new Font("Segoe UI", 0, 13));
        out.setFocusable(false);
        out.setToolTipText(I18n.t(tip));

        out.addActionListener(e ->
        {
            commitOpenEdits();

            action.run();
        });

        return out;
    }

    /** Grays what does not apply to the selection, and hides the row on a route that cannot be changed. */
    void refreshConditionActions()
    {
        if (addConditionButton == null) return;

        refreshActions(conditionActions, !locked && conditionsEditable, addConditionButton, undoButton, redoButton,
            conditions);
        groupButton.setEnabled(conditions.canGroupSelected());
        ungroupButton.setEnabled(conditions.canUngroupSelected());
        splitButton.setEnabled(conditions.canSplitHere());
    }

    /** A cell editor that will only accept digits, refused as typed rather than at Save. */
    static TableCellEditor digitsOnly()
    {
        return new DefaultCellEditor(AutonomyEditorPanel.digitsOnlyField(null, 0, 0));
    }

    /** A cell editor offering exactly these values. */
    static TableCellEditor chooseFrom(String[] values)
    {
        JComboBox<String> box = new JComboBox<>();

        for (String value : values) box.addItem(value);

        return new DefaultCellEditor(box);
    }

    /** A cell editor offering setting words: each is shown in the user's language and committed as the stored word. */
    static TableCellEditor chooseSetting(String[] words)
    {
        JComboBox<String> box = new JComboBox<>();

        for (String word : words) box.addItem(word);

        box.setRenderer(new javax.swing.DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                int index, boolean selected, boolean focused)
            {
                return super.getListCellRendererComponent(list,
                    value instanceof String ? settingLabel((String) value) : value, index, selected, focused);
            }
        });

        return new DefaultCellEditor(box);
    }

    /** The setting words a route stores, each with a `route.ui.setting.<word>` text in every bundle. */
    private static final Set<String> SETTING_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
        "straight", "turn", "green", "red", "on", "off", "forward", "backward", "left", "right"));

    /**
     * A stored setting word as the user reads it.
     *
     * @param word the stored word
     * @return its text in the user's language, or the word itself when it is not a setting word (a number, a name)
     */
    static String settingLabel(String word)
    {
        return word != null && SETTING_WORDS.contains(word) ? I18n.t("route.ui.setting." + word) : word;
    }

    /**
     * The names to offer in a locomotive or route cell: the database's, and the name already in the cell.  A combo
     * box handed a value it lacks keeps whatever was selected, so a route naming a since-deleted locomotive would be
     * rewritten to the first name by a click, and the Save gate would be satisfied.
     */
    static String[] withTheCellsOwn(List<String> names, String has)
    {
        List<String> out = names == null ? new ArrayList<>() : new ArrayList<>(names);

        // As it stands, spaces and all: a trimmed offer is not the value the combo box was handed.
        if (has != null && !has.trim().isEmpty() && !out.contains(has)) out.add(has);

        return out.toArray(new String[0]);
    }

    /** The number half of a function's setting, which is stored as "3:on". */
    static String functionNumberOf(String setting)
    {
        if (setting == null) return "";

        int colon = setting.indexOf(':');

        return colon < 0 ? setting : setting.substring(0, colon);
    }

    /** The on-or-off half.  Defaults to off: a function command with no state is not a command. */
    static String functionStateOf(String setting)
    {
        if (setting == null) return "off";

        int colon = setting.indexOf(':');

        if (colon < 0 || colon + 1 >= setting.length()) return "off";

        return setting.substring(colon + 1).trim();
    }

    /** What a kind's label leaves unsaid, in the dropdown and on its row (FR-264), or null. */
    static String kindTip(Object label)
    {
        return CommandRow.labelFor(CommandRow.Kind.LOCOMOTIVE_REVERSE).equals(label)
            ? I18n.t("route.tipReverseDirection") : null;
    }

    /** The closed set of words a kind's setting may take, or null when it takes a number or a name. */
    String[] settingWords(CommandRow row)
    {
        switch (row.getKind())
        {
            // The kind says which pair: a signal is not offered "turn" and "straight".
            case ACCESSORY: return new String[]{"straight", "turn"};
            case SIGNAL: return new String[]{"green", "red"};

            // Left, straight, right, as on the diagram; the commands each becomes are ThreeWaySwitch's business alone.
            case THREE_WAY: return ThreeWaySwitch.words();

            case FEEDBACK: return new String[]{"off", "on"};
            case LOCOMOTIVE_DIRECTION: return new String[]{"forward", "backward"};

            case FUNCTION: return new String[]{"off", "on"};
            default: return null;
        }
    }

    /**
     * Which of Switch and Signal the layout says is at an address.
     *
     * @param target the address as typed
     * @param protocol the row's decoder type, or null for the default
     * @param unchanged what to answer when the layout has never heard of that address
     * @return the kind
     */
    CommandRow.Kind kindAtAddress(String target, Accessory.accessoryDecoderType protocol,
        CommandRow.Kind unchanged)
    {
        if (parent == null || parent.getModel() == null) return unchanged;

        try
        {
            Accessory accessory = parent.getModel().getAccessoryByAddressIfPresent(
                Integer.parseInt(target.trim()),
                protocol == null ? Accessory.DEFAULT_IMPLICIT_PROTOCOL : protocol);

            if (accessory == null) return unchanged;

            return accessory.isSignal() ? CommandRow.Kind.SIGNAL : CommandRow.Kind.ACCESSORY;
        }
        catch (NumberFormatException e)
        {
            // A row with nothing in its address column yet
            return unchanged;
        }
    }

    /**
     * A stored command as a row, with an accessory named as whatever is at that address: a route file records one
     * accessory command for switch and signal, so of() can only answer ACCESSORY.
     */
    CommandRow asShown(CommandRow row)
    {
        // THREE_WAY as well as ACCESSORY (MT-005): a three-way row given a signal's address would stay a pair of
        // commands aimed at something with no pair.  The reverse is impossible: the model has no isThreeWay, so an
        // ACCESSORY row becomes THREE_WAY only by being chosen.
        if (row == null
            || (row.getKind() != CommandRow.Kind.ACCESSORY
                && row.getKind() != CommandRow.Kind.THREE_WAY)) return row;

        if (kindAtAddress(row.getTarget(), row.getProtocol(), row.getKind())
            != CommandRow.Kind.SIGNAL)
        {
            return row;
        }

        // And the setting with it: a signal row still carrying "turn" would hold a value its dropdown lacks, which one
        // click in and out commits as the first entry.
        String said = row.getSetting();

        if ("turn".equalsIgnoreCase(said)) said = "red";
        else if ("straight".equalsIgnoreCase(said)) said = "green";
        else if (!"red".equalsIgnoreCase(said) && !"green".equalsIgnoreCase(said))
        {
        // Any word a THREE_WAY row can carry becomes red (MT-089: a combo lacking its value commits its first entry);
        // red because a wrong guess that stops a train cannot cause a collision.
            said = "red";
        }

        return new CommandRow(CommandRow.Kind.SIGNAL, row.getTarget(), said,
            row.getProtocol(), row.getDelay());
    }

    /**
     * The row of buttons under a section's table, asked of the layout rather than counted by index, which breaks when
     * a heading is added above the table.
     */
    private static JPanel buttonsOf(JPanel section)
    {
        return (JPanel) ((BorderLayout) section.getLayout())
            .getLayoutComponent(BorderLayout.SOUTH);
    }

    /** A label naming something the reader has to fill in: Segoe UI Semibold 13, black. */
    private static JLabel label(String text)
    {
        JLabel out = new JLabel(text);

        // The small labels beside a field are plain 14 in the heading blue, so they do not compete with headings.
        out.setFont(new Font("Segoe UI", 0, 14));
        out.setForeground(HEADING_BLUE);

        return out;
    }

    /** The blue this application uses for headings and for the labels beside fields. */
    private static final Color HEADING_BLUE = new Color(0, 0, 155);

    /** For a line that says something the rest of its level does not agree with. */
    static final Color WRONG = new Color(190, 30, 30);

    /** Says how the two halves of this window fit together. */
    private void showHelp()
    {
        JOptionPane.showMessageDialog(this, DetailsArea.scrolling(I18n.t("route.ui.frameHelp"), 20),
            I18n.t("ui.help"), JOptionPane.INFORMATION_MESSAGE);
    }

    private JButton button(String text, Runnable action)
    {
        JButton button = new JButton(text);

        // Segoe UI Bold 12, as every other button in this application is
        button.setFont(new Font("Segoe UI", 1, 12));
        button.addActionListener(e -> action.run());

        return button;
    }

    /** Fills the frame from a route, or leaves it empty for a new one. */
    private void load(Route route)
    {
        if (route == null)
        {
            enabledBox.setSelected(false);
            s88Field.setText("0");
            updateReadsAs();
            return;
        }

        nameField.setText(route.getName());
        s88Field.setText(String.valueOf(route.getS88()));
        triggerBox.setSelectedItem(triggerLabel(route.getTriggerType()));
        enabledBox.setSelected(route.isEnabled());

        // setSelected fires no ActionEvent, so an existing automatic route would otherwise open with its sensor dead.
        showSensorIfAutomatic();

        List<RouteCommand> stored = route.getRoute();

        for (int at = 0; at < stored.size(); at++)
        {
            // Two lines that are one point come in as one row: read, and only when the pair matches a shape exactly,
            // since a guess would write a different pair back.
            ThreeWaySwitch point = ThreeWaySwitch.read(stored, at);

            if (point != null)
            {
                commands.rows.add(Entry.of(new CommandRow(CommandRow.Kind.THREE_WAY,
                    String.valueOf(point.getAddress()),
                    ThreeWaySwitch.wordFor(point.getPosition()),
                    point.getProtocol(), point.getSettle())));

                at++;

                continue;
            }

            // A kind with no controls becomes a read-only row, not a remembered index: deleting an earlier row would
            // move the editable rows under an index.  One list, one order.
            Entry loaded = Entry.of(stored.get(at));

            commands.rows.add(loaded.isEditable()
                ? Entry.of(asShown(loaded.getRow())) : loaded);
        }

        locked = route.isLocked();

        conditionsAsFound = route.getConditions();

        // The condition as an outline: one row per term, indented where it was bracketed.
        {
            conditions.rows.addAll(ConditionOutline.of(conditionsAsFound));
        }

        conditions.forget();
        commands.forget();

        commands.fireTableDataChanged();
        conditions.fireTableDataChanged();
        updateReadsAs();
    }

    /** How many commands the list holds, so a test can see that a capture arrived. */
    public int commandCount()
    {
        return commands.rows.size();
    }

    /**
     * The commands this route would be saved as, in order.
     *
     * The order IS the route, so this is the one thing about the editor most worth being able to look
     * at directly: kept commands and edited rows come out interleaved exactly as the table shows them.
     *
     * @throws IllegalArgumentException when a row cannot be made into a command
     */
    public List<RouteCommand> commandsAsSaved()
    {
        List<RouteCommand> built = new LinkedList<>();

        for (int at = 0; at < commands.rows.size(); at++)
        {
            try
            {
                built.addAll(commands.rows.get(at).toCommands(
                    Accessory.DEFAULT_IMPLICIT_PROTOCOL));
            }
            catch (IllegalArgumentException e)
            {
                // Which row, not just what is wrong with it: a long route has to be hunted through.
                throw new IllegalArgumentException(
                    I18n.f("route.ui.frameRowNumberIsWrong", String.valueOf(at + 1),
                        String.valueOf(e.getMessage())));
            }
        }

        return built;
    }

    /**
     * Removes one command, which is what the minus button does to the selected row.
     */
    public void removeCommandAt(int index)
    {
        commands.removeAt(index);
    }

    /** Whether a thrown accessory should write itself into the command list. */
    public boolean isCapturing()
    {
        return captureBox.isSelected();
    }

    /**
     * Adds a command that was captured from the layout: the accessory's own setting line, parsed as the old editor
     * parsed it.  A line this frame has no controls for is kept rather than dropped.
     */
    public void appendCommand(String command)
    {
        // Capture is grayed on a locked route, but this is a public way into the list, and the rule belongs with it.
        if (locked) return;

        if (command == null || command.trim().isEmpty()) return;

        // A cell being typed into keeps its own row when the capture adds one
        commitOpenEdits();

        RouteCommand parsed;

        try
        {
            parsed = RouteCommand.fromLine(command, false);
        }
        catch (Exception e)
        {
            // A line that will not parse is not worth interrupting a capture for: noted at debug level only
            java.util.logging.Logger.getLogger(RouteEditorWindow.class.getName()).fine(e.getMessage());

            return;
        }

        if (parsed == null) return;

        if (capturingIntoConditions())
        {
            // Only into a condition list rows can express.  A bracketed expression is kept exactly
            // as found and its table is read-only, so appending to it would be building something
            // that Save is going to throw away.
            if (!conditionsEditable) return;

            // Joined by the word of the last condition's level, as Add Condition joins one
            conditions.append(parsed);

            conditions.fireTableDataChanged();

            updateReadsAs();

            return;
        }

        Entry added = Entry.of(parsed);

        added.capturedAs = parsed.toLine(null).trim();

        // The same accessory thrown twice leaves ONE row, with the value it ended on (a turnout thrown the wrong
        // way and back), by RouteCapture's rule.  Only captured rows settle: a row the user made stays (OB-529).
        commands.rows.removeIf(earlier -> earlier.capturedAs != null && !org.traincontrol.base.RouteCapture
            .filterConfigCommands(earlier.capturedAs + "\n" + added.capturedAs).contains("\n"));

        commands.place(commands.rows.size(), added, false);
    }

    /**
     * Whether captures are going into the conditions rather than the commands.
     */
    public boolean capturingIntoConditions()
    {
        return captureTarget.getSelectedIndex() == 1;
    }

    /**
     * Sends captures to the conditions or to the commands, for a test that cannot click.
     */
    public void setCapturingIntoConditions(boolean intoConditions)
    {
        captureTarget.setSelectedIndex(intoConditions ? 1 : 0);
    }

    /** Puts text in the sensor field, for a test about what the editor accepts (OB-178). */
    public void setS88TextForTest(String text)
    {
        s88Field.setText(text);
    }

    /**
     * Whether auto-fire is ticked, for the same test - ticked as a click ticks it, so what listens to the box hears it.
     */
    public void setAutoFireForTest(boolean on)
    {
        if (enabledBox.isSelected() != on) enabledBox.doClick();
    }

    /** Everything this editor would refuse to save, as message keys resolved to text (OB-178). */
    public List<String> problemsForTest()
    {
        return everythingWrong();
    }
    /**
     * Sets a cell of the command table, as typing in it would.  These setters go through the table model, where what
     * a row keeps when its kind changes is decided.
     */
    public void setCommandKindForTest(int row, CommandRow.Kind kind)
    {
        commands.getModel().setValueAt(CommandRow.labelFor(kind), row, CommandTable.KIND);
    }

    public void setCommandTargetForTest(int row, String target)
    {
        commands.getModel().setValueAt(target, row, CommandTable.TARGET);
    }

    public void setCommandSettingForTest(int row, String setting)
    {
        commands.getModel().setValueAt(setting, row, CommandTable.SETTING);
    }

    /**
     * The function NUMBER of a row, its own column (MT-464): `setCommandSettingForTest` reaches only the on-or-off
     * half.
     */
    public void setCommandFunctionNumberForTest(int row, String number)
    {
        commands.getModel().setValueAt(number, row, CommandTable.NUMBER);
    }

    /**
     * @param row which row
     * @return what that row of the command table holds, or null where it is a kept command
     */
    public CommandRow commandRowForTest(int row)
    {
        return commands.rows.get(row).getRow();
    }

    /**
     * @return how many rows the command table holds
     */
    public int commandRowCountForTest()
    {
        return commands.rows.size();
    }

    /**
     * The marks at the end of a command row, driven the way a click drives them (MT-029); MOVE_UP and MOVE_DOWN move
     * the one row, as the menu's Move Up and Move Down do (FR-162).
     */
    public void clickCommandMarkForTest(int row, String mark)
    {
        if (MOVE_UP.equals(mark)) moveRow(commands, row, -1);
        else if (MOVE_DOWN.equals(mark)) moveRow(commands, row, 1);
        else if (DELETE_ROW.equals(mark)) deleteRow(commands, row);
        else if (COPY_ROW.equals(mark)) duplicateRow(commands, row);
        else throw new IllegalArgumentException("no such mark: " + mark);
    }

    /**
     * For tests: the condition outline as the table holds it.
     *
     * @return the live list, so a caller can read what an edit left behind
     */
    public List<ConditionOutline.Row> conditionRowsForTest()
    {
        return conditions.rows;
    }

    /**
     * For tests: put an outline into the condition table, as loading a route does.
     *
     * @param rows the outline
     */
    public void setConditionRowsForTest(List<ConditionOutline.Row> rows)
    {
        conditions.rows.clear();
        conditions.rows.addAll(rows);
        conditions.forget();
        conditions.fireTableDataChanged();
    }

    /**
     * For tests: delete one condition row, as the trash does on a line outside a selection.
     *
     * @param row which row
     */
    public void deleteConditionForTest(int row)
    {
        conditions.removeAt(row);
    }

    /**
     * The "Reads as" line exactly as the label holds it, markup included - for tests.
     *
     * @return the label's text
     */
    public String readsAsForTest()
    {
        return readsAs.getText();
    }

    /**
     * For tests: choose a kind in a condition's Kind cell, as closing its drop-down does (through the model).
     *
     * @param line which outline row
     * @param kind what was chosen
     */
    public void setConditionKindForTest(int line, CommandRow.Kind kind)
    {
        conditions.getModel().setValueAt(CommandRow.labelFor(kind), conditions.lineOf(line), ConditionTable.KIND);
    }

    /** For tests: adds an empty command row, the way Add Command does. */
    public void addCommandRowForTest()
    {
        commands.addRow();
    }

    /**
     * For tests: leaves no row selected, since a selected row wears the look-and-feel's colors, not the table's ink.
     */
    public void clearCommandSelectionForTest()
    {
        commands.clearSelection();
    }

    /**
     * For tests: a command row's cell as the table paints it, color and tooltip included (OB-246).  Through the
     * renderer, since the claim is what the user sees.
     *
     * @param row which row
     * @param column which column
     * @return the rendered component
     */
    public Component commandCellForTest(int row, int column)
    {
        return commands.prepareRenderer(commands.getCellRenderer(row, column), row, column);
    }

    /** @return the ink a row Save would refuse is drawn in */
    public static Color refusedInkForTest()
    {
        return WRONG;
    }

    /**
     * For tests: a condition's Kind cell as the table paints it, icon and tooltip included; for a joining word, the
     * caption of its group, where the word is shown (OB-396).
     *
     * @param line which outline row
     * @return the rendered label
     */
    public JLabel conditionCellForTest(int line)
    {
        return conditionCellForTest(line, ConditionTable.KIND);
    }

    /**
     * For tests: any cell of a condition as the table paints it, tooltip included (FR-141); for a joining word, its
     * group's caption whatever the column.
     *
     * @param line which outline row
     * @param column which column: handle 0, Kind 1, Name/Address 2, Setting 3, Protocol 4, trash 5, copy 6
     * @return the rendered label
     */
    public JLabel conditionCellForTest(int line, int column)
    {
        int shown = conditions.lineOf(line);

        if (shown < 0) return conditions.captionOf(line);

        return (JLabel) conditions.prepareRenderer(conditions.getCellRenderer(shown, column), shown, column);
    }

    /** The color "Reads as" gives on, straight and green - the settings that let a train go. */
    public static final String READS_GO_COLOUR = "#1a7f37";

    /** The color "Reads as" gives off, turn and red. */
    public static final String READS_STOP_COLOUR = "#c62828";

    /** The marks, so a test names them the way the table does */
    public static String markMoveUp() { return MOVE_UP; }

    /** @return the move-down mark */
    public static String markMoveDown() { return MOVE_DOWN; }

    /** @return the delete mark */
    public static String markDelete() { return DELETE_ROW; }

    /** @return the duplicate mark */
    public static String markCopy() { return COPY_ROW; }

    /** Whether the command list offers Add Command: showing and able to be pressed. */
    public boolean offersToAddCommands()
    {
        return offers(commandActions, addCommandButton);
    }

    /** The same question of the condition list: whether its Add Condition is showing and can be pressed. */
    public boolean offersToAddConditions()
    {
        return offers(conditionActions, addConditionButton);
    }

    private static boolean offers(JPanel row, JButton add)
    {
        return row != null && row.isVisible() && add.isEnabled();
    }

    /** How many conditions the list holds, so a test can see that a capture arrived. */
    public int conditionCount()
    {
        // Conditions, not lines: the outline holds the joining words as lines of their own.
        int out = 0;

        for (ConditionOutline.Row row : conditions.rows)
        {
            if (!row.isJoiner()) out++;
        }

        return out;
    }

    /**
     * Writes out how the joins nest, in words, which a flat list cannot show: "a AND b OR c" is AND(a, OR(b, c)).
     */
    void updateReadsAs()
    {
        readsAs.setText(readingOfTheConditions());

        // Shown for one condition or more; with none, the table sits right under the heading
        boolean reading = !conditionsEditable || conditionCount() > 0;

        if (readsAs.isVisible() != reading)
        {
            readsAs.setVisible(reading);

            if (readsAs.getParent() != null) readsAs.getParent().revalidate();
        }

        // Checked only when the route fires itself; a route run by hand ignores its conditions.
        unasked.setVisible(!enabledBox.isSelected()
            && (conditionsEditable ? conditionCount() > 0 : conditionsAsFound != null));
    }

    /** Whether the conditions' warning is showing: there are conditions and Automatically Fire is off. */
    public boolean warnsTheConditionsAreUnaskedForTest()
    {
        return unasked.isVisible() && unasked.getText().equals(I18n.t("route.ui.frameConditionsNeedAutomaticFire"));
    }

    /** How the conditions read, in words, as `updateReadsAs` shows them above the warning when there is one. */
    private String readingOfTheConditions()
    {
        if (!conditionsEditable)
        {
            String text = conditionsAsFound == null ? ""
                : NodeExpression.toTextRepresentation(conditionsAsFound,
                    parent == null ? null : parent.getModel());

            return I18n.f("route.ui.frameConditionsNotShown", text);
        }

        if (conditionCount() == 0) return " ";

        // A run of rows joined by the same word is a group, and a change of word starts a new one.  Bold operators and
        // colored settings are markup, so everything the conditions carry is escaped on the way in.
        return "<html>" + I18n.f("route.ui.frameReadsAs",
            describe(ConditionOutline.toExpression(conditions.rows), conditions.chosenConditions())) + "</html>";
    }

    /**
     * An expression in words, for the reading under the conditions; the chosen conditions are drawn in bold (FR-147).
     */
    private String describe(NodeExpression node, Set<RouteCommand> chosen)
    {
        if (node == null) return "";

        if (node instanceof NodeRouteCommand)
        {
            RouteCommand command = ((NodeRouteCommand) node).getRouteCommand();

            return chosen.contains(command) ? "<b>" + shortly(command) + "</b>" : shortly(command);
        }

        if (node instanceof NodeAnd)
        {
            return describe(((NodeAnd) node).getLeft(), chosen)
                + " <b>" + marked(I18n.t("route.ui.joinAnd")) + "</b> "
                + describe(((NodeAnd) node).getRight(), chosen);
        }

        if (node instanceof NodeOr)
        {
            return describe(((NodeOr) node).getLeft(), chosen)
                + " <b>" + marked(I18n.t("route.ui.joinOr")) + "</b> "
                + describe(((NodeOr) node).getRight(), chosen);
        }

        if (node instanceof NodeGroup)
        {
            StringBuilder out = new StringBuilder("(");

            for (NodeExpression inside
                : ((NodeGroup) node).getExpressions())
            {
                out.append(describe(inside, chosen));
            }

            return out.append(")").toString();
        }

        return "";
    }

    /** The row's number, which is read rather than filled in. */
    static final int POSITION = 1;

    /** The shade a cell takes when its kind has no use for it. */
    private static final Color UNUSABLE = new Color(242, 242, 242);

    static final int DELETE = 8;

    /**
     * Copies a row, directly under it, beside the trash because the two are a pair: most of a route is near-repetition.
     */
    static final int DUPLICATE = 9;

    // What a cell holds when it is one of those: values, so the renderer decides what a mark looks like.  The two moves
    // are no cell's (FR-162): they name the menu's Move Up and Move Down to `clickCommandMarkForTest`.
    private static final String MOVE_UP = "up";
    private static final String MOVE_DOWN = "down";
    static final String DELETE_ROW = "delete";
    static final String COPY_ROW = "copy";

    /** Squeezes a column down to the width of the mark in it. */
    static void narrow(JTable table, int column)
    {
        TableColumn narrow = table.getColumnModel().getColumn(column);

        narrow.setPreferredWidth(26);
        narrow.setMaxWidth(30);
        narrow.setMinWidth(22);
    }

    /**
     * Draws the marks and makes them do something when pressed.  Drawn by the table's renderer, not as buttons in the
     * cells, because this table reorders and deletes rows constantly and would have to keep live components in step.
     */
    void actOnRowMarks(final HandledTable table, final int... marked)
    {
        final DefaultTableCellRenderer marks = markRenderer(Math.max(12, table.getRowHeight() - 10));

        for (int column : marked) table.getColumnModel().getColumn(column).setCellRenderer(marks);

        table.addMouseListener(OnMouse.pressed(e ->
        {
            // A right-click opens the table's menu rather than working the mark under it.
            if (!SwingUtilities.isLeftMouseButton(e)) return;

            // With Shift or Ctrl the press only selects: the trash would delete the whole selection it just grew.
            if (e.isShiftDown() || e.isControlDown()) return;

            pressRowMark(table, table.rowAtPoint(e.getPoint()), table.columnAtPoint(e.getPoint()));
        }));

        table.addMouseMotionListener(new java.awt.event.MouseMotionAdapter()
        {
            @Override
            public void mouseMoved(MouseEvent e)
            {
                int row = table.rowAtPoint(e.getPoint());
                int column = table.columnAtPoint(e.getPoint());

                boolean live = row >= 0 && column >= 0
                    && !"".equals(String.valueOf(table.getValueAt(row, column)))
                    && isAmong(column, marked);

                table.setCursor(live ? HandPointer.cursor() : Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
            }
        });
    }

    /** The trash and copy icons, never in the selection's colors: a press on a mark keeps the selection. */
    private static DefaultTableCellRenderer markRenderer(final int mark)
    {
        return new DefaultTableCellRenderer()
        {
            @Override
            public Component getTableCellRendererComponent(JTable which, Object value,
                boolean selected, boolean focused, int row, int column)
            {
                JLabel out = (JLabel) super.getTableCellRendererComponent(which, "", false, false, row, column);

                out.setHorizontalAlignment(JLabel.CENTER);
                out.setIcon(DELETE_ROW.equals(value) ? RowIcons.trash(mark)
                    : COPY_ROW.equals(value) ? RowIcons.copy(mark) : null);

                return out;
            }
        };
    }

    private static boolean isAmong(int column, int... columns)
    {
        for (int each : columns)
        {
            if (each == column) return true;
        }

        return false;
    }

    /** The ink blended toward its fill as far as keeps it 3:1 on it, so it reads as dimmed beside the row's text. */
    static Color dimmed(Color ink, Color fill)
    {
        // Contrast by an approximate gamma: 3.2 here keeps the app's selection colors above 3 by the standard's
        java.util.function.ToDoubleFunction<Color> glow = c -> 0.2126 * Math.pow(c.getRed() / 255.0, 2.2)
            + 0.7152 * Math.pow(c.getGreen() / 255.0, 2.2) + 0.0722 * Math.pow(c.getBlue() / 255.0, 2.2);
        for (int toward = 60; toward > 0; toward -= 10)
        {
            Color out = new Color((ink.getRed() * (100 - toward) + fill.getRed() * toward) / 100,
                (ink.getGreen() * (100 - toward) + fill.getGreen() * toward) / 100,
                (ink.getBlue() * (100 - toward) + fill.getBlue() * toward) / 100);
            double one = glow.applyAsDouble(out), two = glow.applyAsDouble(fill);
            if ((Math.max(one, two) + 0.05) / (Math.min(one, two) + 0.05) >= 3.2) return out;
        }
        return ink;
    }

    /**
     * The selection fill of a cell that cannot be edited: a dark selection lightened halfway to white, a light one
     * darkened by 36 levels, so dark gray text reads on it and it differs from the selection and the unusable wash.
     */
    static Color mutedSelection(Color selection)
    {
        if (selection.getRed() + selection.getGreen() + selection.getBlue() < 3 * 128)
        {
            return new Color((selection.getRed() + 255) / 2, (selection.getGreen() + 255) / 2,
                (selection.getBlue() + 255) / 2);
        }

        return new Color(Math.max(0, selection.getRed() - 36), Math.max(0, selection.getGreen() - 36),
            Math.max(0, selection.getBlue() - 36));
    }

    /**
     * A cell with no wash on it (OB-121).  A renderer hands back one recycled component, which may already have been
     * painted gray for the cell before; a selected row is left as super made it.
     */
    private static Component unshaded(Component out, JTable which, boolean selected)
    {
        // And no tooltip: the recycled component would otherwise wear the refusal of the row drawn before it (OB-246).
        if (out instanceof JComponent) ((JComponent) out).setToolTipText(null);

        if (!selected && out instanceof JComponent)
        {
            ((JComponent) out).setOpaque(true);
            out.setBackground(which.getBackground());
            out.setForeground(which.getForeground());
        }

        return out;
    }

    /** Files an accessory command under its address and the protocol it is sent in. */
    private static void byDecoder(
        Map<Integer, Set<Accessory.accessoryDecoderType>> into,
        RouteCommand command)
    {
        into.computeIfAbsent(command.getAddress(), address -> new LinkedHashSet<>()).add(command.getProtocol());
    }

    /**
     * Grays every cell somebody cannot type into, since a blank cell that will accept a value and one that will not
     * look identical until clicked.
     */
    void greyWhatCannotBeEdited(final JTable table)
    {
        final TableCellRenderer was = table.getDefaultRenderer(Object.class);

        table.setDefaultRenderer(Object.class, new TableCellRenderer()
        {
            @Override
            public Component getTableCellRendererComponent(JTable which, Object value,
                boolean selected, boolean focused, int row, int column)
            {
                // A TRAIN'S SENSOR SAYS IT IS ONE (FR-141): shown, not stored, so the cell still holds and edits the number
                Object shown = which instanceof ConditionTable
                    ? ((ConditionTable) which).shownAs(row, column, value) : value;

                // A cell this kind of row has no use for says so: gray, on the row's own fill (selected or not)
                boolean unused = which instanceof HandledTable && "".equals(shown)
                    && ((HandledTable) which).notUsed(row, column);
                if (unused) shown = "---";
                // OB-367: the setting is stored as the English word and shown in the user's language
                int settingColumn = which instanceof ConditionTable ? ConditionTable.SETTING : CommandTable.SETTING;

                if (column == settingColumn && shown instanceof String) shown = settingLabel((String) shown);
                Component out = was.getTableCellRendererComponent(which, shown, selected, focused, row, column);
                boolean editable = which.getModel().isCellEditable(row, column);
                if (unused) out.setEnabled(true);
                // A group's caption line is left alone: it is the outline's, not a condition with nothing to fill in.
                if (which instanceof ConditionTable && ((ConditionTable) which).isCaptionLine(row))
                {
                    return unshaded(out, which, selected);
                }

                // Why Save would refuse this row, said as it is typed (OB-246): the target column offers locomotive
                // names that Save refuses, so the row is marked and the choice stays.  Set on every cell, never
                // skipped: the recycled component would otherwise wear the tooltip of the marked row drawn before it.
                String refused = which instanceof CommandTable
                    ? ((CommandTable) which).whyWrong(row) : null;

                // What a cell means where its column's name does not say (FR-141); not a refusal, so the ink stays.
                String explained = which instanceof ConditionTable
                    ? ((ConditionTable) which).explains(row, column)
                    : (column == CommandTable.KIND ? kindTip(shown) : null);

                if (out instanceof JComponent)
                {
                    ((JComponent) out).setToolTipText(refused != null ? refused : explained);
                }

                // A highlighted row still tells a cell that cannot be edited from one that can (OB-487)
                boolean greyed = !editable && !(which instanceof CommandTable && column == POSITION)
                    && out instanceof JComponent;

                if (selected)
                {
                    if (unused) out.setForeground(dimmed(out.getForeground(), out.getBackground()));
                    else if (greyed)
                    {
                        ((JComponent) out).setOpaque(true);
                        out.setBackground(mutedSelection(which.getSelectionBackground()));
                        out.setForeground(Color.DARK_GRAY);
                    }
                }
                else
                {
                    out.setForeground(refused != null && editable ? WRONG
                        : editable ? which.getForeground()
                        : unused ? UIManager.getColor("Label.disabledForeground") : Color.GRAY);

                    // A background, not only gray text: most of these cells are empty, and gray text in an empty cell
                    // shows nothing.  Not the position column, which is the row's number.
                    boolean position = which instanceof CommandTable && column == POSITION;

                    if (!editable && !position && !unused && out instanceof JComponent)
                    {
                        ((JComponent) out).setOpaque(true);
                        out.setBackground(UNUSABLE);
                    }
                    else if (out instanceof JComponent)
                    {
                        out.setBackground(which.getBackground());
                    }
                }

                return out;
            }
        });
    }

    /** What a press on a row's mark does: the mark's own value says whether it may. */
    private void pressRowMark(HandledTable table, int row, int column)
    {
        if (row < 0 || column < 0) return;

        // Only where there is a mark: an empty cell stays empty.
        Object value = table.getValueAt(row, column);

        if (DELETE_ROW.equals(value)) deleteRow(table, row);
        else if (COPY_ROW.equals(value)) duplicateRow(table, row);
    }

    /**
     * The right-click menu on the conditions (FR-147): inserting beside a condition, moving it, grouping (OB-396),
     * duplicating and deleting, each enabled exactly when it would do something.  On a caption, Add Condition into its
     * group; below the lines, Add Condition at the end of the outermost.
     */
    private void offerConditionMenu(MouseEvent e)
    {
        offerRowMenu(conditions, e);
    }

    /** The right-click menu on the commands (FR-162): the conditions' without grouping; below the rows, Add Command. */
    private void offerCommandMenu(MouseEvent e)
    {
        offerRowMenu(commands, e);
    }

    /**
     * Either table's right-click menu (FR-147, FR-162): on a row, inserting beside it, moving the selection, the
     * table's own items, duplicating and deleting; elsewhere, adding one at the end.
     */
    void offerRowMenu(final HandledTable table, MouseEvent e)
    {
        if (!table.handlesWork() || !table.isShowing()) return;

        if (table.isEditing()) table.getCellEditor().stopCellEditing();

        final int line = table.rowAtPoint(e.getPoint());
        final int row = table.rowOf(line);
        final String[] keys = table.menuKeys();

        JPopupMenu menu = new JPopupMenu();

        if (row < 0)
        {
            table.chooseOffARow(line);

            menu.add(menuItem(keys[2], true, () -> addTo(table)));
        }
        else
        {
            if (!table.isRowSelected(line)) table.setRowSelectionInterval(line, line);

            menu.add(menuItem(keys[0], true, () -> table.insertBeside(row, -1)));
            menu.add(menuItem(keys[1], true, () -> table.insertBeside(row, 1)));
            menu.addSeparator();
            menu.add(menuItem("route.ui.menuMoveUp", table.canShiftChosen(-1), () -> table.shiftChosen(-1)));
            menu.add(menuItem("route.ui.menuMoveDown", table.canShiftChosen(1), () -> table.shiftChosen(1)));

            table.addOwnItems(menu);

            // Between dividers of its own, above Delete (FR-163).
            menu.addSeparator();
            menu.add(menuItem("route.ui.menuDuplicate", !table.chosenRows().isEmpty(),
                () -> table.duplicateRows(table.chosenRows())));
            menu.addSeparator();
            menu.add(menuItem("ui.delete", true, () ->
            {
                if (!locked) table.removeLines(line);
            }));
        }

        menu.show(table, e.getX(), e.getY());
    }

    static JMenuItem menuItem(String key, boolean enabled, Runnable action)
    {
        JMenuItem item = new JMenuItem(I18n.t(key));

        item.setEnabled(enabled);
        item.addActionListener(e -> action.run());

        return item;
    }

    /**
     * Nothing in either table moves, goes or arrives on a route that is not ours to change.  Checked here as well as
     * where the marks are drawn, since the keyboard and later additions reach these too.
     */
    private void moveRow(JTable table, int row, int by)
    {
        if (locked) return;

        if (table == commands) commands.shift(row, by);
    }

    private void deleteRow(HandledTable table, int row)
    {
        if (locked) return;

        table.removeLines(row);
    }

    /**
     * Puts a copy of a row directly under it: a route's order is its meaning, and the copy is nearly always wanted
     * next.  On a row in a selection, of the selection (FR-162); a condition into its own group (FR-163).
     */
    private void duplicateRow(HandledTable table, int line)
    {
        if (locked) return;

        table.duplicateLines(line);
    }

    private void addTo(JTable table)
    {
        if (locked) return;

        if (table == commands) commands.addRow();
        else if (conditionsEditable) conditions.addRow();
    }

    /**
     * A new command saying the same as this one, so a copy is told from its original by identity (FR-162); one that
     * cannot be rebuilt is shared.
     */
    static RouteCommand copied(RouteCommand command)
    {
        try
        {
            return RouteCommand.fromJSON(command.toJSON());
        }
        catch (ReflectiveOperationException | RuntimeException e)
        {
            return command;
        }
    }

    /**
     * Turns the whole window into something to read: everything that could change the route goes quiet except Cancel
     * and Help.  The title says why, since a window full of grayed controls otherwise reads as broken software.
     */
    private void becomeReadOnly()
    {
        setTitle(I18n.f("route.ui.frameLockedTitle", originalName));

        // Not focusable either: an uneditable field still takes the caret and the I-beam, which reads as broken
        // rather than locked.
        nameField.setEditable(false);
        nameField.setFocusable(false);

        s88Field.setEditable(false);
        s88Field.setFocusable(false);
        triggerBox.setEnabled(false);
        enabledBox.setEnabled(false);

        captureBox.setEnabled(false);
        captureTarget.setEnabled(false);

        commands.setEnabled(false);
        conditions.setEnabled(false);

        // The marks in the rows go with it: a trash can that declines reads as a fault rather than a rule.
        conditionsEditable = false;

        if (saveButton != null) saveButton.setEnabled(false);

        refreshConditionActions();
        refreshCommandActions();

        readsAs.setText(I18n.t("route.ui.frameLockedExplains"));
        readsAs.setVisible(true);
        unasked.setVisible(false);
    }

    /**
     * Text from a route, made safe for the "Reads as" markup.
     */
    static String marked(String text)
    {
        if (text == null) return "";

        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * A setting word in the color of what it does, by the word: the same true is "on" for a sensor, "turn" for a
     * switch.
     */
    private static String setting(String word)
    {
        String safe = marked(settingLabel(word));

        if ("on".equals(word) || "straight".equals(word) || "green".equals(word))
        {
            return "<font color=\"" + READS_GO_COLOUR + "\">" + safe + "</font>";
        }

        if ("off".equals(word) || "turn".equals(word) || "red".equals(word))
        {
            return "<font color=\"" + READS_STOP_COLOUR + "\">" + safe + "</font>";
        }

        return safe;
    }

    /**
     * A condition in as few words as possible, for the reading above.
     */
    private String shortly(RouteCommand command)
    {
        if (command == null) return "?";

        CommandRow row = CommandRow.of(command);

        // A kind with no controls: its own toString is the only description there is.
        if (row == null) return marked(String.valueOf(command));

        switch (row.getKind())
        {
            // The words the row's own dropdown offers, so the reading and the table agree; only the layout knows a
            // signal from a switch.
            case ACCESSORY:
            case SIGNAL:
                return I18n.f(row.getKind() == CommandRow.Kind.SIGNAL
                        ? "route.reads.signal" : "route.reads.switch",
                    marked(row.getTarget()), setting(settingWords(row)[command.getSetting() ? 1 : 0]));

            case FEEDBACK: return I18n.f("route.reads.sensor",
                marked(row.getTarget()), setting(settingWords(row)[command.getSetting() ? 1 : 0]));

            case FUNCTION: return I18n.f("route.reads.function", marked(row.getTarget()),
                command.getFunction(), setting(command.getSetting() ? "on" : "off"));

            case LOCOMOTIVE_SPEED: return I18n.f("route.reads.speed",
                marked(row.getTarget()), marked(row.getSetting()));

            case LOCOMOTIVE_DIRECTION: return I18n.f("route.reads.direction",
                marked(row.getTarget()), marked(settingLabel(row.getSetting())));

            case ROUTE: return I18n.f("route.reads.route", marked(row.getTarget()));

            // "Train X is standing at sensor 21": a fact, not an order, so only ever a condition.
            case AUTO_LOCOMOTIVE: return I18n.f("route.reads.trainAt",
                marked(row.getTarget()), marked(row.getSetting()));

            // And the same fact denied (FR-141)
            case AUTO_LOCOMOTIVE_NOT_AT: return I18n.f("route.reads.trainNotAt",
                marked(row.getTarget()), marked(row.getSetting()));

            // Stop, all functions off, lights on: the kind's own label says it all.
            default: return marked(CommandRow.labelFor(row.getKind()));
        }
    }

    /** The problems numbered, for the Details list: a route pasted in can have a fault in every row. */
    private static List<String> listed(List<String> wrong)
    {
        List<String> out = new ArrayList<>();

        for (int at = 0; at < wrong.size(); at++) out.add((at + 1) + ".  " + wrong.get(at));

        return out;
    }

    /**
     * The s88 the user typed, with an empty field meaning none (OB-178).  One reader for the check and the save, so
     * relaxing one cannot turn a refusal into an exception.
     *
     * @return the sensor address, 0 for none, or -1 when what is there is not a number
     */
    private int enteredS88()
    {
        String typed = s88Field.getText() == null ? "" : s88Field.getText().trim();

        if (typed.isEmpty()) return 0;

        try
        {
            int value = Integer.parseInt(typed);

            // Not abs(): a typed minus sign would become a positive address the user never named.
            return value < 0 ? -1 : value;
        }
        catch (NumberFormatException notANumber)
        {
            return -1;
        }
    }
    /**
     * Everything wrong with the window, in the order a reader would work through it.  Most of these catch a row that
     * looks right and builds but does nothing when run (a locomotive called "3", say): no error leads back to it.
     */
    private List<String> everythingWrong()
    {
        List<String> wrong = new ArrayList<>();

        if (nameField.getText().trim().isEmpty()) wrong.add(I18n.t("route.ui.frameNeedsAName"));

        int s88 = enteredS88();

        if (s88 < 0) wrong.add(I18n.t("route.ui.frameS88NotANumber"));

        // Automatic with no sensor can never fire: the sensor is what fires it.
        if (enabledBox.isSelected() && s88 == 0) wrong.add(I18n.t("route.ui.frameAutomaticNeedsSensor"));

        if (commands.rows.isEmpty()) wrong.add(I18n.t("route.ui.frameNeedsACommand"));

        for (int at = 0; at < commands.rows.size(); at++)
        {
            Entry entry = commands.rows.get(at);

            if (!entry.isEditable()) continue;

            for (String problem : problemsWith(entry.getRow()))
            {
                wrong.add(I18n.f("route.ui.frameRowNumberIsWrong", String.valueOf(at + 1), problem));
            }
        }

        // An emergency stop stands alone: "if a route has emergency stop, it cannot have any other types of commands."
        // Chain a stop-only route with a Route command instead, as the message says.
        boolean aStop = false;
        boolean anythingElse = false;

        for (Entry entry : commands.rows)
        {
            if (entry.getRow() == null) continue;

            if (entry.getRow().getKind() == CommandRow.Kind.STOP) aStop = true;
            else anythingElse = true;
        }

        // In the editor's own words for the two rows
        if (aStop && anythingElse)
        {
            wrong.add(I18n.f("route.ui.frameStopStandsAlone", I18n.t("route.kind.STOP"), I18n.t("route.kind.ROUTE")));
        }

        // A level that disagrees with itself means two things at once; saving would pick one quietly.
        if (conditions.hasProblems()) wrong.add(I18n.t("route.ui.frameLogicDisagrees"));

        if (conditionsEditable)
        {
            int line = 0;

            for (ConditionOutline.Row row : conditions.rows)
            {
                if (row.isJoiner()) continue;

                line++;

                for (String problem : problemsWith(CommandRow.of(row.getCommand())))
                {
                    wrong.add(I18n.f("route.ui.frameConditionNumberIsWrong",
                        String.valueOf(line), problem));
                }
            }
        }

        return wrong;
    }

    /**
     * The function numbers a row's locomotive has, or null where nothing can be said (MT-464).  A number already in
     * the cell is always offered, even out of range: a combo box handed a value it lacks keeps whatever was selected,
     * so a click would quietly rewrite F32 to F0, the lights.
     */
    String[] functionsOffered(CommandRow row)
    {
        if (row == null || !CommandRow.isFunction(row.getKind())) return null;

        if (parent == null || parent.getModel() == null) return null;

        String target = row.getTarget() == null ? "" : row.getTarget().trim();

        Locomotive loco = parent.getModel().getLocByName(target);

        if (loco == null || loco.getNumF() <= 0) return null;

        List<String> out = new ArrayList<>();

        for (int f = 0; f < loco.getNumF(); f++) out.add(String.valueOf(f));

        String has = functionNumberOf(row.getSetting());

        if (has != null && !has.trim().isEmpty() && !out.contains(has.trim())) out.add(has.trim());

        return out.toArray(new String[0]);
    }

    /** What the function column would offer for a row, for a test (MT-464). */
    public List<String> functionChoicesForTest(int row)
    {
        // Through the cell editor the table would use, not functionsOffered: the editor decides what can be typed.
        return offeredBy(commands, row, CommandTable.NUMBER);
    }

    /** What a command's locomotive or route cell would offer, for a test. */
    public List<String> targetChoicesForTest(int row)
    {
        return offeredBy(commands, row, CommandTable.TARGET);
    }

    /** What a condition's locomotive cell would offer, for a test. */
    public List<String> conditionTargetChoicesForTest(int line)
    {
        return offeredBy(conditions, conditions.lineOf(line), ConditionTable.TARGET);
    }

    /** What one cell's editor offers, read through the editor the table would use. */
    private static List<String> offeredBy(JTable table, int row, int column)
    {
        TableCellEditor editor = table.getCellEditor(row, column);

        if (!(editor instanceof DefaultCellEditor)) return null;

        Component control = ((DefaultCellEditor) editor).getComponent();

        if (!(control instanceof JComboBox)) return null;

        JComboBox<?> box = (JComboBox<?>) control;

        List<String> out = new ArrayList<>();

        for (int at = 0; at < box.getItemCount(); at++) out.add(String.valueOf(box.getItemAt(at)));

        return out;
    }

    /**
     * What is wrong with one row, if anything: a row that cannot be built (the row refuses itself), or one that builds
     * and names something that does not exist (a locomotive nobody owns, an address that cannot be assigned to a decoder).
     */
    List<String> problemsWith(CommandRow row)
    {
        List<String> wrong = new ArrayList<>();

        if (row == null) return wrong;

        try
        {
            row.toCommands(Accessory.DEFAULT_IMPLICIT_PROTOCOL);
        }
        catch (IllegalArgumentException e)
        {
            wrong.add(String.valueOf(e.getMessage()));

            // No point asking whether a locomotive called "" exists
            return wrong;
        }

        if (parent == null || parent.getModel() == null) return wrong;

        String target = row.getTarget() == null ? "" : row.getTarget().trim();

        switch (row.getKind())
        {
            // The name of a locomotive on this layout, not any text at all: an accessory turned into a
            // locomotive command kept its address as the name.
            case LOCOMOTIVE_SPEED:
            case LOCOMOTIVE_DIRECTION:
            case LOCOMOTIVE_REVERSE:
            case FUNCTION:
            case AUTO_LOCOMOTIVE:
            case AUTO_LOCOMOTIVE_NOT_AT:
                if (parent.getModel().getLocByName(target) == null)
                {
                    wrong.add(I18n.f("route.ui.frameNoSuchLocomotive", target));
                }
                else if (!RouteCommand.isNameUsable(target))
                {
                    // A comma in the name breaks the comma-separated command line.  Brackets are allowed: "bracketed
                    // loc names should just be allowed", as in "SBB 460 (2)".
                    wrong.add(I18n.f("route.ui.frameNameNotUsable", target));
                }

                // And the sensor an "is at" condition watches: saved as 0 or nothing, it can never be true.
                if (CommandRow.asksWhereATrainIs(row.getKind()) && numberOr(row.getSetting(), 0) <= 0)
                {
                    wrong.add(I18n.f("route.ui.frameNotASensor", row.getSetting() == null ? "" : row.getSetting()));
                }

                break;

            // A route that calls a route that is not there does nothing, and says nothing either
            case ROUTE:
                if (!parent.getModel().getRouteList().contains(target))
                {
                    wrong.add(I18n.f("route.ui.frameNoSuchRoute", target));
                }
                else if (target.equals(originalName))
                {
                    wrong.add(I18n.t("route.ui.frameRouteCallsItself"));
                }

                break;

            case ACCESSORY:
            case SIGNAL:
                addressProblem(wrong, target, row.getProtocol());
                break;

            // Both motors: the second is the one the user never typed.
            case THREE_WAY:
                addressProblem(wrong, target, row.getProtocol());
                addressProblem(wrong, String.valueOf(numberOr(target, 0) + 1), row.getProtocol());
                break;

            case FEEDBACK:
                if (numberOr(target, 0) <= 0) wrong.add(I18n.f("route.ui.frameNotASensor", target));

                break;

            default:
                break;
        }

        // A function number past the end of what that locomotive has saves cleanly and does nothing on the rails.
        if (row.getKind() == CommandRow.Kind.FUNCTION)
        {
            Locomotive loco = parent.getModel().getLocByName(target);

            int number = numberOr(functionNumberOf(row.getSetting()), -1);

            if (loco != null && (number < 0 || number >= loco.getNumF()))
            {
                wrong.add(I18n.f("route.ui.frameNoSuchFunction",
                    String.valueOf(number) + " / " + target));
            }
        }

        // A speed the decoder cannot be given is clipped quietly further down.  A negative speed is not a mistake:
        // RouteCommand.parseLine documents it as an instant stop (MarklinRoute calls instantStop()).
        if (row.getKind() == CommandRow.Kind.LOCOMOTIVE_SPEED)
        {
            int speed = numberOr(row.getSetting(), Integer.MIN_VALUE);

            if (speed == Integer.MIN_VALUE || speed < INSTANT_STOP || speed > 100)
            {
                wrong.add(I18n.f("route.ui.frameNotASpeed", String.valueOf(row.getSetting())));
            }
        }

        return wrong;
    }

    /** Adds a complaint when an address cannot be assigned to a decoder (MM2 and DCC have different ranges). */
    private void addressProblem(List<String> wrong, String target,
        Accessory.accessoryDecoderType protocol)
    {
        Accessory.accessoryDecoderType speaks =
            protocol == null ? Accessory.DEFAULT_IMPLICIT_PROTOCOL : protocol;

        int address = numberOr(target, 0);

        // The logical address, asked as one: Accessory's maxima are raw, so unconverted values would be refused here
        // and accepted by the diagram editor.
        if (address <= 0 || !Accessory.isValidLogicalAddress(address, speaks))
        {
            wrong.add(I18n.f("route.ui.frameNotAnAddress", target + " (" + speaks + ")"));
        }
    }

    /** The speed that means "stop now" rather than "coast to zero" (RouteCommand.parseLine, MarklinRoute). */
    private static final int INSTANT_STOP = -1;

    /**
     * A locomotive to start an autonomy condition off with, or blank where there are none.
     */
    String firstLocomotive()
    {
        if (parent == null || parent.getModel() == null) return "";

        List<String> names = parent.getModel().getLocList();

        return names == null || names.isEmpty() ? "" : names.get(0);
    }

    /**
     * A number, or a fallback where the text is not one.
     */
    private static int numberOr(String text, int fallback)
    {
        try
        {
            return Integer.parseInt(text == null ? "" : text.trim());
        }
        catch (NumberFormatException e)
        {
            return fallback;
        }
    }

    /**
     * Lights this route on the track diagram: what it commands in yellow, what it checks in orange.  Read off the
     * window, not the saved route, so rows typed a moment ago count.  Held five seconds, so nothing has to be cleared.
     */
    private void highlightOnDiagram()
    {
        if (parent == null) return;

        commitOpenEdits();

        // By kind, not number (MT-462): a tile of any kind carries a number, so the kind travels with the address, and
        // the protocol too, as an accessory address is one per protocol.
        Map<Integer, Set<Accessory.accessoryDecoderType>> commanded = new LinkedHashMap<>();
        Set<Integer> commandedRoutes = new LinkedHashSet<>();
        Map<Integer, Set<Accessory.accessoryDecoderType>> checked = new LinkedHashMap<>();
        Set<Integer> checkedSensors = new LinkedHashSet<>();

        // A sensor a COMMAND names, which only a route saved by an older version can hold.
        Set<Integer> commandedSensors = new LinkedHashSet<>();

        for (Entry entry : commands.rows)
        {
            RouteCommand command = entry.toCommand();

            // Asked whether it has an address first: getAddress() throws for command types without one.
            if (command == null || !command.hasAddress() || command.getAddress() <= 0) continue;

            if (command.isAccessory()) byDecoder(commanded, command);

            if (command.isRoute()) commandedRoutes.add(command.getAddress());

            // And a sensor this route commands: canBeACommand blocks new FEEDBACK rows, but an older route can hold
            // one, and CommandRow says such a row still opens.
            if (command.isFeedback()) commandedSensors.add(command.getAddress());
        }

        for (ConditionOutline.Row row : conditions.rows)
        {
            if (row.isJoiner() || row.getCommand() == null) continue;

            // The same question on the condition side: a condition can name a locomotive.
            if (!row.getCommand().hasAddress() || row.getCommand().getAddress() <= 0) continue;

            if (row.getCommand().isAccessory()) byDecoder(checked, row.getCommand());

            if (row.getCommand().isFeedback()) checkedSensors.add(row.getCommand().getAddress());
        }

        // And the sensor that fires it: "the S88 that triggers the route or is involved in conditions".
        int trigger = numberOr(s88Field.getText(), 0);

        if (trigger > 0) checkedSensors.add(trigger);

        // A square both commanded and checked is drawn as commanded, the stronger statement.  Asked within a kind and
        // a decoder: an accessory and a sensor numbered alike, or MM2 5 and DCC 5, are different squares.
        for (Map.Entry<Integer, Set<Accessory.accessoryDecoderType>>
            both : commanded.entrySet())
        {
            Set<Accessory.accessoryDecoderType> alsoChecked = checked.get(both.getKey());

            if (alsoChecked == null) continue;

            alsoChecked.removeAll(both.getValue());

            if (alsoChecked.isEmpty()) checked.remove(both.getKey());
        }

        // And the same for the sensors, before either is painted: canBeACommand blocks a new FEEDBACK row, but an older
        // route can hold one, and a sensor the route writes to must not be washed as checked.  The case this is for is
        // the route's own trigger, always in checkedSensors.  The removal comes before the paint calls.
        checkedSensors.removeAll(commandedSensors);

        int lit = parent.diagramHighlights().highlightAccessories(commanded, ImageUtil.HIGHLIGHT, HIGHLIGHT_HOLD_MS,
            null);

        lit += parent.diagramHighlights().highlightAddresses(commandedRoutes, DiagramHighlights.AddressedAs.ROUTE,
            ImageUtil.HIGHLIGHT, HIGHLIGHT_HOLD_MS);

        // And not a square already lit as commanded (OB-286): a three-way is commanded under one address and checked
        // under the other.
        lit += parent.diagramHighlights().highlightAccessories(checked, ImageUtil.HIGHLIGHT_CONDITION,
            HIGHLIGHT_HOLD_MS, commanded);

        lit += parent.diagramHighlights().highlightAddresses(checkedSensors, DiagramHighlights.AddressedAs.FEEDBACK,
            ImageUtil.HIGHLIGHT_CONDITION, HIGHLIGHT_HOLD_MS);

        lit += parent.diagramHighlights().highlightAddresses(commandedSensors, DiagramHighlights.AddressedAs.FEEDBACK,
            ImageUtil.HIGHLIGHT, HIGHLIGHT_HOLD_MS);

        // Nothing lit is an answer too: a route can name accessories that are not drawn anywhere on the diagram.
        if (lit == 0) JOptionPane.showMessageDialog(this, I18n.t("route.ui.infoNothingToHighlight"));
    }

    /** Five seconds: long enough to look from this window to the diagram and back */
    private static final int HIGHLIGHT_HOLD_MS = 5000;

    private JButton highlightButton;

    /**
     * Answers "would this route fire right now", off the event thread: an autoloc condition is evaluated by the
     * static `Route.evaluate`, which can wait three seconds (`Layout.waitForS88Reached`) and would freeze the window.
     * The trigger sensor and the conditions are asked separately so a single "no" does not leave the user guessing.
     * The button is disabled meanwhile, since a second press would start a second wait.
     */
    private void testAgainstTheRailway()
    {
        if (parent == null || parent.getModel() == null) return;

        commitOpenEdits();

        final NodeExpression conditions;

        final String s88;

        // Read on the event thread (the rows are its to read) and still inside a try: what is known to throw is read
        // inside the worker's try, and what is left is a belt, so the operator gets the sentence the single-threaded
        // version gave instead of a stack trace.
        try
        {
            conditions = conditionsEditable
                ? ConditionOutline.toExpression(this.conditions.rows) : conditionsAsFound;

            s88 = s88Field.getText().trim();
        }
        catch (RuntimeException e)
        {
            JOptionPane.showMessageDialog(this, I18n.t("route.ui.errorConditionExpressionInvalid"));

            return;
        }

        if (testButton != null) testButton.setEnabled(false);

        new Thread(() ->
        {
            String answer;

            try
            {
                boolean sensor = parent.getModel().getFeedbackState(s88);

                // No conditions is a route held up by nothing but its sensor: true, not unknown.
                boolean held = conditions == null || conditions.evaluate(parent.getModel());

                answer = I18n.f("route.ui.messageTriggeringConditionSummary",
                    I18n.t(sensor ? "route.ui.valueTrue" : "route.ui.valueFalse"),
                    I18n.t(held ? "route.ui.valueTrue" : "route.ui.valueFalse"),
                    I18n.t(sensor && held ? "route.ui.valueWould" : "route.ui.valueWouldNot"));
            }
            catch (Exception e)
            {
                // A sensor that names nothing, or a non-number address: the old editor's message, same answer.
                answer = I18n.t("route.ui.errorConditionExpressionInvalid");
            }

            final String said = answer;

            SwingUtilities.invokeLater(() ->
            {
                if (testButton != null) testButton.setEnabled(true);

                JOptionPane.showMessageDialog(this, said);
            });
        }, "route-condition-test").start();
    }

    /** Builds the route back up and hands it to the same code the text editor uses. */
    private void onSave()
    {
        // What the cell being typed into shows is what is saved
        commitOpenEdits();

        List<String> wrong = everythingWrong();

        if (!wrong.isEmpty())
        {
            // The window stays open on Fix.  Discard is offered beside it: a row somebody was experimenting with, in a
            // route they no longer want changed, should not have to be corrected just to close the window.
            String[] answers = { I18n.t("route.ui.frameGoAndFixIt"), I18n.t("route.ui.frameDiscard") };

            int answer = JOptionPane.showOptionDialog(this,
                DetailsArea.message(I18n.t("route.ui.frameCannotSaveYet"), listed(wrong)),
                I18n.t("route.ui.frameCannotSaveYetTitle"),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, answers, answers[0]);

            if (answer == 1) dispose();

            return;
        }

        String name = nameField.getText().trim();

        // Through the reader the validation used, so the two cannot disagree about a blank field (OB-178).
        int s88 = enteredS88();

        List<RouteCommand> built = commandsAsSaved();

        NodeExpression expression = ConditionOutline.toExpression(conditions.rows);

        Route.s88Triggers trigger = triggerFor(String.valueOf(triggerBox.getSelectedItem()));

        try
        {
            if (originalName.isEmpty())
            {
                if (parent.getModel().getRouteList().contains(name))
                {
                    JOptionPane.showMessageDialog(this,
                        I18n.f("route.ui.errorRouteAlreadyExistsPickDifferentName", name));
                    return;
                }

                if (!parent.getModel().newRoute(name, built, s88, trigger, enabledBox.isSelected(),
                    expression))
                {
                    // Checked, as the edit path below is: a refusal says so rather than closing with nothing said.
                    JOptionPane.showMessageDialog(this, I18n.f("route.ui.errorEditRouteFailed", name));
                    return;
                }
            }
            else
            {
                // The route may have moved under this window: it is not modal, and Save is a delete-and-re-add of
                // everything it holds, so it would write over Enable/Disable, a delete or an import silently.  Asked
                // rather than refused, because what to do is the operator's to decide.
                String moved = howTheRouteMoved();

                if ("renamed".equals(moved))
                {
                    // Renamed is not deleted: saving onto the route under its new name keeps its id, and with it every
                    // route tile and autonomy selection bound to it.
                    String nowCalled = nameNowHeldById();

                    // Asked twice, and it can answer differently: if the route has gone since, the message would say
                    // "renamed to null".
                    if (nowCalled == null)
                    {
                        JOptionPane.showMessageDialog(this,
                            I18n.f("route.ui.errorEditRouteFailed", originalName));

                        return;
                    }

                    // And it keeps the name the other party gave it, unless the operator typed a new one.
                    String saveAs = nameToSaveAs(name, nowCalled);

                    if (!confirmedMove(I18n.f("route.ui.confirmRouteRenamed", originalName, nowCalled), 1)) return;

                    if (!parent.getModel().editRoute(nowCalled, saveAs, built, s88, trigger,
                        enabledBox.isSelected(), expression))
                    {
                        JOptionPane.showMessageDialog(this, I18n.f("route.ui.errorEditRouteFailed", saveAs));
                        return;
                    }
                }
                else if ("gone".equals(moved))
                {
                    // Added back rather than lost: originalName is final, so editRoute would return false.
                    if (!confirmedMove(I18n.f("route.ui.confirmRouteGoneSaveAsNew", originalName), 0)) return;

                    if (!parent.getModel().newRoute(name, built, s88, trigger, enabledBox.isSelected(), expression))
                    {
                        JOptionPane.showMessageDialog(this, I18n.f("route.ui.errorEditRouteFailed", name));
                        return;
                    }
                }
                else
                {
                    if ("changed".equals(moved)
                        && !confirmedMove(I18n.f("route.ui.confirmRouteChangedUnderneath", originalName), 1)) return;

                    if (!parent.getModel().editRoute(originalName, name, built, s88, trigger,
                        enabledBox.isSelected(), expression))
                    {
                        JOptionPane.showMessageDialog(this, I18n.f("route.ui.errorEditRouteFailed", name));
                        return;
                    }
                }
            }

            // A finished edit puts every play button back (FR-043).
            parent.routeListPanel().resetRouteSpinners();

            parent.routeListPanel().refreshRouteList();
            parent.repaintLayout();

            // No diagram edit to complete: a tile follows its route by number (rebindRouteTiles), and
            // layoutEditingComplete would reset autonomy and re-read every page.

            // A sync only when the route is NEW and its id could collide with one the station issued (OB-155); read
            // back from the database, because newRoute picks the id.
            Route saved = parent.getModel().getRoute(name);

            boolean couldCollide = saved == null
                || !org.traincontrol.marklin.MarklinControlStation.isLocalRouteId(saved.getId());

            if (originalName.isEmpty() && couldCollide && anyRouteCameFromTheStation()) parent.syncAfterAnEdit();

            dispose();
        }
        catch (Exception e)
        {
            JOptionPane.showMessageDialog(this, String.valueOf(e.getMessage()));
        }
    }

    /** A route-moved question, true on Yes; `preselected` is the button Enter takes. */
    private boolean confirmedMove(String question, int preselected)
    {
        return JOptionPane.showOptionDialog(this, question, I18n.t("route.ui.titleRouteMoved"),
            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
            TrainControlUI.YES_NO_OPTS, TrainControlUI.YES_NO_OPTS[preselected]) == 0;
    }

    /**
     * A decoder type from what the user chose, defaulting rather than throwing.
     */
    static Accessory.accessoryDecoderType protocolOf(String text)
    {
        for (Accessory.accessoryDecoderType type : Accessory.accessoryDecoderType.values())
        {
            if (type.toString().equalsIgnoreCase(text)) return type;
        }

        return Accessory.DEFAULT_IMPLICIT_PROTOCOL;
    }

    /**
     * The delay the railway will actually wait for, given the one somebody asked for.  MarklinRoute sleeps
     * `max(delay, DEFAULT_SLEEP_MS)` between commands, so a delay of 1 to 150 would be stored, shown and never used.
     * Zero is left alone: it means no delay asked for.  Applied on the way out as well as in, since a route from an
     * earlier build, a station or a JSON file must show a number the railway will use.
     */
    static int delayTheRailwayWillUse(int asked)
    {
        if (asked > 0 && asked < MarklinRoute.DEFAULT_SLEEP_MS)
        {
            return MarklinRoute.DEFAULT_SLEEP_MS;
        }

        return asked;
    }

    /**
     * A delay from what the user typed.
     *
     * A BLANK clears it - emptying the cell is how a delay is removed, and there is no other way to
     * say it.  Rubbish leaves it as it was, because a mistyped number is not a request to change
     * anything and silently becoming zero would be a timing change nobody asked for.
     */
    static int delayOf(String text, int wasBefore)
    {
        if (text == null || text.trim().isEmpty()) return 0;

        try
        {
            int parsed = Integer.parseInt(text.trim());

            if (parsed < 0) return wasBefore;

            return delayTheRailwayWillUse(parsed);
        }
        catch (NumberFormatException e)
        {
            return wasBefore;
        }
    }

    // ================================================================ the tables

    /**
     * One line of the command list: either a row the user can edit, or a command kept as found.
     *
     * Both live in the same list because the ORDER is the route, and an order kept in two places is an
     * order that comes apart.
     *
     * A kept command is shown, grayed and uneditable, rather than hidden.  A user who cannot see it
     * cannot understand why the route does something the table does not mention.
     */
    static final class Entry
    {
        private final CommandRow row;
        private final RouteCommand kept;

        /** The line Capture made this row from; null for a row the user made (an edit makes a new Entry). */
        private String capturedAs;

        private Entry(CommandRow row, RouteCommand kept)
        {
            this.row = row;
            this.kept = kept;
        }

        /**
         * An entry for a stored command: editable when the editor has controls for its kind.
         */
        static Entry of(RouteCommand command)
        {
            CommandRow row = CommandRow.of(command);

            return row == null ? new Entry(null, command) : new Entry(row, null);
        }

        static Entry of(CommandRow row)
        {
            return new Entry(row, null);
        }

        boolean isEditable()
        {
            return row != null;
        }

        CommandRow getRow()
        {
            return row;
        }

        RouteCommand toCommand()
        {
            return row != null ? row.toCommand() : kept;
        }

        /**
         * What this entry writes into the route - two commands where it stands for a point.
         */
        List<RouteCommand> toCommands(Accessory.accessoryDecoderType protocol)
        {
            if (row != null) return row.toCommands(protocol);

            List<RouteCommand> out = new ArrayList<>();

            out.add(kept);

            return out;
        }

        /**
         * How a kept command reads in the table: its own stored line, which is what the old text
         * editor showed and what the file holds.
         */
        String describe()
        {
            return kept == null ? "" : kept.toLine(null);
        }

        /** Whether this says what another entry says: a cell left as it was is no edit (FR-163). */
        boolean sameAs(Entry other)
        {
            if (row == null || other.row == null) return row == other.row && Objects.equals(kept, other.kept);

            return row.getKind() == other.row.getKind() && row.getDelay() == other.row.getDelay()
                && row.getProtocol() == other.row.getProtocol()
                && Objects.equals(row.getTarget(), other.row.getTarget())
                && Objects.equals(row.getSetting(), other.row.getSetting());
        }
    }

    /** One table's Undo and Redo (FR-161, FR-163): its rows before each edit, the latest first, a hundred kept. */
    static final class History<T>
    {
        private final Deque<List<T>> undoable = new ArrayDeque<>();

        /** The rows before each Undo, for Redo; a new edit clears it. */
        private final Deque<List<T>> redoable = new ArrayDeque<>();

        /** Set while Undo or Redo puts rows back, so that is not itself an edit to undo. */
        private boolean restoring;

        void remember(List<T> before)
        {
            if (restoring) return;

            undoable.push(new ArrayList<>(before));

            if (undoable.size() > 100) undoable.removeLast();

            redoable.clear();
        }

        void forget()
        {
            undoable.clear();
            redoable.clear();
        }

        boolean has(boolean undo)
        {
            return !(undo ? undoable : redoable).isEmpty();
        }

        /** Hands the rows on top of one side to `putBack`, keeping the rows `now` on the other side. */
        void step(boolean undo, List<T> now, java.util.function.Consumer<List<T>> putBack)
        {
            Deque<List<T>> from = undo ? undoable : redoable;

            if (from.isEmpty()) return;

            List<T> back = from.pop();

            (undo ? redoable : undoable).push(new ArrayList<>(now));
            restoring = true;

            try
            {
                putBack.accept(back);
            }
            finally
            {
                restoring = false;
            }
        }
    }

    /** A group's outline, and how far a nested one sits inside it (OB-396). */
    static final Color OUTLINE = new Color(0x9DB8D9);
    static final Color CAPTION_EDGE = new Color(0xC2C2C2);

    /** The drag handle's ground and edge, and the mark on the lines the last edit changed (OB-396). */
    static final Color HANDLE_GROUND = new Color(0xF4F4F4);
    static final Color HANDLE_EDGE = new Color(0xE6E6E6);
    static final Color CHANGED_MARK = new Color(0xE0A526);
}
