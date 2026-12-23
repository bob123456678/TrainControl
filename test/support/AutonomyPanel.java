package support;

import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;

/** The autonomy editor's panel, in an editor or alone: opened, clicked and read, and the only class that names its private members. */
public final class AutonomyPanel
{
    private AutonomyPanel()
    {
    }

    /** The panel of an editor's window; fails when that edits the diagram alone. */
    public static AutonomyEditorPanel in(Window editor)
    {
        final AutonomyEditorPanel panel = AutonomyEditorPanel.of((LayoutEditor) editor);

        assertNotNull(panel, "precondition: the editor has no autonomy tools");

        return panel;
    }

    /** The value of a private field of the panel. */
    @SuppressWarnings("unchecked")
    public static <T> T part(AutonomyEditorPanel panel, String name)
    {
        try
        {
            return (T) Reflect.get(AutonomyEditorPanel.class, panel, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the autonomy editor's panel: " + missing, missing);
        }
    }

    /** Calls a private method of the panel on this thread, as {@link Reflect#call}. */
    public static <T> T call(AutonomyEditorPanel panel, String name, Object... args)
    {
        return Reflect.call(AutonomyEditorPanel.class, panel, name, args);
    }

    /** The menu a right-click on this square opens, built and not shown, so a panel in a hidden window has it too. */
    public static JPopupMenu menuOn(AutonomyEditorPanel panel, TileKey square)
    {
        return Components.onTheEventThread(() -> panel.buildTileMenu(square, null));
    }

    /** A left click on a square with no tool armed, as the autonomy editor takes it (`EditorClicks.cycle`). */
    public static void click(final AutonomyEditorPanel panel, final TileKey square)
    {
        final Object clicks = part(panel, "clicks");

        Components.run(() -> Reflect.method(clicks.getClass(), "cycle", TileKey.class).invoke(clicks, square));
    }

    /** The words of its message line, without the HTML. */
    public static String hint(AutonomyEditorPanel panel)
    {
        final String text = Components.onTheEventThread(() -> String.valueOf(AutonomyPanel.<JLabel>part(panel, "hint").getText()));

        return text.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    /** The lines of its list of notices, top to bottom. */
    public static List<String> findings(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() ->
        {
            JList<String> list = part(panel, "findings");
            List<String> out = new ArrayList<>();

            for (int i = 0; i < list.getModel().getSize(); i++) out.add(list.getModel().getElementAt(i));

            return out;
        });
    }

    /** The item of its Bulk Tools menu that says this; fails when there is none. */
    public static AbstractButton bulkItem(AutonomyEditorPanel panel, String text)
    {
        final AbstractButton item = Components.withText(Components.onTheEventThread(panel::buildBulkMenuForTest), text);

        assertNotNull(item, "precondition: Bulk Tools has no \"" + text + "\"");

        return item;
    }

    /** Opens the autonomy editor at a square, as a finding's click does, and waits for it to settle. */
    public static AutonomyEditorPanel openTheEditorFor(TrainControlUI ui, TileKey at,
        List<TileKey> related) throws Exception
    {
        Answering.answeringYes(() -> ui.editorWindows().openAutonomyEditor(at, related));

        LayoutEditor editor = null;

        long until = System.currentTimeMillis() + 20000;

        while (System.currentTimeMillis() < until)
        {
            SwingUtilities.invokeAndWait(() -> { });

            editor = MainWindow.openEditor(ui);

            if (editor != null && AutonomyEditorPanel.of(editor) != null) break;

            Thread.sleep(100);
        }

        assertTrue(editor != null && AutonomyEditorPanel.of(editor) != null, "precondition: the autonomy editor did not open");

        // The reveal and the outline are posted twice over behind the editor's own build.
        for (int turn = 0; turn < 10; turn++) SwingUtilities.invokeAndWait(() -> { });

        Thread.sleep(500);

        for (int turn = 0; turn < 10; turn++) SwingUtilities.invokeAndWait(() -> { });

        return AutonomyEditorPanel.of(editor);
    }

    /** Closes the editor `openTheEditorFor` opened. */
    public static void closeTheEditor(TrainControlUI ui) throws Exception
    {
        final LayoutEditor editor = MainWindow.openEditor(ui);

        if (editor == null) return;

        Answering.answeringYes(() ->
        {
            editor.dispose();

            ui.editorWindows().autonomyEditorClosed();
        });

        for (int turn = 0; turn < 10; turn++) SwingUtilities.invokeAndWait(() -> { });

        MainWindow.set(ui, "openEditor", null);
    }
}
