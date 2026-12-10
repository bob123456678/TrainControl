package ui;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;
import static org.traincontrol.gui.widgets.WrappingOptionPaneUI.unbroken;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.SettingsWindow;

/**
 * The Autonomy tab of Locomotive Settings (FR-048): train length, reversible, the departure and arrival functions and
 * Active, written at Save.  The setup of an old file keeps its own copy of a standing train, which a load copies back
 * onto the locomotive, so a Save reaches that copy too.  A rename the setup's file cannot take is said where it was
 * made, at Save and at a CSV import.  On the frozen copy of Adam's railway, with a train standing on BottomMainB.
 */
public class testTheLocomotiveSettingsAutonomyTab
{
    private static final String TRAIN = "AU standing train";

    private static support.SettingsFixture fixture;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Locomotive train;
    private static TileKey square;
    private static boolean made;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        fixture = support.SettingsFixture.open(support.Scenario.folderFor("live-snapshot"));

        model = fixture.model;
        ui = fixture.ui;

        model.setNetworkCommState(false);

        Components.settle();

        session = ui.getAutonomySession();

        if (session == null) throw new AssertionError("no autonomy setup on this railway");

        if (model.getLocByName(TRAIN) == null)
        {
            model.newMFXLocomotive(TRAIN, 0xCE9);

            made = true;
        }

        train = model.getLocByName(TRAIN);
        square = support.StandingTrain.squareNamed(session, "BottomMainB");

        support.StandingTrain.standOn(model, session, TRAIN, square);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (made && fixture != null) SwingUtilities.invokeAndWait(() -> model.deleteLoc(TRAIN));

            if (fixture != null) fixture.finish();
        }
        finally
        {
            if (fixture != null) fixture.closeSandbox();
        }
    }

    /** The train with these values, and the setup's record of it, in the old format, holding them too. */
    private static void startFrom(int length, boolean reversible, Integer departure, Integer arrival) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            train.setTrainLength(length);
            train.setReversible(reversible);
            train.setDepartureFunc(departure);
            train.setArrivalFunc(arrival);

            org.json.JSONObject record = new org.json.JSONObject().put("name", TRAIN).put("trainLength", length)
                .put("reversible", reversible);

            if (departure != null) record.put("departureFunc", departure);
            if (arrival != null) record.put("arrivalFunc", arrival);

            session.setPointProperty(square, "loc", record);

            return null;
        });
    }

    private static void openTheTab() throws Exception
    {
        fixture.quiet();

        assertTrue(SettingsWindow.open(ui, train, LocomotiveSettingsWindow.Tab.AUTONOMY, null), "the window did not open");
        assertNotNull(SettingsWindow.awaited(), "the window is not on screen");
        assertEquals(SettingsWindow.tabShowing(), LocomotiveSettingsWindow.Tab.AUTONOMY.ordinal(), "the Autonomy tab is not showing");
    }

    /** Sets the tab's fields as a click would; a function of -1 is None. */
    private static void setTheTab(int length, boolean reversible, int departure, int arrival, Boolean active)
    {
        Components.onTheEventThread(() ->
        {
            SettingsWindow.part("autonomy.length", JSpinner.class).setValue(length);
            SettingsWindow.part("autonomy.reversible", JCheckBox.class).setSelected(reversible);
            SettingsWindow.part("autonomy.departure", JComboBox.class).setSelectedIndex(departure + 1);
            SettingsWindow.part("autonomy.arrival", JComboBox.class).setSelectedIndex(arrival + 1);

            if (active != null) SettingsWindow.part("autonomy.active", JCheckBox.class).setSelected(active);

            return null;
        });
    }

    private static void save() throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            assertTrue(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "Save is gray: "
                + Components.onTheEventThread(SettingsWindow.part("settings.strip", JLabel.class)::getText));

            SettingsWindow.press(SettingsWindow.save());

            assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 8000), "Save did not close the window: "
                + answering.asked());
        }
    }

    private static String values()
    {
        return train.getTrainLength() + " " + train.isReversible() + " " + train.getDepartureFunc() + " " + train.getArrivalFunc();
    }

    /**
     * Each field saved in the tab is the train's after a load that does not fold, though the setup holds its own copy
     * of the train, and that copy holds the saved values: a function set to None leaves it, as a train with none is
     * written.
     *
     * MUTATION: leave `main.recordInTheSetup` out of `AutonomyTab.apply`, and the load puts the old values back and
     * this fails.
     */
    @Test
    public void testEachFieldReachesTheSetupAndSurvivesAReload() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        startFrom(2, false, 1, 2);

        openTheTab();
        setTheTab(6, true, 3, -1, null);
        save();

        assertEquals(values(), "6 true 3 null", "Save did not write the tab onto the train");

        org.json.JSONObject record = Components.onTheEventThread(() -> (org.json.JSONObject) session.getPointProperty(square, "loc"));

        assertEquals(record.optInt("trainLength", -1), 6, "the setup's copy kept the old length: " + record);
        assertEquals(record.optBoolean("reversible", false), true, "the setup's copy kept the old reversible: " + record);
        assertEquals(record.optInt("departureFunc", -1), 3, "the setup's copy kept the old departure function: " + record);
        assertFalse(record.has("arrivalFunc"), "the setup's copy kept an arrival function set to None: " + record);

        support.StandingTrain.reloadWithoutFolding(ui, configuration);

        assertEquals(values(), "6 true 3 null", "a load put the old setup's copy over what was saved in the tab");
    }

    private static void chooseDecoder(Locomotive.decoderType type)
    {
        Components.onTheEventThread(() ->
        {
            SettingsWindow.part("settings.decoder", JComboBox.class).setSelectedItem(type);

            return null;
        });
    }

    /**
     * A function chosen for departure comes back when a decoder type that has it is chosen again, and the tab is not
     * dirty for the round trip.
     *
     * MUTATION: have `AutonomyTab.showCount` fill the boxes from `function(departure)` rather than the wanted value, and
     * this fails.
     */
    @Test
    public void testASmallerDecoderDoesNotForgetTheDepartureFunction() throws Exception
    {
        startFrom(2, false, 30, null);

        openTheTab();

        JComboBox<?> departure = SettingsWindow.part("autonomy.departure", JComboBox.class);

        SettingsWindow.selectTab(0);
        chooseDecoder(Locomotive.decoderType.DCC);
        assertEquals((int) Components.onTheEventThread(departure::getSelectedIndex), 0, "F30 is shown under DCC's 29 functions");

        chooseDecoder(Locomotive.decoderType.MFX);
        assertEquals((int) Components.onTheEventThread(departure::getSelectedIndex), 31, "F30 did not come back with MFX");
        assertFalse(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "the round trip left the window dirty");

        SettingsWindow.closeIfOpen();
    }

    /**
     * A departure function the chosen decoder type does not have is not kept on the train, and not recorded in the
     * setup either.
     *
     * MUTATION: record `function(departure)` instead of `loc.getDepartureFunc()` in `AutonomyTab.apply` and drop
     * `autonomyTab.showCount` from the decoder listener, and the setup keeps F20.
     */
    @Test
    public void testADepartureFunctionTheDecoderLacksIsNotRecorded() throws Exception
    {
        startFrom(2, false, 20, null);

        try
        {
            openTheTab();
            SettingsWindow.selectTab(0);
            chooseDecoder(Locomotive.decoderType.MM2);
            SettingsWindow.type("settings.address", "20");
            save();

            assertEquals(train.getDepartureFunc(), null, "MM2 kept a departure function it does not have");

            org.json.JSONObject record = Components.onTheEventThread(() -> (org.json.JSONObject) session.getPointProperty(square, "loc"));

            assertFalse(record.has("departureFunc"), "the setup recorded a function MM2 does not have: " + record);
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                try
                {
                    model.changeLocAddress(TRAIN, 0xCE9, Locomotive.decoderType.MFX);
                }
                catch (Exception e)
                {
                    throw new IllegalStateException(e);
                }

                return null;
            });
        }
    }

    /**
     * Unticking Active pauses the train in the setup as the station menu's Is Active does, and a load keeps it paused;
     * ticking it again sets it going.
     *
     * MUTATION: leave `pressIsActive` out of `AutonomyTab.apply`, and this fails.
     */
    @Test
    public void testActiveIsSavedAndSurvivesAReload() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        startFrom(3, false, null, null);

        try
        {
            openTheTab();
            setTheTab(3, false, -1, -1, false);
            save();

            assertTrue(train.isAutonomyPaused(), "unticking Active did not pause the train");
            assertTrue(Components.onTheEventThread(() -> session.getPausedLocomotives().contains(TRAIN)),
                "unticking Active did not reach the setup");

            support.StandingTrain.reloadWithoutFolding(ui, configuration);

            assertTrue(model.getLocByName(TRAIN).isAutonomyPaused(), "a load set going a train paused in the tab");

            openTheTab();

            assertFalse(Components.onTheEventThread(SettingsWindow.part("autonomy.active", JCheckBox.class)::isSelected),
                "the tab reads going for a paused train");

            setTheTab(3, false, -1, -1, true);
            save();

            assertFalse(train.isAutonomyPaused(), "ticking Active did not set the train going");
        }
        finally
        {
            ui.pressIsActive(session, train, true);
        }
    }

    /**
     * Nothing is written until Save: Cancel leaves the train and the setup as they were.
     *
     * MUTATION: have the tab's length spinner write the train's length as it changes, and this fails.
     */
    @Test
    public void testCancelWritesNothing() throws Exception
    {
        startFrom(4, false, null, null);

        String before = Components.onTheEventThread(() -> session.snapshotSetup().toString());

        openTheTab();
        setTheTab(9, true, 2, 2, false);

        assertTrue(SettingsWindow.save().isEnabled(), "Save is gray with the tab changed");

        SettingsWindow.cancelDiscarding();

        assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 8000), "Cancel did not close the window");
        assertEquals(values(), "4 false null null", "Cancel wrote the tab onto the train");
        assertFalse(train.isAutonomyPaused(), "Cancel paused the train");
        assertEquals(Components.onTheEventThread(() -> session.snapshotSetup().toString()), before, "Cancel wrote the setup");
    }

    /**
     * No run starts while Locomotive Settings holds unsaved Autonomy tab typing (Adam: "Refuse a run while Locomotive
     * Settings has unsaved Autonomy-tab changes"): Start Autonomous Operation, Execute Timetable, Return Home and Start's
     * second look each say to save or cancel it, and a program's setup write is refused with the same words.  Canceled,
     * saved, typed on another tab only, or given up for the Add Locomotive form, it holds no run.
     *
     * MUTATION: drop the Locomotive Settings half of `RunGates.whyEditingHoldsARun`, or `!adding` from
     * `LocomotiveSettingsWindow.holdsUnsavedAutonomyWork`, or have `MarklinControlStation.SetupHost.whyAnEditHoldsTheSetup`
     * answer only for the editor, and this fails.
     */
    @Test
    public void testNoRunStartsOverUnsavedAutonomyTabTyping() throws Exception
    {
        startFrom(4, false, null, null);

        String saveFirst = I18n.t("autosetup.ui.errorLocomotiveSettingsUnsaved");

        try
        {
            openTheTab();
            setTheTab(5, false, -1, -1, null);

            assertEquals(support.AskingWindows.whatTheStartDoorsSay(ui, SettingsWindow.showing()),
                java.util.Arrays.asList(saveFirst, saveFirst, saveFirst, saveFirst), "a start door did not say why");
            assertEquals(expectThrows(IllegalStateException.class, () -> model.getAutonomySetup().setDefaultLocSpeed(41))
                .getMessage(), saveFirst, "a program's write went past the unsaved typing");

            SettingsWindow.cancelDiscarding();
            assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 8000), "Cancel did not close the window");
            assertEquals(whyEditingHoldsARun(), null, "canceled typing still holds a run");

            openTheTab();
            SettingsWindow.type("settings.name", TRAIN + " typed");
            assertTrue(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "precondition: the name typed lit no Save");
            assertEquals(whyEditingHoldsARun(), null, "typing on another tab held a run");
            SettingsWindow.cancelDiscarding();

            openTheTab();
            setTheTab(6, false, -1, -1, null);
            assertEquals(whyEditingHoldsARun(), saveFirst, "precondition: the typing held no run");
            save();
            assertEquals(whyEditingHoldsARun(), null, "saved typing still holds a run");

            // Add Locomotive over unsaved typing, answered Discard: the blank form holds nothing
            openTheTab();
            setTheTab(7, false, -1, -1, null);
            LocomotiveSettingsWindow.unsavedAnswerForTest = 1;
            assertTrue(Components.onTheEventThread(ui::openAddLocomotive), "the Add form did not show");
            Components.settle();
            assertEquals(whyEditingHoldsARun(), null, "the Add form holds a run");
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
            SettingsWindow.closeIfOpen();
            startFrom(4, false, null, null);
        }
    }

    /** What `RunGates.whyEditingHoldsARun` answers now, the question every door that starts a run asks. */
    private static String whyEditingHoldsARun() throws Exception
    {
        java.lang.reflect.Method asked = support.Reflect.method(Class.forName("org.traincontrol.gui.RunGates"),
            "whyEditingHoldsARun", TrainControlUI.class);

        return Components.onTheEventThread(() -> (String) asked.invoke(null, ui));
    }

    /**
     * The tab opens locked as the others do, while the train moves with the power on and while autonomy runs: the strip
     * says why, and Save stays gray with the tab's changes kept.
     *
     * MUTATION: drop `!blocked` from `LocomotiveSettingsWindow.changed`, and Save lights and this fails.
     */
    @Test
    public void testItOpensLockedWhileTheTrainMovesOrAutonomyRuns() throws Exception
    {
        startFrom(5, false, null, null);

        try
        {
            SettingsWindow.power(ui, model, true);
            train.setSpeed(40);

            openTheTab();
            setTheTab(8, true, -1, -1, null);

            assertLocked(I18n.f("loc.ui.settingsMovingStrip", TRAIN), "moving");
        }
        finally
        {
            train.setSpeed(0);
            SettingsWindow.power(ui, model, false);
        }

        try
        {
            Components.onTheEventThread(() ->
            {
                model.getAutoLayout().setStagingInProgress(true);

                return null;
            });

            openTheTab();
            setTheTab(8, true, -1, -1, null);

            assertLocked(I18n.t("loc.ui.settingsAutonomyStrip"), "running");
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                model.getAutoLayout().setStagingInProgress(false);

                return null;
            });

            fixture.quiet();
        }

        assertEquals(values(), "5 false null null", "a locked tab wrote the train");
    }

    /**
     * A running route holds the setup without locking the window: the tab's Save is refused and says so, and neither
     * the train nor the setup's copy of it changes, so no setup edit is made during a run.
     *
     * MUTATION: take `refuseWhileARunHoldsTheSetup` out of `LocomotiveSettingsWindow.write`, and this fails.
     */
    @Test
    public void testASaveWaitsForARunningRoute() throws Exception
    {
        startFrom(5, false, null, null);

        try
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, true);

            openTheTab();
            setTheTab(8, true, -1, -1, null);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                SettingsWindow.press(SettingsWindow.save());

                assertTrue(answering.awaitAsked(1, 8000), "Save during a route said nothing");
            }

            assertNotNull(SettingsWindow.showing(), "a refused Save closed the window");
            assertEquals(values(), "5 false null null", "Save during a route wrote the train");
            assertEquals(Components.onTheEventThread(() -> ((org.json.JSONObject) session.getPointProperty(square, "loc"))
                .optInt("trainLength", -1)), Integer.valueOf(5), "Save during a route wrote the setup");
        }
        finally
        {
            regression.testNoSetupEditWhileARouteRuns.aRouteRuns(ui, false);
            fixture.quiet();
        }
    }

    /**
     * Train Length takes digits only, typed or pasted (OB-575), and what it takes is still applied as it is typed.
     *
     * MUTATION: drop the `digitsOnlyDocument` from Train Length in `LocomotiveSettingsWindow.AutonomyTab`, and this fails.
     */
    @Test
    public void testTrainLengthTakesDigitsOnly() throws Exception
    {
        startFrom(5, false, null, null);

        try
        {
            openTheTab();

            JSpinner length = SettingsWindow.part("autonomy.length", JSpinner.class);
            javax.swing.JFormattedTextField field = ((JSpinner.DefaultEditor) length.getEditor()).getTextField();

            Components.onTheEventThread(() ->
            {
                field.selectAll();
                for (char c : "-1a2".toCharArray())
                {
                    field.dispatchEvent(new java.awt.event.KeyEvent(field, java.awt.event.KeyEvent.KEY_TYPED,
                        System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, c));
                }
                return null;
            });
            Components.settle();

            assertEquals(Components.onTheEventThread(field::getText), "12", "Train Length took a minus or a letter");
            assertEquals(Components.onTheEventThread(length::getValue), 12, "the digits typed were not applied");

            Components.onTheEventThread(() -> { field.selectAll(); field.replaceSelection("-3"); return null; });

            assertEquals(Components.onTheEventThread(field::getText), "12", "Train Length took a pasted minus");

            Components.onTheEventThread(() -> { field.selectAll(); field.replaceSelection("12345"); field.replaceSelection("6"); return null; });

            assertEquals(Components.onTheEventThread(field::getText), "12345", "Train Length took a sixth digit");
        }
        finally
        {
            SettingsWindow.closeIfOpen();
        }
    }

    /**
     * A train length of 1000 or more, which only a file or a script gives, shows in Train Length as its digits, and an
     * untouched box keeps it.
     *
     * MUTATION: let Train Length's number format group its digits again (no `setGroupingUsed(false)`), and the box
     * opens empty.
     */
    @Test
    public void testALongTrainLengthShowsAndIsKept() throws Exception
    {
        startFrom(1000, false, null, null);

        try
        {
            openTheTab();

            JSpinner length = SettingsWindow.part("autonomy.length", JSpinner.class);
            javax.swing.JFormattedTextField field = ((JSpinner.DefaultEditor) length.getEditor()).getTextField();

            assertEquals(Components.onTheEventThread(field::getText), "1000", "Train Length does not show 1000");

            Components.onTheEventThread(() -> { field.setValue(field.getValue()); return null; });

            assertEquals(Components.onTheEventThread(length::getValue), 1000, "the untouched box lost 1000");
        }
        finally
        {
            SettingsWindow.closeIfOpen();
        }

        assertEquals(train.getTrainLength(), Integer.valueOf(1000), "closing the untouched tab changed the train length");
    }

    /**
     * A number typed into Train Length, or into the preset speed on Basic Settings, lights Save as it is typed, as a
     * text box does, without Enter or leaving the box.
     *
     * MUTATION: have `typedAtOnce` leave the spinner as it was, and this fails.
     */
    @Test
    public void testATypedNumberLightsSaveAsItIsTyped() throws Exception
    {
        startFrom(5, false, null, null);

        try
        {
            openTheTab();

            assertFalse(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "precondition: Save is lit unchanged");

            typeInto("autonomy.length", "9");

            assertTrue(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "a typed train length left Save gray");

            SettingsWindow.closeIfOpen();

            fixture.quiet();

            assertTrue(SettingsWindow.open(ui, train, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "the window did not open");
            assertNotNull(SettingsWindow.awaited(), "the window is not on screen");

            int speed = (Integer) Components.onTheEventThread(SettingsWindow.part("settings.speed", JSpinner.class)::getValue);

            typeInto("settings.speed", Integer.toString(speed == 40 ? 41 : 40));

            assertTrue(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "a typed preset speed left Save gray");
        }
        finally
        {
            SettingsWindow.closeIfOpen();
        }
    }

    /** Types into a spinner's box as the keyboard does, leaving the focus where it is. */
    private static void typeInto(String name, String text)
    {
        Components.onTheEventThread(() ->
        {
            ((JSpinner.DefaultEditor) SettingsWindow.part(name, JSpinner.class).getEditor()).getTextField().setText(text);

            return null;
        });

        Components.settle();
    }

    private static void assertLocked(String strip, String why)
    {
        JLabel shown = SettingsWindow.part("settings.strip", JLabel.class);

        assertTrue(Components.onTheEventThread(shown::isVisible), "no strip while " + why);
        assertEquals(Components.onTheEventThread(shown::getText), strip, "the strip while " + why);
        assertFalse(Components.onTheEventThread(SettingsWindow.save()::isEnabled), "Save is live while " + why);
        assertEquals(Components.onTheEventThread(SettingsWindow.part("autonomy.length", JSpinner.class)::getValue), 8,
            "the typing was lost while " + why);
    }

    /**
     * A rename at Save the setup cannot write, its configuration file held, is not made (OB-537): a warning over the
     * window names the configuration, Retry first; Cancel leaves the name, the file and the window as they were.  Retry
     * while the file is held says it again; Retry once it is let go renames and writes the new name.
     *
     * MUTATION: in `LocomotiveActions.writeNameAndAddress`, leave out the `setupTakesLocomotiveEdits` line; and this
     * fails.
     */
    @Test
    public void testARenameTheHeldSetupCannotTakeIsRefusedWithRetry() throws Exception
    {
        final String was = "AU held name", name = "AU held renamed";
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final Locomotive loc = model.newMFXLocomotive(was, 0xCEA);
        final String line = refused(configuration);
        final java.util.concurrent.atomic.AtomicInteger said = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.List<byte[]> whileHeld = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.io.RandomAccessFile held = null;

        try
        {
            excludedHere(new org.json.JSONArray().put(was), true);

            final byte[] before = java.nio.file.Files.readAllBytes(file.toPath());
            final java.io.RandomAccessFile holding = held = new java.io.RandomAccessFile(file, "r");

            assertTrue(text(file).contains(was), "precondition: the configuration does not name the train");
            fixture.quiet();

            try (Answering answering = Answering.start(m -> m.contains(line) ? Answering.press(I18n.t("ui.cancel"))
                : null))
            {
                refusedAtSave(loc, name, answering);

                assertEquals(answering.asked(), java.util.Arrays.asList(line), "not the configuration, said once");
                assertEquals(answering.questions().get(0).buttons, java.util.Arrays.asList(
                    I18n.t("loc.ui.renameSetupRetry"), I18n.t("ui.cancel")), "the buttons");
                assertNotNull(SettingsWindow.showing(), "Cancel closed the window");
            }

            assertTrue(model.getLocByName(was) == loc && model.getLocByName(name) == null, "the refused rename was made");
            assertEquals(java.nio.file.Files.readAllBytes(file.toPath()), before, "the refused rename reached the setup");

            try (Answering answering = Answering.start(message ->
            {
                if (!message.contains(line)) return null;

                // The second time, the file is let go before Retry
                if (said.incrementAndGet() == 2)
                {
                    try
                    {
                        whileHeld.add(java.nio.file.Files.readAllBytes(file.toPath()));
                        holding.close();
                    }
                    catch (java.io.IOException e)
                    {
                        throw new java.io.UncheckedIOException(e);
                    }
                }

                return Answering.press(I18n.t("loc.ui.renameSetupRetry"));
            }))
            {
                SettingsWindow.press(SettingsWindow.save());
                assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 15000), "Save did not close the"
                    + " window: " + answering.asked());
                assertEquals(answering.asked(), java.util.Arrays.asList(line, line), "the held configuration was not"
                    + " said at Save and again at the Retry that met it still held");
            }

            assertEquals(whileHeld.get(0), before, "the held configuration was written");
            assertNotNull(model.getLocByName(name), "Retry did not rename");
            assertTrue(text(file).contains(name) && !text(file).contains(was), "Retry did not write the new name once"
                + " the file was let go");
        }
        finally
        {
            if (held != null) held.close();

            excludedHere(excluded, false);

            deleteAll(was, name);
        }
    }

    /**
     * A deletion the setup cannot write, its configuration file held, is not made (OB-537): after Yes, a warning names
     * the configuration; Cancel keeps the locomotive and the file; Retry once the file is let go deletes it there too.
     *
     * MUTATION: in `LocomotiveActions.deleteLoc`, leave out the `setupTakesLocomotiveEdits` line; and this fails.
     */
    @Test
    public void testADeletionTheHeldSetupCannotTakeIsRefusedWithRetry() throws Exception
    {
        final String doomed = "AU held doomed";
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final String line = refused(configuration);
        final String yes = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]);
        model.newMFXLocomotive(doomed, 0xCE3);

        try
        {
            excludedHere(new org.json.JSONArray().put(doomed), true);
            final byte[] before = java.nio.file.Files.readAllBytes(file.toPath());
            fixture.quiet();

            for (boolean retry : new boolean[] {false, true})
            {
                try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"); Answering answering =
                    Answering.start(m ->
                    {
                        if (!m.contains(line)) return m.contains(doomed) ? Answering.press(yes) : null;
                        if (retry) closeQuietly(held);
                        return Answering.press(I18n.t(retry ? "loc.ui.renameSetupRetry" : "ui.cancel"));
                    }))
                {
                    SwingUtilities.invokeLater(() -> ui.deleteLoc(doomed));
                    assertTrue(answering.awaitAsked(2, 15000), "not asked, then refused: " + answering.asked());
                    support.AskingWindows.awaitAnswered();
                    Components.settle();
                    assertEquals(answering.asked().get(1), line, "the refusal does not name the configuration");
                }

                if (!retry)
                {
                    assertNotNull(model.getLocByName(doomed), "the refused deletion was made");
                    assertEquals(java.nio.file.Files.readAllBytes(file.toPath()), before, "the refused deletion"
                        + " reached the setup");
                }
            }

            assertEquals(model.getLocByName(doomed), null, "Retry did not delete");
            assertFalse(text(file).contains(doomed), "Retry did not take the locomotive out of the setup");
        }
        finally
        {
            excludedHere(excluded, false);
            deleteAll(doomed);
        }
    }

    /**
     * A CSV import whose Merge or Replace renames a locomotive the setup cannot write, no setup built and its
     * configuration file locked, is refused whole before anything is taken (OB-537): a warning names the configuration,
     * Retry first; Cancel leaves the locomotives and the file as they were.  Retry once the file is let go imports,
     * renames and writes the new name.
     *
     * MUTATION: in `LocomotiveCsvImport.open`, leave out the `setupTakesLocomotiveEdits` line, or its Replace; and this
     * fails.
     */
    @Test
    public void testAnImportsRenameTheLockedSetupCannotTakeIsRefusedWithRetry() throws Exception
    {
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final String line = refused(configuration);
        final String start = renameWarning();

        for (String pick : new String[] {"MERGE", "REPLACE"})
        {
            final int address = freeAddress(13000);
            final String was = "AU import here", name = "AU import";
            final java.io.File csv = rows(name, address);
            final Locomotive loc = model.newMFXLocomotive(was, address);

            try
            {
                excludedHere(new org.json.JSONArray().put(was), true);

                final byte[] before = java.nio.file.Files.readAllBytes(file.toPath());
                final int count = model.getLocomotives().size();
                java.util.List<String> said;

                fixture.quiet();

                try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "rw"))
                {
                    // Closing the file lets the lock go.  As before autonomy is first opened; with the file locked,
                    // none can be built meanwhile
                    held.getChannel().lock();
                    setupBuilt(null);
                    said = importThroughTheMenu(csv, m -> m.contains(line) ? Answering.press(I18n.t("ui.cancel"))
                        : m.contains(start) ? Answering.pressAt(1) : null, 2, name + ":" + pick);

                    assertEquals(said.get(said.size() - 1), line, "the refusal does not name the configuration: "
                        + said);
                    assertTrue(model.getLocByName(was) == loc && model.getLocByName(name) == null, "the refused import"
                        + " renamed");
                    assertEquals(model.getLocomotives().size(), count, "the refused import added locomotives");
                    // Only the lock's holder can read the file
                    final byte[] now = new byte[(int) held.length()];
                    held.seek(0);
                    held.readFully(now);
                    assertEquals(now, before, "the refused import reached the setup");

                    said = importThroughTheMenu(csv, m ->
                    {
                        if (!m.contains(line)) return m.contains(start) ? Answering.pressAt(1) : null;
                        closeQuietly(held);
                        return Answering.press(I18n.t("loc.ui.renameSetupRetry"));
                    }, 3, name + ":" + pick);
                }

                assertEquals(said.stream().filter(line::equals).count(), 1L, "not refused once, then let go, on "
                    + pick + ": " + said);
                assertNotNull(model.getLocByName(name), "Retry did not import the rename");
                assertTrue(text(file).contains(name) && !text(file).contains(was), "Retry did not write the new name");
            }
            finally
            {
                setupBuilt(session);

                excludedHere(excluded, false);

                csv.delete();

                deleteAll(was, name);
            }
        }
    }

    /**
     * A rename the model makes with no setup built while the configuration file is held, as no door does, is kept for
     * the next door to say, naming the configuration; once said, it is not said again.
     *
     * MUTATION: in `AutonomyLifecycle.repairAutonomyLocomotive`, only log the no-session repair's failure again; or
     * leave out the forgetting in `sayAfterRenames`; and this fails.
     */
    @Test
    public void testAnUnwrittenRenameWithNoSetupBuiltIsSaidOnce() throws Exception
    {
        final java.lang.reflect.Method say = support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "sayAfterRenames", java.awt.Component.class, String.class, java.util.List.class, String.class);
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final String was = "AU unbuilt was", name = "AU unbuilt renamed";
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final String line = I18n.f("loc.ui.renameSetupNotUpdated", named(configuration), unbroken(name));
        model.newMFXLocomotive(was, 0xCF3);

        try
        {
            excludedHere(new org.json.JSONArray().put(was), true);
            fixture.quiet();
            setupBuilt(null);
            leftUnsaid(was, name, file);

            for (int door = 0; door < 2; door++)
            {
                try (Answering answering = Answering.start(m -> Answering.pressAt(1)))
                {
                    SwingUtilities.invokeAndWait(() ->
                    {
                        try
                        {
                            say.invoke(ui.autonomyLifecycle(), ui, null, java.util.Collections.emptyList(), null);
                        }
                        catch (ReflectiveOperationException e)
                        {
                            throw new IllegalStateException(e);
                        }
                    });
                    support.AskingWindows.awaitAnswered();

                    assertEquals(answering.asked(), door == 0 ? java.util.Arrays.asList(line)
                        : java.util.Collections.emptyList(), "not said once, naming the configuration, at door " + door);
                }
            }
        }
        finally
        {
            setupBuilt(session);
            forgetLacking();
            excludedHere(excluded, false);
            deleteAll(was, name);
        }
    }

    /**
     * A record of an unwritten rename that no door said, as a rename the model makes for itself leaves, is not said by
     * the next door: neither at a Locomotive Settings Save nor at a CSV import's end.  Each door's edit writes nothing to
     * the setup, so the file still lacks the record when the door speaks.
     *
     * MUTATION: leave out `forgetUnrepaired()` in `LocomotiveActions.writeNameAndAddress` or in
     * `LocomotiveCsvImport`; each fails its own assertion.
     */
    @Test
    public void testARecordNoDoorSaidIsNotSaidAtTheNextDoor() throws Exception
    {
        final String stray = "AU stray", strayTo = "AU stray renamed", was = "AU next", added = "AU next import";
        final java.io.File file = new java.io.File(ui.localLayoutPath(), "config/autonomy/configuration-"
            + session.getStore().getActiveConfiguration() + ".json");
        final String start = renameWarning();
        final int moved = freeAddress(11500);
        final java.io.File csv = rows(added, freeAddress(12000));

        model.newMFXLocomotive(stray, 0xCEB);
        model.newMFXLocomotive(was, 0xCEC);

        try
        {
            leftUnsaid(stray, strayTo, file);
            fixture.quiet();

            try (Answering answering = Answering.start(message -> message.contains(start) ? Answering.pressAt(1) : null))
            {
                savedWith(model.getLocByName(was), "settings.address", String.valueOf(moved), answering);
                Components.settle();

                assertEquals(model.getLocByName(was).getAddress(), moved, "precondition: Save did not re-address");
                assertFalse(answering.asked().stream().anyMatch(message -> message.contains(start)), "a record left"
                    + " elsewhere was said at Save: " + answering.asked());
            }

            leftUnsaid(strayTo, stray, file);

            java.util.List<String> said = importThroughTheMenu(csv, start);

            assertNotNull(model.getLocByName(added), "precondition: the import did not add");
            assertFalse(said.stream().anyMatch(message -> message.contains(start)), "a record left elsewhere was said"
                + " at the import's end: " + said);
        }
        finally
        {
            csv.delete();
            deleteAll(stray, strayTo, was, added);
        }
    }

    /**
     * A rename at Locomotive Settings' Save redraws the lists beyond the keys that name locomotives: the route list is
     * rebuilt, its routes' commands following the name, and the timetable shows the new name (MT-149).
     *
     * MUTATION: empty the window's `refreshRouteList` or `repaintTimetable`; each fails its own assertion.
     */
    @Test
    public void testARenameAtSaveRedrawsTheRouteListAndTheTimetable() throws Exception
    {
        final String was = "AU redrawn", name = "AU redrawn renamed";
        final org.traincontrol.marklin.MarklinLocomotive loc = model.newMFXLocomotive(was, freeAddress(11800));
        final javax.swing.JTable list = (javax.swing.JTable) support.Reflect.get(TrainControlUI.class, ui, "RouteList");
        final org.traincontrol.automation.Layout layout = model.getAutoLayout();
        final java.util.List<org.traincontrol.automation.TimetablePath> kept = layout.getTimetableSnapshot();
        final java.util.function.Supplier<String> shown = () -> Components.onTheEventThread(() -> String.valueOf(
            support.Reflect.get(TrainControlUI.class, ui, "lastTimetableState")));

        try (Answering answering = Answering.start(message -> message.contains(renameWarning()) ? Answering.pressAt(1)
            : null))
        {
            layout.setTimetable(java.util.Collections.singletonList(new org.traincontrol.automation.TimetablePath(loc,
                new java.util.ArrayList<>(layout.getEdges()).subList(0, 1), 111L)));
            ui.timetableTab().repaintTimetable();
            assertTrue(Components.waitFor(() -> shown.get().contains(was), 8000), "precondition: the timetable does"
                + " not show the locomotive: " + shown.get());
            final Object before = Components.onTheEventThread(list::getModel);

            renameAtSave(loc, name, answering);

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(list::getModel) != before, 8000),
                "the route list was not rebuilt after a rename at Save");
            assertTrue(Components.waitFor(() -> shown.get().contains(name), 8000), "the timetable goes on naming the"
                + " old name after a rename at Save: " + shown.get());
        }
        finally
        {
            deleteAll(was, name);
            layout.setTimetable(kept);
        }
    }

    /**
     * A deletion and a rename onto the deleted name that the held setup cannot save, with the session open: Retry once
     * the file is let go writes what the session holds, the renamed locomotive kept, not the deletion done again over
     * it.
     *
     * MUTATION: in `AutonomyLifecycle.sayAfterRenames`, Retry by doing the door's repairs again over the session's
     * store before writing it, and this fails.
     */
    @Test
    public void testARetryAfterADeletionAndARenameOntoItKeepsTheRenamed() throws Exception
    {
        final String doomed = "AU held doomed", was = "AU held onto";
        final String configuration = session.getStore().getActiveConfiguration();
        final String line = I18n.f("loc.ui.renameSetupNotUpdated", named(configuration), unbroken(doomed));
        model.newMFXLocomotive(doomed, 0xCEB);
        model.newMFXLocomotive(was, 0xCEC);
        final java.io.File file = configurationFile(configuration);
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));

        try
        {
            fixture.quiet();
            support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class, "forgetUnrepaired")
                .invoke(ui.autonomyLifecycle());
            excludedHere(new org.json.JSONArray().put(doomed).put(was), true);
            try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"))
            {
                Components.onTheEventThread(() ->
                {
                    model.deleteLoc(doomed);
                    model.renameLoc(was, doomed);
                    return null;
                });
            }

            java.lang.reflect.Method say = support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
                "sayAfterRenames", java.awt.Component.class, String.class, java.util.List.class, String.class);
            try (Answering answering = Answering.start(m -> m.contains(line)
                ? Answering.press(I18n.t("loc.ui.renameSetupRetry")) : null))
            {
                SwingUtilities.invokeLater(() ->
                {
                    try
                    {
                        say.invoke(ui.autonomyLifecycle(), ui, null, java.util.Collections.emptyList(), null);
                    }
                    catch (ReflectiveOperationException e)
                    {
                        throw new IllegalStateException(e);
                    }
                });
                assertTrue(answering.awaitAsked(1, 15000), "the deletion and rename were not said");
                support.AskingWindows.awaitAnswered();
                Components.settle();
                assertEquals(answering.asked(), java.util.Arrays.asList(line), "not said once, naming the rename");
            }

            String after = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(after.split("\"" + doomed + "\"", -1).length == 2 && !after.contains(was), "Retry did not keep"
                + " the renamed locomotive alone: " + after);
        }
        finally
        {
            excludedHere(excluded, false);
            deleteAll(doomed, was);
        }
    }

    /**
     * Two configurations with no setup built, the second's file held: a deletion and a rename onto the deleted name
     * reach the first and miss the second.  Retry while it is still held says it again; Retry once it is let go gives
     * each file only what it lacked: the first keeps the renamed locomotive, the second takes the deletion, then the
     * rename; and a setup built from the files afterwards and saved keeps them so.
     *
     * MUTATION: in `AutonomyCompanionStore.load`, apply every file's pending repairs to every configuration; or, in
     * `save`, keep a written file's; or, in `AutonomyLifecycle.stillLacking`, keep every record; and this fails.
     */
    @Test
    public void testARetryGivesEachConfigurationOnlyWhatItsFileLacked() throws Exception
    {
        final String doomed = "AU two doomed", was = "AU two onto";
        final String line = I18n.f("loc.ui.renameSetupNotUpdated", named("Zzz"), unbroken(doomed));
        final java.io.File file = configurationFile(session.getStore().getActiveConfiguration()),
            second = configurationFile("Zzz"), setupFile = new java.io.File(ui.localLayoutPath(),
            "config/autonomy/setup.json");
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final byte[] setup = java.nio.file.Files.readAllBytes(setupFile.toPath());
        java.io.RandomAccessFile held = null;
        model.newMFXLocomotive(doomed, 0xCEB);
        model.newMFXLocomotive(was, 0xCEC);

        try
        {
            fixture.quiet();
            excludedHere(new org.json.JSONArray().put(doomed).put(was), true);
            org.json.JSONObject copy = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(
                file.toPath()), java.nio.charset.StandardCharsets.UTF_8));
            copy.put("name", "Zzz");
            java.nio.file.Files.write(second.toPath(), copy.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));

            held = new java.io.RandomAccessFile(second, "r");
            setupBuilt(null);
            Components.onTheEventThread(() ->
            {
                support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class, "forgetUnrepaired")
                    .invoke(ui.autonomyLifecycle());
                model.deleteLoc(doomed);
                model.renameLoc(was, doomed);
                return null;
            });

            // Retry with no setup built (a showing dialog may build one) meets Zzz still held
            Components.onTheEventThread(() ->
            {
                support.Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
                return support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class, "writeAgain")
                    .invoke(ui.autonomyLifecycle());
            });
            assertEquals(new org.traincontrol.automationui.AutonomyCompanionStore(new java.io.File(ui.localLayoutPath()))
                .lacking((org.traincontrol.automationui.AutonomyCompanionStore.Lacking) support.Reflect.get(
                org.traincontrol.gui.autonomy.AutonomyLifecycle.class, ui.autonomyLifecycle(), "lacking"), java.util.Arrays.asList(
                session.getStore().getActiveConfiguration(), "Zzz")), java.util.Arrays.asList("Zzz"),
                "a Retry through a bare store did not keep Zzz as left");
            assertEquals(retried(held), java.util.Arrays.asList(line, line), "not said once, naming Zzz and the"
                + " rename, and again at the Retry that met it still held");
            Components.onTheEventThread(() ->
            {
                support.Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
                ui.getAutonomySession().getStore().save();
                return null;
            });

            for (java.io.File f : new java.io.File[] {file, second})
            {
                String after = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(after.split("\"" + doomed + "\"", -1).length == 2 && !after.contains(was), "after Retry "
                    + f.getName() + " does not keep the renamed locomotive alone: " + after);
            }
        }
        finally
        {
            if (held != null) held.close();
            setupBuilt(session);
            second.delete();
            java.nio.file.Files.write(setupFile.toPath(), setup);
            excludedHere(excluded, true);
            deleteAll(doomed, was);
        }
    }

    /**
     * A rename the held setup cannot save, then the setup built again from its files before Retry, as a layout reload
     * does: the new setup reads the rename its file lacks, and Retry once the file is let go writes the new name.
     *
     * MUTATION: in `AutonomyLifecycle.getAutonomySession`, leave out `shareLacking`, and this fails.
     */
    @Test
    public void testARetryAfterTheSetupIsBuiltAgainWritesTheRename() throws Exception
    {
        final String was = "AU again was", name = "AU again renamed";
        final String configuration = session.getStore().getActiveConfiguration();
        final String line = I18n.f("loc.ui.renameSetupNotUpdated", named(configuration), unbroken(name));
        final java.io.File file = configurationFile(configuration);
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        model.newMFXLocomotive(was, 0xCED);

        try
        {
            fixture.quiet();
            excludedHere(new org.json.JSONArray().put(was), true);

            try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"))
            {
                Components.onTheEventThread(() ->
                {
                    support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class, "forgetUnrepaired")
                        .invoke(ui.autonomyLifecycle());
                    model.renameLoc(was, name);
                    return null;
                });
            }

            setupBuilt(null);
            assertNotNull(Components.onTheEventThread(ui::getAutonomySession), "precondition: no setup was built");
            assertEquals(retried(null), java.util.Arrays.asList(line), "not said once, naming the rename");

            String after = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(after.contains(name) && !after.contains(was), "Retry over the setup built again did not write"
                + " the new name: " + after);
        }
        finally
        {
            setupBuilt(session);
            excludedHere(excluded, true);
            deleteAll(was, name);
        }
    }

    /**
     * A rename the held setup cannot save while the autonomy editor is open, the file let go, then the editor canceled
     * over an edit of its own: Cancel puts back the setup as the editor opened it and saves, with the new name.
     *
     * MUTATION: in `AutonomyLifecycle.repairAutonomyLocomotive`, follow the rename into the editor only when the save
     * worked, and this fails.
     */
    @Test
    public void testCancelingTheEditorAfterAnUnsavedRenameKeepsTheNewName() throws Exception
    {
        final String was = "AU cancel was", name = "AU cancel renamed";
        final java.io.File file = configurationFile(session.getStore().getActiveConfiguration());
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final java.lang.reflect.Field open = support.Reflect.field(TrainControlUI.class, "openEditor");
        final Object before = open.get(ui);
        final LayoutEditor[] editor = new LayoutEditor[1];
        model.newMFXLocomotive(was, freeAddress(11000));

        try
        {
            fixture.quiet();
            excludedHere(new org.json.JSONArray().put(was), true);
            SwingUtilities.invokeAndWait(() ->
            {
                editor[0] = new LayoutEditor(model.getLayout("1 - Main"), 30, ui, 0);
                editor[0].render();
                editor[0].setAutonomyMode(session);
            });
            Components.settle();
            assertTrue(editor[0].isDisplayable() && editor[0].isAutonomyMode(), "precondition: no autonomy editor");
            open.set(ui, editor[0]);
            leftUnsaid(was, name, file);

            // An edit of the editor's own, so Cancel asks and puts its snapshot back
            excludedHere(new org.json.JSONArray().put(name).put(TRAIN), false);

            final String confirm = I18n.t("autosetup.ui.confirmExitWithoutSaving");
            final java.util.List<String> asked;
            try (Answering answering = Answering.start(m -> m.contains(confirm)
                ? Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0])) : Answering.pressAt(0)))
            {
                Components.onTheEventThread(() -> support.Reflect.method(LayoutEditor.class, "confirmExit").invoke(editor[0]));
                Components.settle();
                asked = answering.asked();
            }

            String after = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(asked.stream().anyMatch(m -> m.contains(confirm)), "precondition: Cancel did not ask: " + asked);
            assertTrue(after.contains(name) && !after.contains(was), "Cancel wrote the old name back: " + after + asked);
        }
        finally
        {
            open.set(ui, before);
            if (editor[0] != null) SwingUtilities.invokeAndWait(editor[0]::dispose);
            excludedHere(excluded, true);
            deleteAll(was, name);
        }
    }

    /**
     * A rename the held setup cannot save, then, the file let go, a second rename whose save writes it whole: the door
     * says nothing, as the file no longer lacks the first.
     *
     * MUTATION: in `AutonomyLifecycle.sayAfterRenames`, show every record taken, not `stillLacking(taken)`, and this
     * fails.
     */
    @Test
    public void testARenameItsFileWasWrittenWithSinceIsNotSaid() throws Exception
    {
        final String a = "AU since one", b = "AU since one renamed", c = "AU since two", d = "AU since two renamed";
        final java.io.File file = configurationFile(session.getStore().getActiveConfiguration());
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final String start = renameWarning();
        model.newMFXLocomotive(a, freeAddress(11000));
        model.newMFXLocomotive(c, freeAddress(11000));

        try
        {
            fixture.quiet();
            excludedHere(new org.json.JSONArray().put(a).put(c), true);
            leftUnsaid(a, b, file);
            Components.onTheEventThread(() -> model.renameLoc(c, d));

            String now = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(now.contains(b) && now.contains(d) && !now.contains("\"" + a + "\""), "precondition: the second"
                + " rename's save did not write both: " + now);

            try (Answering answering = Answering.start(m -> m.contains(start) ? Answering.pressAt(1) : null))
            {
                Components.onTheEventThread(() -> support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
                    "sayAfterRenames", java.awt.Component.class, String.class, java.util.List.class, String.class)
                    .invoke(ui.autonomyLifecycle(), ui, null, java.util.Collections.emptyList(), null));
                Components.settle();
                assertEquals(answering.asked(), java.util.Collections.emptyList(), "a rename its file was written with"
                    + " since was said");
            }
        }
        finally
        {
            excludedHere(excluded, true);
            deleteAll(a, b, c, d);
        }
    }

    /**
     * A rename at Save while the layout folder cannot be reached, unread this run, read, or with a setup built, is
     * refused, naming the folder by its path once and saying it cannot be found, with OK alone as Retry cannot help; it
     * is not made (OB-537).  Save once the folder is back renames and writes the new
     * name, which the setup built keeps in memory too.
     *
     * MUTATION: in `AutonomyCompanionStore.repairOnDisk`, return false for every setup that does not exist, or for one
     * no store read; or in `AutonomyLifecycle.write`, save the session's store only; or in `unwritable`, leave out the
     * folder that cannot be found; and this fails.
     */
    @Test
    public void testARenameWhileTheLayoutFolderIsAwayIsRefusedAsNotFound() throws Exception
    {
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final java.io.File layout = new java.io.File(ui.localLayoutPath());
        final java.io.File away = new java.io.File(layout.getPath() + "-away");
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));

        // No setup built and the folder unread this run, then read, then a setup built
        for (int k = 0; k < 3; k++)
        {
            final boolean built = k == 2;
            final String was = "AU away was " + k, name = "AU away renamed " + k;
            final String line = I18n.f("loc.ui.editSetupNotWritten", I18n.f("autosetup.ui.setupIn", layout.getPath()),
                I18n.t("autosetup.ui.folderNotFound"));
            final Locomotive loc = model.newMFXLocomotive(was, 0xCF0 + k);
            final java.util.List<Boolean> unchanged = new java.util.concurrent.CopyOnWriteArrayList<>();

            try
            {
                excludedHere(new org.json.JSONArray().put(was), true);
                if (!built) setupBuilt(null);
                if (k == 0) ((java.util.Map<?, ?>) support.Reflect.get(
                    org.traincontrol.automationui.AutonomyCompanionStore.Lacking.class, lacking(), "read")).clear();
                fixture.quiet();
                assertTrue(layout.renameTo(away), "precondition: the layout folder could not be taken away");

                try (Answering answering = Answering.start(m ->
                {
                    if (!m.contains(line)) return null;

                    // Back before the second Save
                    unchanged.add(model.getLocByName(was) == loc && model.getLocByName(name) == null);
                    away.renameTo(layout);
                    return Answering.pressAt(0);
                }))
                {
                    refusedAtSave(loc, name, answering);
                    assertEquals(answering.questions().get(0).buttons.size(), 1, "the refusal offers more than OK");
                    SettingsWindow.press(SettingsWindow.save());
                    assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 8000), "Save did not close"
                        + " the window: " + answering.asked());
                    assertEquals(answering.asked(), java.util.Arrays.asList(line), "the rename was not said once, with"
                        + " the setup built: " + built);
                    assertEquals(answering.asked().get(0).split(java.util.regex.Pattern.quote(layout.getPath()), -1)
                        .length, 2, "the refusal does not name the folder once: " + answering.asked());
                }
                finally
                {
                    if (away.isDirectory()) away.renameTo(layout);
                }

                assertEquals(unchanged, java.util.Arrays.asList(true), "the rename was made while the folder was away,"
                    + " with the setup built: " + built);
                String after = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(after.contains(name) && !after.contains(was), "Retry did not write the new name, with the"
                    + " setup built: " + built);
                if (built) assertTrue(String.valueOf(Components.onTheEventThread(() -> session.getPointProperty(square,
                    "excludedLocs"))).contains(name), "the setup built kept the old name in memory");
            }
            finally
            {
                setupBuilt(session);
                excludedHere(excluded, true);
                deleteAll(was, name);
            }
        }
    }

    /**
     * A rename the model makes while the layout folder is held at the start (D224), as no door does, is owed by the
     * folder: a setup built once it reads has the new name.
     *
     * MUTATION: in `AutonomyLifecycle.repairAutonomyLocomotive`, leave out `lacksAll` for the held folder; and this
     * fails.
     */
    @Test
    public void testARenameWhileTheFolderIsHeldAtTheStartIsReadIntoTheSetup() throws Exception
    {
        readAfterAHeldRename("AU folder held was", "AU folder held renamed", 0xCF4, false);
    }

    /**
     * The same with a crash note kept: its rewrite takes the held rename too, so the setup read has the new name even
     * were the note put back.
     *
     * MUTATION: in `AutonomyCompanionStore.load`, leave out the held rename in the note's rewrite; and this fails.
     */
    @Test
    public void testAHeldRenameIsAlsoWrittenIntoTheCrashNote() throws Exception
    {
        readAfterAHeldRename("AU note held was", "AU note held renamed", 0xCF5, true);
    }

    /** Renames `was` while the folder is held, then reads the setup once it is let go; it must have `name`. */
    private void readAfterAHeldRename(String was, String name, int uid, boolean crashNote) throws Exception
    {
        final String configuration = session.getStore().getActiveConfiguration();
        final String path = ui.localLayoutPath();
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        model.newMFXLocomotive(was, uid);

        try
        {
            excludedHere(new org.json.JSONArray().put(was), true);
            fixture.quiet();
            if (crashNote) assertTrue(Components.onTheEventThread(() -> session.getStore().rememberBeforeEdit(
                session.getStore().snapshotSetup())), "precondition: the note was not kept");
            setupBuilt(null);
            support.Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", path);
            assertEquals(ui.localLayoutPath(), null, "precondition: the folder is not held");
            renamedByTheModel(was, name);
            support.Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);

            AutonomySession built = Components.onTheEventThread(() -> ui.getAutonomySession());
            assertNotNull(built, "precondition: no setup built");
            String read = String.valueOf(Components.onTheEventThread(() -> built.getStore()
                .getConfiguration(configuration)));

            assertTrue(read.contains("\"" + name + "\"") && !read.contains("\"" + was + "\""), "the setup read once"
                + " the folder was let go lacks the rename: " + read);
        }
        finally
        {
            new java.io.File(path, "config/autonomy/setup-before-edit.json").delete();
            support.Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);
            setupBuilt(session);
            forgetLacking();
            excludedHere(excluded, true);
            deleteAll(was, name);
        }
    }

    /**
     * A rename the model makes while a layout folder with no setup is held at the start: once the folder reads, it owes
     * the rename nothing.
     *
     * MUTATION: in `AutonomyCompanionStore.load`, keep the folder's record when it reads with no setup; and this fails.
     */
    @Test
    public void testAHeldFolderWithNoSetupOwesNothingOnceItReads() throws Exception
    {
        final String was = "AU no setup was", name = "AU no setup renamed";
        final String path = ui.localLayoutPath();
        final java.io.File setup = new java.io.File(path, "config/autonomy/setup.json");
        final java.io.File away = new java.io.File(path, "config/autonomy/setup.json.away");
        model.newMFXLocomotive(was, 0xCE2);

        try
        {
            fixture.quiet();
            setupBuilt(null);
            support.Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", path);
            renamedByTheModel(was, name);
            support.Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);
            assertTrue(setup.renameTo(away), "precondition: setup.json could not be moved away");
            assertNotNull(Components.onTheEventThread(() -> ui.getAutonomySession()), "precondition: no setup built");

            assertTrue(((java.util.Map<?, ?>) support.Reflect.get(
                org.traincontrol.automationui.AutonomyCompanionStore.Lacking.class, lacking(), "folders")).isEmpty(),
                "the folder still owes a rename after reading with no setup");
        }
        finally
        {
            support.Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);
            if (away.isFile()) java.nio.file.Files.move(away.toPath(), setup.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            setupBuilt(session);
            forgetLacking();
            deleteAll(was, name);
        }
    }

    /**
     * A setup built from a folder with no setup: the check before a rename asks nothing and creates no setup there.
     *
     * MUTATION: in `AutonomyLifecycle.write`, save the session's store whether or not it has a setup; and this fails.
     */
    @Test
    public void testASetupBuiltWithNoneGetsNoneFromTheCheck() throws Exception
    {
        final String path = ui.localLayoutPath();
        final java.io.File setup = new java.io.File(path, "config/autonomy/setup.json");
        final java.io.File away = new java.io.File(path, "config/autonomy/setup.json.away");
        final java.lang.reflect.Method check = support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "setupTakesLocomotiveEdits", java.awt.Component.class, boolean.class);

        try
        {
            fixture.quiet();
            setupBuilt(null);
            assertTrue(setup.renameTo(away), "precondition: setup.json could not be moved away");
            assertNotNull(Components.onTheEventThread(() -> ui.getAutonomySession()), "precondition: no setup built");
            assertFalse(setup.exists(), "precondition: building the setup wrote one");

            try (Answering answering = Answering.start(m -> Answering.press(I18n.t("ui.cancel"))))
            {
                assertEquals(Components.onTheEventThread(() -> check.invoke(ui.autonomyLifecycle(), ui, false)), true,
                    "the check refused: " + answering.asked());
            }
            assertFalse(setup.exists(), "the check created a setup in a folder that had none");
        }
        finally
        {
            if (away.isFile()) java.nio.file.Files.move(away.toPath(), setup.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            setupBuilt(session);
            forgetLacking();
        }
    }

    /**
     * A rename two configurations' files could not take names both, each quoted, joined as the language joins a list:
     * in English and in German.
     *
     * MUTATION: in `AutonomyLifecycle.setupsNamed`, join the names with a comma, unquoted; and this fails.
     */
    @Test
    public void testTwoSetupsLeftAreNamedQuotedAndJoined() throws Exception
    {
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration), second = configurationFile("Zzz"),
            setupFile = new java.io.File(ui.localLayoutPath(), "config/autonomy/setup.json");
        final byte[] setup = java.nio.file.Files.readAllBytes(setupFile.toPath());
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final java.util.Locale language = I18n.getLocale();
        final String[] names = {"AU two named", "AU two named en", "AU two named de"};
        final String[] expected = {"the autonomy setups \u201c" + configuration + "\u201d and \u201cZzz\u201d",
            "die Autonomie-Einrichtungen \u201e" + configuration + "\u201c und \u201eZzz\u201c"};
        model.newMFXLocomotive(names[0], freeAddress(11000));

        try
        {
            fixture.quiet();
            excludedHere(new org.json.JSONArray().put(names[0]), true);
            org.json.JSONObject copy = new org.json.JSONObject(text(file));
            copy.put("name", "Zzz");
            java.nio.file.Files.write(second.toPath(), copy.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            setupBuilt(null);

            for (int k = 0; k < 2; k++)
            {
                final int at = k;
                I18n.setLocale(k == 0 ? java.util.Locale.ENGLISH : java.util.Locale.GERMAN);
                try (java.io.RandomAccessFile one = new java.io.RandomAccessFile(file, "r");
                    java.io.RandomAccessFile two = new java.io.RandomAccessFile(second, "r"))
                {
                    renamedByTheModel(names[at], names[at + 1]);
                }

                try (Answering answering = Answering.start(m -> Answering.pressAt(1)))
                {
                    say(null);
                    assertEquals(answering.asked().size(), 1, "not said once: " + answering.asked());
                    assertTrue(answering.asked().get(0).contains(expected[at]), "the two setups are not named as "
                        + expected[at] + ": " + answering.asked());
                }
            }
        }
        finally
        {
            I18n.setLocale(language);
            setupBuilt(session);
            forgetLacking();
            second.delete();
            java.nio.file.Files.write(setupFile.toPath(), setup);
            excludedHere(excluded, true);
            deleteAll(names);
        }
    }

    /**
     * The renamed locomotives the German warning names, two long names with spaces, each stay whole on one of the
     * popup's lines.
     *
     * MUTATION: in `AutonomyLifecycle.sayAfterRenames`, join the new names with a plain `joining(", ")`; and this fails.
     */
    @Test
    public void testNoRenamedLocomotiveIsSplitAcrossLinesInGerman() throws Exception
    {
        final String[] was = {"AU split one", "AU split two"};
        final String[] names = {"AU Baureihe 103 137-6 Rheingold eins",
            "AU Baureihe 103 137-6 Rheingold zwei Fernverkehr"};
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final java.io.File file = configurationFile(session.getStore().getActiveConfiguration());
        final java.util.Locale language = I18n.getLocale();
        final java.util.List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
        model.newMFXLocomotive(was[0], 0xCFA);
        model.newMFXLocomotive(was[1], 0xCFB);

        try
        {
            excludedHere(new org.json.JSONArray().put(was[0]).put(was[1]), true);
            fixture.quiet();
            setupBuilt(null);
            I18n.setLocale(java.util.Locale.GERMAN);
            leftUnsaid(was[0], names[0], file);
            leftUnsaid(was[1], names[1], file);

            try (Answering answering = Answering.start(m -> Answering.pressAt(1)).looking(dialog ->
            {
                for (JLabel line : Components.all(dialog, JLabel.class,
                    l -> "OptionPane.label".equals(l.getName()))) lines.add(line.getText().replace('\u00A0', ' '));
            }))
            {
                say(null);
                assertEquals(answering.asked().size(), 1, "not said once: " + answering.asked());
            }
        }
        finally
        {
            I18n.setLocale(language);
            setupBuilt(session);
            forgetLacking();
            excludedHere(excluded, false);
            deleteAll(was);
            deleteAll(names);
        }

        assertTrue(lines.size() > 1, "precondition: the warning is one line, so nothing could be split: " + lines);
        for (String name : names) assertTrue(lines.stream().anyMatch(line -> line.contains(name)), "the German warning"
            + " splits " + name + " across two lines: " + String.join(" | ", lines));
    }

    /**
     * A configuration file that does not parse, with no setup built, refuses a rename at Save, a deletion and an
     * import's rename alike (OB-537): the warning names the file and says to fix or remove it, with OK alone as Retry
     * cannot help; nothing is made and the file is left as it was.
     *
     * MUTATION: in `AutonomyLifecycle.unwritable`, leave out the file that does not parse; or in
     * `AutonomyCompanionStore.load`, throw a bare IOException for it; and this fails.
     */
    @Test
    public void testADamagedConfigurationIsNamedAtEveryDoorWithoutRetry() throws Exception
    {
        final java.io.File second = configurationFile("Zzz");
        final String was = "AU damaged was", name = "AU damaged renamed";
        final String why = I18n.f("autosetup.ui.fixUnreadable", second.getPath());
        final String start = renameWarning();
        final String yes = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]);
        final int address = freeAddress(13000);
        final java.io.File csv = rows(name, address);
        final Locomotive loc = model.newMFXLocomotive(was, address);
        final byte[] damaged = "{ \"name\": \"Zzz\", ".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        try
        {
            fixture.quiet();
            java.nio.file.Files.write(second.toPath(), damaged);
            setupBuilt(null);

            try (Answering answering = Answering.start(m -> m.contains(why) ? Answering.pressAt(0) : null))
            {
                refusedAtSave(loc, name, answering);
                SettingsWindow.closeIfOpen();
                assertTrue(answering.asked().get(0).endsWith(why), "Save's refusal does not name the file: "
                    + answering.asked());
                assertEquals(answering.questions().get(0).buttons.size(), 1, "the refusal offers more than OK");
            }

            try (Answering answering = Answering.start(m -> m.contains(why) ? Answering.pressAt(0)
                : m.contains(was) ? Answering.press(yes) : null))
            {
                SwingUtilities.invokeLater(() -> ui.deleteLoc(was));
                assertTrue(answering.awaitAsked(2, 15000), "not asked, then refused: " + answering.asked());
                support.AskingWindows.awaitAnswered();
                assertTrue(answering.asked().get(1).endsWith(why), "the deletion's refusal does not name the file: "
                    + answering.asked());
            }

            java.util.List<String> said = importThroughTheMenu(csv, m -> m.contains(why) ? Answering.pressAt(0)
                : m.contains(start) ? Answering.pressAt(1) : null, 2, name + ":MERGE");

            assertTrue(said.get(said.size() - 1).endsWith(why), "the import's refusal does not name the file: " + said);
            assertTrue(model.getLocByName(was) == loc && model.getLocByName(name) == null, "a refused door renamed or"
                + " deleted");
            assertEquals(java.nio.file.Files.readAllBytes(second.toPath()), damaged, "the damaged file was written");
        }
        finally
        {
            SettingsWindow.closeIfOpen();
            setupBuilt(session);
            forgetLacking();
            second.delete();
            csv.delete();
            deleteAll(was, name);
        }
    }

    /**
     * A setup a newer TrainControl wrote, with no setup built, refuses a rename at Save saying so, translated, with OK
     * alone as Retry cannot help; the log says it translated too, not as the message's key (OB-537).
     *
     * MUTATION: in `AutonomyLifecycle.unwritable`, leave out the newer setup, or log the failure as it came; and this
     * fails.
     */
    @Test
    public void testASetupFromANewerTrainControlIsSaidTranslated() throws Exception
    {
        final java.io.File setupFile = new java.io.File(ui.localLayoutPath(), "config/autonomy/setup.json");
        final byte[] setup = java.nio.file.Files.readAllBytes(setupFile.toPath());
        final String was = "AU newer was", name = "AU newer renamed";
        final String why = I18n.t("autosetup.ui.errorCompanionVersion");
        final Locomotive loc = model.newMFXLocomotive(was, freeAddress(13000));
        final java.util.List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        final java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        try
        {
            fixture.quiet();
            java.nio.file.Files.write(setupFile.toPath(), new org.json.JSONObject(text(setupFile)).put("version", 999)
                .toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            setupBuilt(null);
            log.addHandler(tap);

            try (Answering answering = Answering.start(m -> m.contains(why) ? Answering.pressAt(0) : null))
            {
                refusedAtSave(loc, name, answering);
                SettingsWindow.closeIfOpen();
                assertTrue(answering.asked().get(0).endsWith(why), "the refusal does not say a newer TrainControl wrote"
                    + " the setup: " + answering.asked());
                assertEquals(answering.questions().get(0).buttons.size(), 1, "the refusal offers more than OK");
            }

            assertTrue(model.getLocByName(was) == loc && model.getLocByName(name) == null, "the refused rename was made");
            assertTrue(logged.stream().anyMatch(m -> m.contains(why + " (999 > ")), "the log does not say it: " + logged);
            assertFalse(logged.stream().anyMatch(m -> m.contains("autosetup.ui.")), "the log says a key: " + logged);
        }
        finally
        {
            log.removeHandler(tap);
            SettingsWindow.closeIfOpen();
            java.nio.file.Files.write(setupFile.toPath(), setup);
            setupBuilt(session);
            forgetLacking();
            deleteAll(was, name);
        }
    }

    /**
     * A rename whose repair failed after the setup passed the check, its door answered OK, is written by the exit once
     * the file is let go, asking nothing; the exit does this after its own saves, told whether the database saved.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, write nothing before asking; and this fails.
     */
    @Test
    public void testARenameLeftUnwrittenIsWrittenAtExit() throws Exception
    {
        final String was = "AU exit was", name = "AU exit renamed";

        withARenameLeftUnwritten(was, name, 0xCF3, file ->
        {
            assertEquals(atExit(m -> Answering.press(I18n.t("ui.exitAnyway"))).size(), 0, "the exit asked though the"
                + " file was free");
            assertTrue(text(file).contains(name) && !text(file).contains(was), "the exit did not write the rename");

            String exit = support.SourceOf.withoutComments(support.SourceOf.declaration(
                "private void WindowClosed(java.awt.event.WindowEvent evt)"));
            int at = exit.indexOf("writeRenamesBeforeExit(this, databaseSaved)");
            int saved = exit.indexOf("databaseSaved |= why == null");
            assertTrue(saved > exit.indexOf("model.saveState(false)") && at > saved && at < exit.lastIndexOf("System.exit(0)"),
                "the exit does not write the renames left after its own saves, told whether the database saved");
        });
    }

    /**
     * A rename whose repair failed after the setup passed the check, its door answered OK, its file still held at exit,
     * is asked about, naming the file and the new name, Retry first and the default; Retry while it is held asks again,
     * and Retry once it is let go writes it.  Another, still held, answered Exit Anyway, is logged as dropped and asked
     * once.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, return without asking when a file still lacks a rename;
     * and this fails.
     */
    @Test
    public void testAFileStillHeldAtExitIsAskedAbout() throws Exception
    {
        final String was = "AU exit held was", name = "AU exit held renamed";
        final String gone = "AU exit dropped was", dropped = "AU exit dropped renamed";
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final String question = I18n.t("ui.exitRenamesNotWritten"), retry = I18n.t("ui.exitSaveRetry");
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final Locomotive loc = model.newMFXLocomotive(was, 0xCF6), other = model.newMFXLocomotive(gone, 0xCF7);
        final java.util.concurrent.atomic.AtomicInteger said = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        final java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        try
        {
            excludedHere(new org.json.JSONArray().put(was).put(gone), true);
            leftAtTheDoor(loc, name, I18n.f("loc.ui.renameSetupNotUpdated", named(configuration), unbroken(name)),
                file);

            java.util.List<Answering.Question> asked;
            try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"))
            {
                asked = atExit(m ->
                {
                    if (!m.contains(question)) return Answering.press(I18n.t("ui.exitAnyway"));
                    if (said.incrementAndGet() == 2) closeQuietly(held);
                    return Answering.press(retry);
                });
            }

            assertEquals(asked.size(), 2, "not asked while held and again at the Retry that met it still held");
            assertTrue(asked.get(0).message.contains(question) && asked.get(0).message.contains(file.getParent()
                + java.io.File.separator) && asked.get(0).message.contains(unbroken(name) + ": " + unbroken(file.getName())),
                "the question does not name the folder, then the new name and the file: " + asked.get(0).message);
            assertEquals(asked.get(0).buttons, java.util.Arrays.asList(retry, I18n.t("ui.exitAnyway")), "the buttons");
            assertEquals(asked.get(0).startsOn, retry, "Retry is not the default");
            assertTrue(text(file).contains(name) && !text(file).contains(was), "Retry did not write the rename");

            leftAtTheDoor(other, dropped, I18n.f("loc.ui.renameSetupNotUpdated", named(configuration),
                unbroken(dropped)), file);
            log.addHandler(tap);
            try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"))
            {
                asked = atExit(m -> Answering.press(I18n.t("ui.exitAnyway")));
            }

            assertEquals(asked.size(), 1, "Exit Anyway was not asked once");
            assertTrue(logged.contains(I18n.f("autosetup.log.renamesDroppedAtExit", file.getPath() + ": " + dropped)),
                "Exit Anyway did not log the rename it dropped: " + logged);
        }
        finally
        {
            log.removeHandler(tap);
            forgetLacking();
            excludedHere(excluded, false);
            deleteAll(was, name, gone, dropped);
        }
    }

    /**
     * The renamed locomotives the German exit question names, three long names with spaces, each stay whole on one of
     * the list's lines; the log names them with plain spaces.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, list the names in the question with a plain join; and
     * this fails.
     */
    @Test
    public void testNoRenamedLocomotiveIsSplitAcrossLinesInTheGermanExitQuestion() throws Exception
    {
        final String[] names = {"AU Baureihe 103 137-6 Rheingold eins",
            "AU Baureihe 103 137-6 Rheingold zwei Fernverkehr", "AU Baureihe 103 137-6 Rheingold drei Nachtzug"};
        final java.io.File away = new java.io.File(new java.io.File(ui.localLayoutPath()).getParentFile(),
            "AU out of reach");
        final java.util.Locale language = I18n.getLocale();
        final java.util.List<String> split = new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger areas = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        final java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());
        java.util.List<Answering.Question> asked;

        assertFalse(away.exists(), "precondition: " + away + " exists");
        forgetLacking();
        for (String name : names)
        {
            new org.traincontrol.automationui.AutonomyCompanionStore(away).lacks(lacking(),
                java.util.Arrays.asList("Main"), name + " was", name);
        }
        log.addHandler(tap);
        try
        {
            I18n.setLocale(java.util.Locale.GERMAN);
            asked = atExit(m -> Answering.pressAt(1), true, dialog ->
            {
                for (javax.swing.JTextArea area : Components.all(dialog, javax.swing.JTextArea.class,
                    a -> a.getText().contains(away.getPath())))
                {
                    areas.incrementAndGet();
                    String text = area.getText().replace('\u00A0', ' ');
                    try
                    {
                        if (row(area, 0) == row(area, text.length() - 1)) split.add("precondition: one line: " + text);
                        for (String name : names)
                        {
                            int at = text.indexOf(name);
                            if (at < 0 || row(area, at) != row(area, at + name.length() - 1)) split.add(name);
                        }
                    }
                    catch (javax.swing.text.BadLocationException e)
                    {
                        split.add(e.toString());
                    }
                }
            });
        }
        finally
        {
            I18n.setLocale(language);
            log.removeHandler(tap);
            forgetLacking();
        }

        assertEquals(asked.size(), 1, "not asked once");
        assertEquals(areas.get(), 1, "precondition: no one text area holds the list, so no row was checked");
        assertTrue(split.isEmpty(), "the German exit question splits these across two lines: " + split);
        assertTrue(logged.stream().anyMatch(line -> line.contains(away.getPath()) && line.contains(String.join(", ",
            names))), "the log does not name the renames with plain spaces: " + logged);
    }

    /**
     * The exit question's Details list names each folder once, over a line per file in it that reads the renamed
     * locomotive first and then the file's name; renames left in two folders list each folder over its own files.  The
     * box shows whole lines under its top inset, so none is cut at its bottom.
     *
     * MUTATION: in `AutonomyLifecycle.byFolder`, put the file's name before the names or leave out the folder line; or
     * in `DetailsArea.scrolling` leave `INSET` out of the viewport's height; and this fails.
     */
    @Test
    public void testTheExitQuestionNamesEachFolderOnceAndTheLocomotiveFirst() throws Exception
    {
        final java.io.File base = new java.io.File(ui.localLayoutPath()).getParentFile();
        final java.io.File one = new java.io.File(base, "AU reach one"), two = new java.io.File(base, "AU reach two");
        final java.util.List<String> days = java.util.Arrays.asList("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
        final String[] shown = new String[1];
        final int[] box = new int[3];

        forgetLacking();
        new org.traincontrol.automationui.AutonomyCompanionStore(one).lacks(lacking(), days, "AU one was", "AU one");
        new org.traincontrol.automationui.AutonomyCompanionStore(two).lacks(lacking(), java.util.Arrays.asList("Main"),
            "AU two was", "AU two");
        try
        {
            atExit(m -> Answering.pressAt(1), true, dialog ->
            {
                javax.swing.JTextArea area = Components.all(dialog, javax.swing.JTextArea.class,
                    a -> a.getText().contains(one.getPath())).get(0);

                shown[0] = area.getText().replace('\u00A0', ' ');
                box[0] = area.getParent().getHeight();
                box[1] = area.getInsets().top;
                box[2] = area.getFontMetrics(area.getFont()).getHeight();
            });
        }
        finally
        {
            forgetLacking();
        }

        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add(new java.io.File(one, "config/autonomy").getPath() + java.io.File.separator);
        for (String day : days) lines.add("AU one: configuration-" + day + ".json");
        lines.add("");
        lines.add(new java.io.File(two, "config/autonomy").getPath() + java.io.File.separator);
        lines.add("AU two: configuration-Main.json");
        assertEquals(shown[0], String.join("\n", lines), "the Details list");
        assertTrue(box[0] > box[1] && (box[0] - box[1]) % box[2] == 0, "the box at " + box[0] + " px is not whole "
            + box[2] + " px lines under its " + box[1] + " px inset");
    }

    /** The row `offset` of `area` is laid out on, by its top. */
    private static int row(javax.swing.JTextArea area, int offset) throws javax.swing.text.BadLocationException
    {
        return area.modelToView(javax.swing.text.Utilities.getRowStart(area, offset)).y;
    }

    /**
     * With no rename left unwritten the exit asks nothing and writes nothing.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, ask even when nothing is left; and this fails.
     */
    @Test
    public void testNothingLeftAsksNothingAtExit() throws Exception
    {
        final java.io.File file = configurationFile(session.getStore().getActiveConfiguration());
        final long stamp = file.lastModified() - 60000;

        forgetLacking();
        assertTrue(file.setLastModified(stamp), "precondition: the file's time could not be set");
        assertEquals(atExit(m -> Answering.press(I18n.t("ui.exitAnyway"))).size(), 0, "the exit asked with nothing left");
        assertEquals(file.lastModified(), stamp, "the exit wrote the setup with nothing left");
    }

    /**
     * A rename left unwritten when the exit's database save failed (Exit Without Saving): the exit neither writes it nor
     * asks, as the next start reads the old name, and logs it as dropped.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, ignore `databaseSaved`; and this fails.
     */
    @Test
    public void testAnUnsavedDatabaseLeavesTheRenamesUnwrittenAtExit() throws Exception
    {
        final String was = "AU unsaved was", name = "AU unsaved renamed";
        final java.util.List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        final java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        final java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        withARenameLeftUnwritten(was, name, 0xCF8, file ->
        {
            log.addHandler(tap);
            try
            {
                assertEquals(atExit(m -> Answering.press(I18n.t("ui.exitAnyway")), false, d -> { }).size(), 0, "the exit"
                    + " asked with the database unsaved");
                assertTrue(text(file).contains(was) && !text(file).contains(name), "the exit wrote the new name though"
                    + " the database keeps the old");
                assertTrue(logged.contains(I18n.f("autosetup.log.renamesDroppedAtExit", file.getPath() + ": " + name)),
                    "the rename left unwritten was not logged: " + logged);
            }
            finally
            {
                log.removeHandler(tap);
            }
        });
    }

    /**
     * Closing the exit's question (the close box, as Escape does) retries: the file let go meanwhile is written.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, take any answer but Retry as Exit Anyway; and this fails.
     */
    @Test
    public void testClosingTheExitQuestionRetries() throws Exception
    {
        final String was = "AU closed was", name = "AU closed renamed";

        withARenameLeftUnwritten(was, name, 0xCF9, file ->
        {
            java.util.List<Answering.Question> asked;
            try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"))
            {
                asked = atExit(m -> Answering.press(I18n.t("ui.exitSaveRetry")), true, dialog ->
                {
                    closeQuietly(held);
                    dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING));
                });
            }

            assertEquals(asked.size(), 1, "not asked once while the file was held");
            assertTrue(text(file).contains(name) && !text(file).contains(was), "closing the question did not retry");
        });
    }

    /**
     * A rename left unwritten, its door answered OK, then another layout opened: the exit writes it into the setup of
     * the layout it was made in, asking nothing.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, write nothing into a layout not in use; and this fails.
     */
    @Test
    public void testARenameLeftInALayoutNoLongerOpenIsWrittenAtExit() throws Exception
    {
        final String was = "AU exit other was", name = "AU exit other renamed";
        final String folder = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        withARenameLeftUnwritten(was, name, 0xCFC, file ->
        {
            // The exit takes the layout in use from the preference
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, folder + "-other");
            try
            {
                assertEquals(atExit(m -> Answering.press(I18n.t("ui.exitAnyway"))).size(), 0, "the exit asked though the"
                    + " file was free");
                assertTrue(text(file).contains(name) && !text(file).contains(was), "the exit did not write the rename"
                    + " into the layout no longer open");
            }
            finally
            {
                TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, folder);
            }
        });
    }

    /**
     * A rename left unwritten whose layout folder is gone at exit is asked about as a folder that cannot be found, not
     * a held file; Retry once the folder is back writes it.
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, ask with the held files' reason when the folder is gone;
     * and this fails.
     */
    @Test
    public void testAFolderGoneAtExitIsAskedAboutAsGone() throws Exception
    {
        final String was = "AU exit gone was", name = "AU exit gone renamed";

        withARenameLeftUnwritten(was, name, 0xCFD, file ->
        {
            java.io.File layout = file.getParentFile().getParentFile().getParentFile();
            java.io.File away = new java.io.File(layout.getPath() + "-away");
            java.util.List<Answering.Question> asked;

            assertTrue(layout.renameTo(away), "precondition: the layout folder could not be taken away");
            try
            {
                asked = atExit(m ->
                {
                    if (away.isDirectory()) assertTrue(away.renameTo(layout), "the layout folder could not be put back");
                    return Answering.press(I18n.t("ui.exitSaveRetry"));
                });
            }
            finally
            {
                if (away.isDirectory()) away.renameTo(layout);
            }

            assertEquals(asked.size(), 1, "not asked once while the folder was gone");
            assertTrue(asked.get(0).message.contains(I18n.t("ui.exitRenamesFolderGone")), "the question does not say"
                + " the folder cannot be found: " + asked.get(0).message);
            assertTrue(text(file).contains(name) && !text(file).contains(was), "Retry once the folder was back did not"
                + " write the rename");
        });
    }

    /** A configuration as the messages name it. */
    private static String named(String configuration)
    {
        return I18n.f("autosetup.ui.setupNamed", I18n.f("ui.quoted", configuration));
    }

    /**
     * The rename warning's words between the names and the setup, whatever it names: a rule matching this answers a
     * warning whose names differ, so its exact line is asserted after, not pressed Retry for ever.
     */
    private static String renameWarning()
    {
        final String key = I18n.t("loc.ui.renameSetupNotUpdated");
        return key.substring(key.indexOf("{1}") + 3, key.indexOf("{0}"));
    }

    /** The refusal of an edit while `configuration`'s file is held. */
    private static String refused(String configuration)
    {
        return I18n.f("loc.ui.editSetupNotWritten", named(configuration), I18n.t("autosetup.ui.fixHeldFiles"));
    }

    /** Says what renames left through `sayAfterRenames`, with `said` first, on the event thread; answered meanwhile. */
    private static void say(String said) throws Exception
    {
        java.lang.reflect.Method say = support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "sayAfterRenames", java.awt.Component.class, String.class, java.util.List.class, String.class);
        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                say.invoke(ui.autonomyLifecycle(), ui, said, java.util.Collections.emptyList(), null);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });
        support.AskingWindows.awaitAnswered();
    }

    /**
     * Renames `loc` to `name` as a door does once the setup passed its check, `file` taken between the check and the
     * repair, the door's `line` answered OK: a rename left unwritten.
     */
    private static void leftAtTheDoor(Locomotive loc, String name, String line, java.io.File file) throws Exception
    {
        fixture.quiet();
        assertEquals(Components.onTheEventThread(() -> support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "setupTakesLocomotiveEdits", java.awt.Component.class, boolean.class).invoke(ui.autonomyLifecycle(), ui,
            false)), Boolean.TRUE, "precondition: the check refused");

        try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r");
            Answering answering = Answering.start(m -> m.contains(renameWarning()) ? Answering.press(I18n.t("ui.ok"))
                : null))
        {
            Components.onTheEventThread(() -> support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
                "forgetUnrepaired").invoke(ui.autonomyLifecycle()));
            renamedByTheModel(loc.getName(), name);
            say(null);
            assertEquals(answering.asked(), java.util.Arrays.asList(line), "precondition: the held rename was not said");
        }
    }

    /** Runs `body` on the configuration file after `was` is renamed `name` there unwritten; cleans up after. */
    private static void withARenameLeftUnwritten(String was, String name, int address, Unwritten body) throws Exception
    {
        final String configuration = session.getStore().getActiveConfiguration();
        final java.io.File file = configurationFile(configuration);
        final Object excluded = Components.onTheEventThread(() -> session.getPointProperty(square, "excludedLocs"));
        final Locomotive loc = model.newMFXLocomotive(was, address);

        try
        {
            excludedHere(new org.json.JSONArray().put(was), true);
            leftAtTheDoor(loc, name, I18n.f("loc.ui.renameSetupNotUpdated", named(configuration), unbroken(name)),
                file);
            body.run(file);
        }
        finally
        {
            forgetLacking();
            excludedHere(excluded, false);
            deleteAll(was, name);
        }
    }

    private interface Unwritten
    {
        void run(java.io.File file) throws Exception;
    }

    /** The exit's write of what renames left, answered by `rule`; what it asked. */
    private static java.util.List<Answering.Question> atExit(java.util.function.Function<String, Answering.Answer> rule)
        throws Exception
    {
        return atExit(rule, true, d -> { });
    }

    /** As above, after a database save that worked or not, `look` seeing each question first. */
    private static java.util.List<Answering.Question> atExit(java.util.function.Function<String, Answering.Answer> rule,
        boolean databaseSaved, java.util.function.Consumer<javax.swing.JDialog> look) throws Exception
    {
        java.lang.reflect.Method write = support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "writeRenamesBeforeExit", java.awt.Component.class, boolean.class);

        try (Answering answering = Answering.start(rule).looking(look))
        {
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    write.invoke(ui.autonomyLifecycle(), ui, databaseSaved);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });
            support.AskingWindows.awaitAnswered();

            return answering.questions();
        }
    }

    /** Renames `loc` to `name` at Save, which `answering` refuses once; the window stays open with the name typed. */
    private static void refusedAtSave(Locomotive loc, String name, Answering answering) throws Exception
    {
        typedAtSave(loc, name);
        assertTrue(answering.awaitAsked(1, 15000), "the refusal was not said: " + answering.asked());
        support.AskingWindows.awaitAnswered();
        Components.settle();
    }

    /** Opens Locomotive Settings on `loc`, types `name` (`text` in `field`) and presses Save. */
    private static void typedAtSave(Locomotive loc, String name) throws Exception
    {
        typedAtSave(loc, "settings.name", name);
    }

    private static void typedAtSave(Locomotive loc, String field, String text) throws Exception
    {
        assertTrue(SettingsWindow.open(ui, loc, LocomotiveSettingsWindow.Tab.values()[0], null),
            "the window did not open");
        assertNotNull(SettingsWindow.awaited(), "the window is not on screen");
        SettingsWindow.type(field, text);
        SettingsWindow.press(SettingsWindow.save());
    }
    /** Forgets what the window's record says its files lack, so one claim's leftovers never reach the next. */
    private static void forgetLacking() throws Exception
    {
        Object record = lacking();

        for (String map : new String[] {"files", "folders"})
        {
            ((java.util.Map<?, ?>) support.Reflect.get(
                org.traincontrol.automationui.AutonomyCompanionStore.Lacking.class, record, map)).clear();
        }
    }

    /** The window's record of what its setups' files lack. */
    private static org.traincontrol.automationui.AutonomyCompanionStore.Lacking lacking() throws Exception
    {
        return (org.traincontrol.automationui.AutonomyCompanionStore.Lacking) support.Reflect.get(
            org.traincontrol.gui.autonomy.AutonomyLifecycle.class, ui.autonomyLifecycle(), "lacking");
    }

    private static String text(java.io.File file) throws java.io.IOException
    {
        return new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void closeQuietly(java.io.Closeable closing)
    {
        try
        {
            closing.close();
        }
        catch (java.io.IOException e)
        {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * Says what renames left through `sayAfterRenames`, pressing Retry at the rename warning, letting `held` go (null:
     * none) as it is said the second time; what was said.
     */
    private static java.util.List<String> retried(java.io.Closeable held) throws Exception
    {
        final java.util.concurrent.atomic.AtomicInteger said = new java.util.concurrent.atomic.AtomicInteger();

        try (java.io.Closeable holding = held; Answering answering = Answering.start(m ->
        {
            if (!m.contains(renameWarning())) return null;

            if (held != null && said.incrementAndGet() == 2)
            {
                try
                {
                    held.close();
                }
                catch (java.io.IOException e)
                {
                    throw new java.io.UncheckedIOException(e);
                }
            }

            return Answering.press(I18n.t("loc.ui.renameSetupRetry"));
        }))
        {
            java.lang.reflect.Method say = support.Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
                "sayAfterRenames", java.awt.Component.class, String.class, java.util.List.class, String.class);
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    say.invoke(ui.autonomyLifecycle(), ui, null, java.util.Collections.emptyList(), null);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });
            assertTrue(answering.awaitAsked(held == null ? 1 : 2, 15000), "the renames were not said: "
                + answering.asked());
            support.AskingWindows.awaitAnswered();
            Components.settle();

            return answering.asked();
        }
    }

    /** Sets the square's excluded locomotives on the event thread, and saves the setup when `save`. */
    private static void excludedHere(Object value, boolean save)
    {
        Components.onTheEventThread(() ->
        {
            session.setPointProperty(square, "excludedLocs", value);
            if (save) session.getStore().save();
            return null;
        });
    }

    /** Deletes those of these locomotives that exist. */
    private static void deleteAll(String... names)
    {
        for (String n : names) if (model.getLocByName(n) != null) model.deleteLoc(n);
    }

    /** The file this configuration of the railway is kept in. */
    private static java.io.File configurationFile(String configuration)
    {
        return new java.io.File(ui.localLayoutPath(), "config/autonomy/configuration-" + configuration + ".json");
    }

    /** Renames `loc` to `name` (types `text` in `field`) at Save, which closes the window; `answering` answers it. */
    private static void renameAtSave(Locomotive loc, String name, Answering answering) throws Exception
    {
        savedWith(loc, "settings.name", name, answering);
    }

    private static void savedWith(Locomotive loc, String field, String text, Answering answering) throws Exception
    {
        typedAtSave(loc, field, text);
        assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 8000), "Save did not close the"
            + " window: " + answering.asked());
    }

    /** Renames through the model alone, which no door refuses (OB-537), on the event thread. */
    private static void renamedByTheModel(String from, String to)
    {
        Components.onTheEventThread(() ->
        {
            model.renameLoc(from, to);
            return null;
        });
    }

    /** Renames through the model alone, as no door does, while `file` is held: a record that no door has said. */
    private static void leftUnsaid(String from, String to, java.io.File file) throws Exception
    {
        try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(file, "r"))
        {
            Components.onTheEventThread(() ->
            {
                model.renameLoc(from, to);
                return null;
            });
        }

        assertFalse(((java.util.Collection<?>) support.Reflect.get(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            ui.autonomyLifecycle(), "unrepaired")).isEmpty(), "precondition: the held rename left no record");
    }

    /** Puts `built` in the window as the setup it has built, null as none, as a user's first opening would. */
    private static void setupBuilt(AutonomySession built)
    {
        Components.onTheEventThread(() ->
        {
            support.Reflect.set(TrainControlUI.class, ui, "autonomySession", built);
            return null;
        });
    }

    /** Imports `file` through Locomotives > Import from CSV, Import pressed and the finishing message closed; what was said. */
    private static java.util.List<String> importThroughTheMenu(java.io.File file, String unrepaired) throws Exception
    {
        return importThroughTheMenu(file, message -> message.contains(unrepaired) ? Answering.pressAt(1) : null, 2,
            null);
    }

    /** As above, each question answered by `rule`, done once `asks` were asked; a duplicate's `pick` clicked first. */
    private static java.util.List<String> importThroughTheMenu(java.io.File file,
        java.util.function.Function<String, Answering.Answer> rule, int asks, String pick) throws Exception
    {
        try (Answering answering = Answering.start(rule).looking(d ->
        {
            javax.swing.AbstractButton b = pick == null ? null
                : Components.named(d, pick, javax.swing.AbstractButton.class);
            if (b != null) b.doClick();
        }))
        {
            answering.choosing(file);

            javax.swing.JMenuItem door = (javax.swing.JMenuItem) support.Reflect.get(TrainControlUI.class, ui,
                "importLocsFromCSVMenuItem");

            SwingUtilities.invokeLater(door::doClick);

            assertTrue(answering.awaitAsked(asks, 30000), "the import did not finish: " + answering.asked());

            Components.settle();

            return answering.asked();
        }
    }

    /** A file of one mfx locomotive row, as Export to CSV writes it. */
    private static java.io.File rows(String name, int address) throws Exception
    {
        java.io.File file = java.io.File.createTempFile("tc-locs", ".csv");

        java.nio.file.Files.write(file.toPath(), ("Name,ButtonMappings,DecoderType,Address,PreferredSpeed,TotalRuntime,"
            + "Start Year,End Year,RailwayName,Notes\n" + name + ",,MFX," + address + ",0,0:00:00,0,0,,\n")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        return file;
    }

    /** An address no locomotive holds, counting down from `from`. */
    private static int freeAddress(int from)
    {
        java.util.Set<Integer> held = new java.util.HashSet<>();

        for (Locomotive l : model.getLocomotives()) held.add(l.getAddress());

        int address = from;

        while (held.contains(address)) address--;

        return address;
    }
}
