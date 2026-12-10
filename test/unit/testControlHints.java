package unit;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import org.traincontrol.gui.util.ControlHints;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `ControlHints` on its own: keys shown on a menu item, and the tooltip a control grayed while the trains run gives
 * back.  Its integration tests are `ui.testStartingAutonomyFromTheWindow.testTheDiagramsItemsShowTheirKeys` and
 * `regression.testNoSetupEditDuringARun.testTheAutoTabIsGreyedWhileAutonomyIsBusy`.
 */
public class testControlHints
{
    /**
     * A menu item shows its keys without acting on them (the window's table does), and loses a tooltip that only named
     * them.
     *
     * MUTATION: in `showShortcut`, leave out the "none" binding, and the item acts on its keys a second time.
     */
    @Test
    public void testAShortcutIsShownAndNotBound()
    {
        JMenuItem item = new JMenuItem("Find");
        KeyStroke keys = KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK);

        item.setToolTipText("Control+F");
        ControlHints.showShortcut(item, keys);

        assertEquals(item.getAccelerator(), keys, "the keys are not shown");
        assertEquals(item.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(keys), "none", "the item acts on its keys");
        assertNull(item.getToolTipText(), "the tooltip that named the keys is still there");
    }

    /**
     * A control grayed while the trains run says why, keeps a tooltip set meanwhile for later, and is given back with
     * it; a control already grayed by its owner stays grayed with its own tooltip; at rest a tooltip is set at once.
     *
     * MUTATION: in `greyWhileTheTrainsRun`, enable the control whoever grayed it, and the owner's gray is lost.
     */
    @Test
    public void testAGrayedControlGetsItsOwnTooltipBack()
    {
        JButton run = new JButton("Run");
        JButton owned = new JButton("Owned");

        run.setToolTipText("Runs the timetable");
        owned.setToolTipText("Grayed by its owner");
        owned.setEnabled(false);

        ControlHints.greyWhileTheTrainsRun(run, true, "Wait for the trains");
        ControlHints.greyWhileTheTrainsRun(owned, true, "Wait for the trains");

        assertFalse(run.isEnabled(), "the control was not grayed");
        assertEquals(run.getToolTipText(), "Wait for the trains", "the grayed control does not say why");

        ControlHints.greyWhileTheTrainsRun(run, true, "Still running");
        ControlHints.setToolTipAtRest(run, "Runs the new timetable");
        assertEquals(run.getToolTipText(), "Still running", "a tooltip set while grayed replaced the reason");

        ControlHints.greyWhileTheTrainsRun(run, false, null);
        ControlHints.greyWhileTheTrainsRun(owned, false, null);

        assertTrue(run.isEnabled(), "the control was not given back");
        assertEquals(run.getToolTipText(), "Runs the new timetable", "the tooltip set while grayed was lost");
        assertFalse(owned.isEnabled(), "a control its owner grayed was given back");
        assertEquals(owned.getToolTipText(), "Grayed by its owner", "the owner's tooltip was lost");

        ControlHints.setToolTipAtRest(run, "Plain");
        assertEquals(run.getToolTipText(), "Plain", "a tooltip at rest was not set at once");

        ControlHints.greyWhileTheTrainsRun(null, true, "Wait for the trains");
    }

    /**
     * A click on a grayed control is told apart from one on a live control; no event is no click on one.
     *
     * MUTATION: have `onAGreyedControl` answer false for every click, and a grayed setting acts.
     */
    @Test
    public void testAClickOnAGrayedControlIsToldApart()
    {
        JButton button = new JButton("Go");

        assertFalse(ControlHints.onAGreyedControl(click(button)), "a live control's click counted as grayed");

        button.setEnabled(false);

        assertTrue(ControlHints.onAGreyedControl(click(button)), "a grayed control's click was not told apart");
        assertFalse(ControlHints.onAGreyedControl(null), "no event counted as a grayed click");
    }

    private static MouseEvent click(JComponent on)
    {
        return new MouseEvent(on, MouseEvent.MOUSE_CLICKED, 0, 0, 1, 1, 1, false);
    }
}
