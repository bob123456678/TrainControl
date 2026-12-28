package support;

import java.util.prefs.Preferences;
import org.traincontrol.gui.TrainControlUI;

/** The program's preferences, for a test that changes one and puts it back. */
public final class Prefs
{
    private Prefs()
    {
    }

    /** Gives a preference the text it had, or takes it out where it had none (null). */
    public static void putBack(String key, String was)
    {
        Preferences prefs = TrainControlUI.getPrefs();

        if (was == null) prefs.remove(key);
        else prefs.put(key, was);
    }
}
