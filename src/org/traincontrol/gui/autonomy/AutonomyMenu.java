package org.traincontrol.gui.autonomy;

import java.util.List;
import java.awt.Component;
import java.io.IOException;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

/**
 * Setting autonomy up, from the menu bar beside Layouts: what a user does once (choose a configuration, rename one,
 * leave a page out), kept out of the tab strip.  Next to Layouts because a setup belongs to a layout; with no layout
 * the menu is disabled and says why.  Rebuilt each time it opens, so no second copy of the truth can disagree with the
 * first.
 *
 * @author Adam
 */
public class AutonomyMenu extends JMenu
{
    /** What the Autonomy menu asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main extends Manage
    {
        boolean aRunHoldsTheSetup();
        boolean anEditorIsOpenOrOnItsWay();
        boolean autonomyMenuIsUsable();
        boolean canCreateNewLayout();
        void createNewLayout();
        void downloadCentralStationLayout();
        void forceEndAutonomy();
        AutonomySession getAutonomySession();
        AutonomyConfigurationsPanel getAutonomyViewerPanel();
        org.traincontrol.model.ViewListener getModel();
        boolean hasPagesToDownload();
        String heldLayoutFolder();
        boolean isAutonomyBusy();
        boolean isCentralStationConnected();
        boolean isRemoteLayout();
        List<String> locomotivesMoving();
        void openAutonomyEditorOnPage(String page);
        boolean refuseWhileARunHoldsTheSetup(Component source, Runnable putBack);
        void reloadActiveDiagramConfiguration();
        void showAutonomySettingsTab();
        void showOpenEditor();
        String whyAutonomyEditorCannotOpen();
        String whyAutonomyIsUnavailable();
        String whyTheSetupCannotBeRead();
    }

    /** What the Manage list asks of the main window, from the Autonomy menu and the configurations panel alike. */
    public interface Manage
    {
        AutonomyLifecycle autonomyLifecycle();
        void autonomyMenuActed();
        void autonomySetupDeleted();
        java.awt.Frame frame();
        String getActiveDiagramConfiguration();
        boolean refuseWhileARunHoldsTheSetup(Component source);
        boolean refuseWhileEditorOpen();
    }

    private final Main ui;

    public AutonomyMenu(Main ui)
    {
        super(I18n.t("autosetup.ui.menuAutonomy"));

        this.ui = ui;

        // Nothing in the menu bar takes focus, for the same reason nothing in the autonomy panels
        // does: the main window drives locomotives from bare key presses.
        setFocusable(false);

        addMenuListener(new MenuListener()
        {
            @Override
            public void menuSelected(MenuEvent e)
            {
                rebuild();
            }

            @Override
            public void menuDeselected(MenuEvent e)
            {
            }

            @Override
            public void menuCanceled(MenuEvent e)
            {
            }
        });

        refreshEnabled();
    }

    /**
     * Switches the menu on or off according to whether there is a layout to set autonomy up for.  Disabled rather than
     * hidden, with the reason on the tooltip.
     */
    public final void refreshEnabled()
    {
        // The question lives on the window (OB-202): `autonomyTopMenu` holds this slot until start-up builds this menu,
        // so it has to be grayed for the same reasons (`TrainControlUI.autonomyMenuIsUsable`: a layout, and not while
        // the connecting notice holds the bar, OB-187).  Not a local layout: on a Central Station layout the menu opens
        // anyway, onto the download or, while the folder is held, one grayed line.
        setEnabled(ui.autonomyMenuIsUsable());

        setToolTipText(TooltipText.wrapped(ui.whyAutonomyIsUnavailable()));
    }

    /** Autonomy Settings as last built, or null: the one item a run leaves live. */
    private JMenuItem settingsItem;

    private AutonomyConfigurationsPanel actions()
    {
        return ui.getAutonomyViewerPanel();
    }

    /**
     * Grays every item while an editor has the diagram, saying so, and offers the way back to it, in the same words
     * as LayoutMenus.guardLayoutMenu: the two menus are guarded for the same reason.
     */
    private void guardWhileEditing()
    {
        if (!ui.anEditorIsOpenOrOnItsWay()) return;

        String why = TooltipText.wrapped(I18n.t("autosetup.ui.tooltipCloseTheEditor"));

        for (int i = 0; i < getMenuComponentCount(); i++)
        {
            Component part = getMenuComponent(i);

            part.setEnabled(false);

            if (part instanceof JMenuItem) ((JMenuItem) part).setToolTipText(why);
        }

        // First, as the only thing that can be done.
        insert(goToOpenEditorItem(ui::showOpenEditor), 0);

        // Under the item it belongs to: addSeparator appends.
        insertSeparator(1);
    }

    /** Go to the Opened Editor, which brings the open editor forward (OB-033): every menu an editor holds offers it. */
    public static JMenuItem goToOpenEditorItem(Runnable showOpenEditor)
    {
        JMenuItem item = new JMenuItem(I18n.t("autosetup.ui.menuGoToOpenEditor"));

        item.addActionListener(e -> showOpenEditor.run());

        return item;
    }

    /** Builds the menu.  The guide is in the Help menu only. */
    private void rebuild()
    {
        buildItems();

        guardWhileRunning();

        guardWhileEditing();
        // Force End Autonomy (FR-330), last and red, only while autonomy is busy, and after both guards: it saves and
        // rebuilds nothing.
        if (!ui.isAutonomyBusy()) return;
        JMenuItem end = item(I18n.t("autosetup.ui.menuForceEndAutonomy"), ui::forceEndAutonomy);
        end.setForeground(java.awt.Color.RED);
        addSeparator();
        add(end);
    }

    /**
     * Grays what changes the setup while autonomy runs, with the reason on each (MT-613).  Each door still refuses on
     * its own; this says so before the click.  The debug export is grayed only (MT-633).
     *
     */
    private void guardWhileRunning()
    {
        // A route too (`TrainControlUI.aRunHoldsTheSetup`); the sentence every item's door refuses with
        if (!ui.aRunHoldsTheSetup()) return;

        String why = TooltipText.wrapped(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING));

        for (int i = 0; i < getMenuComponentCount(); i++)
        {
            Component part = getMenuComponent(i);

            if (!(part instanceof JMenuItem) || part == settingsItem) continue;

            part.setEnabled(false);

            ((JMenuItem) part).setToolTipText(why);
        }
    }

    private void buildItems()
    {
        removeAll();

        settingsItem = null;

        final AutonomyConfigurationsPanel actions = actions();
        AutonomySession session = ui.getAutonomySession();

        if (actions == null || session == null)
        {
            // A dead sentence, unless a download would answer it (OB-093), so it is offered as a choice, download or
            // create (MT-548): the download is grayed with its reason where it would do nothing, and Create New Layout
            // is grayed exactly when its Layouts item is.  Only when a download is the answer: this branch is also
            // taken for reasons it would not touch.  Not while the layout folder is held: a copy would leave it behind.
            String held = ui.heldLayoutFolder();
            if (ui.isRemoteLayout() && held == null)
            {
                JMenu offer = new JMenu(I18n.t("autosetup.ui.menuNoSetupPossible"));

                JMenuItem download = new JMenuItem(I18n.t("ui.main.toolbar.downloadCSLayout"));

                boolean canDownload = ui.hasPagesToDownload() && ui.isCentralStationConnected();

                download.setEnabled(canDownload);

                if (!canDownload)
                {
                    download.setToolTipText(TooltipText.wrappedIfLong(I18n.t("autosetup.ui.tooltipNoLayoutToDownload")));
                }

                download.addActionListener(event -> ui.downloadCentralStationLayout());

                JMenuItem create = new JMenuItem(I18n.t("ui.main.toolbar.createLayout"));

                create.setEnabled(ui.canCreateNewLayout());

                create.addActionListener(event -> ui.createNewLayout());

                offer.add(download);
                offer.add(create);

                add(offer);

                return;
            }

            // A held folder (OB-558) says so, its reason in the bar's tooltip; a setup that is there and would not read
            // says so, with the reason on the grayed line.  The window keeps why.
            String unreadable = ui.whyTheSetupCannotBeRead();

            JMenuItem none = new JMenuItem(I18n.t(held != null ? "autosetup.ui.menuFolderHeld" : unreadable != null
                ? "autosetup.ui.menuSetupUnreadable" : "autosetup.ui.menuNoSetupPossible"));
            none.setEnabled(false);

            if (unreadable != null)
            {
                none.setToolTipText(TooltipText.wrapped(I18n.f("autosetup.ui.errorSetupUnreadable", unreadable)));
            }

            add(none);

            return;
        }

        List<String> names = session.getStore().getConfigurationNames();

        String running = ui.getActiveDiagramConfiguration();

        // Nothing set up yet: no submenus of empty things, but two ways to get started (FR-007): "it should be possible
        // to initially load autonomy from an import, not just forcing the creation of a new one."
        if (names.isEmpty())
        {
            add(addConfigurationItem(actions));

            add(item(I18n.t("autosetup.ui.btnImportConfiguration"), () ->
            {
                actions.importConfiguration();

                ui.autonomyMenuActed();
            }));
        }
        else
        {
            // The configurations get a submenu of their own, where a name like "Adam 1" would read as an action; the
            // heading carries the running one.
            JMenu choose = new JMenu(I18n.f("autosetup.ui.menuConfigurations",
                running == null ? I18n.t("autosetup.ui.menuNoneRunning") : running));

            // Radio, because exactly one runs
            ButtonGroup group = new ButtonGroup();

            for (final String name : names)
            {
                JRadioButtonMenuItem choice =
                    new JRadioButtonMenuItem(name, name.equals(running));

                group.add(choice);

                choice.addActionListener(e ->
                {
                    if (actions.refusedWhileRunning()) return;

                    actions.setSelectedConfiguration(name);
                    actions.load(name, true);

                    ui.autonomyMenuActed();
                });

                choose.add(choice);
            }

            add(choose);

            boolean loaded = running != null;

            // Directly under the configuration it manages: choosing one and managing the set of them are one subject.
            JMenu manage = new JMenu(I18n.t("autosetup.ui.btnManage"));

            addManageItems(manage, ui, actions, session);

            add(manage);

            // Editing and page exclusions ask only that a configuration be chosen: they are how a setup that will not
            // load gets fixed, so gating them on a running setup locked the door on the room the user was being sent
            // to.
            boolean chosen = session.getStore().getActiveConfiguration() != null;

            // The settings for the whole setup (pace, how many trains at once, what a train may do on arrival) live on
            // a tab inside a tab that nobody finds.  Loaded, not merely chosen: that tab is built when a configuration
            // loads.
            JMenuItem settings = settingsItem = item(I18n.t("autosetup.ui.menuGlobalSettings"), () ->
            {
                ui.showAutonomySettingsTab();
            });

            settings.setEnabled(loaded);

            settings.setToolTipText(TooltipText.wrapped(loaded
                ? I18n.t("autosetup.ui.tooltipGlobalSettings")
                : I18n.t("autosetup.ui.tooltipNeedsLoaded")));

            add(settings);

            // Fenced off by itself, as the only item here that changes the railway: below the line the editor starts
            // naming stations and setting which way trains may run, and the pages submenu decides which pages it sees.
            addSeparator();

            JMenu edit = editMenu(session);

            // And not while trains are running (OB-045): a grayed item says before the click what a refusal says after.
            // While autonomy runs `guardWhileRunning` grays the rest of the menu with it, bar Autonomy Settings and
            // Documentation; this item asks the editor's own refusals as well, at rest, through
            // `whyAutonomyEditorCannotOpen` as DiagramAutonomyContextMenu.addSetupMenu does, rather than re-deriving
            // them by hand.
            String editRefusal = ui.whyAutonomyEditorCannotOpen();
            boolean pagesAvailable = edit.getItemCount() > 0;

            edit.setEnabled(editRefusal == null && pagesAvailable);
            String editReason = editRefusal != null ? I18n.t(editRefusal)
                : !pagesAvailable ? I18n.t("autosetup.ui.tooltipNeedsLoaded") : null;

            edit.setToolTipText(editReason == null ? null : TooltipText.wrapped(editReason));
            add(edit);

            // Directly under the editor, because it answers the question the editor list raises: a page left out does
            // not appear in the list above.
            JMenu pages = pagesMenu(session);
            pages.setEnabled(chosen);
            pages.setToolTipText(chosen ? null : TooltipText.wrapped(I18n.t("autosetup.ui.tooltipNeedsLoaded")));
            add(pages);
        }

        // Exporting the derived graph, for a debug session and only when there is a graph to export: with no setup, or
        // one that will not build, pressing it would produce nothing or an invalid graph.
        boolean inspectable = ui.getModel() != null && ui.getModel().isDebug()
            && !session.getStore().getConfigurationNames().isEmpty()
            && session.getStore().getActiveConfiguration() != null
            && session.getReducer() != null
            && !session.checks().hasBlockingProblems();

        if (inspectable)
        {
            addSeparator();

            add(item(I18n.t("autosetup.ui.menuExportRawGraph"), () -> actions.inspect()));
        }
    
        // Everything grayed while an editor has the diagram, rather than nothing shown (MT-111): a grayed item says
        // "this exists and not now".  Every item here saves the setup or rebuilds the main window, and an open editor
        // makes both unsafe: saving commits edits that editor has not saved, and the rebuild redraws the main diagram
        // with the editor's edit flag still set on the shared page.
    }

    /**
     * Adding a configuration, offered for the very first setup alone (Adam: "One door: do it").  Once one exists,
     * Manage's New Configuration copies it, so a station's rules, the settings and the speeds are never entered twice.
     */
    private JMenuItem addConfigurationItem(final AutonomyConfigurationsPanel actions)
    {
        JMenuItem add = item(I18n.t("autosetup.ui.menuInitialize"), () ->
        {
            actions.initialize();

            ui.autonomyMenuActed();
        });

        add.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipAddConfiguration")));

        return add;
    }

    /**
     * The session's pages in the order the window shows them, for a menu; the session's own list is name-sorted, which
     * its links index, and is left as it is.
     */
    private List<LayoutDiagram> shownOrder(AutonomySession session)
    {
        List<LayoutDiagram> out = new java.util.ArrayList<>(session.getPages());
        final List<String> shown = ui.getModel().getLayoutList();

        out.sort((a, b) -> Integer.compare(shown.indexOf(a.getName()), shown.indexOf(b.getName())));

        return out;
    }

    /**
     * Opening the setup editor, one item per page: a submenu, since the question is a list to pick from.  Pages
     * autonomy has been told to ignore are left out: every square on one is grayed and refuses.
     */
    private JMenu editMenu(final AutonomySession session)
    {
        JMenu edit = new JMenu(I18n.t("autosetup.ui.menuEditAutonomy"));

        for (LayoutDiagram page : shownOrder(session))
        {
            final String name = page.getName();

            if (session.getStore().getExcludedPages().contains(name)) continue;

            edit.add(item(name, () -> ui.openAutonomyEditorOnPage(name)));
        }

        return edit;
    }

    /**
     * Fills the one Manage list, for the Autonomy menu and the Autonomy tab's Manage button.  Each door keeps its own
     * refusal; what acts on the configuration in use is grayed until one is, Delete (OB-319) only with none to delete.
     */
    static void addManageItems(java.awt.Container into, final Manage ui, final AutonomyConfigurationsPanel actions,
        final AutonomySession session)
    {
        boolean loaded = ui.getActiveDiagramConfiguration() != null;

        String needsLoaded = TooltipText.wrapped(I18n.t("autosetup.ui.tooltipNeedsLoaded"));

        // New starts blank (no locomotives, no timetable); Save As duplicates the one in use.  Add a Configuration is
        // offered only before there is one.
        JMenuItem copy = item(I18n.t("autosetup.ui.menuNewConfiguration"), () ->
        {
            actions.newConfiguration();

            ui.autonomyMenuActed();
        });

        copy.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipNewConfiguration")));

        JMenuItem saveAs = item(I18n.t("autosetup.ui.menuSaveAsConfiguration"), () ->
        {
            actions.saveAs();
            ui.autonomyMenuActed();
        });

        saveAs.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipSaveAsConfiguration")));

        JMenuItem rename = item(I18n.t("autosetup.ui.menuRenameConfiguration"), () ->
        {
            actions.rename();

            ui.autonomyMenuActed();
        });

        JMenuItem deleteOne = item(I18n.t("autosetup.ui.menuDeleteConfiguration"), () ->
        {
            actions.delete();

            ui.autonomyMenuActed();
        });

        // Into the running configuration Import refuses a file that would replace it and takes an old file's gaps
        // without its trains.  It is most needed when the current setup will not load.
        JMenuItem importItem = item(I18n.t("autosetup.ui.btnImportConfiguration"), () ->
        {
            actions.importConfiguration();

            ui.autonomyMenuActed();
        });

        JMenuItem exportItem = item(I18n.t("autosetup.ui.btnExportConfiguration"), () -> actions.exportConfiguration());

        for (JMenuItem each : new JMenuItem[] {saveAs, rename, exportItem})
        {
            each.setEnabled(loaded);

            if (!loaded) each.setToolTipText(needsLoaded);
        }

        boolean anyToDelete = !session.getStore().getConfigurationNames().isEmpty();

        deleteOne.setEnabled(anyToDelete);

        if (!anyToDelete) deleteOne.setToolTipText(needsLoaded);

        // Stopping without deleting, the smaller of the two things wanted here: every other path replaces one
        // configuration with another.
        JMenuItem unload = item(I18n.t("autosetup.ui.menuUnloadAutonomy"), () -> ui.autonomyLifecycle().unloadAutonomy());

        unload.setEnabled(loaded);
        unload.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintUnloadAutonomy")));

        // The way back out of having set autonomy up at all.
        JMenuItem forget = item(I18n.t("autosetup.ui.menuDeleteSetup"), () -> deleteEverything(ui, session));

        forget.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintDeleteSetup")));

        for (Component part : new Component[] {copy, new JPopupMenu.Separator(), saveAs, rename, deleteOne,
            new JPopupMenu.Separator(), importItem, exportItem, new JPopupMenu.Separator(),
            unload, forget})
        {
            into.add(part);
        }
    }

    /**
     * Removes the whole setup, having asked twice over: the message names the layout and says what
     * survives, and the default answer is no.
     */
    private static void deleteEverything(Manage ui, AutonomySession session)
    {
        if (ui.refuseWhileEditorOpen()) return;

        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        int names = session.getStore().getConfigurationNames().size();

        // TrainControl's own button text - see the note in AutonomyEditorPanel.  An INDEX comes back,
        // and defaulting to No matters more here than anywhere: this deletes a whole setup.
        int answer = JOptionPane.showOptionDialog(ui.frame(),
            I18n.f("autosetup.ui.confirmDeleteSetup", names),
            I18n.t("autosetup.ui.menuDeleteSetup"),
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]);

        if (answer != 0) return;

        try
        {
            session.getStore().configurationFiles().deleteEverything();

            session.rebuild();
        }
        catch (IOException e)
        {
            JOptionPane.showMessageDialog(ui.frame(),
                I18n.f("autosetup.ui.errorDeleteSetupFailed", String.valueOf(e.getMessage())));
        }

        // Whatever happened, nothing is running against it any more
        ui.autonomySetupDeleted();
    }

    /**
     * Which pages autonomy uses, one checkbox each: a list with a tick against each is what a menu of checkboxes is,
     * and the menu does not close between ticks, so several pages can be changed in one visit.
     */
    private JMenu pagesMenu(final AutonomySession session)
    {
        JMenu pages = new JMenu(I18n.t("autosetup.ui.btnExcludePage"));

        for (LayoutDiagram page : shownOrder(session))
        {
            final String name = page.getName();

            boolean used = !session.getStore().getExcludedPages().contains(name);

            final JCheckBoxMenuItem box = new JCheckBoxMenuItem(name, used);

            box.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.tooltipPageInConfiguration")));

            box.addActionListener(e ->
            {
                // Not under an open editor: the save reconciles and the reload rebuilds under it
                if (ui.refuseWhileEditorOpen())
                {
                    box.setSelected(!box.isSelected());
                    return;
                }

                // Refused while trains are running: the running layout is built from the configuration as loaded and
                // nothing here rebuilds it, so ticking a page off mid-run would leave the layout routing trains to
                // those stations.
                if (ui.refuseWhileARunHoldsTheSetup(ui.frame(), () -> box.setSelected(!box.isSelected()))) return;

                // Applying this rebuilds the layout, and every configuration load stops everything, including a train
                // somebody is driving by hand.  isAutonomyBusy above covers a hand dispatch; what is left is a train
                // driven on the throttle alone, which nothing counts and this still sees.
                if (ui.getActiveDiagramConfiguration() != null)
                {
                    List<String> moving = ui.locomotivesMoving();

                    if (!moving.isEmpty()
                        && JOptionPane.showOptionDialog(ui.frame(),
                            I18n.f("autosetup.ui.confirmExcludeStopsTrains",
                                String.valueOf(moving.size())),
                            I18n.t("ui.dialogConfirm"), JOptionPane.YES_NO_OPTION,
                            JOptionPane.WARNING_MESSAGE, null,
                            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) != 0)
                    {
                        box.setSelected(!box.isSelected());
                        return;
                    }
                }

                session.setPageExcluded(name, !box.isSelected());

                try
                {
                    // The reconciliation the save returns is shown, not dropped: it reports what the save had to let
                    // go.
                    AutonomyReport.show(ui.frame(), session.save());
                }
                catch (IOException io)
                {
                    JOptionPane.showMessageDialog(ui.frame(), String.valueOf(io.getMessage()));
                }

                ui.autonomyMenuActed();

                // And the layout itself, so what is drawn and what is driven are built from the same list of pages.
                // Does nothing when none is loaded.
                ui.reloadActiveDiagramConfiguration();
            });

            pages.add(box);
        }

        return pages;
    }

    private static JMenuItem item(String text, final Runnable action)
    {
        JMenuItem menuItem = new JMenuItem(text);

        menuItem.addActionListener(e -> action.run());

        return menuItem;
    }
}
