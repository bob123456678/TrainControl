package support;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;

/**
 * A clipboard of the test's own in the program's one clipboard door (`AutonomyConfigurationsPanel.copyToClipboard`),
 * so no run writes the desktop's clipboard and no other program can hold it open.  Every `take` is undone by
 * `giveBack` in an alwaysRun teardown or a finally.
 */
public final class OwnClipboard
{
    private OwnClipboard()
    {
    }

    /** Puts a fresh, empty clipboard into the door and returns it. */
    public static Clipboard take() throws ReflectiveOperationException
    {
        return take(new Clipboard("the test's own"));
    }

    /** Puts `clipboard` (one that refuses, say) into the door and returns it. */
    public static Clipboard take(Clipboard clipboard) throws ReflectiveOperationException
    {
        Reflect.setStatic(AutonomyConfigurationsPanel.class, "clipboard", clipboard);

        return clipboard;
    }

    /** Gives the door back the desktop's clipboard, which it fetches again on its next copy. */
    public static void giveBack() throws ReflectiveOperationException
    {
        Reflect.setStatic(AutonomyConfigurationsPanel.class, "clipboard", null);
    }

    /** The text on `clipboard`, or null when it holds none. */
    public static String text(Clipboard clipboard) throws Exception
    {
        Transferable now = clipboard.getContents(null);

        return now == null ? null : (String) now.getTransferData(DataFlavor.stringFlavor);
    }
}
