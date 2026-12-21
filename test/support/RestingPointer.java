package support;

import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.util.function.Function;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;

/**
 * A pointer at rest at one place of an editor's window: the editor is told where it is (its `pointerOver`), as the
 * screen would tell it, whatever is drawn there next.  The real pointer is never moved.
 * On the event thread.
 */
public final class RestingPointer
{
    private RestingPointer()
    {
    }

    /** The pointer moved onto this square and left there, where nothing drawn over the square takes it. */
    public static void on(LayoutEditor editor, LayoutLabel square)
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
    public static void at(LayoutEditor editor, Point place)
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
    public static void away(LayoutEditor editor)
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
}
