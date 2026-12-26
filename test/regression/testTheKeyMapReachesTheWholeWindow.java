package regression;

import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.text.JTextComponent;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import org.testng.ITestContext;
import org.testng.ITestResult;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.LogTap;
import support.MainWindow;
import support.SandboxedWindow;
import support.Settle;
import support.TestStation;

/**
 * The locomotive keys work from anywhere in the window, not only from whatever holds the focus.
 *
 * Adam: "it should take the keystrokes - any part of the app should respect the key mapping (locomotive selector) and
 * all related keyboard shortcuts."
 *
 * The map is a `KeyListener`, which hears only the component holding the keyboard, and refocusing the tabbed pane
 * (OB-170) cannot work when the operator is USING what has it.  `letTheWholeWindowDriveTrains` registers a key event
 * POST processor for keys that came back unconsumed.  Its claims: it reaches a component that is not the keyboard, and
 * the run keys reach it wherever the keyboard is; it does NOT fire twice when the focused component is one the map
 * listens to, it leaves an editable text box's letters alone, and a dialog the window owns keeps its keys.  ON THE
 * FROZEN RAILWAY, never `cs2_sample_layout`.
 *
 * MUTATION: remove the `letTheWholeWindowDriveTrains()` call from `display()` (first test, and the third's control);
 * drop the `JTextComponent` guard (third).  The second test is not mutation-backed and says so.
 *
 * @author Adam
 */
public class testTheKeyMapReachesTheWholeWindow
{
    private static final SandboxedWindow WINDOW = new SandboxedWindow();
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("a keyboard needs a window");

        WINDOW.hold(LayoutSandbox.open());

        model = TestStation.simulated();
        ui = WINDOW.openWindow(model);

        Components.run(ui::display);
        Components.drain(5);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (ui != null) MainWindow.call(ui, "stopDrivingTrainsFromTheWholeWindow");

        WINDOW.close();
    }

    /**
     * A pre-release's window title leaves out what TrainControl is for (Adam: "when it's a pre release version, don't
     * show "for marklin central station 2 & 3" in the window title, as it doesn't fit anyway"); a release keeps it.
     * Asked of the window `display()` has shown.
     *
     * MUTATION: build the pre-release title with `app.uititle` again, and this fails.
     */
    @Test
    public void testAPreReleaseTitleLeavesOutTheCentralStation() throws Exception
    {
        String title = Components.onTheEventThread(ui::getTitle);

        String forTheStation = I18n.f("app.uititle", "").trim();

        if (MarklinControlStation.IS_PRE_RELEASE)
        {
            assertTrue(title.startsWith(
                I18n.f("app.title", MarklinControlStation.versionForDisplay())),
                "the pre-release title does not begin with the version and its build: " + title);

            assertFalse(title.contains(forTheStation), "the pre-release title still says \""
                + forTheStation + "\": " + title);
        }
        else
        {
            assertTrue(title.startsWith(I18n.f("app.uititle",
                I18n.f("app.title", MarklinControlStation.RAW_VERSION))),
                "a release's title lost what TrainControl is for: " + title);
        }
    }

    /**
     * A letter pressed on something that is not the keyboard still picks a locomotive.  The component is found rather
     * than named: anything that is not a place to type and not the tabbed pane the map already listens to.
     */
    @Test
    public void testALetterSomewhereElseInTheWindowStillPicksALocomotive() throws Exception
    {
        JButton before = MainWindow.chosenKey(ui);

        assertNotNull(before, "no locomotive button is active, so nothing could be seen to change");

        int letter = MainWindow.aLetterNotOn(ui, before);

        Component elsewhere = somethingThatIsNotTheKeyboard();

        assertNotNull(elsewhere,
            "nothing in this window can be found that is neither the keyboard nor a place to type, so "
            + "the state Adam described cannot be set up - the fixture is wrong, not the window");

        // AND IT REALLY HOLDS THE KEYBOARD: otherwise the key goes to the tabbed pane, which the map already listens
        // to, and the test passes with the feature switched off.
        pressForReal(elsewhere, letter);

        assertNotSame(MainWindow.chosenKey(ui), before,
            "a letter pressed while " + elsewhere.getClass().getSimpleName() + " held the keyboard "
            + "selected no locomotive. The map is a KeyListener on the tabbed pane, so it hears only "
            + "that pane - and an operator clicking anything else in this window silently loses the "
            + "letters (Adam, 2026-09-11: any part of the app should respect the key mapping)");

        assertSame(MainWindow.chosenKey(ui), MainWindow.key(ui, letter),
            "a letter reached the map from elsewhere in the window but chose the wrong button");
    }

    /**
     * A key pressed on the keyboard itself is acted on once, not twice: the map is a listener AND reachable through the
     * post-processor; the same `KeyEvent` both times is how the second visit is dropped.  A key that COUNTS ("next
     * keyboard page" moves one each run; on the keyboard tab, since on the LAYOUT tab it means "next layout page").
     *
     * Honestly: removing the `theKeyTheMapAlreadySaw` guard leaves it GREEN (measured on Windows), because an event the
     * focused component's listener handled does not come back to the post-processor.  The guard stays because that is a
     * platform question; this is a regression test, red the day the double appears.
     */
    @Test
    public void testAKeyOnTheKeyboardItselfIsNotActedOnTwice() throws Exception
    {
        showTab(0);

        int before = (int) MainWindow.part(ui, "keyboardNumber");

        pressForReal(MainWindow.keyboard(ui), KeyEvent.VK_EQUALS);

        int after = (int) MainWindow.part(ui, "keyboardNumber");

        assertEquals(after, before + 1,
            "one press of \"next keyboard page\" moved " + (after - before) + " pages. The map "
            + "listens to this component AND sees the key again through the post-processor, so "
            + "without the already-seen guard one keystroke is acted on twice");
    }

    /**
     * A letter typed into a text component is typing, not a shortcut.  A text component claims a letter on KEY_TYPED,
     * after the post-processor runs, so this is the one case the "was it consumed" test cannot settle.
     */
    @Test
    public void testALetterTypedIntoATextBoxIsNotAShortcut() throws Exception
    {
        int wasOn = tabs().getSelectedIndex();

        // THE TAB GOES BACK EVEN ON A FAILURE (OB-267): a different tab left showing changes what the same keystroke
        // means for the next test.
        try
        {
            JTextComponent typing = findSomewhereToType();

            assertNotNull(typing,
                "no tab in this window has a text box that can hold the keyboard, so the one case the "
                + "consumed test cannot settle cannot be exercised - the fixture is wrong, not the window");

            JButton before = MainWindow.chosenKey(ui);

            int letter = MainWindow.aLetterNotOn(ui, before);

            pressForReal(typing, letter);

            assertSame(MainWindow.chosenKey(ui), before,
                "a letter typed into " + typing.getClass().getSimpleName() + " also selected a "
                + "locomotive. Text components consume a letter at KEY_TYPED, which is after this runs, "
                + "so they have to be stepped around by name");

            // THE CONTROL: "the letter did nothing" is also what a window with no routing looks like, so the same letter
            // from somewhere that is not a text box has to work.
            Component elsewhere = somethingThatIsNotTheKeyboard();

            assertNotNull(elsewhere, "nothing to use as a control, so the claim above proves nothing");

            pressForReal(elsewhere, letter);

            assertNotSame(MainWindow.chosenKey(ui), before,
                "control: the same letter did nothing from " + elsewhere.getClass().getSimpleName()
                + " either, so the claim above is about a window that routes no keys at all rather than "
                + "about typing being left alone");
        }
        finally
        {
            showTab(wasOn);
        }
    }

    /**
     * A sign that shows beside the windows (`BusyDialog.runBeside`) leaves the keyboard where it was: the space bar
     * stops the train on show while the work goes on (OB-812).
     *
     * MUTATION: in `BusyDialog.run`, leave out `setModalityType` or `setFocusableWindowState`, and this fails.
     */
    @Test
    public void testAStopKeyWorksBesideABusySign() throws Exception
    {
        final Locomotive train = model.newMM2Locomotive("OB-812 running", 73);
        final CountDownLatch letGo = new CountDownLatch(1), done = new CountDownLatch(1);

        try
        {
            MainWindow.showOnKeyA(ui, train);
            focusOn(tabs());
            train.setSpeed(40);

            Components.run(() -> BusyDialog.runBeside(ui, "working", () -> false, () -> true, () ->
            {
                try
                {
                    letGo.await(60, TimeUnit.SECONDS);
                }
                catch (InterruptedException stop)
                {
                    Thread.currentThread().interrupt();
                }
            }, done::countDown));

            assertTrue(Components.waitFor(() -> Arrays.stream(Window.getWindows()).anyMatch(w -> w instanceof BusyDialog && w.isShowing()),
                10000), "precondition: no busy sign");

            // The keyboard follows a window that takes it a moment after it shows
            Components.waitFor(() -> focusOwner() != tabs(), 1000);

            assertSame(focusOwner(), tabs(), "the sign took the keyboard from the window");

            post(focusOwner(), KeyEvent.VK_SPACE, 0);

            assertTrue(Components.waitFor(() -> train.getSpeed() == 0, 5000), "the space bar did not stop the train beside the sign");
        }
        finally
        {
            letGo.countDown();
            assertTrue(done.await(10, TimeUnit.SECONDS), "the work's end was not told");
            model.deleteLoc(train.getName());
        }
    }

    /**
     * A key a modal question leaves unconsumed stays the question's: Control+G behind it starts nothing (FR-200) and a
     * letter picks no locomotive.  The question is owned by this window, as `dialogParent()` gives it.
     *
     * MUTATION: put back `!SwingUtilities.isDescendingFrom(owner, this)` as the window test in
     * `letTheWholeWindowDriveTrains`: a Window's parent is its owner, so the question's button counts as inside.
     */
    @Test
    public void testAModalQuestionKeepsItsKeys() throws Exception
    {
        final JDialog[] question = new JDialog[1];

        // Shown from a later event, as a modal dialog does not return until it closes.
        SwingUtilities.invokeLater(() ->
        {
            question[0] = new JOptionPane("?", JOptionPane.QUESTION_MESSAGE,
                JOptionPane.YES_NO_OPTION).createDialog(ui, "?");
            question[0].setVisible(true);
        });

        try
        {
            if (!Components.waitFor(() -> question[0] != null && question[0].isShowing(), 10000))
            {
                fail("the modal question never showed, so nothing could be pressed in it");
            }

            // The keyboard follows the window a moment after it shows.
            Components.waitFor(() -> question[0].isFocused(), 5000);
            Components.drain(5);

            Component holding = focusOwner();

            if (holding == null || SwingUtilities.getWindowAncestor(holding) != question[0])
            {
                throw new SkipException("this desktop would not give the modal question the keyboard (it is on "
                    + (holding == null ? "nothing" : holding.getClass().getSimpleName()) + ")");
            }

            JButton before = MainWindow.chosenKey(ui);
            List<String> said = Collections.synchronizedList(new ArrayList<>());
            Handler tap = LogTap.messagesInto(said);
            Logger at = Logger.getLogger(MarklinControlStation.class.getName());

            // Logged as well as watched: Control+G that cannot start says why in the log, which is acting all the same.
            at.addHandler(tap);

            try
            {
                post(holding, MainWindow.aLetterNotOn(ui, before), 0);
                post(holding, KeyEvent.VK_G, InputEvent.CTRL_DOWN_MASK);
                Components.settle();
            }
            finally
            {
                at.removeHandler(tap);
            }

            // One assertion, so a red run shows both keys.
            boolean picked = MainWindow.chosenKey(ui) != before;

            assertTrue(!picked && said.isEmpty() && !autonomyRuns(), "keys pressed in a modal "
                + "question reached the main window's key table: a letter picked a locomotive " + picked
                + "; Control+G logged " + said + ", autonomy running " + autonomyRuns());
        }
        finally
        {
            Components.run(() -> { if (question[0] != null) question[0].dispose(); });
            Components.drain(5);

            if (autonomyRuns()) Settle.gracefully(model.getAutoLayout(), Settle.PATIENCE_MS);
        }
    }

    /**
     * Control+G, Control+H and Control+Q reach the key table from every place in this window that can hold the
     * keyboard, posted through the queue to whatever holds it, as the operating system delivers a key (MT-1048).  Text
     * boxes are left out: they keep their keys by design.
     *
     * MUTATION: remove the `letTheWholeWindowDriveTrains()` call from `display()`, and only the tabbed pane is reached.
     */
    @Test(timeOut = 120000)
    public void testTheRunKeysReachTheTableWhereverTheKeyboardIs() throws Exception
    {
        int wasOn = tabs().getSelectedIndex();
        Set<String> places = new TreeSet<>();
        List<String> missed = new ArrayList<>();

        try
        {
            onEachTab(which ->
            {
                for (Component place : Components.all(ui.getContentPane(), Component.class,
                    c -> c.isShowing() && c.isFocusable() && c.isEnabled() && !(c instanceof JTextComponent)))
                {
                    Components.run(place::requestFocusInWindow);
                    Components.drain(5);

                    if (focusOwner() != place) continue;

                    places.add(place.getClass().getSimpleName());

                    for (int key : new int[]{KeyEvent.VK_G, KeyEvent.VK_H, KeyEvent.VK_Q})
                    {
                        if (post(place, key, InputEvent.CTRL_DOWN_MASK) != lastKeyTheMapSaw())
                        {
                            missed.add("Control+" + (char) key + " on " + place.getClass().getSimpleName() + " (tab " + which + ")");
                        }
                    }
                }

                return null;
            });
        }
        finally
        {
            showTab(wasOn);
        }

        if (places.isEmpty()) throw new SkipException("this desktop would not give any part of the window the keyboard");

        assertTrue(missed.isEmpty(), missed.size() + " run keys pressed where the keyboard was never "
            + "reached the window's key table, such as " + missed.subList(0, Math.min(5, missed.size()))
            + " (the keyboard was held by " + places + ")");
    }

    /**
     * The read-only log is no place to type.  Adam: "for the log, override common ones like control+A, control+C,
     * control+V, and shift selection.  the rest can go to locomotives."  So Control+C copies, and Control+C, Control+V,
     * Control+A and Shift selecting (a bare Shift, Shift+Up, Shift+Home, Control+Shift+End) leave the train's speed,
     * direction and button alone; a letter, Up, Home, Control+Up and Control+Down alike, and Backspace from the log
     * reach the trains; an editable box keeps its letters (OB-548).  Each key is handed to the component as the focus
     * manager hands one to the focus owner (its own bindings, then the post-processors), so the claim needs no real
     * focus and runs on a hidden desktop.
     *
     * MUTATION: drop `((JTextComponent) owner).isEditable() ||` from the text guard in `letTheWholeWindowDriveTrains`
     * (the log's letter); drop the whole guard (the editable box's letter); `setFocusable(false)` on `LogPanel.area`
     * (Control+C); drop `|| pressed.isConsumed()` (Shift+Up); drop the bare Shift test (Shift); drop the Control+V
     * case from `LogPanel.kept` (Control+V); drop the loop over the log's keys (Up), or its scroll pane's map (Up);
     * drop the "ctrl UP" removal from the tabbed pane (Control+Up).
     */
    @Test
    public void testTheReadOnlyLogPassesItsLettersOn() throws Exception
    {
        int wasOn = tabs().getSelectedIndex();

        try
        {
            JTextArea log = Components.find(MainWindow.log(ui), JTextArea.class, null);
            showTheLog();

            JButton before = MainWindow.chosenKey(ui);
            int letter = MainWindow.aLetterNotOn(ui, before);
            hand(log, letter, 0);

            assertSame(MainWindow.chosenKey(ui), MainWindow.key(ui, letter), "a letter pressed while the read-only log held the "
                + "keyboard picked no locomotive: nothing can be typed there, so the letter is a shortcut (OB-548)");

            final boolean[] copied = {false};
            TransferHandler real = log.getTransferHandler();
            log.setTransferHandler(new TransferHandler()
            {
                @Override
                public void exportToClipboard(JComponent from, Clipboard to, int how)
                {
                    copied[0] = true;
                }
            });
            try
            {
                hand(log, KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);
            }
            finally
            {
                log.setTransferHandler(real);
            }

            assertTrue(copied[0], "Control+C in the log no longer copies its selection");

            // A locomotive on the picked button, so the speed keys have a train to change
            final Locomotive loc = model.getLocByName(model.getLocList().get(0));
            if (ui.getActiveLoc() != loc)
            {
                Components.run(() -> ui.mapLocToCurrentButton(loc.getName()));
                Components.drain(5);
            }
            assertSame(ui.getActiveLoc(), loc, "precondition: the picked button does not drive " + loc.getName());
            loc.setSpeed(50);
            assertTrue(Components.waitFor(() -> loc.getSpeed() == 50, 5000), "precondition: 50");

            int shift = InputEvent.SHIFT_DOWN_MASK;
            int control = InputEvent.CTRL_DOWN_MASK;
            String[] names = {"Shift+Up", "a bare Shift", "Shift+Home", "Control+Shift+End", "Control+C", "Control+V",
                "Control+A"};
            int[][] keptKeys = {{KeyEvent.VK_UP, shift}, {KeyEvent.VK_SHIFT, shift},
                {KeyEvent.VK_HOME, shift}, {KeyEvent.VK_END, shift | control},
                {KeyEvent.VK_C, control}, {KeyEvent.VK_V, control},
                {KeyEvent.VK_A, control}};
            JButton button = MainWindow.chosenKey(ui);
            Object facing = loc.getDirection();
            for (int k = 0; k < keptKeys.length; k++)
            {
                KeyEvent sent = hand(log, keptKeys[k][0], keptKeys[k][1]);
                assertNotSame(lastKeyTheMapSaw(), sent, names[k] + " is the log's, yet it reached the "
                    + "window's key table");
                // Control+Up after it lands one step above 50 only if the kept key left the train alone
                hand(log, KeyEvent.VK_UP, control);
                assertTrue(Components.waitFor(() -> loc.getSpeed() == 51 && loc.getDirection() == facing,
                    5000), names[k] + " is the log's, yet it changed the train: speed " + loc.getSpeed() + ", "
                    + loc.getDirection());
                loc.setSpeed(50);
                assertTrue(Components.waitFor(() -> loc.getSpeed() == 50, 5000), "precondition: 50");
                assertSame(MainWindow.chosenKey(ui), button, names[k] + " is the log's, yet it picked another button");
                assertSame(ui.getButtonLocomotive(button), loc, names[k] + " is the log's, yet it changed the button");
            }

            hand(log, KeyEvent.VK_UP, 0);
            assertTrue(Components.waitFor(() -> loc.getSpeed() > 50, 5000),
                "Up in the log did not speed the train up");

            loc.setSpeed(50);
            assertTrue(Components.waitFor(() -> loc.getSpeed() == 50, 5000), "precondition: 50");
            hand(log, KeyEvent.VK_UP, control);
            assertTrue(Components.waitFor(() -> loc.getSpeed() == 51, 5000),
                "Control+Up in the log did not fine-tune the speed up, as Control+Down tunes it down");
            hand(log, KeyEvent.VK_DOWN, control);
            assertTrue(Components.waitFor(() -> loc.getSpeed() == 50, 5000),
                "Control+Down in the log did not fine-tune the speed down");
            loc.setSpeed(0);

            hand(log, KeyEvent.VK_HOME, 0);
            KeyEvent saw = lastKeyTheMapSaw();
            assertTrue(saw != null && saw.getKeyCode() == KeyEvent.VK_HOME
                && saw.getSource() == log, "Home in the log never reached the window's key table, which saw " + saw);

            hand(log, KeyEvent.VK_BACK_SPACE, 0);
            assertNotSame(tabs().getSelectedComponent(), logTab(),
                "Backspace in the read-only log deletes nothing, yet it did not move to the next keyboard tab");

            JTextComponent typing = findSomewhereToType();
            assertNotNull(typing, "no tab has an editable text box, so the other half cannot be asked");
            JButton picked = MainWindow.chosenKey(ui);
            hand(typing, MainWindow.aLetterNotOn(ui, picked), 0);

            assertSame(MainWindow.chosenKey(ui), picked, "a letter typed into an editable "
                + typing.getClass().getSimpleName() + " also picked a locomotive");
        }
        finally
        {
            showTab(wasOn);
        }
    }

    /**
     * The Log tab's search box (FR-285) takes the keyboard only when clicked, and then a letter typed there picks no
     * locomotive.  A click elsewhere in the main window, on a part that takes no keyboard (beside the box, a
     * locomotive's letter button), gives the keyboard to the log text; another in the box, the pointer passing or a
     * click in no window does not.  Escape clears it and gives the keyboard back, so the next letter picks one again
     * (OB-548).  Keys are posted as the operating system delivers them, to whatever really holds the keyboard.
     *
     * MUTATION: drop `area.requestFocusInWindow()` from the search box's Escape (the letter after Escape); drop
     * `requestFocusInWindow()` from its press (the click); drop the focus loss's `setFocusable(false)` (after Escape);
     * in `LogPanel`, drop `addAWTEventListener` from the focus gain (the press beside it), drop `removeAWTEventListener`
     * from the loss (still watching), drop `pressAway`'s `MOUSE_RELEASED`, `!= this.search` or `isDescendingFrom`,
     * or test the Log tab in place of its window (the letter button).
     */
    @Test
    public void testEscapeInTheLogSearchGivesTheLocomotiveKeysBack() throws Exception
    {
        int wasOn = tabs().getSelectedIndex();
        JTextField search = Components.find(MainWindow.log(ui), JTextField.class, null);

        try
        {
            showTheLog();
            focusOn(tabs());
            assertFalse(search.isFocusable(), "the search box takes the keyboard without a click");
            int listening = Toolkit.getDefaultToolkit().getAWTEventListeners().length;

            click(search);
            assertSame(focusOwner(), search, "a click on the search box did not give it the keyboard");

            JButton before = MainWindow.chosenKey(ui);
            post(search, MainWindow.aLetterNotOn(ui, before), 0);
            assertSame(MainWindow.chosenKey(ui), before, "a letter typed into the search box also picked a locomotive");

            click(search);
            mouse(search.getParent(), MouseEvent.MOUSE_ENTERED);
            click(new JPanel());
            assertSame(focusOwner(), search, "another click in the search box, the pointer passing, or a click in no "
                + "window took the keyboard from it");
            for (Component away : new Component[] {search.getParent(), MainWindow.key(ui,
                MainWindow.aLetterNotOn(ui, MainWindow.chosenKey(ui)))})
            {
                click(away);
                assertNotSame(focusOwner(), search, "a click on " + away.getClass().getSimpleName() + " outside the "
                    + "search box left it the keyboard");
                int next = MainWindow.aLetterNotOn(ui, MainWindow.chosenKey(ui));
                post(focusOwner(), next, 0);
                assertSame(MainWindow.chosenKey(ui), MainWindow.key(ui, next), "a letter after a click outside the search box "
                    + "picked no locomotive");
                click(search);
                assertSame(focusOwner(), search, "another click on the search box did not give it the keyboard");
            }

            Components.run(() -> search.setText("FR285"));
            post(search, KeyEvent.VK_ESCAPE, 0);
            assertEquals(search.getText(), "", "Escape did not clear the search box");
            assertNotSame(focusOwner(), search, "the search box kept the keyboard after Escape");
            assertFalse(search.isFocusable(), "the search box can take the keyboard after Escape "
                + "without another click");

            int letter = MainWindow.aLetterNotOn(ui, MainWindow.chosenKey(ui));
            post(focusOwner(), letter, 0);
            assertSame(MainWindow.chosenKey(ui), MainWindow.key(ui, letter), "a letter after Escape in the search box picked no "
                + "locomotive: the keyboard did not go back to the locomotive keys");
            assertEquals(Toolkit.getDefaultToolkit().getAWTEventListeners().length, listening,
                "the search box still watches the mouse after it let go of the keyboard");
        }
        finally
        {
            showTab(wasOn);
        }
    }

    /** A mouse event handed to a component on the event thread, then the queue drained. */
    private static void mouse(Component on, int id) throws Exception
    {
        Components.run(() -> on.dispatchEvent(new MouseEvent(on, id,
            System.currentTimeMillis(), 0, 5, 5, 1, false, MouseEvent.BUTTON1)));
        Components.drain(5);
    }

    private static void click(Component on) throws Exception
    {
        mouse(on, MouseEvent.MOUSE_PRESSED);
        mouse(on, MouseEvent.MOUSE_RELEASED);
    }

    private static Component focusOwner()
    {
        return KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
    }

    /** A key handed to a component as the focus manager hands one to the focus owner, without the desktop's focus. */
    private static KeyEvent hand(Component to, int keyCode, int modifiers) throws Exception
    {
        KeyEvent pressed = new KeyEvent(to, KeyEvent.KEY_PRESSED,
            System.currentTimeMillis(), modifiers, keyCode, (char) keyCode);
        Components.run(() -> to.dispatchEvent(pressed));
        Components.drain(5);
        return pressed;
    }

    private static boolean autonomyRuns()
    {
        return model.hasAutoLayout() && model.getAutoLayout().isRunning();
    }

    /**
     * A text box that can really hold the keyboard, looked for on every tab in turn: the log and the JSON pane are not
     * on the tab showing at start-up and cannot take the focus there, and a skipped claim is not a kept one.  Null when
     * no tab has one.
     */
    private static JTextComponent findSomewhereToType() throws Exception
    {
        // Editable, as the read-only log passes letters on, and showing and focusable, to take the keyboard for real
        return onEachTab(which -> Components.find(ui.getContentPane(), JTextComponent.class,
            c -> c.isEnabled() && c.isShowing() && c.isFocusable() && c.isEditable()));
    }

    /** What a tab shown on its own gives, or null to go on to the next. */
    private interface OnATab<T>
    {
        T at(int tab) throws Exception;
    }

    /** Shows each enabled tab in turn until one gives an answer; null when none does. */
    private static <T> T onEachTab(OnATab<T> ask) throws Exception
    {
        for (int which = 0; which < tabs().getTabCount(); which++)
        {
            if (!tabs().isEnabledAt(which)) continue;

            showTab(which);

            T found = ask.at(which);

            if (found != null) return found;
        }

        return null;
    }

    private static JTabbedPane tabs()
    {
        return MainWindow.keyboard(ui);
    }

    private static void showTab(int index) throws Exception
    {
        Components.run(() -> tabs().setSelectedIndex(index));
        Components.drain(5);
    }

    private static Component logTab()
    {
        return MainWindow.part(ui, "logPanel");
    }

    private static void showTheLog() throws Exception
    {
        Components.select(MainWindow.log(ui));
        Components.drain(5);
    }

    /** The last key press the window's key table was given, whether or not it had a use for it. */
    private static KeyEvent lastKeyTheMapSaw()
    {
        return MainWindow.part(ui, "theKeyTheMapAlreadySaw");
    }

    /**
     * Presses a key the way the operating system does, through the queue: to the focus owner first, the post-processor
     * afterwards.  The focus manager's own `dispatchEvent` reaches only the post-processor, so only this order can show
     * a key acted on twice.  The focus has to be real, since a posted key event goes to whatever the focus manager says
     * holds the keyboard now.
     */
    private static void pressForReal(Component on, int keyCode) throws Exception
    {
        focusOn(on);

        Component holding = focusOwner();

        if (holding != on)
        {
            throw new SkipException("this window does not hold the keyboard for real (it is on "
                + (holding == null ? "no component in this JVM" : holding.getClass().getSimpleName())
                + "), so a posted key would not be delivered to " + on.getClass().getSimpleName()
                + " and the double this asks about could not happen either way");
        }

        post(on, keyCode, 0);
    }

    /**
     * Posted through the queue, as the operating system delivers a key, to the component holding the keyboard.
     */
    private static KeyEvent post(Component on, int keyCode, int modifiers) throws Exception
    {
        final KeyEvent pressed = new KeyEvent(on,
            KeyEvent.KEY_PRESSED, System.currentTimeMillis(), modifiers, keyCode,
            (char) keyCode);

        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(pressed);

        Components.drain(5);

        return pressed;
    }

    /**
     * Puts the keyboard on one component, and says so plainly when it will not go: the key must reach somewhere the map
     * does not already listen.
     */
    private static void focusOn(Component on) throws Exception
    {
        Components.run(on::requestFocusInWindow);

        Components.drain(5);

        // A DESKTOP THAT WILL NOT GIVE THE WINDOW THE KEYBOARD CANNOT SHOW THIS: asserted, it failed at random on a
        // loaded battery machine; skipped, the class says it could not be asked.
        if (ui.getMostRecentFocusOwner() != on)
        {
            throw new SkipException("this desktop would not give the keyboard to "
                + on.getClass().getSimpleName() + ", so the key map cannot be asked about it here");
        }
    }

    /**
     * The floor: at least one of this class's claims was actually asked.  A class where every claim skips reports green
     * while asking nothing.  Asked of the RESULTS rather than of a counter, which sat at one of eight skip gates in the
     * keyboard class and failed that whole class whenever that gesture was unavailable.  Filtered to this class, as a
     * run of several classes shares one context.
     */
    @AfterClass(alwaysRun = true)
    public static void testSomethingWasActuallyAsked(ITestContext context)
    {
        int passed = 0;

        for (ITestResult result : context.getPassedTests().getAllResults())
        {
            if (result.getTestClass().getRealClass() == testTheKeyMapReachesTheWholeWindow.class) passed++;
        }

        if (passed == 0)
        {
            throw new AssertionError("every claim in this class skipped, so it reported green having"
                + " asked nothing: this desktop would not give a window the keyboard at all (OP2-C8)");
        }
    }


    /**
     * Something in this window that is neither the keyboard nor a place to type, showing and focusable, so it can hold
     * the keyboard, and with NO KEY LISTENER OF ITS OWN: the map is attached as a listener to several components, and a
     * key dispatched at one of those is handled whether or not anything routes it.
     */
    private static Component somethingThatIsNotTheKeyboard()
    {
        return Components.find(ui.getContentPane(), Component.class, c -> c != ui.getContentPane()
            && !SwingUtilities.isDescendingFrom(c, tabs()) && c.isFocusable() && c.isEnabled() && c.isShowing()
            && c.getKeyListeners().length == 0 && !(c instanceof JTextComponent)
            && !(c instanceof JButton));
    }
}
