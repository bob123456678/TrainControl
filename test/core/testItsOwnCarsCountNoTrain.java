package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RunControl;
import org.traincontrol.base.Locomotive;
import support.Components;

/**
 * Skip Missed Sensors (FR-320) on the frozen railway: a train setting off from LowerParkingOuter with its last cars over
 * LowerBack's sensor, 2005, on a route that comes round to LowerBack, is not recorded there when its next axle trips it.
 */
public class testItsOwnCarsCountNoTrain
{
    /**
     * Long enough to reach back over 2005, whether it came in over it or was put there by hand, its own cars move nothing
     * and free nothing.
     *
     * MUTATION: look ahead at the sensors its length reaches behind the start, and the train is recorded at LowerBack with
     * the route free behind it.
     */
    @Test
    public void testATrainSettingOffIsNotCountedByItsOwnCars() throws Exception
    {
        final boolean countingWas = Layout.COUNT_LATER_SENSORS, validatingWas = Layout.PATH_INTEGRITY_VALIDATION;

        support.Scenario s = support.Scenario.openSimulated("live-snapshot");

        try
        {
            Layout rail = s.build();

            for (Point p : rail.getPoints()) p.setLocomotive(null);

            rail.setSimulate(false);
            rail.setAtomicRoutes(true);
            rail.setMinDelay(0);
            rail.setMaxDelay(0);
            Layout.PATH_INTEGRITY_VALIDATION = false;
            Layout.COUNT_LATER_SENSORS = true;

            Locomotive train = s.newTrain("FR-320 cars", 61), other = s.newTrain("FR-320 other", 62);

            Point start = rail.getPoint("LowerParkingOuter"), back = rail.getPoint("LowerBack");
            Edge cameBy = rail.getEdge("LowerBack", "LowerParkingOuter");

            assertNotNull(cameBy, "precondition: no rail from LowerBack to LowerParkingOuter");

            // The longest train the route takes, on a rail it is as long as
            train.setTrainLength(4);
            cameBy.setLength(4);

            for (boolean driven : new boolean[] {true, false})
            {
                start.setLocomotive(train);

                if (driven)
                {
                    start.setArrivedFrom(rail.standingTrains().entrySideOf(cameBy, start));
                    start.setArrivedAlong(Arrays.asList(cameBy));
                }

                List<Edge> path = rail.getPossiblePaths(train, false).stream()
                    .filter(p -> p.get(p.size() - 1).getEnd() == back && p.size() > 2)
                    .min(java.util.Comparator.comparingInt(List::size)).orElse(null);

                assertNotNull(path, "precondition: no route from LowerParkingOuter round to LowerBack");

                AtomicReference<Boolean> arrived = new AtomicReference<>();
                Thread run = new Thread(() -> arrived.set(rail.executePath(path, train, 30, null)), "own cars");
                run.setDaemon(true);
                run.start();

                assertTrue(Components.waitFor(() -> train.getSpeed() > 0, 8000), "precondition: not sent: " + Layout.getLastError());

                // The gap before the next axle, longer than a sensor must read clear
                assertFalse(Components.waitFor(() -> !run.isAlive(), 400), "precondition: the run ended by itself");
                s.getModel().setFeedbackState(back.getS88(), true);

                assertFalse(Components.waitFor(() -> !run.isAlive(), 1000), "its own cars on LowerBack's sensor brought it in"
                    + (driven ? ", come in over it" : ", put there by hand"));
                assertEquals(rail.getReachedMilestones(train), Collections.singletonList(start), "its own cars moved it on");

                List<String> free = new ArrayList<>();

                for (Edge e : path) if (!e.isOccupied(other)) free.add(e.getName());

                assertEquals(free, Collections.emptyList(), "track of its route is free for another train");

                // Ended, for the next way it may have come there
                s.getModel().setFeedbackState(back.getS88(), false);
                rail.stopEveryTrainWhereItIs();
                rail.runs().endTheStoppedJourneys();
                run.join(5000);

                for (Point p : rail.getPoints()) p.setLocomotive(null);
            }
        }
        finally
        {
            Layout.COUNT_LATER_SENSORS = countingWas;
            Layout.PATH_INTEGRITY_VALIDATION = validatingWas;
            RunControl.retireEveryLayout();
            s.close();
        }
    }
}
