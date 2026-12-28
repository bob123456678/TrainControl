package regression;

import org.traincontrol.util.Preference;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.prefs.Preferences;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import support.ClosingTest;
import support.DiskState;
import support.Reflect;

/**
 * The repair that runs after a killed test JVM does what its javadoc says.
 *
 * A killed test JVM can leave the machine-global layout preference naming a folder under `%TEMP%`, the key the
 * APPLICATION reads, so Adam's own window would open a test fixture as though it were his railway.  Ninety-seven test
 * classes depend on the marker file, the repair at the next sandbox open and the shutdown hook, and this asserts them.
 *
 * Nothing here touches the real preference: `repairALeakedPreference` and `putBack` take the preference node as a
 * parameter, so this hands them a node of their own.  Mutating the machinery any other way writes the key that damaged
 * the railway in the first place.
 *
 * The marker file is shared (one fixed path in the temp directory), so whatever is there when this starts is saved and
 * put back at the end: a marker sitting there means a repair is PENDING, and deleting it would destroy the value it
 * holds.
 *
 * MUTATION: remove the `if (repairMarker().exists()) return;` from `rememberForRepair` and the
 * first claim fails - a sandbox opening inside a killed one's mess records the sandbox path as the
 * thing to restore; drop the `now.contains("tc-sandbox-layout")` test and the last one fails.
 *
 * @author Adam
 */
public class testTheSandboxPutsThePreferenceBack
{
    /** A node of this test's own, so the real preference is never read or written. */
    private static Preferences scratch;

    /** Whatever marker was there before, so a pending repair is not thrown away. */
    private static byte[] markerWas;

    private static boolean thereWasAMarker;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scratch = Preferences.userRoot().node("traincontrol-test-sandbox-repair");

        File marker = markerFile();

        thereWasAMarker = marker.exists();

        if (thereWasAMarker)
        {
            markerWas = Files.readAllBytes(marker.toPath());

            Files.delete(marker.toPath());
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        File marker = markerFile();

        Files.deleteIfExists(marker.toPath());

        if (thereWasAMarker) Files.write(marker.toPath(), markerWas);

        if (scratch != null)
        {
            scratch.removeNode();

            scratch.flush();
        }
    }

    /**
     * A second sandbox does not overwrite the first one's marker: the first holds the OPERATOR's value, and a second
     * sandbox opening inside a killed one's mess would otherwise record the leaked sandbox path as the thing to
     * restore.
     */
    @Test
    public void testASecondSandboxDoesNotOverwriteTheFirstMarker() throws Exception
    {
        remember("C:\\\\Users\\\\adamo\\\\his-real-railway");

        remember(System.getProperty("java.io.tmpdir") + "tc-sandbox-layout-12345");

        assertEquals(DiskState.text(markerFile()),
            "C:\\\\Users\\\\adamo\\\\his-real-railway",
            "the second sandbox overwrote the marker with its own path, so the repair would put the "
            + "preference back to a temp folder - which is the state this machinery exists to end");

        Files.deleteIfExists(markerFile().toPath());
    }

    /** A leaked preference is put back, and the marker goes with it. */
    @Test
    public void testALeakedPreferenceIsPutBack() throws Exception
    {
        remember("C:\\\\Users\\\\adamo\\\\his-real-railway");

        // The state a killed JVM leaves: the preference naming a sandbox, and a marker beside it.
        scratch.put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF,
            System.getProperty("java.io.tmpdir") + "tc-sandbox-layout-99999");

        repair();

        assertEquals(scratch.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, ""),
            "C:\\\\Users\\\\adamo\\\\his-real-railway",
            "the preference was left naming a sandbox. That is the key the APPLICATION reads, so the "
            + "operator's own window opens a test fixture as though it were his railway");

        Files.deleteIfExists(markerFile().toPath());
    }

    /**
     * And a value somebody set deliberately is left alone: the marker is only a diagnosis while the preference still
     * points at a sandbox, otherwise the operator has chosen it since and theirs wins.  This stops the repair
     * overwriting a real setting with an old one whenever a stale marker is lying about.
     */
    @Test
    public void testADeliberateValueIsNotOverwritten() throws Exception
    {
        remember("C:\\\\Users\\\\adamo\\\\an-older-railway");

        scratch.put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "C:\\\\Users\\\\adamo\\\\chosen-since");

        repair();

        assertEquals(scratch.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, ""),
            "C:\\\\Users\\\\adamo\\\\chosen-since",
            "the repair overwrote a value that does not name a sandbox at all. A stale marker would "
            + "then undo the operator's own choice at the start of every test run");

        Files.deleteIfExists(markerFile().toPath());
    }

    /** `LayoutSandbox.rememberForRepair`, which is private because nothing but the sandbox should call it. */
    private static void remember(String was) throws Exception
    {
        Reflect.method(support.LayoutSandbox.class, "rememberForRepair", String.class).invoke(null, was);
    }

    /** `LayoutSandbox.repairALeakedPreference`, against this test's own node. */
    private static void repair() throws Exception
    {
        Reflect.method(support.LayoutSandbox.class, "repairALeakedPreference", Preferences.class).invoke(null, scratch);
    }

    /**
     * The one marker path, asked of the class that owns it: two spellings of a path is how a test cleans up something
     * else.
     */
    private static File markerFile() throws Exception
    {
        return (File) Reflect.method(support.LayoutSandbox.class, "repairMarker").invoke(null);
    }

    /**
     * A test run opens its windows not on top: the runners' `support.WindowsNotOnTop` turns the setting off in the run's
     * own node, under the window's own key, and the windows then read it there.
     *
     * MUTATION: build `WindowsNotOnTop.ON_TOP_KEY` from another name, or leave it out of the runners' `-listener`, and
     * this fails.
     */
    @Test
    public void testATestRunsWindowsAreNotOnTop()
    {
        assertEquals(support.WindowsNotOnTop.ON_TOP_KEY, Preference.ALWAYS_ON_TOP.key,
            "the listener turns off a key the window does not read");

        assertFalse(TrainControlUI.getPrefs().getBoolean(Preference.ALWAYS_ON_TOP.key, true),
            "this run's windows read Always on Top as on, so they open over whatever Adam is using");
    }

    /**
     * A class of `support.ClosingTest` closes what it opened, the last opened first and each whatever the others threw,
     * after its own clean-up even when that or its setup failed (TestNG calls a base class's `alwaysRun` last).
     *
     * MUTATION: in `ClosingTest`, take `alwaysRun` off the close, call `closeWhatWasOpened` after the `try` instead of
     * in its `finally`, or make `push` an `add`, and this fails.
     */
    @Test
    public void testAClassClosesWhatItOpenedWhateverFailed() throws Exception
    {
        List<String> closed = new ArrayList<>();

        class Opens extends ClosingTest
        {
            Opens()
            {
                closing(() -> closed.add("first"));
                closing(() ->
                {
                    closed.add("second");

                    throw new IllegalStateException("does not close");
                });
                closing(() -> closed.add("third"));
            }
        }

        assertThrows(IllegalStateException.class, () -> new Opens().closeWhatWasOpened());

        assertEquals(closed, Arrays.asList("third", "second", "first"), "what a class opened is not closed after it");

        assertTrue(ClosingTest.class.getMethod("closeWhatWasOpened").getAnnotation(AfterClass.class).alwaysRun(),
            "a class whose setup failed leaves what it opened open");
    }
}
