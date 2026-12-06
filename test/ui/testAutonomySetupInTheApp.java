package ui;

import java.lang.reflect.Field;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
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

    /**
     * The railway built from the setup, then `first` run while a path search holds its monitor; whether `then`, put on
     * the event thread after it, ran within 3 s.
     */
    private static boolean answeredWhileASearchHolds(Callable<?> first, Runnable then) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.rebuildRunningLayoutFromSetup();
            return null;
        });

        CountDownLatch ran = new CountDownLatch(1);
        return Components.withTheMonitorHeld(model.getAutoLayout(), () ->
        {
            first.call();
            SwingUtilities.invokeLater(() ->
            {
                then.run();
                ran.countDown();
            });
            return ran.await(3, TimeUnit.SECONDS);
        });
    }

    /**
     * A script's read off the event thread, while a path search holds the railway, waits for it there: the window
     * stays free, and the read comes back with the railway's speed once the search lets go (OB-192).
     *
     * MUTATION: in `MarklinControlStation.SetupHost.foldTheRailway`, call `settingsAtRest` inside `withTheWindow`, on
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
                || script.getState() == Thread.State.WAITING, 5000), "precondition: the script's read waits");
            return null;
        }, () -> { }), "the event thread waited for the search's railway on a script's read");

        script.join(10000);
        assertEquals(read.get(), model.getAutoLayout().getDefaultLocSpeed(), "the script's read did not come back");
    }

    /**
     * A script's read on the event thread while autonomy is busy does not wait for the railway: it reads the saved
     * settings (OB-192).
     *
     * MUTATION: in `MarklinControlStation.SetupHost.foldTheRailway`, drop the busy event thread from the early return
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
}
