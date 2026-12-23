package regression;

import java.awt.Component;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import support.EditorWindow;
import support.Keys;
import support.Reflect;

/**
 * The autonomy editor's and the track diagram editor's keys act on the square really under a resting pointer once the page
 * is redrawn or scrolled under it (OB-626, OB-628), and never on one the pointer has left.  On the frozen railway, the
 * pointer put there by `support.EditorWindow.pointAt`.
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

        // The track editor's edits are made to the railway's own page: taken back for the next claim
        while (editor != null && !editor.isAutonomyMode() && editor.canUndo()) press(KeyEvent.VK_Z, true);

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

        Components.onTheEventThread(() -> { EditorWindow.pointAway(editor); return null; });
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

        Components.onTheEventThread(() -> { EditorWindow.pointAway(editor); return null; });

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

        Components.onTheEventThread(() -> { EditorWindow.pointAway(editor); return null; });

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
        TileKey named = restOnADrawnOver(StationCaption.class);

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
            TileKey named = restOnADrawnOver(AddressLabel.class);

            redraw();

            assertEquals(hovered(), named, "on an address the editor names another square than a move there does");
        }
        finally
        {
            press(KeyEvent.VK_D, true);
        }
    }

    // ------------------------------------------------------------------------------------------------ the track editor

    /**
     * In the track editor, Control+K and then Control+R and Delete without a move: each changes the square that came under
     * the pointer and no other, and that square wears the blue outline.  Both ways, on and off.
     *
     * MUTATION: hover in `askWhereThePointerIs` in the autonomy editor only, and the square the pointer left is changed.
     */
    @Test(timeOut = 180000)
    public void testInTheTrackEditorAfterControlKTheKeysChangeTheSquareUnderThePointer() throws Exception
    {
        openTheTrackEditor();

        TileKey square = inView(this::turns);

        for (int turn = 0; turn < 2; turn++)
        {
            controlK();

            Point then = middleOf(square);

            controlK();
            restAt(then);

            assertNotEquals(hovered(), square, "precondition: Control+K moves no square");

            Map<TileKey, String> before = drawn();

            controlK();

            assertEquals(outlined(), Collections.singletonList(square), "after Control+K the outline is not on the square"
                + " under the pointer");

            press(KeyEvent.VK_R, true);

            assertEquals(changedSince(before), Collections.singleton(square), "Control+R after Control+K");
            assertEquals(outlined(), Collections.singletonList(square), "the turn's redraw moved the outline");

            press(KeyEvent.VK_DELETE, false);

            assertEquals(changedSince(before), Collections.singleton(square), "Delete after Control+K");
            assertNull(componentAt(square), "Delete after Control+K left the square under the pointer");

            press(KeyEvent.VK_Z, true);
            press(KeyEvent.VK_Z, true);

            assertEquals(changedSince(before), Collections.emptySet(), "precondition: the edits were not taken back");
            assertEquals(outlined(), Collections.singletonList(square), "an undo moved the outline");
        }
    }

    /**
     * In the track editor, a scroll and then Control+R without a move turns the square that came under the pointer, which
     * wears the blue outline, and not the one that scrolled away.
     *
     * MUTATION: ask in the viewport's change listener in the autonomy editor only.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorAfterAScrollTheKeysChangeTheSquareUnderThePointer() throws Exception
    {
        openTheTrackEditor();
        makeRoomToScroll();

        TileKey square = inView(tile -> turns(tile) && turns(right(tile)));
        Map<TileKey, String> before = drawn();

        restOn(square);
        scroll();

        assertEquals(outlined(), Collections.singletonList(right(square)), "after a scroll the outline is on another square");

        press(KeyEvent.VK_R, true);

        assertEquals(changedSince(before), Collections.singleton(right(square)), "Control+R after a scroll");
        assertEquals(afterAMove(), right(square), "precondition: the pointer is on another square");
    }

    /**
     * In the track editor, squares copied, then a scroll and Control+V without a move: the scroll pastes nothing and lets
     * go of nothing, and the copy lands with its corner on the square that came under the pointer.  Select Everything
     * stays picked through a scroll too, and a scroll within one square outlines nothing again: on a large page with
     * everything picked that is slow.
     *
     * MUTATION: as the scroll claim's, and the copy lands where the pointer was; or hover on every scroll.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorACopySurvivesAScrollAndLandsUnderThePointer() throws Exception
    {
        openTheTrackEditor();
        makeRoomToScroll();

        TileKey first = inView(tile -> turns(tile) && turns(right(tile)));
        TileKey blank = inView(tile -> !tile.equals(first) && componentAt(right(tile)) == null
            && componentAt(right(right(tile))) == null);
        Map<TileKey, String> before = drawn();

        pick(first, right(first));
        press(KeyEvent.VK_C, true);
        restOn(blank);
        scroll();

        assertEquals(changedSince(before), Collections.emptySet(), "the scroll itself changed the page");
        assertEquals(editor.getSelection().size(), 2, "the scroll let go of the picked squares");

        press(KeyEvent.VK_V, true);

        assertEquals(changedSince(before), new HashSet<>(Arrays.asList(right(blank), right(right(blank)))),
            "Control+V after a scroll pasted elsewhere");
        assertEquals(drawn().get(right(blank)), before.get(first), "Control+V after a scroll pasted something else");

        Components.onTheEventThread(() ->
        {
            Object ops = Reflect.get(LayoutEditor.class, editor, "selectionOps");
            Reflect.call(ops.getClass(), ops, "selectAll");
            return null;
        });

        int all = editor.getSelection().size();

        scroll();

        assertEquals(editor.getSelection().size(), all, "a scroll let go of squares Select Everything picked");

        // What each square wears, forgotten: drawing any outline fills it again
        Map<?, ?> worn = (Map<?, ?>) Reflect.get(LayoutEditor.class, editor, "borderState");

        Components.onTheEventThread(() ->
        {
            worn.clear();
            view.setViewPosition(new Point(view.getViewPosition().x + 2, view.getViewPosition().y));
            return null;
        });
        Components.settle();

        assertEquals(worn.size(), 0, "a scroll within one square drew the outlines again");
    }

    /**
     * In the track editor, one square copied, then cut, each followed by a scroll and Control+V without a move: the scroll
     * puts nothing down, and the square lands on the one that came under the pointer.
     *
     * MUTATION: drop any of the three keys' calls for the square under the pointer.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorOneSquareHeldLandsUnderThePointerAfterAScroll() throws Exception
    {
        openTheTrackEditor();
        makeRoomToScroll();

        Map<TileKey, String> before = drawn();
        TileKey square = inView(tile -> turns(tile) && !before.get(tile).equals(before.get(right(tile))));

        for (int key : new int[] {KeyEvent.VK_C, KeyEvent.VK_X})
        {
            restOn(square);
            press(key, true);
            scroll();

            assertEquals(changedSince(before), Collections.emptySet(), "the scroll itself put the held square down");

            press(KeyEvent.VK_V, true);

            assertEquals(changedSince(before), new HashSet<>(key == KeyEvent.VK_C ? Arrays.asList(right(square))
                : Arrays.asList(square, right(square))), "Control+" + KeyEvent.getKeyText(key) + ", a scroll, Control+V");
            assertEquals(drawn().get(right(square)), before.get(square), "Control+V put something else down");

            press(KeyEvent.VK_Z, true);
            scrollBack();
        }
    }

    /**
     * In the track editor, a square dragged and then a box, each with the page scrolled before the button goes up: the
     * scroll drops, picks and ends nothing, and the button's release acts on the square then under the pointer.
     *
     * MUTATION: end the drag in `askWhereThePointerIs`, and the scroll drops the square.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorADragSurvivesAScroll() throws Exception
    {
        openTheTrackEditor();
        makeRoomToScroll();

        TileKey from = inView(this::turns);
        TileKey over = inView(tile -> !tile.equals(from) && componentAt(right(tile)) == null);
        Map<TileKey, String> before = drawn();

        LayoutLabel held = drag(from, over, 0);

        scroll();

        assertEquals(changedSince(before), Collections.emptySet(), "the scroll itself dropped the dragged square");
        assertEquals(outlined(), Collections.singletonList(right(over)), "the outline is not where the square would land");

        release(held);

        assertEquals(changedSince(before), new HashSet<>(Arrays.asList(from, right(over))), "the release after a scroll");
        assertEquals(drawn().get(right(over)), before.get(from), "the release after a scroll put something else down");

        press(KeyEvent.VK_Z, true);
        scrollBack();

        held = drag(from, over, InputEvent.SHIFT_DOWN_MASK);

        scroll();

        assertTrue(editor.getSelection().isEmpty(), "the scroll itself picked the squares of the box");

        release(held);

        assertTrue(editor.getSelection().contains(from.getX(), from.getY())
            && editor.getSelection().contains(over.getX() + 1, over.getY()), "the box did not reach from the square it"
            + " began on to the one under the pointer");
        assertEquals(changedSince(before), Collections.emptySet(), "the box changed the page");
    }

    /**
     * In the track editor, another page under a resting pointer: the outline is on the new page's square there, at once.
     *
     * MUTATION: as the scroll claim's; arriving on a page asks through the same listener.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorAnotherPageHasItsOwnSquareUnderThePointer() throws Exception
    {
        openTheTrackEditor();
        restOn(inView(this::turns));

        press(KeyEvent.VK_PLUS, false);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
            !PAGE.equals(editor.getMarklinLayout().getName())), 20000), "precondition: + changed no page");

        Components.settle();

        List<TileKey> atRest = outlined();

        assertEquals(atRest, Collections.singletonList(afterAMove()), "after a page switch the outline is not on the square"
            + " under the pointer");
    }

    /**
     * In the track editor, a text held where it lies: its picture covers the square under the pointer, and after a scroll
     * within the square and the button's release, Delete still takes it.
     *
     * MUTATION: drop `this.dragSource == null` from `askWhereThePointerIs`, and Delete does nothing.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorAHeldTextKeepsItsSquareThroughAScroll() throws Exception
    {
        openTheTrackEditor();
        makeRoomToScroll();

        showTheTexts();

        TileKey text = Components.onTheEventThread(() ->
        {
            for (org.traincontrol.base.LayoutDiagramComponent c : editor.getMarklinLayout().getAll())
            {
                TileKey each = new TileKey(PAGE, c.getX(), c.getY());
                LayoutLabel drawn = grid().getValueAt(c.getX(), c.getY());

                if (c.isText()) drawn.scrollRectToVisible(new java.awt.Rectangle(drawn.getSize()));
                if (c.isText() && grid().getContainer().isAncestorOf(editor.findComponentAt(middleOf(each)))) return each;
            }

            throw new AssertionError("precondition: no text in view on " + PAGE);
        });

        LayoutLabel held = drag(text, text, 0);

        assertNotNull(Reflect.get(LayoutEditor.class, editor, "captionGhost"), "precondition: the text is not held");
        assertNotEquals(editor.findComponentAt(resting).getParent(), grid().getContainer(), "precondition: the text's"
            + " picture is not under the pointer");

        Components.onTheEventThread(() ->
        {
            Point from = view.getViewPosition();
            view.setViewPosition(new Point(from.x + (from.x < 5 ? 5 : -5), from.y));
            assertNotEquals(view.getViewPosition(), from, "precondition: the page did not scroll");
            return null;
        });
        Components.settle();

        release(held);

        assertNotNull(componentAt(text), "precondition: the text let go of where it lies went");

        press(KeyEvent.VK_DELETE, false);

        assertNull(componentAt(text), "Delete did nothing over a text held through a scroll and let go of");
    }

    /**
     * In the track editor with the pointer gone from the squares (over another window, or outside), a redraw, a scroll or
     * a plain exit leaves no outline, and Delete, Control+R, X, C and V change nothing.
     *
     * MUTATION: have the keys ask `getLastHoveredLabel`, and the square the pointer left is changed.
     */
    @Test(timeOut = 120000)
    public void testInTheTrackEditorThePointerElsewhereLeavesTheKeysNothing() throws Exception
    {
        openTheTrackEditor();
        makeRoomToScroll();

        TileKey square = inView(this::turns);
        Map<TileKey, String> before = drawn();

        for (String how : new String[] {"a redraw", "a scroll", "an exit"})
        {
            restOn(square);

            LayoutLabel left = Components.onTheEventThread(() -> grid().getValueAt(square.getX(), square.getY()));

            Components.onTheEventThread(() -> { EditorWindow.pointAway(editor); return null; });

            if ("a redraw".equals(how)) redraw();
            else if ("a scroll".equals(how)) scroll();
            else Components.onTheEventThread(() ->
            {
                editor.receiveExitEvent(new MouseEvent(left, MouseEvent.MOUSE_EXITED, 0L, 0, -5000, 0, 0, false), left);
                return null;
            });

            Components.settle();

            assertEquals(outlined(), Collections.emptyList(), how + " with the pointer elsewhere left an outline");

            for (int key : new int[] {KeyEvent.VK_DELETE, KeyEvent.VK_R, KeyEvent.VK_C, KeyEvent.VK_X, KeyEvent.VK_V})
            {
                press(key, key != KeyEvent.VK_DELETE);

                assertEquals(changedSince(before), Collections.emptySet(), KeyEvent.getKeyText(key) + " after " + how
                    + " with the pointer elsewhere");
                assertFalse(editor.hasToolFlag(), KeyEvent.getKeyText(key) + " after " + how + " with the pointer elsewhere"
                    + " picked a square up");
            }

            scrollBack();
        }
    }

    /**
     * In the track editor, at every place in view, on a square, an address, a text or the edge, at both sizes: the square a
     * redraw or a scroll names is the one a move there names.
     *
     * MUTATION: have `squareAt` take a tile's text for the end of the squares, or count the padding as a square.
     */
    @Test(timeOut = 180000)
    public void testInTheTrackEditorTheSquareIsTheOneAMoveNamesEverywhere() throws Exception
    {
        openTheTrackEditor();
        showTheTexts();
        Components.onTheEventThread(() -> { editor.toggleAddresses(); return null; });

        try
        {
            for (int size : new int[] {30, 60})
            {
                Components.onTheEventThread(() -> { Reflect.set(LayoutEditor.class, editor, "size", size); return null; });
                redraw();

                Set<TileKey> named = Components.onTheEventThread(this::namedAsAMoveDoes);

                assertTrue(named.size() > 50, "precondition: only " + named.size() + " squares in view at size " + size);
            }
        }
        finally
        {
            Components.onTheEventThread(() -> { editor.toggleAddresses(); return null; });
        }
    }

    /** The squares named at every fifth pixel of the page in view, each checked against a move there. */
    private Set<TileKey> namedAsAMoveDoes() throws Exception
    {
        java.awt.Rectangle seen = grid().getContainer().getVisibleRect();
        Set<TileKey> out = new HashSet<>();

        for (int i = 0; i < seen.width / 5 * (seen.height / 5); i++)
        {
            Point place = new Point(seen.x + i % (seen.width / 5) * 5, seen.y + i / (seen.width / 5) * 5);

            EditorWindow.pointAt(editor, javax.swing.SwingUtilities.convertPoint(grid().getContainer(), place, editor));

            TileKey moved = hovered();

            Reflect.set(LayoutEditor.class, editor, "lastHoveredX", -1);
            Reflect.call(LayoutEditor.class, editor, "askWhereThePointerIs", false);

            assertEquals(hovered(), moved, "at " + place + " a redraw names another square than a move");

            if (moved != null) out.add(moved);
        }

        return out;
    }

    /** The track diagram editor on the same page, in place of the autonomy editor. */
    private void openTheTrackEditor() throws Exception
    {
        support.FrozenEditor.dispose(editor);
        panel = null;
        editor = frozen.render(frozen.pageOrFail(PAGE), false);
        Components.settle();
    }

    /** Text Labels on, or no text is drawn over the squares. */
    private void showTheTexts()
    {
        if (editor.getMarklinLayout().getEditHideText()) Components.onTheEventThread(() -> { editor.toggleText(); return null; });

        Components.settle();
    }

    private org.traincontrol.base.LayoutDiagramComponent componentAt(TileKey square)
    {
        return editor.getMarklinLayout().getComponent(square.getX(), square.getY());
    }

    private boolean turns(TileKey square)
    {
        return componentAt(square) != null && componentAt(square).getNumOrientations() > 1;
    }

    private static TileKey right(TileKey square)
    {
        return new TileKey(square.getPage(), square.getX() + 1, square.getY());
    }

    /** What stands on each square of the page and how it lies. */
    private Map<TileKey, String> drawn()
    {
        Map<TileKey, String> out = new HashMap<>();

        for (org.traincontrol.base.LayoutDiagramComponent c : editor.getMarklinLayout().getAll())
        {
            out.put(new TileKey(PAGE, c.getX(), c.getY()), c.getType() + " " + c.getOrientation());
        }

        return out;
    }

    /** The squares that stand otherwise than they did. */
    private Set<TileKey> changedSince(Map<TileKey, String> before)
    {
        Map<TileKey, String> now = drawn();
        Set<TileKey> out = new HashSet<>(before.keySet());

        out.addAll(now.keySet());
        out.removeIf(each -> java.util.Objects.equals(before.get(each), now.get(each)));

        return out;
    }

    private void pick(TileKey... squares)
    {
        Components.onTheEventThread(() ->
        {
            for (TileKey each : squares) editor.getSelection().toggle(each.getX(), each.getY());
            return null;
        });
    }

    /** The button pressed on one square and the pointer taken onto another, held there; the label pressed. */
    private LayoutLabel drag(TileKey from, TileKey to, int modifiers) throws Exception
    {
        restOn(from);

        LayoutLabel pressed = Components.onTheEventThread(() -> grid().getValueAt(from.getX(), from.getY()));

        Components.onTheEventThread(() -> { editor.beginDrag(button(pressed, MouseEvent.MOUSE_PRESSED, modifiers), pressed); return null; });
        restOn(to);
        Components.onTheEventThread(() -> { editor.updateDrag(button(pressed, MouseEvent.MOUSE_DRAGGED, modifiers), pressed); return null; });
        Components.settle();

        return pressed;
    }

    /** The button let go of where the pointer rests: the release goes to the square pressed. */
    private void release(LayoutLabel pressed)
    {
        Components.onTheEventThread(() -> { editor.endDrag(button(pressed, MouseEvent.MOUSE_RELEASED, 0), pressed); return null; });
        Components.settle();
    }

    private static MouseEvent button(LayoutLabel on, int id, int modifiers)
    {
        return new MouseEvent(on, id, 0L, modifiers | InputEvent.BUTTON1_DOWN_MASK, 3, 3, 1, false, MouseEvent.BUTTON1);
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

    /** By more than a square: down, or in the track editor, whose palette keeps the view tall, to the right. */
    private void scroll()
    {
        Point from = Components.onTheEventThread(view::getViewPosition);

        Components.onTheEventThread(() -> { view.setViewPosition(editor.isAutonomyMode() ? new Point(from.x, from.y + 40) : new Point(from.x + 40, from.y)); return null; });
        Components.settle();

        assertNotEquals(Components.onTheEventThread(view::getViewPosition), from, "precondition: the page did not scroll");
    }

    /** The page back where it was, the pointer in the window's corner. */
    private void scrollBack()
    {
        restAt(new Point(1, 1));
        Components.onTheEventThread(() -> { view.setViewPosition(new Point(0, 0)); return null; });
        Components.settle();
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
        Components.onTheEventThread(() -> { EditorWindow.pointAt(editor, place); return null; });
        Components.settle();
    }

    /** Where the pointer rests on a name or an address over what belongs to another square: the square a move names. */
    private TileKey restOnADrawnOver(Class<? extends Component> drawn)
    {
        return Components.onTheEventThread(() ->
        {
            for (Component c : grid().getContainer().getComponents())
            {
                for (int i = 0; drawn.isInstance(c) && i < c.getWidth() * c.getHeight(); i++)
                {
                    Point place = new Point(c.getX() + i % c.getWidth(), c.getY() + i / c.getWidth());

                    if (!c.contains(i % c.getWidth(), i / c.getWidth())
                        || !grid().getContainer().getVisibleRect().contains(place)) continue;

                    LayoutLabel other = drawn == AddressLabel.class ? stationNamedAt(place) : labelAt(place);

                    if (other == null) continue;

                    resting = javax.swing.SwingUtilities.convertPoint(grid().getContainer(), place, editor);
                    EditorWindow.pointAt(editor, resting);

                    if (hovered() != null && !hovered().equals(keyOf(other))) return hovered();
                }
            }

            throw new AssertionError("precondition: no " + drawn.getSimpleName() + " lies over another square's in view");
        });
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
        return Components.onTheEventThread(() ->
        {
            if (editor.isAutonomyMode()) return editor.hoveredSquare();

            int x = (int) Reflect.get(LayoutEditor.class, editor, "lastHoveredX");

            return x < 0 || !(boolean) Reflect.get(LayoutEditor.class, editor, "pointerOnGrid") ? null
                : new TileKey(editor.getMarklinLayout().getName(), x, (int) Reflect.get(LayoutEditor.class, editor, "lastHoveredY"));
        });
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
