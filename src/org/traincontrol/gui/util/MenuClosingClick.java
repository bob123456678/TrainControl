package org.traincontrol.gui.util;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/**
 * A left or middle press that closes a layout editor menu only closes it (OB-568): Swing cancels the menu before the
 * diagram hears the press, which then drops it with its drags, release and click.
 */
public final class MenuClosingClick implements PopupMenuListener, AWTEventListener
{
    static final MenuClosingClick EDITOR = new MenuClosingClick();
    /** The window of the menu canceled last, until the next press. */
    private Component closedIn;

    /** Shows one of the editor diagram's menus. */
    public static void show(JPopupMenu menu, Component invoker, int x, int y)
    {
        menu.addPopupMenuListener(EDITOR);
        menu.show(invoker, x, y);
    }

    /** Whether the editor's diagram drops this mouse event, its press having closed a menu. */
    public static boolean drops(MouseEvent e)
    {
        Component closed = EDITOR.closedIn;
        return closed != null && !SwingUtilities.isRightMouseButton(e) && top(e.getComponent()) == closed;
    }

    /** The window, or the topmost container outside one. */
    private static Component top(Component c)
    {
        while (c != null && !(c instanceof Window) && c.getParent() != null) c = c.getParent();
        return c;
    }

    @Override
    public void popupMenuCanceled(PopupMenuEvent e)
    {
        closedIn = top(((JPopupMenu) e.getSource()).getInvoker());
        Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.MOUSE_EVENT_MASK);
    }

    /** The next press, heard before its component hears it, ends the drop. */
    @Override
    public void eventDispatched(AWTEvent e)
    {
        if (e.getID() != MouseEvent.MOUSE_PRESSED) return;
        closedIn = null;
        Toolkit.getDefaultToolkit().removeAWTEventListener(this);
    }

    @Override
    public void popupMenuWillBecomeVisible(PopupMenuEvent e)
    {
    }

    @Override
    public void popupMenuWillBecomeInvisible(PopupMenuEvent e)
    {
    }
}
