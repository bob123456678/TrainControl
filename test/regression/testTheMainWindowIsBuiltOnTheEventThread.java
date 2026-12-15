package regression;

import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JComponent;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import support.Display;
import support.Reflect;

/**
 * OB-444: start-up built the main window on its own thread, but the window is realized part way through its build
 * (the generated form packs it), so a window event's layout on the event thread could meet a half-mounted GroupLayout
 * and throw in `getBaseline`.  Start-up's own build step is called from a plain thread, as `init` calls it.
 *
 * @author Adam
 */
public class testTheMainWindowIsBuiltOnTheEventThread
{
    /**
     * While start-up builds the window, the event thread lays out every realized window over and over (what a resize
     * event does), and a watcher records each change to a realized component made from another thread.  Neither may
     * find anything.
     *
     * MUTATION: make `Startup.buildWindow` return `new TrainControlUI()` on the calling thread and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testNothingInTheWindowIsChangedOffTheEventThreadWhileItIsBuilt() throws Exception
    {
        Display.needed("the main window is built");

        support.LayoutSandbox sandbox = null;

        final List<String> offTheEventThread = Collections.synchronizedList(new ArrayList<>());
        final List<Throwable> thrownByALayout = Collections.synchronizedList(new ArrayList<>());
        final AtomicBoolean building = new AtomicBoolean(true);

        RepaintManager was = RepaintManager.currentManager((JComponent) null);
        TrainControlUI ui = null;

        try
        {
            sandbox = support.LayoutSandbox.open();

            RepaintManager watcher = new RepaintManager()
            {
                @Override
                public void addDirtyRegion(JComponent c, int x, int y, int w, int h)
                {
                    note(c);
                    super.addDirtyRegion(c, x, y, w, h);
                }

                @Override
                public void addInvalidComponent(JComponent c)
                {
                    note(c);
                    super.addInvalidComponent(c);
                }

                private void note(JComponent c)
                {
                    if (!SwingUtilities.isEventDispatchThread() && c.isDisplayable() && offTheEventThread.size() < 5)
                    {
                        offTheEventThread.add(c.getClass().getName() + " on " + Thread.currentThread().getName());
                    }
                }
            };

            SwingUtilities.invokeAndWait(() -> RepaintManager.setCurrentManager(watcher));

            // Reposts itself until the build returns, so it runs between any two steps a build off this thread takes.
            Runnable layOutEveryWindow = new Runnable()
            {
                @Override
                public void run()
                {
                    for (java.awt.Window w : java.awt.Window.getWindows())
                    {
                        if (!w.isDisplayable()) continue;

                        try
                        {
                            invalidateAll(w);
                            w.validate();
                        }
                        catch (Throwable t)
                        {
                            if (thrownByALayout.size() < 5) thrownByALayout.add(t);
                        }
                    }

                    if (building.get()) SwingUtilities.invokeLater(this);
                }
            };

            SwingUtilities.invokeLater(layOutEveryWindow);

            try
            {
                ui = (TrainControlUI) new org.traincontrol.gui.Startup().buildWindow();
            }
            finally
            {
                building.set(false);
            }

            assertNotNull(ui, "start-up built no window, so nothing below was watched");

            // Drained, so a layout still queued from the build is counted.
            SwingUtilities.invokeAndWait(() -> { });

            assertTrue(thrownByALayout.isEmpty(), "the event thread's layout threw while start-up built the main"
                + " window (OB-444's NullPointerException in GroupLayout): " + describe(thrownByALayout));

            assertTrue(offTheEventThread.isEmpty(), "start-up changed components of the realized main window off the"
                + " event thread, which a window event's layout races (OB-444): " + offTheEventThread);
        }
        finally
        {
            final TrainControlUI closing = ui;

            SwingUtilities.invokeAndWait(() ->
            {
                RepaintManager.setCurrentManager(was);

                if (closing != null) closing.dispose();
            });

            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * A test wires its window through `support.SandboxedWindow.wire`, which calls `setViewListener` on the event
     * thread, as the application does: off it the call holds the AWT tree lock while the event thread's resize holds a
     * selector's monitor, and the start-up hangs (a 3600 s hang in a battery).  No other test code calls it, and each
     * call in test/support sits inside `onTheEventThread` or `invokeAndWait`.
     *
     * MUTATION: call `setViewListener` in any test class, or in `SandboxedWindow.wire` on the caller's own thread, and
     * this fails.
     */
    @Test
    public void testOnlySharedHelpersCallSetViewListenerAndOnTheEventThread() throws Exception
    {
        List<java.nio.file.Path> sources;

        try (java.util.stream.Stream<java.nio.file.Path> all = java.nio.file.Files.walk(java.nio.file.Paths.get("test")))
        {
            sources = all.filter(p -> p.toString().endsWith(".java")).collect(java.util.stream.Collectors.toList());
        }

        List<String> bare = new ArrayList<>();
        List<String> off = new ArrayList<>();
        int calls = 0;

        for (java.nio.file.Path source : sources)
        {
            boolean shared = source.startsWith(java.nio.file.Paths.get("test", "support"));
            List<String> lines = java.nio.file.Files.readAllLines(source, java.nio.charset.StandardCharsets.UTF_8);

            for (int i = 0; i < lines.size(); i++)
            {
                if (!CALL.matcher(lines.get(i)).find()) continue;

                if (!shared) bare.add(source.getFileName() + ":" + (i + 1));
                else if (!isOnTheEventThread(lines, i)) off.add(source.getFileName() + ":" + (i + 1));

                if (shared) calls++;
            }
        }

        assertTrue(calls > 0, "no helper calls setViewListener, so nothing was checked");
        assertTrue(off.isEmpty(), "a shared helper calls setViewListener off the event thread: " + off);
        assertTrue(bare.isEmpty(), "a test calls setViewListener itself, and off the event thread that can hang; call"
            + " support.SandboxedWindow.wire(ui, model) instead: " + bare);
    }

    /** A call to it, or a reference to it. */
    private static final java.util.regex.Pattern CALL = java.util.regex.Pattern.compile("(\\.|::)\\s*setViewListener\\b");

    /** Whether the line, or what opens its block, hands it to the event thread. */
    private static boolean isOnTheEventThread(List<String> lines, int at)
    {
        String opener = "";

        // The nearest line above that is less indented opens the block (past a lone brace, the call before it).
        for (int j = at - 1; j >= 0; j--)
        {
            if (lines.get(j).trim().isEmpty() || indentOf(lines.get(j)) >= indentOf(lines.get(at))) continue;

            opener = lines.get(j).trim().equals("{") && j > 0 ? lines.get(j - 1) : lines.get(j);

            break;
        }

        String posted = opener + lines.get(at);

        return posted.contains("onTheEventThread(") || posted.contains("invokeAndWait(");
    }

    private static int indentOf(String line)
    {
        int n = 0;

        while (n < line.length() && line.charAt(n) == ' ') n++;

        return n;
    }

    private static void invalidateAll(java.awt.Container c)
    {
        synchronized (c.getTreeLock())
        {
            c.invalidate();

            for (java.awt.Component child : c.getComponents())
            {
                if (child instanceof java.awt.Container) invalidateAll((java.awt.Container) child);
                else child.invalidate();
            }
        }
    }

    private static String describe(List<Throwable> thrown)
    {
        StringBuilder said = new StringBuilder();

        synchronized (thrown)
        {
            for (Throwable t : thrown)
            {
                said.append(t).append(" at ").append(t.getStackTrace().length > 0 ? t.getStackTrace()[0] : "?")
                    .append("; ");
            }
        }

        return said.toString();
    }
}
