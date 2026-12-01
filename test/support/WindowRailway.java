package support;

import java.awt.Window;
import java.awt.event.WindowEvent;
import java.lang.reflect.Method;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * The main window in debug over a simulated station, as the classes on the frozen railway open it, its layout editor
 * closed as the user closes it, and a key pressed over the diagram.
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

    /**
     * A key pressed over a square through the diagram's own gesture door (`locomotiveGestureOnDiagram`), on the event
     * thread, with Control held or not: what the door returned, or what it threw.
     */
    public static Object keyOver(TrainControlUI ui, TileKey square, int key, boolean control) throws Exception
    {
        final Method door = Reflect.method(TrainControlUI.class, "locomotiveGestureOnDiagram", int.class, boolean.class);

        final Object[] handled = new Object[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                ui.diagramLocGestures().setHoveredDiagramTile(square.getPage(), square.getX(), square.getY());

                handled[0] = door.invoke(ui, key, control);
            }
            catch (Exception refused)
            {
                handled[0] = refused;
            }
        });

        return handled[0];
    }
}
