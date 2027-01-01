package core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.util.I18n;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.LanguageFit;
import support.SourceOf;

/**
 * Lint for the message bundles.
 *
 * Guards two constraints that are invisible on inspection and that both fail silently:
 *
 *  - A straight apostrophe in a value is eaten by MessageFormat, which I18n.f() uses.  Today the cost is
 *    one hint message losing its quote marks, but the day someone adds a {0} to a value containing one,
 *    the placeholder silently stops being substituted.  The convention is the \\u2019 escape, which is
 *    correct whether or not a value goes through MessageFormat - the MessageFormat escape '' would
 *    render literally for the majority of keys, which are read through I18n.t and never see a
 *    MessageFormat pass.
 *
 *  - A non-ASCII byte is misread by Java 8, which loads .properties as ISO-8859-1, so a literal
 *    typographic character mojibakes at runtime.  Every non-ASCII character has to be a \\uXXXX escape.
 *
 * Needs no model, no socket and no display.
 */
public class testMessageBundles
{
    private static final String ENGLISH_BUNDLE = "messages.properties";

    /** The starts of the keys the program builds by joining, so no literal call names one whole. */
    private static final List<String> BUILT = Arrays.asList("route.kind.", "route.ui.setting.", "autosetup.ui.side",
        "autosetup.ui.facing", "autolayout.ui.pathPreference", "autolayout.ui.tooltip.pathPreference");

    /**
     * The key a line defines, or null if the line is blank, a comment, or carries no '='.
     */
    private static String keyOf(String line)
    {
        String trimmed = line.trim();

        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!"))
        {
            return null;
        }

        int split = line.indexOf('=');

        return split < 0 ? null : line.substring(0, split).trim();
    }

    /** The lines of a bundle.  ISO-8859-1 never throws on a stray byte: a non-ASCII character is another claim's to report. */
    private static List<String> linesOf(File bundle) throws Exception
    {
        return Files.readAllLines(bundle.toPath(), StandardCharsets.ISO_8859_1);
    }

    /** The source files whose calls ask for a message: all but I18n's own, whose javadoc has example keys. */
    private static Map<String, String> askingSources()
    {
        Map<String, String> sources = SourceOf.textsUnder("src", ".java");

        sources.keySet().removeIf(path -> path.endsWith("/I18n.java"));

        return sources;
    }

    /**
     * No value may contain a straight apostrophe.
     *
     * Comments are skipped: several translations legitimately use apostrophes in their comments.  Keys
     * are skipped for the same reason values are checked from the first '=' onwards.  No bundle uses
     * line continuations, so every value is wholly contained in its own key=value line - that is
     * asserted separately below so this check cannot quietly miss a continued value.
     */
    @Test
    public void testNoStraightApostropheInAnyValue() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            int lineNumber = 0;

            for (String line : linesOf(bundle))
            {
                lineNumber++;

                String key = keyOf(line);

                if (key == null) continue;

                if (line.substring(line.indexOf('=') + 1).indexOf('\'') >= 0)
                {
                    offenders.add(bundle.getName() + ":" + lineNumber + " (" + key + ")");
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "MessageFormat eats a straight apostrophe - use the \\u2019 escape instead. Offending values: "
            + offenders);
    }

    /**
     * Every bundle must be pure ASCII, because Java 8 reads .properties as ISO-8859-1.
     */
    @Test
    public void testBundlesAreAsciiOnly() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            byte[] content = Files.readAllBytes(bundle.toPath());

            for (int i = 0; i < content.length; i++)
            {
                if ((content[i] & 0xFF) > 127)
                {
                    offenders.add(bundle.getName() + " at byte " + i);
                    break;
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "Java 8 reads .properties as ISO-8859-1, so a literal non-ASCII character mojibakes - "
            + "use a \\uXXXX escape. Offending files: " + offenders);
    }

    /**
     * No bundle may use line continuations.
     *
     * This is what lets the apostrophe check above treat one line as one complete value.  If a
     * continuation is ever introduced, that check would silently stop inspecting the continued part,
     * so fail here instead and make the reason explicit.
     */
    @Test
    public void testNoLineContinuations() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            int lineNumber = 0;

            for (String line : linesOf(bundle))
            {
                lineNumber++;

                // A trailing backslash continues the value onto the next line - unless it is itself
                // escaped by a preceding backslash
                int trailing = 0;

                for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--)
                {
                    trailing++;
                }

                if (trailing % 2 == 1)
                {
                    offenders.add(bundle.getName() + ":" + lineNumber);
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "testNoStraightApostropheInAnyValue assumes one value per line. Continued lines: " + offenders);
    }

    /**
     * No bundle may define the same key twice.
     *
     * A .properties file silently keeps only the LAST definition, so a duplicate means one of the two
     * values is dead - and when they differ, the surviving text may not be the one anyone intended.
     * autolayout.ui.errorAddEdge was exactly that: a variant carrying {0} was shadowed by a
     * placeholder-less one, so the reason an edge failed to be added was silently discarded.
     */
    @Test
    public void testNoDuplicateKeys() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Map<String, Integer> seen = new HashMap<>();

            int lineNumber = 0;

            for (String line : linesOf(bundle))
            {
                lineNumber++;

                String key = keyOf(line);

                if (key == null)
                {
                    continue;
                }

                Integer earlier = seen.put(key, lineNumber);

                if (earlier != null)
                {
                    offenders.add(bundle.getName() + " " + key
                        + " (lines " + earlier + " and " + lineNumber + ")");
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "a .properties file keeps only the last definition, so one of these values is dead: "
            + offenders);
    }

    /**
     * Every translation defines exactly the same keys as the English bundle.
     *
     * A key missing from a translation falls back through ResourceBundle's parent chain and quietly
     * renders in English, so it is easy to leave one behind without noticing.  An extra key is dead
     * weight.  Neither shows up at runtime, which is why it is worth asserting here.
     */
    @Test
    public void testTranslationsMatchEnglishKeySet() throws Exception
    {
        Map<String, Set<String>> byBundle = new HashMap<>();

        for (File bundle : SourceOf.bundles())
        {
            Set<String> keys = new HashSet<>();

            for (String line : linesOf(bundle))
            {
                String key = keyOf(line);

                if (key != null)
                {
                    keys.add(key);
                }
            }

            byBundle.put(bundle.getName(), keys);
        }

        Set<String> english = byBundle.get(ENGLISH_BUNDLE);

        assertNotNull(english, ENGLISH_BUNDLE + " was not found among " + byBundle.keySet());

        List<String> offenders = new ArrayList<>();

        for (Map.Entry<String, Set<String>> bundle : byBundle.entrySet())
        {
            if (ENGLISH_BUNDLE.equals(bundle.getKey()))
            {
                continue;
            }

            Set<String> missing = new TreeSet<>(english);
            missing.removeAll(bundle.getValue());

            Set<String> extra = new TreeSet<>(bundle.getValue());
            extra.removeAll(english);

            if (!missing.isEmpty() || !extra.isEmpty())
            {
                offenders.add(bundle.getKey() + " missing=" + missing + " extra=" + extra);
            }
        }

        assertTrue(offenders.isEmpty(),
            "translations are out of step with " + ENGLISH_BUNDLE + ": " + offenders);
    }

    /**
     * A whole number in a message is an identifier, and identifiers are not grouped.
     *
     * MessageFormat sends a bare {0} through the locale's NumberFormat, so the track diagram tooltip
     * for feedback 1001 read "Feedback 1,001" - and "1.001" or "1 001" for anyone running a European
     * locale, since the static MessageFormat.format uses the default locale rather than the bundle's.
     * The same path carries s88 UIDs, DCC addresses and route ids, all of which pass four digits.
     *
     * Asserted by digits rather than whole strings so the test does not depend on which locale the
     * bundle was loaded for.
     */
    @Test
    public void testAWholeNumberInAMessageIsNotGrouped()
    {
        assertTrue(I18n.f("layout.feedbackUid", 1001).contains("1001"),
            "a feedback UID must read as typed, got: " + I18n.f("layout.feedbackUid", 1001));

        assertTrue(I18n.f("layout.switchAddr", 2048, "").contains("2048"),
            "a DCC address must read as typed, got: " + I18n.f("layout.switchAddr", 2048, ""));

        assertTrue(I18n.f("layout.route", 9001, "Yard").contains("9001"),
            "a route id must read as typed, got: " + I18n.f("layout.route", 9001, "Yard"));
    }

    /**
     * No placeholder may ask for a format of its own.
     *
     * I18n.f hands whole numbers to MessageFormat as text, so that identifiers are not grouped.  A
     * {0,number} or {0,choice} placeholder would then be given a String and throw
     * IllegalArgumentException - at run time, inside whichever dialog happened to use that message.
     * There are none today, in any bundle; this is what keeps the premise of that conversion true.
     */
    @Test
    public void testNoPlaceholderAsksForItsOwnFormat() throws Exception
    {
        Pattern formatted = Pattern.compile("\\{\\s*\\d+\\s*,");

        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            List<String> lines = linesOf(bundle);

            for (int i = 0; i < lines.size(); i++)
            {
                if (keyOf(lines.get(i)) == null) continue;

                String value = lines.get(i).substring(lines.get(i).indexOf('=') + 1);

                if (formatted.matcher(value).find())
                {
                    offenders.add(bundle.getName() + ":" + (i + 1) + " " + lines.get(i).trim());
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "these placeholders ask MessageFormat for a format, which I18n.f can no longer satisfy "
            + "for whole numbers: " + offenders);
    }

    /**
     * No message uses a printf placeholder, because nothing formats one.
     *
     * A specific mistake, made six times in one session and caught by a reviewer rather than by
     * anything here.  I18n.f formats with MessageFormat, which understands {0} and passes %s through
     * untouched - and DISCARDS the argument, silently.  So a message written with %s does not throw,
     * does not log, and does not show what it was given: the user reads "Saved to %s", or a menu that
     * says "Selection (%s)", or - the one that mattered - a route editor promising to write out a
     * condition it cannot edit, and printing "%s" where the condition should be.
     *
     * Nothing in TrainControl calls String.format on a bundle value, so a percent-s in one is always
     * a mistake, which makes this a rule rather than a judgment.
     */
    @Test
    public void testNoMessageUsesAPrintfPlaceholder() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File file : SourceOf.bundles())
        {
            Properties properties = SourceOf.messagesOf(file);

            for (String key : properties.stringPropertyNames())
            {
                String value = properties.getProperty(key);

                if (value.contains("%s") || value.contains("%d"))
                {
                    offenders.add(file.getName() + ":" + key);
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "these messages use a printf placeholder, which MessageFormat leaves in the text and "
            + "whose argument it throws away - so the user is shown the placeholder itself instead of "
            + "the value.  Use {0}: " + offenders);
    }

    /**
     * Every message handed to I18n.f actually has somewhere to put its argument.
     *
     * The other half of the rule above.  A key called with arguments and containing no placeholder is
     * either a message that has lost its value, or a call that should have been I18n.t - and the two
     * are worth telling apart, so this only looks at keys whose call site passes at least one
     * argument.
     */
    @Test
    public void testEveryFormattedMessageHasAPlaceholder() throws Exception
    {
        Properties english = SourceOf.english();

        List<String> offenders = new ArrayList<>();

        for (Map.Entry<String, String> source : SourceOf.textsUnder("src", ".java").entrySet())
        {
            Matcher m = Pattern.compile("I18n\\.f\\(\\s*\"([^\"]+)\"\\s*,").matcher(source.getValue());

            while (m.find())
            {
                String key = m.group(1);
                String value = english.getProperty(key);

                if (value != null && !value.contains("{0}"))
                {
                    offenders.add(key + " (" + SourceOf.nameOf(source.getKey()) + ")");
                }
            }
        }

        assertTrue(offenders.isEmpty(),
            "these keys are given arguments by their caller but have nowhere to put them, so whatever "
            + "was passed is silently dropped: " + offenders);
    }

    /**
     * Every word of an English route-command kind starts with a capital (OB-142), a hyphenated pair counting as two
     * words ("Three-Way", not "Three-way").  English only, deliberately.
     *
     * MUTATION: change any of these back to sentence case and this fails, naming the key.
     */
    @Test
    public void testTheRouteKindLabelsAreCapitalised() throws Exception
    {
        Properties english = SourceOf.english();

        StringBuilder wrong = new StringBuilder();

        int checked = 0;

        for (String key : english.stringPropertyNames())
        {
            if (!key.startsWith("route.kind.")) continue;

            checked++;

            String value = english.getProperty(key);

            for (String word : value.split("[ \\-]+"))
            {
                if (word.isEmpty()) continue;

                char first = word.charAt(0);

                // A word that opens with a digit - "3-way", were it ever written that way - has no
                // case to get wrong, and neither has a placeholder.
                if (!Character.isLetter(first)) continue;

                if (Character.isUpperCase(first)) continue;

                // s88 is the bus's own name, lower case as Maerklin writes it (every bundle)
                if (word.equals("s88")) continue;

                wrong.append("\n  ").append(key).append(" = \"").append(value)
                     .append("\"  (the word \"").append(word).append("\" is lower case)");
            }
        }

        assertTrue(checked >= 12,
            "only " + checked + " route.kind.* labels were found, so this checked almost nothing - "
            + "either the prefix has changed or the bundle is not being read");

        assertEquals(wrong.toString(), "",
            "a route command kind is not capitalised the way the rest of the dropdown is. These sit "
            + "beside each other in one list, which is exactly where a mixture shows (OB-142):" + wrong);
    }

    /**
     * No route-command kind shortens "locomotive" in any language (FR-290): Loc., Lok., Loco. and Locom. sat beside
     * the full word in the one Kind list.  The grayed Simulate box's tooltip names the start option (FR-284).
     *
     * MUTATION: put "Loc. " back in the English LOCOMOTIVE_REVERSE kind, or the tooltip's start option out of any
     * bundle, and this fails, naming the file.
     */
    @Test
    public void testNoRouteKindAbbreviatesLocomotiveAndTheSimulateTipSaysHowToStart() throws Exception
    {
        List<File> bundles = SourceOf.bundles();

        assertTrue(bundles.size() >= LanguageFit.BUNDLED.length, "the bundles were not found");

        StringBuilder wrong = new StringBuilder();

        for (File bundle : bundles)
        {
            Properties values = SourceOf.messagesOf(bundle);

            for (String key : values.stringPropertyNames())
            {
                if (key.startsWith("route.kind.") && values.getProperty(key).matches("(?i).*\\blo[ck]o?m?\\.(\\s.*)?"))
                {
                    wrong.append("\n  ").append(bundle.getName()).append(' ').append(key).append(" = ").append(values.getProperty(key));
                }
            }

            if (!values.getProperty("ui.main.tooltip.simulate", "").contains("TrainControl.jar 0 debug simulate"))
            {
                wrong.append("\n  ").append(bundle.getName()).append(" ui.main.tooltip.simulate does not say how to start");
            }
        }

        assertEquals(wrong.toString(), "", "an abbreviated route kind or a Simulate tooltip without the start option:" + wrong);
    }

    /**
     * A plain yes/no confirmation uses TrainControl's own button text.
     *
     * showConfirmDialog does not take button labels: Swing supplies them from the look-and-feel, which
     * follows the JVM's locale rather than the language the user picked in TrainControl.  So a German
     * user on an English Windows got German dialogs with English Yes/No buttons - in four places, and
     * nowhere else, because every other confirmation goes through `Dialogs.yesNo`, which passes its own Yes and No;
     * its message is a parameter, so in `Dialogs` any showConfirmDialog is a fault.
     *
     * MUTATION: ask with showConfirmDialog in `Dialogs.yesNo`, or in place of a call of it whose message names a key, and this names the file.
     *
     * What this allows is a confirmation whose MESSAGE is a component rather than a string.  Those are
     * input dialogs wearing a confirmation's clothes - a panel of controls with OK and Cancel - and
     * their buttons are the least of what is unusual about them.
     *
     * So the check is on the MESSAGE argument, the one after the parent, and not on the call as a
     * whole: the TITLE is always built from I18n, so a rule that looked anywhere in the call flagged
     * every one of them.  That was the first version of this test, and it is worth saying because the
     * looser rule looked perfectly reasonable until it was run.
     */
    @Test
    public void testConfirmationsUseTranslatedButtons() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (Map.Entry<String, String> source : SourceOf.textsUnder("src", ".java").entrySet())
        {
            String text = source.getValue();

            int at = text.indexOf("showConfirmDialog(");

            while (at >= 0)
            {
                String message = secondArgument(text, at + "showConfirmDialog(".length());

                if (message != null && (message.startsWith("I18n.") || source.getKey().endsWith("/gui/util/Dialogs.java")))
                {
                    offenders.add(SourceOf.nameOf(source.getKey()) + ": " + message);
                }

                at = text.indexOf("showConfirmDialog(", at + 1);
            }
        }

        assertTrue(offenders.isEmpty(),
            "these are plain yes/no confirmations built with showConfirmDialog, whose buttons come "
            + "from the look-and-feel and follow the SYSTEM language rather than the one the user "
            + "chose.  Use Dialogs.yesNo: " + offenders);
    }

    /**
     * The second argument of a call, given the offset just past its opening bracket.
     *
     * Bracket-aware, so a first argument that is itself a call - which the parent component often is -
     * does not end the argument early.
     */
    private static String secondArgument(String text, int from)
    {
        int depth = 0;
        int firstComma = -1;

        for (int i = from; i < text.length(); i++)
        {
            char c = text.charAt(i);

            if (c == '(') depth++;
            else if (c == ')')
            {
                if (depth == 0) return null;
                depth--;
            }
            else if (c == ',' && depth == 0)
            {
                if (firstComma < 0)
                {
                    firstComma = i;
                }
                else
                {
                    return text.substring(firstComma + 1, i).trim();
                }
            }
        }

        return null;
    }
    /**
     * The terminus error names the menu that actually closes a side.  Each bundle's sentence quotes its OWN
     * `menuArrivalsGroup` label, so renaming the menu cannot leave the error naming a control that is gone; compared
     * without the trailing ellipsis.
     *
     * MUTATION: putting `menuConnections` in the message instead fails every bundle.
     */
    @Test
    public void testTheTerminusErrorNamesTheArrivalsMenu() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String error = values.getProperty("autosetup.ui.checkTerminusTwoWaysIn");

            String arrivals = trimmed(values.getProperty("autosetup.ui.menuArrivalsGroup"));

            String departures = trimmed(values.getProperty("autosetup.ui.stationDepart"));

            if (error == null || arrivals == null)
            {
                offenders.add(bundle.getName() + " is missing one of the two keys");

                continue;
            }

            if (!error.contains(arrivals))
            {
                offenders.add(bundle.getName() + " does not name \"" + arrivals + "\": " + error);
            }

            // AND IT SAYS WHAT THE OTHER MENU IS NOT: naming the right control is not enough when the wrong one is the
            // obvious thing to reach for.
            if (departures != null && !error.contains(departures))
            {
                offenders.add(bundle.getName() + " does not say that \"" + departures + "\" is a"
                    + " different thing: " + error);
            }
        }

        assertTrue(offenders.isEmpty(),
            "the terminus error is a blocking one and has to say which menu closes a side - Adam lost"
            + " an evening to it naming the arrows, which are the departures: " + offenders);
    }

    /**
     * The line a switch click leaves in the message strip names the menu its arms are ticked in ("Trains May
     * Depart..."), by the name that menu has in each language, compared without the trailing ellipsis.
     *
     * MUTATION: put the old heading back in any bundle, and this fails.
     */
    @Test
    public void testTheSwitchClickNamesTheDeparturesMenu() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String said = values.getProperty("autosetup.ui.cycledSwitch");

            String departures = trimmed(values.getProperty("autosetup.ui.menuConnections"));

            if (said == null || departures == null)
            {
                offenders.add(bundle.getName() + " is missing one of the two keys");

                continue;
            }

            if (!said.contains(departures)) offenders.add(bundle.getName() + " does not name \"" + departures + "\": " + said);
        }

        assertTrue(offenders.isEmpty(), "a switch click names a menu the square does not have, where its arms are ticked"
            + " under Trains May Depart...: " + offenders);
    }

    /**
     * A menu label without its trailing ellipsis, so a cosmetic change to it does not fail a test.
     *
     * @param label the label, or null
     * @return the label up to the first "...", or null
     */
    private static String trimmed(String label)
    {
        if (label == null) return null;

        int at = label.indexOf("...");

        return at < 0 ? label.trim() : label.substring(0, at).trim();
    }

    /**
     * The two train-length warnings name what they are about (OB-153, OB-154): {train} and {station} both belong in
     * autosetup.ui.checkNoTrainLength, and autosetup.ui.checkNoMaxTrainLength must name the station (FR-046).
     *
     * BOTH HALVES, because either alone passes: a message saying {1} with nothing supplying it renders the literal
     * "{1}", and an argument no message asks for changes nothing.
     */
    @Test
    public void testTheLengthWarningsNameTheTrainAndTheStation() throws Exception
    {
        List<String> offenders = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String train = values.getProperty("autosetup.ui.checkNoTrainLength");
            String station = values.getProperty("autosetup.ui.checkNoMaxTrainLength");

            // {1} is the train, {0} the place it stands - a warning naming only one of them sends the
            // reader to a station to look for a train it did not name.
            if (train == null || !train.contains("{0}") || !train.contains("{1}"))
            {
                offenders.add(bundle.getName() + " checkNoTrainLength must name the train {1} and "
                    + "where it stands {0}: " + train);
            }

            if (station == null || !station.contains("{0}"))
            {
                offenders.add(bundle.getName() + " checkNoMaxTrainLength must name the station {0}: "
                    + station);
            }
        }

        assertTrue(offenders.isEmpty(), "the length warnings do not name their subject: " + offenders);

        // A FINDING THAT CARRIES A TILE MUST PUT ITS SENTENCE IN {1} (MT-223).  The editor's list builds a finding's text as
        // `tile == null ? getSubject() : describeTile(tile)` and pass that as {0}, with the finding's own subject as
        // {1}, so {0} silently changes meaning the day an existing finding gains a tile and its sentence is swallowed
        // by the tile description.  Checked for the one finding that names its whole subject in a sentence: no way to
        // ask a bundle which findings carry tiles, so this pins the one that changed.
        for (File bundle : SourceOf.bundles())
        {
            String duplicate = SourceOf.messagesOf(bundle).getProperty("autosetup.ui.checkDuplicateSensorPage");

            assertTrue(duplicate != null && duplicate.contains("{1}") && !duplicate.contains("{0}"),
                bundle.getName() + " must render the duplicate-sensor sentence from {1}: it carries a "
                + "tile now, so {0} is the square's description and would swallow the sentence that "
                + "names the sensor and both pages - " + duplicate);
        }

        // and something has to supply the {1} they now ask for: findingRows, which the editor's list uses
        String source = "public class AutonomyConfigurationsPanel";
        String text = SourceOf.fileDeclaring(source);

        // The FIRST TWO arguments, and no claim about what follows them (OB-171).
        assertTrue(text.contains("describe(finding.getMessageKey(), subject, finding.getSubject()"),
            source + " no longer passes the finding's own subject alongside the tile description, "
            + "so {1} in the length warning has nothing to fill it and renders as the literal "
            + "text \"{1}\" (OB-153)");

        assertTrue(SourceOf.fileDeclaring("public class AutonomyEditorPanel extends JPanel")
            .contains("AutonomyConfigurationsPanel.findingRows("),
            "the editor's findings list no longer comes from AutonomyConfigurationsPanel.findingRows, so the check above no "
            + "longer covers its {1} (OB-153)");
    }
    /**
     * Nothing asks for a key the bundle does not have: a key renamed in the bundle and not at its call site puts the
     * raw key on screen, where an operator is being told what went wrong.
     *
     * Literal calls only, which is all a textual rule can see.  Six families built by concatenation are listed here
     * rather than skipped quietly, so a seventh cannot be added without noticing this test would not see it.
     *
     * MUTATION: renaming any key in `messages.properties` without its call site.
     */
    @Test
    public void testNothingAsksForAKeyThatIsNotThere() throws Exception
    {
        Properties english = SourceOf.english();

        assertTrue(english.size() > 1000, "the bundle did not parse: " + english.size() + " keys");

        Pattern call = Pattern.compile("I18n\\.[tf]\\(\\s*\"([^\"]+)\"");

        List<String> missing = new ArrayList<>();

        for (Map.Entry<String, String> source : askingSources().entrySet())
        {
            Matcher m = call.matcher(source.getValue());

            while (m.find())
            {
                String asked = m.group(1);

                if (english.containsKey(asked) || BUILT.contains(asked)) continue;

                missing.add(asked + " (" + SourceOf.nameOf(source.getKey()) + ")");
            }
        }

        assertTrue(missing.isEmpty(),
            "something asks for a message key that is not in the bundle, so it would show the operator "
            + "the raw key instead of a sentence: " + missing);
    }

    /**
     * Every message key a screen asks for is in every language, with a value: the mechanical half of MT-468 (the
     * reading of the sentences is MT-291).  Four roads: I18n, the generated reads, the form entries, and a constant
     * handed to I18n by name; any other road is held by `testEveryKeyHasAValueInEveryLanguage`.
     *
     * MUTATION: take a form's key out of any bundle, or give a key one of the four roads sees an empty value in one
     * language, and this fails naming it.
     */
    @Test
    public void testEveryKeyAScreenAsksForIsInEveryLanguageWithAValue() throws Exception
    {
        Set<String> asked = new TreeSet<>();

        Set<String> fromTheForms = new TreeSet<>();

        // THE THREE ROADS: I18n, the generated code's bundle reads, and the form files' own resource entries.
        Pattern i18n = Pattern.compile("I18n\\.[tf]\\(\\s*\"([^\"]+)\"");
        Pattern generated = Pattern.compile("(?:\\bbundle|getBundle\\([^)]*\\))\\.getString\\(\\s*\"([^\"]+)\"\\s*\\)");
        Pattern form = Pattern.compile("<ResourceString bundle=\"org/traincontrol/resources/messages\\.properties\""
            + " key=\"([^\"]+)\"");

        // THE FOURTH: a key held in a constant.
        Pattern constant = Pattern.compile("static\\s+final\\s+String\\s+\\w+\\s*=\\s*\"([^\"]+)\"");

        Set<String> inConstants = new TreeSet<>();

        for (String text : askingSources().values())
        {
            Matcher m = i18n.matcher(text);

            while (m.find()) if (!BUILT.contains(m.group(1))) asked.add(m.group(1));

            m = generated.matcher(text);

            while (m.find()) asked.add(m.group(1));

            m = constant.matcher(text);

            while (m.find()) inConstants.add(m.group(1));
        }

        // A CONSTANT COUNTS ONLY WHERE IT HOLDS A KEY OF THE ENGLISH BUNDLE, so one holding anything else - a file name, a
        // preference - is not taken for one.
        Properties english = SourceOf.english();

        int keysInConstants = 0;

        for (String held : inConstants)
        {
            if (english.getProperty(held) != null && asked.add(held)) keysInConstants++;
        }

        assertTrue(keysInConstants > 30, "precondition: the constants gave only " + keysInConstants + " keys the other roads"
            + " do not see");

        for (String text : SourceOf.textsUnder("src/org/traincontrol/gui", ".form").values())
        {
            Matcher m = form.matcher(text);

            while (m.find()) fromTheForms.add(m.group(1));
        }

        // FLOORS, so a scan that stopped matching reads as a failure and not as a clean sweep.
        assertTrue(fromTheForms.size() > 30, "precondition: the form files gave only " + fromTheForms.size() + " keys");
        assertTrue(asked.size() > 1000, "precondition: the sources gave only " + asked.size() + " keys");

        asked.addAll(fromTheForms);

        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            for (String key : asked)
            {
                String value = values.getProperty(key);

                if (value == null) wrong.add(bundle.getName() + " has no " + key);

                // A SUFFIX MAY BE NOTHING: the plural ending the usage chart adds after a number is "s" in English and
                // nothing at all in Italian or Polish.  Present, as every key must be; empty only where it is a suffix.
                else if (value.trim().isEmpty() && !key.endsWith("Suffix")) wrong.add(bundle.getName() + " has " + key + " empty");
            }
        }

        assertTrue(wrong.isEmpty(), "a screen asks for a message key that is missing, or empty, in a language - the key's"
            + " name, an error or a blank would show where the sentence should be (MT-468): " + wrong);
    }

    /**
     * Every key of the English bundle has a value in every language, including the keys no road above can see (a
     * ternary, a switch, a helper, the log).  A plural ending may be nothing.
     *
     * MUTATION: give any key an empty value in one language, and this fails naming it.
     */
    @Test
    public void testEveryKeyHasAValueInEveryLanguage() throws Exception
    {
        Properties english = SourceOf.english();

        assertTrue(english.size() > 1500, "precondition: the English bundle holds only " + english.size() + " keys");

        List<String> empty = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            for (String key : english.stringPropertyNames())
            {
                String value = values.getProperty(key);

                if (value != null && value.trim().isEmpty() && !key.endsWith("Suffix")) empty.add(bundle.getName() + " " + key);
            }
        }

        assertTrue(empty.isEmpty(), "a key has no value in a language - a blank would show where its sentence should be: "
            + empty);
    }

    /**
     * The findings that name the turning setting quote it as its menu item says it, in every language.
     *
     * MUTATION: quote the setting in any words but the menu item's, in any language, and this fails.
     */
    @Test
    public void testTheTurnSettingIsQuotedAsItsMenuItemSaysIt() throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String item = values.getProperty("autosetup.ui.stationTurning");

            for (String key : new String[] {"autosetup.ui.checkMayTurnOnDeadEnd", "autosetup.ui.checkArrivalTrapped",
                "autosetup.ui.checkArrivalTrappedNoClosing", "autosetup.ui.checkTerminusTwoWaysIn"})
            {
                String text = values.getProperty(key);

                if (item == null || text == null || !text.toLowerCase(Locale.ROOT).contains(
                    item.toLowerCase(Locale.ROOT)))
                {
                    wrong.add(bundle.getName() + " " + key + " does not quote \"" + item + "\": " + text);
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a finding names the turning setting in words Station Settings does not use, so the"
            + " reader looks for a row that is not there: " + wrong);
    }

    /**
     * The popup for a failed first sync names its two buttons as they are labeled, in every language (OB-338); the Exit
     * button is the File menu's item.
     *
     * MUTATION: word either name in the sentence otherwise than its button's label, in any language, and this fails.
     */
    @Test
    public void testTheFailedSyncPopupNamesItsButtonsAsLabelled() throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String text = values.getProperty("ui.startupSyncFailed");

            for (String key : new String[] {"ui.startupSyncResync", "ui.main.toolbar.exit"})
            {
                String label = values.getProperty(key);

                if (text == null || label == null || label.trim().isEmpty() || !text.contains(label))
                {
                    wrong.add(bundle.getName() + " does not name \"" + label + "\" (" + key + ") in: " + text);
                }
            }

            if (text == null || !text.contains("{0}")) wrong.add(bundle.getName() + " has no place for the reason: " + text);
        }

        assertTrue(wrong.isEmpty(), "the popup's sentence names a button in words its button does not carry, or leaves out"
            + " the reason: " + wrong);
    }

    /**
     * Allow Every Path, with nothing to open, says that track only one way can be driven stays as it is - the sentence its
     * confirmation says it in - rather than that every piece of track already runs both ways, on a railway still showing
     * a turnout with no address's red arrow.
     *
     * MUTATION: say again that everything runs both ways, in any language, and this fails.
     */
    @Test
    public void testNothingToOpenSaysWhatStaysOneWay() throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String confirm = values.getProperty("autolayout.ui.confirmAllowEveryPath");

            String nothing = values.getProperty("autosetup.ui.infoNothingOneWay");

            if (confirm == null || nothing == null || !confirm.contains("\n"))
            {
                wrong.add(bundle.getName() + " has no confirmation or no hint");

                continue;
            }

            // All but its last sentence, which says that Cancel undoes it
            String second = confirm.split("\n", 2)[1];
            String stays = second.substring(0, second.lastIndexOf(". ") + 1);

            if (stays.isEmpty() || !nothing.contains(stays)) wrong.add(bundle.getName() + ": " + nothing);
        }

        assertTrue(wrong.isEmpty(), "with nothing left to open, Allow Every Path does not say that track only one way can"
            + " be driven stays as it is (RSA37-C2): " + wrong);
    }

    /**
     * The refusals of non-atomic routes do not put their count before a plural noun: "1 locomotives have no
     * train length" in every language, and Polish wrong for 1 to 4.
     *
     * MUTATION: put the count back before the noun in any language, and this fails.
     */
    @Test
    public void testACountIsNotTheSubjectOfAPluralNoun() throws Exception
    {
        Map<String, String[]> nouns = new HashMap<>();

        nouns.put("messages.properties", new String[] {"locomotives", "pieces"});
        nouns.put("messages_cs.properties", new String[] {"lokomotiv", "\u00fasek"});
        nouns.put("messages_da.properties", new String[] {"lokomotiver", "spor"});
        nouns.put("messages_de.properties", new String[] {"Lokomotiven", "Gleisabschnitte"});
        nouns.put("messages_es.properties", new String[] {"locomotoras", "tramos"});
        nouns.put("messages_fr.properties", new String[] {"locomotives", "sections"});
        nouns.put("messages_it.properties", new String[] {"locomotive", "tratti"});
        nouns.put("messages_nl.properties", new String[] {"locomotieven", "spoorstukken"});
        nouns.put("messages_pl.properties", new String[] {"lokomotyw", "odcink"});
        nouns.put("messages_sv.properties", new String[] {"lok", "sp\u00e5r"});

        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            String[] its = nouns.get(bundle.getName());

            assertNotNull(its, "a bundle this does not know: " + bundle.getName());

            for (String key : new String[] {"autolayout.errorNonAtomicNeedsTrainLengths",
                "autolayout.errorNonAtomicNeedsLengths"})
            {
                String text = values.getProperty(key);

                for (String noun : its)
                {
                    if (text != null && text.contains("{0} " + noun)) wrong.add(bundle.getName() + " " + key + ": " + text);
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a refusal puts its count before a plural noun, and reads wrong for one: " + wrong);
    }

    /**
     * The lighter touch kept the reason the reader decides by: the half-measured approach's condition.
     *
     * MUTATION: drop it, and this fails.
     */
    @Test
    public void testTheLighterTouchKeptTheReasonsItNeeds() throws Exception
    {
        Properties english = SourceOf.english();

        assertTrue(english.getProperty("autosetup.ui.checkHalfMeasuredApproach").contains("have no length while others"
            + " do"), "the half-measured approach's finding no longer says when it applies, so"
            + " clearing the lengths reads as a way to silence it (RLV13-C6)");
    }

    /**
     * The right-click menu's Bulk Tools item says what it places: *Place All Trains at Their Homes*.
     *
     * MUTATION: put the old words back, and this fails.
     */
    @Test
    public void testPlaceAllSaysTrains() throws Exception
    {
        Properties english = SourceOf.english();

        assertEquals(english.getProperty("autolayout.ui.menuPlaceEveryTrainAtHome"), "Place All Trains at Their Homes ({0})",
            "the right-click menu's item does not say what it places - Adam asked for it to read Place All Trains at"
            + " Their Homes");
    }

    /**
     * The question before closing TrainControl with trains running names everything the exit leaves unsaved: where the
     * trains stand, any change to the autonomy settings, and the timetable's progress and edits since the last save (the
     * exit still saves nothing while anything runs, and says so).
     *
     * MUTATION: leave the settings out of the English sentence again, and this fails.
     */
    @Test
    public void testTheExitWarningNamesEverythingItLeavesUnsaved() throws Exception
    {
        Properties english = SourceOf.english();

        String said = english.getProperty("autolayout.ui.confirmExitAutonomyRunning");

        assertNotNull(said, "precondition: the bundle has no exit warning");

        assertTrue(said.contains("where they stand") && said.contains("timetable"), "the exit warning no longer says"
            + " where the trains are and the timetable are lost: " + said);

        assertTrue(said.contains("autonomy settings"), "the exit warning does not say that changes to the autonomy"
            + " settings are lost too, though the exit saves nothing while trains run (RSA49-C1): " + said);
    }

    /**
     * A locomotive card's second line on the Autonomy tab fits its card in every language (OB-559): with the main window
     * at its least size, three cards to a row and a scroll bar, the line has 229 px on Java 8 (231 on Java 21), less the
     * mark it can carry beside it (the house 18 px, the house and the (i) 35 px).  5.7 px a character was the densest of
     * these texts before OB-559, a guide that keeps natural text in the room: 40, 37 or 34 characters.  The pixels are
     * guaranteed by `ui.testEveryLanguageFitsTheEditors.testTheLocomotiveCardsFitInEveryLanguage`, which measures them.
     *
     * MUTATION: put back the English "Locomotive is not placed on the track diagram.", and this fails.
     */
    @Test
    public void testALocomotiveCardsLineFitsTheCard() throws Exception
    {
        Map<String, Integer> mark = new LinkedHashMap<>();

        mark.put("autolayout.ui.locNotOnGraph", 0);
        mark.put("autolayout.ui.noActivePath", 18);
        mark.put("autolayout.ui.doubleClickExecute", 18);
        mark.put("autolayout.ui.noAvailPaths", 35);

        List<File> files = SourceOf.bundles();
        List<String> over = new ArrayList<>();

        assertEquals(files.size(), LanguageFit.BUNDLED.length,
            "precondition: a bundle for each of LanguageFit.BUNDLED");

        for (File file : files)
        {
            Properties values = SourceOf.messagesOf(file);

            for (Map.Entry<String, Integer> key : mark.entrySet())
            {
                String text = values.getProperty(key.getKey());
                int cap = (int) ((229 - key.getValue()) / 5.7);

                assertNotNull(text, file.getName() + " has no " + key.getKey());

                if (text.length() > cap) over.add(file.getName() + " " + key.getKey() + ": " + text.length()
                    + " characters, at most " + cap + ": " + text);
            }
        }

        assertTrue(over.isEmpty(), "a locomotive card's line is too long for the card:\n" + String.join("\n", over));
    }

    /**
     * The end-of-line finding sends the user to a control that exists: Changing direction set to Must, in Station
     * Settings, each in its own bundle's words.
     *
     * MUTATION: put back "Mark it Trains Must Change Direction Here" in any bundle, and this fails.
     */
    @Test
    public void testTheEndOfALineFindingNamesRealControls() throws Exception
    {
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);
            String said = values.getProperty("autosetup.ui.checkStationAtTheEndOfALine").toLowerCase(Locale.ROOT);

            for (String label : new String[] {"autosetup.ui.stationTurning", "autosetup.ui.stationTurnMust",
                "autosetup.ui.menuStationSettings"})
            {
                String named = values.getProperty(label).replaceAll("[.\u2026]+$", "").toLowerCase(Locale.ROOT);
                if (!said.contains(named)) wrong.add(bundle.getName() + " does not name " + label + " (" + named + ")");
            }
        }

        assertTrue(wrong.isEmpty(), "the end-of-line finding names a control that does not exist: " + wrong);
    }

    /**
     * Every sentence that names Return Home names it as its button says it, in every language (OB-602), capitals and
     * all: a lowercase common noun ("le retour") is not the button.
     *
     * MUTATION: put back "Nachhauseschicken" in the German autosetup.ui.promptHomeFor, or "le retour" in the French
     * autolayout.ui.confirmCannotBeHomeHere, and this fails.
     */
    @Test
    public void testEverySentenceNamesReturnHomeAsItsButton() throws Exception
    {
        Properties english = SourceOf.english();
        List<String> keys = new ArrayList<>();
        for (String key : english.stringPropertyNames()) if (english.getProperty(key).contains("Return Home")) keys.add(key);
        assertTrue(keys.contains("autosetup.ui.promptHomeFor"), "precondition: the Home picker's prompt names Return Home");

        List<String> wrong = new ArrayList<>();
        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);
            String button = values.getProperty("ui.main.returnHome");
            for (String key : keys)
            {
                String text = values.getProperty(key);
                if (text == null || !text.contains(button))
                {
                    wrong.add(bundle.getName() + " " + key + " does not name \"" + button + "\": " + text);
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a sentence names Return Home in words its button does not carry: " + wrong);
    }

    /**
     * A refused number is told its range, in every language (OB-789): 250 was answered with "enter a valid integer", and
     * an address with "out of range", which name no range.  The address limits are the model's own.
     *
     * MUTATION: put back "Bitte geben Sie eine g\u00fcltige Ganzzahl ein" in the German
     * autolayout.ui.errorInvalidSpeedMultiplier, or write 81 for 80 in any loc.errorMM2AddressOutOfRange, and this fails.
     */
    @Test
    public void testARefusedNumberIsToldItsRange() throws Exception
    {
        String[][] ranges =
        {
            { "autolayout.ui.errorInvalidSpeedMultiplier", "200" },
            { "loc.errorMM2AddressOutOfRange", String.valueOf(Locomotive.MM2_MAX_ADDR) },
            { "loc.errorDCCAddressOutOfRange", String.valueOf(Locomotive.DCC_MAX_ADDR) },
            { "loc.errorMFXAddressOutOfRange", String.valueOf(Locomotive.MFX_MAX_ADDR) }
        };
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            for (String[] range : ranges)
            {
                String text = values.getProperty(range[0]);
                if (!text.matches(".*\\b1\\b.*\\b" + range[1] + "\\b.*")) wrong.add(bundle.getName() + " " + range[0] + ": " + text);
            }
        }

        assertTrue(wrong.isEmpty(), "a refused number is not told its range: " + wrong);
    }

    /**
     * A sentence that sends the user to a control, and the title of the window it opens, name it as the control does, in
     * every language (OB-789).
     *
     * MUTATION: write "Remarks" for "Notes" in the English search.ui.errorNoRailwayOrStartYear, and this fails.
     */
    @Test
    public void testASentenceNamesTheControlItSendsTo() throws Exception
    {
        String[][] named =
        {
            { "ui.deviceNotCentralStationOrUnreachable", "ui.main.toolbar.file", "ui.main.toolbar.changeIP" },
            { "search.ui.errorNoRailwayOrStartYear", "loc.ui.settingsTabNotes", "loc.ui.settingsTitle" },
            { "autosetup.ui.tooltipNeedsLocalLayout", "ui.main.toolbar.layouts", "ui.main.toolbar.downloadCSLayout" },
            { "autosetup.ui.labelLocomotiveExclusionsAt", "autosetup.ui.stationWhich", "autosetup.ui.stationWhichBlack" },
            { "autosetup.ui.labelLocomotivesAllowedAt", "autosetup.ui.stationWhich", "autosetup.ui.stationWhichWhite" },
            { "autosetup.ui.infoResumeFailed", "autosetup.ui.colWarnings" },
            { "autolayout.ui.confirmCannotBeHomeHere", "autosetup.ui.stationWhich" },
            { "autosetup.api.errorConfigurationNotLoaded", "autosetup.ui.colWarnings" },
            { "app.ui.locomotiveSelector", "ui.main.toolbar.browseDatabase" },
            { "loc.ui.syncWithCSDatabase", "ui.main.toolbar.syncDBWithCS" },
            { "ui.noIpEnteredShutdown", "ui.linkTrySimulation" }
        };
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            for (String[] sentence : named) for (String control : Arrays.copyOfRange(sentence, 1, sentence.length))
            {
                // A link is named by what follows its question
                String label = values.getProperty(control).replaceAll("^.*\\? |([.\u2026]+|\\s*:? ?\\{0\\})$", "").trim();
                if (!values.getProperty(sentence[0]).toLowerCase(Locale.ROOT).contains(label.toLowerCase(Locale.ROOT)))
                {
                    wrong.add(bundle.getName() + " " + sentence[0] + " does not name \"" + label + "\"");
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a sentence names a control in other words than the control: " + wrong);
    }

    /**
     * What to do about one situation is said alike wherever it is met, in every language: the last sentence of each pair
     * is the same (OB-788, OB-789).
     *
     * MUTATION: put back "Click the count at the top of the track diagram to see them." in the English
     * autosetup.ui.errorCannotBuildDetail, or "so the route would not run" in route.ui.testConditionsNotMet, and this fails.
     */
    @Test
    public void testOneRemedyIsSaidAlike() throws Exception
    {
        String[][] alike =
        {
            { "autosetup.ui.errorCannotBuildDetail", "autolayout.ui.errorCannotStartWithErrors" },
            { "autolayout.ui.errorCannotEditMultiUnitsWhileRunning", "autolayout.ui.errorCannotEditLocomotivesWhileRunning" },
            { "route.ui.testConditionsNotMet", "route.ui.testConditionsMet" }
        };

        for (File bundle : SourceOf.bundles()) for (String[] pair : alike)
        {
            assertEquals(lastSentence(bundle, pair[0]), lastSentence(bundle, pair[1]), bundle.getName() + " words " + pair[0]
                + " and " + pair[1] + " in two ways");
        }
    }

    private static String lastSentence(File bundle, String key) throws Exception
    {
        String text = SourceOf.messagesOf(bundle).getProperty(key);
        return text.substring(text.lastIndexOf(". ") + 1).trim();
    }

    /**
     * One thing has one name (OB-789): no bundle writes a shortcut with "Control+", and the English one has no second word
     * for a switch, a railway or the Autonomy tab.
     *
     * MUTATION: put back "(Control+K)" in any layout.ui.tooltipGrid, or "the Auto tab" in autosetup.ui.infoResumeFailed,
     * and this fails.
     */
    @Test
    public void testOneThingHasOneName() throws Exception
    {
        Pattern shortcut = Pattern.compile("\\bControl ?\\+|\\+Control\\b");
        Pattern second = Pattern.compile("(?i)\\bturnouts?\\b|\\brailroads?\\b|three-way point|\\bAuto tab\\b|\\bLayout Editor\\b");
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);

            for (String key : values.stringPropertyNames())
            {
                String text = values.getProperty(key);
                if (shortcut.matcher(text).find() || bundle.getName().equals(ENGLISH_BUNDLE) && second.matcher(text).find())
                {
                    wrong.add(bundle.getName() + " " + key + ": " + text);
                }
            }
        }

        assertTrue(wrong.isEmpty(), "a second name for one thing: " + wrong);
    }

    /** Each language's words for a station out of service, and for by hand. */
    private static final String[][] WORDS =
    {
        { "messages.properties", "out of service", "by hand" },
        { "messages_cs.properties", "mimo provoz", "ru\u010dn\u011b" },
        { "messages_da.properties", "ude af drift", "manuelt" },
        { "messages_de.properties", "au\u00dfer betrieb", "von hand" },
        { "messages_es.properties", "fuera de servicio", "a mano" },
        { "messages_fr.properties", "hors service", "\u00e0 la main" },
        { "messages_it.properties", "fuori servizio", "a mano" },
        { "messages_nl.properties", "buiten dienst", "met de hand" },
        { "messages_pl.properties", "wy\u0142\u0105czon\\S+ z ruchu", "r\u0119cznie" },
        { "messages_sv.properties", "ur drift", "manuellt" }
    };

    /**
     * A station with both boxes unticked is out of service in every sentence, in every language (OB-794), and a locked
     * locomotive window also says that a train sent by hand locks it (OB-803).
     *
     * MUTATION: put back "Switched off." in the English autolayout.why.inactive, or "Die Autonomie l\u00e4uft." alone in the
     * German loc.ui.settingsAutonomyStrip, and this fails.
     */
    @Test
    public void testAStationIsOutOfServiceInOneWord() throws Exception
    {
        String[] keys = { "autolayout.why.inactive", "autolayout.why.startInactive", "autolayout.whyHomeOutOfService",
            "autolayout.whyHomeStartOutOfService", "autolayout.ui.confirmCannotBeHomeHere", "autolayout.ui.errorNothingStarted",
            "autolayout.warningSkipAutonomousInactiveLoc", "autolayout.errorInactiveStation",
            "autolayout.errorInactiveIntermediatePoint", "autolayout.errorInactivePointInAutoRun",
            "autosetup.log.outOfServiceOffTheContact", "autosetup.ui.stationMatrixHomeHelp",
            "autosetup.ui.stationNothingCanPass", "autosetup.ui.testSquareIsOutOfService" };
        List<String> wrong = new ArrayList<>();

        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);
            String[] words = Arrays.stream(WORDS).filter(row -> row[0].equals(bundle.getName())).findFirst().get();

            for (String key : keys) if (!says(values, key, words[1])) wrong.add(bundle.getName() + " " + key + ": " + values.getProperty(key));

            String strip = "loc.ui.settingsAutonomyStrip";
            if (!says(values, strip, words[2])) wrong.add(bundle.getName() + " " + strip + ": " + values.getProperty(strip));
        }

        assertTrue(wrong.isEmpty(), "a sentence has another word for it: " + wrong);
    }

    private static boolean says(Properties values, String key, String words)
    {
        return Pattern.compile(words).matcher(values.getProperty(key).toLowerCase(Locale.ROOT).replace('-', ' ')).find();
    }

    /**
     * The route editor's Help says of Test Condition what its tooltip says (OB-803): whether the conditions are met now.
     *
     * MUTATION: put back "says whether this route would fire" in the English route.ui.tooltipTestConditions, and this fails.
     */
    @Test
    public void testTheHelpSaysWhatTestConditionsTooltipSays() throws Exception
    {
        for (File bundle : SourceOf.bundles())
        {
            Properties values = SourceOf.messagesOf(bundle);
            String help = values.getProperty("route.ui.frameHelp").toLowerCase(Locale.ROOT);
            String tip = values.getProperty("route.ui.tooltipTestConditions").toLowerCase(Locale.ROOT).replaceAll("\\.$", "");

            assertTrue(help.substring(help.lastIndexOf("\n\n")).contains(tip), bundle.getName() + ": the Help does not say \"" + tip
                + "\"");
        }
    }

    /**
     * A tooltip made in code names the Control key as the bundles' tooltips do, in every language (OB-803).
     *
     * MUTATION: return "Ctrl" alone from ControlHints.control, or set "Ctrl+L" on a check box in LayoutEditor, and this fails.
     */
    @Test
    public void testATooltipMadeInCodeNamesControlAsTheBundlesDo() throws Exception
    {
        Locale before = I18n.getLocale();
        try
        {
            for (File bundle : SourceOf.bundles())
            {
                String language = bundle.getName().equals(ENGLISH_BUNDLE) ? "en" : bundle.getName().substring(9, 11);
                I18n.setLocale(new Locale(language));

                assertEquals("(" + ControlHints.control() + "+B)", SourceOf.messagesOf(bundle)
                    .getProperty("autosetup.ui.tooltipMaxTrainLengthKey"), bundle.getName());
            }
        }
        finally
        {
            I18n.setLocale(before);
        }

        for (String literal : new String[] {"\"Ctrl+", "\"Control\", \"Ctrl\""})
        {
            assertFalse(SourceOf.allCode().contains(literal), "a tooltip in the code names the key in English: " + literal);
        }
    }
}
