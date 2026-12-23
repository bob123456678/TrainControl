package support;

import java.awt.Component;
import java.awt.Frame;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.testng.Assert;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;

/**
 * The track diagram editor's windows: found, pointed at and closed, and the only class that names an editor's private
 * members.  `FrozenEditor` opens one without the window on screen.
 */
public final class EditorWindow
{
    private EditorWindow()
    {
    }

    /** Every editor window that is still there. */
    public static List<LayoutEditor> editors()
    {
        List<LayoutEditor> found = new ArrayList<>();

        for (Frame frame : Frame.getFrames())
        {
            if (frame instanceof LayoutEditor && frame.isDisplayable()) found.add((LayoutEditor) frame);
        }

        return found;
    }

    /** Their titles. */
    public static List<String> titles()
    {
        List<String> titles = new ArrayList<>();

        for (LayoutEditor editor : editors()) titles.add(editor.getTitle());

        return titles;
    }

    /** The editor that is showing this page, or null. */
    public static LayoutEditor editorOn(String page)
    {
        for (LayoutEditor editor : editors())
        {
            if (editor.isShowing() && (editor.getTitle().startsWith(I18n.f("app.ui.windowLayoutEditorTitle", page))
                || editor.getTitle().startsWith(I18n.f("autosetup.ui.windowTitle", page)))) return editor;
        }

        return null;
    }

    /** Disposes every editor window. */
    public static void closeAll() throws Exception
    {
        for (LayoutEditor editor : editors())
        {
            final LayoutEditor closing = editor;

            SwingUtilities.invokeAndWait(closing::dispose);
        }
    }

    /** The value of a private field of an editor. */
    @SuppressWarnings("unchecked")
    public static <T> T part(LayoutEditor editor, String name)
    {
        try
        {
            return (T) Reflect.get(LayoutEditor.class, editor, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the editor: " + missing, missing);
        }
    }

    /** Calls a private method of an editor on this thread, as {@link Reflect#call}. */
    public static <T> T call(LayoutEditor editor, String name, Object... args)
    {
        return Reflect.call(LayoutEditor.class, editor, name, args);
    }

    /** The square drawn at this place of the page, or null. */
    public static LayoutLabel square(LayoutEditor editor, int x, int y)
    {
        return Components.onTheEventThread(() -> EditorWindow.<LayoutGrid>part(editor, "grid").getValueAt(x, y));
    }

    /** Right-clicks the square in an editor on screen, as the mouse does; the menu that opens. */
    public static JPopupMenu menuOn(LayoutEditor editor, TileKey square)
    {
        final JPopupMenu menu = Mouse.rightClick(square(editor, square.getX(), square.getY()), 20000);

        Assert.assertNotNull(menu, "precondition: no menu opened on " + square);

        return menu;
    }

    /**
     * The pointer moved onto this square and left there, where nothing drawn over the square takes it: the editor is told
     * where it is (its `pointerOver`), whatever is drawn there next, and the real pointer is never moved.  On the event
     * thread, as each of these.
     */
    public static void pointAt(LayoutEditor editor, LayoutLabel square)
    {
        Point place = new Point(square.getWidth() / 2, square.getHeight() / 2);

        for (int i = 1; i < square.getWidth() * square.getHeight(); i += 7)
        {
            Point at = SwingUtilities.convertPoint(square, i % square.getWidth(), i / square.getWidth(), editor);

            if (editor.findComponentAt(at) == square) place = new Point(i % square.getWidth(), i / square.getWidth());
        }

        restAt(editor, SwingUtilities.convertPoint(square, place, editor));

        editor.receiveMoveEvent(new MouseEvent(square, MouseEvent.MOUSE_MOVED, 0L, 0, place.x, place.y, 0, false), square);
    }

    /** The pointer moved to a place of the window and left there; what is there hears it as from the screen. */
    public static void pointAt(LayoutEditor editor, Point place)
    {
        restAt(editor, place);

        editor.dispatchEvent(new MouseEvent(editor, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, place.x, place.y,
            0, false));
    }

    // Over the squares only where the pointer would be: not where something floats over them, or they are scrolled away
    private static void restAt(LayoutEditor editor, Point place)
    {
        restWhere(editor, squares ->
        {
            Component top = editor.findComponentAt(place);

            return top != null && SwingUtilities.isDescendingFrom(top, squares)
                ? SwingUtilities.convertPoint(editor, place, squares) : null;
        });
    }

    /** The pointer gone from the window without another event, as when a window opens under it. */
    public static void pointAway(LayoutEditor editor)
    {
        restWhere(editor, squares -> null);
    }

    private static void restWhere(LayoutEditor editor, Function<JPanel, Point> where)
    {
        try
        {
            Reflect.set(LayoutEditor.class, editor, "pointerOver", where);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Closes the editor as its window's close button does, answering Yes to leaving without saving; a close answered
     * otherwise keeps the editor, and one disposed leaves the main window believing an editor is still open.  Returns
     * how many times the question was answered.
     */
    public static int closeAnsweringYes(TrainControlUI ui, Window editor) throws Exception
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

    /** Cancels an editor left open, answering yes to discarding its edits; nothing for null. */
    public static void cancel(final LayoutEditor left) throws Exception
    {
        if (left == null) return;

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            Components.press(Components.withText(left, I18n.t("ui.cancel")));
            Components.waitFor(() -> !left.isDisplayable(), 10000);
        }
    }
}
