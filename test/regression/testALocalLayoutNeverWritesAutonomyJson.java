package regression;

import org.traincontrol.util.Preference;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.Util;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Display;
import support.Reflect;
import support.Teardown;

/**
 * A layout stored on this computer never has autonomy.json written, loaded setup or not (OB-254).
 *
 * autonomy.json is the old graph's file, beside the application rather than in the layout folder; the save on exit
 * wrote it back whenever no diagram configuration was loaded (Adam: "We should only write to the new save format in the
 * layout folder, IMO.").  No layout writes the file now (testTheOldAutonomyTabIsGone asks it of a Central Station one).
 *
 * Asked of the backup save, which writes the same files under a timestamp into the run's own backup folder - never over
 * the application's autonomy.json, whichever way the claim comes out.
 *
 * MUTATION: write autonomy.json when no configuration is loaded again, and this fails.
 *
 * @author Adam
 */
public class testALocalLayoutNeverWritesAutonomyJson
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static String autoLoadWas;
    private static String rememberWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the save runs from the window, and the window needs a display");

        if (System.getProperty(Util.DATA_DIR_PROPERTY) == null)
        {
            throw new SkipException("this writes a backup, so it runs only where the run has its own data folder"
                + " (one.sh, battery.sh)");
        }

        // BEFORE init, which opens whatever the layout preference names (OB-111).
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("single-switch"));

        // NO CONFIGURATION LOADED AT START: Load Autonomy unticked, as a legacy import leaves it.
        autoLoadWas = TrainControlUI.getPrefs().get(Preference.LOAD_AUTONOMY.key, null);

        TrainControlUI.getPrefs().putBoolean(Preference.LOAD_AUTONOMY.key, false);

        // A fresh preferences node: Remember Window Locations never set (FR-252)
        rememberWas = TrainControlUI.getPrefs().get(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, null);
        TrainControlUI.getPrefs().remove(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION);

        model = support.TestStation.simulatedInDebug();

        SwingUtilities.invokeAndWait(() -> ui = new TrainControlUI());

        ui.setViewListener(model, new java.util.concurrent.CountDownLatch(1));

        for (int pass = 0; pass < 8; pass++) SwingUtilities.invokeAndWait(() -> { });
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (rememberWas == null) TrainControlUI.getPrefs().remove(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION);
            else TrainControlUI.getPrefs().put(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);

            if (autoLoadWas == null) TrainControlUI.getPrefs().remove(Preference.LOAD_AUTONOMY.key);
            else TrainControlUI.getPrefs().put(Preference.LOAD_AUTONOMY.key, autoLoadWas);
        }
        finally
        {
            Teardown.close(sandbox, model, ui);
        }
    }

    /** The backup it makes changes the run's saved data; the classes after this one in the lane read it. */
    private static final support.SavedData FOUND = support.SavedData.take();

    @AfterClass(alwaysRun = true, dependsOnMethods = "tearDownClass")
    public static void putTheDataBack() throws Exception
    {
        FOUND.putBack();
    }

    /**
     * On a fresh preferences node the main window's Remember Window Locations item shows ticked (FR-252).
     *
     * MUTATION: read the preference with default false in `TrainControlUI`'s constructor, and this fails.
     */
    @Test
    public void testRememberWindowLocationsShowsTickedOnAFreshNode() throws Exception
    {
        boolean[] ticked = new boolean[1];
        javax.swing.AbstractButton item = (javax.swing.AbstractButton) Reflect.get(TrainControlUI.class, ui, "rememberLocationMenuItem");
        SwingUtilities.invokeAndWait(() -> ticked[0] = item.isSelected());

        assertTrue(ticked[0], "with nothing stored, Remember Window Locations shows unticked");
    }

    private static List<String> backups(File folder)
    {
        String[] names = folder.list();

        return names == null ? new ArrayList<String>() : new ArrayList<>(Arrays.asList(names));
    }

    /**
     * The save writes its other backups, and no autonomy.json among them.
     */
    @Test
    public void testTheSaveWritesNoAutonomyJson() throws Exception
    {
        assertTrue(((AutonomyLifecycle.Main) ui).isLocalLayout(), "precondition: the sandbox is not a layout stored on this computer");

        assertNull(ui.getActiveDiagramConfiguration(), "precondition: a configuration was loaded at start, so this is"
            + " not the session OB-254 is about");

        File folder = new File(Util.dataPath(Util.BACKUP_FOLDER));

        List<String> before = backups(folder);

        SwingUtilities.invokeAndWait(() -> ui.saveState(true, false));

        List<String> written = backups(folder);

        written.removeAll(before);

        boolean state = false;
        boolean autonomy = false;

        for (String name : written)
        {
            if (name.endsWith("UIState.data")) state = true;
            if (name.endsWith(BackupAction.AUTONOMY_FILE_NAME)) autonomy = true;
        }

        assertTrue(state, "control: the backup save wrote no UIState.data, so it did not run: " + written);

        assertFalse(autonomy, "a layout stored on this computer had autonomy.json written, because no configuration"
            + " was loaded (OB-254; Adam, 2026-09-24: \"We should only write to the new save format in the layout"
            + " folder\")");
    }
}
