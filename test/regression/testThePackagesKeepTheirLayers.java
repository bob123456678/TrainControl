package regression;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * The packages keep their layers (FR-339): each package of `src/` sits on a layer of `LAYERS` and may use only the
 * layers below it; a class always may use its own package, and the entry (the default package) everything.  The scan
 * reads every `.java` file of `src/` with its comments, strings and chars stripped.  An edge is a token
 * `org.traincontrol.<package>.<Class>` (an import, an import static or a qualified name in code), from the file's
 * top-level class to the first capitalized segment; simple names are not resolved, since without an import they can
 * only reach their own package.
 *
 * `BASELINE` holds the forbidden edges that exist today, `from -> to` without the `org.traincontrol.` prefix.  Any
 * other forbidden edge fails, and so does a line that no longer occurs, so every fix lowers the baseline in its own
 * commit.  Its `pin windowNamedOutsideGui N` line is the number of classes outside `gui` whose text names
 * TrainControlUI, held exactly; an `allowed from -> to   (reason)` line is an edge kept on purpose, and fails once gone.
 */
public class testThePackagesKeepTheirLayers
{
    private static final String BASELINE = "test/regression/layers.baseline";

    /** Layer 1 (the model, and the API samples nothing else may use) up to layer 6 (the window). */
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

    private static final Pattern TOKEN = Pattern.compile("\\borg\\.traincontrol((?:\\.[a-z]\\w*)*)\\.([A-Z]\\w*)");

    private static final Pattern WILDCARD = Pattern.compile("\\bimport\\s+org\\.traincontrol(?:\\.[a-z]\\w*)*\\.\\*");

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
     * The scan itself, on a fixture: comments, strings and chars are stripped (an escaped quote and a quote char
     * included), an import static and a qualified name in a nested class count from the file's class, and an allowed
     * import does not count.
     *
     * MUTATION: stop `strip` skipping an escaped character in a literal, or make `Scan.file` name the edge after the
     * token's last capitalized segment, and this fails.
     */
    @Test
    public void testTheScanReadsOnlyCode()
    {
        Scan fixture = new Scan();

        fixture.file("src/org/traincontrol/gui/widgets/Fixture.java", "package org.traincontrol.gui.widgets;\n"
            + "import org.traincontrol.gui.util.TooltipText;\n"
            + "import static org.traincontrol.gui.TrainControlUI.KeyShortcuts.go;\n"
            + "/* org.traincontrol.gui.app.InComment */ // org.traincontrol.gui.app.InLineComment\n"
            + "class Fixture\n{\n    char quote = '\"';\n    String s = \"a\\\" org.traincontrol.gui.app.InString\";\n"
            + "    class Inner\n    {\n        Object o = org.traincontrol.gui.route.RouteTable.Row.KEY;\n    }\n}\n");

        assertEquals(fixture.edges.keySet(), new TreeSet<>(Arrays.asList("gui.widgets.Fixture -> gui.TrainControlUI",
            "gui.widgets.Fixture -> gui.route.RouteTable")), "the fixture's forbidden edges");
        assertEquals(fixture.edges.get("gui.widgets.Fixture -> gui.route.RouteTable"), "src/org/traincontrol/gui/"
            + "widgets/Fixture.java:11: org.traincontrol.gui.route.RouteTable (gui.widgets may use only gui.util and the "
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
                assertTrue(baseline.edges.add(line), BASELINE + " holds a line twice: " + line);
            }
        }

        assertTrue(baseline.pin >= 0, BASELINE + " has no '" + PIN + "N' line");
        return baseline;
    }

    private Scan scan() throws Exception
    {
        if (src != null) return src;

        src = new Scan();

        List<Path> files;

        try (Stream<Path> walk = Files.walk(new File("src").toPath()))
        {
            files = walk.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }

        assertFalse(files.isEmpty(), "no .java file under src: run from the project folder");

        for (Path file : files)
            src.file(file.toString().replace('\\', '/'), new String(Files.readAllBytes(file), StandardCharsets.UTF_8));

        return src;
    }

    /** What a scan finds: each forbidden edge with where it is first named, and the other failures' material. */
    private static class Scan
    {
        final Map<String, String> edges = new TreeMap<>();
        final List<String> unlisted = new ArrayList<>(), wildcards = new ArrayList<>();
        final Set<String> windowNamers = new TreeSet<>();

        /** One file of `src/`, at `path`. */
        void file(String path, String source)
        {
            String dir = path.substring("src/".length(), path.lastIndexOf('/') + 1).replace('/', '.');
            String pkg = shortName(dir.isEmpty() ? "" : dir.substring(0, dir.length() - 1));
            String from = (pkg.isEmpty() ? "" : pkg + ".") + path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
            String text = strip(source);

            if (!pkg.isEmpty() && layer(pkg) == 0) unlisted.add(path + ": " + pkg);
            if (!pkg.equals("gui") && WINDOW.matcher(text).find()) windowNamers.add(from);

            Matcher wildcard = WILDCARD.matcher(text);

            while (wildcard.find()) wildcards.add(path + ":" + lineOf(text, wildcard.start()) + ": " + wildcard.group());

            Matcher token = TOKEN.matcher(text);

            while (token.find())
            {
                String to = token.group(1).isEmpty() ? "org.traincontrol" : token.group(1).substring(1);
                String where = path + ":" + lineOf(text, token.start()) + ": " + token.group();

                if (layer(to) == 0) unlisted.add(where + ": " + to);
                else if (layer(pkg) > 0 && !allowed(pkg, to))
                    edges.putIfAbsent(from + " -> " + to + "." + token.group(2), where + " (" + rule(pkg) + ")");
            }
        }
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
        if (from.isEmpty() || from.equals(to)) return true;

        int f = layer(from), t = layer(to);

        if (f == FEATURE && t == FEATURE) return from.equals(EDITOR) && EDITOR_USES.contains(to);
        if (to.equals("examples")) return false;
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

    /** The source with comments, string literals and char literals blanked; line breaks are kept, for line numbers. */
    private static String strip(String source)
    {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0, n = source.length();

        while (i < n)
        {
            char c = source.charAt(i);

            if (source.startsWith("//", i))
            {
                int end = source.indexOf('\n', i);
                i = end < 0 ? n : end;
            }
            else if (source.startsWith("/*", i))
            {
                int end = source.indexOf("*/", i + 2);
                int stop = end < 0 ? n : end + 2;

                out.append(' ');
                for (; i < stop; i++) if (source.charAt(i) == '\n') out.append('\n');
            }
            else if (c == '"' || c == '\'')
            {
                int j = i + 1;

                while (j < n && source.charAt(j) != c && source.charAt(j) != '\n') j += source.charAt(j) == '\\' ? 2 : 1;

                out.append(c).append(c);
                i = Math.min(j + 1, n);
            }
            else
            {
                out.append(c);
                i++;
            }
        }

        return out.toString();
    }
}
