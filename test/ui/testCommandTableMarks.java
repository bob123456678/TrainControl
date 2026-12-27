package ui;

import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.util.I18n;
import support.Components;
import support.Display;
import support.RouteEditing;

/**
 * The marks at the end of a command row, and Move Up and Move Down (FR-162), do exactly what they say (MT-029).  The
 * marks are values the table PAINTS rather than buttons in a cell, so a click on one is `RouteEditing.clickMark`, which
 * calls what the click calls.
 *
 * @author Adam
 */
public class testCommandTableMarks
{
    /**
     * Delete takes one row, Move Up and Move Down move one and leave it moved, duplicate makes one copy.
     */
    @Test
    public void testEachMarkActsOnExactlyOneRow() throws Exception
    {
        Display.needed("the route editor is a window");

        RouteEditing.with(() -> new RouteEditorWindow(null, null), frame ->
        {
            // Three rows, each identifiable by its accessory address
            RouteEditing.append(frame, turned(11), turned(12), turned(13));

            assertEquals(frame.commandRowCountForTest(), 3, "the three rows were not added");

            String first = target(frame, 0);
            String second = target(frame, 1);
            String third = target(frame, 2);

            assertNotEquals(first, second, "the rows are indistinguishable, so nothing below can tell "
                + "which one moved");

            // the moves
            RouteEditing.clickMark(frame, 0, RouteEditorWindow.markMoveDown());

            assertEquals(frame.commandRowCountForTest(), 3, "moving a row changed how many there are");

            assertEquals(target(frame, 0), second, "moving row 0 down did not bring row 1 up");
            assertEquals(target(frame, 1), first, "the moved row is not where it was moved to");
            assertEquals(target(frame, 2), third, "a row nobody touched moved");

            RouteEditing.clickMark(frame, 1, RouteEditorWindow.markMoveUp());

            assertEquals(target(frame, 0), first, "moving it back up did not restore the order - the "
                + "arrows must leave a row where they put it, not spring back");
            assertEquals(target(frame, 1), second);

            // duplicate
            RouteEditing.clickMark(frame, 0, RouteEditorWindow.markCopy());

            assertEquals(frame.commandRowCountForTest(), 4,
                "duplicate made " + (frame.commandRowCountForTest() - 3) + " copies rather than one. "
                + "A route is a sequence of commands sent to real hardware, so a doubled row is a "
                + "second throw of the same accessory");

            assertEquals(target(frame, 1), first,
                "the copy is not directly under the row it was made from, which is where it belongs - "
                + "the reason to copy a row is that the next command is nearly the same one");

            // delete
            RouteEditing.clickMark(frame, 1, RouteEditorWindow.markDelete());

            assertEquals(frame.commandRowCountForTest(), 3,
                "delete removed " + (4 - frame.commandRowCountForTest()) + " rows rather than one");

            assertEquals(target(frame, 0), first, "delete took the wrong row");
            assertEquals(target(frame, 1), second, "delete took the wrong row");
            assertEquals(target(frame, 2), third, "delete took the wrong row");
        });
    }

    /**
     * An emergency stop stands alone: the editor will not save a route that has one among other commands, and says how
     * to split it - Adam: "if a route has emergency stop, it cannot have any other types of commands.  Reject it from
     * being created or imported as such."
     *
     * MUTATION: drop the rule from the editor's Save, and this fails.
     */
    @Test
    public void testAnEmergencyStopStandsAlone() throws Exception
    {
        Display.needed("the route editor is a window");

        RouteEditing.with(() -> new RouteEditorWindow(null, null), frame ->
        {
            final String alone = I18n.f("route.ui.frameStopStandsAlone", I18n.t("route.kind.STOP"),
                I18n.t("route.kind.ROUTE"));

            // IN THE EDITOR'S OWN WORDS: the message names the rows as the editor labels them
            assertTrue(alone.contains(I18n.t("route.kind.STOP")) && alone.contains(I18n.t("route.kind.ROUTE")),
                "the editor's refusal does not name its rows as the editor labels them: " + alone);

            RouteEditing.append(frame, RouteCommand.RouteCommandStop());

            assertEquals(frame.commandRowCountForTest(), 1, "precondition: the stop was not added");

            assertFalse(Components.onTheEventThread(frame::problemsForTest).contains(alone),
                "CONTROL: an emergency stop on its own is refused");

            RouteEditing.append(frame, turned(11));

            List<String> problems = Components.onTheEventThread(frame::problemsForTest);

            assertEquals(frame.commandRowCountForTest(), 2, "precondition: the switch was not added");

            assertTrue(problems.contains(alone), "the editor would save an emergency stop among other commands: "
                + problems);
        });
    }

    /** The command that turns the MM2 accessory at this address. */
    private static RouteCommand turned(int address)
    {
        return RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true);
    }

    /** What a command row names. */
    private static String target(RouteEditorWindow frame, int row)
    {
        CommandRow held = frame.commandRowForTest(row);

        assertNotNull(held, "row " + row + " holds nothing");

        return held.getTarget();
    }
}
