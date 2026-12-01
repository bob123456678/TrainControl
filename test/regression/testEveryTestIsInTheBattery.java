package regression;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Every test class is in `ant test`, and this notices when one is not.  `build.xml` names each test class on its own
 * line (one class per JVM, since `NetworkProxy` binds a fixed UDP port); forgetting one now fails.
 *
 * `testAutoDetect` is the one deliberate omission (it probes the network for a real Central Station).  Anything else
 * left out is added to the exclusion below WITH ITS REASON.
 *
 * @author Adam
 */
public class testEveryTestIsInTheBattery
{
    /**
     * Classes deliberately not in `ant test`, and why.
     */
    private static final String[][] DELIBERATELY_OUT = {
        {"testAutoDetect",
         "probes the network for a real Central Station and cannot pass without one"},

    };

    @Test
    public void testTheBatteryRunsEveryTestClass() throws Exception
    {
        File build = new File("build.xml");

        assertTrue(build.exists(), "cannot find " + build.getAbsolutePath()
            + " - this test reads the build file, so it has to run from the project root");

        // WITHOUT its comments: the check below is a substring search for a `test-one-class` line, and a line inside
        // `<!-- -->` is still a substring, so commenting a class out (to skip a slow class while debugging) satisfied
        // this guard while `ant test` stopped running it.
        String xml = withoutXmlComments(
            new String(Files.readAllBytes(build.toPath()), StandardCharsets.UTF_8));

        List<String> missing = new ArrayList<>();

        for (File folder : new File("test").listFiles())
        {
            // test/unit runs as one suite, `ant test-unit`, with no line per class
            if (!folder.isDirectory() || folder.getName().equals("unit")) continue;

            File[] files = folder.listFiles();

            if (files == null) continue;

            for (File file : files)
            {
                String name = file.getName();

                if (!name.endsWith(".java")) continue;

                name = name.substring(0, name.length() - 5);

                // A file with no @Test is a fixture, not a test - see test/support
                if (!new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                    .contains("@Test")) continue;

                if (excused(name)) continue;

                if (!xml.contains("<test-one-class class=\"" + name + "\"/>")) missing.add(name);
            }
        }

        assertEquals(missing.toString(), "[]",
            missing.size() + " test class(es) carry @Test and are not in build.xml, so `ant test` "
            + "does not run them and a green battery says nothing about what they cover. Add a "
            + "<test-one-class class=\"...\"/> line for each, or - if one is genuinely meant to be "
            + "left out - add it to DELIBERATELY_OUT in this file with the reason.");
    }

    /**
     * And the exclusion list does not quietly grow: adding names to its own exemption list is easier than fixing what
     * the test found.  One entry is the number there is a reason for.
     */
    @Test
    public void testTheExclusionListIsStillOneEntry()
    {
        // ONE: a test for something that does not work (Return Home for the parking-berth arrangement) belongs in the
        // battery being red rather than excused.  The one left is testAutoDetect, which needs hardware that is not
        // here.
        assertEquals(DELIBERATELY_OUT.length, 1,
            "something has been added to the list of tests `ant test` deliberately skips. That may be "
            + "right, but it is a decision worth a second look: the reason must be in the table, and "
            + "this assertion updated on purpose rather than to make a failure go away.");
    }

    /**
     * And every name on it is a real file, so a rename cannot leave a silent exemption behind.
     */
    @Test
    public void testTheExcusedClassesExist()
    {
        for (String[] each : DELIBERATELY_OUT)
        {
            assertTrue(exists(each[0]),
                "no test class called " + each[0] + " - it is excused from the battery by name in "
                + "this file, so a rename would leave the exemption pointing at nothing and the real "
                + "class silently unchecked");
        }
    }

    /** What a unit test never builds or opens: the window, a station, its port, or a railway (test/README.md). */
    private static final java.util.regex.Pattern NOT_A_UNIT = java.util.regex.Pattern.compile(
        "\\b(TrainControlUI|MarklinControlStation|NetworkProxy|DatagramSocket|LayoutSandbox|Scenario)\\b");

    /** The only support helpers a unit test may use: each builds no window, station or sandbox, and opens no layout. */
    private static final List<String> UNIT_SUPPORT = java.util.Arrays.asList("Components", "Pixels", "FaultWatch");

    private static final java.util.regex.Pattern SUPPORT_USE = java.util.regex.Pattern.compile("\\bsupport\\.(\\w+)");

    /**
     * The unit suite is test/unit, run in one JVM by `ant test-unit` and class by class by the battery: every file there
     * is `package unit;` (in a package folder, that package) and a test, its code (comments stripped) names nothing that
     * builds the window, a station or a railway, and it uses only the `support` helpers in UNIT_SUPPORT.
     *
     * MUTATION: put `Class<?> c = org.traincontrol.marklin.MarklinControlStation.class;` or `support.StationRig.class`
     * in a unit class, in test/unit or a package folder of it, even after a one-line block comment, and this fails.
     */
    @Test
    public void testTheUnitSuiteBuildsNoWindowOrStation() throws Exception
    {
        assertTrue(withoutXmlComments(new String(Files.readAllBytes(new File("build.xml").toPath()),
            StandardCharsets.UTF_8)).contains("testincludes=\"unit/**/*.java\""), "build.xml no longer runs test/unit");

        List<String> wrong = new ArrayList<>();

        for (File file : filesIn(new File("test/unit")))
        {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            String q = qualified(file);

            if (!file.getName().endsWith(".java") || !lines.contains("package " + q.replaceAll("\\.[^.]*$", "") + ";")
                || !lines.toString().contains("@Test")) wrong.add(file.getName() + " (not a unit test class)");

            for (String line : String.join("\n", lines).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "")
                .split("\n"))
            {
                String code = line.trim();

                if (NOT_A_UNIT.matcher(code).find()) wrong.add(file.getName() + ": " + code);

                for (java.util.regex.Matcher use = SUPPORT_USE.matcher(code); use.find(); )
                {
                    if (!UNIT_SUPPORT.contains(use.group(1))) wrong.add(file.getName() + ": support." + use.group(1));
                }
            }
        }

        assertEquals(wrong, new ArrayList<String>(), "test/unit holds unit tests only: one class, through its own API, "
            + "in a JVM shared with the others, so no window, station, port or railway. Move these to core/, ui/ or "
            + "regression/ (support helpers allowed: " + UNIT_SUPPORT + "): " + wrong);
    }

    /**
     * NO TEST BUILDS ITS PAGES WITHOUT WIRING THEM.  `CS2File.parseLayout` builds the components, but
     * `MarklinControlStation.wireComponents` attaches each to a live `Accessory`; without it every switch and signal
     * has a null accessory and `TileGraph` refuses to trace through.  `support.LayoutSandbox.wired(model, parser)` is
     * the recipe.
     *
     * MUTATION: writing `parser.parseLayout(new LinkedList<MarklinAccessory>())` in any test outside the excused list
     * fails this.
     */
    @Test
    public void testNoTestParsesALayoutWithoutWiringIt() throws Exception
    {
        // Excused by name, since the guard cannot see context: `testParseCS2Layout` tests the PARSER; `LayoutSandbox`
        // is the CURE and quotes the wrong form in its javadoc; `testTimetableOnDerivedGraph` wires the pages by hand
        // straight after the call.
        java.util.List<String> excused = java.util.Arrays.asList(
            "testParseCS2Layout.java", "LayoutSandbox.java", "testEveryTestIsInTheBattery.java",
            "testTimetableOnDerivedGraph.java");

        java.util.List<String> unwired = new java.util.ArrayList<String>();

        for (File folder : new File("test").listFiles())
        {
            for (File file : filesIn(folder))
            {
                if (!file.getName().endsWith(".java")) continue;

                if (excused.contains(file.getName())) continue;

                String source = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);

                // The call, not the words: LayoutSandbox.wired contains this text itself, inside the
                // helper that does the wiring, and naming it here would report the cure as the disease.
                if (parsesWithoutAccessories(source))
                {
                    unwired.add(folder.getName() + "/" + file.getName());
                }
            }
        }

        assertTrue(unwired.isEmpty(),
            "these tests parse a layout and never wire its tiles to their accessories, so they run against a railway with almost no edges in it and pass by asserting about null. Use support.LayoutSandbox.wired(model, parser): " + unwired);
    }
    /** A parse handed an empty list of accessories, spelled any way a test spells it: plain or qualified, any type argument. */
    private static final java.util.regex.Pattern UNWIRED_PARSE = java.util.regex.Pattern.compile(
        "\\.parseLayout\\(\\s*new\\s+(?:java\\.util\\.)?LinkedList\\s*<[^>()]*>\\s*\\(\\s*\\)\\s*\\)");

    /**
     * Whether a source file parses a layout with an empty accessory list.
     */
    private static boolean parsesWithoutAccessories(String source)
    {
        return UNWIRED_PARSE.matcher(source).find();
    }

    /**
     * The search for an unwired parse sees the spellings tests use, and not a wired one: driven over made-up lines, so
     * it cannot go quiet unnoticed.
     *
     * MUTATION: put an unwired parse spelled `new java.util.LinkedList<MarklinAccessory>()` in a test outside the
     * excused list and `testNoTestParsesALayoutWithoutWiringIt` fails; narrow `UNWIRED_PARSE` to the plain spelling and
     * this does.
     */
    @Test
    public void testTheUnwiredParseSearchSeesEverySpelling()
    {
        assertTrue(parsesWithoutAccessories("pages = parser.parseLayout(new LinkedList<MarklinAccessory>());"),
            "the plain spelling is no longer found");

        assertTrue(parsesWithoutAccessories("pages = parser.parseLayout(new LinkedList<>());"),
            "the diamond spelling is no longer found");

        assertTrue(parsesWithoutAccessories("pages = parser.parseLayout(new java.util.LinkedList<MarklinAccessory>());"),
            "the qualified spelling is no longer found - the one the guard used to miss");

        assertTrue(parsesWithoutAccessories("pages = parser.parseLayout(\n    new java.util.LinkedList<org.traincontrol.marklin.MarklinAccessory>()\n);"),
            "a parse split over lines, with a qualified argument type, is no longer found");

        assertFalse(parsesWithoutAccessories("pages = parser.parseLayout(accessories);"),
            "a parse handed a real accessory list is flagged as unwired");

        assertFalse(parsesWithoutAccessories("pages = support.LayoutSandbox.wired(model, parser);"),
            "the wiring helper is flagged as an unwired parse");
    }

    /**
     * Every test-SHAPED method carries an annotation, not just the class: a `public void testX()` with no TestNG
     * annotation above it never runs.  Permissive about WHICH annotation (a lifecycle hook is legitimate).
     *
     * MUTATION: removing the annotation from any `public void testX(...)` method, leaving the method
     * itself in place, fails this and names the file and method.
     */
    @Test
    public void testEveryTestShapedMethodCarriesAnAnnotation() throws Exception
    {
        java.util.regex.Pattern method = java.util.regex.Pattern.compile(
            "^\\s*public\\s+void\\s+(test\\w+)\\s*\\(");

        List<String> missing = new ArrayList<>();

        int methodsChecked = 0;

        for (File folder : new File("test").listFiles())
        {
            for (File file : filesIn(folder))
            {
                if (!file.getName().endsWith(".java")) continue;

                List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);

                for (int i = 0; i < lines.size(); i++)
                {
                    java.util.regex.Matcher m = method.matcher(lines.get(i));

                    if (!m.find()) continue;

                    methodsChecked++;

                    boolean annotated = false;

                    // Walk upward through blank lines, comments and stacked annotations. Anything
                    // else - a real statement, a closing brace - means there was never an annotation.
                    for (int j = i - 1; j >= 0; j--)
                    {
                        String line = lines.get(j).trim();

                        if (line.isEmpty() || line.startsWith("//") || line.startsWith("*")
                            || line.startsWith("/**") || line.endsWith("*/"))
                        {
                            continue;
                        }

                        if (line.startsWith("@"))
                        {
                            // A TESTNG ONE, NOT ANY ONE: `@Override`, `@Deprecated` and
                            // `@SuppressWarnings("unchecked")` all marked a test-shaped method as annotated, so a
                            // method that lost its @Test and gained a @SuppressWarnings passed.  Anything further up
                            // the list still counts: the loop keeps reading until it meets something that is not an
                            // annotation.
                            if (isTestNGAnnotation(line)) annotated = true;

                            continue;
                        }

                        break;
                    }

                    if (!annotated)
                    {
                        missing.add(file.getName() + ":" + m.group(1));
                    }
                }
            }
        }

        // A pattern that stopped matching would pass having examined nothing; 500 is a floor well under the number of
        // test-shaped methods, not a pin on the count.
        assertTrue(methodsChecked >= 500,
            "only " + methodsChecked + " methods named like a test (public void test...) were found "
            + "under test/ - fewer than the suite is known to have, so this scan ran from the wrong "
            + "directory or the pattern it looks for has gone stale");

        assertEquals(missing, new ArrayList<String>(),
            "these methods are shaped like a test - public void test...(...) - but carry no "
            + "annotation at all, so TestNG never calls them and a green run says nothing about them: "
            + missing);
    }

    /** The words serial-lane.txt's header lists: what a test that reads the whole desktop's focus or clipboard uses. */
    private static final java.util.regex.Pattern DESKTOP_WORDS = java.util.regex.Pattern.compile(
        "\\b(requestFocus(InWindow)?|isFocusOwner|getFocusOwner|isFocused|KeyboardFocusManager|toFront|postEvent"
        + "|getSystemClipboard|java\\.awt\\.Robot)\\b");

    /** Files that use one of the words and are harmless beside other JVMs; the reason is on each line. */
    private static final java.util.List<String> DESKTOP_WORDS_HARMLESS = java.util.Arrays.asList(
        "testEveryTestIsInTheBattery.java", // this check names the words
        "testEditorSurfaceRules.java", // getSystemClipboard is text it searches production source for
        "testNoSetupEditWhileARouteRuns.java", // toFront on its own window; nothing asks who has the keyboard
        "RouteListDoors.java", // postEvent puts a mouse event on its own JVM's queue
        "testRightClickMenuTipsCanBeHidden.java", // the same: its own JVM's queue
        "SettingsWindow.java", // waits a bounded time for its own window's focus and goes on either way
        "testRouteEditorValidation.java", // asks the window's own most recent focus owner; swaps the manager in its JVM
        "testTheLocomotiveSettingsWindow.java", // reads KeyboardFocusManager's traversal-key constants
        "testTheUsageChartShowsWhatTheLocomotivesRan.java"); // asserts a segment is not the focus owner: true anywhere

    /**
     * A test that asks which window has the keyboard, or touches the system clipboard, belongs in serial-lane.txt:
     * another JVM's window or copy changes the answer.  Every file under test/ that uses the header's words is in the
     * lane or on `DESKTOP_WORDS_HARMLESS`.
     *
     * MUTATION: put `java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();` in a test class that is in neither
     * list and this fails naming it.
     */
    @Test
    public void testEveryTestThatReadsTheDesktopIsInTheSerialLane() throws Exception
    {
        java.util.Set<String> lane = new java.util.HashSet<>();

        for (String line : Files.readAllLines(new File("docs/tools/serial-lane.txt").toPath(), StandardCharsets.UTF_8))
        {
            String name = line.replaceAll("#.*", "").trim();

            if (!name.isEmpty()) lane.add(name);
        }

        List<String> unlisted = new ArrayList<>();

        for (String folder : new String[] {"core", "ui", "regression", "support", "unit"})
        {
            for (File file : filesIn(new File("test/" + folder)))
            {
                String name = file.getName();

                if (!name.endsWith(".java") || DESKTOP_WORDS_HARMLESS.contains(name) || lane.contains(qualified(file)))
                    continue;

                for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8))
                {
                    String code = line.trim();

                    if (!code.startsWith("*") && !code.startsWith("//") && !code.startsWith("/*")
                        && DESKTOP_WORDS.matcher(code).find())
                    {
                        unlisted.add(folder + "/" + name);

                        break;
                    }
                }
            }
        }

        assertEquals(unlisted, new ArrayList<String>(),
            "these use the keyboard focus or the system clipboard, which belong to the whole desktop, so another JVM's"
            + " window or copy changes what they see.  Add each to docs/tools/serial-lane.txt, or to"
            + " DESKTOP_WORDS_HARMLESS with the reason it does not care: " + unlisted);

        for (String name : lane)
        {
            assertTrue(exists(name.substring(name.lastIndexOf('.') + 1)), "serial-lane.txt names " + name + ", which is not a test class");
        }
    }

    private boolean excused(String name)
    {
        for (String[] each : DELIBERATELY_OUT)
        {
            if (each[0].equals(name)) return true;
        }

        return false;
    }

    private boolean exists(String name)
    {
        for (String folder : new String[] {"core", "ui", "regression", "support", "unit"})
        {
            for (File file : filesIn(new File("test/" + folder))) if (file.getName().equals(name + ".java")) return true;
        }

        return false;
    }

    /** The files in a folder of test/, and in test/unit those in its package folders too. */
    private static List<File> filesIn(File folder)
    {
        List<File> out = new ArrayList<>();
        File[] files = folder.listFiles();

        for (File file : files == null ? new File[0] : files)
        {
            if (!file.isDirectory()) out.add(file);
            else if (file.getPath().replace('\\', '/').startsWith("test/unit/")) out.addAll(filesIn(file));
        }

        return out;
    }

    /** A test file's class: test/core/testX.java is core.testX, and test/unit/org/x/testY.java is org.x.testY. */
    private static String qualified(File file)
    {
        return file.getPath().replace('\\', '/').replaceAll("^test/(unit/(?=.*/))?|\\.java$", "").replace('/', '.');
    }
    /**
     * The build file with everything between comment delimiters removed, deliberately crude (blanking spans rather than
     * parsing XML).  An unterminated comment swallows the rest of the file, as ant would.
     */
    private static String withoutXmlComments(String xml)
    {
        StringBuilder out = new StringBuilder();

        int at = 0;

        while (true)
        {
            int opens = xml.indexOf("<!--", at);

            if (opens < 0)
            {
                return out.append(xml.substring(at)).toString();
            }

            out.append(xml, at, opens);

            int closes = xml.indexOf("-->", opens);

            if (closes < 0) return out.toString();

            at = closes + 3;
        }
    }



    /**
     * Whether an annotation line is one TestNG acts on, by name rather than by import (this reads source): every
     * annotation in `org.testng.annotations` that can sit on a method, fully-qualified or not.
     */
    private static boolean isTestNGAnnotation(String line)
    {
        String name = line.substring(1);

        int bracket = name.indexOf('(');

        if (bracket >= 0) name = name.substring(0, bracket);

        name = name.trim();

        int dot = name.lastIndexOf('.');

        if (dot >= 0) name = name.substring(dot + 1);

        for (String known : TESTNG_METHOD_ANNOTATIONS)
        {
            if (known.equals(name)) return true;
        }

        return false;
    }

    /** Every `org.testng.annotations` name that can sit on a method. */
    private static final String[] TESTNG_METHOD_ANNOTATIONS = {
        "Test", "BeforeSuite", "AfterSuite", "BeforeTest", "AfterTest", "BeforeGroups",
        "AfterGroups", "BeforeClass", "AfterClass", "BeforeMethod", "AfterMethod",
        "DataProvider", "Factory", "Listeners", "Parameters",
    };
}
