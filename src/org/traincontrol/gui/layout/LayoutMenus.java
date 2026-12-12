package org.traincontrol.gui.layout;

import java.awt.Component;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JOptionPane;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/** The window's Layouts menu (guard, headings, pages, Recent Layouts, picture export), drawing settings, Debug menu. */
public final class LayoutMenus
{
    private final Main ui;
    private final Controls controls;
    /** What the Layouts menu asks of the main window (FR-259); it draws the picture export through it too. */
    public interface Main extends DiagramHost
    {
        boolean aRunHoldsTheSetup();
        boolean anEditorIsOpenOrOnItsWay();
        void applyLayoutEditingAvailability();
        JMenuItem goToOpenEditorItem();
        boolean hoverTooltipsHidden();
        void installHoverTooltips();
        boolean isLayoutLoaded();
        java.util.Map<String, Integer> layoutSizes();
        void refreshCaptionVisibility();
        Object shownPage();
        boolean unattended();
        boolean isAutonomyBusy();
        boolean isLocalLayout();
        String localLayoutPath();
        void log(String message);
        void openLayoutEditor(String page, Boolean autonomy,
            org.traincontrol.automationui.TileGraph.TileKey reveal);
        boolean openLayoutFolder(File folder);
        boolean refuseWhileARunHoldsTheSetup(Component source);
        boolean refuseWhileEditorOpen();
        void repaintLayout();
        void repaintPathLabel();
        void showFileExplorer(File path);
        void showStaticAutonomyLayer(boolean show);
    }

    /** The window's controls the menus work on, handed over once after `initComponents()` (FR-339). */
    public static final class Controls
    {
        final JMenu autonomyToolbarMenu, interfaceMenu, layoutMenu, modifyLocalLayoutMenu;
        final JMenuItem chooseLocalDataFolderMenuItem, downloadCSLayoutMenuItem, initializeLocalLayoutMenuItem,
            openCS3AppMenuItem, popUpAllMenuItem, rememberLocationMenuItem, showCurrentLayoutFolderMenuItem,
            switchCSLayoutMenuItem;
        final JPanel InnerLayoutPanel;

        public Controls(JMenu autonomyToolbarMenu, JMenuItem chooseLocalDataFolderMenuItem,
            JMenuItem downloadCSLayoutMenuItem, JMenuItem initializeLocalLayoutMenuItem, JPanel InnerLayoutPanel,
            JMenu interfaceMenu, JMenu layoutMenu, JMenu modifyLocalLayoutMenu, JMenuItem openCS3AppMenuItem,
            JMenuItem popUpAllMenuItem, JMenuItem rememberLocationMenuItem, JMenuItem showCurrentLayoutFolderMenuItem,
            JMenuItem switchCSLayoutMenuItem)
        {
            this.autonomyToolbarMenu = autonomyToolbarMenu;
            this.chooseLocalDataFolderMenuItem = chooseLocalDataFolderMenuItem;
            this.downloadCSLayoutMenuItem = downloadCSLayoutMenuItem;
            this.initializeLocalLayoutMenuItem = initializeLocalLayoutMenuItem;
            this.InnerLayoutPanel = InnerLayoutPanel;
            this.interfaceMenu = interfaceMenu;
            this.layoutMenu = layoutMenu;
            this.modifyLocalLayoutMenu = modifyLocalLayoutMenu;
            this.openCS3AppMenuItem = openCS3AppMenuItem;
            this.popUpAllMenuItem = popUpAllMenuItem;
            this.rememberLocationMenuItem = rememberLocationMenuItem;
            this.showCurrentLayoutFolderMenuItem = showCurrentLayoutFolderMenuItem;
            this.switchCSLayoutMenuItem = switchCSLayoutMenuItem;
        }
    }

    /** The items these menus build themselves. */
    private JMenuItem exportDiagramItem, managePagesItem;
    private JCheckBoxMenuItem greyStationLabelsMenuItem, restrictionArrowsMenuItem;

    /** How many folders Layouts &gt; Recent Layouts lists (FR-145). */
    public static final int RECENT_LAYOUTS_SHOWN = 5;

    public LayoutMenus(Main ui, Controls controls)
    {
        this.ui = ui;
        this.controls = controls;
    }

    /** Layouts &gt; Manage Pages, once built; EditorWindows grays it with the editor. */
    public JMenuItem managePagesItem()
    {
        return managePagesItem;
    }

    private JCheckBoxMenuItem allowedDirectionsMenuItem;

    /**
     * Grays the Layout menu while an editor has the diagram and offers the way back (OB-033): saving or rebuilding then
     * commits edits the editor has not saved.  Applied when the menu opens, when the answer is certainly current.
     */
    public void guardLayoutMenu()
    {
        if (controls.layoutMenu == null) return;

        boolean busy = ui.anEditorIsOpenOrOnItsWay();

        takeBackTheEditorsReason();

        for (int i = 0; i < controls.layoutMenu.getMenuComponentCount(); i++)
        {
            Component child = controls.layoutMenu.getMenuComponent(i);

            if (child == goToEditorItem) continue;

            // A heading is a disabled label by design; do not switch it back on.
            if (child == localHeading || child == centralStationHeading) continue;

            // Taken away, never handed back: `repaintPathLabel` owns the Central Station items and grays them when none
            // is reachable (OB-098), which IS their guard.  initializeLocalLayoutMenuItem likewise: only its completion
            // callback re-enables it.
            if (child == controls.switchCSLayoutMenuItem || child == controls.downloadCSLayoutMenuItem
                || child == controls.initializeLocalLayoutMenuItem)
            {
                if (busy) child.setEnabled(false);

                continue;
            }

            child.setEnabled(!busy);
        }

        ui.applyLayoutEditingAvailability();

        refreshHeadings();

        // The items that need loaded pages or a Central Station 3 (OB-128); left alone while an editor is open.
        if (!busy)
        {
            refreshRecentLayouts();

            // The picture export needs loaded pages, not a local folder (a Central Station diagram works), and would be
            // handed the null page that activeLayoutPage returns when the selector is empty.
            if (this.exportDiagramItem != null) this.exportDiagramItem.setEnabled(ui.isLayoutLoaded());

            // Its own question: excluded from the loop above, and its only other writer never re-enables it.
            if (controls.openCS3AppMenuItem != null)
            {
                controls.openCS3AppMenuItem.setEnabled(ui.getModel() != null && ui.getModel().isCS3());

                sayWhy(controls.openCS3AppMenuItem, null, "ui.main.toolbar.tooltip.needsCS3");
            }
        }

        // While autonomy runs or a route holds the setup (`aRunHoldsTheSetup`), what changes the diagram or the folder
        // is grayed with the reason (each also refuses on the click, MT-141).
        boolean running = ui.isAutonomyBusy() || (ui.getModel() != null && ui.getModel().isAutonomyRunning())
            || ui.aRunHoldsTheSetup();

        String why = running ? I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING) : null;

        greyForTheRun(controls.chooseLocalDataFolderMenuItem, running, false, why);
        // The layouts Recent Layouts lists wait; the folder under them stays live, as opening it changes nothing.
        for (JMenuItem each : recentItems) greyForTheRun(each, running, true, why);
        greyForTheRun(controls.modifyLocalLayoutMenu, running, false, why);
        greyForTheRun(this.managePagesItem, running, false, why);
        greyForTheRun(controls.initializeLocalLayoutMenuItem, running, true, why);

        // The two Central Station items' owner works them out again once they are given back
        if (greyForTheRun(controls.switchCSLayoutMenuItem, running, true, why)
            | greyForTheRun(controls.downloadCSLayoutMenuItem, running, true, why))
        {
            ui.repaintPathLabel();
        }

        if (goToEditorItem == null)
        {
            goToEditorItem = ui.goToOpenEditorItem();

            controls.layoutMenu.add(goToEditorItem, 0);

            goToEditorDivider = new JPopupMenu.Separator();

            controls.layoutMenu.add(goToEditorDivider, 1);
        }

        goToEditorItem.setVisible(busy);
        goToEditorDivider.setVisible(busy);

        if (busy) sayCloseTheEditor();
    }

    /** The "an editor has this diagram" item on the Layout menu, and the divider under it. */
    private JMenuItem goToEditorItem;
    private JPopupMenu.Separator goToEditorDivider;

    /** What a Layout menu item said before an open editor's reason replaced it, in a one-element array. */
    private static final String SAID_BEFORE_THE_EDITOR = "saidBeforeTheEditor";

    /**
     * Puts the editor's reason on every item an open editor leaves grayed, over a run's reason too: closing the editor
     * is the first step either way.  Applied last and taken back first, so `greyForTheRun` never keeps it.
     */
    private void sayCloseTheEditor()
    {
        String why = TooltipText.wrapped(I18n.t("autosetup.ui.tooltipCloseTheEditor"));

        for (Component child : controls.layoutMenu.getMenuComponents())
        {
            if (!(child instanceof JMenuItem) || child.isEnabled() || child == goToEditorItem
                || child == localHeading || child == centralStationHeading) continue;

            JMenuItem item = (JMenuItem) child;

            item.putClientProperty(SAID_BEFORE_THE_EDITOR, new String[] {item.getToolTipText()});

            item.setToolTipText(why);
        }
    }

    /** Gives each item back what it said before the editor's reason, unless something has set its tooltip since. */
    private void takeBackTheEditorsReason()
    {
        String why = TooltipText.wrapped(I18n.t("autosetup.ui.tooltipCloseTheEditor"));

        for (Component child : controls.layoutMenu.getMenuComponents())
        {
            if (!(child instanceof JMenuItem)) continue;

            JMenuItem item = (JMenuItem) child;

            Object kept = item.getClientProperty(SAID_BEFORE_THE_EDITOR);

            if (!(kept instanceof String[])) continue;

            item.putClientProperty(SAID_BEFORE_THE_EDITOR, null);

            if (java.util.Objects.equals(item.getToolTipText(), why)) item.setToolTipText(((String[]) kept)[0]);
        }
    }

    /** What a Layout menu item had before a run grayed it: whether it was live, and its tooltip */
    private static final String GREYED_FOR_THE_RUN = "greyedForTheRun";

    /**
     * Grays the item with `why` as its tooltip while a run goes and gives the tooltip back after it (the enabled state
     * too, when `owned` by something else); returns true when it was given back just now.
     */
    static boolean greyForTheRun(JMenuItem item, boolean running, boolean owned, String why)
    {
        if (item == null) return false;

        Object[] kept = (Object[]) item.getClientProperty(GREYED_FOR_THE_RUN);

        if (running)
        {
            if (kept == null)
            {
                item.putClientProperty(GREYED_FOR_THE_RUN, new Object[] {item.isEnabled(), item.getToolTipText()});
            }

            item.setEnabled(false);

            item.setToolTipText(TooltipText.wrapped(why));

            return false;
        }

        if (kept == null) return false;

        item.putClientProperty(GREYED_FOR_THE_RUN, null);

        if (owned) item.setEnabled((Boolean) kept[0]);

        item.setToolTipText((String) kept[1]);

        return true;
    }

    /** The two section labels on the Layout menu. */
    private JMenuItem localHeading;
    private JMenuItem centralStationHeading;

    /**
     * Preferences &gt; Debug, in debug and simulation only.  Echo Sent Commands is `DEBUG_SIMULATE_PACKETS`, so a
     * simulation answers every command as a Central Station would (MT-488).  An unattended test sets the flag in code,
     * so there the stored choice is neither read into it nor written from it.
     */
    public void mountDebugMenu()
    {
        if (ui.getModel() == null || !ui.getModel().isDebug() || !ui.getModel().isSimulation()) return;

        if (controls.interfaceMenu == null) return;

        // On in every simulation: otherwise it answers nothing it sends and autonomy cannot run; the item stays grayed.
        if (!ui.unattended())
        {
            boolean wasOn = Preference.ECHO_COMMANDS.flag();

            MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

            Preference.node().putBoolean(Preference.ECHO_COMMANDS.key, true);

            if (!wasOn)
            {
                javax.swing.SwingUtilities.invokeLater(() ->
                    JOptionPane.showMessageDialog(ui.frame(), I18n.t("ui.main.infoEchoTurnedOn")));
            }
        }

        JMenu debug = new JMenu(I18n.t("ui.main.toolbar.debug"));

        final JCheckBoxMenuItem echo = new JCheckBoxMenuItem(I18n.t("ui.main.toolbar.echoCommands"));

        echo.setToolTipText(TooltipText.wrapped(I18n.t("ui.main.toolbar.tooltip.echoCommands")));

        echo.setSelected(MarklinControlStation.DEBUG_SIMULATE_PACKETS);
        echo.setEnabled(false);

        debug.add(echo);

        controls.interfaceMenu.add(debug);
    }

    /** A disabled bold item as a label (as DiagramAutonomyContextMenu): a plain grayed item looks unavailable. */
    public JMenuItem menuHeading(String text)
    {
        JMenuItem heading = new JMenuItem(text);

        heading.setEnabled(false);
        heading.setFont(heading.getFont().deriveFont(java.awt.Font.BOLD));

        return heading;
    }

    /**
     * Layouts &gt; Edit/Add Pages...: opens the layout editor as Edit does, or brings the open one forward (FR-146);
     * the page actions are the icons down its left side.  It stands in for the hidden Manage Pages menu.
     */
    public void mountManagePages()
    {
        if (controls.layoutMenu == null || controls.modifyLocalLayoutMenu == null || this.managePagesItem != null) return;

        this.managePagesItem = new JMenuItem(I18n.t("ui.main.toolbar.managePages"));

        this.managePagesItem.setToolTipText(I18n.t("ui.main.toolbar.tooltip.modifyLayout"));

        this.managePagesItem.addActionListener(e -> openManagePages());

        int at = indexOnLayoutMenu(controls.modifyLocalLayoutMenu);

        if (at >= 0) controls.layoutMenu.add(this.managePagesItem, at);
        else controls.layoutMenu.add(this.managePagesItem);

        controls.modifyLocalLayoutMenu.setVisible(false);
    }

    /** Edit's way in. */
    private void openManagePages()
    {
        ui.openLayoutEditor(null, null, null);
    }

    /**
     * The tooltip a menu item shows for its state: its description when lit (a null key for none), and why when
     * grayed.  Asked after whatever decides the item's state.
     */
    public static void sayWhy(JMenuItem item, String descriptionKey, String whyKey)
    {
        String key = item.isEnabled() ? descriptionKey : whyKey;

        item.setToolTipText(key == null ? null : TooltipText.wrappedIfLong(I18n.t(key)));
    }

    /** Items are looked up, not counted, as everything above the headings moves. */
    public void mountLayoutHeadings()
    {
        if (controls.layoutMenu == null || localHeading != null) return;

        localHeading = menuHeading(I18n.t("ui.main.toolbar.headingLocalLayout"));
        centralStationHeading = menuHeading(I18n.t("ui.main.toolbar.headingCentralStationLayout"));

        int local = indexOnLayoutMenu(controls.chooseLocalDataFolderMenuItem);

        if (local >= 0) controls.layoutMenu.add(localHeading, local);

        int station = indexOnLayoutMenu(controls.switchCSLayoutMenuItem);

        if (station >= 0) controls.layoutMenu.add(centralStationHeading, station);

        // Pop Up All is the Layout tab's All button now, and the folder is under Recent Layouts.
        if (controls.popUpAllMenuItem != null) controls.layoutMenu.remove(controls.popUpAllMenuItem);

        if (controls.showCurrentLayoutFolderMenuItem != null)
        {
            controls.layoutMenu.remove(controls.showCurrentLayoutFolderMenuItem);

            controls.showCurrentLayoutFolderMenuItem.setText(I18n.t("ui.main.toolbar.showCurrentLayoutFolder"));
            controls.showCurrentLayoutFolderMenuItem.setToolTipText(null);
        }

        // Below both sections, under no heading: it takes whatever is loaded and puts it in a file.
        if (this.exportDiagramItem != null)
        {
            controls.layoutMenu.remove(this.exportDiagramItem);
            controls.layoutMenu.addSeparator();
            controls.layoutMenu.add(this.exportDiagramItem);
        }

        tidyLayoutMenuSeparators();
    }

    /** Walks the children, not the generated `jSeparator8` and `jSeparator24`, which the designer renumbers. */
    private void tidyLayoutMenuSeparators()
    {
        if (controls.layoutMenu == null) return;

        boolean previousWasSeparator = true;

        for (int i = 0; i < controls.layoutMenu.getMenuComponentCount(); i++)
        {
            boolean separator = controls.layoutMenu.getMenuComponent(i) instanceof JSeparator;

            if (separator && previousWasSeparator)
            {
                controls.layoutMenu.remove(i);

                i--;

                continue;
            }

            previousWasSeparator = separator;
        }

        // And a trailing one, which the loop above cannot see because nothing follows it.
        int last = controls.layoutMenu.getMenuComponentCount() - 1;

        if (last >= 0 && controls.layoutMenu.getMenuComponent(last) instanceof JSeparator)
        {
            controls.layoutMenu.remove(last);
        }
    }

    private int indexOnLayoutMenu(Component item)
    {
        if (controls.layoutMenu == null || item == null) return -1;

        for (int i = 0; i < controls.layoutMenu.getMenuComponentCount(); i++)
        {
            if (controls.layoutMenu.getMenuComponent(i) == item) return i;
        }

        return -1;
    }

    /**
     * Empties the track diagram panel when there is no longer a diagram (OB-128), as a grayed tab holding the last
     * railway looks live.  The page cache stays: its pages may come back with their captions.
     */
    public void clearLayoutPanel()
    {
        if (controls.InnerLayoutPanel == null) return;

        controls.InnerLayoutPanel.removeAll();
        controls.InnerLayoutPanel.revalidate();
        controls.InnerLayoutPanel.repaint();
    }

    /** Marks the heading of the layout in use "(in use)"; neither, with no layout loaded. */
    private void refreshHeadings()
    {
        if (localHeading == null) return;

        boolean loaded = ui.getModel() != null && ui.isLayoutLoaded();

        localHeading.setText(heading("ui.main.toolbar.headingLocalLayout", loaded && ui.isLocalLayout()));
        centralStationHeading.setText(heading("ui.main.toolbar.headingCentralStationLayout",
            loaded && !ui.isLocalLayout()));
    }

    private static String heading(String key, boolean inUse)
    {
        return inUse ? I18n.f("ui.main.toolbar.headingInUse", I18n.t(key)) : I18n.t(key);
    }

    /**
     * The three settings that decide what an autonomy setup DRAWS on the ordinary track diagram; none needs a setup.
     */
    public void buildDiagramDrawingMenu()
    {
        final JMenu autonomyToolbarMenu = controls.autonomyToolbarMenu;

        final java.util.prefs.Preferences prefs = Preference.node();

        if (autonomyToolbarMenu == null) return;

        autonomyToolbarMenu.addSeparator();

        // Built here (generated blocks drop hand-written items).  On by default: a vanishing caption surprises more.
        final JCheckBoxMenuItem show = new JCheckBoxMenuItem(
            I18n.t("autolayout.ui.menuShowInactiveLabels"),
            Preference.INACTIVE_LABELS.flag(prefs));

        show.setToolTipText(TooltipText.wrappedIfLong(I18n.t("autolayout.ui.tooltip.menuShowInactiveLabels")));

        show.addActionListener(event ->
        {
            prefs.putBoolean(Preference.INACTIVE_LABELS.key, show.isSelected());

            // Applied to what is already drawn; the grid rebuilds only for other reasons.
            ui.refreshCaptionVisibility();
        });

        autonomyToolbarMenu.add(show);

        this.greyStationLabelsMenuItem = new JCheckBoxMenuItem(I18n.t("ui.main.toolbar.greyStationLabels"));

        this.greyStationLabelsMenuItem.setToolTipText(
            TooltipText.wrappedIfLong(I18n.t("ui.main.toolbar.tooltip.greyStationLabels")));

        this.greyStationLabelsMenuItem.setSelected(Preference.GRAY_STATION_LABELS.flag());

        this.greyStationLabelsMenuItem.addActionListener(event ->
        {
            prefs.putBoolean(Preference.GRAY_STATION_LABELS.key,
                this.greyStationLabelsMenuItem.isSelected());

            // The grid, not a repaint: a caption's color is chosen when it is built.
            ui.repaintLayout();
        });

        autonomyToolbarMenu.add(this.greyStationLabelsMenuItem);

        this.restrictionArrowsMenuItem = new JCheckBoxMenuItem(I18n.t("ui.main.toolbar.restrictionArrows"));

        this.restrictionArrowsMenuItem.setToolTipText(
            TooltipText.wrappedIfLong(I18n.t("ui.main.toolbar.tooltip.restrictionArrows")));

        this.restrictionArrowsMenuItem.setSelected(
            Preference.RESTRICTION_ARROWS.flag(prefs));

        this.restrictionArrowsMenuItem.addActionListener(event ->
        {
            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key,
                this.restrictionArrowsMenuItem.isSelected());

            // The annotation layer, not the grid; handed the overlay's own state, which is safe with no setup loaded.
            ui.showStaticAutonomyLayer(ui.overlayShown());
        });

        autonomyToolbarMenu.add(this.restrictionArrowsMenuItem);

        // And the green (FR-110), chosen apart from the red: either, or both.
        this.allowedDirectionsMenuItem = new JCheckBoxMenuItem(I18n.t("ui.main.toolbar.allowedDirections"));

        this.allowedDirectionsMenuItem.setToolTipText(
            TooltipText.wrappedIfLong(I18n.t("ui.main.toolbar.tooltip.allowedDirections")));

        this.allowedDirectionsMenuItem.setSelected(Preference.ALLOWED_DIRECTIONS.flag());

        this.allowedDirectionsMenuItem.addActionListener(event ->
        {
            prefs.putBoolean(Preference.ALLOWED_DIRECTIONS.key,
                this.allowedDirectionsMenuItem.isSelected());

            ui.showStaticAutonomyLayer(ui.overlayShown());
        });

        autonomyToolbarMenu.add(this.allowedDirectionsMenuItem);
    }

    /** Preferences &gt; Hide Hover Tooltips (FR-168); read when a menu opens, so it needs no refresh. */
    public void mountRightClickTipsMenu()
    {
        ui.installHoverTooltips();

        if (controls.interfaceMenu == null) return;

        final JCheckBoxMenuItem hide = new JCheckBoxMenuItem(
            I18n.t("ui.main.toolbar.hideRightClickTips"),
            ui.hoverTooltipsHidden());

        hide.setToolTipText(TooltipText.wrappedIfLong(I18n.t("ui.main.toolbar.tooltip.hideRightClickTips")));

        hide.addActionListener(event ->
            Preference.node().putBoolean(Preference.HIDE_HOVER_TOOLTIPS.key, hide.isSelected()));

        // Under Remember Window Locations, above the divider (MT-910).
        int under = controls.interfaceMenu.getPopupMenu().getComponentIndex(controls.rememberLocationMenuItem);

        if (under >= 0) controls.interfaceMenu.add(hide, under + 1);
        else controls.interfaceMenu.add(hide);
    }

    /** "Save diagram as a picture", on the Layout menu; built by hand so the feature is one method and one class. */
    public void buildDiagramExportMenu()
    {
        if (controls.layoutMenu == null) return;

        // One item, for the page on screen: a second one asking which page was rarely worth a menu line.
        JMenuItem active = new JMenuItem(I18n.t("layout.ui.menuExportActiveDiagram"));

        active.setToolTipText(TooltipText.wrappedIfLong(I18n.t("layout.ui.tooltipExportActiveDiagram")));

        active.addActionListener(event -> exportDiagram(activeLayoutPage()));

        // At the foot; mountLayoutHeadings puts it below the Central Station section.
        controls.layoutMenu.add(active);

        // Kept so guardLayoutMenu can gray it by name (OB-128).
        this.exportDiagramItem = active;
    }

    /**
     * The diagram page currently on screen, or null; the selector's own answer, so it cannot disagree with the user's
     * view.
     */
    private String activeLayoutPage()
    {
        Object showing = ui.shownPage();

        return showing == null ? null : showing.toString();
    }

    /** Pixels per square for a size picked in the export dialog, the pop-out's own; null for no pick. */
    private Integer diagramTileSizeFor(Object picked)
    {
        return picked == null ? null : ui.layoutSizes().get(picked.toString());
    }

    /**
     * Writes a diagram page to a picture file: asks which page (unless `page` names one), at what size, and where.
     * Drawn OFF the event thread behind a spinner: it WAITS for tile images applied on the event thread, which holding
     * would deadlock.
     */
    private void exportDiagram(String page)
    {
        List<String> pages = ui.getModel().getLayoutList();

        if (pages == null || pages.isEmpty())
        {
            JOptionPane.showMessageDialog(ui.frame(), I18n.t("layout.ui.errorNoDiagramToExport"));

            return;
        }

        // A page renamed or reloaded between opening the menu and choosing falls back to asking.
        if (page != null && !pages.contains(page)) page = null;

        if (page == null)
        {
            page = (String) JOptionPane.showInputDialog(ui.frame(),
                I18n.t("layout.ui.promptWhichDiagram"), I18n.t("layout.ui.menuExportDiagram"),
                JOptionPane.PLAIN_MESSAGE, null, pages.toArray(), pages.get(0));
        }

        if (page == null) return;

        // The pop-out window's sizes, by its names, not a free pixel size, which is not a question about their railway.
        Object[] sizes = ui.layoutSizes().keySet().toArray();

        Object size = JOptionPane.showInputDialog(ui.frame(), I18n.t("layout.ui.promptDiagramSizeChoice"),
            I18n.t("layout.ui.menuExportActiveDiagram"), JOptionPane.PLAIN_MESSAGE, null,
            sizes, sizes[sizes.length - 1]);

        Integer tileSize = diagramTileSizeFor(size);

        if (tileSize == null) return;

        JFileChooser chooser = new QuickFileChooser();

        chooser.setDialogTitle(I18n.t("layout.ui.menuExportDiagram"));

        // A sensible name that is also a legal one, since a page may be called anything at all
        chooser.setSelectedFile(new File(page.replaceAll("[^a-zA-Z0-9 _-]", "_") + ".png"));

        if (chooser.showSaveDialog(ui.frame()) != JFileChooser.APPROVE_OPTION) return;

        File destination = chooser.getSelectedFile();

        if (!destination.getName().toLowerCase().endsWith(".png"))
        {
            destination = new File(destination.getParentFile(), destination.getName() + ".png");
        }

        final File writeTo = destination;
        final int pixels = tileSize;
        final String chosen = page;
        final Exception[] failed = new Exception[1];

        // Off the event thread, behind the spinner: the render WAITS for tile images decoded on the event thread.
        BusyDialog.run(ui.frame(), I18n.t("layout.ui.busyExportingDiagram"),
            () ->
            {
                try
                {
                    DiagramExport.writePng(ui.getModel().getLayout(chosen), pixels, ui, writeTo);
                }
                catch (Exception e)
                {
                    failed[0] = e;
                }
            },
            () ->
            {
                if (failed[0] != null)
                {
                    ui.getModel().log(failed[0]);

                    JOptionPane.showMessageDialog(ui.frame(),
                        I18n.f("layout.ui.errorDiagramExportFailed",
                            String.valueOf(failed[0].getMessage())));

                    return;
                }

                ui.log(I18n.f("layout.ui.infoDiagramExported", writeTo.getAbsolutePath()));

                ui.showFileExplorer(writeTo.getParentFile());
            });
    }

    /** The recorded layout folders, most recent first, without `open` and without repeats (by `File.equals`). */
    public static List<String> recentLayoutsWithout(String open)
    {
        List<String> kept = new ArrayList<>();

        Set<File> seen = new HashSet<>();

        if (open != null && !open.isEmpty()) seen.add(new File(open).getAbsoluteFile());

        for (String path : Preference.RECENT_LAYOUTS.text().split("\n"))
        {
            if (!path.isEmpty() && seen.add(new File(path).getAbsoluteFile())) kept.add(path);
        }

        return kept;
    }

    /** Takes a folder off Recent Layouts (FR-145). */
    private static void forgetRecentLayout(String path)
    {
        List<String> kept = new ArrayList<>();

        for (String recorded : Preference.RECENT_LAYOUTS.text().split("\n"))
        {
            if (!recorded.isEmpty() && !new File(recorded).getAbsoluteFile().equals(new File(path).getAbsoluteFile()))
            {
                kept.add(recorded);
            }
        }

        Preference.node().put(Preference.RECENT_LAYOUTS.key, String.join("\n", kept));
    }

    /** Layouts &gt; Recent Layouts (FR-145), rebuilt each time the Layouts menu opens. */
    private JMenu recentLayoutsMenu;

    /** The layouts it lists now, each opening one. */
    private final List<JMenuItem> recentItems = new ArrayList<>();

    public void mountRecentLayouts()
    {
        if (controls.layoutMenu == null || recentLayoutsMenu != null) return;

        recentLayoutsMenu = new JMenu(I18n.t("ui.main.toolbar.recentLayouts"));

        int open = indexOnLayoutMenu(controls.chooseLocalDataFolderMenuItem);

        if (open >= 0) controls.layoutMenu.add(recentLayoutsMenu, open + 1);
        else controls.layoutMenu.add(recentLayoutsMenu);

        refreshRecentLayouts();
    }

    /**
     * The open layout is not listed; each item reads `recentLabel`.  With none, one gray line says so and the submenu
     * stays live; Show Current Layout Folder ends it for a layout on this computer, under a divider.
     */
    private void refreshRecentLayouts()
    {
        if (recentLayoutsMenu == null) return;

        recentLayoutsMenu.removeAll();

        recentItems.clear();

        List<String> shown = recentLayoutsWithout(ui.localLayoutPath());

        shown = shown.subList(0, Math.min(shown.size(), RECENT_LAYOUTS_SHOWN));

        int number = 0;

        for (final String path : shown)
        {
            JMenuItem item = new JMenuItem(++number + ". " + recentLabel(path, shown));

            item.setToolTipText(TooltipText.wrappedIfLong(path));

            item.addActionListener(e -> openRecentLayout(path));

            recentLayoutsMenu.add(item);

            recentItems.add(item);
        }

        if (shown.isEmpty())
        {
            JMenuItem none = new JMenuItem(I18n.t("ui.main.toolbar.noOtherLayouts"));

            none.setEnabled(false);

            recentLayoutsMenu.add(none);
        }

        JMenuItem folder = controls.showCurrentLayoutFolderMenuItem;

        if (folder != null && ui.isLocalLayout() && ui.isLayoutLoaded())
        {
            recentLayoutsMenu.addSeparator();

            recentLayoutsMenu.add(folder);
        }
    }

    /** The most characters an item's label takes, unless a cut would read like another item's (OB-390). */
    private static final int RECENT_LABEL_MOST = 50;

    /**
     * What a Recent Layouts item reads (OB-390): the folder's name, or where another listed folder shares it, as many
     * of its last folders as tell the two apart after an ellipsis, the whole path only where nothing shorter does.
     */
    static String recentLabel(String path, List<String> shown)
    {
        String label = uncutLabel(path, shown);

        List<String> others = new ArrayList<>();

        for (String other : shown)
        {
            if (!other.equals(path)) others.add(uncutLabel(other, shown));
        }

        String cut = cut(label, others);

        for (String other : others)
        {
            List<String> theirOthers = new ArrayList<>(others);

            theirOthers.remove(other);
            theirOthers.add(label);

            if (cut(other, theirOthers).equals(cut)) return label;
        }

        return cut;
    }

    /** A label cut in the middle past `RECENT_LABEL_MOST`, its head past where it first differs from any of these. */
    private static String cut(String label, List<String> others)
    {
        if (label.length() <= RECENT_LABEL_MOST) return label;

        int head = RECENT_LABEL_MOST / 3;

        for (String other : others)
        {
            int differs = 0;

            while (differs < Math.min(label.length(), other.length())
                && label.charAt(differs) == other.charAt(differs))
            {
                differs++;
            }

            head = Math.max(head, Math.min(differs + 1, RECENT_LABEL_MOST - 1 - RECENT_LABEL_MOST / 5));
        }

        return label.substring(0, head) + "\u2026"
            + label.substring(label.length() - (RECENT_LABEL_MOST - head - 1));
    }

    /** The folder's name, or as many of its last folders as tell it from another listed folder of that name. */
    private static String uncutLabel(String path, List<String> shown)
    {
        List<String> mine = folders(path);

        int needed = 1;

        for (String other : shown)
        {
            List<String> theirs = folders(other);

            if (other.equals(path) || !theirs.get(theirs.size() - 1).equals(mine.get(mine.size() - 1))) continue;

            // One more folder than the two have in common at the end
            int same = 0;

            while (same < Math.min(mine.size(), theirs.size())
                && mine.get(mine.size() - 1 - same).equals(theirs.get(theirs.size() - 1 - same)))
            {
                same++;
            }

            needed = Math.max(needed, same + 1);
        }

        return needed >= mine.size() ? path
            : (needed > 1 ? "\u2026" + File.separator : "")
                + String.join(File.separator, mine.subList(mine.size() - needed, mine.size()));
    }

    /** A path's folders from its root down, the root as written (C:\ or /), so none is empty. */
    private static List<String> folders(String path)
    {
        List<String> out = new ArrayList<>();

        for (File at = new File(path).getAbsoluteFile(); at != null; at = at.getParentFile())
        {
            out.add(0, at.getName().isEmpty() ? at.getPath() : at.getName());
        }

        return out;
    }

    /** Open Layout's rules, without its chooser; a folder that has gone is said once and taken off the list. */
    private void openRecentLayout(String path)
    {
        // Each gate says why it refused; past them, the log shows that the choice arrived (MT-996)
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        if (ui.refuseWhileEditorOpen()) return;

        if (ui.getModel() != null) ui.getModel().logf("ui.main.toolbar.infoOpeningRecentLayout", path);

        File folder = new File(path);

        if (!folder.isDirectory())
        {
            // The submenu is rebuilt when the Layouts menu next opens, not from inside its own item's action, and the
            // message waits until the menu has closed (MT-996)
            forgetRecentLayout(path);

            javax.swing.SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(ui.frame(), I18n.f("ui.main.toolbar.errorRecentLayoutGone", path)));

            return;
        }

        ui.openLayoutFolder(folder);
    }
}
