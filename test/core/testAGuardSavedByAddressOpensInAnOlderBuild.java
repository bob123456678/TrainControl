package core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;

/**
 * Guards saved by 3.1.6 (FR-326) stay safe in an older build and come back whole.  `saved-by-3-1-6` is `single-switch`
 * with a signal off the track and two exit guards on `Approach`: that signal, picked on its square, and address 88,
 * typed.  This class compiles and runs in both builds: `docs/tools/old-setups.sh --opens-in v3_1_5` runs it in the older
 * one, then reads what that build saved here.  So it may ask only what 3.1.5 has; the typed guard is asked of a newer
 * build by name (`getGuards`).
 */
public class testAGuardSavedByAddressOpensInAnOlderBuild
{
    private static TileKey approach;
    private static TileKey signal;
    private static support.Scenario scenario;
    private static AutonomySession session;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // What the older build saved, read back here; else the fixture as this build saves it
        File older = System.getenv("TC_OLDER_SAVED") == null ? null : new File(System.getenv("TC_OLDER_SAVED"));
        scenario = older == null ? support.Scenario.openSimulated("saved-by-3-1-6") : support.Scenario.openSimulated(older);
        approach = scenario.tile(3, 3);
        signal = scenario.tile(2, 5);
        session = scenario.getSession();
        scenario.getModel().stop();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /**
     * The railway builds whole with the guards, in either build.
     *
     * MUTATION: have `Layout.parseAuto` invalidate the railway on a station's guard list, and this fails.
     */
    @Test
    public void testItOpensAndBuilds() throws Exception
    {
        Layout railway = scenario.buildSimulated();

        assertTrue(railway.isValid(), "the setup does not build here: " + Layout.getLastError());
        assertEquals(railway.getPoints().size(), 5, "the railway came out a different shape");
    }

    /**
     * Nothing is lost on a load and a save: the square guard in every build, the typed one in the file an older build
     * writes back and, in a build that knows it, as a guard.
     *
     * MUTATION: have `AutonomyCompanionStore.GuardMapKept.read` drop a guard with no square, and this fails here.
     */
    @Test
    public void testBothGuardsSurviveALoadAndSave() throws Exception
    {
        assertKept(session, "on load");
        session.save();
        AutonomySession again = new AutonomySession(scenario.getFolder());
        again.open(scenario.getPages());
        assertKept(again, "after a save and a reopen");

        // The guards are in setup.json alone, which the script reads back in the newer build
        if (System.getenv("TC_OLDER_SAVES_TO") != null)
        {
            Files.copy(setupFile().toPath(), new File(System.getenv("TC_OLDER_SAVES_TO"), "config/autonomy/setup.json")
                .toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static File setupFile()
    {
        return new File(scenario.getFolder(), "config/autonomy/setup.json");
    }

    private static void assertKept(AutonomySession from, String when) throws Exception
    {
        assertEquals(from.getStore().getProtectingSignals(approach), Arrays.asList(signal),
            "the guard picked on its square was lost " + when);

        String file = new String(Files.readAllBytes(setupFile().toPath()), StandardCharsets.UTF_8);

        assertTrue(file.contains("\"stationSignalAddresses\"") && file.contains("88"), "the typed guard left the file " + when);

        java.lang.reflect.Method guards;

        try
        {
            guards = support.Reflect.method(from.getStore().getClass(), "getGuards", TileKey.class, boolean.class);
        }
        catch (NoSuchMethodException older)
        {
            return;
        }

        List<String> held = new ArrayList<>();

        for (Object each : (List<?>) guards.invoke(from.getStore(), approach, false))
        {
            held.add(each.getClass().getField("address").get(each) + " " + each.getClass().getField("square").get(each));
        }

        assertEquals(held, Arrays.asList("81 " + signal, "88 null"), "the guards " + when);
    }
}
