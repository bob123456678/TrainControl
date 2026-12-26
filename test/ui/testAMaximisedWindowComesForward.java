package ui;

import java.util.prefs.Preferences;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.gui.widgets.PositionAwareJFrame;
import org.traincontrol.gui.TrainControlUI;

/**
 * A window remembered maximized is maximized once it is on screen, not before (OB-328; MT-705).  The diagram's own
 * windows and the editor take their remembered place, size and state from `PositionAwareJFrame` - here one of its own,
 * given a remembered maximized state.
 */
public class testAMaximisedWindowComesForward
{
    /** A window that remembers where it was, as every diagram window does. */
    public static final class Remembering extends PositionAwareJFrame
    {
        /** Takes the remembered place, size and state, as a diagram window does before it is shown. */
        public void takeTheRememberedBounds()
        {
            loadWindowBounds();
        }

        /** Remembers the window's bounds, as moving it does. */
        public void saveBounds()
        {
            saveWindowBounds();
        }
    }

    private static final String INDEX = "OB-328";

    /**
     * Remembered maximized, the window is not maximized before it is shown - which Windows answered by putting it up
     * behind every other window - and is maximized once it is on screen.
     *
     * MUTATION: maximize it as its remembered state is read, before it is shown, and this fails.
     */
    @Test
    public void testARememberedMaximisedStateWaitsForTheWindowToBeShown() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("a window needs a display");

        final Preferences prefs = TrainControlUI.getPrefs();

        final String name = Remembering.class.getSimpleName() + "_" + INDEX;

        final boolean rememberWas = prefs.getBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, false);

        final Remembering[] frame = new Remembering[1];
        final int[] beforeShown = {-1};
        final int[] once = {-1};

        try
        {
            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, true);
            prefs.putInt(name + "_x", 60);
            prefs.putInt(name + "_y", 60);
            prefs.putInt(name + "_width", 420);
            prefs.putInt(name + "_height", 300);
            prefs.putInt(name + "_state", java.awt.Frame.MAXIMIZED_BOTH);

            SwingUtilities.invokeAndWait(() ->
            {
                frame[0] = new Remembering();
                frame[0].setWindowIndex(INDEX);
                frame[0].setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
                frame[0].takeTheRememberedBounds();

                beforeShown[0] = frame[0].getExtendedState();

                frame[0].setVisible(true);
            });

            for (long end = System.currentTimeMillis() + 5000; System.currentTimeMillis() < end; )
            {
                SwingUtilities.invokeAndWait(() -> once[0] = frame[0].getExtendedState());

                if ((once[0] & java.awt.Frame.MAXIMIZED_BOTH) == java.awt.Frame.MAXIMIZED_BOTH) break;

                Thread.sleep(50);
            }

            assertTrue((beforeShown[0] & java.awt.Frame.MAXIMIZED_BOTH) == 0, "a window remembered maximised was"
                + " maximised before it was shown, which Windows answers by putting it up behind every other window"
                + " (OB-328)");

            assertTrue((once[0] & java.awt.Frame.MAXIMIZED_BOTH) == java.awt.Frame.MAXIMIZED_BOTH, "a window remembered"
                + " maximised is not maximised once it is on screen: its state is " + once[0]);
        }
        finally
        {
            if (frame[0] != null) SwingUtilities.invokeAndWait(() -> frame[0].dispose());

            for (String key : new String[] {"_x", "_y", "_width", "_height", "_state"}) prefs.remove(name + key);

            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);
        }
    }

    /**
     * Remembering window places is on where it was never set, a stored untick is honored, and a window placed at a spot
     * comes back there with the preference unset (FR-252).
     *
     * MUTATION: read the preference with default false in `PositionAwareJFrame.remembersWindowLocations`, and this fails.
     */
    @Test
    public void testRememberingWindowPlacesIsOnUnlessUnticked() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("a window needs a display");

        final Preferences prefs = TrainControlUI.getPrefs();
        final String was = prefs.get(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, null);
        final String name = Remembering.class.getSimpleName() + "_FR-252";
        final Remembering[] frame = new Remembering[2];
        final java.awt.Point[] back = new java.awt.Point[1];

        try
        {
            prefs.remove(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION);
            assertTrue(PositionAwareJFrame.remembersWindowLocations(), "never set: the switch reads off");

            SwingUtilities.invokeAndWait(() ->
            {
                frame[0] = new Remembering();
                frame[0].setWindowIndex("FR-252");
                frame[0].setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
                frame[0].setBounds(137, 91, 400, 300);
                frame[0].setVisible(true);
                frame[0].saveBounds();
                frame[0].dispose();

                frame[1] = new Remembering();
                frame[1].setWindowIndex("FR-252");
                frame[1].takeTheRememberedBounds();
                back[0] = frame[1].getLocation();
            });

            org.testng.Assert.assertEquals(back[0], new java.awt.Point(137, 91), "a window placed at a spot does not"
                + " come back there with the preference unset");

            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, false);
            assertTrue(!PositionAwareJFrame.remembersWindowLocations(), "a stored untick is not honored");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> { for (Remembering f : frame) if (f != null) f.dispose(); });

            for (String key : new String[] {"_x", "_y", "_width", "_height", "_state"}) prefs.remove(name + key);

            if (was == null) prefs.remove(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION);
            else prefs.put(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, was);
        }
    }

    /**
     * A window saved before Windows enlarged the program, when the screen held more pixels, opens whole on the screen;
     * where Windows does not enlarge, it opens as it was saved (OB-793).
     *
     * MUTATION: remove the `keepOnTheScreen` call from `PositionAwareJFrame.loadWindowBounds`, and this fails.
     */
    @Test
    public void testAPlaceFromBeforeTheEnlargingIsKeptOnTheScreen() throws Exception
    {
        support.Display.needed("a window needs a display");

        java.util.Properties was = (java.util.Properties) System.getProperties().clone();
        Preferences prefs = TrainControlUI.getPrefs();
        String name = Remembering.class.getSimpleName() + "_OB-793";
        java.awt.Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int[] saved = {screen.x + screen.width - 90, screen.y + screen.height - 70, 500, screen.height + 200};
        String[] keys = {"_x", "_y", "_width", "_height", "_state"};
        boolean rememberWas = PositionAwareJFrame.remembersWindowLocations();

        try
        {
            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, true);
            for (int i = 0; i < saved.length; i++) prefs.putInt(name + keys[i], saved[i]);
            prefs.putInt(name + "_state", 0);

            System.clearProperty("sun.java2d.dpiaware");
            assertEquals(opened(name), new java.awt.Rectangle(saved[0], saved[1], saved[2], saved[3]));

            System.setProperty("sun.java2d.dpiaware", "false");
            assertEquals(opened(name), new java.awt.Rectangle(screen.x + screen.width - 500, screen.y, 500, screen.height),
                "the window is not whole on the screen");
        }
        finally
        {
            System.setProperties(was);

            for (String key : keys) prefs.remove(name + key);

            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);
        }
    }

    /** Where a window remembered under this name opens. */
    private static java.awt.Rectangle opened(String name)
    {
        return support.Components.onTheEventThread(() ->
        {
            Remembering window = new Remembering();
            window.setWindowIndex(name.substring(name.indexOf('_') + 1));
            window.takeTheRememberedBounds();
            java.awt.Rectangle at = window.getBounds();
            window.dispose();
            return at;
        });
    }

    /**
     * A window saved minimized comes back not minimized, one saved maximized still comes back maximized, and a stored
     * state already holding the minimized bit is ignored (OB-513).
     *
     * MUTATION: store or restore the state with the minimized bit in `PositionAwareJFrame`, and this fails.
     */
    @Test
    public void testAMinimisedWindowIsNeverRemembered() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("a window needs a display");

        final Preferences prefs = TrainControlUI.getPrefs();
        final String key = Remembering.class.getSimpleName() + "_OB-513_state";
        final boolean rememberWas = prefs.getBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, false);
        final int[] seen = new int[3];
        prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, true);

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                Remembering f = new Remembering();
                f.setWindowIndex("OB-513");
                f.setBounds(80, 80, 400, 300);
                f.setVisible(true);
                f.setExtendedState(java.awt.Frame.ICONIFIED);
                f.saveBounds();
                seen[0] = prefs.getInt(key, -1);
                f.setExtendedState(java.awt.Frame.MAXIMIZED_BOTH);
                f.saveBounds();
                seen[1] = prefs.getInt(key, -1);
                f.dispose();

                prefs.putInt(key, java.awt.Frame.ICONIFIED);
                f = new Remembering();
                f.setWindowIndex("OB-513");
                f.takeTheRememberedBounds();
                seen[2] = f.getExtendedState();
            });

            assertTrue((seen[0] & java.awt.Frame.ICONIFIED) == 0, "a minimized window was saved minimized: " + seen[0]);
            assertTrue(seen[1] == java.awt.Frame.MAXIMIZED_BOTH, "a maximized window was not saved maximized: " + seen[1]);
            assertTrue((seen[2] & java.awt.Frame.ICONIFIED) == 0, "a stored minimized state was restored: " + seen[2]);
        }
        finally
        {
            for (String k : new String[] {"_x", "_y", "_width", "_height", "_state"}) prefs.remove(key.replace("_state", k));

            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);
        }
    }
}
