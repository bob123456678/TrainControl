package core;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import javax.swing.Icon;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.DeviceTile;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import org.traincontrol.marklin.MarklinFeedback;
import support.Reflect;
import support.SourceOf;

/**
 * Track diagram tile refreshing, across the two threads that drive it.
 *
 * Tiles are registered from the EDT as diagram windows open and pages are switched, and refreshed from
 * a Central Station message thread whenever a device changes state.  Two defects came out of that:
 *
 *   - the tile collection was a plain HashSet, and MarklinFeedback additionally spawned a thread per
 *     refresh, so iteration and registration raced.  The ConcurrentModificationException surfaced inside
 *     a thread nobody joined, so those tiles just silently stopped refreshing
 *   - LayoutLabel's temporary change-highlight applied its icon from a raw thread, mutating a Swing
 *     component off the EDT - the one place in that class which did not marshal its work
 *
 * Requires a display (the station's window), like testAutonomyPathValidation.
 */
public class testLayoutTiles
{
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    private static Thread.UncaughtExceptionHandler previousHandler;

    private static final Accessory.accessoryDecoderType MM2 = Accessory.accessoryDecoderType.MM2;

    // Tiles pinned to a visible parent (never pruned) - these make each iteration long enough to race
    private static final int FILLER_TILES = 8000;

    // Tiles on a hidden parent - updateTiles prunes these, and the adder thread puts them back, which
    // is what produces the sustained structural modification during iteration
    private static final int CHURN_TILES = 4000;

    private static support.LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Before init(), not after: init() reads TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF as soon as showUI constructs
        // the real window, so a later sandbox protects nothing: the window could write to Adam's own railway (OB-111)
        // or raise a modal "create a track diagram?" prompt that no test here will click, stalling the battery.
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulatedWithWindowInDebug();
        model.setNetworkCommState(false);

        ui = (TrainControlUI) model.getGUI();
        assertNotNull(ui, "the UI must be available for these tests");

        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler);

        if (sandbox != null) sandbox.close();
    }

    // B9 - MarklinFeedback.updateTiles races with addTile

    /**
     * Structural half, deterministic: the tile collection must be thread-safe, because addTile is
     * called from the EDT while updateTiles iterates from a Central Station message thread.  It used to
     * be a plain HashSet.
     */
    @Test
    public void testTileCollectionIsThreadSafe() throws Exception
    {
        MarklinFeedback fb = new MarklinFeedback(model, 8901, null);

        Object tiles = Reflect.get(MarklinFeedback.class, fb, "tiles");

        assertFalse(tiles instanceof HashSet,
            "tiles must not be a plain HashSet - " + tiles.getClass().getName());
    }

    /**
     * Behavioral half: run the real production shapes against each other - repeated updateTiles()
     * calls, as the CS feedback path does, while tiles are added, as the EDT does when a track diagram
     * window opens or a page is switched.  Neither may fail.
     *
     * This used to throw ConcurrentModificationException, inside a thread MarklinFeedback created and
     * never joined - so in production that thread simply died and those tiles stopped refreshing, with
     * nothing reported.  A default uncaught-exception handler is installed here to catch any such
     * escape, since a failure in a spawned thread would otherwise pass silently.
     */
    @Test
    public void testConcurrentUpdateAndAddIsSafe() throws Exception
    {
        final MarklinFeedback fb = new MarklinFeedback(model, 8902, null);
        final AtomicReference<Throwable> captured = new AtomicReference<>();

        Thread.setDefaultUncaughtExceptionHandler((t, e) ->
        {
            if (e instanceof ConcurrentModificationException)
            {
                captured.compareAndSet(null, e);
            }
        });

        final JPanel visibleParent = new JPanel();
        final org.traincontrol.gui.widgets.PositionAwareJFrame closedParent =
            new org.traincontrol.gui.widgets.PositionAwareJFrame();
        closedParent.dispose();

        assertTrue(visibleParent.isVisible(), "filler tiles must never be pruned");
        assertTrue(closedParent.isClosed(), "churn tiles must be pruned by updateTiles");

        // A null component keeps LayoutLabel cheap - updateImage() is a no-op for it, which isolates
        // the test to the collection access itself.
        final List<LayoutLabel> churn = new ArrayList<>();

        SwingUtilities.invokeAndWait(() ->
        {
            for (int i = 0; i < FILLER_TILES; i++)
            {
                fb.addTile(new LayoutLabel(null, visibleParent, 30, ui, false));
            }

            for (int i = 0; i < CHURN_TILES; i++)
            {
                churn.add(new LayoutLabel(null, closedParent, 30, ui, false));
            }
        });

        final AtomicBoolean stop = new AtomicBoolean(false);

        // Continuously re-inserts the churn tiles.  Because updateTiles prunes them (their window is
        // closed), each re-insert is a genuine structural modification of the set.
        Thread adder = new Thread(() ->
        {
            while (!stop.get())
            {
                for (LayoutLabel l : churn)
                {
                    if (stop.get())
                    {
                        return;
                    }

                    fb.addTile(l);
                }
            }
        });

        adder.setDaemon(true);
        adder.start();

        long deadline = System.currentTimeMillis() + 10000;
        int rounds = 0;

        while (System.currentTimeMillis() < deadline)
        {
            fb.updateTiles();
            rounds++;

            if (captured.get() != null)
            {
                break;
            }
        }

        stop.set(true);
        adder.join(2000);

        assertTrue(rounds > 10, "the test should have completed several refresh rounds (was " + rounds + ")");

        assertNull(captured.get(),
            "concurrent updateTiles()/addTile() must not fail - " + captured.get());
    }

    /** A main window square as a grid registers it: on page "tiles", at its component's place. */
    private static LayoutLabel square(LayoutDiagramComponent c, JPanel window)
    {
        LayoutLabel label = new LayoutLabel(c, window, 30, ui, false);

        label.setAutonomySquare("tiles", c.getX(), c.getY());
        return label;
    }

    /**
     * A device given the label of a grid built again drops every label of the same square in the same window that is no
     * longer displayable (two here, each registered while still displayed), and keeps the labels of the next square, of
     * another window, one still displayed, and a tile that is no label.
     *
     * MUTATION: in `LayoutLabel.replaces`, leave out `sharesWindowWith`, `isSameSquareAs`, `!isDisplayable()` or the
     * `instanceof` check; leave out the `DeviceTile.forgetReplaced` call in `MarklinFeedback.addTile`; or `return` after
     * the first `i.remove()` in `DeviceTile.forgetReplaced`; and this fails.
     */
    @Test
    public void testARebuiltSquareDropsTheLabelItReplaces() throws Exception
    {
        MarklinFeedback fb = new MarklinFeedback(model, 8903, null);
        LayoutDiagramComponent at = new LayoutDiagramComponent(LayoutDiagramComponent.componentType.STRAIGHT, 2, 3, 0, 0,
            12, 11, MM2);
        LayoutDiagramComponent next = new LayoutDiagramComponent(LayoutDiagramComponent.componentType.STRAIGHT, 3, 3, 0,
            0, 13, 11, MM2);
        JPanel window = new JPanel();
        AtomicReference<javax.swing.JFrame> screen = new AtomicReference<>();
        List<LayoutLabel> before = new ArrayList<>();
        AtomicReference<LayoutLabel> arriving = new AtomicReference<>();
        DeviceTile stranger = new DeviceTile()
        {
            @Override
            public void updateImage(boolean highlight)
            {
            }

            @Override
            public boolean isParentVisible()
            {
                return true;
            }

            @Override
            public boolean replaces(DeviceTile older)
            {
                return false;
            }
        };

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                before.add(square(at, window));
                before.add(square(at, window));
                before.add(square(next, window));
                before.add(square(at, new JPanel()));
                before.add(square(at, window));
                screen.set(new javax.swing.JFrame());
                screen.get().add(before.get(0));
                screen.get().add(before.get(1));
                screen.get().add(before.get(4));
                screen.get().addNotify();

                for (LayoutLabel l : before) fb.addTile(l);

                fb.addTile(stranger);
                screen.get().remove(before.get(0));
                screen.get().remove(before.get(1));

                arriving.set(square(at, window));
                fb.addTile(arriving.get());
            });

            assertTrue(before.get(4).isDisplayable() && !before.get(0).isDisplayable() && !before.get(1).isDisplayable(),
                "precondition: one label of the square is displayed, two are not");

            java.util.Collection<?> tiles = (java.util.Collection<?>) Reflect.get(MarklinFeedback.class, fb, "tiles");

            assertFalse(tiles.contains(before.get(0)), "the first replaced label of the square was kept");
            assertFalse(tiles.contains(before.get(1)), "the second replaced label of the square was kept");
            assertTrue(tiles.contains(before.get(2)), "the next square's label was dropped");
            assertTrue(tiles.contains(before.get(3)), "another window's label of the square was dropped");
            assertTrue(tiles.contains(before.get(4)), "the displayed label of the square was dropped");
            assertTrue(tiles.contains(stranger), "a tile that is no label was dropped");
            assertTrue(tiles.contains(arriving.get()), "the arriving label is not registered");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                if (screen.get() != null) screen.get().dispose();
            });
        }
    }


    /**
     * The two highlights do not put each other's stale picture back: the accessory highlight in `setImage` (2.25 s) and
     * the route editor's *Highlight on Diagram* flash (5 s) each restore the icon they captured, so a switch thrown
     * during a flash ended up drawn as BEFORE it was thrown.  Both orders are asked.
     */
    @Test
    public void testTheFlashAndTheAccessoryHighlightDoNotUndoEachOther() throws Exception
    {
        // WHAT IS ASKED IS WHICH RESTORE IS STILL ARMED, not which picture is showing.  A tile's image is made on a
        // worker and set through invokeLater, so the icon at a given instant on a bare label is not something to pin;
        // what goes wrong is a timer left holding a picture that has since been overtaken, and that is what is here.

        // ONE: the flash is up and the accessory changes.  The flash holds the position the switch was in BEFORE it
        // was thrown, so it must be given up rather than allowed to restore over the new picture.
        LayoutLabel label = warmedSignalLabel();

        SwingUtilities.invokeAndWait(() -> label.flashHighlight());

        assertTrue(label.isFlashOutstanding(), "precondition: the flash did not start");

        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        // THE HIGHLIGHT IS LAID ON IN A LATER PASS: setImage queues its work with invokeLater, so the call above has
        // only queued it.
        assertTrue(awaitHighlight(label),
            "precondition: the accessory change did not highlight the tile, so nothing below is tested");

        assertFalse(label.isFlashOutstanding(),
            "the flash is still armed after the accessory changed, so it will draw the switch in the position it was"
            + " in before it was thrown - and leave it that way until that accessory changes again");

        // TWO: the accessory highlight is up and a flash starts.  The flash must capture the tile's own picture, not
        // the yellow-washed copy of it - so the highlight is ended first and only one restore is ever outstanding.
        LayoutLabel second = warmedSignalLabel();

        SwingUtilities.invokeAndWait(() -> second.updateImage(true));

        assertTrue(awaitHighlight(second), "precondition: the accessory highlight never went up");

        SwingUtilities.invokeAndWait(() -> second.flashHighlight());

        assertTrue(second.isFlashOutstanding(), "precondition: the flash did not start");

        assertFalse(second.isAccessoryHighlightOutstanding(),
            "the accessory highlight is still armed under the flash, so the flash captured the washed picture and"
            + " will put it back - the tile stays yellow until that accessory changes again");

        SwingUtilities.invokeAndWait(() -> second.endFlash());
    }

    /**
     * How long an accessory highlight is held for, as `LayoutLabel` holds it: asked of its private
     * `HIGHLIGHT_DURATION` rather than restated, so the bounds below follow a change to the hold.
     *
     * Named here because the test below turns on the second drive landing inside it.
     */
    private static final long HIGHLIGHT_HOLD_MS = highlightHold();

    /**
     * @return LayoutLabel's HIGHLIGHT_DURATION, in milliseconds
     */
    private static long highlightHold()
    {
        try
        {
            java.lang.reflect.Field hold = Reflect.field(LayoutLabel.class, "HIGHLIGHT_DURATION");

            return hold.getInt(null);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException("LayoutLabel has no HIGHLIGHT_DURATION to ask", e);
        }
    }

    /**
     * A second accessory highlight stops the first, so only one restore fires: the first timer would otherwise fire
     * part-way through the second highlight and put the plain icon back.  Counted, since what distinguishes the two is
     * how many restores happen.
     */
    @Test
    public void testASecondHighlightStopsTheFirstsRestore() throws Exception
    {
        LayoutLabel label = warmedSignalLabel();

        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        assertTrue(awaitHighlight(label), "precondition: the first highlight never went up");

        int before = label.accessoryRestores();

        // The second drive has to land inside the first highlight (HIGHLIGHT_HOLD_MS, 2250 ms): on a slow machine the
        // first timer would already have fired and the assertion would see two restores with the fix in place.  So the
        // window is measured, and a machine too slow to make it says so and skips.
        long armed = System.currentTimeMillis();

        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        assertTrue(awaitHighlight(label), "precondition: the second highlight never went up");

        long took = System.currentTimeMillis() - armed;

        if (took >= HIGHLIGHT_HOLD_MS)
        {
            throw new org.testng.SkipException(
                "this machine took " + took + " ms to put the second highlight up, and the first one's"
                + " hold is only " + HIGHLIGHT_HOLD_MS + " ms - so the first restore has already fired"
                + " and there is no superseded timer left to ask about");
        }

        // Long enough for BOTH timers to have fired, if both were still armed: the first hold, the 350 ms the second
        // drive came after it, and a margin.
        Thread.sleep(HIGHLIGHT_HOLD_MS + 950);

        SwingUtilities.invokeAndWait(() -> { });

        int restores = label.accessoryRestores() - before;

        assertEquals(restores, 1,
            "the tile was put back " + restores + " times after the second highlight went up; two means the first"
            + " highlight's timer was left running and fired over the second one, and none means the second"
            + " highlight never ended");
    }

    /**
     * And the second highlight is DRAWN (OB-333, OB-334): a square changed again while its first highlight is up must
     * keep the new yellow.  The test above counts restores; this one looks at the picture.
     *
     * MUTATION: end the first highlight after laying the second's yellow again, and this fails.
     */
    @Test
    public void testASecondHighlightIsDrawnYellow() throws Exception
    {
        LayoutLabel label = warmedSignalLabel();

        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        assertTrue(awaitHighlight(label), "precondition: the first highlight never went up");

        final javax.swing.Icon first = label.getIcon();

        assertTrue(yellowIn(first) > 0, "precondition: the first highlight is not yellow, so the second proves nothing");

        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        // the second picture is set through invokeLater: waited for, as a different icon from the first highlight's
        long deadline = System.currentTimeMillis() + 5000;

        while (label.getIcon() == first && System.currentTimeMillis() < deadline)
        {
            SwingUtilities.invokeAndWait(() -> { });
            Thread.sleep(20);
        }

        SwingUtilities.invokeAndWait(() -> { });

        assertTrue(label.isAccessoryHighlightOutstanding(), "precondition: the second highlight is not armed");

        assertTrue(yellowIn(label.getIcon()) > 0, "a square changed again while its first highlight was up shows no"
            + " yellow, though a highlight is armed - Adam: \"when autonomy is running, I don't see yellow highlights for"
            + " switches and signals on my track diagram\"");
    }

    /** How many pixels of an icon the highlight's yellow is on. */
    private static int yellowIn(javax.swing.Icon icon)
    {
        if (!(icon instanceof javax.swing.ImageIcon)) return 0;

        java.awt.Image image = ((javax.swing.ImageIcon) icon).getImage();

        java.awt.image.BufferedImage drawn = new java.awt.image.BufferedImage(icon.getIconWidth(), icon.getIconHeight(),
            java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = drawn.createGraphics();

        try
        {
            g.drawImage(image, 0, 0, null);
        }
        finally
        {
            g.dispose();
        }

        int n = 0;

        for (int x = 0; x < drawn.getWidth(); x++)
        {
            for (int y = 0; y < drawn.getHeight(); y++)
            {
                int argb = drawn.getRGB(x, y);
                int a = (argb >>> 24), r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, b = argb & 0xFF;

                if (a > 60 && r > 200 && gr > 200 && b < 160) n++;
            }
        }

        return n;
    }

    /**
     * A sensor square with no sensor bound describes itself with nothing rather than throwing (OB-401).
     *
     * MUTATION: drop the null check in toSimpleString's feedback branch, and this throws a NullPointerException.
     */
    @Test
    public void testASensorSquareWithNoSensorDescribesItself() throws Exception
    {
        LayoutDiagramComponent sensor = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.FEEDBACK, 0, 0, 0, 0, 7, 12, MM2);

        assertNull(sensor.getFeedback(), "precondition: no sensor is bound");
        assertEquals(sensor.toSimpleString(), "", "the description of a square with no sensor");
    }

    /**
     * Any square whose picture is replaced gives up an outstanding flash, not only a switch or signal: a switch thrown
     * by clicking its own flashed tile skips the accessory branch, and the route editor flashes squares such as an s88
     * named by a condition.  Asked of a FEEDBACK square, which takes no accessory branch.
     */
    @Test
    public void testAnyReplacedPictureGivesUpAnOutstandingFlash() throws Exception
    {
        final LayoutDiagramComponent sensor = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.FEEDBACK, 0, 0, 0, 0, 7, 12, MM2);

        final JPanel parent = new JPanel();
        final AtomicReference<LayoutLabel> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> ref.set(new LayoutLabel(sensor, parent, 30, ui, false)));

        final LayoutLabel label = ref.get();

        long deadline = System.currentTimeMillis() + 10000;

        while (label.getIcon() == null && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

        assertNotNull(label.getIcon(), "the sensor tile never drew");

        SwingUtilities.invokeAndWait(() -> label.flashHighlight());

        assertTrue(label.isFlashOutstanding(), "precondition: the flash did not start");

        // THE PICTURE IS REPLACED.  `updateImage(false)` returns without doing anything unless the image NAME changed,
        // and a bare feedback component with nothing bound to it always draws the same picture, so that proves nothing.
        // `updateImage(true)` replaces it, which is what an occupancy change does; a FEEDBACK square takes no
        // accessory-highlight branch at all, so what is tested is the path that branch does not cover.
        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        assertFalse(label.isAccessoryHighlightOutstanding(),
            "precondition: this square took the accessory-highlight branch, so it is not the path this is for");

        // BOUNDED WELL INSIDE THE FLASH'S OWN HOLD, which is HIGHLIGHT_DURATION - 2250 ms today.
        // A flash that merely timed out cannot pass this, and the elapsed time is asserted below so that
        // a slow machine says so rather than passing for the wrong reason.
        long waitingFrom = System.currentTimeMillis();

        long armed = waitingFrom + HIGHLIGHT_HOLD_MS / 2;

        while (label.isFlashOutstanding() && System.currentTimeMillis() < armed)
        {
            Thread.sleep(20);
        }

        long waited = System.currentTimeMillis() - waitingFrom;

        assertFalse(label.isFlashOutstanding(),
            "the flash is still armed after this square was redrawn, so it will put the old picture back - a sensor"
            + " drawn clear under a standing train, or a switch drawn in the position it was thrown out of");

        assertTrue(waited < HIGHLIGHT_HOLD_MS - 250,
            "the flash went quiet after " + waited + " ms, which is long enough to be its own " + HIGHLIGHT_HOLD_MS
            + " ms hold running"
            + " out rather than the redraw giving it up");
    }

    /**
     * Waits for an accessory highlight to go up, a pass or two after `updateImage`.  The timer nulls the field when it
     * fires, so this cannot answer yes about a highlight that ended long ago.
     *
     * @param label the label
     * @return whether it went up
     */
    private static boolean awaitHighlight(LayoutLabel label) throws Exception
    {
        long deadline = System.currentTimeMillis() + 5000;

        while (!label.isAccessoryHighlightOutstanding() && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

        return label.isAccessoryHighlightOutstanding();
    }

    /**
     * A drawn signal tile whose picture has settled: image loaded, one highlight run and expired (on a fresh label the
     * image and overlay land in either order, unlike a drawn diagram).
     *
     * @return the label
     */
    private static LayoutLabel warmedSignalLabel() throws Exception
    {
        LayoutLabel label = drawnSignalLabel();

        SwingUtilities.invokeAndWait(() -> label.updateImage(true));

        awaitHighlight(label);

        // The highlight is 2250 ms and its restore is a Swing Timer; waited out, then confirmed gone rather than
        // assumed gone.
        long deadline = System.currentTimeMillis() + 10000;

        while (label.isAccessoryHighlightOutstanding() && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(50);
        }

        assertFalse(label.isAccessoryHighlightOutstanding(), "the warm-up highlight never ended");

        return label;
    }

    /**
     * Waits for the label's icon to stop being the one it was, because the picture arrives on a worker.
     *
     * @param label the label
     * @param previous what it was showing
     * @return what it is showing now
     */
    private static Icon awaitIconChange(LayoutLabel label, Icon previous) throws Exception
    {
        long deadline = System.currentTimeMillis() + 10000;

        while (label.getIcon() == previous && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

        return label.getIcon();
    }

    /**
     * A signal tile with its picture loaded, on a label that is not an editor's: the highlight branch in `setImage`
     * needs `isSignal()` or `isSwitch()`, `edit == false` and an icon already set (loaded asynchronously).
     *
     * @return the label
     */
    private static LayoutLabel drawnSignalLabel() throws Exception
    {
        final LayoutDiagramComponent component = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SIGNAL, 0, 0, 0, 0, 5, 10, MM2);

        final JPanel parent = new JPanel();
        final AtomicReference<LayoutLabel> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> ref.set(new LayoutLabel(component, parent, 30, ui, false)));

        LayoutLabel label = ref.get();

        long deadline = System.currentTimeMillis() + 10000;

        while (label.getIcon() == null && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

        assertNotNull(label.getIcon(), "the tile's initial icon should have loaded");

        return label;
    }

    /**
     * The exit itself asks every open window, and a route editor holding unsaved typing can refuse it (OB-070).  What
     * is asked is `everyOpenWindowMaySettle`, the decision rather than the predicate under it, with the discard dialog
     * answered through the route editor's test hook.  Here rather than in a class of its own because it needs exactly
     * what this one already opens: the real main window, on a sandbox.
     */
    @Test
    public void testTheExitAsksEveryOpenWindow() throws Exception
    {
        assertFalse(ui.editorWindows().routeEditorHasUnsavedWork(), "precondition: something is already holding unsaved work");

        assertTrue(ui.editorWindows().everyOpenWindowMaySettle(), "precondition: the exit is already blocked by something else");

        final AtomicReference<RouteEditorWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> ref.set(new RouteEditorWindow(ui, null, null)));

        final RouteEditorWindow editor = ref.get();

        Field field = Reflect.field(TrainControlUI.class, "routeEditor");

        Object was = field.get(ui);

        try
        {
            SwingUtilities.invokeAndWait(() -> editor.setVisible(true));

            field.set(ui, editor);

            assertFalse(editor.hasUnsavedWork(), "a window nobody has typed into has nothing to lose");
            assertTrue(ui.editorWindows().everyOpenWindowMaySettle(), "an untouched route editor stopped the exit");

            // WHAT TYPING LOOKS LIKE from outside: the capture door appends a command row, which is one of the six
            // things `stateSignature` covers.
            SwingUtilities.invokeAndWait(() -> editor.appendCommand("Switch 90,turn"));

            assertTrue(editor.hasUnsavedWork(), "a command typed into the route editor is not counted as unsaved work");
            assertTrue(ui.editorWindows().routeEditorHasUnsavedWork(), "the exit cannot see that the route editor has unsaved work");

            RouteEditorWindow.discardAnswerForTest = Boolean.FALSE;

            assertFalse(ui.editorWindows().everyOpenWindowMaySettle(),
                "the exit carries on although the route editor was asked and said no, so the typing goes with the"
                + " process");

            RouteEditorWindow.discardAnswerForTest = Boolean.TRUE;

            assertTrue(ui.editorWindows().everyOpenWindowMaySettle(), "the exit is refused although the route editor said yes");
        }
        finally
        {
            RouteEditorWindow.discardAnswerForTest = null;

            field.set(ui, was);

            SwingUtilities.invokeAndWait(() -> editor.dispose());
        }
    }

    /**
     * The exit brings a minimized route editor back before it asks about its unsaved typing (MT-703): `toFront` does
     * not restore a minimized window.
     *
     * MUTATION: ask without bringing the route editor back, and this fails.
     */
    @Test
    public void testTheExitBringsAMinimisedRouteEditorBackBeforeItAsks() throws Exception
    {
        final AtomicReference<RouteEditorWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> ref.set(new RouteEditorWindow(ui, null, null)));

        final RouteEditorWindow editor = ref.get();

        try
        {
            SwingUtilities.invokeAndWait(() -> editor.setVisible(true));

            SwingUtilities.invokeAndWait(() -> editor.appendCommand("Switch 90,turn"));

            assertTrue(editor.hasUnsavedWork(), "precondition: the route editor has nothing unsaved to ask about");

            SwingUtilities.invokeAndWait(() -> editor.setExtendedState(java.awt.Frame.ICONIFIED));

            long until = System.currentTimeMillis() + 5000;

            while ((editor.getExtendedState() & java.awt.Frame.ICONIFIED) == 0 && System.currentTimeMillis() < until)
            {
                Thread.sleep(50);
            }

            assertTrue((editor.getExtendedState() & java.awt.Frame.ICONIFIED) != 0, "precondition: the route editor would"
                + " not minimise");

            // THE QUESTION ANSWERED through the hook, which stands in for the dialog only
            RouteEditorWindow.discardAnswerForTest = Boolean.TRUE;

            final boolean[] may = new boolean[1];

            SwingUtilities.invokeAndWait(() -> may[0] = editor.maySettleBeforeExit());

            assertTrue(may[0], "precondition: the route editor was answered yes and still stopped the exit");

            assertTrue((editor.getExtendedState() & java.awt.Frame.ICONIFIED) == 0, "the exit left the route editor"
                + " minimised - where the question it owns about its unsaved typing cannot be seen");
        }
        finally
        {
            RouteEditorWindow.discardAnswerForTest = null;

            SwingUtilities.invokeAndWait(() -> editor.dispose());
        }
    }

    /**
     * The route editor notices its route being changed or deleted underneath it: the window is not modal, and Save is a
     * delete-and-re-add of everything it holds, so a toggle made meanwhile is silently undone and after a delete Save
     * fails with no remedy.  Asked of the question Save now puts, on all three states.
     */
    @Test
    public void testTheRouteEditorNoticesItsRouteMoving() throws Exception
    {
        final String name = "Moving route";
        final int id = 7703;

        List<org.traincontrol.base.RouteCommand> commands = new ArrayList<>();

        commands.add(org.traincontrol.base.RouteCommand.RouteCommandAccessory(93, MM2, true));

        model.newRoute(name, id, commands, 0, org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null);

        final AtomicReference<RouteEditorWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> ref.set(new RouteEditorWindow(ui, name, model.getRoute(name))));

        final RouteEditorWindow editor = ref.get();

        try
        {
            assertNull(editor.howTheRouteMoved(), "nothing has touched the route and the editor says it moved");

            // WHAT THE ROUTE LIST'S OWN TOGGLE DOES: a delete and a re-add with the flag flipped.
            model.editRoute(name, name, commands, 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

            assertEquals(editor.howTheRouteMoved(), "changed",
                "the route was enabled while this editor was open and the editor cannot tell, so its Save switches"
                + " it off again without saying anything");

            // A RENAME IS NOT A DELETION.
            //
            // Looked up by NAME only, a rename under the window would read as "gone", and the message that followed
            // would name two causes that had not happened (deleted, or replaced by an import) and offer save-as-new: a
            // second route beside the renamed one, with a fresh id that no route tile and no autonomy selection
            // follows.
            model.editRoute(name, "Moving route renamed", commands, 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

            assertNull(model.getRoute(name), "precondition: the rename left the old name in the database");

            assertEquals(editor.howTheRouteMoved(), "renamed",
                "the route was renamed while this editor was open and the editor reports it as gone, so Save"
                + " offers to add it back as a new route - with a new id that the diagram's route tiles and"
                + " the autonomy selection do not follow");

            assertEquals(editor.nameNowHeldById(), "Moving route renamed",
                "the editor cannot say what the route is called now, so it has nothing to offer to save onto");

            // AND A SAVE KEEPS THE NAME THE OTHER PARTY GAVE IT.
            //
            // The window does not refresh and `originalName` is final, so the name field still holds the name it opened
            // with: passing that as the NEW name would rename the route straight back.
            assertEquals(editor.nameToSaveAs(name, "Moving route renamed"), "Moving route renamed",
                "saving onto a renamed route uses this window's own name, which renames it back to "
                + name + " - and neither the dialog nor the comment says so");

            assertEquals(editor.nameToSaveAs("Something the operator typed", "Moving route renamed"),
                "Something the operator typed",
                "a name the operator typed is a rename they are asking for, and it is being discarded");

            // AND THE CALL SITE USES IT, so pinning the rule does not leave the one place that was wrong
            // as the only thing nothing checks.
            assertTrue(SourceOf.declaration("private void onSave()").contains("editRoute(nowCalled, saveAs,"),
                "the renamed-route branch no longer saves under the name nameToSaveAs chose");

            // AND THE OLD NAME COMING BACK ON A DIFFERENT ROUTE IS NOT THIS ROUTE.
            //
            // A route renamed away and a second one given its old name leaves something answering to
            // `originalName` that this window never opened - and saving onto it overwrites a stranger.
            model.editRoute(name, "Moving route renamed", commands, 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

            model.newRoute(name, 7704, commands, 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

            try
            {
                assertNotNull(model.getRoute(name), "precondition: the impostor was not created");

                assertEquals(editor.howTheRouteMoved(), "renamed",
                    "a different route now answers to the name this window opened, and the editor reports"
                    + " it as merely changed - so Save writes this window's contents over a stranger");
            }
            finally
            {
                model.deleteRoute(name);
                model.editRoute("Moving route renamed", name, commands, 0,
                    org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);
            }

            // AND PUT BACK, so the rest of this method is about the name it started with.
            model.editRoute("Moving route renamed", name, commands, 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

            // A RENAME IS A CHANGE TOO.  `Route.locomotiveRenamed` rewrites the route's commands and conditions IN
            // PLACE, so the route object keeps its identity; the signature compares conditions by value, or a rename
            // would be invisible and Save would put the dead name back.
            model.newMM2Locomotive("Moving loc", 62);

            List<org.traincontrol.base.RouteCommand> driving = new ArrayList<>();

            driving.add(org.traincontrol.base.RouteCommand.RouteCommandAccessory(93, MM2, true));
            driving.add(org.traincontrol.base.RouteCommand.RouteCommandLocomotiveSpeed("Moving loc", 20));

            model.editRoute(name, name, driving, 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

            final AtomicReference<RouteEditorWindow> second = new AtomicReference<>();

            SwingUtilities.invokeAndWait(() -> second.set(new RouteEditorWindow(ui, name, model.getRoute(name))));

            try
            {
                assertNull(second.get().howTheRouteMoved(), "precondition: the second editor starts out of step");

                assertTrue(model.renameLoc("Moving loc", "Moved loc"), "precondition: the rename was refused");

                assertEquals(second.get().howTheRouteMoved(), "changed",
                    "a locomotive this route drives was renamed while the editor was open and the editor cannot"
                    + " tell, so its Save writes the old name back into every command that drives it");
            }
            finally
            {
                SwingUtilities.invokeAndWait(() -> second.get().dispose());

                try { model.deleteLoc("Moved loc"); } catch (Exception ignored) { }
                try { model.deleteLoc("Moving loc"); } catch (Exception ignored) { }
            }

            model.deleteRoute(name);

            assertEquals(editor.howTheRouteMoved(), "gone",
                "the route was deleted while this editor was open and the editor cannot tell, so its Save fails with"
                + " a message that leaves nowhere to put the typing");
        }
        finally
        {
            try { model.deleteRoute(name); } catch (Exception ignored) { }

            SwingUtilities.invokeAndWait(() -> editor.dispose());
        }
    }

    // B10 - LayoutLabel mutates Swing state off the EDT

    /**
     * Every icon change must happen on the EDT, including the temporary change-highlight.
     *
     * That highlight used to be applied from a raw Thread - overlay, sleep, restore - which mutated a
     * Swing component off the EDT, the one place in LayoutLabel that did not marshal its work.  It now
     * applies the overlay inline (this code already runs on the EDT) and schedules the restore with a
     * Swing Timer, which also fires there.  JLabel.setIcon fires an "icon" property change, so the
     * thread doing it can be observed directly.
     */
    @Test
    public void testHighlightSetsTheIconOnTheEventDispatchThread() throws Exception
    {
        // A signal tile: the highlight branch requires isSignal() or isSwitch(), and edit == false.
        final LayoutDiagramComponent component = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SIGNAL, 0, 0, 0, 0, 5, 10, MM2);

        final JPanel parent = new JPanel();
        final AtomicReference<LayoutLabel> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> ref.set(new LayoutLabel(component, parent, 30, ui, false)));

        final LayoutLabel label = ref.get();

        // The constructor loads the icon asynchronously; the highlight branch needs an icon already set.
        long deadline = System.currentTimeMillis() + 10000;

        while (label.getIcon() == null && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

        assertNotNull(label.getIcon(), "the tile's initial icon should have loaded");

        final AtomicInteger onEdt = new AtomicInteger(0);
        final AtomicInteger offEdt = new AtomicInteger(0);

        label.addPropertyChangeListener("icon", new PropertyChangeListener()
        {
            @Override
            public void propertyChange(PropertyChangeEvent evt)
            {
                if (SwingUtilities.isEventDispatchThread())
                {
                    onEdt.incrementAndGet();
                }
                else
                {
                    offEdt.incrementAndGet();
                }
            }
        });

        // What the CS accessory echo does when a signal changes state.
        label.updateImage(true);

        // Long enough for the overlay, the highlight duration, and the scheduled restore
        deadline = System.currentTimeMillis() + 8000;

        while (onEdt.get() < 2 && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

        // The highlight overlay and the restore afterwards; the refresh to the same picture sets the one icon every
        // square of that picture shares, which is no change.
        assertTrue(onEdt.get() >= 2,
            "expected the highlight and the restore (saw " + onEdt.get() + ")");

        assertEquals(offEdt.get(), 0,
            "no icon change may be applied to a Swing component off the EDT");
    }

    /**
     * Diagram switching runs off the event thread, one action at a time.
     *
     * The click handler used to do all of its work inside SwingUtilities.invokeLater, so every sleep it
     * contains ran on the event thread: 350ms between a three-way's two drives, and a further second
     * when the same click also turns the track power on.  The UI was frozen for all of it - including
     * the repaint of the drive that had already moved.
     *
     * Both halves are asserted.  Off the event thread is the fix.  One at a time is what the event
     * queue used to provide for free, and it has to survive the move: a three-way is two sends with a
     * load-bearing gap between them, and another tile's click must not land in that gap.
     */
    @Test
    public void testDiagramSwitchingRunsOffTheEventThreadOneAtATime() throws Exception
    {
        AtomicBoolean ranOnEventThread = new AtomicBoolean(false);
        AtomicBoolean overlapped = new AtomicBoolean(false);
        AtomicInteger inFlight = new AtomicInteger(0);
        CountDownLatch done = new CountDownLatch(2);

        Runnable action = () ->
        {
            if (SwingUtilities.isEventDispatchThread())
            {
                ranOnEventThread.set(true);
            }

            if (inFlight.incrementAndGet() > 1)
            {
                overlapped.set(true);
            }

            try
            {
                // Long enough that a second action would have to overlap this one if nothing were
                // serializing them - a thread per click would fail here
                Thread.sleep(120);
            }
            catch (InterruptedException ex)
            {
                Thread.currentThread().interrupt();
            }

            inFlight.decrementAndGet();
            done.countDown();
        };

        // Submitted from the event thread, which is where a click submits them from
        SwingUtilities.invokeAndWait(() ->
        {
            LayoutLabel.submitSwitching(action);
            LayoutLabel.submitSwitching(action);
        });

        assertTrue(done.await(5, TimeUnit.SECONDS), "both switching actions should have run");

        assertFalse(ranOnEventThread.get(),
            "switching blocks - a three-way sleeps between its two drives - so it must not run on the "
            + "event thread");

        assertFalse(overlapped.get(),
            "two switching actions overlapped: a three-way's two sends must not interleave with another "
            + "tile's, which the event queue used to guarantee");
    }

    /**
     * An exception escaping a switching action stays visible.
     *
     * While switching ran on the event thread, anything that escaped it reached the default handler
     * and printed.  Moving the work to an executor put that at risk: submit() captures the throwable
     * into a Future, and this dispatch keeps no Future to read it back from, so the exception would
     * have vanished with no sign of it anywhere - the failure mode MarklinRoute's monitor loop already
     * carries a comment about.  execute() puts it back on the thread's normal path.
     */
    @Test
    public void testAnExceptionEscapingASwitchingActionIsNotSwallowed() throws Exception
    {
        Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();

        AtomicReference<Throwable> seen = new AtomicReference<>();
        CountDownLatch reported = new CountDownLatch(1);

        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) ->
        {
            seen.set(throwable);
            reported.countDown();
        });

        try
        {
            LayoutLabel.submitSwitching(() ->
            {
                throw new IllegalStateException("switching blew up");
            });

            assertTrue(reported.await(5, TimeUnit.SECONDS),
                "the exception was swallowed - submit() captures it into a Future nobody reads");

            assertEquals(seen.get().getMessage(), "switching blew up");
        }
        finally
        {
            Thread.setDefaultUncaughtExceptionHandler(original);
        }
    }
}
