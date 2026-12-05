package org.traincontrol.gui;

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
 * The layout editor's right-click menus, whose closing click only closes them (OB-568).  Swing cancels an open menu
 * on any press outside it before the pressed component hears the press; a left or middle press doing that, with its
 * drags, release and click, is then dropped by the diagram, until the next press.  A right press still acts.
 */
public final class MenuClosingClick implements PopupMenuListener, AWTEventListener
{
    private static final MenuClosingClick EDITOR = new MenuClosingClick();

    /** The window (or top component) of the menu canceled last, until the next press anywhere. */
    private Component closedIn;

    /** Shows one of the editor diagram's menus. */
    public static void show(JPopupMenu menu, Component invoker, int x, int y)
    {
        EDITOR.watch(menu);
        menu.show(invoker, x, y);
    }

    /** Whether the editor's diagram drops this press, drag, release or click: its press closed one of the menus. */
    public static boolean drops(MouseEvent e)
    {
        return EDITOR.closedBy(e);
    }

    void watch(JPopupMenu menu)
    {
        menu.removePopupMenuListener(this);
        menu.addPopupMenuListener(this);
    }

    boolean closedBy(MouseEvent e)
    {
        return closedIn != null && !SwingUtilities.isRightMouseButton(e)
            && top(e.getComponent()) == closedIn;
    }

    /** The window a component is in, or its topmost container outside one. */
    private static Component top(Component c)
    {
        while (c != null && !(c instanceof Window) && c.getParent() != null) c = c.getParent();
        return c;
    }

    /** Heard while a press that canceled the menu is still on its way to its component. */
    @Override
    public void popupMenuCanceled(PopupMenuEvent e)
    {
        closedIn = top(((JPopupMenu) e.getSource()).getInvoker());

        Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.MOUSE_EVENT_MASK);
    }

    /** The next press, seen before its component hears it, so a cancel by Escape or by an earlier press is forgotten. */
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
