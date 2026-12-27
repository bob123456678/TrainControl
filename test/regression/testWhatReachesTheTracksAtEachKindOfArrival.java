package regression;

import java.util.List;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.LayoutSandbox;
import support.Settle;
import support.TestStation;
import support.TrackPlan;
import support.Trips;
import support.WireRecorder;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

/**
 * A reversal command reaches the tracks at every kind of square that should turn a train, and at no other kind.
 *
 * Adam: "in your tests for arrival, make sure you check for an emitted reversal command to the tracks."
 *
 * `testAReversalCommandIsEmitted` reads `goingForward()`, not the cable, and covers no terminus.  An absolute claim
 * needs the window: dispatch sets a locomotive's direction as it departs, and `Layout.CB_PRE_ARRIVAL` fires exactly
 * once, on the last leg, so a mark taken there and a count taken after the run is the arrival and nothing else.
 *
 * The rule is one statement in `Journeys.executePath`:
 * `if (arrived.isTerminus() || shouldReverseAt(arrived, arrived, loc, reversals))`.  Arrivals asked about:
 *
 * | the square | what should reach the tracks |
 * |---|---|
 * | a terminus | one direction command, always |
 * | a reversing point the policy answers YES for | one |
 * | a reversing point the policy answers NO for | none |
 * | a plain station | none |
 * | a may-reverse square PASSED THROUGH on the way | none at the arrival |
 *
 * A compulsory turn is a terminus by the time the railway sees it (`AutonomyBuilder` emits `terminus:true`), so the
 * first row covers it.  The train is this class's own and is deleted in teardown, since `init()` opens Adam's real
 * locomotive database.
 *
 * @author Adam
 */
public class testWhatReachesTheTracksAtEachKindOfArrival
{
    private static MarklinControlStation model;

    private static LayoutSandbox sandbox;

    private static WireRecorder wire;

    private static final String DRIVER = "arrival wire probe";

    private static final int ADDRESS = 65;

    /** Clear of the other reversal classes' sensors. */
    private static final int FIRST_SENSOR = 8460;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Before the model: init reads the layout preference and would otherwise open Adam's own
        // railway (OB-111).
        sandbox = LayoutSandbox.open();

        // DEBUG, and it is not optional: `setSimulate` refuses outside it, and the not-connected branch of `exec` only
        // logs the message it would have sent while debugging, which is how this class sees the wire.
        model = TestStation.simulatedInDebug();
        model.stop();

        assertNotNull(model.newMM2Locomotive(DRIVER, ADDRESS),
            "the class could not create its own train, so every claim below would be about whatever"
            + " the database happened to contain");

        // A TRAIN THAT CAN REVERSE, the one the operator is asked about: a new locomotive is not, and one that cannot
        // is not turned where its destination has a copy it can stand on facing on (MT-368), which the may-turn
        // destination here has.
        model.getLocByName(DRIVER).setReversible(true);

        wire = WireRecorder.open();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (wire != null) wire.close();

        if (model != null) model.deleteLoc(DRIVER);

        if (sandbox != null) sandbox.close();
    }

    /**
     * The recorder hears the railway at all: asserted first, because a recorder attached to a model not in debug hears
     * nothing and all five claims would then be zero for a reason unrelated to any arrival.
     */
    @Test
    public void testTheRecorderHearsTheRailway() throws Exception
    {
        wire.clear();

        run(aRow(), null, "the hearing check");

        assertTrue(wire.size() > 0,
            "the control station logged nothing at all during a whole journey, so this class is"
            + " watching the wrong logger, or the model is not in debug - and every count below would"
            + " be zero without any arrival having been tested");

        assertTrue(wire.directionCommands() > 0,
            "a journey ran and no direction command was sent at all. Dispatch sets a locomotive's"
            + " direction as it departs, so at least one is expected on any journey - the needle this"
            + " class counts with is matching nothing");
    }

    /**
     * A plain station turns nobody round: the negative half of Adam's question.
     *
     * MUTATION: dropping the `arrived.isTerminus() ||` guard in `Journeys.executePath` does not move this (a plain
     * station is neither); replacing the whole condition with `true` does.
     */
    @Test
    public void testAPlainArrivalPutsNoDirectionCommandOnTheWire() throws Exception
    {
        int atTheArrival = run(aRow(), null, "the plain journey");

        assertEquals(wire.directionCommandsSince(atTheArrival), 0,
            "a train arriving at a plain station put a direction command on the wire: "
            + wire.since(atTheArrival) + ". Nothing about that square asks for a turn");
    }

    /**
     * A terminus turns every train that arrives, and nobody is asked.
     *
     * MUTATION, and this is the one it exists for: removing `arrived.isTerminus() ||` from
     * `Journeys.executePath`'s arrival condition fails this and leaves every other claim here green.
     */
    @Test
    public void testATerminusArrivalAlwaysPutsOneOnTheWire() throws Exception
    {
        Layout row = aRow();

        row.getPoint("END").setTerminus(true);

        int atTheArrival = run(row, null, "the terminus journey");

        assertEquals(wire.directionCommandsSince(atTheArrival), 1,
            "a train arriving at a TERMINUS put " + wire.directionCommandsSince(atTheArrival)
            + " direction commands on the wire rather than one: " + wire.since(atTheArrival)
            + ". Adam's rule is that a terminus always reverses at the end, and nobody is asked");
    }

    /** A reversing point the policy answers YES for turns the train. */
    @Test
    public void testAReversingPointAnsweredYesPutsOneOnTheWire() throws Exception
    {
        Layout row = aRowToAMayTurnSquare();

        int atTheArrival = run(row, Trips.answering(true, row.getPoint("END")), "the answered-yes journey");

        assertEquals(wire.directionCommandsSince(atTheArrival), 1,
            "a train arriving at a reversing point the operator said YES to put "
            + wire.directionCommandsSince(atTheArrival) + " direction commands on the wire rather"
            + " than one: " + wire.since(atTheArrival));
    }

    /**
     * And answered NO, it does not.
     *
     * MUTATION: making `shouldReverseAt` ignore the policy and answer `at.isReversing()` fails this and
     * leaves the answered-yes claim green, which is the pair that says the answer is what decides.
     */
    @Test
    public void testAReversingPointAnsweredNoPutsNoneOnTheWire() throws Exception
    {
        Layout row = aRowToAMayTurnSquare();

        int atTheArrival = run(row, Trips.answering(false, row.getPoint("END")), "the answered-no journey");

        assertEquals(wire.directionCommandsSince(atTheArrival), 0,
            "a train arriving at a reversing point the operator said NO to still put a direction"
            + " command on the wire: " + wire.since(atTheArrival) + ". Adam's rule is that a"
            + " reversing point turns a train only when the turn is intended there");
    }

    /**
     * A may-reverse square PASSED THROUGH leaves the arrival beyond it alone: the mid-path half of "don't reverse if
     * passing onwards".  The turn belongs to the square in the middle; nothing extra reaches the tracks when the train
     * comes to rest at a plain station beyond it.
     */
    @Test
    public void testPassingThroughAMayReverseSquareLeavesTheArrivalAlone() throws Exception
    {
        Layout row = aRow();

        row.getPoint("MIDDLE").setReversing(true);

        int atTheArrival = run(row, Trips.answering(false, row.getPoint("MIDDLE")), "the pass-through journey");

        assertEquals(wire.directionCommandsSince(atTheArrival), 0,
            "a train that ran THROUGH a may-reverse square and came to rest at a plain station beyond"
            + " it put a direction command on the wire at that arrival: " + wire.since(atTheArrival));
    }

    /** START, MIDDLE and END in a row, plain stations with no pauses between them, and the driver at START. */
    private static Layout aRow() throws Exception
    {
        Layout row = TrackPlan.on(model, FIRST_SENSOR).stations("START", "MIDDLE", "END").line("START", "MIDDLE", "END")
            .simulated();

        // COORDINATES, because `sideTowards` answers from them and the turn rule asks it; a hand-built graph has none.
        place(row, "START", 0);
        place(row, "MIDDLE", 1);
        place(row, "END", 2);

        model.setFeedbackState(row.getPoint("START").getS88(), true);
        row.getPoint("START").setLocomotive(model.getLocByName(DRIVER));

        return row;
    }

    /**
     * The same with END a square trains MAY turn at, as the build makes one a train can stand on facing on: its turning
     * copy and a plain copy beside it, one piece of track on one sensor, the plain one reached from the same approach.
     * A lone turning Point is the end of a line - a terminus - where a train is turned whatever is answered.
     */
    private static Layout aRowToAMayTurnSquare() throws Exception
    {
        Layout row = TrackPlan.on(aRow(), model, 0).onTheSensorOf("END", true, "END_PLAIN").block("ENDS", "END", "END_PLAIN")
            .rail("MIDDLE", "END_PLAIN").layout();

        place(row, "END_PLAIN", 2);

        row.getPoint("END").setReversing(true);

        return row;
    }

    private static void place(Layout layout, String name, int x)
    {
        layout.getPoint(name).setX(x);
        layout.getPoint(name).setY(0);
    }

    /**
     * Runs the driver to END and returns the position in the log at its pre-arrival: `CB_PRE_ARRIVAL` fires once, on the
     * last leg, so counting from it excludes the departure's direction command.  `answered` is the reversal policy, or
     * null for the default; `which` names the journey in a failure.
     */
    private static int run(Layout row, Layout.ReversalPolicy answered, String which) throws Exception
    {
        Locomotive driver = model.getLocByName(DRIVER);

        assertNotNull(driver, "this class's train is gone from the database");

        // THE SAME STARTING DIRECTION EVERY TIME: the fixtures share one locomotive, and a departure that happens to
        // need no correction would look exactly like an arrival that sent nothing.
        driver.setDirection(Locomotive.locDirection.DIR_FORWARD);

        final int[] atTheArrival = { -1 };

        driver.setCallback(Layout.CB_PRE_ARRIVAL, (l) -> atTheArrival[0] = wire.mark());

        List<Edge> path = TrackPlan.path(row, "START", "MIDDLE", "END");

        row.runLocomotives();

        try
        {
            assertTrue(Settle.ended(() -> row.journeys().executePath(path, driver, 20, null, answered), 30000,
                which + " never arrived"), which + " reported failure rather than completing");
        }
        finally
        {
            row.stopLocomotives();
        }

        assertTrue(atTheArrival[0] >= 0,
            which + " never reached its pre-arrival, so no window was taken and the count below would"
            + " be over the whole journey - which every journey fails, because dispatch sets a"
            + " direction as the train departs");

        return atTheArrival[0];
    }
}
