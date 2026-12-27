package support;

import org.testng.ISuite;
import org.testng.ISuiteListener;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;

/**
 * Turns off the window's check for a new release in a test run's own preference node, before any test runs.
 *
 * A window asks api.github.com for the latest release at start-up when Check for Updates is ticked, as it is by
 * default.  GitHub refuses past 60 requests an hour, and no test is about that check (the update tests serve their own
 * release).
 *
 * The runners name it with TestNG's `-listener` (docs/tools/one.sh, battery.sh).  It does nothing without
 * `traincontrol.preferences`: the node would then be Adam's own.
 */
public class NoUpdateCheck implements ISuiteListener
{
    @Override
    public void onStart(ISuite suite)
    {
        // Preference's key, not TrainControlUI's copy: reading that field would start the window class, look and all.
        switchOff(Preference.CHECK_FOR_UPDATES.key, "the update check");
    }

    /** Sets `key` false in the run's own node of the window's preferences; false, doing nothing, when there is none. */
    static boolean switchOff(String key, String what)
    {
        String run = System.getProperty(Util.PREFERENCES_PROPERTY);

        if (run == null || run.trim().isEmpty()) return false;

        // a class literal, which does not start the window class
        java.util.prefs.Preferences node = Util.preferencesFor(TrainControlUI.class);

        node.putBoolean(key, false);

        try
        {
            node.flush();
        }
        catch (java.util.prefs.BackingStoreException e)
        {
            throw new IllegalStateException("could not turn off " + what + " in " + node.absolutePath(), e);
        }

        return true;
    }

    @Override
    public void onFinish(ISuite suite)
    {
    }
}
