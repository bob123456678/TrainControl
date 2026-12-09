package org.traincontrol.gui.util;

import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.event.PopupMenuEvent;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `MenuClosingClick` on its own (OB-568): which mouse events the layout editor's diagram drops after one of its menus
 * was canceled, on components with no window.  Its integration tests are the closing-click claims of
 * `regression.testATrainDragsFromStationToStation` and `ui.testTheTrackEditorByHand`.
 */
public class testMenuClosingClick
{
    /**
     * After a cancel, a left or middle press in the menu's window is dropped with its drag, release and click; a right
     * press and its click are not, nor a press in another window.
     *
     * MUTATION: drop `!SwingUtilities.isRightMouseButton(e)` from `drops` and a right-click elsewhere opens nothing.
     */
    @Test
    public void testACancelDropsTheLeftAndMiddleButtonsInItsWindowOnly()
    {
        JLabel invoker = new JLabel(), square = new JLabel(), elsewhere = new JLabel();
        JPanel window = new JPanel();
        window.add(invoker);
        window.add(square);

        try
        {
            assertFalse(MenuClosingClick.drops(press(square, MouseEvent.BUTTON1)), "dropped with no menu canceled");

            MenuClosingClick.EDITOR.popupMenuCanceled(new PopupMenuEvent(menuOn(invoker)));

            for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED,
                MouseEvent.MOUSE_CLICKED})
            {
                assertTrue(MenuClosingClick.drops(event(square, id, MouseEvent.BUTTON1)), "left event " + id + " kept");
            }

            assertTrue(MenuClosingClick.drops(press(square, MouseEvent.BUTTON2)), "a middle press was not dropped");
            assertFalse(MenuClosingClick.drops(press(square, MouseEvent.BUTTON3)), "a right press was dropped");
            assertFalse(MenuClosingClick.drops(event(square, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON3)),
                "a right click was dropped");
            assertFalse(MenuClosingClick.drops(press(elsewhere, MouseEvent.BUTTON1)), "a press elsewhere was dropped");
        }
        finally
        {
            MenuClosingClick.EDITOR.eventDispatched(press(square, MouseEvent.BUTTON1));
        }
    }

    /**
     * The next press forgets the cancel and stops listening; a release or a click does not.
     *
     * MUTATION: drop `closedIn = null` from `eventDispatched` and the press after the next is dropped too.
     */
    @Test
    public void testTheNextPressForgetsTheCancel()
    {
        MenuClosingClick closing = MenuClosingClick.EDITOR;
        JLabel square = new JLabel();
        new JPanel().add(square);

        try
        {
            closing.popupMenuCanceled(new PopupMenuEvent(menuOn(square)));

            assertTrue(listening(closing), "a cancel does not listen for the next press");

            closing.eventDispatched(event(square, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1));
            closing.eventDispatched(event(square, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON1));

            assertTrue(MenuClosingClick.drops(press(square, MouseEvent.BUTTON1)), "a release or click forgot the cancel");

            closing.eventDispatched(press(square, MouseEvent.BUTTON1));

            assertFalse(MenuClosingClick.drops(press(square, MouseEvent.BUTTON1)), "the next press kept the cancel");
            assertFalse(listening(closing), "still listening after the next press");
        }
        finally
        {
            Toolkit.getDefaultToolkit().removeAWTEventListener(closing);
        }
    }

    private static JPopupMenu menuOn(JLabel invoker)
    {
        JPopupMenu menu = new JPopupMenu();
        menu.setInvoker(invoker);

        return menu;
    }

    private static boolean listening(MenuClosingClick closing)
    {
        for (AWTEventListener each : Toolkit.getDefaultToolkit().getAWTEventListeners())
        {
            if (each == closing || each instanceof java.awt.event.AWTEventListenerProxy
                && ((java.awt.event.AWTEventListenerProxy) each).getListener() == closing) return true;
        }

        return false;
    }

    private static MouseEvent press(JLabel on, int button)
    {
        return event(on, MouseEvent.MOUSE_PRESSED, button);
    }

    private static MouseEvent event(JLabel on, int id, int button)
    {
        int down = button == MouseEvent.BUTTON3 ? InputEvent.BUTTON3_DOWN_MASK
            : button == MouseEvent.BUTTON2 ? InputEvent.BUTTON2_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK;

        return new MouseEvent(on, id, 0L, id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED ? 0 : down,
            1, 1, 1, false, id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : button);
    }
}
