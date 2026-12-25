package core;

import java.util.Arrays;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.TrackPlan;

/**
 * A train is refused a berth it does not fit in, whether or not it has to back into it (MT-262).  The room rule
 * judges every kind of station (a train always rests with its head at the destination sensor), and
 * `explainDestinations` must not stop at `barredFromAutonomy`.
 *
 * MUTATION: putting the `isTerminus() || isReversing()` fence back around the room rule in
 * `isPathClear` fails `testTheRefusalNamesTheBerthAndBothNumbers`; dropping the length arm from
 * `explainDestinations` fails `testTheWhyNotMovingViewSaysSoForAManualOnlyBerth`.
 */
public class testAManualSendIsRefusedABerthTooShort
{
    private static support.LayoutSandbox sandbox;

    private static MarklinControlStation model;

    private static Locomotive train;

    /** The railway each claim builds. */
    private Layout layout;

    @BeforeClass
    public static void setUp() throws Exception
    {
        // BEFORE the model: `init` loads whatever the layout preference names (OB-111).
        sandbox = support.LayoutSandbox.open();

        model = support.TestStation.simulated();

        train = model.getLocByName(model.getLocList().get(0));
    }

    @AfterClass(alwaysRun = true)
    public static void tearDown() throws Exception
    {
        if (sandbox != null) sandbox.close();
    }

    /**
     * The control: the same platform, a train that fits, is admitted; without it the refusal below passes on a rule
     * that refuses everything.
     */
    @Test
    public void testAThroughBerthWithRoomIsAdmitted() throws Exception
    {
        aTrainAndRoomAtTheBerth(2, 2);

        assertTrue(mayBeSent(),
            "a two-unit train was refused two units of room at a through platform. Exactly-fits is"
            + " admitted - otherwise every platform measured to the train that lives in it becomes"
            + " unusable - and if this refuses then the test below says nothing about lengths");
    }

    /**
     * The refusal names the berth, the room found and the train's length.  Adam: "there is no notice that can help
     * state/debug this."
     */
    @Test
    public void testTheRefusalNamesTheBerthAndBothNumbers() throws Exception
    {
        aTrainAndRoomAtTheBerth(4, 2);

        assertFalse(mayBeSent(), "the path was not refused at all, so there is no message to read");

        String said = Layout.getLastError();

        assertNotNull(said, "nothing was recorded about why the path was refused");

        assertTrue(said.contains("BERTH"), "the refusal does not name the berth: " + said);

        // The rendered message, not the digits in it: `contains("2")` would be satisfied by a locomotive's own name.
        assertEquals(said, tooLongForTheBerth(2, 4), "the refusal is not the two-number message: " + said);

        assertNotEquals(said, tooLongForTheBerth(4, 2),
            "the room found and the train's length render identically, so nothing above says which"
            + " number is which");
    }

    /**
     * The manual doors do not offer it: the right-click menu and the locomotive panel build their lists from
     * `getPossiblePaths`, which vets every candidate through `isPathClear`.  Asked directly rather than trusting that.
     */
    @Test
    public void testTheManualDoorsDoNotOfferIt() throws Exception
    {
        aTrainAndRoomAtTheBerth(2, 2);

        assertTrue(isOfferedTheBerth(),
            "a train that fits is not offered the berth at all, so the refusal below means only that"
            + " this door offers nothing to anybody");

        aTrainAndRoomAtTheBerth(4, 2);

        assertFalse(isOfferedTheBerth(),
            "a four-unit train is still listed as able to go to a platform with two units of room."
            + " That is Adam's sentence exactly: it \"is allowed to manually be sent\" there");
    }

    /**
     * The why-not-moving view says so, even for a berth autonomy would never choose.  Adam: "that path is not shown in
     * the 'why not moving' view."  `explainDestinations` stopped at the bar autonomy has on it.
     */
    @Test
    public void testTheWhyNotMovingViewSaysSoForAManualOnlyBerth() throws Exception
    {
        aTrainAndRoomAtTheBerth(4, 2);

        String reason = whyNotTheBerth();

        assertNotNull(reason,
            "the window reports nothing at all about a berth this train cannot reach, so it reads as"
            + " somewhere the train could go");

        assertEquals(reason, tooLongForTheBerth(2, 4),
            "the window's reason for a manual-only berth a four-unit train does not fit in is \""
            + reason + "\". That is a statement about autonomy, and the operator is asking why his"
            + " own send will not work");
    }

    /**
     * The control for the window: a manual-only berth the train DOES fit in still reads as barred, so the length arm
     * must not swallow the standing bar.
     */
    @Test
    public void testAManualOnlyBerthThatFitsStillReadsAsBarred() throws Exception
    {
        aTrainAndRoomAtTheBerth(2, 2);

        String reason = whyNotTheBerth();

        assertEquals(reason, I18n.t("autolayout.why.notAutoDestination"),
            "a berth marked as not an automatic destination, which this train fits in, is reported as"
            + " \"" + reason + "\". The standing bar is what the window has always said about it, and"
            + " the length arm must not swallow it");
    }

    /**
     * An unmeasured run in is still not judged, which is Adam's "generally, allow it": refusing on absence of
     * information would make every through platform on an unmeasured layout unreachable.
     */
    @Test
    public void testAnUnmeasuredThroughBerthIsNotJudged() throws Exception
    {
        aTrainAndRoomAtTheBerth(9, 0);

        assertTrue(mayBeSent(),
            "a nine-unit train was refused a through platform whose run in nobody has measured. There"
            + " is no evidence either way, and refusing on none of it makes every unmeasured layout"
            + " unusable - Adam: \"generally, allow it\"");
    }

    /**
     * The window's reason for a manual-only berth is the BERTH rule as well as the length rule (MT-262: a physical
     * refusal outranks a preference).  There are fifty units of room after the switch, so the length rule admits
     * the two-unit train, whose body claims the neck of the berth.  The assertion is agreement with
     * `whyABerthCannotHoldIt` itself, not a copy of its sentence.
     *
     * MUTATION: drop the berth arm from `whyNoRouteFitsTo` and the reason falls back to the standing bar.
     */
    @Test
    public void testTheWhyNotMovingViewNamesTheBerthRuleTooForAManualOnlyBerth() throws Exception
    {
        TrackPlan plan = aTrainAndRoomAtTheBerth(2, 50);

        // The square arrived at is last, and its own measurement is an allowance rather than rail to spend, so the
        // two-unit train claims the neck as well.
        layout.getEdge("MIDDLE", "BERTH").setPlaces(Arrays.asList("neck", "berth"), Arrays.asList(2, 1));

        // A second road over the neck that touches neither end of the berth's own square: refusing on one that does
        // would make every berth refuse itself.
        plan.plain("OTHER A", "OTHER B").over("OTHER A", "OTHER B", null, "neck", 1)
            .crossing("MIDDLE", "BERTH", "OTHER A", "OTHER B");

        String foulsARoad = TrainFit.whyABerthCannotHoldIt(TrackPlan.path(layout, "START", "MIDDLE", "BERTH"), train);

        assertNotNull(foulsARoad,
            "precondition: the berth rule does not refuse this berth at all, so the window has nothing to report and"
            + " this fixture shows nothing");

        assertNull(TrainFit.whyTooLongForThisRoute(TrackPlan.path(layout, "START", "MIDDLE", "BERTH"), train),
            "precondition: the length rule refuses this route as well, so the window could report the right sentence"
            + " through the arm that was already there");

        String reason = whyNotTheBerth();

        assertEquals(reason, foulsARoad,
            "the window's reason for a berth whose neck this train would lie across is \"" + reason + "\".  The"
            + " railway refuses the send on the berth rule and the operator is told about autonomy's preferences"
            + " instead (AMR-C2)");

        // AND THE BAR SURVIVES: a berth nothing physical refuses is still somewhere autonomy will not choose.
        aTrainAndRoomAtTheBerth(2, 50);

        assertEquals(whyNotTheBerth(), I18n.t("autolayout.why.notAutoDestination"),
            "a manual-only berth that nothing physical refuses no longer reads as barred, so the berth arm has"
            + " swallowed the standing bar");
    }

    // ---------------------------------------------------------------- the railway and what it is asked

    /**
     * A train of this length at START, a long approach, which must not count at a berth, and a run into BERTH with a
     * switch on it and this much measured track after that; 0 for a run nobody has measured.
     *
     * The berth is one only the user sends trains to, as MT-262's square was: a station autonomy may choose takes a train
     * the measured route in holds (FR-087), so this approach would admit the long one there.
     */
    private TrackPlan aTrainAndRoomAtTheBerth(int length, int room) throws Exception
    {
        TrackPlan plan = TrackPlan.on(model, 1200).stations("START", "BERTH").plain("MIDDLE")
            .rail("START", "MIDDLE", 50).rail("MIDDLE", "BERTH", room).stands(train, length, "START");

        layout = plan.layout();

        layout.getPoint("BERTH").setAutoDestination(false);

        // Not set at all where nothing is measured: 0 would say that somebody measured no room
        if (room > 0) layout.getEdge("MIDDLE", "BERTH").setRoomAtTheEnd(room);

        return plan;
    }

    /** Whether the railway lets the train run to the berth. */
    private boolean mayBeSent()
    {
        return layout.isPathClear(TrackPlan.path(layout, "START", "MIDDLE", "BERTH"), train, false);
    }

    /** Whether the manual doors list the berth as somewhere the train may go. */
    private boolean isOfferedTheBerth()
    {
        return support.Scenario.endsOffered(layout, train).contains("BERTH");
    }

    /** What the why-not-moving view says about the berth. */
    private String whyNotTheBerth()
    {
        return layout.explainDestinations(train).get("BERTH");
    }

    private static String tooLongForTheBerth(int room, int length)
    {
        return I18n.f("autolayout.errorTrainTooLongForBerth", train.getName(), "BERTH", room, length);
    }
}
