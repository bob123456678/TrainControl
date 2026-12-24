package core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Diagrams;
import support.Reflect;

/**
 * A square's arrows are the whole of which way trains may run through it (OB-351).  Each claim asks a train's own
 * question of the graph (entered by this side, may it leave by that one) and holds the answer to the arrows drawn.  The
 * switch is `test/layouts/single-switch`'s; the other kinds are drawn here.
 *
 * @author Adam
 */
public class testTheArrowsTellTheWholeStory
{
    private static support.Scenario scenario;

    private static AutonomySession session;

    private static TileKey turnout;

    private static RouteId main;

    private static RouteId spur;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // The sandbox is opened inside Scenario.open, BEFORE the model is built (OB-111).
        scenario = support.Scenario.open("single-switch");

        scenario.getModel().stop();

        session = scenario.getSession();

        turnout = scenario.tile(5, 3);

        for (Map.Entry<RouteId, Route> road : session.getGraph().getRoutes(turnout).entrySet())
        {
            if (road.getValue().touches(Side.E)) main = road.getKey();
            if (road.getValue().touches(Side.N)) spur = road.getKey();
        }

        assertNotNull(main, "precondition: the switch at 5,3 has no main line east");
        assertNotNull(spur, "precondition: the switch at 5,3 has no spur north");
        assertTrue(session.getGraph().getRoutes(turnout).get(main).touches(Side.W)
            && session.getGraph().getRoutes(turnout).get(spur).touches(Side.W), "precondition: the switch's toe is not west");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /**
     * Every combination of arms the click steps through moves trains exactly as the arrows say: west to east where east
     * is green, east to west and out of the spur where west is, into the spur where north is.
     *
     * MUTATION: store a road's answer other than its two arms' in `applyArmMask`, and this fails.
     */
    @Test
    public void testEveryCombinationTheClickSetsMovesAsItsArrowsShow() throws Exception
    {
        allOpen();

        final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel = panel();

        Set<Set<Side>> seen = new LinkedHashSet<>();

        for (int click = 1; click <= 8; click++)
        {
            cycle(panel, turnout);

            Set<Side> green = arrows(turnout);

            seen.add(green);

            assertFourMovesFollow(green, "click " + click);
        }

        assertEquals(seen.size(), 8, "eight clicks on a switch with three arms did not reach its eight combinations: "
            + seen);
    }

    /**
     * A setup holding a switch's main line both ways and its spur closed (switch 118 on Adam's layout) is read as its
     * arrows draw it: the spur runs toward the toe, the square is said once, the setup is saved that way, and the path
     * out of the spur is there.
     *
     * MUTATION: leave out `normalizeToArms` from `AutonomyCompanionStore.applyTo`, and this fails.
     */
    @Test
    public void testASpurClosedUnderAGreenToeIsReadAsItsArrowsShow() throws Exception
    {
        File setup = new File(scenario.getFolder(), "config" + File.separator + "autonomy" + File.separator + "setup.json");

        byte[] was = Files.readAllBytes(setup.toPath());

        try
        {
            closeTheSpurUnderAGreenToe(setup, was);

            AutonomySession read = new AutonomySession(scenario.getFolder());

            read.open(scenario.getPages());

            Route road = read.getGraph().getRoutes(turnout).get(spur);

            Direction towardTheToe = road.getA() == Side.W ? Direction.TOWARD_A : Direction.TOWARD_B;

            assertEquals(read.getGraph().getDirection(turnout, spur), towardTheToe, "a spur closed under a toe whose"
                + " arrow is green was not read as running toward the toe, as its arrows draw it");

            assertEquals(read.getGraph().getDirection(turnout, main), Direction.BOTH, "the main line was changed");

            assertNull(hidden(read, turnout), "the switch read from the file still hides a move from its arrows");

            assertEquals(read.migration().getSquaresBroughtToTheirArrows().keySet(), Collections.singleton(turnout), "the squares"
                + " said to have been brought to their arrows are not the switch alone");

            String said = read.migration().getSquaresBroughtToTheirArrows().get(turnout);

            assertTrue(said.contains("5,3") && said.contains(scenario.getPages().get(0).getName()), "what is logged does"
                + " not say where the switch is: " + said);

            // WHAT IT SAYS IS TRUE OF EVERY SQUARE brought to its arrows (a road closed OR one-way, now both ways):
            // fewer ways, never that a road was closed
            assertTrue(said.contains("fewer ways") && !said.contains("closed"), "what is logged says more than is true of"
                + " every square brought to its arrows: " + said);

            // SAVED THAT WAY
            org.json.JSONObject saved = new org.json.JSONObject(new String(Files.readAllBytes(setup.toPath()),
                StandardCharsets.UTF_8)).getJSONObject("tileDirections");

            assertEquals(saved.optString(key(spur), null), towardTheToe.name(), "the setup was not saved with the spur"
                + " running toward the toe: " + saved);

            // AND THE PATH OUT OF THE SPUR IS THERE - the one switch 118 refused - while the way in stays shut
            assertTrue(hasEdge(read, scenario.tile(6, 2), scenario.tile(3, 3)), "there is no path out of the spur, from"
                + " BranchPlatform to Approach: " + edges(read));

            assertFalse(hasEdge(read, scenario.tile(3, 3), scenario.tile(6, 2)), "a path into the spur appeared, though"
                + " its north arrow is red: " + edges(read));

            // ONCE: read again, nothing is left to bring to its arrows
            AutonomySession again = new AutonomySession(scenario.getFolder());

            again.open(scenario.getPages());

            assertTrue(again.migration().getSquaresBroughtToTheirArrows().isEmpty(), "reading the saved setup again said again: "
                + again.migration().getSquaresBroughtToTheirArrows());
        }
        finally
        {
            Files.write(setup.toPath(), was);
        }
    }

    /**
     * No door stores a road shut a way its square's arrow shows open: the single-road and bulk setters, the run setter,
     * the one-way tool through the switch and its spur, and Allow Every Path.
     *
     * MUTATION: record what was wanted in `AutonomySession.recordSquare` and leave out `normalizeToArms`, and this
     * fails.
     */
    @Test
    public void testNoDoorStoresAMoveItsArrowsDoNotShow() throws Exception
    {
        for (RouteId road : Arrays.asList(main, spur))
        {
            for (Direction answer : Direction.values())
            {
                allOpen();

                session.directions().setDirection(turnout, road, answer);

                assertFourMovesFollow(arrows(turnout), "the road " + road + " set " + answer);

                allOpen();

                session.directions().setRunDirection(turnout, road, answer);

                assertFourMovesFollow(arrows(turnout), "the road " + road + " set " + answer + " as its submenu did");
            }
        }

        for (Direction answer : Direction.values())
        {
            allOpen();

            session.directions().setDirection(new LinkedHashSet<>(Collections.singleton(turnout)), answer);

            assertFourMovesFollow(arrows(turnout), "every road set " + answer);
        }

        Map<RouteId, Direction> eastAndSpur = new LinkedHashMap<>();

        Route mainLine = session.getGraph().getRoutes(turnout).get(main);

        eastAndSpur.put(main, mainLine.getA() == Side.E ? Direction.TOWARD_A : Direction.TOWARD_B);
        eastAndSpur.put(spur, Direction.BOTH);

        allOpen();

        session.directions().setDirections(turnout, eastAndSpur);

        assertFourMovesFollow(arrows(turnout), "the main line toward east and the spur both ways");

        allOpen();

        assertTrue(session.directions().setOneWayRun(scenario.tile(3, 3), scenario.tile(7, 3)) > 0, "precondition: no one-way run");

        assertFourMovesFollow(arrows(turnout), "a one-way run from Approach to MainPlatform");

        assertFalse(arrows(turnout).contains(Side.W), "a one-way run from Approach to MainPlatform left trains leaving"
            + " the switch toward Approach");

        allOpen();

        assertTrue(session.directions().setOneWayRun(scenario.tile(6, 2), scenario.tile(3, 3)) > 0, "precondition: no one-way run");

        assertFourMovesFollow(arrows(turnout), "a one-way run out of the spur to Approach");

        session.directions().setDirection(turnout, spur, Direction.NONE);

        session.directions().allowEveryPath();

        assertFourMovesFollow(arrows(turnout), "Allow Every Path");

        assertEquals(arrows(turnout), EnumSet.of(Side.N, Side.E, Side.W), "Allow Every Path did not open every arm");
    }

    /**
     * A switch's menu offers its arms and every branch at once, and no road of its own: a road's submenu could shut the
     * spur's way out at the toe under the main line's green arrow.  A crossing's roads end at arms of their own, so
     * they keep their submenus.
     *
     * MUTATION: offer the branch submenus on every square with more than one road again, and this fails.
     */
    @Test
    public void testASwitchsMenuOffersItsArmsAndNoRoadOfItsOwn() throws Exception
    {
        allOpen();

        Set<String> texts = menuTexts(panel().buildTileMenu(turnout, null));

        for (Route road : session.getGraph().getRoutes(turnout).values())
        {
            String branch = I18n.f("autosetup.ui.menuBranch", String.valueOf(road.getA()), String.valueOf(road.getB()));

            assertFalse(texts.contains(branch), "the switch's menu still offers its road " + branch + " on its own: "
                + texts);
        }

        for (Side arm : Arrays.asList(Side.N, Side.E, Side.W))
        {
            assertTrue(texts.contains(I18n.f("autosetup.ui.menuArm", String.valueOf(arm))), "the switch's menu has no box"
                + " for its " + arm + " arm: " + texts);
        }

        assertTrue(texts.contains(I18n.t("autosetup.ui.menuAllBranches")), "the switch's menu lost Every Branch: "
            + texts);

        Kinds kinds = new Kinds();

        try
        {
            final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[] other = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[1];

            javax.swing.SwingUtilities.invokeAndWait(() ->
                other[0] = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel(kinds.session, "main", () -> { }));

            Set<String> crossing = menuTexts(other[0].buildTileMenu(kinds.crossing, null));

            for (Route road : kinds.session.getGraph().getRoutes(kinds.crossing).values())
            {
                String branch = I18n.f("autosetup.ui.menuBranch", String.valueOf(road.getA()), String.valueOf(road.getB()));

                assertTrue(crossing.contains(branch), "the crossing's menu lost its road " + branch + ": " + crossing);
            }
        }
        finally
        {
            kinds.close();
        }
    }

    /**
     * The other squares whose roads share an arm (a three-way, a double slip, a permanent left and a permanent
     * three-way) hold no move their arrows hide and keep their blades' own restriction.  A crossing and a double curve,
     * whose roads end at arms of their own, store each answer as set.
     *
     * MUTATION: record what was wanted in `AutonomySession.recordSquare` and leave out `normalizeToArms`, and this
     * fails.
     */
    @Test
    public void testEveryKindOfSquareRunsAsItsArrowsShowWithinItsBlades() throws Exception
    {
        Kinds kinds = new Kinds();

        try
        {
            AutonomySession on = kinds.session;

            for (TileKey square : kinds.shared())
            {
                assertTrue(on.getGraph().sharesAnArm(square), "precondition: " + square + "'s roads share no arm");

                for (RouteId road : on.getGraph().getRoutes(square).keySet())
                {
                    for (Direction answer : Direction.values())
                    {
                        on.directions().setDirection(square, road, answer);

                        String why = square + " (" + on.getGraph().getTiles().get(square).getType() + ") after its road "
                            + road + " was set " + answer;

                        assertNull(hidden(on, square), why + " hides a move from its arrows");

                        assertPossible(on, square, why);
                    }
                }

                final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[] panel = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[1];

                javax.swing.SwingUtilities.invokeAndWait(() ->
                    panel[0] = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel(on, "main", () -> { }));

                for (int click = 1; click <= 20; click++)
                {
                    cycle(panel[0], square);

                    String why = square + " (" + on.getGraph().getTiles().get(square).getType() + ") after click " + click;

                    assertNull(hidden(on, square), why + " hides a move from its arrows");

                    assertPossible(on, square, why);
                }
            }

            for (TileKey square : Arrays.asList(kinds.crossing, kinds.doubleCurve))
            {
                assertFalse(on.getGraph().sharesAnArm(square), "precondition: " + square + "'s roads share an arm");

                for (RouteId road : on.getGraph().getRoutes(square).keySet())
                {
                    for (Direction answer : Direction.values())
                    {
                        on.directions().setDirection(square, road, answer);

                        assertEquals(on.getGraph().getDirection(square, road), answer, square + "'s road " + road
                            + " was set " + answer + " and holds another answer");

                        assertNull(hidden(on, square), square + " hides a move from its arrows");
                    }
                }
            }
        }
        finally
        {
            kinds.close();
        }
    }

    // ---------------------------------------------------------------- what a train may do, and what is drawn

    /**
     * Why a square's moves and its arrows disagree, or null where they agree: a train entering by one end of a road may
     * leave by the other exactly where that end's arrow is green and the blades run that way.  Not half of a
     * two-square crossing (its meeting side draws no arrow; OB-320), nor track no station is on (OB-353).
     */
    static String hidden(AutonomySession on, TileKey square)
    {
        if (on.getGraph().crossingPartner(square) != null || on.checks().reachesNoStation(square)) return null;

        Set<Side> green = arrows(on, square);

        for (Map.Entry<RouteId, Route> road : on.getGraph().getRoutes(square).entrySet())
        {
            Route route = road.getValue();

            if (route.getA() == route.getB()) continue;

            for (Side entry : new Side[] {route.getA(), route.getB()})
            {
                Side exit = route.other(entry);

                boolean drawn = green.contains(exit) && route.isTraversableFrom(entry);

                boolean runs = false;

                for (TileGraph.Exit leaving : on.getGraph().exits(square, entry))
                {
                    if (leaving.getSide() == exit && road.getKey().equals(leaving.getRouteId())) runs = true;
                }

                if (drawn != runs)
                {
                    return "entered by " + entry + " along " + route + ", a train " + (runs ? "may" : "may not")
                        + " leave by " + exit + " where the arrows are green at " + green;
                }
            }
        }

        return null;
    }

    /** Writes the setup file as it was, but with the switch's main line open both ways and its spur closed. */
    private static void closeTheSpurUnderAGreenToe(File setup, byte[] was) throws Exception
    {
        org.json.JSONObject json = new org.json.JSONObject(new String(was, StandardCharsets.UTF_8));

        json.getJSONObject("tileDirections").put(key(main), "BOTH");
        json.getJSONObject("tileDirections").put(key(spur), "NONE");

        Files.write(setup.toPath(), json.toString(2).getBytes(StandardCharsets.UTF_8));
    }

    /** The sides of a square drawn green: those a train may leave by, as the arrows combine its roads. */
    private static Set<Side> arrows(AutonomySession on, TileKey square)
    {
        Set<Side> green = EnumSet.noneOf(Side.class);

        for (TileAnnotation.Mark mark : on.directions().directionMarks(square))
        {
            if (mark.getDirection() == Direction.BOTH || mark.getDirection() == Direction.TOWARD_A) green.add(mark.getA());
            if (mark.getDirection() == Direction.BOTH || mark.getDirection() == Direction.TOWARD_B) green.add(mark.getB());
        }

        return green;
    }

    private static Set<Side> arrows(TileKey square)
    {
        return arrows(session, square);
    }

    /** Whether a train entering the switch by one side may leave it by another. */
    private static boolean moves(Side entry, Side exit)
    {
        for (TileGraph.Exit leaving : session.getGraph().exits(turnout, entry))
        {
            if (leaving.getSide() == exit) return true;
        }

        return false;
    }

    /** The four moves through the switch, each against the arm it leaves by (Adam's rule). */
    private static void assertFourMovesFollow(Set<Side> green, String after)
    {
        assertEquals(moves(Side.W, Side.E), green.contains(Side.E), after + ": west to east does not follow the east"
            + " arrow, with " + green + " green");
        assertEquals(moves(Side.E, Side.W), green.contains(Side.W), after + ": east to west does not follow the west"
            + " arrow, with " + green + " green");
        assertEquals(moves(Side.W, Side.N), green.contains(Side.N), after + ": into the spur does not follow the north"
            + " arrow, with " + green + " green");
        assertEquals(moves(Side.N, Side.W), green.contains(Side.W), after + ": out of the spur does not follow the west"
            + " arrow, with " + green + " green");

        assertNull(hidden(session, turnout), after + ": the switch hides a move from its arrows");
    }

    /** Every road of the square stores an answer its blades leave a meaning; a road at its default stores nothing. */
    private static void assertPossible(AutonomySession on, TileKey square, String after)
    {
        for (Map.Entry<RouteId, Route> road : on.getGraph().getRoutes(square).entrySet())
        {
            if (on.getStore().getTileDirection(square, road.getKey()) == null) continue;

            Direction held = on.getGraph().getDirection(square, road.getKey());

            assertTrue(TileGraph.directionIsPossible(held, road.getValue()), after + ": the road " + road.getValue()
                + " holds " + held + ", an answer its blades refuse");
        }
    }

    /** Both roads of the switch open both ways - every arm green. */
    private static void allOpen()
    {
        Map<RouteId, Direction> open = new LinkedHashMap<>();

        open.put(main, Direction.BOTH);
        open.put(spur, Direction.BOTH);

        session.directions().setDirections(turnout, open);

        assertEquals(arrows(turnout), EnumSet.of(Side.N, Side.E, Side.W), "precondition: the switch is not open");
    }

    private static boolean hasEdge(AutonomySession on, TileKey from, TileKey to)
    {
        for (GraphReducer.ReducedEdge edge : on.getReducer().getEdges())
        {
            if (from.equals(edge.getStart()) && to.equals(edge.getEnd())) return true;
        }

        return false;
    }

    private static List<String> edges(AutonomySession on)
    {
        List<String> out = new ArrayList<>();

        for (GraphReducer.ReducedEdge edge : on.getReducer().getEdges())
        {
            out.add(edge.getStart().getX() + "," + edge.getStart().getY() + ">" + edge.getEnd().getX() + ","
                + edge.getEnd().getY());
        }

        return out;
    }

    /**
     * A door other than opening that brings roads shut a way their arrows show open into the setup says so, once per
     * square, and leaves the setup marked unsaved (OB-351).
     *
     * MUTATION: leave the squares brought to their arrows out of `AutonomySession.rebuild`, and this fails.
     */
    @Test
    public void testADoorOtherThanOpeningSaysWhichSquaresItBroughtToTheirArrows() throws Exception
    {
        org.json.JSONObject was = session.edits().snapshotSetup();

        try
        {
            // OPENED AND SAID, then drained as the window does after it says them
            session.migration().takeSquaresBroughtToTheirArrows();

            assertFalse(session.isDirty(), "precondition: the setup is already unsaved");

            // A WRITE STRAIGHT INTO THE STORE, then the rebuild every such door ends in
            session.getStore().setTileDirection(turnout, main, Direction.BOTH);
            session.getStore().setTileDirection(turnout, spur, Direction.NONE);

            session.rebuild();

            List<String> said = session.migration().takeSquaresBroughtToTheirArrows();

            assertEquals(said.size(), 1, "the roads opened by a rebuild were said " + said.size() + " times, not once: " + said);

            assertTrue(said.get(0).contains("5,3"), "what is said does not name the switch: " + said);

            assertTrue(session.isDirty(), "the setup is not marked unsaved though a rebuild opened a road in it");

            // ONCE: the squares are written back, so another rebuild has nothing more to say
            session.rebuild();

            assertTrue(session.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "the same square was said again by the next rebuild");
        }
        finally
        {
            session.edits().restoreSetup(was);

            session.migration().takeSquaresBroughtToTheirArrows();
        }
    }

    /**
     * A bundle import whose track decisions shut a road its arrows show open says so as well, with the sides in the
     * language on show (OB-701).  MUTATION: as above; or write the side itself in `TileGraph.armsInWords`.
     */
    @Test
    public void testABundleImportSaysWhichSquaresItBroughtToTheirArrows() throws Exception
    {
        java.util.Locale spoken = I18n.getLocale();
        org.json.JSONObject was = session.edits().snapshotSetup();

        try
        {
            String name = session.getStore().getActiveConfiguration();

            // THE BUNDLE, carrying the switch with its spur shut and its main line both ways
            session.getStore().setTileDirection(turnout, main, Direction.BOTH);
            session.getStore().setTileDirection(turnout, spur, Direction.NONE);

            org.json.JSONObject bundle = session.getStore().bundles().exportBundle(name);

            assertNotNull(bundle, "precondition: no bundle of " + name);

            assertTrue(bundle.toString().contains(key(spur)), "precondition: the bundle does not carry the switch's spur: "
                + bundle.getJSONObject("shared").keySet());

            // A SETUP THAT HAS NOTHING TO SAY ABOUT THE SWITCH, for the import to fill in
            session.getStore().setTileDirection(turnout, main, null);
            session.getStore().setTileDirection(turnout, spur, null);

            session.rebuild();
            session.migration().takeSquaresBroughtToTheirArrows();

            I18n.setLocale(new java.util.Locale("sv"));
            session.imports().importBundle("imported for the arrows", bundle);

            List<String> said = session.migration().takeSquaresBroughtToTheirArrows();

            assertEquals(said.size(), 1, "importing a bundle that opens a road said " + said.size() + " lines: " + said);

            assertTrue(said.get(0).contains("5,3"), "what is said does not name the switch: " + said);

            assertTrue(alone(said.get(0), (char) 0xD6) || alone(said.get(0), 'V'), "no east or west side in Swedish: " + said);

            assertTrue(session.isDirty(), "the setup is not marked unsaved though the import opened a road in it");
        }
        finally
        {
            I18n.setLocale(spoken);
            session.edits().restoreSetup(was);

            session.migration().takeSquaresBroughtToTheirArrows();
        }
    }

    /**
     * A setup that cannot be saved as it opens does not say it was: the squares are said without "saved that way", and
     * the failure is said as its own line with its reason, every time it is opened that way.
     *
     * MUTATION: put the saved sentence back on every line, or leave the failure unsaid, and this fails.
     */
    @Test
    public void testASetupThatCannotBeSavedAsItOpensSaysSo() throws Exception
    {
        File setup = new File(scenario.getFolder(), "config" + File.separator + "autonomy" + File.separator + "setup.json");

        byte[] was = Files.readAllBytes(setup.toPath());

        try
        {
            closeTheSpurUnderAGreenToe(setup, was);

            // A FILE THAT CANNOT BE WRITTEN
            assertTrue(setup.setReadOnly(), "precondition: the setup file would not be made read-only");

            AutonomySession read = new AutonomySession(scenario.getFolder());

            read.open(scenario.getPages());

            String said = read.migration().getSquaresBroughtToTheirArrows().get(turnout);

            assertNotNull(said, "precondition: opening the setup brought no square to its arrows");

            assertFalse(said.contains(I18n.t("autosetup.log.followsItsArrowsSaved")), "a setup that could not be saved was"
                + " said to have been saved: " + said);

            List<String> lines = read.migration().takeSquaresBroughtToTheirArrows();

            assertEquals(lines.size(), 2, "the failed save is not said as a line of its own: " + lines);

            assertTrue(lines.get(1).equals(I18n.f("autosetup.log.followsItsArrowsNotSaved", read.migration().getArrowsSaveFailure())),
                "the failed save is said without its reason: " + lines);

            assertNotNull(read.migration().getArrowsSaveFailure(), "the session keeps no reason the save failed");
        }
        finally
        {
            setup.setWritable(true);

            Files.write(setup.toPath(), was);
        }
    }

    /** The setup's key for one of the switch's roads: the page by its id, as the file writes it. */
    private static String key(RouteId road)
    {
        return "1:" + turnout.getX() + "," + turnout.getY() + "#" + road.getState() + "," + road.getIndex();
    }

    /**
     * Track no station is on draws no arrows and is grayed in the editor, and a click there changes nothing; track
     * joined to a station keeps its arrows (OB-353).
     *
     * MUTATION: draw the arrows of every square again, and this fails.
     */
    @Test
    public void testTrackNoStationIsOnDrawsNoArrows() throws Exception
    {
        support.Scenario snapshot = null;

        try
        {
            snapshot = support.Scenario.open("live-snapshot");

            snapshot.getModel().stop();

            AutonomySession frozen = snapshot.getSession();

            TileKey[] stray = aPieceOfTrackOnItsOwn(snapshot);

            TileKey button = snapshot.tile("1 - Main", 9, 4);

            assertFalse(frozen.directions().getRoutes(button).isEmpty(), "precondition: the route button at " + button + " carries no"
                + " track");

            final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel = panelOn(frozen, "1 - Main");

            // A route button on a line that reaches stations, as 4,14 is on his, drawing its arrows
            TileKey track = null;

            for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> square
                : frozen.getGraph().getTiles().entrySet())
            {
                if (track == null && square.getValue().getType() == componentType.ROUTE
                    && !panel.annotationFor(square.getKey()).getMarks().isEmpty())
                {
                    track = square.getKey();
                }
            }

            assertNotNull(track, "precondition: no route button of the frozen railway draws arrows");

            for (TileKey square : new TileKey[] {button, stray[0], stray[1], stray[2]})
            {
                TileAnnotation drawn = panel.annotationFor(square);

                assertTrue(drawn.getMarks().isEmpty(), square + ", on track no station is on, still draws arrows in the"
                    + " editor (OB-353): " + drawn);

                assertTrue(frozen.directions().directionMarks(square).isEmpty(), square + ", on track no station is on, still has"
                    + " arrows to draw on the track diagram (OB-353)");

                // Read by reflection, as the claim came first
                java.lang.reflect.Method greyed = TileAnnotation.class.getMethod("isStationless");

                assertTrue((Boolean) greyed.invoke(drawn), square + ", on track no station is on, is not greyed in the"
                    + " editor (OB-353): " + drawn);

                assertFalse(panel.clickChangesDirections(square), "a click on " + square + ", where no arrows are drawn,"
                    + " still offers to change a direction (OB-353)");
            }

            TileAnnotation kept = panel.annotationFor(track);

            assertFalse(kept.getMarks().isEmpty(), track + ", on track that reaches stations, lost its arrows (OB-353)");

            assertFalse((Boolean) TileAnnotation.class.getMethod("isStationless").invoke(kept), track + ", on track that reaches stations, is greyed (OB-353)");

            // A CLICK THERE CHANGES NOTHING
            Map<RouteId, Direction> before = directionsOf(frozen, stray[0]);

            cycle(panel, stray[0]);

            assertEquals(directionsOf(frozen, stray[0]), before, "a click on " + stray[0] + ", on track no station is on,"
                + " changed which way it runs (OB-353)");
        }
        finally
        {
            if (snapshot != null) snapshot.close();
        }
    }

    /**
     * Track no station is on still takes every other edit (OB-353): a length set on a square of it from the editor is
     * kept.
     *
     * MUTATION: gray it by `AutonomySession.ignores`, which refuses every edit, and this fails.
     */
    @Test
    public void testTrackNoStationIsOnStillTakesALength() throws Exception
    {
        support.Scenario snapshot = null;

        try
        {
            snapshot = support.Scenario.open("live-snapshot");

            snapshot.getModel().stop();

            AutonomySession frozen = snapshot.getSession();

            TileKey[] stray = aPieceOfTrackOnItsOwn(snapshot);

            final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel = panelOn(frozen, "1 - Main");

            final TileKey square = stray[0];

            // Picked out with a shift-click, as a length for several squares is, and the length typed
            javax.swing.SwingUtilities.invokeAndWait(() -> panel.tileClicked(square, null, true));

            assertTrue(panel.getSelection().contains(square), "a shift-click on " + square + ", on track no station is"
                + " on, did not pick it out for a length (OB-353)");

            javax.swing.SwingUtilities.invokeAndWait(() -> panel.applyLengthAnswer(square, 7));

            assertEquals(frozen.getStore().getTileLength(square), 7, "a length set from the editor on " + square + ", on"
                + " track no station is on, was not kept (OB-353)");
        }
        finally
        {
            if (snapshot != null) snapshot.close();
        }
    }

    /**
     * A straight, a sensor and a straight added east to west on blank squares of a frozen-railway page, a blank square
     * at each end, and the session rebuilt: track no station is on.
     */
    private static TileKey[] aPieceOfTrackOnItsOwn(support.Scenario snapshot) throws Exception
    {
        StringBuilder looked = new StringBuilder();

        for (LayoutDiagram page : snapshot.getPages())
        {
            // Not on a page autonomy leaves out, whose squares it takes no notice of anyway
            if (snapshot.getSession().getStore().getExcludedPages().contains(page.getName())) continue;

            looked.append(' ').append(page.getName()).append(' ').append(page.getMinx()).append(',').append(page.getMiny())
                .append('-').append(page.getMaxx()).append(',').append(page.getMaxy());

            for (int y = page.getMiny(); y <= page.getMaxy(); y++)
            {
                for (int x = page.getMinx(); x + 4 <= page.getMaxx(); x++)
                {
                    boolean blank = true;

                    for (int dx = 0; dx <= 4 && blank; dx++) blank = page.getComponent(x + dx, y) == null;

                    if (!blank) continue;

                    Diagrams.straight(page, x + 1, y);
                    Diagrams.feedback(page, x + 2, y, 1999, 1999);
                    Diagrams.straight(page, x + 3, y);

                    snapshot.getSession().rebuild();

                    return new TileKey[] {snapshot.tile(page.getName(), x + 1, y), snapshot.tile(page.getName(), x + 2, y),
                        snapshot.tile(page.getName(), x + 3, y)};
                }
            }
        }

        throw new AssertionError("precondition: no page of the frozen railway has blank room for a piece of track, of those autonomy uses:"
            + looked);
    }

    private static Map<RouteId, Direction> directionsOf(AutonomySession on, TileKey square)
    {
        Map<RouteId, Direction> out = new LinkedHashMap<>();

        for (RouteId road : on.directions().getRoutes(square).keySet()) out.put(road, on.getGraph().getDirection(square, road));

        return out;
    }

    private static org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panelOn(AutonomySession on, String page) throws Exception
    {
        final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[] panel = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[1];

        javax.swing.SwingUtilities.invokeAndWait(() -> panel[0] = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel(on, page,
            () -> { }));

        return panel[0];
    }

    private static org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel() throws Exception
    {
        final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[] panel = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel[1];

        javax.swing.SwingUtilities.invokeAndWait(() -> panel[0] = new org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel(session,
            scenario.getPages().get(0).getName(), () -> { }));

        return panel[0];
    }

    /** A left click on a square, as the editor takes it. */
    private static void cycle(final org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel, final TileKey square) throws Exception
    {
        AutonomyPanel.click(panel, square);
    }

    /** The text of every item on a menu and its submenus. */
    private static Set<String> menuTexts(java.awt.Component in)
    {
        Set<String> out = new LinkedHashSet<>();

        if (in instanceof javax.swing.JMenuItem) out.add(((javax.swing.JMenuItem) in).getText());

        java.awt.Component[] inside = in instanceof javax.swing.JMenu ? ((javax.swing.JMenu) in).getMenuComponents()
            : in instanceof java.awt.Container ? ((java.awt.Container) in).getComponents() : new java.awt.Component[0];

        for (java.awt.Component child : inside) out.addAll(menuTexts(child));

        return out;
    }

    // ---------------------------------------------------------------- every other kind, drawn here

    /**
     * The editor names sides and corners in the language on show at every door that shows one: the arm boxes, the
     * branch submenus and One Way Toward on the menus, a switch's open arms and a plain square's way after a click.
     * Swedish writes E as \u00d6 and W as V, so an English letter left anywhere shows.
     *
     * MUTATION: pass `String.valueOf(arm)` to menuArm again, or drop compass() at any other of these doors, and this
     * fails.
     */
    @Test
    public void testTheEditorNamesSidesInTheLanguageOnShow() throws Exception
    {
        Map<Side, String> swedish = new LinkedHashMap<>();
        swedish.put(Side.N, "N");
        swedish.put(Side.E, String.valueOf((char) 0xD6));
        swedish.put(Side.S, "S");
        swedish.put(Side.W, "V");

        java.util.Locale was = I18n.getLocale();
        Kinds kinds = new Kinds();
        List<String> wrong = new ArrayList<>();

        try
        {
            I18n.setLocale(new java.util.Locale("sv"));
            org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel editor = panelOn(kinds.session, "main");

            Set<String> menus = menuTexts(editor.buildTileMenu(kinds.threeWay, null));
            menus.addAll(menuTexts(editor.buildTileMenu(kinds.crossing, null)));

            List<String> wanted = new ArrayList<>();
            for (Side arm : kinds.session.getGraph().armsOf(kinds.threeWay))
                wanted.add(I18n.f("autosetup.ui.menuArm", swedish.get(arm)));

            for (Route road : kinds.session.getGraph().getRoutes(kinds.crossing).values())
            {
                wanted.add(I18n.f("autosetup.ui.menuBranch", swedish.get(road.getA()), swedish.get(road.getB())));
                wanted.add(I18n.f("autosetup.ui.menuRouteToward", swedish.get(road.getA())));
                wanted.add(I18n.f("autosetup.ui.menuRouteToward", swedish.get(road.getB())));
            }

            for (String item : wanted) if (!menus.contains(item)) wrong.add("no menu item " + item);

            // A switch's open arms (dirOpenArms), and the plain straight between WestEnd and Approach (dirToward)
            allOpen();
            clicksNameSides(editor, kinds.threeWay, wrong);
            clicksNameSides(panel(), scenario.tile(2, 3), wrong);
        }
        finally
        {
            I18n.setLocale(was);
            kinds.close();
        }

        assertTrue(wrong.isEmpty(), "the editor names a side in English letters while it speaks Swedish: " + wrong);
    }

    /** Clicks a square through four states and notes any hint naming a side in English, or none naming east or west. */
    private static void clicksNameSides(org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel editor, TileKey square,
        List<String> wrong) throws Exception
    {
        boolean named = false;

        for (int click = 0; click < 4; click++)
        {
            cycle(editor, square);
            String said = ((javax.swing.JLabel) Reflect.field(
                org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.class, "hint").get(editor)).getText();

            if (alone(said, 'E') || alone(said, 'W')) wrong.add("an English side in " + said);
            named |= alone(said, (char) 0xD6) || alone(said, 'V');
        }

        if (!named) wrong.add("no click on " + square + " named an east or west side");
    }

    /** Whether a text holds the letter as a word of its own. */
    private static boolean alone(String text, char letter)
    {
        for (int i = 0; i < text.length(); i++)
        {
            if (text.charAt(i) == letter && (i == 0 || !Character.isLetter(text.charAt(i - 1)))
                && (i + 1 == text.length() || !Character.isLetter(text.charAt(i + 1)))) return true;
        }

        return false;
    }

    /** One page holding each kind of square with more than one road, each with track off every arm. */
    private static final class Kinds
    {
        private final File folder;
        private final AutonomySession session;

        private final TileKey threeWay = at(3, 3);
        private final TileKey doubleSlip = at(9, 3);
        private final TileKey permanentLeft = at(3, 9);
        private final TileKey permanentThreeWay = at(9, 9);
        private final TileKey crossing = at(15, 3);
        private final TileKey doubleCurve = at(15, 9);

        Kinds() throws Exception
        {
            folder = Files.createTempDirectory("tc-arrows").toFile();

            LayoutDiagram page = new LayoutDiagram("main", 20, 14, null, null);

            page.setPageId("1");

            Diagrams.put(page, componentType.SWITCH_THREE, 3, 3, 0, 1, 1);
            Diagrams.put(page, componentType.SWITCH_CROSSING, 9, 3, 0, 3, 3);
            Diagrams.put(page, componentType.CUSTOM_PERM_LEFT, 3, 9, 0, 0, 0);
            Diagrams.put(page, componentType.CUSTOM_PERM_THREEWAY, 9, 9, 0, 0, 0);
            Diagrams.put(page, componentType.CROSSING, 15, 3, 0, 0, 0);
            Diagrams.put(page, componentType.DOUBLE_CURVE, 15, 9, 0, 0, 0);

            int sensor = 10;

            for (TileKey square : Arrays.asList(threeWay, doubleSlip, permanentLeft, permanentThreeWay, crossing))
            {
                // a sensor off each side, so every arm leads somewhere
                page.addComponent(componentType.FEEDBACK, square.getX(), square.getY() - 1, 1, 0, sensor, sensor++,
                    accessoryDecoderType.MM2, null);
                page.addComponent(componentType.FEEDBACK, square.getX(), square.getY() + 1, 1, 0, sensor, sensor++,
                    accessoryDecoderType.MM2, null);
                Diagrams.feedback(page, square.getX() - 1, square.getY(), sensor, sensor++);
                Diagrams.feedback(page, square.getX() + 1, square.getY(), sensor, sensor++);
            }

            session = new AutonomySession(folder);

            session.open(Arrays.asList(page));
            session.initialize("OB-351");
        }

        List<TileKey> shared()
        {
            return Arrays.asList(threeWay, doubleSlip, permanentLeft, permanentThreeWay);
        }

        void close()
        {
            delete(folder);
        }

        private static TileKey at(int x, int y)
        {
            return new TileKey("main", x, y);
        }
    }

    private static void delete(File file)
    {
        File[] inside = file.listFiles();

        if (inside != null) for (File f : inside) delete(f);

        if (!file.delete()) file.deleteOnExit();
    }
}
