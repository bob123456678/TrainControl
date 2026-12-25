package regression;

import java.awt.Component;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import static org.testng.Assert.*;
import org.testng.ITestContext;
import org.testng.ITestResult;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.UsageChart;
import org.traincontrol.util.Preference;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Mouse;
import support.SandboxedWindow;
import support.SourceOf;
import support.TestStation;

/**
 * A keystroke right after start-up lands on the keyboard and changes the active key (OB-168, OB-170).
 *
 * The frame is `setFocusable(false)` and the letter keys are read by KeyListeners on `KeyboardTab` and on the
 * locomotive panel, so `takeTheKeyboard` asks the tabbed pane for it.  The tests ask `getMostRecentFocusOwner`, not
 * `getFocusOwner` (null for any window the OS has not focused), and press each letter on the component the window
 * arranged to receive it.
 */
public class testTheWindowTakesTheKeyboard
{
    /**
     * A claim on an application that has started, in the order `MarklinControlStation.init` performs it: the window built,
     * the model handed to it, then `display()`, which calls `takeTheKeyboard`.  The sandbox BEFORE the model (OB-111):
     * `init` reads the machine-global layout preference and would otherwise open Adam's real railway.  The preference for
     * staying on top goes back after it.
     */
    private static void onAStartedWindow(SandboxedWindow.OnTheWindow claim) throws Exception
    {
        Display.needed("the keyboard is on a window");

        final String onTopWas = TrainControlUI.getPrefs().get(Preference.ALWAYS_ON_TOP.key, null);
        final SandboxedWindow window = new SandboxedWindow();

        try
        {
            window.hold(LayoutSandbox.open());

            final TrainControlUI ui = window.openWindow(TestStation.simulated());

            Components.run(ui::display);
            Components.drain(5);

            // AND THE RAISE HAS TO FINISH: `takeTheKeyboard` posts the raise, which hands its always-on-top flag back
            // 400 ms later, and only THEN asks for the keyboard (the flag's restore is a native window-style change
            // that resets the focus owner).  Bounded, and it does not assert: the claims say so when the keyboard
            // never arrives.
            Components.waitFor(() -> isTheKeyboard(ui, ui.getMostRecentFocusOwner()), 4000);
            Components.drain(5);

            claim.run(ui);
        }
        finally
        {
            if (onTopWas == null) TrainControlUI.getPrefs().remove(Preference.ALWAYS_ON_TOP.key);
            else TrainControlUI.getPrefs().put(Preference.ALWAYS_ON_TOP.key, onTopWas);

            window.close();
        }
    }

    /** What the operator chose for staying on top, which the raise gives back. */
    private static void alwaysOnTop(boolean chosen)
    {
        TrainControlUI.getPrefs().putBoolean(Preference.ALWAYS_ON_TOP.key, chosen);
    }

    /**
     * Presses a letter on whatever component is holding the keyboard, dispatched to it directly because the queue
     * would route by the OS's idea of the focus owner.
     */
    private static void press(Component on, int keyCode) throws Exception
    {
        Components.run(() -> on.dispatchEvent(
            new KeyEvent(on, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, keyCode, (char) keyCode)));

        Components.drain(5);
    }

    private static boolean isTheKeyboard(TrainControlUI ui, Component what)
    {
        return what != null && SwingUtilities.isDescendingFrom(what, MainWindow.keyboard(ui));
    }

    /**
     * Start the application, press a letter, watch the active key move.
     *
     * MUTATION: put `KeyboardTab.setFocusable(false)` at the end of `display()`, and the keyboard goes elsewhere.  The
     * request in `takeTheKeyboard` is the next claim's: a window just opened gives the pane the keyboard without it.
     */
    @Test(timeOut = 300000)
    public void testAKeystrokeRightAfterStartupChangesTheActiveKey() throws Exception
    {
        onAStartedWindow(ui ->
        {
            assertNotNull(MainWindow.keyboard(ui), "the window has no keyboard tab at all");

            Component willGetIt = ui.getMostRecentFocusOwner();

            assertNotNull(willGetIt,
                "the window will hand the keyboard to nothing at all when it is focused, so no "
                + "keystroke after start-up can reach anything - which is OB-168 exactly");

            assertTrue(isTheKeyboard(ui, willGetIt),
                "after start-up the window will hand the keyboard to " + willGetIt.getClass().getName()
                + " rather than to the tabbed pane that reads the locomotive letters - so the first "
                + "letter Adam presses does nothing, which is what he reported twice");

            JButton before = MainWindow.chosenKey(ui);

            int letter = MainWindow.aLetterNotOn(ui, before);

            press(willGetIt, letter);

            JButton now = MainWindow.chosenKey(ui);

            assertSame(now, MainWindow.key(ui, letter),
                "pressing " + KeyEvent.getKeyText(letter) + " right after start-up left "
                + "the active key on " + (now == null ? "nothing" : now.getText())
                + " - the keystroke did not reach the keyboard");

            assertNotSame(now, before,
                "the active key did not move, so the keystroke changed nothing");
        });
    }

    /**
     * OB-170 proper: the keyboard comes back when the window does (`requestFocusInWindow` does nothing while the window
     * is not focused): something else is given the keyboard after start-up, then the window gains focus.
     *
     * MUTATION: remove the `addWindowFocusListener` block from `takeTheKeyboard` and keep the single posted request;
     * the press then leaves `currentButton` where it was.
     */
    @Test(timeOut = 300000)
    public void testTheKeyboardComesBackWhenTheWindowGainsFocus() throws Exception
    {
        onAStartedWindow(ui ->
        {
            // Any control that nobody types into and that has no key listener, which would still hear the keys
            final Component elsewhere = Components.find(ui.getContentPane(), Component.class,
                c -> c != ui.getContentPane() && !isTheKeyboard(ui, c) && c.isFocusable() && c.isShowing() && c.isEnabled()
                    && c.getKeyListeners().length == 0 && !(c instanceof JTextComponent));

            assertNotNull(elsewhere,
                "nothing else in this window can hold the keyboard without being a place to type, so "
                + "the state OB-170 describes cannot be set up - the fixture is wrong, not the window");

            Components.run(elsewhere::requestFocusInWindow);

            Components.drain(5);

            // SKIPPED RATHER THAN FAILED when this desktop will not move the keyboard: that says nothing about the
            // window.
            if (ui.getMostRecentFocusOwner() != elsewhere)
            {
                throw new SkipException("this desktop would not take the keyboard off the tabbed"
                    + " pane, so the state OB-170 describes cannot be set up here");
            }

            JButton before = MainWindow.chosenKey(ui);

            // Whether the activation was DELIVERED, a separate question from what it did; without it the test below is
            // silently vacuous whenever the event is dropped.
            final boolean[] delivered = { false };

            WindowFocusListener watcher = new WindowAdapter()
            {
                @Override
                public void windowGainedFocus(WindowEvent e)
                {
                    delivered[0] = true;
                }
            };

            ui.addWindowFocusListener(watcher);

            // AWAY, AND THEN BACK: `DefaultKeyboardFocusManager.dispatchEvent` drops a WINDOW_GAINED_FOCUS aimed at the
            // window that is already focused, so a lone synthetic activation can be a no-op.  This is also the gesture
            // the test is named for: alt-tab away and back.
            Components.run(() -> ui.dispatchEvent(new WindowEvent(ui, WindowEvent.WINDOW_LOST_FOCUS)));

            Components.drain(5);

            Components.run(() -> ui.dispatchEvent(new WindowEvent(ui, WindowEvent.WINDOW_GAINED_FOCUS)));

            Components.drain(5);

            ui.removeWindowFocusListener(watcher);

            assertTrue(delivered[0],
                "the window never received the activation at all, so nothing below is a statement "
                + "about what the window does when it comes to the front");

            Component willGetIt = ui.getMostRecentFocusOwner();

            assertTrue(isTheKeyboard(ui, willGetIt),
                "the window came to the front and left the keyboard with "
                + (willGetIt == null ? "nothing" : willGetIt.getClass().getName())
                + " - so the letters still do nothing, which is OB-170: the request made once during "
                + "start-up was dropped and never made again");

            int letter = MainWindow.aLetterNotOn(ui, before);

            press(willGetIt, letter);

            assertSame(MainWindow.chosenKey(ui), MainWindow.key(ui, letter),
                "pressing " + KeyEvent.getKeyText(letter)
                + " after the window came to the front did not change the active key");
        });
    }

    /**
     * Coming to the foreground gives the always-on-top setting back (OB-170): topmost, raised, then set back to what
     * the operator chose.  Both directions, so `setAlwaysOnTop(false)` unconditionally fails.  The restore is on a
     * timer, so this waits for it, bounded.
     *
     * MUTATION: drop the restore, or replace it with a bare `setAlwaysOnTop(false)`.
     */
    @Test(timeOut = 300000)
    public void testComingToTheForegroundGivesTheOnTopSettingBack() throws Exception
    {
        onAStartedWindow(ui ->
        {
            for (final boolean onTop : new boolean[] { false, true })
            {
                // THE PREFERENCE, not the window's current flag: the raise restores what the OPERATOR chose, and the
                // window arrives still topmost on purpose.
                alwaysOnTop(onTop);

                Components.run(() -> ui.setAlwaysOnTop(!onTop));

                Components.drain(5);

                assertEquals(ui.isAlwaysOnTop(), !onTop,
                    "precondition: the window would not take the always-on-top setting at all, so "
                    + "the restore below could pass without restoring anything");

                MainWindow.comeToTheForeground(ui);

                // Bounded: up to two attempts at FOREGROUND_SETTLE_MS plus slack.  Asked between events, as the flag is
                // back for a moment before the second.
                Components.waitFor(() -> Components.onTheEventThread(ui::isAlwaysOnTop) == onTop, 4000);

                assertEquals(ui.isAlwaysOnTop(), onTop,
                    "coming to the front left always-on-top at " + ui.isAlwaysOnTop() + " when the "
                    + "operator's setting is " + onTop + " - the flag is how the raise gets past "
                    + "Windows' foreground rule, and it has to be handed back afterwards");
            }
        });
    }

    /**
     * With Always on Top unticked, a menu opened while the start-up raise holds the flag stays open, and the flag is
     * handed back once it has closed.
     *
     * MUTATION: leave out the open-menu return in `raiseOnce`'s timer, and Layouts closes by itself; leave out its
     * `restart()`, and the window stays on top.
     */
    @Test(timeOut = 300000)
    public void testAMenuOpenedDuringTheRaiseStaysOpen() throws Exception
    {
        onAStartedWindow(ui ->
        {
            alwaysOnTop(false);

            final JMenu layouts = MainWindow.menu(ui, "ui.main.toolbar.layouts");

            MainWindow.comeToTheForeground(ui);
            Mouse.click(layouts);

            assertTrue(Components.onTheEventThread(() -> layouts.isPopupMenuVisible() && ui.isAlwaysOnTop()),
                "precondition: Layouts did not open while the raise held the window on top");

            // Past both tries of the raise, FOREGROUND_SETTLE_MS each
            assertFalse(Components.waitFor(() -> !Components.onTheEventThread(layouts::isPopupMenuVisible), 1000),
                "the start-up raise closed the Layouts menu opened meanwhile");

            Mouse.closeMenus();

            assertTrue(Components.waitFor(() -> !Components.onTheEventThread(ui::isAlwaysOnTop), 4000),
                "the window stayed on top once the menu had closed");
        });
    }

    /**
     * A closed main window whose always-on-top flag still changes, as its start-up raise's timer can after the close,
     * moves no other window's (OB-580).  On the event thread throughout, so no timer comes between.
     *
     * MUTATION: leave out the `isDisplayable()` return in `TrainControlUI.childWindowsFollowAlwaysOnTop`, and this
     * fails.
     */
    @Test(timeOut = 300000)
    public void testAClosedWindowMovesNoOtherWindowOnTop() throws Exception
    {
        onAStartedWindow(ui ->
        {
            String wrong = Components.onTheEventThread(() ->
            {
                Window other = new UsageChart(ui);

                try
                {
                    ui.dispose();
                    boolean onTop = !ui.isAlwaysOnTop();
                    other.setAlwaysOnTop(!onTop);
                    ui.setAlwaysOnTop(onTop);
                    if (!other.isDisplayable()) return "precondition: the chart cannot follow";
                    return other.isAlwaysOnTop() == onTop ? "the closed main window moved the usage chart" : null;
                }
                finally
                {
                    other.dispose();
                }
            });

            assertNull(wrong, wrong);
        });
    }

    /**
     * With Always on Top ticked, a layout editor opened while the start-up raise holds the flag stays in front (FR-269):
     * the raise neither tries again over it nor hands the window back on top, where it would stand over the editor's
     * questions.
     *
     * MUTATION: hand back the preference itself in `raiseOnce`'s timer, not `applyAlwaysOnTop()`; or drop its
     * `isLayoutEditorOpen()` condition.  Each leaves the window on top over the editor.
     */
    @Test(timeOut = 300000)
    public void testAnEditorOpenedDuringTheRaiseStaysInFront() throws Exception
    {
        onAStartedWindow(ui ->
        {
            alwaysOnTop(true);

            final String page = String.valueOf(ui.getModel().getLayoutList().get(0));

            Components.run(() ->
            {
                MainWindow.comeToTheForeground(ui);
                ui.openLayoutEditor(page, false, null);
            });

            Components.drain(5);

            Window editor = MainWindow.openEditor(ui);

            assertTrue(editor != null && editor.isShowing(), "precondition: the layout editor did not open");

            try
            {
                // Past both tries of the raise, FOREGROUND_SETTLE_MS each, asked on the event thread between its events
                assertFalse(Components.waitFor(() -> Components.onTheEventThread(ui::isAlwaysOnTop), 1000), "the raise"
                    + " put the window on top over the layout editor opened meanwhile");
            }
            finally
            {
                Components.run(editor::dispose);
            }
        });
    }

    /**
     * An iconified window is un-iconified, without un-maximizing a maximized one: the ICONIFIED bit is cleared rather
     * than the state replaced.
     *
     * MUTATION: removing the un-iconify entirely.  The maximize half cannot run on THIS window (`setResizable(false)`
     * refuses the maximized bits), so it is guarded by what the fixture managed to arrange.
     */
    @Test(timeOut = 300000)
    public void testComingToTheForegroundUnMinimisesWithoutUnMaximising() throws Exception
    {
        onAStartedWindow(ui ->
        {
            Components.run(() -> ui.setExtendedState(Frame.ICONIFIED | Frame.MAXIMIZED_BOTH));

            Components.drain(5);

            // WHAT THE FIXTURE ACTUALLY GOT: this window is `setResizable(false)` and may refuse the maximized bits, so
            // the second assertion is conditional on it rather than passing on a state nobody set.
            final int arranged = ui.getExtendedState();

            assertEquals(arranged & Frame.ICONIFIED, Frame.ICONIFIED,
                "precondition: the window would not take the iconified state at all, so nothing below "
                + "is a statement about un-minimising it");

            MainWindow.comeToTheForeground(ui);

            Components.drain(5);

            assertEquals(ui.getExtendedState() & Frame.ICONIFIED, 0,
                "the window is still iconified after being asked to come to the front, and an "
                + "iconified window cannot be activated at all");

            // ONLY WHERE THE FIXTURE COULD SET IT; a window that can be maximized will exercise this half.
            if ((arranged & Frame.MAXIMIZED_BOTH) != 0)
            {
                assertEquals(ui.getExtendedState() & Frame.MAXIMIZED_BOTH,
                    Frame.MAXIMIZED_BOTH,
                    "coming to the front un-maximised a window somebody had maximised - the two states "
                    + "share one field, and this one is not ours to change");
            }
        });
    }

    /**
     * It does NOT take the caret back from something that already has it (alt-tabbing away from a half-typed station
     * name and back), so `focusTheKeyboard` is conditional.  The `KeyboardFocusManager` answers null for windows the
     * OS has not focused, so a fake that answers is installed, restored before the window is disposed.  A window the OS
     * has not focused also ignores `requestFocusInWindow`, so the focus owner alone cannot show the keyboard being
     * asked for: the tabbed pane is swapped for one that counts the asks, and a press with nothing typed shows the
     * count can move.
     *
     * MUTATION: delete the `isDescendingFrom` early return from `focusTheKeyboard`.
     */
    @Test(timeOut = 300000)
    public void testComingBackToTheWindowDoesNotTakeTheCaretBack() throws Exception
    {
        onAStartedWindow(ui ->
        {
            // The log area, or a box: both can be clicked into
            final Component typing = Components.find(ui.getContentPane(), JTextComponent.class,
                c -> c.isFocusable() && c.isEnabled());

            assertNotNull(typing,
                "nothing in this window can be typed into, so there is no caret to steal - the "
                + "fixture is wrong, not the window");

            // Its tab first: a component of a tab that is not showing is refused the keyboard
            Components.select(typing);
            Components.drain(5);
            Components.run(typing::requestFocusInWindow);

            Components.drain(5);

            assertSame(ui.getMostRecentFocusOwner(), typing,
                "precondition: the caret is supposed to be somewhere other than the keyboard");

            final KeyboardFocusManager real = KeyboardFocusManager.getCurrentKeyboardFocusManager();
            final JTabbedPane keyboard = MainWindow.keyboard(ui);
            final AtomicReference<Component> owner = new AtomicReference<>(typing);
            final AtomicInteger asked = new AtomicInteger();

            try
            {
                KeyboardFocusManager.setCurrentKeyboardFocusManager(new DefaultKeyboardFocusManager()
                {
                    @Override
                    public Component getFocusOwner()
                    {
                        return owner.get();
                    }
                });

                Components.run(() -> MainWindow.set(ui, "KeyboardTab", new JTabbedPane()
                {
                    @Override
                    public boolean requestFocusInWindow()
                    {
                        asked.incrementAndGet();

                        return false;
                    }
                }));

                MainWindow.focusTheKeyboard(ui);

                Components.drain(5);

                assertEquals(asked.get(), 0, "coming back to the window asked for the keyboard while "
                    + typing.getClass().getName() + " was being typed in");

                assertSame(ui.getMostRecentFocusOwner(), typing,
                    "coming back to the window took the keyboard away from "
                    + typing.getClass().getName() + ", which already had it - so anybody who alt-tabs "
                    + "away from a half-typed name and back loses their place, which is a worse fault "
                    + "than the one being fixed");

                // THE CONTROL: with nothing being typed, the same call does ask, so the count above could have moved
                owner.set(null);

                MainWindow.focusTheKeyboard(ui);

                assertEquals(asked.get(), 1, "precondition: coming back with nothing being typed did not ask for the"
                    + " keyboard, so this cannot see it held back");
            }
            finally
            {
                Components.run(() -> MainWindow.set(ui, "KeyboardTab", keyboard));

                KeyboardFocusManager.setCurrentKeyboardFocusManager(real);
            }
        });
    }

    /**
     * `display()` does not take the topmost flag off after showing the window (OB-170): showing is asynchronous, so a
     * restore on the next line would remove the style before the window manager acted.  No behavioral test can hold
     * this; it is pinned in the source, as `testTheWindowAttachesItsRefreshCallback` does.
     */
    @Test
    public void testDisplayDoesNotUndoTheTopmostTrickItDependsOn() throws Exception
    {
        // The method, comments blanked, so a search of the raw text does not find `setAlwaysOnTop` in the explanation.
        String display = SourceOf.withoutComments(SourceOf.declaration("public void display()"));

        int shows = display.indexOf("setVisible(true);");

        assertTrue(shows > 0, "display() no longer shows the window");

        String afterTheShow = display.substring(shows);

        assertFalse(afterTheShow.contains("setAlwaysOnTop"),
            "display() takes the always-on-top flag off after showing the window.  That flag is how "
            + "the window gets the foreground at all when a splash has already spent the process's one "
            + "chance at it, and removing it in the same breath as the show is what left the keyboard "
            + "dead on start-up through six attempts at fixing something else.  The restore belongs to "
            + "takeTheKeyboard's raise, which holds it long enough to be used.  What display() says "
            + "after the show:\n" + afterTheShow);
    }

    /**
     * The menu bar is grayed out for as long as the connecting notice is up (OB-170).  Exactly the ones it took are
     * switched back, since several menus are off by state.  Neither method shows anything, so this can run in a
     * battery.
     *
     * MUTATION this catches: `ungreyTheMenus` walking the menu bar instead of its own list.
     */
    @Test(timeOut = 300000)
    public void testTheMenusAreGreyedWhileTheWindowIsConnecting() throws Exception
    {
        Display.needed("the menu bar is on a window");

        // A window that never had a model, as it is while it connects
        final TrainControlUI ui = SandboxedWindow.build();

        try
        {
            JMenuBar bar = ui.getJMenuBar();

            assertNotNull(bar, "the window has no menu bar, so this proves nothing");

            assertTrue(bar.getMenuCount() > 1, "one menu is not a menu bar");

            // One that is already off, so the restore has something it could get wrong.
            JMenu alreadyOff = bar.getMenu(bar.getMenuCount() - 1);

            Components.run(() -> alreadyOff.setEnabled(false));

            List<JMenu> wereOn = new ArrayList<>();

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                if (bar.getMenu(i) != null && bar.getMenu(i).isEnabled()) wereOn.add(bar.getMenu(i));
            }

            assertFalse(wereOn.isEmpty(), "every menu was already off, so greying them proves nothing");

            // GRAYED.
            MainWindow.grayTheMenus(ui, true);

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                JMenu menu = bar.getMenu(i);

                if (menu == null) continue;

                assertFalse(menu.isEnabled(),
                    "the " + menu.getText() + " menu is still live while the window says it is "
                    + "connecting, and everything in it commands a model that does not exist yet");
            }

            // AND BACK, EXACTLY.
            MainWindow.grayTheMenus(ui, false);

            for (JMenu menu : wereOn)
            {
                assertTrue(menu.isEnabled(),
                    "the " + menu.getText() + " menu never came back after the connect, so the "
                    + "application starts with a menu bar it cannot use");
            }

            assertFalse(alreadyOff.isEnabled(),
                "a menu that was switched off before the notice went up was switched ON by taking it "
                + "down - so whatever state had disabled it has been overruled by the start-up");
        }
        finally
        {
            Components.run(ui::dispose);
        }
    }

    /**
     * The floor: at least one of this class's claims was actually asked.  A class where every claim skips reports green
     * while asking nothing.  Asked of the RESULTS rather than a counter, which was incremented at only one of the skip
     * gates; filtered to this class, because a run of several classes shares one context.
     */
    @AfterClass(alwaysRun = true)
    public static void testSomethingWasActuallyAsked(ITestContext context)
    {
        int passed = 0;

        for (ITestResult result : context.getPassedTests().getAllResults())
        {
            if (result.getTestClass().getRealClass() == testTheWindowTakesTheKeyboard.class) passed++;
        }

        if (passed == 0)
        {
            throw new AssertionError("every claim in this class skipped, so it reported green having"
                + " asked nothing: this desktop would not give a window the keyboard at all (OP2-C8)");
        }
    }
}
