package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.gui.util.UiStyle;
import support.Components;
import support.Contrast;
import support.Pixels;

/**
 * `LocomotivePicker` on its own (OB-574), with no window: the none row and the ticks, a single choice, Find, groups,
 * order, the shortcut and extra buttons, the keys and the placement.  Its integration tests are in
 * `ui.testStationSettingsWindow`: Information For, the lists of trains and the home key, each through its door.
 */
public class testLocomotivePicker
{
    private static final List<String> PLACED = Arrays.asList("BR 01", "EN57-947", "ICE 3");
    private static final List<String> OTHERS = Arrays.asList("BN Lights", "EN57-203");

    /** Information For's shape: General, the layout's trains, then the others chosen. */
    private static LocomotivePicker picker(List<String> chosen)
    {
        return on(() -> new LocomotivePicker("trainsFor", false).prompt("Tick").none("General").group("Placed", PLACED)
            .group("Others", Collections.emptyList()).chosen(chosen).laidOut());
    }

    /** The traversal-key sets' ids (forward, backward), as the focus manager numbers them; no focus is read here. */
    private static final int FORWARD = 0;
    private static final int BACKWARD = 1;

    /** The home key's shape: None, then one group, one name. */
    private static LocomotivePicker single(String chosen)
    {
        return on(() -> new LocomotivePicker("home", true).none("None").group(null, PLACED)
            .chosen(chosen == null ? Collections.emptyList() : Collections.singletonList(chosen)).laidOut());
    }

    private static <T> T on(Callable<T> work)
    {
        return Components.onTheEventThread(work);
    }

    private static AbstractButton row(LocomotivePicker picker, String name)
    {
        return on(() -> Components.named(picker, name, AbstractButton.class));
    }

    private static void press(LocomotivePicker picker, String name)
    {
        on(() ->
        {
            Components.named(picker, name, AbstractButton.class).doClick();
            return null;
        });
    }

    private static boolean ticked(LocomotivePicker picker, String name)
    {
        return on(() -> Components.named(picker, name, AbstractButton.class).isSelected());
    }

    private static void type(LocomotivePicker picker, String text)
    {
        on(() ->
        {
            Components.find(picker, JTextField.class, null).setText(text);
            return null;
        });
    }

    /** The rows and headings the list shows, in order. */
    private static List<String> shown(LocomotivePicker picker)
    {
        return on(() ->
        {
            List<String> out = new ArrayList<>();
            JComponent list = (JComponent) Components.inside(picker, javax.swing.JScrollPane.class).getViewport().getView();
            for (java.awt.Component each : list.getComponents())
            {
                if (each instanceof AbstractButton) out.add(((AbstractButton) each).getText());
                else if (each instanceof JLabel) out.add("# " + ((JLabel) each).getText());
            }
            return out;
        });
    }

    /** What the picker's window answered, read off its field: no window is shown here, and no support.Reflect in unit. */
    @SuppressWarnings("unchecked")
    private static List<String> answered(LocomotivePicker picker)
    {
        try
        {
            java.lang.reflect.Field answer = LocomotivePicker.class.getDeclaredField("answer");
            answer.setAccessible(true);
            return (List<String>) answer.get(picker);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(missing);
        }
    }

    /** Puts `value` in the picker's field `name`, standing in for what its window would set; no window here. */
    private static void standIn(LocomotivePicker picker, String name, Object value) throws ReflectiveOperationException
    {
        java.lang.reflect.Field field = LocomotivePicker.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(picker, value);
    }

    /** A row pressed with Shift held, as a Shift-click delivers it. */
    private static void shiftPress(LocomotivePicker picker, String name)
    {
        on(() ->
        {
            AbstractButton row = Components.named(picker, name, AbstractButton.class);
            row.setSelected(!row.isSelected());
            for (java.awt.event.ActionListener each : row.getActionListeners())
            {
                each.actionPerformed(new java.awt.event.ActionEvent(row, java.awt.event.ActionEvent.ACTION_PERFORMED, "",
                    java.awt.event.ActionEvent.SHIFT_MASK));
            }
            return null;
        });
    }

    private static void key(JComponent on, String action)
    {
        on(() ->
        {
            on.getActionMap().get(action).actionPerformed(null);
            return null;
        });
    }

    /**
     * The row that has the keyboard, General or a train, has a light band across the whole list with its name readable
     * on it (D596), gone when the keyboard leaves; no other row has one.  The rows are only told, not given the keyboard,
     * as the desktop's other tests share that.
     *
     * MUTATION: in `LocomotivePicker.row`, drop `setBackground` from `KeyboardOnRow`'s `focusGained` or `focusLost`, set it on every row at
     * once, or drop the maximum width, and this fails.
     */
    @Test
    public void testTheRowWithTheKeyboardHasALightBand()
    {
        // The band is the application look's: the plain one fills no box
        on(() ->
        {
            org.traincontrol.gui.widgets.ApplicationLook.installLookAndFeel();
            return null;
        });
        assertTrue(Contrast.between(UiStyle.TEXT, UiStyle.KEYBOARD_HERE) > 7, "a name is hard to read on the band");
        for (LocomotivePicker picker : new LocomotivePicker[] {picker(Collections.singletonList("BR 01")), single(null)})
        {
            String rows = Components.named(picker, "home.none", AbstractButton.class) == null ? "trainsFor." : "home.";
            on(() ->
            {
                // No window, so nothing lays the parts out by itself
                picker.setSize(400, 400);
                for (java.awt.Container each : Components.all(picker, java.awt.Container.class, null)) each.doLayout();
                return null;
            });
            for (String name : new String[] {"train.BR 01", "train.ICE 3", "none"})
            {
                AbstractButton row = row(picker, rows + name);
                assertEquals(Arrays.asList(banded(row), told(row, true), told(row, false)), Arrays.asList(false, true, false),
                    rows + name + ": a band before, while and after it has the keyboard");
            }
        }
    }

    /** The row told that it has the keyboard, or lost it: whether it is banded then. */
    private static boolean told(AbstractButton row, boolean has)
    {
        on(() ->
        {
            for (java.awt.event.FocusListener each : row.getFocusListeners())
            {
                if (has) each.focusGained(new java.awt.event.FocusEvent(row, java.awt.event.FocusEvent.FOCUS_GAINED));
                else each.focusLost(new java.awt.event.FocusEvent(row, java.awt.event.FocusEvent.FOCUS_LOST));
            }
            return null;
        });
        return banded(row);
    }

    /** Whether the row, painted, has the band at the far end of its line, too. */
    private static boolean banded(AbstractButton row)
    {
        return on(() ->
        {
            int far = row.getParent().getWidth() - 30, tall = row.getHeight();
            return Pixels.on(java.awt.Color.WHITE, far + 1, tall, row::paint).getRGB(far, tall / 2)
                == UiStyle.KEYBOARD_HERE.getRGB();
        });
    }

    /**
     * No box shows the focus outline, General or a train (MT-1163); the keyboard still reaches them.
     *
     * MUTATION: drop `setFocusPainted(false)` from `row`, and this fails.
     */
    @Test
    public void testNoBoxShowsTheFocusOutline()
    {
        LocomotivePicker picker = picker(Collections.<String>emptyList());

        assertFalse(on(() -> row(picker, "trainsFor.none").isFocusPainted()), "General paints focus");
        assertFalse(on(() -> row(picker, "trainsFor.train.ICE 3").isFocusPainted()), "a train paints focus");
        assertTrue(on(() -> row(picker, "trainsFor.train.ICE 3").isFocusable()), "a box left the keyboard");
        assertTrue(row(picker, "trainsFor.train.ICE 3") instanceof JCheckBox, "a choice of several is not check boxes");
    }

    /**
     * Ticking a train keeps its box, so the keyboard stays on it rather than moving to General (MT-1163).
     *
     * MUTATION: have `tick` call `fill` for a train's box too, and the list is rebuilt under it.
     */
    @Test
    public void testTickingATrainKeepsItsBox()
    {
        LocomotivePicker picker = picker(Collections.<String>emptyList());
        AbstractButton before = row(picker, "trainsFor.train.ICE 3");

        press(picker, "trainsFor.train.ICE 3");

        assertSame(row(picker, "trainsFor.train.ICE 3"), before, "ticking a train rebuilt the list under its box");
        assertTrue(ticked(picker, "trainsFor.train.ICE 3"), "the train is not ticked");

        press(picker, "trainsFor.train.ICE 3");

        assertSame(row(picker, "trainsFor.train.ICE 3"), before, "unticking a train rebuilt the list under its box");
        assertTrue(ticked(picker, "trainsFor.none"), "unticking the last train left General unticked");
    }

    /**
     * General is ticked while no train is: ticking a train clears it, ticking it clears the trains, and unticking the
     * last train ticks it again; pressing it while ticked leaves it ticked.
     *
     * MUTATION: drop `none.setSelected(ticked.isEmpty())` from `showTicks`, or `tick`'s `ticked.clear()`, and this fails.
     */
    @Test
    public void testGeneralIsTickedWhileNoTrainIs()
    {
        LocomotivePicker picker = picker(Collections.<String>emptyList());

        assertTrue(ticked(picker, "trainsFor.none"), "General is not ticked at first");

        press(picker, "trainsFor.none");

        assertTrue(ticked(picker, "trainsFor.none"), "pressing General while ticked unticked it");

        press(picker, "trainsFor.train.EN57-947");
        press(picker, "trainsFor.train.ICE 3");

        assertFalse(ticked(picker, "trainsFor.none"), "General stays ticked with trains ticked");
        assertEquals(picker.chosen(), Arrays.asList("EN57-947", "ICE 3"), "the trains chosen");

        press(picker, "trainsFor.none");

        assertEquals(picker.chosen(), Collections.emptyList(), "General left trains ticked");
        assertFalse(ticked(picker, "trainsFor.train.EN57-947"), "General left a box ticked");

        press(picker, "trainsFor.train.BR 01");
        press(picker, "trainsFor.train.BR 01");

        assertTrue(ticked(picker, "trainsFor.none"), "unticking the last train left General unticked");
    }

    /**
     * A single choice is one row at a time, as radio buttons: pressing another moves it, pressing it again keeps it,
     * and None clears it.
     *
     * MUTATION: drop `|| single` from either test in `tick`, or make the rows check boxes, and this fails.
     */
    @Test
    public void testASingleChoiceIsOneRow()
    {
        LocomotivePicker picker = single("BR 01");

        assertTrue(row(picker, "home.train.BR 01") instanceof javax.swing.JRadioButton, "a single choice is not radios");
        assertEquals(picker.chosen(), Arrays.asList("BR 01"), "the choice on opening");
        assertFalse(ticked(picker, "home.none"), "None is chosen beside a train");

        press(picker, "home.train.ICE 3");

        assertEquals(picker.chosen(), Arrays.asList("ICE 3"), "pressing another row did not move the choice");
        assertFalse(ticked(picker, "home.train.BR 01"), "the row left still shows chosen");

        press(picker, "home.train.ICE 3");

        assertEquals(picker.chosen(), Arrays.asList("ICE 3"), "pressing the chosen row again let go of it");

        press(picker, "home.none");

        assertEquals(picker.chosen(), Collections.emptyList(), "None left a train chosen");
        assertTrue(ticked(picker, "home.none"), "None is not shown chosen");
    }

    /**
     * A single choice with nothing set and no None row opens with no row chosen and OK answering nothing (OB-599);
     * typing in Find then chooses the first match, and a row pressed is chosen.  One with a choice opens on it.
     *
     * MUTATION: drop the nothing-set exception from `fill`'s move, and this fails.
     */
    @Test
    public void testASingleChoiceWithNothingSetOpensWithNoRowChosen()
    {
        LocomotivePicker picker = on(() -> new LocomotivePicker("home", true).group(null, PLACED).laidOut());

        assertEquals(picker.chosen(), Collections.emptyList(), "a row was chosen on opening with nothing set");
        for (String name : PLACED) assertFalse(ticked(picker, "home.train." + name), name + " shows chosen");
        assertNull(on(picker::okAnswer), "OK answered with nothing chosen");

        type(picker, "en");

        assertEquals(picker.chosen(), Arrays.asList("EN57-947"), "typing did not choose the first match");

        type(picker, "");

        assertEquals(picker.chosen(), Arrays.asList("EN57-947"), "clearing Find let go of the choice");

        LocomotivePicker pressed = on(() -> new LocomotivePicker("home", true).group(null, PLACED).laidOut());

        press(pressed, "home.train.ICE 3");

        assertEquals(on(pressed::okAnswer), Arrays.asList("ICE 3"), "a row pressed is not OK's answer");

        LocomotivePicker homed = on(() -> new LocomotivePicker("home", true).group(null, PLACED)
            .chosen(Collections.singletonList("ICE 3")).laidOut());

        assertTrue(ticked(homed, "home.train.ICE 3"), "the choice set is not chosen on opening");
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
        LocomotivePicker picker = picker(Arrays.asList("BR 01"));

        type(picker, "en57");

        assertNotNull(row(picker, "trainsFor.train.EN57-947"), "Find hid a train it matches");
        assertNull(row(picker, "trainsFor.train.BR 01"), "Find shows a train it does not match");

        press(picker, "trainsFor.train.EN57-947");

        assertEquals(picker.chosen(), Arrays.asList("BR 01", "EN57-947"), "a tick hidden by Find was lost");
    }

    /**
     * For a single choice, as int317's list (None a row like the others): a choice Find hides moves to the first row
     * shown, None first when its text holds what is typed, so "n" then Enter clears a home; a choice still shown stays;
     * typing that matches nothing leaves the choice, which OK then ignores.  For several, OK keeps ticks Find hides.
     *
     * MUTATION: drop the move in `fill`, its None branch or its `!shown.isEmpty()` test, show None whatever is typed,
     * or have `okAnswer` answer a hidden single choice or drop several's hidden ticks, and this fails.
     */
    @Test
    public void testTypingChoosesTheFirstMatchForASingleChoice()
    {
        LocomotivePicker none = single(null);

        type(none, "n");

        assertEquals(none.chosen(), Collections.emptyList(), "typing what None reads moved the choice off None");

        type(none, "en");

        assertEquals(none.chosen(), Arrays.asList("EN57-947"), "typing a train's name left None chosen");

        LocomotivePicker picker = single("BR 01");

        type(picker, "en");

        assertEquals(picker.chosen(), Arrays.asList("EN57-947"), "typing left a hidden train chosen");

        type(picker, "e");

        assertEquals(picker.chosen(), Arrays.asList("EN57-947"), "typing moved a choice Find still shows");

        type(picker, "ice");

        assertEquals(picker.chosen(), Arrays.asList("ICE 3"), "typing left a hidden row chosen");
        assertEquals(on(picker::okAnswer), Arrays.asList("ICE 3"), "OK on a choice Find shows");

        type(picker, "xyz");

        assertEquals(picker.chosen(), Arrays.asList("ICE 3"), "typing that matches nothing let go of the choice");
        assertNull(on(picker::okAnswer), "OK answered a choice Find hides");

        for (String typed : new String[] {"n", "no", "none"})
        {
            LocomotivePicker homed = single("BR 01");

            type(homed, typed);

            assertEquals(homed.chosen(), Collections.emptyList(), "typing \"" + typed + "\", which None reads, over a"
                + " home did not choose None");
            assertEquals(on(homed::okAnswer), Collections.emptyList(), "OK after \"" + typed + "\" does not clear");
        }

        LocomotivePicker nothing = single(null);

        type(nothing, "xyz");

        assertNull(on(nothing::okAnswer), "OK answered None while Find hides it");

        LocomotivePicker clear = single(null);

        assertEquals(on(clear::okAnswer), Collections.emptyList(), "OK on None");

        LocomotivePicker several = picker(Collections.<String>emptyList());

        type(several, "en");

        assertEquals(several.chosen(), Collections.emptyList(), "typing ticked a box in a choice of several");

        press(several, "trainsFor.train.EN57-947");
        type(several, "xyz");

        assertEquals(on(several::okAnswer), Arrays.asList("EN57-947"), "OK lost a tick Find hides");
    }

    /**
     * For several, Ctrl+A on a row ticks every row Find shows, and a Shift press ticks or unticks the rows from the
     * one pressed last (the old list's select-all and range); a single choice has neither.
     *
     * MUTATION: drop the rows' Ctrl+A, or the range in `press`, range over rows Find hides, or offer them to a single
     * choice, and this fails.
     */
    @Test
    public void testCtrlAAndShiftTickRowsAsTheOldListSelected()
    {
        LocomotivePicker picker = picker(Collections.<String>emptyList());

        type(picker, "en");
        key(row(picker, "trainsFor.train.EN57-947"), "picker.ctrl A");
        type(picker, "");

        assertEquals(picker.chosen(), Arrays.asList("EN57-947"), "Ctrl+A did not tick just the rows shown");

        press(picker, "trainsFor.train.BR 01");
        shiftPress(picker, "trainsFor.train.ICE 3");

        assertEquals(picker.chosen(), Arrays.asList("BR 01", "EN57-947", "ICE 3"), "Shift did not tick the range");

        shiftPress(picker, "trainsFor.train.EN57-947");

        assertEquals(picker.chosen(), Arrays.asList("BR 01"), "Shift did not untick the range back to the last press");

        LocomotivePicker hiding = on(() -> new LocomotivePicker("x", false).group(null, Arrays.asList("A1", "B", "A2"))
            .laidOut());

        type(hiding, "a");
        press(hiding, "x.train.A1");
        shiftPress(hiding, "x.train.A2");

        assertEquals(hiding.chosen(), Arrays.asList("A1", "A2"), "Shift ticked a row Find hides");

        LocomotivePicker one = single(null);

        assertNull(on(() -> row(one, "home.train.BR 01").getActionMap().get("picker.ctrl A")), "Ctrl+A for one choice");
        press(one, "home.train.BR 01");
        shiftPress(one, "home.train.ICE 3");

        assertEquals(one.chosen(), Arrays.asList("ICE 3"), "Shift chose a range for one choice");
    }

    /**
     * Tab on a row goes past the list (to the first shortcut, else what follows the list), and Shift+Tab back to Find,
     * instead of walking every row: the rows hand Tab to these bindings.
     *
     * MUTATION: drop either `setFocusTraversalKeys` from `rows`, send Tab to the next row, or make Shift+Tab do
     * nothing, and this fails.
     */
    @Test
    public void testTabLeavesTheList() throws Exception
    {
        LocomotivePicker picker = on(() -> new LocomotivePicker("home", true).none("None").group(null, PLACED)
            .shortcut("Use current (ICE 3)", "ICE 3").laidOut());
        List<java.awt.Component> sent = new ArrayList<>();
        java.lang.reflect.Field focus = LocomotivePicker.class.getDeclaredField("focus");
        focus.setAccessible(true);
        focus.set(picker, (java.util.function.Consumer<java.awt.Component>) sent::add);
        AbstractButton row = row(picker, "home.train.EN57-947");

        assertTrue(on(() -> row.getFocusTraversalKeys(FORWARD)).isEmpty(), "Tab walks the rows");
        assertTrue(on(() -> row.getFocusTraversalKeys(BACKWARD)).isEmpty(), "Shift+Tab walks the rows");

        key(row, "picker.TAB");
        key(row, "picker.shift TAB");

        assertEquals(sent, Arrays.asList(on(() -> Components.named(picker, "home.use.ICE 3", javax.swing.JButton.class)),
            on(() -> Components.named(picker, "home.find", JTextField.class))), "where Tab and Shift+Tab send the keyboard");
    }

    /**
     * While OK is gray, Tab from the list goes to Cancel, not to the OK that does nothing; once a row is chosen, to OK.
     *
     * MUTATION: have the rows' Tab go to `afterTheList` whether or not it is enabled, and this fails.
     */
    @Test
    public void testTabFromTheListSkipsAGrayOk() throws Exception
    {
        LocomotivePicker picker = on(() -> new LocomotivePicker("train.another", true).group(null, PLACED).laidOut());
        JButton ok = on(() -> new JButton("OK"));
        JButton cancel = on(() -> new JButton("Cancel"));
        List<java.awt.Component> sent = new ArrayList<>();
        standIn(picker, "ok", ok);
        standIn(picker, "cancel", cancel);
        standIn(picker, "afterTheList", ok);
        standIn(picker, "focus", (java.util.function.Consumer<java.awt.Component>) sent::add);
        // Gray, as `ask` opens it with nothing chosen
        on(() ->
        {
            ok.setEnabled(false);
            return null;
        });
        AbstractButton row = row(picker, "train.another.train.EN57-947");

        key(row, "picker.TAB");
        press(picker, "train.another.train.EN57-947");

        assertTrue(on(ok::isEnabled), "precondition: OK stays gray with a row chosen");

        key(row, "picker.TAB");

        assertEquals(sent, Arrays.asList(cancel, ok), "where Tab sends the keyboard, OK gray then lit");
    }

    /**
     * Only spaces in Find choose nothing in a single choice with nothing set, so OK stays gray (OB-599).
     *
     * MUTATION: drop `trim()` from `fill`'s nothing-set exception, and this fails.
     */
    @Test
    public void testOnlySpacesInFindChooseNothing() throws Exception
    {
        LocomotivePicker picker = on(() -> new LocomotivePicker("train.another", true).group(null, PLACED).laidOut());
        JButton ok = on(() -> new JButton("OK"));
        standIn(picker, "ok", ok);
        type(picker, "  ");

        assertEquals(shown(picker), PLACED, "precondition: only spaces in Find hid a row");
        assertEquals(picker.chosen(), Collections.emptyList(), "only spaces in Find chose a row");
        assertFalse(on(ok::isEnabled), "only spaces in Find lit OK");
    }

    /**
     * A train named like HTML has its name in its row, not drawn as HTML (OB-651).
     *
     * MUTATION: in `row`, leave out `UiStyle.plain`, and this fails.
     */
    @Test
    public void testANameThatLooksLikeHtmlIsShownAsItIs()
    {
        for (boolean single : new boolean[] {true, false})
        {
            javax.swing.AbstractButton row = on(() -> support.Components.inside(new LocomotivePicker("x", single)
                .group("Here", Arrays.asList("<html><i>Big")).laidOut(), javax.swing.AbstractButton.class,
                each -> each.getText().contains("Big")));
            assertNull(row.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey), "drawn as HTML: " + row);
        }
    }

    /**
     * Groups keep apart, each under its heading; a later group's heading shows only over rows, the first's always.
     * Asked to, each group is in the order a person reads (OB-450), else as given.
     *
     * MUTATION: drop `at == 0 ||` from `rows`, or the sort from `sortedAsRead`, and this fails.
     */
    @Test
    public void testGroupsHeadingsAndOrder()
    {
        List<String> numbered = Arrays.asList("BR 10", "br 9", "Alpha");

        assertEquals(shown(on(() -> new LocomotivePicker("x", false).group("Here", Collections.emptyList())
            .group("Rest", numbered).group("Empty", Collections.emptyList()).laidOut())),
            Arrays.asList("# Here", "# Rest", "BR 10", "br 9", "Alpha"), "the groups as given");

        assertEquals(shown(on(() -> new LocomotivePicker("x", false).group("Here", Arrays.asList("ICE 3", "BR 01"))
            .group("Rest", numbered).sortedAsRead().laidOut())),
            Arrays.asList("# Here", "BR 01", "ICE 3", "# Rest", "Alpha", "br 9", "BR 10"), "the groups as read");
    }

    /**
     * Another Locomotive...'s picks (the extra button's answer) come back ticked under the last group, as does a train
     * chosen before that is in no group.
     *
     * The button's answer of null, its window canceled, changes nothing.
     *
     * MUTATION: have `add` leave the picks unticked, or put them in no group, or drop `extra`'s null test, and this fails.
     */
    @Test
    public void testTheExtraButtonsPicksComeBackTicked() throws Exception
    {
        LocomotivePicker picker = picker(Arrays.asList("ICE 3", "BN Lights"));
        List<List<String>> answers = new ArrayList<>(Arrays.asList(null, Arrays.asList(OTHERS.get(1))));
        on(() -> picker.extra("trainsFor.another", "Another", owner -> answers.remove(0)));
        java.lang.reflect.Field field = LocomotivePicker.class.getDeclaredField("extra");
        field.setAccessible(true);
        JButton extra = (JButton) field.get(picker);

        assertTrue(ticked(picker, "trainsFor.train.BN Lights"), "a train chosen off the layout is not shown ticked");

        on(() ->
        {
            extra.doClick();
            return null;
        });

        assertEquals(picker.chosen(), Arrays.asList("ICE 3", "BN Lights"), "a canceled window changed the trains chosen");

        on(() ->
        {
            extra.doClick();
            return null;
        });

        assertTrue(ticked(picker, "trainsFor.train.EN57-203"), "the pick is not ticked");
        assertFalse(ticked(picker, "trainsFor.none"), "General stays ticked after a pick");
        assertEquals(picker.chosen(), Arrays.asList("ICE 3", "BN Lights", "EN57-203"), "the trains chosen, in order");
        assertEquals(shown(picker), Arrays.asList("# Placed", "BR 01", "EN57-947", "ICE 3", "# Others", "BN Lights",
            "EN57-203"), "the rows");
    }

    /**
     * A shortcut button shows only for a name that is a row, once per name, and answers that name at once; the strip
     * keeps its buttons apart (OB-188).
     *
     * MUTATION: drop `listed(name)` or `!taken` from `shortcut`, answer nothing from the button, or lay the strip out
     * with no buttons on it, and this fails.
     */
    @Test
    public void testShortcutsAnswerARowAtOnce()
    {
        LocomotivePicker picker = on(() -> new LocomotivePicker("home", true).none("None").group(null, PLACED)
            .shortcut("Use current (ICE 3)", "ICE 3").shortcut("Use active (ICE 3)", "ICE 3")
            .shortcut("Use active (V 200)", "V 200").laidOut());

        assertEquals(on(() -> Components.all(picker, javax.swing.JButton.class, b -> b.getName() != null
            && b.getName().startsWith("home.use.")).size()), Integer.valueOf(1), "the shortcut buttons");
        assertEquals(on(() -> Components.named(picker, "home.use.ICE 3", javax.swing.JButton.class).getText()),
            "Use current (ICE 3)", "the button kept");
        assertNull(answered(picker), "answered before anything was pressed");

        press(picker, "home.use.ICE 3");

        assertEquals(answered(picker), Arrays.asList("ICE 3"), "the shortcut's answer");

        assertEquals(on(() -> Components.all(single(null), javax.swing.JPanel.class, strip -> strip.getLayout()
            instanceof java.awt.FlowLayout && ((java.awt.FlowLayout) strip.getLayout()).getHgap() == 8).size()),
            Integer.valueOf(0), "a picker with no shortcut shows their strip");
    }

    /**
     * A double-click on a row answers it for a single choice, on None too; for several it only ticks.
     *
     * MUTATION: drop the double-click listener's `getClickCount() == 2` test, add the listener for several too, or
     * drop None's.
     */
    @Test
    public void testADoubleClickAnswersASingleChoice()
    {
        LocomotivePicker one = single(null);
        LocomotivePicker several = picker(Collections.<String>emptyList());

        for (LocomotivePicker picker : new LocomotivePicker[] {one, several})
        {
            String name = picker == one ? "home.train.ICE 3" : "trainsFor.train.ICE 3";
            on(() ->
            {
                AbstractButton row = Components.named(picker, name, AbstractButton.class);
                for (int count = 1; count <= 2; count++)
                {
                    row.dispatchEvent(new java.awt.event.MouseEvent(row, java.awt.event.MouseEvent.MOUSE_CLICKED,
                        System.currentTimeMillis(), 0, 2, 2, count, false, java.awt.event.MouseEvent.BUTTON1));
                    if (count == 1) assertNull(answered(picker), "one click answered");
                }
                return null;
            });
        }

        assertEquals(answered(one), Arrays.asList("ICE 3"), "a double-click did not answer a single choice");
        assertNull(answered(several), "a double-click answered a choice of several");

        LocomotivePicker none = single("BR 01");
        on(() ->
        {
            AbstractButton row = Components.named(none, "home.none", AbstractButton.class);
            for (int count = 1; count <= 2; count++)
            {
                row.dispatchEvent(new java.awt.event.MouseEvent(row, java.awt.event.MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(), 0, 2, 2, count, false, java.awt.event.MouseEvent.BUTTON1));
                if (count == 1) assertNull(answered(none), "one click on None answered");
            }
            return null;
        });
        assertEquals(answered(none), Collections.emptyList(), "a double-click on None did not answer None");
    }

    /**
     * Down from Find goes to the first row, then row by row; Up goes back; for a single choice each row reached is
     * chosen, as arrows in a list choose.
     *
     * MUTATION: drop Find's Down binding, the rows' Up, or `if (single) tick` from `move`, and this fails.
     */
    @Test
    public void testTheArrowsGoFromFindIntoTheRows()
    {
        LocomotivePicker picker = single(null);
        JTextField find = on(() -> Components.named(picker, "home.find", JTextField.class));

        key(find, "picker.DOWN");

        assertEquals(picker.chosen(), Arrays.asList("BR 01"), "Down from Find did not reach the first row");

        key(row(picker, "home.train.BR 01"), "picker.DOWN");

        assertEquals(picker.chosen(), Arrays.asList("EN57-947"), "Down did not reach the next row");

        key(row(picker, "home.train.EN57-947"), "picker.UP");

        assertEquals(picker.chosen(), Arrays.asList("BR 01"), "Up did not go back a row");

        key(row(picker, "home.train.ICE 3"), "picker.DOWN");

        assertEquals(picker.chosen(), Arrays.asList("BR 01"), "Down past the last row moved the choice");

        LocomotivePicker several = picker(Collections.<String>emptyList());

        key(on(() -> Components.named(several, "trainsFor.find", JTextField.class)), "picker.DOWN");

        assertEquals(several.chosen(), Collections.emptyList(), "Down ticked a box in a choice of several");
    }

    /**
     * The caller's words stand above the rows, named for `Answering`; a picker given none shows none.
     *
     * MUTATION: skip the words in `laidOut`, or show an empty label without them, and this fails.
     */
    @Test
    public void testThePromptIsAboveTheRows()
    {
        assertEquals(on(() -> Components.named(picker(Collections.<String>emptyList()), "trainsFor.prompt", JLabel.class)
            .getText()), "Tick", "the words");
        assertNull(on(() -> Components.find(single(null), JLabel.class, label -> "home.prompt".equals(label.getName()))),
            "words shown where none were given");
    }

    /**
     * The window is wide enough for its title (a narrow list cut "Locomotive Exclusions" short), and never narrower.
     *
     * MUTATION: drop the widening from `fitTitle`, or have it set the width whatever it was, and this fails.
     */
    @Test
    public void testTheTitleFits()
    {
        LocomotivePicker narrow = on(() -> new LocomotivePicker("x", false).group(null, Arrays.asList("A")).laidOut());
        String title = "Locomotive Exclusions Locomotive Exclusions";
        int before = on(() -> narrow.getPreferredSize().width);
        on(() ->
        {
            narrow.fitTitle(title);
            return null;
        });
        int need = on(() -> narrow.getFontMetrics(org.traincontrol.gui.util.UiStyle.TEXT_FONT).stringWidth(title) + 110);
        assertTrue(need > before, "precondition: the picker is already as wide as the title");
        assertEquals(on(() -> narrow.getPreferredSize().width), Integer.valueOf(need), "the picker is not as wide as its title");

        LocomotivePicker roomy = picker(Collections.<String>emptyList());
        int was = on(() -> roomy.getPreferredSize().width);
        on(() ->
        {
            roomy.fitTitle("X");
            return null;
        });
        assertEquals(on(() -> roomy.getPreferredSize().width), Integer.valueOf(was), "a short title narrowed the picker");
    }

    /**
     * The list scrolls 16 pixels a step, as the program's other lists do, so the mouse wheel moves it normally.
     *
     * MUTATION: drop the unit increment in the `LocomotivePicker` constructor, and this fails.
     */
    @Test
    public void testTheListScrollsAsTheOtherListsDo() throws Exception
    {
        javax.swing.JScrollPane scroll = Components.inside(picker(Collections.emptyList()), javax.swing.JScrollPane.class);

        assertEquals(scroll.getVerticalScrollBar().getUnitIncrement(), 16);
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

        assertEquals(LocomotivePicker.within(screen, taskbar, new java.awt.Point(500, 700), size),
            new java.awt.Point(500, 410), "a window low on the screen sits above the taskbar");
        assertEquals(LocomotivePicker.within(screen, taskbar, new java.awt.Point(20, 10), size),
            new java.awt.Point(100, 50), "a window off the left and top comes in");
        assertEquals(LocomotivePicker.within(screen, new java.awt.Insets(30, 60, 0, 0), new java.awt.Point(20, 10), size),
            new java.awt.Point(160, 80), "the taskbar at the top or left is left out too");
        assertEquals(LocomotivePicker.within(screen, taskbar, new java.awt.Point(900, 100), size),
            new java.awt.Point(800, 100), "a window past the right edge comes in");
    }
}
