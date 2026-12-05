package core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.SourceOf;

/**
 * Every translation keeps the English message's shape, is left in English only where that is meant, shows no key name
 * as text, and keeps its language's terms and register (FR-274): the mechanical half of the translation review, made
 * permanent.  Each check is a function of the bundles, so `testTheChecksCatchPlantedDefects` hands every one a planted
 * defect.  Needs no model, no socket and no display.
 */
public class testTranslationsKeepTheirShape
{
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\d+[^}]*\\}|%[sd]");
    private static final Pattern LINE_BREAK = Pattern.compile("\n|<br\\s*/?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("</?[a-zA-Z][a-zA-Z0-9]*");
    private static final Pattern WORD = Pattern.compile("\\p{L}{2,}");
    private static final Pattern KEY_LIKE = Pattern.compile("\\b[a-z]\\w*(?:\\.\\w+)+\\b");

    /** A key literal handed straight to something that shows text: the user then reads the key, not its message. */
    private static final Pattern RAW_SINK = Pattern.compile(
        "(?:\\bnew\\s+(?:\\w*(?:Exception|Error)|J[A-Z]\\w*)|\\.(?:setText|setToolTipText|setTitle|println|print|append"
        + "|log|warning|severe|info)|\\bshow(?:Message|Confirm|Option|Input)Dialog\\s*\\([^,()]*,)\\s*\\(?\\s*\"([^\"\\\\]+)\"");

    /** What the three shape checks compare: placeholders as a set (a translation may name one twice), the others counted. */
    private static final Map<String, Function<String, Object>> SHAPES = new LinkedHashMap<>();

    static
    {
        SHAPES.put("placeholders", value -> new TreeSet<>(found(PLACEHOLDER, value)));
        SHAPES.put("line breaks", value -> found(LINE_BREAK, value).size());
        SHAPES.put("HTML tags", value ->
        {
            List<String> tags = found(TAG, value.toLowerCase(java.util.Locale.ROOT));
            Collections.sort(tags);
            return tags;
        });
    }

    /** The prefix of the Routes tab's keys, which the German Fahrstra\u00dfe rule reads alone. */
    private static final String ROUTES_TAB = "route.";

    /** Keys whose text is meant to read as the English does in some language: names, key caps, units, shared words. */
    private static final Set<String> MEANT_AS_ENGLISH = words(
        "app.title autolayout.ui.reversible autolayout.ui.tailCrossedVia autolayout.ui.whyColumnStation "
        + "autosetup.ui.captionFilterFindings autosetup.ui.countErrorsOne autosetup.ui.findingOnPage "
        + "autosetup.ui.labelLocomotiveRoster autosetup.ui.menuConfigurations autosetup.ui.presetStation "
        + "autosetup.ui.presetTerminus autosetup.ui.sideW autosetup.ui.stationAnswerNo autosetup.ui.stationName "
        + "autosetup.ui.stationPriority autosetup.ui.stationsPicked autosetup.ui.testVia "
        + "autosetup.ui.tooltipMaxTrainLengthKey autosetup.ui.trainTrain autosetup.ui.whyStationOnPage error.generic "
        + "layout.dimensions layout.route layout.signal layout.signalAddr layout.tunnel "
        + "layout.ui.errorDownloadFailedWithMessage layout.ui.menuDiagram layout.ui.sidebarPages loc.locomotives "
        + "loc.multiUnitLinked loc.ui.cropZoom loc.ui.errorLocomotiveEditException loc.ui.labelNotes "
        + "loc.ui.settingsColumnFn loc.ui.settingsColumnTest loc.ui.settingsMetadata loc.ui.settingsTabMultiUnit "
        + "loc.ui.settingsTabNotes log.cs3Firmware page.ui.labelDefaultPageName page.ui.pageNo page.ui.plainPageName "
        + "route.kind.SIGNAL route.reads.route route.reads.signal route.ui.frameColProtocol route.ui.frameName "
        + "route.ui.id route.ui.route stats.ui.columnLocomotive stats.ui.labelLocomotivePlural "
        + "stats.ui.labelLocomotiveSingular swing.fileChooser.details swing.fileChooser.detailsTip "
        + "swing.fileChooser.help swing.fileChooser.homeFolder swing.fileChooser.nameHeader swing.fileChooser.typeHeader "
        + "swing.optionPane.inputTitle swing.optionPane.messageTitle sync.ui.centralStation sync.ui.name "
        + "timetable.ui.columnDestination timetable.ui.columnIndex timetable.ui.columnLocomotive "
        + "timetable.ui.columnStart ui.debug ui.details ui.help ui.images ui.log.markError ui.log.showInfo "
        + "ui.main.enterButton ui.main.layoutLabel ui.main.pageLabel ui.main.shiftButton ui.main.sortByName "
        + "ui.main.station ui.main.toolbar.azertyKeyboard ui.main.toolbar.debug ui.main.toolbar.file "
        + "ui.main.toolbar.help ui.main.toolbar.layouts ui.main.toolbar.locomotives ui.main.toolbar.qwertyKeyboard "
        + "ui.main.toolbar.qwertzKeyboard ui.main.toolbar.routes ui.main.tooltip.connection ui.name ui.no ui.ok "
        + "ui.tooltip.Layout ui.tooltip.Log ui.tooltip.Routes "
        // Not settled: a native reader may want these translated (FR-274)
        + "autosetup.ui.testColorAmber loc.ui.settingsColumnPreset ui.main.powerON ui.update.download");

    /**
     * Each language's terms and register, as `language :: what a value must not say :: the rule :: the keys that still
     * say it`, and optionally `:: the key prefix the rule reads`.  The fourth part only shrinks: a key fixed comes off.
     */
    private static final String[][] TERMS = rules(
        // The autonomy feature keeps its own word (D195)
        "da :: [Aa]utomatik :: autonomy is autonomi, not automatik :: ",
        "de :: Automatik :: autonomy is Autonomie, not Automatik :: ",
        "es :: automatizaci\u00f3n :: autonomy is autonom\u00eda, not automatizaci\u00f3n :: ",
        "fr :: [Aa]utomatisme :: autonomy is autonomie, not automatisme :: ",
        "it :: [Aa]utomazione :: autonomy is autonomia, not automazione :: ",
        "nl :: [Aa]utomatisering :: autonomy is autonomie, not automatisering :: ",
        "pl :: [Aa]utomatyk :: autonomy is autonomia, not automatyka :: ",

        // German: Sie, Fahrstra\u00dfe on the Routes tab, Synchronisierung, Schaltfl\u00e4che
        "de :: \\b(?:[Dd]u|[Dd]ich|[Dd]ir|[Dd]eine?[mnrs]?)\\b :: German says Sie, never du :: ",
        "de :: Synchronisation :: German says Synchronisierung :: ",
        "de :: \\bButtons?\\b :: German says Schaltfl\u00e4che :: layout.ui.controlledByGreenBtn "
            + "loc.ui.assignToActiveButton loc.ui.menuAssignToButton loc.ui.menuClearButton loc.ui.messageClickToAssign "
            + "loc.ui.messageNoActiveButton",
        "de :: \\bRouten?\\b :: the Routes tab says Fahrstra\u00dfe; Route is autonomy's word ::  :: " + ROUTES_TAB,

        // Spanish says usted; Italian says Fai clic; Dutch says de Central Station
        "es :: \\b(?:[Hh]az|[Ee]lige|Vuelve a|[Rr]enombra|[Dd]etenla)\\b :: Spanish says usted, never t\u00fa :: "
            + "autolayout.rules.noTripThroughAuto autolayout.rules.notChosen "
            + "autolayout.ui.errorLayoutStateInvalidRevalidateJson autolayout.ui.tooltip.currentLocation "
            + "autosetup.ui.checkUnnamedStation autosetup.ui.flyAutoOffNow autosetup.ui.flyAutoOnChange "
            + "autosetup.ui.flyEntryChange autosetup.ui.flyExitChange autosetup.ui.stationMatrixAutoHelp "
            + "layout.ui.infoChooseFolderForCentralStationDownload layout.ui.tooltipCutTile layout.ui.tooltipPasteTile "
            + "layout.ui.tooltipPlaceNewComponent layout.ui.tooltipRightClickOptions loc.addressUpdateDeferredWhileRunning "
            + "loc.ui.clickToAssign loc.ui.importCsvDuplicatesInfo loc.ui.importCsvWhyTaken "
            + "loc.ui.labelNoLocomotiveClickHere loc.ui.messageClickToAssign loc.ui.tooltip.cropCheckbox "
            + "route.syncLeftRunningRoute route.ui.conditionWordDisagrees route.ui.conditionWordJoinsNothing "
            + "route.ui.errorRouteAlreadyExistsPickDifferentName route.ui.frameHelp route.ui.frameLogicDisagrees "
            + "route.ui.tooltipRedo ui.infoRestoreComplete ui.main.infoUpdateFound ui.main.toolbar.tooltip.modifyLayout "
            + "ui.main.toolbar.tooltip.switchToCSLayout ui.main.tooltip.locKeyMapping ui.main.tooltip.routingLogic "
            + "ui.update.errorNotWhole",
        "it :: (?:^|[.!?]\\s+)Clic per\\b :: Italian says Fai clic per, not Clic per :: ",
        "nl :: \\bhet Central Station :: Dutch says de Central Station :: layout.ui.errorNoLayoutFromCentralStation "
            + "layout.ui.warnFolderUnreadAtStart loc.addressUpdateDeferredWhileRunning loc.invalidCs2Locomotive "
            + "loc.renameAmbiguousCentralStationDuplicate loc.renameAmbiguousDuplicateAddress loc.renameApplied "
            + "loc.renameCycleRefused loc.renameKept loc.renameKeptAsAnswered loc.ui.infoCroppedFromCentralStation "
            + "route.syncKeptArmed route.syncKeptArmedNoSensor route.syncLeftRunningRoute route.unparseableCs2Route");

    private interface Check
    {
        List<String> find(Properties english, Properties translated, String language);
    }

    /**
     * MUTATION: drop `{1}` from any translation of a two-placeholder key (say `autolayout.ui.tailCrossedVia` in de) and
     * this fails naming it; a repeated placeholder is allowed.
     */
    @Test
    public void testEveryTranslationKeepsTheEnglishPlaceholders() throws Exception
    {
        assertNone(everyTranslation((en, tr, lang) -> shapeProblems("placeholders", en, tr, lang)),
            "a translation's placeholders differ from the English, so a name or a number is lost or shown raw");
    }

    /** MUTATION: drop a `\n` from a translation of a two-line message and this fails naming it. */
    @Test
    public void testEveryTranslationKeepsTheEnglishLineBreaks() throws Exception
    {
        assertNone(everyTranslation((en, tr, lang) -> shapeProblems("line breaks", en, tr, lang)),
            "a translation breaks its lines (\\n, <br>) differently from the English");
    }

    /** MUTATION: drop a `</b>` from a translation of an HTML message and this fails naming it. */
    @Test
    public void testEveryTranslationKeepsTheEnglishHtmlTags() throws Exception
    {
        assertNone(everyTranslation((en, tr, lang) -> shapeProblems("HTML tags", en, tr, lang)),
            "a translation's HTML tags differ from the English, so its message draws garbled");
    }

    /** MUTATION: set any translation of `ui.cancel` to the English text and this fails naming it. */
    @Test
    public void testTextIsLeftInEnglishOnlyWhereMeant() throws Exception
    {
        assertNone(everyTranslation(testTranslationsKeepTheirShape::leftInEnglish),
            "a translation reads exactly as the English.  Translate it, or, where the English is meant (a name, a key"
            + " cap, a word the language shares), add the key to MEANT_AS_ENGLISH");
    }

    /**
     * No key name shows as text: no value says a key's name, and no key literal goes straight to something that shows
     * text instead of through I18n.
     *
     * MUTATION: `throw new IllegalStateException("ui.ok")` anywhere in src, or a value set to a key's name, fails it.
     */
    @Test
    public void testNoKeyNameShowsAsText() throws Exception
    {
        Map<String, Properties> bundles = bundlesByLanguage();
        List<String> found = new ArrayList<>();

        for (Map.Entry<String, Properties> each : bundles.entrySet())
        {
            found.addAll(keyNamesAsText(bundles.get("en"), each.getValue(), each.getKey()));
        }

        found.addAll(rawKeysInSource(SourceOf.code(), bundles.get("en").stringPropertyNames()));

        assertNone(found, "a key's name reaches the user as text");
    }

    /** MUTATION: write `du` into any German value, or `Clic per` into an Italian one, and this fails naming it. */
    @Test
    public void testEachLanguageKeepsItsTermsAndRegister() throws Exception
    {
        assertNone(everyTranslation((en, tr, lang) -> termProblems(tr, lang)),
            "a translation breaks its language's terms or register (TERMS in this test)");
    }

    /**
     * Every allowance is still used: a key on MEANT_AS_ENGLISH or a TERMS list that no longer needs it licenses whatever
     * is written into it next.
     */
    @Test
    public void testEveryAllowanceIsStillNeeded() throws Exception
    {
        Map<String, Properties> bundles = bundlesByLanguage();
        Properties english = bundles.remove("en");
        Set<String> stale = new TreeSet<>(MEANT_AS_ENGLISH);

        for (Map.Entry<String, Properties> each : bundles.entrySet())
        {
            for (String key : MEANT_AS_ENGLISH)
            {
                if (english.getProperty(key, "").equals(each.getValue().getProperty(key))) stale.remove(key);
            }
        }

        for (String[] rule : TERMS)
        {
            Pattern says = Pattern.compile(rule[1]);

            for (String key : words(rule[3]))
            {
                if (!says.matcher(bundles.get(rule[0]).getProperty(key, "")).find()) stale.add(rule[0] + " " + key);
            }
        }

        assertTrue(stale.isEmpty(), "these allowances are no longer needed; take them out of this test: " + stale);
    }

    /** Every check above goes red on its defect, planted in a two-bundle stand-in, and stays green on a clean one. */
    @Test
    public void testTheChecksCatchPlantedDefects()
    {
        Properties english = properties("plant.move", "Move {0} to {1}.", "plant.lines", "One\nTwo",
            "plant.tags", "<html><b>Stop</b> now</html>", "plant.words", "Locomotive settings", "plant.key", "Name");
        Properties clean = properties("plant.move", "Bewegen Sie {1} nach {0}, {0}.", "plant.lines", "Eins\nZwei",
            "plant.tags", "<html><b>Halt</b> jetzt</html>", "plant.words", "Lokeinstellungen", "plant.key", "Bezeichnung");
        Properties broken = properties("plant.move", "Bewegen Sie {0}.", "plant.lines", "Eins Zwei",
            "plant.tags", "<html>Halt jetzt</html>", "plant.words", "Locomotive settings", "plant.key", "plant.words");

        for (String shape : SHAPES.keySet())
        {
            assertTrue(shapeProblems(shape, english, clean, "de").isEmpty(), shape + " flags a clean translation");
            assertFalse(shapeProblems(shape, english, broken, "de").isEmpty(), shape + " misses a planted defect");
        }

        assertTrue(leftInEnglish(english, clean, "de").isEmpty());
        assertEquals(leftInEnglish(english, broken, "de"), Collections.singletonList("de plant.words"));
        assertTrue(keyNamesAsText(english, clean, "de").isEmpty());
        assertFalse(keyNamesAsText(english, broken, "de").isEmpty(), "a value saying a key's name went unseen");

        assertEquals(rawKeysInSource(Collections.singletonMap("src/Plant.java",
            "        if (x) throw new IllegalStateException(\"plant.words\");\n        I18n.t(\"plant.words\");\n"),
            english.stringPropertyNames()).size(), 1, "a key literal thrown as exception text went unseen");

        assertTrue(termProblems(clean, "de").isEmpty());
        assertFalse(termProblems(properties("plant.words", "Klicke, wenn du willst"), "de").isEmpty());
        assertFalse(termProblems(properties("plant.words", "Clic per scegliere"), "it").isEmpty());
        assertTrue(termProblems(properties("plant.words", "Fai clic per scegliere"), "it").isEmpty());
        assertFalse(termProblems(properties(ROUTES_TAB + "plant", "Route l\u00f6schen"), "de").isEmpty());
        assertTrue(termProblems(properties("autosetup.plant", "Route l\u00f6schen"), "de").isEmpty());
    }

    private static List<String> shapeProblems(String shape, Properties english, Properties translated, String language)
    {
        List<String> out = new ArrayList<>();

        for (String key : new TreeSet<>(english.stringPropertyNames()))
        {
            String value = translated.getProperty(key);
            if (value == null) continue;

            Object want = SHAPES.get(shape).apply(english.getProperty(key));
            Object got = SHAPES.get(shape).apply(value);

            if (!want.equals(got)) out.add(language + " " + key + ": " + got + ", English " + want);
        }

        return out;
    }

    private static List<String> leftInEnglish(Properties english, Properties translated, String language)
    {
        List<String> out = new ArrayList<>();

        for (String key : new TreeSet<>(english.stringPropertyNames()))
        {
            String value = english.getProperty(key);
            boolean hasWords = WORD.matcher(TAG.matcher(PLACEHOLDER.matcher(value).replaceAll("")).replaceAll("")).find();

            if (hasWords && value.equals(translated.getProperty(key)) && !MEANT_AS_ENGLISH.contains(key))
            {
                out.add(language + " " + key);
            }
        }

        return out;
    }

    private static List<String> keyNamesAsText(Properties english, Properties translated, String language)
    {
        List<String> out = new ArrayList<>();

        for (String key : new TreeSet<>(translated.stringPropertyNames()))
        {
            for (String named : found(KEY_LIKE, translated.getProperty(key)))
            {
                if (english.containsKey(named)) out.add(language + " " + key + " says " + named);
            }
        }

        return out;
    }

    private static List<String> rawKeysInSource(Map<String, String> code, Set<String> keys)
    {
        List<String> out = new ArrayList<>();

        for (Map.Entry<String, String> file : code.entrySet())
        {
            Matcher sink = RAW_SINK.matcher(file.getValue());

            while (sink.find())
            {
                if (keys.contains(sink.group(1))) out.add(file.getKey() + ": " + sink.group().trim());
            }
        }

        return out;
    }

    private static List<String> termProblems(Properties translated, String language)
    {
        List<String> out = new ArrayList<>();

        for (String[] rule : TERMS)
        {
            if (!rule[0].equals(language)) continue;

            Pattern says = Pattern.compile(rule[1]);
            Set<String> known = words(rule[3]);

            for (String key : new TreeSet<>(translated.stringPropertyNames()))
            {
                if (!key.startsWith(rule[4]) || known.contains(key)) continue;
                if (says.matcher(translated.getProperty(key)).find()) out.add(language + " " + key + ": " + rule[2]);
            }
        }

        return out;
    }

    private static List<String> everyTranslation(Check check) throws Exception
    {
        Map<String, Properties> bundles = bundlesByLanguage();
        Properties english = bundles.remove("en");
        List<String> out = new ArrayList<>();

        for (Map.Entry<String, Properties> each : bundles.entrySet())
        {
            out.addAll(check.find(english, each.getValue(), each.getKey()));
        }

        return out;
    }

    /** The eight bundles by language, English as `en`, read as the application reads them. */
    private static Map<String, Properties> bundlesByLanguage() throws Exception
    {
        Map<String, Properties> out = new TreeMap<>();

        for (File bundle : testMessageBundles.bundles())
        {
            String name = bundle.getName();
            out.put(name.equals("messages.properties") ? "en" : name.substring(9, name.indexOf('.')),
                testMessageBundles.valuesOf(bundle));
        }

        assertEquals(out.keySet(), new TreeSet<>(Arrays.asList("da", "de", "en", "es", "fr", "it", "nl", "pl")),
            "precondition: the bundles found");

        return out;
    }

    private static void assertNone(List<String> found, String what)
    {
        assertTrue(found.isEmpty(), what + ":\n    " + String.join("\n    ", found));
    }

    private static List<String> found(Pattern pattern, String text)
    {
        List<String> out = new ArrayList<>();
        Matcher m = pattern.matcher(text);

        while (m.find()) out.add(m.group());

        return out;
    }

    private static Set<String> words(String text)
    {
        return new HashSet<>(Arrays.asList(text.trim().isEmpty() ? new String[0] : text.trim().split("\\s+")));
    }

    private static String[][] rules(String... lines)
    {
        String[][] out = new String[lines.length][];

        for (int i = 0; i < lines.length; i++) out[i] = (lines[i] + " ::  :: ").split(" :: ", -1);

        return out;
    }

    private static Properties properties(String... pairs)
    {
        Properties out = new Properties();

        for (int i = 0; i < pairs.length; i += 2) out.setProperty(pairs[i], pairs[i + 1]);

        return out;
    }
}
