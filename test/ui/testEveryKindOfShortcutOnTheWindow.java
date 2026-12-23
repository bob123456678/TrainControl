package ui;

import support.MainWindow;
import support.ProgramConstants;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JTabbedPane;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import support.Answering;
import support.Components;
import support.Keys;
import support.OwnClipboard;
import support.Reflect;

/**
 * One representative of every family of main-window shortcut, pressed as a real key on the window, asserting what the
 * train, the button or the tab now is (OB-331).  Black box: it names no row, so it runs unchanged on the if/else
 * chain the table replaced and must pass on both.
 *
 * Shortcuts that open a dialog (Control+A, D, F, L, N, R) or write a preference (Control+M) are not pressed here.
 */
public class testEveryKindOfShortcutOnTheWindow
{
    private static final int ALT = InputEvent.ALT_DOWN_MASK;
    private static final int CTRL = InputEvent.CTRL_DOWN_MASK;
    private static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;

    private static final String ONE = "C8 shortcut one";
    private static final String TWO = "C8 shortcut two";
    private static final String DOOMED = "C8 shortcut doomed";

    private static MarklinLocomotive one;
    private static MarklinLocomotive two;

    private static TrainControlUI ui;
    private static MarklinControlStation model;
    private static support.LayoutSandbox sandbox;

    private static final long WAIT = 5000;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("a keyboard needs a window");

        OwnClipboard.take();

        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedWithWindowInDebug();

        one = model.newMFXLocomotive(ONE, 3151);
        two = model.newMFXLocomotive(TWO, 3152);

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");

        Components.settle();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (ui != null)
            {
                Components.onTheEventThread(() ->
                {
                    Reflect.call(TrainControlUI.class, ui, "stopDrivingTrainsFromTheWholeWindow");
                    ui.dispose();

                    return null;
                });
            }

            if (model != null) model.stop();
        }
        finally
        {
            if (sandbox != null) sandbox.close();

            OwnClipboard.giveBack();
        }
    }

    /** First page and keyboard, the two trains on A and S, D empty, all standing with functions off, A showing. */
    @BeforeMethod
    public void standStill() throws Exception
    {
        ui.diagramLocGestures().setHoveredDiagramTile(null, -1, -1);

        ui.clearCopyTarget();

        Keys.press(keyboard(), KeyEvent.VK_COMMA, ALT);
        Keys.press(keyboard(), KeyEvent.VK_MINUS, CTRL);

        tabs().setSelectedIndex(0);

        put(KeyEvent.VK_D, null);
        put(KeyEvent.VK_S, two);
        put(KeyEvent.VK_A, one);

        for (MarklinLocomotive loc : new MarklinLocomotive[] {one, two})
        {
            loc.setSpeed(0);
            loc.setDirection(Locomotive.locDirection.DIR_FORWARD);
            loc.functionsOff();
        }

        Components.settle();
    }

    /**
     * Alt+O switches the shown train's functions off and leaves the other train's on.  The other Alt letters are
     * `testMappingPagesAndLocomotiveDoors`' and `testDrivingFromTheKeyboard`'s.
     *
     * MUTATION: in the row "functions off", `key.ui.getModel().allFunctionsOff()`, and this fails.
     */
    @Test
    public void testAltLetters() throws Exception
    {
        one.setF(3, true);
        two.setF(3, true);

        Keys.press(keyboard(), KeyEvent.VK_O, ALT);

        assertTrue(waitFor(() -> !one.getF(3)), "Alt+O left the shown train's function on");
        assertTrue(two.getF(3), "Alt+O reached the other train");
    }

    /**
     * Alt+V on a train with no saved speed preset does nothing: the speed stays where it was.
     *
     * MUTATION: in `LocomotiveButtonContextMenu.hasSpeedPreset`, drop the `> 0`, and Alt+V sets the speed to 0.
     */
    @Test
    public void testAltVDoesNothingWithoutAPreset() throws Exception
    {
        one.setPreferredSpeed(0);
        one.setSpeed(30);

        Keys.press(keyboard(), KeyEvent.VK_V, ALT);

        // The apply runs on its own thread, so a bounded wait for a change that must not come
        assertFalse(Components.waitFor(() -> one.getSpeed() != 30, 1000),
            "Alt+V set the speed of a train with no saved preset to " + one.getSpeed());
    }

    /**
     * Control letters: Control+C and Control+V copy a train to another button, Control+X cuts one off its button, and
     * Control+S swaps.  Control+V with nothing copied changes nothing.
     *
     * MUTATION: in the row "paste onto the button", `doPaste(key.ui.currentButton, false, true)`, and this fails at the
     * copy's source.
     */
    @Test
    public void testControlLetters() throws Exception
    {
        JButton before = currentButton();

        Keys.press(keyboard(), KeyEvent.VK_V, CTRL);

        assertSame(settled(), before, "Control+V with nothing copied moved to another button");

        Keys.press(keyboard(), KeyEvent.VK_C, CTRL);
        Keys.press(keyboard(), KeyEvent.VK_D);
        Keys.press(keyboard(), KeyEvent.VK_V, CTRL);

        assertSame(locOn(KeyEvent.VK_D), one, "Control+C then Control+V did not put the train on D");
        assertSame(locOn(KeyEvent.VK_A), one, "the copy took the train off A");

        Keys.press(keyboard(), KeyEvent.VK_X, CTRL);

        assertNull(locOn(KeyEvent.VK_D), "Control+X left the train on D");

        Keys.press(keyboard(), KeyEvent.VK_A);
        Keys.press(keyboard(), KeyEvent.VK_C, CTRL);
        Keys.press(keyboard(), KeyEvent.VK_S);
        Keys.press(keyboard(), KeyEvent.VK_S, CTRL);

        assertSame(locOn(KeyEvent.VK_S), one, "Control+S did not bring the copied train to S");
        assertSame(locOn(KeyEvent.VK_A), two, "Control+S did not send S's train to A");
    }

    /**
     * Control+B moves the copied train onto the shown button and clears the button it came from, as the key menu's Move
     * item does (OB-410); with nothing copied it changes nothing.
     *
     * MUTATION: `doPaste(key.ui.currentButton, false, false)` in the row "move onto the button", and this fails at A; drop
     * the row, and it fails at D.
     */
    @Test
    public void testControlBMovesTheCopiedTrain() throws Exception
    {
        Keys.press(keyboard(), KeyEvent.VK_D);
        Keys.press(keyboard(), KeyEvent.VK_B, CTRL);

        assertNull(locOn(KeyEvent.VK_D), "Control+B with nothing copied put a train on D");

        movedWithControlB(KeyEvent.VK_A, KeyEvent.VK_D, one);
        movedWithControlB(KeyEvent.VK_S, KeyEvent.VK_A, two);
    }

    /** Copies the train on one key, goes to another and presses Control+B: the train is there and not where it was. */
    private void movedWithControlB(int from, int to, MarklinLocomotive train) throws Exception
    {
        Keys.press(keyboard(), from);
        Keys.press(keyboard(), KeyEvent.VK_C, CTRL);
        Keys.press(keyboard(), to);
        Keys.press(keyboard(), KeyEvent.VK_B, CTRL);

        assertSame(locOn(to), train, "Control+B did not move the train to its new key");
        assertNull(locOn(from), "Control+B left the train on the key it came from");
        assertFalse(ui.hasCopyTarget(), "Control+B left the train copied");
    }

    /**
     * Delete clears the button and leaves the locomotive; Control+Delete is `testMappingPagesAndLocomotiveDoors`'.
     *
     * MUTATION: make "delete the locomotive" `Held.ANY.on(KeyEvent.VK_DELETE)`, and this fails.
     */
    @Test
    public void testDeleteWithAndWithoutControl() throws Exception
    {
        MarklinLocomotive doomed = model.newMFXLocomotive(DOOMED, 3153);

        try (Answering yes = Answering.start(question -> Answering.pressAt(0)))
        {
            put(KeyEvent.VK_D, doomed);

            Keys.press(keyboard(), KeyEvent.VK_DELETE);

            assertNull(locOn(KeyEvent.VK_D), "Delete left the train on its button");
            assertNotNull(model.getLocByName(DOOMED), "Delete deleted the locomotive");
        }
        finally
        {
            if (model.getLocByName(DOOMED) != null) model.deleteLoc(DOOMED);
        }
    }

    /**
     * A bare letter shows its button, on each keyboard layout; Shift and Alt do not stop it, Control does.
     *
     * MUTATION: in "show a letter's button", `Held.ANY`, and this fails at Control+J; `Held.NEITHER`, and it fails at
     * Alt+B.
     */
    @Test
    public void testBareLettersReachTheirButtons() throws Exception
    {
        Keys.press(keyboard(), KeyEvent.VK_S);

        assertSame(settled(), letter(KeyEvent.VK_S), "S did not show its button");
        assertSame(ui.getActiveLoc(), two, "S did not show its train");

        Keys.press(keyboard(), KeyEvent.VK_A, SHIFT);

        assertSame(settled(), letter(KeyEvent.VK_A), "Shift+A did not show A's button");

        Keys.press(keyboard(), KeyEvent.VK_B, ALT);

        assertSame(settled(), letter(KeyEvent.VK_B), "Alt+B did not show B's button");

        Keys.press(keyboard(), KeyEvent.VK_A);

        JButton before = settled();

        Keys.press(keyboard(), KeyEvent.VK_J, CTRL);

        assertSame(settled(), before, "Control+J chose a button");

        String[] layouts = {((String) ProgramConstants.get(TrainControlUI.class, "KEYBOARD_QWERTZ")), ((String) ProgramConstants.get(TrainControlUI.class, "KEYBOARD_AZERTY")), ((String) ProgramConstants.get(TrainControlUI.class, "KEYBOARD_QWERTY"))};

        JButton buttonZ = MainWindow.part(ui, "ZButton");
        JButton buttonY = MainWindow.part(ui, "YButton");
        JButton buttonW = MainWindow.part(ui, "WButton");

        JButton[] onZ = {buttonY, buttonW, buttonZ};

        try
        {
            for (int at = 0; at < layouts.length; at++)
            {
                applyLayout(layouts[at]);

                assertEquals(letters().size(), 26, layouts[at] + " does not map the 26 letters this class's exhaustive"
                    + " sibling assumes");

                for (int key = KeyEvent.VK_A; key <= KeyEvent.VK_Z; key++)
                {
                    assertNotNull(letter(key), layouts[at] + " has no button for key " + key);
                }

                Keys.press(keyboard(), KeyEvent.VK_Z);

                assertSame(settled(), onZ[at], "Z did not show the button " + layouts[at] + " gives it");
            }
        }
        finally
        {
            Method selected = Reflect.method(TrainControlUI.class, "getSelectedKeyboardType");

            int chosen = Components.onTheEventThread(() -> (Integer) selected.invoke(ui));

            applyLayout(((String[]) ProgramConstants.get(TrainControlUI.class, "KEYBOARD_TYPES"))[Math.max(chosen, 0)]);
        }
    }

    /**
     * A plain Left and Right turn the train, and Alt with them turns the locomotive page instead.  The speed steps and
     * Control's forced directions are `testDrivingFromTheKeyboard`'s.
     *
     * MUTATION: make "turn left" `Held.ANY.on(KeyEvent.VK_LEFT)`, and this fails at Alt+Left.
     */
    @Test
    public void testArrowsWithEachModifier() throws Exception
    {
        Keys.press(keyboard(), KeyEvent.VK_LEFT);

        assertTrue(waitFor(() -> !one.goingForward()), "a plain Left did not turn the train");

        Keys.press(keyboard(), KeyEvent.VK_RIGHT);

        assertTrue(waitFor(one::goingForward), "a plain Right did not turn the train back");

        pressUntil(ui::getLocMappingNumber, new int[][] {{KeyEvent.VK_RIGHT, ALT, 2}, {KeyEvent.VK_LEFT, ALT, 1}});

        assertTrue(one.goingForward(), "Alt+Right or Alt+Left also turned the train");
    }

    /**
     * Each digit sets its exact speed, and a digit with Alt is a function, not a speed.  Space is
     * `testDrivingFromTheKeyboard`'s.
     *
     * MUTATION: swap two names in `SPEED_BUTTONS`, and this fails.
     */
    @Test
    public void testSpaceAndDigits() throws Exception
    {
        int[] speeds = {100, 0, 11, 22, 33, 44, 55, 66, 77, 88};

        for (int digit = 9; digit >= 0; digit--)
        {
            int expected = speeds[digit];

            Keys.press(keyboard(), KeyEvent.VK_0 + digit);

            assertTrue(waitFor(() -> one.getSpeed() == expected), digit + " took the speed to " + one.getSpeed());
        }

        Keys.press(keyboard(), KeyEvent.VK_5, ALT);

        assertTrue(waitFor(() -> one.getF(5)), "Alt+5 did not switch f5");
        assertEquals(one.getSpeed(), speeds[0], "Alt+5 also set a speed");
    }

    /**
     * Plus and minus turn the keyboard, by four with Control; on the layout tab they turn the diagram page and, at the
     * first page, minus does nothing at all and still takes the key.
     *
     * MUTATION: in the row "previous keyboard or layout page", `+ 4` for `- 4`, and this fails.
     */
    @Test
    public void testMinusAndPlus() throws Exception
    {
        pressUntil(testEveryKindOfShortcutOnTheWindow::keyboardNumber, new int[][] {{KeyEvent.VK_EQUALS, 0, 2},
            {KeyEvent.VK_MINUS, 0, 1}, {KeyEvent.VK_CLOSE_BRACKET, CTRL, 5}, {KeyEvent.VK_OPEN_BRACKET, CTRL, 1},
            {KeyEvent.VK_EQUALS, 0, 2}});

        javax.swing.JComboBox<?> pages = MainWindow.part(ui, "LayoutList");

        Components.onTheEventThread(() ->
        {
            tabs().setEnabledAt(1, true);
            tabs().setSelectedIndex(1);

            if (pages.getItemCount() > 0) pages.setSelectedIndex(0);

            return null;
        });

        int page = pages.getSelectedIndex();

        Keys.press(keyboard(), KeyEvent.VK_MINUS);

        Components.settle();

        assertEquals(pages.getSelectedIndex(), page, "- at the first diagram page moved the page");
        assertEquals(keyboardNumber(), 2, "- on the layout tab fell through to the keyboard");
    }

    /**
     * Every way to a function: the number pad, F-keys with anything held, the back quote, and digits with Alt, Control
     * or both.  Each switches its own function and no other.
     *
     * MUTATION: make the function rows' `Held.ANY` `Held.NEITHER`, and this fails at Control+Alt+Shift+F3; `switchF(fn +
     * 1)`, and it fails at the first.
     */
    @Test
    public void testNumpadFKeysAndModifiedDigits() throws Exception
    {
        int[][] presses = {{KeyEvent.VK_NUMPAD5, 0, 5}, {KeyEvent.VK_NUMPAD1, CTRL, 11}, {KeyEvent.VK_NUMPAD2, CTRL | ALT, 22},
            {KeyEvent.VK_F3, 0, 3}, {KeyEvent.VK_F3, CTRL | ALT | SHIFT, 3}, {KeyEvent.VK_F13, SHIFT, 13},
            {KeyEvent.VK_F24, CTRL, 24}, {KeyEvent.VK_BACK_QUOTE, ALT, 0}, {KeyEvent.VK_4, ALT, 4},
            {KeyEvent.VK_1, CTRL, 11}, {KeyEvent.VK_1, CTRL | ALT, 21}, {KeyEvent.VK_9, CTRL | ALT, 29}};

        for (int[] press : presses)
        {
            one.functionsOff();

            assertTrue(waitFor(() -> !one.getF(press[2])), "precondition: f" + press[2] + " stayed on");

            Keys.press(keyboard(), press[0], press[1]);

            assertTrue(waitFor(() -> one.getF(press[2])), KeyEvent.getKeyText(press[0]) + " with " + press[1]
                + " did not switch f" + press[2]);

            for (int fn = 0; fn < 30; fn++)
            {
                assertEquals(one.getF(fn), fn == press[2], KeyEvent.getKeyText(press[0]) + " with " + press[1]
                    + " left f" + fn + " wrong");
            }
        }
    }

    /**
     * Caps Lock and Backspace bring the next keyboard tab forward, with Alt the one before; slash and less-than cycle
     * the function tabs.
     *
     * MUTATION: in "next keyboard tab", `+ 2`; make "next function tab" `Held.NEITHER`.  Each fails.
     */
    @Test
    public void testTabKeys() throws Exception
    {
        JTabbedPane tabs = tabs();

        for (int key : new int[] {KeyEvent.VK_BACK_SPACE, KeyEvent.VK_CAPS_LOCK})
        {
            int next = nextEnabled(tabs);

            Keys.press(keyboard(), key);

            assertEquals(tabs.getSelectedIndex(), next, KeyEvent.getKeyText(key) + " did not bring the next tab");

            Keys.press(keyboard(), key, ALT);

            assertEquals(tabs.getSelectedIndex(), 0, "Alt+" + KeyEvent.getKeyText(key) + " did not bring the tab before");
        }

        JTabbedPane functions = MainWindow.part(ui, "FunctionTabs");

        int count = functions.getComponentCount();

        for (int key : new int[] {KeyEvent.VK_SLASH, KeyEvent.VK_LESS})
        {
            int was = functions.getSelectedIndex();

            Keys.press(keyboard(), key, ALT);

            assertEquals(functions.getSelectedIndex(), (was + 1) % count, KeyEvent.getKeyText(key)
                + " did not cycle the function tabs");
        }
    }

    /**
     * A key no row takes does nothing, with or without a modifier.
     *
     * MUTATION: a row taking `VK_PAUSE` and switching a function, and this fails.
     */
    @Test
    public void testAKeyNoRowTakesDoesNothing() throws Exception
    {
        one.setSpeed(33);

        List<Object> before = everything();

        for (int modifiers : new int[] {0, ALT, CTRL, SHIFT, ALT | CTRL})
        {
            Keys.press(keyboard(), KeyEvent.VK_PAUSE, modifiers);

            assertEquals(everything(), before, "Pause with " + modifiers + " changed something");
        }
    }

    /**
     * With the pointer on the diagram and autonomy loaded, the gesture takes Delete before the table; off the diagram,
     * the same key clears the button.
     *
     * MUTATION: take the `locomotiveGestureOnDiagram` line out of `LocControlPanelKeyPressed`, and this fails.
     */
    @Test
    public void testTheDiagramGestureTakesTheKeyFirst() throws Exception
    {
        model.parseAuto("{\"points\": [], \"edges\": [], \"minDelay\": 0, \"maxDelay\": 0, \"defaultLocSpeed\": 30}");

        assertTrue(model.hasAutoLayout(), "precondition: no autonomy layout loaded");

        ui.diagramLocGestures().setHoveredDiagramTile("no such page", 0, 0);

        Keys.press(keyboard(), KeyEvent.VK_DELETE);

        assertSame(locOn(KeyEvent.VK_A), one, "Delete over a diagram square reached the button instead of the gesture");

        ui.diagramLocGestures().setHoveredDiagramTile(null, -1, -1);

        Keys.press(keyboard(), KeyEvent.VK_DELETE);

        assertNull(locOn(KeyEvent.VK_A), "Delete off the diagram did not clear the button");
    }

    /** Presses each {key, modifiers, value}, in turn, and waits for `now` to read that value. */
    private static void pressUntil(java.util.function.IntSupplier now, int[][] presses)
    {
        for (int[] press : presses)
        {
            Keys.press(keyboard(), press[0], press[1]);

            assertTrue(waitFor(() -> now.getAsInt() == press[2]), KeyEvent.getKeyText(press[0]) + " with " + press[1]
                + " left " + now.getAsInt() + ", not " + press[2]);
        }
    }

    /** All of what a stray key could have changed. */
    private static List<Object> everything() throws Exception
    {
        return Components.onTheEventThread(() -> Arrays.<Object>asList(ui.getActiveLoc(), one.getSpeed(), two.getSpeed(),
            one.goingForward(), one.getF(0), one.getF(1), currentButton(), keyboardNumber(), ui.getLocMappingNumber(),
            tabs().getSelectedIndex(), TrainControlUI.class.getName()));
    }

    private static int nextEnabled(JTabbedPane tabs) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            int at = tabs.getSelectedIndex();

            do
            {
                at = (at + 1) % tabs.getComponentCount();
            }
            while (!tabs.isEnabledAt(at));

            return at;
        });
    }

    /** Runs the window's own layout switch, which saves no preference. */
    private static void applyLayout(String layout) throws Exception
    {
        Method apply = Reflect.method(TrainControlUI.class, "applyKeyboardType", String.class);

        Components.onTheEventThread(() -> apply.invoke(ui, layout));

        Components.settle();
    }

    /** Puts a locomotive on a letter, or clears it with Delete, by pressing the letter first. */
    private static void put(int key, MarklinLocomotive loc) throws Exception
    {
        Keys.press(keyboard(), key);

        assertSame(settled(), letter(key), "precondition: the letter did not choose its button");

        if (loc == null)
        {
            Keys.press(keyboard(), KeyEvent.VK_DELETE);
        }
        else
        {
            Components.onTheEventThread(() ->
            {
                if (ui.getButtonLocomotive(letter(key)) != loc) ui.mapLocToCurrentButton(loc.getName());

                return null;
            });
        }

        Components.settle();

        assertSame(locOn(key), loc, "precondition: the button does not hold what was put there");
    }

    private static Locomotive locOn(int key) throws Exception
    {
        Components.settle();

        return Components.onTheEventThread(() -> ui.getButtonLocomotive(letter(key)));
    }

    private static JButton letter(int key)
    {
        return letters().get(key);
    }

    private static Map<Integer, JButton> letters()
    {
        return MainWindow.part(ui, "buttonMapping");
    }

    private static JButton currentButton()
    {
        return MainWindow.part(ui, "currentButton");
    }

    /** The button showing, once the press's queued work is done. */
    private static JButton settled() throws Exception
    {
        Components.settle();

        return currentButton();
    }

    private static int keyboardNumber()
    {
        return MainWindow.part(ui, "keyboardNumber");
    }

    private static JTabbedPane tabs()
    {
        return MainWindow.part(ui, "KeyboardTab");
    }

    /** The tabbed pane holds the window's key map, as it does for the operator. */
    private static JTabbedPane keyboard()
    {
        return tabs();
    }

    private static boolean waitFor(BooleanSupplier condition)
    {
        return Components.waitFor(condition, WAIT);
    }
}
