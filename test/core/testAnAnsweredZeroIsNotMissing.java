package core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.json.JSONObject;
import org.testng.SkipException;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.TileLengths;
import support.TrackPlan;

/**
 * A square answered 0 on purpose is not called unmeasured when a berth is refused.
 *
 * A berth refused because its approach is partly unmeasured counted a square the operator answered 0 on purpose
 * (OB-274) among those that "have no length yet".  The rule itself is unchanged; the build now marks a place answered
 * and the runtime keeps the mark.  Run on Adam's measured TunnelLongPark.
 *
 * @author Adam
 */
public class testAnAnsweredZeroIsNotMissing
{
    /** Every square of BottomMainA (westbound) -> TunnelLongPark on page 1 - Main, x, y and length. */
    private static final int[][] APPROACH = {
        {19, 12, 0}, {18, 12, 0}, {17, 12, 2}, {16, 12, 0}, {15, 12, 1}, {14, 12, 0}, {13, 12, 0}, {12, 12, 1}, {11, 12, 0},
        {11, 11, 0}, {10, 11, 0}, {10, 10, 1}, {10, 9, 2},
    };

    /** Every square of RampDown -> BottomSecondary -> TunnelPre -> Tunnel the same way. */
    private static final int[][] ROAD = {
        {21, 7, 0}, {21, 8, 0}, {21, 9, 0}, {21, 10, 0}, {20, 10, 0}, {20, 11, 0}, {19, 11, 1}, {18, 11, 1}, {17, 11, 0},
        {16, 11, 2}, {15, 11, 0}, {14, 11, 0}, {13, 11, 0}, {12, 11, 0}, {11, 11, 0}, {11, 10, 0}, {11, 9, 0}, {11, 8, 1},
        {11, 7, 1}, {11, 6, 0}, {11, 5, 0}, {11, 4, 1}, {11, 3, 0}, {10, 3, 1}, {9, 3, 0}, {8, 3, 0}, {7, 3, 0}, {7, 4, 1},
        {7, 5, 1}, {7, 6, 0}, {7, 7, 0},
    };

    private static support.Scenario scenario;
    private static AutonomySession session;

    /** The setup as it is frozen, which each claim starts from. */
    private static JSONObject asFrozen;

    private static Locomotive train;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = support.Scenario.open("live-snapshot");

        session = scenario.getSession();
        asFrozen = session.getStore().snapshotSetup();

        train = scenario.newTrain("answered zero probe", 2397);
    }

    @AfterMethod(alwaysRun = true)
    public static void putTheSetupBack() throws Exception
    {
        session.getStore().restoreSetup(asFrozen);
        session.rebuild();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /**
     * Answered, the squares stop being counted as having no length; the berth is still refused.
     *
     * MUTATION: the build not marking an answered place, the runtime not reading the mark, or the berth rule not
     * asking it - each leaves the count where it was.
     */
    @Test
    public void testTheRefusalNoLongerCountsAnAnsweredSquare() throws Exception
    {
        train.setTrainLength(4);

        // His approach as it was measured, nothing on it answered (FR-136): a refusal with nothing left unmeasured has
        // no note for this claim to watch go.
        measure(APPROACH);

        String before = whyTunnelLongParkRefuses();

        assertNotNull(before, "a four-unit train was accepted at TunnelLongPark, so there is no refusal to read");

        assertTrue(saysSquaresHaveNoLength(before),
            "CONTROL: nothing on the approach is answered and the refusal does not say any square has no length, so"
            + " the claim below would pass by the note never being there: " + before);

        // Every square of the approach he left at 0, answered 0 on purpose.
        Set<TileKey> unmeasured = squaresOf(approach());

        unmeasured.removeIf(square -> session.getStore().getTileLength(square) > 0);

        assertFalse(unmeasured.isEmpty(), "precondition: every square of the approach is measured");

        session.lengths().answerTileLengthsZero(unmeasured);

        String after = whyTunnelLongParkRefuses();

        assertNotNull(after, "answering the squares 0 made the berth accept a four-unit train - an answered 0 is still"
            + " read as nothing, and the train still lies back onto the road");

        assertFalse(saysSquaresHaveNoLength(after),
            "every square of the approach was answered 0 on purpose (" + unmeasured + ") and the refusal still says some"
            + " of them have no length: " + after);
    }

    /** Whether a refusal carries the "N squares still have no length" note, for any N. */
    private static boolean saysSquaresHaveNoLength(String refusal)
    {
        for (int n = 1; n <= 40; n++)
        {
            if (refusal.contains(I18n.f("autolayout.errorBerthApproachPartlyUnmeasured", n))) return true;
        }

        return false;
    }

    /**
     * On his railway the build marks exactly the places Mass Assign Lengths would ask a length for (OB-297).
     *
     * MUTATION: mark nothing, mark every place, or mark from another list, and this fails.
     */
    @Test
    public void testTheBuildMarksWhatMassAssignAsksFor() throws Exception
    {
        // What Mass Assign Lengths asks for: its pieces, its switches and its shared squares still with no length.
        Set<TileKey> asked = new LinkedHashSet<>(session.lengths().squaresNeedingALength());

        int seen = 0;

        for (Edge edge : scenario.build().getEdges())
        {
            for (String id : edge.getPlaceIds())
            {
                boolean expected = asked.contains(TileLengths.squareOf(id));

                if (expected) seen++;

                assertEquals(edge.pieceToMeasure(id) != null, expected, id + " on " + edge.getName() + " is "
                    + (expected ? "" : "not ") + "something Mass Assign asks a length for, and the railway is told"
                    + " otherwise");
            }
        }

        assertTrue(seen > 0, "precondition: nothing on his frozen railway is left to measure, so nothing here is marked");
    }

    /** The platforms with a run-in notice, and the length each says is refused; null where every way in holds its maximum. */
    private static Map<String, Integer> figures()
    {
        Map<String, Integer> figures = new LinkedHashMap<>();

        figures.put("TopMainR1Inter", 3);
        figures.put("LowerFront", 4);
        figures.put("Tunnel", null);
        figures.put("BottomMainA", null);
        figures.put("BottomInnerOtherside", null);

        return figures;
    }

    /**
     * The refusing figures on his frozen railway are the railway's own refusals, each asked (MT-583): a train that long
     * is admitted on a route in and one a unit longer refused (`TrainFit.whyTooLongForThisRoute`), over every route.
     *
     * MUTATION: give the figure a unit high, or give it at a platform where it is not under the maximum, and this
     * fails.
     */
    @Test
    public void testTheRefusingFigureIsTheRailwaysOwn() throws Exception
    {
        Map<String, Integer> notices = runInNotices();

        figures().forEach((platform, figure) ->
        {
            assertTrue(notices.containsKey(platform), "precondition: " + platform + " has no run-in notice: " + notices);

            assertEquals(notices.get(platform), figure, platform + "'s refusing figure, none where every way in measures at"
                + " least its maximum: " + notices);
        });

        assertRefusedAbove("TopR1ParkShort", "TopMainR1Inter", 3);
        assertRefusedAbove("ParkingTrack12", "LowerFront", 4);
    }

    /** The run-in notices on his railway, by square name, each to its refusing figure or null where it gives none. */
    private static Map<String, Integer> runInNotices()
    {
        Map<String, Integer> out = new LinkedHashMap<>();

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            String key = finding.getMessageKey();

            if (!"autosetup.ui.checkRunInShorterThanThePlatform".equals(key)
                && !"autosetup.ui.checkRunInShorterThanThePlatformRefused".equals(key)) continue;

            if (finding.getTile() == null) continue;

            out.put(session.getStore().getPointName(finding.getTile()), key.endsWith("Refused") ? finding.getThird() : null);
        }

        return out;
    }

    /**
     * On some route the railway runs from one station into another whose route in measures the figure, a train that
     * long is admitted and one a unit longer refused.  Every route between each pair of copies, up to forty.
     */
    private static void assertRefusedAbove(String from, String into, int figure) throws Exception
    {
        Layout layout = scenario.build();

        int measuring = 0;
        boolean held = false;

        for (Point start : copiesOf(layout, from))
        {
            for (Point end : copiesOf(layout, into))
            {
                for (List<Edge> way : TrackPlan.routesBetween(layout, start, end, 40))
                {
                    if (TrainFit.measuredRouteIn(way) != figure) continue;

                    measuring++;

                    held |= refusal(way, figure) == null && refusal(way, figure + 1) != null;
                }
            }
        }

        assertTrue(measuring > 0, "no route the railway runs from " + from + " into " + into + " measures the notice's"
            + " figure, " + figure);

        assertTrue(held, "on no route from " + from + " into " + into + " measuring " + figure + " is a train of " + figure
            + " admitted and one of " + (figure + 1) + " refused, as the notice says");
    }

    /** The named square, or its copies, as far as a train may stand there. */
    private static List<Point> copiesOf(Layout layout, String name)
    {
        return layout.getPoints().stream()
            .filter(point -> point.isDestination() && (point.getName().equals(name) || point.getName().startsWith(name + " (")))
            .collect(Collectors.toList());
    }

    /** Why a train of this length may not run this route, by its room, or null. */
    private static String refusal(List<Edge> route, int length)
    {
        train.setTrainLength(length);

        return TrainFit.whyTooLongForThisRoute(route, train);
    }

    /**
     * The editor's Worth tidying list, as the panel builds it over his frozen railway, says what MT-559 and MT-583 ask
     * Adam to read, off the list model the panel fills (`refresh`).
     *
     * MUTATION: drop the refusing figure from the sentence, put a platform's notice under another heading, or give a
     * platform the berth's "are refused" notice, and this fails.
     */
    @Test
    public void testTheWorthTidyingListSaysWhatEachPlatformDoes() throws Exception
    {
        if (!I18n.t("autosetup.ui.headingNotices").startsWith("Worth tidying"))
        {
            throw new SkipException("the sentences are checked in English, and the bundle in use is not");
        }

        AutonomyEditorPanel panel = new AutonomyEditorPanel(session, null, () -> { });

        panel.refresh();

        List<String> everything = AutonomyPanel.findings(panel);
        List<String> notices = rowsUnder("Worth tidying", everything);

        assertFalse(notices.isEmpty(), "precondition: the editor lists nothing under Worth tidying on his railway: "
            + everything);

        // The wording of the message pass, and of the refusing notice's shorter one
        String stands = "stand across that switch and may block others";
        String blocks = "Longer trains stand across that switch";
        String berth = "are refused.";

        assertTrue(I18n.t("autosetup.ui.checkRunInShorterThanTheBerth").contains(berth), "precondition: the parking berth's"
            + " notice does not say \"" + berth + "\", so its absence below shows nothing");

        figures().forEach((platform, figure) ->
        {
            String line = notices.stream().filter(row -> isAbout(row, platform))
                .filter(row -> row.contains(stands) || row.contains(blocks)).findFirst().orElse(null);

            assertNotNull(line, platform + " has no line under Worth tidying saying a longer train stands across"
                + " the switch and may block the layout (MT-559): " + notices);

            if (figure == null)
            {
                assertFalse(line.contains("refused"), platform + " says a train is refused (MT-559): " + line);
            }
            else
            {
                String refused = "over " + figure + " are refused on the shortest way in";

                assertTrue(line.contains(blocks) && line.indexOf(refused) > line.indexOf(blocks), platform + " does not"
                    + " say, after the sentence about standing across the switch, that a train longer than " + figure
                    + " coming in the shortest way is refused (MT-583): " + line);
            }

            // And not the berth's notice anywhere (MT-559): a platform autonomy may choose admits the train.
            for (String row : everything)
            {
                assertFalse(isAbout(row, platform) && row.contains(berth), platform + " is also given the parking berth's"
                    + " notice, which says a longer train is refused (MT-559): " + row);
            }
        });
    }

    /** The rows of the findings under this heading, up to the next; a row under a heading is set in from it. */
    private static List<String> rowsUnder(String heading, List<String> findings)
    {
        int from = 0;

        while (from < findings.size() && !findings.get(from).startsWith(heading)) from++;

        int to = from + 1;

        while (to < findings.size() && findings.get(to).startsWith("   ")) to++;

        return from == findings.size() ? Arrays.asList() : findings.subList(from + 1, to);
    }

    private static boolean isAbout(String row, String platform)
    {
        return row.contains(" " + platform + " ") || row.contains(" " + platform + ",");
    }

    /**
     * A stretch answered 0 is measured track of no length, shown on his railway's Tunnel.
     *
     * RampDown -4-> BottomSecondary -2-> TunnelPre -4-> Tunnel takes a train of 5 with 2 measured past its switch.
     * With the hop BottomSecondary -> TunnelPre answered 0 (every square of it, switch and crossing too), 8 is measured
     * end to end, and a train of 5 from RampDown is admitted (the route in counts on past the 0); standing there, its
     * tail is claimed over the 0 and onto the leg behind it; and the tail question walks on over the 0 (a train of 6
     * has crossed BottomSecondary).
     *
     * MUTATION: stop the route in, the tail walk or the tail question at an answered 0, and this fails.
     */
    @Test
    public void testAStretchAnsweredZeroIsMeasuredTrackOfNoLength() throws Exception
    {
        // The road as it was measured, nothing on it answered (FR-136).
        measure(ROAD);

        Edge hop = scenario.build().getEdge("BottomSecondary", "TunnelPre");

        assertNotNull(hop, "precondition: the frozen railway no longer runs BottomSecondary -> TunnelPre");

        assertEquals(hop.getLength(), 2, "precondition: the length of BottomSecondary -> TunnelPre");

        session.lengths().answerTileLengthsZero(squaresOf(hop));

        Layout layout = scenario.build();

        List<Edge> road = TrackPlan.path(layout, "RampDown (southbound)", "BottomSecondary", "TunnelPre", "Tunnel (southbound)");

        assertFalse(road.contains(null), "precondition: the frozen railway no longer runs RampDown -> BottomSecondary"
            + " -> TunnelPre -> Tunnel: " + road);

        assertTrue(road.get(1).getLength() == 0 && road.get(1).isMeasured(), "precondition: the hop is not answered 0"
            + " end to end");

        // The route in, over the 0.
        assertEquals(TrainFit.measuredRouteIn(road), 8, "the route in into Tunnel stops at the hop answered 0");

        assertNull(refusal(road, 5), "a train of 5 from RampDown is refused"
            + " at Tunnel, where 8 is measured end to end and the platform takes 5");

        // The tail, claimed over the 0 and onto the leg behind it.
        Point tunnel = road.get(2).getEnd();

        Set<String> claimed = layout.placesATailWouldCover(tunnel, train, road).keySet();

        List<String> behind = road.get(0).getPlaceIds();

        assertTrue(claimed.contains(behind.get(behind.size() - 1)), "a train of 5 standing at Tunnel lies back past"
            + " the hop answered 0 onto RampDown -> BottomSecondary, and the railway claims none of it - track another"
            + " train can then be routed over: " + claimed);

        for (String place : road.get(1).getPlaceIds())
        {
            assertTrue(claimed.contains(place), "the hop answered 0 is under a train of 5 at Tunnel and is not"
                + " claimed: " + place);
        }

        // The tail question, walked on over the 0.
        List<TailCrossedPrompt.Choice> offered = TailCrossedPrompt.choicesFor(layout, tunnel,
            layout.standingTrains().entrySideOf(road.get(2), tunnel), 6, null);

        assertTrue(offered.stream().anyMatch(choice -> choice.isReached()
            && "BottomSecondary".equals(choice.getFarthest().getName())),
            "a train of 6 at Tunnel has crossed BottomSecondary - 4 to TunnelPre and 0 more - and the"
            + " tail question does not offer it: " + offered.stream()
                .map(choice -> choice.getFarthest().getName() + (choice.isReached() ? " (crossed)" : ""))
                .collect(Collectors.joining("; ")));
    }

    /**
     * An approach answered 0 throughout is measured, and holds no train: the berth rule judges it rather than declining
     * as though nothing was known.  TunnelLongPark, a parking berth, with every square of its approach from
     * BottomMainA answered 0 - its own 2 included - refuses a train of 1, whose tail reaches the road the approach
     * shares.
     *
     * MUTATION: let the berth rule decline an approach answered 0 throughout, and this fails.
     */
    @Test
    public void testAnApproachAnsweredZeroThroughoutHoldsNoTrain() throws Exception
    {
        session.lengths().answerTileLengthsZero(squaresOf(approach()));

        Edge zeroed = approach();

        assertTrue(zeroed.getLength() == 0 && zeroed.isMeasured(), "precondition: the approach is not answered 0"
            + " throughout");

        train.setTrainLength(1);

        assertNotNull(TrainFit.whyABerthCannotHoldIt(Arrays.asList(zeroed), train), "TunnelLongPark's approach was"
            + " answered 0 throughout - it holds nothing - and the berth rule admits a train of 1 as though nothing"
            + " were known about it");
    }

    // ---------------------------------------------------------------- his railway

    /** Gives these squares of 1 - Main, each x, y and length, their lengths, an unmeasured one with no answer. */
    private static void measure(int[][] squares)
    {
        Map<TileKey, Integer> lengths = new LinkedHashMap<>();

        for (int[] square : squares) lengths.put(scenario.tile("1 - Main", square[0], square[1]), square[2]);

        session.lengths().setTileLengths(lengths);
    }

    /** The squares a rail runs over, in order. */
    private static Set<TileKey> squaresOf(Edge rail)
    {
        return rail.getPlaceIds().stream().map(TileLengths::squareOf).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** The rail into TunnelLongPark, on a freshly built railway. */
    private static Edge approach() throws Exception
    {
        Edge edge = scenario.build().getEdge("BottomMainA (westbound)", "TunnelLongPark");

        assertNotNull(edge, "the frozen railway no longer runs BottomMainA (westbound) -> TunnelLongPark");

        return edge;
    }

    /** The berth rule's answer for the train at TunnelLongPark, on a freshly built railway. */
    private static String whyTunnelLongParkRefuses() throws Exception
    {
        return TrainFit.whyABerthCannotHoldIt(Arrays.asList(approach()), train);
    }
}
