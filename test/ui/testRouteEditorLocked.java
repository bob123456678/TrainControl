package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.table.TableModel;
import javax.swing.text.JTextComponent;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.NodeRouteCommand;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.AccessoryCommands;
import support.Components;
import support.Contrast;
import support.Display;
import support.Keys;
import support.Mouse;
import support.RouteEditing;

/**
 * A route belonging to the Central Station opens to be read, and cannot be changed: the station sends it again on the
 * next sync.  Both halves are tested: the marks in the rows (plus, trash, copy) must not be DRAWN, and the actions
 * must REFUSE.
 */
public class testRouteEditorLocked
{
    /** The plus is not offered on a route that is not ours to change. */
    @Test
    public void testALockedRouteOffersNoWayToAddACommand() throws Exception
    {
        onARoute(true, frame ->
        {
            assertFalse(frame.isEditable(), "a route the station owns is not this window's to change");

            assertFalse(offers(frame, RouteEditing.commandButton(frame, "route.ui.menuAddCommand")),
                "the command list is still showing its plus, so the route can be added to - which is "
                + "exactly what a locked route must not allow");

            assertFalse(offers(frame, RouteEditing.notOnTheCommands(frame, "route.ui.menuAddCondition")),
                "and the condition list is showing its own");
        });
    }

    /**
     * OB-397: a locked route with no conditions still says, above them, that it belongs to the Central Station.
     *
     * MUTATION: in `becomeReadOnly`, drop `readsAs.setVisible(true)`, and the line is hidden.
     */
    @Test
    public void testALockedRouteWithNoConditionsSaysWhoseItIs() throws Exception
    {
        needsADisplay();

        RouteEditing.with(() -> editorOf(aRoute(true, 80)), frame ->
        {
            RouteEditing.show(frame);

            final String explains = I18n.t("route.ui.frameLockedExplains");

            JLabel line = Components.find(frame, JLabel.class, l -> explains.equals(l.getText()));

            assertNotNull(line, "the locked route's window has no line saying " + explains);
            assertTrue(Components.onTheEventThread(() -> line.isShowing() && line.getHeight() > 0),
                "the line saying the route belongs to the Central Station is hidden");
        });
    }

    /** And is offered on an ordinary one, or the test above would pass on a window that shows nothing. */
    @Test
    public void testAnOrdinaryRouteStillOffersIt() throws Exception
    {
        onARoute(false, frame ->
        {
            assertTrue(frame.isEditable(), "a local route is editable");

            assertTrue(offers(frame, RouteEditing.commandButton(frame, "route.ui.menuAddCommand")),
                "a local route lost its plus, which would make the editor useless rather than safe");
        });
    }

    /** Whether the window, shown, has this button on it to be pressed. */
    private static boolean offers(RouteEditorWindow frame, AbstractButton button)
    {
        RouteEditing.show(frame);

        return Components.onTheEventThread(() -> button.isShowing() && button.isEnabled());
    }

    /**
     * The public way into the command list refuses too: capture is off in a locked window, but appendCommand is public.
     * Both windows are handed the same line, or a line the parser cannot read would make the locked half pass.
     */
    @Test
    public void testALockedRouteRefusesACapturedCommand() throws Exception
    {
        final RouteCommand captured = AccessoryCommands.turn(90);

        changesOnlyAnOrdinaryRoute(frame -> RouteEditing.append(frame, captured), +1,
            "the line did not append to an ordinary route either, so this test proves nothing about "
            + "locked ones: " + captured.toLine(null).trim(),
            "a command was appended to a route belonging to the Central Station");
    }

    /**
     * A field on a locked route cannot be tabbed or clicked into: a field that refuses typing still takes the caret and
     * shows the I-beam.
     */
    @Test
    public void testALockedRouteHasNothingToTypeInto() throws Exception
    {
        onARoute(true, frame ->
        {
            List<JTextComponent> fields = Components.all(frame.getContentPane(), JTextComponent.class, null);

            // Assert the variable, not the control: its non-vacuity companion opens a DIFFERENT window, so a locked
            // frame with no fields would pass both.
            assertTrue(fields.size() > 0,
                "the locked window has no text fields at all, so the loop below proves nothing about "
                + "what the keyboard can reach");

            for (JTextComponent field : fields)
            {
                assertFalse(field.isFocusable(),
                    "a text field on a route belonging to the Central Station still takes the caret: \""
                    + field.getText() + "\"");
            }
        });
    }

    /**
     * No cell of a locked route's tables will accept a keystroke: the tree walks above miss a cell editor, so
     * `isCellEditable` on the table model is asked for every cell.
     *
     * MUTATION: delete `if (locked) return false;` from the command table model's `isCellEditable` and this fails on
     * "row 0 column 3".
     */
    @Test
    public void testNoCellOfALockedRouteCanBeEdited() throws Exception
    {
        onARoute(true, frame ->
        {
            List<JTable> tables = tablesIn(frame);

            assertTrue(tables.size() >= 2, "the locked window should hold a command table and a "
                + "condition table; found " + tables.size() + ", so the sweep below sees less than the "
                + "window does");

            int cells = 0;

            for (JTable table : tables)
            {
                TableModel model = table.getModel();

                for (int row = 0; row < model.getRowCount(); row++)
                {
                    for (int column = 0; column < model.getColumnCount(); column++)
                    {
                        cells++;

                        assertFalse(model.isCellEditable(row, column),
                            "row " + row + " column " + column + " of a route belonging to the Central "
                            + "Station will accept a keystroke.  The station sends this route again on "
                            + "the next sync, so anything typed here is lost - and the window says so "
                            + "everywhere except in the one place that decides");
                    }
                }
            }

            assertTrue(cells > 0, "no cell was examined, so nothing above tested anything");
        });
    }

    /** And an ordinary route has cells that take a keystroke, or the sweep above passes on empty tables. */
    @Test
    public void testAnOrdinaryRouteHasCellsThatCanBeEdited() throws Exception
    {
        onARoute(false, frame ->
        {
            boolean any = false;

            for (JTable table : tablesIn(frame))
            {
                TableModel model = table.getModel();

                for (int row = 0; row < model.getRowCount(); row++)
                {
                    for (int column = 0; column < model.getColumnCount(); column++)
                    {
                        any = any || model.isCellEditable(row, column);
                    }
                }
            }

            assertTrue(any, "a local route has no cell the keyboard can reach, which would make the "
                + "editor useless rather than safe - and would make the locked sweep prove nothing");
        });
    }

    /**
     * A locked route draws none of the row marks, and an ordinary one draws them, by looking for the marks'
     * values in the tables.
     *
     * MUTATION: drop the lock from the drawing branch (`if (column == DELETE) return DELETE_ROW; if (column ==
     * DUPLICATE) return COPY_ROW;`), or from `ConditionTable`'s TRASH or COPY; the editability gate is a different
     * branch and does not move these.
     */
    @Test
    public void testALockedRouteDrawsNoRowMarks() throws Exception
    {
        final List<String> marks = Arrays.asList("delete", "copy");

        // The control first: unless an ordinary route draws them, finding none on a locked one says nothing
        onARoute(false, ordinary -> assertEquals(marksFound(ordinary, marks), 4,
            "an ordinary route does not draw " + marks + " on its command and its condition, so their absence on a locked"
            + " one means "
            + "nothing.  Either the marks were renamed or the table stopped drawing them"));

        onARoute(true, owned -> assertEquals(marksFound(owned, marks), 0,
            "a route belonging to the Central Station is still drawing the trash and the arrows.  "
            + "They are painted values rather than buttons, so a disabled table does nothing about "
            + "them - which is how a working plus survived on a locked route"));
    }

    /**
     * Move Down's own guard refuses a move, not just the menu item that is grayed: `CommandTable.shiftChosen`, which the
     * menu and Alt+Down call, called past both, with the ordinary-route half first as the control.
     *
     * MUTATION: delete "if (!canShiftChosen(by)) return;" from `CommandTable.shiftChosen`.
     */
    @Test
    public void testALockedRouteRefusesToMoveARow() throws Exception
    {
        needsADisplay();

        RouteEditing.with(() -> editorOf(aRoute(false, 80, 81)), ordinary ->
        {
            int movableFirst = firstAddress(ordinary);

            RouteEditing.moveDownUnasked(ordinary, 0);

            assertNotEquals(firstAddress(ordinary), movableFirst,
                "moving the top row down on an ordinary route left it where it was, so the locked "
                + "half below would prove nothing about shiftChosen's own guard");
        });

        RouteEditing.with(() -> editorOf(aRoute(true, 80, 81)), owned ->
        {
            int lockedFirst = firstAddress(owned);

            RouteEditing.moveDownUnasked(owned, 0);

            assertEquals(firstAddress(owned), lockedFirst,
                "shiftChosen moved a row on a route belonging to the Central Station - the drawing guard "
                + "is not the only door in");
        });
    }

    /**
     * deleteRow's own guard refuses, not just the trash mark that is never drawn.
     *
     * MUTATION: delete "if (locked) return;" from deleteRow.
     */
    @Test
    public void testALockedRouteRefusesToDeleteARow() throws Exception
    {
        changesOnlyAnOrdinaryRoute(frame -> RouteEditing.deleteUnasked(frame, 0), -1,
            "deleting a row on an ordinary route did nothing, so the locked half below would "
            + "prove nothing about deleteRow's own guard",
            "deleteRow removed a row from a route belonging to the Central Station - the drawing "
            + "guard is not the only door in");
    }

    /**
     * duplicateRow's own guard refuses, not just the copy mark that is never drawn.
     *
     * MUTATION: delete "if (locked) return;" from duplicateRow and "window.locked ||" from `CommandTable.duplicateRows`.
     */
    @Test
    public void testALockedRouteRefusesToDuplicateARow() throws Exception
    {
        changesOnlyAnOrdinaryRoute(frame -> RouteEditing.copyUnasked(frame, 0), +1,
            "duplicating a row on an ordinary route did nothing, so the locked half below would "
            + "prove nothing about duplicateRow's own guard",
            "duplicateRow copied a row on a route belonging to the Central Station - the drawing "
            + "guard is not the only door in");
    }

    /**
     * addTo's own guard refuses though nothing can click its way there (Add Command is hidden): the private method is
     * called directly, standing in for anything added later that forgets to ask.
     *
     * MUTATION: delete "if (locked) return;" from addTo.
     */
    @Test
    public void testALockedRouteRefusesToAddARowEvenCalledDirectly() throws Exception
    {
        changesOnlyAnOrdinaryRoute(RouteEditing::addACommandUnasked, +1,
            "calling addTo directly on an ordinary route did nothing, so the locked half below "
            + "would prove nothing about addTo's own guard",
            "addTo appended a command to a route belonging to the Central Station when called "
            + "directly - the drawing guard that keeps a real click from ever reaching it is not "
            + "the only thing standing in the way");
    }

    /** Doing this moves an ordinary route's count by `change`, and a locked one's not at all. */
    private static void changesOnlyAnOrdinaryRoute(RouteEditing.OnTheEditor doing, int change, String ordinaryDidNothing,
        String lockedActed) throws Exception
    {
        for (boolean owned : new boolean[] {false, true})
        {
            onARoute(owned, frame ->
            {
                int before = RouteEditing.commandTable(frame).getRowCount();

                doing.run(frame);

                assertEquals(RouteEditing.commandTable(frame).getRowCount(), owned ? before : before + change,
                    owned ? lockedActed : ordinaryDidNothing);
            });
        }
    }

    /** How many cells of the window's tables hold one of the row marks. */
    private static int marksFound(RouteEditorWindow frame, List<String> marks)
    {
        int found = 0;

        for (JTable table : tablesIn(frame))
        {
            for (int row = 0; row < table.getRowCount(); row++)
            {
                for (int column = 0; column < table.getColumnCount(); column++)
                {
                    Object value = table.getValueAt(row, column);

                    if (value != null && marks.contains(value.toString())) found++;
                }
            }
        }

        return found;
    }

    /** The window's tables: the commands' and the conditions'. */
    private static List<JTable> tablesIn(RouteEditorWindow frame)
    {
        return Components.all(frame.getContentPane(), JTable.class, null);
    }

    /** And an ordinary route still has fields to fill in, or the test above passes on an empty window. */
    @Test
    public void testAnOrdinaryRouteStillHasFieldsToTypeInto() throws Exception
    {
        onARoute(false, frame ->
        {
            boolean any = false;

            for (JTextComponent field : Components.all(frame.getContentPane(), JTextComponent.class, null))
            {
                any = any || field.isFocusable();
            }

            assertTrue(any, "a local route has no field the keyboard can reach, which would make the "
                + "editor unusable rather than safe");
        });
    }

    /**
     * FR-147: a right-click on a locked route's conditions opens no menu; on an ordinary route's it opens one, or the
     * locked half would pass on a window with no menu at all.
     *
     * MUTATION: in `offerRowMenu`, drop `!table.handlesWork() ||`, and the locked route offers Add
     * Condition.
     */
    @Test
    public void testALockedRoutesConditionsOfferNoMenu() throws Exception
    {
        onBothRoutes(RouteEditing::conditionTable, new int[] {80}, (frame, conditions, owned) ->
            offersAMenuUnlessOwned(conditions, new Point(60, 60), owned, "conditions",
                ", offering changes the station undoes on the next sync"));
    }

    /**
     * FR-162: a locked route's commands draw no grip, do not move by a drag on the handle, and offer no right-click
     * menu; an ordinary route's do all three, or the locked half would pass on a table without them.
     *
     * MUTATION: in `offerRowMenu`, drop `!table.handlesWork() ||`, and the locked route's commands offer a menu.
     */
    @Test
    public void testALockedRoutesCommandsNeitherMoveNorOfferAMenu() throws Exception
    {
        onBothRoutes(RouteEditing::commandTable, new int[] {80, 81}, (frame, commands, owned) ->
        {
            final boolean grip = Components.onTheEventThread(() ->
                RouteEditing.cell(commands, 0, RouteEditing.HANDLE).getIcon() != null);

            assertEquals(grip, !owned, owned ? "a locked route's command draws a grip to drag it by"
                : "an ordinary route's command draws no grip, so the locked half proves nothing");

            // The first command's handle pressed, and let go over the lower half of the second.
            Rectangle first = Components.onTheEventThread(() -> commands.getCellRect(0, RouteEditing.HANDLE, true));

            RouteEditing.drag(commands, 0, new Point(first.x + 15, first.y + first.height * 2 - 2));

            assertEquals(firstAddress(frame), owned ? 80 : 81, owned
                ? "a drag moved a command of a route belonging to the Central Station"
                : "a drag on an ordinary route's handle moved nothing, so the locked half proves nothing");

            offersAMenuUnlessOwned(commands, new Point(80, 12), owned, "commands", "");
        });
    }

    /**
     * FR-163: a locked route's commands answer none of the keys: Alt+Down moves nothing, Ctrl+Z takes nothing back and
     * Delete removes nothing, and there is no Undo under them; an ordinary route's do all three and show it.
     *
     * The table is disabled and every action asks the lock as well, so the mutation takes both:
     * MUTATION: drop `commands.setEnabled(false)` from `becomeReadOnly` and `!handlesWork() ||` from
     * `HandledTable.deleteSelected`, and Delete removes a locked route's command.
     */
    @Test
    public void testALockedRoutesCommandsAnswerNoKeys() throws Exception
    {
        onBothRoutes(RouteEditing::commandTable, new int[] {80, 81}, (frame, commands, owned) ->
        {
            StringBuilder seen = new StringBuilder();

            Components.run(() -> commands.setRowSelectionInterval(0, 0));
            Keys.chord(commands, KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK);
            seen.append(firstAddress(frame));

            Keys.chord(commands, KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK);
            seen.append(" ").append(firstAddress(frame));

            Components.run(() -> commands.setRowSelectionInterval(0, 0));
            Keys.press(commands, KeyEvent.VK_DELETE);
            seen.append(" ").append(frame.commandsAsSaved().size());

            // In the commands' frame, under their table.
            AbstractButton undo = Components.withText(javax.swing.SwingUtilities.getAncestorOfClass(
                javax.swing.JScrollPane.class, commands).getParent(), I18n.t("route.ui.menuUndo"));

            seen.append(undo != null && Components.onTheEventThread(undo::isShowing) ? " Undo" : " no Undo");

            assertEquals(seen.toString(), owned ? "80 80 2 no Undo" : "81 80 1 Undo", owned
                ? "Alt+Down, Ctrl+Z and Delete on a route belonging to the Central Station: the first address, then the"
                    + " count, and whether an Undo shows"
                : "the same keys on an ordinary route, or the locked half proves nothing");
        });
    }

    private interface LockedClaim
    {
        void run(RouteEditorWindow frame, JTable table, boolean owned) throws Exception;
    }

    /** A claim on an ordinary route and then on a locked one, each showing in a window of its own, about one table. */
    private static void onBothRoutes(Function<RouteEditorWindow, JTable> table, int[] addresses, LockedClaim claim)
        throws Exception
    {
        needsADisplay();

        for (boolean owned : new boolean[] {false, true})
        {
            RouteEditing.with(() -> editorOf(aRoute(owned, addresses)), frame ->
            {
                RouteEditing.show(frame);

                claim.run(frame, table.apply(frame), owned);
            });
        }
    }

    /** A right-click on a table opens a menu on an ordinary route, and none on a locked one. */
    private static void offersAMenuUnlessOwned(JTable table, Point at, boolean owned, String what,
        String why)
    {
        JPopupMenu menu = Mouse.rightClickAt(table, at, owned ? 500 : 5000);

        if (owned)
        {
            assertNull(menu, "a right-click on a route belonging to the Central Station opened a menu on its " + what
                + why);
        }
        else
        {
            assertNotNull(menu, "a right-click on an ordinary route's " + what + " opened no menu, so the locked half"
                + " proves nothing");
        }
    }

    /**
     * OB-487: on a selected row of a locked route, where no cell can be edited, the text still reads on the muted
     * selection fill, focused or not.
     *
     * MUTATION: in `mutedSelection`, darken a dark selection, and the text cannot be read.
     */
    @Test
    public void testASelectedRowOfALockedRouteIsReadable() throws Exception
    {
        onARoute(true, frame ->
        {
            for (Color selection : new Color[] {new Color(0x2675BF), new Color(0xD3D3D3)})
            {
                // Text and fill, read together: the renderer is one component, drawn again for the next cell
                Color[] seen = Components.onTheEventThread(() ->
                {
                    JTable table = RouteEditing.commandTable(frame);

                    table.setSelectionBackground(selection);
                    table.setRowSelectionInterval(0, 0);

                    Component cell = RouteEditing.cell(table, 0, RouteEditing.COMMAND_TARGET);

                    return new Color[] {cell.getForeground(), cell.getBackground()};
                });

                assertTrue(Contrast.between(seen[0], seen[1]) >= 4.5, "text " + seen[0] + " on " + seen[1]
                    + " cannot be read on a selected row of a locked route, selection " + selection);
            }
        });
    }

    /** A claim on the editor of a route with one command and one condition, the Central Station's own (locked) or not. */
    private static void onARoute(boolean owned, RouteEditing.OnTheEditor claim) throws Exception
    {
        needsADisplay();

        RouteEditing.with(() -> editorOf(aRoute(owned, new NodeRouteCommand(RouteCommand.RouteCommandFeedback(46821, true)),
            80)), claim);
    }

    /** A route that turns these accessories, one command each, locked or not. */
    private static Route aRoute(boolean owned, int... addresses)
    {
        return aRoute(owned, null, addresses);
    }

    private static Route aRoute(boolean owned, NodeExpression conditions, int... addresses)
    {
        List<RouteCommand> commands = new ArrayList<>();

        for (int address : addresses) commands.add(AccessoryCommands.turn(address));

        MarklinRoute route = new MarklinRoute(null, "Imported", 4242, commands, 0,
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, conditions);

        route.setLocked(owned);

        return route;
    }

    private static RouteEditorWindow editorOf(Route route)
    {
        return new RouteEditorWindow(null, route.getName(), route);
    }

    /** The address of the first command as Save would write it. */
    private static int firstAddress(RouteEditorWindow frame)
    {
        return frame.commandsAsSaved().get(0).getAddress();
    }

    /**
     * A locomotive named like HTML is shown by its name in both tables, not drawn as HTML (OB-651).
     *
     * MUTATION: in `ConditionTable` or `CommandTable`, leave out `UiStyle.plain`, and this fails.
     */
    @Test
    public void testANameThatLooksLikeHtmlIsShownAsItIs() throws Exception
    {
        needsADisplay();

        MarklinRoute route = new MarklinRoute(null, "named", 1001, new ArrayList<>(Arrays.asList(
            RouteCommand.RouteCommandLocomotiveSpeed("<html>Big", 10))), 11, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            new org.traincontrol.base.NodeRouteCommand(RouteCommand.RouteCommandAutoLocomotive("<html>Big", 11)));

        support.Components.onTheEventThread(() ->
        {
            org.traincontrol.gui.route.RouteEditorWindow window = new org.traincontrol.gui.route.RouteEditorWindow(null, "named", route);

            assertPlain(support.RouteEditing.commandTable(window), support.RouteEditing.COMMAND_TARGET);
            assertPlain(support.RouteEditing.conditionTable(window), support.RouteEditing.CONDITION_TARGET);
            window.dispose();
            return null;
        });
    }

    private static void assertPlain(javax.swing.JTable table, int column)
    {
        int named = 0;

        for (int row = 0; row < table.getRowCount(); row++)
        {
            JLabel cell = RouteEditing.cell(table, row, column);

            if (cell.getText().contains("<html>Big")) named++;
            assertNull(cell.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey), "drawn as HTML");
        }

        assertEquals(named, 1, "precondition: one row names it");
    }

    private static void needsADisplay()
    {
        Display.needed("the route editor is a window - this needs a display");
    }
}
