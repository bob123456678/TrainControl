package org.traincontrol.automation;

import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * A run's claims and stops (FR-343) through RunControl alone, on a railway with no model and no trains.
 * `core.testAFailedDispatchSaysWhichKindItWas` and `regression.testTheRunDoorsShareOneStart` are its integration tests.
 */
public class testRunControl
{
    /**
     * A claim numbers the run and starts it; a second claim while it runs, or any claim while a staging flow plans, is
     * refused with 0.
     *
     * MUTATION: drop `owner.isRunning() || ` from RunControl.claimTheRun, and this fails.
     */
    @Test
    public void testOneClaimHoldsTheRailway() throws Exception
    {
        Layout railway = Layout.forSettings();

        int first = railway.runs().claimTheRun(false);

        assertTrue(first > 0, "a claim on an idle railway was refused");
        assertTrue(railway.isAutoRunning() && railway.runs().isFullAutonomyRunning(), "the claim did not start the run");
        assertEquals(railway.runs().claimTheRun(false), 0, "a second claim was granted while the first one runs");

        railway.stopLocomotives();

        assertEquals(railway.runs().claimTheRun(true), -1, "a staging flow's first claim does not plan");
        assertTrue(railway.isStagingInProgress(), "a staging claim did not mark the railway as staging");
        assertEquals(railway.runs().claimTheRun(false), 0, "a run was granted while a staging flow plans");
    }

    /**
     * Each stop is counted, the graceful one and the one where every train stands apart, and both end the run.
     *
     * MUTATION: drop `owner.gracefulStops.incrementAndGet();` from RunControl.stopGracefully, and this fails.
     */
    @Test
    public void testEveryStopIsCounted() throws Exception
    {
        Layout railway = Layout.forSettings();
        RunControl runs = railway.runs();

        assertTrue(runs.claimTheRun(false) > 0, "precondition: a claim on an idle railway was refused");

        runs.stopGracefully();

        assertEquals(runs.gracefulStops(), 1, "the Graceful Stop was not counted");
        assertFalse(railway.isAutoRunning(), "the Graceful Stop left the run going");

        assertTrue(runs.claimTheRun(false) > 0, "precondition: a claim after the stop was refused");

        railway.stopEveryTrainWhereItIs();

        assertEquals(runs.stopsOrdered(), 1, "the stop where every train stands was not counted");
        assertEquals(runs.gracefulStops(), 1, "the stop where every train stands was counted as a Graceful Stop");
        assertFalse(railway.isAutoRunning(), "the stop where every train stands left the run going");
    }
}
