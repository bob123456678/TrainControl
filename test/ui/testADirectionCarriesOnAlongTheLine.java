package ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Diagrams;
import support.MenuPage;

/**
 * A run's direction set so trains may go a way they could not carries on along the line (MT-1068, Adam: "if it's
 * through of a non-splitting switch, flip that as well.  make sure all affected tiles are highlighted.  and when locking
 * down again, it needs only be the adjacent tile."): past plain sensors, through switches entered by a branch and
 * through track that already lets trains go that way, to a station or a split.  Only Station Settings' picture offers
 * it (D194), claimed in `testStationSettingsWindow`, which has the main window the picture draws from.
 *
 * Each claim draws a line of its own along row 1 of a page: S a station, P a plain sensor, - a straight, &gt; or &lt; a
 * switch whose toe points east or west.  A claim's line starts with every run one way west.
 *
 * @author Adam
 */
public class testADirectionCarriesOnAlongTheLine
{
    /**
     * Reversed east, the run beside the station carries on past the plain sensor to the next station, and no further.
     *
     * MUTATION: have `SetupDirections.carryOn` pass a station as it passes a plain sensor, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAReversalCarriesOnPastAPlainSensorAndStopsAtAStation() throws Exception
    {
        try (MenuPage page = line("tc-along-sensor", "S--P--S--P"))
        {
            AutonomySession session = page.session;

            assertEquals(session.directions().alongTheLine(at(2), roadOf(session, 2), toward(session, 2, Side.E)).keySet(),
                squares(5, 6), "the reversal does not carry on over the next run alone");

            assertEquals(east(session, 2), "2:E 3:E 5:E 6:E 8:W 9:W", "the line past the plain sensor was not"
                + " reversed, or the reversal went on past the station");
        }
    }

    /**
     * A station on a double curve, come to by its curve without the contact, is passed as a plain sensor is (OB-609):
     * that curve is no part of the station, so the reversal carries on round it to the next station.
     *
     * MUTATION: have `SetupDirections.carryOn` stop at a double-curve station by either curve, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAReversalCarriesOnRoundADoubleCurveStationsOtherCurve() throws Exception
    {
        LayoutDiagram drawn = new LayoutDiagram("main", 7, 3, null, null);

        Diagrams.feedback(drawn, 1, 1, 61, 61);
        Diagrams.straight(drawn, 2, 1);
        Diagrams.put(drawn, componentType.FEEDBACK_DOUBLE_CURVE, 3, 1, 0, 63, 63);
        Diagrams.put(drawn, componentType.CURVE, 3, 0, 0, 0, 0);
        Diagrams.straight(drawn, 4, 0);
        Diagrams.feedback(drawn, 5, 0, 65, 65);
        drawn.setPageId("1");

        try (MenuPage page = new MenuPage("tc-along-double-curve", drawn))
        {
            AutonomySession session = page.session;

            session.initialize("OB-609");

            for (TileKey station : Arrays.asList(at(1), at(3), new TileKey("main", 5, 0))) session.stations().setStation(station, true);

            // Every run one way toward the double curve: west on row 1, south into it on row 0
            for (TileKey leader : new ArrayList<>(session.directions().runs().keySet()))
            {
                Side to = session.directions().getRoutes(leader).get(roadOf(session, leader)).touches(Side.W) ? Side.W : Side.S;

                session.directions().setRunDirection(leader, roadOf(session, leader), toward(session, leader, to));
            }

            assertEquals(session.directions().alongTheLine(at(2), roadOf(session, 2), toward(session, 2, Side.E)).keySet(),
                new LinkedHashSet<>(Arrays.asList(new TileKey("main", 3, 0), new TileKey("main", 4, 0))), "the reversal"
                + " stops at the double curve's station, though it came by the curve without the contact");
        }
    }

    /**
     * Through a switch entered by a branch the walk sets the road it takes and goes on; at a switch entered by its toe,
     * where the line splits, it stops.
     *
     * MUTATION: have `carryOn` go straight on through a switch entered by its toe, and the split is passed and this
     * fails; drop the switch from `carryOn`, and the switch entered by a branch stops the walk and this fails.
     */
    @Test(timeOut = 60000)
    public void testItGoesThroughASwitchEnteredByABranchAndStopsWhereTheLineSplits() throws Exception
    {
        try (MenuPage page = line("tc-along-trailing", "S-P->-S"))
        {
            AutonomySession session = page.session;

            assertFalse(ways(session).contains("5:E"), "precondition: the switch already lets trains east");

            assertEquals(east(session, 2), "2:E 4:E 5:E 6:E", "the line was not carried through the switch entered by"
                + " a branch");
        }

        try (MenuPage page = line("tc-along-facing", "S-P-<-S"))
        {
            AutonomySession session = page.session;

            // Its straight road one way toward its toe, so only the split stops the walk
            session.directions().getRoutes(at(5)).forEach((id, road) ->
            {
                if (road.touches(Side.E)) session.directions().setDirection(at(5), id, road.getA() == Side.W ? Direction.TOWARD_A
                    : Direction.TOWARD_B);
            });

            assertEquals(ways(session), "2:W 4:W 5:W 6:W", "precondition: the line does not start one way west");

            assertEquals(east(session, 2), "2:E 4:E 5:W 6:W", "the walk did not stop at the switch where the line"
                + " splits");
        }
    }

    /**
     * The walk goes on through a run that already lets trains go the new way, leaving it as it is, and on a loop it
     * stops before a square it has been on, having set the rest of the loop once.
     *
     * MUTATION: have `carryOn` stop at a run that lets the way, and the first half fails; drop the `seen` test from its
     * loop, and the second never ends.
     */
    @Test(timeOut = 60000)
    public void testItGoesOnThroughARunThatAlreadyAllowsTheWayAndStopsOnALoop() throws Exception
    {
        try (MenuPage page = line("tc-along-open", "S-P-P-S"))
        {
            AutonomySession session = page.session;

            session.directions().setRunDirection(at(4), roadOf(session, 4), Direction.BOTH);

            assertEquals(east(session, 2), "2:E 4:EW 6:E", "the walk did not go on past a run that already lets trains"
                + " east, or changed it");
        }

        try (MenuPage page = new MenuPage("tc-along-loop", aLoop()))
        {
            AutonomySession session = page.session;

            session.initialize("MT-1068");

            // Both sides of the loop run clockwise: east along the top, west along the bottom
            TileKey top = new TileKey("main", 3, 1);
            TileKey bottom = new TileKey("main", 1, 3);

            session.directions().setRunDirection(top, roadOf(session, top), toward(session, top, Side.S));
            session.directions().setRunDirection(bottom, roadOf(session, bottom), toward(session, bottom, Side.N));

            assertEquals(session.directions().alongTheLine(top, roadOf(session, top), toward(session, top, Side.W)).keySet(),
                new LinkedHashSet<>(session.getGraph().runOf(bottom).getTiles()), "the other side of the loop is not"
                + " what the reversal carries on to");
        }
    }

    /**
     * A setting that only takes ways away, both ways to one way or anything to closed, carries on to nothing, though
     * the run past it points the other way.
     *
     * MUTATION: have `SetupDirections.alongTheLine` carry every way the new setting allows, not only those the old did not,
     * and this fails.
     */
    @Test(timeOut = 60000)
    public void testLockingDownCarriesOnToNothing() throws Exception
    {
        try (MenuPage page = line("tc-along-lock", "S--P--S"))
        {
            AutonomySession session = page.session;
            session.directions().setRunDirection(at(5), roadOf(session, 5), toward(session, 5, Side.E));
            session.directions().setRunDirection(at(2), roadOf(session, 2), Direction.BOTH);

            Map<TileKey, Map<RouteId, Direction>> oneWay = session.directions().alongTheLine(at(2), roadOf(session, 2),
                toward(session, 2, Side.W));
            Map<TileKey, Map<RouteId, Direction>> closed = session.directions().alongTheLine(at(2), roadOf(session, 2),
                Direction.NONE);

            assertTrue(oneWay.isEmpty(), "both ways to one way carries on to " + oneWay);
            assertTrue(closed.isEmpty(), "closing carries on to " + closed);
        }
    }

    /**
     * On the diagram a click or a menu pick changes its own run alone, with no notice, where the picture would offer to
     * carry on (D194 B; OB-361's click is pinned in `testTheSampleLayoutSaysOnlyWhatTrainsCanDo`).
     *
     * MUTATION: have `AutonomyEditorPanel.directionItem` call `setRunDirection` with `offer` true, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheDiagramsClickAndMenuChangeTheirRunAlone() throws Exception
    {
        try (MenuPage page = line("tc-along-doors", "S--P--S--P"))
        {
            AutonomySession session = page.session;
            AutonomyEditorPanel panel = panelOn(session);

            List<String> asked = menuPick(panel, 2, I18n.f("autosetup.ui.menuRouteToward", "E"), null).asked();

            assertEquals(ways(session), "2:E 3:E 5:W 6:W 8:W 9:W", "the menu changed more than its run");

            // From closed a click opens both ways
            session.directions().setRunDirection(at(2), roadOf(session, 2), Direction.NONE);

            try (Answering clicked = answering(null, null))
            {
                Components.onTheEventThread(() -> { panel.tileClicked(at(2), null, false); return null; });
                asked.addAll(clicked.asked());
            }

            assertEquals(ways(session), "2:EW 3:EW 5:W 6:W 8:W 9:W", "the click changed more than its run");
            assertTrue(asked.isEmpty(), "a door on the diagram asked: " + asked);
        }
    }

    /**
     * Through a switch entered by a branch that already lets trains go the new way, the walk goes on to the run beyond
     * it and leaves the switch as it is (the validator's probe of FR-244).
     *
     * MUTATION: have `carryOn` stop at a switch that lets the way, and the run beyond it stays one way west and this
     * fails.
     */
    @Test(timeOut = 60000)
    public void testItGoesOnThroughAJoiningSwitchThatAlreadyAllowsTheWay() throws Exception
    {
        try (MenuPage page = line("tc-along-open-switch", "S-<-P--S"))
        {
            AutonomySession session = page.session;

            assertEquals(ways(session), "2:W 3:E 4:W 6:W 7:W", "precondition: the switch does not let trains east"
                + " alone, or the runs are not one way west");

            assertEquals(east(session, 6), "2:E 3:E 4:E 6:E 7:E", "the run beyond the switch that already lets trains"
                + " east was not carried, or the switch was changed");
        }
    }

    // ------------------------------------------------------------------------------------------------------- the rigs

    /** A session over one page with `squares` along row 1 from x = 1, stations made, every run one way west. */
    private static MenuPage line(String tag, String squares) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", squares.length() + 2, 3, null, null);

        for (int i = 0; i < squares.length(); i++)
        {
            char square = squares.charAt(i);
            int x = i + 1;

            if (square == 'S' || square == 'P') Diagrams.feedback(page, x, 1, 60 + x, 60 + x);
            else if (square == '-') Diagrams.straight(page, x, 1);
            else Diagrams.put(page, componentType.SWITCH_LEFT, x, 1, toeAt(square == '>' ? Side.E : Side.W), 7, 7);
        }

        page.setPageId("1");
        Diagrams.wireAccessories(Arrays.asList(page));

        MenuPage made = new MenuPage(tag, page);
        AutonomySession session = made.session;

        session.initialize("MT-1068");

        for (int i = 0; i < squares.length(); i++)
        {
            if (squares.charAt(i) == 'S') session.stations().setStation(at(i + 1), true);
        }

        for (TileKey leader : new ArrayList<>(session.directions().runs().keySet()))
        {
            session.directions().setRunDirection(leader, roadOf(session, leader), toward(session, leader, Side.W));
        }

        return made;
    }

    /** Points the run at `x` east, carrying on along the line: which ways row 1 then lets, as `ways` says. */
    private static String east(AutonomySession session, int x)
    {
        session.directions().setRunDirection(at(x), roadOf(session, x), toward(session, x, Side.E), true);
        return ways(session);
    }

    /** The orientation of a switch along row 1 whose toe is on this side. */
    private static int toeAt(Side toe)
    {
        for (int orientation = 0; orientation < 4; orientation++)
        {
            if (TilePorts.deriveToe(componentType.SWITCH_LEFT, orientation) == toe) return orientation;
        }

        throw new AssertionError("no switch has its toe at " + toe);
    }

    /** A ring of track with a plain sensor in the middle of its top and its bottom, and no station. */
    private static LayoutDiagram aLoop() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 5, 5, null, null);

        Diagrams.feedback(page, 2, 1, 61, 61);
        Diagrams.feedback(page, 2, 3, 62, 62);

        // The corners, clockwise from the top left: x, y, orientation
        for (int[] corner : new int[][] {{1, 1, 0}, {3, 1, 3}, {3, 3, 2}, {1, 3, 1}})
        {
            Diagrams.put(page, componentType.CURVE, corner[0], corner[1], corner[2], 0, 0);
        }

        Diagrams.straight(page, 3, 2, 1);
        Diagrams.straight(page, 1, 2, 1);

        page.setPageId("1");

        return page;
    }

    private static AutonomyEditorPanel panelOn(AutonomySession session)
    {
        return Components.onTheEventThread(() ->
        {
            AutonomyEditorPanel panel = new AutonomyEditorPanel(session, "main", () -> { });

            panel.refresh();

            return panel;
        });
    }

    /** Picks an item of a square's right-click menu, answering any notice with `button` (null: none expected). */
    private static Answering menuPick(AutonomyEditorPanel panel, int x, String item,
        java.util.function.Consumer<javax.swing.JDialog> look, String... button) throws Exception
    {
        Answering answering = answering(look, button.length == 0 ? null : button[0]);

        try
        {
            Components.onTheEventThread(() ->
            {
                javax.swing.AbstractButton found = Components.withText(panel.buildTileMenu(at(x), null), item);

                assertNotNull(found, "the menu of " + at(x) + " has no " + item);

                found.doClick();

                return null;
            });
        }
        finally
        {
            answering.close();
        }

        return answering;
    }

    private static Answering answering(java.util.function.Consumer<javax.swing.JDialog> look, String button)
    {
        Answering answering = Answering.start(message -> Answering.press(button == null
            ? String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]) : button));

        return look == null ? answering : answering.looking(look);
    }

    // ------------------------------------------------------------------------------------------------------ the reads

    private static TileKey at(int x)
    {
        return new TileKey("main", x, 1);
    }

    private static Set<TileKey> squares(int... xs)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (int x : xs) out.add(at(x));

        return out;
    }

    private static RouteId roadOf(AutonomySession session, int x)
    {
        return roadOf(session, at(x));
    }

    /** A plain square's one road. */
    private static RouteId roadOf(AutonomySession session, TileKey square)
    {
        return session.directions().getRoutes(square).keySet().iterator().next();
    }

    /** A plain square's direction one way out by `side`. */
    private static Direction toward(AutonomySession session, int x, Side side)
    {
        return toward(session, at(x), side);
    }

    private static Direction toward(AutonomySession session, TileKey square, Side side)
    {
        Route road = session.directions().getRoutes(square).get(roadOf(session, square));

        assertTrue(road.touches(side), "precondition: " + square + " has no track to the " + side);

        return road.getA() == side ? Direction.TOWARD_A : Direction.TOWARD_B;
    }

    /**
     * Which ways trains may cross each square of row 1 that is no sensor, by x: "E" east, "W" west, "EW" both, "" none.
     */
    private static String ways(AutonomySession session)
    {
        return Components.onTheEventThread(() ->
        {
            TileGraph graph = session.getGraph();
            Map<Integer, String> out = new TreeMap<>();

            for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> each : graph.getTiles().entrySet())
            {
                TileKey square = each.getKey();

                if (square.getY() != 1 || each.getValue().isFeedback()) continue;

                out.put(square.getX(), (leaves(graph, square, Side.W, Side.E) ? "E" : "")
                    + (leaves(graph, square, Side.E, Side.W) ? "W" : ""));
            }

            List<String> words = new ArrayList<>();

            out.forEach((x, way) -> words.add(x + ":" + way));

            return String.join(" ", words);
        });
    }

    private static boolean leaves(TileGraph graph, TileKey square, Side in, Side out)
    {
        return graph.exits(square, in).stream().anyMatch(exit -> exit.getSide() == out);
    }
}
