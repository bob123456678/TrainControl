package regression;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.SourceOf;

/**
 * The packages keep their layers (FR-339): each package of `src/` sits on a layer of `LAYERS` and may use only the
 * layers below it; a class always may use its own package, and the entry (the default package) everything else.  The
 * scan reads every `.java` file of `src/` with its comments, strings and chars blanked.  An edge is a token
 * `org.traincontrol.<package>.<Class>` (an import, an import static or a qualified name in code, spaces and line breaks
 * between its segments allowed), from the file's top-level class to the first capitalized segment; simple names are not
 * resolved, since without an import they can only reach their own package.
 *
 * `BASELINE` holds the forbidden edges that exist today, sorted, `from -> to` without the `org.traincontrol.` prefix.
 * Any other forbidden edge fails, and so does a line that no longer occurs, so every fix lowers the baseline in its own
 * commit.  Its `pin windowNamedOutsideGui N` line is the number of classes outside `gui` whose text names
 * TrainControlUI, held exactly; an `allowed from -> to   (reason)` line is an edge kept on purpose, and fails once
 * gone.
 */
public class testThePackagesKeepTheirLayers
{
    private static final String BASELINE = "test/regression/layers.baseline";

    /** Layer 1 (the model) up to layer 6 (the window); `examples` is on layer 1, but no package may use the samples. */
    private static final String[] LAYERS = {
        "automation automationui base base.udp marklin marklin.file marklin.udp model util resources examples",
        "gui.util",
        "gui.widgets",
        "gui.layout",
        "gui.autonomy gui.autonomyeditor gui.layouteditor gui.route gui.locomotive gui.accessory gui.app",
        "gui"};

    private static final int MODEL = 1, FEATURE = 5;

    /** What each layer of `LAYERS` may use besides its own package, for the failure messages. */
    private static final String[] MAY_USE = {"only the model", "only the model", "only gui.util and the model",
        "only gui.widgets, gui.util and the model", "only gui.layout, gui.widgets, gui.util and the model",
        "the features, gui.layout, gui.widgets, gui.util and the model"};

    /** The one feature that may use others, and which. */
    private static final String EDITOR = "gui.autonomyeditor";

    private static final List<String> EDITOR_USES = Arrays.asList("gui.autonomy", "gui.layouteditor");

    /**
     * Loops inside the model, cut by FR-343 (D499, D500), that stay cut.
     *
     * MUTATION: import `automation.Layout` in `base.Route` again, and this fails.
     */
    private static final List<String> CLOSED_LOOPS = Arrays.asList("base automation", "util marklin.file");

    private static final Pattern TOKEN = Pattern.compile(
        "\\borg\\s*\\.\\s*traincontrol((?:\\s*\\.\\s*[a-z]\\w*)*)\\s*\\.\\s*([A-Z]\\w*)");

    private static final Pattern WILDCARD = Pattern.compile(
        "\\bimport\\s+org\\s*\\.\\s*traincontrol(?:\\s*\\.\\s*[a-z]\\w*)*\\s*\\.\\s*\\*");

    private static final Pattern LITERAL = Pattern.compile("\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'");

    private static final Pattern WINDOW = Pattern.compile("\\bTrainControlUI\\b");

    private static final String PIN = "pin windowNamedOutsideGui ";

    private static final Pattern EDGE_LINE = Pattern.compile("(\\S+) -> (\\S+)");

    private static final Pattern ALLOWED_LINE = Pattern.compile("allowed (\\S+) -> (\\S+)\\s+\\((.+)\\)");

    /** The scan of `src/`, made once by `scan()`. */
    private Scan src;

    /**
     * Every package of `src/`, and every package an edge reaches, is on a layer.
     *
     * MUTATION: add `src/org/traincontrol/gui/fresh/Fresh.java` (package `org.traincontrol.gui.fresh`) and this fails
     * naming the file and asking for the package in `LAYERS`.
     */
    @Test
    public void testEveryPackageHasALayer() throws Exception
    {
        assertTrue(scan().unlisted.isEmpty(), "packages the layer table does not list, place each on purpose in "
            + "LAYERS of testThePackagesKeepTheirLayers: " + src.unlisted);
    }

    /**
     * No `org.traincontrol` package is imported with a wildcard: the scan could not see what it brings in.
     *
     * MUTATION: add `import org.traincontrol.util.*;` to `gui/util/OnMouse.java` and this fails naming the file.
     */
    @Test
    public void testNoWildcardImportOfOurPackages() throws Exception
    {
        assertTrue(scan().wildcards.isEmpty(), "wildcard imports of our packages, which the layer scan cannot see "
            + "through; import each class by name: " + src.wildcards);
    }

    /**
     * A forbidden edge that the baseline does not hold fails, naming the file, the token and the rule.
     *
     * MUTATION: add `import org.traincontrol.gui.TrainControlUI;` to `gui/util/OnMouse.java` and this fails with
     * "gui.util may use only the model".
     */
    @Test
    public void testNoNewEdgeCrossesTheLayers() throws Exception
    {
        Baseline baseline = readBaseline();
        List<String> fresh = new ArrayList<>();

        for (Map.Entry<String, String> edge : scan().edges.entrySet())
        {
            if (!baseline.edges.contains(edge.getKey()) && !baseline.allowed.contains(edge.getKey()))
                fresh.add(edge.getValue());
        }

        assertTrue(fresh.isEmpty(), "edges across the layers that " + BASELINE + " does not hold; move the code to "
            + "the layer it belongs on (a feature reaches the window through its Main) rather than add a line: " + fresh);
    }

    /**
     * Every baseline line and every allowed line still occurs, so the baseline only shrinks and is kept exact.
     *
     * MUTATION: add `gui.util.OnMouse -> gui.TrainControlUI` to the baseline, or an `allowed` line for an edge the
     * source lacks, and this fails naming the line.
     */
    @Test
    public void testEveryBaselineLineStillOccurs() throws Exception
    {
        Baseline baseline = readBaseline();
        Map<String, String> edges = scan().edges;
        List<String> gone = new ArrayList<>();

        for (String line : baseline.edges) if (!edges.containsKey(line)) gone.add(line);
        for (String line : baseline.allowed) if (!edges.containsKey(line)) gone.add("allowed " + line);

        assertTrue(gone.isEmpty(), "remove these lines from " + BASELINE + ", the edge is gone: " + gone);
    }

    /**
     * The classes outside `gui` that name TrainControlUI stay exactly at the pin: more fails, and fewer asks for the pin
     * to be lowered to the new figure.
     *
     * MUTATION: raise or lower the `pin windowNamedOutsideGui` line of the baseline by one and this fails.
     */
    @Test
    public void testTheWindowIsNamedOnlyWherePinned() throws Exception
    {
        int pin = readBaseline().pin;
        Set<String> windowNamers = scan().windowNamers;
        int named = windowNamers.size();

        assertFalse(named > pin, named + " classes outside gui name TrainControlUI, over the pin of " + pin + " in "
            + BASELINE + ": reach the window through the feature's Main instead.  The classes: " + windowNamers);
        assertFalse(named < pin, named + " classes outside gui name TrainControlUI, under the pin of " + pin
            + ": lower the pin line in " + BASELINE + " to " + named);
    }

    /**
     * The scan itself, on a fixture: comments, strings and chars are blanked (an escaped quote and a quote char
     * included), an import static and a qualified name in a nested class count from the file's class, spaces, a comment
     * and a line break between a name's segments do not hide it, and an allowed import does not count.
     *
     * MUTATION: stop `LITERAL` skipping an escaped character, take the `\s*` out of `TOKEN`, or make `Scan.file` name
     * the edge after the token's last capitalized segment, and this fails.
     */
    @Test
    public void testTheScanReadsOnlyCode()
    {
        Scan fixture = new Scan();

        fixture.file("src/org/traincontrol/gui/widgets/Fixture.java", SourceOf.withoutComments(
            "package org.traincontrol.gui.widgets;\n"
            + "import org.traincontrol.gui.util.TooltipText;\n"
            + "import static org.traincontrol.gui.TrainControlUI.KeyShortcuts.go;\n"
            + "import org . traincontrol . gui . app . /* a */ AppMain;\n"
            + "/* org.traincontrol.gui.app.InComment */ // org.traincontrol.gui.app.InLineComment\n"
            + "class Fixture\n{\n    char quote = '\"';\n    String s = \"a\\\" org.traincontrol.gui.app.InString\";\n"
            + "    class Inner\n    {\n        Object o = org.traincontrol.gui.route\n"
            + "            .RouteTable.Row.KEY;\n    }\n}\n"));

        assertEquals(fixture.edges.keySet(), new TreeSet<>(Arrays.asList("gui.widgets.Fixture -> gui.TrainControlUI",
            "gui.widgets.Fixture -> gui.app.AppMain", "gui.widgets.Fixture -> gui.route.RouteTable")),
            "the fixture's forbidden edges");
        assertEquals(fixture.edges.get("gui.widgets.Fixture -> gui.route.RouteTable"), "src/org/traincontrol/gui/"
            + "widgets/Fixture.java:12: org.traincontrol.gui.route.RouteTable (gui.widgets may use only gui.util and the "
            + "model)");
        assertEquals(fixture.windowNamers, new TreeSet<>(Arrays.asList("gui.widgets.Fixture")));
        assertTrue(fixture.unlisted.isEmpty() && fixture.wildcards.isEmpty(), fixture.unlisted + " " + fixture.wildcards);
    }

    private static class Baseline
    {
        final Set<String> edges = new TreeSet<>(), allowed = new TreeSet<>();
        int pin = -1;
    }

    private Baseline readBaseline() throws Exception
    {
        Baseline baseline = new Baseline();
        String last = "";

        for (String line : Files.readAllLines(new File(BASELINE).toPath(), StandardCharsets.UTF_8))
        {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;

            Matcher allowed = ALLOWED_LINE.matcher(line);

            if (line.startsWith(PIN))
            {
                assertEquals(baseline.pin, -1, BASELINE + " has a second pin line: " + line);
                baseline.pin = Integer.parseInt(line.substring(PIN.length()).trim());
            }
            else if (allowed.matches())
            {
                assertTrue(baseline.allowed.add(allowed.group(1) + " -> " + allowed.group(2)), "twice: " + line);
            }
            else
            {
                assertTrue(EDGE_LINE.matcher(line).matches(), BASELINE + " has a malformed line: " + line);
                assertTrue(line.compareTo(last) > 0, BASELINE + " is out of order or holds a line twice at: " + line);
                baseline.edges.add(line);
                last = line;
            }
        }

        for (String line : baseline.allowed)
            assertFalse(baseline.edges.contains(line), BASELINE + " holds an allowed edge as an edge line too: " + line);

        assertTrue(baseline.pin >= 0, BASELINE + " has no '" + PIN + "N' line");
        return baseline;
    }

    private Scan scan()
    {
        if (src != null) return src;

        src = new Scan();

        for (Map.Entry<String, String> file : SourceOf.code().entrySet()) src.file(file.getKey(), file.getValue());

        return src;
    }

    /** What a scan finds: each forbidden edge with where it is first named, and the other failures' material. */
    private static class Scan
    {
        final Map<String, String> edges = new TreeMap<>();
        final List<String> unlisted = new ArrayList<>(), wildcards = new ArrayList<>();
        final Set<String> windowNamers = new TreeSet<>();

        /** One file of `src/`, at `path`, its comments already blanked (`SourceOf.code()`). */
        void file(String path, String code)
        {
            String dir = path.substring("src/".length(), path.lastIndexOf('/') + 1).replace('/', '.');
            String pkg = shortName(dir.isEmpty() ? "" : dir.substring(0, dir.length() - 1));
            String from = (pkg.isEmpty() ? "" : pkg + ".") + path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
            String text = LITERAL.matcher(code).replaceAll("\"\"");

            if (!pkg.isEmpty() && layer(pkg) == 0) unlisted.add(path + ": " + pkg);
            if (!pkg.equals("gui") && WINDOW.matcher(text).find()) windowNamers.add(from);

            Matcher wildcard = WILDCARD.matcher(text);

            while (wildcard.find())
            {
                String name = squeeze(wildcard.group().substring("import".length()));

                wildcards.add(path + ":" + lineOf(text, wildcard.start()) + ": import " + name);
            }

            Matcher token = TOKEN.matcher(text);

            while (token.find())
            {
                String to = token.group(1).isEmpty() ? "org.traincontrol" : squeeze(token.group(1)).substring(1);
                String where = path + ":" + lineOf(text, token.start()) + ": " + squeeze(token.group());

                if (layer(to) == 0) unlisted.add(where + ": " + to);
                else if (layer(pkg) > 0 && !allowed(pkg, to))
                    edges.putIfAbsent(from + " -> " + to + "." + token.group(2), where + " (" + (CLOSED_LOOPS.contains(
                        pkg + " " + to) ? pkg + " -> " + to + " is a loop FR-343 cut" : rule(pkg)) + ")");
            }
        }
    }

    /** A qualified name without the spaces and line breaks between its segments. */
    private static String squeeze(String name)
    {
        return name.replaceAll("\\s", "");
    }

    private static String shortName(String pkg)
    {
        return pkg.startsWith("org.traincontrol.") ? pkg.substring("org.traincontrol.".length()) : pkg;
    }

    /** The layer of a package, 1 to 6, or 0 when the table does not list it. */
    private static int layer(String pkg)
    {
        for (int i = 0; i < LAYERS.length; i++)
        {
            if (Arrays.asList(LAYERS[i].split(" ")).contains(pkg)) return i + 1;
        }

        return 0;
    }

    private static boolean allowed(String from, String to)
    {
        if (from.equals(to)) return true;
        if (to.equals("examples")) return false;
        if (from.isEmpty()) return true;
        if (CLOSED_LOOPS.contains(from + " " + to)) return false;

        int f = layer(from), t = layer(to);

        if (f == FEATURE && t == FEATURE) return from.equals(EDITOR) && EDITOR_USES.contains(to);
        return t < f || f == MODEL && t == MODEL;
    }

    private static String rule(String from)
    {
        if (from.equals(EDITOR)) return from + " may use only gui.autonomy, gui.layouteditor, gui.layout, gui.widgets, "
            + "gui.util and the model";

        return from + " may use " + MAY_USE[layer(from) - 1];
    }

    private static int lineOf(String text, int at)
    {
        int line = 1;

        for (int i = 0; i < at; i++) if (text.charAt(i) == '\n') line++;

        return line;
    }
}
