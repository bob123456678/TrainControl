package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.base.Locomotive;
import support.TileLengths;
import support.TrackPlan;

/**
 * The route-wide room rule leaves no train with nowhere to go (MT-333): this asks the door the operator asks,
 * `Layout.getPossiblePaths(loc, true)`, from every square a train can stand on, for each of the census's six lengths,
 * on a railway with nothing else on it.  Both numbers are ZERO, and that is the claim.  A train with no destination is
 * one autonomy never dispatches and a Return Home that reports `NO_PLAN_FOUND`.
 *
 * Read against a copy of `test/layouts/live-snapshot`, with only its three tight squares measured, at one unit.
 *
 * @author Adam
 */
public class testWhichSquaresTheRoomRuleClosesOff
{
    /**
     * (square, length) pairs that had somewhere to go before the ruling (MT-333) and have nowhere after it.  A pin, not
     * an endorsement: nobody changes the number without saying so.
     */
    private static final int CLOSED_BY_THE_RULING = 0;

    /**
     * (square, length) pairs that offer a train nothing at all where a one-unit train has somewhere to go, so the
     * square is closed by the room rule rather than by the shape of the track.
     */
    private static final int STRANDED = 0;

    /**
     * How many routes between one pair the search will look at: "this square offers the train nothing" is a claim about
     * EVERY route out of it, so a cap that binds reports a square closed that is not.  The order of the routes differs
     * between JVMs, so 150 leaves five times the deepest pair measured.
     */
    private static final int ROUTE_CAP = 150;

    private static final List<Integer> LENGTHS = Arrays.asList(1, 2, 3, 4, 5, 6);

    private static support.Scenario scenario;

    /** The railway, with no train on it but the probe. */
    private static Layout built;

    private static final List<Point> STATIONS = new ArrayList<>();

    /** One train, given each length in turn. */
    private static Locomotive probe;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // The frozen copy, not the railway he is operating (OB-111): every figure below is a measurement of the lengths
        // on the railway it opens, and his live one moves as he works.
        scenario = support.Scenario.open("live-snapshot");

        // A new locomotive cannot reverse, which is the train these figures were measured with.
        probe = scenario.newTrain("stranding probe", 82);
        probe.setReversible(false);

        // The tight squares are set here, not read from the fixture, and his station sizes come off: a rule about room
        // says nothing on a railway with room to spare, and it is not a claim about what his track measures.
        TileLengths.measureOnlyTheTightSquares(scenario.getSession(), 1);
        scenario.getSession().lengths().clearEveryMaxTrainLength();

        built = support.LayoutSandbox.builtWithNoTrains(scenario.getModel(), scenario.getSession());

        for (Point point : built.getPoints())
        {
            if (point.isDestination()) STATIONS.add(point);
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    @Test
    public void testHowManySquaresTheRulingClosedCompletely() throws Exception
    {
        Map<String, String> closedByTheRuling = new TreeMap<>();

        for (Point from : STATIONS)
        {
            Map<Integer, Integer> berthOnly = new TreeMap<>();
            Map<Integer, Integer> routeWide = new TreeMap<>();

            for (Point to : STATIONS)
            {
                if (from.equals(to)) continue;

                List<List<Edge>> routes = TrackPlan.routesBetween(built, from, to, ROUTE_CAP);

                for (Integer units : LENGTHS)
                {
                    probe.setTrainLength(units);

                    if (routes.stream().anyMatch(route -> theBerthHoldsTheProbe(route))) berthOnly.merge(units, 1, Integer::sum);

                    if (routes.stream().anyMatch(route -> TrainFit.whyTooLongForThisRoute(route, probe) == null))
                    {
                        routeWide.merge(units, 1, Integer::sum);
                    }
                }
            }

            for (Integer units : berthOnly.keySet())
            {
                if (routeWide.containsKey(units)) continue;

                closedByTheRuling.put(units + "-unit at " + from.getName(),
                    berthOnly.get(units) + " destinations before the ruling, 0 after");
            }
        }

        System.out.println("### squares the ruling of 2026-09-09 closed completely");
        System.out.println("  " + closedByTheRuling);

        // Pinned, not required to be zero: whether this is the railway Adam wants is his to say (the remedy is a tape
        // measure on three tiles), and what must not happen is the number moving without anybody noticing.
        assertEquals(closedByTheRuling.size(), CLOSED_BY_THE_RULING,
            closedByTheRuling.size() + " (square, length) pairs had somewhere to go under the"
            + " berth-only rule and have nowhere under Adam's ruling of 2026-09-09, against the "
            + CLOSED_BY_THE_RULING + " measured when it was made. Over the same routes, so the"
            + " difference is the ruling and nothing else: " + closedByTheRuling);
    }

    /** The rule before the ruling: the station takes the probe, and the measured room there, if any, holds it. */
    private static boolean theBerthHoldsTheProbe(List<Edge> route)
    {
        Integer room = TrainFit.measuredRoomAtTheEndOf(route, probe);

        return route.get(route.size() - 1).getEnd().validateTrainLength(probe)
            && (room == null || probe.getTrainLength() <= room);
    }

    /**
     * Which squares offer a train of each length nothing at all, on an empty railway: the number to read beside the
     * journey census.
     */
    @Test
    public void testWhichSquaresOfferALongTrainNothingAtAll() throws Exception
    {
        Map<Integer, Integer> offeredByLength = new TreeMap<>();
        Map<Integer, Integer> deadEnds = new TreeMap<>();
        Map<String, Integer> stranded = new TreeMap<>();

        for (Point start : STATIONS)
        {
            // Off where it stood before, as moving a train to a square takes it off every other
            assertTrue(built.moveLocomotive(probe.getName(), start.getName(), false),
                "precondition: the probe could not be stood at " + start.getName());

            int shortTrainReach = 0;

            for (Integer units : LENGTHS)
            {
                probe.setTrainLength(units);

                int offered = support.Scenario.endsOffered(built, probe).size();

                offeredByLength.merge(units, offered, Integer::sum);
                deadEnds.merge(units, offered == 0 ? 1 : 0, Integer::sum);

                if (units == 1) shortTrainReach = offered;

                // Stranded BY THE ROOM RULE, not by the shape of the railway: a square that offers a one-unit train
                // nothing offers nobody anything.
                if (offered == 0 && shortTrainReach > 0) stranded.put(units + "-unit at " + start.getName(), shortTrainReach);
            }
        }

        System.out.println("### where a train may go, by length, on an empty railway");
        System.out.println("  squares a train can stand on   : " + STATIONS.size());
        System.out.println("  destinations offered in total  : " + offeredByLength);
        System.out.println("  squares offering NOTHING       : " + deadEnds);
        System.out.println("  stranded (a 1-unit train could): " + stranded);

        assertTrue(offeredByLength.get(1) > 0,
            "a one-unit train is offered nothing anywhere on this railway, so the comparison below"
            + " is between two trains that both go nowhere and says nothing");

        assertEquals(stranded.size(), STRANDED,
            stranded.size() + " (square, length) pairs offer a train NOTHING AT ALL where a one-unit"
            + " train standing on the same square is offered somewhere to go, against the " + STRANDED
            + " measured when the ruling was made: " + stranded
            + ".  A train with no destination is a train autonomy will never move and a Return Home"
            + " that reports NO_PLAN_FOUND. This is the number to read beside"
            + " core.testTheRoomRuleCensusOnTheRealLayout's: a third of journeys refused evenly"
            + " strands nobody, and a third refused at the squares on every road out strands"
            + " everybody standing there");
    }
}
