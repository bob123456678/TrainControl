package org.traincontrol.gui.autonomy;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JFileChooser;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.ConfigurationFiles;
import org.traincontrol.automationui.SetupTrains;
import org.traincontrol.automationui.SessionImport;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.util.SystemClipboard;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.gui.widgets.DetailsArea;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;
import org.json.JSONObject;
import org.traincontrol.automationui.TileGraph;

/**
 * What the Autonomy menu does to a layout's autonomy configurations: loading one, and creating, copying, renaming,
 * deleting, importing and exporting them.  Draws nothing itself; the fonts, colors and findings rows here are shared.
 *
 * @author Adam
 */
public class AutonomyConfigurationsPanel
{
    /** What the configurations' actions ask of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main extends AutonomyMenu.Manage
    {
        void autonomyLoadedFromDiagram(String name, boolean resumed);
        void autonomySetupRenamed(String from, String to);
        void captureRunningLayout();
        boolean carryTheTrainsAcross(Runnable load);
        DiagramTrainKeys diagramLocGestures();
        String getConfigurationTheResetForgot();
        boolean isSetupNewerThanTheRunningLayout();
        void keepAtomicRoutesOnWhileTheRailwayCouldReleaseTrack();
        void noteIfTheSetupWasNotTidied(AutonomyCompanionStore.Reconciliation report);
        boolean refuseUntilTheTrainsStop(Component source);
        boolean refusedWhileSomethingElseRuns();
        RunningLayoutSync runningLayoutSync();
        void setupNewerThanTheRailway(boolean newer);
        void showFileExplorer(File path);
        void showLayoutTab();
        void whenTheConnectingNoticeIsGone(Runnable then);
    }
    /**
     * The window's current session, asked for every time: the window replaces its own when the layout changes, and what
     * is written into the old one nobody reads.  Falls back to the construction-time session when the window answers
     * null.
     */
    private AutonomySession session()
    {
        AutonomySession current = ui.getAutonomySession();

        return current != null ? current : initialSession;
    }

    private final AutonomySession initialSession;

    private volatile boolean importing;

    /** Whether an import is between its first change and its load; a fold would undo it at the session's end (OB-843). */
    public boolean isImporting()
    {
        return importing;
    }

    /** The main window; its frame is the parent of every dialog raised here. */
    private final Main ui;

    public AutonomyConfigurationsPanel(AutonomySession session, Main ui)
    {
        // Fallback for session(); every use asks the window for the current one.
        this.initialSession = session;
        this.ui = ui;
    }

    // The Autonomy Settings tab's own, so the autonomy windows read as one design.
    public static final Font FONT_GROUP = new Font("Segoe UI Semibold", Font.PLAIN, 13);

    static final Font FONT_BOLD = new Font("Segoe UI", Font.BOLD, 12);

    public static final Color HEADING_COLOUR = new Color(0, 0, 115);

    static final Color ERROR_COLOUR = new Color(170, 0, 0);
    static final Color WARNING_COLOUR = new Color(150, 95, 0);

    /**
     * Takes a whole panel out of the keyboard's reach, and returns it: the main window drives locomotives from bare key
     * presses, so a control that can take focus would swallow them.  Menus are untouched (a popup takes focus only
     * while open).
     *
     * @param component the root to sweep, usually a panel
     */
    public static <T extends Component> T unfocusable(T component)
    {
        component.setFocusable(false);

        if (component instanceof Container)
        {
            for (Component child : ((Container) component).getComponents()) unfocusable(child);
        }

        return component;
    }

    /**
     * Colors a row by what it is: a section heading, something that must be fixed, or something worth
     * checking.  Color rather than a prefix, because the list is scanned rather than read.
     */
    public static final class FindingRenderer extends javax.swing.DefaultListCellRenderer
    {
        private final List<AutonomyChecks.Severity> severities;
        private final List<?> tiles;
        private final Font font;
        private final Font headingFont;

        /**
         * @param severities each row's severity, null on a heading
         * @param tiles each row's square, null on a heading and on a row about no square
         */
        public FindingRenderer(List<AutonomyChecks.Severity> severities, List<?> tiles, Font font,
            Font headingFont)
        {
            this.severities = severities;
            this.tiles = tiles;
            this.font = org.traincontrol.gui.util.FallbackFonts.replacement(font);
            this.headingFont = org.traincontrol.gui.util.FallbackFonts.replacement(headingFont);
        }

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value,
            int index, boolean isSelected, boolean cellHasFocus)
        {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);

            AutonomyChecks.Severity severity =
                index < severities.size() ? severities.get(index) : null;

            boolean heading = index < tiles.size()
                && tiles.get(index) == null && severity == null;

            setFont(heading ? headingFont : font);

            if (!isSelected)
            {
                setForeground(heading ? HEADING_COLOUR
                    : severity == AutonomyChecks.Severity.ERROR ? ERROR_COLOUR
                    : severity == AutonomyChecks.Severity.WARNING ? WARNING_COLOUR
                    : Color.DARK_GRAY);
            }

            return this;
        }
    }

    /** The configuration the Manage actions are about. */
    private String selected()
    {
        return session().getStore().getActiveConfiguration();
    }

    /**
     * Loads what an import leaves in use: the configuration just imported where nothing was running, otherwise the
     * running one reloaded over the merged shared half.  Interactive: the user just asked, so a failed build is
     * reported now.
     *
     * @param name the configuration to bring up, or null to leave things alone
     * @param captureRunningState whether the reload captures the running layout first - false where the import captured
     * it before writing, so the reload does not write it back over what the import brought
     * @param saved whether the import's save succeeded; if not, the load's save does not say so again
     */
    private void loadAfterImport(String name, boolean captureRunningState, boolean saved)
    {
        if (name == null || name.trim().isEmpty()) return;

        // The rule lives on AutonomySession, where it can be tested (it says why something running is loaded AGAIN).
        String toLoad = SessionImport.configurationToLoadAfterImport(
            ui.getActiveDiagramConfiguration(), name);

        if (toLoad == null) return;

        session().getStore().setActiveConfiguration(toLoad);

        saveFailureSaid = !saved;
        try
        {
            load(toLoad, true, captureRunningState);
        }
        finally
        {
            saveFailureSaid = false;
        }

        // Rebuild the diagram, which makes the captions live: updateVisiblePoints only writes to labels the grid has
        // registered, so it cannot reach a station an import just created; repaintLayout rebuilds the grid and then
        // updates, in one event.
        SwingUtilities.invokeLater(() -> ui.repaintLayout());
    }

    /** Loads the active configuration: the startup resume, the same as choosing what was chosen last time. */
    public void loadActive()
    {
        String active = session().getStore().getActiveConfiguration();

        // Quietly: a modal before the window is up would tell a user who asked for nothing about something unknown; a
        // failed resume goes to the log.
        if (active != null) load(active, false);
    }

    /**
     * Says why, and answers true, where an editor is open or on its way, or something other than autonomy holds the
     * setup (`TrainControlUI.refusedWhileSomethingElseRuns`): the question every door a user loads a configuration
     * through asks first.  While autonomy itself is busy the load keeps its own offer to stop the trains
     * (`prepareAutonomyReload`).
     *
     * @return true when the load is refused
     */
    public boolean refusedWhileRunning()
    {
        return ui.refuseWhileEditorOpen() || ui.refusedWhileSomethingElseRuns();
    }

    /**
     * @param name the configuration to load
     * @param interactive whether the user asked for this, and so should be told when it fails
     */
    public void load(String name, boolean interactive)
    {
        load(name, interactive, true);
    }

    /**
     * The same, told whether the running layout's state is worth keeping.  Loading normally folds it back in first,
     * which is wrong when the setup is newer: the stale capture would overwrite the edit.
     *
     * @param name the configuration to load
     * @param interactive whether the user asked for this, and so should be told when it fails
     * @param captureRunningState whether to fold the running layout's state back in first
     */
    public void load(String name, boolean interactive, boolean captureRunningState)
    {
        // The same gate the JSON path applies before replacing the layout: confirm, then stop whatever
        // is moving.  Owned by the main window because stopping trains is its business, not a panel's.
        if (!ui.autonomyLifecycle().prepareAutonomyReload()) return;

        // A load refused after the Yes ends the journeys it stopped, on the railway it leaves in use (OB-564)
        final Layout found = ui.getModel().getAutoLayoutIfLoaded();
        try
        {
            loadAsked(name, interactive, captureRunningState);
        }
        finally
        {
            if (found != null && found == ui.getModel().getAutoLayoutIfLoaded()) found.runs().endTheStoppedJourneys();
        }
    }

    /** The load once `prepareAutonomyReload` has let it go ahead. */
    private void loadAsked(String name, boolean interactive, boolean captureRunningState)
    {
        // While a setup edit a run declined waits for its rebuild, the trains are carried across rather than folded:
        // the running layout is the older of the two, so folding would take the edit away (OB-183;
        // `carryTheTrainsAcross`).  A layout that holds a path is folded as any other (`loadPrepared`).
        if (captureRunningState && ui.isSetupNewerThanTheRunningLayout())
        {
            // The configuration running, or the one a reset forgot the name of: Unload, a deleted setup and a railway
            // switch forget it too, and "nothing running" would carry the previous railway's trains across.
            final String running = ui.getActiveDiagramConfiguration() != null ? ui.getActiveDiagramConfiguration()
                : ui.getConfigurationTheResetForgot();

            if (running != null && running.equals(name))
            {
                ui.carryTheTrainsAcross(() -> loadPrepared(name, interactive, false));
                return;
            }

            // The one running goes first, with the edit and where the trains stand, so it is folded below as any is.
            if (running != null)
            {
                // Quietly: its failure is said below, in words about this choice rather than a start-up
                final boolean carried = ui.carryTheTrainsAcross(() -> loadPrepared(running, false, false, false));

                // NOT WHILE THE ONE RUNNING CANNOT BE USED WITH THE EDIT THAT WAITS: refused, it stays loaded (with its
                // errors where it builds with them, so they can be fixed) and the edit is kept.
                if (!carried && ui.isSetupNewerThanTheRunningLayout())
                {
                    int things = Math.max(countBlocking(), session().checks().errorCount());

                    String why = I18n.f("autosetup.ui.errorCannotKeepTrainsBeforeChoosing", running, name);

                    if (things > 0)
                    {
                        why += "\n\n" + (things == 1 ? I18n.t("autosetup.ui.errorCannotBuildDetailOne")
                            : I18n.f("autosetup.ui.errorCannotBuildDetail", things));
                    }

                    if (interactive) JOptionPane.showMessageDialog(ui.frame(), why);
                    else if (ui.getModel() != null) ui.getModel().log(why);

                    return;
                }
            }
        }

        // AND THE TURNS THE RAILWAY OWES, across a fold of the configuration running: a turn made at a destination is
        // written into the setup only while the railway is idle, and the fold writes where each train stands, not which
        // way.
        final String runningNow = ui.getActiveDiagramConfiguration();

        if (captureRunningState && runningNow != null && runningNow.equals(name))
        {
            ui.runningLayoutSync().keepThePendingTurnsAcross(() ->
                loadPrepared(name, interactive, captureRunningState));
        }
        else
        {
            // ANOTHER CONFIGURATION: the turns the railway owes are the one running's, written into it before its fold
            if (captureRunningState && runningNow != null) ui.diagramLocGestures().writeTheTurnsOwed();

            loadPrepared(name, interactive, captureRunningState);
        }
    }

    /**
     * The load itself, once `prepareAutonomyReload` has been asked: the capture where wanted, the rebuild, what
     * follows.
     */
    private void loadPrepared(String name, boolean interactive, boolean captureRunningState)
    {
        loadPrepared(name, interactive, captureRunningState, true);
    }

    /**
     * The same, told whether a load that is not interactive says in the log that it failed (not where its caller says
     * so itself, in words about what was asked for).
     */
    private void loadPrepared(String name, boolean interactive, boolean captureRunningState, boolean logAFailure)
    {
        // What was set while the outgoing configuration ran goes back into THAT configuration, by name, before anything
        // is replaced: store-active and what-is-running can disagree after a refused load.  Not while a setup edit a
        // run declined waits for its rebuild (folding the older running layout would take the edit away).  Nor a locked
        // path's train folded point by point: it stood on each point, which the configuration refuses; it is written at
        // the point it is kept at.  A program's writes not yet built are saved first, as every fold does.
        final boolean folding = captureRunningState && !ui.isSetupNewerThanTheRunningLayout();

        if (folding)
        {
            Exception failed = ui.runningLayoutSync().captureRunningLayout(true);

            // capture is a courtesy; failing to capture must not block loading
            if (failed != null && ui.getModel().isDebug()) ui.getModel().log(String.valueOf(failed.getMessage()));
        }

        // remembered so a failed load can put the store back: what loads on the next start must be
        // something that actually loaded, not something that was refused partway
        String previous = session().getStore().getActiveConfiguration();

        session().getStore().setActiveConfiguration(name);

        // AND NO LOCOMOTIVE THE DATABASE DOES NOT HOLD (OB-349), before the build: the loader would drop each from the
        // railway and leave it in the setup.  Said in the log and, as an import's is, in a dialog once the window is
        // up; what it removed is gone from the setup, so a later load finds nothing to say again.
        adviseOfLocomotivesLeftOut(name, session().trains().forgetLocomotivesNotInTheDatabase(name, ui.getModel()));

        session().rebuild();

        if (session().checks().hasBlockingProblems())
        {
            if (interactive)
            {
                // One of these is far and away the commonest case, and "1 things" in the one message
                // a user meets before their railway will run is not the first impression to make.
                int blocking = countBlocking();

                JOptionPane.showMessageDialog(ui.frame(), blocking == 1
                    ? I18n.t("autosetup.ui.errorCannotBuildDetailOne")
                    : I18n.f("autosetup.ui.errorCannotBuildDetail", blocking));
            }
            else if (logAFailure && ui.getModel() != null)
            {
                ui.getModel().log(I18n.f("autosetup.ui.infoResumeFailed", name), java.util.logging.Level.WARNING);
            }

            revert(previous);
            return;
        }

        if (ui.getModel() == null)
        {
            revert(previous);
            return;
        }

        // The railway as found: once replaced it runs this configuration, which the store must go on naming (OB-510)
        final Layout railway = ui.getModel().getAutoLayoutIfLoaded();
        try
        {
            ui.getModel().parseAuto(session().buildConfiguration());

            // For the folds: before the save's messages, under which Windows may end the session (OB-843, OB-510)
            ui.autonomyLifecycle().run().setActiveConfiguration(name);

            // The program's writes are built now, and a save the fold was refused with is too
            session().programsWritesBuilt();
            if (folding && ui.isSetupNewerThanTheRunningLayout()) ui.setupNewerThanTheRailway(false);

            // ITS SETTINGS AS BUILT, for the folds to tell what the railway changed since
            ui.runningLayoutSync().noteTheRailwaysSettingsAsBuilt();

            // THE RULE FOR EVERY PARSE: a setup that turns atomic routes off while track autonomy runs over has no
            // length comes up atomic, with the reason in the log.  This is the only door into `parseAuto` (OB-254).
            ui.keepAtomicRoutesOnWhileTheRailwayCouldReleaseTrack();

            // remembered for next start; while a page edit's save waits, the page edit says so (OB-777)
            save(saveFailureSaid || !interactive && session().getStore().repairs().hasUnsaved());

            // everything that follows success, in one place, shared with the startup resume
            ui.autonomyLoadedFromDiagram(name, !interactive);
        }
        catch (RuntimeException e)
        {
            if (interactive) JOptionPane.showMessageDialog(ui.frame(), String.valueOf(e.getMessage()));
            else if (ui.getModel() != null) ui.getModel().log(String.valueOf(e.getMessage()));

            if (ui.getModel().getAutoLayoutIfLoaded() == railway) revert(previous);
        }
    }

    /** The session's own count of problems that would stop the setup being built. */
    private int countBlocking()
    {
        return session().checks().blockingProblemCount();
    }

    private void revert(String previous)
    {
        session().getStore().setActiveConfiguration(previous);
        session().rebuild();
    }

    /**
     * Sets autonomy up for a layout that has none: one configuration, named by the user, that everything else applies
     * to.
     */
    public void initialize()
    {
        if (ui.refuseWhileEditorOpen()) return;

        // NOT WHILE AUTONOMY RUNS: it writes a configuration, and may tick pages out, under the railway
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        String name = (String) JOptionPane.showInputDialog(ui.frame(),
            I18n.t("autosetup.ui.promptConfigurationName"),
            I18n.t("autosetup.ui.menuInitialize"),
            JOptionPane.PLAIN_MESSAGE, null, null, suggestedConfigurationName());

        if (name == null || name.trim().isEmpty()) return;

        try
        {
            session().initialize(name.trim());
        }
        catch (IOException e)
        {
            // Only a name collision is reported as one: initialize() also SAVES, so a full disk is not a name in use.
            JOptionPane.showMessageDialog(ui.frame(),
                ConfigurationFiles.nameRefused(e, name, String.valueOf(e.getMessage())));
            return;
        }

        // BEFORE anything is derived or loaded, so the pages that cannot be told apart are out when the first graph is
        // built.
        List<String> shut = session().imports().excludeRepeatedSensorPages();

        if (!shut.isEmpty())
        {
            save();

            JOptionPane.showMessageDialog(ui.frame(), I18n.f("autosetup.ui.infoPagesExcludedForSensors",
                shut.size(), String.join(", ", shut)));
        }

        // And run it, through load(): the same guarded path the chooser uses, so trains are stopped and the user asked
        // first.
        load(name.trim(), true);

        // A refused load must still leave the new configuration CHOSEN: load() puts the store back to what was active
        // before (nothing here), and the editor is gated on a chosen configuration, so the errors it exists to fix
        // would lock its door.
        if (ui.getActiveDiagramConfiguration() == null)
        {
            session().getStore().setActiveConfiguration(name.trim());
            session().rebuild();
        }

        // Then show them what they made autonomy for: the stations appear on the track diagram, whose top strip says
        // what needs looking at.
        ui.showLayoutTab();
    }

    /**
     * A name the user can accept ("Autonomy 1"): the next FREE number, not the count plus one, which could be in use.
     */
    private String suggestedConfigurationName()
    {
        List<String> taken = session().getStore().getConfigurationNames();

        for (int next = 1; next < 1000; next++)
        {
            String candidate = I18n.f("autosetup.ui.defaultConfigurationName", next);

            if (!taken.contains(candidate)) return candidate;
        }

        return I18n.f("autosetup.ui.defaultConfigurationName", taken.size() + 1);
    }

    /** A file chooser opened where the last one was, like every other in the application. */
    private JFileChooser chooser()
    {
        return new QuickFileChooser(Preference.LAST_USED_FOLDER.text());
    }

    /** Remembers the folder a file was chosen in, so the next chooser opens there. */
    private void rememberFolder(File file)
    {
        if (file == null || file.getParent() == null) return;

        Preference.node().put(Preference.LAST_USED_FOLDER.key, file.getParent());
    }

    /**
     * Reads an exported configuration file in as a new named configuration.  The file carries the configuration AND the
     * track decisions it refers to (station names, which squares are stations, lengths, directions, portals, captions),
     * which live only in the setup.  The shared half is merged, never adopted wholesale, so an import cannot rename a
     * station named here.
     */
    public void importConfiguration()
    {
        if (ui.refuseWhileEditorOpen()) return;

        // NOT WHILE AUTONOMY RUNS, as Delete beside it is refused, and before anything is asked: an import writes the
        // setup's shared half (a station's name among it) into any configuration, and the fold after a declined reload
        // read the running railway through names it had changed.
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        JFileChooser chooser = chooser();

        if (chooser.showOpenDialog(ui.frame()) != JFileChooser.APPROVE_OPTION) return;

        rememberFolder(chooser.getSelectedFile());

        String name = JOptionPane.showInputDialog(ui.frame(), I18n.t("autosetup.ui.promptImportName"),
            chooser.getSelectedFile().getName().replaceAll("\\.json$", ""));

        if (name == null || name.trim().isEmpty()) return;

        // READ BEFORE THE QUESTION BELOW, so that it can say what Yes does: a bundle replaces the configuration of that
        // name, an old autonomy.json fills in what that configuration does not already say (MT-298).
        JSONObject file;

        SessionImport.ImportFormat format;

        try
        {
            byte[] bytes = Files.readAllBytes(chooser.getSelectedFile().toPath());

            file = new JSONObject(new String(bytes, StandardCharsets.UTF_8));

            // Told apart by shape, not by where it came from or what it is called: a user has one Import.
            format = SessionImport.detectImportFormat(file);
        }
        catch (IOException | RuntimeException e)
        {
            JOptionPane.showMessageDialog(ui.frame(),
                I18n.f("autosetup.ui.errorImportUnreadable", String.valueOf(e.getMessage())));

            return;
        }

        if (format == SessionImport.ImportFormat.UNKNOWN)
        {
            JOptionPane.showMessageDialog(ui.frame(), I18n.t("autosetup.ui.errorImportUnrecognised"));
            return;
        }

        // Nothing that replaces the configuration in use: a reload would capture the running railway straight back over
        // it, so "Replace it?" answered Yes did not replace (OB-183).  So they go in under another name and are run by
        // choosing them.  An old file is not refused: it fills gaps (MT-298) and places no train on the railway
        // running.
        String inUse = ui.getActiveDiagramConfiguration();

        final boolean intoTheOneInUse = inUse != null && inUse.equals(name.trim());

        if (intoTheOneInUse && format != SessionImport.ImportFormat.LEGACY_GRAPH)
        {
            JOptionPane.showMessageDialog(ui.frame(), I18n.f("autosetup.ui.errorImportIntoConfigurationInUse", inUse,
                I18n.t("autosetup.ui.menuAutonomy") + " > " + I18n.f("autosetup.ui.menuConfigurations", inUse)));

            return;
        }

        // importing over an existing name replaces it, or fills its gaps, which is sometimes wanted and never silent - and
        // into the configuration in use an old file places none of its trains, which its question says
        if (session().getStore().getConfigurationNames().contains(name.trim()))
        {
            String question = format != SessionImport.ImportFormat.LEGACY_GRAPH ? "autosetup.ui.confirmImportOverwrites"
                : intoTheOneInUse ? "autosetup.ui.confirmImportFillsGapsInUse" : "autosetup.ui.confirmImportFillsGaps";

            // What counts as not set (a default, a home taken off, an emptied list) is Automation.md's, not the question's.
            int replace = JOptionPane.showOptionDialog(ui.frame(), I18n.f(question, name.trim()),
                I18n.t("autosetup.ui.title"), JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE, null,
                WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]);

            if (replace != 0) return;
        }

        importing = true;

        try
        {
            if (format == SessionImport.ImportFormat.LEGACY_GRAPH)
            {
                // Into the configuration just named: a layout that has never had autonomy has no active configuration,
                // so the load would be asked for null (OB-106).
                importLegacyGraph(file, name.trim());
                return;
            }

            int filled = session().imports().importBundle(name.trim(), file);

            // AND THE SQUARES IT BROUGHT TO THEIR ARROWS, said as opening a setup says them (OB-351)
            sayWhatWasBroughtToItsArrows();

            // AND WHICH PAGES WERE LEFT OUT, said before the save: an export describes the railway it came from, and a
            // page the setup knows about and cannot load stops every later save from tidying anything.
            List<String> notHere = session().imports().getPagesLeftOutOfLastImport();

            if (!notHere.isEmpty())
            {
                JOptionPane.showMessageDialog(ui.frame(),
                    I18n.f("autosetup.ui.warnImportPagesNotHere", String.join(", ", notHere)),
                    I18n.t("autosetup.ui.titleImportPagesNotHere"), JOptionPane.WARNING_MESSAGE);
            }

            // AND THE LOCOMOTIVES THIS DATABASE DOES NOT HOLD, out of it before the save (OB-349): the configuration
            // imported is loaded only where nothing else runs, so the load cannot be left to do it
            List<SetupTrains.LocomotiveLeftOut> leftOut =
                session().trains().forgetLocomotivesNotInTheDatabase(name.trim(), ui.getModel());

            final boolean saved = save();

            // Said out loud, so nobody wonders whether their station names came across; a file written before exports
            // carried the track decisions fills nothing, and that is worth knowing too.
            if (saved) JOptionPane.showMessageDialog(ui.frame(), I18n.f("autosetup.ui.infoImported", filled));

            showLocomotivesLeftOut(name.trim(), leftOut);

            loadAfterImport(name.trim(), true, saved);
        }
        catch (IOException | RuntimeException e)
        {
            // A COLLISION IS NOT AN UNREADABLE FILE: the store reports its refusals as message keys, and the one an
            // import can hit is a name sharing another configuration's file; say that.
            JOptionPane.showMessageDialog(ui.frame(), ConfigurationFiles.nameRefused(e, name,
                I18n.f("autosetup.ui.errorImportUnreadable", String.valueOf(e.getMessage()))));
        }
        finally
        {
            importing = false;
        }
    }

    /** Logs the squares a door brought to their arrows since they were last said, once each (OB-351). */
    private void sayWhatWasBroughtToItsArrows()
    {
        for (String line : session().migration().takeSquaresBroughtToTheirArrows())
        {
            if (ui.getModel() != null) ui.getModel().log(line);
        }
    }

    /** A blank line between two paragraphs of a dialog: "\n", which a text area breaks at, not the system's ending. */
    private static final String NEWLINES = "\n\n";

    /**
     * Chooses the configuration named at the Import prompt, creating it where there is none: the configuration an old
     * autonomy.json's per-point half is written into through `setPointProperty`.  `setActiveConfiguration` moves only
     * the pointer, and the door moves it back to the running configuration before anything is saved.
     *
     * @param store the setup's store
     * @param typed the name typed at the prompt, or null or blank for none
     * @param suggested the name to use where none was typed
     * @return the configuration now chosen
     * @throws java.io.IOException where a configuration of that name cannot be created
     */
    static String activateTheConfigurationNamed(AutonomyCompanionStore store, String typed, String suggested)
        throws IOException
    {
        String name = typed == null || typed.trim().isEmpty() ? suggested : typed.trim();

        if (!store.getConfigurationNames().contains(name)) store.configurationFiles().createConfiguration(name, null);

        store.setActiveConfiguration(name);

        return name;
    }

    /**
     * The same list in a dialog, for an import; it scrolls past ten lines, as `TailCrossedPrompt`'s does.  Empty shows
     * nothing.
     */
    private void showLocomotivesLeftOut(String configuration, List<SetupTrains.LocomotiveLeftOut> leftOut)
    {
        if (leftOut.isEmpty()) return;

        showLocomotivesLeftOutLines(configuration, session().trains().leftOutLines(leftOut));
    }

    private void showLocomotivesLeftOutLines(String configuration, List<String> lines)
    {
        JOptionPane.showMessageDialog(ui.frame(),
            DetailsArea.message(I18n.f("autosetup.ui.locomotivesLeftOut", configuration), lines),
            I18n.t("autosetup.ui.titleLocomotivesLeftOut"), JOptionPane.WARNING_MESSAGE);
    }

    /**
     * The same dialog for a load that took something out (OB-349); the dialog waits for the window if it is still
     * connecting, and on the way out the log alone says it.
     */
    private void adviseOfLocomotivesLeftOut(String configuration, List<SetupTrains.LocomotiveLeftOut> leftOut)
    {
        if (leftOut.isEmpty() || ui.autonomyLifecycle().run().savingOnTheWayOut) return;

        final List<String> lines = session().trains().leftOutLines(leftOut);

        ui.whenTheConnectingNoticeIsGone(() -> showLocomotivesLeftOutLines(configuration, lines));
    }

    /**
     * The import dialog's sentence for the old points whose names were not kept, in the form the number takes ("1 old
     * point").
     */
    private static String sharedSquaresSentence(int points)
    {
        return I18n.f("autosetup.ui.importSharedSquares" + I18n.countForm(points), points);
    }

    /** The import dialog's sentence for what it deliberately left behind, in the form the number takes ("1 thing"). */
    private static String leftBehindSentence(int things)
    {
        return I18n.f("autosetup.ui.leftBehind" + I18n.countForm(things), things);
    }

    /**
     * Reads an old autonomy.json (already parsed by the one Import action) onto the squares carrying the same sensors.
     */
    private void importLegacyGraph(JSONObject file, String name)
    {
        // First, because an s88 on two squares stops an import deciding anything (those points are refused and listed):
        // shut the repeats before reading the file, and before the snapshot below (OB-302), since an exclusion is the
        // setup's shared half and a later failure is no reason to undo it.
        List<String> shut = session().imports().excludeRepeatedSensorPages();

        if (!shut.isEmpty())
        {
            JOptionPane.showMessageDialog(ui.frame(), I18n.f("autosetup.ui.infoPagesExcludedForSensors",
                shut.size(), String.join(", ", shut)));
        }

        // EVERYTHING AS IT WAS, for an import that fails part way: the configuration is created and chosen before the
        // file is read and importLegacy writes as it reads, so the failure must put all of that back, as the bundle
        // import does.  A program's writes not yet built are saved first, as every fold does, or the fold below would
        // undo them; one that cannot be saved leaves the setup newer than the railway, which that fold then skips.
        try
        {
            ui.runningLayoutSync().saveTheProgramsWritesFirst();
        }
        catch (IOException e)
        {
            ui.setupNewerThanTheRailway(true);
            if (ui.getModel() != null) ui.getModel().log(e);
        }

        JSONObject was = session().edits().snapshotSetup();

        // AND THE RECORD OF HOW THE RAILWAY WAS BUILT WITH IT (OB-343): the fold below updates it, and the setup put
        // back must not keep what the fold took
        final AutonomyLifecycle.SettingsAsBuiltNote railwaySettings = ui.autonomyLifecycle().noteSettingsAsBuilt();

        // Somewhere for the import to land, before it starts (OB-106): importLegacy writes the per-point half through
        // setPointProperty, which addresses the ACTIVE configuration.  Into the configuration named at the prompt, not
        // the one in use: created where missing, chosen while the import writes, and the running one chosen again
        // before anything is saved (below).
        String into;

        try
        {
            // suggestedConfigurationName, not the bundle key directly: that value is "Autonomy {0}" and asking for it
            // with I18n.t would put the placeholder on screen as the configuration's NAME.
            into = activateTheConfigurationNamed(session().getStore(), name, suggestedConfigurationName());
        }
        catch (IOException e)
        {
            // A NAME IN USE IS NOT AN UNREADABLE FILE: a configuration file of that name already sits beside
            // the setup, under another name that shares its file.
            JOptionPane.showMessageDialog(ui.frame(), ConfigurationFiles.nameRefused(e, name,
                I18n.f("autosetup.ui.errorImportUnreadable", String.valueOf(e.getMessage()))));

            return;
        }

        // Whether the import reached the save, after which a failure is not rolled back: what was saved stays.
        boolean saved = false;

        try
        {
            // The names this database actually holds, so a placement naming something else is
            // refused here rather than by the whole layout failing to build later
            java.util.Set<String> known = ui.getModel() == null
                ? null : new java.util.LinkedHashSet<>(ui.getModel().getLocList());

            // Into the configuration running, by its name: what the running layout knows goes into it FIRST, so the
            // reload after the import does not capture again over the brought homes and settings (OB-183).  While
            // autonomy runs, the door refuses the name; nor while a declined setup edit waits for its rebuild (`load`).
            final boolean intoTheOneRunning = into.equals(ui.getActiveDiagramConfiguration());

            boolean captured = false;

            if (intoTheOneRunning && !ui.isAutonomyBusy() && !ui.isSetupNewerThanTheRunningLayout()
                && ui.getModel() != null && ui.getModel().hasAutoLayout() && ui.getModel().getAutoLayout().isValid())
            {
                try
                {
                    session().fold().captureFromLayout(ui.getModel().getAutoLayout().toJSON(), into,
                        ui.runningLayoutSync().settingsAsBuiltFor(ui.getModel().getAutoLayout()));

                    captured = true;
                }
                catch (Exception e)
                {
                    // as load() treats it: a courtesy
                    if (ui.getModel().isDebug()) ui.getModel().log(String.valueOf(e.getMessage()));
                }
            }

            SessionImport.LegacyImport result = session().imports().importLegacy(file, known, !intoTheOneRunning);

            // Read to its end before anything is saved, so a file that throws here has changed nothing.
            List<String> left = session().imports().whatALegacyImportLeaves(file);

            // THE LOCOMOTIVES THIS DATABASE DOES NOT HOLD (OB-349): the trains the file stands that were not placed, and
            // whatever else the configuration now names of them - a home, a name on a list - taken out of it, in one list
            List<SetupTrains.LocomotiveLeftOut> leftOut = new ArrayList<>(result.unknownPlacements);

            if (known != null) leftOut.addAll(session().trains().forgetLocomotivesNotIn(into, known));

            // AND THE CONFIGURATION RUNNING CHOSEN AGAIN, BEFORE THE SAVE: the save writes the imported one as the
            // configuration the next start resumes, so "No" to stopping the trains, or a refused reload, would leave
            // that start loading it.
            String inUse = SessionImport.configurationToLoadAfterImport(ui.getActiveDiagramConfiguration(), into);

            if (inUse != null) session().getStore().setActiveConfiguration(inUse);

            saved = true;

            final boolean written = save();

            // LOAD AUTONOMY IS LEFT AS IT WAS: it resumes the active setup, which the import has just made (OB-254).

            // The sentence counts; what it could not do goes under it in a Details list, and to the log.
            List<String> details = new ArrayList<>();

            if (!result.unmatched.isEmpty()) details.add(String.join(", ", result.unmatched));

            // The ones this database does not hold are not named here: they have a list of their own, below (OB-349)
            if (!result.duplicateLocomotives.isEmpty())
            {
                details.add(I18n.f("autosetup.ui.infoLegacyDuplicateLocs",
                    WrappingOptionPaneUI.names(result.duplicateLocomotives)));
            }

            // And the ones this configuration already has standing somewhere, which stay there
            if (!result.alreadyPlaced.isEmpty())
            {
                details.add(I18n.f("autosetup.ui.infoLegacyAlreadyPlaced",
                    WrappingOptionPaneUI.names(result.alreadyPlaced)));
            }

            // And the homes it already has, which stay too
            if (!result.homesKept.isEmpty())
            {
                details.add(I18n.f("autosetup.ui.infoLegacyHomesKept", WrappingOptionPaneUI.names(result.homesKept)));
            }

            // AND WHAT IT LEFT ON A SQUARE ALREADY TAKEN, and the homes it named twice (OB-304): each a choice the
            // import made for the operator.
            if (!result.squareTaken.isEmpty())
            {
                details.add(I18n.f("autosetup.ui.infoLegacySquareTaken",
                    WrappingOptionPaneUI.names(result.squareTaken)));
            }

            if (!result.homeSquareTaken.isEmpty())
            {
                details.add(I18n.f("autosetup.ui.infoLegacyHomeSquareTaken",
                    WrappingOptionPaneUI.names(result.homeSquareTaken)));
            }

            if (result.duplicateHomes > 0)
            {
                details.add(I18n.f("autosetup.ui.infoLegacyDuplicateHomes", result.duplicateHomes));
            }

            // And the trains it did not place, into the configuration running
            if (!result.notPlacedInUse.isEmpty())
            {
                details.add(I18n.f("autosetup.ui.infoLegacyNotPlacedInUse",
                    WrappingOptionPaneUI.names(result.notPlacedInUse), into,
                    // THE DOOR THAT PUTS DOWN A TRAIN THE DIAGRAM DOES NOT HAVE: "Place <train>", for the train
                    // chosen in the main window - "Place Locomotive..." lists only the trains already standing
                    I18n.f("layout.ui.menuPlaceLocomotive", String.valueOf((char) 0x2026))));
            }

            // What it did not bring (MT-257): four things are dropped on purpose (`SessionImport.importLegacy`).  The
            // list goes to the log because it is a list and this is a dialog, which says it is there.
            if (!left.isEmpty() && ui.getModel() != null)
            {
                ui.getModel().log(SetupTrains.listForTheLog(I18n.t("autosetup.ui.leftBehindHeading"), left));
            }

            // AND THE FACINGS THAT WERE GUESSED: the old format states which way a train faces only through its one-way
            // edges, so where they cannot say, a placement landing on a split square has one chosen for it.  In the log
            // rather than the dialog: something to read once and then check on the diagram.
            if (result.facingsInvented > 0 && ui.getModel() != null)
            {
                ui.getModel().log(I18n.f("autosetup.ui.facingsGuessed" + I18n.countForm(result.facingsInvented),
                    result.facingsInvented));
            }

            // AND THE ONES THE FILE STATES AND THIS DIAGRAM CANNOT HOLD, by name: stood the only way their
            // square allows, which is the other way round from how they drive.
            if (!result.facingsNotHeld.isEmpty() && ui.getModel() != null)
            {
                ui.getModel().log(I18n.f("autosetup.ui.facingsNotHeld", String.join(", ", result.facingsNotHeld)));
            }

            // AND THE OLD FILE'S ONE-WAY RUNNING, carried onto the diagram - or, onto one whose directions are set,
            // counted and left alone.
            if (!result.directionsCarried.isEmpty() && ui.getModel() != null)
            {
                ui.getModel().log(I18n.f("autosetup.ui.directionsCarried", result.directionsCarried.size()));
            }

            if (result.directionsNotCarried > 0 && ui.getModel() != null)
            {
                ui.getModel().log(I18n.f("autosetup.ui.directionsNotCarried", result.directionsNotCarried));
            }

            // AND WHERE IT WENT: into the configuration named, which is the one in use only where nothing else
            // was running - otherwise the dialog counted trains the diagram does not show, and named no configuration.
            String where = inUse == null || into.equals(inUse)
                ? I18n.f("autosetup.ui.infoLegacyImportedInto", into)
                : I18n.f("autosetup.ui.infoLegacyImportedNotInUse", into, inUse,
                    I18n.t("autosetup.ui.menuAutonomy") + " > " + I18n.f("autosetup.ui.menuConfigurations", inUse));

            // AND THE OLD POINTS THAT SHARED A SQUARE, whose names were not kept - a list, so to the log
            if (!result.namesNotKept.isEmpty() && ui.getModel() != null)
            {
                ui.getModel().log(SetupTrains.listForTheLog(I18n.t("autosetup.ui.importSharedSquaresHeading"),
                    result.namesNotKept));
            }

            if (!result.namesNotKept.isEmpty()) details.add(sharedSquaresSentence(result.namesNotKept.size()));

            if (!left.isEmpty()) details.add(leftBehindSentence(left.size()));

            String counted = I18n.f("autosetup.ui.infoLegacyImported", result.matched, result.placed, result.reversing,
                result.settings, result.skipped, result.unmatched.size()) + NEWLINES + where;

            if (!details.isEmpty() && ui.getModel() != null)
                ui.getModel().log(SetupTrains.listForTheLog(counted, details));

            if (written) JOptionPane.showMessageDialog(ui.frame(),
                details.isEmpty() ? counted : DetailsArea.message(counted, details));

            session().trains().logLocomotivesLeftOut(into, leftOut, ui.getModel());
            showLocomotivesLeftOut(into, leftOut);

            // The one just created when nothing was running - so the import is loaded rather than left sitting on disk -
            // and otherwise the one running, loaded again over the shared half the import merged.
            loadAfterImport(into, !captured, written);
        }
        // RuntimeException alone: the Import action decides what a file IS, so nothing in here is checked; a malformed
        // file lands as a JSONException.
        catch (RuntimeException e)
        {
            // Put back, where nothing has been saved yet
            if (!saved)
            {
                session().getStore().restoreSetup(was);
                session().rebuild();

                ui.autonomyLifecycle().putSettingsAsBuiltBack(railwaySettings);
            }

            JOptionPane.showMessageDialog(ui.frame(),
                I18n.f("autosetup.ui.errorImportUnreadable", String.valueOf(e.getMessage())));
        }
    }

    /**
     * Writes the active configuration out where the user chooses, for another machine to import.
     */
    public void exportConfiguration()
    {
        if (ui.refuseWhileEditorOpen()) return;

        // NOT WHILE A RUN HOLDS THE SETUP, as Import is not (MT-601), and before anything is asked: the export folds
        // the running railway into the setup first
        if (ui.refuseUntilTheTrainsStop(ui.frame())) return;

        String name = selected();

        if (name == null) return;

        // WHERE THE TRAINS ARE, folded into the configuration running first, as New Configuration does: its file
        // holds where they stood before the last run, and the pace and the timetable as at the load
        ui.captureRunningLayout();

        JSONObject configuration = session().getStore().bundles().exportBundle(name);

        if (configuration == null) return;

        JFileChooser chooser = chooser();
        chooser.addChoosableFileFilter(new FileNameExtensionFilter(I18n.t("ui.jsonFile"), "json"));
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), name + ".json"));

        if (chooser.showSaveDialog(ui.frame()) != JFileChooser.APPROVE_OPTION) return;

        rememberFolder(chooser.getSelectedFile());

        try
        {
            Files.write(chooser.getSelectedFile().toPath(), configuration.toString(4).getBytes(StandardCharsets.UTF_8));
        }
        catch (IOException e)
        {
            JOptionPane.showMessageDialog(ui.frame(), String.valueOf(e.getMessage()));
        }
    }

    /** New Configuration: the one in use with no locomotives placed and no timetable (the first one has neither). */
    public void newConfiguration()
    {
        copyConfiguration("autosetup.ui.menuNewConfiguration", false);
    }

    /** Save As: a duplicate of the one in use, trains' places and timetable included. */
    public void saveAs()
    {
        copyConfiguration("autosetup.ui.menuSaveAsConfiguration", true);
    }

    private void copyConfiguration(String titleKey, boolean withTrains)
    {
        if (ui.refuseWhileEditorOpen()) return;

        // NOT WHILE AUTONOMY RUNS, as Import, Export and Delete are not - before anything is asked
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        String from = selected();

        String name = suggestedConfigurationName();

        boolean replacing = false;

        while (true)
        {
            name = (String) JOptionPane.showInputDialog(ui.frame(), I18n.t("autosetup.ui.promptConfigurationName"),
                I18n.t(titleKey), JOptionPane.PLAIN_MESSAGE, null, null, name);

            if (name == null || name.trim().isEmpty()) return;

            name = name.trim();
            // SAVE AS may replace ANOTHER saved configuration once the user confirms; the one in use or running is
            // refused as a name in use, as New Configuration refuses any
            if (!withTrains || from == null || name.equals(from) || name.equals(ui.getActiveDiagramConfiguration())
                || !session().getStore().getConfigurationNames().contains(name)) break;

            // No is the default; it goes back to the name prompt with the name still typed
            if (JOptionPane.showOptionDialog(ui.frame(), I18n.f("autosetup.ui.confirmReplaceConfiguration", name),
                I18n.t(titleKey), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
                WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) == 0)
            {
                replacing = true;
                break;
            }
        }

        // WHERE THE TRAINS ARE, folded into the configuration running first: its file holds where they stood
        // before the last run, and the copy took that
        ui.captureRunningLayout();

        try
        {
            // as a copy, so a variant that differs only in where the locomotives start does not mean
            // re-entering every decision that has nothing to do with that
            // A replaced configuration is swapped for its copy in one step, so nothing is lost if the copy fails
            if (replacing) session().getStore().configurationFiles().replaceConfiguration(name, from);
            else session().getStore().configurationFiles().createConfiguration(name, from, withTrains || from == null);
        }
        catch (IOException e)
        {
            // As in initialize: a collision is a collision, and anything else is reported as itself
            JOptionPane.showMessageDialog(ui.frame(),
                ConfigurationFiles.nameRefused(e, name, String.valueOf(e.getMessage())));
            return;
        }

        // THE CONFIGURATION RUNNING STAYS THE ONE THE NEXT START RESUMES, as after an import: the window
        // runs it and the exit folds into it.  The copy becomes the one to resume only where none runs.
        String inUse = ui.getActiveDiagramConfiguration();

        session().getStore().setActiveConfiguration(inUse != null ? inUse : name);

        save();
    }

    public void rename()
    {
        if (ui.refuseWhileEditorOpen()) return;

        // NOT WHILE AUTONOMY RUNS: it renames the running configuration's file under the railway
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        String from = selected();

        if (from == null) return;

        String name = JOptionPane.showInputDialog(ui.frame(),
            I18n.t("autosetup.ui.promptConfigurationName"), from);

        if (name == null || name.trim().isEmpty()) return;

        try
        {
            session().getStore().configurationFiles().renameConfiguration(from, name.trim());
            save();

            // The window remembers the running configuration BY NAME, and the store has just changed it.
            ui.autonomySetupRenamed(from, name.trim());
        }
        catch (IOException e)
        {
            // The store reports its refusals as message KEYS, translated here rather than shown raw.
            JOptionPane.showMessageDialog(ui.frame(),
                ConfigurationFiles.nameRefused(e, name, String.valueOf(e.getMessage())));
        }
    }

    public void delete()
    {
        if (ui.refuseWhileEditorOpen()) return;

        String name = selected();

        // Refused while trains are moving, as deleting the whole setup is.
        if (ui.refuseWhileARunHoldsTheSetup(ui.frame())) return;

        // WHICH ONE, where there is a choice (OB-319): a setup that cannot be used is refused at its load and never
        // becomes the one in use, so it could not be deleted on its own.  The one in use is offered first.
        List<String> names = new ArrayList<>(session().getStore().getConfigurationNames());

        if (names.size() > 1)
        {
            Object chosen = JOptionPane.showInputDialog(ui.frame(),
                I18n.t("autosetup.ui.promptWhichConfigurationToDelete"),
                I18n.t("autosetup.ui.titleDeleteConfiguration"), JOptionPane.QUESTION_MESSAGE, null, names.toArray(),
                names.contains(name) ? name : names.get(0));

            if (chosen == null) return;

            name = chosen.toString();
        }
        else if (names.size() == 1)
        {
            name = names.get(0);
        }

        if (name == null) return;

        // Named in the question, because the list and the running configuration can differ and deleting
        // is not undoable.
        if (JOptionPane.showOptionDialog(ui.frame(),
            I18n.f("autosetup.ui.confirmDeleteConfiguration", name),
            I18n.t("autosetup.ui.titleDeleteConfiguration"),
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) != 0) return;

        boolean wasRunning = name.equals(ui.getActiveDiagramConfiguration());

        try
        {
            session().getStore().configurationFiles().deleteConfiguration(name);
            save();

            // A layout with none left cannot go on running the graph built from the one just deleted: nothing could
            // save into it.
            if (session().getStore().getConfigurationNames().isEmpty()
                || (wasRunning && ui.getActiveDiagramConfiguration() != null))
            {
                ui.autonomySetupDeleted();
            }
        }
        catch (IOException e)
        {
            // Reported as itself, so a real failure (a permission problem, a sync lock, a full disk) does not look like
            // a rule.
            JOptionPane.showMessageDialog(ui.frame(), String.valueOf(e.getMessage()));
        }
    }

    /** Whether the user has just been told the setup cannot be saved, so `save` does not say it again (OB-617). */
    private boolean saveFailureSaid = false;

    /** Saves the setup; false when it could not, which the user has been told. */
    private boolean save()
    {
        return save(saveFailureSaid);
    }
    /** The same, `quietly` where something else tells the user that it could not. */
    private boolean save(boolean quietly)
    {
        try
        {
            // The reconciliation the save returns is SHOWN, not dropped: it reports what the save had to let go (a
            // setting on a page that is gone, a pairing whose partner has gone), which would otherwise surface later as
            // unexplained behavior.  Logged on the way out, where a dialog would come up while TrainControl closes.
            AutonomyCompanionStore.Reconciliation report = session().save();
            // What a configuration first saved holds on a double curve's other road, before the save dropped it (OB-611)
            sayWhatWasBroughtToItsArrows();
            if (!ui.autonomyLifecycle().run().savingOnTheWayOut)
            {
                AutonomyReport.show(ui.frame(), report);
                return true;
            }
            ui.noteIfTheSetupWasNotTidied(report);
            String tidied = report.wasDeclined() ? "" : AutonomyReport.describe(report);
            if (!tidied.isEmpty()) ui.getModel().log(tidied);
            return true;
        }
        catch (IOException e)
        {
            if (!quietly) JOptionPane.showMessageDialog(ui.frame(), String.valueOf(e.getMessage()));
            return false;
        }
    }

    /**
     * Writes the derived graph in the ordinary autonomy format, laid out like the track, to check against the diagram.
     */
    public void inspect()
    {
        try
        {
            File out = new File("autonomy-derived.json").getAbsoluteFile();

            Files.write(out.toPath(), session().buildConfigurationForInspection().getBytes(StandardCharsets.UTF_8));

            // Say what happened, then show where: a bare path leaves the reader to work out whether it was written or
            // found.
            JOptionPane.showMessageDialog(ui.frame(),
                I18n.f("autosetup.ui.infoGraphExported", out.getName()));

            ui.showFileExplorer(out.getParentFile());
        }
        catch (IOException e)
        {
            JOptionPane.showMessageDialog(ui.frame(), String.valueOf(e.getMessage()));
        }
    }

    private static String describe(String key, Object... args)
    {
        try
        {
            return I18n.f(key, args);
        }
        catch (RuntimeException e)
        {
            // a key that has not reached the bundles yet should not blank the whole list
            return key + " " + (args.length > 0 ? args[0] : "");
        }
    }

    /**
     * Puts a clicked notice on the clipboard as the list shows it, unindented (MT-767); a busy or missing clipboard is silently skipped.
     */
    public static void copyNoticeToClipboard(String shown)
    {
        if (shown == null) return;

        String plain = shown.trim();

        if (!plain.isEmpty()) SystemClipboard.copyToClipboard(plain);
    }

    /**
     * The findings as rows {tile, text, related} by severity, in their order.  A finding about a square says what the square is in {0} and keeps its own subject in {1} (OB-153).
     *
     * @param findings what the check found
     * @param describeTile what a square is
     * @return the ERROR, WARNING and NOTICE rows, every other severity among the notices
     */
    public static Map<AutonomyChecks.Severity, List<Object[]>> findingRows(List<AutonomyChecks.Finding> findings,
        java.util.function.Function<TileGraph.TileKey, String> describeTile)
    {
        Map<AutonomyChecks.Severity, List<Object[]>> sorted = new java.util.EnumMap<>(AutonomyChecks.Severity.class);

        sorted.put(AutonomyChecks.Severity.ERROR, new ArrayList<>());
        sorted.put(AutonomyChecks.Severity.WARNING, new ArrayList<>());
        sorted.put(AutonomyChecks.Severity.NOTICE, new ArrayList<>());

        for (AutonomyChecks.Finding finding : findings)
        {
            String subject = finding.getTile() == null
                ? finding.getSubject() : describeTile.apply(finding.getAbout());

            String text = describe(finding.getMessageKey(), subject, finding.getSubject(),
                finding.getCount(), finding.getDetail(), finding.getThird());

            AutonomyChecks.Severity severity = finding.getSeverity();

            sorted.get(severity == AutonomyChecks.Severity.ERROR || severity == AutonomyChecks.Severity.WARNING
                ? severity : AutonomyChecks.Severity.NOTICE)
                .add(new Object[] {finding.getTile(), text, finding.getRelated()});
        }

        return sorted;
    }
}
