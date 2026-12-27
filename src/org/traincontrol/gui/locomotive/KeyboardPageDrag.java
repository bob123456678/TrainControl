package org.traincontrol.gui.locomotive;

import java.awt.Container;
import java.awt.Cursor;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import javax.swing.Action;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Dragging a page's tab to another place (FR-351); a blue bar shows where, and it goes there on release.  Event thread. */
final class KeyboardPageDrag extends MouseAdapter implements KeyEventDispatcher
{
    /** How often the tabs scroll on while the pointer rests past those in view, in milliseconds. */
    private static final int SCROLL_DELAY = 300;
    private static final int MARK_WIDTH = 3;

    private final LocomotiveKeyboardPages pages;
    private final JTabbedPane tabs;
    /** The bar at the tab edge where the page will go, on the window's drag layer. */
    private final JPanel mark = new JPanel();
    private final Timer scroller = new Timer(SCROLL_DELAY, e -> scroll());
    /** Puts the tab down when the window is no longer the active one, as the release may go to the one that is. */
    private final PropertyChangeListener away = e ->
    {
        if (e.getNewValue() == null) end();
    };

    /** Where a tab was pressed, null when no press may become a drag. */
    private Point pressedAt;
    /** Where the pointer is, null until the press has become a drag. */
    private Point pointer;
    /** The page being dragged. */
    private int from;

    private KeyboardPageDrag(LocomotiveKeyboardPages pages, JTabbedPane tabs)
    {
        this.pages = pages;
        this.tabs = tabs;
        this.mark.setBackground(LocomotiveKeyboardPages.PAGE_BADGE_BLUE);
    }

    /** Lets the pages' tabs be dragged. */
    static void enable(LocomotiveKeyboardPages pages, JTabbedPane tabs)
    {
        KeyboardPageDrag drag = new KeyboardPageDrag(pages, tabs);
        tabs.addMouseListener(drag);
        tabs.addMouseMotionListener(drag);
    }

    @Override
    public void mousePressed(MouseEvent e)
    {
        // Any other button lets go of the tab, and one never released (a dialog took the mouse) is put down here
        end();
        if (SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger() && tabs.indexAtLocation(e.getX(), e.getY()) >= 0)
            pressedAt = e.getPoint();
    }

    @Override
    public void mouseDragged(MouseEvent e)
    {
        if (pressedAt == null) return;
        if (pointer == null)
        {
            if (pressedAt.distance(e.getPoint()) < LocomotiveButtonTransferHandler.DRAG_THRESHOLD) return;

            // The press chose the page; the tab at its point may have scrolled since
            from = tabs.getSelectedIndex() + 1;
            JRootPane root = SwingUtilities.getRootPane(tabs);
            if (root != null) root.getLayeredPane().add(mark, JLayeredPane.DRAG_LAYER);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addPropertyChangeListener("activeWindow", away);
            scroller.start();
        }

        pointer = e.getPoint();
        showWhere();
    }

    @Override
    public void mouseReleased(MouseEvent e)
    {
        boolean dragged = pointer != null;
        int to = dragged ? placeAt(e.getPoint()) : 0;
        end();
        if (dragged) pages.movePage(from, to);
    }

    @Override
    public void mouseMoved(MouseEvent e)
    {
        end();
    }

    /** Escape puts the tab down; the window still gets the key, as there it turns the power off. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e)
    {
        if (e.getID() == KeyEvent.KEY_PRESSED && e.getKeyCode() == KeyEvent.VK_ESCAPE) end();
        return false;
    }

    /** The place the page would take if let go at `p`: before or after the tab there, by its nearer half; else its own. */
    private int placeAt(Point p)
    {
        if (!tabs.contains(p)) return from;
        int before = tabs.indexAtLocation(p.x, p.y);
        if (before >= 0)
        {
            if (p.x >= tabs.getBoundsAt(before).getCenterX()) before++;
        }
        else
        {
            // Past the last tab, in its row
            before = tabs.getTabCount();
            Rectangle last = tabs.getBoundsAt(before - 1);
            if (p.x < last.x + last.width || p.y < last.y || p.y >= last.y + last.height) return from;
        }

        return before >= from ? before : before + 1;
    }

    /** Puts the bar where the page would go; none while it would stay. */
    private void showWhere()
    {
        int to = placeAt(pointer);
        mark.setVisible(to != from);
        // Each time: the pointer may be back from beside the tabs, with the arrow
        tabs.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        if (to == from || mark.getParent() == null) return;

        Rectangle tab = tabs.getBoundsAt(to - 1);
        int edge = Math.max(0, Math.min(tabs.getWidth(), to < from ? tab.x : tab.x + tab.width) - MARK_WIDTH / 2 - 1);
        mark.setBounds(SwingUtilities.convertRectangle(tabs, new Rectangle(edge, tab.y, MARK_WIDTH, tab.height),
            mark.getParent()));
    }

    /** Scrolls the tabs while the pointer rests on the strip beside those in view. */
    private void scroll()
    {
        if (!tabs.contains(pointer) || tabs.indexAtLocation(pointer.x, pointer.y) >= 0) return;
        Action further = tabs.getActionMap().get(pointer.x > tabs.getWidth() / 2 ? "scrollTabsForwardAction"
            : "scrollTabsBackwardAction");
        if (further != null) further.actionPerformed(new ActionEvent(tabs, ActionEvent.ACTION_PERFORMED, ""));
        showWhere();
    }

    /** Puts the tab down where it was. */
    private void end()
    {
        pressedAt = null;
        if (pointer == null) return;
        pointer = null;
        scroller.stop();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removePropertyChangeListener("activeWindow", away);
        tabs.setCursor(null);
        Container layer = mark.getParent();
        if (layer == null) return;
        layer.remove(mark);
        layer.repaint(mark.getX(), mark.getY(), mark.getWidth(), mark.getHeight());
    }
}
