package org.traincontrol.gui.util;

import java.awt.Component;
import java.awt.Frame;
import javax.swing.JPanel;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `Dialogs.owner` on its own (OB-452): which component a dialog opens over, on components that only say they show, so
 * no window or dialog appears.  Its integration tests are in `ui.testAPageWindowsSquaresAskOverIt`: the power and
 * protection questions, which `LayoutLabel` asks through `Dialogs.option`, and `Dialogs.yesNo` on screen.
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
