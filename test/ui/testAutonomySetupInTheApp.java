package ui;

import java.lang.reflect.Field;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Components;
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
     * MUTATION: in `MarklinControlStation.SetupHost.saved`, skip the rebuild and the railway keeps its old settings.
     */
    @Test(timeOut = 120000)
    public void testASaveCarriesTheSettingsIntoTheRailway() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();

        setup.station("BottomMainC").setMaxTrainLength(30);
        setup.setDefaultLocSpeed(40);
        setup.setPrioritizeAfterMinutes(2);

        AutonomySession session = ui.getAutonomySession();

        assertEquals(session.getGlobal("defaultLocSpeed"), "40", "the editor's session does not have the write");

        setup.save();
        Components.settle();

        Layout railway = model.getAutoLayout();

        assertEquals(railway.getDefaultLocSpeed(), 40, "the rebuilt railway does not carry the default speed");
        assertEquals(railway.getMaxLocInactiveSeconds(), 120, "the rebuilt railway does not carry the minutes");
        assertFalse(session.pointNamesFor("BottomMainC").isEmpty(), "precondition: BottomMainC is a point");

        for (String copy : session.pointNamesFor("BottomMainC"))
        {
            Point point = railway.getPoint(copy);

            assertNotNull(point, copy + " is not on the rebuilt railway");
            assertEquals(point.getMaxTrainLength(), Integer.valueOf(30), copy + " does not carry the maximum length");
        }

        assertEquals(model.getAutonomySetup().station("BottomMainC").getMaxTrainLength(), 30);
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

    private static void flag(String name, boolean on) throws Exception
    {
        Field field = TrainControlUI.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setBoolean(ui, on);
    }

    /**
     * A write waits while the editor is on its way, and while a run (Return Home planning here) holds the setup, with
     * the window's own sentence; reading works in both.
     *
     * MUTATION: in `MarklinControlStation.SetupHost.running`, answer false with a window and the write during the run
     * goes through.
     */
    @Test(timeOut = 120000)
    public void testWritesWaitForTheEditorAndForARun() throws Exception
    {
        AutonomySetup setup = model.getAutonomySetup();
        int was = setup.station("BottomMainC").getPriority();

        String[] fields = {"editorOnItsWay", "stagingFlowActive"};
        String[] keys = {"autosetup.ui.menuEditorOpen", "ui.main.errorNoEditsWhileRunning"};

        for (int i = 0; i < fields.length; i++)
        {
            flag(fields[i], true);

            try
            {
                setup.station("BottomMainC").setPriority(was + 5);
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

            assertEquals(setup.station("BottomMainC").getPriority(), was, "reading works, and nothing was written");
        }
    }
}
