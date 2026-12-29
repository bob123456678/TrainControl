package org.traincontrol.gui.layout;

import java.awt.event.MouseEvent;
import javax.swing.Icon;
import javax.swing.JLayeredPane;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagramComponent;

/**
 * The track editor as the diagram sees it: its squares' mouse events and the caption drag, each documented where
 * `LayoutEditor` implements it, and the autonomy tools.
 */
public interface DiagramEditing
{
    void receiveClickEvent(MouseEvent e, LayoutLabel label);
    void receiveMoveEvent(MouseEvent e, LayoutLabel label);
    void receiveExitEvent(MouseEvent e, LayoutLabel label);
    void beginDrag(MouseEvent e, LayoutLabel label);
    void updateDrag(MouseEvent e, LayoutLabel label);
    void endDrag(MouseEvent e, LayoutLabel label);
    boolean isAutonomyMode();
    void arriveOn(String page);
    void stepOutFor(Runnable work);
    int followPage(String page, String to);
    java.awt.Frame frame();

    LayoutLabel trainClicked(MouseEvent e);
    boolean pressTrain(MouseEvent e);
    void dragTrain(MouseEvent e);
    void releaseTrain(MouseEvent e);
    void showCaptionGhost(Icon shot, int grabX, int grabY);
    void moveCaptionGhost(java.awt.Point at);
    void hideCaptionGhost();
    void showCaptionDropTarget(LayoutLabel label, boolean allowed);
    void clearCaptionDropTarget();
    int getGridX(LayoutLabel label);
    int getGridY(LayoutLabel label);
    JLayeredPane getLayeredPane();

    /** The autonomy tools open now, or null; asked at each use, as switching modes opens and closes them. */
    Tools autonomyMode();

    /** What the diagram asks the autonomy tools, each documented where `AutonomyEditorPanel` implements it. */
    interface Tools
    {
        boolean isShowingTrains();
        boolean isShowingParkedTrains();
        boolean isShowingHomeLocomotives();
        boolean isDrawingCaptions();
        boolean pickOrReturnInProgress();
        TileKey tailPickFor();
        boolean canDropCaption(TileKey from, TileKey to, LayoutDiagramComponent onTarget);
        boolean moveCaption(TileKey from, TileKey to, LayoutDiagramComponent onTarget);
    }
}
