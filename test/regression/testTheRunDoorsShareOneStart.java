package regression;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;
import static regression.testNoSetupEditDuringARun.aTrainAwayFromHome;
import static regression.testNoSetupEditDuringARun.answeringAll;
import static regression.testNoSetupEditDuringARun.control;
import static regression.testNoSetupEditDuringARun.noThreadIn;
import static regression.testNoSetupEditDuringARun.onAPoweredWindow;
import static regression.testNoSetupEditDuringARun.press;
import support.Reflect;
import support.Settle;

/**
 * Return Home's start, which shares its claim, its gate and its give-back with Execute Timetable's (FR-331): the run
 * buttons while it runs and after, Force End just after the press, and Execute Timetable pressed in the same moment.
 * Start's and Return Home's Atomic Routes gate, failing, starts nothing (Execute Timetable's is in that class too).
 * Each claim ends with the railway free and the buttons at rest, so no start that does not run keeps the claim.
 * Execute Timetable's own claims are in `ui.testTheTimetableAnswersItsMenu`; the start races (OB-566, OB-576) in
 * `regression.testNoSetupEditDuringARun`, whose helpers these share.  Its own class: every window keeps its threads.
 *
 * @author Adam
 */
public class testTheRunDoorsShareOneStart
{
    /** Start, Graceful Stop, Execute Timetable and the capture toggle with no run on. */
    private static final List<Boolean> AT_REST = Arrays.asList(true, false, true, true);

    /** How long Return Home's run may take to bring one train home on the simulated railway. */
    private static final long A_RUN = 120000;

    /**
     * Return Home holds the run buttons while its run is on: Start, Execute Timetable and the capture toggle grayed with
     * Graceful Stop offered; once its train is home all four are back as at rest and the railway is free.
     *
     * MUTATION: in `TrainControlUI.claimTheRunPastTheGate`, drop `this.startAutonomy.setEnabled(false);`.
     */
    @Test
    public void testReturnHomeHoldsTheRunButtonsUntilItsRunEnds() throws Exception
    {
        onAPoweredWindow(ui ->
        {
            final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);

            answeringAll(ui, going);

            try
            {
                aTrainAwayFromHome(ui);
                SwingUtilities.invokeAndWait(ui::requestReturnToHome);

                assertTrue(Settle.until(control(ui, "gracefulStop")::isEnabled, 30000), "precondition: Return Home's run"
                    + " did not start");
                assertEquals(runButtons(ui), Arrays.asList(false, true, false, false), "the run buttons while Return"
                    + " Home ran (Start, Graceful Stop, Execute Timetable, capture)");

                endOfTheFlow(ui, "Return Home's run did not end");
            }
            finally
            {
                going.set(false);
            }
        });
    }

    /**
     * Force End Autonomy just after Return Home's press, with the power turned off, ends its flow wherever it is,
     * planning or running: the buttons come back and the railway is free (FR-330).
     *
     * MUTATION: in `TrainControlUI.giveBackTheRunButtons`, drop `this.executeTimetable.setEnabled(true);`.
     */
    @Test
    public void testForceEndJustAfterReturnHomeLeavesNothingHeld() throws Exception
    {
        onAPoweredWindow(ui ->
        {
            final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);
            final List<String> asked = answeringAll(ui, going);

            try
            {
                aTrainAwayFromHome(ui);
                SwingUtilities.invokeAndWait(ui::requestReturnToHome);
                ui.getModel().stop();

                assertTrue(Settle.until(() -> !ui.getModel().getPowerState(), 5000), "precondition: the power did not"
                    + " go off");

                SwingUtilities.invokeAndWait(() ->
                {
                    try
                    {
                        Reflect.method(TrainControlUI.class, "forceEndAutonomy").invoke(ui);
                    }
                    catch (ReflectiveOperationException e)
                    {
                        throw new IllegalStateException(e);
                    }
                });

                assertTrue(asked.contains(I18n.t("autosetup.ui.confirmForceEnd")), "precondition: Force End did not ask: "
                    + asked);

                endOfTheFlow(ui, "Return Home did not end after Force End");
            }
            finally
            {
                going.set(false);
            }
        });
    }

    /**
     * Execute Timetable and Return Home pressed in one moment start one run: Return Home's, claimed at its press, while
     * Execute Timetable says to wait and runs nothing; at the end the buttons are back and the railway is free.
     *
     * MUTATION: in `executeTimetableActionPerformed`, drop the `isAutonomyBusy()` refusal and the `if (claim == 0)`
     * refusal after `claimTheRunPastTheGate`.
     */
    @Test
    public void testExecuteTimetableAndReturnHomePressedAtOnceStartOneRun() throws Exception
    {
        final java.util.concurrent.atomic.AtomicInteger timetables = new java.util.concurrent.atomic.AtomicInteger();

        onAPoweredWindow(ui ->
        {
            final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);
            final List<String> asked = answeringAll(ui, going);

            TrainControlUI.beforeATimetableRuns = timetables::incrementAndGet;

            try
            {
                aTrainAwayFromHome(ui);
                SwingUtilities.invokeAndWait(() ->
                {
                    press(ui, "executeTimetableActionPerformed");
                    ui.requestReturnToHome();
                });

                endOfTheFlow(ui, "Return Home's run did not end");

                assertEquals(new ArrayList<>(asked), Arrays.asList(I18n.t(
                    "autolayout.ui.errorWaitForActiveLocomotivesToStop")), "Execute Timetable pressed with Return Home"
                    + " did not say to wait, once");
            }
            finally
            {
                TrainControlUI.beforeATimetableRuns = null;
                going.set(false);
            }
        });

        assertEquals(timetables.get(), 0, "Execute Timetable ran beside Return Home");
    }

    /**
     * Start asks the Atomic Routes gate before it dispatches anything, and a failing gate starts nothing and gives Start
     * back (OB-090).
     *
     * MUTATION: in `startAutonomyActionPerformed`, drop `keepAtomicRoutesOnWhileTheRailwayCouldReleaseTrack()`, or the
     * `return;` in the catch after it.
     */
    @Test
    public void testStartWhoseGateFailsStartsNothing() throws Exception
    {
        onAPoweredWindow(ui ->
        {
            final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);

            answeringAll(ui, going);

            try
            {
                final org.traincontrol.automation.Layout railway = ui.getModel().getAutoLayout();

                assertTrue(theGateFailsAt(ui, "startAutonomyActionPerformed"), "Start did not ask the Atomic Routes gate");
                assertTrue(Settle.until(() -> noThreadIn("startAutonomyActionPerformed"), 30000), "Start's worker did"
                    + " not end after its gate failed");
                for (int turn = 0; turn < 2; turn++) SwingUtilities.invokeAndWait(() -> { });

                assertFalse(railway.isRunning(), "Start ran after its Atomic Routes gate failed");
                assertEquals(runButtons(ui), AT_REST, "the run buttons once Start's gate failed (Start, Graceful Stop,"
                    + " Execute Timetable, capture)");
            }
            finally
            {
                going.set(false);
            }
        });
    }

    /**
     * Return Home asks the Atomic Routes gate before its run, and a failing gate runs no train home and frees the
     * railway (OB-090).
     *
     * MUTATION: in `TrainControlUI.claimTheRunPastTheGate`, ask the gate only `if (!staging)`.
     */
    @Test
    public void testReturnHomeWhoseGateFailsRunsNothing() throws Exception
    {
        onAPoweredWindow(ui ->
        {
            final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);

            answeringAll(ui, going);

            try
            {
                aTrainAwayFromHome(ui);

                final java.util.Map<String, String> before = whereTheTrainsStand(ui);

                assertTrue(theGateFailsAt(ui, "returnHomeButtonActionPerformed"), "Return Home did not ask the Atomic"
                    + " Routes gate");

                endOfTheFlow(ui, "Return Home did not end after its gate failed");
                assertEquals(whereTheTrainsStand(ui), before, "Return Home moved a train after its gate failed");
            }
            finally
            {
                going.set(false);
            }
        });
    }

    /**
     * Presses `handler` over a non-atomic railway with a rail it could release unmeasured, the gate failing as it logs
     * that it keeps Atomic Routes on; true once it failed.
     */
    private static boolean theGateFailsAt(TrainControlUI ui, String handler) throws Exception
    {
        final org.traincontrol.automation.Layout railway = ui.getModel().getAutoLayout();
        final org.traincontrol.automation.Edge rail = railway.getEdges().stream().filter(edge -> edge.getEnd() != null
            && edge.getEnd().isDestination() && edge.getEnd().isActive()).findFirst().orElse(null);

        assertNotNull(rail, "precondition: no rail of his railway reaches a station");
        rail.setLength(0);
        railway.setAtomicRoutes(false);
        assertFalse(railway.unmeasuredTrackThatCouldBeReleased().isEmpty(), "precondition: every rail has a length, so"
            + " the gate has nothing to say");

        final String key = I18n.t("autolayout.warnAtomicRoutesKeptOn");
        final String prefix = key.substring(0, key.indexOf("{0}"));
        final java.util.concurrent.atomic.AtomicBoolean failed = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.logging.Logger logger = java.util.logging.Logger.getLogger(
            org.traincontrol.marklin.MarklinControlStation.class.getName());
        final java.util.logging.Handler failing = new java.util.logging.Handler()
        {
            @Override
            public void publish(java.util.logging.LogRecord record)
            {
                if (record.getMessage() != null && record.getMessage().startsWith(prefix) && failed.compareAndSet(false,
                    true)) throw new IllegalStateException("the gate fails");
            }

            @Override
            public void flush()
            {
            }

            @Override
            public void close()
            {
            }
        };

        logger.addHandler(failing);

        try
        {
            SwingUtilities.invokeAndWait(() -> press(ui, handler));

            return Settle.until(failed::get, 30000);
        }
        finally
        {
            logger.removeHandler(failing);
        }
    }

    /** Each station with a train on it, by name, and the train. */
    private static java.util.Map<String, String> whereTheTrainsStand(TrainControlUI ui)
    {
        final java.util.Map<String, String> standing = new java.util.TreeMap<>();

        for (org.traincontrol.automation.Point point : ui.getModel().getAutoLayout().getPoints())
        {
            if (point.getCurrentLocomotive() != null) standing.put(point.getName(), point.getCurrentLocomotive().getName());
        }

        return standing;
    }

    /** Waits for Return Home's flow to end, then claims the buttons are at rest and nothing holds the railway. */
    private static void endOfTheFlow(TrainControlUI ui, String notEnded) throws Exception
    {
        final org.traincontrol.automation.Layout railway = ui.getModel().getAutoLayout();

        assertTrue(Settle.until(() -> noThreadIn("requestReturnToHome") && !railway.isRunning(), A_RUN), notEnded);

        for (int turn = 0; turn < 2; turn++) SwingUtilities.invokeAndWait(() -> { });

        assertEquals(runButtons(ui), AT_REST, "the run buttons once Return Home ended (Start, Graceful Stop, Execute"
            + " Timetable, capture)");
        assertTrue(!railway.isRunning() && !railway.isStagingInProgress(), "Return Home's claim still holds the railway"
            + " once it ended");
    }

    /** Whether Start, Graceful Stop, Execute Timetable and the capture toggle are offered, read on the event thread. */
    private static List<Boolean> runButtons(TrainControlUI ui) throws Exception
    {
        final List<Boolean> now = new ArrayList<>();

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                for (String name : new String[] {"startAutonomy", "gracefulStop", "executeTimetable", "timetableCapture"})
                {
                    now.add(control(ui, name).isEnabled());
                }
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        return now;
    }
}
