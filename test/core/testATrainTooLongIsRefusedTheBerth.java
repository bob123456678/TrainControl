package core;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.TrackPlan;

/**
 * A train longer than the track it is being sent into is refused it.
 *
 * Adam, 2026-09-06: **"BR 75 407 DB shouldn't be able to go from bottommainpost to tunnellongpark
 * because the track length from bottommainpost to tunnellongpark is 2, and the train is too long.  It
 * would have to advance further forward before being eligible to go in.  Make a test that turns red
 * that first creates a train with a certain length, then makes the required segments too short or
 * other combinations (try with =, >, <, and < by 1)."**
 *
 * The interesting failure is at the boundary, which is what a real railway meets: a berth measured to the train that
 * lives in it must admit it, and a train one unit too long for it must be refused.
 *
 * The room is measured from the LAST SWITCH, not from the start of the path: a train that does not fit there comes to
 * rest standing on the switch.  So a switch lies part way along and the answer depends only on what comes after it.
 */
public class testATrainTooLongIsRefusedTheBerth
{
    /** The first sensor of every railway here; each claim builds its own. */
    private static final int SENSORS = 900;

    private static support.LayoutSandbox sandbox;

    private static MarklinControlStation model;

    private static Locomotive train;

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

    /** The train, the room measured after the switch, and whether it is let in. */
    @DataProvider(name = "roomAfterTheSwitch")
    public static Object[][] roomAfterTheSwitch()
    {
        return new Object[][] {
            {"exactly fits", 4, 4, true,
                "a train of 4 was refused 4 units of room. A berth measured to the train that lives in it"
                + " is the ordinary case, and refusing it means every correctly measured berth is unusable"},
            {"one unit too long", 5, 4, false,
                "a train of 5 was admitted into 4 units of room. Adam's case exactly: it comes to rest"
                + " protruding one unit past the switch, which is where the next train through would hit"
                + " it"},
            {"much too long", 9, 2, false,
                "a train of 9 was admitted into 2 units of room - which is Adam's own example, a train"
                + " sent from BottomMainPost into TunnelLongPark with 2 units of track leading in"},
            {"fits easily", 1, 4, true,
                "a train of 1 was refused 4 units of room, so this rule refuses everything and the"
                + " refusals above prove nothing about lengths"},
        };
    }

    @Test(dataProvider = "roomAfterTheSwitch")
    public void testATrainIsLetInWhereItFits(String fit, int length, int room, boolean letIn, String broken) throws Exception
    {
        assertEquals(mayRunToTheBerth(aSwitchBeforeTheBerth(length, room)), letIn, broken);
    }

    /**
     * And it is not OFFERED, which is the sentence Adam actually wrote: **"BottomMainPost -> TunnelLongPark is manually
     * selectable on the current layout. ... It should stop being selectable while the track lengths are too short."**
     *
     * A rule can be right and a menu still wrong: this asks `getPossiblePaths`, which is what the right-click menu
     * lists and what the staging planner reads.
     */
    @Test
    public void testATooLongTrainIsNotEvenOfferedTheBerth() throws Exception
    {
        // Built and asked one at a time, as both railways hold the one locomotive, whose length the second sets
        assertTrue(isOfferedTheBerth(aSwitchBeforeTheBerth(4, 4)),
            "a train that fits is not offered the berth at all, so the refusal below means only that"
            + " this menu offers nothing to anybody");

        assertFalse(isOfferedTheBerth(aSwitchBeforeTheBerth(5, 4)),
            "a train too long for the berth is still listed as somewhere it can be sent. The rule"
            + " refuses it on the first move, so the operator is offered a destination the railway"
            + " will turn down - which is Adam's case: a train staged ready to be parked, offered a"
            + " berth it does not fit");
    }

    /**
     * The train, the track measured in front of the berth, and whether it is let in, with nothing measured before that.
     *
     * Adam, 2026-09-06, ruling on what an unmeasured run-in should do: **"Generally, allow it.  But:
     * the example I gave you from bottommainpost to tunnellongpark has measured segments before (that
     * prevent it), but none after (which would allow it had that prevention not been there).  Make
     * sure you are actually enforcing this."**  So unmeasured track contributes no room, and must not wipe out a
     * refusal the measured track has already established.
     */
    @DataProvider(name = "behindUnmeasuredTrack")
    public static Object[][] behindUnmeasuredTrack()
    {
        return new Object[][] {
            {"too long for what is measured", 4, 2, false,
                "a train of 4 was let into 2 units of measured berth because the track FURTHER BACK is"
                + " unmeasured. The two units already prove it does not fit, and an unmeasured segment"
                + " behind them cannot unprove it - that is Adam's BottomMainPost case exactly"},
            {"fits what is measured", 2, 2, true,
                "a train of 2 was refused 2 measured units because of unmeasured track behind them, so"
                + " this rule now refuses on absence of information rather than on evidence"},
            {"nothing measured at all", 9, 0, true,
                "a long train was refused a berth nobody has measured. There is no evidence either way"
                + " here, and refusing on no evidence would make every unmeasured layout unusable -"
                + " Adam: \"generally, allow it\""},
        };
    }

    @Test(dataProvider = "behindUnmeasuredTrack")
    public void testUnmeasuredTrackNeitherRefusesNorUnprovesARefusal(String run, int length, int measured, boolean letIn,
        String broken) throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("START", "BERTH").plain("MIDDLE")
            .rail("START", "MIDDLE", 0).rail("MIDDLE", "BERTH", measured).stands(train, length, "START").layout();

        layout.getPoint("BERTH").setTerminus(true);

        assertEquals(mayRunToTheBerth(layout), letIn, broken);
    }

    /** The train, the longest the station takes, and whether it is let in. */
    @DataProvider(name = "stationLimits")
    public static Object[][] stationLimits()
    {
        return new Object[][] {
            {"longer than it takes", 9, 3, false,
                "a nine-unit train was accepted by a station that takes three. maxTrainLength has been"
                + " editable and unenforced since it was added"},
            {"as long as it takes", 3, 3, true,
                "a three-unit train was refused a station that takes three. Exactly-fits is admitted, as"
                + " it is for the room rule - otherwise every platform measured to its train is unusable"},
            {"no limit set", 9, 0, true,
                "a station with no limit recorded refused a train. Zero is how every square starts and"
                + " what the editor writes when the field is cleared, so it is no limit rather than a"
                + " limit of zero - refusing on it would make every unmeasured platform unusable"},
        };
    }

    /**
     * A station refuses a train longer than it accepts (`Point.validateTrainLength`), on a run with room for all of it.
     * Adam, 2026-09-07: **"the train should be refused any destination it does not fit in, i.e. where the accepted
     * length > train length."**  A different question from the room rule: that one measures the track LEADING IN, this
     * one is the station's own limit, and either refuses.
     */
    @Test(dataProvider = "stationLimits")
    public void testAStationRefusesATrainLongerThanItAccepts(String limit, int length, int takes, boolean letIn,
        String broken) throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("START", "STATION").rail("START", "STATION", 50)
            .stands(train, length, "START").layout();

        layout.getPoint("STATION").setMaxTrainLength(takes);

        assertEquals(layout.isPathClear(TrackPlan.path(layout, "START", "STATION"), train, false), letIn, broken);
    }

    /**
     * A terminus that is not a station is still judged on TRACK length, just not on station capacity: **"the terminus
     * that isn't a destination should fail on the track length check - the station length can safely be ignored."**
     *
     * The state he asks about cannot exist: `setDestination(false)` clears the terminus flag, and nothing is ever sent to
     * a square that is no destination.  Pinned because the reason lives in a setter far from either rule, and the two
     * look similar enough that one would be tidied into the other.
     */
    @Test
    public void testATerminusThatIsNotAStationIsStillJudgedOnTrackLength() throws Exception
    {
        Point berth = aSwitchBeforeTheBerth(9, 2).getPoint("BERTH");

        berth.setDestination(false);

        assertFalse(berth.isTerminus(),
            "a square can now be a terminus while not being a station. That combination used to be"
            + " impossible - setDestination(false) cleared the terminus flag - and the track-length"
            + " rule gates on terminus-or-reversing, so it would now be judging squares nothing can"
            + " be sent to, or missing ones it should judge (Adam, 2026-09-07)");

        assertTrue(berth.validateTrainLength(train),
            "the station capacity rule is judging a square that is not a station. There is no stated"
            + " capacity to exceed, and Adam: \"the station length can safely be ignored\"");
    }

    // ---------------------------------------------------------------- the railway and what it is asked

    /**
     * A train of this length at START, a long approach, which must not count at a berth, and a run into BERTH, a
     * terminus, with a switch on it and this much measured track after that.
     *
     * The berth is one only the user sends trains to, as TunnelLongPark is: a station autonomy may choose takes a train
     * the measured route in holds (FR-087), so this approach would admit the long one there.
     */
    private static Layout aSwitchBeforeTheBerth(int length, int room) throws Exception
    {
        Layout layout = TrackPlan.on(model, SENSORS).stations("START", "BERTH").plain("MIDDLE")
            .rail("START", "MIDDLE", 50).rail("MIDDLE", "BERTH", room).stands(train, length, "START").layout();

        layout.getPoint("BERTH").setTerminus(true);
        layout.getPoint("BERTH").setAutoDestination(false);

        layout.getEdge("MIDDLE", "BERTH").setRoomAtTheEnd(room);

        return layout;
    }

    /** Whether the railway lets the train run to the berth. */
    private static boolean mayRunToTheBerth(Layout layout)
    {
        return layout.isPathClear(TrackPlan.path(layout, "START", "MIDDLE", "BERTH"), train, false);
    }

    /** Whether the menus list the berth as somewhere the train may go. */
    private static boolean isOfferedTheBerth(Layout layout)
    {
        return support.Scenario.endsOffered(layout, train).contains("BERTH");
    }
}
