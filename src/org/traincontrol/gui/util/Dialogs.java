package org.traincontrol.gui.util;

import java.awt.Component;
import java.awt.Frame;
import java.awt.Window;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * The one door for message dialogs (OB-452); a new shape joins the dialog scans named at
 * testEditorSurfaceRules.testNewMessageDialogsGoThroughTheHelper.
 */
public final class Dialogs
{
    private Dialogs()
    {
    }

    /** Over `asked` while it shows in a window that is not minimized, else over `main` (OB-324). */
    public static Component owner(Component asked, Component main)
    {
        Window window = asked == null || asked instanceof Window ? (Window) asked
            : SwingUtilities.getWindowAncestor(asked);
        boolean minimized = window instanceof Frame && (((Frame) window).getExtendedState() & Frame.ICONIFIED) != 0;
        return asked != null && asked.isShowing() && !minimized ? asked : main;
    }

    /** `JOptionPane.showOptionDialog` over {@link #owner}. */
    public static int option(Component asked, Component main, Object message, String title, int optionType,
        int messageType, Object[] options, Object initial)
    {
        return JOptionPane.showOptionDialog(owner(asked, main), message, title, optionType, messageType, null, options,
            initial);
    }
}
