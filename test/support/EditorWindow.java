package support;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.AWTEventListener;
import java.awt.event.AWTEventListenerProxy;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.Frame;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import org.testng.Assert;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;
import support.Components;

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

            Components.run(closing::dispose);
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

    private static void put(LayoutEditor editor, String name, Object value)
    {
        Components.run(() -> Reflect.set(LayoutEditor.class, editor, name, value));
    }

    /** Calls a private method of an editor on this thread, as {@link Reflect#call}. */
    public static <T> T call(LayoutEditor editor, String name, Object... args)
    {
        return Reflect.call(LayoutEditor.class, editor, name, args);
    }

    /** The square drawn at this place of the page, or null. */
    public static LayoutLabel square(LayoutEditor editor, int x, int y)
    {
        return Components.onTheEventThread(() -> grid(editor).getValueAt(x, y));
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
        put(editor, "pointerOver", where);
    }

    // ------------------------------------------------------------------------------- what is drawn

    /** The grid this editor draws now (a redraw makes another), or null before the first. */
    public static LayoutGrid grid(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> part(editor, "grid"));
    }

    /** The page's squares as drawn now, without the padding beside them, in the order they were drawn. */
    public static List<LayoutLabel> squares(LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
            Components.all(grid(editor).getContainer(), LayoutLabel.class, label -> !label.isSpacer()));
    }

    /** The view the page is scrolled in. */
    public static JViewport view(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> EditorWindow.<JScrollPane>part(editor, "jScrollPane1").getViewport());
    }

    /** The column beside the page: the track editor's pieces, or the autonomy editor's tools. */
    public static JPanel column(LayoutEditor editor)
    {
        return part(editor, "newComponents");
    }

    /** The pieces of the palette. */
    public static List<LayoutLabel> palette(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> Components.all(column(editor), LayoutLabel.class, null));
    }

    /** The panel around the page, its margin included. */
    public static JPanel surround(LayoutEditor editor)
    {
        return part(editor, "ExtLayoutPanel");
    }

    /** Draws the page again as an edit does: posted, and two requests before the first is drawn are one. */
    public static void redraw(LayoutEditor editor)
    {
        Components.run(() -> call(editor, "refreshGrid"));
    }

    /** Draws the page again at once. */
    public static void drawNow(LayoutEditor editor)
    {
        Components.run(() -> call(editor, "drawGrid"));
    }

    /** The outlines an editor draws round a square, by the constant that holds each one's color. */
    public enum Outline
    {
        /** The square under the pointer. */
        HOVERED("COMPONENT_BORDER_HOVERED_COLOR"),
        /** A picked square, or one in the box being drawn. */
        PICKED("COMPONENT_BORDER_SELECTED_COLOR"),
        /** The tile picked up to be put down elsewhere. */
        HELD("COMPONENT_BORDER_COPIED_COLOR"),
        /** The piece of the palette about to be placed. */
        ARMED("NEW_COMPONENT_BORDER_ACTIVE_COLOR");

        private final String constant;

        Outline(String constant)
        {
            this.constant = constant;
        }

        public Color color()
        {
            return ProgramConstants.colour(LayoutEditor.class, constant);
        }
    }

    /** What the editor's own record says this label wears; empty for nothing. */
    public static String worn(LayoutEditor editor, JLabel label)
    {
        return Components.onTheEventThread(() -> outlines(editor).getOrDefault(label, ""));
    }

    /** Whether this label wears that outline, by the editor's record. */
    public static boolean wears(LayoutEditor editor, JLabel label, Outline outline)
    {
        return worn(editor, label).startsWith(ProgramConstants.get(LayoutEditor.class, "HIGHLIGHT_KEY_PREFIX")
            + Integer.toString(outline.color().getRGB()) + ":");
    }

    /** Every label of the page, or of anything else the editor draws, that wears that outline. */
    public static List<JLabel> wearing(LayoutEditor editor, Outline outline, Container in)
    {
        return Components.onTheEventThread(() ->
            Components.all(in, JLabel.class, label -> wears(editor, label, outline)));
    }

    /** Every label of the page that wears that outline. */
    public static List<JLabel> wearing(LayoutEditor editor, Outline outline)
    {
        return wearing(editor, outline, grid(editor).getContainer());
    }

    /** The editor's record of what each label wears, itself: cleared, it fills again with the next outline drawn. */
    public static Map<JLabel, String> outlines(LayoutEditor editor)
    {
        return part(editor, "borderState");
    }

    /** Whether a square of the page wears the handle that moves the picked squares. */
    public static boolean showsTheGrip(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> squares(editor).stream().anyMatch(square ->
            square.getBorder() != null && square.getBorder().getClass().getName().endsWith("SelectionGrip")));
    }

    // ------------------------------------------------------------------------------- the pointer and the keys

    /** The pointer moved onto a square, or a piece of the palette, as its own listener tells the editor. */
    public static void hover(LayoutEditor editor, LayoutLabel square)
    {
        Components.run(() -> editor.receiveMoveEvent(on(square, MouseEvent.MOUSE_MOVED, 0, 0, MouseEvent.NOBUTTON), square));
    }

    /** One click of this button there, with these keys held (`InputEvent`'s masks). */
    public static void click(LayoutEditor editor, LayoutLabel square, int button, int keys)
    {
        Components.run(() -> editor.receiveClickEvent(on(square, MouseEvent.MOUSE_CLICKED, keys, 1, button), square));
    }

    /** The left button pressed there and held, with these keys. */
    public static void press(LayoutEditor editor, LayoutLabel square, int keys)
    {
        Components.run(() -> editor.beginDrag(on(square, MouseEvent.MOUSE_PRESSED, keys | InputEvent.BUTTON1_DOWN_MASK, 1,
            MouseEvent.BUTTON1), square));
    }

    /** The pointer moved with the left button and these keys held; as AWT does, told to the square pressed. */
    public static void drag(LayoutEditor editor, LayoutLabel pressed, int keys)
    {
        Components.run(() -> editor.updateDrag(on(pressed, MouseEvent.MOUSE_DRAGGED, keys | InputEvent.BUTTON1_DOWN_MASK, 1,
            MouseEvent.BUTTON1), pressed));
    }

    /** The left button let go of, wherever the pointer is; as AWT does, told to the square pressed. */
    public static void release(LayoutEditor editor, LayoutLabel pressed, int keys)
    {
        Components.run(() -> editor.endDrag(on(pressed, MouseEvent.MOUSE_RELEASED, keys, 1, MouseEvent.BUTTON1), pressed));
    }

    private static MouseEvent on(LayoutLabel square, int id, int modifiers, int count, int button)
    {
        return new MouseEvent(square, id, System.currentTimeMillis(), modifiers, 1, 1, count, false, button);
    }

    /** The pointer entering the margin around the page. */
    public static void enterTheMargin(LayoutEditor editor)
    {
        Components.run(() -> call(editor, "ExtLayoutPanelMouseEntered", new MouseEvent(surround(editor),
            MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 1, 1, 0, false)));
    }

    /** A key pressed in the editor, as its window hears it: what the key does is posted. */
    public static void key(LayoutEditor editor, int code, int modifiers)
    {
        Components.run(() -> call(editor, "formKeyPressed", new KeyEvent(editor, KeyEvent.KEY_PRESSED,
            System.currentTimeMillis(), modifiers, code, KeyEvent.CHAR_UNDEFINED)));
    }

    /** What Escape does, at once: for a claim that is all one event. */
    public static void escapeNow(LayoutEditor editor)
    {
        Components.run(() -> call(editor, "escapePressed"));
    }

    /**
     * The column and row of the square the track editor's keys would act on, whether or not the pointer is still there;
     * -1, -1 for none.
     */
    public static Point lastHovered(LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
            new Point(EditorWindow.<Integer>part(editor, "lastHoveredX"), EditorWindow.<Integer>part(editor, "lastHoveredY")));
    }

    /** Takes the square at this column and row, on the page or not, as the one the track editor's keys act on. */
    public static void setLastHovered(LayoutEditor editor, int x, int y)
    {
        put(editor, "lastHoveredX", x);
        put(editor, "lastHoveredY", y);
    }

    /** The square the keys of the mode it is in act on, or null. */
    public static TileKey hovered(LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
        {
            if (editor.isAutonomyMode()) return editor.hoveredSquare();

            Point last = lastHovered(editor);

            return last.x < 0 || !EditorWindow.<Boolean>part(editor, "pointerOnGrid") ? null
                : new TileKey(editor.getMarklinLayout().getName(), last.x, last.y);
        });
    }

    /** Takes a square as the one the autonomy editor's keys act on, in whatever mode the editor is. */
    public static void hoverForAutonomy(LayoutEditor editor, LayoutLabel square)
    {
        put(editor, "autonomyHover", square);
    }

    /** Whether the autonomy editor's keys have a square to act on. */
    public static boolean hoversForAutonomy(LayoutEditor editor)
    {
        return part(editor, "autonomyHover") != null || editor.hoveredSquare() != null;
    }

    /** The track editor asks where the pointer is, as after a redraw, with nothing remembered of where it was. */
    public static void askAfreshWhereThePointerIs(LayoutEditor editor)
    {
        put(editor, "lastHoveredX", -1);

        Components.run(() -> call(editor, "askWhereThePointerIs", false));
    }

    /** The pointer kept on this square, wherever a redraw puts it, without telling the editor of a move. */
    public static void keepThePointerOn(LayoutEditor editor, int x, int y)
    {
        restWhere(editor, squares ->
        {
            Point at = square(editor, x, y).getLocation();

            at.translate(5, 5);

            return at;
        });
    }

    /** The watch this window keeps on the toolkit for the pointer's arrivals. */
    public static AWTEventListener pointerWatch(LayoutEditor editor)
    {
        return part(editor, "pointerWatch");
    }

    /** How many such watches the toolkit holds, of all editor windows. */
    public static int pointerWatches()
    {
        int watches = 0;

        for (AWTEventListener listener : Toolkit.getDefaultToolkit().getAWTEventListeners())
        {
            AWTEventListener watch = listener instanceof AWTEventListenerProxy
                ? ((AWTEventListenerProxy) listener).getListener() : listener;

            if (watch.getClass().getName().endsWith("$PointerWatch")) watches++;
        }

        return watches;
    }

    // ------------------------------------------------------------------------------- what is held, picked and unsaved

    /** Picks every square of a rectangle, as a box drawn over it does. */
    public static void pick(LayoutEditor editor, int fromX, int fromY, int toX, int toY)
    {
        Components.run(() ->
        {
            editor.getSelection().addRectangle(fromX, fromY, toX, toY);
            call(editor, "refreshSelectionBorders");
        });
    }

    /** Select Everything. */
    public static void pickEverything(LayoutEditor editor)
    {
        Components.run(() ->
        {
            Object picking = part(editor, "selectionOps");

            Reflect.call(picking.getClass(), picking, "selectAll");
        });
    }

    /** Whether picking ends with the next box, as Select by Dragging a Box asks. */
    public static boolean picksOneBox(LayoutEditor editor)
    {
        return part(editor, "selectOnce");
    }

    /** The square whose next left click is the end of a box Escape dropped, and does nothing; or null. */
    public static LayoutLabel clickToIgnore(LayoutEditor editor)
    {
        return part(editor, "clickToIgnore");
    }

    /** The picture of the text tile being dragged, or null. */
    public static Object heldText(LayoutEditor editor)
    {
        return part(editor, "captionGhost");
    }

    /** Whether it holds autonomy work its Save has not written. */
    public static boolean hasUnsavedAutonomyWork(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> call(editor, "hasUnsavedAutonomyWork"));
    }

    /** The track editor's right-click menu on a square, built as the click builds it and not shown. */
    public static JPopupMenu menuFor(LayoutEditor editor, LayoutLabel square)
    {
        return Components.onTheEventThread(() -> call(editor, "menuFor", square, editor.getMarklinLayout().getComponent(
            editor.getGridX(square), editor.getGridY(square))));
    }

    /** The right-click menu it opened last on a square, showing or not; null when it opened none. */
    public static JPopupMenu openedMenu(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> part(editor, "popup"));
    }

    /** Whether a press picked a tile up, to be dragged. */
    public static boolean carriesATile(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> part(editor, "dragWindow") != null);
    }

    /** One edit as the track editor's gestures make it: its undo point, the change, and the setup written if that says so. */
    public static void edit(LayoutEditor editor, AutonomySession session, Callable<Boolean> change)
    {
        Components.run(() ->
        {
            call(editor, "snapshotLayout");

            if (change.call()) call(editor, "rememberAutonomy", session);
        });
    }

    // ------------------------------------------------------------------------------- its page and its size

    /** The page list's click, with nothing unsaved to ask about: the switch is posted, and stays in this window. */
    public static void switchTo(LayoutEditor editor, String page, boolean autonomy)
    {
        Components.run(() -> call(editor, "leaveFor", page, autonomy));
    }

    /** The other end of that switch: this window shows the page, in this mode, at once. */
    public static void arriveAt(LayoutEditor editor, String page, boolean autonomy)
    {
        Components.run(() -> call(editor, "arriveAt", page, autonomy));
    }

    /** Whether a switch is on its way: posted, and the page not yet arrived. */
    public static boolean isSwitching(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> part(editor, "changingPage"));
    }

    /** Takes a switch to be on its way, or over: a real one lasts only while the pages are read again. */
    public static void setSwitching(LayoutEditor editor, boolean on)
    {
        put(editor, "changingPage", on);
    }

    /** The tile size, from the next redraw on. */
    public static void setTileSize(LayoutEditor editor, int size)
    {
        put(editor, "size", size);
    }

    // ------------------------------------------------------------------------------- its window

    /** Everything the form lays out, notices and dialogs aside. */
    public static Container form(LayoutEditor editor)
    {
        return part(editor, "formPane");
    }

    /** The heading over the column beside the page. */
    public static JLabel columnHeading(LayoutEditor editor)
    {
        return part(editor, "jLabel1");
    }

    public static JLabel diagramSizeHeading(LayoutEditor editor)
    {
        return part(editor, "diagramSize");
    }

    public static JLabel visibleElementsHeading(LayoutEditor editor)
    {
        return part(editor, "toggleVisibility");
    }

    /** Visible Elements' Grid. */
    public static JCheckBox gridBox(LayoutEditor editor)
    {
        return part(editor, "showGridCheckbox");
    }

    /** Visible Elements' Addresses. */
    public static JCheckBox addressesBox(LayoutEditor editor)
    {
        return part(editor, "showAddressCheckbox");
    }

    /** The strip with the page list and the two mode buttons. */
    public static JPanel sidebar(LayoutEditor editor)
    {
        return part(editor, "sidebar");
    }

    /** The strip's button for Autonomy Setup, or the one for the track diagram. */
    public static AbstractButton modeButton(LayoutEditor editor, boolean autonomy)
    {
        return part(editor, autonomy ? "autonomyModeButton" : "trackModeButton");
    }

    public static JList<String> pageList(LayoutEditor editor)
    {
        return part(editor, "pageList");
    }

    /** A page list as the strip would hold it for these pages, in its scroll pane: the editor's own list from now on. */
    public static JScrollPane pageListOf(LayoutEditor editor, List<String> pages)
    {
        return Components.onTheEventThread(() -> call(editor, "scrollable",
            EditorWindow.<JComponent>call(editor, "buildPageControl", pages)));
    }

    /** The row of the page list at a point of it, or -1 where no page is. */
    public static int pageRowAt(LayoutEditor editor, Point point)
    {
        return Components.onTheEventThread(() -> call(editor, "pageRowAt", point));
    }

    /** The line over Save Changes. */
    public static JSeparator lineOverSave(LayoutEditor editor)
    {
        return part(editor, "jSeparator1");
    }

    public static JButton saveButton(LayoutEditor editor)
    {
        return part(editor, "saveButton");
    }

    public static JButton cancelButton(LayoutEditor editor)
    {
        return part(editor, "cancelButton");
    }

    /** The band Autonomy Setup's notices float in over the bottom of the page. */
    public static AutonomyBanner notices(LayoutEditor editor)
    {
        return part(editor, "autonomyBanner");
    }

    /** Whether a square of this editor has been clicked since it opened. */
    public static boolean aSquareWasClicked(LayoutEditor editor)
    {
        return part(editor, "squareClicked");
    }

    /** What a switch does first: asks about unsaved work, if there is any.  Whether it may go ahead. */
    public static boolean settleUnsavedWork(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> call(editor, "settleUnsavedWork"));
    }

    /** What the Cancel button and the close box both do: asks about unsaved work, and closes unless told to stay. */
    public static void askToLeave(LayoutEditor editor)
    {
        Components.run(() -> call(editor, "confirmExit"));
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

                    Components.run(() -> pane.setValue(yes));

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
