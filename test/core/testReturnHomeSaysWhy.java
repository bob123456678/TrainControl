package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.LayoutSandbox;
import support.LogTap;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

/**
 * A Return Home plan that fails says, in the log, why each train cannot get home (FR-078, MT-346).
 *
 * Each claim finds the sentence for the rule that actually refused and checks it carries the numbers or names the
 * operator would act on.  The log is read as well as the plan, since a reason never written is what the request was
 * about.
 *
 * @author Adam
 */
public class testReturnHomeSaysWhy
{
    private static LayoutSandbox sandbox;

    private static MarklinControlStation model;

    /** Clear of testHomeStaging's 8890s. */
    private static final int S88_BASE = 8860;

    private static final String LOC = "RHW alpha";

    /** A second train, for the claims that need two homes. */
    private static final String OTHER = "RHW bravo";

    private static Locomotive loc;
    private static Locomotive other;

    private static final List<String> logged = Collections.synchronizedList(new ArrayList<String>());

    private static final Handler listening = LogTap.messagesInto(logged);

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model: `init` reads the machine-global layout preference and would otherwise open Adam's real
        // railway (OB-111).
        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();
        model.stop();

        loc = model.newMM2Locomotive(LOC, 91);
        other = model.newMM2Locomotive(OTHER, 92);

        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(listening);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(listening);

        if (model != null) model.deleteLoc(LOC);

        if (model != null) model.deleteLoc(OTHER);

        if (sandbox != null) sandbox.close();
    }

    @BeforeMethod
    public void noLengthIsKnown()
    {
        loc.setTrainLength(0);
    }

    /** A home too short for the train says so, with both lengths. */
    @Test
    public void testAHomeTooShortForTheTrainSaysSoWithBothLengths() throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations("RHW A", "RHW B", "RHW D").rail("RHW A", "RHW D", 20)
            .rail("RHW D", "RHW A", 20).rail("RHW A", "RHW B", 20).rail("RHW B", "RHW A", 20).layout();

        stand(layout, loc, "RHW A", "RHW D");
        layout.getPoint("RHW D").setMaxTrainLength(4);
        loc.setTrainLength(6);

        logged.clear();

        HomeStaging.Plan plan = layout.planReturnToHome();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.IMPOSSIBLE,
            "precondition: a six-unit train homed on a platform limited to four is not refused, so"
            + " there is no failure here to explain");

        List<String> why = plan.getReasons().get(loc);

        assertNotNull(why, "the plan refused " + LOC + " and kept no reason for it: "
            + plan.getReasons() + ". Adam, FR-078: \"state the reason why the layout doesn't allow a"
            + " locomotive to go to its home in the log (length, blocked, etc.)\"");

        assertTrue(anyMentions(why, "RHW D", "6", "4"),
            "the reason given for a six-unit train refused a four-unit home does not name the home and"
            + " both lengths, so it does not say what to change: " + why);

        assertTrue(anyLoggedMentions(LOC, "RHW D", "6", "4"),
            "the length reason was kept in the plan and never written to the log, which is where Adam"
            + " asked for it. Logged: " + logged);
    }

    /** A home with no way in says there is no route, and names both ends. */
    @Test
    public void testAHomeWithNoWayInSaysThereIsNoRoute() throws Exception
    {
        // Out of the home, and nothing back in: the station exists and the train can never reach it.
        Layout layout = TrackPlan.on(model, S88_BASE).stations("RHW A", "RHW B", "RHW E").line("RHW A", "RHW B", "RHW A")
            .rail("RHW E", "RHW B").layout();

        stand(layout, loc, "RHW A", "RHW E");

        HomeStaging.Plan plan = layout.planReturnToHome();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.IMPOSSIBLE,
            "precondition: a home with no edge into it is not refused");

        List<String> why = plan.getReasons().get(loc);

        assertNotNull(why, "the plan refused a home nothing leads to and kept no reason: "
            + plan.getReasons());

        assertTrue(anyMentions(why, "RHW A", "RHW E"),
            "the reason for a home no edge leads into does not name where the train stands and where it"
            + " is trying to go: " + why);

        assertTrue(!anyMentions(why, "RHW E", "4"),
            "a home with no length limit was described as too short, which is a sentence about a rule"
            + " that did not refuse: " + why);
    }

    /** The control: a plan that succeeds carries no reasons, so a reason is never noise. */
    @Test
    public void testAPlanThatSucceedsGivesNoReasons() throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations("RHW A", "RHW B", "RHW F")
            .line("RHW B", "RHW A", "RHW F", "RHW A", "RHW B").layout();

        stand(layout, loc, "RHW A", "RHW F");

        HomeStaging.Plan plan = layout.planReturnToHome();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.READY,
            "precondition: a train with a clear run to an empty home was not planned");

        assertTrue(plan.getReasons().isEmpty(),
            "a plan that succeeded still carries reasons, so the log would explain a failure that did not"
            + " happen: " + plan.getReasons());
    }

    /**
     * A home square emitted as two copies, one of which is not a destination, still says "too short":
     * `Point.validateTrainLength` answers yes for the copy that is not a destination, so asking "is ANY copy long
     * enough" suppressed the length sentence.
     */
    @Test
    public void testAHomeWithABarredCopyStillSaysItIsTooShort() throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations("RHW A", "RHW D").onTheSensorOf("RHW D", false, "RHW D (barred)")
            .block("RHW-D", "RHW D", "RHW D (barred)").rail("RHW A", "RHW D", 20).rail("RHW D", "RHW A", 20)
            .rail("RHW D (barred)", "RHW A", 20).layout();

        stand(layout, loc, "RHW A", "RHW D");
        layout.getPoint("RHW D").setMaxTrainLength(4);

        assertTrue(layout.getPoint("RHW D").isSamePlaceAs(layout.getPoint("RHW D (barred)")),
            "precondition: the two copies are not one square, so this is the single-copy case again");

        loc.setTrainLength(6);

        HomeStaging.Plan plan = layout.planReturnToHome();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.IMPOSSIBLE,
            "precondition: a six-unit train homed on a four-unit platform is not refused");

        List<String> why = plan.getReasons().get(loc);

        assertNotNull(why, "no reason was kept: " + plan.getReasons());

        assertTrue(anyMentions(why, "RHW D", "6", "4"),
            "a six-unit train refused a four-unit home whose square also has a copy trains cannot stop"
            + " at was told something other than that the home is too short: " + why
            + ". The copy that is not a destination answered the length question (TDR-B3)");
    }

    /** A home switched out of service says so. */
    @Test
    public void testAHomeOutOfServiceSaysSo() throws Exception
    {
        Layout layout = awayFromHome("RHW A", "RHW H");

        layout.getPoint("RHW H").setActive(false);

        assertSays(layout.planReturnToHome(), "autolayout.whyHomeOutOfService", "RHW H");
    }

    /** A home that excludes the train says so. */
    @Test
    public void testAHomeThatExcludesTheTrainSaysSo() throws Exception
    {
        Layout layout = awayFromHome("RHW A", "RHW H");

        layout.getPoint("RHW H").setExcludedLocs(Collections.singleton(loc));

        assertSays(layout.planReturnToHome(), "autolayout.whyHomeExcludesIt", "RHW H");
    }

    /** A train standing on a square switched out of service says it cannot start from there. */
    @Test
    public void testAStartOutOfServiceSaysSo() throws Exception
    {
        Layout layout = awayFromHome("RHW A", "RHW H");

        layout.getPoint("RHW A").setActive(false);

        assertSays(layout.planReturnToHome(), "autolayout.whyHomeStartOutOfService", "RHW A");
    }

    /** Two homes on one detection section say which two. */
    @Test
    public void testTwoHomesOnOneSectionSayWhichTwo() throws Exception
    {
        assertSays(twoHomesOnOneSection("RHW A", "RHW B", "RHW G", "RHW J").planReturnToHome(),
            "autolayout.whyHomeSharesASection", "RHW G", OTHER, "RHW J");
    }

    /**
     * Where the search only ran out of room, the home another train stands on is named, and nothing is claimed
     * impossible.
     */
    @Test
    public void testAnOccupiedHomeIsNamedWhenNoArrangementIsFound() throws Exception
    {
        HomeStaging.Plan plan = eachOnTheOthersHome("RHW A", "RHW B").planReturnToHome();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.NO_PLAN_FOUND,
            "precondition: two trains swapping places on a line with no passing loop was not a search that"
            + " ran out, so the sentence under test is not the one that would be said");

        assertSays(plan, "autolayout.whyHomeOccupied", "RHW A", OTHER);
    }

    /**
     * The reasons name squares, not the direction copies the builder made of them.
     */
    @Test
    public void testTheReasonsNameSquaresNotCopies() throws Exception
    {
        Layout layout = awayFromHome("RHW A (westbound)", "RHW K (eastbound, reverse)");

        layout.getPoint("RHW K (eastbound, reverse)").setActive(false);

        HomeStaging.Plan plan = layout.planReturnToHome();

        List<String> why = plan.getReasons().get(loc);

        assertNotNull(why, "precondition: the plan (" + plan.getOutcome() + ") kept no reason: " + plan.getReasons());

        assertTrue(anyMentions(why, "RHW K"), "precondition: no reason names the home: " + why);

        for (String sentence : why)
        {
            assertTrue(!sentence.contains("eastbound") && !sentence.contains("westbound")
                && !sentence.contains("reverse"),
                "a Return Home reason names the builder's copy of a square, heading and all: \"" + sentence
                + "\" (TDR-C8)");
        }
    }

    /**
     * A planned move names the square it goes to, not the builder's copy of it: the "planned" lines are logged beside
     * the reasons.
     */
    @Test
    public void testAPlannedMoveNamesTheSquare() throws Exception
    {
        HomeStaging.Plan plan = awayFromHome("RHW A (westbound)", "RHW P (eastbound, reverse)").planReturnToHome();

        assertEquals(plan.getOutcome(), HomeStaging.Outcome.READY,
            "precondition: a clear run to an empty home was not planned: " + plan.getReasons());

        assertTrue(!plan.getMoves().isEmpty(), "precondition: the plan has no moves to name");

        for (HomeStaging.Move move : plan.getMoves())
        {
            String line = move.toString();

            assertTrue(line.contains("RHW P"), "precondition: the planned move does not name the home: " + line);

            assertTrue(!line.contains("eastbound") && !line.contains("reverse"),
                "the planned move, which the log shows as the plan, names the builder's copy of the home: \""
                + line + "\" (TDR-C9)");
        }
    }

    /**
     * Every reason a plan gives names squares, across every sentence the refusals can reach, each checked for the
     * sentence it must produce.  Not reached: "the start is not a station", "the home is not a station" and "no
     * arrangement found" (the loader or the search decides those first) and the fallback at the end of `whyNotHome`.
     */
    @Test
    public void testEveryReachableReasonNamesSquaresNotCopies() throws Exception
    {
        String start = "RHW A (westbound)";
        String home = "RHW H (eastbound, reverse)";

        Layout startShut = awayFromHome(start, home);

        startShut.getPoint(start).setActive(false);

        assertSaysWithoutHeadings(startShut, "autolayout.whyHomeStartOutOfService", "RHW A");

        Layout excluding = awayFromHome(start, home);

        excluding.getPoint(home).setExcludedLocs(Collections.singleton(loc));

        assertSaysWithoutHeadings(excluding, "autolayout.whyHomeExcludesIt", "RHW H");

        Layout homeShut = awayFromHome(start, home);

        homeShut.getPoint(home).setActive(false);

        assertSaysWithoutHeadings(homeShut, "autolayout.whyHomeOutOfService", "RHW H");

        Layout tooShort = awayFromHome(start, home);

        tooShort.getPoint(home).setMaxTrainLength(2);
        loc.setTrainLength(6);

        assertSaysWithoutHeadings(tooShort, "autolayout.whyHomeTooShort", "RHW H");

        loc.setTrainLength(0);

        Layout noWayIn = TrackPlan.on(model, S88_BASE).stations(start, "RHW B (northbound)", "RHW E (southbound)")
            .line(start, "RHW B (northbound)", start).rail("RHW E (southbound)", "RHW B (northbound)").layout();

        stand(noWayIn, loc, start, "RHW E (southbound)");

        assertSaysWithoutHeadings(noWayIn, "autolayout.whyHomeNoRoute", "RHW A", "RHW E");

        assertSaysWithoutHeadings(twoHomesOnOneSection(start, "RHW B (northbound)", "RHW G (eastbound)", "RHW J (southbound)"),
            "autolayout.whyHomeSharesASection", "RHW G", "RHW J");

        assertSaysWithoutHeadings(eachOnTheOthersHome(start, "RHW B (eastbound)"), "autolayout.whyHomeOccupied", "RHW A");
    }

    /** Stands the train on a station of this railway, and makes another its home. */
    private static void stand(Layout layout, Locomotive train, String at, String home) throws Exception
    {
        assertTrue(layout.moveLocomotive(train.getName(), at, false), "precondition: " + train.getName()
            + " could not be stood at " + at);

        layout.setHomeLocomotive(home, train.getName());
    }

    /** Two stations with a rail each way, the train standing at the first and homed on the second. */
    private static Layout awayFromHome(String start, String home) throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations(start, home).line(start, home, start).layout();

        stand(layout, loc, start, home);

        return layout;
    }

    /** The two trains at `a` and `b`, homed on `homeA` and `homeB`, which are one detection section. */
    private static Layout twoHomesOnOneSection(String a, String b, String homeA, String homeB) throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations(a, b, homeA).onTheSensorOf(homeA, true, homeB)
            .line(homeA, a, b, homeB, b, a, homeA).layout();

        stand(layout, loc, a, homeA);
        stand(layout, other, b, homeB);

        return layout;
    }

    /** Two trains on a line with no way past each other, each standing on the other's home; LOC's is `a`. */
    private static Layout eachOnTheOthersHome(String a, String b) throws Exception
    {
        Layout layout = TrackPlan.on(model, S88_BASE).stations(a, b).line(a, b, a).layout();

        stand(layout, other, a, b);
        stand(layout, loc, b, a);

        return layout;
    }

    /** The sentence for this key was said, naming these squares, and no sentence carries a heading. */
    private static void assertSaysWithoutHeadings(Layout layout, String key, String... parts)
    {
        HomeStaging.Plan plan = layout.planReturnToHome();

        assertSays(plan, key, parts);

        for (String sentence : plan.getReasons().get(loc))
        {
            for (String heading : new String[] {"northbound", "southbound", "eastbound", "westbound"})
            {
                assertTrue(!sentence.contains("(" + heading),
                    "a Return Home reason (" + key + ") names the builder's copy of a square: \"" + sentence
                    + "\" (TDR-C12)");
            }
        }
    }

    /** The plan kept, for this train, a sentence that is the given key's own wording and names every part. */
    private static void assertSays(HomeStaging.Plan plan, String key, String... parts)
    {
        List<String> why = plan.getReasons().get(loc);

        assertNotNull(why, "the plan (" + plan.getOutcome() + ") kept no reason for " + loc.getName()
            + ": " + plan.getReasons());

        // The key's own fixed words, so the sentence is shown to be THIS rule and not another naming the same squares.
        String fixed = I18n.t(key).replaceAll("\\{\\d\\}", "\u0000");

        String longest = "";

        for (String piece : fixed.split("\u0000"))
        {
            if (piece.trim().length() > longest.length()) longest = piece.trim();
        }

        boolean found = false;

        for (String sentence : why)
        {
            boolean every = sentence.contains(longest);

            for (String part : parts) every &= sentence.contains(part);

            found |= every;
        }

        assertTrue(found, "no sentence for " + loc.getName() + " says \"" + longest + "\" and names "
            + Arrays.toString(parts) + ": " + why);
    }

    private static boolean anyMentions(List<String> sentences, String... all)
    {
        for (String sentence : sentences)
        {
            boolean every = true;

            for (String part : all) every &= sentence.contains(part);

            if (every) return true;
        }

        return false;
    }

    private static boolean anyLoggedMentions(String... all)
    {
        synchronized (logged)
        {
            return anyMentions(new ArrayList<>(logged), all);
        }
    }

}
