package org.traincontrol.gui.util;

import java.awt.Component;
import java.awt.Frame;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `Dialogs.owner` on its own (OB-452): which component a dialog opens over, on components that only say they show, so
 * no window or dialog appears; and `Dialogs.askAndWait`, with questions that show nothing.  Their integration tests
 * are in `ui.testAPageWindowsSquaresAskOverIt`: the power and protection questions, which `LayoutLabel` asks through
 * `Dialogs.option`, and `Dialogs.yesNo` on screen; `askAndWait` is in `core.testControlStationFaults`.
 */
public class testDialogs
{
    private final JPanel main = new JPanel();

    /**
     * A component that shows, in no window or in one that is not minimized, is what the dialog opens over.
     *
     * MUTATION: return `main` whatever is asked in `Dialogs.owner` and this fails.
     */
    @Test
    public void testWhatShowsIsTheOwner()
    {
        Component asked = showing();
        Frame window = new ShowingFrame();
        Component inside = showing();
        window.add(inside);

        try
        {
            assertSame(Dialogs.owner(asked, main), asked, "a showing component gave way");
            assertSame(Dialogs.owner(window, main), window, "a showing window gave way");
            assertSame(Dialogs.owner(inside, main), inside, "a component of a showing window gave way");
        }
        finally
        {
            window.dispose();
        }
    }

    /**
     * Nothing asked, or a component that is not on screen (closed, or a menu item gone with its menu), gives way to
     * the main window.
     *
     * MUTATION: drop `asked.isShowing() &&` from `Dialogs.owner` and this fails.
     */
    @Test
    public void testWhatIsNotShowingGivesWayToTheMainWindow()
    {
        assertSame(Dialogs.owner(null, main), main, "nothing asked did not give way");
        assertSame(Dialogs.owner(new JPanel(), main), main, "a component not on screen did not give way");
    }

    /**
     * A minimized window, and whatever it holds, gives way to the main window: a dialog over it would be hidden with it.
     *
     * MUTATION: drop `&& !minimized` from `Dialogs.owner` and this fails.
     */
    @Test
    public void testAMinimizedWindowGivesWayToTheMainWindow()
    {
        Frame window = new ShowingFrame();
        Component inside = showing();
        window.add(inside);

        try
        {
            window.setExtendedState(Frame.ICONIFIED);

            assertSame(Dialogs.owner(window, main), main, "a minimized window did not give way");
            assertSame(Dialogs.owner(inside, main), main, "a component of a minimized window did not give way");
        }
        finally
        {
            window.dispose();
        }
    }

    /**
     * A question is asked on the event thread and its answer comes back, asked from there (in place: the event thread
     * waits for nobody) or from any other thread.
     *
     * MUTATION: drop the event thread's own line from `Dialogs.askAndWait`, or ask in place on every thread, and this
     * fails.
     */
    @Test(timeOut = 30000)
    public void testAQuestionIsAnsweredOnTheEventThreadWhicheverThreadAsks() throws Exception
    {
        List<Exception> told = new ArrayList<>();
        Supplier<String> ask = () -> Dialogs.askAndWait(() -> "on it: " + SwingUtilities.isEventDispatchThread(), told::add, "unasked");

        assertEquals(ask.get(), "on it: true", "asked from another thread");
        assertEquals(onTheEventThread(ask), "on it: true", "asked from the event thread");
        assertEquals(told, new ArrayList<>(), "a question that was answered was reported as one nobody could be asked");
    }

    /**
     * A question that throws gets the caller's own safe answer, and the caller is told why, once, on either thread.
     *
     * MUTATION: answer null for `unasked`, leave out `couldNotAsk`, or stop catching `RuntimeException` in
     * `Dialogs.askAndWait`, and this fails.
     */
    @Test(timeOut = 30000)
    public void testAQuestionThatThrowsGetsTheSafeAnswerAndSaysWhy() throws Exception
    {
        IllegalStateException why = new IllegalStateException("no dialog");
        List<Exception> told = new ArrayList<>();
        Supplier<String> ask = () -> Dialogs.askAndWait(() ->
        {
            throw why;
        }, told::add, "unasked");

        assertEquals(ask.get(), "unasked", "asked from another thread");
        assertEquals(onTheEventThread(ask), "unasked", "asked from the event thread");
        assertEquals(told.size(), 2, "not told once for each question: " + told);
        assertSame(told.get(0).getCause(), why, "asked from another thread, the reason was lost");
        assertSame(told.get(1), why, "asked from the event thread, the reason was lost");
        assertFalse(Thread.currentThread().isInterrupted(), "a question that threw left an interrupt behind");
    }

    /**
     * A wait that is interrupted ends at once with the safe answer, though the event thread is busy, says why, and
     * leaves the interrupt for the asking thread to see.
     *
     * MUTATION: do not put the interrupt back in `Dialogs.askAndWait`, and this fails.
     */
    @Test(timeOut = 30000)
    public void testAnInterruptedWaitGetsTheSafeAnswerAndKeepsTheInterrupt() throws Exception
    {
        CountDownLatch busy = new CountDownLatch(1);
        List<Exception> told = new ArrayList<>();

        // Held, so the question cannot be answered before the wait sees the interrupt
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                busy.await(20, TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                // The claim is over
            }
        });

        FutureTask<Boolean> asking = new FutureTask<>(() ->
        {
            Thread.currentThread().interrupt();
            assertEquals(Dialogs.askAndWait(() -> "answered", told::add, "unasked"), "unasked");

            return Thread.currentThread().isInterrupted();
        });

        try
        {
            new Thread(asking, "asker").start();

            assertTrue(asking.get(10, TimeUnit.SECONDS), "the interrupt was swallowed");
            assertEquals(told.size(), 1, "not told once: " + told);
            assertTrue(told.get(0) instanceof InterruptedException, "told of something else: " + told);
        }
        finally
        {
            busy.countDown();
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    private static <T> T onTheEventThread(Supplier<T> ask) throws Exception
    {
        FutureTask<T> task = new FutureTask<>(ask::get);
        SwingUtilities.invokeAndWait(task);

        return task.get();
    }

    private static JPanel showing()
    {
        return new JPanel()
        {
            @Override
            public boolean isShowing()
            {
                return true;
            }
        };
    }

    /** A frame that says it shows without ever being shown. */
    private static final class ShowingFrame extends Frame
    {
        @Override
        public boolean isShowing()
        {
            return true;
        }
    }
}
