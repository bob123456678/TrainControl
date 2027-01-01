package regression;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.net.InetAddress;
import java.nio.file.Files;
import java.security.Permission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.prefs.PreferenceChangeListener;
import java.util.prefs.Preferences;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.Startup;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CSDetect;
import org.traincontrol.marklin.udp.NetworkProxy;
import org.traincontrol.model.StartUpScreen;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.Display;
import support.Keys;
import support.LayoutSandbox;
import support.MainWindow;
import support.Mouse;
import support.NoExit;
import support.Pixels;
import support.Reflect;
import support.SourceOf;
import support.StandInStation;
import support.StationRig;
import support.Trees;

/**
 * OB-445: start-up's questions to the user, the Central Station's address and the "no answer" message, are asked on
 * the event thread, which Swing needs.  Each claim runs `init` on a plain thread, as `main` does, with no station: the
 * questions are answered as the user would, and the exit that ends the start-up is refused.
 *
 * @author Adam
 */
public class testTheStartUpQuestionsAreAskedOnTheEventThread
{
    /** A closed port, so the address is refused at once and no station is ever reached. */
    private static final String NOBODY = "127.0.0.1:1";

    private static final String NO_ADDRESS = I18n.t("ui.noIpEnteredShutdown");

    private final Preferences prefs = TrainControlUI.getPrefs();
    private String storedAddress;
    private NoExit noExit;
    private Watcher watcher;
    private LayoutSandbox sandbox;

    @BeforeMethod
    public void setUp() throws Exception
    {
        Display.needed("start-up's questions are dialogs");

        // Start-up is refused before any layout is read, but if it ever got that far it must not reach the operator's
        sandbox = LayoutSandbox.open();

        storedAddress = prefs.get(Preference.CENTRAL_STATION_IP.key, null);
        prefs.remove(Preference.CENTRAL_STATION_IP.key);

        noExit = new NoExit();
        System.setSecurityManager(noExit);

        watcher = new Watcher();
        Toolkit.getDefaultToolkit().addAWTEventListener(watcher, AWTEvent.HIERARCHY_EVENT_MASK);
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown()
    {
        if (watcher != null) Toolkit.getDefaultToolkit().removeAWTEventListener(watcher);
        if (noExit != null) System.setSecurityManager(null);

        if (storedAddress == null) prefs.remove(Preference.CENTRAL_STATION_IP.key);
        else prefs.put(Preference.CENTRAL_STATION_IP.key, storedAddress);

        if (sandbox != null) sandbox.close();
    }

    /**
     * With no address stored: the address question, a wrong address typed into it, the "no response" box, the question
     * again, Cancel, and the "no address" box before the exit.  Every one is built and shown on the event thread, and
     * the typed address reaches start-up (the box names it).
     *
     * MUTATION: in `Startup.askForTheAddress`, call `theAddress(lastIP)` directly instead of through `onTheEventThread`
     * and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheAddressQuestionAndItsAnswersAreShownOnTheEventThread() throws Exception
    {
        final String noResponse = I18n.f("ui.noResponseFromIp", NOBODY);
        final AtomicInteger prompts = new AtomicInteger();

        try (Answering answering = Answering.start(message ->
        {
            if (noResponse.equals(message) || NO_ADDRESS.equals(message)) return null;

            return prompts.incrementAndGet() == 1 ? Answering.type(NOBODY) : Answering.press(I18n.t("ui.cancel"));
        }))
        {
            Throwable ended = startUp();

            List<Answering.Question> asked = answering.questions();

            assertEquals(asked.size(), 4, "start-up did not ask what it should have: " + answering.asked());
            assertEquals(asked.get(0).title, I18n.t("ui.ipAddressInputTitle"), "the address was not asked for first");
            assertEquals(asked.get(0).message, I18n.t("ui.enterCentralStationIp") + "\n" + I18n.t("ui.hintCentralStationIp"),
                "the question does not say where the address is found (D536)");
            assertEquals(asked.get(1).message, noResponse, "the typed address did not reach start-up's connection");
            assertEquals(asked.get(2).title, I18n.t("ui.ipAddressInputTitle"), "the address was not asked for again");
            assertEquals(asked.get(3).message, NO_ADDRESS, "Cancel did not say that start-up stops");

            assertEquals(noExit.exits(), Collections.singletonList(1), "start-up did not end with exit 1: " + ended);
        }

        assertTrue(watcher.seen().isEmpty(), "a start-up question was built or shown off the event thread (OB-445): "
            + watcher.seen());
    }

    /**
     * The link under the address starts a simulation as `simulate` does (FR-348): the window opens, sends to this
     * computer alone and saves nothing at the session's end; closed, it leaves no address and only the files and
     * preferences a session with a station leaves; and the next start asks again.
     *
     * MUTATION: in `MarklinControlStation.init`, leave out one of the three lines of the link; or in
     * `LayoutMenus.mountDebugMenu`, the question about the echo.
     */
    @Test(timeOut = 240000)
    public void testTryWithoutAStationIsASimulationThatTheNextStartForgets() throws Exception
    {
        final Set<String> withAStation = whatIsWritten(folder ->
            new StationRig(folder, StandInStation.cs3("260", null), true, true).onItsWindow((rig, ui) ->
            {
                rig.connectAsAUser();
                saveAsAClose(rig.model);
            }));

        // The rig puts an address back, and no layout
        prefs.remove(Preference.CENTRAL_STATION_IP.key);
        StationRig.layoutFolder(sandbox.getFolder().getPath());

        final Set<String> without = whatIsWritten(folder ->
        {
            final String dataWas = System.getProperty(Util.DATA_DIR_PROPERTY);
            final boolean echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

            MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
            System.setProperty(Util.DATA_DIR_PROPERTY, new File(folder, "data").getPath());

            MarklinControlStation started = null;

            try (Answering answering = Answering.start(message -> message.startsWith(I18n.t("ui.enterCentralStationIp"))
                ? Answering.press(I18n.t("ui.linkTrySimulation")) : null))
            {
                started = MarklinControlStation.init(null, false, true, false, false);

                final TrainControlUI ui = (TrainControlUI) started.getGUI();
                final Object wire = Reflect.get(MarklinControlStation.class, started, "NetworkInterface");

                assertTrue(started.isSimulation() && started.isDebug(), "no simulation started");
                assertTrue(((InetAddress) Reflect.get(NetworkProxy.class, wire, "transmitIP")).isLoopbackAddress(),
                    "the session sends to another computer");
                Components.drain(2);
                assertTrue(ui.isShowing(), "no window on screen");
                assertNull(MainWindow.sessionHook(ui), "saves at the session's end (OB-843)");
                assertTrue(MarklinControlStation.DEBUG_SIMULATE_PACKETS, "the simulation answers no command");
                Components.settle();
                assertEquals(answering.asked().size(), 1, "more was asked or said: " + answering.asked());

                saveAsAClose(started);
            }
            finally
            {
                disposeTheMainWindows();
                if (started != null) started.stop();
                MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;
                if (dataWas == null) System.clearProperty(Util.DATA_DIR_PROPERTY);
                else System.setProperty(Util.DATA_DIR_PROPERTY, dataWas);
            }
        });

        assertTrue(without.contains("LocDB.data"), "precondition: the session saved its data: " + without);
        assertNull(prefs.get(Preference.CENTRAL_STATION_IP.key, null), "an address was saved");
        without.removeAll(withAStation);
        assertEquals(without, Collections.emptySet(), "saved by a session without a station alone");
        assertEquals(noExit.exits(), Collections.emptyList(), "a start ended");

        try (Answering answering = Answering.start(message ->
            NO_ADDRESS.equals(message) ? null : Answering.press(I18n.t("ui.cancel"))))
        {
            startUp();

            assertEquals(answering.questions().get(0).title, I18n.t("ui.ipAddressInputTitle"),
                "the next start did not ask: " + answering.asked());
        }
    }

    /**
     * The question under the user's hands (FR-348): it opens in the field, where Enter is OK; Tab goes on to the link,
     * which shows it, and which a click, Enter and Space press.
     *
     * MUTATION: in `Startup.theAddress`, a link that does nothing; or its border without `hasFocus`, or a font of
     * its own; or another text in the (i) mark; or a fourth option; or no `requestFocusInWindow`; or in
     * `ChoiceTable.link`, Enter bound to "none".
     */
    @Test(timeOut = 120000)
    public void testTheLinkUnderTheAddressWorksByMouseAndKeys() throws Exception
    {
        assertEquals(answered((field, link) -> Keys.press(field, KeyEvent.VK_ENTER)), "0 " + NOBODY, "Enter in the field");
        assertEquals(answered((field, link) -> Mouse.click(link)), "3 " + NOBODY, "a click on the link");
        assertEquals(answered((field, link) -> Keys.press(link, KeyEvent.VK_ENTER)), "3 " + NOBODY, "Enter on the link");
        assertEquals(answered((field, link) -> Keys.press(link, KeyEvent.VK_SPACE)), "3 " + NOBODY, "Space on the link");
        assertEquals(answered((field, link) ->
        {
            final JOptionPane pane = (JOptionPane) SwingUtilities.getAncestorOfClass(JOptionPane.class, field);
            final Window question = SwingUtilities.getWindowAncestor(field);

            assertTrue(Components.waitFor(() -> Keys.focusOwnerOf(question) == field, 10000), "opens outside the field");
            assertEquals(pane.getOptions(), new Object[] {I18n.t("ui.ok"), I18n.t("ui.cancel"), I18n.t("ui.autoDetect")},
                "the question's buttons");
            assertEquals(link.getAccessibleContext().getAccessibleName(), link.getText(), "what a screen reader says");
            assertEquals(link.getFont().getSize(),
                Components.find(question, JLabel.class, each -> I18n.t("ui.hintCentralStationIp").equals(each.getText()))
                    .getFont().getSize(), "the link's size");
            assertNotNull(Components.find(question, JLabel.class, each -> each.getIcon() == InfoMark.icon()
                && TooltipText.wrapped(I18n.t("ui.infoTrySimulation")).equals(each.getToolTipText())), "the (i) mark");
            Components.run(() ->
            {
                assertEquals(SwingUtilities.convertPoint(link, 0, 0, question).x,
                    SwingUtilities.convertPoint(field, 0, 0, question).x, "the link's left edge");
                assertEquals(question.getFocusTraversalPolicy().getComponentAfter(question, field), link, "Tab's next stop");
                assertEquals(Pixels.drawn(outline(link, false)), 0, "an outline without the focus");
                assertTrue(Pixels.drawn(outline(link, true)) > 0, "nothing shows the focus");
            });
            Keys.press(link, KeyEvent.VK_ESCAPE);
        }), "-1 " + NOBODY, "Escape on the link");
    }

    /** The link's border as it is painted while the link has the focus, or has not. */
    private static BufferedImage outline(AbstractButton link, boolean focused)
    {
        final BufferedImage painted = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);

        link.getBorder().paintBorder(new JLabel()
        {
            @Override
            public boolean hasFocus()
            {
                return focused;
            }
        }, painted.createGraphics(), 0, 0, 40, 20);

        return painted;
    }

    /** What the question for an address answers, the button and the text, once `hands` are done with field and link. */
    private static String answered(BiConsumer<JTextField, AbstractButton> hands) throws Exception
    {
        final FutureTask<Map.Entry<Integer, String>> asking = new FutureTask<>(() -> new Startup().askForTheAddress(NOBODY));
        final AbstractButton[] link = new AbstractButton[1];

        new Thread(asking, "the address question").start();
        assertTrue(Components.waitFor(() ->
        {
            for (Window each : Window.getWindows())
            {
                if (each.isShowing()) link[0] = Components.withText(each, I18n.t("ui.linkTrySimulation"));
                if (link[0] != null) return true;
            }

            return false;
        }, 20000), "the question has no link");
        Components.settle();

        final Window question = SwingUtilities.getWindowAncestor(link[0]);

        try
        {
            hands.accept(Components.find(question, JTextField.class, null), link[0]);
            Map.Entry<Integer, String> answer = asking.get(10, TimeUnit.SECONDS);

            return answer.getKey() + " " + answer.getValue();
        }
        finally
        {
            Components.run(question::dispose);
        }
    }

    private static void saveAsAClose(MarklinControlStation started)
    {
        Components.settle();
        Components.run(() ->
        {
            started.saveState(false);
            MainWindow.call((TrainControlUI) started.getGUI(), "saveState", false);
        });
    }

    private interface Session
    {
        void run(File folder) throws Exception;
    }

    /** The files a session leaves in the `data` folder of a folder of its own, and the preferences it writes. */
    private Set<String> whatIsWritten(Session session) throws Exception
    {
        final Set<String> wrote = Collections.synchronizedSet(new TreeSet<>());
        final File folder = Files.createTempDirectory("tc-no-station").toFile();
        final CountDownLatch told = new CountDownLatch(1);
        final PreferenceChangeListener writes = change ->
        {
            if (change.getKey().equals("tc-told")) told.countDown();
            else wrote.add(change.getKey());
        };

        Files.createDirectory(new File(folder, "data").toPath());
        prefs.addPreferenceChangeListener(writes);

        try
        {
            session.run(folder);

            // Told on a thread of its own, in order
            prefs.put("tc-told", "");
            assertTrue(told.await(10, TimeUnit.SECONDS), "precondition: the preferences told no change");

            for (String file : new File(folder, "data").list()) wrote.add(file);

            return wrote;
        }
        finally
        {
            prefs.removePreferenceChangeListener(writes);
            prefs.remove("tc-told");
            Trees.delete(folder);
        }
    }

    /**
     * An address that answers but is no Central Station: the warning is built and shown on the event thread.  The
     * stand-in answers only the "are you there" page, so the connection after the warning fails on the address.
     *
     * MUTATION: make `Startup.tell` call `JOptionPane.showMessageDialog` on the calling thread
     * and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheNotACentralStationWarningIsShownOnTheEventThread() throws Exception
    {
        try (StandInStation standIn = new StandInStation((path, n) -> path.startsWith("/can/") ? new byte[0] : null);
            Answering answering = Answering.start(message -> null))
        {
            prefs.put(Preference.CENTRAL_STATION_IP.key, standIn.address());

            Throwable ended = startUp();

            assertEquals(answering.asked(), Collections.singletonList(
                I18n.f("ui.deviceNotCentralStationOrUnreachable", standIn.address())),
                "start-up did not warn once that the address is no Central Station; it ended with " + ended);
        }

        assertTrue(watcher.seen().isEmpty(), "the warning was built or shown off the event thread (OB-445): "
            + watcher.seen());
    }

    /**
     * Start-up installs the look and feel on the event thread.  Metal is put back first, as a cold start finds it, so
     * start-up has one to install.
     *
     * MUTATION: in `Startup.installLook`, call `ApplicationLook.installLookAndFeel()` directly instead of
     * through `onTheEventThread` and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheLookAndFeelIsInstalledOnTheEventThread() throws Exception
    {
        final List<String> installedOn = Collections.synchronizedList(new ArrayList<>());

        PropertyChangeListener installed = change ->
        {
            if (!"lookAndFeel".equals(change.getPropertyName())) return;

            installedOn.add(SwingUtilities.isEventDispatchThread() ? "the event thread" : Thread.currentThread().getName());
        };

        Components.run(() -> UIManager.setLookAndFeel(new MetalLookAndFeel()));

        UIManager.addPropertyChangeListener(installed);

        try (Answering answering = Answering.start(message -> NO_ADDRESS.equals(message)
            ? null : Answering.press(I18n.t("ui.cancel"))))
        {
            startUp();
        }
        finally
        {
            UIManager.removePropertyChangeListener(installed);
        }

        assertTrue(!installedOn.isEmpty(), "start-up did not install the look and feel");
        assertEquals(new HashSet<>(installedOn), Collections.singleton("the event thread"),
            "start-up installed the look and feel off the event thread (OB-445)");
    }

    /**
     * Auto-Detect's scan, about ten seconds a network adapter before the window is shown, runs behind the busy sign
     * saying what it does, and the sign is gone before start-up says what it found.  The door is read, not run: a real
     * scan could find the operator's own station.  The sign is run, with a stand-in for the scan that waits for it.
     *
     * MUTATION: in `MarklinControlStation.init`, call `CSDetect.detectCentralStation(...)` directly, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAutoDetectScansBehindTheBusySign() throws Exception
    {
        String init = SourceOf.withoutComments(SourceOf.body("public static MarklinControlStation init("
            + "String initIP, boolean simulate, boolean showUI, boolean autoPowerOn, boolean debug)"));

        assertTrue(init.replaceAll("\\s+", "").contains("whileTheSignSays(I18n.t(\"ui.detectCentralStationAttempt\"),"
            + "sign->{subnets.addAll(CSDetect.getLocalSubnet());returnCSDetect.detectCentralStation("),
            "Auto-Detect's scan, and the gateway pings that find its subnets, do not run behind the busy sign");

        final CountDownLatch shown = new CountDownLatch(1);
        final List<String> said = Collections.synchronizedList(new ArrayList<>());

        final Function<Consumer<String>, String> scan = sign ->
        {
            try
            {
                return shown.await(10, TimeUnit.SECONDS) ? "found" : null;
            }
            catch (InterruptedException e)
            {
                throw new IllegalStateException(e);
            }
        };

        try (AutoCloseable watching = asTheSignOpens(sign ->
        {
            said.addAll(words(sign));
            shown.countDown();
        }))
        {
            Object found = new Startup().whileTheSignSays(I18n.t("ui.detectCentralStationAttempt"),
                scan, new AtomicBoolean());

            assertEquals(found, "found", "the busy sign was not on screen while the scan ran");
        }

        assertTrue(said.toString().contains(I18n.t("ui.detectCentralStationAttempt")),
            "the busy sign did not say that it is looking for the Central Station: " + said);
        assertTheSignIsGone("the busy sign is still up after the scan");
    }

    /**
     * The station's start-up screen is the window's (D447), and a step behind its busy sign rewords the sign through
     * the screen's own door, as Auto-Detect does for each subnet.
     *
     * MUTATION: in `Startup.whileTheSignSays`, hand `slow` a door that drops the words, and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheStationsScreenRewordsItsSign() throws Exception
    {
        StartUpScreen screen = Reflect.call(MarklinControlStation.class, null, "screen");
        final String reworded = I18n.f("ui.detectCentralStationOnSubnet", "192.0.2");

        List<String> said = screen.whileTheSignSays(I18n.t("ui.detectCentralStationAttempt"), sign ->
        {
            sign.accept(reworded);

            // Behind the sign's opening and its new words, both queued first
            return Components.onTheEventThread(() -> words(StationRig.busyWindow()));
        }, new AtomicBoolean());

        assertTrue(said.contains(reworded), "the start-up screen's sign did not take the station's words: " + said);
        assertTheSignIsGone("the busy sign is still up after the step");
    }

    /** Asked behind the sign's closing, as whatever start-up says next is queued. */
    private static void assertTheSignIsGone(String failure) throws Exception
    {
        Components.drain(1);
        assertNull(StationRig.busyWindow(), failure);
    }

    /**
     * OB-480: as the search moves on to the next subnet, the sign says so.  Two subnets where nobody answers, run
     * through the real Auto-Detect button; the label changes on the event thread, so the window kept answering.
     *
     * MUTATION: in `CSDetect.detectCentralStation`, drop `searching.accept(subnet + "x")` and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheSignNamesEachSubnetAsTheSearchReachesIt() throws Exception
    {
        Search search = searchWithNobodyThere();

        assertTrue(search.signSaid.contains(I18n.f("ui.detectCentralStationOnSubnet", SECOND + "x")),
            "the busy sign never said that the search moved on to the second subnet, so it looked as though nothing "
            + "was happening: " + search.signSaid);
        assertTrue(search.saidOffTheEventThread.isEmpty(), "the sign's words were changed from the search's own "
            + "thread, not the event thread: " + search.saidOffTheEventThread);
    }

    /**
     * OB-594: Cancel on the start-up sign ends the search within about a second, before the next subnet, and start-up
     * goes on as after a search that found nothing.  Each subnet's 254 silent hosts take about ten seconds uncanceled.
     *
     * MUTATION: in `CSDetect.detectCentralStation`, drop the host task's `if (canceled.get()) return null;` and this
     * fails.
     */
    @Test(timeOut = 90000)
    public void testCancelOnTheSignEndsTheSearchAsIfNothingWasFound() throws Exception
    {
        Search search = aCanceledSearch();
        long tookMs = (search.toldAt - search.canceledAt) / 1000000;

        assertTrue(search.toldAt > 0 && tookMs < 1500, "the search went on " + tookMs + " ms after Cancel");
        assertTrue(!search.signSaid.contains(I18n.f("ui.detectCentralStationOnSubnet", SECOND + "x")),
            "the canceled search went on to the next subnet: " + search.signSaid);

        assertEquals(search.asked.size(), 4, "start-up did not go on as after an empty search: " + search.asked);
        assertEquals(search.asked.get(1).message, NO_STATION, "the canceled search was not told");
        assertEquals(search.asked.get(2).title, I18n.t("ui.ipAddressInputTitle"),
            "the address was not asked for again");
    }

    private static Search aCanceledSearch() throws Exception
    {
        Search search = searchWithNobodyThere(254, true);

        assertTrue(search.canceledAt > 0, "the busy sign offered no Cancel, so the search could only be waited out");

        return search;
    }

    /**
     * OB-594: once a canceled search has ended, no thread is still probing hosts for it.
     *
     * MUTATION: in `CSDetect.detectCentralStation`, move the host task's `if (canceled.get()) return null;` to the top
     * of the result loop and this fails.
     */
    @Test(timeOut = 90000)
    public void testNoProbeRunsOnAfterCancel() throws Exception
    {
        Search search = aCanceledSearch();

        assertTrue(search.toldAt > 0 && search.scanning.isEmpty(), "threads still probed hosts after the canceled "
            + "search ended: " + search.scanning);
    }

    /**
     * OB-594: the start-up sign's Cancel says it stops the search, not the sync's "keep everything as it was".
     *
     * MUTATION: in `Startup.whileTheSignSays`, give the sign `I18n.t("ui.busyCancelTip")` and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheSignsCancelSaysItStopsTheSearch() throws Exception
    {
        Search search = searchWithNobodyThere();

        assertEquals(search.cancelTip, I18n.t("ui.detectCancelTip"), "the start-up sign's Cancel has the wrong tooltip");
    }

    /**
     * OB-480: the start-up sign stays in front of other programs, as there is no window of ours to bring it back.
     *
     * MUTATION: in the `BusyDialog` constructor, drop `if (parent == null) setAlwaysOnTop(true)` and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheSignStaysInFrontWhileTheSearchRuns() throws Exception
    {
        Search search = searchWithNobodyThere();

        assertEquals(search.signOnTop, Collections.singletonList(true),
            "the busy sign was not kept in front, so clicking any other program hid it for the rest of the search");
    }

    /**
     * OB-480: a search that finds nothing says so, in front of other programs, and asks for the address again.
     *
     * MUTATION: in `Startup.tell`, drop `box.setAlwaysOnTop(true)` and this fails.
     */
    @Test(timeOut = 60000)
    public void testASearchThatFindsNothingSaysSoInFront() throws Exception
    {
        Search search = searchWithNobodyThere();
        List<Answering.Question> asked = search.asked;

        // The address, the empty search, the address again, and the stop Cancel leads to
        assertEquals(asked.size(), 4, "start-up did not ask what it should have: " + asked.size());
        assertEquals(asked.get(1).message, NO_STATION, "the empty search was not told");
        assertTrue(asked.get(1).alwaysOnTop, "the end of the search was told behind other programs' windows, where "
            + "nothing of ours could bring it back, so the program seemed to hang");
        assertEquals(asked.get(2).title, I18n.t("ui.ipAddressInputTitle"), "the address was not asked for again");
    }

    /**
     * A failed start-up whose box itself fails still exits, rather than leaving a process with no window.  `main`'s
     * failure step is called by reflection, as `main` builds the window first; the box fails as the window system can,
     * refusing to keep it on top.
     *
     * MUTATION: move `System.exit(1)` in `TrainControl.failed` out of its finally, after the try, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAFailedStartUpExitsWhenItsBoxFails() throws Exception
    {
        final List<Integer> exits = Collections.synchronizedList(new ArrayList<>());

        System.setSecurityManager(new SecurityManager()
        {
            @Override
            public void checkExit(int status)
            {
                exits.add(status);
                throw new SecurityException("no exit in a test");
            }

            @Override
            public void checkPermission(Permission permission)
            {
                if ("setWindowAlwaysOnTop".equals(permission.getName())) throw new SecurityException("not on top");
            }

            @Override
            public void checkPermission(Permission permission, Object context)
            {
            }
        });

        try
        {
            Reflect.call(Class.forName("TrainControl"), null, "failed", new Exception("a test's start-up failure"));
        }
        catch (RuntimeException refused)
        {
            // The exit refused, or with the exit skipped, the box's own failure
        }
        finally
        {
            System.setSecurityManager(null);

            // The box that was built but never shown
            Components.run(() ->
            {
                for (Window w : Window.getWindows())
                {
                    if (!w.isShowing() && Components.inside(w, JOptionPane.class) != null) w.dispose();
                }
            });
        }

        assertEquals(exits, Collections.singletonList(1), "a start-up failure whose box failed did not exit");
    }

    /**
     * The start-up notice is on the window while the station has yet to answer the address check, and closing the
     * window then ends the start (OB-538, OB-541).  The stand-in holds the check, then answers "not found", and the
     * questions after it are canceled.
     *
     * MUTATION: in `MarklinControlStation.init`, drop `showTheNotice.run()` before `CS2File.ping`, and no notice is up
     * while the check waits.
     */
    @Test(timeOut = 90000)
    public void testTheNoticeIsUpWhileTheStationIsSlowToAnswer() throws Exception
    {
        Thread startUp = null;

        try (StandInStation station = new StandInStation((path, n) -> null);
            Answering answering = Answering.start(message -> NO_ADDRESS.equals(message)
                || I18n.f("ui.noResponseFromIp", station.address()).equals(message) ? null
                : Answering.press(I18n.t("ui.cancel"))))
        {
            station.hold("/can/");

            try
            {
                startUp = startUp(station.address(), true);
                assertTrue(station.awaitHeld(), "the address was never checked");
                assertTrue(Components.waitFor(() -> mainWindowShowing() != null, 10000),
                    "no window is on screen while the station is slow to answer the address check");

                final TrainControlUI ui = mainWindowShowing();

                assertTrue(noticeIsUp(), "the window shows no start-up notice while the address is checked");

                try
                {
                    Components.run(() -> ui.dispatchEvent(new WindowEvent(ui, WindowEvent.WINDOW_CLOSING)));
                }
                catch (SecurityException refused)
                {
                    // The exit, refused
                }

                assertEquals(noExit.exits(), Collections.singletonList(0), "closing the window did not end the start");
            }
            finally
            {
                station.release();
                if (startUp != null) startUp.join(30000);
            }
        }
        finally
        {
            disposeTheMainWindows();
        }

        assertTrue(!startUp.isAlive(), "the start did not end once the station answered");
    }

    /**
     * The start-up notice is off screen while the address is asked again after a check that failed, and back for the
     * next check: an address nobody answers, its "no response" box, the question (the same address typed again), the
     * box again, then Cancel.  Meanwhile the question hangs off no hidden window, and the box after it off the window.
     *
     * MUTATION: in `MarklinControlStation.init`, drop `screen.connectingFailed(showing, true)` before the address
     * question, and the question is asked over "Connecting...".
     */
    @Test(timeOut = 90000)
    public void testTheNoticeIsOffWhileTheAddressIsAskedAgain() throws Exception
    {
        final String noResponse = I18n.f("ui.noResponseFromIp", NOBODY);
        final List<String> seen = Collections.synchronizedList(new ArrayList<>());

        try (Answering answering = Answering.start(message ->
        {
            if (NO_ADDRESS.equals(message)) return null;

            boolean question = !noResponse.equals(message);
            seen.add((question ? "question" : "no response") + (noticeIsUp() ? " over the notice" : " alone"));

            if (!question) return null;

            return seen.size() < 3 ? Answering.type(NOBODY) : Answering.press(I18n.t("ui.cancel"));
        }))
        {
            startUp(NOBODY, true).join(60000);

            assertEquals(seen, Arrays.asList("no response over the notice", "question alone",
                "no response over the notice", "question alone"), "the notice and the address question overlapped");
            assertEquals(noExit.exits(), Collections.singletonList(1), "Cancel did not end the start");

            List<Answering.Question> asked = answering.questions();
            assertTrue(!(asked.get(1).owner instanceof TrainControlUI), "the address question hangs off the hidden window");
            assertTrue(asked.get(2).owner instanceof TrainControlUI,
                "the notice came back but windowless dialogs no longer hang off the window (OB-522)");
        }
        finally
        {
            disposeTheMainWindows();
        }
    }

    /** The main window on screen, or null. */
    private static TrainControlUI mainWindowShowing()
    {
        return Components.onTheEventThread(() -> (TrainControlUI) Arrays.stream(Frame.getFrames())
            .filter(f -> f instanceof TrainControlUI && f.isShowing()).findAny().orElse(null));
    }

    private static boolean noticeIsUp()
    {
        TrainControlUI ui = mainWindowShowing();

        return ui != null && MainWindow.part(ui, "contentBehindTheNotice") != null;
    }

    private static void disposeTheMainWindows()
    {
        Components.run(() ->
        {
            for (Window w : Window.getWindows()) if (w instanceof TrainControlUI) w.dispose();
        });
    }

    /**
     * Headless, an API program that asks `init` for a window, or calls `tellAtStartUp`, gets Swing's
     * `HeadlessException`, not a NullPointerException.  Run in a headless JVM of its own, as this one has a screen.
     *
     * MUTATION: drop the `HeadlessException` line in `MarklinControlStation.init` or in `tellAtStartUp` and this fails.
     */
    @Test(timeOut = 60000)
    public void testAHeadlessStartUpThrowsHeadlessException() throws Exception
    {
        String said = inAHeadlessJvm(Headless.class);

        assertTrue(said.contains("tell: java.awt.HeadlessException"), "tellAtStartUp headless: " + said);
        assertTrue(said.contains("init: java.awt.HeadlessException"), "init with a window, headless: " + said);
    }

    /** What a class's `main` prints in a headless JVM of its own. */
    private static String inAHeadlessJvm(Class<?> program) throws Exception
    {
        String jvm = new File(System.getProperty("java.home") + "/bin",
            File.separatorChar == '\\' ? "java.exe" : "java").getPath();

        Process headless = new ProcessBuilder(jvm, "-Djava.awt.headless=true", "-cp",
            System.getProperty("java.class.path"), program.getName()).redirectErrorStream(true).start();

        headless.getOutputStream().close();

        return new Scanner(headless.getInputStream(), "UTF-8").useDelimiter("\\A").next();
    }

    /**
     * The program sends an uncaught error of any thread to the log (OB-792).  Started in a headless JVM of its own, where
     * it ends at once.
     *
     * MUTATION: leave out `Thread.setDefaultUncaughtExceptionHandler` in `TrainControl.main`.
     */
    @Test(timeOut = 60000)
    public void testTheProgramLogsErrorsNobodyCatches() throws Exception
    {
        String said = inAHeadlessJvm(HeadlessStart.class);

        assertTrue(said.contains("uncaught errors are logged: true"), said);
    }

    /** The headless JVM's side of the claim above. */
    public static final class HeadlessStart
    {
        public static void main(String[] args) throws Exception
        {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("uncaught errors are logged: "
                + (Thread.getDefaultUncaughtExceptionHandler() == MarklinControlStation.THREAD_ERRORS))));

            Class.forName("TrainControl").getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        }
    }

    /** The headless JVM's side of `testAHeadlessStartUpThrowsHeadlessException`: what each call throws. */
    public static final class Headless
    {
        private interface Call
        {
            void run() throws Exception;
        }

        public static void main(String[] args)
        {
            System.out.println("tell: " + thrown(() -> MarklinControlStation.tellAtStartUp("x")));
            System.out.println("init: " + thrown(() -> MarklinControlStation.init(null, true, true, false, false)));
            System.exit(0);
        }

        private static String thrown(Call call)
        {
            try
            {
                call.run();
                return "nothing";
            }
            catch (Throwable t)
            {
                return t.getClass().getName();
            }
        }
    }

    /** The two subnets searched: documentation ranges (RFC 5737), where nobody ever answers. */
    private static final String FIRST = "192.0.2.", SECOND = "198.51.100.";

    private static final String NO_STATION = I18n.t("ui.noCentralStationDetected");

    /** What the user saw of one search. */
    private static final class Search
    {
        final List<String> signSaid = Collections.synchronizedList(new ArrayList<>());
        final List<Boolean> signOnTop = Collections.synchronizedList(new ArrayList<>());
        final List<String> saidOffTheEventThread = Collections.synchronizedList(new ArrayList<>());
        final List<String> scanning = Collections.synchronizedList(new ArrayList<>());
        List<Answering.Question> asked;
        volatile long canceledAt, toldAt;
        volatile String cancelTip;
    }

    /** How long a search over the two empty subnets may take, well inside the claims' timeOut. */
    private static final long SEARCH_WAIT_MS = 30000;

    private static Search searchWithNobodyThere() throws Exception
    {
        return searchWithNobodyThere(2, false);
    }

    /**
     * Presses Auto-Detect at start-up over two empty subnets of `hosts` each, Cancel on the sign a second after it
     * opens where `cancel`, then Cancel on the address asked next.  The hooks go back only once start-up has ended: a
     * start-up still running without them would scan the real network.
     */
    private static Search searchWithNobodyThere(int hosts, boolean cancel) throws Exception
    {
        final Search search = new Search();
        final Object subnetsBefore = Reflect.get(CSDetect.class, null, "subnetsForATest");
        final Object hostsBefore = Reflect.get(CSDetect.class, null, "hostsPerSubnet");
        final AtomicInteger prompts = new AtomicInteger();
        Thread startUp = null;

        Reflect.set(CSDetect.class, null, "subnetsForATest", Arrays.asList(FIRST, SECOND));
        Reflect.set(CSDetect.class, null, "hostsPerSubnet", hosts);

        try (AutoCloseable watching = asTheSignOpens(sign -> watch(sign, search, cancel));
            Answering answering = Answering.start(message ->
            {
                if (NO_STATION.equals(message))
                {
                    search.toldAt = System.nanoTime();
                    search.scanning.addAll(threadsIn(CSDetect.class));
                }

                if (NO_STATION.equals(message) || NO_ADDRESS.equals(message)) return null;

                return Answering.press(I18n.t(prompts.incrementAndGet() == 1 ? "ui.autoDetect" : "ui.cancel"));
            }))
        {
            startUp = startUp(null, false);
            startUp.join(SEARCH_WAIT_MS);
            search.asked = answering.questions();
        }
        finally
        {
            if (startUp != null)
            {
                startUp.interrupt();
                startUp.join(5000);

                // Left on the empty subnets, deliberately: this class's JVM ends after it
                if (startUp.isAlive()) throw new IllegalStateException("start-up did not end after the search");
            }

            Reflect.set(CSDetect.class, null, "subnetsForATest", subnetsBefore);
            Reflect.set(CSDetect.class, null, "hostsPerSubnet", hostsBefore);
        }

        return search;
    }

    /** Notes the sign as it opens and every change of its words after: the second subnet's can come either side. */
    private static void watch(BusyDialog sign, Search search, boolean cancel)
    {
        final AbstractButton button = Components.withText(sign, I18n.t("ui.cancel"));

        search.signOnTop.add(sign.isAlwaysOnTop());

        if (button != null) search.cancelTip = button.getToolTipText();

        if (button != null && cancel)
        {
            Timer press = new Timer(1000, e ->
            {
                if (!sign.isShowing()) return;

                search.canceledAt = System.nanoTime();
                button.doClick();
            });

            press.setRepeats(false);
            press.start();
        }

        search.signSaid.addAll(words(sign));

        for (JLabel label : Components.all(sign, JLabel.class, null))
        {
            label.addPropertyChangeListener("text", change ->
            {
                search.signSaid.add((String) change.getNewValue());

                if (!SwingUtilities.isEventDispatchThread()) search.saidOffTheEventThread.add(Thread.currentThread()
                    .getName());
            });
        }
    }

    private static List<String> threadsIn(Class<?> code)
    {
        final List<String> names = new ArrayList<>();

        for (Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet())
        {
            if (Arrays.stream(t.getValue()).anyMatch(frame -> frame.getClassName().equals(code.getName())))
                names.add(t.getKey().getName());
        }

        return names;
    }

    /** While open, each busy sign is handed to `noted` as it opens, on the event thread. */
    private static AutoCloseable asTheSignOpens(Consumer<BusyDialog> noted)
    {
        final AWTEventListener opened = event ->
        {
            if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof BusyDialog)
                noted.accept((BusyDialog) event.getSource());
        };

        Toolkit.getDefaultToolkit().addAWTEventListener(opened, AWTEvent.WINDOW_EVENT_MASK);

        return () -> Toolkit.getDefaultToolkit().removeAWTEventListener(opened);
    }

    private static List<String> words(BusyDialog sign)
    {
        final List<String> words = new ArrayList<>();

        for (JLabel label : Components.all(sign, JLabel.class, null)) words.add(label.getText());

        return words;
    }

    /** How the start-up last begun ended; null while it runs. */
    private static volatile Throwable ended;

    /** Runs `init` as `main` does, on a thread of its own, with no window, to its end, and returns how it ended. */
    private static Throwable startUp() throws InterruptedException
    {
        startUp(null, false).join(100000);

        return ended;
    }

    private static Thread startUp(String address, boolean window)
    {
        ended = null;

        Thread startUp = new Thread(() ->
        {
            try
            {
                MarklinControlStation.init(address, false, window, false, false);

                ended = new AssertionError("start-up went on without a Central Station");
            }
            catch (Throwable t)
            {
                ended = t;
            }
        }, "start-up");

        startUp.start();

        return startUp;
    }

    /**
     * Notes a question built or shown off the event thread: a component joining a `JOptionPane`, the pane joining its
     * dialog, and the dialog appearing each tell the thread that does it, which is the one Swing is used from.
     */
    private static final class Watcher implements AWTEventListener
    {
        private final List<String> seen = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void eventDispatched(AWTEvent event)
        {
            if (SwingUtilities.isEventDispatchThread() || !(event instanceof HierarchyEvent)) return;

            Component c = ((HierarchyEvent) event).getComponent();

            Object pane = c instanceof JOptionPane ? c : SwingUtilities.getAncestorOfClass(JOptionPane.class, c);

            if (pane == null || seen.size() >= 5) return;

            Object said = ((JOptionPane) pane).getMessage();

            seen.add(c.getClass().getSimpleName() + " of \"" + (said instanceof Object[] ? ((Object[]) said)[0] : said)
                + "\" on " + Thread.currentThread().getName());
        }

        List<String> seen()
        {
            synchronized (seen)
            {
                return new ArrayList<>(seen);
            }
        }
    }
}
