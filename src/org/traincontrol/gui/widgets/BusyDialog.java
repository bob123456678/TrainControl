package org.traincontrol.gui.widgets;

import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Font;
import java.awt.Window;
import java.util.function.BooleanSupplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * Says that something slow is happening, and gets out of the way when it stops.  Loading or initializing a layout does
 * its work on a background thread, so a closed file chooser followed by nothing reads as the command having been
 * ignored.  Modal on purpose: the work replaces the locomotive, route and layout databases wholesale.  The slow half
 * runs on the worker and the half that touches Swing runs in whenDone on the event thread.  Work that can be given up
 * while it waits for an answer gets a Cancel, which Escape and the window's own close press too (FR-265).
 */
public final class BusyDialog extends JDialog
{
    // The application's look and feel, before this class can be instantiated.  A static block rather than the first
    // line of the constructor: `JDialog`'s own constructor creates the root pane before any constructor body here, and
    // its UI comes from the look and feel installed at that instant.  Built cold, as a test does, the window got a
    // `MetalRootPaneUI` and an operating-system title bar (166x77) where the running program gets FlatLaf's own
    // (166x49).  Headless-guarded because a static initializer that throws leaves the class unusable for the rest of
    // the process.
    static
    {
        if (!java.awt.GraphicsEnvironment.isHeadless()) ApplicationLook.installLookAndFeel();
    }

    private final JLabel says;

    private BusyDialog(Window parent, String message, BooleanSupplier cancel, BooleanSupplier offered, String tip)
    {
        super(parent, Dialog.ModalityType.APPLICATION_MODAL);

        // The window icon (OB-124).
        ApplicationLook.applyWindowIcon(this);

        setUndecorated(true);
        setResizable(false);

        // With no window of ours behind it (start-up), another program's window would hide it for good (OB-480).
        if (parent == null) setAlwaysOnTop(true);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(java.awt.Color.GRAY),
            BorderFactory.createEmptyBorder(18, 28, 18, 28)));

        LoadingSpinner spinner = new LoadingSpinner();
        spinner.setPreferredSize(new java.awt.Dimension(64, 64));

        says = new JLabel(message, SwingConstants.CENTER);
        says.setFont(new Font("Segoe UI", Font.PLAIN, 14));

        content.add(spinner, BorderLayout.CENTER);
        if (cancel == null) content.add(says, BorderLayout.SOUTH);
        else
        {
            JPanel bottom = new JPanel(new BorderLayout(0, 8));
            bottom.add(says, BorderLayout.NORTH);
            bottom.add(cancelRow(cancel, offered, this, tip), BorderLayout.SOUTH);
            content.add(bottom, BorderLayout.SOUTH);
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        }

        setContentPane(content);
        pack();
        setLocationRelativeTo(parent);
    }

    /**
     * The red X Cancel, centered, with its tooltip `tip`, which Escape presses while its window has the focus, enabled
     * while `offered`, as does closing `closes` unless null; `cancel` gives the work up, and the work's own end takes
     * the window down.
     */
    public static JPanel cancelRow(BooleanSupplier cancel, BooleanSupplier offered, Window closes, String tip)
    {
        if (closes != null) closes.addWindowListener(new java.awt.event.WindowAdapter()
        {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e)
            {
                cancel.getAsBoolean();
            }
        });
        JButton stop = UiStyle.button(new JButton(I18n.t("ui.cancel"), RowIcons.cross(16)));
        stop.setToolTipText(tip);
        stop.addActionListener(e -> cancel.getAsBoolean());
        stop.setEnabled(offered.getAsBoolean());
        // Asked again until the row's window goes, however soon, as the answer only changes off the event thread
        javax.swing.Timer asks = new javax.swing.Timer(100, e -> stop.setEnabled(offered.getAsBoolean()));
        stop.addHierarchyListener(e ->
        {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED) != 0 && !stop.isDisplayable())
                asks.stop();
        });
        asks.start();
        JPanel row = new JPanel();
        row.setOpaque(false);
        row.add(stop);
        row.registerKeyboardAction(e -> cancel.getAsBoolean(), KeyStroke.getKeyStroke("ESCAPE"),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        return row;
    }

    /**
     * Puts the spinner up now, and hands back the thing that takes it down (OB-140), for a caller already on a
     * background thread doing the slow thing itself, where `run` would return before the value arrived.  Safe to close
     * from any thread, and before the dialog has appeared.
     */
    public static Closer showUntilClosed(Window parent, String message)
    {
        return showUntilClosed(parent, message, null, null, null);
    }
    /** The same with a Cancel that runs `cancel` while `offered`, its tooltip `tip`, unless they are null. */
    public static Closer showUntilClosed(Window parent, String message, BooleanSupplier cancel,
        BooleanSupplier offered, String tip)
    {
        Closer closer = new Closer(parent, message, cancel, offered, tip);

        // Posted rather than run: showing a modal dialog blocks its thread in a nested event loop, and the caller has
        // work to do.
        SwingUtilities.invokeLater(closer::open);

        return closer;
    }

    /**
     * A spinner that is already on screen, and the way to take it down.
     */
    public static final class Closer
    {
        private final Window parent;
        private final BooleanSupplier cancel, offered;
        private final String tip;
        private String message;

        private BusyDialog dialog;
        private boolean closed;

        private Closer(Window parent, String message, BooleanSupplier cancel, BooleanSupplier offered, String tip)
        {
            this.parent = parent;
            this.message = message;
            this.cancel = cancel;
            this.offered = offered;
            this.tip = tip;
        }

        /**
         * Shows it, on the event thread, unless it has already been closed.
         */
        private void open()
        {
            synchronized (this)
            {
                // Closed before it ever opened, when the work finishes before this reaches the front of the queue:
                // showing it now would leave an undecorated modal dialog with nothing to dismiss it.
                if (closed) return;

                dialog = new BusyDialog(parent, message, cancel, offered, tip);
            }

            // Blocks here, in a nested event loop, until close() disposes it - the same arrangement
            // `run` uses, and the reason the spinner keeps animating.
            dialog.setVisible(true);
        }

        /** Changes what it says, as the work moves on (OB-480).  Callable from any thread, before it has appeared too. */
        public void say(String now)
        {
            SwingUtilities.invokeLater(() ->
            {
                synchronized (this)
                {
                    message = now;

                    if (dialog == null || closed) return;
                }

                dialog.says.setText(now);
                dialog.pack();
                dialog.setLocationRelativeTo(parent);
            });
        }

        /**
         * Takes it down.  Callable from any thread, and more than once.
         */
        public void close()
        {
            SwingUtilities.invokeLater(() ->
            {
                BusyDialog showing;

                synchronized (this)
                {
                    closed = true;
                    showing = dialog;
                }

                if (showing != null) showing.dispose();
            });
        }
    }

    /**
     * Runs slow work behind a spinner, then hands back to the event thread.  `message` says what is happening (a
     * spinner alone says only "wait"); `work` runs off the event thread, so it must not touch Swing; `whenDone` takes
     * the result on the event thread and may be null.
     */
    public static void run(Window parent, String message, Runnable work, Runnable whenDone)
    {
        run(parent, message, null, null, work, whenDone);
    }
    /** The same with a Cancel that runs `cancel` while `offered`, unless they are null. */
    public static void run(Window parent, String message, BooleanSupplier cancel, BooleanSupplier offered, Runnable work,
        Runnable whenDone)
    {
        run(true, parent, message, cancel, offered, work, whenDone);
    }
    /**
     * The same for work that replaces nothing: the windows stay in use, and the keyboard stays where it was, so the stop
     * keys keep working (OB-812); closing `parent`, which takes the sign with it, cancels too.  It returns at once.
     */
    public static void runBeside(Window parent, String message, BooleanSupplier cancel, BooleanSupplier offered,
        Runnable work, Runnable whenDone)
    {
        run(false, parent, message, cancel, offered, work, whenDone);
    }
    private static void run(boolean holdsTheWindows, Window parent, String message, BooleanSupplier cancel,
        BooleanSupplier offered, Runnable work, Runnable whenDone)
    {
        // Called from the event thread, always: the dispose below is posted with invokeLater and the show blocks until
        // it runs, so off the EDT the two race, and the dispose can run first, leaving an undecorated application-modal
        // window nothing can close and hanging the program.  Bounced rather than refused, so a caller on the wrong
        // thread still works.
        if (!SwingUtilities.isEventDispatchThread())
        {
            SwingUtilities.invokeLater(() -> run(holdsTheWindows, parent, message, cancel, offered, work, whenDone));
            return;
        }

        final BusyDialog dialog = new BusyDialog(parent, message, cancel, offered, I18n.t("ui.busyCancelTip"));

        if (!holdsTheWindows)
        {
            dialog.setModalityType(Dialog.ModalityType.MODELESS);
            dialog.setFocusableWindowState(false);
            dialog.addWindowListener(new java.awt.event.WindowAdapter()
            {
                @Override
                public void windowClosed(java.awt.event.WindowEvent e)
                {
                    cancel.getAsBoolean();
                }
            });
        }

        Thread worker = new Thread(() ->
        {
            try
            {
                work.run();
            }
            finally
            {
                // In a finally, or work that throws leaves a modal dialog on screen with no way to
                // dismiss it - the window has no close button, which is the point of it
                SwingUtilities.invokeLater(() ->
                {
                    dialog.dispose();

                    if (whenDone != null) whenDone.run();
                });
            }
        }, "BusyDialog worker");

        worker.setDaemon(true);
        worker.start();

        // A modal one blocks here until the worker disposes it.  Safe because the dialog is shown from the event
        // thread and Swing runs a nested event loop for a modal one, so the spinner still animates.
        dialog.setVisible(true);
    }
}
