package org.traincontrol.gui.autonomy;

import java.lang.reflect.Modifier;
import static org.testng.Assert.*;
import org.json.JSONObject;
import org.testng.annotations.Test;

/**
 * `AutonomyRun` on its own: the run's state starts empty, the flags the run's threads read are volatile, and each
 * accessor reaches the field it names.  Its integration claim is
 * `regression.testTheFeaturesHoldTheirWindow.testTheAutonomyRunHoldsTheWindowsOwnControls`.
 */
public class testAutonomyRun
{
    /**
     * Stop, Return Home's planning and Start's press are written on the event thread and read by the run's threads.
     *
     * MUTATION: drop `volatile` from `stagingFlowActive`.
     */
    @Test
    public void testTheFlagsOtherThreadsReadAreVolatile() throws Exception
    {
        for (String flag : new String[] {"gracefulStopRequested", "stagingFlowActive", "startPending"})
        {
            assertTrue(Modifier.isVolatile(AutonomyRun.class.getDeclaredField(flag).getModifiers()),
                flag + " lost volatile, so a run's thread may never see the event thread set it");
        }
    }

    /**
     * A press stays pending until it is done, whichever other door's press ends meanwhile (OB-615).
     *
     * MUTATION: have `setStartPending` write `startPending` as handed in.
     */
    @Test
    public void testOneDoorsPressDoesNotEndAnothers()
    {
        AutonomyRun run = new AutonomyRun();

        assertFalse(run.isStartPending(), "a new run has a door pressed");

        run.setStartPending(true);
        run.setStartPending(true);
        run.setStartPending(false);
        assertTrue(run.isStartPending(), "one door's end ended the other's press");

        run.setStartPending(false);
        assertFalse(run.isStartPending(), "a press outlived both doors");
    }

    /** A new run holds no setup and asks nothing of a run: no stop, no Return Home, no declined edit. */
    @Test
    public void testANewRunHoldsNothing()
    {
        AutonomyRun run = new AutonomyRun();

        assertNull(run.session());
        assertNull(run.setupUnreadable());
        assertNull(run.activeConfiguration());
        assertFalse(run.stopRequested());
        assertFalse(run.isStaging());
        assertFalse(run.setupEditDeclined());
        assertNull(run.forgottenByTheReset());
        assertNull(run.settingsAsBuilt());
    }

    /**
     * Each setter reaches the field its reader reads, and forgetting the reset clears only that name.
     *
     * MUTATION: `setStopRequested` writes `stagingFlowActive`.
     */
    @Test
    public void testEachAccessorReachesItsOwnField()
    {
        AutonomyRun run = new AutonomyRun();
        JSONObject built = new JSONObject();

        run.setStopRequested(true);
        run.setActiveConfiguration("Evening");
        run.setSetupEditDeclined(true);
        run.setSettingsAsBuilt(built);
        run.forgottenByTheReset = "Morning";

        assertTrue(run.stopRequested());
        assertFalse(run.isStaging(), "asking trains to stop marked Return Home as planning");
        assertEquals(run.activeConfiguration(), "Evening");
        assertTrue(run.setupEditDeclined());
        assertSame(run.settingsAsBuilt(), built);

        run.forgetTheReset();

        assertNull(run.forgottenByTheReset());
        assertEquals(run.activeConfiguration(), "Evening", "forgetting the reset dropped the loaded configuration");
    }
}
