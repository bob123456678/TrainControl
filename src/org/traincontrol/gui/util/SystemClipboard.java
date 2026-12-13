package org.traincontrol.gui.util;

import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;

/** The program's one door to the system clipboard, for the notices and the locomotive drag. */
public final class SystemClipboard
{
    /** Where copies go: the system clipboard, or a test's own, which no other program can hold open. */
    private static volatile Clipboard clipboard;

    private SystemClipboard()
    {
    }

    /** Puts text on the clipboard as is; returns null, or why a busy or missing one took none. */
    public static RuntimeException copyToClipboard(String text)
    {
        try
        {
            StringSelection selection = new StringSelection(text);

            if (clipboard == null) clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();

            clipboard.setContents(selection, selection);

            return null;
        }
        catch (IllegalStateException | java.awt.HeadlessException | SecurityException e)
        {
            return e;
        }
    }
}
