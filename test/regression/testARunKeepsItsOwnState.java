package regression;

import org.traincontrol.util.Preference;
import java.io.File;
import java.util.prefs.Preferences;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.Util;

/**
 * A test run reads and writes a preference node and a data folder of its own, never the ones Adam's running
 * application uses (Adam: "does my app really have to stay closed? I thought the battery got isolated earlier.").
 * `LayoutSandbox` points the machine-wide node's layout path at a sandbox for the length of a class, and
 * `docs/tools/one.sh` and `battery.sh` copy `LocDB.data` and `UIState.data` into a folder of the run's own and name a
 * node of its own, through two system properties; this asks the application whether it listened.
 *
 * Only under those runners: NetBeans starts its test JVMs without the properties, so there this is a skip.
 *
 * MUTATION: have `Util.preferencesFor` ignore its property and the first claim fails; `Util.dataPath` ignore its
 * property and the second does; drop `-listener support.NoUpdateCheck` from the runner and the third does; have
 * `Util.preferencesFor` copy the real node into a new run's and `testARunStartsFromTheDefaults` fails.
 *
 * @author Adam
 */
public class testARunKeepsItsOwnState
{
    /** The preference node is the run's own, and what is written there does not reach the real one. */
    @Test
    public void testThePreferencesAreTheRunsOwn() throws Exception
    {
        String run = runnerOnly(Util.PREFERENCES_PROPERTY);

        Preferences used = TrainControlUI.getPrefs();

        assertTrue(used.absolutePath().startsWith("/" + Util.ISOLATED_PREFERENCES_ROOT + "/" + run + "/"), "the run named"
            + " its own preference node, " + run + ", and the application uses " + used.absolutePath() + " - the node"
            + " Adam's running application reads and writes");

        // AND A WRITE STAYS THERE.  The real node is only read.
        Preferences real = Preferences.userNodeForPackage(TrainControlUI.class);

        String key = "isolationProbe";
        String before = real.get(key, null);

        used.put(key, "written by " + run);
        used.flush();

        try
        {
            assertEquals(real.get(key, null), before, "a preference this run wrote reached the real node");
        }
        finally
        {
            used.remove(key);
        }
    }

    /**
     * A run's node starts empty, every setting at its default, so the user's own settings never decide a claim.  Built
     * here for a run of its own name, so it needs no runner and leaves the run's property alone; under a runner it sits
     * inside the run's node, which the runner deletes even after a killed JVM.  Green by luck only where the real node
     * is empty.
     */
    @Test
    public void testARunStartsFromTheDefaults() throws Exception
    {
        String run = System.getProperty(Util.PREFERENCES_PROPERTY);
        String probe = (run == null || run.trim().isEmpty() ? "" : run.trim() + "/") + "defaults-probe-"
            + System.nanoTime();

        try
        {
            String[] keys = Util.preferencesFor(TrainControlUI.class, probe).keys();

            assertEquals(keys.length, 0, "a new run's preference node starts with " + java.util.Arrays.toString(keys)
                + ", copied from the user's own settings, so a claim's result depends on what the user last set");
        }
        finally
        {
            Preferences.userRoot().node(Util.ISOLATED_PREFERENCES_ROOT + "/" + probe).removeNode();
        }
    }

    /** The data files are read from, and written to, the run's own folder. */
    @Test
    public void testTheDataFilesAreTheRunsOwn() throws Exception
    {
        String folder = runnerOnly(Util.DATA_DIR_PROPERTY);

        File locomotives = new File(Util.dataPath("LocDB.data")).getAbsoluteFile().getParentFile();

        assertEquals(locomotives.getCanonicalFile(), new File(folder).getCanonicalFile(), "the run named its own data"
            + " folder and the locomotive database is read from " + locomotives + " - the working directory, where"
            + " Adam's running application keeps his");

        File backups = new File(Util.getBackupPath("probe")).getAbsoluteFile().getParentFile().getParentFile();

        assertEquals(backups.getCanonicalFile(), new File(folder).getCanonicalFile(), "a backup would be written"
            + " under " + backups + " rather than under the run's own folder");
    }

    /**
     * The window never asks GitHub for the latest release in a run (FR-136): Check for Updates is on by default, and
     * `support.NoUpdateCheck`, the runners' TestNG listener, turns it off in the run's node before any test.
     */
    @Test
    public void testTheRunNeverChecksForUpdates()
    {
        runnerOnly(Util.PREFERENCES_PROPERTY);

        assertFalse(TrainControlUI.getPrefs().getBoolean(Preference.CHECK_FOR_UPDATES.key, true), "Check for Updates is"
            + " on in this run's preference node, so every window the run opens asks api.github.com for the latest"
            + " release");
    }

    private static String runnerOnly(String property)
    {
        String value = System.getProperty(property);

        if (value == null || value.trim().isEmpty())
        {
            throw new SkipException(property + " is not set: this JVM was not started by docs/tools/one.sh or"
                + " battery.sh, which are the runners that give a run state of its own");
        }

        return value.trim();
    }
}
