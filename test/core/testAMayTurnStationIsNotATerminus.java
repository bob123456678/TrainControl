package core;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.DestinationTable;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * A train that cannot reverse may still be sent to a station trains MAY turn at (Adam, MT-367).
 *
 * "EN57-947 is not allowed to go to BottomMainB, even though it 'may' reverse (is not a terminus). It is correctly
 * barred from BottomMainC, a terminus."
 *
 * The question is about the SQUARE, not this copy of it: BottomMainB has a copy a train can stand at without turning,
 * BottomMainC, a compulsory turn, has none (OB-205).
 *
 * MUTATION: drop the way-through clause and the BottomMainB claim fails; drop the whole terminus rule and the
 * BottomMainC claim fails; drop `isAutoDestination` and the berth claim fails.
 *
 * @author Adam
 */
public class testAMayTurnStationIsNotATerminus
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static AutonomySession session;
    private static Layout layout;
    private static Locomotive train;
    private static Boolean wasReversible;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.TestStation.simulated();

        session = new AutonomySession(sandbox.getFolder());

        session.open(support.LayoutSandbox.wiredPages(model));

        model.parseAuto(session.buildConfiguration());

        layout = model.getAutoLayout();

        if (layout == null) throw new AssertionError("the snapshot did not build");

        List<String> names = model.getLocList();

        if (names.isEmpty()) throw new AssertionError("this fixture has no locomotives");

        train = model.getLocByName(names.get(0));

        wasReversible = train.isReversible();

        // Borrowed from the real database and given back: the suite runs against the live LocDB.
        train.setReversible(false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (train != null && wasReversible != null) train.setReversible(wasReversible);
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /** The claim: a square trains MAY turn at is still offered to a train that cannot turn. */
    @Test
    public void testAMayTurnSquareIsStillOffered() throws Exception
    {
        Point turning = named("BottomMainB (eastbound, reverse)");

        assertTrue(turning.isTerminus(),
            "precondition: " + turning.getName() + " is not emitted as a terminus, so it is not the"
            + " case MT-367 is about - the whole point is that the flag cannot tell a MAY-turn copy"
            + " from a compulsory one");

        assertTrue(aWayThroughExists(turning),
            "precondition: no copy of " + turning.getName() + " lets a train stand there without"
            + " turning, so this square really is one a non-reversible train could not leave and the"
            + " claim below would be wrong");

        assertTrue(layout.isOfferableToOperator(turning, train),
            train.getName() + " cannot be sent to " + turning.getName() + " even though the square has"
            + " a way through. Adam, MT-367: \"EN57-947 is not allowed to go to BottomMainB, even"
            + " though it 'may' reverse (is not a terminus)\" - OB-205 claim 1 asks isTerminus(), which"
            + " claims 2 and 3 of the same issue say cannot tell the two apart");
    }

    @DataProvider
    public Object[][] refusalsToStart()
    {
        return new Object[][] {{"autolayout.why.paused"}, {"autolayout.ui.whyNotStartedByAutonomy"}};
    }

    /**
     * What stops autonomy starting the train is the first reason in every row it leaves to a hand send, and nothing else
     * in the table changes by it (OB-852).  A train that cannot turn at BottomMainB can go there now; paused, the row says
     * so, not that every train must turn around there.  The other refusal is its own station, out of service.
     *
     * MUTATION: in `DestinationTable.file`, prefer the copy autonomy could choose only among those `NOT_NOW`; or in
     * `reasonOf`, give the station's own reason alone, or the pause as "see above".
     */
    @Test(dataProvider = "refusalsToStart")
    public void testWhatStopsTheStartIsTheFirstReasonOfAByHandRow(String first) throws Exception
    {
        final String byHand = DestinationTable.Status.BY_HAND + " ", canGo = DestinationTable.Status.CAN_GO + " ";
        final Point was = layout.getLocomotiveLocation(train), at = named("BottomSecondary");
        final Locomotive there = at.getCurrentLocomotive();

        at.setLocomotive(null);
        if (was != null) was.setLocomotive(null);
        at.setLocomotive(train);

        try
        {
            final Map<String, String> free = answers(), expected = new TreeMap<>();
            assertEquals(free.get("BottomMainB"), canGo, "precondition: " + free);
            assertTrue(free.toString().contains("=" + byHand), "precondition: no station is by hand only: " + free);

            for (Map.Entry<String, String> row : free.entrySet())
            {
                expected.put(row.getKey(), row.getValue().equals(canGo) ? byHand + I18n.t(first)
                    : row.getValue().replace(byHand, byHand + I18n.t(first) + "\n"));
            }

            if (first.equals("autolayout.why.paused")) train.setAutonomyPaused(true);
            else at.setActive(false);

            assertEquals(answers(), expected);
        }
        finally
        {
            train.setAutonomyPaused(false);
            at.setActive(true);
            at.setLocomotive(null);
            if (was != null) was.setLocomotive(train);
            if (there != null && there != train) at.setLocomotive(there);
        }
    }

    /** Each station's answer and reason for the train where it stands, as both why doors show them. */
    private static Map<String, String> answers()
    {
        final DestinationTable table = new DestinationTable(layout, train);
        final Map<String, String> said = new TreeMap<>();

        for (String point : table.points())
            table.file(point, session.getStationIndex().describe(layout.getPoint(point)), "", point);
        for (DestinationTable.Row row : table.rows()) said.put(row.station, row.status + " " + row.reason);

        return said;
    }

    /**
     * And the control: a square every way in turns the train at is still refused.  The compulsory case is his railway's
     * own, so nothing is arranged.
     */
    @Test
    public void testACompulsoryTerminusIsStillRefused() throws Exception
    {
        Point terminus = named("BottomMainC");

        assertTrue(terminus.isTerminus() && !aWayThroughExists(terminus),
            "precondition: BottomMainC is not a compulsory turn on this fixture any more (terminus="
            + terminus.isTerminus() + "), so it is not the square Adam said is correctly barred");

        assertFalse(layout.isOfferableToOperator(terminus, train),
            train.getName() + " cannot reverse and is still offered " + terminus.getName()
            + ", where every way to be on that square turns it. Adam: \"It is correctly barred"
            + " from BottomMainC, a terminus\" - and it must stay barred");
    }

    /**
     * The half of a compulsory turn that is spelled `reversing` is refused too (Adam, MT-367: "still offered it for
     * 2-8-4 3505."): to a train that cannot reverse, the builder's two spellings of a turning copy, `terminus` and
     * `reversing`, say one thing.  BottomMainC builds to one copy spelled `terminus`, re-spelled `reversing` here.
     */
    @Test
    public void testTheReversingCopyOfACompulsoryTurnIsRefusedToo() throws Exception
    {
        Point reversing = named("BottomMainC");

        assertTrue(reversing.isAutoDestination(),
            "precondition: that copy is not one autonomy may choose, so the berth exemption applies"
            + " and refusing it is not what this claim is about");

        // THE SPELLING HAS TO BE ARRANGED: the claim is about a COMPULSORY case with a copy spelled `reversing`, and
        // BottomMainC is spelled `terminus`.  Any plain sibling is closed too, so the claim holds if the square ever
        // grows one.
        List<Point> closed = new java.util.ArrayList<>();

        boolean wasTerminus = false;

        try
        {
            for (Point sibling : layout.getPoints())
            {
                if (!reversing.isSamePlaceAs(sibling)) continue;

                if (sibling == reversing || sibling.isTerminus() || sibling.isReversing()) continue;

                sibling.setTerminus(true);

                closed.add(sibling);
            }

            // A Point refuses to be both ("Terminus stations cannot be set as reversing") and this copy IS a terminus:
            // cleared first, put back in the finally.
            wasTerminus = reversing.isTerminus();

            if (wasTerminus) reversing.setTerminus(false);

            reversing.setReversing(true);

            assertTrue(reversing.isReversing(),
                "the copy under test could not be made a reversing point, so the spelling this claim"
                + " is about is not present");

            assertFalse(reversing.isTerminus(),
                "that copy carries the terminus flag too, so the old rule would already have refused"
                + " it and this claim cannot fail");

            assertFalse(aWayThroughExists(reversing),
                "closing every plain copy left a way through anyway, so this is still a MAY-turn"
                + " square and being offered would be correct: " + closed);

            assertFalse(layout.isOfferableToOperator(reversing, train),
                train.getName() + " cannot reverse and is still offered " + reversing.getName()
                + ". Every way to be on that square turns the train round; that this copy is spelled"
                + " \"reversing\" rather than \"terminus\" is the builder's choice about whether a"
                + " train may STOP there, and says nothing to a locomotive that cannot back out.");
        }
        finally
        {
            reversing.setReversing(false);

            if (wasTerminus) reversing.setTerminus(true);

            for (Point sibling : closed) sibling.setTerminus(false);
        }
    }

    /** And the exemption OB-205 was careful to keep: a parking berth is still offered. */
    @Test
    public void testAParkingBerthIsStillOffered() throws Exception
    {
        Point berth = named("TunnelLongPark");

        assertTrue(berth.isTerminus() && !berth.isAutoDestination(),
            "precondition: " + berth.getName() + " is not a terminus autonomy leaves alone, so it is"
            + " not the berth this exemption is about");

        assertTrue(layout.isOfferableToOperator(berth, train),
            "a parking berth was refused to a train that cannot reverse. Adam's ruling of 2026-09-01"
            + " is that \"the operator asking for that BERTH by hand is no longer refused\", and"
            + " OB-205 narrowed the rule around that case rather than over it");
    }

    /**
     * And with the train able to reverse, the compulsory terminus comes back: otherwise a rule that never looks at the
     * train would satisfy every claim above.
     */
    @Test(dependsOnMethods = "testACompulsoryTerminusIsStillRefused")
    public void testAReversibleTrainIsOfferedTheTerminus() throws Exception
    {
        Point terminus = named("BottomMainC");

        try
        {
            train.setReversible(true);

            assertTrue(layout.isOfferableToOperator(terminus, train),
                "a train that CAN reverse is refused " + terminus.getName() + ", so the rule is not"
                + " about the locomotive at all and the refusal above says nothing about reversing");
        }
        finally
        {
            train.setReversible(false);
        }
    }

    /**
     * On his railway: autonomy does not choose BottomMainB's turning copy for a reversible train of 4, which no station
     * reachable from there takes, and does for one of 3, which BottomInner beyond it takes (a train turned there never
     * moved again, and Return Home found no plan for anyone).
     *
     * MUTATION: drop the clause from `barredFromAutonomy` and the first assertion fails.
     */
    @Test
    public void testATrainOfFourIsNotTurnedWhereItCouldNotLeave() throws Exception
    {
        Point turning = named("BottomMainB (eastbound, reverse)");

        assertTrue(turning.isTerminus(), "precondition: " + turning.getName() + " is not a terminus");

        // Anywhere else to stand: the standing reasons do not depend on where the train is, only that it is somewhere
        Point elsewhere = null;

        for (Point p : layout.getPoints())
        {
            if (p.isDestination() && !p.isSamePlaceAs(turning) && p.getCurrentLocomotive() == null
                && (p.getMaxTrainLength() == null || p.getMaxTrainLength() == 0 || p.getMaxTrainLength() >= 4))
            {
                elsewhere = p;
                break;
            }
        }

        assertNotNull(elsewhere, "precondition: nowhere else on the railway to stand the train");

        Integer wasLength = train.getTrainLength();

        try
        {
            train.setReversible(true);
            train.setTrainLength(4);

            assertTrue(layout.moveLocomotive(train.getName(), elsewhere.getName(), false),
                "precondition: the train could not be stood at " + elsewhere.getName());

            assertTrue(layout.destinationsBarredFromAutonomy(train).contains(turning.getName()),
                "autonomy may still turn a reversible train of 4 at " + turning.getName() + ", where every station"
                + " it leads to is shorter - the train never moves again, and Return Home finds no plan for anyone"
                + " (E2E-B1): " + layout.explainDestinations(train).get(turning.getName()));

            long began = System.currentTimeMillis();

            layout.pickPath(train);

            long took = System.currentTimeMillis() - began;

            assertTrue(took < 1000, "a pick on his railway took " + took + " ms");

            // THE CONTROL: a train of 3 fits BottomInner, which the turning copy leads to
            train.setTrainLength(3);

            assertFalse(layout.destinationsBarredFromAutonomy(train).contains(turning.getName()),
                "a reversible train of 3, which can leave " + turning.getName() + " for BottomInner, is kept from it: "
                + layout.explainDestinations(train).get(turning.getName()));
        }
        finally
        {
            train.setTrainLength(wasLength);
            train.setReversible(false);

            layout.moveLocomotive(null, elsewhere.getName(), true);
        }
    }

    /**
     * On his railway: Return Home names a train of 4 standing on BottomMainB's turning copy, from which nothing it fits
     * can be reached, rather than answering that no plan was found (OB-325).
     *
     * MUTATION: drop the first-move scan from `HomeStaging.plan` and this fails.
     */
    @Test
    public void testReturnHomeNamesATrainThatCannotLeaveTheTurningCopy() throws Exception
    {
        Point turning = named("BottomMainB (eastbound, reverse)");

        // A home anywhere else that would take the train, so that the only thing in its way is where it stands
        Point home = null;

        for (Point p : layout.getPoints())
        {
            if (p.isDestination() && p.isActive() && !p.isTerminus() && !p.isSamePlaceAs(turning)
                && p.getCurrentLocomotive() == null
                && (p.getMaxTrainLength() == null || p.getMaxTrainLength() == 0 || p.getMaxTrainLength() >= 4))
            {
                home = p;
                break;
            }
        }

        assertNotNull(home, "precondition: no station on the railway would take a train of 4 as its home");

        Point hadHome = layout.getHomeStation(train);
        Integer wasLength = train.getTrainLength();

        try
        {
            train.setReversible(true);
            train.setTrainLength(4);

            assertTrue(layout.moveLocomotive(train.getName(), turning.getName(), false),
                "precondition: the train could not be stood on " + turning.getName());

            layout.setHomeLocomotive(home.getName(), train.getName());

            long began = System.currentTimeMillis();

            HomeStaging.Plan plan = HomeStaging.snapshot(layout).plan();

            long took = System.currentTimeMillis() - began;

            assertTrue(plan.getBlocked().contains(train), "Return Home did not name the train of 4 that cannot leave "
                + turning.getName() + " - it answered " + plan.getOutcome() + " after " + took + " ms, naming "
                + plan.getBlocked() + " (OB-325)");

            List<String> why = plan.getReasons().get(train);

            assertTrue(why != null && why.stream().anyMatch(s -> s.contains("BottomMainB")),
                "the reason does not say where the train is stuck: " + why);

            assertTrue(took < 5000, "naming the train took " + took + " ms - the whole fleet was searched first");
        }
        finally
        {
            train.setTrainLength(wasLength);
            train.setReversible(false);

            layout.moveLocomotive(null, turning.getName(), true);
            layout.setHomeLocomotive(home.getName(), null);

            if (hadHome != null) layout.setHomeLocomotive(hadHome.getName(), train.getName());
        }
    }

    /**
     * Whether any copy of this square lets a train stand there without being turned, worked out from the Points so the
     * preconditions state the railway, not the answer.
     */
    private static boolean aWayThroughExists(Point square)
    {
        for (Point sibling : layout.getPoints())
        {
            if (sibling == square || !square.isSamePlaceAs(sibling)) continue;

            if (!sibling.isTerminus() && !sibling.isReversing()) return true;
        }

        return false;
    }

    private static Point named(String name)
    {
        for (Point p : layout.getPoints())
        {
            if (name.equals(p.getName())) return p;
        }

        throw new AssertionError("the snapshot has no Point called " + name
            + ", so it is about a railway that has moved");
    }

    /**
     * On his railway the right-click menu offers a standing train the same stations every time it is asked (Adam: "Fix
     * B1"): twelve asks gave twelve menus, because the shortest routes throw Switches 51 and 99 both ways and the
     * search let them hide the clear ones.  ALONE: the other standing trains shut the lower level off with occupied
     * track, so they are lifted off for the question and put back.
     *
     * MUTATION: key the route search on the square alone again and this fails.
     */
    @Test
    public void testTheMenuOffersTheSameStationsEveryTime() throws Exception
    {
        Point at = named("BottomMainA (eastbound)");

        Integer wasLength = train.getTrainLength();

        // Every train standing, and where, to be put back as found
        java.util.Map<String, Locomotive> standing = new java.util.LinkedHashMap<>();

        for (Point p : layout.getPoints())
        {
            if (p.getCurrentLocomotive() != null) standing.put(p.getName(), p.getCurrentLocomotive());
        }

        try
        {
            for (String p : standing.keySet()) layout.moveLocomotive(null, p, true);

            train.setReversible(true);
            train.setTrainLength(1);

            assertTrue(layout.moveLocomotive(train.getName(), at.getName(), false),
                "precondition: the train could not be stood on " + at.getName());

            java.util.Set<String> first = null;

            long began = System.currentTimeMillis();

            for (int ask = 1; ask <= 12; ask++)
            {
                java.util.Set<String> offered = new java.util.TreeSet<>();

                for (List<org.traincontrol.automation.Edge> path : layout.getPossiblePaths(train, false))
                {
                    offered.add(path.get(path.size() - 1).getEnd().getName());
                }

                if (first == null) first = offered;

                assertEquals(offered, first, "the menu for a train standing alone at " + at.getName() + " changed between"
                    + " ask 1 and ask " + ask + " (RSA59-B1)");
            }

            long took = System.currentTimeMillis() - began;

            assertTrue(first.stream().anyMatch(n -> n.startsWith("ParkingTrack5")) && first.stream().anyMatch(n ->
                n.startsWith("LowerBack")), "the lower level is not offered from " + at.getName() + ": " + first);

            assertTrue(took < 12 * 2000, "twelve asks took " + took + " ms");

            // And Why Not Moving? by hand has nothing against any of them
            java.util.Map<String, String> why = layout.explainDestinations(train, true);

            for (String lower : new String[] {"LowerBack", "LowerFront (eastbound)", "LowerFront (eastbound, reverse)",
                "LowerParkingOuter", "ParkingTrack4", "ParkingTrack5", "ParkingTrack6", "ParkingTrack7", "ParkingTrack8",
                "ParkingTrack9", "ParkingTrack10"})
            {
                assertTrue(first.contains(lower), lower + " is not offered from " + at.getName() + ": " + first);

                assertNull(why.get(lower), "Why Not Moving? (by hand) gives a reason against " + lower + ", which the"
                    + " menu offers: " + why.get(lower));
            }
        }
        finally
        {
            train.setTrainLength(wasLength);
            train.setReversible(false);

            layout.moveLocomotive(null, at.getName(), true);

            for (java.util.Map.Entry<String, Locomotive> was : standing.entrySet())
            {
                layout.moveLocomotive(was.getValue().getName(), was.getKey(), false);
            }
        }
    }
}
