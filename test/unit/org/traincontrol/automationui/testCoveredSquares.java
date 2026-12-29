package org.traincontrol.automationui;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.Collections;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.model.ViewListener;
import support.AutonomyPanel;
import support.Components;
import support.LayoutSandbox;
import support.Reflect;
import support.Scenario;
import support.TileLengths;
import static org.testng.Assert.*;

/**
 * `CoveredSquares` on its own (FR-343).  What a standing train covers and blocks is claimed with trains in
 * `ui.testTheGreyAppearsAtIdleToo`, `regression.testTheOrangeIsDrawnWhereTheTailStopsAtTheSwitch` and
 * `core.testTheGreyNamesTheRoadOnADoubleCurve`.
 */
public class testCoveredSquares
{
    private static final TileKey STATION = new TileKey("only", 4, 2);

    /**
     * With no railway, or one where no train stands, nothing is orange or gray.
     *
     * MUTATION: in `routesCoveredByStandingTrains`, drop the test for no railway, and this fails.
     */
    @Test
    public void testNothingIsDrawnWhereNoTrainStands() throws Exception
    {
        AutonomySession session = oneStation("Platform");

        Layout empty = new Layout((ViewListener) Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) -> method.getReturnType() == boolean.class
                ? (Object) false : method.getReturnType() == int.class ? (Object) 0 : null));

        for (Layout railway : new Layout[] { null, empty })
        {
            assertTrue(session.covered().routesCoveredByStandingTrains(railway).isEmpty(), "orange with " + railway);
            assertTrue(session.tilesCoveredByStandingTrains(railway).isEmpty(), "orange with " + railway);
            assertTrue(session.covered().routesBlockedByStandingTrains(railway).isEmpty(), "gray with " + railway);
            assertTrue(session.covered().tilesBlockedByStandingTrains(railway).isEmpty(), "gray with " + railway);
        }
    }

    /**
     * A tail over a whole edge is drawn along that edge's road, its switch included, not from the places it claims.
     *
     * MUTATION: in `routesCoveredByStandingTrains`, do not keep a train's covered rails, and the switch has no road.
     */
    @Test
    public void testATailOverAnEdgeIsDrawnAlongItsRoad() throws Exception
    {
        try (Scenario junction = Scenario.open("single-switch"))
        {
            AutonomySession session = junction.getSession();

            TileLengths.measureEveryTileAs(session, 1);

            Layout railway = LayoutSandbox.builtWithNoTrains(junction.getModel(), session);
            Point platform = railway.getPoint("BranchPlatform");
            Locomotive train = junction.newTrain("Tail over the switch", 2397);

            platform.setLocomotive(train);
            platform.setArrivedFrom("W");
            platform.setArrivedAlong(null);
            train.setTrainLength(5);

            assertTrue(railway.edgesCoveredByStandingTrains().containsValue(train), "precondition: the tail covers no edge");

            assertEquals(session.covered().routesCoveredByStandingTrains(railway).get(junction.tile(5, 3)),
                Collections.singleton(new TileGraph.RouteId(1, 0)), "the road over the switch");
        }
    }

    /**
     * Why Not Moving?, asked on a railway's only station, names it as it was typed.
     *
     * MUTATION: in `EditorWhy.applyWhy`, escape the station's name before the sentence it goes into, and this fails.
     */
    @Test
    public void testWhyNotMovingNamesTheOnlyStationAsTyped() throws Exception
    {
        try (Scenario railway = Scenario.open("one-page"))
        {
            AutonomySession session = oneStation("Yard A & B > 1");

            railway.getModel().parseAuto(session.buildConfiguration());

            Layout layout = railway.getModel().getAutoLayout();

            layout.getPoint(session.getStationIndex().pointNamesAt(STATION).get(0)).setLocomotive(
                railway.newTrain("Only train", 2391));

            AutonomyEditorPanel panel = Components.onTheEventThread(() ->
            {
                AutonomyEditorPanel made = new AutonomyEditorPanel(session, null, () -> { });

                made.setLayoutSource(() -> layout);

                return made;
            });

            Object answers = AutonomyPanel.part(panel, "whyAnswers");

            Components.run(() -> Reflect.call(answers.getClass(), answers, "applyWhy", STATION,
                session.getGraph().getTiles().get(STATION)));

            assertTrue(AutonomyPanel.awaitWhy(panel, 60000), "no answer came");

            Components.drain(1);

            String said = AutonomyPanel.hintMarkup(panel);

            assertTrue(said.contains("(Yard A &amp; B &gt; 1)"), "the station's name is not written as typed: " + said);
        }
    }

    /** A setup of a sensor, track, and a station of this name along one row. */
    private static AutonomySession oneStation(String name) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram(STATION.getPage(), 8, 5, null, null);

        // A sensor, track, and the station's sensor along one row
        for (int x = 2; x <= 4; x++)
        {
            page.addComponent(x == 3 ? componentType.STRAIGHT : componentType.FEEDBACK, x, 2, 0, 0, x == 3 ? 0 : x,
                x == 3 ? 0 : x + 6, accessoryDecoderType.MM2, null);
        }

        page.setPageId("2");

        File folder = Files.createTempDirectory("fr343v").toFile();
        AutonomySession session = new AutonomySession(folder);

        folder.deleteOnExit();
        session.open(Collections.singletonList(page));
        session.initialize("Covered");
        session.stations().setStation(STATION, true);
        session.stations().setPointName(STATION, name);
        session.rebuild();

        return session;
    }
}
