package regression;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.Preference;
import org.traincontrol.model.ViewListener;
import support.Reflect;
import support.SourceOf;

/**
 * Each default is written once and every way of starting agrees with it (FR-272): a preference read takes its fallback
 * from `Preference`, and a blank autonomy setup starts with the values a new configuration and a file get.
 */
public class testTheDefaultsAgree
{
    private static final Pattern CALL = Pattern.compile(
        "(\\w*(?:\\(\\))?)\\s*\\.\\s*(get|getBoolean|getInt|getLong|getFloat|getDouble|put|putBoolean|putInt|putLong"
        + "|putFloat|putDouble)\\s*\\(");

    private static final Pattern DECLARED = Pattern.compile("\\bPreferences\\s+(\\w+)\\s*[=;,)]");

    private static final Pattern CONSTANT = Pattern.compile("([A-Z]\\w*\\.)*[A-Z][A-Z0-9_]*");

    private static final Pattern LITERAL = Pattern.compile("true|false|-?[\\d.]+[LlFfDd]?|\".*\"");

    private static final Pattern ROW = Pattern.compile("this\\.(\\w+)\\.setSelected\\(Preference\\.(\\w+)\\.flag\\(\\)\\)");

    private static final Pattern KEY_CONSTANT = Pattern.compile("\\bstatic final String (\\w+_PREF)\\s*=");

    /**
     * No preference read in src names its own fallback, and every fixed key read or written is a registered one,
     * written as its default's type.  A read whose key is worked out (a window's place, a legacy key) or asks whether
     * anything is stored (`null`) has no default to register.
     *
     * MUTATION: read `SLIDER_SETTING_PREF` with `prefs.getBoolean(SLIDER_SETTING_PREF, false)`, or `ROUTE_SORT_PREF` with
     * `Util.preferencesFor(TrainControlUI.class).getBoolean(...)`; write `KEYBOARD_LAYOUT` with `put`; or declare a
     * `_PREF` key nothing registers, and this fails.
     */
    @Test
    public void testEveryPreferenceReadTakesItsDefaultFromTheRegistry() throws Exception
    {
        Map<String, Preference> registered = new HashMap<>();

        for (Preference each : Preference.values()) registered.put(each.key, each);

        Map<String, String> classes = new HashMap<>();
        List<Path> files;

        try (Stream<Path> walk = Files.walk(Paths.get("src")))
        {
            files = walk.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }

        for (Path file : files)
        {
            String name = file.toString().replace('\\', '/').replaceAll("^src/|\\.java$", "").replace('/', '.');

            classes.put(name.substring(name.lastIndexOf('.') + 1), name);
        }

        List<String> wrong = new ArrayList<>();

        for (Path file : files)
        {
            if (file.getFileName().toString().equals("Preference.java")) continue;

            String code = SourceOf.withoutComments(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            String owner = file.toString().replace('\\', '/').replaceAll("^src/|\\.java$", "").replace('/', '.');

            List<String> receivers = new ArrayList<>(java.util.Arrays.asList("getPrefs()", "node()"));

            for (Matcher d = DECLARED.matcher(code); d.find(); ) receivers.add(d.group(1));

            for (Matcher k = KEY_CONSTANT.matcher(code); k.find(); )
            {
                if (!registered.containsKey(valueOf(k.group(1), owner, code, classes)))
                {
                    wrong.add(where(file, code, k.start()) + " declares " + k.group(1) + ", which Preference lacks");
                }
            }

            for (Matcher c = CALL.matcher(code); c.find(); )
            {
                List<String> args = arguments(code, c.end());

                if (args.size() != 2) continue;

                // Another receiver (a node fetched in place, a map) counts when its key is a preference's.
                if (!receivers.contains(c.group(1)) && !(CONSTANT.matcher(args.get(0)).matches()
                    && (args.get(0).endsWith("_PREF") || registered.containsKey(valueOf(args.get(0), owner, code,
                    classes))))) continue;

                String at = where(file, code, c.start()) + " " + c.group(2) + "(" + String.join(", ", args) + ")";
                String key = args.get(0), second = args.get(1);
                boolean write = c.group(2).startsWith("put");

                if (!write && LITERAL.matcher(second).matches())
                {
                    wrong.add(at + ": a literal fallback; read it through its Preference entry");
                    continue;
                }

                Preference entry = key.matches("(Preference\\.)?[A-Z][A-Z0-9_]*\\.key")
                    ? Preference.valueOf(key.replaceAll("^Preference\\.|\\.key$", "")) : null;

                if (entry == null && key.startsWith("\""))
                {
                    wrong.add(at + ": a key written out; register it in Preference");
                    continue;
                }

                if (entry == null && !CONSTANT.matcher(key).matches()) continue;

                if (entry == null) entry = registered.get(valueOf(key, owner, code, classes));

                if (entry == null) wrong.add(at + ": " + key + " is not in Preference");
                else if (!write && !second.equals("null")) wrong.add(at + ": read it through Preference." + entry.name());
                else if (write && !c.group(2).equals(putFor(entry))) wrong.add(at + ": " + entry.name() + " is stored"
                    + " with " + putFor(entry));
            }
        }

        assertTrue(wrong.isEmpty(), "preference reads that keep a default of their own, or keys the registry does not"
            + " list, so two reads can disagree about what a new user gets:\n" + String.join("\n", wrong));
    }

    /**
     * A Preferences checkbox the window sets from its entry is ticked in the GUI builder, in the .form and its generated
     * code alike, only where its default is on, so the three copies agree.
     *
     * MUTATION: put back `showPageTabsPreference.setSelected(true);` in `initComponents`, or its `selected` property in
     * TrainControlUI.form, and this fails.
     */
    @Test
    public void testTheGuiBuilderTicksOnlyWhatIsOnByDefault() throws Exception
    {
        String ui = new String(Files.readAllBytes(Paths.get("src/org/traincontrol/gui/TrainControlUI.java")),
            StandardCharsets.UTF_8);
        String form = new String(Files.readAllBytes(Paths.get("src/org/traincontrol/gui/TrainControlUI.form")),
            StandardCharsets.UTF_8);

        List<String> wrong = new ArrayList<>();
        int checked = 0;

        for (Matcher m = ROW.matcher(ui); m.find(); )
        {
            boolean on = (Boolean) Preference.valueOf(m.group(2)).fallback;
            int at = form.indexOf("name=\"" + m.group(1) + "\"");
            int end = at < 0 ? -1 : form.indexOf("</Properties>", at);
            String component = end < 0 ? "" : form.substring(at, end);

            checked++;

            if (ui.contains("\n        " + m.group(1) + ".setSelected(true);") != on) wrong.add(m.group(1) + " in code");
            if (component.contains("<Property name=\"selected\" type=\"boolean\" value=\"true\"/>") != on)
            {
                wrong.add(m.group(1) + " in TrainControlUI.form");
            }
        }

        assertTrue(checked >= 10, "only " + checked + " checkboxes are set from Preference, so this says little");
        assertTrue(wrong.isEmpty(), "ticked in the GUI builder other than their default: " + wrong);
    }

    /**
     * The autonomy editor's caption default, written as a number in `Preference` (util cannot name the editor), is still
     * Station Names.
     *
     * MUTATION: set `AutonomyEditorPanel.CAPTIONS_STATIONS` to 2, and this fails.
     */
    @Test
    public void testTheEditorsCaptionDefaultIsStationNames()
    {
        assertEquals(Preference.EDITOR_CAPTIONS.fallback, AutonomyEditorPanel.CAPTIONS_STATIONS, "the editor's captions"
            + " start on another mode than Station Names");
    }

    /**
     * The main diagram's square size default, written as a number in `Preference`, is still the window's Small size.
     *
     * MUTATION: set `TrainControlUI.SMALL_TILE_SIZE` to 31, and this fails.
     */
    @Test
    public void testTheDiagramStartsAtTheSmallSquare() throws Exception
    {
        assertEquals(Preference.DIAGRAM_SQUARE_SIZE.fallback, Reflect.get(TrainControlUI.class, null, "SMALL_TILE_SIZE"),
            "the main diagram starts at another square size than Small");
    }

    /**
     * A blank railway, a new configuration and a file that leaves the optional settings out start with the same
     * settings: 1 s and 5 s, speed 35, functions on at departure (Adam: "it should be 1, 5, and 35.").
     *
     * MUTATION: start `Layout`'s `minDelay` at 0, or its `turnOnFunctionsOnDeparture` at false, and the blank railway
     * differs; put 3 for minDelay in `AutonomyBuilder.Globals`, and the new configuration does.
     */
    @Test
    public void testABlankSetupStartsAsANewConfigurationDoes() throws Exception
    {
        Layout blank = new Layout(null);

        GraphReducer reducer = new GraphReducer(new TileGraph(new ArrayList<>(), Collections.<String>emptySet()), null);
        reducer.reduce();

        Layout configured = Layout.fromJSON(new AutonomyBuilder(reducer, null).build(), QUIET);

        Layout file = Layout.fromJSON(bareFile(1, 5).toString(), QUIET);

        assertEquals(settings(blank), "1 5 35 departure:true arrival:false 0.5 atomic:true 0 0 0 RANDOM", "a blank"
            + " railway does not start at the agreed defaults");
        assertEquals(settings(configured), settings(blank), "a new configuration starts other than a blank railway");
        assertEquals(settings(file), settings(blank), "a file without the optional settings starts other than a blank"
            + " railway");
    }

    /** A control with no locomotives, which logs nothing: a file read needs one to report to. */
    private static final ViewListener QUIET = (ViewListener) Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
        new Class<?>[] {ViewListener.class}, (proxy, method, args) -> method.getReturnType() == List.class
            ? new ArrayList<>() : method.getReturnType() == boolean.class ? (Object) false : null);

    /**
     * A file saved with 0 s delays loads them, and a file whose minimum is above its maximum is still refused: the
     * reader judges the file's pair, not the blank railway's 1 s and 5 s it starts from.
     *
     * MUTATION: drop `layout.setMinDelay(0)` before the file's delays in `ConfigurationFile.readSettings`, and the
     * 0 s file is refused.
     */
    @Test
    public void testAFileWithZeroDelaysStillLoads() throws Exception
    {
        JSONObject zero = bareFile(0, 0);

        Layout read = Layout.fromJSON(zero.toString(), QUIET);

        assertEquals(read.getMinDelay() + " " + read.getMaxDelay() + " valid:" + read.isValid(), "0 0 valid:true",
            "a file saved with 0 s delays no longer loads as it did");

        Layout crossed = Layout.fromJSON(zero.put("minDelay", 4).put("maxDelay", 2).toString(), QUIET);

        assertEquals(crossed.isValid(), false, "a file whose minimum delay is above its maximum was not refused");
    }

    /** A setup file with no squares, these delays, speed 35 and none of the optional settings. */
    private static JSONObject bareFile(int minDelay, int maxDelay)
    {
        return new JSONObject().put("points", new org.json.JSONArray()).put("edges", new org.json.JSONArray())
            .put("minDelay", minDelay).put("maxDelay", maxDelay).put("defaultLocSpeed", 35);
    }

    private static String settings(Layout l)
    {
        return l.getMinDelay() + " " + l.getMaxDelay() + " " + l.getDefaultLocSpeed() + " departure:"
            + l.isTurnOnFunctionsOnDeparture() + " arrival:" + l.isTurnOffFunctionsOnArrival() + " "
            + l.getPreArrivalSpeedReduction() + " atomic:" + l.isAtomicRoutes() + " " + l.getMaxLatency() + " "
            + l.getMaxActiveTrains() + " " + l.getMaxLocInactiveSeconds() + " " + l.getPathPreference();
    }

    private static String putFor(Preference entry)
    {
        return entry.fallback instanceof Boolean ? "putBoolean" : entry.fallback instanceof Integer ? "putInt" : "put";
    }

    /** The value of a String constant named in a file: its own, a static import's, or `Class.NAME`'s. */
    private static String valueOf(String name, String owner, String code, Map<String, String> classes) throws Exception
    {
        int dot = name.lastIndexOf('.');
        List<String> candidates = new ArrayList<>();

        if (dot >= 0) candidates.add(classes.get(name.substring(name.lastIndexOf('.', dot - 1) + 1, dot)));
        else
        {
            candidates.add(owner);

            Matcher imported = Pattern.compile("import static ([\\w.]+)\\.(\\w+|\\*);").matcher(code);

            while (imported.find()) candidates.add(imported.group(1));
        }

        String field = name.substring(dot + 1);

        for (String candidate : candidates)
        {
            for (Class<?> c = candidate == null ? null : Class.forName(candidate); c != null; c = c.getSuperclass())
            {
                try
                {
                    java.lang.reflect.Field f = c.getDeclaredField(field);
                    f.setAccessible(true);

                    // A field read in place of a key, not a constant: no preference's name.
                    if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) return null;

                    return String.valueOf(f.get(null));
                }
                catch (NoSuchFieldException | LinkageError e)
                {
                    // not this one
                }
            }
        }

        return null;
    }

    /** The comma-separated arguments of the call whose `(` ends just before `from`. */
    private static List<String> arguments(String code, int from)
    {
        List<String> args = new ArrayList<>();
        int depth = 0, start = from;
        boolean quoted = false;

        for (int i = from; i < code.length(); i++)
        {
            char ch = code.charAt(i);

            if (quoted)
            {
                if (ch == '\\') i++;
                else if (ch == '"') quoted = false;
            }
            else if (ch == '"') quoted = true;
            else if (ch == '(' || ch == '[' || ch == '{') depth++;
            else if ((ch == ')' || ch == ']' || ch == '}') && depth-- == 0 || ch == ',' && depth == 0)
            {
                args.add(code.substring(start, i).trim().replaceAll("\\s+", " "));
                start = i + 1;

                if (ch == ')' || ch == ']' || ch == '}') break;
            }
        }

        return args;
    }

    private static String where(Path file, String code, int at)
    {
        return new File(file.toString()).getName() + ":" + (code.substring(0, at).split("\n", -1).length);
    }
}
