package regression;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.SourceOf;

/**
 * Every dialog, question and file chooser in `src/` hangs off a window the user sees (FR-270): one opened with no
 * parent, or from a component's constructor before the component is in a window, hangs off Swing's hidden shared frame
 * and can open under an always-on-top main window, holding every window (OB-522).  A source scan, so it fails at commit
 * time; `support.FaultWatch` catches the same at run time, on the paths the tests drive.
 */
public class testEveryDialogHasARealParent
{
    /** Deliberate cases: {file, text of the call's line, why}. */
    private static final String[][] ALLOWED = {
        {"src/org/traincontrol/gui/Startup.java",
            ".createDialog(null, javax.swing.UIManager.getString(\"OptionPane.messageDialogTitle\"));",
            "a start-up message (also `TrainControl.main`'s failure), shown before or over the start-up notice,"
            + " set always on top itself (OB-480)"},
        {"src/org/traincontrol/gui/Startup.java", "optionPane.createDialog(I18n.t(",
            "the start-up address question, shown while the main window is hidden, set always on top itself"
            + " (OB-480)"},
        {"src/org/traincontrol/examples/FeedbackEvents.java", "showMessageDialog(null,",
            "sample code for API users, which has no window"},
        {"src/org/traincontrol/examples/FullAutonomyExample.java", "showMessageDialog(null,",
            "sample code for API users, which has no window"},
    };

    private static final Pattern CALL = Pattern.compile("(JOptionPane\\s*\\.\\s*show\\w*|\\.\\s*show(?:Save|Open)?Dialog"
        + "|\\.\\s*createDialog|new\\s+(?:javax\\.swing\\.)?JDialog|\\bDialogs\\s*\\.\\s*\\w+)\\s*\\(");

    private static final Pattern METHOD = Pattern.compile("\\b(\\w+)\\s*\\(([^()]*)\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\{");

    private static final Pattern LITERAL = Pattern.compile("\"(?:[^\"\\\\\\n]|\\\\.)*\"|'(?:[^'\\\\\\n]|\\\\.)*'");

    private static final List<String> NOT_METHODS = Arrays.asList("if", "for", "while", "switch", "catch", "synchronized",
        "return", "new");

    /**
     * No dialog call passes null or a freshly made component as its parent (a `Dialogs.option` call as its `main`), nor
     * builds a `JDialog` with no owner.
     *
     * MUTATION: pass null as `LocomotiveCsvImport`'s chooser parent, or as a `Dialogs.yesNo`'s first argument, and this
     * names its line.
     */
    @Test
    public void testNoDialogOpensWithoutAParent()
    {
        List<String> found = new ArrayList<>();

        for (Map.Entry<String, String> file : SourceOf.code().entrySet())
        {
            found.addAll(withoutAParent(file.getKey(), file.getValue()));
        }

        assertTrue(found.isEmpty(), "these dialogs hang off no window, so they can open under an always-on-top main"
            + " window; give them the window that asked, or allow them here with a reason: " + found);
    }

    /**
     * No constructor opens a dialog over its own object, itself or through a method of its class it calls, before that
     * object is in a window: the OB-522 shape.  Listeners and lambdas it registers run later, so they do not count.
     *
     * MUTATION: open `JsonExportPanel`'s chooser over the panel itself, as it did, and this names `save`.
     */
    @Test
    public void testNoConstructorOpensADialogOverItself()
    {
        List<String> found = new ArrayList<>();

        for (Map.Entry<String, String> file : SourceOf.code().entrySet())
        {
            found.addAll(overItself(file.getKey(), file.getValue()));
        }

        assertTrue(found.isEmpty(), "these constructors open a dialog over a component that is in no window yet, so"
            + " it hangs off Swing's hidden shared frame; pass the window that asked: " + found);
    }

    /**
     * Every `Dialogs.yesNo` starts on No, so a reflexive Enter deletes, replaces and discards nothing, except these, by
     * their title.  A new one that takes work away never joins them.
     *
     * MUTATION: pass true at any other question, as at `LocomotiveKeyboardPages.clearCurrentPage`, and this names it.
     */
    @Test
    public void testOnlyTheseQuestionsStartOnYes()
    {
        List<String> found = new ArrayList<>();
        int asked = 0;

        for (Map.Entry<String, String> file : SourceOf.code().entrySet())
        {
            Matcher call = Pattern.compile("\\bDialogs\\s*\\.\\s*yesNo\\s*\\(").matcher(file.getValue());

            while (call.find())
            {
                List<String> given = new ArrayList<>();

                for (int from = call.end(), end; given.size() < 5; from = end + 1)
                {
                    end = argumentEnd(file.getValue(), from);
                    given.add(file.getValue().substring(from, end).trim());
                }

                asked++;
                if (!given.get(4).equals("false")) found.add(SourceOf.nameOf(file.getKey()) + " " + given.get(2) + " " + given.get(4));
            }
        }

        assertTrue(asked >= 40, "the scan read only " + asked + " questions");
        assertEquals(found, Arrays.asList(
            // Nothing in the folder yet; with files it could not read there, it starts on No
            "TrainControlUI.java I18n.t(\"layout.ui.dialogCreateNewTrackDiagram\") unread.isEmpty()",
            // Conditional routes are on: a warning before a start
            "TrainControlUI.java I18n.t(\"ui.dialogConfirm\") true",
            // The timetable from its start again
            "TimetableTab.java I18n.t(\"timetable.ui.dialogConfirmRestart\") true",
            // The home moves here from another station
            "AutonomyEditorPanel.java I18n.t(\"autolayout.ui.dialogSetHomeLocomotive\") true",
            // Yes only where the route is gone and Save would add it back (ui.testTheRouteListShowsWhatRuns)
            "RouteEditorWindow.java I18n.t(\"route.ui.titleRouteMoved\") preselected == 0",
            // A route clicked to run it
            "RouteListPanel.java I18n.t(\"route.ui.dialogExecution\") true"), "a question starts on another button");
    }

    /** The scan finds each shape in text written to have it, and passes over a listener's dialog. */
    @Test
    public void testTheScanSeesEachShape()
    {
        // Built from pieces so the look guard does not take this file for one that opens windows
        final String pane = "JOptionPane.", dialog = "JDialog(";

        assertEquals(withoutAParent("A.java", "void a() { " + pane + "showMessageDialog(null, \"x\"); new " + dialog + "); }"
            + " void b() { fc.showSaveDialog(new JPanel()); " + pane + "showConfirmDialog(frame, \"y\"); }"
            + " void c() { pane.createDialog(title(1, 2)); pane.createDialog(frame, \"t\"); }"
            + " void d() { Dialogs.option(asked, null, \"m\"); Dialogs.message(null, frame, \"m\"); }"
            + " void e() { Dialogs.yesNo(null, frame, \"t\"); Dialogs.yesNo(frame, null, \"t\"); }").size(), 6);

        assertEquals(overItself("P.java", "class P extends JPanel { P(Frame owner) { init(); new " + dialog + "owner, \"t\");"
            + " button.addActionListener(e -> " + pane + "showMessageDialog(this, \"later\")); }"
            + " void init() { if (fc.showSaveDialog(this) != 0) return; Dialogs.option(owner, this, 1); } }").size(),
            2);
    }

    private static List<String> withoutAParent(String path, String source)
    {
        String code = blanked(source);
        List<String> found = new ArrayList<>();
        Matcher call = CALL.matcher(code);

        while (call.find())
        {
            List<String> named = parents(code, call);
            String parent = named.get(named.size() - 1).replaceFirst("^\\(\\s*[\\w.]+\\s*\\)\\s*", "");
            boolean noOwner = call.group(1).startsWith("new") ? parent.isEmpty() || parent.equals("null")
                : parent.equals("null") || parent.startsWith("new ")
                || call.group(1).matches(".*(createDialog|showInputDialog)") && alone(code, call.end());

            if (noOwner && !allowed(path, lineOf(source, call.start()))) found.add(where(path, source, call.start()));
        }

        return found;
    }

    private static List<String> overItself(String path, String source)
    {
        String code = blanked(source);
        String name = path.replaceFirst(".*/", "").replaceFirst("\\.java$", "");
        Map<String, List<int[]>> bodies = new HashMap<>();
        Map<Integer, String> parameters = new HashMap<>();
        Matcher method = METHOD.matcher(code);

        while (method.find())
        {
            if (NOT_METHODS.contains(method.group(1))) continue;

            int open = method.end() - 1;

            bodies.computeIfAbsent(method.group(1), k -> new ArrayList<>()).add(new int[] {open, closing(code, open)});
            parameters.put(open, method.group(2));
        }

        List<String> found = new ArrayList<>();

        for (int[] constructor : bodies.getOrDefault(name, new ArrayList<>()))
        {
            List<int[]> reached = new ArrayList<>();
            List<String> via = new ArrayList<>();

            reached.add(constructor);
            via.add("the constructor");

            Matcher called = Pattern.compile("(?<![\\w.])(?<!new )(\\w+)\\s*\\(").matcher(code).region(constructor[0], constructor[1]);

            while (called.find())
            {
                if (called.group(1).equals(name) || !bodies.containsKey(called.group(1))
                    || later(code, constructor[0], called.start())) continue;

                for (int[] body : bodies.get(called.group(1)))
                {
                    reached.add(body);
                    via.add(called.group(1));
                }
            }

            List<String> own = Arrays.asList(parameters.get(constructor[0]).split("[\\s,]+"));

            for (int i = 0; i < reached.size(); i++)
            {
                Matcher call = CALL.matcher(code).region(reached.get(i)[0], reached.get(i)[1]);

                while (call.find())
                {
                    for (String parent : parents(code, call))
                    {
                        if (later(code, reached.get(i)[0], call.start()) || !parent.matches("this(\\.\\w+)?|\\w+")
                            || parent.equals("null") || own.contains(parent)) continue;

                        found.add(where(path, source, call.start()) + " (" + via.get(i) + ")");
                    }
                }
            }
        }

        return found;
    }

    /** Whether this point of a body runs later than the body: inside a lambda or an anonymous class it opens. */
    private static boolean later(String code, int from, int at)
    {
        int statement = Math.max(Math.max(code.lastIndexOf(';', at), code.lastIndexOf('{', at)), code.lastIndexOf('}', at));

        if (code.substring(Math.max(from, statement), at).contains("->")) return true;

        List<Boolean> open = new ArrayList<>();
        Matcher brace = Pattern.compile("->\\s*\\{|\\)\\s*\\{|\\{|\\}").matcher(code).region(from + 1, at);

        while (brace.find())
        {
            String t = brace.group();

            if (t.equals("}"))
            {
                if (!open.isEmpty()) open.remove(open.size() - 1);
            }
            else
            {
                open.add(t.startsWith("->") || t.startsWith(")") && anonymous(code, brace.start()));
            }
        }

        return open.contains(true);
    }

    /** Whether the `)` at this point closes `new Type(...)`, so the brace after it opens an anonymous class. */
    private static boolean anonymous(String code, int close)
    {
        for (int i = close, depth = 0; i >= 0; i--)
        {
            if (code.charAt(i) == ')') depth++;
            else if (code.charAt(i) == '(' && --depth == 0)
            {
                return code.substring(Math.max(0, i - 80), i).matches("(?s).*\\bnew\\s+[\\w.<>]+\\s*$");
            }
        }

        return false;
    }

    /** The source with each literal's text blanked, offset for offset, so no brace or arrow in one counts. */
    private static String blanked(String source)
    {
        char[] out = source.toCharArray();
        Matcher literal = LITERAL.matcher(source);

        while (literal.find()) Arrays.fill(out, literal.start() + 1, literal.end() - 1, ' ');

        return new String(out);
    }

    private static int closing(String code, int open)
    {
        for (int i = open, depth = 0; i < code.length(); i++)
        {
            if (code.charAt(i) == '{') depth++;
            else if (code.charAt(i) == '}' && --depth == 0) return i;
        }

        return code.length();
    }

    /** Where the argument starting here ends: its comma or the call's closing bracket at depth 0, or the end. */
    private static int argumentEnd(String code, int from)
    {
        for (int i = from, depth = 0; i < code.length(); i++)
        {
            char c = code.charAt(i);

            if (c == '(' || c == '[' || c == '{') depth++;
            else if ((c == ')' || c == ']' || c == '}') && depth-- == 0 || c == ',' && depth == 0) return i;
        }

        return code.length();
    }

    private static String firstArgument(String code, int from)
    {
        return code.substring(from, argumentEnd(code, from)).trim();
    }

    /** The arguments that name the call's window: `Dialogs.option`'s `asked` and `main` (OB-452), any other's first. */
    private static List<String> parents(String code, Matcher call)
    {
        int end = argumentEnd(code, call.end());

        return !call.group(1).startsWith("Dialogs") || call.group(1).endsWith("yesNo") || end == code.length() || code.charAt(end) != ','
            ? Arrays.asList(firstArgument(code, call.end()))
            : Arrays.asList(firstArgument(code, call.end()), firstArgument(code, end + 1));
    }

    /** Whether the call opening here has one argument, which `createDialog` and `showInputDialog` take as no parent. */
    private static boolean alone(String code, int from)
    {
        int end = argumentEnd(code, from);

        return end == code.length() || code.charAt(end) != ',';
    }

    private static boolean allowed(String path, String line)
    {
        for (String[] each : ALLOWED)
        {
            if (each[0].equals(path) && line.contains(each[1])) return true;
        }

        return false;
    }

    private static String lineOf(String source, int at)
    {
        int end = source.indexOf('\n', at);

        return source.substring(source.lastIndexOf('\n', at) + 1, end < 0 ? source.length() : end);
    }

    private static String where(String path, String source, int at)
    {
        return path + ":" + (source.substring(0, at).split("\n", -1).length) + " " + lineOf(source, at).trim();
    }
}
