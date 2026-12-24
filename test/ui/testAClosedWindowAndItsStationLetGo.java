package ui;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.AskingWindows;
import support.Components;
import support.LayoutSandbox;
import support.LogTap;
import support.Reflect;
import support.TestStation;
import support.TrackRun;

/**
 * A Java API program that opens and closes the window and its station more than once keeps nothing of a closed one,
 * and prints each log line once (OB-590).
 */
public class testAClosedWindowAndItsStationLetGo
{
    private static final Logger LOG = Logger.getLogger(MarklinControlStation.class.getName());

    /** The threads a window and its station start that must end with them. */
    private static final Pattern THEIR_THREADS =
        Pattern.compile("DiagramMonitor|CoveredTrackRenderer|ReturnHomeTriageRenderer|log-writer|pool-\\d+-thread-\\d+");

    private static final long PATIENCE_MS = 20000;

    /** What the closed window and station left behind, each named; empty when they let go of everything. */
    private final List<String> leftBehind = new ArrayList<>();

    @BeforeMethod
    public void forgetWhatWasLeft()
    {
        leftBehind.clear();
    }

    /**
     * Opens and closes a window and station twice: the closed selector is not displayable, the logger keeps no handler
     * of a stopped station and every handler it did not add, a line logs once, work asked of the closed window still
     * runs, a setup loaded into it starts no monitor, no thread of the first window and station runs on, and the first
     * window can be collected.
     *
     * MUTATION: drop any one release in `TrainControlUI.dispose` (the selector, the pools' core timeout, the monitor's
     * timer, the `disposed` mark) or in `MarklinControlStation.shutdown` (the log handler's removal or its close), or
     * remove the oldest handler instead of its own, and this fails.
     */
    @Test
    public void testASecondWindowFindsNothingOfTheFirst() throws Exception
    {
        final ByteArrayOutputStream printed = new ByteArrayOutputStream();
        final PrintStream console = teeTheConsoleInto(printed);
        final Handler ours = LogTap.messagesInto(new ArrayList<>());

        LOG.addHandler(ours);

        AskingWindows.Railway second = null;

        try
        {
            final Set<Handler> handlersBefore = new HashSet<>(Arrays.asList(LOG.getHandlers()));
            final WeakReference<TrainControlUI> first = openAndCloseTheFirst(handlersBefore, ours);

            second = AskingWindows.openRailway("live-snapshot", null);

            final String marker = "OB-590 said once " + System.nanoTime();

            second.model.log(marker);

            for (Handler each : LOG.getHandlers()) each.flush();

            int times = timesIn(printed, marker);

            if (times != 1) leftBehind.add("a line logged through the second station printed " + times + " times");

            if (!Components.waitFor(() ->
            {
                System.gc();

                return first.get() == null;
            }, PATIENCE_MS))
            {
                leftBehind.add("the first window is still reachable after a garbage collection");
            }

            close(second);
            second = null;

            if (!handlersBefore.equals(new HashSet<>(Arrays.asList(LOG.getHandlers()))))
                leftBehind.add("the logger still holds a handler of the second station after it stopped");

            assertTrue(leftBehind.isEmpty(), "the closed windows and stations kept: " + leftBehind);
        }
        finally
        {
            System.setOut(console);
            LOG.removeHandler(ours);

            if (second != null) close(second);
        }
    }

    /**
     * A picture asked of a window after it closed is still decoded, so the next window that asks for it gets it: the
     * decodes under way are shared by every window in the JVM (OB-590).
     *
     * MUTATION: in `TrainControlUI.dispose`, shut the pools down with a DiscardPolicy, and this fails.
     */
    @Test
    public void testAPictureAskedOfAClosedWindowReachesTheNext() throws Exception
    {
        AskingWindows.Railway first = AskingWindows.openRailway("live-snapshot", null);
        AskingWindows.Railway second = null;

        try
        {
            final LayoutDiagramComponent picture = aPictureIn(first.ui);
            final int size = 31;
            final String key = picture.getImageKey(picture.getImageName(size, false), size);

            assertNull(org.traincontrol.gui.layout.LayoutLabel.imageCache().get(key), "precondition: the picture is already decoded at " + size);

            closeTheWindow(first);
            decode(picture, size, first.ui);
            first.model.shutdown();
            first.sandbox.close();
            first = null;

            second = AskingWindows.openRailway("live-snapshot", null);

            try
            {
                decode(picture, size, second.ui).get(PATIENCE_MS, TimeUnit.MILLISECONDS);
            }
            catch (TimeoutException never)
            {
                fail("a picture asked of the closed window never reached the next window");
            }

            assertNotNull(org.traincontrol.gui.layout.LayoutLabel.imageCache().get(key), "the next window's decode did not cache the picture");
        }
        finally
        {
            if (first != null) close(first);
            if (second != null) close(second);
        }
    }

    /**
     * A station's own last line, that its listener closed, still reaches the console at shutdown (OB-590).
     *
     * MUTATION: in `MarklinControlStation.shutdown`, take its log handler off before `stopListening`, and this fails.
     */
    @Test
    public void testTheStationsLastLineReachesTheConsole() throws Exception
    {
        final ByteArrayOutputStream printed = new ByteArrayOutputStream();
        final PrintStream console = teeTheConsoleInto(printed);

        LayoutSandbox sandbox = null;

        try
        {
            sandbox = LayoutSandbox.open();

            MarklinControlStation station = TestStation.simulated();

            station.shutdown();

            assertTrue(timesIn(printed, I18n.t("network.canListenerClosed")) > 0,
                "the station's last line did not reach the console at shutdown");
        }
        finally
        {
            System.setOut(console);

            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * A window opened over a connected station stops pinging it when it closes: its ping timer neither keeps the closed
     * window nor, after the station's shutdown, reopens the port with a new listener (OB-590).
     *
     * MUTATION: in `TrainControlUI.dispose`, drop `pinging.cancel()`, or have `CS2File.parseLayout` hand the squares a
     * static mapping over itself again (OB-591), and this fails.
     */
    @Test
    public void testAClosedWindowStopsPingingItsStation() throws Exception
    {
        LayoutSandbox sandbox = null;
        MarklinControlStation station = null;
        TrainControlUI[] window = new TrainControlUI[1];

        try
        {
            sandbox = LayoutSandbox.open();
            station = TestStation.simulatedInDebug();

            // As a connected station is: the window starts pinging it only then
            station.setNetworkCommState(true);

            final Set<Thread> threadsBefore = Thread.getAllStackTraces().keySet();

            SwingUtilities.invokeAndWait(() -> window[0] = new TrainControlUI());
            support.SandboxedWindow.wire(window[0], station);

            final List<Thread> timers = new ArrayList<>();

            for (Thread each : Thread.getAllStackTraces().keySet())
            {
                if (!threadsBefore.contains(each) && each.getName().matches("Timer-\\d+")) timers.add(each);
            }

            // The station's listener is among them, and a thread object of it would hold the station and the window
            threadsBefore.clear();

            assertTrue(!timers.isEmpty(), "precondition: the window over a connected station started no ping timer");

            final WeakReference<TrainControlUI> closed = new WeakReference<>(window[0]);

            Components.onTheEventThread(() ->
            {
                window[0].dispose();

                return null;
            });

            window[0] = null;
            station.shutdown();
            station = null;

            // Each tick of a timer left running pings, and a ping after shutdown opens the port again
            if (!Components.waitFor(() -> timers.stream().noneMatch(Thread::isAlive), PATIENCE_MS))
                leftBehind.add("the closed window's ping timer still runs");

            if (named("cs2-can-listener") != null) leftBehind.add("a ping after the shutdown started a new listener");

            // The window's watch for a silent station holds it for its first CAN_MONITOR_DELAY seconds
            if (!Components.waitFor(() ->
            {
                System.gc();

                return closed.get() == null;
            }, 2 * PATIENCE_MS))
            {
                leftBehind.add("the closed window is still reachable after a garbage collection");
            }

            assertTrue(leftBehind.isEmpty(), "the closed window kept: " + leftBehind);
        }
        finally
        {
            if (window[0] != null) SwingUtilities.invokeAndWait(window[0]::dispose);
            if (station != null) station.shutdown();
            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * A window closed with a train under way is let go once the next one opens: the switch or signal echoed last, which
     * is remembered for every station, does not keep its own (OB-590).
     *
     * MUTATION: in `MarklinControlStation.shutdown`, drop the call of `forgetTheLastEcho`, and this fails.
     */
    @Test
    public void testAWindowClosedWithATrainUnderWayIsLetGo() throws Exception
    {
        final WeakReference<TrainControlUI> first = closeWithATrainUnderWay();
        final AskingWindows.Railway second = AskingWindows.openRailway("live-snapshot", null);

        try
        {
            assertTrue(Components.waitFor(() ->
            {
                System.gc();

                return first.get() == null;
            }, 2 * PATIENCE_MS), "the window closed with a train under way is still reachable after a garbage collection");
        }
        finally
        {
            close(second);
        }
    }

    /**
     * A closed editor goes, the track diagram's, one that changed page and the autonomy editor alike, while the main
     * window and a page window on the same page still follow a sensor (OB-683).  The main window keeps the last one.
     *
     * MUTATION: in `TrainControlUI.forgetClosedWindows`, drop `updateDiagramTiles` or the registry's call; or have
     * `MarklinFeedback.updateTiles` drop every square.
     */
    @Test(timeOut = 200000)
    public void testAClosedEditorIsLetGo() throws Exception
    {
        final AskingWindows.Railway railway = AskingWindows.openRailway("live-snapshot", null);
        final String page = "1 - Main";

        try
        {
            SwingUtilities.invokeAndWait(() -> Reflect.call(TrainControlUI.class, railway.ui, "showLayoutPopup", page, 30));
            Components.settle();

            final java.util.Map<String, WeakReference<?>> closed = new java.util.LinkedHashMap<>();

            closed.put("track", openAndCloseAnEditor(railway.ui, page, false, null));
            closed.put("track, page changed", openAndCloseAnEditor(railway.ui, page, false, "2 - Bottom"));
            closed.put("autonomy", openAndCloseAnEditor(railway.ui, page, true, null));

            final LayoutEditor last = openAnEditor(railway.ui, page, true);

            // In one event, before a picture of the trains is published, which clears the registry too
            assertTrue(Components.onTheEventThread(() ->
            {
                last.dispose();

                return theRegistryHoldsOpenWindowsAlone(railway, page);
            }), "the registry still holds squares of a closed editor");

            assertAllGone(closed);

            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                if (each == railway.ui || each instanceof LayoutPopupWindow && each.isShowing()) followsASensor(each);
            }
        }
        finally
        {
            close(railway);
        }
    }

    /**
     * A page window closed with X goes, one that changed page and one closed with a redraw still to come alike, its
     * place remembered as it closed, while the main window and another page window follow a sensor and that one alone
     * is remembered for the next start (OB-685).
     *
     * MUTATION: in `LayoutPopupWindow`, hide on close again, leave out `forgetClosedWindows`, or draw a window closed
     * since; or in `TrainControlUI.forgetClosedWindows`, keep the window in `popups`.
     */
    @Test(timeOut = 200000)
    public void testAPageWindowClosedWithXIsLetGo() throws Exception
    {
        final AskingWindows.Railway railway = AskingWindows.openRailway("live-snapshot", null);
        final String page = "1 - Main";
        final java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();
        final boolean rememberWas = prefs.getBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, false);

        try
        {
            prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);

            final LayoutPopupWindow stays = openAPage(railway.ui, page, 30);
            final java.util.Map<String, WeakReference<?>> closed = new java.util.LinkedHashMap<>();

            closed.put("as opened", openAndCloseAPage(railway.ui, page, window -> window.setLocation(123, 87)));
            assertEquals(prefs.getInt("LayoutPopupUI_" + page + "_60_x", -1), 123, "the window's place was not remembered");

            closed.put("page changed", openAndCloseAPage(railway.ui, page, window -> window.goToLayoutPage(1)));
            closed.put("redraw to come", openAndCloseAPage(railway.ui, page, null));

            // Opened first: Java itself holds the window active last until another one is
            final LayoutPopupWindow last = openAPage(railway.ui, page, 60);

            assertAllGone(closed);

            assertTrue(Components.onTheEventThread(() ->
            {
                closeWithX(last);

                return theRegistryHoldsOpenWindowsAlone(railway, page);
            }), "the registry still holds squares of a closed page window");

            followsASensor(railway.ui);
            followsASensor(stays);

            SwingUtilities.invokeAndWait(() -> Reflect.call(TrainControlUI.class, railway.ui, "saveLayoutTitles"));
            assertEquals(prefs.get(Preference.PAGE_TITLES.key + "_30", "") + "/"
                + prefs.get(Preference.PAGE_TITLES.key + "_60", ""), page + "/", "remembered for the next start");
        }
        finally
        {
            prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, rememberWas);
            // Or every window opened later in this run opens this page beside it
            for (String size : new String[] {"_30", "_60"}) prefs.remove(Preference.PAGE_TITLES.key + size);
            close(railway);
        }
    }

    /**
     * Two page windows asked for together, a sensor, a switch and a route of the first changing on another thread and
     * its autonomy pictures published before it is sized or shown, and the second failing: once the first shows, its
     * squares still follow each of them (OB-690).
     *
     * MUTATION: in `LayoutLabel.isParentVisible`, ask `parent.isVisible()`, and none follows.
     */
    @Test(timeOut = 200000)
    public void testAPageWindowFollowsWhatChangedWhileItOpened() throws Exception
    {
        final AskingWindows.Railway railway = AskingWindows.openRailway("live-snapshot", null);
        final org.traincontrol.base.LayoutDiagram page = railway.model.getLayout("1 - Main");
        final org.traincontrol.base.RemoteDeviceCollection<org.traincontrol.base.LayoutDiagram, String> pages =
            (org.traincontrol.base.RemoteDeviceCollection<org.traincontrol.base.LayoutDiagram, String>)
            Reflect.get(MarklinControlStation.class, railway.model, "layoutDB");
        final TileOverlay path = new TileOverlay(TileOverlay.State.ACTIVE, false);
        final TileAnnotation mark = new TileAnnotation(java.util.Collections.<TileAnnotation.Mark>emptyList(), 5, false);
        final LayoutDiagramComponent sensor = squareWith(page, each -> each.isFeedback() && each.getFeedback() != null);
        final LayoutDiagramComponent turnout = squareWith(page, each -> each.isSwitch() && !each.isThreeWay()
            && each.getAccessory() != null);
        final LayoutDiagramComponent route = squareWith(page, each -> each.isRoute() && each.getRoute() != null);
        final TileKey square = new TileKey("opening", sensor.getX(), sensor.getY());
        final CompletableFuture<Void> reported = new CompletableFuture<>();
        final CompletableFuture<Void> failed = new CompletableFuture<>();

        // The window reads its page's text once its squares are tied to their devices, before it is sized
        final org.traincontrol.base.LayoutDiagram opening = new org.traincontrol.base.LayoutDiagram("opening",
            page.getSx(), page.getSy(), "", null)
        {
            @Override
            public synchronized String exportToCS2TextFormat() throws Exception
            {
                if (!reported.isDone())
                {
                    CompletableFuture.runAsync(() ->
                    {
                        for (LayoutDiagramComponent each : Arrays.asList(sensor, turnout, route)) change(each);
                        railway.ui.getDiagramTileRegistry().publish(java.util.Collections.emptyMap());
                        railway.ui.getDiagramTileRegistry().annotate(square, null);
                    }).get(PATIENCE_MS, TimeUnit.MILLISECONDS);
                    reported.complete(null);
                }

                return super.exportToCS2TextFormat();
            }
        };

        for (LayoutDiagramComponent each : page.getAll()) opening.addComponent(each, each.getX(), each.getY());

        pages.add(opening, "opening", "opening");
        pages.add(new org.traincontrol.base.LayoutDiagram("failing", 1, 1, "", null)
        {
            @Override
            public boolean getEdit()
            {
                failed.complete(null);
                throw new IllegalStateException("cannot be drawn");
            }
        }, "failing", "failing");

        try
        {
            final Set<java.awt.Window> before = new HashSet<>(Arrays.asList(java.awt.Window.getWindows()));

            support.FaultWatch.take();
            SwingUtilities.invokeAndWait(() ->
            {
                Reflect.call(TrainControlUI.class, railway.ui, "showLayoutPopup", "opening", 30);
                Reflect.call(TrainControlUI.class, railway.ui, "showLayoutPopup", "failing", 30);
            });

            final LayoutPopupWindow window = AskingWindows.theNewPageWindow(before, "no page window opened");

            Components.settle();
            support.FaultWatch.takeExpected("threw java.lang.IllegalStateException: cannot be drawn");
            assertTrue(reported.isDone() && failed.isDone(), "precondition: nothing changed while the window opened");

            for (LayoutDiagramComponent each : Arrays.asList(sensor, turnout, route)) follows(window, each);

            final LayoutLabel shown = squareIn(window, sensor);

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
            {
                railway.ui.getDiagramTileRegistry().publish(java.util.Collections.singletonMap(square, path));
                railway.ui.getDiagramTileRegistry().annotate(square, mark);

                return path.equals(Reflect.get(LayoutLabel.class, shown, "autonomyOverlay"))
                    && mark.equals(Reflect.get(LayoutLabel.class, shown, "autonomyAnnotation"));
            }), PATIENCE_MS), "the window's squares no longer show what autonomy publishes");
        }
        finally
        {
            close(railway);
        }
    }

    private static LayoutDiagramComponent squareWith(org.traincontrol.base.LayoutDiagram page,
        java.util.function.Predicate<LayoutDiagramComponent> with)
    {
        return page.getAll().stream().filter(with).findFirst()
            .orElseThrow(() -> new AssertionError("precondition: the page lacks a square of one kind"));
    }

    /** Changes what the square's device shows; a route turns executing. */
    private static void change(LayoutDiagramComponent square)
    {
        if (square.isFeedback()) square.getFeedback().setState(!square.getFeedback().isSet());
        else if (square.isRoute())
        {
            if (square.getRoute().isExecuting()) square.getRoute().stopExecuting();
            else square.getRoute().setExecuting();
            ((org.traincontrol.marklin.MarklinRoute) square.getRoute()).updateTiles();
        }
        else square.getAccessory().setSwitched(!square.getAccessory().isSwitched());
    }

    private static LayoutPopupWindow openAPage(TrainControlUI ui, String page, int size) throws Exception
    {
        final java.util.Set<java.awt.Window> before = new java.util.HashSet<>(Arrays.asList(java.awt.Window.getWindows()));

        SwingUtilities.invokeAndWait(() -> Reflect.call(TrainControlUI.class, ui, "showLayoutPopup", page, size));

        return AskingWindows.theNewPageWindow(before, "no page window opened");
    }

    /** Opens a page window, does this in it and closes it with X; null: a redraw is asked for in the event it closes. */
    private static WeakReference<LayoutPopupWindow> openAndCloseAPage(TrainControlUI ui, String page,
        java.util.function.Consumer<LayoutPopupWindow> first) throws Exception
    {
        final LayoutPopupWindow window = openAPage(ui, page, 60);

        if (first != null)
        {
            SwingUtilities.invokeAndWait(() -> first.accept(window));
            Components.settle();
        }

        SwingUtilities.invokeAndWait(() ->
        {
            if (first == null) window.goToLayoutPage(0);
            closeWithX(window);
        });
        Components.settle();

        return new WeakReference<>(window);
    }

    private static void closeWithX(java.awt.Window window)
    {
        window.dispatchEvent(new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING));
    }

    private static boolean theRegistryHoldsOpenWindowsAlone(AskingWindows.Railway railway, String page)
    {
        return railway.model.getLayout(page).getAll().stream().flatMap(each -> railway.ui.getDiagramTileRegistry()
            .labelsFor(new TileKey(page, each.getX(), each.getY())).stream()).allMatch(LayoutLabel::isParentVisible);
    }

    private static void assertAllGone(java.util.Map<String, WeakReference<?>> closed) throws Exception
    {
        Components.waitFor(() ->
        {
            System.gc();
            closed.values().removeIf(each -> each.get() == null);

            return closed.isEmpty();
        }, PATIENCE_MS);

        assertTrue(closed.isEmpty(), "closed windows still reachable after a garbage collection: " + closed.keySet());
    }

    private static WeakReference<LayoutEditor> openAndCloseAnEditor(TrainControlUI ui, String page, boolean autonomy,
        String then) throws Exception
    {
        final LayoutEditor editor = openAnEditor(ui, page, autonomy);

        if (then != null)
        {
            SwingUtilities.invokeAndWait(() -> Reflect.call(LayoutEditor.class, editor, "leaveFor", then, false));
            assertTrue(Components.waitFor(() -> support.EditorsOpen.editorOn(then) == editor, PATIENCE_MS), "no page change");
            Components.settle();
        }

        support.WindowRailway.closeEditor(ui, editor);
        Components.settle();

        return new WeakReference<>(editor);
    }

    private static LayoutEditor openAnEditor(TrainControlUI ui, String page, boolean autonomy) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ui.openLayoutEditor(page, autonomy, null));
        assertTrue(Components.waitFor(() -> support.EditorsOpen.editorOn(page) != null, PATIENCE_MS), "no editor opened");
        Components.settle();

        return support.EditorsOpen.editorOn(page);
    }

    private static void followsASensor(java.awt.Window window) throws Exception
    {
        follows(window, Components.onTheEventThread(() -> Components.find(window, LayoutLabel.class,
            each -> each.getComponent() != null && each.getComponent().getFeedback() != null)).getComponent());
    }

    private static void follows(java.awt.Window window, LayoutDiagramComponent device) throws Exception
    {
        final LayoutLabel square = squareIn(window, device);
        final int[] before = Components.onTheEventThread(() -> support.Pixels.asPainted(square));

        change(device);

        assertTrue(Components.waitFor(() -> !Arrays.equals(before,
            Components.onTheEventThread(() -> support.Pixels.asPainted(square))), PATIENCE_MS), "a " + device.getType()
            + " square of " + window.getClass().getSimpleName() + " no longer follows its device");
    }

    private static LayoutLabel squareIn(java.awt.Window window, LayoutDiagramComponent device)
    {
        return Components.onTheEventThread(() -> Components.find(window, LayoutLabel.class,
            each -> each.getComponent() == device));
    }

    /** Opens a window, sends a train over switches or signals and closes the window with the train under way. */
    private static WeakReference<TrainControlUI> closeWithATrainUnderWay() throws Exception
    {
        final AskingWindows.Railway first = AskingWindows.openRailway("live-snapshot", null);
        final boolean echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        try
        {
            assertTrue(Components.waitFor(() -> first.ui.getActiveDiagramConfiguration() != null, PATIENCE_MS),
                "precondition: the window loaded no setup");
            Components.settle();

            final Layout railway = first.model.getAutoLayout();

            railway.setSimulate(true);
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;
            first.model.go();
            assertTrue(Components.waitFor(first.model::getPowerState, PATIENCE_MS), "precondition: the power is not on");

            final List<Edge> path = railway.getPoints().stream().map(Point::getCurrentLocomotive).filter(Objects::nonNull)
                .flatMap(train -> railway.getPossiblePaths(train, false).stream()).max(Comparator.comparingInt(List::size))
                .orElseThrow(() -> new AssertionError("precondition: no train has a path"));

            TrackRun.start(railway, path, path.get(0).getStart().getCurrentLocomotive(), "a train under way");
            assertTrue(Components.waitFor(() -> !railway.getActiveLocomotives().isEmpty(), PATIENCE_MS),
                "precondition: the train did not set off");

            return new WeakReference<>(first.ui);
        }
        finally
        {
            MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;
            close(first);
        }
    }

    /** Opens the first window, closes it and its station, says what they left, and lets go of all but a weak reference. */
    private WeakReference<TrainControlUI> openAndCloseTheFirst(Set<Handler> handlersBefore, Handler ours) throws Exception
    {
        final Set<Thread> threadsBefore = Thread.getAllStackTraces().keySet();
        final AskingWindows.Railway first = AskingWindows.openRailway("live-snapshot", null);

        try
        {
            assertTrue(Components.waitFor(() -> named("DiagramMonitor") != null, PATIENCE_MS),
                "precondition: the window's diagram monitor never started");
        }
        catch (AssertionError | RuntimeException notOpened)
        {
            close(first);

            throw notOpened;
        }

        final List<Thread> theirs = new ArrayList<>();

        for (Thread each : Thread.getAllStackTraces().keySet())
        {
            if (!threadsBefore.contains(each) && THEIR_THREADS.matcher(each.getName()).matches()) theirs.add(each);
        }

        try
        {
            closeTheWindow(first);

            // A program that keeps the station may load a setup into the closed window
            Components.onTheEventThread(() ->
            {
                first.ui.autonomyLoadedFromDiagram(first.ui.getActiveDiagramConfiguration(), true);

                return null;
            });

            first.model.shutdown();
        }
        finally
        {
            first.sandbox.close();
        }

        final CountDownLatch ran = new CountDownLatch(1);

        first.ui.getTileImageLoader().execute(ran::countDown);

        if (!ran.await(PATIENCE_MS, TimeUnit.MILLISECONDS)) leftBehind.add("work asked of the closed window never ran");

        if (first.ui.getLocSelector().isDisplayable()) leftBehind.add("the closed window's locomotive selector is displayable");

        if (!Arrays.asList(LOG.getHandlers()).contains(ours))
            leftBehind.add("the first station's shutdown took off a handler it did not add");

        if (!handlersBefore.equals(new HashSet<>(Arrays.asList(LOG.getHandlers()))))
            leftBehind.add("the logger still holds a handler of the first station after it stopped");

        if (!Components.waitForThreadsNamed("DiagramMonitor", PATIENCE_MS))
            leftBehind.add("a setup loaded into the closed window started its monitor again");

        if (!Components.waitFor(() -> theirs.stream().noneMatch(Thread::isAlive), PATIENCE_MS))
        {
            List<String> running = new ArrayList<>();

            for (Thread each : theirs)
            {
                if (each.isAlive()) running.add(each.getName());
            }

            leftBehind.add("threads of the first window and station still run: " + running);
        }

        return new WeakReference<>(first.ui);
    }

    /** A picture a square of this window draws. */
    private static LayoutDiagramComponent aPictureIn(TrainControlUI ui) throws Exception
    {
        for (LayoutLabel each : Components.all(ui, LayoutLabel.class, null))
        {
            LayoutDiagramComponent c = each.getComponent();

            if (c != null && !c.isText() && c.getImageName(31, false) != null) return c;
        }

        throw new AssertionError("precondition: the window draws no picture");
    }

    /** `LayoutLabel.decodeOnce`, as a square of this window asks it. */
    @SuppressWarnings("unchecked")
    private static CompletableFuture<Void> decode(LayoutDiagramComponent c, int size, TrainControlUI ui) throws Exception
    {
        return (CompletableFuture<Void>) Reflect.method(LayoutLabel.class, "decodeOnce", LayoutDiagramComponent.class,
            int.class, boolean.class, org.traincontrol.gui.layout.DiagramHost.class).invoke(null, c, size, false, ui);
    }

    /** Closes the window and its station as a program does, then the sandbox. */
    private static void close(AskingWindows.Railway railway) throws Exception
    {
        try
        {
            closeTheWindow(railway);

            railway.model.shutdown();
        }
        finally
        {
            railway.sandbox.close();
        }
    }

    private static void closeTheWindow(AskingWindows.Railway railway) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            railway.ui.dispose();

            return null;
        });
    }

    /** Sends the console to `printed` as well, for the stations started from now on; returns the console to put back. */
    private static PrintStream teeTheConsoleInto(final ByteArrayOutputStream printed)
    {
        final PrintStream console = System.out;

        System.setOut(new PrintStream(new OutputStream()
        {
            @Override
            public void write(int b) throws IOException
            {
                console.write(b);

                synchronized (printed)
                {
                    printed.write(b);
                }
            }
        }, true));

        return console;
    }

    private static int timesIn(ByteArrayOutputStream printed, String line)
    {
        synchronized (printed)
        {
            return printed.toString().split(Pattern.quote(line), -1).length - 1;
        }
    }

    private static Thread named(String name)
    {
        for (Thread each : Thread.getAllStackTraces().keySet())
        {
            if (each.isAlive() && name.equals(each.getName())) return each;
        }

        return null;
    }
}
