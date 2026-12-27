package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Diagrams;
import support.Reflect;

/**
 * A train is not sent round a loop into its own tail (OB-294).
 *
 * A train never blocks itself (behaviour/tail.md 5c): pulling forward off its tail is how it leaves a berth; coming
 * back to it round a loop is not.
 *
 * The frozen railway, because the loop is his and no hand-drawn fixture has one; LowerFront's size is raised for the
 * test so the station's own limit does not refuse a long train.  That way round comes back over a switch the train
 * stands on, by its other leg, so since OB-745 no train with a length is sent there; the figures of the loop are asked of
 * its own question.
 *
 * MUTATION: leave the train's starting body out of the question, and the 20-unit claim fails.  Refuse at the gap
 * itself rather than past it, and the remedy claim fails.  Judge a train leaving over its own tail as though its body
 * were behind it, and the turned control fails.
 *
 * @author Adam
 */
public class testATrainDoesNotRunIntoItsOwnTail
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static AutonomySession session;
    private static Layout layout;

    private static final String OUR_TRAIN = "OB-294 train";

    private static Locomotive train;

    private static Point atBottomSecondary;
    private static Edge downRampDown;
    private static Edge intoRampDown;
    private static final List<Point> lowerFront = new ArrayList<>();
    private static final List<Integer> lowerFrontWas = new ArrayList<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.TestStation.simulated();

        // This class's own train, as the frozen railway's README asks - not one of his borrowed.
        train = model.newMM2Locomotive(OUR_TRAIN, 2294);

        assertNotNull(train, "could not create this class's train");

        session = new AutonomySession(sandbox.getFolder());

        session.open(support.LayoutSandbox.wiredPages(model));
        session.rebuild();

        layout = support.LayoutSandbox.builtWithNoTrains(model, session);

        atBottomSecondary = layout.getPoint("BottomSecondary");

        assertNotNull(atBottomSecondary, "precondition: the frozen railway has no BottomSecondary");

        for (Edge in : layout.getNeighborsAndIncoming(atBottomSecondary))
        {
            if (in.getEnd() == atBottomSecondary && in.getStart().getName().startsWith("RampDown")) downRampDown = in;
        }

        assertNotNull(downRampDown, "precondition: no rail comes into BottomSecondary from RampDown");

        for (Edge in : layout.getNeighborsAndIncoming(downRampDown.getStart()))
        {
            if (in.getEnd() == downRampDown.getStart() && in.getStart().getName().startsWith("TopMainPost")) intoRampDown = in;
        }

        assertNotNull(intoRampDown, "precondition: no rail comes into RampDown from TopMainPost");

        for (Point point : layout.getPoints())
        {
            if (point.getName().startsWith("LowerFront (") && point.isDestination())
            {
                lowerFront.add(point);
                lowerFrontWas.add(point.getMaxTrainLength());

                // As Adam did for his own test: the station's size is not the question here.
                point.setMaxTrainLength(0);
            }
        }

        assertFalse(lowerFront.isEmpty(), "precondition: the frozen railway has no LowerFront");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            for (int i = 0; i < lowerFront.size(); i++) lowerFront.get(i).setMaxTrainLength(lowerFrontWas.get(i));

            if (model != null) model.deleteLoc(OUR_TRAIN);
        }
        catch (Exception alreadyGone)
        {
        }
        finally
        {
            try
            {
                if (model != null) model.stop();
            }
            finally
            {
                if (sandbox != null) sandbox.close();
            }
        }
    }

    @AfterMethod(alwaysRun = true)
    public void clearTheRailway()
    {
        // Where a claim drew its own
        layout.runs().makeCurrent();
        atBottomSecondary.setLocomotive(null);
        atBottomSecondary.setArrivedFrom(null);
        atBottomSecondary.setArrivedAlong(null);
    }

    /** The train at BottomSecondary as it arrives there: down RampDown and west along row 11, as long as given. */
    private static void standItAsArrived(int length)
    {
        train.setTrainLength(length);

        atBottomSecondary.setLocomotive(train);
        atBottomSecondary.setArrivedFrom(layout.standingTrains().entrySideOf(downRampDown, atBottomSecondary));
        atBottomSecondary.setArrivedAlong(Arrays.asList(intoRampDown, downRampDown));
    }

    /** Every route from where the train stands to LowerFront, with the railway's reason for each - null where clear. */
    private static Map<List<Edge>, String> routesToLowerFront() throws Exception
    {
        Map<List<Edge>, String> out = new java.util.LinkedHashMap<>();

        for (Point end : lowerFront) out.putAll(layout.debugPath(train, atBottomSecondary, end));

        assertFalse(out.isEmpty(), "precondition: no route from BottomSecondary to LowerFront on the frozen railway");

        return out;
    }

    /** What the loop question alone says of a route: the switches under the train, which refuse it first here, left out. */
    private static String loopSays(List<Edge> route) throws Exception
    {
        Object body = Reflect.method(TrainFit.class, "bodyOfATrainAt", Point.class, Locomotive.class, List.class)
            .invoke(layout.fit(), atBottomSecondary, train, null);

        return (String) Reflect.method(TrainFit.class, "whyItWouldMeetItsOwnTail", List.class, Locomotive.class, Map.class)
            .invoke(null, route, train, Reflect.field(body.getClass(), "reach").get(body));
    }

    /** Whether a refusal says the train's cars lie across the way (OB-745). */
    private static boolean saysItsCarsAreAcross(String reason)
    {
        return reason != null && reason.startsWith(
            I18n.f("autolayout.errorTrackCoveredByStandingTrain", OUR_TRAIN, "|").split("\\|")[0]);
    }

    /**
     * Whether the send doors offer LowerFront: the right-click menu and the Auto tab list `getPossiblePaths(train, true)`,
     * less what `isOfferableToOperator` keeps off them.
     */
    private static boolean offersLowerFront() throws Exception
    {
        for (List<Edge> path : layout.getPossiblePaths(train, true))
        {
            Point end = path.get(path.size() - 1).getEnd();

            if (lowerFront.contains(end) && layout.isOfferableToOperator(end, train)) return true;
        }

        return false;
    }

    /** The own-tail sentence, as a pattern: the gap it names is group 1, or null where the reason is another. */
    private static Integer gapNamedBy(String reason)
    {
        if (reason == null) return null;

        String template;

        try
        {
            template = I18n.t("autolayout.errorWouldMeetItsOwnTail");
        }
        catch (java.util.MissingResourceException none)
        {
            // Before the sentence exists nothing can be it.
            return null;
        }

        StringBuilder regex = new StringBuilder();

        Matcher slot = Pattern.compile("\\{(\\d)\\}").matcher(template);

        int from = 0;

        while (slot.find())
        {
            regex.append(Pattern.quote(template.substring(from, slot.start())));
            regex.append("2".equals(slot.group(1)) ? "(\\d+)" : ".*?");
            from = slot.end();
        }

        regex.append(Pattern.quote(template.substring(from)));

        if (!template.contains("{2}")) return null;

        Matcher m = Pattern.compile(regex.toString(), Pattern.DOTALL).matcher(reason);

        // The sentence begins the reason; what is unmeasured on the way round may follow it.
        return m.lookingAt() ? Integer.valueOf(m.group(1)) : null;
    }

    /**
     * Twenty units at BottomSecondary is refused every way to LowerFront, and the loop question alone refuses it too.
     */
    @Test
    public void testALongTrainIsNotSentRoundIntoItsOwnTail() throws Exception
    {
        standItAsArrived(20);

        assertTrue(layout.placesCoveredByStandingTrains().containsValue(train), "precondition: a 20-unit train at"
            + " BottomSecondary claims no track behind it, so there is no tail to run into");

        for (Map.Entry<List<Edge>, String> route : routesToLowerFront().entrySet())
        {
            assertNotNull(route.getValue(), "EN57-203's case: a 20-unit train at BottomSecondary, its tail back along row"
                + " 11, was cleared to LowerFront round by the tunnel and back east along row 11 over its own tail - Adam,"
                + " OB-294: \"it is collision currently possible, and preventable\".  Route: " + route.getKey());

            assertNotNull(gapNamedBy(loopSays(route.getKey())), "the loop question lets a 20-unit train round into its own"
                + " tail - it said: " + loopSays(route.getKey()));

            assertFalse(layout.isPathClear(route.getKey(), train, false), "debugPath and isPathClear disagree");
        }
    }

    /**
     * Four units at BottomSecondary is gone from row 11 before it comes back, so the loop does not refuse it (Adam: "the
     * check should pass if the train would be gone"); the switch it stands on, set as it leaves, does (OB-745).
     */
    @Test
    public void testAShortTrainIsGoneBeforeItComesBack() throws Exception
    {
        standItAsArrived(4);

        for (Map.Entry<List<Edge>, String> route : routesToLowerFront().entrySet())
        {
            assertNull(loopSays(route.getKey()), "a 4-unit train at BottomSecondary was refused LowerFront for running"
                + " into its own tail - Adam: \"the check should pass if the train would be gone (i.e. if that one was only"
                + " length 4, for example)\".  It said: " + loopSays(route.getKey()));

            assertTrue(saysItsCarsAreAcross(route.getValue()), "a 4-unit train at BottomSecondary is sent to LowerFront over"
                + " Switch 99 under its cars, or refused for another reason: " + route.getValue());
        }
    }

    /** The loop refusal's remedy is true: it lets a train as long as the gap it names round, and one unit more not. */
    @Test
    public void testTheRefusalNamesTheLongestTrainThatGoes() throws Exception
    {
        standItAsArrived(20);

        List<Edge> route = null;
        Integer gap = null;

        for (Map.Entry<List<Edge>, String> each : routesToLowerFront().entrySet())
        {
            Integer named = gapNamedBy(loopSays(each.getKey()));

            if (named != null && (gap == null || named < gap))
            {
                gap = named;
                route = each.getKey();
            }
        }

        assertNotNull(gap, "no route from BottomSecondary to LowerFront was refused for the train's own tail, so there is"
            + " no remedy to check");

        assertTrue(gap > 0 && gap < 20, "the gap named is " + gap + ", which a 20-unit train would not be refused for");

        // WHAT ADAM SEES AT 20 (MT-571): LowerFront not offered by the send doors, Why Not Moving? saying the train's own
        // cars are across it, and the loop refusal naming where the way round comes back.
        assertFalse(offersLowerFront(), "a 20-unit EN57-203 at BottomSecondary is still offered LowerFront (MT-571)");

        boolean told = false;

        for (Map.Entry<String, String> why : layout.explainDestinations(train, true).entrySet())
        {
            for (Point end : lowerFront)
            {
                if (end.getName().equals(why.getKey()) && saysItsCarsAreAcross(why.getValue())) told = true;
            }
        }

        assertTrue(told, "Why Not Moving? does not say the train's own cars are across LowerFront's way at 20 units (MT-571)");

        String tightest = loopSays(route);

        assertTrue(tightest.contains("BottomMainAPre") && tightest.contains("BottomCrossover"), "the refusal does not name"
            + " BottomMainAPre -> BottomCrossover, where the way round comes back to the train (MT-571): " + tightest);

        // THE FIGURE ITSELF, measured on the frozen railway (one unit each place round by the tunnel and back to row
        // 11).  A claim that the sentence agrees with itself would pass a rule that moved every figure alike.
        assertEquals(gap.intValue(), 9, "the way round from BottomSecondary back to its own tail measures 9 on the frozen"
            + " railway, and the refusal names " + gap);

        clearTheRailway();
        standItAsArrived(gap);

        String atTheGap = loopSays(route);

        assertNull(atTheGap, "the refusal said a train of " + gap + " units or shorter can take this route,"
            + " and a train of exactly " + gap + " is refused for its own tail: " + atTheGap);

        // AND AT THE FIGURE IT STAYS all the same (OB-745, over MT-571 step 4): Switch 99 would be set under its cars.
        assertFalse(offersLowerFront(), "at " + gap + " units LowerFront is offered over Switch 99, under the train's cars");

        clearTheRailway();
        standItAsArrived(gap + 1);

        String pastTheGap = loopSays(route);

        assertNotNull(gapNamedBy(pastTheGap), "a train of " + (gap + 1) + " units - one more than the refusal allows - is"
            + " not refused for its own tail: " + pastTheGap);

        assertFalse(offersLowerFront(), "at " + (gap + 1) + " units LowerFront is still offered by the send doors"
            + " (MT-571)");

        // AND EVERY WAY THERE, which is what a person sees: a destination is offered if any route to it is
        // clear, so a train one unit past the figure is kept off LowerFront only if every route there refuses it.
        for (Map.Entry<List<Edge>, String> each : routesToLowerFront().entrySet())
        {
            assertNotNull(gapNamedBy(loopSays(each.getKey())), "a train of " + (gap + 1) + " units is not refused for its"
                + " own tail on one of the ways to LowerFront: " + each.getKey() + " - " + loopSays(each.getKey()));
        }
    }

    /**
     * A loop answered 0 all the way round is judged, and a train lying on it is not let round into its own body
     * (OB-300).  A loop nobody measured is not judged (Adam: "only apply if lengths are specified").  Built by hand
     * with the Points' and edges' own constructors (a new `Layout` would retire the loaded railway) and the rule asked
     * directly.
     *
     * MUTATION: judge a return only where the route has run some length again (drop the answered half of the test), and
     * this fails; count a way round as answered where any place on it is, not every place, and the control with one
     * square unanswered fails.
     */
    @Test
    public void testALoopAnsweredZeroThroughoutIsJudged() throws Exception
    {
        java.lang.reflect.Method rule =
            Reflect.method(TrainFit.class, "whyItWouldMeetItsOwnTail", List.class, Locomotive.class, Map.class);

        Map<String, Integer> body = new java.util.LinkedHashMap<>();

        body.put("OB300:A", 0);

        List<String> everyPlace = Arrays.asList("OB300:1", "OB300:B", "OB300:2", "OB300:C", "OB300:3", "OB300:A");

        Integer lengthWas = train.getTrainLength();

        try
        {
            train.setTrainLength(3);

            // THE CONTROL: nobody measured the loop, and it is not judged - as before
            assertNull(rule.invoke(null, aLoopWithAnswered(new ArrayList<String>()), train, body), "a loop nobody measured"
                + " was judged: a train of 3 was refused a way round that may be thirty units long - *\"only apply if"
                + " lengths are specified\"* (TDA-B1)");

            // AND ANSWERED EVERYWHERE BUT ONE SQUARE: still unmeasured, still not judged
            List<String> allButTheSwitch = new ArrayList<>(everyPlace);

            allButTheSwitch.remove("OB300:2");

            assertNull(rule.invoke(null, aLoopWithAnswered(allButTheSwitch), train, body), "a loop answered everywhere but"
                + " one square was judged as though all of it were measured - that square, a switch nobody has given a"
                + " length, may be long (Edge.isMeasured: every place must be answered)");

            // THE CASE
            String said = (String) rule.invoke(null, aLoopWithAnswered(everyPlace), train, body);

            assertNotNull(said, "a train of 3 lying on a loop answered 0 all the way round was let round it into its own"
                + " body: the own-tail rule judged only a way round that had run some length, where every other length"
                + " rule reads an answered 0 as measured track of no length (OB-300, RLA-C6)");

            assertEquals(gapNamedBy(said), Integer.valueOf(0), "the loop measures 0 all the way round, and the refusal"
                + " names another figure: " + said);

            for (int n = 1; n <= 5; n++)
            {
                assertFalse(said.contains(I18n.f("autolayout.errorOwnTailPartlyUnmeasured", n)), "the way round was"
                    + " answered throughout, and the refusal asks for " + n + " length(s) on it to be given: " + said);
            }
        }
        finally
        {
            train.setTrainLength(lengthWas);
        }
    }

    /**
     * A loop of three edges from A by B and C and back onto A's square, every place measuring 0 and the places named
     * answered 0 on purpose; on no railway.
     */
    private static List<Edge> aLoopWithAnswered(List<String> answered) throws Exception
    {
        Point a = new Point("OB300 A", false, null);
        Point b = new Point("OB300 B", false, null);
        Point c = new Point("OB300 C", false, null);

        List<Edge> loop = Arrays.asList(new Edge(a, b), new Edge(b, c), new Edge(c, a));

        loop.get(0).setPlaces(Arrays.asList("OB300:1", "OB300:B"), Arrays.asList(0, 0));
        loop.get(1).setPlaces(Arrays.asList("OB300:2", "OB300:C"), Arrays.asList(0, 0));
        loop.get(2).setPlaces(Arrays.asList("OB300:3", "OB300:A"), Arrays.asList(0, 0));

        for (Edge edge : loop)
        {
            List<String> mine = new ArrayList<>(edge.getPlaceIds());

            mine.retainAll(answered);

            edge.setAnsweredPlaces(mine);
        }

        return loop;
    }

    /**
     * A train turned at Tunnel, its tail to the south, leaves south over its own body (which moves with it) and is not
     * refused for it.  Three units, so a rule judging the body as though it were behind the train would find the way
     * out re-entering it at two units and refuse.  The square OB-285 turns a train at.
     */
    @Test
    public void testATrainLeavingOverItsOwnTailIsNotRefusedForIt() throws Exception
    {
        Point atTunnel = layout.getPoint("Tunnel (southbound)");

        assertNotNull(atTunnel, "precondition: the frozen railway has no southbound copy of Tunnel");

        Edge wayOut = null;

        for (Edge out : layout.getNeighbors(atTunnel))
        {
            if (out.getEnd().getName().startsWith("BottomMainAPre")) wayOut = out;
        }

        assertNotNull(wayOut, "precondition: no rail leaves Tunnel's southbound copy for BottomMainAPre");

        train.setTrainLength(3);

        atTunnel.setLocomotive(train);
        atTunnel.setArrivedFrom("S");

        try
        {
            Map<String, Locomotive> claimed = layout.placesCoveredByStandingTrains();

            int bodyOnTheWayOut = 0;

            for (String place : wayOut.getPlaceIds())
            {
                if (train.equals(claimed.get(place))) bodyOnTheWayOut++;
            }

            assertTrue(bodyOnTheWayOut > 4, "precondition: the turned train's body lies on only " + bodyOnTheWayOut
                + " squares of its way south, so this is not the case of a train leaving over a body that reaches past"
                + " the first measured square");

            boolean anyClear = false;
            int asked = 0;

            for (Point end : layout.getPoints())
            {
                if (!end.isDestination() || end.isSamePlaceAs(atTunnel)) continue;

                for (Map.Entry<List<Edge>, String> route : layout.debugPath(train, atTunnel, end).entrySet())
                {
                    if (route.getKey().get(0) != wayOut) continue;

                    asked++;

                    assertNull(gapNamedBy(route.getValue()), "a train turned at Tunnel, leaving south over its own tail,"
                        + " was refused for running into it - its body is ahead of it and moves with it: "
                        + route.getValue());

                    if (route.getValue() == null) anyClear = true;
                }
            }

            assertTrue(asked > 0, "precondition: no route from Tunnel starts south towards BottomMainAPre");

            assertTrue(anyClear, "control: every route south from Tunnel is refused for some other reason, so the claim"
                + " above is not about the train's own body");
        }
        finally
        {
            atTunnel.setLocomotive(null);
            atTunnel.setArrivedFrom(null);
            atTunnel.setArrivedAlong(null);
        }
    }

    /**
     * A turn on the way is not a return to the train's own tail: after it the body is ahead.  Asked of the rule
     * directly, because on the frozen railway the room rule refuses a train this long at RampDown, its one turning
     * square.
     *
     * MUTATION: judge the track after a turn against the track before it, and this fails.
     */
    @Test
    public void testATurnOnTheWayIsNotAReturnToTheTail() throws Exception
    {
        Point atTunnel = layout.getPoint("Tunnel (southbound)");

        assertNotNull(atTunnel, "precondition: the frozen railway has no southbound copy of Tunnel");

        Edge fromTunnelPre = null;

        for (Edge in : layout.getNeighborsAndIncoming(atTunnel))
        {
            if (in.getEnd() == atTunnel && in.getStart().getName().startsWith("TunnelPre")) fromTunnelPre = in;
        }

        assertNotNull(fromTunnelPre, "precondition: no rail comes into Tunnel's southbound copy from TunnelPre");

        train.setTrainLength(5);

        atTunnel.setLocomotive(train);
        atTunnel.setArrivedFrom(layout.standingTrains().entrySideOf(fromTunnelPre, atTunnel));
        atTunnel.setArrivedAlong(Arrays.asList(fromTunnelPre));

        try
        {
            int turning = 0;

            for (List<Edge> route : layout.debugPath(train, atTunnel, atBottomSecondary).keySet())
            {
                boolean turns = false;

                for (int i = 0; i + 1 < route.size(); i++)
                {
                    if (route.get(i).getEnd().isReversing() && route.get(i).getEnd().getName().startsWith("RampDown"))
                    {
                        turns = true;
                    }
                }

                if (!turns) continue;

                turning++;

                assertNull(layout.routes().whyItWouldMeetItsOwnTail(route, train), "a 5-unit train turning at RampDown on its way"
                    + " from Tunnel to BottomSecondary was refused for running into its own tail - after the turn its"
                    + " body is ahead of it, and the track it drives back over is track it is leaving: " + route);
            }

            assertTrue(turning > 0, "precondition: no route from Tunnel to BottomSecondary turns at RampDown on the frozen"
                + " railway");
        }
        finally
        {
            atTunnel.setLocomotive(null);
            atTunnel.setArrivedFrom(null);
            atTunnel.setArrivedAlong(null);
        }
    }

    /**
     * Return Home plans no route the railway would refuse for the train's own tail: the planner re-implements the
     * runtime's rules rather than asking `isPathClear`, so it must gain every rule the runtime gains (OB-073).
     *
     * MUTATION: leave the own-tail question out of the planner's search, and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testReturnHomePlansNoRouteIntoItsOwnTail() throws Exception
    {
        java.lang.reflect.Method route = Reflect.method(org.traincontrol.automation.HomeStaging.class,
            "firstClearRoute", Map.class, java.util.Set.class, Locomotive.class, Point.class, Point.class);

        java.lang.reflect.Field startField = Reflect.field(org.traincontrol.automation.HomeStaging.class, "start");

        // THE CONTROL: no length filled in, and the planner finds a way.
        standItAsArrived(0);

        org.traincontrol.automation.HomeStaging staging = org.traincontrol.automation.HomeStaging.snapshot(layout);

        Map<Point, Locomotive> start = (Map<Point, Locomotive>) startField.get(staging);

        boolean anyPlanned = false;

        for (Point end : lowerFront)
        {
            if (route.invoke(staging, start, new java.util.HashSet<String>(), train, atBottomSecondary, end) != null)
            {
                anyPlanned = true;
            }
        }

        assertTrue(anyPlanned, "control: Return Home finds no way for a train of no length from BottomSecondary to LowerFront,"
            + " so the claim below is not about the train's tail");

        clearTheRailway();

        // THE CASE: twenty units.
        standItAsArrived(20);

        staging = org.traincontrol.automation.HomeStaging.snapshot(layout);

        start = (Map<Point, Locomotive>) startField.get(staging);

        for (Point end : lowerFront)
        {
            List<Edge> planned = (List<Edge>) route.invoke(staging, start, new java.util.HashSet<String>(), train,
                atBottomSecondary, end);

            if (planned == null) continue;

            assertNull(layout.routes().whyItWouldMeetItsOwnTail(planned, train), "Return Home planned a 20-unit train from"
                + " BottomSecondary to LowerFront round into its own tail, which the railway refuses at the first move: "
                + planned);
        }
    }

    /**
     * Return Home judges a train it has already moved by the road it moved it along, not by the railway's record
     * (OB-073): the loop, the switch under a train driven to BottomSecondary (OB-745), and the one under a train it took
     * from ParkingTrack12 to LowerFront and turned there (OB-741).
     *
     * MUTATION: judge the moved train by the railway's record of its square, or in `TrainFit.bodyOfATrainAt` learn no legs
     * where the road is given, and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testReturnHomeJudgesAMovedTrainByTheRoadItCameAlong() throws Exception
    {
        java.lang.reflect.Method route = Reflect.method(org.traincontrol.automation.HomeStaging.class,
            "firstClearRoute", Map.class, java.util.Set.class, Locomotive.class, Point.class, Point.class);

        java.lang.reflect.Field moved = Reflect.field(org.traincontrol.automation.HomeStaging.class, "movedAlong");

        // Nothing on the railway at BottomSecondary: the train is there only in the plan.
        clearTheRailway();

        for (int length : new int[] {0, 2, 20})
        {
            train.setTrainLength(length);

            org.traincontrol.automation.HomeStaging staging = org.traincontrol.automation.HomeStaging.snapshot(layout);

            Map<Locomotive, List<Edge>> movedAlong = new java.util.HashMap<>();

            movedAlong.put(train, Arrays.asList(intoRampDown, downRampDown));

            moved.set(staging, movedAlong);

            Map<Point, Locomotive> state = new java.util.LinkedHashMap<>();

            state.put(atBottomSecondary, train);

            boolean anyPlanned = false;

            for (Point end : lowerFront)
            {
                List<Edge> planned = (List<Edge>) route.invoke(staging, state, new java.util.HashSet<String>(), train,
                    atBottomSecondary, end);

                if (planned != null) anyPlanned = true;
            }

            if (length == 0)
            {
                assertTrue(anyPlanned, "control: Return Home plans no way for a train of no length it has moved to BottomSecondary"
                    + " on to LowerFront, so the claim below is not about the train's tail");
            }
            else
            {
                assertFalse(anyPlanned, "Return Home planned a " + length + "-unit train it had moved to BottomSecondary, down RampDown,"
                    + " on round to LowerFront into its own tail - it judged the train by the railway's record of the"
                    + " square, where nothing stands (TDA-C3)");
            }
        }
    }

    /**
     * Nor round a loop shorter than the train, where the route crosses its own track and not the train's cars: over the
     * crossing twice in one stretch, and in two with a station on the loop.  It plans what the railway lets go.
     *
     * MUTATION: in `HomeStaging.firstClearRoute` leave an edge's places out of `been`, or do not count an edge's own
     * `cardinality`, or never let it `comesBack`, and this fails.
     */
    @Test
    public void testReturnHomePlansNoLoopShorterThanTheTrain() throws Exception
    {
        for (String onTheLoop : new String[] {"STRAIGHT 5 1 0", "D 5 1"})
        {
            Layout loop = drawn("S 2 3, STRAIGHT 3 3 0, CROSSING 4 3 0, STRAIGHT 5 3 0, CURVE 6 3 2, STRAIGHT 6 2 1, CURVE 6 1 3, "
                + onTheLoop + ", CURVE 4 1 0, STRAIGHT 4 2 1, CURVE 4 4 1, E 5 4, STRAIGHT 6 4 0, CURVE 7 4 3, CURVE 7 5 2, "
                + "STRAIGHT 6 5 0, STRAIGHT 5 5 0, R 4 5, STRAIGHT 3 5 0, STRAIGHT 2 5 0, CURVE 1 5 1, STRAIGHT 1 4 1, "
                + "CURVE 1 3 0");
            List<Edge> round = way(loop, null, onTheLoop.startsWith("D") ? "E,D,S" : "E,S");
            assertNotNull(round, "precondition: no way from E round to S in " + loop.getEdges());
            Point from = round.get(0).getStart();
            from.setLocomotive(train);
            // The other way to S, past no loop, is closed
            for (Point p : loop.getPoints()) if (p.getName().startsWith("R")) p.setActive(false);

            for (int length = 6; length <= 9; length++)
            {
                train.setTrainLength(length);
                String which = "a train of " + length + " round a loop of 7 over " + onTheLoop;
                assertEquals(loop.routes().whyItWouldMeetItsOwnTail(round, train) == null, length <= 7, which + ", asked of the railway");
                assertEquals(plansAWay(loop, from, round.get(round.size() - 1).getEnd()), length <= 7, which + ", planned by Return Home");
            }
        }
    }

    /** The same of its own move from ParkingTrack12 to LowerFront, turned there: on over the switch at 10,14 for a train of 1 only. */
    @Test
    @SuppressWarnings("unchecked")
    public void testReturnHomeMovesNoSwitchUnderATrainItTurned() throws Exception
    {
        java.lang.reflect.Method route = plannersRoute();

        Edge in = null;
        for (Edge out : layout.getNeighbors(layout.getPoint("ParkingTrack12")))
        {
            if (lowerFront.contains(out.getEnd()) && out.getEnd().isTerminus()) in = out;
        }
        assertNotNull(in, "precondition: no rail from ParkingTrack12 to where trains turn at LowerFront");

        for (int length : new int[] {1, 2, 3})
        {
            train.setTrainLength(length);

            org.traincontrol.automation.HomeStaging staging = org.traincontrol.automation.HomeStaging.snapshot(layout);
            Map<Locomotive, List<Edge>> moved = new java.util.HashMap<>();
            moved.put(train, Arrays.asList(in));
            Reflect.field(org.traincontrol.automation.HomeStaging.class, "movedAlong").set(staging, moved);

            Map<Point, Locomotive> state = new java.util.LinkedHashMap<>();
            state.put(in.getEnd(), train);

            Object planned = route.invoke(staging, state, new java.util.HashSet<String>(), train, in.getEnd(),
                layout.getPoint("ParkingTrack11"));
            assertEquals(planned != null, length == 1, "a train of " + length + " Return Home took from ParkingTrack12 to"
                + " LowerFront and turned, on to ParkingTrack11: " + planned);
        }
    }

    /**
     * Driven from ParkingTrack12 to LowerFront and turned there, a train whose cars lie over the switch at 10,14 is not
     * sent out by its other leg to LowerFrontPre and ParkingTrack11: not by the menu, nor autonomy, nor Return Home, and Why Not Moving? says
     * its cars are across it (OB-741), as Return Home does where they alone hold it (OB-771).  A train of 1 stops short of the switch and goes, as does one with no length.
     *
     * MUTATION: in `TrainFit.whyItWouldMeetItsOwnTail` for a Body ask the loop question alone, or in `HomeStaging.plan` never
     * set `passesItsCars`, or give `heldByItsCars` whenever there is one, and this fails.
     */
    @Test
    public void testATurnedTrainMovesNoSwitchUnderItsCars() throws Exception
    {
        // The first station that way, by LowerFrontPre, too short for a train of 4
        Point beyond = layout.getPoint("ParkingTrack11");
        layout.setSimulate(true);
        Map<Point, Integer> longest = new java.util.HashMap<>();
        for (Point p : layout.getPoints()) longest.put(p, p.getMaxTrainLength());

        for (int length : new int[] {4, 2, 1, 0})
        {
            train.setTrainLength(length);
            assertTrue(layout.moveLocomotive(OUR_TRAIN, "ParkingTrack12", true), "precondition: no ParkingTrack12");

            try
            {
                List<Edge> in = null;
                for (List<Edge> path : layout.getPossiblePaths(train, true))
                {
                    if (path.size() == 1 && lowerFront.contains(path.get(0).getEnd()) && path.get(0).getEnd().isTerminus()) in = path;
                }
                assertNotNull(in, "precondition: ParkingTrack12 offers no way to LowerFront for a train of " + length);
                assertTrue(layout.journeys().executePathByHand(in, train, 40, null, -1), "precondition: it did not go there");

                Point at = layout.getLocomotiveLocation(train);
                Edge other = null;
                for (Edge out : layout.getNeighbors(at)) if (out.getEnd().getName().startsWith("LowerFrontPre")) other = out;
                assertNotNull(other, "precondition: no rail from " + at + " to LowerFrontPre");

                boolean goes = length < 2;
                String which = "a train of " + length + " turned at LowerFront with its cars back to ParkingTrack12";

                boolean offered = false;
                for (List<Edge> path : layout.getPossiblePaths(train, false)) offered |= path.get(0) == other;
                assertEquals(offered, goes, which + ": offered LowerFrontPre over the switch at 10,14");
                assertEquals(layout.isPathClear(Arrays.asList(other), train, false), goes, which + ": the path check itself");

                List<Edge> picked = layout.pickPath(train);
                assertTrue(goes || picked == null || picked.get(0) != other, which + ": autonomy picks " + picked);

                assertEquals(plansAWay(layout, at, beyond), goes, which + ": Return Home plans it over the switch");

                String said = layout.explainDestinations(train, true).get(beyond.getName());
                if (length < 4) assertEquals(said, goes ? null : I18n.f("autolayout.errorTrackCoveredByStandingTrain", OUR_TRAIN,
                    Reflect.method(Layout.class, "placeNameOf", Edge.class).invoke(null, other)), which + ": Why Not Moving?");

                layout.setHomeLocomotive(beyond.getName(), OUR_TRAIN);
                clearSensors();
                List<String> held = layout.planReturnToHome().getReasons().get(train);
                if (length < 4) assertEquals(held, goes ? null : Arrays.asList(said), which + ": why Return Home cannot send it");
                if (length != 2) continue;

                assertTrue(whatThePlanLogs().contains(said), which + ": the log does not name it once: " + whatThePlanLogs());

                // Not its cars alone where no station would take it without them
                layout.setHomeLocomotive(beyond.getName(), null);
                layout.setHomeLocomotive("BottomMainC", OUR_TRAIN);
                for (Point p : layout.getPoints()) p.setMaxTrainLength(p.getName().equals("BottomMainC") ? 0 : 1);
                String cannot = I18n.f("autolayout.whyHomeCannotLeave", "LowerFront");
                assertTrue(whatThePlanLogs().contains(I18n.f("autolayout.infoReturnToHomeWhy", OUR_TRAIN, cannot)), which
                    + ", which no station takes: " + whatThePlanLogs());
            }
            finally
            {
                layout.setHomeLocomotive(beyond.getName(), null);
                layout.setHomeLocomotive("BottomMainC", null);
                for (Point p : longest.keySet()) p.setMaxTrainLength(longest.get(p));
                layout.moveLocomotive(null, layout.getLocomotiveLocation(train).getName(), true);
            }
        }
    }

    /** The lines Return Home logs of its plan. */
    private static List<String> whatThePlanLogs()
    {
        List<String> logged = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());
        log.addHandler(tap);
        try
        {
            layout.planReturnToHome();
        }
        finally
        {
            log.removeHandler(tap);
        }
        return logged;
    }

    /**
     * Put down by hand at BottomSecondary, the question of its tail closed, a train lies on Switch 99 whichever way it
     * came: no route wants it otherwise, by the menu, by hand or in a plan (OB-752).
     *
     * MUTATION: in `StandingTrains.claimUpToWhereTheRailsPart` keep no legs, and this fails.
     */
    @Test
    public void testNoSwitchIsSetUnderATrainPutDownByHand() throws Exception
    {
        layout.setSimulate(true);
        clearSensors();
        for (int length : new int[] {0, 2, 5})
        {
            standItAsArrived(length);
            atBottomSecondary.setArrivedAlong(null);
            boolean menu = false;
            for (List<Edge> path : layout.getPossiblePaths(train, false)) menu |= lowerFront.contains(path.get(path.size() - 1).getEnd());
            List<String> planned = new ArrayList<>();
            for (Point end : lowerFront)
            {
                if (plansAWay(layout, atBottomSecondary, end)) planned.add(end.getName());
            }
            assertEquals(menu, length == 0, "a train of " + length + " put down at BottomSecondary: LowerFront in the menu");
            assertEquals(!planned.isEmpty(), length == 0, "a train of " + length + " put down there: Return Home plans " + planned);
            if (length == 0) continue;

            assertEquals(sentByHand(routesToLowerFront().keySet(), "Switch 99"), "[]", "a train of " + length + " was sent");
        }
    }

    /**
     * Nothing is set at a crossing drawn on two squares, so a train whose cars lie on it goes round and over its other
     * track, though the two rails want Switch 201 differently; cars on that switch keep the train off it (OB-760).
     *
     * MUTATION: in `TrainFit.whyItWouldMeetItsOwnTail` for a Body leave out the question of `neverSet`, or do not write it
     * in `AutonomyBuilder`, and this fails.
     */
    @Test
    public void testATrainComesBackOverACrossingOnTwoSquares() throws Exception
    {
        Layout balloon = drawn("CUSTOM_PERM_Y 5 5 0, CUSTOM_PERM_Y 5 6 2, STRAIGHT 6 5 0, STRAIGHT 6 6 0, CURVE 7 6 2, "
            + "SWITCH_LEFT 7 5 1 201, STRAIGHT 8 5 0, T 9 5, A 4 5, STRAIGHT 3 5 0, STRAIGHT 2 5 0, CURVE 1 5 0, "
            + "CURVE 1 6 1, STRAIGHT 2 6 0, STRAIGHT 3 6 0, B 4 6, SWITCH_RIGHT 10 5 3 202, C 11 5, CURVE 12 5 3, "
            + "CURVE 12 6 2, STRAIGHT 11 6 0, CURVE 10 6 1");

        for (int length = 2; length <= 6; length++)
        {
            assertGoesOn(balloon, length, length <= 5, "T,A", "A,B,T");
            assertGoesOn(balloon, length, length <= 4, "T,B", "B,A,T");
        }
    }

    /**
     * Nor at a permanent turnout on its own: a train that drives on comes back over it by its other leg.  The switch behind
     * it in the same railway keeps its cars' leg (OB-760).
     *
     * MUTATION: as above, or in `GraphReducer.isPermanentTurnout` say yes for every switch or for crossings alone, or in
     * `Edge.toJSON` leave out `neverSet`, and this fails.
     */
    @Test
    public void testATrainComesBackOverAPermanentTurnout() throws Exception
    {
        Layout ring = drawn("U 2 4, STRAIGHT 3 4 0, STRAIGHT 4 4 0, STRAIGHT 5 4 0, STRAIGHT 6 4 0, STRAIGHT 7 4 0, CURVE 8 4 3, "
            + "CURVE 8 5 2, SWITCH_LEFT 7 5 1 201, CURVE 7 6 2, STRAIGHT 6 5 0, A 5 5, STRAIGHT 4 5 0, "
            + "STRAIGHT 6 6 0, B 5 6, STRAIGHT 4 6 0, CURVE 3 6 1, CUSTOM_PERM_RIGHT 3 5 3, W 2 5, CURVE 1 5 1, "
            + "CURVE 1 4 0");

        // And as a program saves and loads it
        for (int again = 0; again < 2; again++, ring = running(ring.toJSON()))
        {
            for (int length = 4; length <= 6; length++) assertGoesOn(ring, length, true, "A,W,U", "U,B,W");
            for (int length = 2; length <= 4; length++) assertGoesOn(ring, length, length == 2, "U,A", "A,W,U,B");
        }
    }

    /**
     * A railway drawn square by square ("type x y orientation address", or a station's letter and place), each of length 1,
     * the current one for the rest of the claim.
     */
    private static Layout drawn(String squares) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 14, 8, null, null);
        page.setPageId("1");
        java.io.File folder = java.nio.file.Files.createTempDirectory("tc-drawn").toFile();
        AutonomySession drawn = new AutonomySession(folder);
        Map<TileKey, String> stations = new java.util.LinkedHashMap<>();
        for (String square : squares.split(", "))
        {
            String[] s = square.split(" ");
            int x = Integer.parseInt(s[1]), y = Integer.parseInt(s[2]), address = s.length > 4 ? Integer.parseInt(s[4]) : 0;
            if (s.length > 3) Diagrams.put(page, componentType.valueOf(s[0]), x, y, Integer.parseInt(s[3]), address, address);
            else
            {
                stations.put(new TileKey("main", x, y), s[0]);
                Diagrams.feedback(page, x, y, 220 + stations.size(), 220 + stations.size());
            }
        }
        model.wireComponents(page, null);
        try
        {
            drawn.open(Arrays.asList(page));
            drawn.initialize("Main");
            for (TileKey station : stations.keySet())
            {
                drawn.stations().setStation(station, true);
                drawn.stations().setPointName(station, stations.get(station));
            }
            drawn.directions().allowEveryPath();
            support.TileLengths.measureEveryTileAs(drawn, 1);
            return running(drawn.buildConfiguration());
        }
        finally
        {
            support.Trees.delete(folder);
        }
    }

    /** The railway of this configuration, simulated and the current one. */
    private static Layout running(String configuration) throws Exception
    {
        Layout built = Layout.fromJSON(configuration, model);
        assertTrue(built.isValid(), "precondition: the drawn railway does not build");
        built.runs().makeCurrent();
        built.setSimulate(true);
        return built;
    }

    /**
     * Drives the train in over these stations and asks whether it may go on over those: in the menu, by autonomy, in a plan
     * and by hand.  Where it may not, its cars are said to be across.
     */
    private static void assertGoesOn(Layout on, int length, boolean goes, String in, String round) throws Exception
    {
        String which = "a train of " + length + " driven " + in + ", on over " + round;
        train.setTrainLength(length);
        for (Point p : on.getPoints())
        {
            p.setLocomotive(null);
            p.setActive(true);
            p.setAutoDestination(true);
        }
        List<Edge> came = way(on, null, in);
        assertNotNull(came, "precondition: no way " + in + " in " + on.getEdges());
        came.get(0).getStart().setLocomotive(train);
        clearSensors(on);
        assertTrue(on.journeys().executePathByHand(came, train, 40, null, -1), "precondition: it was not driven " + in + ": " + Layout.getLastError());
        clearSensors(on);

        Point at = came.get(came.size() - 1).getEnd();
        List<Edge> out = way(on, at, round);
        assertNotNull(out, "precondition: no way " + round + " in " + on.getEdges());
        Point end = out.get(out.size() - 1).getEnd();
        // Autonomy has this way and no other to choose
        for (Point p : on.getPoints())
        {
            p.setAutoDestination(p == end);
            p.setActive(Arrays.asList(round.split(",")).contains(p.getName().split(" ")[0]));
        }

        String why = on.debugPath(train, at, end).get(out);
        assertEquals(on.getPossiblePaths(train, false).contains(out), goes, which + ": offered in the menu; " + why);
        assertEquals(out.equals(on.pickPath(train)), goes, which + ": picked by autonomy");
        assertEquals(plansAWay(on, at, end), goes, which + ": planned by Return Home");
        assertEquals(saysItsCarsAreAcross(why), !goes, which + ": the reason is " + why);
        assertEquals(on.journeys().executePathByHand(out, train, 40, null, -1), goes, which + ": sent by hand");
    }

    /** The rails over these stations, from this copy of the first where one is given; null where there is no such way. */
    private static List<Edge> way(Layout on, Point from, String stations)
    {
        String[] names = stations.split(",", 2);
        if (names.length < 2) return new ArrayList<>();
        for (Edge rail : on.getEdges())
        {
            if (from == null ? !rail.getStart().getName().startsWith(names[0]) : rail.getStart() != from) continue;
            List<Edge> rest = rail.getEnd().getName().startsWith(names[1].split(",")[0]) ? way(on, rail.getEnd(), names[1]) : null;
            if (rest == null) continue;
            rest.add(0, rail);
            return rest;
        }
        return null;
    }

    /**
     * Put down by hand at BottomInnerOtherside, the question of its tail closed, a train of 3 lies on Switch 103 or on
     * Switch 10: a route that sets both otherwise is not in the menu, sent by hand, picked by autonomy or planned
     * (OB-761).  Its cars short of both switches, it goes.
     *
     * MUTATION: in `StandingTrains.walkOneTail` keep no way in, and this fails.
     */
    @Test
    public void testNoSwitchIsSetWhicheverWayATrainPutDownCameIn() throws Exception
    {
        Point at = layout.getPoint("BottomInnerOtherside"), end = layout.getPoint("BottomMainA (eastbound)");
        layout.setSimulate(true);
        clearSensors();
        try
        {
            for (int length : new int[] {0, 2, 3, 4, 5})
            {
                String which = "a train of " + length + " put down at BottomInnerOtherside";
                boolean goes = length < 3;
                train.setTrainLength(length);
                assertTrue(layout.moveLocomotive(OUR_TRAIN, at.getName(), true), "precondition: " + which);
                at.setArrivedFrom("W");
                at.setArrivedAlong(null);

                java.util.Set<String> menu = new java.util.TreeSet<>();
                for (List<Edge> path : layout.getPossiblePaths(train, false)) menu.add(path.get(path.size() - 1).getEnd().getName());
                assertEquals(menu.contains(end.getName()), goes, which + ": the menu has " + menu);
                if (length == 3) assertEquals(menu.toString(), "[BottomInner (northbound)]", which + ": the way clear of both switches");
                List<Edge> picked = layout.pickPath(train);
                assertEquals(picked != null, length < 4, which + ": autonomy picks " + picked);
                if (length == 3) assertTrue(menu.contains(picked.get(picked.size() - 1).getEnd().getName()), which + ": autonomy picks " + picked);
                assertEquals(plansAWay(layout, at, end), goes, which + ": Return Home plans it");
                if (goes) continue;

                assertEquals(sentByHand(layout.debugPath(train, at, end).keySet(), "Switch 103", "Switch 10"), "[]", which + " was sent");
                String said = String.valueOf(layout.explainDestinations(train, true).get(end.getName()));
                assertTrue(saysItsCarsAreAcross(said), which + ": Why Not Moving? says " + said);
            }
        }
        finally
        {
            layout.moveLocomotive(null, at.getName(), true);
        }
    }

    /**
     * A timetable stops at once, and says why, at an entry its train's own cars or its length refuse, which waiting cannot
     * change (OB-769): on from BottomInnerOtherside over the switch under its cars, and into a station too short for it.  Not
     * before the train has come to the entry's start.
     *
     * MUTATION: in `TimetableRun` let `whyItsTrainCannotFit` answer null, or ask it only once the entry is stuck, or not ask
     * `trips`, and this fails.
     */
    @Test
    public void testATimetableStopsAtOnceWhereItsTrainCannotFit() throws Exception
    {
        final long was = Layout.TIMETABLE_STUCK_MS;
        Layout.TIMETABLE_STUCK_MS = 40000;
        layout.setSimulate(true);
        train.setTrainLength(2);
        Point between = layout.getPoint("BottomInnerOtherside"), beyond = layout.getPoint("BottomMainA (eastbound)");
        List<String> onItsWay = new ArrayList<>();
        train.setCallback(Layout.CB_ROUTE_END, z -> onItsWay.add(layout.whyTheTimetableStopped()));
        try
        {
            for (int longest = 0; longest < 3; longest++)
            {
                clearSensors();
                assertTrue(layout.moveLocomotive(OUR_TRAIN, "BottomMainC", true), "precondition: no BottomMainC");
                between.setMaxTrainLength(longest % 2);
                beyond.setMaxTrainLength(longest / 2);
                List<Edge> on = layout.bfs(between, beyond, null);
                layout.setTimetable(new ArrayList<>(Arrays.asList(
                    new org.traincontrol.automation.TimetablePath(train, way(layout, null, "BottomMainC,BottomMainBCPre,Tunnel,BottomInnerOtherside"), 0),
                    new org.traincontrol.automation.TimetablePath(train, on, 0))));

                long began = System.currentTimeMillis();
                assertFalse(layout.executeTimetable(), "the timetable ran a train of 2 past a station for " + longest);
                String why = layout.whyTheTimetableStopped();
                assertTrue(longest == 0 ? saysItsCarsAreAcross(why)
                    : I18n.f("autolayout.errorTrainLengthTooLong", longest == 1 ? "BottomInnerOtherside" : "BottomMainA").equals(why), "it stopped because " + why);
                assertEquals(layout.getUnfinishedTimetablePathIndex(), longest == 1 ? 0 : 1, "the entry it stopped at");
                assertEquals(onItsWay.toString(), longest == 1 ? "[]" : "[null]", "it stopped with its train on the way");
                onItsWay.clear();
                assertTrue(System.currentTimeMillis() - began < Layout.TIMETABLE_STUCK_MS, "it waited for what no wait changes");
                layout.moveLocomotive(null, layout.getLocomotiveLocation(train).getName(), true);
            }
        }
        finally
        {
            Layout.TIMETABLE_STUCK_MS = was;
            train.setCallback(Layout.CB_ROUTE_END, z -> { });
            between.setMaxTrainLength(0);
            beyond.setMaxTrainLength(0);
            layout.setTimetable(new ArrayList<>());
        }
    }

    /**
     * Why Not Moving? gives the same reasons while autonomy runs as at rest, for autonomy and by hand, conflicting switch
     * commands among them (OB-776); for a train on its way, its own route in progress (OB-772).
     *
     * MUTATION: in `LayoutExplanations.firstClearOrWhyNot` give the general line for one of the doors, or not ask `pathHeldBy`, and
     * this fails.
     */
    @Test
    public void testAutonomyRunningGivesTheReasonsGivenAtRest() throws Exception
    {
        clearSensors();
        train.setTrainLength(2);
        assertTrue(layout.moveLocomotive(OUR_TRAIN, "BottomMainC", true), "precondition: no BottomMainC");
        @SuppressWarnings("unchecked")
        Map<Locomotive, List<Edge>> active = (Map<Locomotive, List<Edge>>) Reflect.get(Layout.class, layout, "activeLocomotives");
        for (boolean byHand : new boolean[] {false, true})
        {
            Map<String, String> rest = layout.explainDestinations(train, byHand), running, onItsWay;
            Reflect.set(Layout.class, layout, "running", true);
            try
            {
                running = layout.explainDestinations(train, byHand);
                active.put(train, new ArrayList<>());
                onItsWay = layout.explainDestinations(train, byHand);
            }
            finally
            {
                active.remove(train);
                Reflect.set(Layout.class, layout, "running", false);
            }
            int conflicts = 0;
            for (String at : rest.keySet())
            {
                assertEquals(running.get(at), rest.get(at), at + (byHand ? " by hand" : " by autonomy") + " while autonomy runs");
                if (support.LogTap.says(String.valueOf(rest.get(at)), "autolayout.errorConflictingAccessoryCommands")) conflicts++;
            }
            assertEquals(onItsWay.get("BottomMainA (eastbound)"), I18n.t("autolayout.why.blockedWhileRunning"), "a train on its way");
            assertTrue(conflicts > 5, "precondition: switch commands conflict on the way to few stations: " + rest);
        }
    }

    /** The routes the train was sent by hand, and the switches that moved as it left. */
    private static String sentByHand(java.util.Collection<List<Edge>> routes, String... switches) throws Exception
    {
        List<String> out = new ArrayList<>(), was = new ArrayList<>(), now = new ArrayList<>();
        for (String each : switches) was.add(each + model.getAccessoryByName(each).isSwitched());
        train.setCallback(Layout.CB_ROUTE_START, z ->
        {
            for (String each : switches) now.add(each + model.getAccessoryByName(each).isSwitched());
            now.removeAll(was);
            out.addAll(now);
        });
        try
        {
            assertFalse(routes.isEmpty(), "precondition: no route to send it by");
            for (List<Edge> path : routes) if (layout.journeys().executePathByHand(path, train, 40, null, -1)) out.add("sent " + path);
        }
        finally
        {
            train.setCallback(Layout.CB_ROUTE_START, z -> { });
        }
        return out.toString();
    }

    /** Return Home's own search for a clear route. */
    private static java.lang.reflect.Method plannersRoute() throws Exception
    {
        return Reflect.method(org.traincontrol.automation.HomeStaging.class,
            "firstClearRoute", Map.class, java.util.Set.class, Locomotive.class, Point.class, Point.class);
    }

    /** Whether Return Home finds the train a clear way between these, this railway as it stands. */
    private static boolean plansAWay(Layout on, Point at, Point end) throws Exception
    {
        org.traincontrol.automation.HomeStaging staging = org.traincontrol.automation.HomeStaging.snapshot(on);
        Object start = Reflect.field(org.traincontrol.automation.HomeStaging.class, "start").get(staging);
        return plannersRoute().invoke(staging, start, new java.util.HashSet<String>(), train, at, end) != null;
    }

    private static void clearSensors()
    {
        clearSensors(layout);
    }

    private static void clearSensors(Layout on)
    {
        for (Point p : on.getPoints()) if (p.hasS88()) model.setFeedbackState(p.getS88(), false);
    }

    /**
     * A train that drives on is not sent round over another leg of a switch its cars stand on, which would be set under
     * them as it leaves (OB-745): Switch 99 at 14,11 from BottomSecondary to LowerFront, Switch 103 at 12,5 from
     * BottomInnerOtherside to BottomMainA.  Neither the hand send, the menu, autonomy nor Return Home sends it, and Why Not
     * Moving? says its cars are across, while autonomy runs too (OB-772).  With no length, or one short of the switch, it goes.
     *
     * MUTATION: in `TrainFit.whyItWouldMeetItsOwnTail` for a Body ask the first rail out alone, or in
     * `LayoutExplanations.firstClearOrWhyNot` leave out `cannotFit`, and this fails.
     */
    @Test
    public void testNoSwitchIsSetUnderATrainThatDrivesOn() throws Exception
    {
        layout.setSimulate(true);

        for (String each : new String[] {"RampDown (southbound),BottomSecondary,LowerFront (eastbound),Switch 99,2,0",
            "BottomInner (northbound),BottomInnerOtherside,BottomMainA (eastbound),Switch 103,3,2"})
        {
            String[] c = each.split(",");
            Point end = layout.getPoint(c[2]);
            org.traincontrol.base.Accessory points = model.getAccessoryByName(c[3]);

            for (int n = 4; n < 6; n++)
            {
                int length = Integer.parseInt(c[n]);
                boolean goes = n == 5;
                String which = "a train of " + length + " at " + c[1] + " with its cars back to " + c[0] + ", on to " + c[2];

                clearSensors();
                train.setTrainLength(length);
                assertTrue(layout.moveLocomotive(OUR_TRAIN, c[0], true), "precondition: no " + c[0]);

                try
                {
                    List<Edge> in = null;
                    for (List<Edge> path : layout.getPossiblePaths(train, true))
                    {
                        if (path.size() <= 3 && path.get(path.size() - 1).getEnd().getName().equals(c[1])) in = path;
                    }
                    assertNotNull(in, "precondition: " + c[0] + " offers no way to " + c[1]);
                    assertTrue(layout.journeys().executePathByHand(in, train, 40, null, -1), "precondition: it did not go there");

                    // No sensor in the way, so that what refuses is the rule
                    clearSensors();

                    // The way round that wants the switch as the cars do not have it
                    Point at = layout.getLocomotiveLocation(train);
                    Object lies = in.get(in.size() - 1).getConfigCommands().get(c[3]);
                    assertNotNull(lies, "precondition: the way in does not set " + c[3]);
                    List<Edge> round = null;
                    List<List<Edge>> seen = new ArrayList<>();
                    for (List<Edge> path; round == null && (path = layout.bfs(at, end, seen)) != null; seen.add(path))
                    {
                        for (Edge e : path)
                        {
                            Object wants = e.getConfigCommands().get(c[3]);
                            if (wants != null && wants != lies) round = path;
                        }
                    }
                    assertNotNull(round, "precondition: no way round to " + c[2] + " by the other leg of " + c[3]);

                    boolean was = points.isSwitched();
                    boolean offered = false;
                    for (List<Edge> path : layout.getPossiblePaths(train, false)) offered |= path.equals(round);

                    if (!goes)
                    {
                        List<String> set = new ArrayList<>();
                        train.setCallback(Layout.CB_ROUTE_START, z ->
                        {
                            if (points.isSwitched() != was) set.add(c[3] + " set at speed " + z.getSpeed() + ", standing at " + at);
                        });
                        boolean sent;
                        try
                        {
                            sent = layout.journeys().executePathByHand(round, train, 40, null, -1);
                        }
                        finally
                        {
                            train.setCallback(Layout.CB_ROUTE_START, z -> { });
                        }
                        assertEquals(set.toString(), "[]", which + ": the switch moved under its cars");
                        assertFalse(sent, which + ": sent by hand");

                        List<Edge> picked = layout.pickPath(train);
                        assertNotNull(picked, which + ": autonomy has no way left at all");
                        assertNotEquals(picked, round, which + ": autonomy picks it");
                        String said = String.valueOf(layout.explainDestinations(train, true).get(end.getName()));
                        assertTrue(saysItsCarsAreAcross(said), which + ": Why Not Moving? says " + said);
                        Reflect.set(Layout.class, layout, "running", true);
                        try
                        {
                            said = String.valueOf(layout.explainDestinations(train, true).get(end.getName()));
                        }
                        finally
                        {
                            Reflect.set(Layout.class, layout, "running", false);
                        }
                        assertTrue(saysItsCarsAreAcross(said), which + ": Why Not Moving? while autonomy runs says " + said);
                    }
                    assertEquals(offered, goes, which + ": offered in the menu");
                    assertEquals(layout.isPathClear(round, train, false), goes, which + ": the path check itself");

                    assertEquals(plansAWay(layout, at, end), goes, which + ": Return Home plans it over the switch");
                }
                finally
                {
                    layout.moveLocomotive(null, layout.getLocomotiveLocation(train).getName(), true);
                }
            }
        }
    }
}
