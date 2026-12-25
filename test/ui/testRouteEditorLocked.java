package ui;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.marklin.MarklinRoute;
import support.Display;
import support.Reflect;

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
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(true));

        assertFalse(frame.isEditable(), "a route the station owns is not this window's to change");

        assertFalse(frame.offersToAddCommands(),
            "the command list is still showing its plus, so the route can be added to - which is "
            + "exactly what a locked route must not allow");

        assertFalse(frame.offersToAddConditions(),
            "and the condition list is showing its own");

        close(frame);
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

        final org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(true));

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                frame.pack();
                frame.setVisible(true);
            });

            final String explains = org.traincontrol.util.I18n.t("route.ui.frameLockedExplains");
            javax.swing.JLabel line = support.Components.find(frame, javax.swing.JLabel.class,
                l -> explains.equals(l.getText()));

            assertNotNull(line, "the locked route's window has no line saying " + explains);
            assertTrue(support.Components.onTheEventThread(() -> line.isShowing() && line.getHeight() > 0),
                "the line saying the route belongs to the Central Station is hidden");
        }
        finally
        {
            close(frame);
        }
    }

    /** And is offered on an ordinary one, or the test above would pass on a window that shows nothing. */
    @Test
    public void testAnOrdinaryRouteStillOffersIt() throws Exception
    {
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(false));

        assertTrue(frame.isEditable(), "a local route is editable");

        assertTrue(frame.offersToAddCommands(),
            "a local route lost its plus, which would make the editor useless rather than safe");

        close(frame);
    }

    /**
     * The public way into the command list refuses too: capture is off in a locked window, but appendCommand is public.
     * Both windows are handed the same line, or a line the parser cannot read would make the locked half pass.
     */
    @Test
    public void testALockedRouteRefusesACapturedCommand() throws Exception
    {
        needsADisplay();

        // Built the way the railway builds it: the format is the parser's business and a guess at it is what this would
        // silently rest on.
        final String captured = RouteCommand.RouteCommandAccessory(90,
            Accessory.accessoryDecoderType.MM2, true).toLine(null).trim();

        org.traincontrol.gui.route.RouteEditorWindow ordinary = open(locked(false));

        int was = ordinary.commandCount();

        javax.swing.SwingUtilities.invokeAndWait(() -> ordinary.appendCommand(captured));

        assertEquals(ordinary.commandCount(), was + 1,
            "the line did not append to an ordinary route either, so this test proves nothing about "
            + "locked ones: " + captured);

        close(ordinary);

        org.traincontrol.gui.route.RouteEditorWindow owned = open(locked(true));

        int before = owned.commandCount();

        javax.swing.SwingUtilities.invokeAndWait(() -> owned.appendCommand(captured));

        assertEquals(owned.commandCount(), before,
            "a command was appended to a route belonging to the Central Station");

        close(owned);
    }

    /**
     * A field on a locked route cannot be tabbed or clicked into: a field that refuses typing still takes the caret and
     * shows the I-beam.
     */
    @Test
    public void testALockedRouteHasNothingToTypeInto() throws Exception
    {
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(true));

        List<javax.swing.text.JTextComponent> fields = fieldsIn(frame.getContentPane());

        // Assert the variable, not the control: its non-vacuity companion opens a DIFFERENT window, so a locked frame
        // with no fields would pass both.
        assertTrue(fields.size() > 0,
            "the locked window has no text fields at all, so the loop below proves nothing about "
            + "what the keyboard can reach");

        for (javax.swing.text.JTextComponent field : fields)
        {
            assertFalse(field.isFocusable(),
                "a text field on a route belonging to the Central Station still takes the caret: \""
                + field.getText() + "\"");
        }

        close(frame);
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
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(true));

        List<javax.swing.JTable> tables = tablesIn(frame.getContentPane());

        assertTrue(tables.size() >= 2, "the locked window should hold a command table and a "
            + "condition table; found " + tables.size() + ", so the sweep below sees less than the "
            + "window does");

        int cells = 0;

        for (javax.swing.JTable table : tables)
        {
            javax.swing.table.TableModel model = table.getModel();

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

        close(frame);
    }

    /** And an ordinary route has cells that take a keystroke, or the sweep above passes on empty tables. */
    @Test
    public void testAnOrdinaryRouteHasCellsThatCanBeEdited() throws Exception
    {
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(false));

        boolean any = false;

        for (javax.swing.JTable table : tablesIn(frame.getContentPane()))
        {
            javax.swing.table.TableModel model = table.getModel();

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

        close(frame);
    }

    /**
     * A locked route draws none of the row marks, and an ordinary one draws them: `offersToAddCommands` asks about Add
     * Command, this about the marks, by looking for the mark strings in the tables.
     *
     * MUTATION: drop the lock from the drawing branch (`if (column == DELETE) return DELETE_ROW; if (column ==
     * DUPLICATE) return COPY_ROW;`); the editability gate is a different branch and does not move these.
     */
    @Test
    public void testALockedRouteDrawsNoRowMarks() throws Exception
    {
        needsADisplay();

        List<String> marks = Arrays.asList(
            org.traincontrol.gui.route.RouteEditorWindow.markMoveUp(),
            org.traincontrol.gui.route.RouteEditorWindow.markMoveDown(),
            org.traincontrol.gui.route.RouteEditorWindow.markDelete(),
            org.traincontrol.gui.route.RouteEditorWindow.markCopy());

        org.traincontrol.gui.route.RouteEditorWindow ordinary = open(locked(false));

        // The control first: unless an ordinary route draws them, finding none on a locked one says nothing
        assertTrue(marksFound(ordinary, marks) > 0,
            "an ordinary route draws none of " + marks + ", so their absence on a locked one means "
            + "nothing.  Either the marks were renamed or the table stopped drawing them");

        close(ordinary);

        org.traincontrol.gui.route.RouteEditorWindow owned = open(locked(true));

        assertEquals(marksFound(owned, marks), 0,
            "a route belonging to the Central Station is still drawing the trash and the arrows.  "
            + "They are painted values rather than buttons, so a disabled table does nothing about "
            + "them - which is how a working plus survived on a locked route");

        close(owned);
    }

    /**
     * Move Down's own guard refuses a move, not just the menu item that is grayed: `CommandTable.shiftChosen`, which the
     * menu and Alt+Down call, reached through clickCommandMarkForTest, with the ordinary-route half first as the control.
     *
     * MUTATION: delete "if (!canShiftChosen(by)) return;" from `CommandTable.shiftChosen`.
     */
    @Test
    public void testALockedRouteRefusesToMoveARow() throws Exception
    {
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow ordinary = open(lockedWithTwoCommands(false));

        int movableFirst = ordinary.commandsAsSaved().get(0).getAddress();

        javax.swing.SwingUtilities.invokeAndWait(() ->
            ordinary.clickCommandMarkForTest(0, org.traincontrol.gui.route.RouteEditorWindow.markMoveDown()));

        assertNotEquals(ordinary.commandsAsSaved().get(0).getAddress(), movableFirst,
            "moving the top row down on an ordinary route left it where it was, so the locked "
            + "half below would prove nothing about shiftChosen's own guard");

        close(ordinary);

        org.traincontrol.gui.route.RouteEditorWindow owned = open(lockedWithTwoCommands(true));

        int lockedFirst = owned.commandsAsSaved().get(0).getAddress();

        javax.swing.SwingUtilities.invokeAndWait(() ->
            owned.clickCommandMarkForTest(0, org.traincontrol.gui.route.RouteEditorWindow.markMoveDown()));

        assertEquals(owned.commandsAsSaved().get(0).getAddress(), lockedFirst,
            "shiftChosen moved a row on a route belonging to the Central Station - the drawing guard "
            + "is not the only door in");

        close(owned);
    }

    /**
     * Clicks the mark on a row of an ordinary route, which changes the row count by `change`, and then on a locked one,
     * which does not change it.
     */
    private static void aMarkActsOnAnOrdinaryRouteAndNotOnALockedOne(final String mark, int change, String ordinaryDidNothing,
        String lockedActed) throws Exception
    {
        final org.traincontrol.gui.route.RouteEditorWindow ordinary = open(locked(false));

        int before = ordinary.commandCount();

        javax.swing.SwingUtilities.invokeAndWait(() -> ordinary.clickCommandMarkForTest(0, mark));

        assertEquals(ordinary.commandCount(), before + change, ordinaryDidNothing);

        close(ordinary);

        final org.traincontrol.gui.route.RouteEditorWindow owned = open(locked(true));

        int lockedBefore = owned.commandCount();

        javax.swing.SwingUtilities.invokeAndWait(() -> owned.clickCommandMarkForTest(0, mark));

        assertEquals(owned.commandCount(), lockedBefore, lockedActed);

        close(owned);
    }

    /**
     * deleteRow's own guard refuses, not just the trash mark that is never drawn.
     *
     * MUTATION: delete "if (locked) return;" from deleteRow.
     */
    @Test
    public void testALockedRouteRefusesToDeleteARow() throws Exception
    {
        needsADisplay();

        aMarkActsOnAnOrdinaryRouteAndNotOnALockedOne(org.traincontrol.gui.route.RouteEditorWindow.markDelete(), -1,
            "deleting a row on an ordinary route did nothing, so the locked half below would "
            + "prove nothing about deleteRow's own guard",
            "deleteRow removed a row from a route belonging to the Central Station - the drawing "
            + "guard is not the only door in");
    }

    /**
     * duplicateRow's own guard refuses, not just the copy mark that is never drawn.
     *
     * MUTATION: delete "if (locked || table != commands) return;" from duplicateRow.
     */
    @Test
    public void testALockedRouteRefusesToDuplicateARow() throws Exception
    {
        needsADisplay();

        aMarkActsOnAnOrdinaryRouteAndNotOnALockedOne(org.traincontrol.gui.route.RouteEditorWindow.markCopy(), +1,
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
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow ordinary = open(locked(false));

        int before = ordinary.commandCount();

        invokeAddTo(ordinary);

        assertEquals(ordinary.commandCount(), before + 1,
            "calling addTo directly on an ordinary route did nothing, so the locked half below "
            + "would prove nothing about addTo's own guard");

        close(ordinary);

        org.traincontrol.gui.route.RouteEditorWindow owned = open(locked(true));

        int lockedBefore = owned.commandCount();

        invokeAddTo(owned);

        assertEquals(owned.commandCount(), lockedBefore,
            "addTo appended a command to a route belonging to the Central Station when called "
            + "directly - the drawing guard that keeps a real click from ever reaching it is not "
            + "the only thing standing in the way");

        close(owned);
    }

    /** RouteEditorWindow.addTo(commands), the private method a real click cannot reach on a locked table. */
    private static void invokeAddTo(org.traincontrol.gui.route.RouteEditorWindow frame) throws Exception
    {
        Object commandsTable = Reflect.get(frame.getClass(), frame, "commands");

        java.lang.reflect.Method addTo = Reflect.method(frame.getClass(), "addTo", javax.swing.JTable.class);

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                addTo.invoke(frame, commandsTable);
            }
            catch (ReflectiveOperationException e)
            {
                throw new RuntimeException(e);
            }
        });
    }

    /** How many cells of the window's tables hold one of the row marks. */
    private static int marksFound(org.traincontrol.gui.route.RouteEditorWindow frame, List<String> marks)
    {
        int found = 0;

        for (javax.swing.JTable table : tablesIn(frame.getContentPane()))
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

    /**
     * Every table in a window, however deeply nested; a JTable holds only the open cell editor, so the walk stops at
     * one.
     */
    private static List<javax.swing.JTable> tablesIn(java.awt.Container where)
    {
        List<javax.swing.JTable> found = new ArrayList<>();

        for (java.awt.Component part : where.getComponents())
        {
            if (part instanceof javax.swing.JTable)
            {
                found.add((javax.swing.JTable) part);
            }
            else if (part instanceof java.awt.Container)
            {
                found.addAll(tablesIn((java.awt.Container) part));
            }
        }

        return found;
    }

    /** And an ordinary route still has fields to fill in, or the test above passes on an empty window. */
    @Test
    public void testAnOrdinaryRouteStillHasFieldsToTypeInto() throws Exception
    {
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(false));

        boolean any = false;

        for (javax.swing.text.JTextComponent field : fieldsIn(frame.getContentPane()))
        {
            any = any || field.isFocusable();
        }

        assertTrue(any, "a local route has no field the keyboard can reach, which would make the "
            + "editor unusable rather than safe");

        close(frame);
    }

    /** Every text field in a window, however deeply it is nested. */
    private static List<javax.swing.text.JTextComponent> fieldsIn(java.awt.Container where)
    {
        List<javax.swing.text.JTextComponent> found = new ArrayList<>();

        for (java.awt.Component part : where.getComponents())
        {
            if (part instanceof javax.swing.text.JTextComponent)
            {
                found.add((javax.swing.text.JTextComponent) part);
            }
            else if (part instanceof java.awt.Container)
            {
                found.addAll(fieldsIn((java.awt.Container) part));
            }
        }

        return found;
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
        onBothRoutes(false, "ConditionTable", "condition table", (frame, conditions, owned) ->
            offersAMenuUnlessOwned(conditions, new java.awt.Point(60, 60), owned, "conditions",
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
        onBothRoutes(true, "CommandTable", "command table", (frame, commands, owned) ->
        {
            final boolean grip = support.Components.onTheEventThread(() ->
                ((javax.swing.JLabel) frame.commandCellForTest(0, 0)).getIcon() != null);

            assertEquals(grip, !owned, owned ? "a locked route's command draws a grip to drag it by"
                : "an ordinary route's command draws no grip, so the locked half proves nothing");

            // The first command's handle pressed, and let go over the lower half of the second.
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                java.awt.Rectangle first = commands.getCellRect(0, 0, true);
                int[] ids = {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_DRAGGED,
                    java.awt.event.MouseEvent.MOUSE_DRAGGED, java.awt.event.MouseEvent.MOUSE_RELEASED};
                int[] ys = {first.y + 12, first.y + 20, first.y + first.height * 2 - 2, first.y + first.height * 2 - 2};
                long now = System.currentTimeMillis();

                for (int step = 0; step < ids.length; step++)
                {
                    boolean up = ids[step] == java.awt.event.MouseEvent.MOUSE_RELEASED;

                    commands.dispatchEvent(new java.awt.event.MouseEvent(commands, ids[step], now + step,
                        up ? 0 : java.awt.event.InputEvent.BUTTON1_DOWN_MASK, first.x + 15, ys[step], 1, false,
                        ids[step] == java.awt.event.MouseEvent.MOUSE_DRAGGED
                            ? java.awt.event.MouseEvent.NOBUTTON : java.awt.event.MouseEvent.BUTTON1));
                }
            });

            assertEquals(frame.commandsAsSaved().get(0).getAddress(), owned ? 80 : 81, owned
                ? "a drag moved a command of a route belonging to the Central Station"
                : "a drag on an ordinary route's handle moved nothing, so the locked half proves nothing");

            offersAMenuUnlessOwned(commands, new java.awt.Point(80, 12), owned, "commands", "");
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
        onBothRoutes(true, "CommandTable", "command table", (frame, commands, owned) ->
        {
            StringBuilder seen = new StringBuilder();

            javax.swing.SwingUtilities.invokeAndWait(() -> commands.setRowSelectionInterval(0, 0));
            support.Keys.chord(commands, java.awt.event.KeyEvent.VK_DOWN, java.awt.event.InputEvent.ALT_DOWN_MASK);
            seen.append(frame.commandsAsSaved().get(0).getAddress());

            support.Keys.chord(commands, java.awt.event.KeyEvent.VK_Z, java.awt.event.InputEvent.CTRL_DOWN_MASK);
            seen.append(" ").append(frame.commandsAsSaved().get(0).getAddress());

            javax.swing.SwingUtilities.invokeAndWait(() -> commands.setRowSelectionInterval(0, 0));
            support.Keys.press(commands, java.awt.event.KeyEvent.VK_DELETE);
            seen.append(" ").append(frame.commandsAsSaved().size());

            // In the commands' frame, under their table.
            javax.swing.AbstractButton undo = support.Components.withText(javax.swing.SwingUtilities.getAncestorOfClass(
                javax.swing.JScrollPane.class, commands).getParent(), org.traincontrol.util.I18n.t("route.ui.menuUndo"));

            seen.append(undo != null && support.Components.onTheEventThread(undo::isShowing) ? " Undo" : " no Undo");

            assertEquals(seen.toString(), owned ? "80 80 2 no Undo" : "81 80 1 Undo", owned
                ? "Alt+Down, Ctrl+Z and Delete on a route belonging to the Central Station: the first address, then the"
                    + " count, and whether an Undo shows"
                : "the same keys on an ordinary route, or the locked half proves nothing");
        });
    }

    private interface LockedClaim
    {
        void run(org.traincontrol.gui.route.RouteEditorWindow frame, javax.swing.JTable table, boolean owned) throws Exception;
    }

    /** A claim on an ordinary route and then on a locked one, each in a window of its own, showing the table named. */
    private static void onBothRoutes(boolean twoCommands, String kind, String noun, LockedClaim claim) throws Exception
    {
        needsADisplay();

        for (boolean owned : new boolean[]{false, true})
        {
            final org.traincontrol.gui.route.RouteEditorWindow frame = open(twoCommands ? lockedWithTwoCommands(owned)
                : locked(owned));

            try
            {
                javax.swing.SwingUtilities.invokeAndWait(() ->
                {
                    frame.pack();
                    frame.setVisible(true);
                });

                javax.swing.JTable found = null;

                for (javax.swing.JTable table : tablesIn(frame.getContentPane()))
                {
                    if (kind.equals(table.getClass().getSimpleName())) found = table;
                }

                assertNotNull(found, "the route editor has no " + noun);

                claim.run(frame, found, owned);
            }
            finally
            {
                support.Mouse.closeMenus();

                close(frame);
            }
        }
    }

    /** A right-click on a table opens a menu on an ordinary route, and none on a locked one. */
    private static void offersAMenuUnlessOwned(javax.swing.JTable table, java.awt.Point at, boolean owned, String what,
        String why)
    {
        javax.swing.JPopupMenu menu = support.Mouse.rightClickAt(table, at, owned ? 500 : 5000);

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
        needsADisplay();

        org.traincontrol.gui.route.RouteEditorWindow frame = open(locked(true));

        try
        {
            for (java.awt.Color selection : new java.awt.Color[]{new java.awt.Color(0x2675BF), new java.awt.Color(0xD3D3D3)})
            {
                final java.awt.Color[] seen = new java.awt.Color[2];

                javax.swing.SwingUtilities.invokeAndWait(() ->
                {
                    try
                    {
                        javax.swing.JTable table = (javax.swing.JTable) support.Reflect.get(
                            org.traincontrol.gui.route.RouteEditorWindow.class, frame, "commands");

                        table.setSelectionBackground(selection);
                        table.setRowSelectionInterval(0, 0);

                        java.awt.Component cell = frame.commandCellForTest(0, 3);

                        seen[0] = cell.getForeground();
                        seen[1] = cell.getBackground();
                    }
                    catch (Exception e)
                    {
                        throw new IllegalStateException(e);
                    }
                });

                assertTrue(support.Contrast.between(seen[0], seen[1]) >= 4.5, "text " + seen[0] + " on " + seen[1]
                    + " cannot be read on a selected row of a locked route, selection " + selection);
            }
        }
        finally
        {
            close(frame);
        }
    }

    /** A route with one command in it, locked or not. */
    private static Route locked(boolean owned)
    {
        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(80,
            Accessory.accessoryDecoderType.MM2, true));

        MarklinRoute route = new MarklinRoute(null, "Imported", 4242, commands, 0,
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        route.setLocked(owned);

        return route;
    }

    /**
     * A route with two DISTINCT commands, locked or not, so a moved row can be told apart from the one it swapped with.
     */
    private static Route lockedWithTwoCommands(boolean owned)
    {
        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(80,
            Accessory.accessoryDecoderType.MM2, true));

        commands.add(RouteCommand.RouteCommandAccessory(81,
            Accessory.accessoryDecoderType.MM2, true));

        MarklinRoute route = new MarklinRoute(null, "Imported", 4242, commands, 0,
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        route.setLocked(owned);

        return route;
    }

    private static org.traincontrol.gui.route.RouteEditorWindow open(Route route) throws Exception
    {
        final org.traincontrol.gui.route.RouteEditorWindow[] frame =
            new org.traincontrol.gui.route.RouteEditorWindow[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
            frame[0] = new org.traincontrol.gui.route.RouteEditorWindow(null, route.getName(), route));

        return frame[0];
    }

    private static void close(org.traincontrol.gui.route.RouteEditorWindow frame) throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() -> frame.dispose());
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
            javax.swing.JLabel cell = (javax.swing.JLabel) table.prepareRenderer(table.getCellRenderer(row, column), row, column);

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
