package ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import javax.swing.JTextArea;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive.decoderType;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.LogTap;
import support.MainWindow;
import support.Mouse;
import support.Reflect;
import support.SettingsClass;
import support.SettingsWindow;
import support.TestStationAddress;

/**
 * The Sync button on a locomotive's Basic Settings (FR-182): it replaced the key menu's Sync w/ Central Station, runs
 * at once, is gray with its reason when no Central Station is connected, stays lit while the window is locked, is not
 * in Add, and refreshes the window from the locomotive without wiping typing.  And the yellow strip the shared-address
 * triangle opens, stacked under the lock strip.
 *
 * The station is never reached: the address is pointed at nowhere, so the sync fails at once, and the claims read
 * what the window does with the locomotive afterwards.
 */
public class testTheLocomotiveSettingsSync extends SettingsClass
{
    private static final String NAME = "SY train";
    private static final String TWIN = "SY twin";
    private static final long WAIT = 10000;

    private static boolean stationWasUnset;
    private static MarklinLocomotive loc;

    @Override
    protected String[] made()
    {
        return new String[] { NAME, TWIN };
    }

    @org.testng.annotations.BeforeClass(dependsOnMethods = "openTheRailway")
    public void pointAtNowhere() throws Exception
    {
        stationWasUnset = TestStationAddress.get() == null;

        if (stationWasUnset) TestStationAddress.set(TestStationAddress.NOWHERE);
    }

    @org.testng.annotations.AfterClass(alwaysRun = true, dependsOnMethods = "closeTheRailway")
    public void putTheAddressBack() throws Exception
    {
        if (stationWasUnset) TestStationAddress.set(null);
    }

    @BeforeMethod
    public void lay() throws Exception
    {
        fixture.quiet();

        connected(false);

        fixture.forget(NAME, TWIN);

        MainWindow.power(ui, fixture.model, false);

        loc = fixture.model.newDCCLocomotive(NAME, 1931);

        fixture.show(loc, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);
    }

    @AfterMethod(alwaysRun = true)
    public void tidy() throws Exception
    {
        loc.setSpeed(0);

        MainWindow.power(ui, fixture.model, false);

        connected(false);

        fixture.quiet();
    }

    /** Makes the model read as having a real Central Station on the wire, or as a simulation again. */
    private static void connected(boolean on) throws Exception
    {
        Reflect.set(MarklinControlStation.class, fixture.model, "simulation", !on);

        fixture.model.setNetworkCommState(on);
    }

    private static JButton sync()
    {
        return SettingsWindow.part("settings.sync", JButton.class);
    }

    /** The Sync button, once a station is connected and the window has lit it. */
    private static JButton syncWithAStation() throws Exception
    {
        connected(true);

        JButton button = sync();

        awaitLook(() -> Components.onTheEventThread(button::isEnabled));

        return button;
    }

    /** Lets the window's once-a-second look at the rule and the station go by. */
    private static void awaitLook(java.util.function.BooleanSupplier until) throws Exception
    {
        assertTrue(Components.waitFor(until, WAIT), "the window never caught up");
    }

    /**
     * The button is on a locomotive's Basic Settings, directly under the picture at its left edge with its (i) beside
     * it, and not in Add; the key menu has no Sync.  Gray with its reason as the tooltip while no Central Station is
     * connected, lit when one is.
     *
     * MUTATION: leave `refreshSync` out of `LocomotiveSettingsWindow.refresh`, or enable the button whatever the station,
     * or move `syncRow` out of `pictureColumn`, and this fails.
     */
    @Test
    public void testTheButtonIsGrayWithItsReasonUntilAStationIsConnected() throws Exception
    {
        JButton button = sync();

        assertNotNull(button, "Basic Settings has no Sync button");
        assertEquals(button.getText(), I18n.t("loc.ui.menuSyncCentralStation"));
        assertEquals(SettingsWindow.tabShowing(), 0, "the button is not on the first tab");

        Container pane = SettingsWindow.showing().getContentPane();
        Rectangle at = SettingsWindow.boundsOf(button);
        Rectangle picture = SettingsWindow.boundsOf(SettingsWindow.part("settings.picture", JLabel.class));

        assertEquals(at.x, picture.x, "the button does not start at the picture's left edge");
        assertTrue(at.y >= picture.y + picture.height && at.y - (picture.y + picture.height) <= 12,
            "the button is not directly under the picture: " + at + " under " + picture);
        assertNotNull(Components.find(SettingsWindow.showing().getContentPane(), JLabel.class,
            l -> InfoMark.icon() == l.getIcon() && l.getToolTipText() != null
                && l.getToolTipText().contains(I18n.t("loc.ui.settingsSyncHint"))), "the button has no (i)");

        assertFalse(Components.onTheEventThread(button::isEnabled), "the button is lit in a simulation");
        assertEquals(Components.onTheEventThread(button::getToolTipText), I18n.t("loc.ui.settingsSyncNoStation"),
            "the gray button does not say why");

        connected(true);
        awaitLook(() -> Components.onTheEventThread(button::isEnabled));
        assertNull(Components.onTheEventThread(button::getToolTipText), "the lit button still shows the reason");

        connected(false);
        awaitLook(() -> !Components.onTheEventThread(button::isEnabled));
    }

    /**
     * Add has no Sync button: there is no locomotive to sync yet.
     *
     * MUTATION: add the button to Add's layout in `LocomotiveTab`, and this fails.
     */
    @Test
    public void testAddHasNoSyncButton() throws Exception
    {
        fixture.quiet();

        assertTrue(Components.onTheEventThread(ui::openAddLocomotive), "Add did not open");
        assertNotNull(SettingsWindow.awaited(), "Add is not on screen");
        assertNull(sync(), "Add shows a Sync button");
    }

    /**
     * It stays lit while the moving rule locks the window: it only reads from the station.
     *
     * MUTATION: gray the button in `LocomotiveTab.setBlocked`, and this fails.
     */
    @Test
    public void testTheButtonStaysLitWhileTheWindowIsLocked() throws Exception
    {
        connected(true);

        MainWindow.power(ui, fixture.model, true);
        loc.setSpeed(40);

        Components.run(() -> ui.repaintLoc(true, null));

        awaitLook(SettingsWindow::stripShows);
        assertTrue(Components.onTheEventThread(sync()::isEnabled), "the locked window grayed Sync");
        assertFalse(Components.onTheEventThread(SettingsWindow.part("settings.trash", JButton.class)::isEnabled),
            "precondition: the window is not locked");
    }

    /**
     * Pressing it syncs this locomotive at once (the log says so) and the window then shows what the locomotive now
     * holds: an untouched address field, the Functions tab rebuilt.  Nothing waits for Save.
     *
     * MUTATION: leave `afterSync` out of `LocomotiveSettingsWindow.syncNow`'s call, or `takeLocomotive` empty, and this
     * fails.
     */
    @Test
    public void testPressingSyncSyncsAndRefreshesTheWindow() throws Exception
    {
        JButton button = syncWithAStation();
        List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.logging.Handler tap = LogTap.messagesInto(logged);
        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);

        try
        {
            JTable before = SettingsWindow.part("functions.table", JTable.class);

            // What a sync does to a locomotive: a new address
            assertTrue(loc.setAddress(loc.getAddress() + 1, decoderType.DCC), "precondition: the address was refused");

            assertFalse(SettingsWindow.text("settings.address").equals(Integer.toString(loc.getAddress())),
                "precondition: the window already shows it");

            Components.press(button);

            awaitLook(() -> SettingsWindow.text("settings.address").equals(Integer.toString(loc.getAddress())));
            assertTrue(Components.waitFor(() -> logged.stream().anyMatch(m -> m.contains(I18n.f("loc.syncing", NAME))), WAIT),
                "the press did not ask for this locomotive's sync");
            assertNotSame(SettingsWindow.part("functions.table", JTable.class), before,
                "the Functions tab was not rebuilt from the locomotive");
            assertFalse(SettingsWindow.saveIsLit(), "a sync left Save lit: the refresh counts as typing");
        }
        finally
        {
            Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);
        }
    }

    /**
     * Sync over typing not saved asks first, as Close does: Cancel syncs nothing and keeps the typing, the Notes
     * included, which only TrainControl holds.
     *
     * MUTATION: drop the `settleUnsaved` from `LocomotiveSettingsWindow.syncNow`, and this fails.
     */
    @Test
    public void testSyncAsksBeforeItDropsTheTyping() throws Exception
    {
        JButton button = syncWithAStation();

        SettingsWindow.type("settings.name", "SY typed name");

        Components.run(() -> SettingsWindow.part("notes.text", JTextArea.class).setText("SY typed notes"));

        int address = loc.getAddress();

        assertTrue(loc.setAddress(address + 1, decoderType.DCC), "precondition: the address was refused");

        LocomotiveSettingsWindow.unsavedAnswerForTest = 2;

        try
        {
            Components.press(sync());

            Components.drain(2);

            assertFalse(Components.waitFor(() -> SettingsWindow.text("settings.address").equals(Integer.toString(loc.getAddress())),
                2000), "Cancel on the question went on to sync");
            assertEquals(SettingsWindow.text("settings.name"), "SY typed name", "the sync dropped the typed name");
            assertEquals(Components.onTheEventThread(SettingsWindow.part("notes.text", JTextArea.class)::getText),
                "SY typed notes", "the sync dropped the typed notes");
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
        }
    }

    /**
     * A Sync that fails (the station is nowhere) says so on this window and offers Retry, which syncs again; one pressed
     * while another sync runs says that one is running, on this window too.
     *
     * MUTATION: in `TrainControlUI.syncLocomotiveFrom`, leave out the `saidTheSyncDidNotRun` call, and the button says
     * nothing.
     */
    @Test(timeOut = 120000)
    public void testASyncThatFailsSaysSoOnTheWindowAndRetries() throws Exception
    {
        JButton button = syncWithAStation();

        LocomotiveSettingsWindow window = SettingsWindow.showing();
        String failed = I18n.f("ui.syncFailedRetry", "").split("\n")[0];
        AtomicInteger failures = new AtomicInteger();

        AtomicBoolean inFlight = MainWindow.part(ui, "syncInFlight");

        // Retry for the first failure, Close for the second; one answerer, since a dialog just answered is still
        // showing for a moment and a new answerer would count it again
        try (Answering answering = Answering.start(message -> Answering.pressAt(
            message.startsWith(failed) && failures.incrementAndGet() > 1 ? 1 : 0)))
        {
            Components.press(button);

            assertTrue(answering.awaitAsked(2, 30000), "the failed Sync, then its Retry, said: " + answering.asked());

            for (Answering.Question q : answering.questions().subList(0, 2))
            {
                assertTrue(q.message.startsWith(failed), "not the failed-sync popup: " + q.message);
                Assert.assertSame(q.owner, window, "not on the Settings window");
            }

            assertFalse(answering.awaitAsked(3, 3000), "Close synced again: " + answering.asked());

            inFlight.set(true);

            Components.press(button);

            assertTrue(answering.awaitAsked(3, 30000), "a Sync while another runs said nothing");
            assertEquals(answering.asked().get(2), I18n.t("ui.infoSyncAlreadyRunning"));
            Assert.assertSame(answering.questions().get(2).owner, window, "not on the Settings window");
        }
        finally
        {
            inFlight.set(false);
        }
    }

    /**
     * A Sync pressed while another sync is still writing says so and leaves the window alone: reloading it then would
     * show half of the other sync's data as the answer.
     *
     * MUTATION: in `TrainControlUI.syncLocomotiveFrom`, run `after` whatever `synced` is, and the window reloads.
     */
    @Test(timeOut = 120000)
    public void testASyncWhileAnotherRunsDoesNotReloadTheWindow() throws Exception
    {
        connected(true);

        AtomicBoolean inFlight = MainWindow.part(ui, "syncInFlight");
        AtomicInteger reloads = new AtomicInteger();

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            inFlight.set(true);
            ui.syncLocomotiveFrom(loc, SettingsWindow.showing(), reloads::incrementAndGet);

            assertTrue(answering.awaitAsked(1, 30000), "a Sync while another runs said nothing");
            assertEquals(answering.asked().get(0), I18n.t("ui.infoSyncAlreadyRunning"));
            assertEquals(reloads.get(), 0, "the window reloaded while the other sync was still writing");
        }
        finally
        {
            inFlight.set(false);
        }
    }

    /**
     * The pre-arrival speed slider opens at the percent the reduction was saved at, for figures whose double times 100
     * falls just short (0.57 is 56.99...), and a click on it writes the same figure back.
     *
     * MUTATION: in `AutonomySettingsTab.loadAutoLayoutSettings`, cast the reduction times 100 to int again instead of
     * rounding, and 0.57 opens as 56 and a click saves 0.56.
     */
    @Test(timeOut = 120000)
    public void testThePreArrivalSliderOpensAndSavesAsItWasSet() throws Exception
    {
        boolean hadOne = fixture.model.hasAutoLayout();
        org.traincontrol.automation.Layout auto = fixture.model.getAutoLayout();
        double was = auto.getPreArrivalSpeedReduction();
        Object tab = MainWindow.part(ui, "autonomySettingsTab");
        javax.swing.JSlider slider = MainWindow.part(ui, "preArrivalSpeedReduction");

        try
        {
            for (double set : new double[] { 0.29, 0.57, 0.58 })
            {
                auto.setPreArrivalSpeedReduction(set);

                int shown = Components.onTheEventThread(() ->
                {
                    Reflect.call(tab.getClass(), tab, "loadAutoLayoutSettings");

                    return slider.getValue();
                });

                assertEquals(shown, (int) Math.round(set * 100), "a reduction saved at " + set + " opened as " + shown + "%");

                Components.run(() -> Reflect.call(tab.getClass(), tab, "preArrivalSpeedReductionMouseReleased", (Object) null));

                assertEquals(auto.getPreArrivalSpeedReduction(), set, 1e-9, "a click on the slider changed " + set);
            }
        }
        finally
        {
            auto.setPreArrivalSpeedReduction(was);

            if (!hadOne) fixture.model.clearAutoLayout();
        }
    }

    /**
     * A sync reloads the whole window from the locomotive and overwrites what was typed, when Discard is the answer to
     * the question: the typed name and the edited Functions table are replaced by the synced values, Save goes gray,
     * and the tab selected and the window's place stay.
     *
     * MUTATION: keep dirty fields and tabs in `LocomotiveSettingsWindow.afterSync` (rebuild nothing), and this fails.
     */
    @Test
    public void testSyncReloadsTheWholeWindowOverTheTyping() throws Exception
    {
        LocomotiveSettingsWindow.unsavedAnswerForTest = 1;

        try
        {
            syncOverTheTyping();
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
        }
    }

    private void syncOverTheTyping() throws Exception
    {
        JButton button = syncWithAStation();

        SettingsWindow.type("settings.name", "SY typed name");
        SettingsWindow.pickIcon(0, (loc.getFunctionType(0) + 7) % 100 + 1);

        JTable before = SettingsWindow.part("functions.table", JTable.class);

        assertTrue(SettingsWindow.saveIsLit(), "precondition: nothing is typed");
        assertTrue(loc.setAddress(loc.getAddress() + 1, decoderType.DCC), "precondition: the address was refused");

        SettingsWindow.selectTab(0);

        java.awt.Point where = Components.onTheEventThread(() -> SettingsWindow.showing().getLocation());

        Components.press(sync());

        awaitLook(() -> SettingsWindow.text("settings.address").equals(Integer.toString(loc.getAddress())));

        assertEquals(SettingsWindow.text("settings.name"), NAME, "the typed name survived the sync");
        assertNotSame(SettingsWindow.part("functions.table", JTable.class), before, "the edited Functions tab survived");
        assertFalse(SettingsWindow.saveIsLit(), "Save is lit after a reload");
        assertEquals(SettingsWindow.tabShowing(), 0, "the sync changed the tab shown");
        assertEquals(Components.onTheEventThread(() -> SettingsWindow.showing().getLocation()), where,
            "the sync moved the window");
    }

    /**
     * Another locomotive at the address and decoder: the triangle's strip stacks under the lock strip and neither
     * hides the other, in a locked window.
     *
     * MUTATION: put the shared strip where the lock strip is, in the `top` panel of `LocomotiveSettingsWindow`, and this
     * fails.
     */
    @Test
    public void testTheSharedStripStacksUnderTheLockStrip() throws Exception
    {
        fixture.model.newDCCLocomotive(TWIN, 1931);

        MainWindow.power(ui, fixture.model, true);
        loc.setSpeed(40);

        Components.run(() -> ui.repaintLoc(true, null));

        JLabel lock = SettingsWindow.part("settings.strip", JLabel.class);
        JPanel shared = SettingsWindow.part("settings.sharedStrip", JPanel.class);

        awaitLook(() -> Components.onTheEventThread(lock::isVisible));

        // The window was built before the twin existed: a keystroke asks again
        SettingsWindow.type("settings.address", "1931");
        Components.settle();

        Mouse.click(SettingsWindow.part("settings.sameAddress", JLabel.class));
        Components.settle();

        assertTrue(Components.onTheEventThread(shared::isVisible), "the triangle opened nothing in a locked window");
        assertTrue(Components.onTheEventThread(lock::isVisible), "the shared strip hid the lock strip");
        assertTrue(Components.onTheEventThread(lock::getText).contains(loc.getName()), "the lock strip lost its message");
        assertTrue(Components.onTheEventThread(() -> lock.getHeight() > 0 && shared.getY() >= lock.getY() + lock.getHeight()),
            "the strips are not stacked");
        assertTrue(Components.onTheEventThread(() -> shared.getY() + shared.getHeight()
            <= SettingsWindow.showing().tabsForTest().getY()), "the strips overlap the tabs");
    }

    /**
     * Everything in the window that is clicked as an icon shows the hand cursor: the trash can, the picture's marks, the
     * Functions tab's undo arrows, the strip's close button, and the duplicate triangle once it shows.  The (i) marks,
     * which only explain, keep the arrow.
     *
     * MUTATION: drop `trash.setCursor` from `LocomotiveTab`, or the cursor from `revertButton` in
     * `LocomotiveFunctionsTab`, or the triangle's cursor in `warnAboutTheSameAddress`, and this fails.
     */
    @Test
    public void testClickableIconsShowTheHandCursor() throws Exception
    {
        fixture.model.newDCCLocomotive(TWIN, 1931);

        SettingsWindow.type("settings.address", "1931");
        Components.settle();

        for (String name : new String[] { "settings.trash", "settings.wrench", "settings.crop", "settings.revert",
            "settings.sameAddress", "functions.resetAll", "functions.clearPreset", "settings.sharedClose" })
        {
            Component c = SettingsWindow.part(name, Component.class);

            assertNotNull(c, "no " + name);
            assertTrue(Components.onTheEventThread(() -> HandPointer.isHand(c.getCursor())),
                name + " does not show the hand cursor");
        }

        Component info = Components.find(SettingsWindow.showing().getContentPane(), JLabel.class,
            l -> InfoMark.icon() == l.getIcon());

        assertNotNull(info, "no (i)");
        assertEquals((int) Components.onTheEventThread(() -> info.getCursor().getType()), java.awt.Cursor.DEFAULT_CURSOR,
            "an (i) shows a hand");
    }

    /**
     * A locomotive's own Basic Settings: the address's (i) ends where the dropdown does, there is no Check Duplicates
     * button, and a preset speed of 0 is the way to clear a preset: the (i) says so, and Save with 0 leaves none.
     *
     * MUTATION: put the (i) back right of the fields, restore the button, or drop the 0 sentence from the Preset Speed
     * (i) text, and this fails.
     */
    @Test
    public void testAnEditedLocomotiveHasNoCheckButtonAndPresetZeroClears() throws Exception
    {
        assertNull(SettingsWindow.part("settings.checkDuplicates", JButton.class), "Check Duplicates is still a button");

        int overhang = SettingsWindow.addressHintOverhang();

        assertTrue(Math.abs(overhang) <= 1, "the (i) ends " + overhang + " px from where the dropdown ends");

        Container pane = SettingsWindow.showing().getContentPane();

        String wrapped = org.traincontrol.gui.util.TooltipText.wrapped(I18n.t("loc.ui.settingsPresetSpeedHint"));

        assertNotNull(Components.find(pane, JLabel.class, l -> wrapped.equals(l.getToolTipText())),
            "the Preset Speed (i) is missing");
        assertTrue(I18n.t("loc.ui.settingsPresetSpeedHint").contains(" 0 "), "the Preset Speed (i) does not say what 0 does");

        loc.setPreferredSpeed(30);
        fixture.quiet();
        fixture.show(loc, LocomotiveSettingsWindow.Tab.LOCOMOTIVE);

        JSpinner speed = SettingsWindow.part("settings.speed", JSpinner.class);

        assertEquals(Components.onTheEventThread(speed::getValue), 30, "the window does not show the preset");

        Components.run(() -> speed.setValue(0));

        SettingsWindow.press(SettingsWindow.save());

        assertTrue(Components.waitFor(() -> loc.getPreferredSpeed() == 0, WAIT), "Save with 0 did not clear the preset");
    }
}
