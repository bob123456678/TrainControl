package ui;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.DiskState;
import support.EditorWindow;
import support.Keys;
import support.MainWindow;
import support.Mouse;
import support.Questions;
import support.Reflect;
import support.SavedData;
import support.Scenario;
import support.SettingsFixture;
import support.SettingsWindow;
import support.StandingTrain;
import support.StationDoors;

/**
 * The preset speed saved in the Locomotive Settings window (FR-048) is the speed autonomy runs the train at, and the
 * setup stores a standing train by its name alone: so a speed saved with a train standing on a station survives every
 * door that reloads the setup, as Alt+U's and the station dialog's own write of the same number does, and a speed saved
 * with the layout editor open outlives its Cancel, its undo and the crash note (OB-108).  On the frozen copy of Adam's
 * railway, with a train standing on BottomMainB.
 *
 * MUTATION: make `Layout.parseAuto` apply the default speed whatever the train holds (`if (l.getPreferredSpeed() == 0)`
 * becomes `if (true)`), and the reload claims fail.
 */
public class testThePresetSpeedSurvivesTheSetupDoors
{
    private static final String TRAIN = "PS standing train";

    private static SettingsFixture fixture;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static Locomotive train;
    private static boolean made;

    // The exit door saves the window's state, which holds the key the claims put the train on
    private static final SavedData FOUND = SavedData.take();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        fixture = SettingsFixture.open(Scenario.folderFor("live-snapshot"));

        model = fixture.model;
        ui = fixture.ui;

        model.setNetworkCommState(false);

        Components.settle();

        if (session() == null) throw new AssertionError("no autonomy setup on this railway");

        if (model.getLocByName(TRAIN) == null)
        {
            model.newMM2Locomotive(TRAIN, 3777);

            made = true;
        }

        train = model.getLocByName(TRAIN);

        StandingTrain.standOn(model, session(), TRAIN, platform());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (made && fixture != null) Components.run(() -> model.deleteLoc(TRAIN));

            if (fixture != null) fixture.finish();
        }
        finally
        {
            try
            {
                if (fixture != null) fixture.closeSandbox();
            }
            finally
            {
                FOUND.putBack();
            }
        }
    }

    /**
     * A speed saved in the window with the train standing is still the train's after each door that reloads the
     * setup: the editor's fold and a load, a load that folds first, a load that does not, the rebuild from the setup,
     * and the exit's fold followed by a load.  Each door is shown to have replaced the railway.
     */
    @Test
    public void testASpeedSavedInTheWindowSurvivesEveryReload() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        assertNotNull(configuration, "precondition: no setup is loaded");

        int speed = 31;

        for (Map.Entry<String, Runnable> door : reloadDoors(configuration).entrySet())
        {
            speed += 7;

            final int saved = speed;

            train.setPreferredSpeed(20);

            saveInTheWindow(saved);

            assertEquals(train.getPreferredSpeed(), saved, "precondition: Save did not write the preset speed");

            goThrough(door);

            assertEquals(train.getPreferredSpeed(), saved, door.getKey() + " undid the speed saved in the window");
        }
    }

    /** The doors that reload the setup, by name, in the order the claims go through them. */
    private static Map<String, Runnable> reloadDoors(String configuration)
    {
        Map<String, Runnable> doors = new LinkedHashMap<>();

        doors.put("the fold the editor's door makes, then a load", () ->
        {
            ui.captureRunningLayout();
            ui.getAutonomyViewerPanel().load(configuration, false, false);
        });

        doors.put("a load that folds the running layout first", () -> ui.getAutonomyViewerPanel().load(configuration, false, true));
        doors.put("a load that does not fold", () -> ui.getAutonomyViewerPanel().load(configuration, false, false));
        doors.put("the rebuild from the setup", () -> ui.rebuildRunningLayoutFromSetup());

        doors.put("the exit's fold, then a load", () ->
        {
            ui.saveState(false, true);
            ui.getAutonomyViewerPanel().load(configuration, false, true);
        });

        return doors;
    }

    /** Goes through a reload door, answering yes, and shows that it replaced the railway. */
    private static void goThrough(Map.Entry<String, Runnable> door) throws Exception
    {
        final Layout before = model.getAutoLayout();

        answeringYes(door.getValue());

        assertNotSame(model.getAutoLayout(), before, "precondition: " + door.getKey() + " did not replace the railway");
    }

    private static void answeringYes(Runnable door) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            Components.run(door::run);

            Components.settle();
            Components.settle();
        }
    }

    /**
     * Alt+U's Save Current Speed and a plain `setPreferredSpeed` on the locomotive, which is all the retired station
     * dialog did with the speed, survive the same load, so the window is no different.
     */
    @Test
    public void testTheOtherDoorsSpeedsSurviveTheSameLoad() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        train.setPreferredSpeed(58);

        reload(configuration);

        assertEquals(train.getPreferredSpeed(), 58, "a speed written straight to the locomotive, as the station dialog does, was undone by a load");

        train.setSpeed(47);

        ui.savePreferredSpeed(train);

        assertTrue(Components.waitFor(() -> train.getPreferredSpeed() == 47, 8000), "Alt+U did not keep the speed");

        reload(configuration);

        assertEquals(train.getPreferredSpeed(), 47, "a speed saved with Alt+U was undone by a load");

        train.setSpeed(0);
    }

    // Save Current Speed as Preset, from the key menu and Alt+U, writes the setup's copy too (MT-912)

    /** How the speed is saved, whether autonomy runs then, and whether the key menu saves it (Alt+U otherwise). */
    @DataProvider
    public static Object[][] keySaves()
    {
        return new Object[][] {{"the key menu during a run", true, true}, {"Alt+U during a run", true, false},
            {"the key menu at rest", false, true}, {"Alt+U at rest", false, false}};
    }

    /**
     * Save Current Speed as Preset puts the speed over an old setup's stale one: the speed is the train's when the run
     * ends and after every door that reloads the setup.
     *
     * MUTATION: leave `recordPresetSpeedInTheSetup` out of `TrainControlUI.savePreferredSpeed`, and this fails.
     */
    @Test(dataProvider = "keySaves")
    public void testAKeySaveSurvivesEveryReload(String how, boolean duringARun, boolean fromTheMenu) throws Exception
    {
        final JButton key = MainWindow.showOnKeyA(ui, train);

        int speed = 30;

        for (Map.Entry<String, Runnable> door : reloadDoors(ui.getActiveDiagramConfiguration()).entrySet())
        {
            final int saved = speed += 3;

            store(record().put("speed", 20));

            train.setPreferredSpeed(20);

            saveCurrentSpeed(key, saved, how, duringARun, fromTheMenu);

            // The setup's copy is written on the event thread after the train's; waited for, not asserted, so that
            // its absence shows at the reload
            Components.waitFor(() -> storedSpeed() == saved, 3000);

            assertEquals(train.getPreferredSpeed(), saved, "the run's end undid the speed saved with " + how);

            goThrough(door);

            assertEquals(train.getPreferredSpeed(), saved, door.getKey() + " undid the speed saved with " + how);
        }
    }

    /**
     * A setup that keeps no speed for the train is left byte for byte as it was by the key menu's save and by Alt+U,
     * during a run and at rest.
     *
     * MUTATION: drop `!stored.has(key)` in `SetupRepairs.updateRecordInPoints`, and this fails.
     */
    @Test
    public void testAKeySaveLeavesASetupWithNoSpeedAsItWas() throws Exception
    {
        store(record());

        Components.run(() -> session().saveWithoutReconciling());

        final Map<String, String> before = setupFiles();
        final JButton key = MainWindow.showOnKeyA(ui, train);

        int speed = 50;

        for (Object[] save : keySaves())
        {
            saveCurrentSpeed(key, ++speed, (String) save[0], (Boolean) save[1], (Boolean) save[2]);

            Components.settle();

            assertEquals(setupFiles(), before, save[0] + " rewrote a setup that keeps no speed");
        }
    }

    /**
     * Drives the train at this speed and saves it as the preset through the key menu or Alt+U, with autonomy running
     * as Start leaves it or at rest; the run is ended and the train stopped after.
     */
    private static void saveCurrentSpeed(JButton key, int speed, String how, boolean duringARun,
        boolean fromTheMenu) throws Exception
    {
        assertTrue(Components.waitFor(() -> ui.getActiveLoc() == train, 5000), "precondition: the train is not on show");

        train.setSpeed(speed);

        autonomyRuns(duringARun);

        try
        {
            assertEquals(ui.aRunHoldsTheSetup(), duringARun, "precondition: the run is not as the claim says");

            if (fromTheMenu)
            {
                Mouse.choose((JMenuItem) Components.withText(SettingsWindow.rightClickKey(key),
                    I18n.t("loc.ui.menuSaveSpeedAsPreset")));
            }
            else
            {
                Keys.press(MainWindow.part(ui, "KeyboardTab"), KeyEvent.VK_U,
                    InputEvent.ALT_DOWN_MASK);
            }

            assertTrue(Components.waitFor(() -> train.getPreferredSpeed() == speed, 8000), how
                + " did not save the speed");
        }
        finally
        {
            autonomyRuns(false);

            train.setSpeed(0);
        }
    }

    /** Says that autonomy runs, or that it does not, with no train sent. */
    private static void autonomyRuns(boolean runs) throws Exception
    {
        Reflect.set(Layout.class, model.getAutoLayout(), "running", runs);
    }

    /** The speed the active configuration stores for the train on BottomMainB, or -1 for none. */
    private static int storedSpeed()
    {
        return Components.onTheEventThread(() ->
        {
            Object stored = session().stations().getPointProperty(platform(), "loc");

            return stored instanceof JSONObject ? ((JSONObject) stored).optInt("speed", -1) : -1;
        });
    }

    /**
     * An old-format setup keeps the whole standing train, speed included, in the store until a fold rewrites it to the
     * name.  Untouched, a load still reads that speed; a speed saved in the window wins over the stale copy at a load
     * that does not fold and at the rebuild from the setup.
     *
     * MUTATION: leave `ui.recordPresetSpeedInTheSetup` out of `LocomotiveSettingsWindow.write`, and this fails.
     */
    @Test
    public void testAnOldSetupsStoredSpeedDoesNotUndoTheWindowsSave() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        store(record().put("speed", 20));

        // What a file read does is unchanged: the stored speed is the train's after a load that does not fold
        train.setPreferredSpeed(50);

        reloadWithoutFolding(configuration);

        assertEquals(train.getPreferredSpeed(), 20, "an untouched old setup no longer loads the speed it stores");

        saveInTheWindow(66);

        reloadWithoutFolding(configuration);

        assertEquals(train.getPreferredSpeed(), 66, "a load without a fold put the old setup's speed over the one saved in the window");

        saveInTheWindow(71);

        answeringYes(() -> ui.rebuildRunningLayoutFromSetup());

        assertEquals(train.getPreferredSpeed(), 71, "the rebuild from the setup put the old setup's speed over the one saved in the window");
    }

    private static final String COPY = "PS copy";

    /** Everything the setup keeps on disk, by file. */
    private static Map<String, String> setupFiles() throws Exception
    {
        return DiskState.setup(fixture.sandbox.getFolder());
    }

    /** The setup's record of the train, by its name alone; an old-format setup's holds a speed too. */
    private static JSONObject record()
    {
        return new JSONObject().put("name", TRAIN);
    }

    /** Puts this record of the train on its square, in every configuration there is. */
    private static void store(JSONObject record)
    {
        Components.run(() -> session().stations().setPointProperty(platform(), "loc", record));
    }

    /** The square the train stands on; asked afresh, since a load can replace the session. */
    private static TileKey platform()
    {
        return StandingTrain.squareNamed(session(), "BottomMainB");
    }

    /**
     * A second configuration that is a copy of the active one keeps the window's speed too: loaded without a fold, it
     * does not bring the stale one back.
     *
     * MUTATION: walk only the active configuration in `SetupStations.updateStoredRecord`, and this fails.
     */
    @Test
    public void testAnotherConfigurationDoesNotBringTheStaleSpeedBack() throws Exception
    {
        final String original = ui.getActiveDiagramConfiguration();

        store(record().put("speed", 20));

        session().getStore().configurationFiles().createConfiguration(COPY, original);

        try
        {
            saveInTheWindow(66);

            reloadWithoutFolding(COPY);

            assertEquals(train.getPreferredSpeed(), 66, "the copy configuration put the stale speed over the one saved in the window");
        }
        finally
        {
            reloadWithoutFolding(original);

            deleteTheCopy();
        }
    }

    /**
     * A train on an excluded page keeps the window's speed too: the page comes back and a load reads 66, not 20.
     *
     * MUTATION: skip the points of excluded pages in `SetupStations.updateStoredRecord`, and this fails.
     */
    @Test
    public void testATrainOnAnExcludedPageDoesNotBringTheStaleSpeedBack() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        store(record().put("speed", 20));

        Components.run(() -> session().setPageExcluded(platform().getPage(), true));

        try
        {
            saveInTheWindow(66);
        }
        finally
        {
            Components.run(() -> session().setPageExcluded(platform().getPage(), false));
        }

        reloadWithoutFolding(configuration);

        assertEquals(train.getPreferredSpeed(), 66, "the excluded page's stale speed came back");
    }

    /**
     * A Save whose stored speed already equals the setup's does not rewrite the setup, and a setup that stores no
     * speed is left byte for byte as it was, in every configuration.
     *
     * MUTATION: drop the equal-value test in `SetupRepairs.updateRecordInPoints`, and this fails.
     */
    @Test
    public void testASetupIsNotRewrittenForNothing() throws Exception
    {
        final String original = ui.getActiveDiagramConfiguration();

        // Stores no speed: nothing to change, in either configuration
        store(record());

        session().getStore().configurationFiles().createConfiguration(COPY, original);

        try
        {
            Components.run(() -> session().saveWithoutReconciling());

            Map<String, String> before = setupFiles();

            saveInTheWindow(66);

            assertEquals(setupFiles(), before, "a setup that stores no speed was rewritten");

            // Stores this speed already
            store(record().put("speed", 40));

            saveInTheWindow(41);

            assertEquals(((JSONObject) Components.onTheEventThread(() -> session().stations().getPointProperty(platform(), "loc"))).optInt("speed"),
                41, "a different speed was not stored");
            assertFalse(Components.onTheEventThread(() -> session().stations().updateStoredRecord(TRAIN, "speed", 41)), "the same speed counted as a change");
        }
        finally
        {
            deleteTheCopy();
        }
    }

    /**
     * A saved 0 removes the stored speed and a load then gives the layout's default speed, which is what a train with no
     * speed has always been given on a load.
     *
     * MUTATION: write the speed 0 into the stored record instead of removing it, and this fails.
     */
    @Test
    public void testASavedZeroLoadsTheDefaultSpeed() throws Exception
    {
        final String configuration = ui.getActiveDiagramConfiguration();

        store(record().put("speed", 20));

        saveInTheWindow(0);

        assertTrue(Components.onTheEventThread(() -> !((JSONObject) session().stations().getPointProperty(platform(), "loc")).has("speed")),
            "a saved 0 left a speed in the setup");

        reloadWithoutFolding(configuration);

        assertEquals(train.getPreferredSpeed(), model.getAutoLayout().getDefaultLocSpeed(), "a saved 0 did not load the default speed");
    }

    // A preset saved with the layout editor open is the train's, not the editor's work (FR-048)

    /** An editor a failed claim left open would answer the next claim's opening. */
    @AfterMethod(alwaysRun = true)
    public void closeTheEditors() throws Exception
    {
        EditorWindow.closeAll();
    }

    /**
     * Saved with Save Current Speed as Preset or in the Locomotive Settings window, with the editor open in Autonomy
     * Setup or the track diagram: Cancel asks nothing, and the copy configuration loads the saved speed.
     *
     * MUTATION: leave `openEditor.autonomyRecordUpdated` out of `TrainControlUI.recordInTheSetup`, and this fails.
     */
    @Test(timeOut = 300000)
    public void testCancelKeepsAPresetSavedWithTheEditorOpen() throws Exception
    {
        int speed = 40;

        for (boolean inTheWindow : new boolean[] { false, true })
        {
            for (boolean autonomy : new boolean[] { true, false })
            {
                final int saved = ++speed;
                final String how = (inTheWindow ? "the Locomotive Settings window's Save" : "Save Current Speed as Preset")
                    + (autonomy ? " in Autonomy Setup" : " in the track diagram");

                oldSetupAndACopy();

                LayoutEditor editor = openEditor(autonomy);

                if (inTheWindow) saveInTheWindow(saved);
                else keySave(saved);

                assertTrue(Components.waitFor(() -> storedIn(COPY) == saved, 3000), "precondition: " + how
                    + " did not write the copy configuration");

                List<String> asked = cancel(editor);

                try
                {
                    assertTrue(asked.isEmpty(), how + ": Cancel asked about the preset alone: " + asked);
                    assertEquals(storedOnDisk(COPY), saved, how + ": Cancel put the old speed back in the copy on disk");

                    assertEquals(loaded(COPY), saved, how + ": the copy configuration loaded the speed Cancel put back");
                }
                finally
                {
                    deleteTheCopy();
                }
            }
        }
    }

    /**
     * An edit made in the editor (a priority of 7) is still undone by Cancel, in memory and on disk, after a preset save
     * wrote the setup, while the saved speed stays.
     *
     * MUTATION: in `LayoutEditor.autonomyRecordUpdated`, take the Cancel snapshot again (`autonomyAsOpened =
     * snapshotSetup()`) instead of patching it, and this fails.
     */
    @Test(timeOut = 240000)
    public void testCancelStillUndoesAnEditAfterAPresetSave() throws Exception
    {
        final String original = ui.getActiveDiagramConfiguration();

        oldSetupAndACopy();

        LayoutEditor editor = openEditor(true);

        Components.run(() -> session().stations().setPointProperty(platform(), "priority", 7));

        keySave(45);

        List<String> asked = cancel(editor);

        try
        {
            assertTrue(!asked.isEmpty(), "Cancel did not ask about the edit");

            assertEquals(Components.onTheEventThread(() -> session().stations().getPointProperty(platform(), "priority")), null,
                "the edit outlived Cancel in memory");
            assertEquals(onDisk(original).opt("priority"), null, "the edit outlived Cancel on disk");

            assertEquals(storedOnDisk(COPY), 45, "Cancel put the old speed back with the edit");
        }
        finally
        {
            deleteTheCopy();
        }
    }

    /**
     * After an edit and a preset save in the track diagram, the editor's undo puts the edit's page back but keeps the
     * saved speed.
     *
     * MUTATION: leave the undo snapshots out of `LayoutEditor.autonomyRecordUpdated`, and this fails.
     */
    @Test(timeOut = 240000)
    public void testUndoKeepsAPresetSavedAfterTheEdit() throws Exception
    {
        oldSetupAndACopy();

        final LayoutEditor editor = openEditor(false);

        try
        {
            // Every edit's first step
            StationDoors.undoPoint(editor);

            keySave(47);

            Components.run(editor::undo);

            Components.settle();

            assertEquals(storedIn(COPY), 47, "the undo put the old speed back in the copy in memory");
            assertEquals(storedOnDisk(COPY), 47, "the undo put the old speed back in the copy on disk");
        }
        finally
        {
            cancel(editor);

            deleteTheCopy();
        }
    }

    /**
     * The pre-edit note a crash with the editor open leaves holds the saved speed, so the revert a restart makes keeps
     * it in every configuration.
     *
     * MUTATION: leave `updateRecordInTheUnfinishedEditNote` out of `TrainControlUI.recordInTheSetup`, and this fails.
     */
    @Test(timeOut = 240000)
    public void testTheCrashNoteKeepsAPresetSavedWithTheEditorOpen() throws Exception
    {
        oldSetupAndACopy();

        LayoutEditor editor = openEditor(true);

        try
        {
            keySave(49);

            assertTrue(session().getStore().editNote().hasUnfinishedEditNote(), "precondition: the open editor wrote no pre-edit note");

            // As at the next start, which reverts before any editor opens
            assertTrue(Components.onTheEventThread(() -> session().edits().revertUnfinishedEdit()), "the note was not reverted");

            assertEquals(storedOnDisk(COPY), 49, "the crash note's revert put the old speed back in the copy");
            assertEquals(loaded(COPY), 49, "the copy configuration loaded the speed the crash note put back");
        }
        finally
        {
            cancel(editor);

            deleteTheCopy();
        }
    }

    /** The live session: a load can replace the one the class started with. */
    private static AutonomySession session()
    {
        return ui.getAutonomySession();
    }

    /**
     * The old-format setup the editor claims start from, saved: speed 20 for the train, in the active configuration and
     * COPY.  The editor's door folds the active one down to the name, so COPY is where the stale speed is read.
     */
    private static void oldSetupAndACopy() throws Exception
    {
        final String original = ui.getActiveDiagramConfiguration();

        store(record().put("speed", 20));

        if (session().getStore().getConfiguration(COPY) != null) deleteTheCopy();

        session().getStore().configurationFiles().createConfiguration(COPY, original);

        Components.run(() -> session().saveWithoutReconciling());

        train.setPreferredSpeed(20);
    }

    private static void deleteTheCopy() throws Exception
    {
        session().getStore().configurationFiles().deleteConfiguration(COPY);
    }

    /** The speed a configuration stores in memory for the train on BottomMainB, or -1 for none. */
    private static int storedIn(String configuration)
    {
        return Components.onTheEventThread(() ->
        {
            JSONObject c = session().getStore().getConfiguration(configuration);
            JSONObject points = c == null ? null : c.optJSONObject("points");
            JSONObject p = points == null ? null : points.optJSONObject(platform().toString());
            JSONObject loc = p == null ? null : p.optJSONObject("loc");

            return loc == null ? -1 : loc.optInt("speed", -1);
        });
    }

    /** BottomMainB's point record in a configuration's file. */
    private static JSONObject onDisk(String configuration) throws Exception
    {
        final String square = platform().toString();

        for (Map.Entry<String, String> file : setupFiles().entrySet())
        {
            if (!file.getKey().contains(configuration)) continue;

            JSONObject points = new JSONObject(file.getValue()).optJSONObject("points");
            JSONObject point = points == null ? null : points.optJSONObject(square);

            if (point != null) return point;
        }

        throw new AssertionError("no file holds " + square + " for " + configuration);
    }

    private static int storedOnDisk(String configuration) throws Exception
    {
        JSONObject loc = onDisk(configuration).optJSONObject("loc");

        return loc == null ? -1 : loc.optInt("speed", -1);
    }

    /** The train's preset after a load of the configuration that does not fold, the active one loaded back after. */
    private static int loaded(String configuration) throws Exception
    {
        final String original = ui.getActiveDiagramConfiguration();

        reloadWithoutFolding(configuration);

        int preset = train.getPreferredSpeed();

        reloadWithoutFolding(original);

        return preset;
    }

    private static LayoutEditor openEditor(boolean autonomy) throws Exception
    {
        final String page = platform().getPage();

        Components.run(() -> ui.openLayoutEditor(page, autonomy, null));

        assertTrue(Components.waitFor(() ->
        {
            LayoutEditor shown = EditorWindow.editorOn(page);

            return shown != null && shown.isAutonomyMode() == autonomy;
        }, 20000), "the editor did not open");

        Components.settle();

        return EditorWindow.editorOn(page);
    }

    /** Presses the editor's Cancel, answering yes to any question, and says what was asked. */
    private static List<String> cancel(LayoutEditor editor) throws Exception
    {
        final List<String> asked = new ArrayList<>();

        if (!editor.isDisplayable()) return asked;

        final JButton button = EditorWindow.cancelButton(editor);

        try (Answering answering = Answering.start(message ->
        {
            asked.add(message);

            return Answering.press(Questions.YES);
        }))
        {
            SwingUtilities.invokeLater(button::doClick);

            assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 8000), "Cancel did not close the editor");
        }

        Components.settle();
        Components.settle();

        return asked;
    }

    /** Save Current Speed as Preset's own method, as the key menu and Alt+U call it. */
    private static void keySave(int speed) throws Exception
    {
        train.setSpeed(speed);

        ui.savePreferredSpeed(train);

        assertTrue(Components.waitFor(() -> train.getPreferredSpeed() == speed, 8000), "the preset was not saved");

        Components.settle();

        // The setup's copy is written on the event thread after the train's
        Components.waitFor(() -> storedIn(COPY) == speed, 3000);

        train.setSpeed(0);
    }

    private static void reloadWithoutFolding(String configuration) throws Exception
    {
        StandingTrain.reloadWithoutFolding(ui, configuration);
    }

    private static void reload(String configuration) throws Exception
    {
        answeringYes(() -> ui.getAutonomyViewerPanel().load(configuration, false, true));
    }

    private static void saveInTheWindow(int speed) throws Exception
    {
        // Something else to start from, so that the Save has a change to write
        train.setPreferredSpeed(speed == 1 ? 2 : 1);

        assertTrue(SettingsWindow.open(ui, train, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "the window did not open");
        assertNotNull(SettingsWindow.awaited());

        Components.run(() -> SettingsWindow.part("settings.speed", JSpinner.class).setValue(speed));

        SettingsWindow.press(SettingsWindow.save());

        assertTrue(Components.waitFor(() -> SettingsWindow.showing() == null, 8000), "Save did not close the window");
    }
}
