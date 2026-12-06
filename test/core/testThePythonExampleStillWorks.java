package core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;

/**
 * The Jython example (src/.../examples/traincontrol_python_example.py) stays honest (FR-322): its calls are made here
 * from Java, in its order and with its argument types, on a simulated station; and every Java method it names is read
 * from the file and looked up by reflection, so renaming one fails here.  One station per JVM, so this has a class.
 *
 * MUTATION: rename a method the example calls (`toggleF` on the locomotive, say), and the lookup fails.
 */
public class testThePythonExampleStillWorks
{
    private static final String EXAMPLE = "src/org/traincontrol/examples/traincontrol_python_example.py";

    private static support.LayoutSandbox sandbox;

    private static final support.SavedData FOUND = support.SavedData.take();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = support.LayoutSandbox.open();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (sandbox != null) sandbox.close();
    }

    @AfterClass(alwaysRun = true, dependsOnMethods = "tearDownClass")
    public static void putTheDataBack() throws Exception
    {
        FOUND.putBack();
    }

    private static String example() throws Exception
    {
        return new String(Files.readAllBytes(Paths.get(EXAMPLE)), StandardCharsets.UTF_8);
    }

    /** The example's calls, in its order, on a simulated station. */
    @Test(timeOut = 120000)
    public void testTheCallsTheExampleMakes() throws Exception
    {
        MarklinControlStation mcs = support.TestStationAddress.withNoStation(
            () -> MarklinControlStation.init(null, true, false, true, false));

        try
        {
            mcs.go();

            assertTrue(mcs.waitForPowerState(true, 10000), "the power did not come on");

            if (!mcs.getLocList().contains("BR 64")) mcs.newMM2Locomotive("BR 64", 6);

            assertTrue(mcs.getLocList().contains("BR 64"), "the locomotive the example adds is not listed");

            MarklinLocomotive loc = mcs.getLocByName("BR 64");

            assertNotNull(loc, "the example's locomotive is not found by name");

            loc.setSpeed(50);
            assertEquals(loc.getSpeed(), 50);

            loc.toggleF(3, 1000);
            loc.stop();
            assertEquals(loc.getSpeed(), 0);

            boolean state = mcs.getAccessoryState(3, MarklinAccessory.accessoryDecoderType.MM2);

            mcs.setAccessoryState(3, MarklinAccessory.accessoryDecoderType.MM2, !state);

            assertNull(mcs.saveState(false), "saveState reports a failure");
        }
        finally
        {
            if (mcs.getLocByName("BR 64") != null) mcs.deleteLoc("BR 64");
        }
    }

    /** Every Java call the example names is a public method of its class, and the imports are classes. */
    @Test
    public void testEveryJavaCallItNamesExists() throws Exception
    {
        String code = example().replaceAll("(?m)#.*$", "");

        Map<String, Class<?>> classes = new HashMap<>();

        classes.put("mcs", MarklinControlStation.class);
        classes.put("MarklinControlStation", MarklinControlStation.class);
        classes.put("my_loc", MarklinLocomotive.class);

        Set<String> seen = new HashSet<>();

        Matcher matcher = Pattern.compile("\\b(mcs|MarklinControlStation|my_loc)\\.(\\w+)\\(").matcher(code);

        while (matcher.find())
        {
            seen.add(matcher.group(2));

            boolean found = false;

            for (java.lang.reflect.Method each : classes.get(matcher.group(1)).getMethods())
            {
                found |= each.getName().equals(matcher.group(2));
            }

            assertTrue(found, "the Jython example calls " + matcher.group(1) + "." + matcher.group(2)
                + ", which no longer exists");
        }

        assertTrue(seen.containsAll(Arrays.asList("init", "go", "getLocList", "newMM2Locomotive", "getLocByName",
            "setSpeed", "toggleF", "stop", "getAccessoryState", "setAccessoryState", "saveState")),
            "the example no longer makes the calls this guard follows: " + seen);

        Matcher imports = Pattern.compile("(?s)from org\\.traincontrol\\.marklin import \\((.*?)\\)").matcher(code);

        assertTrue(imports.find(), "the example's import of the marklin classes is gone");

        for (String name : imports.group(1).split(","))
        {
            Class.forName("org.traincontrol.marklin." + name.trim());
        }

        // Each Class.Nested.CONSTANT it uses exists (on the class or one it extends)
        Matcher constants = Pattern.compile("\\b(Marklin\\w+)\\.(\\w+)\\.([A-Z][A-Z0-9_]*)\\b").matcher(code);

        int used = 0;

        while (constants.find())
        {
            used++;

            Class<?> nested = null;

            for (Class<?> c = Class.forName("org.traincontrol.marklin." + constants.group(1)); c != null; c = c.getSuperclass())
            {
                for (Class<?> each : c.getDeclaredClasses())
                {
                    if (each.getSimpleName().equals(constants.group(2))) nested = each;
                }
            }

            assertNotNull(nested, constants.group(0) + ": no such nested type");

            assertEquals(nested.getField(constants.group(3)).getName(), constants.group(3));

            // The constant this guard's own calls use
            assertEquals(constants.group(3), "MM2", "the guard's calls use MM2; change them with the example");
        }

        assertEquals(used, 2, "the example's uses of the decoder type are not the two this guard follows");
    }

    /** The example ends with sys.exit, as `exit` is not defined when Jython runs without its site module. */
    @Test
    public void testItLeavesBySysExit() throws Exception
    {
        String code = example();

        assertTrue(code.contains("import sys") && code.contains("sys.exit()"), "the example must import sys and call sys.exit()");

        assertFalse(Pattern.compile("(?m)^\\s*exit\\(").matcher(code).find(), "a bare exit() fails without the site module");
    }
}
