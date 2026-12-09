package support;

import java.awt.Component;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import sun.awt.SunToolkit;
import sun.awt.UngrabEvent;

/**
 * The mouse, as AWT delivers it: real `MouseEvent`s dispatched to a component's own listeners, at a point on it.
 *
 * Every gesture is posted to the event thread and then settled ({@link Components#settle}), so a modal dialog the
 * gesture opens does not block the test: answer it with {@link Answering}.  The events carry what a listener asks of
 * them - the button, the click count, the modifiers, the popup trigger and the point on screen - in the order AWT sends
 * them: a click is a press, a release and a click; a drag is a press, drags reported to the pressed component, the
 * pointer entering the square it is over, and a release, again to the pressed component, with no click after it.
 */
public final class Mouse
{
    private Mouse()
    {
    }

    /**
     * The pointer arrives over the component, at its middle.
     */
    public static void enter(Component on)
    {
        post(on, MouseEvent.MOUSE_ENTERED, middle(on), 0, 0, MouseEvent.NOBUTTON, false);
    }

    /**
     * The pointer leaves the component.
     */
    public static void exit(Component on)
    {
        post(on, MouseEvent.MOUSE_EXITED, middle(on), 0, 0, MouseEvent.NOBUTTON, false);
    }

    /**
     * One left click at the middle: the pointer enters, then press, release and click.
     */
    public static void click(Component on)
    {
        click(on, MouseEvent.BUTTON1, 1, 0);
    }

    /**
     * A click with any button, any count and any modifiers: the pointer enters, then press, release and click.  A count
     * of 2 is the second click of a double click, sent after a first.
     *
     * @param button `MouseEvent.BUTTON1`, `BUTTON2` or `BUTTON3`
     * @param count how many clicks this is: 1, or 2 for a double click
     * @param modifiers extended modifiers held, such as `InputEvent.SHIFT_DOWN_MASK`, or 0
     */
    public static void click(Component on, int button, int count, int modifiers)
    {
        enter(on);

        for (int n = 1; n <= count; n++)
        {
            Point at = middle(on);

            post(on, MouseEvent.MOUSE_PRESSED, at, modifiers | downMask(button), n, button, false);
            post(on, MouseEvent.MOUSE_RELEASED, at, modifiers, n, button, button == MouseEvent.BUTTON3);
            post(on, MouseEvent.MOUSE_CLICKED, at, modifiers, n, button, false);
        }
    }

    /**
     * One left click at a point of the component, such as a list's row: the pointer enters, then press, release and
     * click there.
     */
    public static void clickAt(Component on, Point at)
    {
        enter(on);

        post(on, MouseEvent.MOUSE_PRESSED, at, InputEvent.BUTTON1_DOWN_MASK, 1, MouseEvent.BUTTON1, false);
        post(on, MouseEvent.MOUSE_RELEASED, at, 0, 1, MouseEvent.BUTTON1, false);
        post(on, MouseEvent.MOUSE_CLICKED, at, 0, 1, MouseEvent.BUTTON1, false);
    }

    /**
     * Presses a button over the component and holds it.
     */
    public static void press(Component on, int button)
    {
        post(on, MouseEvent.MOUSE_PRESSED, middle(on), downMask(button), 1, button, false);
    }

    /**
     * Lets a button go.  AWT sends a release to the component the press was on, wherever the pointer is.
     */
    public static void release(Component pressed, int button)
    {
        post(pressed, MouseEvent.MOUSE_RELEASED, middle(pressed), 0, 1, button, false);
    }

    /**
     * Drags with the left button from one component to another: press on the first, move off it, the pointer entering
     * the second, move again, and release - every drag and the release reported to the first, as AWT does, at the
     * second's place in the first's coordinates.  No click follows, because the pointer moved.
     *
     * @param from where the press is
     * @param to where the pointer is let go
     */
    public static void drag(Component from, Component to)
    {
        press(from, MouseEvent.BUTTON1);

        Point there = Components.onTheEventThread(() -> SwingUtilities.convertPoint(to, middle(to), from));

        post(from, MouseEvent.MOUSE_DRAGGED, there, InputEvent.BUTTON1_DOWN_MASK, 0, MouseEvent.NOBUTTON, false);

        exit(from);
        enter(to);

        post(from, MouseEvent.MOUSE_DRAGGED, there, InputEvent.BUTTON1_DOWN_MASK, 0, MouseEvent.NOBUTTON, false);
        post(from, MouseEvent.MOUSE_RELEASED, there, 0, 1, MouseEvent.BUTTON1, false);
    }

    /**
     * A right click (press, release with the popup trigger, click) and the pop-up menu it opened.
     *
     * @param millis how long to wait for the menu
     * @return the menu on screen, or null when none opened in time
     */
    public static JPopupMenu rightClick(Component on, long millis)
    {
        enter(on);

        return rightClickAt(on, middle(on), millis);
    }

    /**
     * A right click at one point of the component, such as a table's cell; answers the pop-up menu it opened within
     * `millis`, or null when none did.
     */
    public static JPopupMenu rightClickAt(Component on, Point at, long millis)
    {
        return menuBy(() ->
        {
            post(on, MouseEvent.MOUSE_PRESSED, at, InputEvent.BUTTON3_DOWN_MASK, 1, MouseEvent.BUTTON3, false);
            post(on, MouseEvent.MOUSE_RELEASED, at, 0, 1, MouseEvent.BUTTON3, true);
            post(on, MouseEvent.MOUSE_CLICKED, at, 0, 1, MouseEvent.BUTTON3, false);
        }, millis);
    }

    /**
     * The pop-up menu this click opens within `millis`, or null when none does.  A menu that AWT closes as it opens,
     * because its window grab ended as the focus moved between the test's windows (OB-514), gets the click once more,
     * logged; a menu that never opened, or closed so twice, is none.
     */
    public static JPopupMenu menuBy(Runnable click, long millis)
    {
        // What the menu an ended grab closed belongs to; called before Swing's own grab listener, which closes it
        final AtomicReference<Component> lost = new AtomicReference<>();
        final AWTEventListener ungrab = e ->
        {
            MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();

            if (path.length > 0) lost.set(path[0] instanceof JPopupMenu ? ((JPopupMenu) path[0]).getInvoker()
                : path[0].getComponent());
        };

        // The menu the wait saw: a window's focus coming back late from a closed dialog can close it again at once.
        final JPopupMenu[] seen = new JPopupMenu[1];

        Toolkit.getDefaultToolkit().addAWTEventListener(ungrab, SunToolkit.GRAB_EVENT_MASK);

        try
        {
            for (int attempt = 1; ; attempt++)
            {
                lost.set(null);
                seen[0] = null;

                click.run();

                // Read before the menu is asked for, so a menu not showing after it was lost is not one still opening
                Components.waitFor(() ->
                {
                    boolean closed = lost.get() != null;

                    return (seen[0] = Components.popupShowing()) != null || closed;
                }, millis);

                if (seen[0] != null || attempt > 1 || lost.get() == null) return seen[0];

                // The class's name without its package, as an anonymous class has no simple name
                System.out.println("Mouse: AWT closed the menu of a "
                    + lost.get().getClass().getName().replaceAll(".*\\.", "")
                    + " as it opened, its window grab ended (OB-514); clicking once more");
            }
        }
        finally
        {
            Toolkit.getDefaultToolkit().removeAWTEventListener(ungrab);
        }
    }

    /**
     * Runs `doing` with the first `menus` pop-up menus that open closed again at once, by AWT as when their window grab
     * ends (OB-514) when `ungrab`, else by the app, and gives back what it gave; every menu is closed after.
     */
    public static <T> T closingTheFirstMenus(int menus, boolean ungrab, Supplier<T> doing)
    {
        final int[] left = {menus};
        final ChangeListener closer = e ->
        {
            MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();

            if (left[0] > 0 && path.length == 1 && path[0] instanceof JPopupMenu)
            {
                JPopupMenu menu = (JPopupMenu) path[0];
                Component invoker = menu.getInvoker();

                left[0]--;
                SwingUtilities.invokeLater(() ->
                {
                    if (ungrab) invoker.dispatchEvent(new UngrabEvent(invoker));
                    else menu.setVisible(false);
                });
            }
        };

        MenuSelectionManager.defaultManager().addChangeListener(closer);

        try
        {
            return doing.get();
        }
        finally
        {
            MenuSelectionManager.defaultManager().removeChangeListener(closer);
            closeMenus();
        }
    }

    /**
     * Chooses an item of an open menu, as a click on it does: the menu closes, then the item acts.  Posted, so a dialog
     * the item opens can be answered.
     */
    public static void choose(final JMenuItem item)
    {
        SwingUtilities.invokeLater(() ->
        {
            MenuSelectionManager.defaultManager().clearSelectedPath();

            item.doClick(0);
        });

        Components.settle();
    }

    /**
     * Closes whatever menu is open, as a click elsewhere does.
     */
    public static void closeMenus()
    {
        Components.onTheEventThread(() ->
        {
            MenuSelectionManager.defaultManager().clearSelectedPath();

            return null;
        });
    }

    private static int downMask(int button)
    {
        switch (button)
        {
            case MouseEvent.BUTTON1: return InputEvent.BUTTON1_DOWN_MASK;
            case MouseEvent.BUTTON2: return InputEvent.BUTTON2_DOWN_MASK;
            case MouseEvent.BUTTON3: return InputEvent.BUTTON3_DOWN_MASK;
            default: return 0;
        }
    }

    /**
     * The pointer rests on the component until its tooltip shows, as Swing's tooltip timer shows it; whether one showed
     * within five seconds.
     */
    public static boolean restForItsTooltip(final Component on)
    {
        Components.onTheEventThread(() ->
        {
            Point at = middle(on);
            for (int id : new int[] {MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_MOVED})
            {
                MouseEvent e = new MouseEvent(on, id, System.currentTimeMillis(), 0, at.x, at.y, 0, false);
                if (id == MouseEvent.MOUSE_ENTERED) javax.swing.ToolTipManager.sharedInstance().mouseEntered(e);
                else javax.swing.ToolTipManager.sharedInstance().mouseMoved(e);
            }
            return null;
        });
        return Components.waitFor(Mouse::aTooltipShows, 5000);
    }

    /** Whether a tooltip is on screen, in any window. */
    public static boolean aTooltipShows()
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                if (each.isShowing() && Components.find(each, javax.swing.JToolTip.class, Component::isShowing) != null)
                    return true;
            }
            return false;
        });
    }

    private static Point middle(Component on)
    {
        return new Point(Math.max(1, on.getWidth() / 2), Math.max(1, on.getHeight() / 2));
    }

    /** One event, posted to the event thread and dispatched to the component; then the thread is let finish. */
    private static void post(final Component on, final int id, final Point at, final int modifiers, final int count,
        final int button, final boolean popupTrigger)
    {
        SwingUtilities.invokeLater(() ->
        {
            Point screen = new Point(at);

            if (on.isShowing()) SwingUtilities.convertPointToScreen(screen, on);

            on.dispatchEvent(new MouseEvent(on, id, System.currentTimeMillis(), modifiers, at.x, at.y, screen.x,
                screen.y, count, popupTrigger, button));
        });

        Components.settle();
    }
}
