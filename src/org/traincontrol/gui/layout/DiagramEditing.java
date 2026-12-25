package org.traincontrol.gui.layout;

import java.awt.event.MouseEvent;
import java.util.function.BooleanSupplier;
import javax.swing.Icon;
import javax.swing.JLayeredPane;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagramComponent;

/**
 * The track editor as the diagram sees it: its squares' mouse events, the caption drag, and the autonomy panel's
 * questions, each documented where `LayoutEditor` implements it.  The panel's are asked only where
 * `hasAutonomyPanel()`.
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

    boolean hasAutonomyPanel();
    BooleanSupplier trainsSwitch();
    boolean showsParkedTrains();
    boolean showsHomeLocomotives();
    boolean drawsCaptions();
    boolean pickOrReturnInProgress();
    TileKey tailPickFor();
    boolean canDropCaption(TileKey from, TileKey to, LayoutDiagramComponent onTarget);
    boolean moveCaption(TileKey from, TileKey to, LayoutDiagramComponent onTarget);
}
