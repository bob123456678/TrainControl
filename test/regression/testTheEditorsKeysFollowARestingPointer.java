package regression;

import java.awt.Component;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layout.AddressLabel;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import support.Answering;
import support.Components;
import support.Keys;
import support.Reflect;
import support.RestingPointer;

/**
 * The autonomy editor's keys act on the square really under a resting pointer once the page is redrawn or scrolled under
 * it (OB-626), and never on one the pointer has left.  On the frozen railway, the pointer a `support.RestingPointer`.
 *
 * @author Adam
 */
public class testTheEditorsKeysFollowARestingPointer
{
    private static support.FrozenEditor frozen;
    private static AutonomySession session;

    private static final String PAGE = "1 - Main";

    private LayoutEditor editor;
    private AutonomyEditorPanel panel;
    private boolean gridWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        frozen = support.FrozenEditor.open();
        session = frozen.session;
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (frozen != null) frozen.close();
    }

    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        if (frozen == null) throw new SkipException("the class did not set up");

        gridWas = LayoutGrid.showGrid();
        frozen.putBack();
        editor = frozen.editorOn(PAGE);
        panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        if (editor != null && LayoutGrid.showGrid() != gridWas) controlK();

        support.FrozenEditor.dispose(editor);
        editor = null;
    }

    /**
     * Control+K, which moves the squares by the axis numbers, then Control+H, S, E, B and O without a move: each acts on
     * the station that came under the pointer, and that square wears the blue outline.  Both ways, on and off.
     *
     * MUTATION: drop `askWhereThePointerIs()` from `drawTheOutlinesBack`, and no key finds a square.
     */
    @Test(timeOut = 180000)
    public void testAfterControlKTheKeysActOnTheSquareThatCameUnderThePointer() throws Exception
    {
        TileKey station = inView(tile -> session.getStore().isStation(tile)
            && panel.squareTheLengthWouldGoOn(tile) != null);

        List<String> name = askedBy(() -> panel.promptNameFor(station));
        List<String> length = askedBy(() -> panel.promptLengthFor(station));
        List<String> longest = askedBy(() -> panel.promptMaxTrainLengthFor(station));

        assertFalse(name.isEmpty() || length.isEmpty() || longest.isEmpty(), "precondition: " + station
            + " can not be named or measured");

        for (int turn = 0; turn < 2; turn++)
        {
            // Where the station will be once the grid is switched
            controlK();

            Point then = middleOf(station);

            controlK();

            restAt(then);

            assertNotEquals(hovered(), station, "precondition: Control+K moves no square");

            controlK();

            assertEquals(hovered(), station, "after Control+K the editor names another square than the one under the pointer");
            assertEquals(outlined(), Collections.singletonList(station), "after Control+K the blue outline is not on the"
                + " square the keys act on");

            assertEquals(askedBy(() -> press(KeyEvent.VK_S, true)), name, "Control+S after Control+K did not ask for the"
                + " name of the station under the pointer");
            assertEquals(askedBy(() -> press(KeyEvent.VK_E, true)), length, "Control+E after Control+K did not ask for the"
                + " length of the square under the pointer");
            assertEquals(askedBy(() -> press(KeyEvent.VK_B, true)), longest, "Control+B after Control+K did not ask for the"
                + " longest train of the station under the pointer");
            assertEquals(settingsOpenedBy(KeyEvent.VK_H), station, "Control+H after Control+K");
            assertEquals(settingsOpenedBy(KeyEvent.VK_O), station, "Control+O after Control+K");
        }
    }

    /**
     * Delete after Control+K spares the train of the station the pointer was on: the squares moved, and the pointer is on
     * another now.
     *
     * MUTATION: have `drawGrid` point `autonomyHover` at the old coordinates in the new grid, with no one asking where
     * the pointer is, neither after the redraw nor on a scroll, and the train comes off.
     */
    @Test(timeOut = 120000)
    public void testDeleteAfterControlKSparesTheStationThePointerLeft() throws Exception
    {
        for (int turn = 0; turn < 2; turn++)
        {
            TileKey square = inView(tile -> panel.locomotiveAt(tile) != null);
            String train = panel.locomotiveAt(square);

            restOn(square);
            controlK();

            assertEquals(hovered(), afterAMove(), "after Control+K the editor names another square than the one under the pointer");
            assertNotEquals(hovered(), square, "precondition: Control+K moves no square");

            press(KeyEvent.VK_DELETE, false);

            assertEquals(panel.locomotiveAt(square), train, "Delete took " + train + " off a station the pointer had left");
        }
    }

    /**
     * A redraw that comes between the pointer's move and the key's work changes nothing for the key, and so does the redraw
     * Delete itself makes: Delete takes the train off, then Control+H opens that station's settings, with no move.
     *
     * MUTATION: as the first claim's.
     */
    @Test(timeOut = 120000)
    public void testAKeyWithARedrawAheadOfItStillFindsItsSquare() throws Exception
    {
        TileKey square = inView(tile -> panel.locomotiveAt(tile) != null);

        restOn(square);

        Components.onTheEventThread(() ->
        {
            Reflect.call(LayoutEditor.class, editor, "refreshGrid");
            editor.dispatchEvent(new KeyEvent(editor, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_DELETE,
                KeyEvent.CHAR_UNDEFINED));
            return null;
        });

        Components.settle();

        assertNull(panel.locomotiveAt(square), "Delete with a redraw ahead of it did nothing");
        assertEquals(outlined(), Collections.singletonList(square), "the outline is not on the square under the pointer");
        assertEquals(settingsOpenedBy(KeyEvent.VK_H), square, "Control+H after Delete's redraw");
    }

    /**
     * Control+O after a redraw opens the station under the pointer, not the one of the finding chosen in the list.
     *
     * MUTATION: as the first claim's.
     */
    @Test(timeOut = 120000)
    public void testControlOAfterARedrawIsNotAboutTheFinding() throws Exception
    {
        TileKey square = inView(tile -> session.getStore().isStation(tile));
        TileKey other = inView(tile -> session.getStore().isStation(tile) && !tile.equals(square));

        Components.onTheEventThread(() ->
        {
            Reflect.set(AutonomyEditorPanel.class, panel, "chosenFinding", other);
            return null;
        });

        Components.onTheEventThread(() -> { RestingPointer.away(editor); return null; });
        redraw();

        assertEquals(settingsOpenedBy(KeyEvent.VK_O), other, "precondition: Control+O off the squares");

        restOn(square);
        redraw();

        assertEquals(settingsOpenedBy(KeyEvent.VK_O), square, "Control+O after a redraw");
    }

    /**
     * Another tile size, and a row shifted in: the square named is the one the pointer is over in the new grid.
     *
     * MUTATION: as the second claim's; the old coordinates are elsewhere at the new size.
     */
    @Test(timeOut = 120000)
    public void testATileSizeOrARowChangedNamesTheSquareNowThere() throws Exception
    {
        TileKey square = inView(tile -> session.getStore().isStation(tile) && tile.getX() > 3 && tile.getY() > 3);

        restOn(square);

        Components.onTheEventThread(() ->
        {
            Reflect.set(LayoutEditor.class, editor, "size", 45);
            return null;
        });

        redraw();

        assertNotNull(hovered(), "at another tile size no square is under the pointer");
        assertEquals(hovered(), afterAMove(), "at another tile size the editor names a square the pointer is not on");
        assertNotEquals(hovered(), square, "precondition: the size moved no square");

        org.traincontrol.base.LayoutDiagram page = frozen.pageOrFail(PAGE);

        page.shiftDown(0);

        try
        {
            redraw();

            assertNotNull(hovered(), "with a row shifted in no square is under the pointer");
            assertEquals(hovered(), afterAMove(), "with a row shifted in the editor names a square the pointer is not on");
        }
        finally
        {
            page.shiftUp(0);
        }
    }

    /**
     * The page scrolled under a resting pointer: the square named, and outlined, is the one that came under it.
     *
     * MUTATION: drop the viewport's change listener, and the editor names the square that scrolled away.
     */
    @Test(timeOut = 120000)
    public void testAScrollNamesTheSquareThatCameUnderThePointer() throws Exception
    {
        makeRoomToScroll();

        TileKey square = inView(tile -> tile.getY() > 1);

        restOn(square);
        redraw();
        scroll();

        TileKey now = hovered();

        assertEquals(outlined(), Collections.singletonList(now), "after a scroll the outline is on another square");
        assertEquals(now, afterAMove(), "after a scroll the editor names another square than the one under the pointer");
        assertNotEquals(now, square, "precondition: the page did not scroll");
    }

    /**
     * The page scrolled with the pointer gone from the squares: Delete takes nothing off.
     *
     * MUTATION: drop `pointerOffTheSquares()` from `askWhereThePointerIs`, and the train comes off.
     */
    @Test(timeOut = 120000)
    public void testAScrollWithThePointerElsewhereLeavesDeleteNothing() throws Exception
    {
        makeRoomToScroll();

        TileKey square = inView(tile -> panel.locomotiveAt(tile) != null);
        String train = panel.locomotiveAt(square);

        restOn(square);

        Components.onTheEventThread(() -> { RestingPointer.away(editor); return null; });

        scroll();
        press(KeyEvent.VK_DELETE, false);

        assertEquals(panel.locomotiveAt(square), train, "Delete with the pointer elsewhere took " + train
            + " off after a scroll");
    }

    /**
     * Another page under a resting pointer: the square named, at once and after a redraw there, is the new page's.
     *
     * MUTATION: keep `autonomyHover` in `arriveAt`, `leaveFor` and `hoveredSquare`, and the old page's square is named.
     */
    @Test(timeOut = 120000)
    public void testAnotherPageUnderThePointerNamesNothingOfTheOldOne() throws Exception
    {
        restOn(inView(tile -> panel.locomotiveAt(tile) != null));

        press(KeyEvent.VK_PLUS, false);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
            editor.getMarklinLayout() != null && !PAGE.equals(editor.getMarklinLayout().getName())
                && editor.isAutonomyMode()), 20000), "precondition: + changed no page");

        Components.settle();

        assertEquals(hovered(), afterAMove(), "after a page switch the editor names another square than the one under the"
            + " pointer");

        redraw();

        assertEquals(hovered(), afterAMove(), "after a redraw of the page switched to, the editor names another square than the"
            + " one under the pointer");
    }

    /**
     * With the pointer gone from the squares (over another window, or outside), a redraw leaves no square, and Delete
     * takes nothing off.
     *
     * MUTATION: as the second claim's, and the train comes off.
     */
    @Test(timeOut = 120000)
    public void testARedrawWithThePointerElsewhereNamesNoSquare() throws Exception
    {
        TileKey square = inView(tile -> panel.locomotiveAt(tile) != null);
        String train = panel.locomotiveAt(square);

        restOn(square);

        Components.onTheEventThread(() -> { RestingPointer.away(editor); return null; });

        redraw();

        assertNull(hovered(), "a redraw with the pointer elsewhere left a square to act on");
        assertEquals(outlined(), Collections.emptyList(), "a redraw with the pointer elsewhere left an outline");

        press(KeyEvent.VK_DELETE, false);

        assertEquals(panel.locomotiveAt(square), train, "Delete with the pointer elsewhere took " + train + " off");
    }

    /**
     * The pointer on a station's name where it reaches over the next square: after a redraw the square is the name's, as
     * a move there says.
     *
     * MUTATION: leave the client property out of `squareAt`, and the square behind the name is named.
     */
    @Test(timeOut = 120000)
    public void testOnAStationNameTheSquareIsTheNames() throws Exception
    {
        TileKey named = Components.onTheEventThread(() ->
        {
            for (Component c : grid().getContainer().getComponents())
            {
                // Across the name's own middle, to a place over another square
                for (int x = 0; c instanceof StationCaption && x < c.getWidth(); x += 3)
                {
                    Point place = new Point(c.getX() + x, c.getY() + c.getHeight() / 2);
                    LayoutLabel behind = labelAt(place);

                    if (!c.contains(x, c.getHeight() / 2) || behind == null
                        || !grid().getContainer().getVisibleRect().contains(place)) continue;

                    resting = javax.swing.SwingUtilities.convertPoint(grid().getContainer(), place, editor);
                    RestingPointer.at(editor, resting);

                    if (hovered() != null && !hovered().equals(keyOf(behind))) return hovered();
                }
            }

            throw new AssertionError("precondition: no station name reaches over another square in view");
        });

        redraw();

        assertEquals(hovered(), named, "on a station's name the editor names another square than a move there does");
    }

    /**
     * The pointer on an address where it lies over another station's name: after a redraw the square is the address's, as
     * a move there says, and not the station whose name is under it.
     *
     * MUTATION: leave the client property off the address in `LayoutGrid`, and the name's station is named.
     */
    @Test(timeOut = 120000)
    public void testOnAnAddressOverANameTheSquareIsTheAddresses() throws Exception
    {
        press(KeyEvent.VK_D, true);

        try
        {
            TileKey named = Components.onTheEventThread(() ->
            {
                for (Component address : grid().getContainer().getComponents())
                {
                    for (int i = 0; address instanceof AddressLabel && i < address.getWidth() * address.getHeight(); i++)
                    {
                        Point on = new Point(i % address.getWidth(), i / address.getWidth());
                        Point place = new Point(address.getX() + on.x, address.getY() + on.y);

                        if (!address.contains(on) || !grid().getContainer().getVisibleRect().contains(place)) continue;

                        LayoutLabel station = stationNamedAt(place);

                        if (station == null || station == labelAt(place)) continue;

                        resting = javax.swing.SwingUtilities.convertPoint(grid().getContainer(), place, editor);
                        RestingPointer.at(editor, resting);

                        if (hovered() != null && !hovered().equals(keyOf(station))) return hovered();
                    }
                }

                throw new AssertionError("precondition: no address lies over another station's name in view");
            });

            redraw();

            assertEquals(hovered(), named, "on an address the editor names another square than a move there does");
        }
        finally
        {
            press(KeyEvent.VK_D, true);
        }
    }

    // ------------------------------------------------------------------------------------------------ the doors

    private void controlK()
    {
        press(KeyEvent.VK_K, true);
    }

    private void press(int key, boolean control)
    {
        Keys.press(editor, key, control ? InputEvent.CTRL_DOWN_MASK : 0);
    }

    private void redraw()
    {
        Components.onTheEventThread(() -> Reflect.call(LayoutEditor.class, editor, "refreshGrid"));
        Components.settle();
    }

    private JViewport view;

    /** The window made small, so the page scrolls. */
    private void makeRoomToScroll()
    {
        view = Components.onTheEventThread(() ->
        {
            editor.setMinimumSize(null);
            editor.setSize(700, 420);
            editor.validate();
            return ((JScrollPane) Reflect.get(LayoutEditor.class, editor, "jScrollPane1")).getViewport();
        });

        Components.settle();
    }

    /** Down by more than a square. */
    private void scroll()
    {
        Point from = Components.onTheEventThread(view::getViewPosition);

        Components.onTheEventThread(() -> { view.setViewPosition(new Point(from.x, from.y + 40)); return null; });
        Components.settle();

        assertNotEquals(Components.onTheEventThread(view::getViewPosition), from, "precondition: the page did not scroll");
    }

    /** What this asks, each question canceled. */
    private List<String> askedBy(Runnable door) throws Exception
    {
        try (Answering answering = Answering.start(message -> null))
        {
            javax.swing.SwingUtilities.invokeLater(door);
            answering.awaitAsked(1, 5000);
            Components.settle();

            List<String> asked = new ArrayList<>();

            // A question with a box in it is an array, printed by its identity
            for (String each : answering.asked()) asked.add(each.replaceAll("@[0-9a-f]+", ""));

            return asked;
        }
    }

    /** The square whose Station Settings the key opens, or null; closed again. */
    private TileKey settingsOpenedBy(int key)
    {
        press(key, true);

        return Components.onTheEventThread(() ->
        {
            TileKey opened = panel.stationSettingsWindow() == null ? null : panel.stationSettingsWindow().squareForTest();

            panel.closeStationWindows();

            return opened;
        });
    }

    private void restOn(TileKey square)
    {
        restAt(middleOf(square));

        assertEquals(hovered(), square, "precondition: the pointer is not on the square");
    }

    private void restAt(Point place)
    {
        resting = place;
        Components.onTheEventThread(() -> { RestingPointer.at(editor, place); return null; });
        Components.settle();
    }

    /** The place in the window where the pointer rests. */
    private Point resting;

    /** The square the editor names once the mouse has moved by a pixel: what it has to name before that. */
    private TileKey afterAMove()
    {
        restAt(new Point(resting.x + 1, resting.y));

        return hovered();
    }

    // ------------------------------------------------------------------------------------------------ what is there

    private LayoutGrid grid() throws ReflectiveOperationException
    {
        return (LayoutGrid) Reflect.get(LayoutEditor.class, editor, "grid");
    }

    private TileKey hovered()
    {
        return Components.onTheEventThread(editor::hoveredSquare);
    }

    private TileKey keyOf(LayoutLabel label)
    {
        return new TileKey(editor.getMarklinLayout().getName(), editor.getGridX(label), editor.getGridY(label));
    }

    /** The square drawn at a place of the grid's panel, whatever is over it, or null. */
    private LayoutLabel labelAt(Point place) throws ReflectiveOperationException
    {
        for (Component c : grid().getContainer().getComponents())
        {
            if (c instanceof LayoutLabel && !((LayoutLabel) c).isSpacer() && c.getBounds().contains(place)) return (LayoutLabel) c;
        }

        return null;
    }

    /** The square of the station whose name lies at a place of the grid's panel, or null. */
    private LayoutLabel stationNamedAt(Point place) throws ReflectiveOperationException
    {
        for (Component c : grid().getContainer().getComponents())
        {
            if (c instanceof StationCaption && c.contains(place.x - c.getX(), place.y - c.getY()))
            {
                return (LayoutLabel) ((StationCaption) c).getClientProperty(LayoutLabel.class);
            }
        }

        return null;
    }

    /** Where in the window a square's middle is. */
    private Point middleOf(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            LayoutLabel label = grid().getValueAt(square.getX(), square.getY());

            return javax.swing.SwingUtilities.convertPoint(label, label.getWidth() / 2, label.getHeight() / 2, editor);
        });
    }

    /** A square of the page for which this holds, in view with nothing drawn over its middle. */
    private TileKey inView(Predicate<TileKey> which)
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(each.getPage()) && which.test(each)
                    && editor.findComponentAt(middleOf(each)) == grid().getValueAt(each.getX(), each.getY())) return each;
            }

            throw new AssertionError("precondition: no such square in view on " + PAGE);
        });
    }

    /** The squares wearing the pointer's blue outline, from the editor's record of what each wears. */
    private List<TileKey> outlined() throws ReflectiveOperationException
    {
        String blue = String.valueOf(support.ProgramConstants.colour(LayoutEditor.class, "COMPONENT_BORDER_HOVERED_COLOR").getRGB());
        Map<?, ?> worn = (Map<?, ?>) Reflect.get(LayoutEditor.class, editor, "borderState");

        return Components.onTheEventThread(() ->
        {
            List<TileKey> out = new ArrayList<>();

            for (Component c : grid().getContainer().getComponents())
            {
                if (String.valueOf(worn.get(c)).contains(blue)) out.add(keyOf((LayoutLabel) c));
            }

            return out;
        });
    }
}
