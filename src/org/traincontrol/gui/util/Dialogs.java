package org.traincontrol.gui.util;

import java.awt.Component;
import java.awt.Frame;
import java.awt.Window;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.traincontrol.util.I18n;

/**
 * The one door for message dialogs (OB-452); a new shape joins the dialog scans named at
 * testEditorSurfaceRules.testNewMessageDialogsGoThroughTheHelper.
 */
public final class Dialogs
{
    /** In the program's language, as Swing's own are not. */
    public static final Object[] YES_NO_OPTS = {I18n.t("ui.yes"), I18n.t("ui.no")};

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

    /** A Yes/No question over `over`: Escape and the close box are No, as is Enter unless it `startsOnYes`. */
    public static boolean yesNo(Component over, Object message, String title, int messageType, boolean startsOnYes)
    {
        return JOptionPane.showOptionDialog(over, message, title, JOptionPane.YES_NO_OPTION, messageType, null,
            YES_NO_OPTS, YES_NO_OPTS[startsOnYes ? 0 : 1]) == JOptionPane.YES_OPTION;
    }
}
