package ui;

import support.MainWindow;
import support.ProgramConstants;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JRadioButton;
import javax.swing.JSlider;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicSliderUI;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.accessory.AccessoryKeyboard;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.Keys;
import support.Reflect;
import support.WireRecorder;
import support.WireRecorder.Sent;

/**
 * Driving a train from the main window, as the operator does every session: the keys, the buttons and the sliders of
 * the keyboard tab, and what reaches the railway when they are used.  Each claim acts as the operator (`support.Keys`,
 * a click, a drag, an answered dialog) and asserts both what the locomotive or accessory now is and the command the
 * control station was given (`support.WireRecorder`), so a key that changed the window and sent nothing, or the wrong
 * thing, fails.
 *
 * The railway is a sandbox with no Central Station: the model runs in debug, so every command it would send is
 * logged and read back, and the power is switched by packets given to `receiveMessage`.
 *
 * MUTATION: each claim names the change to the program that turns it red.
 *
 * @author Adam
 */
public class testDrivingFromTheKeyboard
{
    private static final String ONE = "P6 keyboard one";
    private static final String TWO = "P6 keyboard two";

    /** MFX, so that a stop is the stop command and nothing else (an MM2 stop turns the train twice first). */
    private static final int ONE_ADDRESS = 3101;
    private static final int TWO_ADDRESS = 3102;

    private static final long WAIT = 5000;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static WireRecorder wire;

    private static MarklinLocomotive one;
    private static MarklinLocomotive two;

    /** The letters the two locomotives are on. */
    private static int oneKey;
    private static int twoKey;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the keyboard tab is on a window");

        sandbox = support.LayoutSandbox.open();

        // In debug, so that what the station would have been sent is logged (WireRecorder); the window is the model's own,
        // so the power's echo reaches it as it does in the application
        model = support.TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");

        Components.settle();

        wire = WireRecorder.open();

        for (String name : new String[] {ONE, TWO})
        {
            if (model.getLocByName(name) != null) model.deleteLoc(name);
        }

        one = model.newMFXLocomotive(ONE, ONE_ADDRESS);
        two = model.newMFXLocomotive(TWO, TWO_ADDRESS);

        Map<Integer, JButton> letters = letters();

        oneKey = KeyEvent.VK_A;
        twoKey = KeyEvent.VK_S;

        assertNotNull(letters.get(oneKey), "precondition: A is not a locomotive key");
        assertNotNull(letters.get(twoKey), "precondition: S is not a locomotive key");

        put(oneKey, one);
        put(twoKey, two);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (wire != null) wire.close();

            if (model != null)
            {
                for (String name : new String[] {ONE, TWO})
                {
                    if (model.getLocByName(name) != null) model.deleteLoc(name);
                }
            }

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(() ->
                {
                    Reflect.call(TrainControlUI.class, closing, "stopDrivingTrainsFromTheWholeWindow");
                    closing.dispose();
                });
            }

            if (model != null) model.stop();
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /** Both trains standing, facing forward, every function off, the power on, and the first one shown. */
    @BeforeMethod
    public void standStill() throws Exception
    {
        if (!model.getPowerState()) fromTheRailway(CS2Message.CMD_SYSSUB_GO);

        assertTrue(waitFor(model::getPowerState), "precondition: the power did not come back on");

        for (MarklinLocomotive loc : new MarklinLocomotive[] {one, two})
        {
            loc.setSpeed(0);
            loc.setDirection(Locomotive.locDirection.DIR_FORWARD);
            loc.functionsOff();
        }

        show(oneKey, one);
    }

    // Direction

    /**
     * Reverse stops the train and turns it backwards, on the railway and on the buttons; Forward turns it back.
     *
     * MUTATION: `DIR_FORWARD` for `DIR_BACKWARD` in `backwardLoc`, and this fails.
     */
    @Test
    public void testReverseAndForwardTurnTheTrain() throws Exception
    {
        JToggleButton reverse = (JToggleButton) MainWindow.part(ui, "Backward");
        JToggleButton forward = (JToggleButton) MainWindow.part(ui, "Forward");

        int mark = wire.mark();

        Components.press(reverse);

        assertTrue(waitFor(() -> !one.goingForward()), "Reverse left the train facing forward");
        assertTrue(waitFor(() -> lastDirection(mark, one) == 2), "Reverse sent no backward command: " + wire.since(mark));
        assertTrue(waitFor(() -> reverse.isSelected() && !forward.isSelected()), "Reverse is not shown pressed");

        int back = wire.mark();

        Components.press(forward);

        assertTrue(waitFor(one::goingForward), "Forward left the train facing backward");
        assertTrue(waitFor(() -> lastDirection(back, one) == 1), "Forward sent no forward command: " + wire.since(back));
        assertTrue(waitFor(() -> forward.isSelected() && !reverse.isSelected()), "Forward is not shown pressed");
    }

    /**
     * Control with the arrows forces a direction; a plain arrow turns the train whichever way it faces.
     *
     * MUTATION: `forwardLoc()` in the "turn left" row of `TrainControlUI.KeyShortcuts`, and this fails.
     */
    @Test
    public void testTheArrowKeysTurnTheTrain() throws Exception
    {
        int mark = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK);

        assertTrue(waitFor(() -> !one.goingForward() && lastDirection(mark, one) == 2),
            "Control+Left did not send the train backwards: " + wire.since(mark));

        int again = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK);

        assertTrue(waitFor(() -> lastDirection(again, one) == 2), "a second Control+Left sent nothing");
        assertFalse(one.goingForward(), "a second Control+Left turned the train round: it forces reverse, it does not toggle");

        int right = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_RIGHT, InputEvent.CTRL_DOWN_MASK);

        assertTrue(waitFor(() -> one.goingForward() && lastDirection(right, one) == 1),
            "Control+Right did not send the train forwards: " + wire.since(right));

        int plain = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_RIGHT);

        assertTrue(waitFor(() -> !one.goingForward() && lastDirection(plain, one) == 2),
            "a plain Right on a train facing forward did not turn it");
    }

    // Functions

    /**
     * A function button switches its function on, and a second click off, on the railway as well as the window.
     *
     * MUTATION: `!b.isSelected()` for the state in `ProcessFunction`, and this fails.
     */
    @Test
    public void testAFunctionButtonSwitchesItsFunction() throws Exception
    {
        JToggleButton f1 = (JToggleButton) MainWindow.part(ui, "F1");

        assertTrue(f1.isEnabled(), "precondition: F1 is greyed for an MFX locomotive");
        assertFalse(f1.isSelected(), "precondition: F1 is shown on with every function off");

        int mark = wire.mark();

        Components.press(f1);

        assertTrue(waitFor(() -> one.getF(1)), "clicking F1 did not switch f1 on");
        assertTrue(waitFor(() -> lastFunction(mark, one, 1) == 1), "clicking F1 sent no f1-on command: " + wire.since(mark));

        int off = wire.mark();

        Components.press(f1);

        assertTrue(waitFor(() -> !one.getF(1)), "a second click on F1 did not switch f1 off");
        assertTrue(waitFor(() -> lastFunction(off, one, 1) == 0), "a second click on F1 sent no f1-off command");

        assertTrue(wire.functionCommandsSince(mark, two.getIntUID()).isEmpty(),
            "F1 on the first train's panel switched a function of the second");
    }

    /**
     * Every kind of function shortcut reaches its own function: the back quote for f0, F1-F24, Alt plus a digit for
     * f0-f9, Control plus a digit for f10-f19, Control and Alt plus a digit for f20-f29, and the number pad.
     *
     * MUTATION: `switchF(fn + 1)` in the function rows of `TrainControlUI.KeyShortcuts`, and this fails.
     */
    @Test
    public void testEveryKindOfFunctionShortcutReachesItsFunction() throws Exception
    {
        int alt = InputEvent.ALT_DOWN_MASK;
        int ctrl = InputEvent.CTRL_DOWN_MASK;

        Object[][] shortcuts = {
            {"`", KeyEvent.VK_BACK_QUOTE, 0, 0},
            {"F1", KeyEvent.VK_F1, 0, 1},
            {"Alt+3", KeyEvent.VK_3, alt, 3},
            {"Alt+8", KeyEvent.VK_8, alt, 8},
            {"Numpad 5", KeyEvent.VK_NUMPAD5, 0, 5},
            {"Control+1", KeyEvent.VK_1, ctrl, 11},
            {"F12", KeyEvent.VK_F12, 0, 12},
            {"Control+9", KeyEvent.VK_9, ctrl, 19},
            {"Control+Alt+1", KeyEvent.VK_1, ctrl | alt, 21},
            {"F24", KeyEvent.VK_F24, 0, 24},
            {"Control+Alt+9", KeyEvent.VK_9, ctrl | alt, 29},
        };

        for (Object[] s : shortcuts)
        {
            String name = (String) s[0];
            int key = (Integer) s[1];
            int modifiers = (Integer) s[2];
            int fn = (Integer) s[3];

            int mark = wire.mark();

            Keys.press(keyboard(), key, modifiers);

            assertTrue(waitFor(() -> one.getF(fn)), name + " did not switch f" + fn + " on");
            assertTrue(waitFor(() -> lastFunction(mark, one, fn) == 1), name + " sent no f" + fn + "-on command: "
                + wire.functionCommandsSince(mark, one.getIntUID()));

            for (Sent sent : wire.functionCommandsSince(mark, one.getIntUID()))
            {
                assertEquals(sent.fifth(), fn, name + " also switched f" + sent.fifth());
            }

            int off = wire.mark();

            Keys.press(keyboard(), key, modifiers);

            assertTrue(waitFor(() -> !one.getF(fn)), name + " pressed again did not switch f" + fn + " off");
            assertTrue(waitFor(() -> lastFunction(off, one, fn) == 0), name + " pressed again sent no f" + fn + "-off command");
        }
    }

    // Speed

    /**
     * Each digit key sets the speed its button on screen sets, 1 stops the train, 0 is full speed, and the digits
     * between climb in order.
     *
     * MUTATION: swap Five and Six in `TrainControlUI.KeyShortcuts.SPEED_BUTTONS`, and this fails at 5.
     */
    @Test
    public void testTheDigitKeysSetTheSpeedTheirButtonsSet() throws Exception
    {
        String[] buttons = {"ZeroButton", "OneButton", "TwoButton", "ThreeButton", "FourButton", "FiveButton", "SixButton",
            "SevenButton", "EightButton", "NineButton"};

        int[] byKey = new int[10];

        for (int digit = 0; digit <= 9; digit++)
        {
            JButton button = (JButton) MainWindow.part(ui, buttons[digit]);

            assertEquals(button.getText(), String.valueOf(digit), "precondition: the digit buttons are not where this expects");

            // The button first, to learn the speed it sets...
            one.setSpeed(5);

            final int before = one.getSpeed();

            Components.press(button);

            assertTrue(waitFor(() -> one.getSpeed() != before), "the " + digit + " button changed nothing");

            int byButton = one.getSpeed();

            // ...then the key, from somewhere else
            one.setSpeed(byButton == 50 ? 51 : 50);

            final int moved = one.getSpeed();

            int mark = wire.mark();

            Keys.press(keyboard(), KeyEvent.VK_0 + digit);

            assertTrue(waitFor(() -> one.getSpeed() != moved), "the " + digit + " key changed nothing");

            final int speed = one.getSpeed();

            byKey[digit] = speed;

            assertEquals(speed, byButton, "the " + digit + " key sets another speed than the " + digit
                + " button beside it");

            assertTrue(waitFor(() -> lastSpeed(mark, one) == speed), "the " + digit + " key sent no speed "
                + speed + ": " + wire.speedCommandsSince(mark, one.getIntUID()));
        }

        assertEquals(byKey[1], 0, "1 does not stop the train");
        assertEquals(byKey[0], 100, "0 is not full speed");

        for (int digit = 2; digit <= 9; digit++)
        {
            assertTrue(byKey[digit] > byKey[digit - 1], digit + " is not faster than " + (digit - 1));
        }

        assertTrue(byKey[0] > byKey[9], "0 is not faster than 9");
    }

    /**
     * Up and Down step the speed by the program's step, Control by one, and Alt by two steps; each step reaches the
     * railway.
     *
     * MUTATION: `SPEED_STEP * 3` for `SPEED_STEP * 2` in the Alt+UP arm, and this fails.
     */
    @Test
    public void testUpAndDownStepTheSpeed() throws Exception
    {
        int step = support.ProgramConstants.integer(TrainControlUI.class, "SPEED_STEP");

        one.setSpeed(50);

        Object[][] presses = {
            {"Up", KeyEvent.VK_UP, 0, step},
            {"Control+Up", KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK, 1},
            {"Alt+Up", KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK, 2 * step},
            {"Down", KeyEvent.VK_DOWN, 0, -step},
            {"Control+Down", KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK, -1},
            {"Alt+Down", KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK, -2 * step},
        };

        for (Object[] p : presses)
        {
            final int expected = one.getSpeed() + (Integer) p[3];

            int mark = wire.mark();

            Keys.press(keyboard(), (Integer) p[1], (Integer) p[2]);

            assertTrue(waitFor(() -> one.getSpeed() == expected), p[0] + " took the speed to " + one.getSpeed()
                + ", not " + expected);
            assertTrue(waitFor(() -> lastSpeed(mark, one) == expected), p[0] + " sent no speed " + expected);
        }
    }

    /**
     * Shift brings the shown train to speed 0, and leaves the other one running.
     *
     * MUTATION: `setLocSpeed(1)` in `ShiftButtonActionPerformed`, and this fails.
     */
    @Test
    public void testShiftBringsTheShownTrainToZero() throws Exception
    {
        one.setSpeed(44);
        two.setSpeed(44);

        int mark = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_SHIFT, InputEvent.SHIFT_DOWN_MASK);

        assertTrue(waitFor(() -> one.getSpeed() == 0), "Shift left the shown train at " + one.getSpeed());
        assertTrue(waitFor(() -> lastSpeed(mark, one) == 0), "Shift sent no speed 0: " + wire.since(mark));

        assertEquals(two.getSpeed(), 44, "Shift stopped a train that is not the one shown");
    }

    /**
     * Space stops the shown train with the stop command, and only that train: the other keeps running and no
     * emergency stop is sent.
     *
     * MUTATION: `stopAllLocs()` for `stopLoc()` in `SpacebarButtonActionPerformed`, and this fails.
     */
    @Test
    public void testSpaceStopsOnlyTheShownTrain() throws Exception
    {
        one.setSpeed(44);
        two.setSpeed(44);

        int mark = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_SPACE);

        assertTrue(waitFor(() -> one.getSpeed() == 0), "Space left the shown train at " + one.getSpeed());
        assertTrue(waitFor(() -> stopsTo(mark, one) == 1), "Space sent no stop command for the shown train: "
            + wire.since(mark));

        assertEquals(two.getSpeed(), 44, "Space stopped a train that is not the one shown");
        assertTrue(wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_HALT).isEmpty(),
            "Space stopped every train on the railway");
        assertEquals(stopsTo(mark, two), 0, "Space sent a stop to the other train");
    }

    /**
     * Enter stops every train on the railway: the emergency stop is sent and each running train is brought to 0.
     *
     * MUTATION: take the `stopAllLocs()` call out of `AltEmergencyStopActionPerformed`, and this fails.
     */
    @Test
    public void testEnterStopsEveryTrain() throws Exception
    {
        everyTrainStops(() -> Keys.press(keyboard(), KeyEvent.VK_ENTER), "Enter");
    }

    /**
     * The Enter button on screen does what the key does.
     *
     * MUTATION: as for the key.
     */
    @Test
    public void testTheEmergencyStopButtonStopsEveryTrain() throws Exception
    {
        JButton stop = (JButton) MainWindow.part(ui, "AltEmergencyStop");

        assertEquals(stop.getText(), I18n.t("ui.main.enterButton"), "precondition: this is not the emergency stop");

        everyTrainStops(() -> Components.press(stop), "the emergency stop button");
    }

    private static void everyTrainStops(Runnable press, String what) throws Exception
    {
        one.setSpeed(44);
        two.setSpeed(66);

        int mark = wire.mark();

        press.run();

        assertTrue(waitFor(() -> one.getSpeed() == 0 && two.getSpeed() == 0), what + " left the trains at "
            + one.getSpeed() + " and " + two.getSpeed());

        assertTrue(waitFor(() -> wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_HALT).size() == 1),
            what + " sent no emergency stop: " + wire.since(mark));

        assertTrue(waitFor(() -> lastSpeed(mark, two) == 0), what + " told the railway nothing about the train not shown");
    }

    // Power

    /**
     * Power OFF sends the power-off command; when the railway says the power is off, OFF grays and ON lights.  Power ON
     * then sends the power-on command, and the railway's answer grays it again.
     *
     * MUTATION: `go()` for `stop()` in `PowerOffActionPerformed`, and this fails.
     */
    @Test
    public void testPowerOffAndOnReachTheRailway() throws Exception
    {
        JButton off = (JButton) MainWindow.part(ui, "PowerOff");
        JButton on = (JButton) MainWindow.part(ui, "OnButton");

        assertTrue(waitFor(off::isEnabled), "precondition: Power OFF is greyed with the power on");

        int mark = wire.mark();

        Components.press(off);

        assertTrue(waitFor(() -> wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_STOP).size() == 1),
            "Power OFF sent no power-off command: " + wire.since(mark));
        assertTrue(wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_GO).isEmpty(), "Power OFF sent a power-on command");

        fromTheRailway(CS2Message.CMD_SYSSUB_STOP);

        assertTrue(waitFor(() -> !model.getPowerState()), "precondition: the railway's power-off was not heard");
        assertTrue(waitFor(() -> !off.isEnabled() && on.isEnabled()),
            "with the power off, Power OFF is still lit or Power ON is greyed");

        int back = wire.mark();

        Components.press(on);

        assertTrue(waitFor(() -> wire.systemCommandsSince(back, CS2Message.CMD_SYSSUB_GO).size() == 1),
            "Power ON sent no power-on command: " + wire.since(back));

        fromTheRailway(CS2Message.CMD_SYSSUB_GO);

        assertTrue(waitFor(() -> off.isEnabled() && !on.isEnabled()), "with the power back on, the buttons did not swap back");
    }

    /**
     * Alt+G turns the power on and Escape turns it off.
     *
     * MUTATION: `stop()` for `go()` in the "power on" row of `TrainControlUI.KeyShortcuts`, and this fails.
     */
    @Test
    public void testAltGAndEscapeSwitchThePower() throws Exception
    {
        int mark = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_ESCAPE);

        assertTrue(waitFor(() -> wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_STOP).size() == 1),
            "Escape sent no power-off command: " + wire.since(mark));
        assertTrue(wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_GO).isEmpty(), "Escape sent a power-on command");

        fromTheRailway(CS2Message.CMD_SYSSUB_STOP);

        assertTrue(waitFor(() -> !model.getPowerState()), "precondition: the railway's power-off was not heard");

        int back = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_G, InputEvent.ALT_DOWN_MASK);

        assertTrue(waitFor(() -> wire.systemCommandsSince(back, CS2Message.CMD_SYSSUB_GO).size() == 1),
            "Alt+G sent no power-on command: " + wire.since(back));
        assertTrue(wire.systemCommandsSince(back, CS2Message.CMD_SYSSUB_STOP).isEmpty(), "Alt+G sent a power-off command");
    }

    // Sliders

    /**
     * Dragging the main slider sets the shown train to the slider's speed when it is let go.
     *
     * MUTATION: `setLocSpeed(SpeedSlider.getValue() / 2)` in `SpeedSliderDragged`, and this fails.
     */
    @Test
    public void testTheMainSliderSetsTheSpeedWhereItIsLetGo() throws Exception
    {
        JSlider slider = (JSlider) MainWindow.part(ui, "SpeedSlider");

        int mark = wire.mark();

        drag(slider, 60);

        int value = slider.getValue();

        assertTrue(value > 30, "precondition: the drag did not move the slider (" + value + ")");

        assertTrue(waitFor(() -> one.getSpeed() == value), "the main slider was let go at " + value
            + " and the train runs at " + one.getSpeed());
        assertTrue(waitFor(() -> lastSpeed(mark, one) == value), "the main slider sent no speed " + value);
        assertEquals(two.getSpeed(), 0, "the main slider moved a train that is not the one shown");
    }

    /**
     * A double right-click on the main slider turns the shown train round.
     *
     * MUTATION: `setLocSpeed(...)` for `switchDirection()` in `MainSpeedSliderClicked`, and this fails.
     */
    @Test
    public void testADoubleRightClickOnTheMainSliderTurnsTheTrain() throws Exception
    {
        JSlider slider = (JSlider) MainWindow.part(ui, "SpeedSlider");

        showing(slider);

        int mark = wire.mark();

        doubleRightClick(slider);

        assertTrue(waitFor(() -> !one.goingForward()), "a double right-click on the main slider did not turn the train");
        assertTrue(waitFor(() -> lastDirection(mark, one) == 2), "the turn reached no railway: " + wire.since(mark));
    }

    /**
     * The slider under a key drives that key's train, whichever train is shown.
     *
     * MUTATION: drive `activeLoc` instead of the slider's own locomotive in `updateSliderSpeed`, and this fails.
     */
    @Test
    public void testAKeysSliderDrivesItsOwnTrain() throws Exception
    {
        JSlider slider = sliderOf(twoKey);

        int mark = wire.mark();

        drag(slider, 60);

        int value = slider.getValue();

        assertTrue(value > 30, "precondition: the drag did not move the slider (" + value + ")");

        assertTrue(waitFor(() -> two.getSpeed() == value), "S's slider was let go at " + value + " and its train runs at "
            + two.getSpeed());
        assertTrue(waitFor(() -> lastSpeed(mark, two) == value), "S's slider sent no speed " + value + " to its train");

        assertEquals(one.getSpeed(), 0, "S's slider moved the train shown, which is on A");
        assertTrue(wire.speedCommandsSince(mark, one.getIntUID()).isEmpty(), "S's slider sent a speed to the train on A");
    }

    /**
     * A double right-click on a key's slider stops that key's train and turns it round.
     *
     * MUTATION: take `l.switchDirection()` out of `sliderClickedSynced`, and this fails.
     */
    @Test
    public void testADoubleRightClickOnAKeysSliderStopsAndTurnsItsTrain() throws Exception
    {
        two.setSpeed(44);

        JSlider slider = sliderOf(twoKey);

        showing(slider);

        int mark = wire.mark();

        doubleRightClick(slider);

        assertTrue(waitFor(() -> two.getSpeed() == 0), "a double right-click on S's slider left its train at " + two.getSpeed());
        assertTrue(waitFor(() -> !two.goingForward()), "a double right-click on S's slider did not turn its train");
        assertTrue(waitFor(() -> lastDirection(mark, two) == 2 && lastSpeed(mark, two) == 0),
            "the stop and the turn did not both reach the railway: " + wire.since(mark));
        assertTrue(one.goingForward(), "the train shown, on A, was turned");
    }

    // Choosing a train, the keyboard pages and the tabs

    /**
     * Clicking a letter key on screen shows the train on it, and marks that key as the one in use.
     *
     * MUTATION: show `this.currentButton` instead of the key clicked in `LetterButtonPressed`, and this fails.
     */
    @Test
    public void testClickingALetterKeyShowsItsTrain() throws Exception
    {
        JButton s = letters().get(twoKey);

        Components.press(s);

        assertTrue(waitFor(() -> ui.getActiveLoc() == two), "clicking S did not show the train on it");
        assertTrue(waitFor(() -> !s.isEnabled()), "the key clicked is not marked as the one in use");

        JButton a = letters().get(oneKey);

        Components.press(a);

        assertTrue(waitFor(() -> ui.getActiveLoc() == one), "clicking A did not show the train on it");

        int mark = wire.mark();

        Keys.press(keyboard(), KeyEvent.VK_5);

        assertTrue(waitFor(() -> one.getSpeed() > 0 && lastSpeed(mark, one) == one.getSpeed()),
            "after A was clicked, a speed key did not drive A's train");
        assertEquals(two.getSpeed(), 0, "after A was clicked, a speed key drove S's train");
    }

    /**
     * The 16 tabs are ranges of 128 addresses, 1-128 up to 1921-2048, and each shows its first and last address on its
     * first and last key; the + and - keys move between them, and Control moves four at a time.
     *
     * MUTATION: `keyboardNumber + 2` in `NextKeyboardActionPerformed`, and this fails.
     */
    @Test
    public void testTheAccessoryTabsAreRangesOfAddresses() throws Exception
    {
        AccessoryKeyboard keys = keys();

        assertEquals(keys.tab(1).getText(), "1-128", "the first tab is not named for its range");
        assertEquals(keys.tab(2).getText(), "129-256", "the second tab is not named for its range");
        assertEquals(keys.tab(16).getText(), "1921-2048", "the last tab is not named for its range");

        for (int page : new int[] {1, 2, 9, 16})
        {
            goToPage(page);

            assertEquals(Components.onTheEventThread(() -> keys.numberOf(1)), String.valueOf(128 * (page - 1) + 1),
                "tab " + page + " does not start where its range does");
            assertEquals(Components.onTheEventThread(() -> keys.numberOf(128)), String.valueOf(128 * page),
                "tab " + page + " does not end where its range does");
        }

        assertEquals(Components.onTheEventThread(() -> keys.numberOf(128)), "2048", "2048 is not on the last tab");

        // On the first tab, where + and - mean pages: on the diagram tab they step through its layouts
        javax.swing.JTabbedPane main = (javax.swing.JTabbedPane) keyboard();
        int was = Components.onTheEventThread(main::getSelectedIndex);

        Components.onTheEventThread(() ->
        {
            main.setSelectedIndex(0);

            return null;
        });

        try
        {
            goToPage(1);

            Keys.press(keyboard(), KeyEvent.VK_EQUALS);

            assertTrue(waitFor(() -> keys.getPage() == 2), "+ did not bring the second tab forward");
            assertEquals(Components.onTheEventThread(() -> keys.numberOf(1)), "129", "+ landed on the wrong range");

            Keys.press(keyboard(), KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK);

            assertTrue(waitFor(() -> keys.getPage() == 6), "Control + did not move four tabs");

            Keys.press(keyboard(), KeyEvent.VK_MINUS);

            assertTrue(waitFor(() -> keys.getPage() == 5), "- did not bring the tab before forward");

            Keys.press(keyboard(), KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK);

            assertTrue(waitFor(() -> keys.getPage() == 1), "Control - did not move four tabs back");
            assertTrue(Components.onTheEventThread(() -> keys.tab(1).isSelected()), "the tab for the range shown is not the one chosen");

            Keys.press(keyboard(), KeyEvent.VK_MINUS);

            assertEquals(keys.getPage(), 1, "- went past the first tab");
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                main.setSelectedIndex(was);

                return null;
            });
        }
    }

    /**
     * Locomotives > Turn Off All Functions turns off what is on, on every train, and tells the railway.
     *
     * MUTATION: take `this.model.allFunctionsOff()` out of `turnOffFunctionsMenuItemActionPerformed`, and this fails.
     */
    @Test
    public void testTurnOffAllFunctionsReachesEveryTrain() throws Exception
    {
        one.setF(1, true);
        two.setF(2, true);

        AbstractButton item = Components.withText(ui, I18n.t("ui.main.toolbar.turnOffFunctions"));

        assertNotNull(item, "there is no Turn Off All Functions in the menus");

        int mark = wire.mark();

        SwingUtilities.invokeLater(item::doClick);

        assertTrue(Components.waitFor(() -> !one.getF(1) && !two.getF(2), WAIT * 4),
            "Turn Off All Functions left a train's function on");
        assertTrue(waitFor(() -> lastFunction(mark, one, 1) == 0 && lastFunction(mark, two, 2) == 0),
            "Turn Off All Functions did not tell the railway: " + wire.since(mark));
    }

    /**
     * The menu items grayed for a sync come back though the list it refreshes fails (OB-653).
     *
     * MUTATION: in `doSync`, call `setLocomotiveWorkInFlight(false)` after the two lists.
     */
    @Test
    public void testTheItemsComeBackWhenAListFailsAfterASync() throws Exception
    {
        AbstractButton[] waiting = waiting();
        final Object real = field0("model");
        final java.util.concurrent.atomic.AtomicBoolean synced = new java.util.concurrent.atomic.AtomicBoolean(),
            failed = new java.util.concurrent.atomic.AtomicBoolean();

        failing(asked ->
        {
            if (asked.equals("syncWithCS2")) synced.set(true);

            boolean fails = asked.equals("getRouteList") && synced.get() && SwingUtilities.isEventDispatchThread();

            if (fails) failed.set(true);

            return fails;
        });

        try
        {
            ((java.util.concurrent.atomic.AtomicBoolean) field0("syncOwed")).set(true);
            SwingUtilities.invokeLater(() -> ui.doSync(null));

            assertTrue(waitFor(failed::get), "precondition: the route list was not refreshed");
            Components.settle();
            assertTrue(waitFor(() -> lit(waiting)), "the menu items are still gray after the sync");
        }
        finally
        {
            Reflect.set(TrainControlUI.class, ui, "model", real);
            support.FaultWatch.takeExpected("as a failure would");
        }
    }

    /**
     * Turn On All Lights lights the mapped trains when a key was cleared, and the menu items grayed for it come back
     * (OB-641); they come back too when Turn Off All Functions fails.
     *
     * MUTATION: in `turnOnLightsMenuItemActionPerformed`, take out `if (l != null)`, and no light goes on; in
     * `workOnLocomotives`, end the work outside the `finally`, and the failure leaves the items gray.
     */
    @Test
    public void testTheLightsGoOnPastAClearedKeyAndTheItemsComeBack() throws Exception
    {
        AbstractButton[] waiting = waiting();
        final Object real = field0("model");
        final JButton cleared = letters().get(twoKey);

        // Cleared as Delete clears it
        Keys.press(keyboard(), twoKey);
        Keys.press(keyboard(), KeyEvent.VK_DELETE);

        try
        {
            assertTrue(waitFor(() -> ui.getButtonLocomotive(cleared) == null), "precondition: Delete did not"
                + " clear the key");

            int mark = wire.mark();

            SwingUtilities.invokeLater(waiting[1]::doClick);

            assertTrue(Components.waitFor(() -> one.getF(0) && lastFunction(mark, one, 0) == 1, WAIT * 4),
                "Turn On All Lights lit nothing with a key cleared: " + wire.since(mark));
            assertTrue(waitFor(() -> lit(waiting)), "the menu items are still gray after Turn On All Lights");

            failing("allFunctionsOff"::equals);

            Thread failing = Components.onTheEventThread(() ->
            {
                java.util.Set<Thread> before = Thread.getAllStackTraces().keySet();
                waiting[2].doClick();
                for (Thread each : Thread.getAllStackTraces().keySet()) if (!before.contains(each)) return each;
                return null;
            });

            if (failing != null) failing.join(WAIT);

            assertTrue(waitFor(() -> lit(waiting)), "the menu items are still gray after a failed Turn Off All Functions");
        }
        finally
        {
            Reflect.set(TrainControlUI.class, ui, "model", real);
            put(twoKey, two);
        }
    }

    /** The menu items grayed while the locomotives are read or switched. */
    private static AbstractButton[] waiting()
    {
        return new AbstractButton[] {(AbstractButton) field0("syncMenuItem"), (AbstractButton) field0("turnOnLightsMenuItem"),
            (AbstractButton) field0("turnOffFunctionsMenuItem"), (AbstractButton) field0("syncFullLocStateMenuItem")};
    }

    /** Has the window's model throw at each method the test says yes to. */
    private static void failing(java.util.function.Predicate<String> fails) throws Exception
    {
        final Object real = field0("model");

        Reflect.set(TrainControlUI.class, ui, "model", java.lang.reflect.Proxy.newProxyInstance(
            testDrivingFromTheKeyboard.class.getClassLoader(), new Class<?>[] {org.traincontrol.model.ViewListener.class},
            (proxy, method, args) ->
            {
                if (fails.test(method.getName())) throw new IllegalStateException("as a failure would");

                return method.invoke(real, args);
            }));
    }

    /** Whether every one of these is offered. */
    private static boolean lit(AbstractButton[] items)
    {
        return Components.onTheEventThread(() ->
        {
            boolean all = true;

            for (AbstractButton each : items) all &= each.isEnabled();

            return all;
        });
    }

    // The accessory keyboard

    /**
     * A click on a half sends exactly that color, on MM2 and on DCC, and the half then lit is the one clicked.  Red is
     * the turned position, which goes out as 0; green goes out as 1.
     *
     * MUTATION: `!red` for the state in `keyboardKeyClicked`'s `setAccessoryState`, and this fails.
     */
    @Test
    public void testAClickOnAHalfSendsThatColor() throws Exception
    {
        goToPage(1);

        try
        {
            for (boolean dcc : new boolean[] {false, true})
            {
                chooseProtocol(dcc);

                int address = 5;

                for (boolean red : new boolean[] {true, false, false, true})
                {
                    List<Integer> sent = sentWhile(address, () -> click(address, red));

                    assertEquals(sent, java.util.Collections.singletonList(red ? 0 : 1),
                        (dcc ? "DCC" : "MM2") + ": a click on the " + (red ? "red" : "green")
                        + " half did not send exactly " + (red ? "red" : "green"));
                    assertTrue(waitFor(() -> lit(address, red) && !lit(address, !red)),
                        "the half clicked is not the one lit");
                    assertEquals(model.getAccessoryState(address, keyboardProtocol()), red,
                        "the accessory is not in the position clicked");
                }
            }
        }
        finally
        {
            chooseProtocol(false);
        }
    }

    /**
     * Clicking the lit half again sends that color again, directly: one command, and no other color before it.  The
     * station's count of actuations does not rise, since the position did not change.
     *
     * MUTATION: `if (key > 0 && this.keyboardKeys.isLit(key, red)) return;` at the top of `keyboardKeyClicked`, and
     * this fails.
     */
    @Test
    public void testClickingTheLitHalfAgainSendsAgainWithNoGreenFirst() throws Exception
    {
        goToPage(1);

        int address = 7;

        assertEquals(sentWhile(address, () -> click(address, true)), java.util.Collections.singletonList(0),
            "precondition: the first click did not send red");
        assertTrue(waitFor(() -> lit(address, true)), "precondition: red is not lit");

        MarklinAccessory acc = (MarklinAccessory) model.getAccessoryByAddressIfPresent(address, keyboardProtocol());

        assertNotNull(acc, "precondition: the click made no accessory");

        int before = acc.getNumActuations();

        model.receiveMessage(support.Packets.accessoryEcho(acc, true));

        // The station's echo is read on its own thread: wait for it to count before counting again
        assertTrue(waitFor(() -> acc.getNumActuations() > before), "precondition: the first echo did not count");

        Components.settle();

        int counted = acc.getNumActuations();

        List<Integer> sent = sentWhile(address, () -> click(address, true));

        assertEquals(sent, java.util.Collections.singletonList(0),
            "re-firing red did not send exactly one red command, and no other color");

        model.receiveMessage(support.Packets.accessoryEcho(acc, true));

        keySendingHasFinished();

        assertEquals(acc.getNumActuations(), counted, "re-firing red counted as an actuation");
        assertTrue(lit(address, true), "red is not lit after it was fired again");

        click(address, false);
    }

    /**
     * A click on a key's number throws it the other way, whichever half is lit: red when green, green when red, each
     * one command of that color.  The number of a gray key does nothing (OB-476).
     *
     * MUTATION: take the mouse listener off the number in `AccessoryKeyboard.buildKey` (nothing is sent), or drop its
     * `red.isEnabled()` (the gray key sends), and this fails.
     */
    @Test
    public void testAClickOnTheNumberThrowsTheKeyTheOtherWay() throws Exception
    {
        goToPage(1);

        int address = 11;

        click(address, false);
        keySendingHasFinished();

        for (boolean red : new boolean[] {true, false})
        {
            assertEquals(sentWhile(address, () -> clickNumber(address)), java.util.Collections.singletonList(red ? 0 : 1),
                "a click on the number of a " + (red ? "green" : "red") + " key did not send exactly " + (red ? "red" : "green"));
            assertTrue(waitFor(() -> lit(address, red) && !lit(address, !red)), "the key did not turn " + (red ? "red" : "green"));
        }

        AccessoryKeyboard keys = keys();
        int key = Components.onTheEventThread(() -> keys.keyOf(address));
        int mark = wire.mark();

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> keys.setKey(key, false, false));

            clickNumber(address);
            keySendingHasFinished();

            assertTrue(wire.accessoryCommandsSince(mark, uidOf(address)).isEmpty(), "a gray key's number sent a command");
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> keys.setKey(key, false, true));
        }
    }

    /**
     * A switch the station reports while it starts, before the window is given the railway, throws nothing on the event
     * thread (OB-474): the window paints every key once it has the railway.
     *
     * MUTATION: drop the `model == null` return from `TrainControlUI.repaintSwitch`, and this fails.
     */
    @Test
    public void testASwitchReportedBeforeTheWindowHasTheRailwayThrowsNothing() throws Exception
    {
        java.util.concurrent.atomic.AtomicReference<Throwable> thrown = new java.util.concurrent.atomic.AtomicReference<>();
        Thread.UncaughtExceptionHandler was = Thread.getDefaultUncaughtExceptionHandler();
        TrainControlUI[] bare = new TrainControlUI[1];

        try
        {
            SwingUtilities.invokeAndWait(() -> bare[0] = new TrainControlUI());

            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> thrown.compareAndSet(null, error));

            bare[0].repaintSwitch(1, Accessory.accessoryDecoderType.MM2);

            // After the repaint it posted
            SwingUtilities.invokeAndWait(() -> { });

            assertEquals(thrown.get(), null, "a switch reported before the window had the railway threw on the event thread");
        }
        finally
        {
            Thread.setDefaultUncaughtExceptionHandler(was);

            if (bare[0] != null) SwingUtilities.invokeAndWait(bare[0]::dispose);
        }
    }

    /**
     * A usable key's number, red half and green half show the hand pointer, as a click on them acts; a gray key shows
     * the plain one on all three (MT-1009, OB-502).
     *
     * MUTATION: drop the halves' `setCursor` from `AccessoryKeyboard.setKey`, and a gray key's halves keep the hand.
     */
    @Test
    public void testTheNumberShowsTheHandWhereAClickActs() throws Exception
    {
        goToPage(1);

        AccessoryKeyboard keys = keys();
        int key = Components.onTheEventThread(() -> keys.keyOf(11));

        try
        {
            for (boolean usable : new boolean[] {true, false, true})
            {
                javax.swing.SwingUtilities.invokeAndWait(() -> keys.setKey(key, false, usable));

                boolean[] shows = Components.onTheEventThread(() -> new boolean[] {
                    HandPointer.isHand(keys.number(key).getCursor()),
                    HandPointer.isHand(keys.half(key, true).getCursor()),
                    HandPointer.isHand(keys.half(key, false).getCursor())});

                for (int i = 0; i < 3; i++)
                    assertEquals(shows[i], usable, new String[] {"number", "red half", "green half"}[i]
                        + " of a " + (usable ? "usable" : "gray") + " key: hand pointer shown");
            }
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> keys.setKey(key, false, true));
        }
    }

    /**
     * With the power off, a click on a key's number asks the halves' question first, and Cancel sends nothing (OB-476).
     *
     * MUTATION: take the mouse listener off the number in `AccessoryKeyboard.buildKey`, and nothing is asked.
     */
    @Test
    public void testWithThePowerOffTheNumberAsksFirst() throws Exception
    {
        int address = powerOffOnTheFirstTab();

        boolean was = lit(address, true);
        int mark = wire.mark();

        try (Answering answering = Answering.start(asked -> Answering.press(I18n.t("ui.cancel"))))
        {
            clickNumber(address);

            assertTrue(answering.awaitAsked(1, WAIT), "with the power off, the key's number asked nothing");
            assertEquals(answering.asked().get(0), I18n.t("layout.ui.confirmAccessorySwitchPowerOff"),
                "the key's number asked something else");
        }

        keySendingHasFinished();

        assertEquals(lit(address, true), was, "Cancel changed the key");
        assertTrue(wire.accessoryCommandsSince(mark, uidOf(address)).isEmpty(), "Cancel sent the accessory's command");
    }

    /**
     * An echo from the station repaints its key, and one for an address on another tab shows when that tab is come
     * back to.
     *
     * MUTATION: in `paintSwitches`, pass `false` for the state to `setKey`, and this fails.
     */
    @Test
    public void testAnEchoRepaintsTheKeyEvenOnAnotherTab() throws Exception
    {
        goToPage(2);

        int address = 130;

        sentWhile(address, () -> click(address, true));

        assertTrue(waitFor(() -> lit(address, true)), "precondition: red is not lit");

        MarklinAccessory acc = (MarklinAccessory) model.getAccessoryByAddressIfPresent(address, keyboardProtocol());

        assertNotNull(acc, "precondition: the click made no accessory");

        model.receiveMessage(support.Packets.accessoryEcho(acc, false));

        assertTrue(waitFor(() -> lit(address, false)), "the station put it green and its key still shows red");

        goToPage(1);

        model.receiveMessage(support.Packets.accessoryEcho(acc, true));

        Components.settle();

        goToPage(2);

        assertTrue(waitFor(() -> lit(address, true) && !lit(address, false)),
            "the station threw it while another tab was showing, and its key shows green on coming back");

        click(address, false);
    }

    /**
     * Address 2048 is the last key of the last tab, DCC only, and a click on it goes to the railway.  The MM2 addresses
     * end at 320: the keys past it are DCC, and a tab wholly past it is DCC.
     *
     * MUTATION: `page * KEYS` for `(page - 1) * KEYS` in `AccessoryKeyboard.rangeStart`, and this fails.
     */
    @Test
    public void testAddress2048IsOnTheLastTabAndMM2StopsAt320() throws Exception
    {
        AccessoryKeyboard keys = keys();

        try
        {
            goToPage(16);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.DCC),
                "a tab past the MM2 addresses is not DCC");

            int mark = wire.mark();

            click(2048, true);

            assertTrue(waitFor(() -> lastAccessory(mark, 2048) == 0), "a click on 2048 sent nothing: " + wire.since(mark));
            assertTrue(waitFor(() -> lit(2048, true)), "2048 does not show red");

            click(2048, false);

            goToPage(3);
            chooseProtocol(false);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2), "MM2 was not chosen");
            assertTrue(Components.onTheEventThread(() -> keys.half(64, true).isEnabled()), "MM2 320 is not usable");
            assertTrue(Components.onTheEventThread(() -> keys.half(65, true).isEnabled()), "321 is not usable with MM2");
        }
        finally
        {
            chooseProtocol(false);
        }
    }

    /**
     * With MM2 chosen, keys 321 to 384 on the third tab are usable; a click on one turns the radio to DCC without
     * saving it and sends the DCC command; a click on a key within MM2's range then sends MM2 and turns the radio back,
     * and a visit to another tab and back shows MM2 again.
     *
     * MUTATION: `keyboardAddressExists` asks the radio's protocol (the key stays gray), or the click's flip is
     * `DCC.doClick()` (saves DCC), or `switchKeyboard` leaves `keyboardFlippedToDCC` set, or `keyboardProtocolFor` reads
     * the radio while it is flipped (300 sends DCC).
     */
    @Test
    public void testAKeyPastMM2OnTheThirdTabFlipsTheRadioToDCCForAWhile() throws Exception
    {
        AccessoryKeyboard keys = keys();

        try
        {
            goToPage(1);
            chooseProtocol(false);
            goToPage(3);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2), "MM2 was not chosen");

            // 330 is the 74th key of the tab
            assertTrue(Components.onTheEventThread(() -> keys.half(74, true).isEnabled()), "330 is gray with MM2 chosen");

            int mark = wire.mark();

            click(330, true);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.DCC),
                "a click on 330 did not turn the radio to DCC");

            int uid = uidOf(330);

            assertTrue(waitFor(() -> !wire.accessoryCommandsSince(mark, uid).isEmpty()),
                "a click on 330 did not send the DCC command: " + wire.since(mark));

            keySendingHasFinished();

            assertEquals(Util.preferencesFor(TrainControlUI.class).getBoolean(Preference.ACCESSORIES_MM2.key, false),
                true, "the click saved DCC as the choice");

            // A key within MM2's range sends MM2, and the radio goes back to the user's MM2
            int back = wire.mark();
            int mm2 = MarklinAccessory.UIDfromAddress(299, Accessory.accessoryDecoderType.MM2);

            click(300, true);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2),
                "a click on 300 did not turn the radio back to MM2");
            assertTrue(waitFor(() -> !wire.accessoryCommandsSince(back, mm2).isEmpty()),
                "a click on 300 did not send the MM2 command: " + wire.since(back));
            int dcc = MarklinAccessory.UIDfromAddress(299, Accessory.accessoryDecoderType.DCC);

            assertTrue(wire.accessoryCommandsSince(back, dcc).isEmpty(), "a click on 300 sent DCC");

            keySendingHasFinished();

            goToPage(1);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2), "tab 1 is not MM2");

            goToPage(3);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2),
                "tab 3 did not come back as MM2");
        }
        finally
        {
            goToPage(1);
            chooseProtocol(false);
        }
    }

    /**
     * With MM2 chosen, every tab from the fourth (385 and up, past the MM2 addresses) comes up DCC with all its keys
     * usable, a click sends the DCC command, and MM2 is still the choice on the first tab afterward.
     *
     * MUTATION: `paintSwitches` forces DCC only on the last tab (`keyboardNumber == NUM_KEYBOARDS`), or saves the choice there
     * (`prefs.putBoolean(PREFERRED_KEYBOARD_MM2, false)`).
     */
    @Test
    public void testEveryTabPastTheMM2AddressesForcesDCCWithoutSavingIt() throws Exception
    {
        AccessoryKeyboard keys = keys();

        try
        {
            goToPage(1);
            chooseProtocol(false);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2), "MM2 was not chosen");

            for (int page = 4; page <= 16; page++)
            {
                goToPage(page);

                assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.DCC),
                    "tab " + page + " is not DCC with MM2 chosen");

                assertTrue(Components.onTheEventThread(() -> keys.half(1, true).isEnabled() && keys.half(128, false).isEnabled()),
                    "tab " + page + " has unusable keys");

                int first = 128 * (page - 1) + 1;
                int mark = wire.mark();

                click(first, true);

                int uid = uidOf(first);

                assertTrue(waitFor(() -> !wire.accessoryCommandsSince(mark, uid).isEmpty()),
                    "a click on " + first + " did not send the DCC command: " + wire.since(mark));
            }

            goToPage(1);

            assertTrue(waitFor(() -> keyboardProtocol() == Accessory.accessoryDecoderType.MM2),
                "reaching the DCC tabs saved DCC as the choice");
        }
        finally
        {
            goToPage(1);
            chooseProtocol(false);
        }
    }

    /**
     * A page number past the last tab (the keyboard once had 32 pages) lands on the last tab.
     *
     * MUTATION: take the `Math.min` out of `switchKeyboard`, and this fails.
     */
    @Test
    public void testAPagePastTheLastTabLandsOnTheLast() throws Exception
    {
        AccessoryKeyboard keys = keys();

        Components.onTheEventThread(() ->
        {
            try
            {
                Reflect.method(TrainControlUI.class, "switchKeyboard", int.class).invoke(ui, 32);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }

            return null;
        });

        assertTrue(waitFor(() -> keys.getPage() == 16), "page 32 did not land on the last tab");
        assertEquals(Components.onTheEventThread(() -> keys.numberOf(128)), "2048", "the last tab does not end at 2048");
        assertEquals((int) (Integer) MainWindow.part(ui, "keyboardNumber"), 16, "the window's page is not the last tab");

        goToPage(1);
    }

    /**
     * A page switch (here the + key) paints its keys once, numbers and colors together from one place: a pass for the
     * numbers and then one per key for the colors made switching pages lag.  Each pass is counted by the outermost parts
     * of the keys that asked to be repainted, as Swing paints each of those on its own.
     *
     * MUTATION: drop the `grid.repaint()` from `AccessoryKeyboard.showPage`, or call `repaintSwitches()` for
     * `paintSwitches()` in `switchKeyboard`, and this fails.
     */
    @Test
    public void testAPageSwitchPaintsTheKeysInOnePass() throws Exception
    {
        goToPage(1);

        AccessoryKeyboard keys = keys();
        showing(keys);
        Component grid = Components.onTheEventThread(() -> keys.number(1).getParent().getParent());
        List<Long> passes = new java.util.ArrayList<>();
        javax.swing.RepaintManager before = Components.onTheEventThread(() -> javax.swing.RepaintManager.currentManager(keys));

        try
        {
            Components.onTheEventThread(() ->
            {
                javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager()
                {
                    private final java.util.Set<Component> asked = new java.util.HashSet<>();

                    @Override
                    public void addDirtyRegion(javax.swing.JComponent c, int x, int y, int w, int h)
                    {
                        if (SwingUtilities.isDescendingFrom(c, grid)) this.asked.add(c);

                        super.addDirtyRegion(c, x, y, w, h);
                    }

                    @Override
                    public void paintDirtyRegions()
                    {
                        if (!this.asked.isEmpty()) passes.add(this.asked.stream().filter(c -> this.asked.stream()
                            .noneMatch(p -> p != c && SwingUtilities.isDescendingFrom(c, p))).count());

                        this.asked.clear();
                        super.paintDirtyRegions();
                    }
                });

                return null;
            });

            Keys.press(keyboard(), KeyEvent.VK_EQUALS);

            assertTrue(waitFor(() -> keys.getPage() == 2), "precondition: + did not bring the second tab forward");

            Components.settle();
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                javax.swing.RepaintManager.setCurrentManager(before);

                return null;
            });
        }

        goToPage(1);

        assertEquals(passes, java.util.Collections.singletonList(1L),
            "a page switch painted its keys in these passes, each from this many places");
    }

    /**
     * The range buttons and the keys under them start and end on the same pixels: the two rows' outer edges, and each
     * range button against the two key columns it sits over, at 100% and at 150% interface scale.
     *
     * MUTATION: `new GridLayout(2, PAGES / 2, GAP, GAP)` and `new GridLayout(ROWS, COLUMNS, KEY_GAP, KEY_GAP)` for the
     * two `Columns` layouts in `AccessoryKeyboard`'s constructor, and this fails (each row centers its own leftover
     * pixels, so the rows' edges are 5 pixels apart).
     */
    @Test
    public void testTheRangeButtonsLineUpWithTheKeys() throws Exception
    {
        int width = Components.onTheEventThread(() -> keys0().getPreferredSize().width);
        String was = System.getProperty("flatlaf.uiScale");

        try
        {
            for (String scale : new String[] {"1.0", "1.5"})
            {
                int allowed = scale.equals("1.0") ? 0 : 1;

                Components.onTheEventThread(() ->
                {
                    System.setProperty("flatlaf.uiScale", scale);
                    com.formdev.flatlaf.FlatLightLaf.setup();

                    return null;
                });

                AccessoryKeyboard built = Components.onTheEventThread(() ->
                {
                    AccessoryKeyboard k = new AccessoryKeyboard(NO_LISTENER, width);

                    k.setSize(k.getPreferredSize());
                    layOut(k);

                    return k;
                });

                int[] out = new int[2];

                Components.onTheEventThread(() ->
                {
                    java.awt.Rectangle first = edges(built, built.tab(1));
                    java.awt.Rectangle last = edges(built, built.tab(RANGE_BUTTONS_A_ROW));
                    java.awt.Rectangle key1 = edges(built, built.half(1, true).getParent().getParent());
                    java.awt.Rectangle key16 = edges(built, built.half(16, false).getParent().getParent());

                    out[0] = Math.max(Math.abs(first.x - key1.x), Math.abs(last.x + last.width - key16.x - key16.width));

                    for (int t = 1; t <= RANGE_BUTTONS_A_ROW; t++)
                    {
                        java.awt.Rectangle tab = edges(built, built.tab(t));
                        java.awt.Rectangle a = edges(built, built.half(2 * t - 1, true).getParent().getParent());
                        java.awt.Rectangle b = edges(built, built.half(2 * t, false).getParent().getParent());

                        out[1] = Math.max(out[1], Math.max(Math.abs(tab.x - a.x), Math.abs(tab.x + tab.width - b.x - b.width)));
                    }

                    return null;
                });

                assertTrue(out[0] <= allowed, "at " + scale + " the range buttons' row and the keys' grid have outer edges "
                    + out[0] + " pixels apart (at most " + allowed + ")");
                assertTrue(out[1] <= allowed, "at " + scale + " a range button's edges are " + out[1]
                    + " pixels from those of the two key columns under it (at most " + allowed + ")");
            }
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                if (was == null) System.clearProperty("flatlaf.uiScale");
                else System.setProperty("flatlaf.uiScale", was);

                com.formdev.flatlaf.FlatLightLaf.setup();

                return null;
            });
        }
    }

    /** A keyboard's listener that does nothing, for one built apart from the window. */
    private static final AccessoryKeyboard.Listener NO_LISTENER = new AccessoryKeyboard.Listener()
    {
        @Override
        public void pageChosen(int page)
        {
        }

        @Override
        public void clicked(int address, boolean red)
        {
        }
    };

    /**
     * A count stays inside its key's halves, the longest it can show included, on every key at 100% and at 150%
     * interface scale (FR-289).
     *
     * MUTATION: return `Integer.toString(count)` alone from `AccessoryKeyboard.countText`, and this fails.
     */
    @Test
    public void testEveryCountFitsItsKey() throws Exception
    {
        int width = Components.onTheEventThread(() -> keys0().getPreferredSize().width);
        String was = System.getProperty("flatlaf.uiScale");

        try
        {
            for (String scale : new String[] {"1.0", "1.5"})
            {
                List<String> cut = Components.onTheEventThread(() ->
                {
                    System.setProperty("flatlaf.uiScale", scale);
                    com.formdev.flatlaf.FlatLightLaf.setup();

                    AccessoryKeyboard k = new AccessoryKeyboard(NO_LISTENER, width);
                    List<String> out = new java.util.ArrayList<>();

                    k.setSize(k.getPreferredSize());
                    layOut(k);
                    k.showCounts(true);

                    for (int count : new int[] {99999, 999999, Integer.MAX_VALUE})
                    {
                        for (int i = 1; i <= AccessoryKeyboard.KEYS; i++)
                        {
                            k.setCount(i, count);

                            Component halves = k.half(i, true).getParent();
                            java.awt.FontMetrics fm = halves.getFontMetrics(AccessoryKeyboard.COUNT_FONT);
                            String text = k.countShown(i);

                            if (fm.stringWidth(text) + 4 > halves.getWidth() || fm.getAscent() + 1 > halves.getHeight())
                            {
                                out.add("key " + i + " shows " + text + " " + fm.stringWidth(text) + " wide in "
                                    + halves.getWidth() + "x" + halves.getHeight());
                            }
                        }
                    }

                    return out;
                });

                assertTrue(cut.isEmpty(), "at " + scale + " a count runs past its key: " + cut);
            }
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                if (was == null) System.clearProperty("flatlaf.uiScale");
                else System.setProperty("flatlaf.uiScale", was);

                com.formdev.flatlaf.FlatLightLaf.setup();

                return null;
            });
        }
    }

    /** Range buttons in the first row of the keyboard. */
    private static final int RANGE_BUTTONS_A_ROW = 8;

    /** A component's bounds in the keyboard's own coordinates. */
    private static java.awt.Rectangle edges(Component keyboard, Component c)
    {
        return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), keyboard);
    }

    private static void layOut(java.awt.Container c)
    {
        c.doLayout();

        for (Component child : c.getComponents())
        {
            if (child instanceof java.awt.Container) layOut((java.awt.Container) child);
        }
    }

    /**
     * Export Counts sits on the MM2/DCC row, at its right, and ends where the last key column ends (FR-178).
     *
     * MUTATION: add the button to the `protocol` panel beside DCC in `mountKeyboardPanel`, not at the row's east side,
     * and this fails.
     */
    @Test
    public void testExportCountsEndsTheProtocolRowUnderTheLastKey() throws Exception
    {
        AccessoryKeyboard keys = keys();
        JButton export = (JButton) MainWindow.part(ui, "exportActuationsButton");
        JRadioButton mm2 = (JRadioButton) MainWindow.part(ui, "MM2");
        java.awt.Container panel = (java.awt.Container) MainWindow.part(ui, "KeyboardPanel");

        int[] at = Components.onTheEventThread(() ->
        {
            Component lastKey = keys.half(AccessoryKeyboard.COLUMNS, false).getParent().getParent();
            java.awt.Rectangle button = SwingUtilities.convertRectangle(export.getParent(), export.getBounds(), panel);
            java.awt.Rectangle key = SwingUtilities.convertRectangle(lastKey.getParent(), lastKey.getBounds(), panel);
            java.awt.Rectangle radio = SwingUtilities.convertRectangle(mm2.getParent(), mm2.getBounds(), panel);

            return new int[] {button.x + button.width, key.x + key.width, button.y + button.height / 2, radio.y,
                radio.y + radio.height, button.width};
        });

        assertTrue(at[5] > 0, "precondition: the keyboard tab was never laid out");
        assertEquals(at[0], at[1], "Export Counts ends at x " + at[0] + ", the last key column at x " + at[1]);
        assertTrue(at[2] >= at[3] && at[2] <= at[4], "Export Counts is not on the MM2/DCC row: its middle is at y "
            + at[2] + ", MM2 from " + at[3] + " to " + at[4]);
        assertEquals(export.getFont().getStyle(), java.awt.Font.BOLD, "Export Counts is not bold, as buttons are");
        assertEquals(export.getFont().getSize(), 12, "Export Counts is not 12 point, as buttons are");
    }

    /**
     * Export Counts saves, where the operator chooses, a CSV with a row for each accessory: its name, the address on its
     * key, its protocol, its type and how many times the station has counted it switched (FR-178).
     *
     * MUTATION: write the stored address, `a.getAddress()`, for `a.getAddress() + 1` in
     * `exportAccessoryActuationsToCSV`, and this fails.
     */
    @Test
    public void testExportCountsSavesEachAccessorysCount() throws Exception
    {
        goToPage(1);
        chooseProtocol(false);

        int address = 9;
        MarklinAccessory acc = clickedAndCounted(address);

        java.io.File chosen = java.io.File.createTempFile("tc-actuations", ".csv");

        assertTrue(chosen.delete(), "precondition: the temporary file could not be cleared");

        String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAST_USED_FOLDER, null);

        try (Answering answering = Answering.start(message -> null).choosing(chosen))
        {
            JButton export = (JButton) MainWindow.part(ui, "exportActuationsButton");

            SwingUtilities.invokeLater(export::doClick);

            assertTrue(waitFor(() -> chosen.length() > 0), "Export Counts wrote nothing to the file chosen");

            Components.settle();
        }
        finally
        {
            if (folder == null) TrainControlUI.getPrefs().remove(TrainControlUI.LAST_USED_FOLDER);
            else TrainControlUI.getPrefs().put(TrainControlUI.LAST_USED_FOLDER, folder);
        }

        try
        {
            List<String> lines = java.nio.file.Files.readAllLines(chosen.toPath(), java.nio.charset.StandardCharsets.UTF_8);

            assertEquals(lines.get(0), "Name,Address,Protocol,Type,Actuations", "the file's header");

            String row = acc.getName() + "," + address + ",MM2," + Accessory.accessoryTypeToPrettyString(acc.getType())
                + "," + acc.getNumActuations();

            assertTrue(lines.contains(row), "no row " + row + " in what Export Counts saved: " + lines);
        }
        finally
        {
            chosen.delete();

            click(address, false);
        }
    }

    /**
     * A key's count is no tooltip (FR-289): pointed at, neither half nor the number says anything.
     *
     * MUTATION: give `AccessoryKeyboard.Half` a `getToolTipText(MouseEvent)` that returns its address, and this fails.
     */
    @Test
    public void testAKeyHasNoCountTooltip() throws Exception
    {
        goToPage(1);
        chooseProtocol(false);

        int address = 11;

        click(address, true);

        assertNotNull(model.getAccessoryByAddressIfPresent(address, Accessory.accessoryDecoderType.MM2),
            "precondition: the click made no accessory");

        AccessoryKeyboard keys = keys();

        try
        {
            List<String> said = Components.onTheEventThread(() ->
            {
                int key = keys.keyOf(address);
                List<String> out = new java.util.ArrayList<>();

                for (javax.swing.JComponent c : new javax.swing.JComponent[] {keys.half(key, true), keys.half(key, false),
                    keys.number(key)})
                {
                    String tip = c.getToolTipText(new MouseEvent(c, MouseEvent.MOUSE_MOVED, 0, 0, 2, 2, 0, false));

                    if (tip != null) out.add(tip);
                }

                return out;
            });

            assertTrue(said.isEmpty(), "pointed at, the key for " + address + " says " + said);
        }
        finally
        {
            click(address, false);
        }
    }

    /**
     * Show Counts, unticked by default, puts each key's actuation count on it: none while unticked; once ticked, the
     * stored count on every key of the tab (0 where there is no accessory yet), painted on the key, and the new count
     * as soon as the station echoes a press.  The choice is kept as a preference (FR-289).
     *
     * MUTATION: drop the `setCount` call from `TrainControlUI.paintKey`, and this fails.
     */
    @Test
    public void testShowCountsPutsEachKeysCountOnIt() throws Exception
    {
        goToPage(1);
        chooseProtocol(false);

        int address = 13;
        javax.swing.JCheckBox box = (javax.swing.JCheckBox) MainWindow.part(ui, "showCountsBox");
        AccessoryKeyboard keys = keys();

        assertFalse(box.isSelected(), "Show Counts is ticked before anyone ticked it");

        click(address, true);

        MarklinAccessory acc = (MarklinAccessory) model.getAccessoryByAddressIfPresent(address,
            Accessory.accessoryDecoderType.MM2);

        assertNotNull(acc, "precondition: the click made no accessory");

        int key = Components.onTheEventThread(() -> keys.keyOf(address));
        java.awt.image.BufferedImage unticked = paintedKey(keys, key);

        assertEquals(countsShown(keys), new java.util.HashMap<>(), "unticked, keys show counts");

        try
        {
            assertTrue(repaintedByPress(keys, box), "ticking Show Counts did not repaint the keys");
            Components.settle();

            assertTrue(TrainControlUI.getPrefs().getBoolean(Preference.KEYBOARD_COUNTS.key, false),
                "ticking Show Counts was not kept");

            Map<Integer, String> stored = new java.util.HashMap<>();

            for (int i = 1; i <= AccessoryKeyboard.KEYS; i++)
            {
                Accessory a = model.getAccessoryByAddressIfPresent(i, Accessory.accessoryDecoderType.MM2);

                stored.put(i, String.valueOf(a == null ? 0 : a.getNumActuations()));
            }

            assertEquals(countsShown(keys), stored, "ticked, the keys do not show the stored counts");
            assertFalse(java.util.Arrays.equals(pixels(unticked), pixels(paintedKey(keys, key))),
                "ticked, nothing new is painted on the key for " + address);

            echoed(acc);

            assertTrue(waitFor(() -> String.valueOf(acc.getNumActuations()).equals(countsShown(keys).get(key))),
                "after the station's echo the key shows " + countsShown(keys).get(key) + ", not " + acc.getNumActuations());

            assertTrue(repaintedByPress(keys, box), "unticking Show Counts did not repaint the keys");
            Components.settle();

            assertEquals(countsShown(keys), new java.util.HashMap<>(), "unticked again, keys still show counts");
        }
        finally
        {
            if (box.isSelected()) Components.press(box);

            TrainControlUI.getPrefs().remove(Preference.KEYBOARD_COUNTS.key);
            click(address, false);
        }
    }

    /** Presses the box on the event thread and tells whether the keyboard was asked to repaint, as a user's click does. */
    private static boolean repaintedByPress(AccessoryKeyboard keys, javax.swing.JCheckBox box) throws Exception
    {
        Components.settle();

        final boolean[] asked = new boolean[1];
        javax.swing.RepaintManager before = javax.swing.RepaintManager.currentManager(keys);

        try
        {
            return Components.onTheEventThread(() ->
            {
                javax.swing.RepaintManager.setCurrentManager(new javax.swing.RepaintManager()
                {
                    @Override
                    public void addDirtyRegion(javax.swing.JComponent c, int x, int y, int w, int h)
                    {
                        if (c == keys) asked[0] = true;

                        super.addDirtyRegion(c, x, y, w, h);
                    }
                });
                box.doClick();

                return asked[0];
            });
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                javax.swing.RepaintManager.setCurrentManager(before);

                return null;
            });
        }
    }

    /**
     * Reset Counts asks first, with No the default button (Enter must not wipe the counts): No keeps the counts; Yes sets each back to 0, on the keys and in what Export Counts saves
     * (FR-289).
     *
     * MUTATION: drop the question from `AccessoryCountsExport.reset`, resetting at once, and this fails; so does making
     * Yes the default button.
     */
    @Test
    public void testResetCountsAsksAndYesClears() throws Exception
    {
        goToPage(1);
        chooseProtocol(false);

        int address = 15;
        javax.swing.JCheckBox box = (javax.swing.JCheckBox) MainWindow.part(ui, "showCountsBox");
        JButton reset = (JButton) MainWindow.part(ui, "resetActuationsButton");
        AccessoryKeyboard keys = keys();

        MarklinAccessory acc = clickedAndCounted(address);
        int counted = acc.getNumActuations();
        int key = Components.onTheEventThread(() -> keys.keyOf(address));

        try
        {
            Components.press(box);
            Components.settle();

            String[] defaultButton = new String[1];

            try (Answering answering = Answering.start(asked -> Answering.press(I18n.t("ui.no")))
                .looking(d -> defaultButton[0] = d.getRootPane().getDefaultButton() == null ? null
                    : d.getRootPane().getDefaultButton().getText()))
            {
                SwingUtilities.invokeLater(reset::doClick);

                assertTrue(answering.awaitAsked(1, WAIT), "Reset Counts did not ask first");

                Components.settle();
            }

            assertEquals(defaultButton[0], I18n.t("ui.no"), "Enter in the Reset Counts question would not press No");
            assertEquals(acc.getNumActuations(), counted, "No still reset the count");

            try (Answering answering = Answering.start(asked -> Answering.press(I18n.t("ui.yes"))))
            {
                SwingUtilities.invokeLater(reset::doClick);

                assertTrue(answering.awaitAsked(1, WAIT), "Reset Counts did not ask the second time");

                Components.settle();
            }

            assertTrue(waitFor(() -> acc.getNumActuations() == 0), "Yes left the count at " + acc.getNumActuations());
            assertTrue(waitFor(() -> "0".equals(countsShown(keys).get(key))), "after Yes the key shows "
                + countsShown(keys).get(key));

            String row = acc.getName() + "," + address + ",MM2," + Accessory.accessoryTypeToPrettyString(acc.getType())
                + ",0";

            assertTrue(java.util.Arrays.asList(model.exportAccessoryActuationsToCSV().split("\n")).contains(row),
                "after Yes, Export Counts has no row " + row);
        }
        finally
        {
            if (box.isSelected()) Components.press(box);

            TrainControlUI.getPrefs().remove(Preference.KEYBOARD_COUNTS.key);
            click(address, false);
        }
    }

    /**
     * Export Counts and Reset Counts are as tall as the app's other buttons (`AutonomyOverlayToggle.BUTTON_HEIGHT`),
     * not stretched to the MM2/DCC row (OB-556).
     *
     * MUTATION: set `cell.fill = GridBagConstraints.VERTICAL` for the buttons in `mountKeyboardPanel`, and this fails.
     */
    @Test
    public void testTheCountButtonsAreAsTallAsTheAppsButtons() throws Exception
    {
        int standard = (Integer) Reflect.get(org.traincontrol.gui.autonomy.AutonomyOverlayToggle.class, null, "BUTTON_HEIGHT");
        JButton export = (JButton) MainWindow.part(ui, "exportActuationsButton");
        JButton reset = (JButton) MainWindow.part(ui, "resetActuationsButton");

        showing(export);

        int[] tall = Components.onTheEventThread(() -> new int[] {export.getHeight(), reset.getHeight()});

        assertEquals(tall[0], standard, "Export Counts' height");
        assertEquals(tall[1], standard, "Reset Counts' height");
    }

    /** The accessory a click on red makes at an address of the tab showing, once the station's echoes count it. */
    private static MarklinAccessory clickedAndCounted(int address) throws Exception
    {
        click(address, true);

        MarklinAccessory acc = (MarklinAccessory) model.getAccessoryByAddressIfPresent(address,
            Accessory.accessoryDecoderType.MM2);

        assertNotNull(acc, "precondition: the click made no accessory");
        echoed(acc);

        return acc;
    }

    /** The station's echoes of both positions, waited for: they are read on the station's own thread. */
    private static void echoed(MarklinAccessory acc)
    {
        int before = acc.getNumActuations();

        model.receiveMessage(support.Packets.accessoryEcho(acc, false));
        model.receiveMessage(support.Packets.accessoryEcho(acc, true));

        assertTrue(waitFor(() -> acc.getNumActuations() > before), "precondition: the echoes did not count");
    }

    /** Each key's count as shown, by key; keys showing none are left out. */
    private static Map<Integer, String> countsShown(AccessoryKeyboard keys)
    {
        return Components.onTheEventThread(() ->
        {
            Map<Integer, String> out = new java.util.HashMap<>();

            for (int i = 1; i <= AccessoryKeyboard.KEYS; i++)
            {
                if (keys.countShown(i) != null) out.put(i, keys.countShown(i));
            }

            return out;
        });
    }

    /** A key as it paints. */
    private static java.awt.image.BufferedImage paintedKey(AccessoryKeyboard keys, int key)
    {
        return Components.onTheEventThread(() ->
        {
            Component c = keys.half(key, true).getParent().getParent();
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(c.getWidth(), c.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_RGB);

            c.paint(image.getGraphics());

            return image;
        });
    }

    private static int[] pixels(java.awt.image.BufferedImage image)
    {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    /**
     * The lit half is a clear color and the other is very light gray; pointed at, the gray half shows a pale hint of its
     * own color.  Painted, since the look is the claim.
     *
     * MUTATION: swap the two hint colors in `AccessoryKeyboard.lookOf`, and this fails.
     */
    @Test
    public void testTheLitHalfIsColoredAndTheOtherIsLightGrayWithAHint() throws Exception
    {
        goToPage(1);
        click(9, true);

        assertTrue(waitFor(() -> lit(9, true)), "precondition: red is not lit");

        AccessoryKeyboard keys = keys();

        java.awt.Color lightGray = new java.awt.Color(0xF0F0F0);

        assertEquals(paintedColor(keys.half(9, true)), new java.awt.Color(0xFF6666), "the lit red half is not the mockup's red");
        assertEquals(paintedColor(keys.half(9, false)), lightGray, "the half not lit is not very light gray");

        support.Mouse.enter(keys.half(9, false));

        assertEquals(paintedColor(keys.half(9, false)), new java.awt.Color(0xC8EFC8),
            "pointing at the gray half shows no pale hint of green");

        support.Mouse.exit(keys.half(9, false));

        assertEquals(paintedColor(keys.half(9, false)), lightGray, "the hint stayed after the pointer left");

        click(9, false);

        assertTrue(waitFor(() -> lit(9, false)), "green is not lit");
        assertEquals(paintedColor(keys.half(9, false)), new java.awt.Color(0x58C858), "the lit green half is not the mockup's green");
        assertEquals(paintedColor(keys.half(9, true)), lightGray, "the red half stayed lit after green was clicked");

        support.Mouse.enter(keys.half(9, true));

        assertEquals(paintedColor(keys.half(9, true)), new java.awt.Color(0xFBCACA), "pointing at the gray half shows no pale hint of red");

        support.Mouse.exit(keys.half(9, true));
    }

    /** The color at the middle of a half as it paints. */
    private static java.awt.Color paintedColor(AbstractButton half) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            half.setSize(22, 26);

            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(22, 26, java.awt.image.BufferedImage.TYPE_INT_RGB);

            half.paint(image.getGraphics());

            return new java.awt.Color(image.getRGB(11, 13));
        });
    }

    /**
     * With the power off, a click asks first; Cancel leaves both halves as they were and sends nothing.
     *
     * MUTATION: let a Cancel through in `keyboardSwitchAllowed` (answer `0` for any), and this fails.
     */
    @Test
    public void testWithThePowerOffCancelLeavesTheAccessoryAlone() throws Exception
    {
        int address = powerOffOnTheFirstTab();

        boolean was = lit(address, true);
        boolean state = model.getAccessoryState(address, keyboardProtocol());

        int mark = wire.mark();

        try (Answering answering = Answering.start(asked -> Answering.press(I18n.t("ui.cancel"))))
        {
            click(address, !was);

            assertTrue(answering.awaitAsked(1, WAIT), "with the power off, the accessory key asked nothing");
            assertEquals(answering.asked().get(0), I18n.t("layout.ui.confirmAccessorySwitchPowerOff"),
                "the accessory key asked something else");
        }

        keySendingHasFinished();

        assertEquals(lit(address, true), was, "Cancel changed the red half");
        assertEquals(lit(address, false), !was, "Cancel changed the green half");
        assertEquals(model.getAccessoryState(address, keyboardProtocol()), state, "Cancel switched the accessory");

        assertTrue(wire.accessoryCommandsSince(mark, uidOf(address)).isEmpty(), "Cancel sent the accessory's command");
        assertTrue(wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_GO).isEmpty(), "Cancel turned the power on");
    }

    /**
     * With the power off, "Proceed" switches the accessory and leaves the power off.
     *
     * MUTATION: answer 1 as a refusal in `keyboardSwitchAllowed`, and this fails.
     */
    @Test
    public void testWithThePowerOffProceedSwitchesAndLeavesThePowerOff() throws Exception
    {
        int address = powerOffOnTheFirstTab();

        boolean was = lit(address, true);

        int mark = wire.mark();

        pressAnsweringWith(address, !was, I18n.t("layout.ui.optionProceed"));

        assertTrue(waitFor(() -> model.getAccessoryState(address, keyboardProtocol()) == !was),
            "Proceed did not switch the accessory");
        assertTrue(waitFor(() -> lastAccessory(mark, address) == (was ? 1 : 0)), "Proceed sent no command: " + wire.since(mark));
        assertTrue(wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_GO).isEmpty(), "Proceed turned the power on");
    }

    /**
     * With the power off, "Turn the power on and proceed" sends the power-on command, and the accessory's after it.
     *
     * MUTATION: take `this.model.go()` out of `keyboardKeyClicked`, and this fails.
     */
    @Test
    public void testWithThePowerOffTurningItOnComesFirst() throws Exception
    {
        int address = powerOffOnTheFirstTab();

        boolean was = lit(address, true);

        int mark = wire.mark();

        pressAnsweringWith(address, !was, I18n.t("layout.ui.optionTurnPowerOnAndProceed"));

        assertTrue(waitFor(() -> lastAccessory(mark, address) == (was ? 1 : 0)), "the accessory's command was not sent");

        List<Sent> sent = wire.sentSince(mark);

        int go = -1;
        int switched = -1;

        for (int i = 0; i < sent.size(); i++)
        {
            Sent s = sent.get(i);

            if (go < 0 && s.command == CS2Message.CMD_SYSTEM && s.fifth() == CS2Message.CMD_SYSSUB_GO) go = i;

            if (switched < 0 && s.command == CS2Message.CMD_ACC_SWITCH && s.uid() == uidOf(address)) switched = i;
        }

        assertTrue(go >= 0, "the power was not turned on: " + sent);
        assertTrue(go < switched, "the accessory was sent before the power came on: " + sent);
    }

    /**
     * What an action sends to one accessory, as the station would be sent it, read at `exec`: the log collapses a line
     * repeated twice running, so it cannot count a re-fire.  Waits for the first command, then a moment for any more.
     */
    private static List<Integer> sentWhile(int address, ThrowingRunnable action) throws Exception
    {
        final List<CS2Message> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        model.setSentMessageObserver(seen::add);

        try
        {
            action.run();

            waitFor(() -> !support.AccessoryCommands.positionsTo(seen, uidOf(address)).isEmpty());

            keySendingHasFinished();
        }
        finally
        {
            model.setSentMessageObserver(null);
        }

        return support.AccessoryCommands.positionsTo(seen, uidOf(address));
    }

    private interface ThrowingRunnable
    {
        void run() throws Exception;
    }

    /** Lets the event thread finish, then waits for the thread a key click hands its command to. */
    private static void keySendingHasFinished()
    {
        Components.settle();

        assertTrue(Components.waitForThreadsNamed(((String) ProgramConstants.get(TrainControlUI.class, "KEYBOARD_SWITCH_THREAD")), WAIT),
            "the key's sending thread did not finish");
    }

    /** A click on a half of the key for an address on the tab showing, as the operator's click does. */
    private static void click(int address, boolean red) throws Exception
    {
        AccessoryKeyboard keys = keys();
        int key = Components.onTheEventThread(() -> keys.keyOf(address));

        assertTrue(key > 0, "address " + address + " is not on the tab showing");

        Components.press(keys.half(key, red));
        Components.settle();
    }

    /** A real click on the number of the key for an address on the tab showing. */
    private static void clickNumber(int address) throws Exception
    {
        AccessoryKeyboard keys = keys();
        int key = Components.onTheEventThread(() -> keys.keyOf(address));

        assertTrue(key > 0, "address " + address + " is not on the tab showing");

        support.Mouse.click(keys.number(key));
        Components.settle();
    }

    /** Whether the red or the green half of an address's key is the lit one. */
    private static boolean lit(int address, boolean red)
    {
        AccessoryKeyboard keys = keys0();

        return Components.onTheEventThread(() -> keys.isLit(keys.keyOf(address), red));
    }

    private static void goToPage(int page) throws Exception
    {
        AccessoryKeyboard keys = keys();

        Components.press(keys.tab(page));

        assertTrue(waitFor(() -> keys.getPage() == page), "tab " + page + " did not come forward");

        Components.settle();
    }

    private static void chooseProtocol(boolean dcc) throws Exception
    {
        Components.press((AbstractButton) MainWindow.part(ui, dcc ? "DCC" : "MM2"));
        Components.settle();
    }

    private static AccessoryKeyboard keys() throws Exception
    {
        return (AccessoryKeyboard) MainWindow.part(ui, "keyboardKeys");
    }

    private static AccessoryKeyboard keys0()
    {
        return (AccessoryKeyboard) field0("keyboardKeys");
    }

    /** The key clicked and the question it asks answered by pressing the named option; fails when nothing is asked. */
    private static void pressAnsweringWith(int address, boolean red, String option) throws Exception
    {
        try (Answering answering = Answering.start(asked -> Answering.press(option)))
        {
            click(address, red);

            assertTrue(answering.awaitAsked(1, WAIT), "with the power off, the accessory key asked nothing");
        }
    }

    /** The power off, as the railway reports it, the first tab showing; answers an address on it. */
    private static int powerOffOnTheFirstTab() throws Exception
    {
        goToPage(1);

        fromTheRailway(CS2Message.CMD_SYSSUB_STOP);

        assertTrue(waitFor(() -> !model.getPowerState()), "precondition: the railway's power-off was not heard");

        Components.settle();

        return 1;
    }

    /** A system packet as a Central Station sends one back, read as every packet from it is. */
    private static void fromTheRailway(int subCommand)
    {
        CS2Message command = new CS2Message(CS2Message.CMD_SYSTEM, new byte[] {0, 0, 0, 0, (byte) subCommand});

        model.receiveMessage(new CS2Message(command.getCommand(), command.getHash(), true, command.getData()));
    }

    /** The accessory keyboard's protocol, as its radio buttons show it. */
    private static Accessory.accessoryDecoderType keyboardProtocol()
    {
        JRadioButton dcc = (JRadioButton) field0("DCC");
        JRadioButton mm2 = (JRadioButton) field0("MM2");

        return Accessory.stringToAccessoryDecoderType(dcc.isSelected() ? dcc.getText() : mm2.getText());
    }

    private static int uidOf(int address)
    {
        return MarklinAccessory.UIDfromAddress(address - 1, keyboardProtocol());
    }

    /** The last position sent to an accessory since a mark: 0 turned, 1 straight, -1 none. */
    private static int lastAccessory(int mark, int address)
    {
        List<Sent> sent = wire.accessoryCommandsSince(mark, uidOf(address));

        return sent.isEmpty() ? -1 : sent.get(sent.size() - 1).fifth();
    }

    private static int lastDirection(int mark, MarklinLocomotive loc)
    {
        List<Sent> sent = wire.directionCommandsSince(mark, loc.getIntUID());

        return sent.isEmpty() ? -1 : sent.get(sent.size() - 1).fifth();
    }

    private static int lastSpeed(int mark, MarklinLocomotive loc)
    {
        List<Sent> sent = wire.speedCommandsSince(mark, loc.getIntUID());

        return sent.isEmpty() ? -1 : sent.get(sent.size() - 1).speed();
    }

    /** The last state sent for one function since a mark: 1 on, 0 off, -1 none. */
    private static int lastFunction(int mark, MarklinLocomotive loc, int fn)
    {
        int last = -1;

        for (Sent s : wire.functionCommandsSince(mark, loc.getIntUID()))
        {
            if (s.fifth() == fn) last = s.sixth();
        }

        return last;
    }

    /** How many stop commands one train has been sent since a mark. */
    private static int stopsTo(int mark, MarklinLocomotive loc)
    {
        int count = 0;

        for (Sent s : wire.systemCommandsSince(mark, CS2Message.CMD_SYSSUB_TRAINSTOP))
        {
            if (s.uid() == loc.getIntUID()) count++;
        }

        return count;
    }

    /**
     * The keyboard tab's tables: F0 to F31 are functions 0 to 31 both ways; each letter's key code, slider (both ways)
     * and label are its own; and the keys lie in QWERTY order, the order `keyButtons` walks.
     *
     * MUTATION: swap Y and Z in the TrainControlUI constructor's QWERTY order, and the keys and labels lie out of order.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testEveryLetterAndFunctionKeepsItsOwnButtonsSliderAndLabel() throws Exception
    {
        Map<JToggleButton, Integer> functions = (Map<JToggleButton, Integer>) MainWindow.part(ui, "functionMapping");
        Map<Integer, JToggleButton> numbers = (Map<Integer, JToggleButton>) MainWindow.part(ui, "rFunctionMapping");

        assertEquals(functions.size(), 32, "the function buttons");
        assertEquals(numbers.size(), 32, "the function numbers");

        for (int i = 0; i < 32; i++)
        {
            assertEquals(functions.get(MainWindow.<Object>part(ui, "F" + i)), Integer.valueOf(i), "F" + i + "'s number");
            assertTrue(numbers.get(i) == MainWindow.part(ui, "F" + i), "function " + i + "'s button");
        }

        Map<JButton, JSlider> sliders = (Map<JButton, JSlider>) MainWindow.part(ui, "sliderMapping");
        Map<JSlider, JButton> keysOf = (Map<JSlider, JButton>) MainWindow.part(ui, "rSliderMapping");
        Map<JButton, ?> labels = (Map<JButton, ?>) MainWindow.part(ui, "labelMapping");

        assertEquals(letters().size(), 26, "the key codes");
        assertEquals(sliders.size(), 26, "the sliders");
        assertEquals(keysOf.size(), 26, "the sliders' keys");
        assertEquals(labels.size(), 26, "the labels");

        for (char c = 'A'; c <= 'Z'; c++)
        {
            Object button = MainWindow.part(ui, c + "Button");

            assertTrue(letters().get(KeyEvent.VK_A + c - 'A') == button, c + "'s key code");
            assertTrue(sliders.get(button) == MainWindow.part(ui, c + "Slider"), c + "'s slider");
            assertTrue(keysOf.get(MainWindow.<Object>part(ui, c + "Slider")) == button, c + "'s slider's key");
            assertTrue(labels.get(button) == MainWindow.part(ui, c + "Label"), c + "'s label");
        }

        StringBuilder order = new StringBuilder();

        for (JButton key : ui.keyButtons()) order.append((char) ('A' + indexOf(key)));

        assertEquals(order.toString(), "QWERTYUIOPASDFGHJKLZXCVBNM", "the keys' order on the keyboard");
    }

    /** The letter, 0 for A, whose button `key` is. */
    private static int indexOf(JButton key) throws Exception
    {
        for (char c = 'A'; c <= 'Z'; c++)
        {
            if (MainWindow.<Object>part(ui, c + "Button") == key) return c - 'A';
        }

        return -1;
    }

    /** The tabbed pane that holds the keyboard, where the window's key map listens. */
    private static Component keyboard()
    {
        return (Component) field0("KeyboardTab");
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, JButton> letters() throws Exception
    {
        return (Map<Integer, JButton>) MainWindow.part(ui, "buttonMapping");
    }

    @SuppressWarnings("unchecked")
    private static JSlider sliderOf(int key) throws Exception
    {
        return ((Map<JButton, JSlider>) MainWindow.part(ui, "sliderMapping")).get(letters().get(key));
    }

    /** Puts a locomotive on a letter of the page showing, as the selector does once the letter is chosen. */
    private static void put(int key, Locomotive loc) throws Exception
    {
        JButton button = letters().get(key);

        Keys.press(keyboard(), key);

        assertTrue(waitFor(() -> field0("currentButton") == button), "precondition: the letter did not choose its key");

        Components.onTheEventThread(() ->
        {
            if (ui.getButtonLocomotive(button) != loc) ui.mapLocToCurrentButton(loc.getName());

            return null;
        });

        assertTrue(waitFor(() -> ui.getButtonLocomotive(button) == loc), "precondition: the locomotive is not on its key");
    }

    /** Shows the train on a letter, by pressing the letter. */
    private static void show(int key, Locomotive loc) throws Exception
    {
        Keys.press(keyboard(), key);

        assertTrue(waitFor(() -> ui.getActiveLoc() == loc), "precondition: pressing the letter did not show its train");

        Components.settle();
    }

    private static Object field0(String name)
    {
        try
        {
            return MainWindow.<Object>part(ui, name);
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static boolean waitFor(BooleanSupplier condition)
    {
        return Components.waitFor(condition, WAIT);
    }

    /** Brings the tabs holding a component forward and waits until it is on screen with a size. */
    private static void showing(Component c)
    {
        Components.select(c);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> c.isShowing() && c.getWidth() > 0), WAIT),
            "precondition: " + c.getName() + " never came on screen");
    }

    /**
     * Drags a slider's thumb to a value with the left button, as a hand does: pressed on the thumb, dragged, let go.
     * The slider's own look and feel moves the value; the program's listener hears the release.
     */
    private static void drag(final JSlider slider, final int toValue) throws Exception
    {
        showing(slider);

        Components.onTheEventThread(() ->
        {
            BasicSliderUI look = (BasicSliderUI) slider.getUI();

            java.awt.Rectangle thumb = (java.awt.Rectangle) Reflect.get(BasicSliderUI.class, look, "thumbRect");

            boolean across = slider.getOrientation() == JSlider.HORIZONTAL;

            int fromX = thumb.x + thumb.width / 2;
            int fromY = thumb.y + thumb.height / 2;

            // Protected in BasicSliderUI: where the look and feel itself puts a value
            java.lang.reflect.Method at =
                Reflect.method(BasicSliderUI.class, across ? "xPositionForValue" : "yPositionForValue", int.class);

            int toX = across ? (Integer) at.invoke(look, toValue) : fromX;
            int toY = across ? fromY : (Integer) at.invoke(look, toValue);

            long now = System.currentTimeMillis();

            slider.dispatchEvent(new MouseEvent(slider, MouseEvent.MOUSE_PRESSED, now, InputEvent.BUTTON1_DOWN_MASK,
                fromX, fromY, 1, false, MouseEvent.BUTTON1));
            slider.dispatchEvent(new MouseEvent(slider, MouseEvent.MOUSE_DRAGGED, now + 20, InputEvent.BUTTON1_DOWN_MASK,
                (fromX + toX) / 2, (fromY + toY) / 2, 0, false, MouseEvent.NOBUTTON));
            slider.dispatchEvent(new MouseEvent(slider, MouseEvent.MOUSE_DRAGGED, now + 40, InputEvent.BUTTON1_DOWN_MASK,
                toX, toY, 0, false, MouseEvent.NOBUTTON));
            slider.dispatchEvent(new MouseEvent(slider, MouseEvent.MOUSE_RELEASED, now + 60, 0,
                toX, toY, 1, false, MouseEvent.BUTTON1));

            return null;
        });

        Components.settle();
    }

    /**
     * The second click of a right-button double click: what the program's handlers read.  The presses and releases
     * around it are left out, because on a key's slider each release sets the speed again, on a thread of its own.
     */
    private static void doubleRightClick(final Component on)
    {
        Components.onTheEventThread(() ->
        {
            on.dispatchEvent(new MouseEvent(on, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0,
                on.getWidth() / 2, on.getHeight() / 2, 2, false, MouseEvent.BUTTON3));

            return null;
        });

        Components.settle();
    }
}
