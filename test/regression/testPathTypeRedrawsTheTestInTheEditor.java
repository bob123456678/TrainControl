package regression;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;
import org.json.JSONObject;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RouteSearch;
import org.traincontrol.automationui.StationIndex;
import org.traincontrol.automationui.TileAnnotation.ToolMark;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.DestinationTable.Status;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.Tool;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;
import static support.AutonomyPanel.toolMark;
import static support.AutonomyPanel.whyMarks;
import support.AutonomyPanel;
import support.Components;
import support.DestinationRows;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Reflect;

/**
 * Test a Path and Why Not Moving? show autonomy and a hand send at once in the real autonomy editor (FR-221, OB-225):
 * a `LayoutEditor` in autonomy mode on the frozen snapshot, the tool pressed and the squares clicked through
 * `tileClicked` (what the grid calls).
 *
 * ON THE FROZEN RAILWAY, never `cs2_sample_layout` (OB-111).  The station made manual-only is put back.
 *
 * @author Adam
 */
public class testPathTypeRedrawsTheTestInTheEditor extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration on the snapshot");
    }

    /**
     * Test a Path to a station autonomy leaves alone answers for both tiers at once (FR-221): the leg there is drawn
     * purple, the leg back is autonomy's, and the strip says what purple means and why autonomy would not go there.
     *
     * MUTATION: in `EditorWhy.applyTest`, take every leg from `session.testPath` alone, and this fails.
     */
    @Test
    public void testTestAPathShowsBothTiersInTheEditor() throws Exception
    {
        TileKey[] pair = aConnectedPairOfStations();

        assertNotNull(pair, "precondition: no two stations on " + PAGE + " with autonomy's route between them");

        final TileKey from = pair[0];
        final TileKey to = pair[1];

        JSONObject asFound = session.edits().snapshotSetup();

        try
        {
            session.stations().setAutoDestination(to, false);

            inTheEditor(panel ->
            {
                press(panel, Tool.TEST);
                click(panel, from);
                click(panel, to);

                String said = shown(panel);

                assertTrue(said.contains(named(to)), "the tested route is not named on screen: " + said);

                for (String note : new String[] {I18n.t("autosetup.ui.testColorLegend"),
                    I18n.f("autosetup.ui.testNotAnAutoDestination", session.stations().describeTile(to))})
                {
                    assertTrue(said.contains(escaped(note)), "the strip does not say \"" + note + "\" of a route only a"
                        + " hand send takes, to a station autonomy leaves alone: " + said);
                }

                int purple = 0;
                int autonomys = 0;

                for (List<TileAnnotation.Trace> here : AutonomyPanel.routesDrawn(panel).values())
                {
                    for (TileAnnotation.Trace line : here)
                    {
                        if (line.isManualOnly()) purple++;
                        else autonomys++;
                    }
                }

                assertTrue(purple > 0, "the leg to a station autonomy leaves alone is not drawn purple");
                assertTrue(autonomys > 0, "the leg back, which autonomy takes, is drawn purple too");
            });
        }
        finally
        {
            session.edits().restoreSetup(asFound);
        }
    }

    /**
     * Test a Path outlines in orange what can be clicked: every station once it is armed, the start in blue once
     * clicked, and with the answer both ends in blue and every other station orange, when the next click starts a new
     * test; nothing once the tool is put down (FR-159).  No station takes Why Not Moving?'s colors here: the
     * green/purple station highlighting belongs to "why not moving" (MT-854).
     *
     * MUTATION: drop the `annotation.markedByATool` call in `EditorAnnotations.annotationFor`, mark `testFrom`
     * CLICKABLE in `toolMark`, or forget the last test's ends there, and this fails.
     */
    @Test
    public void testTestAPathMarksTheStationsInBlue() throws Exception
    {
        TileKey[] pair = aConnectedPairOfStations();

        assertNotNull(pair, "precondition: no two stations on " + PAGE + " with a route between them");

        final TileKey from = pair[0];
        final TileKey to = pair[1];

        inTheEditor(panel ->
        {
            assertNull(toolMark(panel, to), "precondition: a station is marked before Test a Path is pressed");

            press(panel, Tool.TEST);

            everyStationIs(panel, null, null, "armed, with no start chosen");

            click(panel, from);

            assertEquals(toolMark(panel, from), ToolMark.PICKED, "the start is not marked as the square clicked");

            assertFalse(panel.isOutlined(from), "the start still has the selection's outline");

            everyStationIs(panel, from, null, "with the start chosen");

            click(panel, to);

            assertEquals(toolMark(panel, from), ToolMark.PICKED, "with the answer shown, the start is not marked as"
                + " clicked");
            assertEquals(toolMark(panel, to), ToolMark.PICKED, "with the answer shown, the end is not marked as clicked");

            everyStationIs(panel, from, to, "with the answer shown, when the next click starts a new test,");

            assertFalse(fading(panel), "the Test a Path answer fades on a timer (MT-864)");

            press(panel, Tool.TEST);

            assertNull(toolMark(panel, to), "putting Test a Path down left the station marked");
            assertNull(toolMark(panel, from), "putting Test a Path down left the start marked");
        });
    }

    /**
     * Why Not Moving? outlines in orange the squares with a train while it waits, then, with its answer, the train's
     * square in blue and each station in the answer's colors: green where it can go now, purple where only a hand send
     * can (OB-394, FR-221), gray where nothing can right now.
     *
     * Each station's row in the table says what its square is colored; putting the tool down, or asking about a square
     * with no train, takes the marks off (and asking about a square with no train, the lines), and an answer that lands
     * after the tool was put down and armed again, or after a right-click let go of the tool, marks nothing.
     *
     * MUTATION: install no marks in `EditorWhy.paintWhy`, mark the by-hand stations NOT_NOW or none NOT_NOW
     * in `EditorWhy.composeWhy`, leave the marks or `whyAsked` alone in `clearGesture`, leave `whyAsked` alone in
     * `cancelPendingGesture`, or give the no-train answer no marks or no lines, and this fails.
     */
    @Test
    public void testWhyNotMovingMarksTheStationsByItsAnswer() throws Exception
    {
        inTheEditor(panel -> withNoLength(aSquareATrainStandsOn(), standing ->
        {
            press(panel, Tool.WHY);

            assertEquals(toolMark(panel, standing), ToolMark.CLICKABLE, "while Why Not Moving? waits, the square with a"
                + " train is not marked as one to click");

            assertFalse(panel.isOutlined(standing), "while Why Not Moving? waits, the square with a train still has"
                + " the selection's outline");

            click(panel, standing);
            answered(panel);

            assertEquals(toolMark(panel, standing), ToolMark.PICKED, "the train asked about is not marked as the square"
                + " clicked");

            String said = shown(panel);

            assertEquals(markedAs(panel, ToolMark.CAN_GO).size(), placesItCanGo(said), "the stations marked"
                + " green are not the stations the answer says it can go to: " + said);

            assertTrue(markedAs(panel, ToolMark.BY_HAND).size() > 0, "no station only a hand send can reach is"
                + " marked purple: " + said);

            // The other trains standing in the snapshot hold stations it cannot go to right now
            assertTrue(markedAs(panel, ToolMark.NOT_NOW).size() > 0, "no station it cannot go to right now is"
                + " marked gray: " + said);

            rowsSayTheMarks(panel, said);

            press(panel, Tool.WHY);

            assertNull(toolMark(panel, standing), "putting Why Not Moving? down left the train's square marked");

            assertEquals(whyMarks(panel).size(), 0, "putting Why Not Moving? down kept the answer's marks");

            press(panel, Tool.WHY);
            click(panel, standing);
            answered(panel);

            assertTrue(whyMarks(panel).size() > 0, "precondition: asked again, the answer marks nothing");

            final TileKey free = aStationWithNoTrain();

            assertNotNull(free, "precondition: every station square of " + PAGE + " has a train");

            click(panel, free);
            answered(panel);

            assertEquals(whyMarks(panel).size(), 0, "asked about " + free + ", where no train stands, the previous train's"
                + " marks stay: " + shown(panel));

            assertEquals(AutonomyPanel.routesDrawn(panel).size(), 0, "asked about " + free + ", where no train stands, the"
                + " previous train's lines stay");

            // Asked, then the tool put down and armed again before the answer can paint: it lands on the event thread
            Components.run(() ->
            {
                panel.tileClicked(standing, on(standing), false);
                AutonomyPanel.toolButton(panel, Tool.WHY).doClick();
                AutonomyPanel.toolButton(panel, Tool.WHY).doClick();
            });

            answered(panel);

            assertEquals(whyMarks(panel).size(), 0, "an answer asked before the tool was put down and armed again marked the"
                + " stations");

            // And let go by a right-click's menu before the answer can paint
            Components.run(() ->
            {
                panel.tileClicked(standing, on(standing), false);
                AutonomyPanel.letGo(panel);
            });

            answered(panel);

            assertEquals(whyMarks(panel).size(), 0, "an answer asked before a right-click let go of the tool marked the"
                + " stations");
        }));
    }

    /**
     * For every train on the page, Why Not Moving?'s colors and lines agree with the routes the track diagram's own menu
     * offers (`Layout.getPossiblePaths`), worked out here without the answer's reasons (OB-394, FR-221): green where
     * autonomy has a route to a copy, else purple where a hand send has, else gray.  Every green and purple square has
     * a line ending at it, and no square draws one stretch of track twice.  Under a ranked Routing Logic the route is
     * autonomy's pick, the cheapest.
     *
     * MUTATION: mark a station purple without asking whether it could be sent there by hand in
     * `EditorWhy.composeWhy` (`DestinationTable.statusOf`), draw no purple routes there, stop a route one edge short in `EditorWhy.drawRoute`, add
     * every line without asking `alreadyDrawn` in `EditorWhy.addLine`, or take the first clear route in
     * `RouteSearch.rankedFrom`, and this fails.  The shapes the snapshot lacks are claimed by
     * `testAWhySquareTakesAllItsCopiesAndAGreenLineStays`.
     */
    @Test
    public void testWhyNotMovingAgreesWithTheRoutesOffered() throws Exception
    {
        inTheEditor(panel ->
        {
            Layout layout = model.getAutoLayout();

            int trains = 0;
            int purple = 0;
            int gray = 0;

            press(panel, Tool.WHY);

            for (Point at : layout.getPoints())
            {
                final Locomotive train = at.getCurrentLocomotive();
                final TileKey standing = session.getStationIndex().squareOf(at.getName());

                if (train == null || standing == null || !PAGE.equals(standing.getPage())) continue;

                trains++;

                // The routes the menu offers, and the ones autonomy would take, from Layout's route list alone
                Map<String, List<Edge>> byHand = firstRoutes(layout, train, false);
                Map<String, List<Edge>> byAutonomy = firstRoutes(layout, train, true);
                Map<TileKey, ToolMark> expected = colors(layout, at, byAutonomy.keySet(), byHand.keySet());

                click(panel, standing);
                answered(panel);

                String when = train.getName() + " at " + at.getName();

                Map<TileKey, ToolMark> marks = whyMarks(panel);
                Map<TileKey, List<TileAnnotation.Trace>> lines = AutonomyPanel.routesDrawn(panel);

                for (Map.Entry<TileKey, ToolMark> e : expected.entrySet())
                {
                    TileKey square = e.getKey();

                    assertEquals(marks.get(square), e.getValue(), when + ", " + named(square)
                        + " is not colored as the routes offered say");

                    if (e.getValue() == ToolMark.BY_HAND) purple++;

                    if (e.getValue() == ToolMark.NOT_NOW)
                    {
                        gray++;
                        continue;
                    }

                    assertTrue(lines.containsKey(square), when + ", no line reaches " + named(square));

                    if (e.getValue() == ToolMark.CAN_GO) assertTrue(hasAutonomysLine(lines.get(square)), when + ", "
                        + named(square) + " is reached only by a hand send's line: " + lines.get(square));
                }

                for (Map.Entry<TileKey, ToolMark> e : expected.entrySet())
                {
                    if (e.getValue() != ToolMark.NOT_NOW) assertTheLineFollowsARoute(e.getKey(),
                        e.getValue() == ToolMark.CAN_GO ? byAutonomy : byHand, lines, when);
                }

                for (Map.Entry<TileKey, List<TileAnnotation.Trace>> square : lines.entrySet())
                {
                    assertNoStretchTwice(square.getValue(), when + ", " + named(square.getKey())
                        + " draws one stretch twice: ");
                }
            }

            assertTrue(trains > 0, "precondition: no train stands on " + PAGE);
            assertTrue(purple > 0, "precondition: no train has a station only a person could send it to");
            assertTrue(gray > 0, "precondition: no train has a station it cannot go to");

            assertTheRankedRouteIsDrawn(layout);
        });
    }

    /**
     * The first route the right-click menu offers this train to each station, by its name; or, with `byAutonomy`, the
     * first of them autonomy would take.
     */
    private static Map<String, List<Edge>> firstRoutes(Layout layout, Locomotive train, boolean byAutonomy)
    {
        Set<String> barred = layout.destinationsBarredFromAutonomy(train);
        Map<String, List<Edge>> first = new HashMap<>();

        for (List<Edge> route : layout.getPossiblePaths(train, false))
        {
            Point end = end(route);

            if (!layout.isOfferableToOperator(end, train)) continue;
            if (byAutonomy && (barred.contains(end.getName()) || reverses(layout, route))) continue;

            first.putIfAbsent(end.getName(), route);
        }

        return first;
    }

    /** The color each other station's square should have, from all of its copies: green over purple over gray. */
    private static Map<TileKey, ToolMark> colors(Layout layout, Point at, Set<String> byAutonomy, Set<String> byHand)
    {
        TileKey standing = session.getStationIndex().squareOf(at.getName());

        Map<TileKey, ToolMark> out = new HashMap<>();

        for (Point end : layout.getPoints())
        {
            TileKey square = session.getStationIndex().squareOf(end.getName());

            if (square == null || square.equals(standing) || !end.isDestination()) continue;

            if (at.getBlock() != null && at.getBlock().equals(end.getBlock())) continue;

            ToolMark was = out.get(square);

            if (was == ToolMark.CAN_GO || byAutonomy.contains(end.getName())) out.put(square, ToolMark.CAN_GO);
            else if (was == ToolMark.BY_HAND || byHand.contains(end.getName())) out.put(square, ToolMark.BY_HAND);
            else out.put(square, ToolMark.NOT_NOW);
        }

        return out;
    }

    /** The lines pass every station on the first of these routes to one of the square's copies. */
    private static void assertTheLineFollowsARoute(TileKey square, Map<String, List<Edge>> first,
        Map<TileKey, List<TileAnnotation.Trace>> lines, String when)
    {
        boolean followed = false;
        String missed = "";

        for (String copy : session.getStationIndex().pointNamesAt(square))
        {
            if (!first.containsKey(copy)) continue;

            String gap = null;

            for (Edge edge : first.get(copy))
            {
                TileKey via = session.getStationIndex().squareOf(edge.getEnd().getName());

                if (via != null && PAGE.equals(via.getPage()) && !lines.containsKey(via)) gap = named(via);
            }

            if (gap == null) followed = true;
            else missed += " " + copy + " misses " + gap + ";";
        }

        assertTrue(followed, when + ", the line to " + named(square) + " follows no route offered to it:" + missed);
    }

    /** Under a ranked Routing Logic the route drawn is the one autonomy would run: fewest stations on the way. */
    private static void assertTheRankedRouteIsDrawn(Layout layout)
    {
        Layout.PathPreference preferenceWas = layout.getPathPreference();
        int ranked = 0;

        try
        {
            layout.setPathPreference(Layout.PathPreference.FEWEST_STATIONS);

            for (Point at : layout.getPoints())
            {
                final Locomotive train = at.getCurrentLocomotive();

                if (train == null) continue;

                Set<String> barred = layout.destinationsBarredFromAutonomy(train);
                Map<String, Integer> fewest = new HashMap<>();
                Map<String, Integer> most = new HashMap<>();

                for (List<Edge> route : layout.getPossiblePaths(train, false))
                {
                    Point end = end(route);

                    if (barred.contains(end.getName()) || !layout.isOfferableToOperator(end, train)
                        || reverses(layout, route) || !layout.isPathClear(route, train, false)) continue;

                    fewest.merge(end.getName(), stationsOn(route), Math::min);
                    most.merge(end.getName(), stationsOn(route), Math::max);
                }

                Map<String, List<Edge>> drawnBy = layout.explainDestinationsGrouped(train).getRoutes();

                for (Map.Entry<String, Integer> end : fewest.entrySet())
                {
                    List<Edge> route = drawnBy.get(end.getKey());

                    assertTrue(route != null, train.getName() + " at " + at.getName() + " has no route to "
                        + end.getKey() + ", which autonomy could choose");
                    assertEquals(stationsOn(route), (int) end.getValue(), train.getName() + " at " + at.getName()
                        + ": the route to " + end.getKey() + " is not the one with the fewest stations on the way");

                    if (!most.get(end.getKey()).equals(end.getValue())) ranked++;
                }
            }
        }
        finally
        {
            layout.setPathPreference(preferenceWas);
        }

        assertTrue(ranked > 0, "precondition: no station has two clear routes with different stations on the way");
    }

    private static Point end(List<Edge> route)
    {
        return route.get(route.size() - 1).getEnd();
    }

    /** Whether a train would turn round on this route, which autonomy never does. */
    private static boolean reverses(Layout layout, List<Edge> route)
    {
        return Reflect.<Boolean>call(RouteSearch.class, layout.routes(), "reversesAlongTheWay", route);
    }

    /** Whether one of these lines is autonomy's own, not a hand send's. */
    private static boolean hasAutonomysLine(List<TileAnnotation.Trace> lines)
    {
        return lines.stream().anyMatch(line -> !line.isManualOnly());
    }

    /** No stretch of track twice in one square: the same two sides once, and no end of a line where another runs on. */
    private static void assertNoStretchTwice(List<TileAnnotation.Trace> here, String failure)
    {
        for (int i = 0; i < here.size(); i++)
        {
            for (int j = i + 1; j < here.size(); j++) assertFalse(sameStretch(here.get(i), here.get(j)), failure + here);
        }
    }

    /**
     * The shapes the snapshot does not hold, built here (OB-394): a square one of whose copies a hand send reaches and
     * another nothing reaches is purple, in either order, as is one with a copy autonomy could choose but not now
     * (FR-221); a purple route through a green station keeps that station's own line, adding only its other half.
     *
     * MUTATION: let a later copy replace an earlier one in `EditorWhy.settle`, or let a purple line replace any stub in
     * `EditorWhy.addLine`, and this fails.
     */
    @Test
    public void testAWhySquareTakesAllItsCopiesAndAGreenLineStays() throws Exception
    {
        Status[][] copies = {{Status.BY_HAND, Status.NOT_NOW}, {Status.NOT_NOW, Status.BY_HAND}};

        for (Status[] order : copies)
        {
            assertEquals(settled(order), Status.BY_HAND, "a square a hand send reaches by one copy, "
                + Arrays.toString(order) + ", is not purple");
        }

        // The green station's own line ends here from the west; a purple route runs on through to the east
        List<TileAnnotation.Trace> here = new ArrayList<>();

        inTheAnswer("addLine", here, new TileAnnotation.Trace(TilePorts.Side.W, null, true, false));
        inTheAnswer("addLine", here, new TileAnnotation.Trace(TilePorts.Side.W, TilePorts.Side.E, true, true));

        assertTrue(hasAutonomysLine(here), "a purple route through a green station took over its line: " + here);
        assertEquals(here.size(), 2, "the purple route did not add its half beyond the station: " + here);

        assertNoStretchTwice(here, "one stretch is drawn twice: ");
    }

    /** What a square answers whose copies are found in this order. */
    private static Status settled(Status... copies)
    {
        TileKey square = new TileKey(PAGE, 1, 1);

        Map<TileKey, Status> answers = new HashMap<>();

        for (Status copy : copies) inTheAnswer("settle", answers, square, copy);

        return answers.get(square);
    }

    /** Calls the rule of this name that puts Why Not Moving?'s answer together (`EditorWhy`). */
    private static void inTheAnswer(String rule, Object... with)
    {
        try
        {
            Reflect.call(Class.forName("org.traincontrol.gui.autonomyeditor.EditorWhy"), null, rule, with);
        }
        catch (ClassNotFoundException moved)
        {
            throw new AssertionError(moved);
        }
    }

    /** The stations a route passes on its way, not counting where it ends. */
    private static int stationsOn(List<Edge> route)
    {
        int stations = 0;

        for (int i = 0; i < route.size() - 1; i++)
        {
            if (route.get(i).getEnd().isDestination()) stations++;
        }

        return stations;
    }

    /** Whether two lines in one square draw the same track: the same sides either way round, or one ends on it. */
    private static boolean sameStretch(TileAnnotation.Trace a, TileAnnotation.Trace b)
    {
        if ((a.getFrom() == b.getFrom() && a.getTo() == b.getTo())
            || (a.getFrom() == b.getTo() && a.getTo() == b.getFrom()))
        {
            return true;
        }

        boolean aEnds = a.getFrom() == null || a.getTo() == null;
        boolean bEnds = b.getFrom() == null || b.getTo() == null;

        if (aEnds == bEnds) return false;

        TileAnnotation.Trace stub = aEnds ? a : b;
        TileAnnotation.Trace through = aEnds ? b : a;

        TilePorts.Side side = stub.getFrom() != null ? stub.getFrom() : stub.getTo();

        return side == through.getFrom() || side == through.getTo();
    }

    /** Every station on the page marked CLICKABLE but the ones picked, and nothing else marked. */
    private static void everyStationIs(AutonomyEditorPanel panel, TileKey picked, TileKey alsoPicked, String when)
        throws Exception
    {
        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            if (!PAGE.equals(tile.getPage()) || tile.equals(picked) || tile.equals(alsoPicked)) continue;

            assertEquals(toolMark(panel, tile), session.getStore().isStation(tile) ? ToolMark.CLICKABLE : null,
                when + ", " + named(tile) + " is marked wrongly");
        }
    }

    /**
     * A square takes the best of its copies' answers whatever their order: can go over by hand over not now (FR-159,
     * FR-221), as the table files a station.
     *
     * MUTATION: let a later answer replace an earlier one in `EditorWhy.settle`, or put BY_HAND after NOT_NOW in
     * `Status`, and this fails.
     */
    @Test
    public void testASquareTakesTheBestOfItsCopies() throws Exception
    {
        assertBest(Status.CAN_GO, Status.BY_HAND, Status.CAN_GO, Status.NOT_NOW);
        assertBest(Status.CAN_GO, Status.CAN_GO, Status.NOT_NOW, Status.BY_HAND);
        assertBest(Status.BY_HAND, Status.NOT_NOW, Status.BY_HAND);
    }

    private static void assertBest(Status best, Status... copies)
    {
        assertEquals(settled(copies), best, "copies answering " + Arrays.toString(copies) + " leave the square answering "
            + settled(copies));
    }

    /**
     * Each station of the page the answer marks has its row in the answer's table saying the same, the best of the
     * squares sharing its name: the colors named are the colors drawn.
     */
    private static void rowsSayTheMarks(AutonomyEditorPanel panel, String answer) throws Exception
    {
        Map<String, String> rows = new HashMap<>();

        for (String[] row : DestinationRows.of(answer)) rows.put(row[0], row[1]);

        assertFalse(rows.isEmpty(), "the answer has no table of destinations: " + answer);

        // Best first, as the table files a station
        String[][] words = {{"CAN_GO", "autolayout.ui.whyCanGoNow"}, {"BY_HAND", "autolayout.ui.whyByHandOnly"},
            {"NOT_NOW", "autolayout.ui.whyNotRightNow"}};

        Map<String, String> best = new HashMap<>();

        for (String[] word : words)
        {
            for (TileKey square : markedAs(panel, ToolMark.valueOf(word[0])))
            {
                if (PAGE.equals(square.getPage())) best.putIfAbsent(named(square), word[1]);
            }
        }

        for (Map.Entry<String, String> station : best.entrySet())
        {
            assertEquals(rows.get(station.getKey()), I18n.t(station.getValue()), station.getKey()
                + " is not shown in the table as it is colored: " + answer);
        }
    }

    /** The squares the answer marks this way, on any page. */
    private static List<TileKey> markedAs(AutonomyEditorPanel panel, ToolMark which)
    {
        List<TileKey> out = new ArrayList<>();

        whyMarks(panel).forEach((square, mark) ->
        {
            if (mark == which) out.add(square);
        });

        return out;
    }

    /** A station square of the page with no train on it, or null. */
    private static TileKey aStationWithNoTrain()
    {
        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            if (PAGE.equals(tile.getPage()) && session.getStore().isStation(tile)
                && session.trains().getLocomotiveNameAt(tile) == null) return tile;
        }

        return null;
    }

    /**
     * Why Not Moving? answers for autonomy and a hand send at once, in a table (FR-221; Adam: "the output should
     * include a table of destinations, rather than just text"): a station autonomy leaves alone that a person may send
     * the train to is "By hand only" with autonomy's reason, and one it can go to now has no reason.  The answer stays
     * until the next notice, never fading on a timer (MT-864), and closes when the user goes back to editing: the tool's
     * button pressed again, or Escape.
     *
     * MUTATION: in `AutonomyEditorPanel.backToEditing`, always say the editing hint, and the answer is replaced but the
     * strip stays up.  In `DestinationTable.reasonOf`, give a by-hand station the hand send's reason, and this fails.
     */
    @Test
    public void testWhyNotMovingShowsBothTiersInATable() throws Exception
    {
        inTheEditor(panel -> withNoLength(aSquareATrainStandsOn(), standing ->
        {
            press(panel, Tool.WHY);
            click(panel, standing);
            answered(panel);

            String said = shown(panel);

            assertFalse(fading(panel), "the Why answer fades on a timer (MT-864): " + said);

            for (String heading : new String[] {"autolayout.ui.whyColumnStation", "autolayout.ui.whyColumnStatus",
                "autolayout.ui.whyColumnReason"})
            {
                assertTrue(said.contains(">" + I18n.t(heading) + "</th>"),
                    "the answer's table has no " + heading + " column: " + said);
            }

            String notChosen = I18n.t("autolayout.why.notAutoDestination");
            String byHand = I18n.t("autolayout.ui.whyByHandOnly");
            String canGo = I18n.t("autolayout.ui.whyCanGoNow");

            int leftAlone = 0;

            for (String[] row : DestinationRows.of(said))
            {
                if (row[1].equals(canGo)) assertEquals(row[2], "", row[0] + " can go now and is given a reason: " + said);

                if (row[1].equals(byHand))
                {
                    assertFalse(row[2].isEmpty(), row[0] + " is by hand only and does not say why autonomy will not: "
                        + said);

                    if (row[2].equals(notChosen)) leftAlone++;
                }
            }

            assertTrue(leftAlone > 0, "no station autonomy leaves alone is shown as one a person may send the train to,"
                + " with autonomy's reason: " + said);

            // BACK TO EDITING CLOSES THE ANSWER: the tool's button pressed again, or Escape putting the tools down.
            final Component strip = panel.notice();

            assertTrue(Components.onTheEventThread(strip::isVisible), "precondition: the strip is not showing the answer");

            press(panel, Tool.WHY);

            assertFalse(Components.onTheEventThread(strip::isVisible),
                "Why Not Moving? pressed again leaves its answer on the strip: " + shown(panel));

            press(panel, Tool.WHY);
            click(panel, standing);
            answered(panel);

            assertTrue(Components.onTheEventThread(strip::isVisible), "precondition: the second answer is not on the strip");

            Components.run(panel::putToolsDown);

            assertFalse(Components.onTheEventThread(strip::isVisible),
                "Escape putting the tools down leaves the answer on the strip: " + shown(panel));
        }));
    }

    /** What a claim does with the autonomy editor's panel, or with the square of a train. */
    private interface With<T>
    {
        void run(T it) throws Exception;
    }

    /** A claim on the autonomy editor of the main page, opened for it and closed after it. */
    private static void inTheEditor(With<AutonomyEditorPanel> claim) throws Exception
    {
        final LayoutEditor built = frozen.render(frozen.pageOrFail(PAGE), true);

        try
        {
            Components.drain(8);

            claim.run(AutonomyEditorPanel.of(built));
        }
        finally
        {
            FrozenEditor.dispose(built);
        }
    }

    /**
     * A claim about the train on this square, which has no length meanwhile: the frozen railway's lengths are read from
     * the locomotive database on this machine, and a long train fits nowhere ("0 against 0").
     */
    private static void withNoLength(TileKey standing, With<TileKey> claim) throws Exception
    {
        assertNotNull(standing, "precondition: no train stands on a station square of " + PAGE);

        final Locomotive train = trainOn(standing);
        final Integer lengthWas = train.getTrainLength();

        train.setTrainLength(0);

        try
        {
            claim.run(standing);
        }
        finally
        {
            train.setTrainLength(lengthWas == null ? 0 : lengthWas);
        }
    }

    /** Arms this tool, or puts it down again, with its button as a person does. */
    private static void press(AutonomyEditorPanel panel, Tool tool) throws Exception
    {
        Components.run(AutonomyPanel.toolButton(panel, tool)::doClick);
        Components.drain(8);
    }

    /** Clicks a square of the page through the door its grid uses. */
    private static void click(AutonomyEditorPanel panel, TileKey square) throws Exception
    {
        Components.run(() -> panel.tileClicked(square, on(square), false));
        Components.drain(8);
    }

    /** What the page has on this square. */
    private static LayoutDiagramComponent on(TileKey square)
    {
        return model.getLayout(PAGE).getComponent(square.getX(), square.getY());
    }

    /** Whether the strip's message is timed to fade. */
    private static boolean fading(AutonomyEditorPanel panel)
    {
        return AutonomyPanel.stripClock(panel).isRunning();
    }

    /** A station square on the page a train is standing on, as the railway sees it. */
    private static TileKey aSquareATrainStandsOn()
    {
        Layout layout = model.getAutoLayout();

        if (layout == null) return null;

        StationIndex index = session.getStationIndex();

        for (Point point : layout.getPoints())
        {
            if (point.getCurrentLocomotive() == null) continue;

            TileKey square = index.squareOf(point.getName());

            if (square != null && PAGE.equals(square.getPage())) return square;
        }

        return null;
    }

    /** The train the railway has standing on this square, or null. */
    private static Locomotive trainOn(TileKey square)
    {
        Layout layout = model.getAutoLayout();

        if (layout == null) return null;

        for (Point point : layout.getPoints())
        {
            if (point.getCurrentLocomotive() != null && square.equals(session.getStationIndex().squareOf(point.getName())))
            {
                return point.getCurrentLocomotive();
            }
        }

        return null;
    }

    /** Waits for the worker to finish the answer, then for the event thread to paint it. */
    private static void answered(AutonomyEditorPanel panel) throws Exception
    {
        assertTrue(AutonomyPanel.awaitWhy(panel, 120000), "the Why answer was not worked out within two minutes");

        Components.drain(8);
    }

    /** The count in "can go to N stations now", or 0 where the answer says it can go nowhere. */
    private static int placesItCanGo(String shown)
    {
        String pattern = I18n.t("autosetup.ui.whyCanGo");
        String before = pattern.substring(pattern.indexOf("{0}") + 3, pattern.indexOf("{1}"));

        Matcher count = Pattern.compile(Pattern.quote(before) + "(\\d+)")
            .matcher(shown);

        return count.find() ? Integer.parseInt(count.group(1)) : 0;
    }

    /** What the editor shows the operator: its message line and the strip across the top, together. */
    private static String shown(AutonomyEditorPanel panel)
    {
        return AutonomyPanel.hintMarkup(panel) + " | " + AutonomyPanel.strip(panel);
    }

    /** A square as the editor names it, as it stands in its messages. */
    private static String named(TileKey tile)
    {
        return escaped(session.stations().describeTile(tile));
    }

    private static String escaped(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;");
    }

    /** Two stations on the page, joined both ways by autonomy's route, the second one autonomy may choose today. */
    private static TileKey[] aConnectedPairOfStations()
    {
        List<TileKey> stations = new ArrayList<>();

        for (TileKey tile : session.getReducer().getPoints().keySet())
        {
            if (PAGE.equals(tile.getPage()) && session.getStore().isStation(tile)
                && !session.stations().manualOnlyStations().contains(tile))
            {
                stations.add(tile);
            }
        }

        for (TileKey a : stations)
        {
            for (TileKey b : stations)
            {
                if (a.equals(b)) continue;

                if (session.testPathForAutonomy(a, b) != null && session.testPathForAutonomy(b, a) != null)
                {
                    return new TileKey[] { a, b };
                }
            }
        }

        return null;
    }
}
