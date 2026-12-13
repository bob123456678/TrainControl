package regression;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * OB-124: every window in the application wears the TrainControl icon.  A window added next month is required to ask,
 * and fails here if it does not.  Read from the source rather than by opening windows, which needs a railway and a
 * display.  And every hand pointer in them is TrainControl's (FR-224).
 *
 * @author Adam
 */
public class testEveryWindowWearsTheIcon
{

    /**
     * The application's look and feel, before this class stands anything up.
     *
     * Adam: *"I still see tests popping up with the small font in the menu bar."*  Every window the APPLICATION owns
     * asks for this in its own constructor, but this class builds a bare Swing window (a `JFrame`, a `JDialog`, a
     * `JOptionPane`), which would be drawn in Metal: different font and insets, not the window the operator sees.
     * `regression.testEveryWindowWearsTheApplicationsLook` holds this in place for every such class.
     */
    @BeforeClass
    public static void theApplicationsLookAndFeel()
    {
        if (!java.awt.GraphicsEnvironment.isHeadless())
        {
            org.traincontrol.gui.widgets.ApplicationLook.installLookAndFeel();
        }
    }
    /** What makes a file a window. */
    private static final String[] WINDOWS = {
        "extends JFrame", "extends javax.swing.JFrame",
        "extends JDialog", "extends javax.swing.JDialog",
        "extends PositionAwareJFrame",
        "new JDialog(", "new javax.swing.JDialog(",
    };

    /** Files that are windows and deliberately do not ask, with the reason. */
    private static final String[][] DELIBERATELY_OUT = {
        {"PositionAwareJFrame",
         "a base class that is never shown by itself - every window extending it asks for the icon, "
         + "and this one has no title bar of its own to put one in"},
    };

    /** MUTATION: taking the call out of any one window fails this and names the file. */
    @Test
    public void testEveryWindowAsksForTheIcon() throws Exception
    {
        List<String> naked = new ArrayList<>();

        int windows = 0;

        for (File source : javaUnder(new File("src")))
        {
            String body = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);

            if (!isAWindow(body)) continue;

            windows++;

            if (excused(source.getName())) continue;

            // The FORM's own code counts as covered: the initComponents block of a GUI-builder window is GENERATED and
            // regenerated whenever the form is opened in the designer, so editing it to call the helper would be put
            // back.
            if (generatedCode(body).contains("setIconImage")) continue;

            if (!withoutGeneratedCode(body).contains("applyWindowIcon")) naked.add(source.getName());
        }

        // A scan run from the wrong directory, or against a `WINDOWS` list nothing matches, finds zero windows and
        // would pass having examined nothing; five is a floor, not a pin on the count.
        assertTrue(windows >= 5,
            "only " + windows + " window classes were found under src/ - the patterns this looks for "
            + "have gone stale, or this ran from the wrong working directory, and it is now checking "
            + "almost nothing");

        assertTrue(naked.isEmpty(),
            "these windows never ask for the application's icon, so they open with Java's: " + naked
            + ". One call - ApplicationLook.applyWindowIcon(window) - is all it takes, and the reason "
            + "this test exists is that four windows were missing it and nobody could see that from "
            + "the code");
    }

    /**
     * And the incantation is written in ONE place, so adding a window means calling it, not remembering a line nobody
     * wrote down as a rule.
     *
     * MUTATION: spelling the resource out again in any window fails this.
     */
    @Test
    public void testTheIconIsLoadedInOnePlaceOnly() throws Exception
    {
        List<String> spelling = new ArrayList<>();

        int namesIt = 0;

        for (File source : javaUnder(new File("src")))
        {
            String body = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);

            // Hand-written code only: a designer window carries the icon as a form property, and the block that sets it
            // is regenerated from the .form.
            String written = withoutGeneratedCode(body);

            if (!written.contains("locicon.png")) continue;

            namesIt++;

            // The one place that is allowed to name it is the helper's own file.
            if (written.contains("public static void applyWindowIcon(")) continue;

            spelling.add(source.getName());
        }

        // A positive control: the resource name has to turn up SOMEWHERE (the helper's own file, at least), or a scan
        // finding zero mentions proves the pattern has gone stale.
        assertTrue(namesIt >= 1,
            "no file under src/ mentions locicon.png at all - the resource was renamed, or this ran "
            + "from the wrong directory, and this test can no longer tell a violation from nothing to "
            + "look at");

        assertTrue(spelling.isEmpty(),
            "these files load the window icon for themselves rather than calling applyWindowIcon: "
            + spelling + ". That is how the rule came to be written seven times and missed four, "
            + "which is OB-124");
    }

    /**
     * The icon a form sets is found: a resource path read against the wrong class finds nothing, and the window opens
     * with Java's icon.
     *
     * MUTATION: `LayoutEditor.class.getResource("resources/locicon.png")` in LayoutEditor's generated setIconImage line fails this.
     */
    @Test
    public void testEveryIconAFormSetsIsFound() throws Exception
    {
        Pattern asked = Pattern.compile("setIconImage\\([^;]*?(\\w+)\\.class\\.getResource\\(\"([^\"]+)\"\\)");
        int icons = 0;
        List<String> missing = new ArrayList<>();

        for (File source : javaUnder(new File("src")))
        {
            String body = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);

            for (Matcher set = asked.matcher(generatedCode(body)); set.find(); icons++)
            {
                Class<?> owner = classNamed(set.group(1), body);

                if (owner == null || owner.getResource(set.group(2)) == null) missing.add(source.getName());
            }
        }

        // A floor, not a pin: four forms set the icon today.
        assertTrue(icons >= 3, "only " + icons + " forms set an icon: the pattern has gone stale or this ran from the "
            + "wrong directory");
        assertTrue(missing.isEmpty(), "these forms load an icon that is not there, so they open with Java's: " + missing);
    }

    /** A class a file names by its simple name: in the file's own package, or imported. */
    private static Class<?> classNamed(String simple, String body)
    {
        Matcher imported = Pattern.compile("import\\s+([\\w.]+\\." + simple + ");").matcher(body);
        Matcher pkg = Pattern.compile("package\\s+([\\w.]+);").matcher(body);
        String name = imported.find() ? imported.group(1) : (pkg.find() ? pkg.group(1) + "." : "") + simple;

        try
        {
            return Class.forName(name, false, testEveryWindowWearsTheIcon.class.getClassLoader());
        }
        catch (ClassNotFoundException e)
        {
            return null;
        }
    }

    /**
     * A dialog built inline is a window too, and is asked about ONE AT A TIME: asked per FILE, one `applyWindowIcon`
     * anywhere in TrainControlUI.java would excuse every window built in it (OB-124).
     *
     * MUTATION: adding a `new JDialog(...)` with no icon call after it fails this.
     */
    @Test
    public void testEveryInlineDialogAsksForItself() throws Exception
    {
        List<String> naked = new ArrayList<>();

        int sites = 0;

        for (File source : javaUnder(new File("src")))
        {
            String body = withoutGeneratedCode(
                new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));

            for (String made : new String[] {"new JDialog(", "new javax.swing.JDialog("})
            {
                for (int at = body.indexOf(made); at >= 0; at = body.indexOf(made, at + 1))
                {
                    sites++;

                    // Within reach of the construction, which is where a window is dressed.
                    String after = body.substring(at, Math.min(body.length(), at + REACH));

                    if (!after.contains("applyWindowIcon")) naked.add(source.getName());
                }
            }
        }

        // Two inline `new JDialog(` sites exist today. A scan finding none - wrong directory, or the
        // construction moved to a different spelling - would pass this having examined nothing.
        assertTrue(sites >= 1,
            "no inline `new JDialog(...)` construction was found anywhere under src/ - this ran from "
            + "the wrong directory, or the pattern this looks for has gone stale");

        assertTrue(naked.isEmpty(),
            "these dialogs are built without asking for the application's icon, so they open with "
            + "Java's: " + naked + ". A dialog does not reliably inherit its owner's icon, which is "
            + "what made OB-124 invisible from the code");
    }

    /**
     * Every hand pointer is TrainControl's, `HandPointer.cursor()` (FR-224): Java's own hand is the jagged one on
     * Java 8.  The GUI builder's code is not ours to edit; its windows set the hand again after `initComponents()`.
     *
     * MUTATION: setting `Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)` back in `AutonomyLocomotiveStatus` fails this.
     */
    @Test
    public void testEveryHandPointerIsTheApplications() throws Exception
    {
        List<String> own = new ArrayList<>();
        boolean sawTheHand = false;

        for (File source : javaUnder(new File("src")))
        {
            if (source.getName().equals("HandPointer.java"))
            {
                sawTheHand = true;
                continue;
            }
            String body = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);

            if (withoutGeneratedCode(body).contains("HAND_CURSOR")) own.add(source.getName());
        }
        assertTrue(sawTheHand, "HandPointer.java was not found under src/: this ran from the wrong directory");
        assertTrue(own.isEmpty(), "these files set Java's own hand pointer, which is jagged on Java 8, instead of "
            + "HandPointer.cursor(): " + own);
    }

    /**
     * A hand the GUI builder sets, `name.setCursor(new java.awt.Cursor(java.awt.Cursor.HAND_CURSOR))`, is set again
     * outside the generated code of the same file as `name.setCursor(HandPointer.cursor())` (FR-224).
     *
     * MUTATION: take `linkLabel.setCursor(HandPointer.cursor())` out of `AboutPanel`'s constructor, and this fails naming it.
     */
    @Test
    public void testEveryHandTheFormSetsIsReplaced() throws Exception
    {
        Pattern formsHand = Pattern.compile(NOT_A_NAME + "((?:\\w+\\.)?)"
            + Pattern.quote("setCursor(new java.awt.Cursor(java.awt.Cursor.HAND_CURSOR))"));
        List<String> left = new ArrayList<>();
        int hands = 0;

        for (File source : javaUnder(new File("src")))
        {
            String body = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
            Matcher set = formsHand.matcher(generatedCode(body));

            while (set.find())
            {
                hands++;
                String ours = set.group(1) + "setCursor(HandPointer.cursor())";

                if (!Pattern.compile(NOT_A_NAME + Pattern.quote(ours)).matcher(withoutGeneratedCode(body)).find())
                {
                    left.add(source.getName() + " needs " + ours);
                }
            }
        }

        // A floor, not a pin: About's two links are form hands today.
        assertTrue(hands >= 1, "no form sets a hand pointer: the pattern has gone stale or this ran from the wrong "
            + "directory");
        assertTrue(left.isEmpty(), "these hands set by a form are never replaced by TrainControl's, so they show Java's "
            + "own, jagged on Java 8: " + left);
    }

    /** So `name.setCursor` is not matched inside `othername.setCursor` or `x.name.setCursor`. */
    private static final String NOT_A_NAME = "(?<![\\w.])";

    /** How far after a dialog is constructed its icon call may sit. */
    private static final int REACH = 900;

    /** Everything between GEN-BEGIN and GEN-END, which belongs to the GUI builder and not to us. */
    private String generatedCode(String body)
    {
        StringBuilder out = new StringBuilder();

        for (int at = body.indexOf("GEN-BEGIN"); at >= 0; at = body.indexOf("GEN-BEGIN", at + 1))
        {
            int end = body.indexOf("GEN-END", at);

            out.append(body, at, end < 0 ? body.length() : end);

            if (end < 0) break;
        }

        return out.toString();
    }

    /** The file with its generated blocks removed, so a check reads what a person actually wrote. */
    private String withoutGeneratedCode(String body)
    {
        StringBuilder out = new StringBuilder();

        int from = 0;

        while (true)
        {
            // The NetBeans markers, not the words: a javadoc that names GEN-BEGIN must not hide the rest of its file.
            int at = body.indexOf("//GEN-BEGIN:", from);

            if (at < 0) break;

            int end = body.indexOf("//GEN-END:", at);

            if (end < 0) break;

            out.append(body, from, at);

            from = end;
        }

        out.append(body.substring(from));

        return out.toString();
    }

    private boolean isAWindow(String body)
    {
        for (String mark : WINDOWS)
        {
            if (body.contains(mark)) return true;
        }

        return false;
    }

    private boolean excused(String fileName)
    {
        for (String[] out : DELIBERATELY_OUT)
        {
            if (fileName.equals(out[0] + ".java")) return true;
        }

        return false;
    }

    private List<File> javaUnder(File dir) throws Exception
    {
        List<File> found = new ArrayList<>();

        File[] children = dir.listFiles();

        if (children == null) return found;

        for (File child : children)
        {
            if (child.isDirectory()) found.addAll(javaUnder(child));
            else if (child.getName().endsWith(".java")) found.add(child);
        }

        return found;
    }
}
