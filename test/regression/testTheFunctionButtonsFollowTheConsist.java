package regression;

import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import javax.swing.JLabel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveFunctionsTab;
import org.traincontrol.gui.locomotive.LocomotiveSelectorItem;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import support.Components;
import support.Display;
import support.Reflect;
import support.Teardown;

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
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    /** Pictures served on this computer; one whose name starts "slow" is held until `release` opens. */
    private static HttpServer pictures;
    private static ExecutorService picturesThreads;
    private static volatile CountDownLatch asked = new CountDownLatch(0), release = new CountDownLatch(0);

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the function buttons are on a window");

        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulated();

        javax.swing.SwingUtilities.invokeAndWait(() -> ui = new TrainControlUI());

        ui.setViewListener(model, new java.util.concurrent.CountDownLatch(1));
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

        show(head);

        assertTrue(button(6).isEnabled(),
            "f6 is greyed for a consist that can drive it. Adam, MT-359: \"does it propagate to the UI"
            + " check that determines which function buttons are active?\" - setF accepts it, a"
            + " keyboard shortcut works, and the button says no");

        assertTrue(button(6).isVisible(), "f6 is not even on screen for a consist that can drive it");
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

        show(head);

        assertFalse(button(6).isEnabled(),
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

        show(plain);

        assertFalse(button(6).isEnabled(), "precondition: f6 is lit for the all-MM2 consist even when shown alone");

        Field active = Reflect.field(TrainControlUI.class, "activeLoc");

        final java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        Reflect.set(TrainControlUI.class, null, "beforeARenderIsPosted", (Runnable) () ->
        {
            held.countDown();

            try
            {
                release.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });

        try
        {
            // A render about a locomotive that is not shown: when it paints, it leaves the panel as it is.
            javax.swing.SwingUtilities.invokeAndWait(() ->
                ui.repaintLoc(false, java.util.Collections.<Locomotive>singletonList(notShown)));

            assertTrue(held.await(10, java.util.concurrent.TimeUnit.SECONDS),
                "precondition: the renderer never reached the hook, so no render is in flight");

            // ... and, while that render is certainly in flight, the mixed consist.
            active.set(ui, mixed);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.repaintLoc(true, null));
        }
        finally
        {
            Reflect.set(TrainControlUI.class, null, "beforeARenderIsPosted", null);

            release.countDown();
        }

        Components.waitForTheLocRender(ui);

        assertTrue(button(6).isEnabled(),
            "the mixed consist was asked for while a render was in flight, and the window still shows the"
            + " all-MM2 consist's buttons - f6 greyed for a consist that can drive it. The request was not kept"
            + " and run when that render finished (TDR-B5, FTN-B1)");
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
        MarklinLocomotive last = model.newMM2Locomotive("Late icon UI", 96);
        MarklinLocomotive next = model.newMM2Locomotive("Next icon UI", 97);

        try
        {
            String nexts = picture("quick", 40, 10);

            assertTrue(last.setLocalFunctionImageURL(0, picture("slow", 10, 40)) && next.setLocalFunctionImageURL(0, nexts),
                "precondition: an MM2 locomotive has no f0 to give a custom icon");

            int nextsHeight = ui.getLocIcon(nexts, LocomotiveFunctionsTab.BUTTON_ICON_WIDTH).getIconHeight();

            chooseWhileAnIconIsHeld(last, next);

            assertEquals(iconHeight(0), nextsHeight, "precondition: the next locomotive's own f0 icon never reached its button");

            release.countDown();
            Components.waitForTheLocRender(ui);

            assertEquals(iconHeight(0), nextsHeight,
                "f0's button shows the icon of the locomotive that was active before: its fetch was slow, and it landed"
                + " on the button after another locomotive was chosen (OB-598)");
        }
        finally
        {
            release.countDown();

            model.deleteLoc("Late icon UI");
            model.deleteLoc("Next icon UI");
        }
    }

    /**
     * And past the next one's own functions: a late f10 icon stays off the button an MM2 locomotive leaves blank.
     *
     * MUTATION: drop the `putClientProperty(FUNCTION_ICON_REQUEST, null)` for the buttons past `getNumF()`: red.
     */
    @Test
    public void testALateIconStaysOffAButtonPastTheNextOnesFunctions() throws Exception
    {
        MarklinLocomotive last = model.newMFXLocomotive("Late f10 UI", 99);
        MarklinLocomotive next = model.newMM2Locomotive("Next f10 UI", 88);

        try
        {
            assertTrue(last.setLocalFunctionImageURL(10, picture("slow", 10, 40)) && next.getNumF() <= 10,
                "precondition: no f10 on the MFX locomotive, or one on the MM2 locomotive");

            chooseWhileAnIconIsHeld(last, next);

            assertEquals(iconHeight(10), -1, "precondition: f10 has an icon for an MM2 locomotive");

            release.countDown();
            Components.waitForTheLocRender(ui);

            assertEquals(iconHeight(10), -1, "f10's button, blank for an MM2 locomotive, shows the icon of the"
                + " locomotive that was active before: its fetch was slow and landed after the change (OB-598)");
        }
        finally
        {
            release.countDown();

            model.deleteLoc("Late f10 UI");
            model.deleteLoc("Next f10 UI");
        }
    }

    /**
     * A new icon leaves the button blank while it loads, not showing the last locomotive's meanwhile (OB-598).
     *
     * MUTATION: drop the `bt.setIcon(null)` that blanks a button whose icon request changed, and this goes red.
     */
    @Test
    public void testAButtonIsBlankWhileItsNewIconLoads() throws Exception
    {
        MarklinLocomotive next = model.newMM2Locomotive("Held icon UI", 85);

        try
        {
            assertTrue(next.setLocalFunctionImageURL(0, picture("slow", 40, 10)), "precondition: an MM2 locomotive has no f0");

            asked = new CountDownLatch(1);
            release = new CountDownLatch(1);

            assertEquals(f0After(next, () ->
            {
                SwingUtilities.invokeAndWait(() -> ui.repaintLoc(true, null));

                assertTrue(asked.await(10, TimeUnit.SECONDS), "precondition: the next locomotive's f0 icon was never asked for");

                Components.drain(2);
            }), -1, "f0's button shows the last locomotive's icon while the next one's is loading (OB-598)");
        }
        finally
        {
            release.countDown();
            Components.waitForTheLocRender(ui);

            model.deleteLoc("Held icon UI");
        }
    }

    /**
     * An f0 picture that will not decode leaves the button blank, not showing the last locomotive's (OB-598).
     *
     * MUTATION: drop the `bt.setIcon(null)` that blanks a button whose icon request changed, and this goes red.
     */
    @Test
    public void testAnIconThatWillNotDecodeLeavesTheButtonBlank() throws Exception
    {
        MarklinLocomotive next = model.newMM2Locomotive("Bad icon UI", 83);

        try
        {
            assertTrue(next.setLocalFunctionImageURL(0, picture("bad", 1, 1)), "precondition: an MM2 locomotive has no f0");

            assertEquals(f0After(next, () -> show(next)), -1,
                "f0's button kept the last locomotive's icon when the next one's would not decode (OB-598)");
        }
        finally
        {
            model.deleteLoc("Bad icon UI");
        }
    }

    /**
     * A function with no icon leaves the button blank after a locomotive whose f0 had one (OB-598).
     *
     * MUTATION: drop the `bt.setIcon(null)` that blanks a button whose icon request changed, and this goes red.
     */
    @Test
    public void testAFunctionWithNoIconLeavesTheButtonBlank() throws Exception
    {
        MarklinLocomotive next = model.newMM2Locomotive("No icon UI", 82);

        try
        {
            next.setFunctionType(0, 0, next.getFunctionTriggerTypes()[0]);

            assertTrue(next.getFunctionType(0) == 0 && next.getLocalFunctionImageURL(0) == null,
                "precondition: f0 still has an icon");

            assertEquals(f0After(next, () -> show(next)), -1,
                "f0's button kept the last locomotive's icon for a function that has none (OB-598)");
        }
        finally
        {
            model.deleteLoc("No icon UI");
        }
    }

    /**
     * The picture of the locomotive being driven is set on the event thread (OB-598).
     *
     * MUTATION: also set `locIcon`'s icon in `renderActiveLoc`'s picture task, before its `invokeLater`: red.
     */
    @Test
    public void testTheDrivenLocomotivesPictureIsShownOnTheEventThread() throws Exception
    {
        assertFalse(threadsShowing("locIcon", "Driven UI", 81).contains(false),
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
        assertFalse(threadsShowing("currentButton", "Keyed UI", 80).contains(false),
            "a keyboard key's locomotive picture was set on its loader thread, where Swing must not be touched");
    }

    /**
     * The chooser's picture of a locomotive is fetched off the event thread and shown on it (OB-598).
     *
     * MUTATION: set `locIcon`'s icon in `LocomotiveSelectorItem`'s loader task, not through `invokeLater`: red.
     */
    @Test
    public void testTheChoosersPictureIsShownOnTheEventThread() throws Exception
    {
        MarklinLocomotive pictured = model.newMM2Locomotive("Pictured UI", 98);

        asked = new CountDownLatch(1);
        release = new CountDownLatch(1);

        try
        {
            pictured.setImageURL(picture("slow", 40, 30));

            LocomotiveSelectorItem item =
                Components.onTheEventThread(() -> new LocomotiveSelectorItem(pictured, ui.getLocSelector()));

            JLabel shown = (JLabel) Reflect.get(LocomotiveSelectorItem.class, item, "locIcon");
            List<Boolean> onTheEventThread = new java.util.concurrent.CopyOnWriteArrayList<>();

            // Listening before the held picture is let go, so the set it waits on is seen
            shown.addPropertyChangeListener("icon", e -> onTheEventThread.add(SwingUtilities.isEventDispatchThread()));

            assertTrue(asked.await(10, TimeUnit.SECONDS), "precondition: the chooser never asked for the picture");

            release.countDown();

            assertTrue(Components.waitFor(() -> !onTheEventThread.isEmpty(), 10000),
                "precondition: the picture never reached the chooser");

            assertEquals(onTheEventThread, java.util.Collections.singletonList(true),
                "the chooser's picture was set on its loader thread, where Swing must not be touched (OB-598)");
        }
        finally
        {
            release.countDown();

            model.deleteLoc("Pictured UI");
        }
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
        MarklinLocomotive anyone = model.newMM2Locomotive("MU echo UI", 95);

        final Object[] built = new Object[1];

        try
        {
            Field session = Reflect.field(TrainControlUI.class, "autonomySession");

            // The railway graph exists, so the guard gets as far as asking about the session.
            model.getAutoLayout();

            if (!model.hasAutoLayout()) throw new AssertionError("no autonomy layout to follow directions on");

            // A session the getter can give here - the window built one when it was set up - so the claim below is
            // not about a fixture that has none to build.  The window keeps it; it is put back at the end.
            javax.swing.SwingUtilities.invokeAndWait(() -> built[0] = ui.getAutonomySession());

            if (built[0] == null) throw new AssertionError("this sandbox builds no autonomy session at all");

            // The session gone and the railway graph still there - the moment between a reset and the event
            // thread's rebuild.
            session.set(ui, null);

            // On an ordinary thread, the way a locomotive message arrives.
            Thread message = new Thread(() -> ui.repaintLoc(false,
                java.util.Collections.<Locomotive>singletonList(anyone)), "a locomotive message");

            message.start();
            message.join(30000);

            assertFalse(message.isAlive(), "precondition: the repaint never returned");

            assertNull(session.get(ui),
                "a direction echo arriving on a message thread built the autonomy session - every page parsed,"
                + " inside the window's monitor - where the rule is to read the field and leave the building to"
                + " the event thread (FTN-B2, SV-B2)");
        }
        finally
        {
            Components.waitForTheLocRender(ui);

            // PUT BACK, so the window and its viewer panel still agree about the session for anything after this.
            if (built[0] != null)
            {
                Field restore = Reflect.field(TrainControlUI.class, "autonomySession");

                if (restore.get(ui) == null) restore.set(ui, built[0]);
            }

            model.deleteLoc("MU echo UI");
        }
    }

    private static String whatTheConsistIs(MarklinLocomotive head) throws Exception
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

        Object showing = Reflect.get(TrainControlUI.class, ui, "activeLoc");

        said.append("\n  The window is drawing: ")
            .append(showing == null ? "nothing" : ((Locomotive) showing).getName())
            .append(showing == head ? " (which is this head)" : " (which is NOT this head)");

        return said.toString();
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

        show(head);

        assertTrue(button(6).isEnabled(),
            "precondition: f6 is not offered for this consist, so there is no widened button here and"
            + " the claim below would pass on a button nobody widened");

        String label = button(6).getText();

        assertTrue(label == null || label.isEmpty(),
            "f6 is offered through an MFX member and its button is labelled \"" + label + "\". Adam,"
            + " OB-213: \"don't print 'F<x>' text labels on the function buttons - keep the label blank"
            + " as is the default.\" A number on some buttons and not others reads as a difference in"
            + " kind, and there is none - these are ordinary buttons whose decoder has no icon.");

        assertNull(button(6).getIcon(),
            "f6's button carries an icon past the head's own range, which reads a function-type table"
            + " sized to the head's decoder - the hazard getF's javadoc warns about");
    }

    /** The same two calls `core.testMultiUnitMembership` uses to build a consist. */
    private static void link(MarklinLocomotive head, MarklinLocomotive member)
    {
        java.util.Map<String, Double> list = new HashMap<>();

        list.put(member.getName(), 1.0);

        head.preSetLinkedLocomotives(list);
        head.setLinkedLocomotives();
    }

    /** Makes this locomotive the active one and lets the window draw its panel. */
    private static void show(Locomotive loc) throws Exception
    {
        // WAIT FOR THE WINDOW'S OWN RENDER, BEFORE AND AFTER: `repaintLoc` returns without doing anything while an
        // earlier render is running, so a `show` straight after another could have its repaint dropped and read the
        // previous consist's buttons.  One pump of the event thread was never a wait for either.
        Components.waitForTheLocRender(ui);

        Reflect.set(TrainControlUI.class, ui, "activeLoc", loc);

        javax.swing.SwingUtilities.invokeAndWait(() -> ui.repaintLoc(true, null));

        Components.waitForTheLocRender(ui);
    }

    /** A PNG of this size served on this computer ("bad": bytes that are no picture), at a URL no other call returns (the picture cache keys on it). */
    private static synchronized String picture(String name, int width, int height) throws Exception
    {
        if (pictures == null)
        {
            pictures = HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);

            // A thread per request, so a held picture does not hold the others
            picturesThreads = java.util.concurrent.Executors.newCachedThreadPool();
            pictures.setExecutor(picturesThreads);

            pictures.createContext("/", exchange ->
            {
                String[] size = exchange.getRequestURI().getPath().split("[-.]");

                if (size[0].endsWith("slow"))
                {
                    asked.countDown();

                    try
                    {
                        release.await(10, TimeUnit.SECONDS);
                    }
                    catch (InterruptedException e)
                    {
                        Thread.currentThread().interrupt();
                    }
                }

                java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();

                if (size[0].endsWith("bad")) png.write("not a picture".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                else javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(Integer.parseInt(size[1]),
                    Integer.parseInt(size[2]), java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png);

                exchange.sendResponseHeaders(200, png.size());
                exchange.getResponseBody().write(png.toByteArray());
                exchange.close();
            });

            pictures.start();
        }

        return "http://127.0.0.1:" + pictures.getAddress().getPort() + "/" + name + "-" + width + "-" + height + "-"
            + System.nanoTime() + ".png";
    }

    /** A step that can throw. */
    private interface Step
    {
        void run() throws Exception;
    }

    /** f0's icon height after a locomotive with a custom f0 icon is shown, `next` made active and `shown` run. */
    private static int f0After(Locomotive next, Step shown) throws Exception
    {
        MarklinLocomotive last = model.newMM2Locomotive("Icon before UI", 84);

        try
        {
            String lasts = picture("quick", 10, 40);

            assertTrue(last.setLocalFunctionImageURL(0, lasts), "precondition: an MM2 locomotive has no f0");

            show(last);

            assertEquals(iconHeight(0), ui.getLocIcon(lasts, LocomotiveFunctionsTab.BUTTON_ICON_WIDTH).getIconHeight(),
                "precondition: the first locomotive's f0 icon never reached its button");

            Reflect.set(TrainControlUI.class, ui, "activeLoc", next);
            shown.run();

            return iconHeight(0);
        }
        finally
        {
            model.deleteLoc("Icon before UI");
        }
    }

    /** For each picture a window field is given once a new locomotive with one is put on the current key: on the event thread? */
    private static List<Boolean> threadsShowing(String field, String name, int address) throws Exception
    {
        MarklinLocomotive pictured = model.newMM2Locomotive(name, address);
        javax.swing.JComponent shown = (javax.swing.JComponent) Reflect.get(TrainControlUI.class, ui, field);
        List<Boolean> onTheEventThread = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.beans.PropertyChangeListener heard = e ->
        {
            if (e.getNewValue() != null) onTheEventThread.add(SwingUtilities.isEventDispatchThread());
        };

        try
        {
            pictured.setImageURL(picture("quick", 40, 30));
            Components.waitForTheLocRender(ui);
            shown.addPropertyChangeListener("icon", heard);

            Components.onTheEventThread(() ->
            {
                ui.mapLocToCurrentButton(name);

                return null;
            });

            assertTrue(Components.waitFor(() -> !onTheEventThread.isEmpty(), 10000), "precondition: no picture reached " + field);

            Components.waitForTheLocRender(ui);

            return onTheEventThread;
        }
        finally
        {
            shown.removePropertyChangeListener("icon", heard);

            // The key is given back: mapping the same locomotive again takes it off
            Components.onTheEventThread(() ->
            {
                ui.mapLocToCurrentButton(name);

                return null;
            });

            model.deleteLoc(name);
        }
    }

    /**
     * Shows `last` until its held icon is asked for, then `next`, and waits until next's render and the loader's free
     * thread are done; the held icon waits for `release`.
     */
    private static void chooseWhileAnIconIsHeld(Locomotive last, Locomotive next) throws Exception
    {
        Components.waitForTheLocRender(ui);

        asked = new CountDownLatch(1);
        release = new CountDownLatch(1);

        Reflect.set(TrainControlUI.class, ui, "activeLoc", last);
        SwingUtilities.invokeAndWait(() -> ui.repaintLoc(true, null));

        assertTrue(asked.await(10, TimeUnit.SECONDS), "precondition: the last locomotive's icon was never asked for");

        Reflect.set(TrainControlUI.class, ui, "activeLoc", next);
        SwingUtilities.invokeAndWait(() -> ui.repaintLoc(true, null));

        assertTrue(Components.waitFor(() -> !(Boolean) Components.onTheEventThread(() ->
            Reflect.get(TrainControlUI.class, ui, "locRenderInFlight")), 10000), "precondition: the render never ended");

        ((ExecutorService) Reflect.get(TrainControlUI.class, ui, "ImageLoaderLoc")).submit(() -> null)
            .get(10, TimeUnit.SECONDS);

        Components.drain(2);
    }

    /** The height of a function button's icon, -1 for none. */
    private static int iconHeight(int fNumber) throws Exception
    {
        javax.swing.Icon icon = button(fNumber).getIcon();

        return icon == null ? -1 : icon.getIconHeight();
    }

    /** The button for a function number, out of the window's own map. */
    @SuppressWarnings("unchecked")
    private static JToggleButton button(int fNumber) throws Exception
    {
        HashMap<Integer, JToggleButton> buttons =
            (HashMap<Integer, JToggleButton>) Reflect.get(TrainControlUI.class, ui, "rFunctionMapping");

        JToggleButton button = buttons.get(fNumber);

        if (button == null) throw new AssertionError("this window has no button for f" + fNumber);

        return button;
    }
}
