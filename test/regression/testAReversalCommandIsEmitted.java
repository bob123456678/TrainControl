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
import static org.testng.Assert.*;

/**
 * Answering "no, do not keep the direction" turns the train round when it gets there (OB-189): these assert the
 * DIRECTION OF THE TRAIN after the journey, the only thing the operator can see, running the real `executePath`.
 *
 * @author Adam
 */
public class testAReversalCommandIsEmitted
{
    private static MarklinControlStation model;

    private static LayoutSandbox sandbox;

    private static final String DRIVER = "OB189 driver";

    private static final int ADDRESS = 63;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Before the model: init reads the layout preference and would otherwise open Adam's own railway (OB-111).
        sandbox = LayoutSandbox.open();

        // DEBUG ON, because setSimulate refuses outside it, and simulation is the only way the train ever arrives here.
        model = TestStation.simulatedInDebug();
        model.stop();

        model.newMM2Locomotive(DRIVER, ADDRESS);

        // A train that can reverse, the one the operator is asked about: a new locomotive is not, and one that cannot
        // is not turned where its destination has a copy it can stand on facing on (MT-368), which is every claim here.
        model.getLocByName(DRIVER).setReversible(true);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (model != null) model.deleteLoc(DRIVER);

        if (sandbox != null) sandbox.close();
    }

    /**
     * Stations in a line, a sensor each, the driver standing at the first and the last one trains MAY turn at, as the
     * build makes one: its turning copy and a plain copy beside it, one piece of track on one sensor.  A lone turning
     * Point is the end of a line, where a train is turned whatever is answered, so "keep" could not be asked about.
     */
    private static Layout railway(int firstSensor, String... line) throws Exception
    {
        String end = line[line.length - 1];
        String plain = end + "_PLAIN";

        // Simulated, or the train never arrives: the run waits for the destination's sensor
        Layout layout = TrackPlan.on(model, firstSensor).stations(line).line(line)
            .onTheSensorOf(end, true, plain).rail(line[line.length - 2], plain).block(end + "S", end, plain).simulated();

        layout.getPoint(end).setReversing(true);

        for (String name : line) model.setFeedbackState(layout.getPoint(name).getS88(), name.equals(line[0]));

        layout.getPoint(line[0]).setLocomotive(model.getLocByName(DRIVER));

        return layout;
    }

    /**
     * Runs the driver over the whole line with this answer about its last square, insists it arrived, and says whether
     * it then faces forward.  A journey that never completes would leave the direction unchanged and read as the defect
     * being looked for, so the timeout is a failure with its own message rather than a hang.
     */
    private static boolean forwardAfter(Layout layout, boolean turn, String which, String... line) throws Exception
    {
        Locomotive driver = model.getLocByName(DRIVER);
        List<Edge> path = TrackPlan.path(layout, line);
        Layout.ReversalPolicy answered = Trips.answering(turn, layout.getPoint(line[line.length - 1]));

        layout.runLocomotives();

        assertTrue(Settle.ended(() -> layout.journeys().executePath(path, driver, 20, null, answered), 30000,
            which + " never arrived, so whether it would have turned around is unknown"),
            which + " reported failure rather than completing, so nothing below was exercised");

        return driver.goingForward();
    }

    /**
     * The whole of OB-189: the answer was no, so the train is facing the other way at the end.
     *
     * MUTATION: delete the `switchDirection()` from the arrival block in `executePathInternal`, and this fails, as do
     * `testTwoLegsStillTurnTheTrainExactlyOnce` and `testWhatReachesTheTracksAtEachKindOfArrival`'s answered-yes claim.
     */
    @Test
    public void testAnsweringNoTurnsTheTrainRound() throws Exception
    {
        String[] line = {"REV_START", "REV_END"};

        Layout layout = railway(8400, line);

        boolean before = model.getLocByName(DRIVER).goingForward();

        assertNotEquals(forwardAfter(layout, true, "the answered journey", line), before,
            "the train arrived at a may-reverse square it had been asked about, the answer was no -"
            + " do not keep the direction - and it is still facing the way it started. That is OB-189:"
            + " every decision on the way to this point was made correctly and no command was sent");
    }

    /**
     * The control: yes keeps the direction, so the test above is not passing on a turn that always happens.
     *
     * MUTATION: make `shouldReverse` return true regardless of the answer and this fails.
     */
    @Test
    public void testAnsweringYesLeavesTheDirectionAlone() throws Exception
    {
        String[] line = {"KEEP_START", "KEEP_END"};

        Layout layout = railway(8402, line);

        boolean before = model.getLocByName(DRIVER).goingForward();

        assertEquals(forwardAfter(layout, false, "the kept-direction journey", line), before,
            "the answer was yes - keep the direction - and the train turned around anyway. A dialog"
            + " whose answer is discarded is worse than no dialog");
    }

    /**
     * The same answer, on a journey of two legs, the shape Adam's was (OB-189): if a reversal is applied twice and
     * cancels itself out, this is where it shows.
     *
     * MUTATION: none; this is the test of the double-turn theory, and a pass says the theory is wrong.
     */
    @Test
    public void testTwoLegsStillTurnTheTrainExactlyOnce() throws Exception
    {
        String[] line = {"TWO_START", "TWO_MIDDLE", "TWO_END"};

        Layout layout = railway(8410, line);

        boolean before = model.getLocByName(DRIVER).goingForward();

        assertNotEquals(forwardAfter(layout, true, "the two-leg journey", line), before,
            "the train ran two legs to a may-reverse square, was asked, and the answer was no - do not"
            + " keep the direction - and it is facing the way it started. Turning it twice leaves it"
            + " where it began, and to the operator that is indistinguishable from never turning at"
            + " all, which is what OB-189 reports");
    }

    /**
     * A journey that passes a reversing square on the way to the one that was answered (RampDown, on the way to
     * BottomMainPost): keep direction started forward and ended BACKWARD; reverse started forward and ended FORWARD,
     * since `shouldReverseAt` treats a reversing square nobody was asked about as a compulsory turn, and that flip
     * happens before the answered one.
     *
     * This fixture is NOT a shape the builder emits (a real journey only reaches a reversing copy when backing in
     * there), so the canceling pair of turns cannot happen on a built railway; the test guards that the two answers
     * still differ.  `testTheTurnRuleDoesNotChangeTheRealRailway` holds the measurement that settled it.
     *
     * MUTATION: make the middle square ordinary and this passes, which is why the two-leg test above did not catch it.
     */
    @Test
    public void testTheAnswerStillChangesTheOutcomeThroughAReversingSquare() throws Exception
    {
        String[] line = {"VIA_START", "VIA_MIDDLE", "VIA_END"};

        Layout layout = railway(8420, line);

        // The difference from the test above, and the whole of this fixture: the square in the middle turns trains too
        layout.getPoint("VIA_MIDDLE").setReversing(true);

        boolean afterNo = forwardAfter(layout, true, "the reversed journey through a reversal", line);

        // The same journey again, the other answer, on its own railway so nothing carries over.
        String[] again = {"VIA2_START", "VIA2_MIDDLE", "VIA2_END"};

        Layout second = railway(8424, again);

        second.getPoint("VIA2_MIDDLE").setReversing(true);

        assertNotEquals(forwardAfter(second, false, "the kept-direction journey through a reversal", again), afterNo,
            "the two answers produced the same final direction, so the dialog did nothing on a journey"
            + " that passes a reversing square. Measured on 2026-09-08 they differ - keep-direction"
            + " ends backward, reverse ends forward - because the compulsory turn at the square in the"
            + " middle flips the train once before the answered turn at the destination flips it"
            + " again. If this fails, the answer really is being discarded and OB-189 is a defect"
            + " rather than the surprise it turned out to be");
    }
}
