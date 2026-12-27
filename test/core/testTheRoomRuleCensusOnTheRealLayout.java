package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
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
 * The section 5c census (`behaviour/tail.md`) as something that can be run: across every ordered station pair and each
 * of six train lengths, the journeys the widened track-room rule (MT-262) NEWLY refuses, and where they arrive.
 *
 * Runs on a copy of `test/layouts/live-snapshot`, with only its three tight squares measured, at one unit, so every
 * figure is what a rule about room does on a railway with no room, not a survey of his track.
 *
 * @author Adam
 */
public class testTheRoomRuleCensusOnTheRealLayout
{
    /**
     * Pins `behaviour/tail.md` section 5c, over the snapshot's 37 destination Points: if a number moves, the railway or
     * the rule has changed.
     */
    private static final int ORDERED_PAIRS = 1332;
    /**
     * Pairs with a route, and the newly refused journeys among them: `Layout.bfs` does not extend a route through a
     * terminus that is not its end (OB-229).
     */
    private static final int PAIRS_WITH_A_PATH = 956;
    private static final int NEWLY_REFUSED = 505;

    /** The census's six lengths, one train each. */
    private static final List<Integer> LENGTHS = Arrays.asList(1, 2, 3, 4, 5, 6);

    /**
     * Where every newly refused journey arrives, and the room measured behind each: the berths `behaviour/tail.md`
     * section 5c names, by their split copies.  BottomMainC is a compulsory turn that builds to a terminus.
     */
    private static final Set<String> BERTHS = new TreeSet<>(Arrays.asList(
        "BottomMainA (eastbound)", "BottomMainB (eastbound)", "BottomMainPost (northbound)"));

    private static support.Scenario scenario;

    private static Layout built;

    /** The census's own trains, shortest first, not a reading of Adam's database. */
    private static final List<Locomotive> TRAINS = new ArrayList<>();

    /** The destinations it runs over, in name order. */
    private static List<Point> stations;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // The frozen copy, not the railway he is operating: a clean checkout must measure the same railway.
        scenario = support.Scenario.open("live-snapshot");

        for (int units : LENGTHS)
        {
            TRAINS.add(scenario.newTrain("census " + units + "-unit", 51 + units));
            TRAINS.get(TRAINS.size() - 1).setTrainLength(units);
        }

        // The tight squares are set here, not read from the fixture, and his station sizes come off: a rule about room
        // says nothing on a railway with room to spare.
        TileLengths.measureOnlyTheTightSquares(scenario.getSession(), 1);
        scenario.getSession().lengths().clearEveryMaxTrainLength();

        built = scenario.build();

        stations = built.getPoints().stream().filter(Point::isDestination)
            .sorted((a, b) -> a.getName().compareTo(b.getName())).collect(Collectors.toList());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /**
     * The census, printed and pinned.
     *
     * MUTATION, run: answering `false` from `newlyRefuses` unless the destination is a terminus or a reversing point
     * (the fence before MT-262) takes the count to 0 and empties the berth list.
     */
    @Test
    public void testTheCensusIsWhatSection5bSays() throws Exception
    {
        Census census = run();

        // Printed as well as asserted: re-measuring is the point.
        System.out.println("### section 5c census, re-measured");
        System.out.println("  ordered station pairs   : " + census.orderedPairs);
        System.out.println("  of those, with a path   : " + census.pairsWithAPath);
        System.out.println("  train lengths asked     : " + census.lengths);
        System.out.println("  journeys newly refused  : " + census.newlyRefused);
        System.out.println("  arriving at             : " + census.berths);

        // WHAT A REFRESH OF THE SNAPSHOT CHANGES (FR-136): the figures, all of them, in one sentence a failure ends with.
        String refresh = "  If live-snapshot was refreshed on purpose, set in this class ORDERED_PAIRS = "
            + census.orderedPairs + ", PAIRS_WITH_A_PATH = " + census.pairsWithAPath + ", NEWLY_REFUSED = "
            + census.newlyRefused + " and BERTHS = " + census.berths.keySet()
            + ", and NEWLY_REFUSED in docs/reference/behaviour.md section 5c";

        assertEquals(census.lengths, LENGTHS,
            "the census ran over " + census.lengths + " rather than " + LENGTHS
            + ".  These are this class's OWN trains now, not a reading of Adam's database, so this is"
            + " a broken fixture rather than a railway that has changed - and the count below would be"
            + " over a different set of journeys either way");

        assertEquals(census.orderedPairs, ORDERED_PAIRS,
            "this railway now has " + census.orderedPairs + " ordered station pairs on it rather than "
            + ORDERED_PAIRS + ", so every number below is over a different population." + refresh);

        assertEquals(census.pairsWithAPath, PAIRS_WITH_A_PATH,
            census.pairsWithAPath + " of those pairs can be routed, against " + PAIRS_WITH_A_PATH
            + " when this was measured.  A large drop is a railway that has come apart rather than a"
            + " rule that has changed." + refresh);

        assertEquals(census.newlyRefused, NEWLY_REFUSED,
            census.newlyRefused + " journeys are newly refused by the widened room rule, against "
            + NEWLY_REFUSED + " when behaviour.md section 5c was written.  That section states this"
            + " number and reasons from it - that the widening refuses the journeys Adam asked to have"
            + " refused, at the squares he was looking at, and not a wider set - so update it there"
            + " and here together, or the document is describing a railway that no longer exists." + refresh);

        assertEquals(census.berths.keySet(), BERTHS,
            "the newly refused journeys now arrive at " + census.berths.keySet() + " rather than at "
            + BERTHS + ".  This is the load-bearing half of section 5c: every"
            + " refusal the widening adds lands on one of the four berths Adam named himself, each"
            + " with ONE measured unit of room behind it.  A fifth berth appearing means the rule has"
            + " started refusing somewhere he was not looking at." + refresh);

        for (Map.Entry<String, Integer> berth : census.berths.entrySet())
        {
            assertEquals(berth.getValue(), Integer.valueOf(1),
                berth.getKey() + " now measures " + berth.getValue() + " units of room rather than the"
                + " ONE section 5c records - \"bottommainb, which has a length of 1 leading up to its"
                + " switch\"");
        }
    }

    /**
     * Journeys refused on the way though the berth has room: every route to it turns at a square too short.  Banded
     * (counts move about two per cent between JVMs, since `bfs` returns SOME route); the ceiling catches the
     * pass-through check coming back.  Zero here.  The census cannot catch the ruling being taken out (its loop is a
     * replica); `core.testATrainIsJudgedOnlyWhereItStops` and `core.testNonReversibleTrains` hold it.
     */
    private static final int REFUSED_ON_THE_WAY_AT_LEAST = 0;

    /** The other end of the band; see `REFUSED_ON_THE_WAY_AT_LEAST`. */
    private static final int REFUSED_ON_THE_WAY_AT_MOST = 10;

    /**
     * Route-journeys refused at a square the train turns at (Adam's reversal bound), counted per ROUTE and so banded as
     * above.  Zero on this railway: its one-way marks took away the turn-backs; `core.testNonReversibleTrains` and
     * `core.testATrainIsJudgedOnlyWhereItStops` hold it.
     */
    private static final int AT_A_TURN_AT_LEAST = 0;

    /** The other end of that band; see `AT_A_TURN_AT_LEAST`. */
    private static final int AT_A_TURN_AT_MOST = 40;

    /**
     * Journeys refused at the destination, what the rule did before the ruling, over the snapshot's 956 routable pairs.
     */
    private static final int REFUSED_AT_THE_BERTH = 850;

    /**
     * The squares that refuse on the way: none, so any square appearing here is the rule refusing somewhere Adam was
     * not looking (see `REFUSED_ON_THE_WAY_AT_LEAST`).
     */
    private static final List<String> ON_THE_WAY = Arrays.asList();

    /**
     * How many routes per destination the census looks at. "Is this train refused" is a question about ALL of them, so
     * a cap that binds is a wrong answer; `testNoPairHitTheRouteCap` says it never does.
     */
    private static final int ROUTE_CAP = 150;

    /**
     * What Adam's ruling that "will the train fit" applies everywhere on the way, not only at the destination, costs on
     * top of the census above (*"This should only apply if lengths are specified."*).  A train is refused a destination
     * when every route to it refuses (as `getPossiblePaths` does), so this asks every route.  The track rule is asked
     * directly, by prefix, not through `whyTooLongForThisRoute`, whose station-capacity rule is a different rule.
     */
    @Test
    public void testWhatTheRouteWideRuleCostsOnTopOfIt() throws Exception
    {
        int pairs = 0;
        int refusedAtTheBerth = 0;
        int refusedOnTheWay = 0;

        // What the reversal bound costs on this railway: the berth beyond the turn and the track the train waits on
        // while turning.
        int refusedAtATurn = 0;

        // Counted per ROUTE, and a measure of the condition rather than the rule: refusals the walk would make with
        // only the start of the route to stop it.
        int offTheEndOfTheRoute = 0;

        Map<String, Integer> squares = new TreeMap<>();

        for (Point from : stations)
        {
            for (Point to : stations)
            {
                if (from.equals(to)) continue;

                List<List<Edge>> routes = TrackPlan.routesBetween(built, from, to, ROUTE_CAP);

                if (routes.isEmpty()) continue;

                pairs++;

                for (Locomotive train : TRAINS)
                {
                    boolean someBerthAdmits = false;
                    boolean someRouteAdmits = false;

                    Map<String, Integer> refusedBy = new TreeMap<>();

                    for (List<Edge> route : routes)
                    {
                        if (!isTooLongAtTheEndOf(route, train)) someBerthAdmits = true;

                        // The production rule, asked as production asks it: the berth on the whole route behind it, a
                        // square on the way only where a switch bounds it.
                        String where = null;

                        for (int i = 0; i < route.size(); i++)
                        {
                            boolean last = i == route.size() - 1;

                            List<Edge> prefix = route.subList(0, i + 1);

                            // A square the train turns at is judged like a berth, as `whyTooLongForThisRoute` asks
                            // `comesToRest`; one it only passes is not asked at all (MT-333).
                            boolean comesToRest = last || route.get(i).getEnd().isReversing();

                            if (!comesToRest || !isTooLongAtTheEndOf(prefix, train)) continue;

                            if (!last) refusedAtATurn++;

                            where = route.get(i).getEnd().getName();

                            refusedBy.put(where, TrainFit.measuredRoomAtTheEndOf(prefix, train));

                            break;
                        }

                        if (where == null) someRouteAdmits = true;

                        // What the rule would cost without the switch condition: a prefix reaching back to the start of
                        // the route measures nothing, so counting the difference shows the condition is load-bearing.
                        for (int i = 0; i < route.size() - 1; i++)
                        {
                            if (!isTooLongAtTheEndOf(route.subList(0, i + 1), train)) continue;

                            // No switch lies in the route up to this edge, so the refusal is a prefix with nothing
                            // behind it and not the rule
                            if (route.stream().limit(i + 1).noneMatch(Edge::crossesASwitch)) offTheEndOfTheRoute++;

                            break;
                        }
                    }

                    if (!someBerthAdmits)
                    {
                        refusedAtTheBerth++;

                        continue;
                    }

                    if (someRouteAdmits) continue;

                    refusedOnTheWay++;

                    // Every square that refused, over every route, not the first the search reached: that is the list
                    // to measure.
                    squares.putAll(refusedBy);
                }
            }
        }

        System.out.println("### what ruling 1b costs, re-measured");
        System.out.println("  routable pairs             : " + pairs);
        System.out.println("  journeys asked             : " + (pairs * TRAINS.size()));
        System.out.println("  refused at the berth       : " + refusedAtTheBerth);
        System.out.println("  refused only on the way    : " + refusedOnTheWay);
        System.out.println("  squares that refuse, by name: " + squares);
        System.out.println("  refusals the unbounded walk would have added: "
            + offTheEndOfTheRoute);
        System.out.println("  refusals at a square the train turns at: " + refusedAtATurn);

        // Asserted, not only printed (`behaviour/length.md` section 5a: every refusal this ruling adds is bounded by a
        // switch).  This measures the railway, not the guard: the loop is a replica of `whyTooLongForThisRoute`, so
        // `core.testNonReversibleTrains` is what fails if `comesToRest` is removed.  A band: the floor catches the
        // bound being taken out, the ceiling its refusing everything.
        assertTrue(refusedAtATurn >= AT_A_TURN_AT_LEAST && refusedAtATurn <= AT_A_TURN_AT_MOST,
            refusedAtATurn + " route-journeys are refused at a square the train turns at, outside the"
            + " measured band of " + AT_A_TURN_AT_LEAST + " to " + AT_A_TURN_AT_MOST + ". Below it,"
            + " the bound Adam ruled on 2026-09-11 has stopped reaching this railway; above it, it is"
            + " refusing journeys it was not asked to");

        assertEquals(offTheEndOfTheRoute, 0,
            offTheEndOfTheRoute + " of the refusals on the way would come from the walk running off"
            + " the start of the route rather than from a switch behind the square. behaviour.md"
            + " section 5a states that none of them do on this railway, which is what makes the"
            + " condition the pass-through walk carried until 2026-09-14 free here - so the railway has changed"
            + " shape, and that sentence needs re-measuring");

        assertEquals(refusedAtTheBerth, REFUSED_AT_THE_BERTH,
            refusedAtTheBerth + " journeys are refused at their destination, against "
            + REFUSED_AT_THE_BERTH + " when this was measured.  That is the rule as it stood BEFORE"
            + " the ruling, so a change here is a change to the population the next number is a"
            + " fraction of");

        assertTrue(refusedOnTheWay >= REFUSED_ON_THE_WAY_AT_LEAST
            && refusedOnTheWay <= REFUSED_ON_THE_WAY_AT_MOST,
            refusedOnTheWay + " journeys are refused by Adam's ruling of 2026-09-09 and would have"
            + " been admitted by the berth-only rule, which is outside the "
            + REFUSED_ON_THE_WAY_AT_LEAST + " to " + REFUSED_ON_THE_WAY_AT_MOST + " measured when it"
            + " was made.  A rise is the guard closing the railway down, which is the cost he was told"
            + " about and accepted a measured amount of; a fall is the ruling not being enforced."
            + "  Either way, re-measure it here and in behaviour.md section 5c together");

        // A subset, not an equality, as the count is a band; a square outside the list is the rule refusing somewhere
        // Adam was not looking.
        Set<String> unexpected = new TreeSet<>(squares.keySet());

        unexpected.removeAll(ON_THE_WAY);

        assertEquals(unexpected, new TreeSet<String>(),
            "the ruling now refuses trains at " + unexpected + ", which is not among the squares it"
            + " was measured against.  This is the load-bearing half: it was made about ONE tile -"
            + " 22,7, measuring BottomMainPost - and every square it costs on his railway is one he"
            + " has measured at a unit or three");

        // The list and the count agree whichever way round: a square refusing while the list is empty is the rule
        // reaching somewhere unmeasured, and a list entry that refuses nothing describes a moved railway. What holds
        // the rule is `core.testATrainIsJudgedOnlyWhereItStops` and `core.testNonReversibleTrains`.
        assertEquals(squares.isEmpty(), ON_THE_WAY.isEmpty(),
            "the squares refusing on the way (" + squares.keySet() + ") and the pinned list "
            + ON_THE_WAY + " disagree about whether any square refuses at all.  One of the two"
            + " has moved: re-measure both, and behaviour.md section 5c with them");

        for (Map.Entry<String, Integer> square : squares.entrySet())
        {
            assertTrue(square.getValue() != null && square.getValue() <= 3,
                square.getKey() + " refuses a train with " + square.getValue() + " units of room,"
                + " which is not the tight track this ruling was made about - so the rule is refusing"
                + " on roomy track and something else has changed");
        }
    }

    /** The route cap never binds, so the census is over all routes (a binding cap is a silent under-count). */
    @Test
    public void testNoPairHitTheRouteCap() throws Exception
    {
        List<String> atTheCap = new ArrayList<>();

        for (Point from : stations)
        {
            for (Point to : stations)
            {
                if (from.equals(to) || TrackPlan.routesBetween(built, from, to, ROUTE_CAP).size() < ROUTE_CAP) continue;

                atTheCap.add(from.getName() + " -> " + to.getName());
            }
        }

        assertEquals(atTheCap, new ArrayList<String>(),
            atTheCap.size() + " station pairs have at least " + ROUTE_CAP + " routes between them, so"
            + " the census stopped looking and may be reporting refusals the railway would not make: "
            + atTheCap);
    }

    /** What one run of the census found. */
    private static final class Census
    {
        int orderedPairs;
        int pairsWithAPath;
        int newlyRefused;

        List<Integer> lengths = new ArrayList<>();

        /** Berth name to the measured room behind it, for every berth that refused something. */
        Map<String, Integer> berths = new TreeMap<>();
    }

    /**
     * Walks every ordered station pair and every train length; the path is searched once per pair, as it does not
     * depend on length.
     */
    private static Census run() throws Exception
    {
        Census census = new Census();

        for (Locomotive train : TRAINS) census.lengths.add(train.getTrainLength());

        for (Point from : stations)
        {
            for (Point to : stations)
            {
                if (from.equals(to)) continue;

                census.orderedPairs++;

                List<Edge> path = built.bfs(from, to, null);

                if (path == null || path.isEmpty()) continue;

                census.pairsWithAPath++;

                for (Locomotive train : TRAINS)
                {
                    if (!newlyRefuses(path, train)) continue;

                    census.newlyRefused++;

                    census.berths.put(to.getName(), TrainFit.measuredRoomAtTheEndOf(path, train));
                }
            }
        }

        return census;
    }

    /** Whether the widened rule refuses this journey and the old terminus-or-reversing fence would not. */
    private static boolean newlyRefuses(List<Edge> path, Locomotive loc)
    {
        Point ending = path.get(path.size() - 1).getEnd();

        return !ending.isTerminus() && !ending.isReversing() && isTooLongAtTheEndOf(path, loc);
    }

    /** Whether the train is longer than the room measured where this way ends; unmeasured room refuses nobody. */
    private static boolean isTooLongAtTheEndOf(List<Edge> way, Locomotive train)
    {
        Integer room = TrainFit.measuredRoomAtTheEndOf(way, train);

        return room != null && train.getTrainLength() > room;
    }
}
