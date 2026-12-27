package org.traincontrol.gui.autonomy;

import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.SetupRepairs;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.util.Dialogs;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.DetailsArea;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import java.awt.Component;
import java.util.Collections;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.UIManager;
import javax.swing.GroupLayout;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuEvent;
import org.traincontrol.util.I18n;
import org.traincontrol.model.ViewListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;

/** The autonomy session's life, and the menu, strip and Auto tabs mounted around it. */
public final class AutonomyLifecycle
{
    /** What the lifecycle asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main extends org.traincontrol.gui.util.FeatureMain.WithSetup
    {
        void arrangeFileMenu();
        AutonomyMenu autonomyMenu();
        AutonomyOverlayToggle autonomyOverlayToggle();
        AutonomySettingsTab autonomySettingsTab();
        CaptionVisibility captionVisibility();
        org.traincontrol.gui.layout.DiagramMonitorDriver diagramMonitorDriver();
        void findRoute();
        void forgetLiveSetupMenus();
        org.traincontrol.gui.layout.DiagramTileRegistry getDiagramTileRegistry();
        void layoutEditorFollowsRename(String from, String to);
        JMenu layoutMenu();
        org.traincontrol.gui.layout.LayoutMenus layoutMenus();
        void newAutonomyMenu();
        AutonomyConfigurationsPanel newAutonomyViewerPanel(AutonomySession session);
        AutonomyOverlayToggle newAutonomyOverlayToggle();
        boolean openEditorIsDisplayable();
        java.awt.Window openLayoutEditorWindow();
        java.util.Map<TileGraph.TileKey, org.traincontrol.base.LayoutDiagramComponent> squaresCut();
        void openAutonomyEditor(TileGraph.TileKey where);
        boolean refuseALinkOrSyncWhileEditorOpen(Component c);
        boolean refuseWhileAutonomyRunning(Component c);
        void restoreFromBackup();
        JMenuItem restoreDataMenuItem();
        ReturnHomeController returnHomeController();
        String routesRunningRefusal();
        void setRestoreDataMenuItem(JMenuItem item);
        Object shownPage();
        void autonomyMenuActed();
        void blankLayoutStationLabels();
        void captureRunningLayout();
        void captureRunningLayout(boolean underWayToo);
        DiagramTrainKeys diagramLocGestures();
        void disableReturnHome(String reason);
        void forgetTheRailway();
        String heldLayoutFolder();
        boolean isPageExcludedFromAutonomy(String page);
        String localLayoutPath();
        void newRoute();
        void readTheHeldFolderAgain(Component c);
        void refreshConfigurationTitles();
        void refreshCoveredTrack();
        void refreshWhatWaitsForTheTrains();
        boolean refuseWhileEditorOpen();
        boolean refusedWhileSomethingElseRuns();
        void repaintAutoLocListLite();
        void resetLayoutStationLabels();
        void setAutoTabEnabled(boolean enabled);
        TimetableTab timetableTab();
        void updateVisiblePoints();
    }

    /** The Autonomy tab's panels and the menus the run mounts into, drawn by the window's form. */
    public static final class Controls
    {
        final JTabbedPane locCommandPanels;
        final JPanel locCommandTab, timetablePanel, autoSettingsPanel;
        final JButton startAutonomy, gracefulStop, executeTimetable;
        final JScrollPane LayoutArea;
        final JMenuBar mainMenuBar;
        final JMenu fileMenu, routesMenu, autonomyTopMenu;

        public Controls(JTabbedPane locCommandPanels, JPanel locCommandTab, JPanel timetablePanel,
            JPanel autoSettingsPanel, JButton startAutonomy, JButton gracefulStop,
            JButton executeTimetable, JScrollPane LayoutArea, JMenuBar mainMenuBar, JMenu fileMenu,
            JMenu routesMenu, JMenu autonomyTopMenu)
        {
            this.locCommandPanels = locCommandPanels;
            this.locCommandTab = locCommandTab;
            this.timetablePanel = timetablePanel;
            this.autoSettingsPanel = autoSettingsPanel;
            this.startAutonomy = startAutonomy;
            this.gracefulStop = gracefulStop;
            this.executeTimetable = executeTimetable;
            this.LayoutArea = LayoutArea;
            this.mainMenuBar = mainMenuBar;
            this.fileMenu = fileMenu;
            this.routesMenu = routesMenu;
            this.autonomyTopMenu = autonomyTopMenu;
        }
    }

    private final Main ui;
    private final Controls controls;
    /** The run's state, read by the window through its methods. */
    private final AutonomyRun run = new AutonomyRun();
    private AutonomyBanner autonomyDiagramBanner;
    /** The band holding the banner and the controls, kept so its color can follow whether autonomy sees this page. */
    private JPanel autonomyDiagramStrip;
    private AutonomyConfigurationsPanel autonomyViewerPanel;
    private JMenuItem findRouteMenuItem;

    public AutonomyLifecycle(Main ui, Controls controls)
    {
        this.ui = ui;
        this.controls = controls;
    }

    public AutonomyRun run()
    {
        return run;
    }

    /** How the railway was built and the railway it describes; the old-file import keeps it with its setup snapshot. */
    static final class SettingsAsBuiltNote
    {
        private final Object railway;

        private final JSONObject settings;

        private SettingsAsBuiltNote(Object railway, JSONObject settings)
        {
            this.railway = railway;
            this.settings = settings;
        }
    }

    /** How the railway was built, for a door that may put the setup back (OB-343); null where it is not known. */
    SettingsAsBuiltNote noteSettingsAsBuilt()
    {
        Object railway = ui.getModel() == null ? null : ui.getModel().getAutoLayoutIfLoaded();

        JSONObject built = run.settingsAsBuilt();

        if (railway == null || railway != run.settingsBuiltFor() || built == null) return null;

        return new SettingsAsBuiltNote(railway, new JSONObject(built.toString()));
    }

    /** Restores the record from a note (null is ignored), only for the railway the note was taken from. */
    void putSettingsAsBuiltBack(SettingsAsBuiltNote noted)
    {
        if (noted == null || noted.railway != run.settingsBuiltFor()) return;

        run.setSettingsAsBuilt(new JSONObject(noted.settings.toString()));
    }

    public AutonomyConfigurationsPanel getAutonomyViewerPanel()
    {
        return autonomyViewerPanel;
    }

    /**
     * Puts the autonomy menu in the bar, once, in the slot of the placeholder in the form (OB-202), so the bar has an
     * Autonomy menu from the first frame; the fallback keeps it beside Layouts if the placeholder is taken out.
     */
    public void mountAutonomyMenu()
    {
        if (ui.autonomyMenu() == null)
        {
            ui.newAutonomyMenu();

            JMenuBar mainMenuBar = controls.mainMenuBar;

            int at = -1;

            for (int i = 0; i < mainMenuBar.getMenuCount(); i++)
            {
                if (mainMenuBar.getMenu(i) == controls.autonomyTopMenu)
                {
                    at = i;
                    break;
                }
            }

            if (at >= 0)
            {
                mainMenuBar.remove(controls.autonomyTopMenu);
            }
            else
            {
                // No placeholder: put it after Layouts, which is where one would have been.
                at = mainMenuBar.getMenuCount();

                for (int i = 0; i < mainMenuBar.getMenuCount(); i++)
                {
                    if (mainMenuBar.getMenu(i) == ui.layoutMenu())
                    {
                        at = i + 1;
                        break;
                    }
                }
            }

            mainMenuBar.add(ui.autonomyMenu(), at);
            mainMenuBar.revalidate();
            mainMenuBar.repaint();
        }

        ui.autonomyMenu().refreshEnabled();
    }

    /** Wires the Layout menu's additions and the Autonomy menu for every layout, and the page menus for a local one. */
    public void mountAutonomyControls()
    {
        AutonomySession session = ui.getAutonomySession();

        // Above the no-session return: a Central Station layout always has a null `session`, and these concern the
        // Layout menu, not a session.
        ui.layoutMenus().mountLayoutHeadings();
        ui.layoutMenus().mountManagePages();
        ui.layoutMenus().mountRecentLayouts();
        mountRestoreFromBackup();
        mountFindRoute();

        if (ui.layoutMenu() != null && ui.layoutMenu().getMenuListeners().length == 0)
        {
            ui.layoutMenu().addMenuListener(new javax.swing.event.MenuListener()
            {
                @Override
                public void menuSelected(MenuEvent e)
                {
                    ui.layoutMenus().guardLayoutMenu();
                }

                @Override
                public void menuDeselected(MenuEvent e) { }

                @Override
                public void menuCanceled(MenuEvent e) { }
            });
        }

        // For every layout, and above the return: a window that started on a Central Station layout needs the menu too.
        mountAutonomyMenu();

        // No local copy, no setup (OB-254): the menu above is what such a layout gets.
        if (session == null) return;

        // The home of the actions the Autonomy menu runs.
        if (autonomyViewerPanel == null) autonomyViewerPanel = ui.newAutonomyViewerPanel(session);
    }

    /** Shows or hides the tabs that only mean something with a valid autonomy layout loaded. */
    public void setAutonomyDependentTabs(boolean valid)
    {
        if (!valid)
        {
            controls.locCommandPanels.remove(controls.locCommandTab);
            controls.locCommandPanels.remove(controls.timetablePanel);
            controls.locCommandPanels.remove(controls.autoSettingsPanel);

            // An empty Auto tab says nothing about why, so gray it, like the track diagram tab with no layout.
            ui.setAutoTabEnabled(false);

            controls.startAutonomy.setEnabled(false);

            // Not a bare setEnabled(false): that would keep a previous session's tooltip on the button.
            ui.disableReturnHome(I18n.t("autosetup.ui.whyNoLayout"));

            return;
        }

        ui.setAutoTabEnabled(true);

        // remove-then-insert so a second load does not stack duplicates
        controls.locCommandPanels.remove(controls.locCommandTab);
        controls.locCommandPanels.remove(controls.timetablePanel);
        controls.locCommandPanels.remove(controls.autoSettingsPanel);

        controls.locCommandPanels.insertTab(I18n.t("autolayout.ui.tabLocomotiveCommands"),
            null, controls.locCommandTab, null, 0);
        controls.locCommandPanels.insertTab(I18n.t("autolayout.ui.tabTimetable"),
            null, controls.timetablePanel, null, 1);
        controls.locCommandPanels.insertTab(I18n.t("autolayout.ui.tabAutonomySettings"),
            null, controls.autoSettingsPanel, null, 2);

        ui.autonomySettingsTab().loadAutoLayoutSettings();

        controls.startAutonomy.setEnabled(true);
        ui.returnHomeController().refreshReturnHomeButton();
        controls.executeTimetable.setEnabled(true);
        controls.gracefulStop.setEnabled(false);

        // grayed again if the trains still run
        ui.refreshWhatWaitsForTheTrains();
    }

    /**
     * The strip above the track diagram, made once and kept: a banner for what the user needs to know about autonomy,
     * and the controls for a running setup.  Built even when nothing is loaded, or an unloaded setup would say nothing.
     */
    public void ensureDiagramStrip()
    {
        if (ui.autonomyOverlayToggle() != null) return;

        AutonomyOverlayToggle toggle = ui.newAutonomyOverlayToggle();

        autonomyDiagramBanner = new AutonomyBanner();

        // Starts hidden; it appears when it has something to offer.  No X: this offer is a state with its button.
        autonomyDiagramBanner.setVisible(false);

        autonomyDiagramStrip = new JPanel(new BorderLayout());

        JPanel strip = autonomyDiagramStrip;
        strip.setOpaque(true);
        strip.setBackground(Color.WHITE);

        strip.add(autonomyDiagramBanner, BorderLayout.NORTH);
        strip.add(toggle, BorderLayout.CENTER);

        // Nothing in the main window may hold the keyboard: bare key presses drive locomotives
        AutonomyConfigurationsPanel.unfocusable(strip);

        // Above the scroll pane, not inside it (OB-148): a column header scrolls with the view.  Swapped in at runtime
        // because the layout comes from the generated form.
        java.awt.Container home = controls.LayoutArea.getParent();

        if (home != null && home.getLayout() instanceof GroupLayout)
        {
            JPanel stacked = new JPanel(new BorderLayout());

            stacked.setOpaque(false);

            ((GroupLayout) home.getLayout()).replace(controls.LayoutArea, stacked);

            stacked.add(strip, BorderLayout.NORTH);
            stacked.add(controls.LayoutArea, BorderLayout.CENTER);

            home.revalidate();
            home.repaint();
        }
        else
        {
            // Whatever the form does next, the strip must appear somewhere; the column header will do.
            controls.LayoutArea.setColumnHeaderView(strip);
            controls.LayoutArea.revalidate();
        }
    }

    /** The setup for the loaded layout, created on demand; null when the layout cannot hold one (no local folder). */
    public AutonomySession getAutonomySession()
    {
        if (run.autonomySession != null) return run.autonomySession;

        run.autonomySetupUnreadable = null;

        String path = ui.localLayoutPath();

        if (path == null || path.isEmpty()) return null;

        AutonomySession session = new AutonomySession(new File(path));

        if (!session.isUsable()) return null;
        // Its reads take the repairs failed saves left its files lacking.
        session.getStore().repairs().shareLacking(lacking);

        try
        {
            java.util.List<org.traincontrol.base.LayoutDiagram> pages = new ArrayList<>();

            // Name-sorted: a link's number indexes this list
            for (String name : ui.getModel().getLayoutListByName()) pages.add(ui.getModel().getLayout(name));

            session.open(pages);
            SwingUtilities.invokeLater(this::sayWhoseFilesWon);

            // A setup left mid-edit is put back to how it was (OB-108), after open and before anything can save.  Not
            // while the layout editor is open: `resetAutonomySession` throws the session away mid-edit.
            boolean editorOpen = ui.openEditorIsDisplayable();

            if (!editorOpen && session.edits().revertUnfinishedEdit())
            {
                ui.getModel().logf("autosetup.log.unfinishedEditReverted");
            }
            else if (!editorOpen && session.edits().unusableEditNote())
            {
                // Logged: an unreadable note is kept for a newer build and refused at every start.
                ui.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.unfinishedEditNoteUnusable");
            }

            // The pages it rewrote are logged: captions leave the `.cs2` one-way (`saveChanges` keeps a `.cs2.bak`).
            if (!session.migration().getMigratedPages().isEmpty())
            {
                // The setup is saved before any page is written, so a page whose write throws keeps its labels on disk.
                ui.getModel().logf("autosetup.log.captionsMigrated",
                    String.join(", ", session.migration().getMigratedPages()),
                    session.migration().getMigratedCaptions());
            }

            // Reported once: the setup was saved that way as it opened (OB-351).
            for (String line : session.migration().takeSquaresBroughtToTheirArrows()) ui.getModel().log(line);

            // A page that could not be rewritten keeps its old labels and migrates again next time; the user is told.
            if (!session.migration().getMigrationFailures().isEmpty())
            {
                final String pagesLeft = String.join(", ", session.migration().getMigrationFailures());

                SwingUtilities.invokeLater(() ->
                    JOptionPane.showMessageDialog(ui.frame(),
                        I18n.f("autosetup.ui.errorLabelWriteFailed", pagesLeft)));
            }
        }
        catch (Exception e)
        {
            // Translated, as a setup from a newer TrainControl names a message key
            ui.getModel().log(new java.io.IOException(describeSetupFailure(e), e));

            // Kept for the doors, which must not take an unreadable setup for a layout with no folder.
            run.autonomySetupUnreadable = describeSetupFailure(e);

            return null;
        }

        // How the session learns a train's length (FR-046): a function and not a copied map, so the model stays the
        // only record of the number.
        session.setTrainLengthSource(name ->
        {
            org.traincontrol.base.Locomotive loc = name == null ? null : ui.getModel().getLocByName(name);

            return loc == null ? null : loc.getTrainLength();
        });

        session.setLocomotiveSource(name -> name == null ? null : ui.getModel().getLocByName(name));

        // The running railway from the moment the session is made: refusing a direction or a link asks where its trains
        // stand, which a session told only by the editor would judge against the setup alone.
        session.setRunningLayoutSource(() -> ui.getModel() == null ? null : ui.getModel().getAutoLayoutIfLoaded());

        session.setSquaresCutSource(ui::squaresCut);

        run.autonomySession = session;

        return run.autonomySession;
    }

    /** Drops the setup so the next request reads it again; called when the layout changes underneath it. */
    public void resetAutonomySession()
    {
        // Save BEFORE forgetting: with activeDiagramConfiguration nulled the exit-path capture (gated on it) skips
        // everything, and a re-download would drop every placement, home and setting made since the last save.
        ui.captureRunningLayout();

        // What the last save could not write is tried once more, else kept as it is now, and said (OB-777): posted twice,
        // to come after what a page edit's refresh posts, its editor's return with it
        try
        {
            if (run.autonomySession != null && run.autonomySession.getStore().repairs().keepUnsaved())
                run.autonomySession.saveWithoutReconciling();
        }
        catch (java.io.IOException e)
        {
            ui.getModel().log(e);
            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> warn(ui.openLayoutEditorWindow(),
                I18n.t("layout.ui.infoSetupKeptUntilSaved"))));
        }
        run.autonomySession = null;

        // The driver holds indexes derived from the old session and would light tiles from a stale graph.
        if (ui.diagramMonitorDriver() != null) ui.diagramMonitorDriver().stop();

        // A replaced diagram reuses the registry's page-and-coordinate keys for different track; register() would
        // replay the old badges and arrows.
        if (ui.getDiagramTileRegistry() != null) ui.getDiagramTileRegistry().reset();
        // And the captions, which no Point may write again: a destination's orange outlives its run (OB-519).
        ui.blankLayoutStationLabels();

        setAutonomyDependentTabs(false);

        autonomyViewerPanel = null;

        // Remembered, for a load of it to carry its trains across
        if (run.activeDiagramConfiguration != null) run.forgottenByTheReset = run.activeDiagramConfiguration;

        run.activeDiagramConfiguration = null;

        // Takes the trains' lines off: nothing is loaded now (OB-307).
        ui.refreshCoveredTrack();

        ui.forgetLiveSetupMenus();

        mountAutonomyControls();

        // After the session is built again, which an autonomy editor's title asks (FR-127)
        ui.refreshConfigurationTitles();
    }

    private void warn(Component over, String message)
    {
        Dialogs.option(over, ui.frame(), message, I18n.t("autolayout.ui.tabAutonomy"), JOptionPane.DEFAULT_OPTION,
            JOptionPane.WARNING_MESSAGE, null, null);
    }

    /** Says once which setups were changed by others meanwhile and read in place of what was kept (OB-777). */
    private void sayWhoseFilesWon()
    {
        for (File in = SetupRepairs.nextOvertaken(lacking); in != null; in = SetupRepairs.nextOvertaken(lacking))
        {
            warn(ui.openLayoutEditorWindow(), I18n.f("layout.ui.infoSetupChangedElsewhere", in.getPath()));
        }
    }

    /** The confirm-and-stop gate for loading a configuration from the diagram (OB-254); true to proceed. */
    boolean prepareAutonomyReload()
    {
        if (ui.getModel() == null) return false;

        if (ui.getModel().hasAutoLayout() && ui.isAutonomyBusy())
        {
            int result = JOptionPane.showOptionDialog(
                ui.frame(),
                I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives"),
                I18n.t("loc.ui.dialogConfirmReset"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                WrappingOptionPaneUI.YES_NO_OPTS[1] // default to leaving the running layout alone
            );

            if (result != JOptionPane.YES_OPTION) return false;

            // The autonomy stop below does not stop a route (an s88 route can fire from an autonomy train).
            if (ViewListener.aRouteIsExecuting(ui.getModel()))
            {
                JOptionPane.showMessageDialog(ui.frame(), ui.routesRunningRefusal());

                return false;
            }

            run.gracefulStopRequested = true;

            // Counts a stop first (every dispatched journey obeys it), then autonomy stops choosing, then every train
            // stops.
            ui.getModel().getAutoLayout().stopEveryTrainWhereItIs();
            ui.getModel().getAutoLayout().runs().awaitTheGiveBack();
        }

        ui.resetLayoutStationLabels();

        return true;
    }

    public void repairAutonomyLocomotive(String from, String to)
    {
        // The session already built, not the lazy getter, which would create a setup out of nothing and then save it.
        AutonomySession session = run.autonomySession;

        // The paused-trains record and the edit session's folds also name locomotives (OB-343); the fold applies them
        // by name to the setup's list, so a stale name pauses the wrong train.
        if (run.settingsAsBuilt != null)
            SetupRepairs.repairLocomotiveInPausedList(run.settingsAsBuilt, from, to);

        if (session != null) session.edits().followALocomotiveName(from, to);

        // No session: repair the FILE without building one (OB-062), which would open pages, migrate and raise dialogs.
        if (session == null)
        {
            String path = ui.localLayoutPath();
            String held = ui.heldLayoutFolder();

            // A folder that would not read at the start (D224) owes it to every configuration, at its read
            if (held != null) new AutonomyCompanionStore(new File(held)).repairs().lacksAll(lacking, from, to);
            if (path == null || path.isEmpty()) return;

            try
            {
                SetupRepairs.repairLocomotiveOnDisk(new File(path), from, to, lacking);
            }
            catch (Exception e)
            {
                // Kept before the log line, whose window may build a setup, which reads what its files lack
                if (e instanceof AutonomyCompanionStore.NotWritten)
                {
                    List<String> left = ((AutonomyCompanionStore.NotWritten) e).configurations;
                    new AutonomyCompanionStore(new File(path)).repairs().lacks(lacking, left, from, to);
                    leftUnrepaired(from, to, left);
                }
                ui.getModel().log(e);
            }

            return;
        }

        // Nothing is written for a setup never saved: save() would create the folder and the file.  One whose folder
        // cannot be reached is repaired in memory, and its failed save is recorded and said
        if (!session.exists() && session.isUsable()) return;

        try
        {
            repairIn(session.getStore(), from, to);

            // The note repair records its failure in a field; read it, or the next start's revert restores a deleted
            // locomotive.
            if (session.getStore().editNote().didTheNoteRepairFail()) ui.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.noteRepairFailed");

            session.getStore().save();
        }
        catch (Exception e)
        {
            // The rename has already happened; the door that made it says which configurations kept the old name.
            ui.getModel().log(e);
            List<String> left = session.getStore().getUnwritten();
            session.getStore().repairs().lacks(lacking, left, from, to);
            leftUnrepaired(from, to, left);
        }
        // The editor's Cancel snapshot still names the old locomotive; canceling would write it back over the repair.
        ui.layoutEditorFollowsRename(from, to);
        // The window still shows the old name (MT-153).  Posted, not called: this runs on the event thread inside a
        // rename dialog, and updateVisiblePoints is synchronized on the main window and reaches into the layout, so
        // taking both locks in that order deadlocks.
        SwingUtilities.invokeLater(() ->
        {
            ui.updateVisiblePoints();
            ui.repaintAutoLocListLite();

            // Every timetable row names a locomotive (MT-149).
            ui.timetableTab().repaintTimetable();
        });
    }

    /** A route's new id into the setup's activation lists, open or on disk; the setup's folder if it kept the old id. */
    public List<String> repairAutonomyRoute(int from, int to)
    {
        AutonomySession session = run.autonomySession;
        String path = ui.localLayoutPath(), held = ui.heldLayoutFolder();
        // A folder held at the start (D224) owes it to every configuration, at its read
        if (session == null && held != null) new AutonomyCompanionStore(new File(held)).repairs().lacks(lacking, null, from, to);
        try
        {
            if (session != null && session.exists())
            {
                AutonomyCompanionStore store = session.getStore();
                // An earlier rewrite's miss is said as one, not as this route's (OB-579)
                if (store.editNote().didTheNoteRepairFail()) ui.getModel().logf(java.util.logging.Level.WARNING,
                    "autosetup.log.noteRenewalFailed");
                boolean named = store.repairs().routeRenumbered(from, to);
                if (!store.editNote().routeRenumberedInTheNote(from, to)) ui.getModel().logf(java.util.logging.Level.WARNING,
                    "autosetup.log.noteRouteRepairFailed", from, to);
                if (named) store.save();
            }
            // No session: the files, without building one (OB-062)
            if (session == null && path != null && !path.isEmpty())
            {
                SetupRepairs.renumberRouteOnDisk(new File(path), from, to, lacking);
            }
        }
        catch (Exception e)
        {
            ui.getModel().log(e);
            // The files that kept the old id lack the new one: each read takes it, a write of the file clears it, and
            // the exit writes what is left (OB-579)
            AutonomyCompanionStore store = session != null ? session.getStore()
                : new AutonomyCompanionStore(new File(path));
            store.repairs().lacks(lacking, e instanceof AutonomyCompanionStore.NotWritten
                ? ((AutonomyCompanionStore.NotWritten) e).configurations : store.getUnwritten(), from, to);
            return Collections.singletonList(new File(path, "config/autonomy").getPath());
        }
        return Collections.emptyList();
    }

    /** A locomotive repair in a store's memory: a rename, or a deletion when `to` is null. */
    private static void repairIn(AutonomyCompanionStore store, String from, String to)
    {
        if (to == null) store.repairs().locomotiveDeleted(from);
        else store.repairs().locomotiveRenamed(from, to);
    }

    /** Per configuration file, what failed saves left it lacking. */
    private final SetupRepairs.Lacking lacking = new SetupRepairs.Lacking();
    /** A failed repair a door has yet to say, and the configurations whose files it did not reach. */
    private static final class Unrepaired
    {
        final String from, to;
        final List<String> in;
        Unrepaired(String from, String to, List<String> in)
        {
            this.from = from;
            this.to = to;
            this.in = in;
        }
    }

    /** Failed repairs since a door last said so, in order. */
    private final List<Unrepaired> unrepaired = new ArrayList<>();

    /** Keeps a failed repair for its door; a deletion too, as a rename in the same door may take the deleted name. */
    private void leftUnrepaired(String from, String to, List<String> configurations)
    {
        if (!configurations.isEmpty()) unrepaired.add(new Unrepaired(from, to, configurations));
    }

    /** Forgets what earlier renames left, as a door's renames begin: it is said at its own door or not at all. */
    public void forgetUnrepaired()
    {
        unrepaired.clear();
    }

    /** Says `said` (null: nothing) and `lines` over c, with the configurations renames left; Retry writes them again. */
    public void sayAfterRenames(Component c, String said, List<String> lines, String title)
    {
        sayAfterRenames(c, said, lines, title, JOptionPane.INFORMATION_MESSAGE);
    }
    /** As above; `said` alone, with no repair left to say, shows with `type`'s icon. */
    public void sayAfterRenames(Component c, String said, List<String> lines, String title, int type)
    {
        String heading = title != null ? title : UIManager.getString("OptionPane.messageDialogTitle");
        // Only what this door takes: a repair left while the message is up is its own door's to say
        List<Unrepaired> taken = new ArrayList<>(unrepaired);
        unrepaired.removeAll(taken);
        List<Unrepaired> shown = stillLacking(taken);
        while (shown.stream().anyMatch(r -> r.to != null))
        {
            String text = I18n.f("loc.ui.renameSetupNotUpdated", setupsNamed(shown.stream().flatMap(r -> r.in.stream())
                .distinct().collect(java.util.stream.Collectors.toList())), WrappingOptionPaneUI.names(shown.stream()
                .map(r -> r.to).filter(java.util.Objects::nonNull)::iterator));
            Object[] options = {I18n.t("loc.ui.renameSetupRetry"), I18n.t("ui.ok")};
            if (said != null) text = said + "\n\n" + text;
            int answer = JOptionPane.showOptionDialog(c, lines.isEmpty() ? text : DetailsArea.message(text, lines),
                heading, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            if (answer != 0) return;
            writeAgain();
            shown = stillLacking(shown);
            said = null;
            lines = Collections.emptyList();
        }
        if (said != null) JOptionPane.showMessageDialog(c, lines.isEmpty() ? said : DetailsArea.message(said, lines),
            heading, type);
    }

    /** Those of `records` whose files still lack a repair, each narrowed to those configurations. */
    private List<Unrepaired> stillLacking(List<Unrepaired> records)
    {
        String path = ui.localLayoutPath();
        List<Unrepaired> still = new ArrayList<>();
        if (path == null || path.isEmpty()) return still;
        AutonomyCompanionStore store = new AutonomyCompanionStore(new File(path));
        for (Unrepaired r : records)
        {
            List<String> in = store.repairs().lacking(lacking, r.in);
            if (!in.isEmpty()) still.add(new Unrepaired(r.from, r.to, in));
        }
        return still;
    }
    /** Writes the setup's files again, with what they lack: the session's store, or a bare one. */
    private void writeAgain()
    {
        try
        {
            write();
        }
        catch (Exception e)
        {
            ui.getModel().log(e);
        }
    }
    /** As writeAgain, throwing what stopped the write. */
    private void write() throws java.io.IOException
    {
        AutonomySession session = run.autonomySession;
        String path = ui.localLayoutPath();
        // A session with no setup saved would create one
        if (session != null && session.exists()) session.getStore().save();
        else SetupRepairs.saveOnDisk(path == null ? null : new File(path), lacking);
    }
    /** Whether the autonomy setup can take a locomotive rename or deletion, asked before one is made (OB-537). */
    public boolean setupTakesLocomotiveEdits(Component c, boolean sync)
    {
        // While it cannot be written, a warning over c (worded for a sync) names it and why; for a held file or folder,
        // Retry asks again, Cancel refuses
        Object[] options = {I18n.t("loc.ui.renameSetupRetry"), I18n.t("ui.cancel")};
        String title = I18n.t(sync ? "sync.ui.title" : "autolayout.ui.tabAutonomy");
        // A held folder is read again below: a reload, refused first as a sync's is while a run or an editor holds it
        if (ui.heldLayoutFolder() != null && (ui.refuseWhileAutonomyRunning(c)
            || ui.refuseALinkOrSyncWhileEditorOpen(c))) return false;
        for (String[] why = unwritable(c); why.length > 0; why = unwritable(c))
        {
            String text = I18n.f(sync ? "sync.ui.setupNotWritten" : "loc.ui.editSetupNotWritten", why[0],
                why[1] != null ? why[1] : I18n.t(ui.heldLayoutFolder() != null ? "autosetup.ui.fixFolderHeld"
                : "autosetup.ui.fixHeldFiles"));
            if (why[1] != null) JOptionPane.showMessageDialog(c, text, title, JOptionPane.WARNING_MESSAGE);
            if (why[1] != null || JOptionPane.showOptionDialog(c, text, title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[0]) != 0) return false;
        }
        return true;
    }
    /** The setup that cannot be written now as a message names it, and why if Retry cannot help; empty if it can. */
    private String[] unwritable(Component c)
    {
        // A folder that would not read at the start (D224) is read again first; while it still will not, it cannot be
        // written into
        if (ui.heldLayoutFolder() != null) ui.readTheHeldFolderAgain(c);
        String held = ui.heldLayoutFolder(), path = new File(String.valueOf(ui.localLayoutPath())).getPath();
        if (held != null) return new String[] {I18n.f("autosetup.ui.setupIn", held), null};
        AutonomySession session = run.autonomySession;
        try
        {
            write();
            return new String[0];
        }
        catch (Exception e)
        {
            ui.getModel().log(new java.io.IOException(describeSetupFailure(e), e));
            List<String> left = e instanceof AutonomyCompanionStore.NotWritten
                ? ((AutonomyCompanionStore.NotWritten) e).configurations
                : session != null ? session.getStore().getUnwritten() : Collections.emptyList();
            // A folder that is gone is named by its path, which the user needs to put it back
            boolean gone = !new File(path).isDirectory();
            String[] why = {gone || left.isEmpty() || left.contains(path)
                ? I18n.f("autosetup.ui.setupIn", path) : setupsNamed(left), null};
            Throwable cause = e.getCause();
            if (cause instanceof AutonomyCompanionStore.Unreadable) why[1] = I18n.f("autosetup.ui.fixUnreadable",
                ((AutonomyCompanionStore.Unreadable) cause).file.getPath());
            else if (String.valueOf(e.getMessage()).startsWith(AutonomyCompanionStore.ERROR_VERSION))
            {
                why[1] = I18n.t(AutonomyCompanionStore.ERROR_VERSION);
            }
            else if (gone) why[1] = I18n.t("autosetup.ui.folderNotFound");
            return why;
        }
    }
    /** Configurations as a message names them: the autonomy setup "Main", the autonomy setups "Main" and "Day". */
    static String setupsNamed(List<String> configurations)
    {
        List<String> quoted = new ArrayList<>();
        for (String name : configurations) quoted.add(I18n.f("ui.quoted", name));
        return I18n.f(quoted.size() == 1 ? "autosetup.ui.setupNamed" : "autosetup.ui.setupsNamed",
            I18n.andJoined(quoted));
    }
    /** At exit, writes what the setups owe; while some is left, asks Retry or Exit Anyway, or logs it (c null). */
    public void writeRenamesBeforeExit(Component c, boolean databaseSaved)
    {
        String path = ui.localLayoutPath();
        // Where the trains stand too, if the exit's own save could not write it (OB-779); a rename's question covers it
        if (run.autonomySession != null && path != null
            && !SetupRepairs.layoutsLacking(lacking).contains(new File(path)))
        {
            run.autonomySession.getStore().repairs().keepUnsaved();
        }
        // With the database unsaved, only log: the next start reads the old names, which the setups still have
        if (!databaseSaved && SetupRepairs.unsavedFiles(lacking).isEmpty())
        {
            logDroppedAtExit(Collections.emptyList());
            return;
        }
        Object[] options = {I18n.t("ui.exitSaveRetry"), I18n.t("ui.exitAnyway")};
        while (true)
        {
            for (File layout : SetupRepairs.layoutsLacking(lacking))
            {
                try
                {
                    if (path != null && layout.equals(new File(path))) write();
                    else SetupRepairs.saveOnDisk(layout, lacking);
                }
                catch (Exception e)
                {
                    ui.getModel().log(e);
                }
            }
            if (c != null) sayWhoseFilesWon();
            Map<File, String> left = SetupRepairs.renamesLacking(lacking, WrappingOptionPaneUI::names);
            // And the files that kept a route's old id (OB-579), in the same list
            List<String> routes = new ArrayList<>(ui.getModel().writeRouteRenumbersOwed());
            routes.addAll(SetupRepairs.routesLacking(lacking));
            // And the files a save could not write (OB-777)
            List<File> pages = SetupRepairs.unsavedFiles(lacking);
            if (left.isEmpty() && routes.isEmpty() && pages.isEmpty()) return;
            if (c == null)
            {
                logDroppedAtExit(routes);
                return;
            }
            // Each kind's advice, said once when they share it: gone only when none of its files is there
            boolean gone = left.keySet().stream().noneMatch(File::exists);
            List<String> files = new ArrayList<>(routes);
            for (File page : pages) if (!files.contains(page.getPath())) files.add(page.getPath());
            boolean filesGone = files.stream().map(File::new).noneMatch(File::exists);
            String said = left.isEmpty() ? ""
                : "  " + I18n.t(gone ? "ui.exitRenamesFolderGone" : "ui.exitRenamesNotWritten");
            if (!files.isEmpty() && (left.isEmpty() || gone != filesGone))
            {
                said = "  " + I18n.t(filesGone ? "ui.exitFolderGoneThenRetry" : files.stream().map(File::new)
                    .anyMatch(f -> f.exists() && !f.canWrite()) ? "ui.exitAllowThenRetry" : "ui.exitCloseThenRetry") + said;
            }
            if (!routes.isEmpty()) said = "  " + I18n.t("route.ui.exitIdsNotWritten") + said;
            if (!pages.isEmpty()) said = I18n.t("ui.exitSetupNotWritten") + said;
            List<String> lines = files;
            if (!lines.isEmpty() && !left.isEmpty()) lines.add("");
            lines.addAll(byFolder(left));
            if (JOptionPane.showOptionDialog(c, DetailsArea.message(said.trim(), lines),
                I18n.t("autolayout.ui.dialogConfirmExit"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null, options, options[0]) == 1)
            {
                logDroppedAtExit(routes);
                return;
            }
        }
    }
    /** The renames as the exit lists them: each folder once, then a line per file in it, the new names first. */
    static List<String> byFolder(Map<File, String> renames)
    {
        Map<File, List<String>> folders = new LinkedHashMap<>();
        renames.forEach((file, names) -> folders.computeIfAbsent(file.getParentFile(), k -> new ArrayList<>())
            .add(names + ": " + WrappingOptionPaneUI.unbroken(file.getName())));
        List<String> out = new ArrayList<>();
        folders.forEach((folder, lines) ->
        {
            if (!out.isEmpty()) out.add("");
            out.add(folder.getPath() + File.separator);
            out.addAll(lines);
        });
        return out;
    }
    /** Logs the renames and route ids still unwritten, with plain spaces so Log Search finds the names. */
    private void logDroppedAtExit(List<String> routes)
    {
        for (String file : routes)
        {
            ui.getModel().logf(java.util.logging.Level.WARNING, "route.log.idsDroppedAtExit", file);
        }
        List<String> left = new ArrayList<>();
        SetupRepairs.renamesLacking(lacking, names -> String.join(", ", names))
            .forEach((file, names) -> left.add(file.getPath() + ": " + names));
        if (!left.isEmpty()) ui.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.renamesDroppedAtExit",
            String.join("; ", left));
    }

    /** Re-runs the checks and shows the result beside the overlay checkbox; cheap enough for every autonomy action. */
    public void refreshAutonomyFindings()
    {
        if (ui.autonomyOverlayToggle() == null) return;

        AutonomySession session = getAutonomySession();

        Object showing = ui.shownPage();
        String page = showing == null ? null : showing.toString();

        boolean excluded = page != null && ui.isPageExcludedFromAutonomy(page);

        ui.autonomyOverlayToggle().setPageExcluded(excluded);

        // The whole band, not only the half holding the controls, or the header reads as a drawing fault.
        if (autonomyDiagramStrip != null)
        {
            autonomyDiagramStrip.setBackground(excluded ? AutonomyOverlayToggle.EXCLUDED_BACKGROUND : Color.WHITE);

            autonomyDiagramStrip.repaint();
        }

        // No setup, or none loaded (OB-029): a finding is about the configuration being run, and the banner's offer to
        // load one is all worth saying then.
        if (session == null || session.getReducer() == null || !session.exists()
            || run.activeDiagramConfiguration == null)
        {
            ui.autonomyOverlayToggle().setFindings(0, 0, 0, 0, null);
            return;
        }

        int errors = 0;
        int warnings = 0;
        int pageErrors = 0;
        int pageWarnings = 0;

        TileGraph.TileKey first = null;
        TileGraph.TileKey firstHere = null;

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            AutonomyChecks.Severity severity = finding.getSeverity();

            boolean isError = severity == AutonomyChecks.Severity.ERROR;

            // Notices and information are not warnings; the editor lists them under a heading of their own.
            if (!isError && severity != AutonomyChecks.Severity.WARNING) continue;

            // Counted twice on purpose: on the page in front of the user, and anywhere.
            boolean onThisPage = finding.getTile() != null && page != null
                && page.equals(finding.getTile().getPage());

            if (isError)
            {
                errors++;

                if (onThisPage) pageErrors++;
            }
            else
            {
                warnings++;

                if (onThisPage) pageWarnings++;
            }

            // Most serious first, so the first one with a square is the one worth landing on.
            if (first == null && finding.getTile() != null) first = finding.getTile();

            if (firstHere == null && onThisPage) firstHere = finding.getTile();
        }

        // Somewhere on this page when there is something here, and the worst one anywhere otherwise
        ui.autonomyOverlayToggle().setFindings(pageErrors, pageWarnings, errors, warnings,
            firstHere != null ? firstHere : first);
    }

    /** Offers to load this layout's setup when one is waiting; the strip below takes over once one is loaded. */
    public void refreshAutonomyPrompt()
    {
        // Which stations autonomy can choose has just changed, and the captions follow it (FR-023).
        ui.captionVisibility().refreshCaptionVisibility();

        AutonomySession session = getAutonomySession();

        boolean waiting = session != null && session.exists()
            && run.activeDiagramConfiguration == null
            && !session.getStore().getConfigurationNames().isEmpty();

        if (!waiting)
        {
            if (autonomyDiagramBanner != null)
            {
                autonomyDiagramBanner.offer(null, null, null);

                controls.LayoutArea.revalidate();
                controls.LayoutArea.repaint();
            }

            if (ui.autonomyOverlayToggle() != null)
            {
                ui.autonomyOverlayToggle().setLoaded(run.activeDiagramConfiguration != null);
                ui.autonomyOverlayToggle().setBannerShowing(false);
            }

            return;
        }

        ensureDiagramStrip();

        ui.autonomyOverlayToggle().setLoaded(false);

        // The banner says this in words, so the count below it would be the same news twice.
        ui.autonomyOverlayToggle().setBannerShowing(true);

        // The chosen configuration (the one the menu would run), else the first, since one is the common case.
        final String chosen = session.getStore().getActiveConfiguration() != null
            ? session.getStore().getActiveConfiguration()
            : session.getStore().getConfigurationNames().get(0);

        // A setup that cannot be built is not offered for loading, which would refuse; the way on is the editor.
        if (session.checks().hasBlockingProblems())
        {
            // Opening is not refused with an editor open, unlike loading below: `openAutonomyEditor` brings it forward.
            autonomyDiagramBanner.offer(I18n.t("autosetup.ui.bannerSetupCannotRun"),
                I18n.t("autosetup.ui.btnFixSetup"),
                () -> ui.openAutonomyEditor(null));
        }
        else
        {
            // The configuration is deliberately not named: the banner is one line, and the button's own menu names it.
            autonomyDiagramBanner.offer(I18n.t("autosetup.ui.bannerSetupNotLoaded"),
                I18n.t("autosetup.ui.btnLoadConfiguration"),
                () ->
                {
                    if (ui.refuseWhileEditorOpen()) return;

                    AutonomyConfigurationsPanel actions = autonomyViewerPanel;

                    if (actions == null || actions.refusedWhileRunning()) return;

                    actions.load(chosen, true);

                    ui.autonomyMenuActed();
                });
        }

        // Sized like the Start button that takes its place; after the offer, because the width follows the label.
        ui.autonomyOverlayToggle().styleAsRunButton(autonomyDiagramBanner.getActionButton());

        // The header changes height as the banner comes and goes, so the scroll pane has to be told.
        controls.LayoutArea.revalidate();
        controls.LayoutArea.repaint();
    }

    /**
     * Stops using autonomy without deleting anything: the way back out of having loaded a configuration.
     * Returns false when the user declined to stop a run, which leaves everything alone.
     */
    public boolean unloadAutonomy()
    {
        if (ui.getModel() == null || ui.refuseWhileEditorOpen()) return false;

        // Not while a route or another run holds the setup; autonomy's own run is asked about below.
        if (ui.refusedWhileSomethingElseRuns()) return false;

        if (!prepareAutonomyReload()) return false;

        ui.diagramLocGestures().writeTheTurnsOwed();

        // Folded before it is cleared: the reset asks the model for its railway, which Unload empties first.
        ui.captureRunningLayout(true);

        ui.getModel().clearAutoLayout();

        resetAutonomySession();

        ui.forgetTheRailway();

        ui.autonomyMenuActed();

        return true;
    }

    private void mountRestoreFromBackup()
    {
        if (controls.fileMenu == null || ui.restoreDataMenuItem() != null) return;

        JMenuItem restore = new JMenuItem(I18n.t("ui.main.toolbar.restoreData"));

        ui.setRestoreDataMenuItem(restore);

        restore.setToolTipText(TooltipText.wrappedIfLong(I18n.t("ui.main.toolbar.tooltip.restoreData")));

        restore.addActionListener(e ->
        {
            // It replaces the layout folder, so it waits for a run and for the layout editor, as Open Layout does
            if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

            if (ui.refuseWhileEditorOpen()) return;

            ui.restoreFromBackup();
        });

        controls.fileMenu.add(restore);

        ui.arrangeFileMenu();
    }

    /**
     * Adds New Route and Find Route to the routes menu.  Hand-mounted: anything declared inside a GEN-BEGIN block is
     * deleted when the form is regenerated.  Safe to call twice.
     */
    private void mountFindRoute()
    {
        if (controls.routesMenu == null || findRouteMenuItem != null) return;

        JMenuItem newRoute = new JMenuItem(I18n.t("route.ui.menuNewRoute"));

        newRoute.addActionListener(e -> ui.newRoute());

        findRouteMenuItem = new JMenuItem(I18n.t("route.ui.menuFindRoute"));

        findRouteMenuItem.addActionListener(e -> ui.findRoute());

        // At the top, above Export and Import, which are about the route list as a file.
        controls.routesMenu.add(newRoute, 0);
        controls.routesMenu.add(findRouteMenuItem, 1);
        controls.routesMenu.add(new javax.swing.JPopupMenu.Separator(), 2);
    }

    /** A setup refused as written by a newer TrainControl arrives as a message KEY plus versions; translated here. */
    private static String describeSetupFailure(Exception failure)
    {
        String message = failure.getMessage();

        if (message == null || message.trim().isEmpty()) return failure.getClass().getSimpleName();

        String version = AutonomyCompanionStore.ERROR_VERSION;

        return message.startsWith(version) ? I18n.t(version) + message.substring(version.length()) : message;
    }
}
