package core;

import java.util.Map;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.gui.autonomy.DestinationTable;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinFeedback;
import org.traincontrol.marklin.MarklinLocomotive;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Reflect;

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

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        model = support.TestStation.simulatedInDebug();
        model.stop();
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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        boolean reversibleWas = loc.isReversible();
        Integer lengthWas = loc.getTrainLength();

        try
        {
            loc.setReversible(true);
            loc.setTrainLength(0);

            assertTrue(layout.moveLocomotive(loc.getName(), "WSH_A", false), "could not stand the train at WSH_A");

            boolean offered = false;

            for (java.util.List<org.traincontrol.automation.Edge> path : layout.getPossiblePaths(loc, true))
            {
                if ("WSH_B".equals(path.get(path.size() - 1).getEnd().getName())) offered = true;
            }

            assertTrue(offered, "precondition: the right-click menu does not offer WSH_B through the headshunt, so the"
                + " Manual answer has nothing to agree with");

            assertNotNull(layout.explainDestinations(loc).get("WSH_B"),
                "precondition: autonomy would choose WSH_B through a reversing square, so the tiers do not differ here");

            String byHand = layout.explainDestinations(loc, true).get("WSH_B");

            assertNull(byHand, "the right-click menu offers WSH_B and Why Not Moving? on Manual says it cannot be sent there:"
                + " '" + byHand + "' - the headshunt is autonomy's rule, not a hand-driven send's");
        }
        finally
        {
            loc.setReversible(reversibleWas);
            loc.setTrainLength(lengthWas == null ? 0 : lengthWas);
        }
    }

    /** A -> R -> B, R a reversing square, nothing measured, on sensors of their own numbered from `sensors`. */
    private static Layout aHeadshunt(int sensors, String... names) throws Exception
    {
        Layout layout = new Layout(model);

        layout.setDefaultLocSpeed(30);

        for (int i = 0; i < names.length; i++)
        {
            MarklinFeedback sensor = model.newFeedback(sensors + i, null);

            model.setFeedbackState(sensor.getName(), false);

            layout.createPoint(names[i], true, sensor.getName());
        }

        layout.getPoint(names[1]).setReversing(true);

        layout.createEdge(names[0], names[1]);
        layout.createEdge(names[1], names[2]);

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

        assertTrue(html.contains(">Q&amp;A &lt;Yard></td>"), "the station's name is not escaped: " + html);

        // The rows' own width, read without whatever comes before their table
        String rows = html.substring(html.lastIndexOf("<table", html.indexOf("<th")));

        int whole = new javax.swing.JLabel("<html>" + html + "</html>").getPreferredSize().width;
        int alone = new javax.swing.JLabel("<html>" + rows + "</html>").getPreferredSize().width;

        assertTrue(whole <= Math.max(alone, 2 * org.traincontrol.gui.util.TooltipText.TOOLTIP_WIDTH),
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

        String note = org.traincontrol.util.I18n.t("autolayout.ui.whyReturnHomeOnly");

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
     * Both tiers' answer for the first locomotive standing at `start`, reversible and of no length, at home on `home`
     * where that is not null, each copy filed under its own name.
     */
    private static DestinationTable answerAt(Layout layout, String start, String home) throws Exception
    {
        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        boolean reversibleWas = loc.isReversible();
        Integer lengthWas = loc.getTrainLength();

        try
        {
            loc.setReversible(true);
            loc.setTrainLength(0);

            assertTrue(layout.moveLocomotive(loc.getName(), start, false), "could not stand the train at " + start);

            if (home != null) layout.setHomeLocomotive(home, loc.getName());

            DestinationTable table = new DestinationTable(layout, loc);

            for (String point : table.points()) table.file(point, point, "", point);

            return table;
        }
        finally
        {
            loc.setReversible(reversibleWas);
            loc.setTrainLength(lengthWas == null ? 0 : lengthWas);
        }
    }

    /**
     * A station the train can go to by one copy is not also listed as one it cannot go to by another, whichever copy is
     * filed first: Ashby, green under "can go to", must not reappear under "could choose, but cannot right now" with
     * its other arrival side's reason.
     */
    @Test
    public void testAStationItCanGoToIsNotListedAsOneItCannot() throws Exception
    {
        java.lang.reflect.Constructor<Layout.Destinations> make =
            Layout.Destinations.class.getDeclaredConstructor(Map.class, java.util.Set.class);

        make.setAccessible(true);

        for (boolean reachableFirst : new boolean[] {true, false})
        {
            Map<String, String> reasons = new java.util.LinkedHashMap<>();

            if (reachableFirst) reasons.put("Ashby_W", null);

            reasons.put("Ashby_E", "Contains an intermediate terminus station");
            reasons.put("Thornbury", "ICE 3 is standing there.");
            reasons.put("Siding", "Excluded");

            if (!reachableFirst) reasons.put("Ashby_W", null);

            Layout.Destinations destinations =
                make.newInstance(reasons, new java.util.HashSet<>(java.util.Arrays.asList("Siding")));

            java.util.Set<String> canGo = new java.util.TreeSet<>();
            Map<String, String> choosable = new java.util.TreeMap<>();
            Map<String, String> neverChosen = new java.util.TreeMap<>();

            for (String point : reasons.keySet())
            {
                destinations.fileUnderStation(point, point.replaceAll("_.*", ""), canGo, choosable, neverChosen);
            }

            String order = reachableFirst ? "with the reachable copy first" : "with the reachable copy last";

            assertEquals(canGo, new java.util.TreeSet<>(java.util.Arrays.asList("Ashby")), order);
            assertEquals(choosable.keySet(), new java.util.TreeSet<>(java.util.Arrays.asList("Thornbury")),
                "Ashby can be gone to by one copy and is listed as one autonomy cannot go to right now, " + order);
            assertEquals(neverChosen.keySet(), new java.util.TreeSet<>(java.util.Arrays.asList("Siding")), order);
        }
    }

    /**
     * A station switched off says that, and not something else.
     */
    @Test
    public void testAnInactiveStationSaysItIsSwitchedOff() throws Exception
    {
        Layout layout = twoStations("WS2");

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.moveLocomotive(loc.getName(), "WS2_A", false);

        layout.getPoint("WS2_B").setActive(false);

        String reason = layout.explainDestinations(loc).get("WS2_B");

        assertNotNull(reason, "a switched-off station is not available");

        assertEquals(reason, org.traincontrol.util.I18n.t("autolayout.why.inactive"),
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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.moveLocomotive(loc.getName(), "WS3_A", false);

        java.util.Set<org.traincontrol.base.Locomotive> excluded = new java.util.HashSet<>();
        excluded.add(loc);
        layout.getPoint("WS3_B").setExcludedLocs(excluded);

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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        boolean reversibleWas = loc.isReversible();
        Integer lengthWas = loc.getTrainLength();

        try
        {
            loc.setReversible(true);
            loc.setTrainLength(0);

            assertTrue(layout.moveLocomotive(loc.getName(), "WSX_A", false), "could not stand the train at WSX_A");

            Point b = layout.getPoint("WSX_B");

            assertTrue(layout.isOfferableToOperator(b, loc), "precondition: the menu does not offer WSX_B with nothing set");
            assertNull(layout.explainDestinations(loc, true).get("WSX_B"),
                "control: with nothing set, Why Not Moving? on Manual has a reason against WSX_B");

            // A STATION THAT EXCLUDES THE TRAIN.
            java.util.Set<org.traincontrol.base.Locomotive> excluded = new java.util.HashSet<>();
            excluded.add(loc);
            b.setExcludedLocs(excluded);

            assertFalse(layout.isOfferableToOperator(b, loc), "precondition: the menu offers a station that excludes the train");

            String excludedWhy = layout.explainDestinations(loc, true).get("WSX_B");

            assertNotNull(excludedWhy,
                "WSX_B excludes " + loc.getName() + " and the menu does not offer it, yet Why Not Moving? on Manual lists it"
                + " as somewhere to go (AMR-B2)");
            assertTrue(excludedWhy.contains(loc.getName()), "the reason does not name the excluded train: " + excludedWhy);

            b.setExcludedLocs(new java.util.HashSet<org.traincontrol.base.Locomotive>());

            // A TERMINUS A TRAIN THAT CANNOT REVERSE WOULD BE STRANDED AT (OB-205).
            loc.setReversible(false);
            b.setTerminus(true);

            assertFalse(layout.isOfferableToOperator(b, loc),
                "precondition: the menu offers an ordinary terminus to a train that cannot reverse");

            assertNotNull(layout.explainDestinations(loc, true).get("WSX_B"),
                "WSX_B is a terminus autonomy may choose, " + loc.getName() + " cannot reverse and the menu does not offer"
                + " it, yet Why Not Moving? on Manual lists it as somewhere to go (AMR-B2, OB-205)");
        }
        finally
        {
            loc.setReversible(reversibleWas);
            loc.setTrainLength(lengthWas == null ? 0 : lengthWas);
        }
    }

    /**
     * By hand, the menu's own reason outranks being too short (MT-262).
     */
    @Test
    public void testByHandTheMenusReasonOutranksBeingTooShort() throws Exception
    {
        Layout layout = twoStations("WSM");

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        Integer lengthWas = loc.getTrainLength();

        try
        {
            assertTrue(layout.moveLocomotive(loc.getName(), "WSM_A", false), "could not stand the train at WSM_A");

            Point b = layout.getPoint("WSM_B");

            java.util.Set<org.traincontrol.base.Locomotive> excluded = new java.util.HashSet<>();
            excluded.add(loc);
            b.setExcludedLocs(excluded);

            // AND too short for it, which is the combination that answered the wrong one.
            loc.setTrainLength(9);
            b.setMaxTrainLength(1);

            String reason = layout.explainDestinations(loc, true).get("WSM_B");

            assertEquals(reason, org.traincontrol.util.I18n.f("autolayout.why.excluded", loc.getName()),
                "WSM_B excludes " + loc.getName() + ", so the right-click menu does not offer it at all - and Why Not"
                + " Moving? on Manual answers about its length instead.  Adam: the menu's reason (AMV-C5).  Got: " + reason);
        }
        finally
        {
            loc.setTrainLength(lengthWas == null ? 0 : lengthWas);
        }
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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        Integer lengthWas = loc.getTrainLength();

        try
        {
            assertTrue(layout.moveLocomotive(loc.getName(), "WSN_A", false), "could not stand the train at WSN_A");

            Point b = layout.getPoint("WSN_B");

            b.setMaxTrainLength(3);

            loc.setTrainLength(null);

            assertTrue(b.validateTrainLength(loc),
                "a train with no length recorded was judged against a stated limit of 3 - nothing is known about it, which"
                + " every other reader of the length treats as fitting (AMR-C1)");
        }
        finally
        {
            loc.setTrainLength(lengthWas == null ? 0 : lengthWas);
        }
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
        Layout layout = new Layout(model);

        MarklinFeedback a = model.newFeedback(61, null);
        MarklinFeedback b = model.newFeedback(62, null);
        MarklinFeedback island = model.newFeedback(63, null);

        for (MarklinFeedback fb : new MarklinFeedback[]{a, b, island})
        {
            model.setFeedbackState(fb.getName(), false);
        }

        layout.createPoint("WS4_A", true, a.getName());
        layout.createPoint("WS4_B", true, b.getName());
        layout.createPoint("WS4_Island", true, island.getName());

        // A and B are joined; the island is joined to nothing
        layout.createEdge("WS4_A", "WS4_B");

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.moveLocomotive(loc.getName(), "WS4_A", false);

        Map<String, String> why = layout.explainDestinations(loc);

        // containsKey AND null, not null alone.  A station wrongly left OUT of the map also reads as
        // null from get(), so the plain assertion passed either way - it could not tell "available"
        // from "never considered", which is the one distinction it exists to make.
        assertTrue(why.containsKey("WS4_B"), "B was not listed at all");
        assertNull(why.get("WS4_B"), "B is joined to A and free, so it must come back available");

        assertEquals(why.get("WS4_Island"), org.traincontrol.util.I18n.t("autolayout.why.noRoute"),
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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.moveLocomotive(loc.getName(), "WS5_A", false);

        java.util.Map<String, String> why = layout.explainDestinations(loc);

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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        // Deliberately not placed
        assertEquals(layout.explainCannotStart(loc),
            org.traincontrol.util.I18n.t("autolayout.why.notOnGraph"),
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
        Layout layout = new Layout(model);

        MarklinFeedback a = model.newFeedback(64, null);
        MarklinFeedback middle = model.newFeedback(65, null);
        MarklinFeedback b = model.newFeedback(66, null);

        for (MarklinFeedback fb : new MarklinFeedback[]{a, middle, b})
        {
            model.setFeedbackState(fb.getName(), false);
        }

        layout.createPoint("WS7_A", true, a.getName());
        layout.createPoint("WS7_Middle", false, middle.getName());
        layout.createPoint("WS7_B", true, b.getName());

        layout.createEdge("WS7_A", "WS7_Middle");
        layout.createEdge("WS7_Middle", "WS7_B");

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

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

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));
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

        assertEquals(reason, org.traincontrol.util.I18n.t("autolayout.why.notAutoDestination"),
            "the reason given for a barred station is that it is busy rather than that it is barred. "
            + "The train standing there will leave; the bar will not, so 'occupied' sends the user to "
            + "wait for something that changes nothing.  Got: " + reason);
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
    @Test
    public void testTheDashAgreesWithTheRule() throws Exception
    {
        Layout layout = twoStations("WS11");

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        layout.moveLocomotive(loc.getName(), "WS11_A", false);

        final org.traincontrol.automation.Point end = layout.getPoint("WS11_B");

        java.lang.reflect.Method dash = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus.class,
            "notChosenByAutonomy", org.traincontrol.automation.Point.class, org.traincontrol.base.Locomotive.class);

        java.lang.reflect.Method rule = Reflect.method(org.traincontrol.automation.LayoutExplanations.class,
            "barredFromAutonomy", org.traincontrol.automation.Point.class, org.traincontrol.base.Locomotive.class);

        // Each case names itself, sets ONE thing, and puts it back.
        java.util.LinkedHashMap<String, Runnable[]> cases = new java.util.LinkedHashMap<>();

        cases.put("nothing wrong with it", new Runnable[]{() -> { }, () -> { }});

        cases.put("switched off", new Runnable[]{
            () -> end.setActive(false), () -> end.setActive(true)});

        cases.put("a parking berth, spelled the modern way", new Runnable[]{
            () -> end.setAutoDestination(false), () -> end.setAutoDestination(true)});

        cases.put("a reversing station", new Runnable[]{
            () -> quietly(() -> end.setReversing(true)),
            () -> quietly(() -> end.setReversing(false))});

        cases.put("a terminus this train cannot back into", new Runnable[]{
            () -> { quietly(() -> end.setTerminus(true)); loc.setReversible(false); },
            () -> { quietly(() -> end.setTerminus(false)); loc.setReversible(true); }});

        cases.put("excluding this locomotive", new Runnable[]{
            () -> end.setExcludedLocs(new java.util.HashSet<>(java.util.Arrays.asList(loc))),
            () -> end.setExcludedLocs(new java.util.HashSet<>())});

        boolean wasReversible = loc.isReversible();

        loc.setReversible(true);

        try
        {
            for (java.util.Map.Entry<String, Runnable[]> each : cases.entrySet())
            {
                each.getValue()[0].run();

                try
                {
                    boolean barred = rule.invoke(layout.explanations(), end, loc) != null;
                    boolean marked = " -".equals(dash.invoke(null, end, loc));

                    assertEquals(marked, barred,
                        "the run list and the model disagree about a station that is " + each.getKey()
                        + ": the model says autonomy " + (barred ? "will never" : "may")
                        + " choose it, the dash says autonomy " + (marked ? "will never" : "may")
                        + " choose it. The dash is a deliberate copy of that rule and a copy that has"
                        + " lost a limb offers a berth autonomy has already ruled out (MON-B1)");
                }
                finally
                {
                    each.getValue()[1].run();
                }
            }
        }
        finally
        {
            loc.setReversible(wasReversible);
        }
    }

    /**
     * Runs something that declares a checked exception, failing the test if it throws (`setReversing` and
     * `setTerminus` declare `Exception`, which a `Runnable` cannot carry).
     *
     * @param body what to run
     */
    private static void quietly(ThrowingBody body)
    {
        try
        {
            body.run();
        }
        catch (Exception failed)
        {
            throw new RuntimeException(failed);
        }
    }

    /**
     * A body that may throw, for `quietly`.
     */
    private interface ThrowingBody
    {
        /**
         * @throws Exception whatever the body throws
         */
        void run() throws Exception;
    }

    /**
     * A station that is merely occupied is NOT barred: the other half of the pair.  A station with a train on it is a
     * busy candidate and belongs in the group the user can do something about.
     */
    @Test
    public void testAnOccupiedStationIsStillOneAutonomyCouldChoose() throws Exception
    {
        Layout layout = twoStations("WS10");

        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));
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
        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        // THE OTHER COPY REACHES A STATION: eastbound runs into a siding and stops; westbound reaches WS9 Far.
        Layout turnable = platformWithASiding("WS9", true);

        turnable.moveLocomotive(loc.getName(), "WS9 Platform (eastbound)", false);

        assertNotNull(turnable.explainCannotStart(loc), "a train on the copy of WS9 Platform that reaches no station"
            + " autonomy may choose is given no reason of its own - Why Not Moving? lists the stations' reasons (OB-299)");

        assertEquals(turnable.explainCannotStart(loc), org.traincontrol.util.I18n.f("autolayout.why.startReachesNoStation",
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

        assertEquals(stranded.explainCannotStart(loc), org.traincontrol.util.I18n.f(
            "autolayout.why.startReachesNoStationEitherWay", "WS10 Platform",
            org.traincontrol.util.I18n.t("autosetup.ui.menuAutoDestination"),
            org.traincontrol.util.I18n.t("autosetup.ui.menuArrivalsGroup")), "a train on a square where neither copy"
            + " reaches a station autonomy may choose is told to turn around, which would not help (OB-299)");

        // AND THE SIDE A TRAIN WOULD ARRIVE ON, WITH ITS EXCEPTION.  At a station trains pass through, a closed side
        // keeps it out of reach and switching it on is no remedy; where every train turns around, opening it is the
        // terminus error that refuses the whole setup.  The sentence does not know which station is meant, so it names
        // the side with the exception.
        assertTrue(stranded.explainCannotStart(loc).contains(org.traincontrol.util.I18n.t("autosetup.ui.menuArrivalsGroup")),
            "the either-way sentence gives only remedies already true of a station reached across a closed side (RLU4-C4,"
            + " RLU2-C10): " + stranded.explainCannotStart(loc));

        // The exception in the words, read from the English bundle: no placeholder carries it.
        assertTrue(java.util.ResourceBundle.getBundle("org.traincontrol.resources.messages", java.util.Locale.ROOT)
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
        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        Layout layout = platformWithASiding("WS11", true);

        // THE COPY THAT REACHES WS11 FAR, SWITCHED OFF.
        layout.getPoint("WS11 Platform (westbound)").setActive(false);

        layout.moveLocomotive(loc.getName(), "WS11 Platform (eastbound)", false);

        // NOT "WHICHEVER WAY": the other way does reach a station; autonomy only starts no train there.
        assertEquals(layout.explainCannotStart(loc), org.traincontrol.util.I18n.f(
            "autolayout.why.startReachesNoStationOtherWayRefused", "WS11 Platform"), "a train on the copy of WS11 Platform"
            + " that reaches no station is told to turn around onto a copy that is switched off (RLA-C5), or told no station"
            + " can be reached whichever way it faces, where the other way reaches one (RLU3-C2)");

        // CONTROL: switched on, the other copy is one to turn around onto.
        layout.getPoint("WS11 Platform (westbound)").setActive(true);

        assertEquals(layout.explainCannotStart(loc), org.traincontrol.util.I18n.f("autolayout.why.startReachesNoStation",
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
        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

        Layout layout = platformWithASiding("WS12", true, false);

        layout.moveLocomotive(loc.getName(), "WS12 Platform (eastbound)", false);

        assertTrue(layout.journeys().isABarredCopyOfAStation(layout.getPoint("WS12 Platform (westbound)")), "precondition: the"
            + " westbound copy is not a copy of the station trains may not arrive at");

        // NOT "WHICHEVER WAY": the other way reaches WS12 Far; trains may only not arrive facing it.  Its
        // remedy is that copy's own - open that side, then turn around - where not every train turns there.
        assertEquals(layout.explainCannotStart(loc), org.traincontrol.util.I18n.f(
            "autolayout.why.startReachesNoStationOtherWayBarred", "WS12 Platform",
            org.traincontrol.util.I18n.t("autosetup.ui.menuArrivalsGroup")), "a train on the copy of WS12 Platform that"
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
        MarklinLocomotive loc = model.getLocByName(model.getLocList().get(0));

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

        assertEquals(said, org.traincontrol.util.I18n.f("autolayout.why.startReachesNoStationOtherWayBarredMustTurn",
            "WS13 Platform"), "a train at a square every train turns around at, whose other way reaches a station only"
            + " across a closed side, is not told the side is closed, or is told to open it (RLU4-C6, RLU4-C7)");

        assertFalse(said.contains(org.traincontrol.util.I18n.t("autosetup.ui.menuArrivalsGroup")), "a train at a square"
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
        Layout layout = new Layout(model);

        int base = westReachesAStation ? 3301 : 3311;

        MarklinFeedback platform = model.newFeedback(base, null);
        MarklinFeedback siding = model.newFeedback(base + 1, null);
        MarklinFeedback beyond = model.newFeedback(base + 2, null);

        for (MarklinFeedback fb : new MarklinFeedback[] {platform, siding, beyond})
        {
            model.setFeedbackState(fb.getName(), false);
        }

        layout.createPoint(prefix + " Platform (eastbound)", true, platform.getName());
        layout.createPoint(prefix + " Platform (westbound)", westIsAStation, platform.getName());

        layout.getPoint(prefix + " Platform (eastbound)").setBlock(prefix + "-P");
        layout.getPoint(prefix + " Platform (westbound)").setBlock(prefix + "-P");

        layout.createPoint(prefix + " Siding", false, siding.getName());
        layout.createEdge(prefix + " Platform (eastbound)", prefix + " Siding");

        layout.createPoint(prefix + (westReachesAStation ? " Far" : " Other Siding"), westReachesAStation, beyond.getName());
        layout.createEdge(prefix + " Platform (westbound)", prefix + (westReachesAStation ? " Far" : " Other Siding"));

        return layout;
    }

    /**
     * Two stations joined both ways, named with a prefix so the tests cannot collide.
     */
    private static Layout twoStations(String prefix) throws Exception
    {
        Layout layout = new Layout(model);

        MarklinFeedback a = model.newFeedback(51, null);
        MarklinFeedback b = model.newFeedback(52, null);

        model.setFeedbackState(a.getName(), false);
        model.setFeedbackState(b.getName(), false);

        layout.createPoint(prefix + "_A", true, a.getName());
        layout.createPoint(prefix + "_B", true, b.getName());

        layout.createEdge(prefix + "_A", prefix + "_B");
        layout.createEdge(prefix + "_B", prefix + "_A");

        return layout;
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
        org.traincontrol.automationui.StationIndex index =
            org.traincontrol.automationui.StationIndex.EMPTY;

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
        java.lang.reflect.Method markFor = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus.class,
            "markFor", boolean.class, boolean.class);

        javax.swing.ImageIcon info = (javax.swing.ImageIcon) markFor.invoke(null, false, true);

        assertNotNull(info, "a card with a reason to hover for has no (i): resources/info.gif was not found");
        assertEquals(info.getImageLoadStatus(), java.awt.MediaTracker.COMPLETE, "the (i) did not load");
        assertTrue(info.getIconWidth() > 0, "the (i) is empty");
    }
}
