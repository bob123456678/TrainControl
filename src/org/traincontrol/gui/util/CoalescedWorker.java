package org.traincontrol.gui.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The coalesced worker of the covered marks, the caption visibility and the Return Home triage: one worker on a
 * question at a time, kept going while the answer is out of date, so the last ask always lands.  The flags, the
 * subject and one pass of the answer stay with each owner.
 */
public final class CoalescedWorker
{
    private CoalescedWorker()
    {
    }

    /**
     * Runs a refresh on the event thread in ONE pass: inline when already on it, so a caller can wrap several refreshes
     * into one event (each `invokeLater` would be a separate layout and paint with the window shown between).  Not
     * collected: `repaintLayout` and `repaintLoc` go through single-thread renderers, which serialize rebuilds (anyone
     * widening this pass must preserve that), so they arrive in a later pass.  `body` is the refresh work.
     */
    public static void singlePass(Runnable body)
    {
        if (body == null) return;

        if (javax.swing.SwingUtilities.isEventDispatchThread())
        {
            body.run();
        }
        else
        {
            javax.swing.SwingUtilities.invokeLater(body);
        }
    }

    /** One named daemon thread, so an ask outstanding at close cannot keep the process alive. */
    public static ExecutorService daemon(String name)
    {
        return Executors.newFixedThreadPool(1, runnable ->
        {
            Thread worker = new Thread(runnable, name);

            worker.setDaemon(true);

            return worker;
        });
    }

    /**
     * Puts one worker on the job unless one is already on it; the caller has set `dirty`.  Asks arrive faster than they
     * are served and dropping one leaves a stale answer (OB-180), so the worker runs `pass` until `dirty` stays clear: a
     * flag rather than a queue (`repaintAutoLocList` says why).  `settle` gives the job up; `reAsk` serves the gap.
     */
    public static void ask(AtomicBoolean inFlight, AtomicBoolean dirty, ExecutorService pool, Runnable pass, Runnable settle,
        Runnable reAsk)
    {
        if (!inFlight.compareAndSet(false, true)) return;

        try
        {
            pool.submit(() -> work(dirty, pass, settle, reAsk));
        }
        catch (Exception refused)
        {
            // Submitting can be refused - the pool is shut down when the window closes - and the flag
            // is set by then.  Clearing it here keeps the latch from coming back at one remove.
            settle.run();
        }
    }

    private static void work(AtomicBoolean dirty, Runnable pass, Runnable settle, Runnable reAsk)
    {
        try
        {
            // Cleared BEFORE the pass that answers it, so an ask that arrives during the pass sets it
            // again and is served by the next turn of this loop rather than being lost to it.
            while (dirty.compareAndSet(true, false)) pass.run();
        }
        finally
        {
            settle.run();

            // AN ASK THAT ARRIVED IN THE GAP between the loop's last read of the flag and the settle
            // above found a worker still in flight, so it neither ran nor was picked up; on the last
            // refresh of a run nothing else asks.
            if (dirty.get()) reAsk.run();
        }
    }
}
