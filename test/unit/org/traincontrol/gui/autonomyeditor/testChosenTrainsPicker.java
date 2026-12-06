package org.traincontrol.gui.autonomyeditor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JTextField;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.Components;

/**
 * `ChosenTrainsPicker` on its own (FR-325), with no window: General and the ticks, Find, and what Another Locomotive...
 * offers and adds.  Its integration test is `ui.testStationSettingsWindow.testInformationForAnswersForTheTrainsPicked`.
 */
public class testChosenTrainsPicker
{
    private static final List<String> PLACED = Arrays.asList("BR 01", "EN57-947", "ICE 3");
    private static final List<String> ROSTER = Arrays.asList("BN Lights", "BR 01", "EN57-203", "EN57-947", "ICE 3");

    private static ChosenTrainsPicker picker(List<String> chosen)
    {
        return Components.onTheEventThread(() -> new ChosenTrainsPicker(PLACED, ROSTER, chosen));
    }

    private static JCheckBox box(ChosenTrainsPicker picker, String name)
    {
        return Components.onTheEventThread(() -> Components.named(picker, name, JCheckBox.class));
    }

    private static void press(ChosenTrainsPicker picker, String name)
    {
        Components.onTheEventThread(() ->
        {
            Components.named(picker, name, JCheckBox.class).doClick();
            return null;
        });
    }

    private static boolean ticked(ChosenTrainsPicker picker, String name)
    {
        return Components.onTheEventThread(() -> Components.named(picker, name, JCheckBox.class).isSelected());
    }

    /**
     * General is ticked while no train is: ticking a train clears it, ticking it clears the trains, and unticking the
     * last train ticks it again; pressing it while ticked leaves it ticked.
     *
     * MUTATION: drop `general.setSelected(ticked.isEmpty())` from `fill`, or the `ticked.clear()` from `tick`, and this
     * fails.
     */
    @Test
    public void testGeneralIsTickedWhileNoTrainIs()
    {
        ChosenTrainsPicker picker = picker(Collections.<String>emptyList());

        assertTrue(ticked(picker, "trainsFor.general"), "General is not ticked at first");

        press(picker, "trainsFor.general");

        assertTrue(ticked(picker, "trainsFor.general"), "pressing General while ticked unticked it");

        press(picker, "trainsFor.train.EN57-947");
        press(picker, "trainsFor.train.ICE 3");

        assertFalse(ticked(picker, "trainsFor.general"), "General stays ticked with trains ticked");
        assertEquals(picker.chosen(), Arrays.asList("EN57-947", "ICE 3"), "the trains chosen");

        press(picker, "trainsFor.general");

        assertEquals(picker.chosen(), Collections.emptyList(), "General left trains ticked");
        assertFalse(ticked(picker, "trainsFor.train.EN57-947"), "General left a box ticked");

        press(picker, "trainsFor.train.BR 01");
        press(picker, "trainsFor.train.BR 01");

        assertTrue(ticked(picker, "trainsFor.general"), "unticking the last train left General unticked");
    }

    /**
     * Find shows only the trains whose names hold what is typed, whatever its case, and keeps the ticks of those it
     * hides.
     *
     * MUTATION: have `rows` skip no name, and this fails.
     */
    @Test
    public void testFindFiltersAndKeepsTheTicks()
    {
        ChosenTrainsPicker picker = picker(Arrays.asList("BR 01"));

        Components.onTheEventThread(() ->
        {
            Components.named(picker, "trainsFor.find", JTextField.class).setText("en57");
            return null;
        });

        assertNotNull(box(picker, "trainsFor.train.EN57-947"), "Find hid a train it matches");
        assertNull(box(picker, "trainsFor.train.BR 01"), "Find shows a train it does not match");

        press(picker, "trainsFor.train.EN57-947");

        assertEquals(picker.chosen(), Arrays.asList("BR 01", "EN57-947"), "a tick hidden by Find was lost");
    }

    /**
     * Another Locomotive... offers the roster less the layout's trains, and its picks come back ticked under Other
     * locomotives; a train chosen before that is not on the layout shows there too.
     *
     * MUTATION: have `notPlaced` return the whole roster, or `addOthers` leave the picks unticked, and this fails.
     */
    @Test
    public void testAnotherLocomotiveAddsFromTheRestOfTheRoster()
    {
        ChosenTrainsPicker picker = picker(Arrays.asList("ICE 3", "BN Lights"));

        assertEquals(picker.notPlaced(), Arrays.asList("BN Lights", "EN57-203"), "what Another Locomotive... offers");
        assertTrue(ticked(picker, "trainsFor.train.BN Lights"), "a train chosen off the layout is not shown ticked");

        Components.onTheEventThread(() ->
        {
            picker.addOthers(Arrays.asList("EN57-203"));
            return null;
        });

        assertTrue(ticked(picker, "trainsFor.train.EN57-203"), "the pick is not ticked");
        assertFalse(ticked(picker, "trainsFor.general"), "General stays ticked after a pick");
        assertEquals(picker.chosen(), Arrays.asList("ICE 3", "BN Lights", "EN57-203"), "the trains chosen, in order");
    }

    /**
     * The window is kept inside the screen less its taskbar: a wish past the taskbar, or off the left or top, is moved in.
     *
     * MUTATION: have `within` ignore the insets, or the bounds' origin, and this fails.
     */
    @Test
    public void testThePickerStaysInsideTheUsableScreen()
    {
        java.awt.Rectangle screen = new java.awt.Rectangle(100, 50, 1000, 800);
        java.awt.Insets taskbar = new java.awt.Insets(0, 0, 40, 0);
        java.awt.Dimension size = new java.awt.Dimension(300, 400);

        assertEquals(ChosenTrainsPicker.within(screen, taskbar, new java.awt.Point(500, 700), size),
            new java.awt.Point(500, 410), "a window low on the screen sits above the taskbar");
        assertEquals(ChosenTrainsPicker.within(screen, taskbar, new java.awt.Point(20, 10), size),
            new java.awt.Point(100, 50), "a window off the left and top comes in");
        assertEquals(ChosenTrainsPicker.within(screen, new java.awt.Insets(30, 60, 0, 0), new java.awt.Point(20, 10), size),
            new java.awt.Point(160, 80), "the taskbar at the top or left is left out too");
        assertEquals(ChosenTrainsPicker.within(screen, taskbar, new java.awt.Point(900, 100), size),
            new java.awt.Point(800, 100), "a window past the right edge comes in");
    }

    /**
     * With 45 trains on the layout the window's list scrolls, and OK and Cancel stay inside the usable screen (FR-325).
     *
     * MUTATION: size the list pane to the whole list in `fill`, as before the cap, and this fails.
     */
    @Test
    public void testALongListScrollsAndKeepsOkOnTheScreen() throws Exception
    {
        final List<String> many = new java.util.ArrayList<>();
        for (int i = 1; i <= 45; i++) many.add("Locomotive " + i);
        final javax.swing.JFrame owner = Components.onTheEventThread(() ->
        {
            javax.swing.JFrame f = new javax.swing.JFrame("owner");
            f.setBounds(600, 100, 300, 200);
            f.setVisible(true);
            return f;
        });
        final java.awt.GraphicsConfiguration gc = owner.getGraphicsConfiguration();
        final java.awt.Insets insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc);
        javax.swing.SwingUtilities.invokeLater(() -> new ChosenTrainsPicker(many, many, Collections.<String>emptyList())
            .ask(owner, size -> ChosenTrainsPicker.within(gc.getBounds(), insets, new java.awt.Point(100, 100), size)));
        final javax.swing.JDialog[] shown = new javax.swing.JDialog[1];
        assertTrue(Components.waitFor(() ->
        {
            for (java.awt.Window w : java.awt.Window.getWindows())
            {
                if (w instanceof javax.swing.JDialog && w.isShowing() && w != owner) shown[0] = (javax.swing.JDialog) w;
            }
            return shown[0] != null;
        }, 15000), "the picker did not open");
        Components.drain(3);
        String said = Components.onTheEventThread(() ->
        {
            javax.swing.JButton ok = Components.named(shown[0], "trainsFor.ok", javax.swing.JButton.class);
            int okBottom = ok.getLocationOnScreen().y + ok.getHeight();
            int usableBottom = gc.getBounds().y + gc.getBounds().height - insets.bottom;
            String out = "dialog=" + shown[0].getBounds() + " okBottom=" + okBottom + " usableBottom=" + usableBottom;
            shown[0].dispose();
            owner.dispose();
            return (okBottom <= usableBottom ? "FITS " : "CUT ") + out;
        });
        assertTrue(said.startsWith("FITS"), said);
    }
}
