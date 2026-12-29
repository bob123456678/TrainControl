package ui;

import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.Preference;
import java.awt.Frame;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.layouteditor.LayoutEditorAddressPopup;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.DiskState;
import support.Display;
import support.EditorWindow;
import support.Mouse;
import support.Narrowed;
import support.PageWindow;
import support.Questions;
import support.Reflect;
import support.Settle;
import support.Teardown;

/**
 * The track diagram editor, driven as the user drives it: the Edit button, the pointer over a square, the keys, the
 * right-click menu, clicks and drags, and the answers given to its dialogs.
 *
 * Each claim reads its outcome from one of three places: the page file written by Save and read back by a fresh
 * parser, the editor's undo stack as its own menu shows it, or the page the window holds after the editor closes.
 *
 * ON THE SINGLE-SWITCH RAILWAY, in a sandbox.  The page is one row of track with a turnout at 5,3 (see the scenario's
 * README).  Every claim reads the square it is about from the file before it acts, and the claims that save each work
 * on their own square, so they do not depend on the order they run in.
 */
public class testTheTrackEditorByHand
{
    private static final String PAGE = "1 - Junction";

    /** The turnout, accessory 1 */
    private static final int SWITCH_X = 5, SWITCH_Y = 3;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static boolean lastEditorWasAutonomy;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the editor is a window, and its squares take the mouse");

        support.FrozenEditor frozen = support.FrozenEditor.window("single-switch");

        sandbox = frozen.sandbox;
        model = frozen.model;
        ui = frozen.ui;

        // The Edit button opens whichever editor was used last; these claims are about the track editor.  Set, and put
        // back, in this run's own preference node.
        lastEditorWasAutonomy = TrainControlUI.getPrefs().getBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);

        TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, lastEditorWasAutonomy);
        }
        finally
        {
            Teardown.close(sandbox, model, ui);
        }
    }

    /** An editor a failed claim left open is closed without saving, so the next claim opens its own. */
    @AfterMethod(alwaysRun = true)
    public void closeWhatIsLeft() throws Exception
    {
        Mouse.closeMenus();

        Components.run(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing()) window.dispose();
            }
        });

        EditorWindow.cancel(editorOpen());

        Components.waitFor(this::editButtonIsBack, 30000);
    }

    // ---------------------------------------------------------------- the keys

    /**
     * Control+R over a square turns it a quarter, and Save writes the new heading.
     *
     * MUTATION: drop Control+R's `rotate` call and the square is not turned.
     */
    @Test
    public void testControlRTurnsTheSquareUnderThePointer() throws Exception
    {
        int was = saved().getComponent(SWITCH_X, SWITCH_Y).getOrientation();
        int turns = saved().getComponent(SWITCH_X, SWITCH_Y).getNumOrientations();

        LayoutEditor editor = open();

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        key(editor, KeyEvent.VK_R, true);

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getOrientation(), (was + 1) % turns,
            "Control+R did not turn the turnout under the pointer");

        save(editor);

        assertEquals(saved().getComponent(SWITCH_X, SWITCH_Y).getOrientation(), (was + 1) % turns,
            "the turn was not in the page file after Save");
    }

    /**
     * A page window open on the page the editor edits draws the edit after Save as a new window of the page does: the
     * turnout turned with Control+R and a straight put on an empty square, both done to the page object the window
     * holds (FR-216).
     *
     * MUTATION: in `LayoutPopupWindow.sameSquares`, compare `page` with `this.layout` (`TrainControlUI.sameText`) instead
     * of `drawnText`, and the window keeps its old drawing.
     */
    @Test(timeOut = 200000)
    public void testAPageWindowOnThePageShowsTheEditAfterSave() throws Exception
    {
        final int addX = 2, addY = 2;

        int was = saved().getComponent(SWITCH_X, SWITCH_Y).getOrientation();

        final LayoutPopupWindow window = PageWindow.open(ui);
        LayoutPopupWindow fresh = null;

        try
        {
            Components.settle();

            final LayoutEditor editor = open();

            assertNull(editor.getMarklinLayout().getComponent(addX, addY), "the square for the straight is not empty");

            Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));
            key(editor, KeyEvent.VK_R, true);
            assertNotEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getOrientation(), was,
                "Control+R did not turn the turnout");

            Mouse.click(Components.find(editor, LayoutLabel.class, label -> editor.getGridX(label) == -1
                && label.getComponent() != null
                && label.getComponent().getType() == LayoutDiagramComponent.componentType.STRAIGHT));
            Mouse.click(square(editor, addX, addY));
            assertNotNull(editor.getMarklinLayout().getComponent(addX, addY), "the straight was not put down");

            save(editor);
            Settle.theDiagram(ui);
            Components.settle();
            Components.drain(10);

            // A new window of the page, as a restart would draw it
            fresh = PageWindow.open(ui);
            Components.settle();

            for (int[] at : new int[][] {{SWITCH_X, SWITCH_Y}, {addX, addY}})
            {
                int[] drawn = picture(fresh, fresh, at[0], at[1]);

                assertNotNull(drawn, "a new window of the page has no square at " + at[0] + "," + at[1]);
                assertTrue(Arrays.equals(picture(window, fresh, at[0], at[1]), drawn),
                    "the page window open during the edit draws " + at[0] + "," + at[1] + " as before the edit, while"
                    + " a new window of the page draws the edit");
            }
        }
        finally
        {
            PageWindow.close(fresh);
            PageWindow.close(window);
        }
    }

    /** The picture `window` draws on the cell where `reference` draws the square at x,y; null where it has none. */
    private static int[] picture(final LayoutPopupWindow window, final LayoutPopupWindow reference, final int x, final int y)
    {
        return Components.onTheEventThread(() ->
        {
            LayoutLabel there = Components.find(reference, LayoutLabel.class, each -> each.getComponent() != null
                && each.getComponent().getX() == x && each.getComponent().getY() == y);

            if (there == null) return null;

            int[] cell = ((LayoutGrid) Reflect.get(LayoutPopupWindow.class, reference, "grid")).getCoordinates(there);
            LayoutGrid grid = (LayoutGrid) Reflect.get(LayoutPopupWindow.class, window, "grid");
            LayoutLabel l = grid.getValueAt(cell[0], cell[1]);

            return l == null || l.getWidth() <= 0 || l.getHeight() <= 0 ? null : support.Pixels.asPainted(l);
        });
    }

    /**
     * Control+Z takes the last edit back and Control+Y does it again, and the editor's own menu shows the stack.
     * Discarded, the file is as it was.
     *
     * MUTATION: make Control+Z call `redo`, or Control+Y call `undo`, and the heading is wrong after the key; leave the
     * menu's Undo always on and the untouched editor offers it.
     */
    @Test
    public void testControlZTakesItBackAndControlYDoesItAgain() throws Exception
    {
        int was = saved().getComponent(SWITCH_X, SWITCH_Y).getOrientation();

        LayoutEditor editor = open();

        assertFalse(enabled(editor, SWITCH_X, SWITCH_Y, I18n.t("ui.undo")),
            "Undo was offered by an editor nobody had touched");

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        key(editor, KeyEvent.VK_R, true);

        int turned = editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getOrientation();

        assertNotEquals(turned, was, "Control+R did nothing, so the undo below has nothing to undo");

        assertTrue(enabled(editor, SWITCH_X, SWITCH_Y, I18n.t("ui.undo")), "after an edit the menu offers no Undo");
        assertFalse(enabled(editor, SWITCH_X, SWITCH_Y, I18n.t("ui.redo")), "Redo was offered with nothing undone");

        key(editor, KeyEvent.VK_Z, true);

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getOrientation(), was,
            "Control+Z did not put the heading back");

        assertFalse(enabled(editor, SWITCH_X, SWITCH_Y, I18n.t("ui.undo")), "the one edit was undone, yet Undo is on");
        assertTrue(enabled(editor, SWITCH_X, SWITCH_Y, I18n.t("ui.redo")), "after an undo the menu offers no Redo");

        key(editor, KeyEvent.VK_Y, true);

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getOrientation(), turned,
            "Control+Y did not do the turn again");

        discard(editor);

        assertEquals(saved().getComponent(SWITCH_X, SWITCH_Y).getOrientation(), was,
            "a discarded edit reached the page file");

        assertEquals(model.getLayout(PAGE).getComponent(SWITCH_X, SWITCH_Y).getOrientation(), was,
            "after a discard the window still holds the turned square");
    }

    /**
     * Delete takes the square under the pointer, Control+Z brings it back, and a second Delete saved leaves it gone from
     * the file.
     *
     * MUTATION: drop the Delete key's `delete` of the hovered square and the square stays.
     */
    @Test
    public void testDeleteTakesTheSquareUnderThePointer() throws Exception
    {
        final int x = 2, y = 3;

        LayoutDiagramComponent.componentType was = saved().getComponent(x, y).getType();

        LayoutEditor editor = open();

        Mouse.enter(square(editor, x, y));

        key(editor, KeyEvent.VK_DELETE, false);

        assertNull(editor.getMarklinLayout().getComponent(x, y), "Delete left the square under the pointer");

        key(editor, KeyEvent.VK_Z, true);

        assertNotNull(editor.getMarklinLayout().getComponent(x, y), "Control+Z did not bring the square back");
        assertEquals(editor.getMarklinLayout().getComponent(x, y).getType(), was, "it came back as something else");

        Mouse.enter(square(editor, x, y));

        key(editor, KeyEvent.VK_DELETE, false);

        save(editor);

        assertNull(saved().getComponent(x, y), "the deleted square is still in the page file");
    }

    /**
     * With squares picked by shift-clicking them, Delete takes those and leaves the one under the pointer.
     *
     * MUTATION: make the Delete key skip its selection branch, and the hovered square goes while the picked stay.
     */
    @Test
    public void testDeleteTakesThePickedSquaresNotTheOneUnderThePointer() throws Exception
    {
        LayoutEditor editor = open();

        Mouse.click(square(editor, 5, 2), MouseEvent.BUTTON1, 1, InputEvent.SHIFT_DOWN_MASK);
        Mouse.click(square(editor, 7, 2), MouseEvent.BUTTON1, 1, InputEvent.SHIFT_DOWN_MASK);

        assertEquals(editor.getSelection().size(), 2, "shift-clicking two squares did not pick them");

        Mouse.enter(square(editor, 0, 3));

        key(editor, KeyEvent.VK_DELETE, false);

        assertNull(editor.getMarklinLayout().getComponent(5, 2), "a picked square survived Delete");
        assertNull(editor.getMarklinLayout().getComponent(7, 2), "a picked square survived Delete");
        assertNotNull(editor.getMarklinLayout().getComponent(0, 3),
            "Delete took the square under the pointer although squares were picked");

        assertTrue(editor.getSelection().isEmpty(), "the picked squares are still picked after they were deleted");

        discard(editor);

        assertNotNull(saved().getComponent(5, 2), "a discarded delete reached the page file");
    }

    /**
     * With two squares picked, Control+R turns both and leaves the one under the pointer; one Control+Z turns both back,
     * as Copy, Cut and Delete act on the selection when there is one.
     *
     * MUTATION: make the Control+R key skip its selection branch, and the hovered turnout turns while the picked stay.
     */
    @Test
    public void testControlRTurnsThePickedSquaresNotTheOneUnderThePointer() throws Exception
    {
        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        List<LayoutDiagramComponent> picked = new java.util.ArrayList<>();

        for (LayoutDiagramComponent c : page.getAll())
        {
            if (c.getNumOrientations() > 1 && !(c.getX() == SWITCH_X && c.getY() == SWITCH_Y) && picked.size() < 2)
            {
                picked.add(c);
            }
        }

        assertEquals(picked.size(), 2, "precondition: " + PAGE + " has no two other squares that turn");

        java.util.Map<String, Integer> was = headings(page);

        for (LayoutDiagramComponent c : picked)
        {
            Mouse.click(square(editor, c.getX(), c.getY()), MouseEvent.BUTTON1, 1, InputEvent.SHIFT_DOWN_MASK);
        }

        assertEquals(editor.getSelection().size(), 2, "shift-clicking two squares did not pick them");

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        key(editor, KeyEvent.VK_R, true);

        for (LayoutDiagramComponent c : picked)
        {
            LayoutDiagramComponent now = editor.getMarklinLayout().getComponent(c.getX(), c.getY());

            assertEquals(now.getOrientation(), (was.get(c.getX() + "," + c.getY()) + 1) % now.getNumOrientations(),
                "Control+R did not turn the picked square at " + c.getX() + "," + c.getY());
        }

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getOrientation(),
            (int) was.get(SWITCH_X + "," + SWITCH_Y),
            "Control+R turned the square under the pointer although squares were picked");

        key(editor, KeyEvent.VK_Z, true);

        assertEquals(headings(editor.getMarklinLayout()), was, "one Control+Z did not turn both picked squares back");

        discard(editor);
    }

    /**
     * Control+T asks for the square's text, and the text typed is written to the file.
     *
     * MUTATION: drop `lc.setLabel(newText)` and nothing is written.
     */
    @Test
    public void testControlTWritesTheTextTyped() throws Exception
    {
        final int x = 4, y = 3;

        LayoutEditor editor = open();

        Mouse.enter(square(editor, x, y));

        try (Answering answering = Answering.start(message -> Answering.type("Up Line")))
        {
            key(editor, KeyEvent.VK_T, true);

            assertTrue(answering.awaitAsked(1, 10000), "Control+T asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("layout.ui.promptEnterTileLabel"));
        }

        Components.settle();

        assertEquals(editor.getMarklinLayout().getComponent(x, y).getLabel(), "Up Line");

        assertTrue(editor.canUndo(), "the text was not an undoable edit");

        save(editor);

        assertEquals(saved().getComponent(x, y).getLabel(), "Up Line", "the text did not reach the page file");
    }

    /**
     * Canceling the text question changes nothing, and leaves nothing to undo.
     *
     * MUTATION: take the undo snapshot whatever the answer, and a canceled question leaves an undo step behind.
     */
    @Test
    public void testControlTCancelledChangesNothing() throws Exception
    {
        final int x = 6, y = 3;

        String was = saved().getComponent(x, y).getLabel();

        LayoutEditor editor = open();

        Mouse.enter(square(editor, x, y));

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            key(editor, KeyEvent.VK_T, true);

            assertTrue(answering.awaitAsked(1, 10000), "Control+T asked nothing");
        }

        Components.settle();

        assertEquals(editor.getMarklinLayout().getComponent(x, y).getLabel(), was, "a cancelled question wrote text");

        assertFalse(editor.canUndo(), "a cancelled question left an undo step");
    }

    /**
     * Control+A asks for the turnout's address in the address popup, and the address typed is written to the file.
     *
     * MUTATION: drop the `setLogicalAddress` call on OK and the address stays.
     */
    @Test
    public void testControlAGivesTheTurnoutTheAddressTyped() throws Exception
    {
        LayoutEditor editor = open();

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        try (Answering answering = Answering.start(message -> Answering.type("37")))
        {
            key(editor, KeyEvent.VK_A, true);

            assertTrue(answering.awaitAsked(1, 10000), "Control+A asked nothing");

            assertTrue(answering.asked().get(0).contains(I18n.t("layout.ui.helpAccessoryAddressRange")),
                "the question was not the accessory address popup: " + answering.asked());
        }

        Components.settle();

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), 37);

        save(editor);

        assertEquals(saved().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), 37,
            "the address did not reach the page file");
    }

    /**
     * The address field keeps only digits: a letter typed among them is taken out as the key is let go.
     *
     * MUTATION: drop the popup field's key-released filter and the letter stays, so OK fails to read a number.
     */
    @Test
    public void testTheAddressFieldTakesOnlyDigits() throws Exception
    {
        LayoutEditor editor = open();

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        key(editor, KeyEvent.VK_A, true);

        assertTrue(Components.waitFor(() -> addressField() != null, 10000), "Control+A opened no address popup");

        final JTextField field = addressField();

        String left = Components.onTheEventThread(() ->
        {
            field.setText("4x2");

            field.dispatchEvent(new KeyEvent(field, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0,
                KeyEvent.VK_2, '2'));

            return field.getText();
        });

        assertEquals(left, "42", "the letter typed into the address was kept");

        Components.press(Components.find(SwingUtilities.getWindowAncestor(field), AbstractButton.class,
            b -> I18n.t("ui.ok").equals(b.getText())));

        Components.waitFor(() -> addressField() == null, 10000);

        Components.settle();

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), 42);
    }

    /**
     * Canceling the address popup changes nothing and leaves nothing to undo.
     *
     * MUTATION: treat every answer but the close box as OK (`result != CLOSED_OPTION`), and Cancel leaves an undo step.
     */
    @Test
    public void testControlACancelledChangesNothing() throws Exception
    {
        int was = saved().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress();

        LayoutEditor editor = open();

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            key(editor, KeyEvent.VK_A, true);

            assertTrue(answering.awaitAsked(1, 10000), "Control+A asked nothing");
        }

        Components.settle();

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), was);

        assertFalse(editor.canUndo(), "a cancelled address left an undo step");
    }

    /**
     * The address box's arrows and the Up and Down keys step the turnout's address by one, from nothing typed to 1, and
     * stop at 1 and at the top of the protocol picked, 320 for MM2 and 2048 for DCC (FR-333).
     *
     * MUTATION: drop the cap at `highest()` in `LayoutEditorAddressPopup.step`, and Up from 320 on MM2 gives 321.
     */
    @Test
    public void testTheAddressArrowsStepWithinTheProtocolsRange() throws Exception
    {
        final java.awt.Window popup = editAddressOfTheSwitch(false);

        assertEquals(stepped(addressField(), "MM2", "+", "-1", "+1", "u2", "d3", "+319", "+320", "u320", "-320"),
            " 1 1 2 3 2 320 320 320 319", "the arrows and keys on MM2");
        assertEquals(stepped(addressField(), "DCC", "+320", "u2047", "+2048", "u2048", "d2048", "d1"),
            " 321 2048 2048 2048 2047 1", "the arrows and keys on DCC");

        cancelTheAddress(popup);
    }

    /**
     * The address number stands as far in from its box's left edge as a plain box's text does, as in the other boxes
     * with arrows (OB-585).
     *
     * MUTATION: take the left inset off the address field's border in the `LayoutEditorAddressPopup` constructor, and
     * this fails.
     */
    @Test
    public void testTheAddressNumberHasAPlainBoxsLeftInset() throws Exception
    {
        final java.awt.Window popup = editAddressOfTheSwitch(false);
        final JTextField field = addressField();

        int[] got = Components.onTheEventThread(() ->
        {
            field.setCaretPosition(0);
            try
            {
                return new int[] {SwingUtilities.convertPoint(field, field.modelToView(0).x, 0,
                    SwingUtilities.getAncestorOfClass(javax.swing.JSpinner.class, field)).x,
                    new JTextField().getInsets().left};
            }
            catch (javax.swing.text.BadLocationException e)
            {
                throw new IllegalStateException(e);
            }
        });
        assertTrue(got[1] > 0, "precondition: a plain box's text starts at its edge");
        assertEquals(got[0], got[1], "the address starts " + got[0] + " px in from its box's edge, a plain box's text "
            + got[1] + " px");

        cancelTheAddress(popup);
    }

    /**
     * Control+A over a switch showing its tooltip opens Edit Address with no tooltip left over it, where it hid the box
     * (OB-584).
     *
     * MUTATION: drop the hierarchy listener from `HoverTooltips.install`, and the switch's tooltip stays over the box.
     */
    @Test
    public void testControlAClosesTheSquaresTooltip() throws Exception
    {
        final java.awt.Window popup = editAddressOfTheSwitch(true);
        assertTrue(Components.waitFor(() -> !Mouse.aTooltipShows(), 5000),
            "the switch's tooltip stayed over Edit Address");

        cancelTheAddress(popup);
    }

    /**
     * Control+A over a switch before its tooltip shows: the tooltip still waiting out its delay does not pop up over
     * Edit Address once it opens (OB-584).
     *
     * MUTATION: in `HoverTooltips.install`, toggle `setEnabled(false)` and `setEnabled(true)` instead of
     * `mousePressed(null)`, and the tooltip shows over the box.
     */
    @Test
    public void testATipPendingAsAWindowOpensStaysAway() throws Exception
    {
        final javax.swing.ToolTipManager tips = javax.swing.ToolTipManager.sharedInstance();
        final LayoutLabel square = square(open(), SWITCH_X, SWITCH_Y);
        Mouse.enter(square);
        final long entered = System.currentTimeMillis();

        // The pointer comes to rest on the square, which starts the tooltip's delay, as Mouse.restForItsTooltip does
        Components.run(() ->
        {
            tips.mouseEntered(new MouseEvent(square, MouseEvent.MOUSE_ENTERED, entered, 0, 5, 5, 0, false));
            tips.mouseMoved(new MouseEvent(square, MouseEvent.MOUSE_MOVED, entered, 0, 5, 5, 0, false));
        });
        key(editorOpen(), KeyEvent.VK_A, true);
        assertTrue(Components.waitFor(() -> addressField() != null, 10000), "no address popup");
        final java.awt.Window popup = SwingUtilities.getWindowAncestor(addressField());
        final long opened = System.currentTimeMillis() - entered;

        try
        {
            assertTrue(opened < tips.getInitialDelay(), "precondition: Edit Address took " + opened + " ms to open, past"
                + " the tooltip's delay");
            assertFalse(Components.waitFor(Mouse::aTooltipShows, 1000),
                "the switch's tooltip, waiting out its delay as Control+A was pressed, showed over Edit Address");
        }
        finally
        {
            cancelTheAddress(popup);
        }
    }

    /** Control+A over the switch, its tooltip showing first where asked; the Edit Address window it opens. */
    private static java.awt.Window editAddressOfTheSwitch(boolean tip) throws Exception
    {
        LayoutLabel square = square(open(), SWITCH_X, SWITCH_Y);
        Mouse.enter(square);
        if (tip) assertTrue(Mouse.restForItsTooltip(square), "precondition: the switch shows no tooltip");
        key(editorOpen(), KeyEvent.VK_A, true);
        assertTrue(Components.waitFor(() -> addressField() != null, 10000), "no address popup");
        return SwingUtilities.getWindowAncestor(addressField());
    }

    private static void cancelTheAddress(java.awt.Window popup)
    {
        Components.press(Components.find(popup, AbstractButton.class, b -> I18n.t("ui.cancel").equals(b.getText())));
        assertTrue(Components.waitFor(() -> addressField() == null, 10000), "Cancel did not close the popup");
    }

    /**
     * A three-way switch is two decoders, at its address and the next, so its arrows stop one short of the top: 319 on
     * MM2 and 2047 on DCC (FR-333).
     *
     * MUTATION: `refusalOf` asks `Accessory.isValidLogicalAddress` instead of the square, and the arrows reach 320.
     */
    @Test
    public void testAThreeWaysArrowsStopOneShortOfTheTop() throws Exception
    {
        final LayoutDiagramComponent threeWay = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SWITCH_THREE, 0, 0, 0, 0, 1, 2,
            org.traincontrol.base.Accessory.accessoryDecoderType.MM2);

        JTextField field = Components.find(Components.onTheEventThread(() -> new LayoutEditorAddressPopup(threeWay, ui)),
            JTextField.class, JTextField::isVisible);

        assertEquals(stepped(field, "MM2", "+318", "+319", "u319") + stepped(field, "DCC", "+2046", "+2047", "u2047"),
            " 319 319 319 2047 2047 2047", "the three-way's arrows");
    }

    /**
     * A sensor's box has the arrows too, and they stop at 1 and at 65535, the highest s88 contact a station's sensor
     * message can carry (FR-333).
     *
     * MUTATION: a sensor's top at `Integer.MAX_VALUE` in `LayoutEditorAddressPopup.highest`, and Up from 65535 gives
     * 65536.
     */
    @Test
    public void testASensorsArrowsStopAtBothEndsOfItsRange() throws Exception
    {
        LayoutEditor editor = open();

        assertTrue(editor.getMarklinLayout().getComponent(3, 3).isFeedback(), "the square is not a sensor");

        Mouse.enter(square(editor, 3, 3));
        key(editor, KeyEvent.VK_A, true);
        assertTrue(Components.waitFor(() -> addressField() != null, 10000), "no address popup");

        assertEquals(stepped(addressField(), null, "+", "-1", "d1", "u2", "+65534", "+65535", "u65535", "d65535",
            "-99999"), " 1 1 1 3 65535 65535 65535 65534 65535", "the sensor's arrows and keys");

        given(null, field -> pressIn(field, I18n.t("ui.cancel")));
    }

    /**
     * OK on an address the square cannot take says why and brings the same popup back with what was typed and the
     * protocol picked, for each kind: nothing, not a number, 0, over MM2's 320, over DCC's 2048, and a sensor's
     * negative contact.  Cancel then leaves the address and the undo stack alone, and an address put right is taken
     * (FR-333).
     *
     * MUTATION: `LayoutEditorAddressPopup.ask` returns true on the first OK whatever was typed, and the popup is not
     * shown again.
     */
    @Test
    public void testAnAddressTheSquareCannotTakeIsAskedAgain() throws Exception
    {
        final int sensorX = 3, sensorY = 3;

        Object[][] cases = {
            {SWITCH_X, SWITCH_Y, "MM2", "", I18n.t("layout.ui.addressNotANumber")},
            {SWITCH_X, SWITCH_Y, "MM2", "4x2", I18n.t("layout.ui.addressNotANumber")},
            {SWITCH_X, SWITCH_Y, "MM2", "0", I18n.f("layout.ui.addressOutOfRange", 0, "MM2", 320)},
            {SWITCH_X, SWITCH_Y, "MM2", "321", I18n.f("layout.ui.addressOutOfRange", 321, "MM2", 320)},
            {SWITCH_X, SWITCH_Y, "DCC", "2049", I18n.f("layout.ui.addressOutOfRange", 2049, "DCC", 2048)},
            {sensorX, sensorY, null, "-5", I18n.t("acc.invalidAddressPositive")}};

        LayoutEditor editor = open();

        for (Object[] c : cases)
        {
            int x = (Integer) c[0], y = (Integer) c[1];
            int was = editor.getMarklinLayout().getComponent(x, y).getLogicalAddress();

            List<String> again = askedTwice(editor, x, y, (String) c[2], (String) c[3], null);

            assertEquals(again.subList(0, 2), Arrays.asList(c[4], c[3] + "|" + c[2]), "\"" + c[3] + "\" was not refused"
                + " and asked again as typed: " + again);

            assertEquals(editor.getMarklinLayout().getComponent(x, y).getLogicalAddress(), was, "\"" + c[3] + "\"");
            assertFalse(editor.canUndo(), "a refused, then cancelled, address left an undo step");
        }

        askedTwice(editor, SWITCH_X, SWITCH_Y, "MM2", "321", "44");

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), 44,
            "the address put right was not taken");

        discard(editor);
    }

    /**
     * Escape on the address popup, and closing its window when it is shown again after a refusal, take nothing typed
     * and leave nothing to undo.  The refusal is a warning titled as the popup (FR-333).
     *
     * MUTATION: `LayoutEditorAddressPopup.ask` loops while the answer is `!= 1` (anything but Cancel is OK), and Escape
     * takes the 77 typed.
     */
    @Test
    public void testEscapeAndClosingTheAddressPopupTakeNothing() throws Exception
    {
        LayoutEditor editor = open();
        int was = editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress();

        Components.run(() -> EditorWindow.pointAt(editor, square(editor, SWITCH_X, SWITCH_Y)));
        key(editor, KeyEvent.VK_A, true);
        given("77", field -> field.dispatchEvent(new KeyEvent(field, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
            KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED)));
        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), was,
            "Escape took the address typed");

        key(editor, KeyEvent.VK_A, true);
        given("321", field ->
        {
            pressIn(field, "MM2");
            pressIn(field, WrappingOptionPaneUI.OK_CANCEL_OPTS[0]);
        });
        assertEquals(refusalAnswered(), I18n.t("layout.ui.editAddress") + "|" + javax.swing.JOptionPane.WARNING_MESSAGE
            + "|" + I18n.f("layout.ui.addressOutOfRange", 321, "MM2", 320), "the refusal");

        given("78", field -> SwingUtilities.getWindowAncestor(field).dispatchEvent(new java.awt.event.WindowEvent(
            SwingUtilities.getWindowAncestor(field), java.awt.event.WindowEvent.WINDOW_CLOSING)));
        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), was,
            "closing the window took the address typed");
        assertFalse(editor.canUndo(), "Escape or closing the window left an undo step");
    }

    /** Each kind of square Control+A is tried over, and whether double-click and the right-click menu edit its address. */
    @DataProvider
    public static Object[][] squares()
    {
        return new Object[][] {{LayoutDiagramComponent.componentType.STRAIGHT, false},
            {LayoutDiagramComponent.componentType.SWITCH_LEFT, true}, {LayoutDiagramComponent.componentType.SIGNAL, true},
            {LayoutDiagramComponent.componentType.UNCOUPLER, true}, {LayoutDiagramComponent.componentType.FEEDBACK, true}};
    }

    /**
     * Control+A opens Edit Address only over a square whose address double-click and the right-click menu edit: over a
     * plain track it asks nothing and leaves no undo step (FR-333).
     *
     * MUTATION: drop `lc.isClickable()` from `LayoutEditor.editAddress`, and Control+A over a straight asks an address.
     */
    @Test(dataProvider = "squares")
    public void testControlAEditsAnAddressOnlyWhereTheSquareHasOne(LayoutDiagramComponent.componentType type,
        boolean asks) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("FR-333", 12, 6, null, null);

        page.addComponent(type, 3, 2, 0, 0, 1, 2, org.traincontrol.base.Accessory.accessoryDecoderType.MM2, null);

        LayoutEditor editor = anEditorOf(page);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.cancel"))))
        {
            Mouse.enter(square(editor, 3, 2));
            key(editor, KeyEvent.VK_A, true);

            assertEquals(answering.awaitAsked(1, asks ? 10000 : 2000), asks, type + " asked " + answering.asked());
            assertFalse(editor.canUndo(), type + " left an undo step");
        }
        finally
        {
            dispose(editor);
        }
    }

    /**
     * Control+L hides the text labels and shows them again, and the Text Labels box says which.
     *
     * MUTATION: drop the Control+L branch and neither the box nor the page changes.
     */
    @Test
    public void testControlLHidesAndShowsTheText() throws Exception
    {
        LayoutEditor editor = open();

        final JCheckBox box = (JCheckBox) Components.withText(editor, I18n.t("layout.ui.textLabels"));

        assertNotNull(box, "there is no Text Labels box");

        // Read from the page, not from the box: the box can disagree with the page when the editor opens (see
        // testTheTextLabelsBoxAgreesWithThePageAfterTheAutonomyEditor)
        boolean hidden = editor.getMarklinLayout().getEditHideText();

        key(editor, KeyEvent.VK_L, true);

        assertEquals(editor.getMarklinLayout().getEditHideText(), !hidden, "Control+L did not change what is drawn");
        assertEquals(box.isSelected(), hidden, "the Text Labels box does not say what Control+L did");

        key(editor, KeyEvent.VK_L, true);

        assertEquals(editor.getMarklinLayout().getEditHideText(), hidden, "a second Control+L did not put it back");
        assertEquals(box.isSelected(), !hidden, "the Text Labels box does not say what the second Control+L did");
    }

    /**
     * The Text Labels box does what Control+L does.
     *
     * MUTATION: make the box's handler do nothing and the page's text setting stays.
     */
    @Test
    public void testTheTextLabelsBoxHidesTheText() throws Exception
    {
        LayoutEditor editor = open();

        final AbstractButton box = Components.withText(editor, I18n.t("layout.ui.textLabels"));

        boolean hidden = editor.getMarklinLayout().getEditHideText();

        Components.press(box);
        Components.settle();

        assertEquals(editor.getMarklinLayout().getEditHideText(), !hidden, "the Text Labels box changed nothing");
        assertEquals(box.isSelected(), hidden);

        Components.press(box);
        Components.settle();

        assertEquals(editor.getMarklinLayout().getEditHideText(), hidden);
    }

    // ---------------------------------------------------------------- the right-click menu

    /**
     * Rotate on the square's right-click menu turns it, and Save writes it.
     *
     * MUTATION: drop the item's `rotate` call, or the square's click listener, and nothing turns.
     */
    @Test
    public void testRightClickRotateTurnsTheSquare() throws Exception
    {
        final int x = 8, y = 3;

        int was = saved().getComponent(x, y).getOrientation();
        int turns = saved().getComponent(x, y).getNumOrientations();

        LayoutEditor editor = open();

        choose(editor, x, y, I18n.t("ui.rotate"));

        save(editor);

        assertEquals(saved().getComponent(x, y).getOrientation(), (was + 1) % turns,
            "Rotate on the menu did not turn the buffer stop in the file");
    }

    /**
     * Undo and Redo on the menu walk the undo stack: Undo puts the turn back, Redo does it again.
     *
     * MUTATION: swap the two items' actions and the heading is wrong after each.
     */
    @Test
    public void testRightClickUndoAndRedoWalkTheStack() throws Exception
    {
        final int x = 7, y = 3;

        int was = model.getLayout(PAGE).getComponent(x, y).getOrientation();

        LayoutEditor editor = open();

        choose(editor, x, y, I18n.t("ui.rotate"));

        int turned = editor.getMarklinLayout().getComponent(x, y).getOrientation();

        assertNotEquals(turned, was, "Rotate did nothing, so there is nothing to undo");

        choose(editor, x, y, I18n.t("ui.undo"));

        assertEquals(editor.getMarklinLayout().getComponent(x, y).getOrientation(), was, "Undo did not take it back");

        choose(editor, x, y, I18n.t("ui.redo"));

        assertEquals(editor.getMarklinLayout().getComponent(x, y).getOrientation(), turned, "Redo did not do it again");

        discard(editor);
    }

    /**
     * Delete on the menu takes the square, and Save writes it gone.
     *
     * MUTATION: drop the item's `delete` call and the square stays.
     */
    @Test
    public void testRightClickDeleteTakesTheSquare() throws Exception
    {
        final int x = 6, y = 2;

        assertNotNull(saved().getComponent(x, y), "the sensor to delete is not there");

        LayoutEditor editor = open();

        choose(editor, x, y, I18n.t("ui.delete"));

        save(editor);

        assertNull(saved().getComponent(x, y), "Delete on the menu left the square in the file");
    }

    /**
     * Edit Text Label on the menu asks for the text and writes it.
     *
     * MUTATION: drop the item's `editText` call and nothing is asked; drop `lc.setLabel(newText)` and nothing is written.
     */
    @Test
    public void testRightClickEditTextLabelWritesTheText() throws Exception
    {
        final int x = 1, y = 3;

        LayoutEditor editor = open();

        try (Answering answering = Answering.start(message -> Answering.type("West End")))
        {
            choose(editor, x, y, I18n.t("layout.ui.editTextLabel"));

            assertTrue(answering.awaitAsked(1, 10000), "Edit Text Label asked nothing");
        }

        Components.settle();

        save(editor);

        assertEquals(saved().getComponent(x, y).getLabel(), "West End");
    }

    /**
     * The menu names the square's address, and its item asks for a new one and writes it.
     *
     * MUTATION: drop the item's `editAddress` call and nothing is asked; drop the `setLogicalAddress` call on OK and the old
     * address stays in the file.
     */
    @Test
    public void testRightClickEditAddressNamesItAndChangesIt() throws Exception
    {
        LayoutEditor editor = open();

        editAddress(editor, SWITCH_X, SWITCH_Y, "51", null);

        save(editor);

        assertEquals(saved().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), 51);
    }

    /**
     * A guard picked on a square follows the address Edit Address gives that square (FR-326), and as that is a switch's
     * (the turnout's own), says so and keeps it (D381).  Canceled, so the file keeps its address.
     *
     * MUTATION: `editAddress` not telling the autonomy session (`signalReaddressed`), or not warning.
     */
    @Test
    public void testAGuardFollowsItsAddressEdit() throws Exception
    {
        AutonomySession session = ui.getAutonomySession();

        assertNotNull(session, "precondition: the window has no autonomy setup");

        TileKey station = new TileKey(PAGE, 1, 3);
        List<AutonomyCompanionStore.GuardSignal> before = session.guards().getGuards(station, false);
        LayoutEditor editor = open();

        try
        {
            session.guards().setProtectingSignals(station, Arrays.asList(new TileKey(PAGE, SWITCH_X, SWITCH_Y)));

            assertNotNull(session.guards().protectingSignalNames().get(station), "precondition: the turnout's square is no guard");

            String warning = I18n.f("autosetup.ui.warnGuardFollowsASwitch", "52");

            assertTrue(editAddress(editor, SWITCH_X, SWITCH_Y, "52", warning).contains(warning), "no warning that the"
                + " guard follows a switch's address");
            assertEquals(session.guards().protectingSignalNames().get(station), Arrays.asList("Signal 52"),
                "the guard did not follow the address the track editor gave its square");
        }
        finally
        {
            try
            {
                discard(editor);
            }
            finally
            {
                Narrowed.setGuards(session, station, false, before);
            }
        }
    }

    /**
     * Edit Route ID on a square whose route was deleted from the Routes tab shows (none), and OK leaves the square as
     * it was, also with no route left at all; another route picked is taken (OB-644).
     *
     * MUTATION: `LayoutEditorAddressPopup.setAddress` puts no (none) in, and the first route shows and is stored.
     */
    @Test
    public void testASquareWhoseRouteIsGoneShowsNoneAndIsLeftAlone() throws Exception
    {
        final String first = "OB-644 first", gone = "OB-644 gone";
        final String none = I18n.t("autosetup.ui.labelNone");

        for (String name : new String[] {first, gone})
        {
            assertTrue(model.newRoute(name, name.equals(first) ? 6441 : 6442, new java.util.ArrayList<>(), 0,
                org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: no route " + name);
        }

        Components.run(() -> ui.refreshRouteList());

        final List<org.traincontrol.marklin.MarklinRoute> others = new java.util.ArrayList<>();
        LayoutEditor editor = null;

        try
        {
            deleteFromTheRoutesTab(gone);
            editor = open();

            LayoutDiagram page = editor.getMarklinLayout();
            page.addComponent(LayoutDiagramComponent.componentType.ROUTE, 10, 10, 0, 0, 6442, 6442, null, "");

            assertEquals(editRouteId(editor, 10, 10, null), none, "what a square whose route is gone shows");
            assertEquals(page.getComponent(10, 10).getAddress(), 6442, "OK gave the square another route");

            editRouteId(editor, 10, 10, "6441. " + first);
            assertEquals(page.getComponent(10, 10).getAddress(), 6441, "the route picked was not taken");
            assertEquals(editRouteId(editor, 10, 10, null), "6441. " + first, "what a square with its route shows");

            for (String route : model.getRouteList())
            {
                if (!route.equals(first)) others.add(model.getRoute(route));

                model.deleteRoute(route);
            }

            assertEquals(editRouteId(editor, 10, 10, null), none, "what the square shows with no route left");
            assertEquals(page.getComponent(10, 10).getAddress(), 6441, "OK gave the square a route with none left");
        }
        finally
        {
            for (String name : new String[] {first, gone}) model.deleteRoute(name);
            for (org.traincontrol.marklin.MarklinRoute other : others) model.newRoute(other);

            if (editor != null) discard(editor);
        }
    }

    /** What the Delete item of the route's menu on the Routes tab calls, answered Yes: the window is hidden here. */
    private static void deleteFromTheRoutesTab(String route) throws Exception
    {
        final Object routes = Reflect.get(TrainControlUI.class, ui, "routeListPanel");

        try (Answering answering = Answering.start(asked -> Answering.press(I18n.t("ui.yes"))))
        {
            SwingUtilities.invokeLater(() -> Reflect.call(routes.getClass(), routes, "deleteRoute", route));

            assertTrue(Components.waitFor(() -> model.getRoute(route) == null, 10000), "the Routes tab did not delete "
                + route + ", asked " + answering.asked());
        }

        Components.settle();
    }

    /** Control+A over a route square: `pick` chosen from the list, or OK alone for null.  What the list first showed. */
    private static String editRouteId(LayoutEditor editor, int x, int y, String pick) throws Exception
    {
        final String[] showed = new String[1];

        Mouse.enter(square(editor, x, y));

        try (Answering answering = Answering.start(asked -> Answering.pressAt(0)).looking(dialog ->
        {
            javax.swing.JComboBox<?> list = Components.find(dialog, javax.swing.JComboBox.class, null);

            showed[0] = String.valueOf(list.getSelectedItem());

            if (pick != null) list.setSelectedItem(pick);
        }))
        {
            key(editor, KeyEvent.VK_A, true);
            assertTrue(answering.awaitAsked(1, 10000), "Control+A over the route square asked nothing");
        }

        Components.settle();

        return showed[0];
    }

    /** Edit Address on the square's menu, answered with this address, and a message after it, if one, with OK. */
    private static List<String> editAddress(LayoutEditor editor, int x, int y, String address, String message)
        throws Exception
    {
        LayoutDiagramComponent tile = editor.getMarklinLayout().getComponent(x, y);

        String item = I18n.f("layout.ui.menuEditAddressLabel", I18n.t("layout.ui.address"), tile.getLogicalAddress(),
            tile.getProtocol() == null ? ""
                : org.traincontrol.base.Accessory.getProtocolStringForName(tile.getProtocol().toString()));

        try (Answering answering = Answering.start(asked -> message != null && message.equals(asked) ? Answering.pressAt(0)
            : Answering.type(address)))
        {
            choose(editor, x, y, item);

            assertTrue(answering.awaitAsked(message == null ? 1 : 2, 10000), "the address item asked " + answering.asked());

            Components.settle();

            return answering.asked();
        }
    }

    /**
     * Select Everything on This Page picks every square, Delete on the selection menu empties the page, and Undo puts
     * every square back.
     *
     * MUTATION: make Select Everything pick one row, or make the selection's Delete do nothing, and squares survive.
     */
    @Test
    public void testSelectEverythingThenDeleteThenUndo() throws Exception
    {
        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        int squares = page.getAll().size();

        assertTrue(squares > 0, "the page is empty, so this tests nothing");

        chooseIn(editor, SWITCH_X, SWITCH_Y, selectionMenu(editor), I18n.t("layout.ui.menuSelectAll"));

        assertEquals(editor.getSelection().size(), page.getSx() * page.getSy(),
            "Select Everything did not pick every square of the page");

        chooseIn(editor, SWITCH_X, SWITCH_Y, selectionMenu(editor), I18n.t("ui.delete"));

        assertEquals(page.getAll().size(), 0, "Delete on the selection left squares on the page");

        choose(editor, SWITCH_X, SWITCH_Y, I18n.t("ui.undo"));

        assertEquals(page.getAll().size(), squares, "Undo did not bring every square back");

        discard(editor);
    }

    /**
     * Rotate on the selection menu turns every picked square that can turn.
     *
     * MUTATION: make the selection's Rotate turn only the first square and the others keep their heading.
     */
    @Test
    public void testSelectEverythingThenRotateTurnsEverySquare() throws Exception
    {
        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        java.util.Map<String, Integer> was = headings(page);

        chooseIn(editor, SWITCH_X, SWITCH_Y, selectionMenu(editor), I18n.t("layout.ui.menuSelectAll"));
        chooseIn(editor, SWITCH_X, SWITCH_Y, selectionMenu(editor), I18n.t("ui.rotate"));

        int turned = 0;

        for (LayoutDiagramComponent c : page.getAll())
        {
            if (c.getNumOrientations() < 2) continue;

            int before = was.get(c.getX() + "," + c.getY());

            assertEquals(c.getOrientation(), (before + 1) % c.getNumOrientations(),
                "the square at " + c.getX() + "," + c.getY() + " was not turned");

            turned++;
        }

        assertTrue(turned >= 3, "fewer than three squares could turn, so this tests little: " + turned);

        discard(editor);
    }

    /**
     * Fill with the Chosen Tile puts the palette piece the user picked on every picked square, and Save writes them.
     *
     * MUTATION: make Fill stop after the first square and the row is not filled.
     */
    @Test
    public void testFillPutsThePickedPieceOnEveryPickedSquare() throws Exception
    {
        final int row = 12;

        LayoutEditor editor = open();

        LayoutLabel straight = Components.find(editor, LayoutLabel.class, label -> editor.getGridX(label) == -1
            && label.getComponent() != null
            && label.getComponent().getType() == LayoutDiagramComponent.componentType.STRAIGHT);

        assertNotNull(straight, "the palette has no straight track");

        Mouse.click(straight);

        assertTrue(editor.hasToolFlag(), "clicking the palette's straight did not pick it up");

        chooseIn(editor, 3, row, selectionMenu(editor), I18n.t("layout.ui.menuSelectRow"));
        chooseIn(editor, 3, row, selectionMenu(editor), I18n.t("layout.ui.menuFillSelection"));

        int width = editor.getMarklinLayout().getSx();

        save(editor);

        LayoutDiagram file = saved();

        for (int x = 0; x < width; x++)
        {
            assertNotNull(file.getComponent(x, row), "Fill left " + x + "," + row + " empty");
            assertEquals(file.getComponent(x, row).getType(), LayoutDiagramComponent.componentType.STRAIGHT);
        }
    }

    /**
     * Clear Diagram asks first: No keeps every square, Yes empties the page.
     *
     * MUTATION: clear before asking, or on any answer, and No empties the page.
     */
    @Test
    public void testClearDiagramAsksFirst() throws Exception
    {
        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        int squares = page.getAll().size();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.no"))))
        {
            chooseIn(editor, SWITCH_X, SWITCH_Y, I18n.t("layout.ui.menuDiagram"), I18n.t("layout.ui.clearDiagram"));

            assertTrue(answering.awaitAsked(1, 10000), "Clear Diagram asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("layout.ui.confirmDeleteTrackDiagram"));
        }

        Components.settle();

        assertEquals(page.getAll().size(), squares, "No cleared the diagram");

        assertFalse(editor.canUndo(), "No left an undo step");

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            chooseIn(editor, SWITCH_X, SWITCH_Y, I18n.t("layout.ui.menuDiagram"), I18n.t("layout.ui.clearDiagram"));

            assertTrue(answering.awaitAsked(1, 10000), "Clear Diagram asked nothing");
        }

        Components.settle();

        assertEquals(page.getAll().size(), 0, "Yes left squares on the page");

        discard(editor);

        assertEquals(saved().getAll().size(), squares, "a discarded Clear reached the page file");
    }

    // ---------------------------------------------------------------- a piece held while the track moves

    /**
     * A piece or a group picked up, then a row or column shifted or an edit undone or redone, then put down: the piece
     * picked up is the one that moves, once, with its name, length and caption, and no other piece goes (OB-642).  The
     * last step puts down; MainPlatform's sensor 12 stands at 7,3, with a buffer beside it at 8,3 and another above it at
     * 7,2.  "Built over" is an edit that lands on the squares a cut emptied, undone before the paste.
     *
     * MUTATION: `LayoutEditorSelection.follow` does nothing, and every case fails but the groups' that undo last; `moved`
     * keeps no place for a square built over, and those built over fail; `follow` keeps the piece as picked up, and its turn
     * undone fails; one place per square, and the one built over
     * twice does.  In `LayoutEditorSelection.delete`, always let go, and those deleting another fail (OB-829); never, and
     * "itself deleted" and "a copy" do; keep a group whether or not it was cut, and "a group copied" does; keep
     * one whose cut was pasted, and "a group cut and pasted" does.  Let go in `editText` or `editAddress` whatever is held,
     * and those editing another fail (OB-842); in `letGoUnlessCut` keep every cut piece, and "its own text edited" does.
     */
    @Test(dataProvider = "putDownAfterTheTrackMoved")
    public void testAPieceHeldWhileTheTrackMovesIsTheOneThatMoves(String held, int x, int y, String steps)
        throws Exception
    {
        LayoutEditor editor = open();

        try
        {
            TileKey stands = theSquareNamed("MainPlatform");
            assertEquals(stands, new TileKey(PAGE, 7, 3), "precondition: where MainPlatform is");
            inTheSetup(setup -> setup.setTileLength(stands, 77));
            inTheSetup(setup -> setup.setCaption(new TileKey(PAGE, 3, 6), stands));

            List<String> all = pieces(editor);
            String[] each = steps.split(", ");

            play(editor, Arrays.copyOf(each, each.length - 1));

            // A shift up or left takes away what stood on the line it was asked on, a delete elsewhere its piece; an address
            // edited is another piece here
            if (steps.startsWith("cut 7,3, shiftLeft") || steps.contains("delete 0,3") || steps.contains("pick 0,3")
                || steps.contains("address")) all = pieces(editor);

            play(editor, each[each.length - 1]);

            assertEquals(pieces(editor), all, "a piece was lost or doubled: " + held);
            assertNotNull(editor.getMarklinLayout().getComponent(x, y), "nothing was put down: " + held);
            assertEquals(editor.getMarklinLayout().getComponent(x, y).getRawAddress(), 12, "what stands there: " + held);
            assertEquals(editor.getMarklinLayout().getComponent(x, y).getOrientation(), 0, "the way it lies: " + held);
            assertEquals(theSquareNamed("MainPlatform"), new TileKey(PAGE, x, y), "where the name went: " + held);
            assertEquals(ui.getAutonomySession().getStore().getTileLength(new TileKey(PAGE, x, y)), 77,
                "the length did not go with it: " + held);
            assertNotNull(theCaptionOf(new TileKey(PAGE, x, y)), "the caption did not go with it: " + held);
        }
        finally
        {
            discard(editor);
        }
    }

    @DataProvider(name = "putDownAfterTheTrackMoved")
    public static Object[][] putDownAfterTheTrackMoved()
    {
        List<Object[]> rows = new java.util.ArrayList<>(Arrays.asList(new Object[][]
        {
            {"Shift Down", 12, 9, "cut 7,3, shiftDown 0,1, paste 12,9"},
            {"Shift Right", 12, 9, "cut 7,3, shiftRight 1,6, paste 12,9"},
            {"Shift Up", 12, 9, "cut 7,3, shiftUp 0,1, paste 12,9"},
            {"Shift Left", 12, 9, "cut 7,3, shiftLeft 0,6, paste 12,9"},
            {"clicked", 12, 9, "click 7,3, shiftDown 0,1, click 12,9"},
            {"the shift undone", 12, 9, "shiftDown 0,1, cut 7,4, undo, paste 12,9"},
            {"the shift redone", 12, 9, "shiftDown 0,1, undo, cut 7,3, redo, paste 12,9"},
            {"its turn undone", 12, 9, "rotate 7,3, cut 7,3, undo, paste 12,9"},
            {"its own move undone: let go", 7, 3, "cut 7,3, paste 12,9, cut 12,9, undo, paste 13,10"},
            {"dragged with its group", 13, 10, "cut 7,3, pick 7,3, pick 8,3, drag 7,3 7,5, paste 13,10"},
            {"a group", 12, 9, "pick 7,3, pick 8,3, cut, shiftDown 0,1, paste 12,9"},
            {"a group, Shift Right", 12, 9, "pick 7,3, pick 8,3, cut, shiftRight 1,6, paste 12,9"},
            {"a group, the shift undone", 12, 9, "pick 7,3, pick 8,3, cut, shiftDown 0,1, undo, paste 12,9"},
            {"a group, the shift redone", 12, 9, "pick 7,3, pick 8,3, cut, shiftDown 0,1, undo, redo, paste 12,9"},
            {"a group, its cut redone", 12, 9, "pick 7,3, pick 8,3, cut, undo, redo, paste 12,9"},
            {"a group, its paste undone", 12, 9, "pick 7,3, pick 8,3, cut, paste 10,9, undo, paste 12,9"},
        }));

        String drag = "pick 6,3, drag 6,3 7,3";

        for (String over : new String[] {"shiftUp 0,3, undo", "shiftLeft 7,6, undo", drag + ", undo",
            "shiftUp 0,3, undo, redo, undo", "shiftLeft 7,6, undo, redo, undo", drag + ", undo, redo, undo",
            drag + ", pick 5,3, drag 5,3 7,3, undo, undo"})
        {
            rows.add(new Object[] {"built over: " + over, 12, 9, "pick 7,3, pick 8,3, cut, " + over + ", paste 12,9"});
        }

        // A Delete elsewhere (OB-829), and a text or an address edited elsewhere (OB-842)
        for (String row : new String[] {"another deleted / cut 7,3, delete 0,3, paste 12,9",
            "another deleted, undone and redone / cut 7,3, delete 0,3, undo, redo, paste 12,9",
            "others picked and deleted / cut 7,3, pick 0,3, pick 5,3, delete, paste 12,9",
            "a copy, another deleted: let go / cut 7,3, paste 12,9, copy 5,3, delete 0,3, paste 10,9",
            "a group copied and deleted: let go / cut 7,3, paste 12,9, pick 5,3, pick 6,3, copy, delete 0,3, paste 10,9",
            "a group cut and pasted, another deleted: let go / pick 7,3, pick 8,3, cut, paste 12,9, pick 12,9, pick 13,9, delete 0,3, paste 10,8",
            "another's text edited / cut 7,3, text 4,3, paste 12,9",
            "another's address edited / cut 7,3, address 5,3 51, paste 12,9",
            "a group, another's text edited / pick 7,3, pick 8,3, cut, text 4,3, paste 12,9",
            "a copy, another's text edited: let go / cut 7,3, paste 12,9, copy 5,3, text 4,3, paste 10,9",
            "a group cut and pasted, another's text edited: let go / pick 7,3, pick 8,3, cut, paste 12,9, text 4,3, paste 10,8"})
        {
            rows.add(new Object[] {row.split(" / ")[0], 12, 9, row.split(" / ")[1]});
        }
        rows.add(new Object[] {"itself deleted, undone: let go", 7, 3, "cut 7,3, delete 7,3, undo, paste 13,10"});
        rows.add(new Object[] {"its own text edited: let go", 7, 3, "cut 7,3, text 7,3, paste 13,10"});

        return rows.toArray(new Object[0][]);
    }

    /**
     * A cut group whose squares a shift or a drag took away before the paste takes all the setup says of it along, as if it
     * had been pasted first: the page and the whole setup are the same either way, with what is on other squares about it.
     * The setup never holds a square off the page, in memory or on disk; undoing all of it gives the start back, and redoing
     * all of it the end (OB-665).
     *
     * MUTATION: in `LayoutEditorUndo.moveTiles`, put nothing off the page in the setup, and all fail; keep the `waiting` of
     * an undone step in `show`, and the rows that undo do; leave `deletePage` out of `tellTheSetup`, and all do.  In
     * `LayoutEditorSelection`, let go of a cut in `delete`, and the rows deleting 5,3 or 5,2 fail (OB-829); forget a cut's empty
     * squares in `deleteSelection`, and the one that picks 7,3 does.
     */
    @Test(dataProvider = "cutGroupsTheTrackMovesOver")
    public void testACutGroupBuiltOverIsPastedWithItsSetup(String pastedFirst, String steps) throws Exception
    {
        final TileKey main = new TileKey(PAGE, 7, 3), branch = new TileKey(PAGE, 6, 2);
        final String cut = pastedFirst.contains("6,2") ? "pick 5,2, pick 6,2, pick 7,2, cut, " : "pick 7,3, pick 8,3, cut, ";
        LayoutEditor editor = open();

        try
        {
            for (TileKey station : new TileKey[] {main, branch})
            {
                TileKey other = station == main ? branch : main;

                inTheSetup(setup ->
                {
                    setup.setTileLength(station, station.getX() * 11);
                    setup.setCaption(new TileKey(PAGE, station.getX() + 3, 0), station);
                    setup.setBarredArrivals(station, java.util.Collections.singleton(org.traincontrol.automationui.TilePorts.Side.E));
                    setup.setBlockingPoints(station, Arrays.asList(new TileKey(PAGE, 3, 3), other));
                    setup.setProtectingSignals(station, Arrays.asList(new TileKey(PAGE, 5, 3), other));
                    setup.getConfiguration("Main").getJSONObject("points").put(station.toString(), new org.json.JSONObject(
                        "{\"priority\": 4, \"home\": \"Test\", \"loc\": {\"name\": \"Test\"}, \"facing\": \"W\"}"));
                });
            }

            java.util.Map<String, Object> start = pageAndSetup(editor);

            play(editor, (cut + pastedFirst).replace("6,2: ", "").split(", "));
            java.util.Map<String, Object> end = pageAndSetup(editor);
            assertNotEquals(end, start, "precondition: nothing changed");

            play(editor, "escape");
            while (editor.canUndo()) play(editor, "undo");
            assertEquals(pageAndSetup(editor), start, "undone the first time");

            for (String step : (cut + steps).split(", "))
            {
                play(editor, step);
                pageAndSetup(editor);
            }

            assertEquals(pageAndSetup(editor), end, "pasted after: " + steps);

            int undone = 0;
            for (; editor.canUndo(); undone++) play(editor, "undo");
            assertEquals(pageAndSetup(editor), start, "all undone");

            while (undone-- > 0) play(editor, "redo");
            assertEquals(pageAndSetup(editor), end, "all redone");
        }
        finally
        {
            discard(editor);
        }
    }

    /**
     * Pressed in the right-click menu, Paste puts down the group copied, Shift Down makes a row above the square and Increase
     * Size a row and a column.
     *
     * MUTATION: in `LayoutEditorContextMenu`, have Paste use the tool whatever is on the clipboard, Shift Down shift right,
     * or Increase Size do nothing, and this fails.
     */
    @Test
    public void testTheMenusItemsDoWhatTheySay() throws Exception
    {
        LayoutEditor editor = open();

        try
        {
            org.traincontrol.base.LayoutDiagram page = editor.getMarklinLayout();
            assertTrue(page.getComponent(12, 9) == null && page.getComponent(13, 9) == null, "precondition: 12,9 is taken");

            play(editor, "pick 7,3, pick 8,3, copy".split(", "));
            choose(editor, 12, 9, I18n.t("ui.paste"));
            assertTrue(page.getComponent(12, 9) != null && page.getComponent(13, 9) != null, "Paste did not put down the two"
                + " squares copied");

            play(editor, "shiftDown 0,1");
            assertTrue(page.getComponent(12, 9) == null && page.getComponent(12, 10) != null, "Shift Down did not move them"
                + " down");

            int wide = page.getSx(), tall = page.getSy();
            chooseIn(editor, 0, 0, I18n.t("layout.ui.menuDiagram"), I18n.f("layout.ui.menuIncreaseSize", wide, tall));
            assertEquals(page.getSx() + "x" + page.getSy(), (wide + 1) + "x" + (tall + 1), "Increase Size");
        }
        finally
        {
            discard(editor);
        }
    }

    /** What to do with the group cut (BranchPlatform's where 6,2 leads, else MainPlatform's), pasted first and last. */
    @DataProvider(name = "cutGroupsTheTrackMovesOver")
    public static Object[][] cutGroupsTheTrackMovesOver()
    {
        String up = "6,2: paste 10,9, shiftUp 0,2";

        return new Object[][]
        {
            {up, "shiftUp 0,2, paste 10,8"},
            {"paste 12,9, shiftLeft 7,6, shiftLeft 7,6", "shiftLeft 7,6, shiftLeft 7,6, paste 10,9"},
            {up + ", shiftDown 0,1, shiftRight 1,6", "shiftUp 0,2, shiftDown 0,1, shiftRight 1,6, paste 11,9"},
            {"paste 12,9, escape, pick 6,3, drag 6,3 7,3", "pick 6,3, drag 6,3 7,3, paste 12,9"},
            {up, "shiftUp 0,2, undo, redo, paste 10,8, undo, undo, redo, paste 10,8"},
            {"paste 12,9, escape, delete 5,3", "delete 5,3, paste 12,9"},
            {up, "shiftUp 0,2, paste 12,6, undo, paste 10,8, undo, redo"},
            {"paste 12,9, escape, delete 5,3", "delete 5,3, undo, redo, paste 12,9"},
            {up + ", paste 12,5", "shiftUp 0,2, paste 10,8, paste 12,5"},
            {"paste 12,9, escape, delete 5,3", "pick 5,3, pick 7,3, delete, paste 12,9"},
            {up + ", pick 4,2, drag 4,2 9,0", "shiftUp 0,2, pick 4,2, drag 4,2 9,0, paste 10,8"},
            {up + ", pick 10,8, delete", "shiftUp 0,2, pick 4,5, paste 10,8, escape, pick 10,8, delete"},
            {up + ", escape, delete 5,2", "shiftUp 0,2, delete 5,2, paste 10,8"},
        };
    }

    /**
     * A sensor turned where it stands takes what the setup keeps by side along: the side closed to arrivals and its
     * list of trains, the way its train and its home face and the side the train came in by.  A straight's second turn
     * is the way back, a curve goes round in four; either end, an undo and its own piece pasted back give the page, the
     * setup and its files as they were, and a redo the turn again (OB-689).  Each row says the four sides after its
     * steps, closed, facing, came in and home, where they are not those of the start.
     *
     * MUTATION: in `LayoutEditorUndo.turnTiles`, tell the setup nothing, and the rows that end turned fail; in
     * `TilePorts.quarterTurns`, answer 1 always, and those that end where they began do; in `LayoutEditorSelection`, leave
     * `turnTiles` out of the paste, the fill or the copy, and the rows named so do; in `AutonomySession.rebuild`, store
     * every run's direction, and the one-way road's do.
     */
    @Test(dataProvider = "turns")
    public void testATurnTakesWhatIsKeptBySideAlong(String what, boolean curve, String steps, String sides) throws Exception
    {
        final TileKey stands = new TileKey(PAGE, 7, 3), approach = new TileKey(PAGE, 3, 3);
        final String start = curve ? "S E S W" : "E W E W";
        LayoutEditor editor = open();

        try
        {
            Components.run(() ->
            {
                LayoutDiagram page = editor.getMarklinLayout();
                if (curve) page.addComponent(LayoutDiagramComponent.componentType.FEEDBACK_CURVE, 7, 3, 0, 0, 12, 24,
                    org.traincontrol.base.Accessory.accessoryDecoderType.MM2, "");
                // A one-way road the straight above it joins while turned, and one it joins itself
                for (int x = 1; x < 3; x++) page.addComponent(LayoutDiagramComponent.componentType.STRAIGHT, x, 4, x - 1, 0, 0,
                    0, org.traincontrol.base.Accessory.accessoryDecoderType.MM2, "");
            });
            inTheSetup(setup ->
            {
                for (TileKey each : new TileKey[] {stands, approach})
                {
                    setup.setBarredArrivals(each, java.util.Collections.singleton(
                        org.traincontrol.automationui.TilePorts.Side.valueOf(start.substring(0, 1))));
                    setup.setTileLength(each, 40);
                    setup.getConfiguration("Main").getJSONObject("points").put(each.toString(), new org.json.JSONObject()
                        .put("facing", start.substring(2, 3)).put("arrivedFrom", start.substring(4, 5))
                        .put("homeFacing", start.substring(6)).put("home", "Test").put("priority", 4)
                        .put("trainsBySide", new org.json.JSONObject().put(start.substring(0, 1), new org.json.JSONObject()
                            .put("stop", new org.json.JSONObject().put("excludedLocs", new org.json.JSONArray().put("Test"))))));
                }
                setup.setTileDirection(new TileKey(PAGE, 2, 4), new org.traincontrol.automationui.TileGraph.RouteId(0, 0),
                    org.traincontrol.automationui.TileGraph.Direction.TOWARD_A);
            });
            Components.onTheEventThread(() ->
            {
                ui.getAutonomySession().rebuild();
                return ui.getAutonomySession().saveQuietly();
            });

            java.util.Map<String, Object> all = pageAndSetup(editor);
            java.util.Map<String, String> files = theSetupsFiles();

            play(editor, steps.split(", "));

            assertEquals(sidesOf(stands), sides.isEmpty() ? start : sides, what);
            assertEquals(sidesOf(approach), steps.contains("pick 3,3") && !sides.isEmpty() ? sides : start, what + ", Approach");

            // Only what is kept by side, and the pieces, are other than they were
            if (sides.isEmpty())
            {
                assertEquals(pageAndSetup(editor), all, what);
                assertEquals(theSetupsFiles(), files, what + ", on disk");
            }
            else
            {
                assertTrue(theSetupsFiles().toString().contains(sides.substring(2, 3)), "not saved: " + what);

                java.util.Map<String, Object> turned = pageAndSetup(editor);
                int undone = 0;
                for (; editor.canUndo(); undone++) play(editor, "undo");
                assertEquals(pageAndSetup(editor), all, what + ", undone");
                assertEquals(theSetupsFiles(), files, what + ", undone, on disk");
                while (undone-- > 0) play(editor, "redo");
                assertEquals(pageAndSetup(editor), turned, what + ", redone");
            }
        }
        finally
        {
            discard(editor);
        }
    }

    /** The side closed to arrivals, the facing, the side come in by and the home's facing kept of a square. */
    private static String sidesOf(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            AutonomyCompanionStore setup = ui.getAutonomySession().getStore();
            org.json.JSONObject point = setup.getConfiguration("Main").getJSONObject("points").getJSONObject(square.toString());

            String closed = setup.getBarredArrivals(square).toString().replaceAll("[\\[\\]]", "");
            assertEquals(String.join(",", point.getJSONObject("trainsBySide").keySet()), closed, "the trains listed by side");

            return closed + " " + point.optString("facing") + " "
                + point.optString("arrivedFrom") + " " + point.optString("homeFacing");
        });
    }

    /** The setup's files as they lie on the disk, but the note a dead window leaves. */
    private static java.util.Map<String, String> theSetupsFiles() throws Exception
    {
        java.util.Map<String, String> out = new java.util.TreeMap<>();

        for (java.io.File file : new java.io.File(sandbox.getFolder(), "config/autonomy").listFiles())
        {
            if (file.getName().equals("setup.json") || file.getName().startsWith("configuration"))
            {
                out.put(file.getName(), DiskState.text(file));
            }
        }

        return out;
    }

    @DataProvider(name = "turns")
    public static Object[][] turns()
    {
        String round = "rotate 7,3, rotate 7,3, rotate 7,3, rotate 7,3", both = "pick 7,3, pick 3,3, rotate";

        return new Object[][]
        {
            {"turned", false, "rotate 7,3", "N S N S"},
            {"turned and back", false, "rotate 7,3, rotate 7,3", ""},
            {"turned round", false, round, ""},
            {"turned and undone", false, "rotate 7,3, undo", ""},
            {"turned, undone and redone", false, "rotate 7,3, undo, redo", "N S N S"},
            {"a group", false, both, "N S N S"},
            {"a group and back", false, both + ", rotate", ""},
            {"a group, undone", false, both + ", undo", ""},
            {"a curve", true, "rotate 7,3", "E N E S"},
            {"a curve, half round", true, "rotate 7,3, rotate 7,3", "N W N E"},
            {"a curve round", true, round, ""},
            {"a group beside a one-way road and back", false, "pick 7,3, pick 2,3, rotate, rotate", ""},
            {"a one-way road, another edit between", false, "rotate 2,4, copy 8,3, paste 8,9, delete 8,9, rotate 2,4", ""},
            {"its turned copy pasted on", false, "copy 7,3, rotate 7,3, undo, paste 7,3", "N S N S"},
            {"filled with its turned copy", false, "copy 7,3, rotate 7,3, undo, pick 7,3, fill", "N S N S"},
            {"its group pasted back", false, "pick 7,3, pick 8,3, copy, rotate, paste 7,3", ""},
            {"another turned, a shift after", false, "rotate 3,3, undo, rotate 7,3, shiftDown 0,9", "N S N S"},
        };
    }

    /**
     * Only a cut group's setup waits for a paste: a station dragged onto the square that shows its name still shows it,
     * and so does one shifted onto it when that square, blank but for the name, was cut and the cut undone.
     *
     * MUTATION: in `LayoutEditorUndo.moveTiles`, put every square built over off the page in the setup too (first part);
     * in `LayoutEditorUndo.show`, leave the group's `cut` as it is (second).
     */
    @Test
    public void testAStationDraggedOntoItsLabelKeepsIt() throws Exception
    {
        for (String[] way : new String[][] {{"MainPlatform", "pick 7,3, drag 7,3 7,5"},
            {"BranchPlatform", "pick 6,1, cut, undo, shiftUp 0,1"}})
        {
            final TileKey label = way[0].startsWith("Main") ? new TileKey(PAGE, 7, 5) : new TileKey(PAGE, 6, 1);
            LayoutEditor editor = open();

            try
            {
                inTheSetup(setup -> setup.setCaption(label, theSquareNamed(way[0])));
                play(editor, way[1].split(", "));

                final AutonomyCompanionStore setup = ui.getAutonomySession().getStore();
                assertEquals(setup.getPointName(label), way[0], "precondition: the station is not on its label's square");
                assertEquals(setup.getCaptionTarget(label), label, "the label after " + way[1]);
            }
            finally
            {
                discard(editor);
            }
        }
    }

    /**
     * A locomotive renamed or deleted while the editor is open stays so: no undo or redo brings its old name back.
     *
     * MUTATION: leave the steps' `captions` out of `LayoutEditorUndo.snapshots`.
     */
    @Test
    public void testUndoBringsNoOldLocomotiveNameBack() throws Exception
    {
        final String before = "Named Before", after = "Named After";
        LayoutEditor editor = open();

        try
        {
            model.newMM2Locomotive(before, 61);
            // The station tells its window of a rename; this class's station was built without one
            Reflect.set(MarklinControlStation.class, model, "view", ui);
            inTheSetup(setup -> setup.getConfiguration("Main").getJSONObject("points").put(PAGE + ":7,3",
                new org.json.JSONObject().put("home", before).put("loc", new org.json.JSONObject().put("name", before))));
            play(editor, "rotate 8,3", "rotate 8,3", "undo");
            assertTrue(pageAndSetup(editor).toString().contains(before), "precondition: the setup does not name it");

            assertTrue(Components.onTheEventThread(() -> model.renameLoc(before, after)), "precondition: not renamed");
            for (String step : new String[] {"undo", "redo", "redo"})
            {
                play(editor, step);
                String now = pageAndSetup(editor).toString();
                assertTrue(now.contains(after) && !now.contains(before), step + " after the rename: " + now);
            }

            play(editor, "undo");
            assertTrue(Components.onTheEventThread(() -> model.deleteLoc(after)), "precondition: not deleted");
            for (String step : new String[] {"undo", "redo", "redo"})
            {
                play(editor, step);
                assertFalse(pageAndSetup(editor).toString().contains(after), step + " brought the deleted locomotive back");
            }
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "view", null);
            discard(editor);
            for (String name : new String[] {before, after}) model.deleteLoc(name);
        }
    }

    /** The page's pieces and size and all the setup holds; fails when any of it is off the page, in memory or on disk. */
    private static java.util.Map<String, Object> pageAndSetup(LayoutEditor editor) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            org.json.JSONObject setup = ui.getAutonomySession().edits().snapshotSetup();
            java.util.Map<String, Object> all = setup.toMap();
            StringBuilder text = new StringBuilder(setup.toString());

            for (java.io.File file : new java.io.File(sandbox.getFolder(), "config/autonomy").listFiles())
            {
                text.append(DiskState.text(file));
            }

            assertFalse(java.util.regex.Pattern.compile("[: ]-\\d+,-?\\d|\\d,-\\d").matcher(text).find(), "off the page: " + text);

            ((java.util.Map<String, Object>) all.get("shared")).computeIfPresent("stations",
                (key, stations) -> new java.util.HashSet<>((List<?>) stations));
            all.put("page", editor.getMarklinLayout().getAll().stream().map(c -> c.getX() + "," + c.getY() + " " + c.getType()
                + " " + c.getRawAddress() + " " + c.getOrientation()).collect(java.util.stream.Collectors.toSet()));
            all.put("size", editor.getMarklinLayout().getSx() + " x " + editor.getMarklinLayout().getSy());

            return all;
        });
    }

    /**
     * Picked squares are let go of when a shift, or the undo or redo of an edit that moved squares, changes one of them,
     * so Delete takes nothing that moved in.  Any other edit's undo and a shift elsewhere leave them picked, as a paste
     * leaves its landing squares (OB-642).
     *
     * MUTATION: `follow` leaves the selection alone, and the first parts fail; it always clears it, and the others do.
     */
    @Test
    public void testPickedSquaresAreLetGoOfWhenTheTrackUnderThemMoves() throws Exception
    {
        LayoutEditor editor = open();

        try
        {
            // The steps, and what is picked after them
            for (String step : new String[] {"pick 7,3, shiftDown 0,1: []", "pick 7,3, undo: []", "pick 7,3, redo: []",
                "undo, pick 7,3, shiftDown 0,8: [7,3]", "undo: [7,3]", "escape, rotate 8,3, pick 7,3, undo: [7,3]",
                "redo: [7,3]", "escape, pick 7,3, pick 8,3, cut, paste 12,9: [12,9, 13,9]", "undo: []",
                "undo, escape, shiftDown 0,3, pick 7,3, undo: []"})
            {
                play(editor, step.split(": ")[0].split(", "));
                assertEquals(picked(editor), step.split(": ")[1], "picked after " + step);
            }
        }
        finally
        {
            discard(editor);
        }
    }

    /**
     * A copy held over a shift still pastes, leaving the original its place and name, also when the shift took the
     * original's row away; a piece cut from that row is let go of, so putting it down takes nothing (OB-642).
     *
     * MUTATION: `follow` calls a copy whose row went -1,-1, the palette's place, and the last buffer is turned to join.
     */
    @Test
    public void testACopyHeldOverAShiftStillPastes() throws Exception
    {
        LayoutEditor editor = open();

        try
        {
            LayoutDiagram page = editor.getMarklinLayout();
            List<String> twice = new java.util.ArrayList<>(pieces(editor));
            twice.add("FEEDBACK 12");
            java.util.Collections.sort(twice);

            play(editor, "copy 7,3", "shiftDown 0,1", "paste 12,9");
            assertEquals(pieces(editor), twice, "a copy pasted after Shift Down");
            assertEquals(theSquareNamed("MainPlatform"), new TileKey(PAGE, 7, 4), "the original's name");

            play(editor, "undo", "undo", "pick 7,3", "pick 8,3", "copy", "shiftDown 0,1", "paste 12,9");
            assertEquals(page.getComponent(12, 9).getRawAddress(), 12, "a group's copy pasted after Shift Down");
            assertEquals(theSquareNamed("MainPlatform"), new TileKey(PAGE, 7, 4), "the original's name");

            key(editor, KeyEvent.VK_ESCAPE, false);
            play(editor, "undo", "undo", "rotate 8,3");
            int turned = page.getComponent(8, 3).getOrientation();

            play(editor, "copy 8,3", "shiftUp 0,3", "paste 7,2");
            assertEquals(page.getComponent(7, 2).getOrientation(), turned, "a copy whose row went");

            play(editor, "undo", "undo", "cut 7,3", "shiftUp 0,3");
            List<String> left = pieces(editor);
            play(editor, "paste 12,9");
            assertEquals(pieces(editor), left, "a piece whose row went was put down, or took another with it");
        }
        finally
        {
            discard(editor);
        }
    }

    /**
     * A square that is given the piece it already holds keeps its name and length: a copy pasted on itself, a group on
     * itself or twice in one place, and Fill over the copied square.  A square given another piece loses them (OB-643).
     * So does a blank square with its caption; cut alone, it moves with its first paste, and the second is a copy (OB-642).
     * Cut with a piece, it moves with a later paste too once a shift took the pasted piece away, and stays while that stands.
     *
     * MUTATION: `LayoutEditorSelection.keepsItsOwn` always false, and each first part fails; true wherever the square is
     * the copy's own, and the last part fails; `wasCut` alone for an empty square, or the cut not spent, and a caption goes;
     * the cut spent by any paste, and one stays; `continue` for `return` where `emptyCutOrigins` meets a piece, and one goes.
     */
    @Test
    public void testASquareGivenItsOwnPieceKeepsItsSetup() throws Exception
    {
        final TileKey at = new TileKey(PAGE, 7, 3), moved = new TileKey(PAGE, 12, 9);
        LayoutEditor editor = open();

        try
        {
            inTheSetup(setup -> setup.setTileLength(at, 77));
            inTheSetup(setup -> setup.setCaption(new TileKey(PAGE, 7, 5), at));

            // The steps, and where the caption is after them
            for (String step : new String[] {"pick 7,3, pick 7,5, copy, paste 7,3: 7,5",
                "escape, pick 7,5, copy, paste 7,5: 7,5", "escape, pick 7,5, cut, paste 9,6: 9,6", "paste 10,8: 9,6",
                "undo, undo, undo, undo, undo, escape: 7,5",
                "pick 8,3, pick 7,5, cut, paste 10,8, paste 1,8: 10,10", "undo, undo, undo, escape: 7,5",
                "pick 8,3, pick 7,5, cut, paste 10,8, shiftUp 0,8, paste 1,8: 1,10", "undo, undo, undo, undo, escape: 7,5"})
            {
                play(editor, step.split(": ")[0].split(", "));
                assertEquals(theCaptionOf(at), step.split(": ")[1], "the caption after " + step);
            }

            for (String steps : new String[] {"copy 7,3, paste 7,3", "pick 7,3, pick 8,3, copy, paste 7,3, escape",
                "shiftDown 0,1, copy 7,4, undo, paste 7,3"})
            {
                play(editor, steps.split(", "));
                assertEquals(theSquareNamed("MainPlatform"), at, "the name after " + steps);
                assertEquals(ui.getAutonomySession().getStore().getTileLength(at), 77, "the length after " + steps);
            }

            play(editor, "copy 7,3", "pick 7,3", "pick 6,2");
            chooseIn(editor, 7, 3, selectionMenu(editor), I18n.t("layout.ui.menuFillSelection"));
            assertEquals(theSquareNamed("MainPlatform"), at, "the name after Fill over the copied square");
            assertEquals(theSquareNamed("BranchPlatform"), null, "a square filled with another piece kept its name");

            play(editor, "undo", "escape", "pick 7,3", "pick 8,3", "copy", "paste 6,3");
            assertEquals(theSquareNamed("MainPlatform"), null, "a square a group overlapped with another piece");

            play(editor, "undo", "escape", "pick 7,3", "pick 8,3", "cut", "paste 12,9", "paste 12,9");
            assertEquals(theSquareNamed("MainPlatform"), moved, "the name after a cut pasted twice in one place");

            play(editor, "paste 7,3");
            assertEquals(theSquareNamed("MainPlatform"), moved, "the name after a third paste, which is a copy");

            play(editor, "undo", "undo", "undo", "undo", "escape", "drag 3,3 7,3", "copy 7,3", "undo", "paste 7,3");
            assertEquals(theSquareNamed("MainPlatform"), null, "a copy pasted where another piece is back kept its name");
        }
        finally
        {
            discard(editor);
        }
    }

    /**
     * Cut or Copy of the blank square under the pointer does nothing: Paste stays gray, a click still picks a piece up and
     * there is no step to undo.  What is held, a piece or a group, cut or copied or built over since, keeps its outline, and
     * its paste, by key, menu or click, does what it does without that key, the setup's part with it (OB-667).  A piece
     * picked up does put a held group down: Paste is then as if there had been no group.
     *
     * MUTATION: take `if (component == null) return;` out of `LayoutEditorSelection.initCopy`, or call `resetClipboard`
     * before it; take its `holdInstead(null)` out, and the group is pasted for the piece.
     */
    @Test
    public void testCuttingABlankSquareChangesNothing() throws Exception
    {
        final List<String> faults = new java.util.ArrayList<>();
        final TileKey main = new TileKey(PAGE, 7, 3);
        LayoutEditor editor = open();

        // An error in the menu's Paste comes up in a window; one from a key fails the step itself
        try (Answering answering = Answering.start(message -> null))
        {
            inTheSetup(setup -> setup.setTileLength(main, 77));

            // Picked squares would be what is cut, so the copied one is let go of
            for (String held : new String[] {"", "cut 7,3, ", "copy 7,3, ", "pick 7,3, pick 8,3, cut, ", "pick 7,3, copy, pick 7,3, ",
                "pick 7,3, pick 8,3, cut, pick 6,3, drag 6,3 7,3, "})
            {
                for (String then : new String[] {"", "paste 13,8", "menu 13,8", "click 13,8", "click 5,3"})
                {
                    String without = after(answering, editor, held + then);

                    if (held.isEmpty()) assertTrue(without.endsWith("undo false"), "precondition: nothing to undo: " + without);

                    for (String blank : new String[] {"cut 12,9, ", "copy 12,9, "})
                    {
                        String with = after(answering, editor, held + blank + then);

                        if (!with.equals(without)) faults.add(held + blank + then + ": " + with + "\n    not " + without);
                    }
                }
            }

            assertEquals(String.join("\n", faults), "", "Cut or Copy of a blank square changed what came after it");

            for (String piece : new String[] {"cut 5,3, paste 13,8", "copy 5,3, paste 13,8", "click 5,3, paste 13,8"})
            {
                assertEquals(after(answering, editor, "pick 7,3, pick 8,3, copy, pick 7,3, pick 8,3, " + piece), after(answering, editor, piece),
                    "a group was held before: " + piece);
            }

            play(editor, "cut 7,3", "cut 12,9", "paste 13,8");
            assertEquals(theSquareNamed("MainPlatform"), new TileKey(PAGE, 13, 8), "the name of a piece cut before a blank square");
            assertEquals(ui.getAutonomySession().getStore().getTileLength(new TileKey(PAGE, 13, 8)), 77, "and its length");
            // The station lost with a cut built over, let go of, is no error (OB-736)
            final List<String> asked = answering.asked();
            asked.removeIf(each -> each.startsWith(I18n.t("autosetup.ui.infoNamesForgotten")));
            assertEquals(asked, java.util.Collections.emptyList(), "Paste brought up an error");
        }
        finally
        {
            discard(editor);
        }
    }

    /**
     * What these steps lead to, "menu" being the menu's Paste where it is not gray: the page and setup, whether Paste is on,
     * the squares outlined as held or picked and whether there is a step to undo.  All of it is then taken back.
     */
    private static String after(Answering answering, LayoutEditor editor, String steps) throws Exception
    {
        final int asked = answering.asked().size();

        for (String step : steps.split(", "))
        {
            if (step.startsWith("menu") && enabled(editor, 13, 8, I18n.t("ui.paste"))) choose(editor, 13, 8, I18n.t("ui.paste"));
            else if (!step.isEmpty() && !step.startsWith("menu")) play(editor, step);
        }

        // A click lets go of the covered cut: the message on its station stays out of the next steps (OB-736)
        if (steps.contains("drag 6,3 7,3") && steps.endsWith("click 5,3"))
            assertTrue(answering.awaitAsked(asked + 1, 30000), "the station lost was not told: " + steps);

        Components.settle();

        boolean paste = enabled(editor, 13, 9, I18n.t("ui.paste"));
        String outlined = Components.onTheEventThread(() ->
        {
            StringBuilder out = new StringBuilder();

            for (LayoutDiagramComponent c : editor.getMarklinLayout().getAll())
            {
                javax.swing.border.Border border = square(editor, c.getX(), c.getY()).getBorder();

                if (border instanceof javax.swing.border.LineBorder && Arrays.asList(java.awt.Color.RED, new java.awt.Color(210, 0, 0))
                    .contains(((javax.swing.border.LineBorder) border).getLineColor())) out.append(c.getX()).append(',').append(c.getY()).append(' ');
            }

            return out.toString();
        });
        String end = new java.util.TreeMap<>(pageAndSetup(editor)) + " paste " + paste + " outlined " + outlined + " undo "
            + editor.canUndo();

        while (editor.canUndo()) play(editor, "undo");

        Components.onTheEventThread(() ->
        {
            editor.clearSelection();
            return Reflect.call(LayoutEditor.class, editor, "resetClipboard");
        });

        return end;
    }

    /**
     * A piece deleted while it is dragged is not put down where the button is let go: no error, and the delete is the one
     * step to undo.
     *
     * MUTATION: take the check of `lastComponent` out of `LayoutEditor.executeTool`.
     */
    @Test
    public void testAPieceDeletedWhileDraggedIsNotPutDown() throws Exception
    {
        final LayoutEditor editor = open();

        try
        {
            final List<String> all = pieces(editor);
            final LayoutLabel from = square(editor, 7, 3);

            Mouse.enter(from);
            Mouse.press(from, MouseEvent.BUTTON1);
            Components.run(() ->
            {
                editor.updateDrag(mouse(from, MouseEvent.MOUSE_DRAGGED, new java.awt.Point(8, 8)), from);
            });
            key(editor, KeyEvent.VK_DELETE, false);
            assertNull(editor.getMarklinLayout().getComponent(7, 3), "precondition: Delete took nothing");

            Mouse.enter(square(editor, 12, 9));
            Mouse.release(from, MouseEvent.BUTTON1);
            Components.settle();
            assertNull(editor.getMarklinLayout().getComponent(12, 9), "the deleted piece was put down");

            play(editor, "undo");
            assertEquals(pieces(editor), all, "the pieces after undoing the delete");
            assertFalse(editor.canUndo(), "the release left a step to undo");
        }
        finally
        {
            discard(editor);
        }
    }

    /** The picked squares, as the editor holds them. */
    private static String picked(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> editor.getSelection().all().stream()
            .map(at -> at.getX() + "," + at.getY()).sorted().collect(java.util.stream.Collectors.toList()).toString());
    }

    /** Where a station's caption is, or null. */
    private static String theCaptionOf(TileKey station)
    {
        return Components.onTheEventThread(() -> ui.getAutonomySession().getStore().getCaptions().entrySet().stream()
            .filter(e -> station.equals(e.getValue())).map(e -> e.getKey().getX() + "," + e.getKey().getY()).findFirst()
            .orElse(null));
    }

    /** Every piece on the page as its type and address, sorted. */
    private static List<String> pieces(LayoutEditor editor)
    {
        return Components.onTheEventThread(() -> editor.getMarklinLayout().getAll().stream()
            .map(c -> c.getType() + " " + c.getRawAddress()).sorted().collect(java.util.stream.Collectors.toList()));
    }

    /** The square the setup gives this name, or null. */
    private static TileKey theSquareNamed(String name)
    {
        return Components.onTheEventThread(() -> ui.getAutonomySession().getStore().getNamedTiles().stream()
            .filter(k -> name.equals(ui.getAutonomySession().getStore().getPointName(k))).findFirst().orElse(null));
    }

    private static void inTheSetup(java.util.function.Consumer<AutonomyCompanionStore> change)
    {
        Components.run(() -> change.accept(ui.getAutonomySession().getStore()));
    }

    /**
     * Does each step as the user does: a key (cut, copy, paste, rotate, over a square where one is given; undo, redo,
     * delete, escape), a click, a shift-click (pick), a drag, + or -, one of the four shifts from a square's menu, a text
     * typed after Control+T, or an address from the square's menu.
     */
    private static void play(LayoutEditor editor, String... steps) throws Exception
    {
        for (String step : steps)
        {
            String[] words = step.split(" ");
            String[] at = words.length < 2 ? null : words[1].split(",");
            LayoutLabel on = at == null ? null : square(editor, Integer.parseInt(at[0]), Integer.parseInt(at[1]));

            if (words[0].startsWith("shift"))
            {
                chooseIn(editor, Integer.parseInt(at[0]), Integer.parseInt(at[1]), I18n.t("layout.ui.menuDiagram"),
                    I18n.t("layout.ui." + words[0]));
            }
            else if (words[0].equals("+") || words[0].equals("-")) Components.press(Components.withText(editor, words[0]));
            else if (words[0].equals("fill")) Components.onTheEventThread(editor::fillSelection);
            else if (words[0].equals("address"))
            {
                editAddress(editor, Integer.parseInt(at[0]), Integer.parseInt(at[1]), words[2], null);
            }
            else if (words[0].equals("text"))
            {
                Mouse.enter(on);

                try (Answering answering = Answering.start(asked -> Answering.type("Up Line")))
                {
                    key(editor, KeyEvent.VK_T, true);
                    assertTrue(answering.awaitAsked(1, 10000), "Control+T asked nothing");
                }
            }
            else if (words[0].equals("click")) Mouse.click(on);
            else if (words[0].equals("pick")) Mouse.click(on, MouseEvent.BUTTON1, 1, InputEvent.SHIFT_DOWN_MASK);
            else if (words[0].equals("drag"))
            {
                String[] to = words[2].split(",");
                Mouse.drag(on, square(editor, Integer.parseInt(to[0]), Integer.parseInt(to[1])));
            }
            else
            {
                if (on != null) Mouse.enter(on);

                int key = Arrays.asList("cut", "copy", "paste", "rotate", "undo", "redo", "delete", "escape")
                    .indexOf(words[0]);
                key(editor, new int[] {KeyEvent.VK_X, KeyEvent.VK_C, KeyEvent.VK_V, KeyEvent.VK_R, KeyEvent.VK_Z,
                    KeyEvent.VK_Y, KeyEvent.VK_DELETE, KeyEvent.VK_ESCAPE}[key], key < 6);

                // With nothing held it asks to close the editor, and no key works under a question
                if (words[0].equals("escape")) Questions.closeAll();
            }

            Components.settle();
        }
    }

    // ---------------------------------------------------------------- the mouse

    /**
     * A click picks a square up, and a click on an empty square puts it down there: the square moves, and Save writes
     * it.
     *
     * MUTATION: make a plain click on a placed square copy rather than cut it, and the old square keeps its piece.
     */
    @Test
    public void testAClickPicksUpAndAClickPutsDown() throws Exception
    {
        final int fromX = 7, fromY = 2, toX = 7, toY = 8;

        LayoutDiagramComponent.componentType was = saved().getComponent(fromX, fromY).getType();

        LayoutEditor editor = open();

        assertNull(editor.getMarklinLayout().getComponent(toX, toY), "the square to put it on is not empty");

        Mouse.click(square(editor, fromX, fromY));

        assertTrue(editor.hasToolFlag(), "the click picked nothing up");

        Mouse.click(square(editor, toX, toY));

        assertNull(editor.getMarklinLayout().getComponent(fromX, fromY), "the square was copied, not moved");

        save(editor);

        assertNull(saved().getComponent(fromX, fromY), "the old square is still in the file");
        assertNotNull(saved().getComponent(toX, toY), "the new square is not in the file");
        assertEquals(saved().getComponent(toX, toY).getType(), was, "something else arrived");
    }

    /**
     * A drag carries a square from where the button went down to where it came up, and Undo takes it back.
     *
     * MUTATION: drop the release's `executeTool(target)`, or the square's press listener, and nothing lands.
     */
    @Test
    public void testADragMovesTheSquareAndUndoTakesItBack() throws Exception
    {
        final int fromX = 0, fromY = 3, toX = 0, toY = 9;

        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        LayoutDiagramComponent.componentType was = page.getComponent(fromX, fromY).getType();

        Mouse.drag(square(editor, fromX, fromY), square(editor, toX, toY));

        assertNull(page.getComponent(fromX, fromY), "the dragged square is still where it was");
        assertNotNull(page.getComponent(toX, toY), "nothing landed where the drag ended");
        assertEquals(page.getComponent(toX, toY).getType(), was);

        key(editor, KeyEvent.VK_Z, true);

        assertNotNull(page.getComponent(fromX, fromY), "Undo did not take the drag back");
        assertNull(page.getComponent(toX, toY), "Undo left a copy where the drag ended");

        discard(editor);
    }

    /**
     * Dragging a picked square carries the whole selection by the same step, and Undo puts it back.
     *
     * MUTATION: make the release lose the drag's vertical step (`moveSelection(dx, 0)`), or the square's press listener do
     * nothing, and the row stays.
     */
    @Test
    public void testDraggingTheSelectionMovesItAll() throws Exception
    {
        final int row = 2, to = 10, grab = 5;

        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        java.util.Map<Integer, LayoutDiagramComponent.componentType> was = row(page, row);

        assertTrue(was.size() >= 2, "the row holds fewer than two squares, so this tests little");
        assertTrue(row(page, to).isEmpty(), "the row to move to is not empty");

        chooseIn(editor, grab, row, selectionMenu(editor), I18n.t("layout.ui.menuSelectRow"));

        Mouse.drag(square(editor, grab, row), square(editor, grab, to));

        assertEquals(row(page, to), was, "the selection did not arrive whole");
        assertTrue(row(page, row).isEmpty(), "the selection's old row still holds squares");

        key(editor, KeyEvent.VK_Z, true);

        assertEquals(row(page, row), was, "Undo did not put the selection back");
        assertTrue(row(page, to).isEmpty(), "Undo left squares where the selection went");

        discard(editor);
    }

    /**
     * A selection dragged so that part of it would leave the diagram is refused, with the sentence saying so, and
     * nothing moves.
     *
     * MUTATION: drop the `fitsAfterMove` check and squares are lost off the edge.
     */
    @Test
    public void testASelectionDraggedOffTheDiagramIsRefused() throws Exception
    {
        final int row = 3, grab = 5;

        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        java.util.Map<Integer, LayoutDiagramComponent.componentType> was = row(page, row);

        chooseIn(editor, grab, row, selectionMenu(editor), I18n.t("layout.ui.menuSelectRow"));

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            // A whole row moved one square right: its last square would leave
            Mouse.drag(square(editor, grab, row), square(editor, grab + 1, row));

            assertTrue(answering.awaitAsked(1, 10000), "nothing was said about the refused move");

            assertEquals(answering.asked().get(0), I18n.t("layout.ui.errorSelectionWouldLeaveTheDiagram"));
        }

        Components.settle();

        assertEquals(row(page, row), was, "the refused move changed the row");

        assertFalse(editor.canUndo(), "the refused move left an undo step");
    }

    /**
     * A double click on the turnout asks for its address, as Control+A does.
     *
     * MUTATION: drop the double click's `editAddress` and nothing is asked.
     */
    @Test
    public void testADoubleClickOnTheTurnoutAsksItsAddress() throws Exception
    {
        LayoutEditor editor = open();

        try (Answering answering = Answering.start(message -> Answering.type("63")))
        {
            Mouse.click(square(editor, SWITCH_X, SWITCH_Y), MouseEvent.BUTTON1, 2, 0);

            assertTrue(answering.awaitAsked(1, 10000), "a double click asked nothing");
        }

        Components.settle();

        assertEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getLogicalAddress(), 63,
            "the address given was not taken");

        discard(editor);
    }

    /**
     * A middle click turns the square.
     *
     * MUTATION: drop the middle button's branch and the square keeps its heading.
     */
    @Test
    public void testAMiddleClickTurnsTheSquare() throws Exception
    {
        final int x = 6, y = 3;

        LayoutEditor editor = open();

        LayoutDiagramComponent square = editor.getMarklinLayout().getComponent(x, y);

        int was = square.getOrientation();

        Mouse.click(square(editor, x, y), MouseEvent.BUTTON2, 1, 0);

        assertEquals(editor.getMarklinLayout().getComponent(x, y).getOrientation(),
            (was + 1) % square.getNumOrientations(), "a middle click did not turn the track");

        discard(editor);
    }

    /**
     * The left or the middle click that closes a square's right-click menu only closes it (OB-568): it picks nothing up
     * and turns nothing, and the next click picks the square up as before.
     *
     * MUTATION: drop the `MenuClosingClick.drops` line from `LayoutLabel`'s mouseClicked and the closing click picks
     * the square up.
     */
    @Test
    public void testTheClickThatClosesAMenuOnlyClosesIt() throws Exception
    {
        final int x = 6, y = 3;

        LayoutEditor editor = open();

        int was = editor.getMarklinLayout().getComponent(x, y).getOrientation();

        assertNotNull(Mouse.rightClick(square(editor, 8, 3), 10000), "a right-click on 8,3 opened no menu");

        Mouse.click(square(editor, x, y));

        assertFalse(editor.hasToolFlag(), "the left click that closed the menu picked the square up");

        assertNotNull(Mouse.rightClick(square(editor, 8, 3), 10000), "a right-click on 8,3 opened no menu");

        Mouse.click(square(editor, x, y), MouseEvent.BUTTON2, 1, 0);

        assertEquals(editor.getMarklinLayout().getComponent(x, y).getOrientation(), was,
            "the middle click that closed the menu turned the square");

        Mouse.click(square(editor, x, y));

        assertTrue(editor.hasToolFlag(), "the click after it picked nothing up");

        discard(editor);
    }

    /**
     * The address popup on a sensor asks for its s88 contact, and the number typed is written to the file.
     *
     * MUTATION: drop the popup's feedback branch and its help text is not the s88 one.
     */
    @Test
    public void testTheAddressPopupGivesASensorItsContact() throws Exception
    {
        final int x = 3, y = 3;

        LayoutEditor editor = open();

        assertTrue(editor.getMarklinLayout().getComponent(x, y).isFeedback(), "the square is not a sensor");

        Mouse.enter(square(editor, x, y));

        try (Answering answering = Answering.start(message -> Answering.type("23")))
        {
            key(editor, KeyEvent.VK_A, true);

            assertTrue(answering.awaitAsked(1, 10000), "Control+A asked nothing");

            assertTrue(answering.asked().get(0).contains(I18n.t("layout.ui.helpFeedbackS88")),
                "the popup did not ask for an s88 contact: " + answering.asked());
        }

        Components.settle();

        save(editor);

        assertEquals(saved().getComponent(x, y).getLogicalAddress(), 23, "the contact did not reach the page file");
    }

    /**
     * The popup's DCC choice makes the turnout a DCC accessory, and the window reads it back so after Save.
     *
     * MUTATION: make `getProtocol` answer MM2 whichever is chosen, and the turnout stays MM2.
     */
    @Test
    public void testTheAddressPopupMakesTheTurnoutDcc() throws Exception
    {
        LayoutEditor editor = open();

        assertNotEquals(editor.getMarklinLayout().getComponent(SWITCH_X, SWITCH_Y).getProtocol(),
            org.traincontrol.base.Accessory.accessoryDecoderType.DCC, "the turnout is DCC already");

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

        key(editor, KeyEvent.VK_A, true);

        assertTrue(Components.waitFor(() -> addressField() != null, 10000), "Control+A opened no address popup");

        final java.awt.Window popup = SwingUtilities.getWindowAncestor(addressField());

        AbstractButton dcc = Components.withText(popup, "DCC");

        assertNotNull(dcc, "the popup offers no DCC");

        Components.press(dcc);
        Components.settle();

        Components.press(Components.find(popup, AbstractButton.class, b -> I18n.t("ui.ok").equals(b.getText())));

        assertTrue(Components.waitFor(() -> addressField() == null, 10000), "OK did not close the popup");

        Components.settle();

        save(editor);

        assertEquals(model.getLayout(PAGE).getComponent(SWITCH_X, SWITCH_Y).getProtocol(),
            org.traincontrol.base.Accessory.accessoryDecoderType.DCC, "the turnout read back is not DCC");
    }

    /**
     * The + button grows the page by a row and a column, and - shrinks it back.
     *
     * MUTATION: make + add rows only, and the page is no wider.
     */
    @Test
    public void testPlusGrowsThePageAndMinusShrinksIt() throws Exception
    {
        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        int sx = page.getSx(), sy = page.getSy();

        Components.press(Components.withText(editor, "+"));
        Components.settle();

        assertEquals(page.getSx(), sx + 1, "+ did not add a column");
        assertEquals(page.getSy(), sy + 1, "+ did not add a row");

        Components.press(Components.withText(editor, "-"));
        Components.settle();

        assertEquals(page.getSx(), sx, "- did not take the column away");
        assertEquals(page.getSy(), sy, "- did not take the row away");

        discard(editor);
    }

    /**
     * Undo and redo give the page the size it had with every piece, name and caption, one step at a time: through + and -,
     * the four shifts, and - on a last row and column that held a piece and a caption (OB-670).  A square picked outside
     * the page an undo makes smaller is let go of.
     *
     * MUTATION: leave `resize` out of `LayoutEditorUndo.show`, and this fails; leave `fitsAfterMove` out of
     * `LayoutEditorSelection.follow`, and only its last part does.
     */
    @Test
    public void testUndoAndRedoGiveThePageItsSizeBack() throws Exception
    {
        LayoutEditor editor = open();

        try
        {
            LayoutDiagram page = editor.getMarklinLayout();
            List<String> were = new java.util.ArrayList<>();

            play(editor, "+");
            int right = page.getSx() - 1, bottom = page.getSy() - 1;
            inTheSetup(setup -> setup.setCaption(new TileKey(PAGE, 1, bottom), theSquareNamed("MainPlatform")));
            were.add(sizeAndContents(editor));

            for (String step : new String[] {"copy 8,3, paste " + right + ",1", "copy 5,3, paste 0," + bottom,
                "pick " + right + ",1, pick 0," + bottom + ", delete", "-", "shiftDown 0,1", "+", "shiftLeft 3,1", "-",
                "shiftRight 0,1", "shiftUp 0,0"})
            {
                play(editor, step.split(", "));
                were.add(sizeAndContents(editor));
            }

            for (String way : new String[] {"undo", "redo", "undo"})
            {
                for (int i = 1; i < were.size(); i++)
                {
                    play(editor, way);
                    assertEquals(sizeAndContents(editor), were.get(way.equals("undo") ? were.size() - 1 - i : i), way + " " + i);
                }
            }

            play(editor, "pick 2," + bottom, "undo");
            assertEquals(picked(editor), "[]", "a square is picked outside the page");
        }
        finally
        {
            discard(editor);
        }
    }

    /** The page's size as it is and as the heading's tooltip says it, and its pieces, names and captions by square. */
    private static String sizeAndContents(LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
        {
            LayoutDiagram page = editor.getMarklinLayout();
            AutonomyCompanionStore setup = ui.getAutonomySession().getStore();
            java.util.Set<String> parts = new java.util.TreeSet<>();

            page.getAll().forEach(c -> parts.add(c.getType() + " " + c.getRawAddress() + " at " + c.getX() + "," + c.getY()));
            setup.getNamedTiles().forEach(at -> parts.add(setup.getPointName(at) + " at " + at));
            setup.getCaptions().forEach((at, station) -> parts.add("caption at " + at + " of " + station));

            return page.getSx() + " x " + page.getSy() + " " + parts + " " + Components.find(editor,
                javax.swing.JLabel.class, l -> I18n.t("layout.ui.sectionDiagramSize").equals(l.getText())).getToolTipText();
        });
    }

    /**
     * A piece placed in the last column stops - from shrinking the page, and says why.
     *
     * MUTATION: drop the `edgesAreEmpty` check and the piece is cut off with the column.
     */
    @Test
    public void testMinusRefusesToCutOffTrack() throws Exception
    {
        LayoutEditor editor = open();

        LayoutDiagram page = editor.getMarklinLayout();

        // An empty edge first, so the page could shrink but for the piece placed below
        Components.press(Components.withText(editor, "+"));
        Components.settle();

        int sx = page.getSx(), sy = page.getSy();

        LayoutLabel straight = Components.find(editor, LayoutLabel.class, label -> editor.getGridX(label) == -1
            && label.getComponent() != null
            && label.getComponent().getType() == LayoutDiagramComponent.componentType.STRAIGHT);

        Mouse.click(straight);
        Mouse.click(square(editor, sx - 1, 0));

        assertNotNull(page.getComponent(sx - 1, 0), "the piece was not placed in the last column");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.press(Components.withText(editor, "-"));

            assertTrue(answering.awaitAsked(1, 10000), "- said nothing");

            assertEquals(answering.asked().get(0), I18n.t("layout.ui.errorEdgesNotEmpty"));
        }

        Components.settle();

        assertEquals(page.getSx(), sx, "the page shrank over the piece");
        assertNotNull(page.getComponent(sx - 1, 0), "the piece was lost");

        discard(editor);
    }

    /**
     * The Addresses box writes every accessory's address on the diagram, and takes them off again.
     *
     * MUTATION: make the box's handler do nothing, and the page's address setting stays.
     */
    @Test
    public void testTheAddressesBoxShowsTheAddresses() throws Exception
    {
        LayoutEditor editor = open();

        final AbstractButton box = Components.withText(editor, I18n.t("layout.ui.addresses"));

        assertNotNull(box, "there is no Addresses box");

        boolean shown = editor.getMarklinLayout().getShowAddress();

        Components.press(box);
        Components.settle();

        assertEquals(editor.getMarklinLayout().getShowAddress(), !shown, "the Addresses box changed nothing");

        Components.press(box);
        Components.settle();

        assertEquals(editor.getMarklinLayout().getShowAddress(), shown, "a second press did not put it back");
    }

    /**
     * In the autonomy editor, Control+G shows the track lengths and hides them again.
     *
     * MUTATION: drop Control+G's `toggleTrackLengths` call and the box does not change.
     */
    @Test
    public void testControlGShowsTheLengthsInTheAutonomyEditor() throws Exception
    {
        TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, true);

        try
        {
            LayoutEditor editor = theAutonomyEditorTheEditButtonOpens();

            JCheckBox lengths = AutonomyEditorPanel.of(editor).getShowLengths();

            boolean shown = lengths.isSelected();

            key(editor, KeyEvent.VK_G, true);

            assertEquals(lengths.isSelected(), !shown, "Control+G did not change Track Lengths");

            key(editor, KeyEvent.VK_G, true);

            assertEquals(lengths.isSelected(), shown, "a second Control+G did not put it back");
        }
        finally
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);
        }
    }

    /**
     * Switching the editor between Track Diagram and Autonomy Setup a few times leaves no listener behind on the
     * diagram's viewport.
     *
     * MUTATION: drop the `leaving.letGoOfTheDiagram()` call in LayoutEditor.setAutonomyMode and the count grows
     * with each round trip.
     */
    @Test
    public void testSwitchingModesLeavesNoListenerOnTheDiagramsViewport() throws Exception
    {
        TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, true);

        try
        {
            final LayoutEditor editor = theAutonomyEditorTheEditButtonOpens();

            final int first = viewportListeners(editor);

            assertTrue(first > 0, "precondition: the diagram's viewport was not found");

            try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
            {
                for (int round = 1; round <= 3; round++)
                {
                    Components.press(Components.withText(editor, I18n.t("layout.ui.sidebarTrack")));

                    assertTrue(Components.waitFor(() -> !editor.isAutonomyMode(), 30000), "the Track Diagram tab did not switch");

                    Components.settle();

                    Components.press(Components.withText(editor, I18n.t("layout.ui.sidebarAutonomy")));

                    assertTrue(Components.waitFor(() -> editor.isAutonomyMode() && AutonomyEditorPanel.of(editor) != null, 30000),
                        "the Autonomy Setup tab did not switch");

                    Components.settle();

                    assertEquals(viewportListeners(editor), first, "after " + round + " round trips the diagram's viewport has"
                        + " more listeners than on first entering Autonomy Setup");
                }
            }

            Components.press(Components.withText(editor, I18n.t("ui.cancel")));

            assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 10000), "the autonomy editor did not close");
        }
        finally
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);
        }
    }

    /** How many component listeners the viewport holding the diagram's squares has. */
    private static int viewportListeners(final LayoutEditor editor)
    {
        return Components.onTheEventThread(() ->
        {
            LayoutLabel any = Components.find(editor, LayoutLabel.class, label -> true);

            javax.swing.JViewport viewport = Components.find(editor, javax.swing.JViewport.class,
                v -> any != null && SwingUtilities.isDescendingFrom(any, v));

            return viewport == null ? 0 : viewport.getComponentListeners().length;
        });
    }

    /**
     * The track editor's Text Labels box says whether the page's text is shown, after the autonomy editor has hidden it
     * (FR-133, OB-364).
     *
     * MUTATION: drop the `showTextCheckbox.setSelected(!l.getEditHideText())` line in the LayoutEditor constructor and
     * the box opens ticked over hidden text.
     */
    @Test
    public void testTheTextLabelsBoxAgreesWithThePageAfterTheAutonomyEditor() throws Exception
    {
        TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, true);

        try
        {
            final LayoutEditor autonomy = theAutonomyEditorTheEditButtonOpens();

            AbstractButton text = Components.find(autonomy, JCheckBox.class,
                b -> I18n.t("layout.ui.textLabels").equals(b.getText()) && b.isShowing());

            assertNotNull(text, "the autonomy editor has no Text Labels box");

            // Unticked, as it opens by default
            if (text.isSelected())
            {
                Components.press(text);
                Components.settle();
            }

            assertTrue(autonomy.getMarklinLayout().getEditHideText(), "the unticked box did not hide the text");

            Components.press(Components.withText(autonomy, I18n.t("ui.cancel")));

            assertTrue(Components.waitFor(() -> !autonomy.isDisplayable(), 10000), "the autonomy editor did not close");
        }
        finally
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);
        }

        LayoutEditor editor = open();

        JCheckBox box = (JCheckBox) Components.withText(editor, I18n.t("layout.ui.textLabels"));

        assertTrue(editor.getMarklinLayout().getEditHideText(), "the page shows its text, so the box has nothing to agree with");

        assertEquals(box.isSelected(), !editor.getMarklinLayout().getEditHideText(),
            "the Text Labels box is ticked while the page's text is hidden");
    }

    /**
     * A text label being dragged is carried where it was taken hold of, under the pointer, as the diagram draws it: the
     * labels' own font at this zoom, with their white halo (OB-478).  On a page of its own, in memory.
     *
     * MUTATION: hold the picture at 0,0 instead of `grab` in `LayoutEditor.pickUpText`, and this fails.
     */
    @Test
    public void testADraggedTextLabelStaysUnderThePointer() throws Exception
    {
        final LayoutEditor editor = aTextTileEditor();

        try
        {
            String failure = Components.onTheEventThread(() ->
            {
                LayoutLabel label = square(editor, 3, 2);

                StationCaption drawn = Components.find(label.getParent(), StationCaption.class,
                    c -> TEXT.equals(c.getText()));

                if (drawn == null) return "precondition: the diagram draws no words for the text tile";

                java.awt.Point press = new java.awt.Point(6, label.getHeight() / 2);
                java.awt.Point to = new java.awt.Point(press.x + 47, press.y + 31);

                editor.beginDrag(mouse(label, MouseEvent.MOUSE_PRESSED, press), label);
                editor.updateDrag(mouse(label, MouseEvent.MOUSE_DRAGGED, to), label);

                javax.swing.JLabel ghost = carried(editor);

                editor.endDrag(mouse(label, MouseEvent.MOUSE_RELEASED, to), label);

                if (ghost == null) return "nothing is carried on the editor's drag layer while the label is dragged";

                java.awt.Point was = SwingUtilities.convertPoint(drawn, 0, 0, editor.getLayeredPane());
                java.awt.Point at = ghost.getLocation();

                if (Math.abs(at.x - (was.x + 47)) > 2 || Math.abs(at.y - (was.y + 31)) > 2)
                {
                    return "the dragged label is at " + at + ", not where the pointer carried it from " + was
                        + " (47 across, 31 down)";
                }

                // The same picture as the diagram's own: its font, size, color and halo
                java.awt.image.BufferedImage own = new java.awt.image.BufferedImage(drawn.getWidth(),
                    drawn.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);

                java.awt.Graphics2D g = own.createGraphics();

                drawn.paint(g);
                g.dispose();

                java.awt.Image carried = ((javax.swing.ImageIcon) ghost.getIcon()).getImage();

                java.awt.image.BufferedImage copy = new java.awt.image.BufferedImage(own.getWidth(), own.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);

                g = copy.createGraphics();
                g.drawImage(carried, 0, 0, null);
                g.dispose();

                if (carried.getWidth(null) != own.getWidth()) return "the dragged label is not the size the diagram draws";

                for (int x = 0; x < own.getWidth(); x++)
                {
                    for (int y = 0; y < own.getHeight(); y++)
                    {
                        if (own.getRGB(x, y) != copy.getRGB(x, y))
                        {
                            return "the dragged label is not drawn as the diagram draws it (font, color or halo), at "
                                + x + "," + y;
                        }
                    }
                }

                return null;
            });

            assertNull(failure, String.valueOf(failure));

            assertNull(carried(editor), "the dragged label stayed on the window after the release");
        }
        finally
        {
            dispose(editor);
        }
    }

    /**
     * A text label pressed and not yet moved is held where it lies, not at the window's corner, and a plain click leaves
     * nothing behind (OB-478).
     *
     * MUTATION: drop the `moveCaptionGhost` call from `LayoutEditor.pickUpText`, and this fails.
     */
    @Test
    public void testAPressedTextLabelIsHeldWhereItLies() throws Exception
    {
        final LayoutEditor editor = aTextTileEditor();

        try
        {
            String failure = Components.onTheEventThread(() ->
            {
                LayoutLabel label = square(editor, 3, 2);
                java.awt.Point press = new java.awt.Point(6, label.getHeight() / 2);

                editor.beginDrag(mouse(label, MouseEvent.MOUSE_PRESSED, press), label);

                javax.swing.JLabel ghost = carried(editor);
                java.awt.Point at = ghost == null ? null : ghost.getLocation();

                editor.endDrag(mouse(label, MouseEvent.MOUSE_RELEASED, press), label);

                java.awt.Point lies = SwingUtilities.convertPoint(Components.find(label.getParent(), StationCaption.class,
                    c -> TEXT.equals(c.getText())), 0, 0, editor.getLayeredPane());

                if (at == null) return "nothing is held on the press";

                return Math.abs(at.x - lies.x) > 2 || Math.abs(at.y - lies.y) > 2
                    ? "the pressed label is held at " + at + ", not where it lies, " + lies : null;
            });

            assertNull(failure, String.valueOf(failure));
            assertNull(carried(editor), "a click on the label left a copy of it on the window");
        }
        finally
        {
            dispose(editor);
        }
    }

    /**
     * Escape while a text label, or a piece of track, is being dragged puts it down where it was: the copy and the
     * "copied" outline go, the release that follows moves nothing and leaves nothing to undo, and the next click places
     * nothing (OB-478).
     *
     * MUTATION: drop the single-tile branch from `LayoutEditor.letGoOfWhateverIsHeld`, or its `refreshSelectionBorders`
     * or `resetClipboard`, and this fails.
     */
    @Test
    public void testEscapePutsADraggedTextLabelBack() throws Exception
    {
        final LayoutEditor editor = aTextTileEditor();

        try
        {
            escapeADragFrom(editor, 3, 2);
            escapeADragFrom(editor, 1, 4);
        }
        finally
        {
            dispose(editor);
        }
    }

    /** Picks up the tile at x,y, drags it over 7,4, presses Escape, releases, and checks that nothing moved. */
    private static void escapeADragFrom(final LayoutEditor editor, int x, int y) throws Exception
    {
        final LayoutLabel label = square(editor, x, y);
        final LayoutLabel over = square(editor, 7, 4);
        final java.awt.Point press = new java.awt.Point(6, label.getHeight() / 2);
        final LayoutDiagramComponent.componentType type = editor.getMarklinLayout().getComponent(x, y).getType();

        Components.run(() ->
        {
            editor.beginDrag(mouse(label, MouseEvent.MOUSE_PRESSED, press), label);
            editor.updateDrag(mouse(label, MouseEvent.MOUSE_DRAGGED, new java.awt.Point(press.x + 160, press.y + 80)),
                label);
            editor.receiveMoveEvent(mouse(over, MouseEvent.MOUSE_MOVED, press), over);

            editor.dispatchEvent(new KeyEvent(editor, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED));
        });

        Components.drain(5);

        assertTrue(editor.isDisplayable(), "Escape closed the editor instead of putting the " + type + " down");
        assertNull(carried(editor), "Escape left the dragged " + type + " on the window");

        javax.swing.border.Border outline = Components.onTheEventThread(() -> square(editor, x, y).getBorder());

        assertFalse(outline instanceof javax.swing.border.LineBorder
            && java.awt.Color.RED.equals(((javax.swing.border.LineBorder) outline).getLineColor()),
            "the " + type + " kept its \"copied\" outline after Escape");

        Components.run(() -> editor.endDrag(mouse(label, MouseEvent.MOUSE_RELEASED, press), label));

        Components.drain(5);

        LayoutDiagramComponent still = editor.getMarklinLayout().getComponent(x, y);

        assertTrue(still != null && still.getType() == type, "the " + type + " left its square after Escape");
        assertNull(editor.getMarklinLayout().getComponent(7, 4), "the release after Escape dropped the " + type);
        assertFalse(editor.canUndo(), "the release after Escape left a step to undo");

        // And disarmed: the next click elsewhere places nothing
        Components.run(() -> editor.receiveClickEvent(mouse(over, MouseEvent.MOUSE_CLICKED, press), over));

        Components.drain(5);

        assertNull(editor.getMarklinLayout().getComponent(7, 4), "a click after Escape put the " + type + " down");
        assertEquals(editor.getMarklinLayout().getComponent(x, y).getType(), type,
            "a click after Escape moved the " + type);
    }

    /** The words on the text tile the claims below drag. */
    private static final String TEXT = "Yard sidings";

    /** A track editor, on a page of its own in memory, with a text tile at 3,2, a straight at 1,4 and nothing else. */
    private static LayoutEditor aTextTileEditor() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("OB-478", 12, 6, null, null);

        page.addComponent(LayoutDiagramComponent.componentType.TEXT, 3, 2, 0, 0, 0, 0,
            org.traincontrol.base.Accessory.accessoryDecoderType.MM2, TEXT);
        support.Diagrams.straight(page, 1, 4);

        return anEditorOf(page);
    }

    /** A track editor on this page, in memory, once it has drawn the square at 3,2. */
    private static LayoutEditor anEditorOf(final LayoutDiagram page) throws Exception
    {
        final LayoutEditor editor = Components.onTheEventThread(() ->
        {
            LayoutEditor made = new LayoutEditor(page, 40, ui, 0);

            made.render();

            return made;
        });

        assertTrue(Components.waitFor(() -> square(editor, 3, 2) != null, 30000), "the editor drew no squares");

        Components.settle();

        return editor;
    }

    private static void dispose(final LayoutEditor editor)
    {
        Components.run(() -> editor.dispose());
    }

    /** What the editor carries on its drag layer, or null. */
    private static javax.swing.JLabel carried(final LayoutEditor editor)
    {
        return Components.find(editor.getLayeredPane(), javax.swing.JLabel.class,
            g -> editor.getLayeredPane().getLayer(g) == javax.swing.JLayeredPane.DRAG_LAYER);
    }

    /** A left-button mouse event at a point on a square, which is all the editor's drag handlers read off it. */
    private static MouseEvent mouse(LayoutLabel on, int id, java.awt.Point at)
    {
        return new MouseEvent(on, id, 0L, InputEvent.BUTTON1_DOWN_MASK, at.x, at.y, 1, false, MouseEvent.BUTTON1);
    }

    // ---------------------------------------------------------------- the editor

    private static LayoutDiagram saved() throws Exception
    {
        String url = "file:///" + sandbox.getFolder().getAbsolutePath().replace('\\', '/') + "/";

        CS2File parser = new CS2File(url, null);

        parser.setLayoutDataLoc(url);

        for (LayoutDiagram page : support.LayoutSandbox.wired(model, parser))
        {
            if (PAGE.equals(page.getName())) return page;
        }

        fail("the page file " + PAGE + " could not be read back");

        return null;
    }

    /** Opens the track editor with the main window's Edit button, and waits for its squares. */
    private static LayoutEditor open() throws Exception
    {
        assertTrue(Components.waitFor(() -> editButton().isEnabled(), 30000), "the Edit button never came back");

        Components.press(editButton());

        assertTrue(Components.waitFor(() -> editorOpen() != null
            && square(editorOpen(), SWITCH_X, SWITCH_Y) != null, 30000), "the Edit button opened no editor");

        Components.settle();

        LayoutEditor editor = editorOpen();

        assertFalse(editor.isAutonomyMode(), "the Edit button opened the autonomy editor, not the track editor");

        return editor;
    }

    /** The autonomy editor the Edit button opens once the button is back, settled; the claim fails when none opens. */
    private static LayoutEditor theAutonomyEditorTheEditButtonOpens() throws Exception
    {
        assertTrue(Components.waitFor(() -> editButton().isEnabled(), 30000), "the Edit button never came back");

        Components.press(editButton());

        assertTrue(Components.waitFor(() -> editorOpen() != null && editorOpen().isAutonomyMode()
            && AutonomyEditorPanel.of(editorOpen()) != null, 30000), "the Edit button opened no autonomy editor");

        Components.settle();

        return editorOpen();
    }

    private static AbstractButton editButton()
    {
        return Components.withText(ui, I18n.t("ui.main.editLayout"));
    }

    private boolean editButtonIsBack()
    {
        return editorOpen() == null && editButton().isEnabled();
    }

    private static LayoutEditor editorOpen()
    {
        return Components.onTheEventThread(() ->
        {
            for (Frame frame : Frame.getFrames())
            {
                if (frame instanceof LayoutEditor && frame.isDisplayable()) return (LayoutEditor) frame;
            }

            return null;
        });
    }

    /** The diagram's square at this column and row, as drawn now. */
    private static LayoutLabel square(final LayoutEditor editor, final int x, final int y)
    {
        return Components.find(editor, LayoutLabel.class,
            label -> editor.getGridX(label) == x && editor.getGridY(label) == y);
    }

    /** Save, and the main window's reload of the page after it. */
    private static void save(final LayoutEditor editor) throws Exception
    {
        Components.press(Components.withText(editor, I18n.t("layout.ui.saveChanges")));

        assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 10000), "Save did not close the editor");

        assertTrue(Components.waitFor(() -> editButton().isEnabled(), 30000), "the window did not reload the page");
    }

    /** Cancel, answering Yes to throwing the changes away. */
    private static void discard(final LayoutEditor editor) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            Components.press(Components.withText(editor, I18n.t("ui.cancel")));

            assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 10000), "Cancel did not close the editor");
        }

        assertTrue(Components.waitFor(() -> editButton().isEnabled(), 30000), "the window did not reload the page");
    }

    /**
     * A key pressed in the editor.  Dispatched at the frame, which is this window's focus owner by construction (see
     * `testEscapeClosesTheEditor`).  A private stand-in for the shared keys helper.
     */
    private static void key(final LayoutEditor editor, final int code, final boolean control)
    {
        SwingUtilities.invokeLater(() -> editor.dispatchEvent(new KeyEvent(editor, KeyEvent.KEY_PRESSED,
            System.currentTimeMillis(), control ? InputEvent.CTRL_DOWN_MASK : 0, code, KeyEvent.CHAR_UNDEFINED)));

        Components.settle();
    }

    /** Right-clicks the square and chooses the item that says this, at the menu's top level or one submenu down. */
    private static void choose(LayoutEditor editor, int x, int y, final String text)
    {
        JPopupMenu menu = Mouse.rightClick(square(editor, x, y), 10000);

        assertNotNull(menu, "a right-click on " + x + "," + y + " opened no menu");

        JMenuItem item = Components.find(menu, JMenuItem.class,
            i -> text.equals(i.getText()) && !(i instanceof JMenu) && i.getParent() == menu);

        assertNotNull(item, "the menu at " + x + "," + y + " has no item \"" + text + "\"");
        assertTrue(item.isEnabled(), "\"" + text + "\" is greyed out");

        Mouse.choose(item);
    }

    /** Whether the square's right-click menu has this item switched on; the menu is closed again. */
    private static boolean enabled(LayoutEditor editor, int x, int y, final String text)
    {
        JPopupMenu menu = Mouse.rightClick(square(editor, x, y), 10000);

        assertNotNull(menu, "a right-click on " + x + "," + y + " opened no menu");

        JMenuItem item = Components.find(menu, JMenuItem.class,
            i -> text.equals(i.getText()) && i.getParent() == menu);

        assertNotNull(item, "the menu has no item \"" + text + "\"");

        boolean on = item.isEnabled();

        Mouse.closeMenus();

        return on;
    }

    /** The selection submenu's title as it reads now, with the count of picked squares. */
    private static String selectionMenu(LayoutEditor editor)
    {
        return I18n.f("layout.ui.menuSelection", editor.getSelection().size());
    }

    /** Right-clicks the square and chooses an item of one of its submenus. */
    private static void chooseIn(LayoutEditor editor, int x, int y, final String submenu, final String text)
    {
        JPopupMenu menu = Mouse.rightClick(square(editor, x, y), 10000);

        assertNotNull(menu, "a right-click on " + x + "," + y + " opened no menu");

        JMenu sub = Components.find(menu, JMenu.class, m -> submenu.equals(m.getText()));

        assertNotNull(sub, "the menu has no submenu \"" + submenu + "\"");

        JMenuItem item = Components.find(sub, JMenuItem.class, i -> i != sub && text.equals(i.getText()));

        assertNotNull(item, "the submenu \"" + submenu + "\" has no item \"" + text + "\"");
        assertTrue(item.isEnabled(), "\"" + text + "\" is greyed out");

        Mouse.choose(item);
    }

    /** Every square's heading, by "x,y". */
    private static java.util.Map<String, Integer> headings(LayoutDiagram page)
    {
        java.util.Map<String, Integer> out = new java.util.HashMap<>();

        for (LayoutDiagramComponent c : page.getAll()) out.put(c.getX() + "," + c.getY(), c.getOrientation());

        return out;
    }

    /** What stands on each square of a row, by column. */
    private static java.util.Map<Integer, LayoutDiagramComponent.componentType> row(LayoutDiagram page, int y)
    {
        java.util.Map<Integer, LayoutDiagramComponent.componentType> out = new java.util.TreeMap<>();

        for (int x = 0; x < page.getSx(); x++)
        {
            if (page.getComponent(x, y) != null) out.put(x, page.getComponent(x, y).getType());
        }

        return out;
    }

    /**
     * With the protocol picked in the address popup (null: as it is), what its box holds after each move, each after a space.  A move
     * is how, then the text to start from: "+" or "-" its up or down arrow, "u" or "d" the Up or Down key in the box.
     */
    private static String stepped(JTextField field, String protocol, String... moves)
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JSpinner arrows = (javax.swing.JSpinner) SwingUtilities.getAncestorOfClass(
                javax.swing.JSpinner.class, field);
            StringBuilder out = new StringBuilder();

            if (protocol != null) Components.withText(arrows.getParent(), protocol).doClick();

            for (String move : moves)
            {
                char how = move.charAt(0);

                field.setText(move.substring(1));

                if (how == '+' || how == '-')
                {
                    Components.find(arrows, AbstractButton.class, b -> (how == '+' ? "Spinner.nextButton"
                        : "Spinner.previousButton").equals(b.getName())).doClick();
                }
                else
                {
                    field.dispatchEvent(new KeyEvent(field, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                        how == 'u' ? KeyEvent.VK_UP : KeyEvent.VK_DOWN, KeyEvent.CHAR_UNDEFINED));
                }

                out.append(' ').append(field.getText());
            }

            return out.toString();
        });
    }

    /**
     * Control+A over the square, `typed` given on the protocol picked (null for none) and refused, then on the popup
     * shown again `fixed` given, or Cancel when null.  The reason given, and what the popup shown again held as
     * "text|protocol".
     */
    private static List<String> askedTwice(LayoutEditor editor, int x, int y, final String protocol, final String typed,
        final String fixed) throws Exception
    {
        final java.util.concurrent.atomic.AtomicInteger shown = new java.util.concurrent.atomic.AtomicInteger();
        final List<String> out = new java.util.ArrayList<>();

        Mouse.enter(square(editor, x, y));

        try (Answering answering = Answering.start(message -> shown.get() == 1 ? Answering.type(typed)
            : shown.get() == 2 ? Answering.pressAt(0)
            : fixed == null ? Answering.press(I18n.t("ui.cancel")) : Answering.type(fixed)).looking(dialog ->
            {
                AbstractButton picked = protocol == null ? null : Components.withText(dialog, protocol);

                if (shown.incrementAndGet() == 1 && picked != null) picked.doClick();

                if (shown.get() == 2)
                {
                    out.add(((javax.swing.JOptionPane) Components.find(dialog, javax.swing.JOptionPane.class, null))
                        .getMessage().toString());
                }

                if (shown.get() == 3)
                {
                    out.add(Components.find(dialog, JTextField.class, JTextField::isVisible).getText() + "|"
                        + (picked != null && picked.isSelected() ? protocol : null));
                }
            }))
        {
            key(editor, KeyEvent.VK_A, true);

            assertTrue(answering.awaitAsked(3, 10000), "Control+A did not ask, refuse and ask again: "
                + answering.asked());
        }

        Components.settle();

        return out;
    }

    private static JTextField addressField()
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!(window instanceof JDialog) || !window.isShowing()) continue;

                LayoutEditorAddressPopup popup = Components.find(window, LayoutEditorAddressPopup.class, null);

                if (popup != null) return Components.find(popup, JTextField.class, JTextField::isVisible);
            }

            return null;
        });
    }

    /** The address popup, once shown, given `typed` (null: as it is) and then `then`; returns once it has gone. */
    private static void given(final String typed, final java.util.function.Consumer<JTextField> then)
    {
        assertTrue(Components.waitFor(() -> addressField() != null, 10000), "no address popup");

        final JTextField field = addressField();

        SwingUtilities.invokeLater(() ->
        {
            if (typed != null) field.setText(typed);
            then.accept(field);
        });

        assertTrue(Components.waitFor(() -> addressField() == null, 10000), "the address popup stayed");
        Components.settle();
    }

    /** Clicks the button that says this in the window the box is in. */
    private static void pressIn(JTextField box, Object says)
    {
        Components.find(SwingUtilities.getWindowAncestor(box), AbstractButton.class, b -> says.equals(b.getText()))
            .doClick();
    }

    /**
     * A key pressed twice before its question is up asks once: Control+T, Control+A, and Escape with an unsaved edit
     * (OB-652).
     *
     * MUTATION: have `aQuestionIsUp` answer false, and this fails.
     */
    @Test
    public void testAKeyPressedTwiceAsksOnce() throws Exception
    {
        LayoutEditor editor = open();

        Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));
        key(editor, KeyEvent.VK_R, true);
        Components.settle();

        assertTrue(editor.canUndo(), "precondition: nothing is unsaved");

        for (int code : new int[] {KeyEvent.VK_T, KeyEvent.VK_A, KeyEvent.VK_ESCAPE})
        {
            Mouse.enter(square(editor, SWITCH_X, SWITCH_Y));

            // Both in one event, so the second is waiting when the question opens; asked twice, two are up at once
            SwingUtilities.invokeLater(() ->
            {
                for (int press = 0; press < 2; press++)
                {
                    editor.dispatchEvent(new KeyEvent(editor, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                        code == KeyEvent.VK_ESCAPE ? 0 : KeyEvent.CTRL_DOWN_MASK, code, KeyEvent.CHAR_UNDEFINED));
                }
            });

            assertTrue(Components.waitFor(() -> questionsUp() > 0, 10000), "precondition: key " + code + " asked nothing");
            Components.settle();

            assertEquals(questionsUp(), 1, "key " + code);

            Questions.closeAll();
        }

        discard(editor);
    }

    private static int questionsUp()
    {
        return Components.onTheEventThread(() -> (int) java.util.Arrays.stream(java.awt.Window.getWindows())
            .filter(window -> window instanceof JDialog && window.isShowing() && ((JDialog) window).isModal()).count());
    }

    /** The refusal on screen, once it shows, as "title|message type|message", answered with its OK. */
    private static String refusalAnswered()
    {
        final String[] seen = new String[1];

        assertTrue(Components.waitFor(() -> (seen[0] = Components.onTheEventThread(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                javax.swing.JOptionPane pane = window instanceof JDialog && window.isShowing() ? Components.find(window,
                    javax.swing.JOptionPane.class, p -> p.getMessage() instanceof String) : null;

                if (pane == null) continue;

                Components.find(pane, AbstractButton.class, null).doClick();

                return ((JDialog) window).getTitle() + "|" + pane.getMessageType() + "|" + pane.getMessage();
            }

            return null;
        })) != null, 10000), "no refusal shown");

        return seen[0];
    }
}
