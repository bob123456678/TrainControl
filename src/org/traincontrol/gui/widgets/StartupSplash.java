package org.traincontrol.gui.widgets;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/**
 * Says the application is starting, during the part of start-up that has nothing to show yet (FR-041).  Not a window of
 * its own (OB-170): a second start-up window spends the one chance a process gets to put a window in the foreground.
 * This is only the notice for `TrainControlUI.showConnecting` to put on the one window; nothing in this class opens
 * anything.
 */
public final class StartupSplash
{
    private StartupSplash()
    {
    }

    /**
     * The notice - a spinner and a line of words - for the window that is going to wear it.
     *
     * Centered in whatever it is given, which is a whole window.
     *
     * @param message what is happening, in words - a spinner alone says only "wait"
     * @return the panel, ready to be made somebody's content
     */
    public static JPanel panel(String message)
    {
        JPanel content = new JPanel(new BorderLayout(0, 8));

        content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(18, 28, 18, 28));

        LoadingSpinner spinner = new LoadingSpinner();
        spinner.setPreferredSize(new java.awt.Dimension(64, 64));

        JLabel says = new JLabel(message, SwingConstants.CENTER);
        says.setFont(new Font("Segoe UI", Font.PLAIN, 14));

        JPanel middle = new JPanel(new BorderLayout(0, 8));
        middle.setBackground(Color.WHITE);
        middle.add(spinner, BorderLayout.CENTER);
        middle.add(says, BorderLayout.SOUTH);

        JPanel centred = new JPanel(new java.awt.GridBagLayout());
        centred.setBackground(Color.WHITE);
        centred.add(middle);

        content.add(centred, BorderLayout.CENTER);

        return content;
    }

    /** Puts BusyDialog's Cancel under a notice `panel` made, running `cancel` (FR-265). */
    public static void offerCancel(java.awt.Container notice, java.util.function.BooleanSupplier cancel,
        java.util.function.BooleanSupplier offered)
    {
        java.awt.GridBagConstraints below = new java.awt.GridBagConstraints();
        below.gridy = 1;
        below.insets = new java.awt.Insets(8, 0, 0, 0);
        ((java.awt.Container) notice.getComponent(0)).add(BusyDialog.cancelRow(cancel, offered), below);
        notice.revalidate();
    }
}
