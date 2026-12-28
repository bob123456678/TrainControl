package support;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.traincontrol.gui.TrainControlUI;

/**
 * Finds a component in a window the way a reader of the window would, and drives it.  Find by type with a test, by the
 * text the user reads (through I18n, since a field name moves when the code is split and the words do not), or by
 * `setName`; the search goes into a frame's menu bar and every menu's items, runs on the event thread, and returns null
 * when nothing matches.  Then drive it as the user would: {@link #press} a button or menu item, {@link #select} a
 * list's item or the tab holding a component.  A press is posted, not waited for, so a dialog it opens can be answered
 * with {@link Answering}.
 */
public final class Components
{
    private Components()
    {
    }

    /**
     * The first component of this type, depth first, that passes the test (null test: the first of the type); null when
     * none.
     */
    public static <T extends Component> T find(final Component root, final Class<T> type, final Predicate<? super T> which)
    {
        List<T> found = all(root, type, which);

        return found.isEmpty() ? null : found.get(0);
    }

    /** Every component of this type, depth first, that passes the test (null test: every one of the type). */
    public static <T extends Component> List<T> all(final Component root, final Class<T> type,
        final Predicate<? super T> which)
    {
        return onTheEventThread(() ->
        {
            List<T> found = new ArrayList<>();

            walk(root, type, which, found);

            return found;
        });
    }

    /**
     * The button, menu item, check box or radio button that says exactly this (I18n.t, never English typed into a
     * test).
     */
    public static AbstractButton withText(Component root, final String text)
    {
        return find(root, AbstractButton.class, b -> text.equals(b.getText()));
    }

    /** The component given this name with `setName`, or null. */
    public static <T extends Component> T named(Component root, final String name, Class<T> type)
    {
        return find(root, type, c -> name.equals(c.getName()));
    }

    /**
     * The first component of this type below the container, depth first through `getComponents`, on the calling
     * thread: for a thread watching dialogs, where {@link #find} would wait for the event thread.  Not the container
     * itself, nor a menu's items; null when none.
     */
    public static <T> T inside(Container container, Class<T> type)
    {
        return inside(container, type, null);
    }

    /** The same, the first that also passes the test (null: any). */
    public static <T> T inside(Container container, Class<T> type, Predicate<? super T> which)
    {
        for (Component child : container.getComponents())
        {
            if (type.isInstance(child) && (which == null || which.test(type.cast(child)))) return type.cast(child);

            if (child instanceof Container)
            {
                T found = inside((Container) child, type, which);

                if (found != null) return found;
            }
        }

        return null;
    }

    /** Presses a button or menu item, as a click does: posted to the event thread, and returning at once. */
    public static void press(final AbstractButton button)
    {
        SwingUtilities.invokeLater(button::doClick);
    }

    /** Selects an item of a combo box, as picking it from the list does, and waits for the selection's own work. */
    public static void select(final JComboBox<?> box, final Object item)
    {
        onTheEventThread(() ->
        {
            box.setSelectedItem(item);

            return null;
        });
    }

    /** Brings forward every tab holding this component, as clicking those tabs does. */
    public static void select(final Component inside)
    {
        onTheEventThread(() ->
        {
            for (Component c = inside; c != null && c.getParent() != null; c = c.getParent())
            {
                if (c.getParent() instanceof JTabbedPane) ((JTabbedPane) c.getParent()).setSelectedComponent(c);
            }

            return null;
        });
    }

    /** The pop-up menu on screen now, as a right-click left it; null when none is open. */
    public static JPopupMenu popupShowing()
    {
        return onTheEventThread(() ->
        {
            for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath())
            {
                if (element instanceof JPopupMenu && ((JPopupMenu) element).isVisible()) return (JPopupMenu) element;
            }

            return null;
        });
    }

    /** Lets the event thread finish what is queued on it, and what that queues in turn. */
    public static void settle()
    {
        for (int turn = 0; turn < 6; turn++) onTheEventThread(() -> null);
    }

    /** Waits for this many empty turns of the event thread, one after the other. */
    public static void drain(int turns) throws Exception
    {
        for (int turn = 0; turn < turns; turn++) SwingUtilities.invokeAndWait(() -> { });
    }

    /**
     * Until the main window's locomotive render is done, with any render queued behind it, the picture it handed to its
     * loader and what each posted to the event thread.  Drains the event thread first, where a render may be starting.
     */
    public static void waitForTheLocRender(final TrainControlUI ui) throws Exception
    {
        drain(2);

        // Set by `repaintLoc`, cleared on the event thread at the end of the painting unless a queued render starts there
        if (!waitFor(() -> !(Boolean) onTheEventThread(() -> Reflect.get(TrainControlUI.class, ui, "locRenderInFlight")),
            10000)) throw new AssertionError("the window's locomotive render did not finish within ten seconds");

        pastEveryPictureOf("HERE");
        pastEveryPictureOf("STATION");

        drain(2);
    }

    /** The threads that load this PC's pictures, "HERE", or the station's, "STATION" (FR-368). */
    public static ThreadPoolExecutor pictures(String line) throws Exception
    {
        Object threads = Reflect.get(Class.forName("org.traincontrol.marklin.file.StationPictures"), null, line);

        return (ThreadPoolExecutor) Reflect.get(threads.getClass(), threads, "threads");
    }

    /** Whether a pool neither runs anything nor has anything waiting; a thread that has just taken its work is missed. */
    public static boolean idle(ThreadPoolExecutor pool)
    {
        return pool.getQueue().isEmpty() && pool.getActiveCount() == 0;
    }

    /** Until each picture asked of a line before is done: every thread of it at the barrier, which `idle` cannot tell. */
    public static void pastEveryPictureOf(String line) throws Exception
    {
        ThreadPoolExecutor loader = pictures(line);
        CyclicBarrier all = new CyclicBarrier(loader.getMaximumPoolSize() + 1);

        for (int i = 0; i < loader.getMaximumPoolSize(); i++) loader.execute(() ->
        {
            try
            {
                all.await(10, TimeUnit.SECONDS);
            }
            catch (Exception broken)
            {
                // the caller's own await says it
            }
        });

        all.await(10, TimeUnit.SECONDS);
    }

    /** Waits for a condition, asking it every 25 ms; whether it came true in time. */
    public static boolean waitFor(BooleanSupplier condition, long millis)
    {
        long until = System.currentTimeMillis() + millis;

        while (!condition.getAsBoolean())
        {
            if (System.currentTimeMillis() >= until) return false;

            try
            {
                Thread.sleep(25);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();

                return false;
            }
        }

        return true;
    }

    /**
     * What the busy signs on screen say, asked of the event thread now; null when it does not answer within `millis`,
     * so a claim can tell slow work held off the event thread from work that froze the window.
     */
    public static List<String> busySignsIfAnswering(long millis)
    {
        final List<String> says = new ArrayList<>();
        final java.util.concurrent.CountDownLatch ran = new java.util.concurrent.CountDownLatch(1);

        SwingUtilities.invokeLater(() ->
        {
            for (java.awt.Window w : java.awt.Window.getWindows())
            {
                if (!(w instanceof org.traincontrol.gui.widgets.BusyDialog) || !w.isShowing()) continue;

                for (javax.swing.JLabel label : all(w, javax.swing.JLabel.class, null)) says.add(label.getText());
            }

            ran.countDown();
        });

        return Settle.await(ran, millis, java.util.concurrent.TimeUnit.MILLISECONDS) ? says : null;
    }

    /** Waits until no live thread has this name, so work a click handed to a background thread has finished. */
    public static boolean waitForThreadsNamed(String name, long millis)
    {
        return waitFor(() ->
        {
            for (Thread thread : Thread.getAllStackTraces().keySet())
            {
                if (thread.isAlive() && name.equals(thread.getName())) return false;
            }

            return true;
        }, millis);
    }

    /** Waits until the diagram's switching thread has run everything queued on it so far. */
    public static boolean switchingIdle(long millis)
    {
        final java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);

        org.traincontrol.gui.layout.LayoutLabel.submitSwitching(reached::countDown);

        return Settle.await(reached, millis, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /**
     * Runs `first` on the event thread and holds it there while `work` runs on this thread, so what `work` finds done
     * was not done on the event thread meanwhile; what `work` returned.
     */
    public static <T> T withTheEventThreadHeld(final Callable<?> first, final Callable<T> work) throws Exception
    {
        final java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1),
            release = new java.util.concurrent.CountDownLatch(1);

        SwingUtilities.invokeLater(() ->
        {
            try
            {
                first.call();
                holding.countDown();
                release.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        });

        try
        {
            if (!holding.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("not held");

            return work.call();
        }
        finally
        {
            release.countDown();
        }
    }

    /** Runs `work` while another thread holds `lock`'s monitor, as a busy thread may; what `work` returned. */
    public static <T> T withTheMonitorHeld(final Object lock, final Callable<T> work) throws Exception
    {
        final java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1),
            release = new java.util.concurrent.CountDownLatch(1);

        Thread holder = new Thread(() ->
        {
            synchronized (lock)
            {
                holding.countDown();

                try
                {
                    release.await();
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            }
        }, "monitor-holder");

        holder.setDaemon(true);
        holder.start();

        try
        {
            if (!holding.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError(
                "precondition: the monitor was not held");

            return work.call();
        }
        finally
        {
            release.countDown();
        }
    }

    /**
     * Runs this on the event thread, waiting for it, and gives back what it returned; a failure inside comes out as an
     * unchecked exception.
     */
    public static <T> T onTheEventThread(final Callable<T> work)
    {
        if (SwingUtilities.isEventDispatchThread())
        {
            try
            {
                return work.call();
            }
            catch (RuntimeException e)
            {
                throw e;
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        }

        final List<T> result = new ArrayList<>();

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    result.add(work.call());
                }
                catch (RuntimeException e)
                {
                    throw e;
                }
                catch (Exception e)
                {
                    throw new IllegalStateException(e);
                }
            });
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();

            throw new IllegalStateException(e);
        }
        catch (java.lang.reflect.InvocationTargetException e)
        {
            throw e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause()
                : new IllegalStateException(e.getCause());
        }

        return result.get(0);
    }

    /** Work that returns nothing. */
    public interface Action
    {
        void run() throws Exception;
    }

    /** Runs work that returns nothing on the event thread, waiting for it; a failure comes out as {@link #onTheEventThread} gives it. */
    public static void run(final Action work)
    {
        onTheEventThread(() ->
        {
            work.run();

            return null;
        });
    }

    /**
     * Depth first: the children and a menu's items.  A frame's menu bar is among its root pane's children.  A menu
     * that fills itself only as it opens holds nothing until it has been opened.
     */
    private static <T extends Component> void walk(Component c, Class<T> type, Predicate<? super T> which, List<T> found)
    {
        if (type.isInstance(c) && (which == null || which.test(type.cast(c)))) found.add(type.cast(c));

        if (c instanceof JMenu)
        {
            for (Component item : ((JMenu) c).getMenuComponents()) walk(item, type, which, found);
        }
        else if (c instanceof Container)
        {
            for (Component child : ((Container) c).getComponents()) walk(child, type, which, found);
        }
    }

    /** These, in the order given. */
    @SafeVarargs
    public static <T> java.util.Set<T> setOf(T... members)
    {
        return new java.util.LinkedHashSet<>(java.util.Arrays.asList(members));
    }
}
