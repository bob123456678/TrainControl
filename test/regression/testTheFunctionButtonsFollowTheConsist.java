package regression;

import com.sun.net.httpserver.HttpServer;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveIconActions;
import org.traincontrol.gui.locomotive.LocomotiveFunctionsTab;
import org.traincontrol.gui.locomotive.LocomotiveSelectorItem;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Pixels;
import support.Reflect;
import support.Rendered;
import support.SandboxedWindow;
import support.Settle;
import support.Teardown;
import support.TestStation;

/**
 * The function buttons offer what the CONSIST can drive, not what its head can (MT-359).  Driven through `repaintLoc`,
 * which the window calls when the active locomotive changes, because whether a button is enabled is decided there and
 * every model-level question answers the same before and after the fix.  No icons and no TEXT past the head's range
 * (OB-213): they are ordinary buttons whose decoder has no picture.
 *
 * MUTATION: put `getNumF()` back in either loop and the first claim fails; light every button regardless
 * and the two-MM2 control fails; write the number back into the label and the blank-label claim fails.
 *
 * @author Adam
 */
public class testTheFunctionButtonsFollowTheConsist
{
    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    /** Pictures served on this computer; one whose name starts "slow" is held until `release` opens. */
    private static HttpServer pictures;
    private static ExecutorService picturesThreads;
    private static volatile CountDownLatch asked = new CountDownLatch(0), release = new CountDownLatch(0);

    /** The A key, what pages 1 and 2 had on it, and the locomotives one claim made. */
    private static JButton keyA;
    private static Locomotive firstPagesA, secondPagesA;
    private static final List<Locomotive> MADE = new ArrayList<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the function buttons are on a window");

        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();

        Components.run(() -> ui = new TrainControlUI());

        SandboxedWindow.wire(ui, model);

        keyA = MainWindow.key(ui, KeyEvent.VK_A);
        firstPagesA = ui.locMapping(1).get(keyA);
        secondPagesA = ui.locMapping(2).get(keyA);
    }

    /** Lets a held picture go, and takes what the claim made off the A key and out of the database. */
    @AfterMethod(alwaysRun = true)
    public static void takeBack() throws Exception
    {
        if (ui == null) return;

        release.countDown();

        Components.waitForTheLocRender(ui);

        if (MADE.isEmpty()) return;

        Components.run(() ->
        {
            ui.locMapping(1).put(keyA, firstPagesA);
            ui.locMapping(2).put(keyA, secondPagesA);

            ui.switchLocMapping(1);
        });

        for (Locomotive made : MADE) model.deleteLoc(made.getName());

        MADE.clear();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            for (String name : new String[] {"MU head UI", "MU member UI", "MU plain UI", "MU plain UI2"})
            {
                if (model != null && model.getLocByName(name) != null) model.deleteLoc(name);
            }
        }
        finally
        {
            release.countDown();

            if (pictures != null) pictures.stop(0);
            if (picturesThreads != null) picturesThreads.shutdownNow();

            Teardown.close(sandbox, null, ui);
        }
    }

    /** An MM2 head with an MFX member lights the buttons its member can drive. */
    @Test
    public void testAMixedConsistLightsTheWiderRange() throws Exception
    {
        MarklinLocomotive head = model.newMM2Locomotive("MU head UI", 91);
        MarklinLocomotive member = model.newMFXLocomotive("MU member UI", 92);

        assertTrue(head.getNumF() < 7,
            "precondition: the MM2 head already has f6 of its own, so this proves nothing");

        assertTrue(member.getNumF() > 6,
            "precondition: the MFX member has no more functions than the head");

        link(head, member);

        assertTrue(head.drivableFunctionCount() > 6,
            "precondition: the model does not think this consist can drive f6, so the window has"
            + " nothing to follow - the half tested by core.testMultiUnitMembership has regressed");

        MainWindow.show(ui, head);

        assertTrue(MainWindow.functionButton(ui, 6).isEnabled(),
            "f6 is greyed for a consist that can drive it. Adam, MT-359: \"does it propagate to the UI"
            + " check that determines which function buttons are active?\" - setF accepts it, a"
            + " keyboard shortcut works, and the button says no");

        assertTrue(MainWindow.functionButton(ui, 6).isVisible(), "f6 is not even on screen for a consist that can drive it");
    }

    /**
     * And a consist of two MM2s still stops where MM2 stops: otherwise the claim above is satisfied by lighting every
     * button.
     */
    @Test(dependsOnMethods = "testAMixedConsistLightsTheWiderRange")
    public void testAnAllMM2ConsistKeepsTheMM2Range() throws Exception
    {
        MarklinLocomotive head = model.newMM2Locomotive("MU plain UI", 93);
        MarklinLocomotive member = model.newMM2Locomotive("MU plain UI2", 94);

        link(head, member);

        MainWindow.show(ui, head);

        assertFalse(MainWindow.functionButton(ui, 6).isEnabled(),
            "f6 is offered for a consist of two MM2 locomotives, neither of which has it. The rule is"
            + " the highest of the MEMBERS, not the highest there is." + whatTheConsistIs(head));
    }

    /**
     * The last locomotive asked for is the one the window draws, however quickly the two requests came.  The guard
     * returned without doing anything while an earlier render was unfinished, so a request made in that window was
     * dropped; the repair keeps it and runs it when the painting finishes.
     *
     * Only that re-run can make this pass: the renderer is held BEFORE it posts a render asked for a locomotive that is
     * not the one shown, and the mixed consist is asked for while the render is certainly in flight.
     *
     * MUTATION: delete the `renderActiveLoc(force, locs)` at the end of `renderFinished` and this goes red.
     */
    @Test(dependsOnMethods = {"testAMixedConsistLightsTheWiderRange", "testAnAllMM2ConsistKeepsTheMM2Range"})
    public void testTheLastLocomotiveAskedForIsTheOneDrawn() throws Exception
    {
        MarklinLocomotive mixed = model.getLocByName("MU head UI");
        MarklinLocomotive plain = model.getLocByName("MU plain UI");
        MarklinLocomotive notShown = model.getLocByName("MU member UI");

        assertNotNull(mixed, "precondition: the mixed consist is gone");
        assertNotNull(plain, "precondition: the all-MM2 consist is gone");
        assertNotNull(notShown, "precondition: the mixed consist's member is gone");

        MainWindow.show(ui, plain);

        assertFalse(MainWindow.functionButton(ui, 6).isEnabled(), "precondition: f6 is lit for the all-MM2 consist even when shown alone");

        final CountDownLatch held = new CountDownLatch(1);

        release = new CountDownLatch(1);

        MainWindow.beforeADrawingIsPosted(() ->
        {
            held.countDown();
            awaitRelease();
        });

        try
        {
            // A render about a locomotive that is not shown: when it paints, it leaves the panel as it is.
            Components.run(() -> ui.repaintLoc(false, Collections.singletonList(notShown)));

            assertTrue(held.await(10, TimeUnit.SECONDS),
                "precondition: the renderer never reached the hook, so no render is in flight");

            // ... and, while that render is certainly in flight, the mixed consist.
            MainWindow.askToShow(ui, mixed);
        }
        finally
        {
            MainWindow.beforeADrawingIsPosted(null);

            release.countDown();
        }

        Components.waitForTheLocRender(ui);

        assertTrue(MainWindow.functionButton(ui, 6).isEnabled(),
            "the mixed consist was asked for while a render was in flight, and the window still shows the"
            + " all-MM2 consist's buttons - f6 greyed for a consist that can drive it. The request was not kept"
            + " and run when that render finished (TDR-B5, FTN-B1)");
    }

    /**
     * A drawing asked for before the start has chosen a key draws nothing and throws nothing (OB-850): a throw on the
     * event thread fails the claim (`support.FaultWatch`).  The key's own choice draws the locomotive.
     *
     * MUTATION: drop the `currentButton` check in `renderActiveLoc` and this goes red.
     */
    @Test(timeOut = 60000)
    public void testADrawingBeforeAnyKeyIsChosenThrowsNothing() throws Exception
    {
        // The start's own choice of a key first
        Components.waitForTheLocRender(ui);

        final Object chosen = Reflect.get(TrainControlUI.class, ui, "currentButton");

        MainWindow.set(ui, "currentButton", null);

        try
        {
            Components.run(() -> ui.repaintLoc(true, null));
            Components.waitForTheLocRender(ui);
        }
        finally
        {
            MainWindow.set(ui, "currentButton", chosen);
        }
    }

    /**
     * A function icon still loading for the locomotive that was active stays off the button of the one chosen since
     * (OB-598): once the late icon arrives, the button still shows its own locomotive's.
     *
     * MUTATION: drop the `FUNCTION_ICON_REQUEST` check in `renderActiveLoc`'s icon task and this goes red.
     */
    @Test
    public void testALateIconForTheLastLocomotiveStaysOffTheNextOnesButton() throws Exception
    {
        MarklinLocomotive last = newMM2("Late icon UI", 96);
        MarklinLocomotive next = newMM2("Next icon UI", 97);

        String nexts = picture("quick", 40, 10);

        assertTrue(last.setLocalFunctionImageURL(0, picture("slow", 10, 40)) && next.setLocalFunctionImageURL(0, nexts),
            "precondition: an MM2 locomotive has no f0 to give a custom icon");

        int nextsHeight = ui.getLocIcon(nexts, LocomotiveFunctionsTab.BUTTON_ICON_WIDTH).getIconHeight();

        chooseWhileAPictureIsHeld(last, next);

        assertEquals(iconHeight(0), nextsHeight, "precondition: the next locomotive's own f0 icon never reached its button");

        release.countDown();
        Components.waitForTheLocRender(ui);

        assertEquals(iconHeight(0), nextsHeight,
            "f0's button shows the icon of the locomotive that was active before: its fetch was slow, and it landed"
            + " on the button after another locomotive was chosen (OB-598)");
    }

    /**
     * And past the next one's own functions: a late f10 icon stays off the button an MM2 locomotive leaves blank.
     *
     * MUTATION: drop the `putClientProperty(FUNCTION_ICON_REQUEST, null)` for the buttons past `getNumF()`: red.
     */
    @Test
    public void testALateIconStaysOffAButtonPastTheNextOnesFunctions() throws Exception
    {
        MarklinLocomotive last = made(model.newMFXLocomotive("Late f10 UI", 99));
        MarklinLocomotive next = newMM2("Next f10 UI", 88);

        assertTrue(last.setLocalFunctionImageURL(10, picture("slow", 10, 40)) && next.getNumF() <= 10,
            "precondition: no f10 on the MFX locomotive, or one on the MM2 locomotive");

        chooseWhileAPictureIsHeld(last, next);

        assertEquals(iconHeight(10), -1, "precondition: f10 has an icon for an MM2 locomotive");

        release.countDown();
        Components.waitForTheLocRender(ui);

        assertEquals(iconHeight(10), -1, "f10's button, blank for an MM2 locomotive, shows the icon of the"
            + " locomotive that was active before: its fetch was slow and landed after the change (OB-598)");
    }

    /**
     * A new icon leaves the button blank while it loads, not showing the last locomotive's meanwhile (OB-598).
     *
     * MUTATION: drop the `bt.setIcon(null)` that blanks a button whose icon request changed, and this goes red.
     */
    @Test
    public void testAButtonIsBlankWhileItsNewIconLoads() throws Exception
    {
        MarklinLocomotive next = newMM2("Held icon UI", 85);

        assertTrue(next.setLocalFunctionImageURL(0, picture("slow", 40, 10)), "precondition: an MM2 locomotive has no f0");

        showOneWithAnF0Icon();
        holdSlowPictures();

        MainWindow.askToShow(ui, next);
        awaitAsked("the next locomotive's f0 icon was never asked for");
        Components.drain(2);

        assertEquals(iconHeight(0), -1,
            "f0's button shows the last locomotive's icon while the next one's is loading (OB-598)");
    }

    /**
     * An f0 picture that will not decode leaves the button blank, not showing the last locomotive's (OB-598).
     *
     * MUTATION: drop the `bt.setIcon(null)` that blanks a button whose icon request changed, and this goes red.
     */
    @Test
    public void testAnIconThatWillNotDecodeLeavesTheButtonBlank() throws Exception
    {
        MarklinLocomotive next = newMM2("Bad icon UI", 83);

        assertTrue(next.setLocalFunctionImageURL(0, picture("bad", 1, 1)), "precondition: an MM2 locomotive has no f0");

        showOneWithAnF0Icon();
        MainWindow.show(ui, next);

        assertEquals(iconHeight(0), -1,
            "f0's button kept the last locomotive's icon when the next one's would not decode (OB-598)");
    }

    /**
     * A function with no icon leaves the button blank after a locomotive whose f0 had one (OB-598).
     *
     * MUTATION: drop the `bt.setIcon(null)` that blanks a button whose icon request changed, and this goes red.
     */
    @Test
    public void testAFunctionWithNoIconLeavesTheButtonBlank() throws Exception
    {
        MarklinLocomotive next = newMM2("No icon UI", 82);

        next.setFunctionType(0, 0, next.getFunctionTriggerTypes()[0]);

        assertTrue(next.getFunctionType(0) == 0 && next.getLocalFunctionImageURL(0) == null,
            "precondition: f0 still has an icon");

        showOneWithAnF0Icon();
        MainWindow.show(ui, next);

        assertEquals(iconHeight(0), -1,
            "f0's button kept the last locomotive's icon for a function that has none (OB-598)");
    }

    /**
     * The picture of the locomotive being driven is set on the event thread (OB-598).
     *
     * MUTATION: also set `locIcon`'s icon in `renderActiveLoc`'s picture task, before its `invokeLater`: red.
     */
    @Test
    public void testTheDrivenLocomotivesPictureIsShownOnTheEventThread() throws Exception
    {
        assertFalse(threadsShowing(MainWindow.drivenPicture(ui), "Driven UI", 81).contains(false),
            "the picture of the locomotive being driven was set on its loader thread, where Swing must not be touched");
    }

    /**
     * A keyboard key's locomotive picture is set on the event thread (OB-598).
     *
     * MUTATION: also set the button's icon in `repaintIcon`'s loader task, before its `invokeLater`: red.
     */
    @Test
    public void testTheKeyboardsPictureIsShownOnTheEventThread() throws Exception
    {
        assertFalse(threadsShowing(MainWindow.chosenKey(ui), "Keyed UI", 80).contains(false),
            "a keyboard key's locomotive picture was set on its loader thread, where Swing must not be touched");
    }

    /**
     * A late picture for the locomotive that was driven stays off the one driven since (OB-598).
     *
     * MUTATION: in `renderActiveLoc`'s picture `invokeLater`, check only `this.activeLoc == null`: red.
     */
    @Test
    public void testALatePictureStaysOffTheNextDrivenLocomotive() throws Exception
    {
        MarklinLocomotive last = newMM2("Late picture UI", 78);
        MarklinLocomotive next = newMM2("Next picture UI", 77);
        JLabel shown = MainWindow.drivenPicture(ui);

        String nexts = picture("quick", 40, 10);

        last.setImageURL(picture("slow", 10, 40));
        next.setImageURL(nexts);

        int nextsHeight = ui.getLocIcon(nexts, LocomotiveIconActions.LOC_ICON_WIDTH, LocomotiveIconActions.LOC_ICON_HEIGHT)
            .getIconHeight();

        chooseWhileAPictureIsHeld(last, next);

        assertEquals(height(shown.getIcon()), nextsHeight, "precondition: the next locomotive's picture never showed");

        release.countDown();
        Components.waitForTheLocRender(ui);

        assertEquals(height(shown.getIcon()), nextsHeight,
            "the picture of the locomotive driven before landed over the one driven now, its load being slow (OB-598)");
    }

    /**
     * A late picture that fails, for the locomotive a key had, leaves the picture of the one put on it since (OB-598).
     *
     * MUTATION: drop both tests of `repaintIcon`'s late half, or call `noImageButton` on a failure before them: red.
     */
    @Test
    public void testALateFailedPictureStaysOffTheKeysNextLocomotive() throws Exception
    {
        MarklinLocomotive last = newMM2("Late key UI", 76);
        MarklinLocomotive next = newMM2("Next key UI", 75);

        last.setImageURL(picture("slowbad", 1, 1));
        next.setImageURL(picture("quick", 40, 10));

        holdSlowPictures();

        putOnKeyA(last);
        awaitAsked("the key never asked for the picture");

        putOnKeyA(next);
        assertTrue(Components.waitFor(() -> keyA.getIcon() != null, 10000), "precondition: the next picture never showed");

        release.countDown();
        MainWindow.awaitTheKeysPictures(ui);

        assertNotNull(keyA.getIcon(), "the key's picture was taken off when the picture of the locomotive it had before"
            + " failed to load, after the next one was put on it (OB-598)");
    }

    /**
     * The page turned while a key's picture loads: the same locomotive on that key of the second page still gets it
     * (OB-708).
     *
     * MUTATION: in `repaintIcon`'s late half, ask for the same page number too: red.
     */
    @Test
    public void testALatePictureReachesItsLocomotiveOnThePageTurnedTo() throws Exception
    {
        aSlowPictureOnKeyA();

        Components.run(() -> ui.switchLocMapping(2));
        Components.settle();

        release.countDown();
        MainWindow.awaitTheKeysPictures(ui);

        assertNotNull(keyA.getIcon(), "the key on the page turned to stays without the picture");
    }

    /**
     * A local picture chosen while the Central Station's still loads stays when that one arrives (OB-709); redrawn as
     * `LocomotiveIconActions.setLocIcon` ends.
     *
     * MUTATION: in `repaintIcon`'s late half, leave out the test on `pictureAsked`: red.
     */
    @Test
    public void testALatePictureDoesNotReplaceTheOneChosenSince() throws Exception
    {
        MarklinLocomotive slow = aSlowPictureOnKeyA();

        slow.setLocalImageURL(picture("chosen", 40, 30));
        ui.repaintMappings(Collections.singletonList(slow), true);

        assertTrue(Components.waitFor(() -> keyA.getIcon() != null, 10000), "precondition: the one chosen never showed");

        Icon chosen = keyA.getIcon();

        release.countDown();
        MainWindow.awaitTheKeysPictures(ui);

        assertSame(keyA.getIcon(), chosen, "the late picture took the place of the one chosen since");
    }

    /**
     * A key's picture carries the key's own letter as its shadow after the keyboard layout changes.
     *
     * MUTATION: in `applyKeyboardType`, put the five `repaintIcon` calls back before the loop that sets the letters.
     */
    @Test
    public void testAKeysPictureShadowsItsLetterAfterALayoutChange() throws Exception
    {
        MarklinLocomotive shadowed = newMM2("Shadow UI", 74);

        // White, so the black shadow shows; the name on the key's label first, so the layout change redraws only
        // through its own five calls
        shadowed.setImageURL(picture("white", 66, 40));
        ui.currentLocMapping().put(keyA, shadowed);
        Components.run(() -> ui.repaintMappings());

        assertTrue(Components.waitFor(() -> MainWindow.nameUnder(ui, keyA).equals("Shadow UI"), 10000),
            "precondition: the key never showed the locomotive's name");
        MainWindow.awaitTheKeysPictures(ui);

        for (String layout : new String[] {"AZERTY", "QWERTY"})
        {
            MainWindow.setKeyboardLayout(ui, layout);
            MainWindow.awaitTheKeysPictures(ui);
        }

        BufferedImage afterTheChange = pictureOnKeyA();

        MainWindow.drawKey(ui, keyA, shadowed);
        MainWindow.awaitTheKeysPictures(ui);

        assertTrue(Rendered.same(afterTheChange, pictureOnKeyA()), "after AZERTY and then QWERTY, the A key's"
            + " picture carries another letter's shadow than a fresh draw for its letter " + keyA.getText());
    }

    /**
     * The chooser's picture of a locomotive is fetched off the event thread and shown on it (OB-598).
     *
     * MUTATION: set `locIcon`'s icon in `LocomotiveSelectorItem`'s loader task, not through `invokeLater`: red.
     */
    @Test
    public void testTheChoosersPictureIsShownOnTheEventThread() throws Exception
    {
        MarklinLocomotive pictured = newMM2("Pictured UI", 98);

        pictured.setImageURL(picture("slow", 40, 30));
        holdSlowPictures();

        LocomotiveSelectorItem item =
            Components.onTheEventThread(() -> new LocomotiveSelectorItem(pictured, ui.getLocSelector()));

        JLabel shown = (JLabel) Reflect.get(LocomotiveSelectorItem.class, item, "locIcon");
        List<Boolean> onTheEventThread = new CopyOnWriteArrayList<>();

        // Listening before the held picture is let go, so the set it waits on is seen
        shown.addPropertyChangeListener("icon", e -> onTheEventThread.add(SwingUtilities.isEventDispatchThread()));

        awaitAsked("the chooser never asked for the picture");

        release.countDown();

        assertTrue(Components.waitFor(() -> !onTheEventThread.isEmpty(), 10000),
            "precondition: the picture never reached the chooser");

        assertEquals(onTheEventThread, Collections.singletonList(true),
            "the chooser's picture was set on its loader thread, where Swing must not be touched (OB-598)");
    }

    /**
     * A locomotive's direction echo does not build the autonomy session on the thread it arrives on.
     * `followDirectionChanges` runs inside the window's monitor, from `repaintLoc`, on whatever thread the Central
     * Station's message came in on, and it asked `getAutonomySession()`, the lazy builder that parses every page; the
     * event thread takes that monitor at the end of every locomotive render, so a session built there held the whole
     * window up.  The rule is to read the field, as `repaintTimetable` does.
     */
    @Test
    public void testADirectionEchoDoesNotBuildTheSession() throws Exception
    {
        MarklinLocomotive anyone = newMM2("MU echo UI", 95);

        // The railway graph exists, so the guard gets as far as asking about the session.
        model.getAutoLayout();

        if (!model.hasAutoLayout()) throw new AssertionError("no autonomy layout to follow directions on");

        // A session the getter can give here - the window built one when it was set up - so the claim below is
        // not about a fixture that has none to build.  The window keeps it; it is put back at the end.
        AutonomySession built = Components.onTheEventThread(ui::getAutonomySession);

        if (built == null) throw new AssertionError("this sandbox builds no autonomy session at all");

        // The session gone and the railway graph still there - the moment between a reset and the event
        // thread's rebuild.
        MainWindow.setSession(ui, null);

        try
        {
            // On an ordinary thread, the way a locomotive message arrives.
            Thread message = new Thread(() -> ui.repaintLoc(false, Collections.singletonList(anyone)), "a locomotive message");

            message.start();
            message.join(30000);

            assertFalse(message.isAlive(), "precondition: the repaint never returned");

            assertNull(MainWindow.sessionHeld(ui),
                "a direction echo arriving on a message thread built the autonomy session - every page parsed,"
                + " inside the window's monitor - where the rule is to read the field and leave the building to"
                + " the event thread (FTN-B2, SV-B2)");
        }
        finally
        {
            Components.waitForTheLocRender(ui);

            // PUT BACK, so the window and its viewer panel still agree about the session for anything after this.
            if (MainWindow.sessionHeld(ui) == null) MainWindow.setSession(ui, built);
        }
    }

    private static String whatTheConsistIs(MarklinLocomotive head)
    {
        StringBuilder said = new StringBuilder();

        said.append("\n  Head ").append(head.getName())
            .append(": decoder ").append(head.getDecoderType())
            .append(", address ").append(head.getAddress())
            .append(", getNumF ").append(head.getNumF())
            .append(", drivableFunctionCount ").append(head.drivableFunctionCount());

        for (Locomotive member : head.getLinkedLocomotives().keySet())
        {
            said.append("\n  Member ").append(member == null ? "NULL" : member.getName())
                .append(": getNumF ").append(member == null ? "-" : member.getNumF());

            if (member instanceof MarklinLocomotive)
            {
                said.append(", decoder ").append(((MarklinLocomotive) member).getDecoderType())
                    .append(", address ").append(((MarklinLocomotive) member).getAddress());
            }
        }

        Locomotive showing = ui.getActiveLoc();

        said.append("\n  The window is drawing: ")
            .append(showing == null ? "nothing" : showing.getName())
            .append(showing == head ? " (which is this head)" : " (which is NOT this head)");

        return said.toString();
    }

    /**
     * A function button left pressed by one locomotive is released for the next, which has no such function.
     *
     * MUTATION: in `repaintLoc`, press or release only the buttons below `getNumF()`, and this fails.
     */
    @Test
    public void testAButtonPastTheNextOnesFunctionsIsReleased() throws Exception
    {
        MarklinLocomotive many = made(model.newMFXLocomotive("F10 on", 93));
        MarklinLocomotive few = newMM2("F10 none", 94);

        assertTrue(many.getNumF() > 10 && few.getNumF() <= 10, "precondition: F10 is not the first one's alone");
        many.setF(10, true);
        MainWindow.show(ui, many);
        assertTrue(Components.onTheEventThread(MainWindow.functionButton(ui, 10)::isSelected), "precondition: F10 is not on");

        MainWindow.show(ui, few);
        assertFalse(Components.onTheEventThread(MainWindow.functionButton(ui, 10)::isSelected),
            "F10 is still pressed for a locomotive without it");
    }

    /**
     * A button the consist can drive past its head's own range carries no text (OB-213).  Asserted on the same consist
     * the first claim lights, because the button is offered AND looks like every other iconless one; a claim about
     * enablement alone passed while the label said "F6".
     */
    @Test(dependsOnMethods = "testAMixedConsistLightsTheWiderRange")
    public void testTheWidenedButtonsCarryNoText() throws Exception
    {
        MarklinLocomotive head = model.getLocByName("MU head UI");

        assertNotNull(head, "the mixed consist is gone, so there is no widened button to look at");

        MainWindow.show(ui, head);

        assertTrue(MainWindow.functionButton(ui, 6).isEnabled(),
            "precondition: f6 is not offered for this consist, so there is no widened button here and"
            + " the claim below would pass on a button nobody widened");

        String label = MainWindow.functionButton(ui, 6).getText();

        assertTrue(label == null || label.isEmpty(),
            "f6 is offered through an MFX member and its button is labelled \"" + label + "\". Adam,"
            + " OB-213: \"don't print 'F<x>' text labels on the function buttons - keep the label blank"
            + " as is the default.\" A number on some buttons and not others reads as a difference in"
            + " kind, and there is none - these are ordinary buttons whose decoder has no icon.");

        assertNull(MainWindow.functionButton(ui, 6).getIcon(),
            "f6's button carries an icon past the head's own range, which reads a function-type table"
            + " sized to the head's decoder - the hazard getF's javadoc warns about");
    }

    /** The same two calls `core.testMultiUnitMembership` uses to build a consist. */
    private static void link(MarklinLocomotive head, MarklinLocomotive member)
    {
        head.preSetLinkedLocomotives(Collections.singletonMap(member.getName(), 1.0));
        head.setLinkedLocomotives();
    }

    /** An MM2 locomotive for one claim, taken out of the database after it. */
    private static MarklinLocomotive newMM2(String name, int address) throws Exception
    {
        return made(model.newMM2Locomotive(name, address));
    }

    private static MarklinLocomotive made(MarklinLocomotive loc)
    {
        MADE.add(loc);

        return loc;
    }

    /** Holds every "slow" picture asked for from now on, until `release` opens. */
    private static void holdSlowPictures()
    {
        asked = new CountDownLatch(1);
        release = new CountDownLatch(1);
    }

    /** Waits until a held picture has been asked for. */
    private static void awaitAsked(String neverAsked) throws Exception
    {
        assertTrue(asked.await(10, TimeUnit.SECONDS), "precondition: " + neverAsked);
    }

    /** Holds this thread until `release` opens, ten seconds at most. */
    private static void awaitRelease()
    {
        Settle.await(release, 10, TimeUnit.SECONDS);
    }

    /** Shows a locomotive whose f0 has an icon, for the one shown next to take off its button. */
    private static void showOneWithAnF0Icon() throws Exception
    {
        MarklinLocomotive last = newMM2("Icon before UI", 84);
        String lasts = picture("quick", 10, 40);

        assertTrue(last.setLocalFunctionImageURL(0, lasts), "precondition: an MM2 locomotive has no f0");

        MainWindow.show(ui, last);

        assertEquals(iconHeight(0), ui.getLocIcon(lasts, LocomotiveFunctionsTab.BUTTON_ICON_WIDTH).getIconHeight(),
            "precondition: the first locomotive's f0 icon never reached its button");
    }

    /**
     * Shows `last` until its held picture is asked for, then `next`, and waits until next is drawn; the held picture waits
     * for `release`.
     */
    private static void chooseWhileAPictureIsHeld(Locomotive last, Locomotive next) throws Exception
    {
        Components.waitForTheLocRender(ui);

        holdSlowPictures();

        MainWindow.askToShow(ui, last);
        awaitAsked("the last locomotive's icon was never asked for");

        MainWindow.askToShow(ui, next);
        MainWindow.awaitTheDrawingWithoutAPicture(ui);
    }

    /** Puts a locomotive on the A key of the page showing, and draws the key. */
    private static void putOnKeyA(Locomotive loc)
    {
        Components.run(() ->
        {
            ui.currentLocMapping().put(keyA, loc);

            MainWindow.drawKey(ui, keyA, loc);
        });
    }

    /** A locomotive on the A key of pages 1 and 2, page 1 showing and its picture held. */
    private static MarklinLocomotive aSlowPictureOnKeyA() throws Exception
    {
        MarklinLocomotive slow = newMM2("Slow key UI", 73);

        slow.setImageURL(picture("slow", 40, 10));
        holdSlowPictures();

        Components.run(() ->
        {
            ui.locMapping(1).put(keyA, slow);
            ui.locMapping(2).put(keyA, slow);
            ui.switchLocMapping(1);
        });

        awaitAsked("the key never asked for the picture");

        return slow;
    }

    /** The A key's picture, as it paints. */
    private static BufferedImage pictureOnKeyA()
    {
        return Components.onTheEventThread(() ->
        {
            assertNotNull(keyA.getIcon(), "precondition: the key shows no picture");

            return Pixels.of(keyA.getIcon());
        });
    }

    /**
     * A PNG of this size served on this computer ("bad": bytes that are no picture; "white": white, not black), at a URL
     * no other call returns (the picture cache keys on it).
     */
    private static synchronized String picture(String name, int width, int height) throws Exception
    {
        if (pictures == null)
        {
            pictures = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

            // A thread per request, so a held picture does not hold the others
            picturesThreads = Executors.newCachedThreadPool();
            pictures.setExecutor(picturesThreads);

            pictures.createContext("/", exchange ->
            {
                String[] size = exchange.getRequestURI().getPath().split("[-.]");

                if (size[0].contains("slow"))
                {
                    asked.countDown();
                    awaitRelease();
                }

                ByteArrayOutputStream png = new ByteArrayOutputStream();

                BufferedImage image = new BufferedImage(Integer.parseInt(size[1]),
                    Integer.parseInt(size[2]), BufferedImage.TYPE_INT_RGB);

                if (size[0].contains("white")) image.getGraphics().fillRect(0, 0, image.getWidth(), image.getHeight());

                if (size[0].contains("bad")) png.write("not a picture".getBytes(StandardCharsets.US_ASCII));
                else ImageIO.write(image, "png", png);

                exchange.sendResponseHeaders(200, png.size());
                exchange.getResponseBody().write(png.toByteArray());
                exchange.close();
            });

            pictures.start();
        }

        return "http://127.0.0.1:" + pictures.getAddress().getPort() + "/" + name + "-" + width + "-" + height + "-"
            + System.nanoTime() + ".png";
    }

    /** For each picture this part of the window is given once a new locomotive with one is put on the current key: on the event thread? */
    private static List<Boolean> threadsShowing(JComponent shown, String name, int address) throws Exception
    {
        MarklinLocomotive pictured = newMM2(name, address);
        List<Boolean> onTheEventThread = new CopyOnWriteArrayList<>();
        PropertyChangeListener heard = e ->
        {
            if (e.getNewValue() != null) onTheEventThread.add(SwingUtilities.isEventDispatchThread());
        };

        try
        {
            pictured.setImageURL(picture("quick", 40, 30));
            Components.waitForTheLocRender(ui);
            shown.addPropertyChangeListener("icon", heard);

            Components.run(() -> ui.mapLocToCurrentButton(name));

            assertTrue(Components.waitFor(() -> !onTheEventThread.isEmpty(), 10000), "precondition: no picture reached the window");

            Components.waitForTheLocRender(ui);

            return onTheEventThread;
        }
        finally
        {
            shown.removePropertyChangeListener("icon", heard);

            // The key is given back: mapping the same locomotive again takes it off
            Components.run(() -> ui.mapLocToCurrentButton(name));
        }
    }

    /** The height of a function button's icon, -1 for none. */
    private static int iconHeight(int function) throws Exception
    {
        return height(MainWindow.functionButton(ui, function).getIcon());
    }

    private static int height(Icon icon)
    {
        return icon == null ? -1 : icon.getIconHeight();
    }

}
