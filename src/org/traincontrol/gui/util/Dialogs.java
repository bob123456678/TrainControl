package org.traincontrol.gui.util;

import java.awt.Component;
import java.awt.Frame;
import java.awt.Window;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.traincontrol.util.I18n;

/**
 * The one door for message dialogs (OB-452); a new shape joins the dialog scans named at
 * testEditorSurfaceRules.testNewMessageDialogsGoThroughTheHelper.
 */
public final class Dialogs
{
    /** In the program's language, unlike Swing's. */
    public static final String YES = I18n.t("ui.yes"), NO = I18n.t("ui.no");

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
            new Object[] {YES, NO}, startsOnYes ? YES : NO) == JOptionPane.YES_OPTION;
    }

    /**
     * What `question` answers on the event thread, asked in place there and waited for on any other thread.  Where it
     * throws, or the wait is interrupted (kept), `couldNotAsk` is told and the answer is `unasked`, the caller's safe one.
     */
    public static <T> T askAndWait(Supplier<T> question, Consumer<Exception> couldNotAsk, T unasked)
    {
        try
        {
            if (SwingUtilities.isEventDispatchThread()) return question.get();

            AtomicReference<T> answer = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> answer.set(question.get()));

            return answer.get();
        }
        catch (InterruptedException | InvocationTargetException | RuntimeException e)
        {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            couldNotAsk.accept(e);

            return unasked;
        }
    }
}
