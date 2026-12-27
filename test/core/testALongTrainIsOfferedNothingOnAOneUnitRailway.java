package core;

import java.util.List;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import support.TileLengths;

/**
 * A railway where every section really is one unit, and what the room rule says on it.  A section is not a tile (it
 * can be many), so a test that set every TILE to one unit measured the wrong thing.
 *
 * `single-switch` has every edge two to four tiles, five squares a train may stand on and three berths, and the claim
 * is asserted from EVERY start square.  Three measurements, one train, opposite answers: nothing measured
 * admits everything (*"generally, allow it"*), one unit per section refuses the nine-unit train everywhere, and the
 * one-unit train is still welcome on the same railway. Without the third, the middle one would pass on a railway that
 * offers nothing to anybody.
 *
 * @author Adam
 */
public class testALongTrainIsOfferedNothingOnAOneUnitRailway
{
    /**
     * Every square a train may be placed on, which makes the claim not start-dependent. Named rather than discovered: a
     * list read off the layout would shrink silently if the fixture changed, and a claim over an empty list passes for
     * nothing. The scenario's README states these as invariants.
     */
    private static final String[] EVERY_START =
    {
        "WestEnd", "Approach (eastbound)", "Approach (westbound)", "MainPlatform", "BranchPlatform"
    };

    private static support.Scenario scenario;

    private static Locomotive train;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = support.Scenario.open("single-switch");

        train = scenario.newTrain("one-unit railway probe", 62);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /**
     * The fixture is the shape the claim needs: sections of a few units, not of eighteen. Asserted first and
     * separately, because if an edge here ever became long enough to hold a nine-unit train the claim below would go
     * green for the wrong reason and nobody would be told.
     */
    @Test
    public void testEverySectionReallyIsOneUnit() throws Exception
    {
        TileLengths.measureEveryTileAs(scenario.getSession(), 1);

        int longest = 0;

        StringBuilder what = new StringBuilder();

        for (Edge edge : scenario.build().getEdges())
        {
            longest = Math.max(longest, edge.getLength());

            what.append(" ").append(edge.getName()).append("=").append(edge.getLength());
        }

        assertTrue(longest > 0,
            "no edge on this railway has a length at all after every square was measured at one unit,"
            + " so the claims below would be about an unmeasured railway - which the guard declines to"
            + " judge and therefore admits:" + what);

        assertTrue(longest < 9,
            "the longest section here is " + longest + " units, which holds the nine-unit train - so"
            + " \"one unit per section\" no longer means what this class asserts and the refusal below"
            + " would be testing nothing:" + what);
    }

    /**
     * With every section one unit, the nine-unit train is offered nothing at all, from ANY square: not just "no berth",
     * because on a railway measured this tightly there is nowhere the train fits.
     *
     * MUTATION: `>=` in place of `>` at `TrainFit.whyTooLongForThisRoute`'s comparison does not move this (nine is never
     * two); measuring the fixture at nine units a square does, and the control below asserts that from the other side.
     */
    @Test
    public void testTheNineUnitTrainIsOfferedNothingFromAnySquare() throws Exception
    {
        TileLengths.measureEveryTileAs(scenario.getSession(), 1);

        StringBuilder offered = new StringBuilder();

        for (String start : EVERY_START)
        {
            List<String> here = destinationsFrom(start, 9);

            if (!here.isEmpty()) offered.append(" ").append(start).append("->").append(here);
        }

        assertEquals(offered.toString(), "",
            "a nine-unit train is still offered somewhere on a railway whose longest section is four"
            + " units:" + offered + ". Every one of those is a refusal the room rule did not make");
    }

    /**
     * And the control: the same railway, the same squares, a train that fits, is offered everything; without it the
     * claim above passes on a railway that offers nothing to anybody.
     */
    @Test
    public void testTheOneUnitTrainIsStillOfferedSomewhereFromEverySquare() throws Exception
    {
        TileLengths.measureEveryTileAs(scenario.getSession(), 1);

        StringBuilder empty = new StringBuilder();

        for (String start : EVERY_START)
        {
            if (destinationsFrom(start, 1).isEmpty()) empty.append(" ").append(start);
        }

        assertEquals(empty.toString(), "",
            "a one-unit train is offered nothing from" + empty + " on a railway measured at one unit a"
            + " square, so the refusal above says nothing about lengths - it says this railway offers"
            + " nothing to anybody");
    }

    /**
     * Unmeasured is unknown, not zero: with nothing measured the same long train is welcome again (*"generally, allow
     * it."*). The strongest form of the control: one railway, one train, two measurements, opposite answers.
     */
    @Test
    public void testTheSameTrainIsWelcomeWhenNothingIsMeasured() throws Exception
    {
        TileLengths.measureEveryTileAs(scenario.getSession(), 1);

        List<String> whenTight = destinationsFrom("Approach (eastbound)", 9);

        TileLengths.measureEveryTileAs(scenario.getSession(), 0);

        List<String> whenUnmeasured = destinationsFrom("Approach (eastbound)", 9);

        assertTrue(whenTight.isEmpty(),
            "the nine-unit train was offered " + whenTight + " on one-unit sections");

        assertFalse(whenUnmeasured.isEmpty(),
            "the same train is offered nothing on a railway where NOTHING is measured, so the guard is"
            + " refusing on the absence of a measurement rather than on a measurement - which makes"
            + " every unmeasured layout unusable and is the failure its own comment says was removed"
            + " once already");
    }

    /** Where the railway offers to send the train, this long and standing alone on a square of this name. */
    private static List<String> destinationsFrom(String start, int length) throws Exception
    {
        train.setTrainLength(length);

        Layout built = scenario.build();

        assertTrue(built.moveLocomotive(train.getName(), start, false), "precondition: the train could not be stood on"
            + " \"" + start + "\", so the claim that names it is asserting about nothing");

        return support.Scenario.endsOffered(built, train);
    }
}
