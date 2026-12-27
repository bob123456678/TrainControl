package org.traincontrol.gui.layout;

import java.awt.Component;
import java.awt.Container;
import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import javax.swing.JLabel;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.RouteConflict;

/**
 * The window as the diagram sees it, passed from grid to square to decoder; null means no window (an export grid).
 * Each member is documented where `TrainControlUI` implements it; the hooks answer for the features the diagram may
 * not name.
 */
public interface DiagramHost
{
    org.traincontrol.model.ViewListener getModel();
    Locomotive getActiveLoc();
    DiagramTileRegistry getDiagramTileRegistry();
    void forgetClosedWindows();
    boolean isPageExcludedFromAutonomy(String page);
    void jumpToLocomotive(String s);
    boolean tilesAreSettled();
    void whenTilesSettled(Runnable whenDone);
    void addLayoutStation(TileGraph.TileKey station, JLabel value, Container owner);
    void forgetLayoutStations(Collection<JLabel> labels, Container container);
    RouteConflict askAboutRouteConflict(org.traincontrol.marklin.MarklinRoute route, Component over, String[] known);
    TileGraph.TileKey autonomyTileAt(String onPage, int x, int y);
    Set<TileGraph.RouteId> blockedRoutesAt(TileGraph.TileKey square);
    Set<TileGraph.RouteId> coveredRoutesAt(TileGraph.TileKey square);
    void followLink(org.traincontrol.base.LayoutDiagramComponent link);
    ExecutorService getTileImageLoader();
    boolean isTrackBlocked(TileGraph.TileKey square);
    void repaintAutoLocList(boolean external);
    void routesStartHereFrom(java.awt.Window from);
    java.awt.Window stillShowing(java.awt.Window asked);
    void tileDecodeStarted();
    void tileDecodeFinished();
    void childWindowKeyEvent(java.awt.event.KeyEvent evt);
    String getActiveDiagramConfiguration();
    String getWindowTitleString();
    boolean isAlwaysOnTop();
    void updateVisiblePoints();
    void log(String message);
    void log(String message, java.util.logging.Level level);
    java.awt.Frame frame();

    // Hooks: what the diagram asks of the features.
    void showTileMenu(TileGraph.TileKey station, TileGraph.TileKey here, Component at, int x, int y);
    boolean diagramClickTaken(LayoutLabel label, int clickCount);
    void hoveredTile(String page, int x, int y);
    TileGraph.TileKey autonomyStationAt(String onPage, int x, int y);
    TileGraph.TileKey autonomyCaptionAt(TileGraph.TileKey where);
    String autonomyStationNameAt(TileGraph.TileKey station);
    Point getAutonomyPointForTile(TileGraph.TileKey station);
    String autonomyHomeAt(TileGraph.TileKey station);
    String autonomyLocomotiveAt(TileGraph.TileKey station);
    String autonomyCaptionTextAt(TileGraph.TileKey station);
    boolean overlayShown();
    boolean overlayHidden();
}
