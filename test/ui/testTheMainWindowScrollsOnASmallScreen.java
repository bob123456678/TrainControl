package ui;

import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.util.Collections;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JMenuBar;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.RepaintManager;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.Display;
import support.Keys;
import support.LayoutSandbox;
import support.MainWindow;
import support.Reflect;
import support.SandboxedWindow;
import support.Scenario;
import support.Teardown;
import support.TestStation;

/**
 * The main window, which cannot be resized, gets scroll bars on a screen too small for it and has none on any other
 * (OB-801).  The screens are the claim's own, so the computer's may be of any size.
 */
public class testTheMainWindowScrollsOnASmallScreen
{
    /** Full HD at 200%, with a taskbar of 40. */
    private static final Rectangle SMALL = new Rectangle(0, 0, 960, 540);
    private static final Rectangle LARGE = new Rectangle(0, 0, 1920, 1080);

    private LayoutSandbox sandbox;
    private MarklinControlStation model;
    private TrainControlUI ui;
    private JComponent content;
    private volatile Rectangle screen;
    private boolean echoWas;

    @BeforeMethod
    public void open() throws Exception
    {
        Display.needed("the main window needs a display");

        // The station confirms what it is sent, the power too
        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));
        model = TestStation.simulatedInDebug();
        screen = LARGE;

        ui = Components.onTheEventThread(() -> new TrainControlUI()
        {
            @Override
            protected Map<Rectangle, Insets> screens()
            {
                return Collections.singletonMap(screen, new Insets(0, 0, 40, 0));
            }
        });
        SandboxedWindow.wire(ui, model);
        content = (JComponent) ui.getContentPane();
    }

    @AfterMethod(alwaysRun = true)
    public void close() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;
        Teardown.close(sandbox, model, ui);
    }

    /** The window shown on this screen, as the start does. */
    private void shownOn(Rectangle on)
    {
        screen = on;
        Components.run(ui::display);
        Components.settle();
    }

    /**
     * On a small screen the window fits it beside the taskbar, and every part can be scrolled to: the far corners are,
     * Power OFF in one of them, with the menus in place throughout.
     *
     * MUTATION: in `TrainControlUI.display`, leave out `fitTheScreen()`; or in `scrolling`, leave out `setPreferredSize`;
     * or in `fitTheScreen`, leave out `keepOnTheScreen`.
     */
    @Test
    public void testASmallScreenScrollsToEveryPart() throws Exception
    {
        shownOn(SMALL);

        assertEquals(ui.getBounds(), new Rectangle(0, 0, 960, 500), "the window beside the taskbar");
        assertEquals(content.getSize(), content.getPreferredSize(), "the content keeps its own size");
        assertTrue(content.getWidth() > 1000, "precondition: the content is wider than the screen: " + content.getSize());

        final JComponent powerOff = MainWindow.part(ui, "PowerOff");
        final JMenuBar menus = ui.getJMenuBar();
        final Point menusAt = Components.onTheEventThread(menus::getLocationOnScreen);

        assertFalse(whollyShown(powerOff), "precondition: Power OFF is not all on the screen at first");
        scrollTo(Integer.MAX_VALUE, 0);
        assertTrue(whollyShown(powerOff), "Power OFF cannot be scrolled to");
        scrollTo(Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertTrue(content.getVisibleRect().contains(content.getWidth() - 1, content.getHeight() - 1),
            "the last corner cannot be scrolled to: " + content.getVisibleRect());
        assertEquals(Components.onTheEventThread(menus::getLocationOnScreen), menusAt, "the menus scrolled away");
        assertTrue(menus.isShowing(), "the menus are gone");
    }

    /**
     * A screen too small in one direction only gets the one bar: the other direction makes room for its width.
     *
     * MUTATION: in `fitTheScreen`, take `UIManager.getInt("ScrollBar.width")` for the bar's width, which is less than it is.
     */
    @Test
    public void testOneDirectionTooSmallGetsOneBar() throws Exception
    {
        for (Rectangle small : new Rectangle[] {new Rectangle(0, 0, 900, 2000), new Rectangle(0, 0, 2000, 500)})
        {
            shownOn(small);

            final JScrollPane bars = (JScrollPane) ui.getContentPane();
            final boolean narrow = small.width < small.height;

            assertEquals(bars.getHorizontalScrollBar().isShowing(), narrow, "the bar below on " + small);
            assertEquals(bars.getVerticalScrollBar().isShowing(), !narrow, "the bar at the side on " + small);
        }
    }

    /**
     * Scrolled to the far end, the keys drive trains as ever and scroll nothing: Escape cuts the power, the arrows set
     * the speed.  The bars never take the focus.
     *
     * MUTATION: in `TrainControlUI.scrolling`, leave out `setInputMap`, or `setFocusable(false)`.
     */
    @Test
    public void testTheKeysWorkWhateverIsScrolled() throws Exception
    {
        shownOn(SMALL);

        final JScrollPane bars = (JScrollPane) ui.getContentPane();
        final JComponent tab = MainWindow.part(ui, "KeyboardTab");

        for (int at : new int[] {0, Integer.MAX_VALUE, 30})
        {
            scrollTo(at, at);

            final Point was = bars.getViewport().getViewPosition();

            Components.run(model::go);
            assertTrue(Components.waitFor(model::getPowerState, 5000), "precondition: the power is on");
            Keys.press(tab, KeyEvent.VK_DOWN);
            Keys.press(tab, KeyEvent.VK_ESCAPE);

            assertTrue(Components.waitFor(() -> !model.getPowerState(), 5000), "Escape did not cut the power");
            assertEquals(bars.getViewport().getViewPosition(), was, "a key scrolled the window");
        }

        assertNull(bars.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT), "the bars take the arrow keys");

        for (JScrollBar bar : new JScrollBar[] {bars.getHorizontalScrollBar(), bars.getVerticalScrollBar()})
        {
            assertFalse(bar.isFocusable(), "a bar takes the focus");
        }
    }

    /**
     * On a screen that holds it the window is as it was built, with no bars, whenever it is asked again, and so it is
     * where only the frame's borders lie off the screen; moved to a small one it scrolls, and back on the large one it is
     * whole again.
     *
     * MUTATION: in `TrainControlUI.moveHasRested`, leave out `fitTheScreen`; or in that, the borders, or the
     * branch that takes the bars away.
     */
    @Test
    public void testAMoveToAnotherScreenAsksAgain() throws Exception
    {
        shownOn(LARGE);

        final Dimension was = ui.getSize();
        assertSame(ui.getContentPane(), content, "bars on a large screen");

        askAgain();
        assertSame(ui.getContentPane(), content, "bars on a large screen asked again");
        assertEquals(ui.getSize(), was);

        final Insets borders = ui.getInsets();
        assertTrue(borders.left + borders.right > 0, "precondition: the frame has borders");
        screen = new Rectangle(0, 0, was.width - borders.left - borders.right, was.height - borders.bottom + 40);
        askAgain();
        assertSame(ui.getContentPane(), content, "bars though all but the borders fits");
        assertEquals(ui.getSize(), was);

        screen = SMALL;
        Components.run(() -> ui.setLocation(1, 0));
        assertTrue(Components.waitFor(() -> ui.getContentPane() instanceof JScrollPane, 10000), "no bars on the small screen");
        Components.settle();
        assertEquals(ui.getSize(), new Dimension(960, 500));

        screen = LARGE;
        Components.run(() -> ui.setLocation(2, 0));
        assertTrue(Components.waitFor(() -> ui.getContentPane() == content, 10000), "the bars stayed on the large screen");
        Components.settle();
        assertEquals(ui.getSize(), was, "the window did not get its size back");
    }

    /**
     * Once a move has rested the whole window is drawn again: with Java 9 and later on a scaled display, a part that
     * comes back from beyond the screen's edge can keep a white row (OB-853), which only the screen shows.
     *
     * MUTATION: in `TrainControlUI.moveHasRested`, leave out `super`; or in `PositionAwareJFrame`'s, `repaint`.
     */
    @Test
    public void testAMoveDrawsTheWholeWindowAgain() throws Exception
    {
        shownOn(LARGE);

        final java.util.concurrent.atomic.AtomicBoolean whole = new java.util.concurrent.atomic.AtomicBoolean();
        final RepaintManager was = RepaintManager.currentManager(ui);

        try
        {
            Components.run(() -> RepaintManager.setCurrentManager(new RepaintManager()
            {
                @Override
                public void addDirtyRegion(java.awt.Window window, int x, int y, int w, int h)
                {
                    if (window == ui && x == 0 && y == 0 && w == ui.getWidth() && h == ui.getHeight()) whole.set(true);
                    super.addDirtyRegion(window, x, y, w, h);
                }
            }));
            Components.run(() -> ui.setLocation(ui.getX() + 1, ui.getY()));
            assertTrue(Components.waitFor(whole::get, 5000), "the window was not drawn again after the move");
        }
        finally
        {
            Components.run(() -> RepaintManager.setCurrentManager(was));
        }
    }

    /**
     * The wheel over a part that does not scroll by itself, such as a speed slider, scrolls the window and leaves the
     * slider as it is.
     *
     * MUTATION: put the content in a plain panel instead of the scroll pane in `TrainControlUI.scrolling`.
     */
    @Test
    public void testTheWheelOverASliderScrollsTheWindow() throws Exception
    {
        shownOn(SMALL);

        final JScrollPane bars = (JScrollPane) ui.getContentPane();
        final javax.swing.JSlider slider = MainWindow.part(ui, "SpeedSlider");
        final int speed = slider.getValue();

        Components.run(() -> slider.dispatchEvent(new MouseWheelEvent(slider, MouseWheelEvent.MOUSE_WHEEL,
            System.currentTimeMillis(), 0, 5, 5, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1)));
        assertTrue(bars.getVerticalScrollBar().getValue() > 0, "the wheel did not scroll the window");
        assertEquals(slider.getValue(), speed, "the wheel moved the slider");
    }

    /**
     * The window stands on the screen with the connecting notice before it is ready: a move that rests meanwhile does not
     * take the notice for the content, and the bars come with the window (OB-853).
     *
     * MUTATION: in `TrainControlUI.fitTheScreen`, take out `contentBehindTheNotice != null`.
     */
    @Test
    public void testAMoveBehindTheConnectingNoticeLeavesTheBarsToTheWindow() throws Exception
    {
        screen = SMALL;
        Components.run(() -> ui.showConnecting("Connecting"));
        askAgain();
        Components.run(ui::display);
        Components.settle();

        assertTrue(ui.getContentPane() instanceof JScrollPane, "the window came up cut off, with no bars");
        assertEquals(ui.getSize(), new Dimension(960, 500));
    }

    /** What a move asks once it has rested. */
    private void askAgain()
    {
        Components.run(() -> Reflect.call(TrainControlUI.class, ui, "moveHasRested"));
    }

    /** The bars so far, or as far as they go. */
    private void scrollTo(int right, int down)
    {
        final JScrollPane bars = (JScrollPane) ui.getContentPane();

        Components.run(() ->
        {
            bars.getHorizontalScrollBar().setValue(right);
            bars.getVerticalScrollBar().setValue(down);
        });
    }

    private static boolean whollyShown(JComponent part)
    {
        return Components.onTheEventThread(() -> part.getVisibleRect().getSize().equals(part.getSize()));
    }
}
