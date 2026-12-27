package core;

import java.util.Arrays;
import java.util.LinkedHashSet;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import static org.traincontrol.base.Accessory.accessoryDecoderType.MM2;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.I18n;
import support.AutonomySessionFixture;
import support.Reflect;
import support.SetupPages;

/**
 * The editor's Test a Path starts a train where the setup check does: on the copies a train sent to the square stands
 * on.  Started facing every way, it drew a route from a station the check says reaches nothing, a route no train
 * standing there could take.
 *
 * Driven as a person does it: Test a Path pressed, the two squares clicked, the message strip read.
 *
 * @author Adam
 */
public class testTestAPathStartsWhereTheFindingsDo extends AutonomySessionFixture
{
    /**
     * Middle refuses arrivals from the east, so a train sent there came in from the west and faces east, into a dead
     * end.  Only the barred copy faces west, to WestEnd, and no train is sent onto it.  So nothing is drawn from Middle,
     * as the check says, while WestEnd, which can turn around and leave, still draws its way to Middle.
     *
     * MUTATION: pass null for the starting sides in `EditorWhy.applyTest`, so the walk starts facing every
     * way, and this fails.
     */
    @Test
    public void testNoPathIsDrawnFromAStationWhoseStoppingCopyCannotLeave() throws Exception
    {
        westEndAndMiddleBarred("Barred", Side.E);
        session.rebuild();

        assertTrue(subjectsOf(AutonomyChecks.STATION_REACHES_NOTHING).contains("Middle"),
            "precondition: the check does not say Middle reaches nothing: " + session.checks().check());

        String[] legs = testAPath(middle, west);

        assertEquals(legs[0], I18n.t("autosetup.ui.testLegBlocked"),
            "Test a Path drew a route from Middle to WestEnd that only the copy trains may not stop at can take, while"
                + " the setup check says Middle reaches nothing");

        assertNotEquals(legs[1], I18n.t("autosetup.ui.testLegBlocked"),
            "WestEnd can turn around and reach Middle from the west, and Test a Path drew no route back");
    }

    /**
     * Middle is reached from the east only, as the run west of it is one way westward: its one copy faces west, into a
     * dead end.  EastEnd, which can turn around, still draws its way to Middle.
     *
     * MUTATION: pass null for the starting sides in `EditorWhy.applyTest`, and this fails.
     */
    @Test
    public void testNoPathIsDrawnFromAStationWhoseOnlyCopyFacesADeadEnd() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));
        session.initialize("OneCopy");

        TileKey west = new TileKey("main", 1, 1);
        TileKey middle = new TileKey("main", 3, 1);
        TileKey east = new TileKey("main", 5, 1);

        session.stations().setStation(middle, true);
        session.stations().setPointName(middle, "Middle");
        session.stations().setStation(east, true);
        session.stations().setPointName(east, "EastEnd");
        session.stations().setPointFlag(east, AutonomyBuilder.CAN_REVERSE, true);
        session.rebuild();

        assertTrue(session.directions().setOneWayRun(middle, west) > 0, "precondition: the run west of Middle could not be made one-way");
        session.rebuild();

        assertEquals(session.stations().arrivalSides(middle), Arrays.asList(Side.E), "precondition: Middle is not reached from the east only");

        assertTrue(subjectsOf(AutonomyChecks.STATION_REACHES_NOTHING).contains("Middle"),
            "precondition: the check does not say Middle reaches nothing: " + session.checks().check());

        String[] legs = testAPath(middle, east);

        assertEquals(legs[0], I18n.t("autosetup.ui.testLegBlocked"),
            "Test a Path drew a route east from Middle, whose only copy faces west into a dead end, while the setup check"
                + " says Middle reaches nothing");

        assertNotEquals(legs[1], I18n.t("autosetup.ui.testLegBlocked"),
            "EastEnd can turn around and reach Middle, and Test a Path drew no route back");
    }

    /**
     * A kickback spur: Middle lies on a switch's branch, trailing for a train from WestEnd, so the one way between them
     * runs through the switch to EastTurn, turns there and comes back through it set the other way.  The railway refuses
     * a route that throws a switch two ways (`Layout.isPathClear`), turn or no turn, so Test a Path draws no way either,
     * and nor do the findings (FR-238).
     *
     * MUTATION: in `GraphReducer.searchBySettings`, take the edge whose settings contradict the route so far, and this
     * fails.
     */
    @Test
    public void testAKickbackThatThrowsItsSwitchBothWaysIsNoWay() throws Exception
    {
        TileKey[] squares = kickback();
        TileKey start = squares[0];
        TileKey turn = squares[1];
        TileKey spur = squares[2];

        assertNotNull(session.testPath(start, turn), "precondition: no way from WestEnd to EastTurn");
        assertNotNull(session.testPath(turn, spur), "precondition: no way from EastTurn to Middle");

        assertNull(session.testPath(start, spur), "Test a Path finds a way from WestEnd to Middle that throws the switch"
            + " both ways, which the railway refuses");

        String[] legs = legs(armed(), start, spur);

        assertEquals(legs, new String[] {I18n.t("autosetup.ui.testLegBlocked"), I18n.t("autosetup.ui.testLegBlocked")},
            "Test a Path draws a way between WestEnd and Middle: " + Arrays.toString(legs));

        assertFalse(org.traincontrol.automationui.BuiltReach.of(new org.json.JSONObject(
            session.buildConfigurationForInspection()), session.builder(null).tilesByName()).bySquare().get(start)
            .contains(spur), "the findings reach Middle from WestEnd by throwing the switch both ways, which Test a Path"
            + " and the railway refuse");
    }

    /**
     * WestEnd's only way to the other station is the kickback above, which throws a switch two ways, so it reaches
     * nothing: the setup check says so rather than counting the way (FR-238).
     *
     * MUTATION: in `GraphReducer.searchBySettings`, take the edge whose settings contradict the route so far, and this
     * fails.
     */
    @Test
    public void testAStationReachedOnlyByAKickbackGetsItsWarning() throws Exception
    {
        kickback();

        assertTrue(subjectsOf(AutonomyChecks.STATION_REACHES_NOTHING).contains("WestEnd"),
            "the check does not say WestEnd reaches nothing, though its only way on throws a switch both ways: "
                + session.checks().check());
    }

    /**
     * Middle refuses arrivals from the west, so WestEnd's only way there runs past it to EastTurn, turns, and comes
     * back past another copy of Middle, which the railway never routes.  So WestEnd reaches nothing and the check says
     * so; Middle, which leaves westward to WestEnd, does not get the warning (FR-238).
     *
     * MUTATION: in `BuiltReach.Place.then`, never note the square of a copy passed, and this fails.
     */
    @Test
    public void testAStationReachedOnlyPastAnotherCopyOfItsDestinationGetsItsWarning() throws Exception
    {
        westEndAndMiddleBarred("PastACopy", Side.W);

        TileKey east = new TileKey("main", 5, 1);

        session.stations().setPointName(east, "EastTurn");
        session.stations().setPointFlag(east, AutonomyBuilder.CAN_REVERSE, true);
        session.rebuild();

        assertNull(session.testPath(west, middle), "precondition: Test a Path finds a way from WestEnd to Middle");
        assertNotNull(session.testPath(middle, west), "precondition: Test a Path finds no way from Middle to WestEnd");

        java.util.List<String> nothing = subjectsOf(AutonomyChecks.STATION_REACHES_NOTHING);

        assertFalse(nothing.contains("Middle"), "control: the check says Middle reaches nothing: " + nothing);

        assertTrue(nothing.contains("WestEnd"), "the check does not say WestEnd reaches nothing, though its only way to"
            + " Middle passes another copy of Middle: " + session.checks().check());
    }

    /**
     * Two ways from Start reach Junction heading west: the first round the loop, through the switch's branch and back
     * from Turn; the second, longer, along the line through Turn, throwing nothing.  WestEnd is past the switch set
     * straight, so only the second goes on there.  An arrival that threw a switch the later one has not met leaves the
     * later one free, not redundant, so Test a Path finds the way, as the railway routes it.  Asked of the search a
     * hand send takes: autonomy's turns only at the start, so never meets the first way.
     *
     * MUTATION: in `GraphReducer.alreadyReached`, treat a switch the later settings have not met as matching,
     * `(i >= settings.length || before[i] == settings[i])`, and this fails.
     */
    @Test
    public void testAWayThatThrewNoSwitchIsNotHiddenByOneThatDid() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 16, 6, null, null);

        // The line along row 2, the switch's toe facing east, its branch south into a loop that rejoins east of Start
        support.Diagrams.row(page, 1, 2, "FS", 11);
        page.addComponent(LayoutDiagramComponent.componentType.SWITCH_LEFT, 3, 2, 1, 0, 7, 7, MM2, null);
        support.Diagrams.row(page, 4, 2, "SFSFSFSFSF", 12, 13, 14, 15, 16);
        page.addComponent(LayoutDiagramComponent.componentType.CURVE, 14, 2, 3, 0, 0, 0, MM2, null);
        support.Diagrams.straight(page, 14, 3, 1);
        page.addComponent(LayoutDiagramComponent.componentType.CURVE, 14, 4, 2, 0, 0, 0, MM2, null);
        support.Diagrams.row(page, 4, 4, "SSSSSSSSSS");
        page.addComponent(LayoutDiagramComponent.componentType.CURVE, 3, 4, 1, 0, 0, 0, MM2, null);
        support.Diagrams.straight(page, 3, 3, 1);
        support.Diagrams.wireAccessories(Arrays.asList(page));

        session.open(Arrays.asList(page));
        session.initialize("Loop");
        session.directions().setDirection(java.util.Collections.singleton(new TileKey("main", 3, 2)),
            org.traincontrol.automationui.TileGraph.Direction.BOTH);

        TileKey westEnd = new TileKey("main", 1, 2);
        TileKey turn = new TileKey("main", 7, 2);
        TileKey start = new TileKey("main", 13, 2);

        session.stations().setStation(westEnd, true);
        session.stations().setPointName(westEnd, "WestEnd");
        session.stations().setStation(start, true);
        session.stations().setPointName(start, "Start");
        session.stations().setPointName(new TileKey("main", 5, 2), "Junction");
        session.stations().setPointName(turn, "Turn");
        session.stations().setPointFlag(turn, AutonomyBuilder.CAN_REVERSE, true);
        session.rebuild();

        assertNotNull(session.testPath(start, westEnd), "Test a Path finds no way from Start to WestEnd, though the way"
            + " along the line through Turn throws nothing");

        support.LayoutSandbox sandbox = null;
        org.traincontrol.marklin.MarklinControlStation model = null;

        try
        {
            sandbox = support.LayoutSandbox.open();
            model = support.TestStation.simulated();
            model.parseAuto(session.buildConfiguration());

            java.util.Map<String, TileKey> squareOf = session.builder(null).tilesByName();

            org.traincontrol.automationui.BuiltReach reach = org.traincontrol.automationui.BuiltReach.of(
                new org.json.JSONObject(session.buildConfigurationForInspection()), squareOf);

            assertTrue(railwayGoes(model.getAutoLayout(), reach, squareOf, start, westEnd),
                "precondition: the railway does not route Start to WestEnd either");
        }
        finally
        {
            if (model != null) model.stop();

            if (sandbox != null) sandbox.close();
        }
    }

    /** The kickback page, WestEnd, EastTurn and Middle as squares 0, 1 and 2, every one a square trains may turn at. */
    private TileKey[] kickback() throws Exception
    {
        // The switch's toe faces east and its branch runs south to Middle, as in testAutonomyDiagramReversal.junction
        LayoutDiagram page = new LayoutDiagram("main", 10, 5, null, null);

        support.Diagrams.row(page, 1, 2, "FS", 5);
        page.addComponent(LayoutDiagramComponent.componentType.SWITCH_LEFT, 3, 2, 1, 0, 7, 7, MM2, null);
        support.Diagrams.row(page, 4, 2, "SFSF", 2, 6);
        page.addComponent(LayoutDiagramComponent.componentType.FEEDBACK, 3, 3, 1, 0, 9, 18, MM2, null);
        support.Diagrams.wireAccessories(Arrays.asList(page));

        session.open(Arrays.asList(page));
        session.initialize("Turning");

        // A switch runs out of its toe only until the operator opens it both ways
        session.directions().setDirection(java.util.Collections.singleton(new TileKey("main", 3, 2)),
            org.traincontrol.automationui.TileGraph.Direction.BOTH);

        TileKey[] squares = {new TileKey("main", 1, 2), new TileKey("main", 5, 2), new TileKey("main", 3, 3)};

        session.stations().setPointName(squares[1], "EastTurn");
        session.stations().setStation(squares[0], true);
        session.stations().setPointName(squares[0], "WestEnd");
        session.stations().setStation(squares[2], true);
        session.stations().setPointName(squares[2], "Middle");

        for (TileKey square : squares) session.stations().setPointFlag(square, AutonomyBuilder.CAN_REVERSE, true);

        session.rebuild();

        return squares;
    }

    /**
     * A leg into a terminus, where every train turns, is autonomy's: the turn is on arriving, not on the way, so it is
     * drawn yellow (FR-221).
     *
     * MUTATION: drop `noTurn.remove(to)` from `AutonomySession.testPathForAutonomy`, and this fails.
     */
    @Test
    public void testALegIntoATerminusIsAutonomys() throws Exception
    {
        session.open(Arrays.asList(SetupPages.twoEndedStation(pageFileUrl())));
        session.initialize("Terminus");

        TileKey east = new TileKey("main", 5, 1);

        session.stations().setStation(west, true);
        session.stations().setPointName(west, "WestEnd");
        session.stations().setPointFlag(west, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setStation(east, true);
        session.stations().setPointName(east, "EastEnd");
        session.stations().setPointFlag(east, AutonomyBuilder.MUST_REVERSE, true);
        session.rebuild();

        assertTrue(session.stations().mandatoryTurnTiles().contains(east), "precondition: every train does not turn at EastEnd");

        AutonomyEditorPanel panel = armed();

        String[] legs = legs(panel, west, east);

        String said = ((javax.swing.JLabel) Reflect.get(AutonomyEditorPanel.class, panel, "hint")).getText();

        assertNotEquals(legs[0], I18n.t("autosetup.ui.testLegBlocked"), "precondition: no route to EastEnd");

        assertTrue(said.contains("(" + I18n.t("autosetup.ui.testColorYellow") + ")"), "the leg into the terminus"
            + " EastEnd is not drawn as autonomy's, in yellow: " + said);
    }

    /**
     * On the frozen railway, Test a Path between every pair of stations draws a leg exactly where the railway itself
     * has a route: `Layout.bfs` from the copies a train stands on (`BuiltReach.startsOf`), its alternatives tried as
     * the dispatch loops try them, until one throws no switch two ways (`isPathClear`'s preview).
     *
     * MUTATION: pass null for the starting sides in `EditorWhy.applyTest`, or take an edge whose settings
     * contradict the route in `GraphReducer.findPath`, and this fails.
     */
    @Test
    public void testTestAPathAgreesWithTheRailwayOnTheFrozenRailway() throws Exception
    {
        support.LayoutSandbox sandbox = null;

        org.traincontrol.marklin.MarklinControlStation model = null;

        try
        {
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

            model = support.TestStation.simulated();

            String path = "file:///"
                + sandbox.getFolder().getAbsolutePath().replace(java.io.File.separatorChar, '/') + "/";

            org.traincontrol.marklin.file.CS2File parser = new org.traincontrol.marklin.file.CS2File(path, model);
            parser.setLayoutDataLoc(path);

            session = new org.traincontrol.automationui.AutonomySession(sandbox.getFolder());
            session.open(support.LayoutSandbox.wired(model, parser));

            java.util.Map<String, TileKey> squareOf = session.builder(null).tilesByName();
            org.traincontrol.automationui.BuiltReach reach = org.traincontrol.automationui.BuiltReach.of(
                new org.json.JSONObject(session.buildConfigurationForInspection()), squareOf);

            model.parseAuto(session.buildConfiguration());

            java.util.List<TileKey> stations = new java.util.ArrayList<>();

            for (org.traincontrol.automationui.GraphReducer.ReducedPoint point : session.getReducer().getPoints().values())
            {
                if (point.isStation()) stations.add(point.getTile());
            }

            assertTrue(stations.size() > 20, "precondition: the frozen railway has only " + stations.size() + " stations");

            AutonomyEditorPanel panel = armed();

            String blocked = I18n.t("autosetup.ui.testLegBlocked");

            java.util.List<String> disagree = new java.util.ArrayList<>();

            int drawn = 0;

            for (int i = 0; i < stations.size(); i++)
            {
                for (int j = i + 1; j < stations.size(); j++)
                {
                    TileKey a = stations.get(i);
                    TileKey b = stations.get(j);

                    String[] legs = legs(panel, a, b);

                    boolean[] tested = {!legs[0].equals(blocked), !legs[1].equals(blocked)};
                    boolean[] found = {railwayGoes(model.getAutoLayout(), reach, squareOf, a, b),
                        railwayGoes(model.getAutoLayout(), reach, squareOf, b, a)};

                    for (int leg = 0; leg < 2; leg++)
                    {
                        if (tested[leg]) drawn++;

                        if (tested[leg] != found[leg])
                        {
                            disagree.add(session.stations().describeTile(leg == 0 ? a : b) + " to "
                                + session.stations().describeTile(leg == 0 ? b : a) + (tested[leg] ? " drawn" : " not drawn"));
                        }
                    }
                }
            }

            assertTrue(drawn > 100, "precondition: Test a Path drew only " + drawn + " legs on the frozen railway");

            assertTrue(disagree.isEmpty(), "Test a Path and the railway disagree on the frozen railway: " + disagree);
        }
        finally
        {
            if (model != null) model.stop();

            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * On the frozen railway, the findings' reach (`BuiltReach.bySquare`) and Test a Path answer every ordered pair of
     * stations alike, so a warning that a station reaches nothing is never hidden by a way Test a Path refuses (FR-238).
     *
     * MUTATION: read no edge's commands in the `BuiltReach` constructor, and this fails (327 pairs).  A mutation of the
     * shared search moves both sides alike, and no pair here turns on the copy rule alone.
     */
    @Test
    public void testTheFindingsAgreeWithTestAPathOnTheFrozenRailway() throws Exception
    {
        support.Scenario scenario = support.Scenario.open("live-snapshot");

        try
        {
            scenario.getModel().stop();

            org.traincontrol.automationui.AutonomySession frozen = scenario.getSession();

            java.util.Map<TileKey, java.util.Set<TileKey>> reach = org.traincontrol.automationui.BuiltReach.of(
                new org.json.JSONObject(frozen.buildConfigurationForInspection()), frozen.builder(null).tilesByName())
                .bySquare();

            java.util.Map<TileKey, java.util.Set<Side>> arrivals = frozen.checks().startingArrivals();

            java.util.List<TileKey> stations = new java.util.ArrayList<>();

            for (org.traincontrol.automationui.GraphReducer.ReducedPoint point : frozen.getReducer().getPoints().values())
            {
                if (point.isStation()) stations.add(point.getTile());
            }

            assertTrue(stations.size() > 20, "precondition: the frozen railway has only " + stations.size() + " stations");

            java.util.List<String> disagree = new java.util.ArrayList<>();

            int reached = 0;

            for (TileKey a : stations)
            {
                for (TileKey b : stations)
                {
                    if (a.equals(b)) continue;

                    boolean found = reach.getOrDefault(a, java.util.Collections.<TileKey>emptySet()).contains(b);

                    if (found) reached++;

                    if (found != (frozen.testPath(a, b, arrivals) != null))
                    {
                        disagree.add(frozen.stations().describeTile(a) + " to " + frozen.stations().describeTile(b) + (found ? " reached" : ""));
                    }
                }
            }

            assertTrue(reached > 100, "precondition: the findings reach only " + reached + " pairs on the frozen railway");

            assertTrue(disagree.isEmpty(), disagree.size() + " pairs where the findings and Test a Path disagree on the"
                + " frozen railway: " + disagree);
        }
        finally
        {
            scenario.close();
        }
    }

    /** Whether the railway routes a train standing on `from` to `to` by a route that throws no switch two ways. */
    private static boolean railwayGoes(org.traincontrol.automation.Layout built,
        org.traincontrol.automationui.BuiltReach reach, java.util.Map<String, TileKey> squareOf, TileKey from, TileKey to)
        throws Exception
    {
        for (String start : reach.startsOf(from))
        {
            for (java.util.Map.Entry<String, TileKey> end : squareOf.entrySet())
            {
                if (!to.equals(end.getValue()) || built.getPoint(end.getKey()) == null || built.getPoint(start) == null)
                {
                    continue;
                }

                java.util.List<java.util.List<org.traincontrol.automation.Edge>> tried = new java.util.ArrayList<>();
                java.util.List<org.traincontrol.automation.Edge> route;

                while (tried.size() < 500 && (route = built.bfs(built.getPoint(start), built.getPoint(end.getKey()), tried)) != null)
                {
                    tried.add(route);

                    java.util.Map<String, Object> set = new java.util.HashMap<>();
                    boolean clash = false;

                    for (org.traincontrol.automation.Edge edge : route)
                    {
                        for (java.util.Map.Entry<String, ?> setting : edge.getConfigCommands().entrySet())
                        {
                            Object had = set.put(setting.getKey(), setting.getValue());

                            clash |= had != null && !had.equals(setting.getValue());
                        }
                    }

                    if (!clash) return true;
                }
            }
        }

        return false;
    }

    private final TileKey west = new TileKey("main", 1, 1);
    private final TileKey middle = new TileKey("main", 3, 1);

    /** The two-ended page: WestEnd, where trains may turn, and Middle, which refuses arrivals by `barred`. */
    private void westEndAndMiddleBarred(String configuration, Side barred) throws Exception
    {
        session.open(Arrays.asList(SetupPages.twoEndedStation(pageFileUrl())));
        session.initialize(configuration);

        session.stations().setStation(west, true);
        session.stations().setPointName(west, "WestEnd");
        session.stations().setPointFlag(west, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setStation(middle, true);
        session.stations().setPointName(middle, "Middle");
        session.stations().setBarredArrivals(middle, new LinkedHashSet<>(Arrays.asList(barred)));
    }

    /** Test a Path pressed and the two squares clicked: what the strip says of the leg there and of the leg back. */
    private String[] testAPath(TileKey from, TileKey to) throws Exception
    {
        return legs(armed(), from, to);
    }

    /** An editor panel over this session with Test a Path pressed. */
    private AutonomyEditorPanel armed() throws Exception
    {
        AutonomyEditorPanel panel = new AutonomyEditorPanel(session, null, () -> { });

        ((javax.swing.AbstractButton) Reflect.get(AutonomyEditorPanel.class, panel, "testButton")).doClick();

        return panel;
    }

    /** The word for a leg's color: purple where only a hand send gets there (FR-221), else the leg's own. */
    private String colorOf(TileKey from, TileKey end, String ordinary)
    {
        boolean byHand = session.testPathForAutonomy(from, end) == null && session.testPath(from, end) != null;

        return I18n.t(byHand ? "autosetup.ui.testColorPurple" : ordinary);
    }

    /** The two squares clicked: what the strip says of the leg there and of the leg back. */
    private String[] legs(AutonomyEditorPanel panel, TileKey from, TileKey to) throws Exception
    {
        panel.tileClicked(from, session.getGraph().getTiles().get(from), false);
        panel.tileClicked(to, session.getGraph().getTiles().get(to), false);

        String said = ((javax.swing.JLabel) Reflect.get(AutonomyEditorPanel.class, panel, "hint")).getText();

        // The legs read out between the message's fixed words, so the claim holds in any language
        String shape = I18n.f("autosetup.ui.testBothWays", session.stations().describeTile(from), session.stations().describeTile(to),
            "\u0001", "\u0002", "\u0003", colorOf(from, to, "autosetup.ui.testColorYellow"),
            colorOf(to, from, "autosetup.ui.testColorAmber"));

        String before = shape.substring(0, shape.indexOf('\u0001'));
        String afterThere = shape.substring(shape.indexOf('\u0001') + 1, shape.indexOf('\u0002'));
        String beforeBack = shape.substring(shape.indexOf('\u0002') + 1, shape.indexOf('\u0003'));
        String afterBack = shape.substring(shape.indexOf('\u0003') + 1);

        assertTrue(said != null && said.contains(before), "the strip does not report the test: " + said);

        String rest = said.substring(said.indexOf(before) + before.length());

        String there = rest.substring(0, rest.indexOf(afterThere));
        String back = rest.substring(rest.lastIndexOf(beforeBack) + beforeBack.length(), rest.lastIndexOf(afterBack));

        return new String[] {there, back};
    }
}
