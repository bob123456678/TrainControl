package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;

/**
 * The live setup panel the track diagram's right-click borrows its autonomy items from (FR-129): an autonomy editor
 * held without a window, built lazily and rebuilt when the session changes.
 */
public final class LiveSetupMenus
{
    /** What the menus ask of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main extends AutonomyEditorPanel.Main
    {
        boolean isLocalLayout();
        void noteIfTheSetupWasNotTidied(AutonomyCompanionStore.Reconciliation report);
        void refreshStaticAutonomyLayer();
        void repaintLayout();
        void updateVisiblePoints();
    }

    private final Main ui;

    private AutonomyEditorPanel autonomyTileMenus;

    private AutonomySession autonomyTileMenusFor;

    public LiveSetupMenus(Main ui)
    {
        this.ui = ui;
    }

    /** The panel if one is built, else null; nothing is built here. */
    public AutonomyEditorPanel panel()
    {
        return autonomyTileMenus;
    }

    /** Drops the panel, so the next request builds one for the session then current. */
    public void forget()
    {
        autonomyTileMenus = null;
        autonomyTileMenusFor = null;
    }

    /**
     * The panel for editing the live setup outside the editor (FR-129); null with no local setup or while an editor
     * holds it.
     */
    AutonomyEditorPanel liveSetupPanel()
    {
        if (!ui.isLocalLayout()) return null;

        // Not while an editor holds the setup (OB-076): its Cancel restores autonomyAsOpened and saves it, silently
        // reverting an edit made here.  No menu rather than a grayed one: this menu IS the autonomy surface here.
        if (ui.isLayoutEditorOpen()) return null;

        final AutonomySession session = ui.getAutonomySession();

        if (session == null) return null;

        if (autonomyTileMenus == null || autonomyTileMenusFor != session)
        {
            autonomyTileMenusFor = session;

            // Switched on after the panel exists: its constructor's refresh reports a change and would save the setup.
            final boolean[] listening = { false };

            autonomyTileMenus = new AutonomyEditorPanel(session, null, () ->
            {
                if (!listening[0]) return;

                try
                {
                    // Logged rather than shown (this fires on every edit), but the refusal has to reach somebody.
                    ui.noteIfTheSetupWasNotTidied(session.save());
                }
                catch (java.io.IOException e)
                {
                    // The edit stands in the session either way; only the record of it is at risk
                    ui.getModel().log(e);
                }

                ui.refreshStaticAutonomyLayer();
                ui.updateVisiblePoints();
            });

            autonomyTileMenus.setMenuOnly(true);

            autonomyTileMenus.setDialogOwner(ui.frame());

            // This panel is never added to anything, so its walk up the window tree finds no main window.
            autonomyTileMenus.setMainWindow(ui);

            // The two items that want a second click hand themselves to the editor instead.
            autonomyTileMenus.setOnJumpToPage(where -> ui.openAutonomyEditor(where, null));

            // A link's other end: no window is being left here, so nothing to ask; opens the editor on that page.
            autonomyTileMenus.setOnJumpToLink(where -> ui.openAutonomyEditor(where, null));

            // Asked for on every use, not held: loading a configuration replaces the Layout wholesale.
            autonomyTileMenus.setLayoutSource(() -> ui.getModel().getAutoLayoutIfLoaded());

            autonomyTileMenus.setLocomotiveNames(() ->
                ui.getModel() == null ? new ArrayList<String>() : ui.getModel().getLocList());

            // Writing a station name changes the tile art, so rebuild the diagram rather than repaint.
            autonomyTileMenus.setOnDiagramChanged(() -> SwingUtilities.invokeLater(() -> ui.repaintLayout()));

            listening[0] = true;
        }

        return autonomyTileMenus;
    }

    /**
     * Adds Change Direction and the other items about the train on a square of the track diagram (FR-181); false when
     * no train stands there on the railway, as one only the setup records is not on this diagram.
     */
    public boolean addFacingItems(JPopupMenu menu, TileGraph.TileKey tile)
    {
        AutonomySession session = ui.getAutonomySession();
        Layout shown = ui.getModel() == null ? null : ui.getModel().getAutoLayoutIfLoaded();

        if (session == null || shown == null || session.trainOnTheRailway(tile, shown) == null) return false;

        // Through the same door, so the panel exists and is wired to the current session
        if (tileMenu(tile) == null) return false;

        // The session is told where the railway is before it is asked to change anything on it.
        wireTheRailwayIntoTheMenus();

        return autonomyTileMenus != null && autonomyTileMenus.addFacingItems(menu, tile);
    }

    /** Whether the track diagram's menu offers Station Settings on this square; no while an editor holds the setup. */
    private boolean offersStationSettings(TileGraph.TileKey tile)
    {
        return tile != null && liveSetupPanel() != null && autonomyTileMenus.offersStationSettings(tile);
    }

    /** Station Settings... for a menu on the track diagram (FR-111), or null with no setup to edit here. */
    public JMenuItem stationSettingsItem(TileGraph.TileKey tile)
    {
        if (!offersStationSettings(tile)) return null;

        wireTheRailwayIntoTheMenus();

        return autonomyTileMenus.stationSettingsItem(tile);
    }

    /** Change Train at Bramley... or Place a Locomotive Here... for a menu on the track diagram, or null. */
    public JMenuItem trainWindowItem(TileGraph.TileKey tile)
    {
        if (!offersStationSettings(tile)) return null;

        wireTheRailwayIntoTheMenus();

        return autonomyTileMenus.trainWindowItem(tile);
    }

    /** The track diagram menu's heading for a square, as the editor's menu heads it. */
    public String heading(TileGraph.TileKey tile)
    {
        return liveSetupPanel() == null ? ui.getAutonomySession().describeTile(tile)
            : autonomyTileMenus.menuHeading(tile);
    }

    /** A right-click on another square moves a window already open there (FR-111). */
    public void windowsFollow(TileGraph.TileKey tile)
    {
        if (autonomyTileMenus != null && tile != null) autonomyTileMenus.stationWindowsFollow(tile);
    }

    /**
     * The session and the panel told where the railway is: a load replaces the session, and a supplier set on the old is
     * lost.  Asked, not built: each reader takes no railway as nothing to show.
     */
    private void wireTheRailwayIntoTheMenus()
    {
        if (ui.getAutonomySession() != null) ui.getAutonomySession().setRunningLayoutSource(this::railway);

        if (autonomyTileMenus != null) autonomyTileMenus.setRunningLayoutSource(this::railway);
    }

    private Layout railway()
    {
        return ui.getModel() == null ? null : ui.getModel().getAutoLayoutIfLoaded();
    }

    /**
     * The autonomy setup menu for one square, saved as it goes (no Save or Cancel here); null when there is nothing to
     * offer.
     */
    public JPopupMenu tileMenu(TileGraph.TileKey tile)
    {
        if (tile == null || liveSetupPanel() == null) return null;

        // The panel learns which squares are runs and their leaders only when it refreshes (after its own actions), so
        // refresh before building: after an editor change, the first right-click otherwise bound every item to the
        // square itself.
        autonomyTileMenus.refreshRunLeaders();

        return autonomyTileMenus.buildTileMenu(tile, null);
    }

    /** Puts every train on its home after the user confirms moving the real ones by hand (FR-129). */
    public void placeEveryTrainAtHome(String confirmKey, java.util.function.Supplier<String> whyNot,
        java.util.function.Consumer<String> said)
    {
        liveSetupPanel().placeEveryTrainAtHome(confirmKey, whyNot, said);
    }
}
