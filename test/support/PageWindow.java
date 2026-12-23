package support;

import java.awt.Frame;
import java.awt.Window;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.testng.Assert;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutPopupWindow;

/** A page of the diagram in a window of its own, as the Layout tab's buttons open it. */
public final class PageWindow
{
    private static final long PATIENCE_MS = 20000;

    private PageWindow()
    {
    }

    /**
     * Presses the Layout tab's Small button and waits for the page's own window.
     *
     * @param ui the main window
     * @return the window, showing
     */
    public static LayoutPopupWindow open(TrainControlUI ui) throws Exception
    {
        final Set<Window> before = new HashSet<>(Arrays.asList(Window.getWindows()));

        Components.press(MainWindow.part(ui, "smallButton"));

        return opened(before, "the Small button opened no window");
    }

    /**
     * Waits for a page window that was not open when `before` was taken.
     *
     * @return the window, showing; fails with `failure` when none opens
     */
    public static LayoutPopupWindow opened(Set<Window> before, String failure) throws Exception
    {
        final LayoutPopupWindow[] opened = new LayoutPopupWindow[1];

        Assert.assertTrue(Components.waitFor(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window instanceof LayoutPopupWindow && window.isShowing() && !before.contains(window))
                {
                    opened[0] = (LayoutPopupWindow) window;

                    return true;
                }
            }

            return false;
        }, PATIENCE_MS), failure);

        Components.settle();

        return opened[0];
    }

    /** Closes a page's window as its close box does, and lets it go. */
    public static void close(final LayoutPopupWindow page) throws Exception
    {
        if (page == null) return;

        Components.onTheEventThread(() ->
        {
            page.setVisible(false);
            page.dispose();

            return null;
        });
    }

    /** Takes the window to the taskbar, or back out of it, and waits until it has gone there. */
    public static void minimize(final Frame window, final boolean minimized) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            window.setExtendedState(minimized ? window.getExtendedState() | Frame.ICONIFIED
                : window.getExtendedState() & ~Frame.ICONIFIED);

            return null;
        });

        Assert.assertTrue(Components.waitFor(() -> ((window.getExtendedState() & Frame.ICONIFIED) != 0) == minimized,
            PATIENCE_MS), "precondition: the window did not go where it was told");

        Components.settle();
    }
}
