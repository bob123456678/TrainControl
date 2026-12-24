package ui;

import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import support.Components;
import support.MainWindow;
import support.Questions;
import static support.Settle.until;

/**
 * Return Home shows that it is working while its plan is worked out, and stops when there is an answer (FR-077).
 * Through the real button's door, `requestReturnToHome`, with the planning held up rather than hoped to be slow: the
 * test holds the railway's monitor, which the plan's first step (`HomeStaging.snapshot`) needs.  Nothing is asked of
 * the event thread while the monitor is held, since a repaint that wanted it would wait for this test and this test
 * for the repaint.  On the frozen railway (OB-111).
 *
 * MUTATION: delete `this.showReturnHomeWorking(true)` from `requestReturnToHome` and the first claim fails; delete both
 * `showReturnHomeWorking(false)` calls and the second does.
 *
 * @author Adam
 */
public class testReturnHomeShowsItIsWorking extends support.FrozenWindowTest
{
    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(support.FrozenEditor.window("live-snapshot"));

        // And the startup load of his configuration, which this test is about, waited for as openTheWindow does in the
        // import-door claims.
        settleTheTiles();

        until(() -> model.hasAutoLayout(), 30000);

        Components.drain(4);
    }

    @AfterClass(alwaysRun = true)
    public void closeWhatIsAsked() throws Exception
    {
        Questions.closeAll();
    }

    /** The mark is on the button while the plan is held up, and gone once the plan has an answer. */
    @Test
    public void testTheButtonTurnsWhileThePlanIsWorkedOut() throws Exception
    {
        assertTrue(model.hasAutoLayout() && model.getAutoLayout().isValid(), "precondition: his railway, frozen, did"
            + " not load its autonomy configuration at start-up");

        final Layout layout = model.getAutoLayout();

        MainWindow.power(ui, model, true);

        assertTrue(model.getPowerState(), "precondition: the power is off, so Return Home refuses before planning");

        assertTrue(!theButtonTurns(), "precondition: the button was already turning before it was pressed");

        synchronized (layout)
        {
            SwingUtilities.invokeLater(() -> ui.requestReturnToHome());

            assertTrue(until(() -> theButtonTurns(), 10000),
                "Return Home was pressed and its plan is still being worked out - this test holds the"
                + " railway the plan must read - and the button shows nothing. Adam, FR-077: \"there needs"
                + " to be a spinner on the return home button while it is calculating\"");
        }

        assertTrue(until(() -> !theButtonTurns(), 60000),
            "the plan was released and the button is still turning a minute later, so the mark outlives"
            + " the calculation it was put up for");
    }

    /**
     * The button is grayed for the whole wait, so the mark is its disabled drawing too; taking it off clears both.
     *
     * MUTATION: leave `setDisabledIcon(arc)` out of `turningMark` and this fails.
     */
    @Test(dependsOnMethods = "testTheButtonTurnsWhileThePlanIsWorkedOut")
    public void testTheGrayedButtonTurnsToo() throws Exception
    {
        final Icon[] turning = iconsOnceTheMarkIs(true);
        final Icon[] still = iconsOnceTheMarkIs(false);

        assertTrue(turning[0] != null && turning[0] == turning[1], "the grayed button does not show the turning mark");
        assertTrue(still[0] == null && still[1] == null, "the mark, or its grayed drawing, is still on the button");
    }

    /**
     * And the mark stops with its window, as Start's does: a window closed while the plan is worked out leaves no timer
     * repainting it.  Last, since it closes the window.
     *
     * MUTATION: drop the `isDisplayable()` check from `showReturnHomeWorking`'s timer and this fails.
     */
    @Test(dependsOnMethods = "testTheGrayedButtonTurnsToo", alwaysRun = true)
    public void testTheMarkStopsWithItsWindow() throws Exception
    {
        final Timer timer = Components.onTheEventThread(() ->
        {
            ui.showReturnHomeWorking(true);

            return MainWindow.part(ui, "returnHomeSpinner");
        });

        assertTrue(timer != null && timer.isRunning(), "precondition: the mark did not start turning");

        Components.run(() -> ui.dispose());

        assertTrue(until(() -> !timer.isRunning(), 2000),
            "the window was closed with Return Home's mark turning and its timer is still running, repainting a"
            + " button nobody can see");
    }

    private static boolean theButtonTurns()
    {
        return MainWindow.call(ui, "isReturnHomeShowingWork");
    }

    /** Puts the mark on the button or takes it off, and gives the button's icon and its grayed one. */
    private static Icon[] iconsOnceTheMarkIs(boolean on)
    {
        final JButton returnHome = MainWindow.part(ui, "returnHomeButton");

        return Components.onTheEventThread(() ->
        {
            ui.showReturnHomeWorking(on);

            return new Icon[] {returnHome.getIcon(), returnHome.getDisabledIcon()};
        });
    }
}
