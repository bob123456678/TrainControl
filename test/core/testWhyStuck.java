package core;

import java.awt.MediaTracker;
import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.LayoutExplanations;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.StationIndex;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.autonomy.DestinationTable;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.DiskState;
import support.Reflect;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * Why a train is not moving, said in words.
 *
 * "I pressed start and nothing happened" is the commonest thing a new user asks, and until now nothing
 * in TrainControl could answer it. All of the information existed and was thrown away on every
 * attempt: pickPath rejects a destination with one conjunction of seven terms and records nothing,
 * and isPathClear names its reasons properly but is called with logging turned off, so its message
 * went into lastError and was overwritten by the next candidate.
 *
 * What matters here is that each reason DISCRIMINATES. A "why not" that says the same thing whatever
 * is wrong is worse than none: it looks like an answer and sends the user to check the wrong thing.
 * So each test sets up exactly one obstacle and asserts that the reason names THAT one.
 */
public class testWhyStuck
{
    private static MarklinControlStation model;

    private boolean reversibleWas;
    private Integer lengthWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        model = TestStation.simulatedInDebug();
        model.stop();
    }

    /** The train every claim asks about, from the real database: reversible and of no length unless a claim says not. */
    private static MarklinLocomotive train()
    {
        return model.getLocByName(model.getLocList().get(0));
    }

    @BeforeMethod
    public void aReversibleTrainOfNoLength()
    {
        reversibleWas = train().isReversible();
        lengthWas = train().getTrainLength();

        train().setReversible(true);
        train().setTrainLength(0);
    }

    @AfterMethod(alwaysRun = true)
    public void putTheTrainBack()
    {
        train().setReversible(reversibleWas);
        train().setTrainLength(lengthWas == null ? 0 : lengthWas);
    }

    private static void standAt(Layout layout, String station)
    {
        assertTrue(layout.moveLocomotive(train().getName(), station, false), "could not stand the train at " + station);
    }

    /**
     * By hand, a station beyond a headshunt is somewhere to go, as the right-click menu says it is (MT-434):
     * `reversesAlongTheWay` is autonomy's rule and must not be asked by hand.  A -> R -> B, R a reversing square,
     * nothing measured, on its own sensors.
     */
    @Test
    public void testByHandAStationBeyondAHeadshuntIsSomewhereToGo() throws Exception
    {
        Layout layout = aHeadshunt(3100, "WSH_A", "WSH_R", "WSH_B");

        standAt(layout, "WSH_A");

        boolean offered = layout.getPossiblePaths(train(), true).stream()
            .anyMatch(path -> "WSH_B".equals(path.get(path.size() - 1).getEnd().getName()));

        assertTrue(offered, "precondition: the right-click menu does not offer WSH_B through the headshunt, so the"
            + " Manual answer has nothing to agree with");
        assertNotNull(layout.explainDestinations(train()).get("WSH_B"),
            "precondition: autonomy would choose WSH_B through a reversing square, so the tiers do not differ here");

        String byHand = layout.explainDestinations(train(), true).get("WSH_B");
        assertNull(byHand, "the right-click menu offers WSH_B and Why Not Moving? on Manual says it cannot be sent there:"
            + " '" + byHand + "' - the headshunt is autonomy's rule, not a hand-driven send's");
    }

    /**
     * Asked on a railway's only station, the answer names it as it was typed.
     *
     * MUTATION: in `EditorWhy.applyWhy`, escape the station's name before the sentence it goes into, and this fails.
     */
    @Test
    public void testTheOnlyStationIsNamedAsTyped() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("only", 4, 3, null, null);
        TileKey square = new TileKey("only", 2, 1);

        page.addComponent(componentType.STRAIGHT, 1, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.FEEDBACK, 2, 1, 0, 0, 7, 13, accessoryDecoderType.MM2, null);
        page.setPageId("2");

        AutonomySession session = new AutonomySession(Files.createTempDirectory("whyonly").toFile());

        session.open(Arrays.asList(page));
        session.initialize("Only");
        session.stations().setStation(square, true);
        session.stations().setPointName(square, "Yard A & B > 1");
        session.rebuild();

        try
        {
            model.parseAuto(session.buildConfiguration());

            Layout layout = model.getAutoLayout();

            standAt(layout, session.getStationIndex().pointNamesAt(square).get(0));

            AutonomyEditorPanel panel = Components.onTheEventThread(() -> new AutonomyEditorPanel(session, null, () -> { }));

            panel.setLayoutSource(() -> layout);

            Object answers = AutonomyPanel.part(panel, "whyAnswers");

            Components.run(() -> Reflect.call(answers.getClass(), answers, "applyWhy", square,
                session.getGraph().getTiles().get(square)));

            assertTrue(AutonomyPanel.awaitWhy(panel, 60000), "no answer came");

            Components.drain(1);

            String said = AutonomyPanel.hintMarkup(panel);

            assertTrue(said.contains("(Yard A &amp; B &gt; 1)"), "the station's name is not written as typed: " + said);
        }
        finally
        {
            model.clearAutoLayout();
        }
    }

    /** A -> R -> B, R a reversing square, nothing measured, on sensors of their own numbered from `sensors`. */
    private static Layout aHeadshunt(int sensors, String... names) throws Exception
    {
        Layout layout = TrackPlan.on(model, sensors).stations(names).line(names).layout();
        layout.setDefaultLocSpeed(30);
        layout.getPoint(names[1]).setReversing(true);

        return layout;
    }

    /**
     * The table escapes a station's name, and autonomy's refusal to start a train wraps instead of running three hundred
     * characters wide (FR-221): beyond a headshunt, "Q&A <Yard>" is a station for a hand send only.
     *
     * MUTATION: in `DestinationTable.html`, leave the station unescaped, or the refusal out of its cell, and this fails.
     */
    @Test
    public void testTheTableEscapesANameAndWrapsTheRefusal() throws Exception
    {
        Layout layout = aHeadshunt(3200, "WTE_A", "WTE_R", "Q&A <Yard>");

        // Not one autonomy may choose, so from WTE_A autonomy reaches no station, and says why at length
        layout.getPoint("Q&A <Yard>").setAutoDestination(false);

        DestinationTable table = answerAt(layout, "WTE_A", null);

        assertNotNull(table.autonomyWillNotStart, "precondition: autonomy would start the train at WTE_A");

        String html = table.html(12);

        assertTrue(html.contains(">Q&amp;A &lt;Yard&gt;</td>"), "the station's name is not escaped: " + html);

        // The rows' own width, read without whatever comes before their table
        String rows = html.substring(html.lastIndexOf("<table", html.indexOf("<th")));

        int whole = new JLabel("<html>" + html + "</html>").getPreferredSize().width;
        int alone = new JLabel("<html>" + rows + "</html>").getPreferredSize().width;

        assertTrue(whole <= Math.max(alone, 2 * TooltipText.TOOLTIP_WIDTH),
            "autonomy's refusal makes the answer " + whole + " pixels wide, where its table is " + alone + ": " + html);
    }

    /**
     * A station only a hand send can go to says "Return Home only" where it is this train's home, as Return Home still
     * sends it there (D177, Adam: "you can add a note of "return home only" if needed"), and only there.
     *
     * MUTATION: in `DestinationTable.reasonOf`, leave the note out, or add it to every by-hand row, and this fails.
     */
    @Test
    public void testAByHandStationThatIsItsHomeSaysReturnHomeOnly() throws Exception
    {
        Layout layout = aHeadshunt(3300, "WRH_A", "WRH_R", "WRH_B");

        String note = I18n.t("autolayout.ui.whyReturnHomeOnly");

        String elsewhere = reasonAt(answerAt(layout, "WRH_A", null), "WRH_B", DestinationTable.Status.BY_HAND);

        assertFalse(elsewhere.contains(note), "WRH_B is not this train's home, and says " + note + ": " + elsewhere);

        String home = reasonAt(answerAt(layout, "WRH_A", "WRH_B"), "WRH_B", DestinationTable.Status.BY_HAND);

        assertTrue(home.contains(note), "WRH_B is this train's home, so Return Home sends it there, and its reason does"
            + " not say " + note + ": " + home);
    }

    /** One station's reason, after checking its answer. */
    private static String reasonAt(DestinationTable table, String station, DestinationTable.Status status)
    {
        for (DestinationTable.Row row : table.rows())
        {
            if (!row.station.equals(station)) continue;

            assertEquals(row.status, status, "precondition: " + station + " is not " + status + ": " + row.reason);

            return row.reason;
        }

        throw new AssertionError("no row for " + station + " in " + table.html(99));
    }

    /**
     * Both tiers' answer for the train standing at `start`, at home on `home` where that is not null, each copy filed
     * under its own name.
     */
    private static DestinationTable answerAt(Layout layout, String start, String home) throws Exception
    {
        standAt(layout, start);
        if (home != null) layout.setHomeLocomotive(home, train().getName());

        DestinationTable table = new DestinationTable(layout, train());
        for (String point : table.points()) table.file(point, point, "", point);

        return table;
    }

    /**
     * A station the train can go to by one copy is not also listed as one it cannot go to by another, whichever copy is
     * filed first: Ashby, green under "can go to", must not reappear under "could choose, but cannot right now" with
     * its other arrival side's reason.
     */
    @Test
    public void testAStationItCanGoToIsNotListedAsOneItCannot() throws Exception
    {
        Constructor<Layout.Destinations> make =
            Layout.Destinations.class.getDeclaredConstructor(Map.class, Set.class);

        make.setAccessible(true);

        for (boolean reachableFirst : new boolean[] {true, false})
        {
            Map<String, String> reasons = new LinkedHashMap<>();

            if (reachableFirst) reasons.put("Ashby_W", null);

            reasons.put("Ashby_E", "Contains an intermediate terminus station");
            reasons.put("Thornbury", "ICE 3 is standing there.");
            reasons.put("Siding", "Excluded");

            if (!reachableFirst) reasons.put("Ashby_W", null);

            Layout.Destinations destinations =
                make.newInstance(reasons, new HashSet<>(Arrays.asList("Siding")));

            Set<String> canGo = new TreeSet<>();
            Map<String, String> choosable = new TreeMap<>();
            Map<String, String> neverChosen = new TreeMap<>();

            for (String point : reasons.keySet())
            {
                destinations.fileUnderStation(point, point.replaceAll("_.*", ""), canGo, choosable, neverChosen);
            }

            String order = reachableFirst ? "with the reachable copy first" : "with the reachable copy last";

            assertEquals(canGo, new TreeSet<>(Arrays.asList("Ashby")), order);
            assertEquals(choosable.keySet(), new TreeSet<>(Arrays.asList("Thornbury")),
                "Ashby can be gone to by one copy and is listed as one autonomy cannot go to right now, " + order);
            assertEquals(neverChosen.keySet(), new TreeSet<>(Arrays.asList("Siding")), order);
        }
    }

    /**
     * A station switched off says that, and not something else.
     */
    @Test
    public void testAnInactiveStationSaysItIsSwitchedOff() throws Exception
    {
        Layout layout = twoStations("WS2");

        MarklinLocomotive loc = train();

        layout.moveLocomotive(loc.getName(), "WS2_A", false);

        layout.getPoint("WS2_B").setActive(false);

        String reason = layout.explainDestinations(loc).get("WS2_B");

        assertNotNull(reason, "a switched-off station is not available");

        assertEquals(reason, I18n.t("autolayout.why.inactive"),
            "the reason for a switched-off station must be that it is switched off, not a generic "
            + "refusal - got: " + reason);
    }

    /**
     * A station that excludes this locomotive says so, and names it.
     */
    @Test
    public void testAnExcludedLocomotiveIsToldWhy() throws Exception
    {
        Layout layout = twoStations("WS3");

        MarklinLocomotive loc = train();

        layout.moveLocomotive(loc.getName(), "WS3_A", false);

        layout.getPoint("WS3_B").setExcludedLocs(new HashSet<>(Arrays.asList(loc)));

        String reason = layout.explainDestinations(loc).get("WS3_B");

        assertNotNull(reason, "a station that excludes this locomotive is not available to it");

        assertTrue(reason.contains(loc.getName()),
            "the reason must name the locomotive that is excluded, since a station may exclude several "
            + "and only one of them is standing here.  Got: " + reason);
    }

    /**
     * By hand, a station the right-click menu does not offer is not listed as somewhere to go (MT-434, OB-205): the
     * button and the explanation answer the one question the same way.  The control is the same station with nothing
     * set: offered, and nothing said against it.
     */
    @Test
    public void testByHandAStationTheMenuDoesNotOfferSaysWhy() throws Exception
    {
        Layout layout = twoStations("WSX");

        MarklinLocomotive loc = train();
        standAt(layout, "WSX_A");

        Point b = layout.getPoint("WSX_B");

        assertTrue(layout.isOfferableToOperator(b, loc), "precondition: the menu does not offer WSX_B with nothing set");
        assertNull(layout.explainDestinations(loc, true).get("WSX_B"),
            "control: with nothing set, Why Not Moving? on Manual has a reason against WSX_B");

        // A STATION THAT EXCLUDES THE TRAIN.
        b.setExcludedLocs(new HashSet<>(Arrays.asList(loc)));

        assertFalse(layout.isOfferableToOperator(b, loc), "precondition: the menu offers a station that excludes the train");

        String excludedWhy = layout.explainDestinations(loc, true).get("WSX_B");

        assertNotNull(excludedWhy,
            "WSX_B excludes " + loc.getName() + " and the menu does not offer it, yet Why Not Moving? on Manual lists it"
            + " as somewhere to go (AMR-B2)");
        assertTrue(excludedWhy.contains(loc.getName()), "the reason does not name the excluded train: " + excludedWhy);

        b.setExcludedLocs(new HashSet<>());

        // A TERMINUS A TRAIN THAT CANNOT REVERSE WOULD BE STRANDED AT (OB-205).
        loc.setReversible(false);
        b.setTerminus(true);

        assertFalse(layout.isOfferableToOperator(b, loc),
            "precondition: the menu offers an ordinary terminus to a train that cannot reverse");

        assertNotNull(layout.explainDestinations(loc, true).get("WSX_B"),
            "WSX_B is a terminus autonomy may choose, " + loc.getName() + " cannot reverse and the menu does not offer"
            + " it, yet Why Not Moving? on Manual lists it as somewhere to go (AMR-B2, OB-205)");
    }

    /**
     * By hand, the menu's own reason outranks being too short (MT-262).
     */
    @Test
    public void testByHandTheMenusReasonOutranksBeingTooShort() throws Exception
    {
        Layout layout = twoStations("WSM");

        MarklinLocomotive loc = train();
        standAt(layout, "WSM_A");

        Point b = layout.getPoint("WSM_B");
        b.setExcludedLocs(new HashSet<>(Arrays.asList(loc)));

        // AND too short for it, which is the combination that answered the wrong one.
        loc.setTrainLength(9);
        b.setMaxTrainLength(1);

        String reason = layout.explainDestinations(loc, true).get("WSM_B");

        assertEquals(reason, I18n.f("autolayout.why.excluded", loc.getName()),
            "WSM_B excludes " + loc.getName() + ", so the right-click menu does not offer it at all - and Why Not"
            + " Moving? on Manual answers about its length instead.  Adam: the menu's reason (AMV-C5).  Got: " + reason);
    }

    /**
     * A train with no length recorded is not an error against a station with a stated limit:
     * `Point.validateTrainLength` must treat a null length as nothing known, as every other reader does (callers ask it
     * inside route checks).
     */
    @Test
    public void testATrainWithNoLengthRecordedFitsAStationWithALimit() throws Exception
    {
        Layout layout = twoStations("WSN");

        standAt(layout, "WSN_A");

        Point b = layout.getPoint("WSN_B");
        b.setMaxTrainLength(3);
        train().setTrainLength(null);

        assertTrue(b.validateTrainLength(train()),
            "a train with no length recorded was judged against a stated limit of 3 - nothing is known about it, which"
            + " every other reader of the length treats as fitting (AMR-C1)");
    }

    /**
     * A station with no track to it says THAT, rather than that it is busy.
     *
     * The distinction is the difference between "build some track" and "wait a minute", and a user
     * told the wrong one of those will go and look at the wrong thing.
     */
    @Test
    public void testNoTrackAtAllIsADifferentAnswerFromBusy() throws Exception
    {
        // A and B are joined; the island is joined to nothing
        Layout layout = TrackPlan.on(model, 61).stations("WS4_A", "WS4_B", "WS4_Island").rail("WS4_A", "WS4_B").layout();

        MarklinLocomotive loc = train();

        layout.moveLocomotive(loc.getName(), "WS4_A", false);

        Map<String, String> why = layout.explainDestinations(loc);

        // containsKey AND null, not null alone.  A station wrongly left OUT of the map also reads as
        // null from get(), so the plain assertion passed either way - it could not tell "available"
        // from "never considered", which is the one distinction it exists to make.
        assertTrue(why.containsKey("WS4_B"), "B was not listed at all");
        assertNull(why.get("WS4_B"), "B is joined to A and free, so it must come back available");

        assertEquals(why.get("WS4_Island"), I18n.t("autolayout.why.noRoute"),
            "a station with no track leading to it must say so - reporting it as blocked would send "
            + "the user looking for a train that is not there.  Got: " + why.get("WS4_Island"));
    }

    /**
     * A train that can go somewhere gets a null reason, which is what "available" means here.
     */
    @Test
    public void testAnAvailableStationHasNoReason() throws Exception
    {
        Layout layout = twoStations("WS5");

        MarklinLocomotive loc = train();

        layout.moveLocomotive(loc.getName(), "WS5_A", false);

        Map<String, String> why = layout.explainDestinations(loc);

        assertTrue(why.containsKey("WS5_B"),
            "B was not listed at all, so the null below would have passed for the wrong reason");

        assertNull(why.get("WS5_B"),
            "nothing is in the way, so B must be available - a reason here would mean the explanation "
            + "disagrees with the layout it is explaining");

        assertNull(layout.explainCannotStart(loc),
            "and the locomotive itself is free to start");
    }

    /**
     * The five reasons that are about the train rather than any destination.
     */
    @Test
    public void testALocomotiveOffTheGraphIsToldSo() throws Exception
    {
        Layout layout = twoStations("WS6");

        MarklinLocomotive loc = train();

        // Deliberately not placed
        assertEquals(layout.explainCannotStart(loc),
            I18n.t("autolayout.why.notOnGraph"),
            "a locomotive that is not on the railway must be told that, rather than being given a "
            + "list of stations it cannot reach");

        assertTrue(layout.explainDestinations(loc).isEmpty(),
            "and there is nothing useful to say about destinations for a train that is nowhere");
    }

    /**
     * Non-stations are left out entirely.
     *
     * On a real layout they are most of the graph, and a list of two hundred "not a station" lines
     * answers nothing while burying the entries that do.
     */
    @Test
    public void testPlainTrackIsNotListed() throws Exception
    {
        Layout layout = TrackPlan.on(model, 64).stations("WS7_A", "WS7_B").plain("WS7_Middle")
            .line("WS7_A", "WS7_Middle", "WS7_B").layout();

        MarklinLocomotive loc = train();

        layout.moveLocomotive(loc.getName(), "WS7_A", false);

        Map<String, String> why = layout.explainDestinations(loc);

        assertFalse(why.containsKey("WS7_Middle"),
            "plain track must not be listed - it is most of a real graph, and listing it buries the "
            + "stations that are the actual answer");

        assertTrue(why.containsKey("WS7_B"), "but the station beyond it must be");
    }

    /**
     * A station autonomy will never choose is reported as barred, and says WHY it is barred (FR-017).  The fixture puts
     * a train on the barred station: `explainDestinations` must not test "occupied" FIRST, and with an empty one the
     * test passes either way round.
     */
    @Test
    public void testAStationBarredFromAutonomySaysSoRatherThanThatItIsBusy() throws Exception
    {
        Layout layout = twoStations("WS9");

        MarklinLocomotive loc = train();
        MarklinLocomotive other = model.getLocByName(model.getLocList().get(1));

        layout.moveLocomotive(loc.getName(), "WS9_A", false);
        layout.moveLocomotive(other.getName(), "WS9_B", false);

        // Barred AND busy: the two reasons compete here.
        layout.getPoint("WS9_B").setAutoDestination(false);

        assertTrue(layout.destinationsBarredFromAutonomy(loc).contains("WS9_B"),
            "a station that is not an autonomy destination was not reported as barred, so the window "
            + "would file it under the stations autonomy could choose - where the user would wait for "
            + "it to become available, which it never will");

        String reason = layout.explainDestinations(loc).get("WS9_B");

        assertEquals(reason, I18n.t("autolayout.why.notAutoDestination"),
            "the reason given for a barred station is that it is busy rather than that it is barred. "
            + "The train standing there will leave; the bar will not, so 'occupied' sends the user to "
            + "wait for something that changes nothing.  Got: " + reason);
    }

    /** What can be wrong with a station, one thing a row. */
    @DataProvider(name = "faults")
    public static Object[][] faults()
    {
        return new Object[][]
        {
            {"nothing wrong with it", (Fault) end -> { }},
            {"switched off", (Fault) end -> end.setActive(false)},
            {"a parking berth, spelled the modern way", (Fault) end -> end.setAutoDestination(false)},
            {"a reversing station", (Fault) end -> end.setReversing(true)},
            {"a terminus this train cannot back into", (Fault) end ->
            {
                end.setTerminus(true);
                train().setReversible(false);
            }},
            {"excluding this locomotive", (Fault) end -> end.setExcludedLocs(new HashSet<>(Arrays.asList(train())))},
        };
    }

    /** Sets one thing on a station. */
    private interface Fault
    {
        void on(Point end) throws Exception;
    }

    /**
     * THE DASH AND THE RULE, swept limb by limb: `AutonomyLocomotiveStatus.notChosenByAutonomy` is a deliberate lock-free
     * copy of `LayoutExplanations.barredFromAutonomy` (the rule takes the Layout monitor, this runs on the event thread three times
     * per repaint), so only a test that compares both ANSWERS over every case keeps them together.  Both are reached by
     * reflection.
     *
     * MUTATION: dropping any limb from either side fails this - each case is barred for exactly one reason, and the
     * clean case pins the other direction.
     */
    @Test(dataProvider = "faults")
    public void testTheDashAgreesWithTheRule(String what, Fault fault) throws Exception
    {
        Layout layout = twoStations("WS11");
        layout.moveLocomotive(train().getName(), "WS11_A", false);

        Point end = layout.getPoint("WS11_B");
        fault.on(end);

        Object rule = Reflect.call(LayoutExplanations.class, layout.explanations(), "barredFromAutonomy", end, train());
        Object dash = Reflect.call(AutonomyLocomotiveStatus.class, null, "notChosenByAutonomy", end, train());

        boolean barred = rule != null;
        boolean marked = " -".equals(dash);

        assertEquals(marked, barred,
            "the run list and the model disagree about a station that is " + what
            + ": the model says autonomy " + (barred ? "will never" : "may")
            + " choose it, the dash says autonomy " + (marked ? "will never" : "may")
            + " choose it. The dash is a deliberate copy of that rule and a copy that has"
            + " lost a limb offers a berth autonomy has already ruled out (MON-B1)");
    }

    /**
     * A station that is merely occupied is NOT barred: the other half of the pair.  A station with a train on it is a
     * busy candidate and belongs in the group the user can do something about.
     */
    @Test
    public void testAnOccupiedStationIsStillOneAutonomyCouldChoose() throws Exception
    {
        Layout layout = twoStations("WS10");

        MarklinLocomotive loc = train();
        MarklinLocomotive other = model.getLocByName(model.getLocList().get(1));

        layout.moveLocomotive(loc.getName(), "WS10_A", false);
        layout.moveLocomotive(other.getName(), "WS10_B", false);

        assertFalse(layout.destinationsBarredFromAutonomy(loc).contains("WS10_B"),
            "a station whose only problem is the train standing on it was reported as barred from "
            + "autonomy. It would then be listed under 'stations autonomy will never choose', which "
            + "is a statement about the railway's setup - and this one is about this minute");

        assertTrue(layout.explainDestinations(loc).get("WS10_B").contains(other.getName()),
            "and its reason must still name the train in the way");
    }

    /**
     * A train on a copy of a station that has a way out but reaches no station autonomy may choose is told so (OB-299),
     * not given every station's own reason; by hand it is not a reason.
     *
     * MUTATION: drop the reason, give it by hand, offer turning around where neither copy reaches a station, or leave
     * the closed side out of the either-way sentence, and this fails.
     */
    @Test
    public void testACopyThatReachesNoStationSaysSo() throws Exception
    {
        MarklinLocomotive loc = train();

        // THE OTHER COPY REACHES A STATION: eastbound runs into a siding and stops; westbound reaches WS9 Far.
        Layout turnable = platformWithASiding("WS9", true);

        turnable.moveLocomotive(loc.getName(), "WS9 Platform (eastbound)", false);

        assertNotNull(turnable.explainCannotStart(loc), "a train on the copy of WS9 Platform that reaches no station"
            + " autonomy may choose is given no reason of its own - Why Not Moving? lists the stations' reasons (OB-299)");

        assertEquals(turnable.explainCannotStart(loc), I18n.f("autolayout.why.startReachesNoStation",
            "WS9 Platform"), "a train on the copy of WS9 Platform that reaches no station autonomy may choose is not told"
            + " so - Why Not Moving? lists the stations' reasons, not the copy's (OB-299)");

        assertNull(turnable.explanations().explainCannotStart(loc, true), "by hand, reaching no station autonomy may choose is given as a"
            + " reason not to move - a train sent by hand may go where autonomy never sends one");

        turnable.moveLocomotive(loc.getName(), "WS9 Platform (westbound)", false);

        assertNull(turnable.explainCannotStart(loc), "CONTROL: the copy that reaches WS9 Far is given a reason not to"
            + " start");

        // NEITHER COPY DOES: both run into sidings.  Turning it round would not help.
        Layout stranded = platformWithASiding("WS10", false);

        stranded.moveLocomotive(loc.getName(), "WS10 Platform (eastbound)", false);

        assertEquals(stranded.explainCannotStart(loc), I18n.f(
            "autolayout.why.startReachesNoStationEitherWay", "WS10 Platform",
            I18n.t("autosetup.ui.menuAutoDestination"),
            I18n.t("autosetup.ui.menuArrivalsGroup")), "a train on a square where neither copy"
            + " reaches a station autonomy may choose is told to turn around, which would not help (OB-299)");

        // AND THE SIDE A TRAIN WOULD ARRIVE ON, WITH ITS EXCEPTION.  At a station trains pass through, a closed side
        // keeps it out of reach and switching it on is no remedy; where every train turns around, opening it is the
        // terminus error that refuses the whole setup.  The sentence does not know which station is meant, so it names
        // the side with the exception.
        assertTrue(stranded.explainCannotStart(loc).contains(I18n.t("autosetup.ui.menuArrivalsGroup")),
            "the either-way sentence gives only remedies already true of a station reached across a closed side (RLU4-C4,"
            + " RLU2-C10): " + stranded.explainCannotStart(loc));

        // The exception in the words, read from the English bundle: no placeholder carries it.
        assertTrue(ResourceBundle.getBundle("org.traincontrol.resources.messages", Locale.ROOT)
            .getString("autolayout.why.startReachesNoStationEitherWay").contains("not where every train turns around"),
            "the either-way sentence sends the operator to open a side under Trains May Arrive... without GUI4-C3's"
            + " exception - at a station every train turns around at, that makes the setup refuse to load (RLU3-C1)");
    }

    /**
     * Turning around is offered only onto a copy a train may be started from: where the square's other copy reaches a
     * station but is switched off, the train is told what would help instead.
     *
     * MUTATION: offer turning around wherever another copy reaches a station, and this fails.
     */
    @Test
    public void testTurningRoundIsOfferedOnlyOntoACopyATrainMayStartFrom() throws Exception
    {
        MarklinLocomotive loc = train();

        Layout layout = platformWithASiding("WS11", true);

        // THE COPY THAT REACHES WS11 FAR, SWITCHED OFF.
        layout.getPoint("WS11 Platform (westbound)").setActive(false);

        layout.moveLocomotive(loc.getName(), "WS11 Platform (eastbound)", false);

        // NOT "WHICHEVER WAY": the other way does reach a station; autonomy only starts no train there.
        assertEquals(layout.explainCannotStart(loc), I18n.f(
            "autolayout.why.startReachesNoStationOtherWayRefused", "WS11 Platform"), "a train on the copy of WS11 Platform"
            + " that reaches no station is told to turn around onto a copy that is switched off (RLA-C5), or told no station"
            + " can be reached whichever way it faces, where the other way reaches one (RLU3-C2)");

        // CONTROL: switched on, the other copy is one to turn around onto.
        layout.getPoint("WS11 Platform (westbound)").setActive(true);

        assertEquals(layout.explainCannotStart(loc), I18n.f("autolayout.why.startReachesNoStation",
            "WS11 Platform"), "CONTROL: with the other copy switched on, turning around is not offered");
    }

    /**
     * Turning around is not offered onto a copy that is no station (a square trains may not arrive at), even where it
     * reaches a station.  The claim beside this one switches a copy off, which a built railway never does to one copy.
     *
     * MUTATION: offer turning around onto any copy that reaches a station, and this fails.
     */
    @Test
    public void testTurningRoundIsNotOfferedOntoACopyThatIsNoStation() throws Exception
    {
        MarklinLocomotive loc = train();

        Layout layout = platformWithASiding("WS12", true, false);

        layout.moveLocomotive(loc.getName(), "WS12 Platform (eastbound)", false);

        assertTrue(layout.journeys().isABarredCopyOfAStation(layout.getPoint("WS12 Platform (westbound)")), "precondition: the"
            + " westbound copy is not a copy of the station trains may not arrive at");

        // NOT "WHICHEVER WAY": the other way reaches WS12 Far; trains may only not arrive facing it.  Its
        // remedy is that copy's own - open that side, then turn around - where not every train turns there.
        assertEquals(layout.explainCannotStart(loc), I18n.f(
            "autolayout.why.startReachesNoStationOtherWayBarred", "WS12 Platform",
            I18n.t("autosetup.ui.menuArrivalsGroup")), "a train on the copy of WS12 Platform that"
            + " reaches no station is told to turn around onto a copy trains may not arrive at (RLA-C5), or told no station"
            + " can be reached whichever way it faces, where the other way reaches WS12 Far (RLU3-C2)");
    }

    /**
     * Where the other way reaches a station only across a side trains may not arrive by, and every train turns around at
     * that square, the train is told that side is closed, not to open it: a terminus reached from two sides refuses the
     * whole setup.
     *
     * MUTATION: offer "open that side" wherever the other copy is barred, or give the refusal without its reason, and
     * this fails.
     */
    @Test
    public void testOpeningASideIsNotOfferedWhereEveryTrainTurns() throws Exception
    {
        MarklinLocomotive loc = train();

        Layout layout = platformWithASiding("WS13", true, false);

        // EVERY COPY TURNS A TRAIN: the station copy a terminus, the barred one a reversing point.
        layout.getPoint("WS13 Platform (eastbound)").setTerminus(true);
        layout.getPoint("WS13 Platform (westbound)").setReversing(true);

        Point barred = layout.getPoint("WS13 Platform (westbound)");

        assertTrue(layout.journeys().turnsEveryTrainAt(barred), "precondition: a copy of WS13 Platform lets a train through");

        assertTrue(layout.journeys().isABarredCopyOfAStation(barred), "precondition: the westbound copy is not a copy of the station"
            + " trains may not arrive at");

        assertTrue(layout.standingTrains().canReachAnyDestination(barred), "precondition: the westbound copy reaches no station");

        layout.moveLocomotive(loc.getName(), "WS13 Platform (eastbound)", false);

        String said = layout.explainCannotStart(loc);

        assertEquals(said, I18n.f("autolayout.why.startReachesNoStationOtherWayBarredMustTurn",
            "WS13 Platform"), "a train at a square every train turns around at, whose other way reaches a station only"
            + " across a closed side, is not told the side is closed, or is told to open it (RLU4-C6, RLU4-C7)");

        assertFalse(said.contains(I18n.t("autosetup.ui.menuArrivalsGroup")), "a train at a square"
            + " every train turns around at is told to open a side under Trains May Arrive..., which makes the setup refuse to"
            + " load (GUI4-C3): " + said);
    }

    /**
     * A platform of two copies, eastbound running into a siding that goes no further; westbound into another siding,
     * or on to a station of its own where `westReachesAStation`.
     */
    private static Layout platformWithASiding(String prefix, boolean westReachesAStation) throws Exception
    {
        return platformWithASiding(prefix, westReachesAStation, true);
    }

    /**
     * The same, with the westbound copy no station where `westIsAStation` is false - the copy of a square trains may not
     * arrive at.
     */
    private static Layout platformWithASiding(String prefix, boolean westReachesAStation, boolean westIsAStation)
        throws Exception
    {
        String east = prefix + " Platform (eastbound)", west = prefix + " Platform (westbound)";
        TrackPlan plan = TrackPlan.on(model, 3301).square(prefix + "-P", east, west);

        if (westReachesAStation) plan.stations(prefix + " Far").rail(west, prefix + " Far");
        else plan.plain(prefix + " Other Siding").rail(west, prefix + " Other Siding");

        Layout layout = plan.plain(prefix + " Siding").rail(east, prefix + " Siding").layout();
        layout.getPoint(west).setDestination(westIsAStation);

        return layout;
    }

    /**
     * Two stations joined both ways, named with a prefix so the tests cannot collide.
     */
    private static Layout twoStations(String prefix) throws Exception
    {
        return TrackPlan.on(model, 51).stations(prefix + "_A", prefix + "_B")
            .line(prefix + "_A", prefix + "_B", prefix + "_A").layout();
    }

    /**
     * A platform's several arrival sides are described by the platform, not by the model's spelling: a configuration
     * built by a different run of the builder is not in the index, and the fallback must not be "BottomMainA
     * (northbound)".  Only the builder's own suffixes come off: a station called "Yard (upper)" keeps its name.
     */
    @Test
    public void testAnArrivalSideIsDescribedByItsStation() throws Exception
    {
        // EMPTY is the index with no builder behind it, the degraded case the fallback exists for: every answer comes
        // from the name itself.
        StationIndex index =
            StationIndex.EMPTY;

        assertEquals(index.describe(new Point("BottomMainA (northbound)", false, null)),
            "BottomMainA",
            "the compass bearing is how the model spells one platform's arrival sides, and is not "
            + "something the user created or should be shown");

        assertEquals(index.describe(new Point("BottomMainA (northbound, reverse)", false, null)),
            "BottomMainA",
            "the reversing copies are spelled the same way and are no more real");

        assertEquals(index.describe(new Point("Yard (upper)", false, null)), "Yard (upper)",
            "a station somebody has genuinely called this keeps its name - taking brackets off "
            + "anything that has them would rename real places to make an internal one read better");
    }

    /**
     * The (i) a card shows when hovering explains why it is not moving is a picture that loads: its lookup is anchored
     * on `TrainControlUI` as every other is, or the card loses its mark without a word.
     *
     * MUTATION: look it up as `AutonomyLocomotiveStatus.class.getResource("resources/info.gif")` and this fails.
     */
    @Test
    public void testTheWhyMarkLoads() throws Exception
    {
        ImageIcon info = Reflect.call(AutonomyLocomotiveStatus.class, null, "markFor", false, true);

        assertNotNull(info, "a card with a reason to hover for has no (i): resources/info.gif was not found");
        assertEquals(info.getImageLoadStatus(), MediaTracker.COMPLETE, "the (i) did not load");
        assertTrue(info.getIconWidth() > 0, "the (i) is empty");
    }

    /** Every reason given for this station, asked again and again: by autonomy and by hand, or by hand alone. */
    private static Set<String> reasonsFor(Layout layout, String station, boolean onlyByHand)
    {
        Set<String> said = new TreeSet<>();

        for (int i = 0; i < 40; i++)
        {
            said.add(layout.explainDestinations(train(), true).get(station));
            if (!onlyByHand) said.add(layout.explainDestinations(train(), false).get(station));
        }

        return said;
    }

    /** Two ways from WSR A to WSR B: over WSR One, and over WSR Two and as many more as are named. */
    private static Layout twoWays(int sensors, String... more) throws Exception
    {
        List<String> longer = new ArrayList<>(Arrays.asList("WSR A", "WSR Two"));
        longer.addAll(Arrays.asList(more));
        longer.add("WSR B");

        Layout layout = TrackPlan.on(model, sensors).stations("WSR A", "WSR B").plain("WSR One", "WSR Two").plain(more)
            .line("WSR A", "WSR One", "WSR B").line(longer.toArray(new String[0])).layout();
        standAt(layout, "WSR A");

        return layout;
    }

    /**
     * No reason is in the program's words (OB-784): each sentence the route check, the length rules and the explanation
     * can give.
     *
     * MUTATION: write "edge" for "track" in `autolayout.errorEdgeOccupied`.
     */
    @Test
    public void testAReasonIsInPlainWords() throws Exception
    {
        ResourceBundle english = ResourceBundle.getBundle("org.traincontrol.resources.messages", Locale.ROOT);
        Set<String> asked = new TreeSet<>(), found = new TreeSet<>();

        for (String source : new String[] {"RouteSearch", "LayoutExplanations", "TrainFit"})
        {
            Matcher key = Pattern.compile("I18n\\.[ft]\\(\"(autolayout\\.[\\w.]+)\"").matcher(
                DiskState.text(new File("src/org/traincontrol/automation/" + source + ".java")));
            while (key.find()) asked.add(key.group(1));
        }

        // A caller's mistake, not a reason
        asked.remove("autolayout.errorInvalidPointsSpecified");
        assertTrue(asked.size() > 30, "precondition: the reasons were not found: " + asked);

        for (String key : asked)
        {
            if (english.getString(key).matches("(?is).*\\b(edge|feedback|trainLength|intermediate|inactive|commands|non-station"
                + "|disallowed|excludes)\\b.*")) found.add(key + "=" + english.getString(key));
        }

        assertTrue(found.isEmpty(), "reasons in the program's words: " + found);
    }

    /**
     * Two ways as long as each other, each closed for its own reason, tell the same one every time, in both tiers; and so
     * where neither can hold the train, at a station autonomy does not choose (OB-786).
     *
     * MUTATION: rank every route the same in `LayoutExplanations.rankOf`, and the last one searched tells.
     */
    @Test
    public void testTheSameQuestionHasTheSameAnswer() throws Exception
    {
        Layout busy = twoWays(47700);
        busy.getEdge("WSR One", "WSR B").setOccupied();
        busy.getEdge("WSR Two", "WSR B").setOccupied();

        assertEquals(reasonsFor(busy, "WSR B", false).toString(),
            "[" + I18n.f("autolayout.errorEdgeOccupied", "WSR One -> WSR B") + "]", "of two busy ways");

        Layout tight = twoWays(47710);
        train().setTrainLength(9);
        tight.getPoint("WSR B").setAutoDestination(false);

        for (String way : new String[] {"WSR One", "WSR Two"})
        {
            tight.getPoint(way).setReversing(true);
            tight.getEdge("WSR A", way).setLength(2);
        }

        Set<String> said = reasonsFor(tight, "WSR B", false);
        assertEquals(said.size(), 1, "of two ways too short: " + said);
        assertTrue(said.toString().contains("WSR One"), "not the way by name first: " + said);
    }

    /**
     * A station with its direct way occupied is somewhere to go at every ask, by a way that joins that one a square later on
     * track that names no switch settings, and is told the same reason at every ask once that way is occupied too (OB-802).
     *
     * MUTATION: as `testRouteSearch.testAWayAroundIsFoundAtEveryAsk`.
     */
    @Test
    public void testAWayThatJoinsAnotherIsKnownAtEveryAsk() throws Exception
    {
        Layout layout = TrackPlan.on(model, 47810).stations("WSJ A", "WSJ B").plain("WSJ One", "WSJ Two")
            .line("WSJ A", "WSJ One", "WSJ B").line("WSJ A", "WSJ Two", "WSJ One").layout();
        standAt(layout, "WSJ A");
        layout.getEdge("WSJ A", "WSJ One").setOccupied();

        Set<String> said = new java.util.HashSet<>();
        for (int ask = 0; ask < 400; ask++) said.add(layout.explainDestinations(train(), true).get("WSJ B"));
        assertEquals(said, java.util.Collections.singleton(null), "why it cannot go by the free way");

        layout.getEdge("WSJ A", "WSJ Two").setOccupied();
        assertEquals(reasonsFor(layout, "WSJ B", false).toString(),
            "[" + I18n.f("autolayout.errorEdgeOccupied", "WSJ A -> WSJ One") + "]", "of two occupied ways");
    }

    @DataProvider
    public static Object[][] whatClosesAWayForGood()
    {
        return new Object[][] {{"out of service"}, {"closed to the train"}, {"a switch both ways"}, {"too short"}};
    }

    /**
     * The way told of is the one that opens when the traffic has passed, not the shorter one this train never takes
     * (OB-786).
     *
     * MUTATION: drop one of the clauses of `RouteSearch.isNeverOpenTo`, or the flag from `LayoutExplanations.rankOf`.
     */
    @Test(dataProvider = "whatClosesAWayForGood")
    public void testTheReasonIsTheOneThatPasses(String closed) throws Exception
    {
        Layout layout = twoWays(47720, "WSR More");
        layout.getEdge("WSR A", "WSR Two").setOccupied();
        // The way that never opens is busy as well, so its settings must be asked
        layout.getEdge("WSR One", "WSR B").setOccupied();

        if (closed.equals("out of service")) layout.getPoint("WSR One").setActive(false);
        else if (closed.equals("closed to the train")) layout.getPoint("WSR One").getExcludedLocs().add(train());
        else if (closed.equals("too short"))
        {
            train().setTrainLength(9);
            layout.getPoint("WSR One").setReversing(true);
            layout.getEdge("WSR A", "WSR One").setLength(2);
        }
        else
        {
            String points = model.newSwitch(73, Accessory.accessoryDecoderType.MM2, false).getName();
            layout.getEdge("WSR A", "WSR One").addConfigCommand(points, Accessory.accessorySetting.TURN);
            layout.getEdge("WSR One", "WSR B").addConfigCommand(points, Accessory.accessorySetting.STRAIGHT);
        }

        assertEquals(reasonsFor(layout, "WSR B", true).toString(),
            "[" + I18n.f("autolayout.errorEdgeOccupied", "WSR A -> WSR Two") + "]", closed);
    }

    /**
     * That a way reverses is said of the most direct one, whatever closes the longer one, and so at every ask (OB-786).
     *
     * MUTATION: sort the longest way first in `LayoutExplanations.rankOf`.
     */
    @Test
    public void testAReversingWayIsNamedAsTheMostDirectOne() throws Exception
    {
        Layout layout = twoWays(47750, "WSR Also");
        layout.getPoint("WSR One").setReversing(true);
        layout.getPoint("WSR Two").getExcludedLocs().add(train());

        assertEquals(layout.explainDestinations(train(), false).get("WSR B"), I18n.t("autolayout.why.throughReversing"));
    }

    /**
     * A station that does not accept the train says that on the copy trains turn at as well, not that every train must
     * turn there: its other copy lets them run on.
     *
     * MUTATION: ask `excludes` after the terminus in `LayoutExplanations.barredFromAutonomy`.
     */
    @Test
    public void testAnExcludedTrainIsNotToldThatEveryTrainTurns() throws Exception
    {
        Layout layout = TrackPlan.on(model, 47800).stations("WSX A", "WSX B", "WSX B turns")
            .rail("WSX A", "WSX B").rail("WSX A", "WSX B turns").layout();
        layout.getPoint("WSX B turns").setTerminus(true);
        train().setReversible(false);

        for (String copy : new String[] {"WSX B", "WSX B turns"})
        {
            layout.getPoint(copy).setBlock("WSX square");
            layout.getPoint(copy).getExcludedLocs().add(train());
        }
        standAt(layout, "WSX A");

        for (String copy : new String[] {"WSX B", "WSX B turns"})
        {
            assertEquals(layout.explainDestinations(train(), false).get(copy),
                I18n.f("autolayout.why.excluded", train().getName()), copy);
        }
    }

    /**
     * Where only track no route may use leads there, past a terminus one way and a station trains must stop at the other,
     * the same one is named each time (OB-786).
     *
     * MUTATION: take the sort out of `RouteSearch.bfs`.
     */
    @Test
    public void testTheSameObstacleIsNamedOnTrackNoRouteMayUse() throws Exception
    {
        Layout layout = TrackPlan.on(model, 47730).stations("WSO A", "WSO B", "WSO End", "WSO Stop")
            .line("WSO A", "WSO End", "WSO B").line("WSO A", "WSO Stop", "WSO B").layout();
        layout.getPoint("WSO End").setTerminus(true);
        layout.getPoint("WSO Stop").setStopOnly(true);
        standAt(layout, "WSO A");

        assertEquals(reasonsFor(layout, "WSO B", false).toString(),
            "[" + I18n.t("autolayout.errorIntermediateTerminusStation") + "]");
    }

    /** `areas` pairs of stations in a row after WSD A, each joined to both of the next pair, the train on WSD A. */
    private static Layout pairsInARow(int sensors, int areas) throws Exception
    {
        TrackPlan plan = TrackPlan.on(model, sensors).stations("WSD A");
        List<String> before = Arrays.asList("WSD A");

        for (int i = 0; i < areas; i++)
        {
            List<String> here = Arrays.asList("WSD l" + i, "WSD r" + i);
            plan.stations(here.toArray(new String[0]));
            for (String from : before) for (String to : here) plan.rail(from, to);
            before = here;
        }

        standAt(plan.layout(), "WSD A");

        return plan.layout();
    }

    private static String endOf(List<Edge> path)
    {
        return path.get(path.size() - 1).getEnd().getName();
    }

    /**
     * The list with one route to a station has the stations of the full list, in its order, each by one of its routes,
     * and is there at once: past fifteen pairs of stations the 32768 routes to the last took minutes (OB-787).
     *
     * MUTATION: take the `break` for `oneEach` out of `RouteSearch.routesFrom`.
     */
    @Test(timeOut = 30000)
    public void testOneRouteToEachStationIsFoundAtOnce() throws Exception
    {
        Layout layout = pairsInARow(47740, 4);

        for (String[] busy : new String[][] {{"WSD l0", "WSD l1"}, {"WSD A", "WSD r0"}, {"WSD l2", "WSD r3"}, {"WSD r2", "WSD r3"}})
        {
            layout.getEdge(busy[0], busy[1]).setOccupied();
        }

        List<List<Edge>> all = layout.getPossiblePaths(train(), false), one = layout.getPossiblePaths(train(), true);
        assertTrue(all.size() > one.size(), "precondition: no station has two routes: " + all);
        assertTrue(all.containsAll(one), "a route that is not in the full list: " + one);
        assertEquals(one.stream().map(testWhyStuck::endOf).toArray(), all.stream().map(testWhyStuck::endOf).distinct().toArray());

        assertEquals(pairsInARow(47760, 15).getPossiblePaths(train(), true).size(), 30, "the stations reached");
    }
}
