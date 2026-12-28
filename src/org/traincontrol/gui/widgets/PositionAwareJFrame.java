package org.traincontrol.gui.widgets;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.prefs.Preferences;
import javax.swing.JFrame;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;

/**
 * Frame that remembers where it was located using Preferences
 */
public class PositionAwareJFrame extends JFrame
{
    // The application's look and feel, before this class can be instantiated.  A static block, not the constructor's
    // first line: `JFrame`'s constructor creates the ROOT PANE from whatever look and feel is installed at that
    // instant, so a cold-built window (a test's) came out with a `MetalRootPaneUI` and an operating-system title bar
    // instead of FlatLaf's.  Early enough for a SUBCLASS too, as initializing one initializes this class first
    // (`TrainControlUI` and `LayoutEditor` have none of their own).  Headless-guarded because a static initializer that
    // throws leaves the class unusable.
    static
    {
        if (!java.awt.GraphicsEnvironment.isHeadless()) ApplicationLook.installLookAndFeel();
    }

    public static final String REMEMBER_WINDOW_LOCATION = Preference.REMEMBER_WINDOW_LOCATIONS.key;
    public static boolean remembersWindowLocations() { return Preference.REMEMBER_WINDOW_LOCATIONS.flag(); }

    // Preferences store - can be changed
    private final Preferences prefs = Preference.node();
    
    // The key saved positions are kept under, and the index that tells windows of one class apart
    private final String thisWindowName;
    private String thisWindowIndex = "";
        
    // Have we loaded the window?
    private boolean loaded = false;

    /** A remembered state that maximizes the window, held until the window is on screen (OB-328), or -1 for none. */
    private int maximisedOnceShown = -1;
    
    public PositionAwareJFrame()
    {
        this(null);
    }

    /** Positions are saved under windowName, or the simple class name when null: a renamed window passes its old one. */
    protected PositionAwareJFrame(String windowName)
    {
        this.thisWindowName = windowName != null ? windowName : getClass().getSimpleName();

        // Load the saved position, size, and state
        // Call this manually because we don't know when the window is ready
        // loadWindowBounds();

        // Add a listener to save the position, size, and state when the window is moved, resized, or state changes
        this.addComponentListener(new ComponentAdapter()
        {
            private final javax.swing.Timer rested = new javax.swing.Timer(500, moved -> moveHasRested());

            @Override
            public void componentMoved(ComponentEvent e)
            {
                saveWindowBounds();
                rested.setRepeats(false);
                rested.restart();
            }

            @Override
            public void componentResized(ComponentEvent e)
            {
                saveWindowBounds();
            }
        });
        
        // Add a listener to save the position, size, and state when the window is closed
        this.addWindowListener(new WindowAdapter()
        {
            @Override
            public void windowClosing(WindowEvent e)
            {
                saveWindowBounds();
            }
        });  

        this.addWindowStateListener(e -> saveWindowBounds());
    }

    /** Half a second after the window's last move.  Java 9 and later can leave a white row where a part of it comes back
     * from beyond the screen's edge (OB-853). */
    protected void moveHasRested()
    {
        repaint();
    }

    /**
     * Called automatically when the window is adjusted by the user,
     * but should be called manually if the window is programmatically changed
     */
    protected void saveWindowBounds()
    {
        try
        {
            String windowName = this.getWindowName();
            if (remembersWindowLocations())
            {
                if (isVisible())
                {
                    prefs.putInt(windowName + "_x", this.getX());
                    prefs.putInt(windowName + "_y", this.getY());
                    prefs.putInt(windowName + "_width", this.getWidth());
                    prefs.putInt(windowName + "_height", this.getHeight());
                    prefs.putInt(windowName + "_state", this.getExtendedState() & ~java.awt.Frame.ICONIFIED);
                }
            }
        }
        catch (Exception e)
        {
            System.out.println(
                I18n.t("ui.errorSavingWindowState")
            );
            e.printStackTrace();
        }
    }

    /**
     * Call this just before the window is shown
     */
    protected void loadWindowBounds()
    {
        try
        {
            this.loaded = true;
            
            if (!remembersWindowLocations()) return;

            String windowName = this.getWindowName();
            if (prefs.get(windowName + "_x", null) != null && prefs.get(windowName + "_y", null) != null)
            {
                int x = prefs.getInt(windowName + "_x", this.getX());
                int y = prefs.getInt(windowName + "_y", this.getY());

                // Get the bounds of all screens
                GraphicsDevice[] screens = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
                boolean isInBounds = false;
                int tolerance = 10; // Tolerance for edge snapping

                for (GraphicsDevice screen : screens)
                {
                    Rectangle screenBounds = screen.getDefaultConfiguration().getBounds();
                    if (x >= screenBounds.x - tolerance && x <= screenBounds.x + screenBounds.width + tolerance &&
                        y >= screenBounds.y - tolerance && y <= screenBounds.y + screenBounds.height + tolerance)
                    {
                        isInBounds = true;
                        break;
                    }
                }

                // Check if the window is within the bounds of any screen
                if (isInBounds)
                {
                    this.setLocation(x, y);

                    // Only restore size and state if window is resiazable
                    if (this.isResizable() &&
                            prefs.get(windowName + "_width", null) != null &&
                            prefs.get(windowName + "_height", null) != null &&
                            prefs.get(windowName + "_state", null) != null
                    )
                    {
                        int width = prefs.getInt(windowName + "_width", this.getWidth());
                        int height = prefs.getInt(windowName + "_height", this.getHeight());
                        int state = prefs.getInt(windowName + "_state", this.getExtendedState()) & ~java.awt.Frame.ICONIFIED;
                        this.setSize(width, height);

                        // Maximized once it is on screen, not before (OB-328): the diagram's windows and the editor are
                        // built anew at each click, and one maximized before it was first shown came up behind every
                        // other window; shown at its remembered size first, it comes up in front and is maximized there
                        // (`setVisible`).
                        if ((state & java.awt.Frame.MAXIMIZED_BOTH) != 0 && !isShowing())
                        {
                            this.maximisedOnceShown = state;
                            this.setExtendedState(state & ~java.awt.Frame.MAXIMIZED_BOTH);
                        }
                        else
                        {
                            this.setExtendedState(state);
                        }
                    }
                    if (ApplicationLook.windowsEnlarges()) keepOnTheScreen();
                }
            }
        }
        catch (Exception e)
        {
            System.out.println(
                I18n.t("ui.errorSavingWindowState")
            );
            e.printStackTrace();
        }
    }
    
    /** Whole on its screen, which holds fewer pixels once Windows enlarges the program (OB-793). */
    protected void keepOnTheScreen()
    {
        Rectangle screen = usableScreen();
        if (isResizable()) setSize(Math.min(getWidth(), screen.width), Math.min(getHeight(), screen.height));
        setLocation(Math.max(screen.x, Math.min(getX(), screen.x + screen.width - getWidth())),
            Math.max(screen.y, Math.min(getY(), screen.y + screen.height - getHeight())));
    }

    /**
     * Shows or hides the window - and, shown, maximizes it where it was remembered maximized, and brings it forward
     * (OB-328).
     */
    @Override
    public void setVisible(boolean visible)
    {
        super.setVisible(visible);

        if (visible && maximisedOnceShown >= 0)
        {
            int state = maximisedOnceShown;

            maximisedOnceShown = -1;

            setExtendedState(state);

            toFront();
        }
    }

    /**
     * Sets a custom index for this window, in case there are multiple of one class
     */
    public void setWindowIndex(String thisWindowIndex)
    {
        this.thisWindowIndex = thisWindowIndex;
    }

    /**
     * The area a window can actually occupy on the screen it is on - the screen minus its taskbar.  The screen is the
     * one its bounds overlap most, or the default screen for none: before it is shown, Java 8's graphics configuration
     * is still the screen it was built on, wherever its remembered bounds put it.
     *
     * @return the usable bounds
     */
    protected Rectangle usableScreen()
    {
        Rectangle bounds = null;
        java.awt.Insets insets = null;
        long most = 0;

        for (java.util.Map.Entry<Rectangle, java.awt.Insets> screen : screens().entrySet())
        {
            Rectangle common = screen.getKey().intersection(getBounds());
            long overlap = common.isEmpty() ? 0 : (long) common.width * common.height;

            if (bounds == null || overlap > most)
            {
                bounds = screen.getKey();
                insets = screen.getValue();
                most = overlap;
            }
        }

        return new Rectangle(
            bounds.x + insets.left,
            bounds.y + insets.top,
            bounds.width - insets.left - insets.right,
            bounds.height - insets.top - insets.bottom);
    }

    /** Each screen's bounds and taskbar insets, the default screen first. */
    protected java.util.Map<Rectangle, java.awt.Insets> screens()
    {
        GraphicsEnvironment env = GraphicsEnvironment.getLocalGraphicsEnvironment();
        java.util.Map<Rectangle, java.awt.Insets> screens = new java.util.LinkedHashMap<>();
        java.util.List<GraphicsDevice> devices = new java.util.ArrayList<>();

        devices.add(env.getDefaultScreenDevice());
        devices.addAll(java.util.Arrays.asList(env.getScreenDevices()));

        for (GraphicsDevice device : devices)
        {
            java.awt.GraphicsConfiguration gc = device.getDefaultConfiguration();

            screens.putIfAbsent(gc.getBounds(), java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc));
        }

        return screens;
    }

    /** Whether the window is maximized, or remembered so and maximized once shown (OB-328). */
    protected boolean isMaximized()
    {
        return maximisedOnceShown >= 0 || (getExtendedState() & java.awt.Frame.MAXIMIZED_BOTH) != 0;
    }

    /**
     * Checks if the loadWindowBounds method has previously been called
     */
    protected boolean isLoaded()
    {
        return this.loaded;
    }
    
    /**
     * Gets the fully qualified window name, including the index if set
     */
    private String getWindowName()
    {
        return this.thisWindowName + "_" + this.thisWindowIndex;
    }
}
