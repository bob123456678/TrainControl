package org.traincontrol.automationui;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.Collections;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.model.ViewListener;
import static org.testng.Assert.*;

/**
 * `CoveredSquares` on its own (FR-343).  What a standing train covers and blocks is claimed with trains in
 * `ui.testTheGreyAppearsAtIdleToo`, `regression.testTheOrangeIsDrawnWhereTheTailStopsAtTheSwitch` and
 * `core.testTheGreyNamesTheRoadOnADoubleCurve`.
 */
public class testCoveredSquares
{
    /**
     * With no railway, or one where no train stands, nothing is orange or gray.
     *
     * MUTATION: in `routesCoveredByStandingTrains`, drop the test for no railway, and this fails.
     */
    @Test
    public void testNothingIsDrawnWhereNoTrainStands() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("only", 8, 5, null, null);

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
        session.stations().setStation(new TileKey(page.getName(), 4, 2), true);
        session.rebuild();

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
}
