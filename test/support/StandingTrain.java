package support;

import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * One train standing alone on a named station of a frozen railway, for claims about what the setup keeps of it, and the
 * doors such a claim reloads and reads the setup through.  Not a test.
 */
public final class StandingTrain
{
    private StandingTrain()
    {
    }

    /** The square the store names so; fails when the railway has none. */
    public static TileKey squareNamed(AutonomySession session, String name)
    {
        for (TileKey key : session.getStore().getNamedTiles())
        {
            if (name.equals(session.getStore().getPointName(key))) return key;
        }

        throw new AssertionError("this railway has no " + name);
    }

    /** Takes every train off the railway and stands this one on the first copy of the square that takes it, in the setup too. */
    public static void standOn(MarklinControlStation model, AutonomySession session, String train, TileKey square)
        throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            Layout railway = model.getAutoLayout();

            railway.getPoints().stream().filter(p -> p.getCurrentLocomotive() != null)
                .forEach(p -> railway.moveLocomotive(null, p.getName(), true));

            session.stations().facingsFor(square).keySet().stream().map(railway::getPoint).filter(p -> p != null).findFirst()
                .ifPresent(p -> railway.moveLocomotive(train, p.getName(), false));

            session.trains().placeLocomotive(square, train);
        });

        if (model.getAutoLayout().getLocomotiveLocation(model.getLocByName(train)) == null)
        {
            throw new AssertionError("precondition: " + train + " could not be stood on " + square);
        }
    }

    /** A train neither the setup nor the railway has standing anywhere; fails when every one stands somewhere. */
    public static String standingNowhere(MarklinControlStation model, AutonomySession session)
    {
        for (String name : model.getLocList())
        {
            if (!session.trains().placementsAutonomyWillWrite().containsValue(name)
                && model.getAutoLayout().getLocomotiveLocation(model.getLocByName(name)) == null) return name;
        }

        throw new AssertionError("precondition: every locomotive is placed");
    }

    /** Loads a configuration without folding the running layout into it first, answering yes to what it asks. */
    public static void reloadWithoutFolding(TrainControlUI ui, String configuration) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(configuration, false, false));

            Components.settle();
            Components.settle();
        }
    }

    /**
     * Sends one standing train off along a path it would be misread on: one whose destination is the point of the path
     * the layout's own order meets last.  It waits on a sensor nothing sets, so it stays under way holding every point
     * of its path.  Returns its name, where it set off, where it is bound, and the thread driving it.
     */
    public static Object[] dispatchATrain(TrainControlUI ui, String notThis) throws Exception
    {
        final org.traincontrol.automation.Layout railway = ui.getModel().getAutoLayout();

        final List<org.traincontrol.automation.Point> order = new ArrayList<>(railway.getPoints());

        for (org.traincontrol.automation.Point standing : order)
        {
            final org.traincontrol.base.Locomotive train = standing.getCurrentLocomotive();

            if (train == null || train.getName().equals(notThis)) continue;

            for (final List<org.traincontrol.automation.Edge> path : railway.getPossiblePaths(train, false))
            {
                if (path == null || path.isEmpty()) continue;

                org.traincontrol.automation.Point from = path.get(0).getStart();
                org.traincontrol.automation.Point bound = path.get(path.size() - 1).getEnd();

                org.traincontrol.automation.Point last = from;

                for (org.traincontrol.automation.Edge e : path)
                {
                    if (order.indexOf(e.getEnd()) > order.indexOf(last)) last = e.getEnd();
                }

                if (last != bound || !bound.isDestination() || from == bound) continue;

                Thread driving = new Thread(() -> railway.executePath(path, train, 30, null), "dispatched by the claim");

                driving.setDaemon(true);
                driving.start();

                long until = System.currentTimeMillis() + 60000;

                while (!railway.getActiveLocomotives().containsKey(train) && driving.isAlive()
                    && System.currentTimeMillis() < until)
                {
                    Thread.sleep(50);
                }

                Thread.sleep(1000);

                if (railway.getActiveLocomotives().containsKey(train) && driving.isAlive())
                {
                    return new Object[] {train.getName(), from.getName(), bound.getName(), driving};
                }

                driving.interrupt();
            }
        }

        throw new AssertionError("precondition: no standing train of his could be sent along a path the old reading"
            + " misplaces it on");
    }

    /**
     * A path of two legs or more away from a standing train, not under way, on a split square whose recorded side has a
     * copy of its own other than the one it stands on; null if there is none.  The train stands at its first edge's start.
     */
    public static List<org.traincontrol.automation.Edge> aPathAwayFromASplitSquare(AutonomySession session,
        org.traincontrol.automation.Layout railway)
    {
        for (org.traincontrol.automation.Point p : railway.getPoints())
        {
            org.traincontrol.base.Locomotive l = p.getCurrentLocomotive();

            if (l == null || p.getArrivedFrom() == null || railway.runs().isAlreadyUnderway(l)) continue;

            TileKey square = session.getStationIndex().squareOf(p.getName());

            if (square == null) continue;

            org.traincontrol.automationui.TilePorts.Side came = null;

            for (org.traincontrol.automationui.TilePorts.Side s : org.traincontrol.automationui.TilePorts.Side.values())
            {
                if (s.name().equals(p.getArrivedFrom())) came = s;
            }

            if (came == null) continue;

            org.traincontrol.automation.Point target = session.trains().copyFacing(square, came, railway);

            if (target == null || target == p) continue;

            for (List<org.traincontrol.automation.Edge> candidate : railway.getPossiblePaths(l, false))
            {
                if (candidate != null && candidate.size() >= 2 && candidate.get(0).getStart() == p) return candidate;
            }
        }

        return null;
    }

    /** A clear path a standing train may be sent along by hand with nothing asked: its end turns no train round. */
    public static List<org.traincontrol.automation.Edge> aPathThatAsksNothing(TrainControlUI ui)
    {
        final org.traincontrol.automation.Layout railway = ui.getModel().getAutoLayout();
        final AutonomySession session = ui.getAutonomySession();

        for (org.traincontrol.automation.Point from : railway.getPoints())
        {
            final org.traincontrol.base.Locomotive train = from.getCurrentLocomotive();

            if (train == null) continue;

            for (List<org.traincontrol.automation.Edge> path : railway.getPossiblePaths(train, false))
            {
                org.traincontrol.automation.Point end = path.get(path.size() - 1).getEnd();

                if (!end.isTerminus() && !end.isReversing() && railway.isPathClear(path, train, false)
                    && !session.stations().isMayTurn(session.stations().tileForPointName(end.getName()))) return path;
            }
        }

        throw new AssertionError("precondition: no train can be sent anywhere without a question");
    }

    /** How many points of the railway hold this train. */
    public static int pointsHeldBy(org.traincontrol.automation.Layout railway, org.traincontrol.base.Locomotive train)
    {
        int held = 0;

        for (org.traincontrol.automation.Point p : railway.getPoints())
        {
            if (p.getCurrentLocomotive() == train) held++;
        }

        return held;
    }

    /** Moves a standing train by hand to an empty station it can drive home from, so Return Home has a plan. */
    public static void aTrainAwayFromHome(TrainControlUI ui) throws Exception
    {
        final org.traincontrol.automation.Layout railway = ui.getModel().getAutoLayout();

        for (org.traincontrol.automation.Point from : railway.getPoints())
        {
            for (org.traincontrol.automation.Point to : railway.getPoints())
            {
                if (from.getCurrentLocomotive() != null && to.isDestination() && to.isActive()
                    && to.getCurrentLocomotive() == null && !to.isSamePlaceAs(from) && railway.bfs(to, from, null) != null)
                {
                    final String train = from.getCurrentLocomotive().getName();

                    SwingUtilities.invokeAndWait(() -> railway.moveLocomotive(train, to.getName(), false));
                    return;
                }
            }
        }

        fail("precondition: no train on his railway can be moved where it could drive home from");
    }

    /**
     * Leaves a new train where a stopped run would, on a free station the setup does not name it on; answers {the
     * configuration, the square}.
     */
    public static String[] leaveATrainWhereARunWould(MarklinControlStation model, TrainControlUI ui, String train)
        throws Exception
    {
        final String active = ui.getAutonomySession() == null ? null
            : ui.getAutonomySession().getStore().getActiveConfiguration();

        assertNotNull(active, "precondition: the test layout's setup has no active configuration");

        SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(active, false));

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(ui::getActiveDiagramConfiguration) != null,
            30000), "precondition: the configuration " + active + " did not load");

        Components.settle();

        model.newMM2Locomotive(train, 78);

        final String[] square = new String[1];

        SwingUtilities.invokeAndWait(() ->
        {
            Layout running = model.getAutoLayout();

            for (Point point : running.getPoints())
            {
                if (point.isDestination() && !point.isOccupied())
                {
                    point.setLocomotive(model.getLocByName(train));

                    square[0] = String.valueOf(ui.getAutonomySession().stations().tileForPointName(point.getName()));

                    break;
                }
            }
        });

        assertNotNull(square[0], "precondition: the running layout has no free station to leave a train on");

        assertFalse(model.getAutoLayout().isRunning(), "precondition: the railway is not at rest");

        return new String[] {active, square[0]};
    }

    /** Takes a train `leaveATrainWhereARunWould` left off the railway and out of the database. */
    public static void takeTheTrainAway(MarklinControlStation model, String train) throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.isOccupied() && train.equals(point.getCurrentLocomotive().getName())) point.setLocomotive(null);
            }
        });

        model.deleteLoc(train);
    }

    /** Every square the active configuration stands a train on, with the train's name. */
    public static java.util.Map<String, String> placements(AutonomySession session)
    {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        String active = session.getStore().getActiveConfiguration();
        org.json.JSONObject configuration = active == null ? null : session.getStore().getConfiguration(active);
        org.json.JSONObject points = configuration == null ? null : configuration.optJSONObject("points");

        if (points == null) return out;

        for (String key : points.keySet())
        {
            org.json.JSONObject extras = points.optJSONObject(key);
            org.json.JSONObject standing = extras == null ? null : extras.optJSONObject("loc");
            String name = standing == null ? "" : standing.optString("name", "");

            if (!name.trim().isEmpty()) out.put(key, name);
        }

        return out;
    }
}
