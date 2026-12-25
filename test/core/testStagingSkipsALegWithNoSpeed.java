package core;

import java.util.Arrays;
import java.util.List;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.LayoutSandbox;
import support.Settle;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * A locomotive with no speed loses its own leg, not everybody else's (MT-233): the timetable's dispatch loop must skip
 * it as `runLocomotives` does, not end the run.
 *
 * Its own class because it needs debug mode (`setSimulate` refuses without it), which `testHomeStaging`, where the rest
 * of the staging tests live, inits without on purpose.
 *
 * @author Adam
 */
public class testStagingSkipsALegWithNoSpeed
{
    private static MarklinControlStation model;

    /**
     * Points the layout preference somewhere that is not Adam's railway (OB-111): `init` loads whatever layout it
     * names.
     */
    private static LayoutSandbox sandbox;

    /** Addresses of their own, so this class can run beside testHomeStaging's 81-and-up. */
    private static final String LOC_STUCK = "SG stuck";
    private static final String LOC_MOVING = "SG moving";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model, not just before a window (OB-111)
        sandbox = LayoutSandbox.open();

        // Debug mode last, because simulation requires it
        model = TestStation.simulatedInDebug();
        model.stop();

        model.newMM2Locomotive(LOC_STUCK, 76);
        model.newMM2Locomotive(LOC_MOVING, 77);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (model != null)
        {
            if (model.getAutoLayout() != null) model.getAutoLayout().stopLocomotives();

            model.deleteLoc(LOC_STUCK);
            model.deleteLoc(LOC_MOVING);
        }

        if (sandbox != null) sandbox.close();
    }

    /**
     * The second entry runs even though the first cannot.  ON A DEADLINE: this drives a real dispatch loop, where a
     * regression is a hang rather than a failure.
     *
     * MUTATION: removing the skip restores the abandonment - executeTimetable returns
     * false and the second locomotive is still standing where it started.
     */
    @Test(timeOut = 180000)
    public void testAnEntryWithNoSpeedLosesItsOwnLegAndNotTheRun() throws Exception
    {
        // A ring with every edge both ways, so the graph never refuses anything
        Layout layout = TrackPlan.on(model, 8990).stations("SG A", "SG B", "SG C", "SG D")
            .line("SG A", "SG B", "SG C", "SG D", "SG A").line("SG A", "SG D", "SG C", "SG B", "SG A").simulated();

        assertTrue(layout.isSimulate(), "simulation must be on before anything is asked to move");

        Locomotive stuck = model.getLocByName(LOC_STUCK);
        Locomotive moving = model.getLocByName(LOC_MOVING);

        layout.getPoint("SG A").setLocomotive(stuck);
        layout.getPoint("SG C").setLocomotive(moving);

        List<TimetablePath> entries = Arrays.asList(
            new TimetablePath(stuck, TrackPlan.path(layout, "SG A", "SG B"), 0L),
            new TimetablePath(moving, TrackPlan.path(layout, "SG C", "SG D"), 0L));

        layout.setTimetable(entries);

        // One train at a time, as a staging run is; setTimetable clears the flag, so this comes after it.
        layout.setTimetableSequential(true);

        assertTrue(layout.isTimetableSequential(),
            "the sequential flag did not survive being set after setTimetable, so this exercises the "
            + "parallel loop instead and waits three minutes to do it");

        moving.setPreferredSpeed(35);
        stuck.setPreferredSpeed(0);

        // NOT A PRECONDITION ON THE TWO LINES ABOVE (the rule stated at testHomeStaging): what must be true is that the
        // two ENTRIES are different trains on different paths, or a skipped leg and a run leg are the same leg.
        assertNotSame(entries.get(0).getLoc(), entries.get(1).getLoc(),
            "precondition: both timetable entries name the same locomotive, so a skipped leg cannot be "
            + "told from a run one");

        assertNotEquals(entries.get(0).getPath(), entries.get(1).getPath(),
            "precondition: both entries run the same path, so this test cannot tell which leg the "
            + "staging run took");

        boolean ranToTheEnd = Settle.ended(layout::executeTimetable, 120000,
            "the timetable did not finish in two minutes - the dispatch loop is stuck, which is the "
            + "shape a regression here takes (RC-B10)");

        assertNotNull(layout.getLocomotiveLocation(moving),
            "the second locomotive is on no square at all");

        assertEquals(layout.getLocomotiveLocation(moving).getName(), "SG D",
            "the second entry never ran: one locomotive without a speed ended the whole run, where "
            + "runLocomotives would have skipped it and kept everything else going");

        assertEquals(layout.getLocomotiveLocation(stuck).getName(), "SG A",
            "the locomotive with no speed moved, which it must not - a skip is not a dispatch");

        assertTrue(ranToTheEnd,
            "the run reported itself abandoned, so the operator is shown the stopped-at-entry "
            + "dialog for a run that went on to the end without one leg");
    }

}
