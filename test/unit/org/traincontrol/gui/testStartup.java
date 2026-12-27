package org.traincontrol.gui;

import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `Startup.onTheEventThread`, the part of start-up's Swing that needs no window: every start-up step and every write of
 * the window's setup goes through it.  The integration test, through the station's own start-up screen, is
 * `regression.testTheStartUpQuestionsAreAskedOnTheEventThread.testTheStationsScreenRewordsItsSign`.
 */
public class testStartup
{
    /**
     * From another thread the task runs on the event thread, and its result comes back.
     *
     * MUTATION: in `onTheEventThread`, return null in place of `result.get()`, and this fails.
     */
    @Test
    public void testATaskRunsOnTheEventThreadAndAnswers() throws Exception
    {
        assertEquals(Startup.onTheEventThread(() -> SwingUtilities.isEventDispatchThread() ? "there" : "here"), "there");
    }

    /**
     * Already on the event thread, the task runs at once, where `invokeAndWait` would throw.
     *
     * MUTATION: in `onTheEventThread`, drop the `isEventDispatchThread` shortcut, and this fails.
     */
    @Test
    public void testOnTheEventThreadTheTaskRunsAtOnce() throws Exception
    {
        AtomicReference<Object> answer = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                answer.set(Startup.onTheEventThread(() -> "at once"));
            }
            catch (Throwable t)
            {
                answer.set(t);
            }
        });

        assertEquals(answer.get(), "at once");
    }

    /**
     * What the task throws is thrown to the caller as it was: a RuntimeException, and an Error, unwrapped.
     *
     * MUTATION: in `onTheEventThread`, drop the `Error` line, or wrap every cause in a new RuntimeException, and this
     * fails.
     */
    @Test
    public void testWhatTheTaskThrowsIsThrownAsItWas() throws Exception
    {
        IllegalStateException refused = new IllegalStateException("refused");
        AssertionError broken = new AssertionError("broken");

        try
        {
            Startup.onTheEventThread(() ->
            {
                throw refused;
            });
            fail("the task's exception was lost");
        }
        catch (IllegalStateException thrown)
        {
            assertSame(thrown, refused);
        }

        try
        {
            Startup.onTheEventThread(() ->
            {
                throw broken;
            });
            fail("the task's error was lost");
        }
        catch (AssertionError thrown)
        {
            assertSame(thrown, broken);
        }
    }
}
