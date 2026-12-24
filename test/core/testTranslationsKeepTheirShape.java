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

    /** Something that shows text: a key literal anywhere in its arguments is read by the user as the key, not its message. */
    private static final Pattern RAW_SINK = Pattern.compile(
        "(?:\\bnew\\s+(?:\\w+\\s*\\.\\s*)*(?:\\w*(?:Exception|Error)|J[A-Z]\\w*)|\\.(?:setText|setToolTipText|setTitle"
        + "|println|print|append|log|warning|severe|info)|\\bshow(?:Message|Confirm|Option|Input)Dialog)\\s*\\(");
    private static final Pattern LITERAL = Pattern.compile("\"([^\"\\\\\\n]+)\"");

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

    /**
     * Keys whose text is meant to read as the English does, each as `key = the languages` where it is meant: names, key
     * caps, units, shared words.  A key is licensed only in the languages listed for it.
     */
    private static final Map<String, Set<String>> MEANT_AS_ENGLISH = meant(
        "app.title = cs da de es fr it nl pl sv; autolayout.ui.reversible = es; "
        + "autolayout.ui.tailCrossedVia = da it nl sv; autolayout.ui.whyColumnStation = da nl sv; "
        + "autosetup.ui.compassE = es fr it pl; autosetup.ui.compassN = da de es fr it nl pl sv; "
        + "autosetup.ui.compassS = da de es fr it pl sv; autosetup.ui.compassW = de nl pl; "
        + "autosetup.ui.captionFilterFindings = da de nl sv; autosetup.ui.countErrorsOne = es; "
        + "autosetup.ui.findingOnPage = fr; autosetup.ui.labelLocomotiveRoster = fr; "
        + "autosetup.ui.menuConfigurations = fr; autosetup.ui.presetStation = da nl sv; "
        + "autosetup.ui.presetTerminus = fr; autosetup.ui.sideW = nl; "
        + "autosetup.ui.stationAnswerNo = es it; autosetup.ui.stationInfoGeneral = es; "
        + "autosetup.ui.stationInfoTrains = fr; autosetup.ui.stationName = de; "
        + "autosetup.ui.stationPriority = fr; autosetup.ui.stationsPicked = nl; "
        + "autosetup.ui.testVia = da fr it nl sv; "
        + "autosetup.ui.tooltipMaxTrainLengthKey = da es fr it nl pl sv; autosetup.ui.trainTrain = fr; "
        + "autosetup.ui.whyStationOnPage = fr; error.generic = es; layout.dimensions = da de; "
        + "layout.route = nl; layout.signal = da de fr sv; layout.signalAddr = da de fr sv; "
        + "layout.tunnel = da de fr nl sv; layout.ui.errorDownloadFailedWithMessage = es; "
        + "layout.ui.menuDiagram = da; layout.ui.sidebarPages = fr; loc.locomotives = fr; "
        + "loc.multiUnit = da es fr; loc.multiUnitLinked = cs da de es fr it nl pl sv; loc.ui.cropZoom = da de es fr it nl sv; "
        + "loc.ui.errorLocomotiveEditException = es; "
        + "loc.ui.settingsColumnFn = cs da de es fr it nl pl sv; loc.ui.settingsColumnTest = cs nl sv; "
        + "loc.ui.settingsColumnPreset = de; " // German says Preset throughout the Functions tab
        + "loc.ui.settingsMetadata = da nl sv; loc.ui.settingsTabMultiUnit = da es fr it nl pl; "
        + "loc.ui.settingsTabNotes = fr; log.cs3Firmware = da sv; page.ui.labelDefaultPageName = fr; "
        + "page.ui.pageNo = fr; page.ui.plainPageName = fr; route.kind.SIGNAL = da de fr sv; "
        + "route.reads.route = nl; route.reads.signal = da de fr sv; route.ui.frameColProtocol = nl; "
        + "route.ui.frameName = de; route.ui.id = cs da de es fr it nl pl sv; route.ui.route = nl; "
        + "stats.ui.columnLocomotive = fr; stats.ui.labelLocomotivePlural = fr; "
        + "stats.ui.labelLocomotiveSingular = fr; swing.fileChooser.details = de nl; "
        + "swing.fileChooser.detailsTip = de nl; swing.fileChooser.help = nl; "
        + "swing.fileChooser.homeFolder = it; swing.fileChooser.nameHeader = de; "
        + "swing.fileChooser.typeHeader = da fr nl; swing.optionPane.inputTitle = it; "
        + "swing.optionPane.messageTitle = fr; sync.ui.centralStation = cs nl sv; sync.ui.name = de; "
        + "timetable.ui.columnDestination = da fr; timetable.ui.columnIndex = de fr sv; "
        + "timetable.ui.columnLocomotive = fr; timetable.ui.columnStart = cs da de sv; ui.debug = da de it; "
        + "ui.details = de nl; ui.help = nl; ui.images = fr; ui.log.markError = es; "
        + "ui.log.showInfo = da de es it nl pl sv; ui.main.enterButton = cs da nl pl sv; "
        + "ui.main.layoutLabel = da de; ui.main.pageLabel = fr; ui.main.shiftButton = cs da nl pl sv; "
        + "ui.main.sortByName = de; ui.main.station = cs da de es fr it nl pl sv; "
        + "ui.main.toolbar.azertyKeyboard = cs da de es fr it nl pl sv; ui.main.toolbar.debug = de it; "
        + "ui.main.toolbar.file = it; ui.main.toolbar.help = nl; ui.main.toolbar.layouts = da de; "
        + "ui.main.toolbar.locomotives = fr; ui.main.toolbar.qwertyKeyboard = cs da de es fr it nl pl sv; "
        + "ui.main.toolbar.qwertzKeyboard = cs da de es fr it nl pl sv; ui.main.toolbar.routes = nl; "
        + "ui.main.tooltip.connection = da; ui.name = de; ui.no = es it; ui.ok = cs da de fr it nl pl sv; "
        + "ui.tooltip.Layout = da de; ui.tooltip.Log = da de; ui.tooltip.Routes = nl; "
        + "ui.update.download = da;"); // Danish says Download throughout the update dialog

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
        "sv :: [Aa]utomatik :: autonomy is autonomi, not automatik :: ",
        // Czech the other way round: "I like automatick\u00fd provoz"
        "cs :: [Aa]utonom[in] :: autonomy is automatick\u00fd provoz, not autonomie :: ",

        // German: Sie, Fahrstra\u00dfe on the Routes tab, Synchronisierung, Schaltfl\u00e4che
        "de :: \\b(?:[Dd]u|[Dd]ich|[Dd]ir|[Dd]eine?[mnrs]?)\\b :: German says Sie, never du :: ",
        "de :: Synchronisation :: German says Synchronisierung :: ",
        "de :: \\bButtons?\\b :: German says Schaltfl\u00e4che (a Keyboard tab locomotive key stays Button) :: "
            + "loc.ui.assignToActiveButton loc.ui.menuAssignToButton loc.ui.menuClearButton loc.ui.messageClickToAssign "
            + "loc.ui.messageNoActiveButton",
        "de :: \\bRouten?\\b :: the Routes tab says Fahrstra\u00dfe; Route is autonomy's word ::  :: " + ROUTES_TAB,

        // Spanish says usted; Italian says Fai clic; Dutch says de Central Station
        "es :: \\b[Hh]az\\b|\\b(?:[Tt]us?|[Qq]uieres|[Pp]uedes|[Tt]ienes)\\b|(?:^|[.:;,]\\s+|\\b[yo]\\s+)(?:[Ee]lige|[Vv]uelve a"
            + "|[Rr]enombra|[Dd]etenl[ao]s?|[Ii]ntroduce|[Ss]elecciona|[Cc]onsulta|[Cc]omprueba|[Ee]limina primero|[Pp]rueba a"
            + "|[Rr]evisa|[Aa]rrastra)\\b|(?:^|[.:;]\\s+)Espera a\\b :: Spanish says usted, never t\u00fa :: ",
        "it :: (?:^|[.!?]\\s+)Clic per\\b :: Italian says Fai clic per, not Clic per :: ",
        "nl :: \\b[Hh]et Central Station :: Dutch says de Central Station :: ",
        "nl :: \\b(?:[Jj]e|[Jj]ouw|[Jj]ij|[Jj]ezelf|[Jj]ou)\\b :: Dutch says u, never je :: ",

        // Czech: trasa on the Routes tab, cesta between stations; the Central Station by its name; p\u0159ipojen\u00ed to it
        "cs :: (?<!\\p{L})(?<!\\bna )[Cc]est(?:a|y|\u011b|u|o|ou|\u00e1m|\u00e1ch|ami)?(?!\\p{L}) :: the Routes tab says trasa; cesta is"
            + " autonomy's word ::  :: " + ROUTES_TAB,
        "cs :: [Cc]entr[a\u00e1]ln\\p{L}* stanic :: the device is Central Station or centr\u00e1la; stanice is where trains stop :: ",
        "cs :: (?:(?<!\\p{L})[Ss]|[Pp]ro)pojen\\p{L}*(?: \\p{Lu}+)? (?:s|k) Central :: the network is p\u0159ipojen\u00ed; propojen\u00ed links"
            + " pages, spojen\u00ed joins two points :: ",

        // French puts a space before a colon; every language writes s88 as M\u00e4rklin does
        "fr :: [^\\s\\u00a0]:(?=\\s|\\\\n|$) :: French puts a space before a colon :: ",
        "* :: (?<!\\w)S88 :: write s88, as M\u00e4rklin does :: ");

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
        List<String> found = new ArrayList<>();

        for (Map.Entry<String, Properties> each : bundlesByLanguage().entrySet())
        {
            found.addAll(termProblems(each.getValue(), each.getKey()));
        }

        assertNone(found, "a bundle breaks its language's terms or register (TERMS in this test)");
    }

    /**
     * Every allowance is still used: a key on MEANT_AS_ENGLISH or a TERMS list that no longer needs it licenses whatever
     * is written into it next.
     */
    @Test
    public void testEveryAllowanceIsStillNeeded() throws Exception
    {
        Map<String, Properties> bundles = bundlesByLanguage();
        Properties english = bundles.get("en");
        Set<String> stale = new TreeSet<>();

        for (Map.Entry<String, Set<String>> each : MEANT_AS_ENGLISH.entrySet())
        {
            for (String language : each.getValue())
            {
                String key = each.getKey();
                if (!english.getProperty(key, "").equals(bundles.get(language).getProperty(key))) stale.add(language + " " + key);
            }
        }

        for (String[] rule : TERMS)
        {
            Pattern says = Pattern.compile(rule[1]);

            for (String key : words(rule[3]))
            {
                // A "*" rule's key is still needed while any bundle says it.
                if (bundles.entrySet().stream().noneMatch(b -> (rule[0].equals("*") || rule[0].equals(b.getKey()))
                    && says.matcher(b.getValue().getProperty(key, "")).find())) stale.add(rule[0] + " " + key);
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

        Map<String, Set<String>> meant = meant("plant.key = es");

        assertTrue(leftInEnglish(english, clean, "de", meant).isEmpty());
        assertEquals(leftInEnglish(english, broken, "de", meant), Collections.singletonList("de plant.words"));
        assertEquals(leftInEnglish(english, properties("plant.key", "Name"), "da", meant),
            Collections.singletonList("da plant.key"), "a key meant for es was licensed in da");
        assertTrue(leftInEnglish(english, properties("plant.key", "Name"), "es", meant).isEmpty());
        assertTrue(keyNamesAsText(english, clean, "de").isEmpty());
        assertFalse(keyNamesAsText(english, broken, "de").isEmpty(), "a value saying a key's name went unseen");

        assertEquals(rawKeysInSource(Collections.singletonMap("src/Plant.java",
            "        if (x) throw new IllegalStateException(\"plant.words\");\n        I18n.t(\"plant.words\");\n"),
            english.stringPropertyNames()).size(), 1, "a key literal thrown as exception text went unseen");

        for (String line : new String[] {"new javax.swing.JLabel(\"plant.key\");", "showMessageDialog(null, \"x\", \"plant.key\", 0);",
            "new JLabel(\"Name\", \"plant.key\", 2);"})
        {
            assertEquals(rawKeysInSource(Collections.singletonMap("src/Plant.java", line), english.stringPropertyNames()).size(),
                1, line + " went unseen");
        }

        assertTrue(rawKeysInSource(Collections.singletonMap("src/Plant.java", "new JLabel(I18n.t(\"plant.key\"));"),
            english.stringPropertyNames()).isEmpty(), "a looked-up key was flagged");

        assertTrue(termProblems(clean, "de").isEmpty());
        assertFalse(termProblems(properties("plant.words", "Klicke, wenn du willst"), "de").isEmpty());
        assertFalse(termProblems(properties("plant.words", "Clic per scegliere"), "it").isEmpty());
        assertTrue(termProblems(properties("plant.words", "Fai clic per scegliere"), "it").isEmpty());
        assertFalse(termProblems(properties(ROUTES_TAB + "plant", "Route l\u00f6schen"), "de").isEmpty());
        assertTrue(termProblems(properties("autosetup.plant", "Route l\u00f6schen"), "de").isEmpty());
        for (String plant : ("es=Haz clic para elegir|es=Elige otro nombre.|es=Para obtenerlo, elige uno."
            + "|es=A\u00f1ade, renombra o elimina p\u00e1ginas.|es=\u00bfQuieres seguir?|es=Listo.  Espera a que termine."
            + "|nl=Weet je het zeker?|nl=Het Central Station wijkt af|de=Button dr\u00fccken|fr=Erreur: {0}|fr=Nom:"
            + "|cs=Editor autonomie|cs=Autonomn\u00ed provoz|cs=Centr\u00e1ln\u00ed stanice neodpov\u00edd\u00e1"
            + "|cs=Spojen\u00ed s Central Station|cs=Ztraceno spojen\u00ed TCP s Central Station|en=Sensor S88").split("\\|"))
        {
            String[] language = plant.split("=", 2);
            assertFalse(termProblems(properties("plant.words", language[1]), language[0]).isEmpty(), plant + " went unseen");
        }

        assertFalse(termProblems(properties(ROUTES_TAB + "plant", "Odstranit cestu"), "cs").isEmpty());
        assertTrue(termProblems(properties("autosetup.plant", "Vlak pojede jinou cestou"), "cs").isEmpty());
        assertTrue(termProblems(properties(ROUTES_TAB + "plant", "Trasa cestuj\u00edc\u00edch, vlak je na cest\u011b, automatick\u00fd provoz: p\u0159ipojen\u00ed k"
            + " Central Station, spojen\u00ed bod\u016f, propojen\u00ed str\u00e1nek, stanice"), "cs").isEmpty());

        assertTrue(termProblems(properties("plant.words", "Erreur : {0}, nom\u00a0: 10:30, http://x"), "fr").isEmpty());
        assertTrue(termProblems(properties("plant.words", "La autonom\u00eda nunca elige; la ruta vuelve a v\u00eda, espera a que"), "es")
            .isEmpty(), "a third-person Spanish verb was taken for t\u00fa");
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
        return leftInEnglish(english, translated, language, MEANT_AS_ENGLISH);
    }

    private static List<String> leftInEnglish(Properties english, Properties translated, String language,
        Map<String, Set<String>> meant)
    {
        List<String> out = new ArrayList<>();

        for (String key : new TreeSet<>(english.stringPropertyNames()))
        {
            String value = english.getProperty(key);
            boolean hasWords = WORD.matcher(TAG.matcher(PLACEHOLDER.matcher(value).replaceAll("")).replaceAll("")).find();

            if (hasWords && value.equals(translated.getProperty(key)) && !meant.getOrDefault(key, Collections.emptySet()).contains(language))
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
            String text = file.getValue();
            Matcher sink = RAW_SINK.matcher(text);

            while (sink.find())
            {
                String args = topLevelOnly(text.substring(sink.end(), closing(text, sink.end())));
                Matcher literal = LITERAL.matcher(args);

                while (literal.find())
                {
                    if (keys.contains(literal.group(1)))
                    {
                        out.add(file.getKey() + ":" + lineOf(text, sink.start()) + ": "
                            + text.substring(sink.start(), sink.end() + literal.end()).trim());
                    }
                }
            }
        }

        return out;
    }

    private static List<String> termProblems(Properties translated, String language)
    {
        List<String> out = new ArrayList<>();

        for (String[] rule : TERMS)
        {
            if (!rule[0].equals(language) && !rule[0].equals("*")) continue;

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

    /** The bundles by language, English as `en`, read as the application reads them. */
    private static Map<String, Properties> bundlesByLanguage() throws Exception
    {
        Map<String, Properties> out = new TreeMap<>();

        for (File bundle : testMessageBundles.bundles())
        {
            String name = bundle.getName();
            out.put(name.equals("messages.properties") ? "en" : name.substring(9, name.indexOf('.')),
                testMessageBundles.valuesOf(bundle));
        }

        assertEquals(out.keySet(), new TreeSet<>(Arrays.asList(support.LanguageFit.BUNDLED)),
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

    /** Where the parenthesis opened just before `from` closes, skipping string literals. */
    private static int closing(String text, int from)
    {
        int end = from;

        for (int depth = 1; end < text.length() && depth > 0; end++)
        {
            char c = text.charAt(end);

            if (c == '"') end = Math.max(text.indexOf('"', end + 1), end);
            else if (c == '(') depth++;
            else if (c == ')') depth--;
        }

        return end;
    }

    /** The arguments with everything inside a nested call blanked: a key there is handed to a helper that asks for it. */
    private static String topLevelOnly(String args)
    {
        StringBuilder out = new StringBuilder();
        int depth = 0;

        for (int i = 0; i < args.length(); i++)
        {
            char c = args.charAt(i);

            if (c == '"' && depth == 0)
            {
                int end = args.indexOf('"', i + 1);

                out.append(args, i, end < 0 ? args.length() : end + 1);
                i = end < 0 ? args.length() : end;
                continue;
            }

            if (c == ')') depth--;
            out.append(depth > 0 ? ' ' : c);
            if (c == '(') depth++;
        }

        return out.toString();
    }

    private static long lineOf(String text, int at)
    {
        return text.substring(0, at).chars().filter(c -> c == '\n').count() + 1;
    }

    /** `key = languages` entries joined by semicolons, as a map from the key to its languages. */
    private static Map<String, Set<String>> meant(String entries)
    {
        Map<String, Set<String>> out = new LinkedHashMap<>();

        for (String entry : entries.split(";"))
        {
            if (!entry.trim().isEmpty()) out.put(entry.split("=")[0].trim(), words(entry.split("=")[1]));
        }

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
