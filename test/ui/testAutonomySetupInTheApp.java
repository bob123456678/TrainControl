package ui;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.automationui.SetupGuards;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Narrowed;
import support.Reflect;

/**
 * `MarklinControlStation.getAutonomySetup()` with the window open (FR-327): the facade writes the window's own setup,
 * so the editor reads what a script wrote, and a save rebuilds the running railway with the new settings.  Writes wait
 * while the editor is on its way or a run holds the setup.  On the sandbox copy of test/test_layout.
 */
public class testAutonomySetupInTheApp
{
    private static support.SettingsFixture fixture;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        fixture = support.SettingsFixture.open();
        model = fixture.model;
        ui = fixture.ui;
        model.setNetworkCommState(false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (fixture != null) fixture.shutDown();
        }
        finally
        {
            if (fixture != null) fixture.closeSandbox();
        }
    }

    /**
     * A script's station row and globals are in the editor's session at once; after save the running railway is
     * rebuilt from the setup and carries them (the configuration path, D372 C).
     *
     * MUTATION: in `WindowSetupHost.saved`, skip the rebuild and the railway keeps its old settings.
     */
    @Test(timeOut = 120000)
    public void testASaveCarriesTheSettingsIntoTheRailway() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();

        setup.station("BottomMainC").setMaxTrainLength(30);
        setup.setDefaultLocSpeed(40);
        setup.setPrioritizeAfterMinutes(2);

        AutonomySession session = ui.getAutonomySession();

        assertEquals(session.fold().getGlobal("defaultLocSpeed"), "40", "the editor's session does not have the write");

        setup.save();
        Components.settle();

        Layout railway = model.getAutoLayout();

        assertEquals(railway.getDefaultLocSpeed(), 40, "the rebuilt railway does not carry the default speed");
        assertEquals(railway.getMaxLocInactiveSeconds(), 120, "the rebuilt railway does not carry the minutes");
        assertFalse(session.stations().pointNamesFor("BottomMainC").isEmpty(), "precondition: BottomMainC is a point");

        for (String copy : session.stations().pointNamesFor("BottomMainC"))
        {
            Point point = railway.getPoint(copy);

            assertNotNull(point, copy + " is not on the rebuilt railway");
            assertEquals(point.getMaxTrainLength(), Integer.valueOf(30), copy + " does not carry the maximum length");
        }

        assertEquals(model.getAutonomySetup().station("BottomMainC").getMaxTrainLength(), 30);
    }

    /**
     * Renaming the configuration the window runs through the setup leaves the window running it under the new name, as
     * the Autonomy tab's Rename does, so its next fold and save go to the renamed file.
     *
     * MUTATION: in `WindowSetupHost.configurationRenamed`, do nothing and the window keeps the old name.
     */
    @Test(timeOut = 120000)
    public void testARenameOfTheRunningConfigurationIsTheWindows() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();

        assertNotNull(running, "precondition: the window runs a configuration");
        setup.renameConfiguration(running, running + " by API");

        try
        {
            assertEquals(ui.getActiveDiagramConfiguration(), running + " by API", "the window kept the old name");
            assertEquals(setup.getActiveConfiguration(), running + " by API");
        }
        finally
        {
            setup.renameConfiguration(running + " by API", running);
        }
    }

    /**
     * After a rename through the setup, the Autonomy menu's Save As copies the configuration the window runs, under its
     * new name: the Autonomy tab, whose steps the menu's are, shows the configurations as they are after each step.
     *
     * MUTATION: in `WindowSetupHost.configurationsChanged`, do nothing and Save As copies a configuration
     * that is gone: an empty one.
     */
    @Test(timeOut = 120000)
    public void testTheMenusSaveAsCopiesTheRealConfigurationAfterARename() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();
        AutonomyConfigurationsPanel tab = ui.getAutonomyViewerPanel();
        String prompt = I18n.t("autosetup.ui.promptConfigurationName");

        assertNotNull(running, "precondition: the window runs a configuration");
        setup.renameConfiguration(running, running + " renamed");

        String copy = running + " menu copy";

        try (Answering answering = Answering.start(asked -> asked.equals(prompt) ? Answering.type(copy) : null))
        {
            SwingUtilities.invokeLater(tab::saveAs);
            assertTrue(answering.awaitAsked(1, 10000), "Save As asked for no name");
            Components.settle();

            AutonomySession session = ui.getAutonomySession();
            assertTrue(setup.getConfigurationNames().contains(copy), "Save As made no copy");
            assertEquals(Components.onTheEventThread(() -> session.getStore().getConfiguration(copy).length()),
                Components.onTheEventThread(() -> session.getStore().getConfiguration(running + " renamed").length()),
                "Save As did not copy the configuration the window runs");
        }
        finally
        {
            if (setup.getConfigurationNames().contains(copy)) setup.deleteConfiguration(copy);
            setup.renameConfiguration(running + " renamed", running);
        }
    }

    /**
     * A write waits while the track diagram's Station Settings is open, with the sentence a run is refused with there:
     * the window counts it a setup edit in progress, as it counts the editor.
     *
     * MUTATION: in `WindowSetupHost.whyAnEditHoldsTheSetup`, answer only for the editor and the write
     * goes through under the open window.
     */
    @Test(timeOut = 120000)
    public void testWritesWaitForTheDiagramsStationSettings() throws Exception
    {
        AutonomySetup.Station c = model.getAutonomySetup().station("BottomMainC");
        int was = c.getPriority();
        stationSettingsOpen();

        try
        {
            c.setPriority(was + 5);
            fail("a write went through under the open Station Settings");
        }
        catch (IllegalStateException e)
        {
            assertEquals(e.getMessage(), I18n.t("autosetup.ui.errorStationSettingsOpen"));
        }
        finally
        {
            closeStationSettings();
        }

        assertEquals(c.getPriority(), was, "a refused write was written");
    }

    /**
     * Save As in the app leaves the configuration the window runs in use, as the Autonomy tab's does: the copy waits to
     * be chosen.
     *
     * MUTATION: in `WindowSetupHost.runningConfiguration`, answer null and the copy takes its place.
     */
    @Test(timeOut = 120000)
    public void testASaveAsInTheAppKeepsTheRunningConfigurationInUse() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();

        assertNotNull(running, "precondition: the window runs a configuration");
        setup.saveConfigurationAs(running + " copy");

        try
        {
            assertTrue(setup.getConfigurationNames().contains(running + " copy"), "no copy was made");
            assertEquals(setup.getActiveConfiguration(), running, "the copy took the running configuration's place");
        }
        finally
        {
            setup.deleteConfiguration(running + " copy");
        }
    }

    private static final String TRAIN = "FR327 app train";

    /** Puts TRAIN on BottomMainC in the setup and on the railway; @return the placements to put back after */
    private static java.util.Map<TileKey, String> trainOnBottomMainC() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();
        java.util.Map<TileKey, String> before = session.trains().placementsAutonomyWillWrite();
        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 61);
        Components.onTheEventThread(() ->
        {
            for (TileKey tile : session.getStore().getNamedTiles())
                if ("BottomMainC".equals(session.getStore().getPointName(tile))) session.trains().placeLocomotive(tile, TRAIN);
            ui.rebuildRunningLayoutFromSetup(false, java.util.Collections.singleton(TRAIN));
            return null;
        });
        assertNotNull(standing(TRAIN), "precondition: the train stands on the railway");
        return before;
    }

    /** The railway's point the locomotive `name` stands on, or null. */
    private static Point standing(String name)
    {
        for (Point point : model.getAutoLayout().getPoints())
        {
            org.traincontrol.base.Locomotive on = point.getCurrentLocomotive();
            if (on != null && name.equals(on.getName())) return point;
        }
        return null;
    }

    /** The placements `before` back in the setup and on the railway, and TRAIN gone. */
    private static void putBack(java.util.Map<TileKey, String> before) throws Exception
    {
        AutonomySession session = ui.getAutonomySession();
        Components.onTheEventThread(() ->
        {
            for (java.util.Map.Entry<TileKey, String> now : session.trains().placementsAutonomyWillWrite().entrySet())
                if (TRAIN.equals(now.getValue())) session.trains().placeLocomotive(now.getKey(), null);
            for (java.util.Map.Entry<TileKey, String> was : before.entrySet())
                session.trains().placeLocomotive(was.getKey(), was.getValue());
            ui.rebuildRunningLayoutFromSetup(false, new java.util.HashSet<>(before.values()));
            return null;
        });
        model.deleteLoc(TRAIN);
    }

    /**
     * Clear Locomotives through the setup, then a save: the rebuilt railway has no train, as after the editor's Clear
     * Locomotives, rather than each put back where it stood.
     *
     * MUTATION: in `AutonomySetup.save`, skip `lifted.addAll(s.trains().takePlacementsEdited())` and the trains come back.
     */
    @Test(timeOut = 120000)
    public void testClearLocomotivesInTheAppLeavesTheRailwayWithoutTrains() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();

        try
        {
            AutonomySetup setup = model.getAutonomySetup();
            assertTrue(setup.clearEveryPlacement() >= 1);
            setup.save();
            Components.settle();

            for (Point point : model.getAutoLayout().getPoints())
                assertNull(point.getCurrentLocomotive(), point.getName() + " has its train back");
        }
        finally
        {
            putBack(before);
        }
    }

    /**
     * Save As in the app folds the railway into the configuration it runs first, as the tab's does: a train taken off
     * the railway is off the setup too.
     *
     * MUTATION: in `WindowSetupHost.captureRunningLayout`, do nothing and the setup still places it.
     */
    @Test(timeOut = 120000)
    public void testASaveAsInTheAppFoldsTheRailwayFirst() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();

        try
        {
            Components.onTheEventThread(() -> standing(TRAIN).setLocomotive(null));
            setup.saveConfigurationAs(running + " folded");
            assertFalse(ui.getAutonomySession().trains().placementsAutonomyWillWrite().containsValue(TRAIN),
                "the train taken off the railway is still placed in the setup");
        }
        finally
        {
            setup.deleteConfiguration(running + " folded");
            putBack(before);
        }
    }

    /**
     * A configuration step first saves the program's unsaved changes, as `save` does, so the fold of the railway the
     * step takes cannot undo them: a setting changed, then exported, chosen or imported over, reads as changed.
     *
     * MUTATION: in `AutonomySetup.saveFirst`, skip the save and the fold writes the old values back.
     */
    @Test(timeOut = 120000)
    public void testAConfigurationStepKeepsTheProgramsUnsavedChanges() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        String running = ui.getActiveDiagramConfiguration();
        int speed = setup.getDefaultLocSpeed();
        int priority = station.getPriority();
        java.io.File file = java.nio.file.Files.createTempFile("fr327", ".json").toFile();
        file.deleteOnExit();

        assertNotNull(running, "precondition: the window runs a configuration");

        try
        {
            setup.setDefaultLocSpeed(speed + 3);
            setup.exportConfiguration(running, file);
            assertEquals(setup.getDefaultLocSpeed(), speed + 3, "Export undid an unsaved speed");

            station.setPriority(priority + 5);
            setup.setActiveConfiguration(running);
            assertEquals(station.getPriority(), priority + 5, "Choose undid an unsaved priority");

            setup.setDefaultLocSpeed(speed + 4);
            setup.importConfiguration(running + " imported", file);
            assertEquals(setup.getDefaultLocSpeed(), speed + 4, "Import undid an unsaved speed");
        }
        finally
        {
            if (setup.getConfigurationNames().contains(running + " imported"))
                setup.deleteConfiguration(running + " imported");
            setup.setDefaultLocSpeed(speed);
            station.setPriority(priority);
            setup.save();
        }
    }

    /**
     * Clear Locomotives through the setup and no save, then Export and Save As: the trains stay off the setup and the
     * railway, as each step saves the clear first.
     *
     * MUTATION: in `AutonomySetup.saveFirst`, skip the save and the fold puts the trains back on the setup.
     */
    @Test(timeOut = 120000)
    public void testClearLocomotivesSurvivesAnExportAndASaveAs() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();
        AutonomySetup setup = model.getAutonomySetup();
        String copy = ui.getActiveDiagramConfiguration() + " cleared";
        java.io.File file = java.nio.file.Files.createTempFile("fr327", ".json").toFile();
        file.deleteOnExit();

        try
        {
            assertTrue(setup.clearEveryPlacement() >= 1, "precondition: trains placed");
            setup.exportConfiguration(ui.getActiveDiagramConfiguration(), file);
            assertEquals(setup.clearEveryPlacement(), 0, "Export put the cleared trains back on the setup");
            setup.saveConfigurationAs(copy);
            assertEquals(setup.clearEveryPlacement(), 0, "Save As put the cleared trains back on the setup");
            assertNull(standing(TRAIN), "the cleared train is back on the railway");
        }
        finally
        {
            if (setup.getConfigurationNames().contains(copy)) setup.deleteConfiguration(copy);
            putBack(before);
        }
    }

    /**
     * Clear Locomotives through the setup and no save, then a Rename of the configuration in use, or a Delete of
     * another: the cleared train stays off the railway, as each step saves the clear first.
     *
     * MUTATION: in `AutonomySetup`, call `saveFirst` from Save As, New, Choose and Import instead of `configure`, and
     * the Rename's or Delete's own save writes the clear without rebuilding the railway.
     */
    @Test(timeOut = 120000)
    public void testClearLocomotivesSurvivesARenameAndADelete() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();
        String renamed = running + " renamed";
        String copy = running + " deleted";

        for (boolean rename : new boolean[] {true, false})
        {
            java.util.Map<TileKey, String> before = trainOnBottomMainC();

            try
            {
                if (!rename) setup.saveConfigurationAs(copy);
                assertTrue(setup.clearEveryPlacement() >= 1, "precondition: trains placed");
                if (rename) setup.renameConfiguration(running, renamed);
                else setup.deleteConfiguration(copy);
                assertNull(standing(TRAIN), (rename ? "Rename" : "Delete") + " left the cleared train on the railway");
            }
            finally
            {
                if (setup.getConfigurationNames().contains(renamed)) setup.renameConfiguration(renamed, running);
                if (setup.getConfigurationNames().contains(copy)) setup.deleteConfiguration(copy);
                putBack(before);
            }
        }
    }

    /**
     * Unavailable while occupied set through the setup and not saved, then Export: the Export saves it first, so the
     * running railway holds the new rule.
     *
     * MUTATION: in `AutonomySetup.Station.setUnavailableWhileOccupied`, skip `s.touched()` and the railway lacks it.
     */
    @Test(timeOut = 120000)
    public void testUnavailableWhileOccupiedReachesTheRailwayAtAnExport() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        List<String> was = station.getUnavailableWhileOccupied();
        List<String> wanted = new java.util.ArrayList<>(was);
        wanted.add("BottomCrossover");
        java.io.File file = java.nio.file.Files.createTempFile("fr327", ".json").toFile();
        file.deleteOnExit();

        assertFalse(was.contains("BottomCrossover"), "precondition: not unavailable yet");

        try
        {
            setup.save();
            station.setUnavailableWhileOccupied(wanted);
            setup.exportConfiguration(ui.getActiveDiagramConfiguration(), file);
            Components.settle();

            int held = 0;
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (!point.getName().startsWith("BottomMainC (")) continue;
                for (Point blocker : point.getBlockedBy()) if ("BottomCrossover".equals(blocker.getName())) held++;
            }
            assertTrue(held > 0, "after the Export the railway's BottomMainC is not held by BottomCrossover");
        }
        finally
        {
            station.setUnavailableWhileOccupied(was);
            setup.save();
        }
    }

    /**
     * A read of a setting folds the railway's settings; with nothing changed on the railway the setup stays saved, so
     * a configuration step does not rebuild the railway.  A speed the Autonomy tab changed still makes the step save
     * and rebuild.
     *
     * MUTATION: in `RailwayFold.captureTheRailwaysSettings`, mark the setup unsaved with nothing changed, and the
     * Export after a read rebuilds the railway.
     */
    @Test(timeOut = 120000)
    public void testAReadAloneDoesNotMakeAStepRebuildTheRailway() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();
        String loaded = I18n.f("autosetup.ui.infoLoadedConfiguration", running);
        int speed = setup.getDefaultLocSpeed();
        java.io.File file = java.nio.file.Files.createTempFile("fr327", ".json").toFile();
        file.deleteOnExit();

        try
        {
            setup.save();
            Components.settle();
            setup.getDefaultLocSpeed();
            Object railway = model.getAutoLayoutIfLoaded();
            List<String> said = loggedByAnExport(running, file);
            assertFalse(said.contains(loaded), "an Export after a read loaded the configuration again: " + said);
            assertSame(model.getAutoLayoutIfLoaded(), railway, "an Export after a read rebuilt the railway");

            int moved = speed == 55 ? 66 : 55;
            builtThenSlid(moved);
            assertEquals(setup.getDefaultLocSpeed(), moved, "precondition: the read sees the tab's speed");
            said = loggedByAnExport(running, file);
            assertTrue(said.contains(loaded), "an Export after the tab's change did not save and rebuild: " + said);
        }
        finally
        {
            setup.setDefaultLocSpeed(speed);
            setup.save();
        }
    }

    /**
     * A program's speed, priority and Clear Locomotives, not saved, then the user opens the autonomy editor and closes
     * it: the setup still has them, and the program's own save builds them into the railway, rather than the editor's
     * fold of the railway putting the old ones back.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, skip the program's save and the fold writes the old values.
     */
    @Test(timeOut = 180000)
    public void testOpeningTheEditorKeepsTheProgramsUnsavedChanges() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        int speed = setup.getDefaultLocSpeed();
        int priority = station.getPriority();

        try
        {
            setup.save();
            setup.setDefaultLocSpeed(speed + 5);
            station.setPriority(priority + 6);
            assertTrue(setup.clearEveryPlacement() >= 1, "precondition: trains placed");
            support.EditorWindow.closeAnsweringYes(ui, openTheEditor());
            assertEquals(setup.getDefaultLocSpeed(), speed + 5, "opening the editor undid an unsaved speed");
            assertEquals(station.getPriority(), priority + 6, "opening the editor undid an unsaved priority");
            assertEquals(setup.clearEveryPlacement(), 0, "opening the editor put the cleared trains back on the setup");

            setup.save();
            Components.settle();
            Layout railway = model.getAutoLayout();
            assertEquals(railway.getDefaultLocSpeed(), speed + 5, "the program's save built the old speed");
            for (String copy : ui.getAutonomySession().stations().pointNamesFor("BottomMainC"))
                assertEquals(railway.getPoint(copy).getPriority(), priority + 6, copy + " has the old priority");
            assertNull(standing(TRAIN), "the program's save put the cleared train back on the railway");
        }
        finally
        {
            setup.setDefaultLocSpeed(speed);
            station.setPriority(priority);
            setup.save();
            putBack(before);
        }
    }

    /** The autonomy editor, opened on BottomMainC's page as Autonomy > Edit Autonomy opens it. */
    private static java.awt.Window openTheEditor() throws Exception
    {
        String page = null;
        AutonomySession session = ui.getAutonomySession();
        for (TileKey tile : session.getStore().getNamedTiles())
            if ("BottomMainC".equals(session.getStore().getPointName(tile))) page = tile.getPage();
        String onPage = page;
        SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(onPage));

        assertTrue(Components.waitFor(() -> editorShowing() != null, 60000), "the autonomy editor did not open on " + page);
        Components.settle();
        return editorShowing();
    }

    private static java.awt.Window editorShowing()
    {
        for (java.awt.Window window : java.awt.Window.getWindows())
            if (window.isShowing() && "LayoutEditor".equals(window.getClass().getSimpleName())) return window;
        return null;
    }

    /**
     * The `Autonomy` tab's Export keeps a program's unsaved priority, and the fold every window door takes first saves
     * and builds its unsaved speed.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, skip the program's save and the fold writes the old values.
     */
    @Test(timeOut = 120000)
    public void testTheWindowsFoldSavesTheProgramsUnsavedChangesFirst() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        int speed = setup.getDefaultLocSpeed();
        int priority = station.getPriority();
        java.io.File file = new java.io.File(System.getProperty("java.io.tmpdir"), "d430-" + System.nanoTime() + ".json");
        file.deleteOnExit();

        try
        {
            station.setPriority(priority + 4);
            exportOnTheTab(file);
            assertEquals(station.getPriority(), priority + 4, "the tab's Export undid an unsaved priority");

            setup.setDefaultLocSpeed(speed + 3);
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            assertEquals(setup.getDefaultLocSpeed(), speed + 3, "the fold undid an unsaved speed");
            assertEquals(model.getAutoLayout().getDefaultLocSpeed(), speed + 3, "the fold did not build the speed first");
        }
        finally
        {
            setup.setDefaultLocSpeed(speed);
            station.setPriority(priority);
            setup.save();
        }
    }

    /**
     * A program's priority, saved by its Is Active (which builds nothing), then a Rename, which saves at once: the
     * window's fold keeps the priority rather than writing the railway's over it.
     *
     * MUTATION: in `AutonomySetup.answer`, set `s.programWrote = s.isDirty()`, and in `saveFirst` ask `isDirty` alone,
     * and the fold undoes the priority.
     */
    @Test(timeOut = 120000)
    public void testTheFoldKeepsAPriorityADoorSavedAfterARename() throws Exception
    {
        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 61);
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        int priority = station.getPriority();
        String running = ui.getActiveDiagramConfiguration();

        try
        {
            station.setPriority(priority + 4);
            setup.setLocomotiveActive(TRAIN, false);
            assertFalse(ui.getAutonomySession().isDirty(), "precondition: Is Active saved the setup, the priority with it");
            setup.renameConfiguration(running, running + " fix317b");

            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            Components.settle();
            assertEquals(station.getPriority(), priority + 4, "the fold undid a priority the program wrote");
        }
        finally
        {
            setup.renameConfiguration(running + " fix317b", running);
            setup.setLocomotiveActive(TRAIN, true);
            station.setPriority(priority);
            setup.save();
            model.deleteLoc(TRAIN);
        }
    }

    /**
     * While a run holds the setup, the program's save is refused, so the window's fold takes only what the railway owns
     * and keeps the unsaved speed rather than writing the railway's over it; once the run is over, the program's save
     * builds it.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, leave out `setupNewerThanTheRailway(true)` on a refused
     * save and the whole fold writes the railway's speed back.
     */
    @Test(timeOut = 120000)
    public void testARunLeavesTheProgramsUnsavedChangesWaiting() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        int speed = setup.getDefaultLocSpeed();

        try
        {
            setup.setDefaultLocSpeed(speed + 2);
            flag("stagingFlowActive", true);
            try
            {
                SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            }
            finally
            {
                flag("stagingFlowActive", false);
            }
            assertEquals(setup.getDefaultLocSpeed(), speed + 2, "a fold during a run undid an unsaved speed");

            setup.save();
            Components.settle();
            assertEquals(model.getAutoLayout().getDefaultLocSpeed(), speed + 2, "the program's save built the old speed");
        }
        finally
        {
            setup.setDefaultLocSpeed(speed);
            setup.save();
        }
    }

    /**
     * With no program write waiting, the window's fold is as before: nothing saved first, so the railway is not rebuilt,
     * after the program's save and a read, nor after a write a configuration step saved at once.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, save first whether or not a program wrote.
     */
    @Test(timeOut = 120000)
    public void testAFoldWithNoProgramWriteWaitingDoesNotRebuild() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        int priority = station.getPriority();
        java.io.File file = java.nio.file.Files.createTempFile("d430", ".json").toFile();
        file.deleteOnExit();

        try
        {
            setup.save();
            Components.settle();
            setup.getDefaultLocSpeed();
            Object railway = model.getAutoLayoutIfLoaded();
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            assertSame(model.getAutoLayoutIfLoaded(), railway, "a fold after a save and a read rebuilt the railway");

            station.setPriority(priority + 1);
            setup.exportConfiguration(ui.getActiveDiagramConfiguration(), file);
            Components.settle();
            railway = model.getAutoLayoutIfLoaded();
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            assertSame(model.getAutoLayoutIfLoaded(), railway, "a fold after an Export rebuilt the railway");
        }
        finally
        {
            station.setPriority(priority);
            setup.save();
        }
    }

    /**
     * A program's unsaved speed that the editor's rebuild built is no longer held: with a run holding the setup, the
     * window's fold does not say the setup waits, and once free, it does not save and rebuild again.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.loadPrepared`, drop `programsWritesBuilt()`, and the held fold says
     * the setup waits.
     */
    @Test(timeOut = 120000)
    public void testAFoldAfterTheEditorsRebuildDoesNotSaveAgain() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        int speed = setup.getDefaultLocSpeed();

        try
        {
            setup.setDefaultLocSpeed(speed + 2);
            SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true, null));
            Components.settle();
            assertEquals(model.getAutoLayout().getDefaultLocSpeed(), speed + 2,
                "precondition: the editor's rebuild did not build the speed");

            flag("stagingFlowActive", true);
            try
            {
                SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            }
            finally
            {
                flag("stagingFlowActive", false);
            }
            assertFalse(ui.isSetupNewerThanTheRunningLayout(), "a fold held by a run says a setup already built waits");

            Object railway = model.getAutoLayoutIfLoaded();
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            assertSame(model.getAutoLayoutIfLoaded(), railway, "a fold after the editor's rebuild saved and rebuilt");
        }
        finally
        {
            ui.setupNewerThanTheRailway(false);
            setup.setDefaultLocSpeed(speed);
            setup.save();
        }
    }

    /**
     * Unload during a run, with a program's speed not saved: the program's save is refused, yet the fold still writes
     * where the run left the train, and the speed with it.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, return the refused save's exception instead of folding.
     */
    @Test(timeOut = 180000)
    public void testUnloadDuringARunKeepsWhereTheTrainsStandAndTheProgramsChanges() throws Exception
    {
        String running = ui.getActiveDiagramConfiguration();
        java.util.Map<TileKey, String> before = trainOnBottomMainC();
        AutonomySetup setup = model.getAutonomySetup();
        int speed = setup.getDefaultLocSpeed();

        try
        {
            String to = movedByARun();
            setup.setDefaultLocSpeed(speed + 7);
            flag("stagingFlowActive", true);
            try (Answering answering = Answering.start(message -> Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]))))
            {
                SwingUtilities.invokeLater(() -> ui.autonomyLifecycle().unloadAutonomy());
                assertTrue(support.Settle.until(() -> ui.getActiveDiagramConfiguration() == null, 30000),
                    "Unload did not go ahead: " + answering.asked());
                Components.settle();
            }
            finally
            {
                flag("stagingFlowActive", false);
            }
            assertPlacedOn(to, "after Unload during a run");
            assertEquals(setup.getDefaultLocSpeed(), speed + 7, "Unload lost the program's unsaved speed");
        }
        finally
        {
            if (ui.getActiveDiagramConfiguration() == null)
            {
                SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(running, false));
                assertTrue(support.Settle.until(() -> running.equals(ui.getActiveDiagramConfiguration()), 30000));
                Components.settle();
            }
            setup.setDefaultLocSpeed(speed);
            setup.save();
            putBack(before);
        }
    }

    /**
     * The editor opened while Station Settings is open and a program's speed is not saved: it shows the train where it
     * stands, closing it untouched asks nothing, nothing is logged about the refused save, and the program's save
     * then builds the speed.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, return the refused save's exception instead of folding.
     */
    @Test(timeOut = 180000)
    public void testTheEditorOpenedOverStationSettingsShowsWhereTheTrainsStand() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();
        AutonomySetup setup = model.getAutonomySetup();
        int speed = setup.getDefaultLocSpeed();
        List<String> said = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.logging.Handler tap = support.LogTap.messagesInto(said);
        java.util.logging.Logger at = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        try
        {
            String to = movedByARun();
            setup.setDefaultLocSpeed(speed + 5);
            stationSettingsOpen();
            at.addHandler(tap);
            java.awt.Window editor = openTheEditor();
            assertPlacedOn(to, "the editor opened over Station Settings");
            assertEquals(support.EditorWindow.closeAnsweringYes(ui, editor), 0, "closing the untouched editor asked to throw away changes");
            for (String line : new java.util.ArrayList<>(said))
                assertFalse(line.contains(I18n.t("autosetup.ui.errorStationSettingsOpen")), "the fold logged the refusal: " + line);

            setup.save();
            Components.settle();
            assertEquals(model.getAutoLayout().getDefaultLocSpeed(), speed + 5, "the program's save built the old speed");
        }
        finally
        {
            at.removeHandler(tap);
            closeStationSettings();
            setup.setDefaultLocSpeed(speed);
            setup.save();
            putBack(before);
        }
    }

    /**
     * The `Autonomy` tab's Export, then a backup's fold, while Station Settings is open and a program's speed is not
     * saved: the file places the train where it stands, the speed stays, and the backup names nothing it could not save.
     *
     * MUTATION: in `RunningLayoutSync.captureRunningLayout`, return the refused save's exception instead of folding.
     */
    @Test(timeOut = 180000)
    public void testTheTabsExportAndABackupOverStationSettingsKeepWhereTheTrainsStand() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();
        AutonomySetup setup = model.getAutonomySetup();
        int speed = setup.getDefaultLocSpeed();
        java.io.File file = new java.io.File(System.getProperty("java.io.tmpdir"), "d430-" + System.nanoTime() + ".json");
        file.deleteOnExit();

        try
        {
            String to = movedByARun();
            setup.setDefaultLocSpeed(speed + 9);
            stationSettingsOpen();
            exportOnTheTab(file);
            TileKey placed = assertPlacedOn(to, "after the tab's Export over Station Settings");
            org.json.JSONObject points = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8)).getJSONObject("configuration").getJSONObject("points");
            assertTrue(String.valueOf(points.optJSONObject(placed.toString())).contains(TRAIN), "the exported file has the train elsewhere");
            assertEquals(setup.getDefaultLocSpeed(), speed + 9, "the tab's Export undid an unsaved speed");
            assertNull(Components.onTheEventThread(() -> org.traincontrol.gui.app.BackupAction.foldTheStoppedRun(ui)),
                "the backup's fold named a part it could not save");
        }
        finally
        {
            closeStationSettings();
            setup.setDefaultLocSpeed(speed);
            setup.save();
            putBack(before);
        }
    }

    /**
     * A program's Clear Locomotives, not saved, survives a fold whose save is refused: the train standing on the
     * railway is not put back on the setup, and the program's save then takes it off the railway.
     *
     * MUTATION: in `RailwayFold.capture`, drop the `lifted` check and the fold places the cleared train again.
     */
    @Test(timeOut = 120000)
    public void testAPendingClearSurvivesARefusedFold() throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();

        try
        {
            AutonomySetup setup = savedThenCleared();
            stationSettingsOpen();
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            closeStationSettings();
            assertEquals(setup.clearEveryPlacement(), 0, "the refused fold put the cleared trains back on the setup");

            setup.save();
            Components.settle();
            assertNull(standing(TRAIN), "the program's save left the cleared train on the railway");
        }
        finally
        {
            closeStationSettings();
            putBack(before);
        }
    }

    /**
     * A program's Clear Locomotives, not saved, while the setup waits for a load (a fold's save refused), then the
     * configuration running picked again: the reload carries the trains across, and the next fold still saves the clear
     * rather than writing them back on the setup.
     *
     * MUTATION: in `AutonomySession.programsWritesBuilt`, lower the flag whatever `placementsStillLifted()` holds.
     */
    @Test(timeOut = 120000)
    public void testACarriedReloadKeepsAProgramsClearedTrains() throws Exception
    {
        aProgramsClearOutlives("the carried reload", () ->
        {
            stationSettingsOpen();
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            closeStationSettings();
            assertTrue(ui.isSetupNewerThanTheRunningLayout(), "precondition: the setup waits for a load");
            return reloadTheRunningConfiguration();
        });
    }

    /**
     * The same Clear Locomotives, then a setup change from the diagram's autonomy menus, whose coalesced rebuild puts
     * the trains back where they stood: the next fold still saves the clear.
     *
     * MUTATION: in `AutonomySession.programsWritesBuilt`, lower the flag whatever `placementsStillLifted()` holds.
     */
    @Test(timeOut = 120000)
    public void testTheMenusRebuildKeepsAProgramsClearedTrains() throws Exception
    {
        aProgramsClearOutlives("the menus' rebuild", () ->
        {
            AutonomyEditorPanel menus = Components.onTheEventThread(() -> (AutonomyEditorPanel) Reflect.method(
                org.traincontrol.gui.autonomyeditor.LiveSetupMenus.class, "liveSetupPanel").invoke(
                Reflect.get(TrainControlUI.class, ui, "liveSetupMenus")));
            assertNotNull(menus, "precondition: the diagram has its autonomy menus");
            Components.onTheEventThread(() -> Reflect.method(AutonomyEditorPanel.class, "rebuildRunningLayoutSoon").invoke(menus));
            Components.settle();
            assertNotNull(standing(TRAIN), "precondition: the rebuild put the train back on the railway");
            return null;
        });
    }

    /** The setup saved, then a program's Clear Locomotives; @return the setup */
    private static AutonomySetup savedThenCleared() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        setup.save();
        Components.settle();
        assertTrue(setup.clearEveryPlacement() >= 1, "precondition: trains placed");
        return setup;
    }

    /** TRAIN placed and saved, a program's Clear Locomotives, then `door` and a fold: the setup and railway stay clear. */
    private static void aProgramsClearOutlives(String door, Callable<?> then) throws Exception
    {
        java.util.Map<TileKey, String> before = trainOnBottomMainC();

        try
        {
            AutonomySetup setup = savedThenCleared();
            then.call();
            SwingUtilities.invokeAndWait(ui::captureRunningLayout);
            Components.settle();
            assertEquals(setup.clearEveryPlacement(), 0, "the fold after " + door + " put the cleared trains back on the setup");
            assertNull(standing(TRAIN), "the fold after " + door + " left the cleared train on the railway");
        }
        finally
        {
            closeStationSettings();
            ui.setupNewerThanTheRailway(false);
            putBack(before);
        }
    }

    /**
     * A program's priority, not saved, then the configuration running picked again as the Autonomy menu, the banner and
     * the tab pick it: the reload saves and builds the priority rather than its fold writing the railway's back, and
     * the write is no longer held.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.loadPrepared`, fold with `session().captureFromLayout` as before rather
     * than through `captureRunningLayout(true)`.
     */
    @Test(timeOut = 120000)
    public void testReloadingTheRunningConfigurationKeepsAProgramsUnsavedPriority() throws Exception
    {
        aProgramsPriorityOutlives("the reload", () -> null, testAutonomySetupInTheApp::reloadTheRunningConfiguration);
        assertFalse(ui.getAutonomySession().holdsAProgramsWrites(), "the reload built the write and still holds it");
    }

    /**
     * A program's priority saved by its Is Active, which builds nothing, then the configuration running picked again:
     * the reload keeps the priority on disk and builds it, rather than its fold putting the railway's back.
     *
     * MUTATION: in `RunningLayoutSync.saveTheProgramsWritesFirst`, ask `isDirty()` rather than `holdsAProgramsWrites()`.
     */
    @Test(timeOut = 120000)
    public void testReloadingTheRunningConfigurationKeepsAPriorityIsActiveSaved() throws Exception
    {
        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 61);

        try
        {
            aProgramsPriorityOutlives("the reload", () ->
            {
                model.getAutonomySetup().setLocomotiveActive(TRAIN, false);
                assertFalse(ui.getAutonomySession().isDirty(), "precondition: Is Active saved the setup, the priority with it");
                return null;
            }, testAutonomySetupInTheApp::reloadTheRunningConfiguration);
        }
        finally
        {
            model.getAutonomySetup().setLocomotiveActive(TRAIN, true);
            model.getAutonomySetup().save();
            model.deleteLoc(TRAIN);
        }
    }

    /**
     * The same reload with Station Settings open, which refuses the program's save: the fold takes only what the railway
     * owns, the reload builds the priority, and the setup is not then said to wait.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.loadPrepared`, leave out lowering `setupNewerThanTheRailway` once built.
     */
    @Test(timeOut = 120000)
    public void testAReloadWhoseSaveIsRefusedKeepsAProgramsUnsavedPriority() throws Exception
    {
        try
        {
            aProgramsPriorityOutlives("a reload whose save was refused", () ->
            {
                stationSettingsOpen();
                return null;
            }, () ->
            {
                reloadTheRunningConfiguration();
                closeStationSettings();
                assertFalse(ui.isSetupNewerThanTheRunningLayout(), "the reload built the setup and still says it waits");
                return null;
            });
        }
        finally
        {
            closeStationSettings();
            ui.setupNewerThanTheRailway(false);
        }
    }

    /**
     * The control: a priority the program saved and built survives the same reload, before and after the fix.
     *
     * MUTATION: in `RailwayFold.capture`, write each point's priority as the default.
     */
    @Test(timeOut = 120000)
    public void testReloadingTheRunningConfigurationKeepsABuiltPriority() throws Exception
    {
        aProgramsPriorityOutlives("the reload of a built priority", () ->
        {
            model.getAutonomySetup().save();
            Components.settle();
            return null;
        }, testAutonomySetupInTheApp::reloadTheRunningConfiguration);
    }

    /**
     * A program's priority, not saved, then an old autonomy.json imported through the tab's Import into the
     * configuration running: the import's fold saves and builds the priority first rather than writing the railway's
     * over it, and the reload after the import keeps it.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.importLegacyGraph`, leave out `saveTheProgramsWritesFirst()`.
     */
    @Test(timeOut = 180000)
    public void testAnOldFileImportedIntoTheRunningConfigurationKeepsAProgramsUnsavedPriority() throws Exception
    {
        String running = ui.getActiveDiagramConfiguration();
        java.io.File old = new java.io.File("test/autonomy_formats/autonomy-2.7.4c.json");
        assertTrue(old.isFile(), "precondition: the 2.7.4c file is not in test/autonomy_formats");

        // The name typed is the configuration running; Yes to filling its gaps, OK to what it says after
        aProgramsPriorityOutlives("the import into the configuration running", () -> null, () ->
        {
            try (Answering answering = Answering.start(message -> message.equals(I18n.t("autosetup.ui.promptImportName"))
                ? Answering.type(running) : Answering.pressAt(0)).choosing(old))
            {
                SwingUtilities.invokeLater(() -> ui.getAutonomyViewerPanel().importConfiguration());
                assertTrue(Components.waitFor(() -> answering.asked().size() >= 3 && java.util.Arrays.stream(
                    java.awt.Window.getWindows()).noneMatch(window -> window instanceof javax.swing.JDialog
                    && window.isShowing()), 60000), "the import did not finish: " + answering.asked());
            }
            Components.settle();
            return null;
        });
    }

    /**
     * A program's priority, not saved, then the window's save on the way out: the priority is saved and built first
     * rather than the exit's fold writing the railway's over it.
     *
     * MUTATION: in `TrainControlUI.saveState`, fold with `captureFromLayout` without saving the program's writes first.
     */
    @Test(timeOut = 120000)
    public void testTheExitSaveKeepsAProgramsUnsavedPriority() throws Exception
    {
        // The window's state file the save writes, put back for the classes after this one
        support.SavedData found = support.SavedData.take();

        try
        {
            aProgramsPriorityOutlives("the exit's fold", () -> null, () ->
            {
                SwingUtilities.invokeAndWait(() -> Reflect.<String>call(TrainControlUI.class, ui, "saveState", false));
                Components.settle();
                return null;
            });
        }
        finally
        {
            found.putBack();
        }
    }

    /**
     * A program's priority, not saved, a page the setup knows not loaded and a train placed the database does not hold,
     * then the window's save on the way out: the rebuild's load logs what it would have shown rather than putting up a
     * dialog while TrainControl closes.  The program's own save logs the page once, the rebuild's save a second time.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.save`, show the report whatever `savingOnTheWayOut` says (or in
     * `adviseOfLocomotivesLeftOut`, show the dialog whatever it says).
     */
    @Test(timeOut = 120000)
    public void testTheExitSaveLogsTheReportRatherThanShowingIt() throws Exception
    {
        support.SavedData found = support.SavedData.take();
        AutonomySession session = ui.getAutonomySession();
        java.util.Map<TileKey, String> before = session.trains().placementsAutonomyWillWrite();
        String gone = "FIX317E not in the database";
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        int priority = station.getPriority();
        @SuppressWarnings("unchecked")
        java.util.Map<String, String> written = (java.util.Map<String, String>) Reflect.get(
            org.traincontrol.automationui.AutonomyCompanionStore.class, session.getStore(), "pageNamesWhenWritten");
        List<String> said = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.logging.Handler tap = support.LogTap.messagesInto(said);
        java.util.logging.Logger at = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            setup.save();
            Components.settle();
            Components.onTheEventThread(() ->
            {
                session.trains().placeLocomotive(support.StandingTrain.squareNamed(session, "BottomMainC"), gone);
                session.saveWithoutReconciling();
                return null;
            });
            written.put("FIX317E", "fix317e page not downloaded");
            station.setPriority(priority + 6);
            at.addHandler(tap);
            SwingUtilities.invokeAndWait(() -> Reflect.<String>call(TrainControlUI.class, ui, "saveState", false));
            Components.settle();
            at.removeHandler(tap);

            assertTrue(answering.asked().isEmpty(), "the exit's save put up a dialog: " + answering.asked());
            assertTrue(said.stream().filter(line -> line.contains("fix317e page not downloaded")).count() >= 2,
                "the exit's rebuild did not log what it would have shown: " + said);
            assertTrue(said.stream().anyMatch(line -> line.contains(gone)), "the exit's load did not log the train it left out: " + said);
            assertBuilt(priority + 6);
        }
        finally
        {
            at.removeHandler(tap);
            written.remove("FIX317E");
            station.setPriority(priority);
            setup.save();
            putBack(before);
            found.putBack();
        }
    }

    /**
     * BottomMainC's priority raised by 6 from a built setup, then `write` and `door`: asserts the setup and the railway
     * keep it, and puts the priority back.
     */
    private static void aProgramsPriorityOutlives(String door, Callable<?> write, Callable<?> then) throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station station = setup.station("BottomMainC");
        int priority = station.getPriority();

        try
        {
            setup.save();
            Components.settle();
            station.setPriority(priority + 6);
            write.call();
            then.call();
            assertEquals(station.getPriority(), priority + 6, door + " undid a program's priority");
            assertBuilt(priority + 6);
        }
        finally
        {
            station.setPriority(priority);
            setup.save();
        }
    }

    /** The configuration running, picked again through `loadByRequest`, as the Autonomy menu, banner and tab pick it. */
    private static Void reloadTheRunningConfiguration() throws Exception
    {
        Object railway = model.getAutoLayoutIfLoaded();
        String running = ui.getActiveDiagramConfiguration();
        SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().loadByRequest(running));
        Components.settle();
        assertNotSame(model.getAutoLayoutIfLoaded(), railway, "precondition: the reload did not replace the railway");
        return null;
    }

    /** Asserts each of BottomMainC's points on the railway has `priority`. */
    private static void assertBuilt(int priority)
    {
        for (String copy : ui.getAutonomySession().stations().pointNamesFor("BottomMainC"))
            assertEquals(model.getAutoLayout().getPoint(copy).getPriority(), priority, copy + " was not built with it");
    }

    /** The `Autonomy` tab's Export of the configuration it shows, its file chooser answered with `file`. */
    private static void exportOnTheTab(java.io.File file) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))).choosing(file))
        {
            SwingUtilities.invokeLater(() -> ui.getAutonomyViewerPanel().exportConfiguration());
            assertTrue(Components.waitFor(() -> file.length() > 0, 15000), "the tab's Export wrote nothing");
        }
    }

    /** TRAIN, placed and saved, moved on the railway alone to a free station, as a run leaves it; @return that Point */
    private static String movedByARun() throws Exception
    {
        model.getAutonomySetup().save();
        Components.settle();
        Point to = null;
        for (Point point : model.getAutoLayout().getPoints())
            if (to == null && point.isDestination() && !point.isOccupied() && !point.getName().startsWith("BottomMainC")) to = point;
        assertNotNull(to, "precondition: a free station");
        Point target = to;
        Components.onTheEventThread(() ->
        {
            standing(TRAIN).setLocomotive(null);
            target.setLocomotive(model.getLocByName(TRAIN));
            return null;
        });
        Components.settle();
        return target.getName();
    }

    /** Asserts the setup places TRAIN on the square of the railway's Point `to`; @return that square */
    private static TileKey assertPlacedOn(String to, String when) throws Exception
    {
        TileKey placed = Components.onTheEventThread(() ->
        {
            for (java.util.Map.Entry<TileKey, String> at : ui.getAutonomySession().trains().placementsAutonomyWillWrite().entrySet())
                if (TRAIN.equals(at.getValue())) return at.getKey();
            return null;
        });
        String name = placed == null ? null : ui.getAutonomySession().getStore().getPointName(placed);
        assertTrue(name != null && ui.getAutonomySession().stations().pointNamesFor(name).contains(to),
            when + ": the setup places the train on " + name + ", where it stands is " + to);
        return placed;
    }

    /** The track diagram's Station Settings, opened on BottomMainC as its menu item opens it. */
    private static void stationSettingsOpen() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();
        TileKey tile = Components.onTheEventThread(() -> support.StandingTrain.squareNamed(session, "BottomMainC"));
        assertNotNull(Components.onTheEventThread(() -> ui.stationSettingsItem(tile)), "precondition: the diagram offers it");
        AutonomyEditorPanel menus = Reflect.liveSetupPanel(ui);
        Components.onTheEventThread(() -> menus.openStationSettings(tile));
        Components.settle();
        assertNotNull(menus.stationSettingsWindow(), "precondition: Station Settings is open");
    }

    private static void closeStationSettings() throws Exception
    {
        AutonomyEditorPanel menus = Reflect.liveSetupPanel(ui);
        Components.onTheEventThread(() ->
        {
            if (menus != null) menus.closeStationWindows();
            return null;
        });
        Components.settle();
    }

    /** What the station logs while the setup exports `name` to `file`, the window's work included. */
    private static List<String> loggedByAnExport(String name, java.io.File file) throws Exception
    {
        List<String> said = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.logging.Handler tap = support.LogTap.messagesInto(said);
        java.util.logging.Logger at = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());
        at.addHandler(tap);

        try
        {
            model.getAutonomySetup().exportConfiguration(name, file);
            Components.settle();
        }
        finally
        {
            at.removeHandler(tap);
        }

        return said;
    }

    /**
     * After a Save As through the setup the Autonomy tab lists the copy, so its Manage actions can point at it; after
     * a Delete of the one it points at, it points at one that exists.
     *
     * MUTATION: in `AutonomySetup.configure`, tell the window only after a rename and the tab cannot point at the copy.
     */
    @Test(timeOut = 120000)
    public void testTheTabListsACopySavedThroughTheSetup() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AutonomyConfigurationsPanel tab = ui.getAutonomyViewerPanel();
        String copy = ui.getActiveDiagramConfiguration() + " pointed";

        setup.saveConfigurationAs(copy);

        try
        {
            Components.onTheEventThread(() ->
            {
                tab.setSelectedConfiguration(copy);
                return null;
            });
            assertEquals(Components.onTheEventThread(tab::selected), copy, "the tab does not list the copy");
        }
        finally
        {
            setup.deleteConfiguration(copy);
        }

        String after = Components.onTheEventThread(tab::selected);
        assertTrue(setup.getConfigurationNames().contains(after), "the tab points at a deleted one: " + after);
    }

    /**
     * Choosing a configuration through the setup in the app loads it, as the Autonomy tab's choice does: the window
     * runs it.  Deleting the one the window runs then lets the window go, as the tab's Delete does.
     *
     * MUTATION: in `WindowSetupHost.load`, answer false and the window keeps running the old one.
     * MUTATION: in `WindowSetupHost.configurationDeleted`, do nothing and the window runs the deleted
     * one.
     */
    @Test(timeOut = 120000)
    public void testAChoiceInTheAppIsTheWindowsAndSoIsItsDelete() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        String running = ui.getActiveDiagramConfiguration();

        assertNotNull(running, "precondition: the window runs a configuration");
        setup.saveConfigurationAs(running + " chosen");

        try
        {
            setup.setActiveConfiguration(running + " chosen");
            assertEquals(ui.getActiveDiagramConfiguration(), running + " chosen", "the window does not run the choice");
            setup.deleteConfiguration(running + " chosen");
            assertNull(ui.getActiveDiagramConfiguration(), "the window runs a deleted configuration");
        }
        finally
        {
            boolean left = setup.getConfigurationNames().contains(running + " chosen");
            if (left) setup.deleteConfiguration(running + " chosen");
            setup.setActiveConfiguration(running);
        }

        assertEquals(ui.getActiveDiagramConfiguration(), running, "the window does not run the one chosen back");
    }

    /** A railway built from the setup, then the Autonomy tab's default speed slider moved to `percent` and let go. */
    private static void builtThenSlid(int percent) throws Exception
    {
        Object tab = Reflect.get(TrainControlUI.class, ui, "autonomySettingsTab");
        javax.swing.JSlider slider = (javax.swing.JSlider) Reflect.get(TrainControlUI.class, ui, "defaultLocSpeed");
        java.lang.reflect.Method release = Reflect.method(tab.getClass(), "defaultLocSpeedMouseReleased",
            java.awt.event.MouseEvent.class);

        Components.onTheEventThread(() ->
        {
            ui.rebuildRunningLayoutFromSetup();
            slider.setValue(percent);
            release.invoke(tab, (Object) null);
            return null;
        });

        assertEquals(model.getAutoLayout().getDefaultLocSpeed(), percent, "precondition: the tab wrote the railway");
    }

    /**
     * The user moves a global on the Autonomy tab; a script reads it, sets another from it and saves; the railway
     * keeps both.
     *
     * MUTATION: in `AutonomySetup.global`, skip `host.foldTheRailway()` and the script reads the setup's old speed.
     */
    @Test(timeOut = 120000)
    public void testATabChangeIsReadAndKeptThroughAScriptsSave() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        int moved = setup.getDefaultLocSpeed() == 55 ? 66 : 55;

        builtThenSlid(moved);

        int read = setup.getDefaultLocSpeed();
        assertEquals(read, moved, "the script read the setup's old speed, not the tab's");

        setup.setPrioritizeAfterMinutes(read / 11);
        setup.save();
        Components.settle();

        assertEquals(model.getAutoLayout().getDefaultLocSpeed(), moved, "the tab's speed was lost");
        assertEquals(model.getAutoLayout().getMaxLocInactiveSeconds(), moved / 11 * 60, "the script's minutes were lost");
    }

    /**
     * A script's write made after the user moved the same slider wins on save.
     *
     * MUTATION: in `AutonomySetup.putGlobal`, skip `host.foldTheRailway()` and the save folds the tab's older speed over
     * the script's.
     */
    @Test(timeOut = 120000)
    public void testAScriptsWriteOutlivesAnEarlierTabChange() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();

        builtThenSlid(model.getAutoLayout().getDefaultLocSpeed() == 60 ? 61 : 60);

        setup.setDefaultLocSpeed(45);
        setup.save();
        Components.settle();

        assertEquals(model.getAutoLayout().getDefaultLocSpeed(), 45, "the tab's older speed won over the script's");
    }

    /** Ends a wait that can never finish; no claim depends on it being short. */
    private static final int HANG_GUARD_SECONDS = 30;

    /**
     * The railway built from the setup, then `first` run while a path search holds its monitor; whether `then`, put on
     * the event thread after it, ran while the monitor was still held. The latch is the signal, not a clock.
     */
    private static boolean answeredWhileASearchHolds(Callable<?> first, Runnable then) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.rebuildRunningLayoutFromSetup();
            return null;
        });
        // The rebuild queues a repaint that reads the railway; let it finish before the monitor is held
        Components.settle();

        CountDownLatch ran = new CountDownLatch(1);
        return Components.withTheMonitorHeld(model.getAutoLayout(), () ->
        {
            first.call();
            SwingUtilities.invokeLater(() ->
            {
                then.run();
                ran.countDown();
            });
            return ran.await(HANG_GUARD_SECONDS, TimeUnit.SECONDS);
        });
    }

    /**
     * A script's read off the event thread, while a path search holds the railway, waits for it there: the window
     * stays free, and the read comes back with the railway's speed once the search lets go (OB-192).
     *
     * MUTATION: in `WindowSetupHost.foldTheRailway`, call `settingsAtRest` inside `withTheWindow`, on
     * the event thread, and the window waits for the search.
     */
    @Test(timeOut = 120000)
    public void testAScriptsReadWaitsForASearchOffTheEventThread() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AtomicInteger read = new AtomicInteger(-1);
        Thread script = new Thread(() -> read.set(setup.getDefaultLocSpeed()), "a script");

        assertTrue(answeredWhileASearchHolds(() ->
        {
            script.start();
            assertTrue(Components.waitFor(() -> script.getState() == Thread.State.BLOCKED
                || script.getState() == Thread.State.WAITING, HANG_GUARD_SECONDS * 1000),
                "precondition: the script's read waits");
            return null;
        }, () -> { }), "the event thread waited for the search's railway on a script's read");

        script.join(HANG_GUARD_SECONDS * 1000);
        assertEquals(read.get(), model.getAutoLayout().getDefaultLocSpeed(), "the script's read did not come back");
    }

    /**
     * A script's read on the event thread while autonomy is busy does not wait for the railway: it reads the saved
     * settings (OB-192).
     *
     * MUTATION: in `WindowSetupHost.foldTheRailway`, drop the busy event thread from the early return
     * and the read waits for the search.
     */
    @Test(timeOut = 120000)
    public void testAScriptsReadOnABusyEventThreadReadsTheSavedSettings() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        int saved = setup.getDefaultLocSpeed();
        AtomicInteger read = new AtomicInteger(-1);

        try
        {
            assertTrue(answeredWhileASearchHolds(() ->
            {
                flag("stagingFlowActive", true);
                return null;
            }, () -> read.set(setup.getDefaultLocSpeed())), "a script's read on the busy event thread waited");
        }
        finally
        {
            flag("stagingFlowActive", false);
        }

        assertEquals(read.get(), saved, "the read on the busy event thread is not the saved speed");
    }

    private static void flag(String name, boolean on) throws Exception
    {
        // The run's flags are held by its AutonomyRun, the editor's by the window
        Object holder = "stagingFlowActive".equals(name) ? Reflect.run(ui) : ui;
        Field field = holder.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.setBoolean(holder, on);
    }

    /**
     * `write` is refused while the editor is on its way, then while a run (Return Home planning here) holds the setup,
     * each with the window's own sentence; `unchanged` checks, by reading, that nothing was written.
     */
    private static void refusedWhileTheEditorOrARun(Runnable write, Runnable unchanged) throws Exception
    {
        String[] fields = {"editorOnItsWay", "stagingFlowActive"};
        String[] keys = {"autosetup.ui.menuEditorOpen", "ui.main.errorNoEditsWhileRunning"};

        for (int i = 0; i < fields.length; i++)
        {
            flag(fields[i], true);

            try
            {
                write.run();
                fail("a write went through while " + fields[i]);
            }
            catch (IllegalStateException e)
            {
                assertEquals(e.getMessage(), I18n.t(keys[i]));
            }
            finally
            {
                flag(fields[i], false);
            }

            unchanged.run();
        }
    }

    /**
     * A write waits while the editor is on its way, and while a run holds the setup; reading works in both.
     *
     * MUTATION: in `WindowSetupHost.running`, answer false with a window and the write during the run
     * goes through.
     */
    @Test(timeOut = 120000)
    public void testWritesWaitForTheEditorAndForARun() throws Exception
    {
        AutonomySetup.Station c = model.getAutonomySetup().station("BottomMainC");
        int was = c.getPriority();

        refusedWhileTheEditorOrARun(() -> c.setPriority(was + 5),
            () -> assertEquals(c.getPriority(), was, "reading works, and nothing was written"));
    }

    /**
     * Adding and removing a guard wait while the editor is on its way and while a run holds the setup, with the same
     * sentences.
     *
     * MUTATION: in `AutonomySetup.answer`, apply `write` to `session` instead of `editable()` and the guard is added
     * while the editor is on its way.
     */
    @Test(timeOut = 120000)
    public void testAGuardWaitsForTheEditorAndForARun() throws Exception
    {
        AutonomySetup.Station c = model.getAutonomySetup().station("BottomMainC");
        c.addExitGuard(1998);
        java.util.List<String> was = c.getExitGuards();

        try
        {
            refusedWhileTheEditorOrARun(() -> c.addExitGuard(1999),
                () -> assertEquals(c.getExitGuards(), was, "a guard was added"));
            refusedWhileTheEditorOrARun(() -> c.removeExitGuard(1998),
                () -> assertEquals(c.getExitGuards(), was, "a guard was removed"));
        }
        finally
        {
            c.removeExitGuard(1998);
        }
    }

    /**
     * A script's write from its own thread is made on the event thread, where the window reads the session: while the
     * event thread is busy the script waits and the session is unchanged; once it is free the write is there.  The
     * latch holds the event thread, not a clock.
     *
     * MUTATION: in `WindowSetupHost.write`, run `task.get()` with the window too and the write lands
     * while the event thread is busy.
     */
    @Test(timeOut = 120000)
    public void testAScriptsWriteIsMadeOnTheEventThread() throws Exception
    {
        AutonomySetup.Station c = model.getAutonomySetup().station("BottomMainC");
        int was = c.getPriority();

        withTheEventThreadHeld(() -> null, new Thread(() -> c.setPriority(was + 7), "a script"),
            () -> assertEquals(priorityInTheWindow("BottomMainC"), was, "the script wrote the session off the event thread while it was busy"));

        assertEquals(c.getPriority(), was + 7, "the script's write did not land once the event thread was free");
        c.setPriority(was);
    }

    /**
     * With the window open the station's setup is the window's own (FR-327): a program's write is in the session the
     * window shows.
     *
     * MUTATION: drop `TrainControlUI.autonomySetupWindow`, and the station reads a setup of its own from the folder.
     */
    @Test(timeOut = 120000)
    public void testTheStationsSetupIsTheWindowsOwn() throws Exception
    {
        AutonomySetup.Station c = model.getAutonomySetup().station("BottomMainC");
        int was = c.getPriority();

        try
        {
            c.setPriority(was + 3);

            assertEquals(priorityInTheWindow("BottomMainC"), was + 3, "the program's write is not in the window's session");
        }
        finally
        {
            c.setPriority(was);
        }
    }

    /** A station's priority in the window's session, read here, without waiting for a held event thread. */
    private static int priorityInTheWindow(String station)
    {
        AutonomySession session = ui.autonomySession();
        for (TileKey tile : session.getStore().getNamedTiles())
        {
            Object value = session.stations().getPointProperty(tile, "priority");
            if (station.equals(session.getStore().getPointName(tile))) return value instanceof Number ? ((Number) value).intValue() : 0;
        }
        throw new IllegalStateException("no square named " + station);
    }

    /**
     * A script's read from its own thread is made on the event thread as a write is, so an edit there cannot change
     * the squares it walks: while the event thread is busy the read waits; once it is free the read answers (FR-327).
     *
     * MUTATION: in `AutonomySetup.read`, apply `read` on the caller's thread and the read answers while the event
     * thread is busy.
     */
    @Test(timeOut = 120000)
    public void testAScriptsReadIsMadeOnTheEventThread() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        AtomicReference<List<String>> names = new AtomicReference<>();
        AtomicInteger priority = new AtomicInteger(-1);

        withTheEventThreadHeld(() -> null, new Thread(() ->
        {
            names.set(setup.getStationNames());
            priority.set(setup.station("BottomMainC").getPriority());
        }, "a script"), () -> assertNull(names.get(), "the script read the session off the event thread while it was busy"));

        assertTrue(names.get() != null && names.get().contains("BottomMainC"), "the script's read did not answer: " + names.get());
        assertEquals(priority.get(), priorityInTheWindow("BottomMainC"), "the script's station read is not the window's");
    }

    /**
     * Runs `first` on the event thread and holds it there; starts `script` and, once it waits or is done, runs
     * `check`; then lets the event thread go and waits for the script.
     */
    private static void withTheEventThreadHeld(Callable<?> first, Thread script, Runnable check) throws Exception
    {
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch letGo = new CountDownLatch(1);

        SwingUtilities.invokeLater(() ->
        {
            try
            {
                first.call();
                held.countDown();
                letGo.await(HANG_GUARD_SECONDS, TimeUnit.SECONDS);
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        });

        try
        {
            assertTrue(held.await(HANG_GUARD_SECONDS, TimeUnit.SECONDS), "precondition: the event thread is held");
            script.start();
            assertTrue(Components.waitFor(() -> script.getState() == Thread.State.WAITING
                || script.getState() == Thread.State.TERMINATED, HANG_GUARD_SECONDS * 1000),
                "precondition: the script's call waits or is done");
            check.run();
        }
        finally
        {
            letGo.countDown();
        }

        script.join(HANG_GUARD_SECONDS * 1000);
    }

    /**
     * A script's guard on a drawn signal's address is the one the guard window's typed entry gives: picked on the
     * signal's square in the window's session; after save the rebuilt railway names it at the station.
     *
     * MUTATION: in `AutonomySetup.Station.addGuard`, use `new GuardSignal(address, protocol, null)` for
     * `session.typedGuard` and the guard has no square.
     */
    @Test(timeOut = 120000)
    public void testAScriptsGuardIsTheEditorsAndTheRailways() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();
        AutonomySetup setup = model.getAutonomySetup();
        AutonomySetup.Station c = setup.station("BottomMainC");
        TileKey signal = null;
        LayoutDiagramComponent drawn = null;

        for (String page : model.getLayoutListByName())
        {
            for (LayoutDiagramComponent each : model.getLayout(page).getAll())
            {
                String label = new GuardSignal(each.getAddress(), each.getProtocol(), null).label();
                if (signal == null && SetupGuards.isPairableSignal(each) && each.getAddress() > 0
                    && session.guards().squaresOf(new GuardSignal(each.getAddress(), each.getProtocol(), null)).size() == 1
                    && !c.getExitGuards().contains(label) && !c.getEntryGuards().contains(label))
                {
                    signal = new TileKey(page, each.getX(), each.getY());
                    drawn = each;
                }
            }
        }

        assertNotNull(drawn, "precondition: test_layout draws a signal on one square that guards nothing at BottomMainC");
        GuardSignal guard = new GuardSignal(drawn.getAddress(), drawn.getProtocol(), null);
        c.addExitGuard(drawn.getAddress());
        setup.save();
        Components.settle();

        TileKey tile = null;
        for (TileKey each : session.getStore().getNamedTiles())
        {
            if ("BottomMainC".equals(session.getStore().getPointName(each))) tile = each;
        }

        boolean onTheSquare = false;
        for (GuardSignal each : session.guards().getGuards(tile, false)) onTheSquare |= signal.equals(each.square);
        assertTrue(onTheSquare, "the window's session has no guard on " + signal + ": " + c.getExitGuards());

        for (String copy : session.stations().pointNamesFor("BottomMainC"))
        {
            assertTrue(model.getAutoLayout().getPoint(copy).getProtectingSignals().contains(Narrowed.accessoryName(guard)),
                copy + " is not guarded by " + Narrowed.accessoryName(guard) + " on the rebuilt railway");
        }
    }

    /**
     * Each of the Auto tab's handlers is there, and each slider or box, let go, writes its own setting to the running
     * railway: the minutes as seconds and the speed reduction as a fraction.
     *
     * MUTATION: in `AutonomySettingsTab`, the box overload of `letGo` writes `!box.isSelected()`, and each box writes
     * the other value.
     */
    @Test(timeOut = 120000)
    public void testEachSettingLetGoWritesItsOwnValue() throws Exception
    {
        Object tab = Reflect.get(TrainControlUI.class, ui, "autonomySettingsTab");

        for (String name : new String[] {"autoRouteList", "toggleSpecifiedRoutes", "maxActiveTrains", "maximumLatency",
            "turnOnFunctionsOnDeparture", "turnOffFunctionsOnArrival", "atomicRoutes", "preArrivalSpeedReduction",
            "defaultLocSpeed", "maxDelay", "maxLocInactiveSeconds", "minDelay"})
        {
            assertNotNull(Reflect.method(tab.getClass(), name + "MouseReleased", java.awt.event.MouseEvent.class), name);
        }

        Components.onTheEventThread(() ->
        {
            ui.rebuildRunningLayoutFromSetup();
            return null;
        });

        Layout railway = model.getAutoLayout();
        int moved = letGo(tab, "maxDelay", railway.getMaxDelay());

        assertEquals(railway.getMaxDelay(), moved, "the maximum delay");
        moved = letGo(tab, "minDelay", railway.getMinDelay());
        assertEquals(railway.getMinDelay(), moved, "the minimum delay");
        moved = letGo(tab, "maxActiveTrains", railway.getMaxActiveTrains());
        assertEquals(railway.getMaxActiveTrains(), moved, "the trains at once");
        moved = letGo(tab, "defaultLocSpeed", railway.getDefaultLocSpeed());
        assertEquals(railway.getDefaultLocSpeed(), moved, "the default speed");
        moved = letGo(tab, "maxLocInactiveSeconds", railway.getMaxLocInactiveSeconds() / 60);
        assertEquals(railway.getMaxLocInactiveSeconds(), 60 * moved, "the inactive seconds");
        moved = letGo(tab, "preArrivalSpeedReduction", (int) Math.round(railway.getPreArrivalSpeedReduction() * 100));
        assertEquals(railway.getPreArrivalSpeedReduction(), moved / 100.0, 1e-12, "the pre-arrival speed reduction");

        for (int twice = 0; twice < 2; twice++)
        {
            boolean ticked = tick(tab, "turnOnFunctionsOnDeparture");

            assertEquals(railway.isTurnOnFunctionsOnDeparture(), ticked, "departure");
            ticked = tick(tab, "turnOffFunctionsOnArrival");
            assertEquals(railway.isTurnOffFunctionsOnArrival(), ticked, "arrival");
        }
    }

    /**
     * Only a click switches Toggle specified routes (OB-640): a right-click and a press dragged off the box leave the
     * setting and every route as they were, those switched by hand since too, with the box off and on; a click switches
     * it and arms the picked route alone.
     *
     * MUTATION: in `AutonomySettingsTab.toggleSpecifiedRoutesMouseReleased`, write `!auto.isActivateRoutes()` for
     * `ticked`, and the right-click switches it; or take out `ticked != auto.isActivateRoutes()`, and with the box on it
     * undoes what was switched by hand.
     */
    @Test(timeOut = 120000)
    public void testOnlyAClickSwitchesToggleSpecifiedRoutes() throws Exception
    {
        final javax.swing.JCheckBox box = (javax.swing.JCheckBox) Reflect.get(TrainControlUI.class, ui,
            "toggleSpecifiedRoutes");
        final String picked = "OB-640 picked", other = "OB-640 other";
        final boolean was = model.getAutoLayout().isActivateRoutes();
        final java.util.List<Integer> idsWere = new java.util.ArrayList<>(model.getAutoLayout().getActivateRouteIDs());
        int sensor = 4790;

        for (String name : new String[] {picked, other})
        {
            assertTrue(model.newRoute(name, new java.util.ArrayList<>(), sensor++,
                org.traincontrol.base.Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: no " + name);
        }

        try
        {
            model.getAutoLayout().setActivateRoutes(false);
            model.getAutoLayout().setActivateRouteIDs(java.util.Collections.singletonList(model.getRouteId(picked)));
            Components.onTheEventThread(() ->
            {
                ui.updateAutoRouteList();
                return null;
            });
            Components.select(box);

            for (boolean on : new boolean[] {false, true})
            {
                if (on)
                {
                    support.Mouse.click(box);
                    Components.settle();
                    assertEquals(armed(picked, other), "true true false", "a click did not switch the setting and arm the"
                        + " picked route alone (the setting, the picked route, the other)");
                }

                ((org.traincontrol.marklin.MarklinRoute) model.getRoute(picked)).disable();
                ((org.traincontrol.marklin.MarklinRoute) model.getRoute(other)).enable();

                support.Mouse.click(box, java.awt.event.MouseEvent.BUTTON3, 1, 0);
                Components.settle();
                assertEquals(armed(picked, other), on + " false true", "a right-click on the box, " + on + ", switched"
                    + " something (the setting, the picked route, the other)");

                support.Mouse.press(box, java.awt.event.MouseEvent.BUTTON1);
                support.Mouse.exit(box);
                support.Mouse.release(box, java.awt.event.MouseEvent.BUTTON1);
                Components.settle();
                assertEquals(armed(picked, other), on + " false true", "a press dragged off the box, " + on + ", switched"
                    + " something (the setting, the picked route, the other)");
                assertEquals(Components.onTheEventThread(box::isSelected), Boolean.valueOf(on), "the box changed");
            }
        }
        finally
        {
            model.deleteRoute(picked);
            model.deleteRoute(other);
            model.getAutoLayout().setActivateRoutes(was);
            model.getAutoLayout().setActivateRouteIDs(idsWere);
        }
    }

    /** Whether the setting is on, then whether each route is armed. */
    private static String armed(String picked, String other)
    {
        return model.getAutoLayout().isActivateRoutes() + " " + model.getRoute(picked).isEnabled() + " "
            + model.getRoute(other).isEnabled();
    }

    /** Moves the slider `name` to a value other than `now`, at or under the maximum delay, lets it go and answers it. */
    private static int letGo(Object tab, String name, int now) throws Exception
    {
        javax.swing.JSlider slider = (javax.swing.JSlider) Reflect.get(TrainControlUI.class, ui, name);
        int ceiling = "minDelay".equals(name) ? model.getAutoLayout().getMaxDelay() : slider.getMaximum();
        int value = now < ceiling ? now + 1 : now - 1;
        java.lang.reflect.Method release = Reflect.method(tab.getClass(), name + "MouseReleased",
            java.awt.event.MouseEvent.class);

        assertTrue(value != now && value >= slider.getMinimum() && value <= ceiling, "precondition: " + name + " moves");

        Components.onTheEventThread(() ->
        {
            slider.setValue(value);
            release.invoke(tab, (Object) null);
            return null;
        });

        return value;
    }

    /** Flips the box `name`, lets it go and answers whether it is now ticked. */
    private static boolean tick(Object tab, String name) throws Exception
    {
        javax.swing.JCheckBox box = (javax.swing.JCheckBox) Reflect.get(TrainControlUI.class, ui, name);
        java.lang.reflect.Method release = Reflect.method(tab.getClass(), name + "MouseReleased",
            java.awt.event.MouseEvent.class);

        return Components.onTheEventThread(() ->
        {
            box.setSelected(!box.isSelected());
            release.invoke(tab, (Object) null);
            return box.isSelected();
        });
    }

    /**
     * A setup a script keeps follows the window's session: after a page refresh resets it, the held setup's write and
     * `save` land in the window's setup and on disk, beside what the window saved meanwhile.
     *
     * MUTATION: in `MarklinControlStation.getAutonomySetup`, pass `AutonomySetup.over` the session fetched once, and
     * the held setup writes the dropped session.
     */
    @Test(timeOut = 240000)
    public void testASetupHeldAcrossAPageRefreshStillWritesTheWindowsSetup() throws Exception
    {
        AutonomySetup held = model.getAutonomySetup();
        AutonomySession before = ui.getAutonomySession();
        int b = held.station("BottomMainB").getPriority();
        int c = held.station("BottomMainC").getPriority();

        final CountDownLatch done = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> ui.layoutEditingComplete(done::countDown));
        assertTrue(done.await(180, TimeUnit.SECONDS), "precondition: the page refresh never finished");
        Components.settle();
        assertNotSame(Components.onTheEventThread(() -> ui.getAutonomySession()), before,
            "precondition: the page refresh did not reset the session");

        AutonomySetup fresh = model.getAutonomySetup();
        fresh.station("BottomMainB").setPriority(b + 5);
        fresh.save();
        Components.settle();

        held.station("BottomMainC").setPriority(c + 7);
        held.save();
        Components.settle();

        AutonomySetup window = model.getAutonomySetup();
        AutonomySession disk = new AutonomySession(new java.io.File(ui.localLayoutPath()));
        java.util.List<org.traincontrol.base.LayoutDiagram> pages = new java.util.ArrayList<>();
        for (String name : model.getLayoutListByName()) pages.add(model.getLayout(name));
        disk.open(pages);
        int diskB = -1;
        int diskC = -1;
        for (TileKey tile : disk.getStore().getNamedTiles())
        {
            Object value = disk.stations().getPointProperty(tile, "priority");
            int number = value instanceof Number ? ((Number) value).intValue() : 0;
            if ("BottomMainB".equals(disk.getStore().getPointName(tile))) diskB = number;
            if ("BottomMainC".equals(disk.getStore().getPointName(tile))) diskC = number;
        }
        String facts = "wanted B=" + (b + 5) + " C=" + (c + 7)
            + "; window B=" + window.station("BottomMainB").getPriority() + " C=" + window.station("BottomMainC").getPriority()
            + "; disk B=" + diskB + " C=" + diskC
            + "; held reads B=" + held.station("BottomMainB").getPriority() + " C=" + held.station("BottomMainC").getPriority();
        assertTrue(window.station("BottomMainC").getPriority() == c + 7 && diskB == b + 5 && diskC == c + 7
            && held.station("BottomMainB").getPriority() == b + 5, "the held setup did not follow the window's: " + facts);

        window.station("BottomMainB").setPriority(b);
        window.station("BottomMainC").setPriority(c);
        window.save();
        Components.settle();
    }

    /**
     * A script's first `getAutonomySetup` while the window has no session (as between a reset and the next request)
     * builds it on the event thread, never on the script's.
     *
     * MUTATION: in `WindowSetupHost.session`, call `ui.getAutonomySession()` directly, not through
     * `write`, and the script builds the session while the event thread is held.
     */
    @Test(timeOut = 120000)
    public void testAScriptsFirstSetupBuildsTheSessionOnTheEventThread() throws Exception
    {
        AutonomySession was = ui.autonomySession();
        java.util.concurrent.atomic.AtomicReference<AutonomySetup> got = new java.util.concurrent.atomic.AtomicReference<>();

        withTheEventThreadHeld(() ->
        {
            Reflect.setRun(ui, "autonomySession", null);
            return null;
        }, new Thread(() -> got.set(model.getAutonomySetup()), "a script"),
            () -> assertNull(ui.autonomySession(), "the script built the window's session off the event thread"));

        assertNotNull(got.get(), "the script got no setup once the event thread was free");
        assertNotNull(ui.autonomySession(), "the script's call did not build the window's session");
        // The window's parts still hold the session dropped above: it goes back
        Components.onTheEventThread(() ->
        {
            Reflect.setRun(ui, "autonomySession", was);
            return null;
        });
    }

    /**
     * Pausing a train through the setup while a run holds it is the window's Is Active door (D423): the train is paused
     * in the run rather than refused, and set going again; an editor on its way refuses it with the window's sentence.
     *
     * MUTATION: in `WindowSetupHost.setActive`, record the setup alone with the window too, and the train
     * in the run is not paused.
     */
    @Test
    public void testPausingATrainDuringARunIsTheWindowsIsActive() throws Exception
    {
        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 61);
        AutonomySetup setup = model.getAutonomySetup();
        flag("stagingFlowActive", true);

        try
        {
            setup.setLocomotiveActive(TRAIN, false);
            assertTrue(model.getLocByName(TRAIN).isAutonomyPaused(), "the train in the run was not paused");
            setup.setLocomotiveActive(TRAIN, true);
            assertFalse(model.getLocByName(TRAIN).isAutonomyPaused(), "the train was not set going");

            flag("editorOnItsWay", true);
            assertEquals(expectThrows(IllegalStateException.class, () -> setup.setLocomotiveActive(TRAIN, false)).getMessage(),
                I18n.t("autosetup.ui.menuEditorOpen"));
            assertFalse(model.getLocByName(TRAIN).isAutonomyPaused(), "the refused pause paused it");
        }
        finally
        {
            flag("editorOnItsWay", false);
            flag("stagingFlowActive", false);
            model.deleteLoc(TRAIN);
        }
    }

    /**
     * AutomationAPI.md's pause example run during a run: `getPausedLocomotives()` lists the train
     * `setLocomotiveActive(false)` just paused in the run, though the fold waits for the run's end, and not once it is
     * set going again.
     *
     * MUTATION: in `AutonomySetup.getPausedLocomotives`, leave out the trains paused in the run, and the train is not
     * listed.
     */
    @Test(timeOut = 120000)
    public void testAProgramsPauseDuringARunIsListed() throws Exception
    {
        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 61);
        AutonomySetup setup = model.getAutonomySetup();
        Layout railway = model.getAutoLayout();
        assertTrue(railway.runs().claimTheRun(false) != 0, "precondition: the railway could not be claimed");

        try
        {
            // As AutomationAPI.md writes it
            setup.setLocomotiveActive(TRAIN, false);
            java.util.Set<String> during = setup.getPausedLocomotives();
            setup.setLocomotiveActive(TRAIN, true);

            assertTrue(during.contains(TRAIN), "getPausedLocomotives() during a run does not list " + TRAIN
                + ", which setLocomotiveActive(false) just paused: " + during);
            assertFalse(setup.getPausedLocomotives().contains(TRAIN), "set going again in the run, the train is still"
                + " listed as paused");
        }
        finally
        {
            railway.stopLocomotives();
            Components.settle();
            model.deleteLoc(TRAIN);
        }
    }

    /**
     * A train the setup pauses, set going by a program during a run, is no longer listed by `getPausedLocomotives()`:
     * during a run each train the railway knows reads as its own Is Active does.
     *
     * MUTATION: in `AutonomySetup.getPausedLocomotives`, keep the setup's value for the trains the railway knows, and the
     * train set going is still listed.
     */
    @Test(timeOut = 120000)
    public void testAProgramsGoDuringARunLeavesTheList() throws Exception
    {
        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 61);
        AutonomySetup setup = model.getAutonomySetup();
        Layout railway = model.getAutoLayout();
        setup.setLocomotiveActive(TRAIN, false);
        assertTrue(setup.getPausedLocomotives().contains(TRAIN), "precondition: the setup does not pause the train");
        assertTrue(railway.runs().claimTheRun(false) != 0, "precondition: the railway could not be claimed");

        try
        {
            setup.setLocomotiveActive(TRAIN, true);
            assertFalse(model.getLocByName(TRAIN).isAutonomyPaused(), "precondition: the train was not set going");
            assertFalse(setup.getPausedLocomotives().contains(TRAIN), "set going in the run, the train the setup pauses"
                + " is still listed by getPausedLocomotives(): " + setup.getPausedLocomotives());
        }
        finally
        {
            railway.stopLocomotives();
            Components.settle();
            setup.setLocomotiveActive(TRAIN, true);
            model.deleteLoc(TRAIN);
        }
    }
}
