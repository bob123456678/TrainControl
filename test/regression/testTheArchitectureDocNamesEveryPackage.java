package regression;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * The architecture doc keeps up with `src/` (FR-342): its Packages section lists each package of
 * `src/org/traincontrol` that holds a `.java` file, one `- `pkg`` line each, and every package it names anywhere
 * (`gui.util` in `gui.util.Dialogs`) is still a folder there.
 */
public class testTheArchitectureDocNamesEveryPackage
{
    private static final String DOC = "docs/architecture.md", ROOT = "src/org/traincontrol";

    private static final Pattern LISTED = Pattern.compile("^- `([a-z][\\w.]*)`");

    private static final Pattern CODE = Pattern.compile("`([^`]+)`");

    /**
     * The Packages section lists exactly the packages of `src/`, so a new package is placed in the doc on purpose.
     *
     * MUTATION: add `src/org/traincontrol/gui/fresh/package-info.java`, or remove the `gui.util` line from the doc, and
     * this fails naming the package.
     */
    @Test
    public void testThePackageListMatchesTheSource() throws IOException
    {
        Set<String> listed = listed(doc()), packages = folders(true);
        Set<String> missing = new TreeSet<>(packages), gone = new TreeSet<>(listed);

        missing.removeAll(listed);
        gone.removeAll(packages);

        assertTrue(missing.isEmpty(), "packages of " + ROOT + " that the Packages section of " + DOC + " does not "
            + "list; add a line for each under its layer: " + missing);
        assertTrue(gone.isEmpty(), "the Packages section of " + DOC + " lists packages " + ROOT + " no longer has: "
            + gone);
    }

    /**
     * No package the doc names, in a list or in passing, has left `src/`.
     *
     * MUTATION: write `gui.gone.Thing` in backquotes anywhere in the doc and this fails naming `gui.gone`.
     */
    @Test
    public void testTheDocNamesNoPackageThatIsGone() throws IOException
    {
        Set<String> folders = folders(false), gone = new TreeSet<>(named(doc(), folders));

        gone.removeAll(folders);

        assertTrue(gone.isEmpty(), DOC + " names packages that " + ROOT + " no longer has: " + gone);
    }

    /**
     * The reading itself, on a fixture: only the Packages section's list lines count as listed, and a named package is
     * the lower-case start of a code span, on one line outside a fence, whose first segment is a top package of `src/`.
     *
     * MUTATION: stop `listed` at a `### ` heading, let `named` keep a capitalized segment, or read the spans of the
     * lines joined, and this fails.
     */
    @Test
    public void testTheReadingOfTheDoc()
    {
        List<String> fixture = Arrays.asList("## 1. Layers", "```", "gui", "```", "- `util` above", "## 2. Packages",
            "### Layer 1", "- `base`: devices", "- `gui.util` (2 files)", "## 3. Doors", "- `model` below",
            "`gui.util.Dialogs.owner` `org.traincontrol.base.DeviceTile` `core.testX` `docs/x.md` `gui.gone.Thing`");

        assertEquals(listed(fixture), new TreeSet<>(Arrays.asList("base", "gui.util")));
        assertEquals(named(fixture, new TreeSet<>(Arrays.asList("base", "gui", "gui.util", "model", "util"))),
            new TreeSet<>(Arrays.asList("base", "gui.gone", "gui.util", "model", "util")));
    }

    private static List<String> doc() throws IOException
    {
        return Files.readAllLines(new File(DOC).toPath(), StandardCharsets.UTF_8);
    }

    /** The packages under ROOT, dotted: with `javaOnly`, the folders that hold a `.java` file, else every folder. */
    private static Set<String> folders(boolean javaOnly) throws IOException
    {
        Path root = new File(ROOT).toPath();

        try (Stream<Path> all = Files.walk(root))
        {
            return all.filter(path -> javaOnly ? path.toString().endsWith(".java") : Files.isDirectory(path))
                .map(path -> root.relativize(javaOnly ? path.getParent() : path).toString())
                .map(name -> name.replace(File.separatorChar, '.'))
                .filter(name -> !name.isEmpty()).collect(Collectors.toCollection(TreeSet::new));
        }
    }

    /** The `- `pkg`` lines of the section whose `## ` heading names Packages. */
    private static Set<String> listed(List<String> doc)
    {
        Set<String> listed = new TreeSet<>();
        boolean in = false;

        for (String line : doc)
        {
            if (line.startsWith("## ")) in = line.contains("Packages");

            Matcher item = LISTED.matcher(line);

            if (in && item.find()) listed.add(item.group(1));
        }

        return listed;
    }

    /** Each code span's leading lower-case segments, `org.traincontrol.` dropped, if it starts with a top package. */
    private static Set<String> named(List<String> doc, Set<String> folders)
    {
        Set<String> tops = folders.stream().map(name -> name.split("\\.")[0]).collect(Collectors.toSet());
        Set<String> named = new TreeSet<>();

        for (String line : doc)
        {
            Matcher span = CODE.matcher(line.startsWith("```") ? "" : line);

            while (span.find())
            {
                String text = span.group(1).replaceFirst("^org\\.traincontrol\\.", "");

                if (!text.matches("[a-z]\\w*(\\.\\w+)*(\\(\\))?")) continue;

                StringBuilder pkg = new StringBuilder();

                for (String segment : text.split("\\."))
                {
                    if (!Character.isLowerCase(segment.charAt(0))) break;
                    pkg.append(pkg.length() == 0 ? "" : ".").append(segment);
                }

                if (tops.contains(pkg.toString().split("\\.")[0])) named.add(pkg.toString());
            }
        }

        return named;
    }
}
