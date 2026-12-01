package support;

import java.awt.Window;
import java.awt.event.WindowEvent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * The main window in debug over a simulated station, as the classes on the frozen railway open it, and its layout
 * editor closed as the user closes it.
 *
 * @author Adam
 */
public final class WindowRailway
{
    private WindowRailway()
    {
    }

    /**
     * A station in debug with its main window, the network off and the window's first events drained twice; the
     * caller asserts the window is there.
     */
    public static MarklinControlStation open() throws Exception
    {
        MarklinControlStation model = TestStation.simulatedWithWindowInDebug();
        model.setNetworkCommState(false);

        Components.drain(1);
        Components.drain(1);

        return model;
    }

    /**
     * Closes the editor as its window's close button does, answering Yes to leaving without saving; a close answered
     * otherwise keeps the editor, and one disposed leaves the main window believing an editor is still open.  Returns
     * how many times the question was answered.
     */
    public static int closeEditor(TrainControlUI ui, Window editor) throws Exception
    {
        int answered = 0;

        // LATER, NOT AND-WAIT: closing asks whether to leave without saving, and a question asked inside invokeAndWait
        // waits for an answer this thread can then never give.
        SwingUtilities.invokeLater(() -> editor.dispatchEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSING)));

        String leaving = I18n.t("layout.ui.dialogExitConfirmation");

        for (long end = System.currentTimeMillis() + 15000; (editor.isDisplayable()
            || ui.editorWindows().whyLayoutCannotBeEdited() != null) && System.currentTimeMillis() < end; )
        {
            Thread.sleep(100);

            for (Window window : Window.getWindows())
            {
                if (!(window instanceof JDialog) || !window.isShowing()
                    || !leaving.equals(((JDialog) window).getTitle())) continue;

                final JOptionPane pane = Components.inside(((JDialog) window).getContentPane(), JOptionPane.class);

                if (pane != null && pane.getOptions() != null && pane.getOptions().length > 0)
                {
                    final Object yes = pane.getOptions()[0];

                    SwingUtilities.invokeAndWait(() -> pane.setValue(yes));

                    answered++;
                }
            }
        }

        if (editor.isDisplayable()) SwingUtilities.invokeLater(editor::dispose);

        return answered;
    }
}
