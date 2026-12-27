package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;

/** The live setup panel the track diagram's right-click borrows its autonomy items from (FR-129). */
public final class LiveSetupMenus
{
    /** What the menus ask of the main window, documented where `TrainControlUI` implements it. */
    public interface Main extends AutonomyEditorPanel.Main
    {
        boolean isLocalLayout();
        void noteIfTheSetupWasNotTidied(AutonomyCompanionStore.Reconciliation report);
        void refreshStaticAutonomyLayer();
        void updateVisiblePoints();
    }

    private final Main ui;

    private AutonomyEditorPanel autonomyTileMenus;

    private AutonomySession autonomyTileMenusFor;

    public LiveSetupMenus(Main ui)
    {
        this.ui = ui;
    }

    /** The panel if one is built, else null. */
    public AutonomyEditorPanel panel()
    {
        return autonomyTileMenus;
    }

    /** Drops the panel; the next request builds one. */
    public void forget()
    {
        autonomyTileMenus = null;
        autonomyTileMenusFor = null;
    }

    /** The live setup panel (FR-129); null with no local setup or while an editor holds it. */
    AutonomyEditorPanel liveSetupPanel()
    {
        if (!ui.isLocalLayout()) return null;

        // Not while an editor holds the setup: its Cancel would revert an edit made here (OB-076).
        if (ui.isLayoutEditorOpen()) return null;

        final AutonomySession session = ui.getAutonomySession();

        if (session == null) return null;

        if (autonomyTileMenus == null || autonomyTileMenusFor != session)
        {
            autonomyTileMenusFor = session;

            // On after the panel exists: its constructor's refresh would save the setup.
            final boolean[] listening = { false };

            autonomyTileMenus = new AutonomyEditorPanel(session, null, () ->
            {
                if (!listening[0]) return;

                // Logged rather than shown: this fires on every edit.
                ui.noteIfTheSetupWasNotTidied(session.saveOrLog(ui.getModel()));

                ui.refreshStaticAutonomyLayer();
                ui.updateVisiblePoints();
            });

            autonomyTileMenus.setMenuOnly(true);

            autonomyTileMenus.setDialogOwner(ui.frame());

            // Never added to a window, so it cannot find the main window itself.
            autonomyTileMenus.setMainWindow(ui);

            // Items that want a second click, and a link's other end, open the editor instead.
            autonomyTileMenus.setOnJumpToPage(where -> ui.openAutonomyEditor(where, null));

            autonomyTileMenus.setOnJumpToLink(where -> ui.openAutonomyEditor(where, null));

            // Asked on every use: a load replaces the Layout.
            autonomyTileMenus.setLayoutSource(() -> ui.getModel().getAutoLayoutIfLoaded());

            autonomyTileMenus.setLocomotiveNames(() ->
                ui.getModel() == null ? new ArrayList<String>() : ui.getModel().getLocList());

            // A station name changes the tile art: rebuild, not repaint.
            autonomyTileMenus.setOnDiagramChanged(() -> SwingUtilities.invokeLater(() -> ui.repaintLayout()));

            listening[0] = true;
        }

        return autonomyTileMenus;
    }

    /** Adds the items about the train on a square (FR-181); false when no train stands there on the railway. */
    public boolean addFacingItems(JPopupMenu menu, TileGraph.TileKey tile)
    {
        AutonomySession session = ui.getAutonomySession();
        Layout shown = ui.getModel() == null ? null : ui.getModel().getAutoLayoutIfLoaded();

        if (session == null || shown == null || session.trains().trainOnTheRailway(tile, shown) == null) return false;

        if (tileMenu(tile) == null) return false;

        wireTheRailwayIntoTheMenus();

        return autonomyTileMenus != null && autonomyTileMenus.addFacingItems(menu, tile);
    }

    /** Turns the train on a square as this menu's Change Direction does (FR-366); nothing while an editor holds the setup. */
    public void faceTrain(java.awt.Component over, TileGraph.TileKey tile, TilePorts.Side facing)
    {
        if (liveSetupPanel() == null) return;

        wireTheRailwayIntoTheMenus();

        autonomyTileMenus.faceTrain(over, tile, facing);
    }

    /** Whether the diagram's menu offers Station Settings on this square. */
    private boolean offersStationSettings(TileGraph.TileKey tile)
    {
        return tile != null && liveSetupPanel() != null && autonomyTileMenus.offersStationSettings(tile);
    }

    /** Station Settings... for the diagram's menu (FR-111), or null. */
    public JMenuItem stationSettingsItem(TileGraph.TileKey tile)
    {
        if (!offersStationSettings(tile)) return null;

        wireTheRailwayIntoTheMenus();

        return autonomyTileMenus.stationSettingsItem(tile);
    }

    /** Change Train... or Place a Locomotive Here... for the diagram's menu, or null. */
    public JMenuItem trainWindowItem(TileGraph.TileKey tile)
    {
        if (!offersStationSettings(tile)) return null;

        wireTheRailwayIntoTheMenus();

        return autonomyTileMenus.trainWindowItem(tile);
    }

    /** A square's heading, as the editor's menu heads it. */
    public String heading(TileGraph.TileKey tile)
    {
        return liveSetupPanel() == null ? ui.getAutonomySession().stations().describeTile(tile)
            : autonomyTileMenus.menuHeading(tile);
    }

    /** A right-click on another square moves a window already open there (FR-111). */
    public void windowsFollow(TileGraph.TileKey tile)
    {
        if (autonomyTileMenus != null && tile != null) autonomyTileMenus.stationWindowsFollow(tile);
    }

    /** The session and the panel told where the railway is: a load replaces the session. */
    private void wireTheRailwayIntoTheMenus()
    {
        if (ui.getAutonomySession() != null) ui.getAutonomySession().setRunningLayoutSource(this::railway);

        if (autonomyTileMenus != null) autonomyTileMenus.setRunningLayoutSource(this::railway);
    }

    private Layout railway()
    {
        return ui.getModel() == null ? null : ui.getModel().getAutoLayoutIfLoaded();
    }

    /** The autonomy setup menu for one square, saved as it goes; null when there is nothing to offer. */
    public JPopupMenu tileMenu(TileGraph.TileKey tile)
    {
        if (tile == null || liveSetupPanel() == null) return null;

        // Runs and their leaders are learned only on a refresh, so the menu binds to the square that speaks for a run.
        autonomyTileMenus.annotations.refreshRunLeaders();

        return autonomyTileMenus.buildTileMenu(tile, null);
    }

    /** Puts every train on its home once the user confirms moving the real ones by hand. */
    public void placeEveryTrainAtHome(String confirmKey, java.util.function.Supplier<String> whyNot,
        java.util.function.Consumer<String> said)
    {
        liveSetupPanel().bulk.placeEveryTrainAtHome(confirmKey, whyNot, said);
    }
}
