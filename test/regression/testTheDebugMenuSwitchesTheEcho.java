package regression;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Display;
import support.Reflect;
import support.SourceOf;

/**
 * Preferences > Debug shows the echo of sent commands, grayed, in debug and simulation only (MT-488, FR-267).  In a
 * window started simulating and in debug, on a sandbox.  A test run is unattended, so the stored choice is neither read
 * into the flag nor written from it.
 *
 * MUTATION: leave the checkbox enabled, or mount the menu whatever the mode, and a claim fails.
 *
 * And what a Central Station sends shows in that window (FR-136): the power cut and a turnout thrown, each sent as the
 * station sends it (`support.Packets`), and Sync Full Function State asks the station, or does not, as its question is
 * answered.
 *
 * @author Adam
 */
public class testTheDebugMenuSwitchesTheEcho
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static boolean echoWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the menu is part of the window, and the window needs a display");

        echoWas = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("single-switch"));

        // Simulating, with a window, in debug.
        model = support.TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "there is no window");

        for (int pass = 0; pass < 6; pass++) SwingUtilities.invokeAndWait(() -> { });
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = echoWas;

        if (sandbox != null) sandbox.close();
    }

    /**
     * Preferences has a Debug submenu, in the ordinary face, holding the echo switch.
     */
    @Test
    public void testPreferencesHasADebugSubmenu() throws Exception
    {
        JMenu debug = debugMenu();

        assertNotNull(debug, "in debug and simulation the Preferences menu has no Debug submenu.  Adam, 2026-09-24:"
            + " \"a preference option (only when in debug+simulate mode) to turn on and off echoing\"");

        assertFalse(debug.getFont().isBold(), "Debug is drawn bold - Adam: \"I'd rather have debug be a non-bold heading"
            + " with a submenu that has the options\"");

        assertNotNull(echoItem(debug), "the Debug submenu has no Echo Sent Commands");
    }

    /**
     * In a simulation, where the echo is on, Echo Sent Commands shows it grayed: choosing it changes nothing (FR-267).
     *
     * MUTATION: leave the item enabled in `LayoutMenus.mountDebugMenu`, and this fails.
     */
    @Test(dependsOnMethods = "testPreferencesHasADebugSubmenu")
    public void testTheSwitchIsGrayedInASimulation() throws Exception
    {
        final JCheckBoxMenuItem echo = echoItem(debugMenu());

        final boolean was = MarklinControlStation.DEBUG_SIMULATE_PACKETS;

        assertEquals(echo.isSelected(), was, "the switch does not show whether echo is on");
        assertFalse(echo.isEnabled(), "Echo Sent Commands can be chosen in a simulation");

        SwingUtilities.invokeAndWait(() -> echo.doClick());

        assertEquals(MarklinControlStation.DEBUG_SIMULATE_PACKETS, was, "choosing Echo Sent Commands switched the echo");
    }

    /**
     * Mounted only in debug and simulation, and the stored choice applied there - asked of the source, since this window
     * is in that mode and a second window in another is a second start in one JVM.
     */
    @Test
    public void testItIsOfferedOnlyInDebugAndSimulation() throws Exception
    {
        String body = SourceOf.withoutComments(SourceOf.declaration("void mountDebugMenu()"));

        assertTrue(body.contains("isDebug()") && body.contains("isSimulation()"), "the Debug submenu is not held to"
            + " debug and simulation - \"visible only in this mode\": " + body);

        assertTrue(body.contains("Preference.ECHO_COMMANDS.flag()"), "the stored choice is not read when the menu is mounted, so it"
            + " has to be made again on every launch - \"so we don't need to recompile every time\"");
    }

    /**
     * The power cut at the station shows in the window: Power Off grayed and Power On offered; restored, the other way
     * round.
     *
     * MUTATION: in `MarklinControlStation.receiveMessage`, take out the STOP branch's
     * `if (this.view != null) this.view.updatePowerState();`.
     */
    @Test
    public void testAPowerCutAtTheStationShowsInTheWindow() throws Exception
    {
        final javax.swing.AbstractButton off = (javax.swing.AbstractButton) windowField("PowerOff");
        final javax.swing.AbstractButton on = (javax.swing.AbstractButton) windowField("OnButton");

        try
        {
            model.receiveMessage(support.Packets.powerGo());

            assertTrue(model.waitForPowerState(true, 10000), "precondition: the power is not on");

            assertTrue(support.Components.waitFor(() -> enabled(off) && !enabled(on), 10000), "precondition: the window"
                + " does not show the power on");

            model.receiveMessage(support.Packets.powerStop());

            assertTrue(model.waitForPowerState(false, 10000), "precondition: the station's stop did not cut the power");

            assertTrue(support.Components.waitFor(() -> !enabled(off) && enabled(on), 10000), "the station cut the power"
                + " and the window still offers Power Off, not Power On");

            model.receiveMessage(support.Packets.powerGo());

            assertTrue(support.Components.waitFor(() -> enabled(off) && !enabled(on), 10000), "the station restored the"
                + " power and the window still offers Power On");
        }
        finally
        {
            model.receiveMessage(support.Packets.powerGo());
        }
    }

    /**
     * A turnout thrown at the station shows on its key of the keyboard, and put straight again shows straight.
     *
     * MUTATION: in `MarklinControlStation.receiveMessage`, take out
     * `this.view.repaintSwitch(accessory.getAddress() + 1, accessory.getDecoderType());`.
     */
    @Test
    public void testATurnoutThrownAtTheStationShowsOnItsKey() throws Exception
    {
        final org.traincontrol.marklin.MarklinAccessory turnout = model.getAccessoryByAddressIfPresent(1,
            org.traincontrol.base.Accessory.accessoryDecoderType.MM2);

        assertNotNull(turnout, "precondition: the scenario's turnout, accessory 1, is not in the model");

        final org.traincontrol.gui.accessory.AccessoryKeyboard key = (org.traincontrol.gui.accessory.AccessoryKeyboard) windowField("keyboardKeys");

        assertEquals(support.Components.onTheEventThread(() -> key.numberOf(1)), "1", "precondition: the keyboard does not show"
            + " accessory 1 on its first key");

        try
        {
            model.receiveMessage(support.Packets.accessoryEcho(turnout, false));

            assertTrue(support.Components.waitFor(() -> !thrown(key), 10000), "precondition: the key does not show the"
                + " turnout straight");

            model.receiveMessage(support.Packets.accessoryEcho(turnout, true));

            assertTrue(support.Components.waitFor(() -> thrown(key), 10000), "the station threw the turnout and its key"
                + " still shows it straight");

            model.receiveMessage(support.Packets.accessoryEcho(turnout, false));

            assertTrue(support.Components.waitFor(() -> !thrown(key), 10000), "the station put the turnout straight and"
                + " its key still shows it thrown");
        }
        finally
        {
            model.receiveMessage(support.Packets.accessoryEcho(turnout, false));
        }
    }

    /**
     * Sync Full Function State, answered Yes, only reads: it asks the station for each locomotive's state without
     * switching any function off first, and says how far it has got, "12 of 40" (FR-220).  The read is held at this
     * train's speed query, a slow station, while the window is asked: it still answers, with the busy sign and its count
     * on screen, as the read waits off the event thread (OB-475); released, the read ends and the sign goes.  The log is
     * full, as after a long session, when each of the thousands of messages the read logs costs the most to draw.
     *
     * MUTATION: in `TrainControlUI.syncFullLocStateMenuItemActionPerformed`, call `this.model.allFunctionsOff()` before
     * the read, leave out the `busy.say(...)` of each locomotive, or `run()` the read's thread instead of `start()`; or
     * in `LogPanel.drawWaiting`, `int count = this.waiting.size()` to `Math.min(1, this.waiting.size())`.
     */
    @Test(timeOut = 120000)
    public void testSyncFullFunctionStateAnsweredYesAsksTheStation() throws Exception
    {
        final org.traincontrol.marklin.MarklinLocomotive train = aTrainWithItsLightsOn("SYNC asked", 68);

        // Many times the short lines the log keeps: each line cut leaves the next edit slower
        for (int i = 0; i < 6000; i++) model.log(i + new String(new char[13]).replace("\0", "\na line of a command, or so"));

        support.Components.settle();

        final java.util.List<org.traincontrol.marklin.udp.CS2Message> sent =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        final java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        java.util.List<String> names = model.getLocList();

        final String progress = I18n.f("ui.busyReadingFunctions", names.indexOf(train.getName()) + 1, names.size());

        model.setSentMessageObserver(m ->
        {
            sent.add(m);

            if (m.getCommand() != org.traincontrol.marklin.udp.CS2Message.CMD_LOCO_VELOCITY || m.getLength() != 4
                || m.extractUID() != train.getIntUID()) return;

            reached.countDown();

            try
            {
                release.await(30, java.util.concurrent.TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });

        try (support.Answering answering = support.Answering.start(message -> message.equals(
            I18n.t("loc.ui.confirmQueryCentralStationFunctions")) ? support.Answering.press(I18n.t("ui.yes"))
                : support.Answering.pressAt(0)))
        {
            support.Components.press(syncFullFunctionState());

            assertTrue(answering.awaitAsked(1, 10000), "Sync Full Function State asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("loc.ui.confirmQueryCentralStationFunctions"));

            assertTrue(reached.await(30, java.util.concurrent.TimeUnit.SECONDS), "Sync Full Function State answered"
                + " Yes did not ask the station for the train's state");

            assertNotNull(support.Components.busySignsIfAnswering(3000), "the window froze while the read waited on"
                + " the station");

            assertTrue(support.Components.waitFor(() -> busySays(progress), 10000), "the read does not say how far it"
                + " has got (\"" + progress + "\") while it reads the train");

            assertTrue(train.getF(0), "the read switched the train's lights off before reading them");
        }
        finally
        {
            release.countDown();

            model.setSentMessageObserver(null);
        }

        assertTrue(train.getF(0), "Sync Full Function State answered Yes switched the train's lights off");

        assertTrue(support.Components.waitFor(() -> new java.util.ArrayList<>().equals(
            support.Components.busySignsIfAnswering(3000)), 30000), "the busy sign stayed up after the read ended");
    }

    /** Whether a busy sign on screen says this. */
    private static boolean busySays(String text)
    {
        java.util.List<String> says = support.Components.busySignsIfAnswering(3000);

        return says != null && says.contains(text);
    }

    /**
     * The same question answered No changes nothing and asks the station nothing.
     *
     * MUTATION: in `TrainControlUI.syncFullLocStateMenuItemActionPerformed`,
     * `if(dialogResult == JOptionPane.YES_OPTION)` to `if(true)`.
     */
    @Test
    public void testSyncFullFunctionStateAnsweredNoChangesNothing() throws Exception
    {
        final org.traincontrol.marklin.MarklinLocomotive train = aTrainWithItsLightsOn("SYNC not asked", 69);

        final java.util.List<org.traincontrol.marklin.udp.CS2Message> sent =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        model.setSentMessageObserver(sent::add);

        try (support.Answering answering = support.Answering.start(message -> support.Answering.press(I18n.t("ui.no"))))
        {
            support.Components.press(syncFullFunctionState());

            assertTrue(answering.awaitAsked(1, 10000), "Sync Full Function State asked nothing");

            // Its queries run on a worker: given the time to, had they been sent
            Thread.sleep(1000);

            support.Components.settle();
        }
        finally
        {
            model.setSentMessageObserver(null);
        }

        assertTrue(train.getF(0), "Sync Full Function State answered No turned the train's lights off");

        assertFalse(askedForTheSpeedOf(sent, train), "Sync Full Function State answered No asked the station anyway");
    }

    private static javax.swing.AbstractButton syncFullFunctionState()
    {
        javax.swing.AbstractButton item = support.Components.withText(ui, I18n.t("ui.main.toolbar.syncFullFunctionState"));

        assertNotNull(item, "the window has no Sync Full Function State");

        return item;
    }

    /** A locomotive of this class's own, with F0 on. */
    private static org.traincontrol.marklin.MarklinLocomotive aTrainWithItsLightsOn(String name, int address)
    {
        org.traincontrol.marklin.MarklinLocomotive train = model.getLocByName(name) != null ? model.getLocByName(name)
            : model.newMM2Locomotive(name, address);

        train.setF(0, true);

        assertTrue(train.getF(0), "precondition: the train's lights are not on");

        return train;
    }

    /** Whether a speed query - the velocity command with no speed in it - went to the railway for this train. */
    private static boolean askedForTheSpeedOf(java.util.List<org.traincontrol.marklin.udp.CS2Message> sent,
        org.traincontrol.marklin.MarklinLocomotive train)
    {
        synchronized (sent)
        {
            for (org.traincontrol.marklin.udp.CS2Message m : sent)
            {
                if (m.getCommand() == org.traincontrol.marklin.udp.CS2Message.CMD_LOCO_VELOCITY && m.getLength() == 4
                    && m.extractUID() == train.getIntUID()) return true;
            }
        }

        return false;
    }

    private static Object windowField(String name) throws Exception
    {
        return Reflect.get(TrainControlUI.class, ui, name);
    }

    private static boolean enabled(javax.swing.AbstractButton button)
    {
        return support.Components.onTheEventThread(button::isEnabled);
    }

    /** Whether the keyboard's first key shows its accessory thrown: the red half is the lit one. */
    private static boolean thrown(org.traincontrol.gui.accessory.AccessoryKeyboard keys)
    {
        return support.Components.onTheEventThread(() -> keys.isLit(1, true));
    }

    private static JMenu debugMenu() throws Exception
    {
        JMenu preferences = (JMenu) Reflect.get(TrainControlUI.class, ui, "interfaceMenu");

        String name = I18n.t("ui.main.toolbar.debug");

        for (int i = 0; i < preferences.getItemCount(); i++)
        {
            JMenuItem item = preferences.getItem(i);

            if (item instanceof JMenu && name.equals(item.getText())) return (JMenu) item;
        }

        return null;
    }

    private static JCheckBoxMenuItem echoItem(JMenu debug)
    {
        String name = I18n.t("ui.main.toolbar.echoCommands");

        for (int i = 0; i < debug.getItemCount(); i++)
        {
            JMenuItem item = debug.getItem(i);

            if (item instanceof JCheckBoxMenuItem && name.equals(item.getText())) return (JCheckBoxMenuItem) item;
        }

        return null;
    }
}
