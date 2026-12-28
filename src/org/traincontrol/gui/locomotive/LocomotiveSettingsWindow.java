package org.traincontrol.gui.locomotive;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.DefaultFormatter;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.View;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.SetupTrains.FacingFacts;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Locomotive.decoderType;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.OnMouse;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.OnTextEdit;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.util.TypedText;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.gui.widgets.TabIcons;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.Conversion;
import org.traincontrol.util.I18n;

/**
 * The Locomotive Settings window (FR-048): one non-modal window, reused, for a locomotive's name, address and picture,
 * its functions, its notes, its multi-unit and what autonomy needs of it; and Add Locomotive's (FR-179), the first tab
 * alone with Add for Save.  Everything waits for Save except the picture's overlay icons, which apply at once.  A
 * locomotive that cannot be edited now cannot be saved (see {@link LocomotiveEditRule}).
 */
public class LocomotiveSettingsWindow extends javax.swing.JFrame
{
    // A static block, not the constructor: JFrame's constructor creates the root pane before any constructor body here.
    static
    {
        if (!java.awt.GraphicsEnvironment.isHeadless()) ApplicationLook.installLookAndFeel();
    }

    /** The tabs, in order. */
    public enum Tab
    {
        LOCOMOTIVE, FUNCTIONS, NOTES, MULTI_UNIT, AUTONOMY
    }

    private static final Font BUTTON_FONT = new Font("Segoe UI", Font.BOLD, 12);

    /** The margin round every tab's content and the footer: the route editor's. */
    private static final int PAD = 10;

    private static final Color STRIP_BACKGROUND = new Color(255, 243, 205);
    private static final Color STRIP_TEXT = new Color(102, 77, 3);

    /** The first tab's picture box: wide like the application's locomotive pictures, taller to balance the fields. */
    private static final int PICTURE_WIDTH = 278;
    private static final int PICTURE_HEIGHT = 150;

    /** What a test answers the unsaved-changes question with: 0 Save, 1 Discard, 2 Cancel, or null to ask. */
    public static Integer unsavedAnswerForTest;

    /** The longest locomotive name, kept on the window side (no limit from the station). */
    public static final Integer MAX_LOC_NAME_DATABASE = 30;

    /** What the window and its tabs ask of the main window (FR-259). */
    public interface Main extends LocomotiveEditRule.Main, org.traincontrol.gui.util.FeatureMain.WithSetup
    {
        boolean isCentralStationConnected();
        java.util.concurrent.ExecutorService getImageLoader();
        ImageIcon getLocIcon(String url, int size, int maxHeight) throws java.io.IOException;
        void clearLocIcon(Locomotive l);
        LocomotiveIconActions locIconActions();
        LocomotiveActions locomotiveActions();
        boolean openLocomotiveSettings(Locomotive l, Tab tab, Integer function);
        void pressFromWindow(java.awt.Window from, Runnable handler);
        void recordInTheSetup(Locomotive l, Map<String, Object> values);
        void recordPresetSpeedInTheSetup(Locomotive l);
        void repaintAutoLocList(boolean external);
        void repaintLoc(boolean force, List<Locomotive> updatedLocs);
        void pressIsActive(org.traincontrol.automationui.AutonomySession setup, Locomotive train, boolean active);
        void syncAndFollow();
        void syncLocomotiveFrom(Locomotive l, java.awt.Component asked, Runnable after);
        void applyTrainLength(Locomotive l, int units);
        boolean anEditorIsOpenOrOnItsWay();
        void faceTrain(Component over, TileKey tile, Side facing);
        boolean canTrainLandOn(String locomotive, TileKey to);
        /** The diagram's own placement, or its take-off where `to` is null; false where nothing was changed (FR-366). */
        boolean placeAtSave(Locomotive train, TileKey to, int length, BooleanSupplier write);
        boolean refuseWhileEditorOpen(java.awt.Window asked);
        /** The setup as it is now, never built here: null until built, and while it cannot be read. */
        AutonomySession autonomySession();
        boolean isAlwaysOnTop();
        Locomotive getCopyTarget();
        ImageIcon getLocIcon(String url, int size) throws java.io.IOException;
        void fireFunction(Locomotive l, int fn, boolean state);
        boolean refuseWhileARouteDrivesIt(java.awt.Component source, String name);
        boolean refuseALinkOrSyncWhileEditorOpen(java.awt.Component source);
    }
    private final Main main;
    private Locomotive loc;

    private final JTabbedPane tabs = new JTabbedPane();
    private final JPanel content = new JPanel(new BorderLayout());
    private final JPanel footer = new JPanel(new BorderLayout());
    /** The lock strip: its sentence wraps at the window's width, drawn as HTML, and never widens the window. */
    private final JLabel strip = new JLabel()
    {
        // The watch says the same sentence every second: the HTML is made again only for a new one
        @Override
        public void setText(String text)
        {
            if (text != null && text.equals(getText())) return;

            super.setText(text);

            if (text != null && !text.isEmpty())
            {
                putClientProperty(BasicHTML.propertyKey, BasicHTML.createHTMLView(this, "<html>"
                    + text.replace("&", "&amp;").replace("<", "&lt;") + "</html>"));
            }
        }

        @Override
        public Dimension getPreferredSize()
        {
            Dimension asked = super.getPreferredSize();
            View html = (View) getClientProperty(BasicHTML.propertyKey);
            Insets in = getInsets();

            if (html != null && getWidth() > 0)
            {
                html.setSize(getWidth() - in.left - in.right, 0);
                asked.height = (int) Math.ceil(html.getPreferredSpan(View.Y_AXIS)) + in.top + in.bottom;
            }

            asked.width = 1;

            return asked;
        }

        // A new width wraps the sentence anew: laid out again for the height that takes, once this layout is done (one
        // asked for during it is lost)
        @Override
        public void setBounds(int x, int y, int width, int height)
        {
            boolean wider = width != getWidth();

            super.setBounds(x, y, width, height);

            if (wider) SwingUtilities.invokeLater(this::revalidate);
        }
    };

    /** Under the lock strip, when the warning triangle was clicked: who else has this address and decoder (OB-417). */
    private final JPanel sharedStrip = new JPanel(new BorderLayout());
    private final JLabel sharedText = new JLabel();
    private List<String> sharers = Collections.emptyList();
    private boolean sharedOpen;

    private final JButton save = footerButton(I18n.t("loc.ui.settingsSave"), "settings.save");
    private final JButton cancel = footerButton(I18n.t("ui.cancel"), "settings.cancel");

    private LocomotiveTab locomotiveTab;
    private LocomotiveFunctionsTab functionsTab;
    private NotesTab notesTab;
    private MultiUnitTab multiUnitTab;
    private AutonomyTab autonomyTab;
    private boolean blocked;

    /** Whether the unsaved-changes question is up. */
    private boolean asking;

    /** Whether this opening of the window has written the duplicate report to the log. */
    private boolean reported;

    /** Whether the window is Add Locomotive's: no locomotive yet, the first tab alone and Add for Save. */
    private boolean adding;

    /** The least width that keeps Basic Settings, the tab strip and the Multi-Unit list whole, as `fit` measured it. */
    private int least;

    /** Asks the rule again every second while the window is open: a run starting or stopping raises no single event. */
    private final Timer watch = new Timer(1000, e -> refresh());

    public LocomotiveSettingsWindow(Main main)
    {
        this.main = main;

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter()
        {
            @Override
            public void windowClosing(WindowEvent e)
            {
                closeAsking();
            }
        });

        ApplicationLook.applyWindowIcon(this);

        strip.setName("settings.strip");
        sharedStrip.setName("settings.sharedStrip");
        sharedText.setName("settings.sharedText");

        for (JLabel line : new JLabel[] { strip, sharedText })
        {
            line.setOpaque(true);
            line.setBackground(STRIP_BACKGROUND);
            line.setForeground(STRIP_TEXT);
        }

        strip.setVisible(false);
        sharedStrip.setVisible(false);
        sharedStrip.setBackground(STRIP_BACKGROUND);
        strip.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        sharedText.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));

        JButton closeShared = new JButton("✕");

        closeShared.setName("settings.sharedClose");
        closeShared.setToolTipText(I18n.t("autosetup.ui.stationClose"));
        closeShared.setFocusable(false);
        closeShared.setCursor(HandPointer.cursor());
        closeShared.setForeground(STRIP_TEXT);
        closeShared.putClientProperty("JButton.buttonType", "toolBarButton");
        closeShared.addActionListener(e -> showShared(false));

        sharedStrip.add(sharedText, BorderLayout.CENTER);
        sharedStrip.add(closeShared, BorderLayout.EAST);

        tabs.setName("settings.tabs");

        // The application's compact tabs show the title of the chosen tab only; these keep every title beside its icon
        tabs.putClientProperty("JTabbedPane.tabWidthMode", "preferred");

        save.addActionListener(e -> save());
        cancel.addActionListener(e -> closeAsking());

        // Save, then Cancel, at the bottom right, spaced as the route editor's are
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));

        // What Save does for every tab, as a mark beside it
        buttons.add(InfoMark.label(I18n.t("loc.ui.settingsKeptHere")));
        buttons.add(save);
        buttons.add(cancel);

        footer.setBorder(BorderFactory.createEmptyBorder(6, PAD, PAD, PAD));
        footer.add(buttons, BorderLayout.EAST);

        JPanel top = new JPanel(new BorderLayout());

        top.add(strip, BorderLayout.NORTH);
        top.add(sharedStrip, BorderLayout.CENTER);

        content.add(top, BorderLayout.NORTH);
        content.add(tabs, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);

        setContentPane(content);

        // Escape is Cancel, Control+Enter is Save (FR-200)
        getRootPane().registerKeyboardAction(e -> closeAsking(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> save.doClick(0), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,
            java.awt.event.InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);

        setAlwaysOnTop(main.isAlwaysOnTop());
    }

    private static JButton footerButton(String text, String name)
    {
        JButton b = new JButton(text);

        b.setFont(BUTTON_FONT);
        b.setName(name);

        return b;
    }

    /**
     * Points the window at a locomotive and shows a tab.  The same locomotive keeps what was typed; another one asks
     * first when there is something typed.
     *
     * @param function the function to show on the Functions tab, or null
     * @return false when the operator canceled the question about unsaved changes
     */
    public boolean aim(Locomotive l, Tab tab, Integer function)
    {
        if ((adding || loc != null && loc != l) && isDirty() && !settleUnsaved()) return false;

        if (adding || loc != l)
        {
            adding = false;
            loc = l;

            build();
        }

        tabs.setSelectedIndex(tab.ordinal());

        watch.start();

        if (function != null && tab == Tab.FUNCTIONS) functionsTab.select(function);

        refresh();
        reportDuplicatesOnce();

        return true;
    }

    /**
     * Points the window at a locomotive still to be made, with blank fields; asks first when there is something typed.
     *
     * @return false when the operator canceled the question about unsaved changes
     */
    public boolean aimAtANewLocomotive()
    {
        if (isDirty() && !settleUnsaved()) return false;

        loc = null;
        adding = true;

        build();

        watch.start();

        refresh();
        reportDuplicatesOnce();

        return true;
    }

    /** The first check of an opening also writes the whole-database duplicate report to the log. */
    private void reportDuplicatesOnce()
    {
        if (reported) return;

        reported = true;
        main.locomotiveActions().reportDuplicates();
    }

    /** @return the locomotive the window is showing, or null */
    public Locomotive getLocomotive()
    {
        return loc;
    }

    /** Builds the tabs afresh from the locomotive, or the first tab alone for one still to be made. */
    private void build()
    {
        tabs.removeAll();

        sharers = Collections.emptyList();
        sharedOpen = false;
        sharedStrip.setVisible(false);

        locomotiveTab = new LocomotiveTab();
        locomotiveTab.setBorder(BorderFactory.createEmptyBorder(PAD, PAD, PAD, PAD));

        save.setText(I18n.t(adding ? "ui.add" : "loc.ui.settingsSave"));

        // One width, so the two buttons share an edge, measured again as Save's text changes
        save.setPreferredSize(null);
        cancel.setPreferredSize(null);

        Dimension both = new Dimension(Math.max(save.getPreferredSize().width, cancel.getPreferredSize().width),
            save.getPreferredSize().height);

        save.setPreferredSize(both);
        cancel.setPreferredSize(both);

        // Add shows the first tab's content with no tab strip: one tab alone only takes room
        if (adding)
        {
            showInTheMiddle(locomotiveTab);
            setTitle(I18n.t("loc.ui.addLocomotive"));
            showStrip(false);
            fit();

            return;
        }

        showInTheMiddle(tabs);
        tabs.addTab(I18n.t("loc.ui.settingsTabLocomotive"), TabIcons.locomotive(), locomotiveTab);

        functionsTab = new LocomotiveFunctionsTab(main, loc, this::changed);
        notesTab = new NotesTab();
        multiUnitTab = new MultiUnitTab();
        autonomyTab = new AutonomyTab();

        for (JPanel tab : new JPanel[] { functionsTab, notesTab, multiUnitTab, autonomyTab })
        {
            tab.setBorder(BorderFactory.createEmptyBorder(PAD, PAD, PAD, PAD));
        }

        // The other tabs' controls carry a 4 pixel inset of their own: the table and its buttons line up with them
        functionsTab.setBorder(BorderFactory.createEmptyBorder(PAD + 4, PAD + 4, PAD + 4, PAD + 4));

        tabs.addTab(I18n.t("loc.ui.settingsTabFunctions"), TabIcons.functions(), functionsTab);
        tabs.addTab(I18n.t("loc.ui.settingsTabNotes"), TabIcons.notes(), notesTab);
        tabs.addTab(I18n.t("loc.ui.settingsTabMultiUnit"), TabIcons.multiUnit(), multiUnitTab);
        tabs.addTab(I18n.t("loc.ui.settingsTabAutonomy"), TabIcons.autonomy(), autonomyTab);

        setTitle(I18n.f("loc.ui.settingsTitle", loc.getName()));

        // The strip is up before the window is sized, so a locked window opens with its tabs whole
        String reason = LocomotiveEditRule.stripFor(main, loc);

        if (reason != null) strip.setText(reason);

        showStrip(reason != null);

        fit();
    }

    /** Puts what the window shows between the strips and the footer: the tab strip, or Add's one page. */
    private void showInTheMiddle(Component what)
    {
        Component now = ((BorderLayout) content.getLayout()).getLayoutComponent(BorderLayout.CENTER);

        if (now == what) return;

        if (now != null) content.remove(now);

        content.add(what, BorderLayout.CENTER);
        content.revalidate();
    }

    private void showStrip(boolean up)
    {
        strip.setVisible(up);
    }

    /** What the tab found: every other locomotive at the typed address and decoder.  None puts the strip away. */
    private void setSharers(List<String> names)
    {
        sharers = names;

        if (names.isEmpty()) sharedOpen = false;

        showShared(sharedOpen);
    }

    /** Puts the shared-address strip up or away, and grows or shrinks the window by its height. */
    private void showShared(boolean up)
    {
        sharedOpen = up && !sharers.isEmpty();

        if (sharedOpen)
        {
            sharedText.setText("<html><div style='width:360px'>"
                + I18n.f("loc.ui.settingsAlsoUsedBy", String.join(", ", sharers)).replace("&", "&amp;").replace("<", "&lt;")
                + "</div></html>");
        }

        if (sharedStrip.isVisible() == sharedOpen && !sharedOpen) return;

        int before = sharedStrip.isVisible() ? sharedStrip.getHeight() : 0;

        sharedStrip.setVisible(sharedOpen);
        getContentPane().validate();

        int after = sharedOpen ? sharedStrip.getPreferredSize().height : 0;

        if (isShowing() && (getExtendedState() & Frame.MAXIMIZED_BOTH) == 0 && before != after)
        {
            // The least height follows the strip first, or a stale one holds the window at its old height
            int height = getHeight();
            keepTheRowsWhole();
            setSize(getWidth(), height + after - before);
        }
    }

    private void fit()
    {
        boolean first = !isVisible();

        // The last build's least width would hold the window wider than this one opens
        setMinimumSize(null);
        pack();

        // Again with the strip up: its wrapped height is known once it has a width
        if (strip.isVisible()) pack();

        // Measured here, where the tabs are built, and not on the watch's every tick: measuring resizes the strip, and
        // lays every tab out as wide as it, so the strip goes last.  Basic Settings at its least keeps its labels whole.
        least = Math.max(locomotiveTab.getMinimumSize().width + getWidth() - locomotiveTab.getWidth(),
            footer.getPreferredSize().width + getWidth() - footer.getWidth());

        if (!adding)
        {
            if (multiUnitTab.members != null) least = Math.max(least, getWidth() + multiUnitTab.members.shortfall());

            least = Math.max(least, tabsOnOneRow() + getWidth() - tabs.getWidth());
        }

        keepTheRowsWhole();

        if (first) setLocationRelativeTo(main.frame());
    }

    /**
     * The window is never narrower than Basic Settings with its labels whole, the footer, its tabs on one row, the
     * Multi-Unit list's columns beside its scroll bar, or the Functions tab's button row, so its two groups cannot
     * overlap; nor shorter than its strips, footer and tab strip around the tallest tab's least height.  All are
     * measured, so this holds in every language and at every scale.
     */
    private void keepTheRowsWhole()
    {
        int buttons = adding ? 0 : functionsTab.buttonRowWidth() + getWidth() - functionsTab.getWidth();
        Component middle = adding ? locomotiveTab : tabs;

        setMinimumSize(new Dimension(Math.max(buttons, least),
            getHeight() - middle.getHeight() + middle.getMinimumSize().height));
    }

    /** How wide the tab strip is with every tab on one row: it is laid out once wide enough for them, then put back. */
    private int tabsOnOneRow()
    {
        Rectangle was = tabs.getBounds();

        tabs.setSize(Short.MAX_VALUE, Math.max(was.height, 1));
        tabs.doLayout();

        Rectangle first = tabs.getBoundsAt(0);
        Rectangle last = tabs.getBoundsAt(tabs.getTabCount() - 1);

        tabs.setBounds(was);
        tabs.doLayout();

        // The strip's margin on the right is the one on its left
        return last.x + last.width + first.x;
    }

    /** Re-reads the moving rule and the locomotive: the window is told whenever either may have changed. */
    public void refresh()
    {
        if (adding)
        {
            changed();

            return;
        }

        if (loc == null) return;

        String reason = LocomotiveEditRule.stripFor(main, loc);

        blocked = reason != null;

        if (blocked) strip.setText(reason);

        if (strip.isVisible() != blocked) showStrip(blocked);

        locomotiveTab.setBlocked(blocked);
        locomotiveTab.refreshSync();
        locomotiveTab.refreshPicture();
        functionsTab.setBlocked(blocked);
        functionsTab.refresh();
        autonomyTab.followFacing();
        if (multiUnitTab.members != null) multiUnitTab.members.refreshNames();

        // The strip takes its room from the tabs, laid out first so the least height counts it at once: the window is
        // not resized under the operator unless it is at its least
        getContentPane().validate();
        keepTheRowsWhole();
        changed();
    }

    /** Whether the window is showing anything the operator has typed and not saved. */
    boolean isDirty()
    {
        if (adding) return locomotiveTab.isDirty();

        return locomotiveTab != null && (locomotiveTab.isDirty() || functionsTab.isDirty() || notesTab.panel.isDirty()
            || multiUnitTab.isDirty() || autonomyTab.isDirty());
    }

    /** Whether the open window holds Autonomy tab typing not saved, which no run may start under. */
    public boolean holdsUnsavedAutonomyWork()
    {
        return !adding && autonomyTab != null && isDisplayable() && autonomyTab.isDirty();
    }

    private void changed()
    {
        // Add is always pressable: it refuses a blank name and says why
        save.setEnabled(adding || isDirty() && !blocked);
    }

    /** The X, Escape and Cancel: closes, asking first what to do with typing that is not saved (MT-939). */
    void closeAsking()
    {
        if (isDirty() && !settleUnsaved()) return;

        close();
    }

    /** Closes the window, throwing away what was typed. */
    public void close()
    {
        loc = null;
        adding = false;
        dispose();
    }

    @Override
    public void dispose()
    {
        watch.stop();

        reported = false;

        super.dispose();
    }

    /**
     * The application's exit asks this: whether a window holding unsaved work may be closed.
     *
     * @return true when the exit may carry on
     */
    public boolean maySettleBeforeExit()
    {
        return !isDirty() || settleUnsaved();
    }

    /** Out of the taskbar and in front: a door opened it, or its question is about to ask over it. */
    public void bringBack()
    {
        setExtendedState(getExtendedState() & ~Frame.ICONIFIED);
        setVisible(true);
        toFront();
    }

    /**
     * Asks what to do with unsaved typing, over this window alone so the main window's Stop stays live; a second ask
     * while it is up only brings it forward.  True when the caller may go on.
     */
    private boolean settleUnsaved()
    {
        if (asking)
        {
            bringBack();

            return false;
        }

        bringBack();

        int answer;

        if (unsavedAnswerForTest != null)
        {
            answer = unsavedAnswerForTest;
        }
        else
        {
            Object[] options = { I18n.t("loc.ui.settingsSave"), I18n.t("loc.ui.settingsDiscard"), I18n.t("ui.cancel") };

            JOptionPane pane = new JOptionPane(I18n.f("loc.ui.settingsUnsaved", adding ? I18n.t("loc.ui.addLocomotive")
                : loc.getName()), JOptionPane.QUESTION_MESSAGE, JOptionPane.YES_NO_CANCEL_OPTION, null, options,
                options[2]);

            javax.swing.JDialog question = pane.createDialog(this, I18n.t("route.ui.titleDiscardChanges"));

            question.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);

            asking = true;

            try
            {
                // Meanwhile the main window's doors speak over the main window, not the window whose door asked
                main.pressFromWindow(null, () -> question.setVisible(true));
            }
            finally
            {
                asking = false;
                question.dispose();
            }

            answer = java.util.Arrays.asList(options).indexOf(pane.getValue());
        }

        if (answer == 0) return write();

        return answer == 1;
    }

    /** Save: writes, and closes when it went through.  Add stays open, on the locomotive it made. */
    void save()
    {
        if (adding)
        {
            add();

            return;
        }

        if (write()) close();
    }

    /** Makes the locomotive typed on the first tab, and shows it with all its tabs. */
    private boolean add()
    {
        Locomotive made = main.locomotiveActions().addLocomotive(this, locomotiveTab.name.getText(),
            locomotiveTab.address.getText(), (decoderType) locomotiveTab.decoder.getSelectedItem());

        if (made == null) return false;

        adding = false;

        return aim(made, Tab.LOCOMOTIVE, null);
    }

    /**
     * Writes everything typed onto the locomotive.  Each refusal is asked before the first write, in this order: the
     * moving rule, autonomy, a blank address, routes and the multi-unit, then the name; the multi-unit's again after
     * the rest is written, and refused there the window stays dirty and the next Save writes it all again.
     *
     * @return true when everything went through
     */
    boolean write()
    {
        if (adding) return add();

        if (loc == null) return false;

        stopEditing();

        if (LocomotiveEditRule.refuseIfNotEditable(main, loc, this))
        {
            refresh();
            return false;
        }

        // The Autonomy tab writes into the setup, which no edit touches during a run
        if (autonomyTab.isDirty() && main.refuseWhileARunHoldsTheSetup(this)) return false;

        boolean identity = locomotiveTab.identityChanged();
        boolean members = multiUnitTab.isDirty();

        String address = locomotiveTab.addressText();

        // Blank would read as "no change" below
        if (identity && address != null && address.trim().isEmpty())
        {
            JOptionPane.showMessageDialog(this, I18n.t("loc.errorAddressNotNumeric"));

            return false;
        }

        if (identity && main.refuseWhileARouteDrivesIt(this, loc.getName())) return false;

        if (members && main.locomotiveActions().refuseMultiUnitEdit(this, loc, multiUnitTab.chosen().keySet()))
            return false;

        // A Central Station multi-unit takes no members: changeLocAddress's refusal, asked before anything is written
        if (members && !multiUnitTab.chosen().isEmpty() && locomotiveTab.decoderToWrite() == decoderType.MULTI_UNIT)
        {
            JOptionPane.showMessageDialog(this, I18n.t("loc.changeToMultiUnitNotAllowed"));

            return false;
        }

        // Nor a member the Save leaves at the typed address and decoder (the sharers, by their names now): a consist on
        // one address
        if (identity || members) locomotiveTab.warnAboutTheSameAddress();

        for (String member : (members ? multiUnitTab.chosen() : loc.getLinkedLocomotiveNames()).keySet())
        {
            if (sharers.contains(member))
            {
                JOptionPane.showMessageDialog(this, I18n.f("loc.errorLinkSameAddress", loc.getName(), member));

                return false;
            }
        }

        // Nor, for a member, its head
        Locomotive head = main.getModel().isLocLinkedToOthers(loc);

        if (head != null && sharers.contains(head.getName()))
        {
            JOptionPane.showMessageDialog(this, I18n.f("loc.errorLinkSameAddress", head.getName(), loc.getName()));

            return false;
        }

        // Only what the operator changed from the loaded values: another door may have changed the rest since
        return !identity ? autonomyTab.move(() -> writeTheRest(members)) : main.locomotiveActions().writeNameAndAddress(this, loc,
            locomotiveTab.nameChanged() ? locomotiveTab.name.getText() : null, address, locomotiveTab.decoderToWrite(),
            write -> autonomyTab.move(() -> write.getAsBoolean() && writeTheRest(members)));
    }

    /** Writes every field but the name, the address and the train's place; false where something was refused. */
    private boolean writeTheRest(boolean members)
    {
        setTitle(I18n.f("loc.ui.settingsTitle", loc.getName()));

        if (locomotiveTab.speedChanged())
        {
            loc.setPreferredSpeed(locomotiveTab.speedValue());

            main.recordPresetSpeedInTheSetup(loc);
        }

        if (functionsTab.isDirty())
        {
            boolean reset = functionsTab.resets();

            functionsTab.apply();

            main.repaintLoc(true, null);

            if (reset) new Thread(main::syncAndFollow).start();
        }

        if (notesTab.panel.isDirty()) notesTab.panel.apply(loc);

        if (autonomyTab.isDirty()) autonomyTab.apply();

        if (members && !main.locomotiveActions().applyLinkedLocomotives(this, loc, multiUnitTab.chosen())) return false;

        return true;
    }

    /**
     * The Sync button: syncs the locomotive with the Central Station at once, not on Save, then reloads the whole window
     * from it.  Typing not saved is asked about first, as Close does.
     */
    private void syncNow()
    {
        final Locomotive target = loc;

        if (target == null || main.refuseALinkOrSyncWhileEditorOpen(this)) return;

        if (isDirty() && !settleUnsaved()) return;

        main.syncLocomotiveFrom(target, this, () -> afterSync(target));
    }

    /** After the manual Sync renamed or re-addressed its locomotive, reloads unless typing waits to be saved (FR-249). */
    void followTheSync()
    {
        if (loc != null && !adding && !isDirty() && (!loc.getName().equals(locomotiveTab.loadedName)
            || !Integer.toString(loc.getAddress()).equals(locomotiveTab.loadedAddress))) afterSync(loc);
    }

    private void afterSync(Locomotive synced)
    {
        if (loc != synced || adding || !isDisplayable()) return;

        int shown = tabs.getSelectedIndex();
        Dimension size = getSize();

        build();

        tabs.setSelectedIndex(shown);
        setSize(size);
        refresh();
    }

    private void stopEditing()
    {
        functionsTab.commitEdit();
    }

    // ------------------------------------------------------------------------------------------------------------

    /** A field's label: black, under a blue section heading. */
    private static JLabel label(String text)
    {
        return UiStyle.label(text);
    }

    /** A number spinner whose typed value counts as it is typed, as a text box's does, not only on Enter or leaving it. */
    private static JSpinner typedAtOnce(JSpinner spinner)
    {
        if (spinner.getEditor() instanceof JSpinner.DefaultEditor)
        {
            javax.swing.JFormattedTextField field = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();

            if (field.getFormatter() instanceof DefaultFormatter)
            {
                ((DefaultFormatter) field.getFormatter()).setCommitsOnValidEdit(true);
            }
        }

        return spinner;
    }

    /**
     * The first tab: picture, name, decoder, address and preset speed, with the trash can and the duplicate-address
     * warning.  For a locomotive still to be made, the name, the decoders Add Locomotive offers and the address alone.
     */
    private final class LocomotiveTab extends JPanel
    {
        final JTextField name = new JTextField(16);
        final JComboBox<decoderType> decoder = new JComboBox<>(adding
            ? new decoderType[] { decoderType.MFX, decoderType.MM2, decoderType.DCC } : decoderType.values());
        final JTextField address = new JTextField(16);
        final AddressModel addressModel = new AddressModel();
        final JSpinner addressSpinner = new JSpinner(addressModel);
        final JSpinner speed = typedAtOnce(new JSpinner(new SpinnerNumberModel(0, 0, 100, 1)));
        final JLabel sameAddress = new JLabel();
        final JButton sync = new JButton(I18n.t("loc.ui.menuSyncCentralStation"));
        final JLabel picture = new JLabel("", JLabel.CENTER);
        final JButton trash = new JButton(RowIcons.trash(18));
        final JLabel wrench = new JLabel(new LocomotiveIconActions.WrenchMark());
        final JLabel crop = new JLabel(new LocomotiveIconActions.CropMark());
        final JLabel revert = new JLabel(new LocomotiveIconActions.RevertMark());
        final CurrentKeyRow.Pill source = new CurrentKeyRow.Pill(new Color(208, 208, 208), new Color(64, 64, 64));

        private final String loadedName = adding ? "" : loc.getName();
        private final String loadedAddress = adding ? "" : Integer.toString(loc.getAddress());

        // DCC is what Add Locomotive started on
        private final decoderType loadedDecoder = adding ? decoderType.DCC : loc.getDecoderType();
        private final int loadedSpeed = adding ? 0 : loc.getPreferredSpeed();
        private String shownPicture = "";

        /** The picture on screen, which the pill and the marks belong to; shownPicture is the one asked for. */
        private String onScreen = "";

        LocomotiveTab()
        {
            super(new GridBagLayout());

            name.setText(loadedName);
            address.setText(loadedAddress);
            decoder.setSelectedItem(loadedDecoder);
            speed.setValue(loadedSpeed);

            // The decoder shows each type's user label, not the enum's name
            decoder.setRenderer(new javax.swing.DefaultListCellRenderer()
            {
                @Override
                public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                    boolean selected, boolean focus)
                {
                    return super.getListCellRendererComponent(list,
                        value == decoderType.MULTI_UNIT ? I18n.t("loc.multiUnit") : value, index, selected, focus);
                }
            });

            name.setName("settings.name");
            sameAddress.setName("settings.sameAddress");
            decoder.setName("settings.decoder");
            address.setName("settings.address");
            speed.setName("settings.speed");
            trash.setName("settings.trash");
            wrench.setName("settings.wrench");
            crop.setName("settings.crop");
            revert.setName("settings.revert");
            picture.setName("settings.picture");
            source.setName("settings.pictureSource");

            // Always the icon's size, so the row does not change width when the triangle appears
            sameAddress.setPreferredSize(new Dimension(RowIcons.warning(16).getIconWidth() + 4,
                RowIcons.warning(16).getIconHeight()));
            sameAddress.addMouseListener(OnMouse.released(e ->
            {
                if (sameAddress.getIcon() != null) showShared(true);
            }));

            sync.setName("settings.sync");
            sync.setFont(BUTTON_FONT);
            sync.setFocusable(false);
            sync.addActionListener(e -> syncNow());

            // The spinner is as tall as the fields above it
            speed.setPreferredSize(new Dimension(speed.getPreferredSize().width, name.getPreferredSize().height));

            DocumentListener tell = OnTextEdit.tell(this::typed);

            name.getDocument().addDocumentListener(tell);
            address.getDocument().addDocumentListener(tell);

            // Digits, or hex, and six characters at most
            address.addKeyListener(new KeyAdapter()
            {
                @Override
                public void keyReleased(KeyEvent e)
                {
                    TypedText.validateInt(e, true);
                    TypedText.limitLength(e, 6);
                }
            });
            decoder.addActionListener(e ->
            {
                if (!adding)
                {
                    int count = MarklinLocomotive.getMaxNumF(chosenDecoder());

                    functionsTab.showCount(count);
                    autonomyTab.showCount(count);
                }

                typed();
            });
            speed.addChangeListener(e -> typed());

            // Add Locomotive's limit on a new name; a rename is refused at Save instead
            if (adding)
            {
                name.addKeyListener(new KeyAdapter()
                {
                    @Override
                    public void keyReleased(KeyEvent e)
                    {
                        TypedText.limitLength(e, MAX_LOC_NAME_DATABASE);
                    }
                });
            }

            // The picture and the marks that change it, which apply at once.
            picture.setPreferredSize(new Dimension(PICTURE_WIDTH, PICTURE_HEIGHT));
            picture.setBorder(BorderFactory.createLineBorder(new Color(204, 204, 204)));
            picture.setLayout(new BorderLayout());

            JPanel corner = new JPanel(new BorderLayout());
            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 2));

            corner.setOpaque(false);
            left.setOpaque(false);
            left.add(wrench);
            left.add(revert);
            corner.add(left, BorderLayout.WEST);
            corner.add(crop, BorderLayout.EAST);
            picture.add(corner, BorderLayout.NORTH);

            mark(wrench, noted(I18n.t("loc.ui.menuSetLocalLocomotiveIcon")), e -> main.locIconActions().setLocIcon(loc, e));
            mark(crop, noted(I18n.t("loc.ui.tooltip.recrop")), e -> main.locIconActions().recropLocIcon(loc, LocomotiveSettingsWindow.this));
            mark(revert, noted(I18n.t("loc.ui.menuClearLocalLocomotiveIcon")), e -> main.clearLocIcon(loc));

            // They come with the first picture
            crop.setVisible(false);
            revert.setVisible(false);

            trash.setToolTipText(I18n.t("loc.ui.menuDeleteFromDatabase"));
            trash.setFocusable(false);
            trash.setCursor(HandPointer.cursor());
            trash.setBorderPainted(false);
            trash.setContentAreaFilled(false);
            trash.addActionListener(e -> delete());

            final Insets edge = new Insets(4, 4, 4, 6);
            final Insets inner = new Insets(4, 4, 4, 6);

            GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = inner;
            gbc.anchor = GridBagConstraints.WEST;

            gbc.gridx = 0;
            gbc.gridy = 0;
            gbc.gridwidth = 2;
            gbc.insets = edge;
            add(UiStyle.heading(I18n.t("loc.ui.settingsNameAndAddress")), gbc);
            gbc.gridwidth = 1;

            if (!adding)
            {
                // The picture's heading starts where the picture does, the source's pill ends where it does.  The row
                // is always the pill's height, and the cell's insets give back what the pill adds, so nothing below
                // moves.
                JLabel heading = UiStyle.heading(I18n.t("loc.ui.settingsLocomotiveIcon"));
                JPanel headingRow = new JPanel(new BorderLayout(8, 0));
                int spare = Math.max(0, CurrentKeyRow.PILL_HEIGHT - heading.getPreferredSize().height);

                headingRow.setOpaque(false);
                headingRow.add(heading, BorderLayout.WEST);
                headingRow.add(Box.createVerticalStrut(CurrentKeyRow.PILL_HEIGHT), BorderLayout.CENTER);
                headingRow.add(source, BorderLayout.EAST);

                gbc.gridx = 3;
                gbc.insets = new Insets(4 - spare / 2, 6, 4 - (spare - spare / 2), 4);
                gbc.anchor = GridBagConstraints.NORTHWEST;
                gbc.fill = GridBagConstraints.HORIZONTAL;
                add(headingRow, gbc);

                // Sync is a locomotive's own (Add has none yet): under the picture, at its left edge; the picture
                // takes the column's width
                JPanel syncRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
                syncRow.setOpaque(false);
                syncRow.add(sync);
                syncRow.add(Box.createHorizontalStrut(4));
                syncRow.add(InfoMark.label(I18n.t("loc.ui.settingsSyncHint")));

                JPanel pictureColumn = new JPanel(new BorderLayout(0, 6));
                pictureColumn.setOpaque(false);
                pictureColumn.setName("settings.pictureColumn");
                pictureColumn.add(picture, BorderLayout.CENTER);
                pictureColumn.add(syncRow, BorderLayout.SOUTH);

                gbc.gridy = 1;
                gbc.gridheight = 9;
                add(pictureColumn, gbc);

                gbc.fill = GridBagConstraints.NONE;
                gbc.gridheight = 1;
                gbc.anchor = GridBagConstraints.WEST;
            }

            JComponent[] fields = { name, decoder, address };
            String[] labels = { "ui.name", "loc.ui.decoderType", "layout.ui.address" };

            for (int i = 0; i < fields.length; i++)
            {
                JComponent labelCell = label(I18n.t(labels[i]));
                JComponent fieldCell = fields[i];

                if (fields[i] == address)
                {
                    // The duplicate warning sits beside the label, its room always held so the columns never shift
                    // (OB-417); the (i) ends where the dropdown above ends, so the field is shortened by its width
                    JPanel labelRow = new JPanel(new BorderLayout(4, 0));
                    labelRow.setOpaque(false);
                    labelRow.add(labelCell, BorderLayout.WEST);
                    labelRow.add(sameAddress, BorderLayout.CENTER);
                    labelCell = labelRow;

                    JLabel addressHint = InfoMark.label(I18n.t("loc.ui.settingsAddressHint"));

                    addressHint.setName("settings.addressHint");
                    addressSpinner.setEditor(address);
                    addressSpinner.setName("settings.addressSpinner");

                    // The number starts as far in as the name's does (OB-442)
                    address.setBorder(BorderFactory.createEmptyBorder(0,
                        name.getInsets().left - addressSpinner.getInsets().left, 0, 0));
                    addressSpinner.setPreferredSize(new Dimension(name.getPreferredSize().width
                        - addressHint.getPreferredSize().width - 4, name.getPreferredSize().height));

                    JPanel addressRow = new JPanel(new BorderLayout(4, 0));
                    addressRow.setOpaque(false);
                    addressRow.add(addressSpinner, BorderLayout.CENTER);
                    addressRow.add(addressHint, BorderLayout.EAST);
                    fieldCell = addressRow;
                }

                gbc.gridy = i + 1;
                gbc.gridx = 0;
                gbc.weightx = 0;
                gbc.fill = GridBagConstraints.NONE;
                gbc.insets = edge;
                add(labelCell, gbc);
                gbc.gridx = 1;
                gbc.fill = GridBagConstraints.HORIZONTAL;
                gbc.insets = inner;
                add(fieldCell, gbc);
            }

            gbc.fill = GridBagConstraints.NONE;
            gbc.gridx = 1;
            gbc.gridy = 4;

            if (adding)
            {
                gbc.gridy = 5;
                gbc.weighty = 1;
                add(new JLabel(), gbc);

                // The window's spare width goes right of the fields, as on the other tab (OB-470)
                gbc.gridx = 2;
                gbc.gridy = 1;
                gbc.weightx = 1;
                gbc.weighty = 0;
                add(new JLabel(), gbc);

                warnAboutTheSameAddress();

                return;
            }

            gbc.gridx = 0;
            gbc.gridy = 6;
            gbc.gridwidth = 2;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            // As much air under the line as over it, with the heading's own top inset
            gbc.insets = new Insets(6, 4, 6, 6);
            add(new javax.swing.JSeparator(), gbc);
            gbc.gridwidth = 1;
            gbc.fill = GridBagConstraints.NONE;

            gbc.gridy = 7;
            gbc.gridwidth = 2;
            gbc.insets = edge;
            add(UiStyle.heading(I18n.t("loc.ui.settingsCustomizeBehavior")), gbc);
            gbc.gridwidth = 1;

            gbc.gridy = 8;
            add(label(I18n.t("loc.ui.settingsPresetSpeed")), gbc);
            gbc.gridx = 1;
            gbc.insets = inner;
            JPanel speedRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            speedRow.setOpaque(false);
            speedRow.add(speed);
            speedRow.add(Box.createHorizontalStrut(4));
            speedRow.add(new JLabel("%"));
            speedRow.add(Box.createHorizontalStrut(8));
            speedRow.add(InfoMark.label(I18n.t("loc.ui.settingsPresetSpeedHint")));
            add(speedRow, gbc);

            // The room between the fields and the picture, and the rest of the tab below
            gbc.gridx = 2;
            gbc.gridy = 1;
            gbc.weightx = 1;
            gbc.insets = new Insets(0, 3, 0, 3);
            add(new JLabel(), gbc);

            gbc.gridx = 0;
            gbc.gridy = 9;
            gbc.weightx = 0;
            gbc.weighty = 1;
            add(new JLabel(), gbc);

            gbc.gridy = 10;
            gbc.weighty = 0;
            gbc.insets = edge;
            gbc.anchor = GridBagConstraints.SOUTHWEST;
            add(trash, gbc);

            warnAboutTheSameAddress();
        }

        /** What a picture mark does, and that it does it at once. */
        private String noted(String what)
        {
            return "<html>" + what.replace("&", "&amp;").replace("<", "&lt;") + "<br>"
                + I18n.t("loc.ui.settingsPictureNote") + "</html>";
        }

        private void mark(JLabel mark, String tip, Consumer<MouseEvent> doThis)
        {
            mark.setToolTipText(tip);
            mark.setCursor(HandPointer.cursor());
            mark.addMouseListener(OnMouse.released(e ->
            {
                // The crop and the revert act on the picture on screen, never on one still on its way (OB-482)
                boolean waiting = mark != wrench && !Objects.equals(onScreen, shownPicture);

                if (!mark.isVisible() || waiting || !moveAllowed()) return;

                doThis.accept(e);
            }));
        }

        /** The rule for the picture's marks and the trash can, asked at the click. */
        boolean moveAllowed()
        {
            return !LocomotiveEditRule.refuseIfNotEditable(main, loc, LocomotiveSettingsWindow.this);
        }

        private void delete()
        {
            if (!moveAllowed()) return;

            main.locomotiveActions().deleteLoc(loc.getName(), LocomotiveSettingsWindow.this);
        }

        decoderType chosenDecoder()
        {
            return (decoderType) decoder.getSelectedItem();
        }

        private void typed()
        {
            addressModel.refresh();
            warnAboutTheSameAddress();
            changed();
        }

        /** A warning, not a refusal: the model allows two locomotives at one address. */
        private void warnAboutTheSameAddress()
        {
            List<String> also = new java.util.ArrayList<>();

            try
            {
                decoderType type = decoderToWrite();
                int typed = Conversion.parseTypedAddress(address.getText().trim(), type == decoderType.MFX);

                for (Locomotive other : main.getModel().getLocomotives())
                {
                    if (other != loc && other.getAddress() == typed && other.getDecoderType() == type)
                    {
                        also.add(other.getName());
                    }
                }
            }
            catch (RuntimeException notANumberYet)
            {
                // Said by Save, if it is still not one then.
            }

            sameAddress.setIcon(also.isEmpty() ? null : RowIcons.warning(16));
            sameAddress.setToolTipText(also.isEmpty() ? null : TooltipText
                .wrapped(I18n.f("loc.ui.settingsAlsoUsedBy", String.join(", ", also))));
            sameAddress.setCursor(also.isEmpty()
                ? Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR) : HandPointer.cursor());

            setSharers(also);
        }

        /** Sync needs a Central Station on the wire; the lock does not matter, it only reads. */
        void refreshSync()
        {
            boolean connected = main.isCentralStationConnected();

            sync.setEnabled(connected);
            sync.setToolTipText(connected ? null : I18n.t("loc.ui.settingsSyncNoStation"));
        }

        /** The address field's arrows: one up or down within the chosen decoder type's range, from a blank as from zero. */
        private final class AddressModel extends javax.swing.AbstractSpinnerModel
        {
            private int typed()
            {
                try
                {
                    return Math.abs(Conversion.parseTypedAddress(address.getText().trim(),
                        decoderToWrite() == decoderType.MFX));
                }
                catch (NumberFormatException blankOrNotANumber)
                {
                    return 0;
                }
            }

            private Object ifValid(int value)
            {
                return MarklinLocomotive.validateNewAddress(decoderToWrite(), value) ? (Object) value : null;
            }

            @Override public Object getValue() { return typed(); }
            @Override public Object getNextValue() { return step(1); }
            @Override public Object getPreviousValue() { return step(-1); }

            /** One step within the range; from outside it, the nearest address inside. */
            private Object step(int by)
            {
                int now = typed();

                if (ifValid(now) != null) return ifValid(now + by);

                while (now > 1 && ifValid(now) == null) now--;

                return ifValid(Math.max(now, 1));
            }

            @Override
            public void setValue(Object value)
            {
                address.setText(String.valueOf(value));
                fireStateChanged();
            }

            void refresh()
            {
                fireStateChanged();
            }
        }

        boolean nameChanged()
        {
            return !name.getText().equals(loadedName);
        }

        /**
         * The address to write: the typed one when it was changed, blank included; the locomotive's own when only the
         * decoder was, since the write needs an address and a sync may have changed it since; null when neither.
         */
        String addressText()
        {
            if (!address.getText().equals(loadedAddress)) return address.getText();

            return decoder.getSelectedItem() != loadedDecoder ? Integer.toString(loc.getAddress()) : null;
        }

        /** The decoder type to write: the chosen one when adding or changed, else the locomotive's own (a sync may have changed it). */
        decoderType decoderToWrite()
        {
            return adding || decoder.getSelectedItem() != loadedDecoder ? chosenDecoder() : loc.getDecoderType();
        }

        boolean identityChanged()
        {
            return !name.getText().equals(loadedName) || !address.getText().equals(loadedAddress)
                || decoder.getSelectedItem() != loadedDecoder;
        }

        boolean speedChanged()
        {
            return speedValue() != loadedSpeed;
        }

        int speedValue()
        {
            return ((Number) speed.getValue()).intValue();
        }

        boolean isDirty()
        {
            return identityChanged() || speedChanged();
        }

        /** Grays what the rule refuses. */
        void setBlocked(boolean m)
        {
            trash.setEnabled(!m);
            wrench.setEnabled(!m);
            crop.setEnabled(!m);
            revert.setEnabled(!m);
        }

        /** Shows the locomotive's picture, and the pill and the marks that fit it once it is on screen. */
        void refreshPicture()
        {
            String url = loc.getImageURL();

            // Loaded again only when the locomotive's picture has changed: this is told of every repaint
            if (!Objects.equals(url, shownPicture))
            {
                shownPicture = url;

                // The pill and the marks belong to the picture on screen, so they change with it
                final boolean crops = LocomotiveIconActions.offersACrop(loc);
                final boolean reverts = loc.getLocalImageURL() != null;

                if (url == null || url.isEmpty())
                {
                    // The application's stand-in, as the locomotive buttons and the database show it (FR-054)
                    picture.setIcon(org.traincontrol.gui.locomotive.LocomotivePlaceholder.icon(PICTURE_WIDTH - 2));
                    arrived(url, null, crops, reverts);
                }
                else
                {
                    // A fetch may be over the network: loaded off the event thread, and a result for a locomotive the
                    // window has since left is ignored
                    final Locomotive target = loc;
                    final String from = I18n.t(reverts ? "loc.ui.settingsPictureLocal"
                        : "loc.ui.settingsPictureFromStation");

                    main.getImageLoader().execute(() ->
                    {
                        ImageIcon loaded = null;

                        try
                        {
                            loaded = main.getLocIcon(url, PICTURE_WIDTH - 2, PICTURE_HEIGHT - 2);
                        }
                        catch (Exception e)
                        {
                            // Shown as no picture, and said in the log
                            main.getModel().logf("loc.ui.errorImageLoad", url);
                        }

                        final ImageIcon shown = loaded;

                        SwingUtilities.invokeLater(() ->
                        {
                            if (loc == target && url.equals(shownPicture))
                            {
                                picture.setIcon(shown);
                                arrived(url, shown == null ? null : from, crops, reverts);
                            }
                        });
                    });
                }
            }
        }

        /** The picture asked for is on screen: its pill and its marks come with it (OB-482). */
        private void arrived(String url, String pill, boolean crops, boolean reverts)
        {
            onScreen = url;
            source.setText(pill);
            crop.setVisible(crops);
            revert.setVisible(reverts);
        }
    }

    /** The third tab: years, railway and notes, and Find Similar Locomotives. */
    private final class NotesTab extends JPanel
    {
        final LocomotiveNotesPanel panel = new LocomotiveNotesPanel(loc,
            LocomotiveNotesPanel.railwayNames(main.getModel().getLocomotives()), 8, 50, LocomotiveSettingsWindow.this::changed);

        NotesTab()
        {
            super(new BorderLayout(0, 6));

            JButton find = new JButton(I18n.t("loc.ui.menuFindSimilarLocomotives") + "...");

            find.setName("settings.findSimilar");
            find.setFont(BUTTON_FONT);
            find.setFocusable(false);
            find.setToolTipText(I18n.t("loc.ui.tooltip.findSimilarHint"));
            find.addActionListener(e -> main.locomotiveActions().findSimilarLocs(loc,
                locomotiveTab.nameChanged() ? locomotiveTab.name.getText().trim() : loc.getName(), panel.asTyped(loc),
                LocomotiveSettingsWindow.this));

            panel.styleCaptions();

            // The gap is the notes panel's cell margin, so the button starts where the captions do
            JPanel foot = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            foot.add(find);
            foot.add(InfoMark.label(I18n.t("loc.ui.settingsFindSimilarHint")));

            add(panel, BorderLayout.CENTER);
            add(foot, BorderLayout.SOUTH);
        }
    }

    /** The fourth tab: which locomotives run with this one as a train. */
    private final class MultiUnitTab extends JPanel
    {
        private MultiUnitPanel members;

        MultiUnitTab()
        {
            super(new BorderLayout(0, 6));

            fill();
        }

        /** Builds the tab's content from the model as it is now. */
        private void fill()
        {
            removeAll();
            members = null;

            Locomotive parent = main.getModel().isLocLinkedToOthers(loc);

            if (parent != null)
            {
                add(partOfNote(parent), BorderLayout.NORTH);
            }
            else if (main.getModel().getLocomotives().size() < 2)
            {
                add(new JLabel(I18n.t("loc.ui.errorNeedTwoLocomotivesForMultiUnit")), BorderLayout.NORTH);
            }
            else
            {
                members = new MultiUnitPanel(main, loc, LocomotiveSettingsWindow.this::changed);

                members.setPreferredSize(new Dimension(560, 330));

                members.setNote(members.isReadOnly() ? I18n.t("loc.ui.settingsMultiUnitReadOnly")
                    : I18n.f("loc.ui.settingsMultiUnitHint", loc.getName()));

                add(members, BorderLayout.CENTER);
            }

            revalidate();
            repaint();
        }

        /**
         * The note that this locomotive is a member, with the multi-unit's name a link to its settings (FR-196); the
         * bundle's sentence marks the link with {2}, so it works in every language.  Clicking it, or Enter or Space,
         * closes this window as its X does (asking about unsaved changes) and opens the multi-unit's Multi-Unit tab.
         */
        private JTextPane partOfNote(Locomotive parent)
        {
            final String mark = String.valueOf((char) 0xE000);
            final String name = parent.getName();
            final String said = I18n.f("loc.ui.settingsPartOfMultiUnit", loc.getName(), name, mark);
            final int from = said.indexOf(mark);
            final JTextPane note = new JTextPane();
            final Runnable open = () ->
            {
                // The unit may have changed since the tab was built: then the tab is built again, not followed
                if (main.getModel().isLocLinkedToOthers(loc) != parent || main.getModel().getLocByName(name) != parent)
                {
                    fill();

                    return;
                }

                closeAsking();

                if (!isDisplayable()) main.openLocomotiveSettings(parent, Tab.MULTI_UNIT, null);
            };

            note.setName("settings.multiUnitNote");
            note.setEditable(false);
            note.setOpaque(false);
            note.setBorder(null);
            note.setFont(new JLabel().getFont());
            note.setText(said.replace(mark, name));

            final Consumer<Boolean> style = focused ->
            {
                SimpleAttributeSet link = new SimpleAttributeSet();
                Color blue = javax.swing.UIManager.getColor("Component.linkColor");

                StyleConstants.setForeground(link, blue != null ? blue : new Color(0, 102, 204));
                StyleConstants.setUnderline(link, true);

                if (focused) StyleConstants.setBackground(link, new Color(220, 232, 247));

                note.getStyledDocument().setCharacterAttributes(from, name.length(), link, true);
            };

            style.accept(false);

            final java.util.function.Predicate<java.awt.Point> onLink = at ->
            {
                try
                {
                    int pos = note.viewToModel(at);
                    Rectangle line = pos < 0 ? null : note.modelToView(Math.min(pos, note.getDocument().getLength()));

                    return line != null && pos >= from && pos < from + name.length() && at.y >= line.y
                        && at.y < line.y + line.height;
                }
                catch (javax.swing.text.BadLocationException e)
                {
                    return false;
                }
            };

            note.addMouseMotionListener(new java.awt.event.MouseMotionAdapter()
            {
                @Override
                public void mouseMoved(MouseEvent e)
                {
                    note.setCursor(onLink.test(e.getPoint())
                        ? HandPointer.cursor() : Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                }
            });
            note.addMouseListener(OnMouse.released(e ->
            {
                if (SwingUtilities.isLeftMouseButton(e) && onLink.test(e.getPoint())) open.run();
            }));
            note.addFocusListener(new java.awt.event.FocusAdapter()
            {
                @Override
                public void focusGained(FocusEvent e)
                {
                    style.accept(true);
                }

                @Override
                public void focusLost(FocusEvent e)
                {
                    style.accept(false);
                }
            });

            for (String key : new String[] { "ENTER", "SPACE" })
            {
                note.getInputMap().put(KeyStroke.getKeyStroke(key), "openTheMultiUnit");
            }

            note.getActionMap().put("openTheMultiUnit", new javax.swing.AbstractAction()
            {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent e)
                {
                    open.run();
                }
            });

            return note;
        }

        boolean isDirty()
        {
            return members != null && members.isDirty();
        }

        Map<String, Double> chosen()
        {
            return members == null ? new java.util.HashMap<>() : members.chosen();
        }
    }

    /**
     * The fifth tab: what autonomy needs to know of the train.  A setup that keeps its own copy of a standing train has
     * that copy changed too, or the next load would undo the Save.
     */
    private final class AutonomyTab extends JPanel
    {
        private final int loadedLength = loc.getTrainLength() == null ? 0 : loc.getTrainLength();
        private final boolean loadedReversible = loc.isReversible();
        private final Integer loadedDeparture = loc.getDepartureFunc();
        private final Integer loadedArrival = loc.getArrivalFunc();
        private final boolean loadedActive = !loc.isAutonomyPaused();

        /** The places the Location list holds, to leave it alone while they stay the same. */
        private List<Place> listed;

        /** What the operator wants in each box, kept apart from what a smaller decoder type lets it show. */
        private Integer wantedDeparture = loadedDeparture;
        private Integer wantedArrival = loadedArrival;
        private boolean filling;

        final JSpinner length = typedAtOnce(new JSpinner(new SpinnerNumberModel(loadedLength, 0,
            Math.max(org.traincontrol.automationui.AutonomySession.ROUTE_TRAIN_LENGTH_MAX, loadedLength), 1)));
        final JCheckBox reversible = new JCheckBox(I18n.t("loc.ui.settingsReversibleBox"));
        final JCheckBox active = new JCheckBox(I18n.t("autosetup.ui.trainMayBeMoved"));
        final JComboBox<String> departure = functionChoices(loadedDeparture);
        final JComboBox<String> arrival = functionChoices(loadedArrival);

        /** Which way the train faces, and the button that turns it at once: no part of Save (FR-366). */
        private final JLabel facing = new JLabel();
        private final JButton turn = UiStyle.button(new JButton(I18n.t("autosetup.ui.menuChangeDirectionUnknown")));
        private final JComboBox<Place> location = new JComboBox<Place>(new Place[] {new Place(null, null)})
        {
            @Override
            public String getToolTipText()
            {
                Component arrow = getComponent(0);
                Component text = getRenderer().getListCellRendererComponent(new javax.swing.JList<>(),
                    (Place) getSelectedItem(), -1, false, false);

                return !isEnabled() || text.getPreferredSize().width > getWidth() - arrow.getWidth() - 4
                    ? super.getToolTipText() : null;
            }
        };
        /** The place chosen and not saved, or null; the rest of Location follows the diagram. */
        private Place picked;
        private TileKey square;
        private FacingFacts facts;

        AutonomyTab()
        {
            super(new GridBagLayout());

            length.setName("autonomy.length");
            // Digits only (OB-575), ungrouped so 1000 shows; the value set again moves the formatter onto the new document
            javax.swing.JFormattedTextField typed = ((JSpinner.DefaultEditor) length.getEditor()).getTextField();
            ((JSpinner.NumberEditor) length.getEditor()).getFormat().setGroupingUsed(false);
            typed.setDocument(TypedText.digitsOnlyDocument(null, null));
            typed.setValue(typed.getValue());
            reversible.setName("autonomy.reversible");
            active.setName("autonomy.active");
            departure.addActionListener(e ->
            {
                if (!filling) wantedDeparture = function(departure);
            });
            arrival.addActionListener(e ->
            {
                if (!filling) wantedArrival = function(arrival);
            });
            departure.setName("autonomy.departure");
            arrival.setName("autonomy.arrival");

            reversible.setSelected(loadedReversible);
            active.setSelected(loadedActive);

            Font regular = new Font("Segoe UI", Font.PLAIN, 14);

            reversible.setFont(regular);
            active.setFont(regular);
            facing.setFont(regular);
            facing.setName("autonomy.facing");
            turn.setName("autonomy.turn");
            turn.addActionListener(e -> turn());
            UiStyle.plain((JComponent) location.getRenderer());
            location.setName("autonomy.location");
            // As wide as its own words ask, as a longer name is cut and moves nothing
            location.setPreferredSize(location.getPreferredSize());
            location.addActionListener(e ->
            {
                if (filling) return;

                picked = (Place) location.getSelectedItem();
                followFacing();
                changed();
            });

            length.addChangeListener(e -> changed());
            reversible.addItemListener(e -> changed());
            active.addItemListener(e -> changed());
            departure.addActionListener(e -> changed());
            arrival.addActionListener(e -> changed());

            GridBagConstraints gbc = new GridBagConstraints();
            gbc.anchor = GridBagConstraints.WEST;

            int y = 0;

            y = heading(gbc, y, "loc.ui.settingsAutonomyHeading");
            y = row(gbc, y, "autolayout.ui.trainLength", length, "loc.ui.settingsTrainLengthHint");
            y = row(gbc, y, "autolayout.ui.reversible", reversible, "loc.ui.settingsReversibleHint");
            y = row(gbc, y, "autosetup.ui.trainActive", active, "autolayout.ui.hintLocomotiveActive");
            y = row(gbc, y, "autosetup.ui.trainFacing", facingLine(), "loc.ui.settingsFacingHint");
            gbc.fill = GridBagConstraints.HORIZONTAL;
            gbc.anchor = GridBagConstraints.BASELINE_LEADING;
            y = row(gbc, y, "loc.ui.settingsLocation", location, "loc.ui.settingsLocationHint",
                I18n.t("autosetup.ui.menuPlaceAnotherHere"), I18n.f("layout.ui.menuRemoveLocomotive", loc.getName()));
            gbc.fill = GridBagConstraints.NONE;
            gbc.anchor = GridBagConstraints.WEST;
            followFacing();
            y = heading(gbc, y, "loc.ui.settingsAutonomyFunctionsHeading");
            y = row(gbc, y, "autolayout.ui.departureFunction", departure, "loc.ui.settingsDepartureHint");
            y = row(gbc, y, "autolayout.ui.arrivalFunction", arrival, "loc.ui.settingsArrivalHint");

            // The rest of the tab, right and below
            gbc.gridx = 3;
            gbc.gridy = y;
            gbc.weightx = 1;
            gbc.weighty = 1;
            add(new JLabel(), gbc);
        }

        private int heading(GridBagConstraints gbc, int y, String key)
        {
            gbc.gridx = 0;
            gbc.gridy = y;
            gbc.gridwidth = 3;
            gbc.insets = new Insets(y == 0 ? 4 : 14, 4, 4, 6);
            add(UiStyle.heading(I18n.t(key)), gbc);
            gbc.gridwidth = 1;

            return y + 1;
        }

        private int row(GridBagConstraints gbc, int y, String label, JComponent field, String hint, Object... named)
        {
            gbc.gridy = y;
            gbc.gridx = 0;
            gbc.insets = new Insets(4, 4, 4, 12);
            add(label(I18n.t(label)), gbc);
            gbc.gridx = 1;
            gbc.insets = new Insets(4, 4, 4, 6);
            add(field, gbc);
            gbc.gridx = 2;
            add(InfoMark.label(I18n.f(hint, named)), gbc);

            return y + 1;
        }

        /** The facing and its button, which stands in one place whichever way the train faces. */
        private JPanel facingLine()
        {
            FlowLayout row = new FlowLayout(FlowLayout.LEFT, 0, 0);
            JPanel line = new JPanel(row);
            int widest = 0;

            row.setAlignOnBaseline(true);

            for (Side side : new Side[] {Side.N, Side.E, Side.S, Side.W, null})
            {
                facing.setText(facingWord(side));
                widest = Math.max(widest, facing.getPreferredSize().width);
            }

            facing.setPreferredSize(new Dimension(widest + 12, facing.getPreferredSize().height));
            line.setOpaque(false);
            line.add(facing);
            line.add(turn);
            // Kept while the facing is hidden, or the marks would move
            line.setPreferredSize(line.getPreferredSize());

            return line;
        }

        private String facingWord(Side side)
        {
            return I18n.t(side == null ? "autosetup.ui.tailCrossedNotKnown" : "autosetup.ui.facingWord" + side.name());
        }

        /** Shows where the train stands and faces now, the railway's answer first, and grays the button with its reason. */
        void followFacing()
        {
            // Asked every second, so never `getAutonomySession`, which reads a setup it could not read again each time
            AutonomySession setup = main.autonomySession();

            square = setup == null ? null : setup.trains().squareOfTrain(loc.getName());
            facts = square == null ? null : setup.trains().facingFacts(square);

            followLocation(setup);

            String why = picked != null ? "loc.ui.settingsSaveLocationFirst" : facts == null ? "autolayout.why.notOnGraph"
                : facts.facings.isEmpty() ? "autosetup.ui.hintFacingNoWayOut"
                : facts.facings.size() == 1 ? "autosetup.ui.hintFacingOnlyOne"
                : main.aRunHoldsTheSetup() ? ControlHints.NO_EDITS_WHILE_RUNNING
                : main.anEditorIsOpenOrOnItsWay() ? "autosetup.ui.menuEditorOpen" : null;

            facing.setVisible(facts != null);
            facing.setText(facts == null ? "" : facingWord(facts.current()));
            turn.setEnabled(why == null);
            turn.setToolTipText(TooltipText.wrapped(I18n.t(why == null ? "autosetup.ui.hintFacing" : why)));
        }

        /** Shows where the train stands, or the place waiting for Save, and lists where it may be put. */
        private void followLocation(AutonomySession setup)
        {
            Layout railway = main.getModel().getAutoLayoutIfLoaded();
            String why = setup == null || railway == null ? "layout.ui.hintNoAutonomyToEdit"
                : main.aRunHoldsTheSetup() ? ControlHints.NO_EDITS_WHILE_RUNNING
                : main.anEditorIsOpenOrOnItsWay() ? "autosetup.ui.menuEditorOpen" : null;

            // Nor is a pick kept with no setup: Save could only refuse it, and the other fields with it
            if (setup == null || railway == null || picked != null && Objects.equals(picked.square, square)) picked = null;

            location.setEnabled(why == null);
            if (why != null) location.hidePopup();

            // An open list stays as it is under the pointer; Save asks again
            if (!location.isPopupVisible()) fillLocation(setup, why == null, railway);

            location.setToolTipText(why == null ? TooltipText.wrappedIfLong(location.getSelectedItem().toString())
                : TooltipText.wrapped(I18n.t(why)));
        }

        private void fillLocation(AutonomySession setup, boolean open, Layout railway)
        {
            java.util.Vector<Place> places = new java.util.Vector<>();
            Place here = new Place(null, null);
            if (setup != null)
            {
                java.util.Set<TileKey> stations = setup.stations().allStations();
                java.util.Set<String> names = new java.util.HashSet<>();
                java.util.Set<String> twice = new java.util.HashSet<>();

                for (TileKey each : stations)
                {
                    if (!names.add(setup.stations().describeTile(each))) twice.add(setup.stations().describeTile(each));
                }

                for (TileKey each : stations)
                {
                    if (open && mayStandAt(setup, each)) places.add(new Place(each, nameOf(setup, each, twice)));
                }

                if (square != null) places.add(here = new Place(square, nameOf(setup, square, twice)));
            }

            places.sort(java.util.Comparator.comparing(Place::toString, String.CASE_INSENSITIVE_ORDER));

            // Off the diagram: where it is now, or where the railway has the train to take off
            if (square == null) places.add(0, here);
            else if (open && railway.getLocomotiveLocation(loc) != null) places.add(0, new Place(null, null));

            filling = true;
            if (!places.equals(listed)) location.setModel(new javax.swing.DefaultComboBoxModel<>(places));
            listed = places;
            // On the model, as a place taken since is not in the list and is shown all the same
            location.getModel().setSelectedItem(picked != null ? picked : here);
            filling = false;
        }

        private String nameOf(AutonomySession setup, TileKey station, java.util.Set<String> twice)
        {
            String name = setup.stations().describeTile(station);
            return twice.contains(name) ? I18n.f("autosetup.ui.whyStationOnPage", name, station.getPage()) : name;
        }

        /**
         * Has `write` save the other fields and moves the train to the place picked, as the diagram does.  Where that is
         * refused or not answered nothing is written, and it is false.
         */
        boolean move(BooleanSupplier write)
        {
            if (!isPicked()) return write.getAsBoolean();

            final Place to = picked;
            final Layout railway = main.getModel().getAutoLayoutIfLoaded();
            final Point from = railway == null ? null : railway.getLocomotiveLocation(loc);
            final boolean[] moved = new boolean[1];

            if (!mayGo(to, railway, from)) return false;

            main.pressFromWindow(LocomotiveSettingsWindow.this, () -> moved[0] = main.placeAtSave(loc, to.square,
                lengthValue(), () -> mayGo(to, railway, from) && write.getAsBoolean()));
            refresh();
            return moved[0];
        }

        /** Whether the train may still go there, said over this window where not; asked before the questions and after. */
        private boolean mayGo(Place to, Layout railway, Point from)
        {
            if (LocomotiveEditRule.refuseIfNotEditable(main, loc, LocomotiveSettingsWindow.this)
                || main.refuseWhileARunHoldsTheSetup(LocomotiveSettingsWindow.this)
                || main.refuseWhileEditorOpen(LocomotiveSettingsWindow.this)) return false;

            AutonomySession setup = main.autonomySession();

            if (setup != null && railway != null && main.getModel().getAutoLayoutIfLoaded() == railway
                && railway.getLocomotiveLocation(loc) == from && (to.square == null ? from != null
                    : mayStandAt(setup, to.square))) return true;

            JOptionPane.showMessageDialog(LocomotiveSettingsWindow.this, I18n.f("loc.ui.errorLocationNotFree", to));
            return false;
        }

        /** Whether the railway takes this train there and puts no other off for it. */
        private boolean mayStandAt(AutonomySession setup, TileKey station)
        {
            return setup.getStore().isStation(station) && setup.trains().isEmpty(station)
                && main.canTrainLandOn(loc.getName(), station);
        }

        private boolean isPicked()
        {
            return picked != null && !Objects.equals(picked.square, square);
        }

        /** Turns the train to its one other facing, or offers the list, as its station's menu does. */
        private void turn()
        {
            TileKey shownOn = square;
            Side shown = facts.current();

            followFacing();

            // The train moved or turned, or a run began, since the row was drawn: it is drawn again, for another press
            if (!turn.isEnabled() || !square.equals(shownOn) || facts.current() != shown) return;

            if (facts.other() != null)
            {
                face(facts.other());

                return;
            }

            JPopupMenu list = new JPopupMenu();

            for (Side side : facts.facings)
            {
                JMenuItem item = new JRadioButtonMenuItem(I18n.t("autosetup.ui.facing" + side.name()), facts.isTicked(side));

                item.addActionListener(e ->
                {
                    if (shownOn.equals(square)) face(side);
                });
                list.add(item);
            }

            list.show(turn, 0, turn.getHeight());
        }

        private void face(Side side)
        {
            main.faceTrain(this, square, side);
            followFacing();
        }

        /** None, then F0 up to the last function, and to the one set if it lies beyond. */
        private JComboBox<String> functionChoices(Integer set)
        {
            JComboBox<String> out = new JComboBox<>();

            fill(out, Math.max(loc.getNumF(), set == null ? 0 : set + 1), set);

            return out;
        }

        private void fill(JComboBox<String> box, int count, Integer set)
        {
            String[] items = new String[count + 1];

            items[0] = I18n.t("autosetup.ui.labelNone");

            for (int i = 0; i < count; i++) items[i + 1] = "F" + i;

            filling = true;
            box.setModel(new javax.swing.DefaultComboBoxModel<>(items));
            box.setSelectedIndex(set == null || set >= count ? 0 : set + 1);
            filling = false;
        }

        /** The functions the chosen decoder type has, before Save; a choice beyond them shows none until a type has it. */
        void showCount(int count)
        {
            fill(departure, count, wantedDeparture);
            fill(arrival, count, wantedArrival);
        }

        private Integer function(JComboBox<String> box)
        {
            return box.getSelectedIndex() <= 0 ? null : box.getSelectedIndex() - 1;
        }

        private int lengthValue()
        {
            return ((Number) length.getValue()).intValue();
        }

        boolean isDirty()
        {
            return lengthValue() != loadedLength || reversible.isSelected() != loadedReversible
                || !Objects.equals(function(departure), loadedDeparture)
                || !Objects.equals(function(arrival), loadedArrival) || active.isSelected() != loadedActive || isPicked();
        }

        /** Writes what changed onto the train, and into the setup's copies of it under `Point.toJSON`'s keys. */
        void apply()
        {
            Map<String, Object> stored = new java.util.LinkedHashMap<>();

            if (lengthValue() != loadedLength)
            {
                main.applyTrainLength(loc, lengthValue());

                stored.put("trainLength", lengthValue() > 0 ? (Object) lengthValue() : null);
            }

            if (reversible.isSelected() != loadedReversible)
            {
                loc.setReversible(reversible.isSelected());

                stored.put("reversible", reversible.isSelected());
            }

            if (!Objects.equals(function(departure), loadedDeparture))
            {
                loc.setDepartureFunc(function(departure));

                stored.put("departureFunc", loc.getDepartureFunc());
            }

            if (!Objects.equals(function(arrival), loadedArrival))
            {
                loc.setArrivalFunc(function(arrival));

                stored.put("arrivalFunc", loc.getArrivalFunc());
            }

            org.traincontrol.automation.Layout railway = main.getModel().getAutoLayoutIfLoaded();

            if (railway != null) railway.applyDefaultLocCallbacks(loc);

            main.recordInTheSetup(loc, stored);

            if (active.isSelected() != loadedActive)
            {
                org.traincontrol.automationui.AutonomySession setup = main.getAutonomySession();

                main.pressIsActive(setup, loc, active.isSelected());

                if (setup != null) setup.edits().keepAPressFromOutside(loc);
            }

            main.repaintAutoLocList(false);
        }
    }

    /** A place of the Location list: a station by its square, whatever it is called, or off the diagram (null). */
    private static final class Place
    {
        private final TileKey square;
        private final String name;

        private Place(TileKey square, String name)
        {
            this.square = square;
            this.name = square == null ? I18n.t("loc.ui.settingsNotOnDiagram") : name;
        }

        @Override
        public boolean equals(Object other)
        {
            return other instanceof Place && Objects.equals(square, ((Place) other).square) && name.equals(((Place) other).name);
        }

        @Override
        public int hashCode()
        {
            return name.hashCode();
        }

        @Override
        public String toString()
        {
            return name;
        }
    }

    /** For tests: where each part of the window is. */
    public JTabbedPane tabsForTest()
    {
        return tabs;
    }
}
