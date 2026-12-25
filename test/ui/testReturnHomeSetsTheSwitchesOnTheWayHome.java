package ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Display;
import support.MainWindow;
import support.Restart;
import support.RouteListDoors;
import support.Settle;

/**
 * Return Home, pressed in the window, runs a train home through the turnout, and the turnout is left as the way home
 * set it (list 2's Return Home row: the switches).
 *
 * On the `single-switch` railway, simulated, with its track measured and its stations named on the diagram: a train put on BranchPlatform by hand, which makes
 * that platform its home, and then put on WestEnd.  Its way home is WestEnd, Approach and the turnout's branch.  The turnout is put the other
 * way first, so the run has something to set.
 *
 * MUTATION: in `Layout.loadReturnToHomeTimetable`, take out `staged.add(entry);`, and the train stays where it is and
 * the turnout as it was.
 *
 * @author Adam
 */
public class testReturnHomeSetsTheSwitchesOnTheWayHome
{
    private static final String TRAIN = "RH homeward train";

    private static final String HOME = "BranchPlatform";
    private static final String AWAY = "WestEnd";

    private static final long RUN_MS = 60000;

    /** The squares between the sensors, which carry the scenario's track lengths. */
    private static final int[][] BETWEEN = { {2, 3}, {4, 3}, {6, 3}, {5, 2} };

    /** The four stations' squares: WestEnd, Approach, BranchPlatform, MainPlatform. */
    private static final int[][] STATIONS = { {1, 3}, {3, 3}, {6, 2}, {7, 3} };

    private static Restart restart;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the window needs a display");

        restart = Restart.open(support.Scenario.folderFor("single-switch"));

        model = restart.getModel();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui.getActiveDiagramConfiguration(), "precondition: the scenario's setup did not load");

        // The track between the sensors measured, and each station showing its own name, which the scenario leaves to
        // the test, so the setup can be run
        final String page = model.getLayoutList().get(0);

        for (int[] square : BETWEEN)
        {
            ui.getAutonomySession().lengths().setTileLength(new TileKey(page, square[0], square[1]), 1);
        }

        for (int[] square : STATIONS)
        {
            TileKey station = new TileKey(page, square[0], square[1]);

            ui.getAutonomySession().captions().setCaption(station, station);
        }

        final String active = ui.getActiveDiagramConfiguration();

        Components.run(() -> ui.getAutonomyViewerPanel().load(active, false));

        Components.settle();

        assertNotNull(model.getAutoLayout(), "precondition: the scenario's setup did not load again");

        if (model.getLocByName(TRAIN) == null) model.newMM2Locomotive(TRAIN, 67);

        model.getLocByName(TRAIN).setPreferredSpeed(30);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null && model.getAutoLayout() != null) model.getAutoLayout().stopLocomotives();
        }
        finally
        {
            if (restart != null) restart.close();
        }
    }

    /**
     * Return Home brings the train to its home platform, and the turnout on its way reads as the way home set it.
     */
    @Test
    public void testReturnHomeRunsTheTrainHomeThroughTheTurnout() throws Exception
    {
        final List<Edge> way = runHome();

        for (Map.Entry<String, Accessory.accessorySetting> c : turnoutsSetOn(way).entrySet())
        {
            assertEquals(model.getAccessoryByName(c.getKey()).isSwitched(), Accessory.isThrow(c.getValue()), c.getKey()
                + " was not set " + c.getValue() + " by the run home along " + model.getAutoLayout().pathToString(way));
        }
    }

    /**
     * MT-1001 step 4: with Toggle specified routes ticked and only R1 listed, R1 switched off and R2 on by hand, Return
     * Home switches R1 on again and R2 off, as their right-click menus read once the train is home.
     *
     * MUTATION: leave the `applyAutonomyRouteActivations()` call out of `RunControl.takeTheClaim` and this fails.
     */
    @Test
    public void testReturnHomeHoldsToTheRouteListOverTheHandSwitches() throws Exception
    {
        RouteListDoors.HandSwitched.runAndRead(ui, true, "Return Home", () -> runHome());
    }

    /**
     * Puts the train on its home platform and then away, sets the turnouts on its way home the other way, presses Return
     * Home and waits for the train to be home and the run to rest; gives back the way it took.
     */
    private static List<Edge> runHome() throws Exception
    {
        final Layout railway = model.getAutoLayout();

        railway.setSimulate(true);
        Settle.simulate(railway);

        final Locomotive train = model.getLocByName(TRAIN);

        // Put on its home platform first, which makes it the train's home, then by hand on the far end
        final Point home = place(railway, HOME);

        assertEquals(railway.getHomeStations().get(train), home, "precondition: putting the train on " + HOME
            + " did not make it the train's home");

        final Point away = place(railway, AWAY);

        final List<Edge> way = railway.bfs(away, home, null);

        assertTrue(way != null && !way.isEmpty(), "precondition: there is no way from " + away.getName() + " home to "
            + home.getName());

        final Map<String, Accessory.accessorySetting> settings = turnoutsSetOn(way);

        assertTrue(!settings.isEmpty(), "precondition: the way home sets no turnout");

        for (Map.Entry<String, Accessory.accessorySetting> c : settings.entrySet())
        {
            model.getAccessoryByName(c.getKey()).setSwitched(!Accessory.isThrow(c.getValue()));
        }

        final AutonomySession session = ui.getAutonomySession();

        assertTrue(!session.checks().hasErrors(), "precondition: the setup cannot be run: " + session.checks().check());

        if (!model.getPowerState()) model.go();

        assertTrue(model.waitForPowerState(true, 10000), "precondition: the power is not on");

        // The Auto tab's Return Home button, saying what the operator reads on it
        final AbstractButton returnHome = MainWindow.part(ui, "returnHomeButton");

        assertEquals(Components.onTheEventThread(returnHome::getText), I18n.t("ui.main.returnHome"),
            "the window's Return Home does not say so");

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(returnHome::isEnabled), RUN_MS), "precondition:"
            + " Return Home is not offered: " + Components.onTheEventThread(returnHome::getToolTipText));

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.select(returnHome);

            Components.press(returnHome);

            assertTrue(Components.waitFor(() -> home.equals(railway.getLocomotiveLocation(train))
                && railway.getActiveLocomotives().isEmpty(), RUN_MS), "Return Home did not bring the train home to "
                + home.getName() + "; it is at " + railway.getLocomotiveLocation(train) + ", and the window said "
                + answering.asked());
        }

        // Return Home looks who is home after the run: a train moved before that is reported as not home (OB-743)
        assertTrue(Settle.gracefully(railway, Settle.PATIENCE_MS)
            && Settle.until(() -> !railway.isStagingInProgress(), Settle.PATIENCE_MS), "the run home did not come to rest");

        return way;
    }

    /** What each turnout on a way is set to by a run along it. */
    private static Map<String, Accessory.accessorySetting> turnoutsSetOn(List<Edge> way)
    {
        final Map<String, Accessory.accessorySetting> settings = new LinkedHashMap<>();

        for (Edge e : way) settings.putAll(e.getConfigCommands());

        return settings;
    }

    /**
     * Puts the train by hand on the first copy of the named station, by name, that takes it.
     */
    private static Point place(Layout railway, String station)
    {
        List<Point> copies = new ArrayList<>();

        for (Point p : railway.getPoints())
        {
            if (p.getName().startsWith(station) && p.isDestination()) copies.add(p);
        }

        copies.sort(java.util.Comparator.comparing(Point::getName));

        for (Point p : copies)
        {
            if (railway.moveLocomotive(TRAIN, p.getName(), false)) return p;
        }

        throw new AssertionError("precondition: the train could not be put on " + station + "; its copies are " + copies);
    }
}
