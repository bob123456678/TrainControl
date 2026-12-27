package ui;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.RouteEditing;
import support.TestStation;

/**
 * Capturing a route by working the railway, which is the route editor's most useful trick: the user ticks a box, throws
 * the switches and signals in the order they want, and every accessory change produces a setting line that the open
 * editor is handed to parse.  Both editors take that same line, so what has to hold is that the line an accessory
 * produces is one the parser understands and the new editor turns into the right row; a capture that silently produced
 * nothing, or the wrong address, would be a route that looks built and does something else.
 */
public class testRouteCapture
{
    /** Its accessories sit at high addresses, which no layout is likely to use. */
    private static MarklinControlStation model;

    /**
     * THE OPERATOR'S RAILWAY IS NOT THIS TEST'S TO OPEN (OB-111): init() loads the layout preference, which on his
     * machine is his live layout.
     */
    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = LayoutSandbox.open();

        model = TestStation.simulatedInDebug();
        model.stop();
    }

    @AfterClass
    public static void putTheLayoutPreferenceBack()
    {
        if (sandbox != null) sandbox.close();
    }

    /**
     * What a thrown accessory produces is what the parser reads: the seam capture rests on.  Both editors are handed
     * toAccessorySettingString and call fromLine on it, so if the two stop agreeing the box stays ticked, switches get
     * thrown, and nothing appears.
     */
    @Test
    public void testAThrownAccessoryProducesALineTheParserUnderstands() throws Exception
    {
        MarklinAccessory signal = model.newSignal(291, Accessory.accessoryDecoderType.MM2, false);

        signal.setSwitched(true);

        String captured = signal.toAccessorySettingString();

        assertFalse(captured.trim().isEmpty(), "a thrown accessory produced nothing to capture");

        RouteCommand parsed = RouteCommand.fromLine(captured, false);

        assertNotNull(parsed, "the line an accessory produces cannot be parsed back: " + captured);

        assertTrue(parsed.isAccessory(), "a captured accessory parsed as something else: " + captured);

        assertEquals(parsed.getAddress(), signal.getAddress() + 1,
            "the captured command names a different accessory from the one that was thrown - the line "
            + "carries the LOGICAL address, one above the raw one");
    }

    /**
     * A captured line becomes a row the new editor can show: it keeps commands as rows rather than text, so a captured
     * line has to survive one more step.
     */
    @Test
    public void testACapturedLineBecomesAnEditableRow() throws Exception
    {
        MarklinAccessory turnout = model.newSwitch(292, Accessory.accessoryDecoderType.MM2, false);

        turnout.setSwitched(true);

        RouteCommand parsed = RouteCommand.fromLine(turnout.toAccessorySettingString(), false);

        CommandRow row = CommandRow.of(parsed);

        assertNotNull(row, "a captured accessory produced no row, so capture would appear to do nothing");

        assertEquals(row.getKind(), CommandRow.Kind.ACCESSORY);

        assertEquals(row.getTarget(), String.valueOf(parsed.getAddress()),
            "the row points at a different accessory from the captured command");

        // And back again, because the row is what gets saved
        assertEquals(row.toCommand(Accessory.accessoryDecoderType.MM2).toLine(null),
            parsed.toLine(null),
            "a captured command changed on its way through the editor's row");
    }

    /**
     * The new editor's own capture: a line goes in, a row comes out.  Needs a display, because the frame is a window;
     * skipped rather than failed without one.
     */
    @Test
    public void testTheNewEditorAppendsACapturedCommand() throws Exception
    {
        needsADisplay();

        MarklinAccessory signal = model.newSignal(293, Accessory.accessoryDecoderType.MM2, false);

        signal.setSwitched(true);

        RouteEditing.with(() -> new RouteEditorWindow(null, null), frame ->
        {
            RouteEditing.append(frame, signal.toAccessorySettingString());

            assertEquals(frame.commandCount(), 1,
                "a captured command did not reach the command list, so the box would tick and nothing "
                + "would happen");
        });
    }

    /**
     * A captured throw leaves every Stop & Reverse Direction where it was (FR-264): two reversals of one locomotive turn
     * it twice, so they are not one command, and a reversal does not stand in for the absolute direction before it.
     *
     * MUTATION: in `RouteCapture.filterConfigCommands`, key a reversal on `key` like any other line and this fails.
     */
    @Test
    public void testACapturedThrowKeepsEveryReversal() throws Exception
    {
        needsADisplay();

        // Each captured line settles the captured rows before it; the last is a throw
        assertEquals(savedAfterCapturing(Collections.emptyList(), "locdir,BR 86,forward", "locdir,BR 86,reverse",
            "locdir,BR 86,reverse,5000", switchLine(1, true).toLine(null)),
            "locdir,BR 86,forward | locdir,BR 86,reverse | locdir,BR 86,reverse,5000 | 1,1",
            "a captured throw merged the reversals, or let one replace the direction before it");
    }

    /**
     * A switch thrown with Capture ticked leaves the user's own "speed 40, Stop & Reverse Direction, speed 30" for one
     * locomotive as it was (OB-529), the shape the Readme recommends: only the rows Capture added are settled.
     *
     * MUTATION: in `RouteEditorWindow.appendCommand`, settle the whole table through `RouteCapture.filterConfigCommands`
     * on each capture, rather than only the earlier captured rows against the new one, and this fails.
     */
    @Test
    public void testACaptureLeavesHandMadeStepsAroundAReversal() throws Exception
    {
        needsADisplay();

        assertHandStepsSurviveACapture(RouteCommand.locomotiveReverse("BR 86"));
    }

    /**
     * The same with a plain Locomotive Direction between the two speeds (OB-529).
     *
     * MUTATION: as testACaptureLeavesHandMadeStepsAroundAReversal's, and this fails.
     */
    @Test
    public void testACaptureLeavesHandMadeStepsAroundADirection() throws Exception
    {
        needsADisplay();

        assertHandStepsSurviveACapture(RouteCommand.RouteCommandLocomotiveDirection("BR 86",
            Locomotive.locDirection.DIR_BACKWARD));
    }

    /** Speed 40, `middle`, speed 30 as a saved route, then one captured throw: all four rows, in that order. */
    private static void assertHandStepsSurviveACapture(RouteCommand middle) throws Exception
    {
        assertEquals(savedAfterCapturing(Arrays.asList(RouteCommand.RouteCommandLocomotiveSpeed("BR 86", 40), middle,
            RouteCommand.RouteCommandLocomotiveSpeed("BR 86", 30)), switchLine(1, true).toLine(null)),
            "locspeed,BR 86,40 | " + middle.toLine(null).trim() + " | locspeed,BR 86,30 | 1,1",
            "a captured throw merged or dropped the user's own locomotive steps");
    }

    /**
     * Capture still collapses its own throws: one switch thrown three times is one row with the value it ended on.  The
     * user's own row for that switch, and a command the editor has no controls for, stay where they were (OB-529).
     *
     * MUTATION: in `RouteEditorWindow.appendCommand`, delete the `commands.rows.removeIf` call and this fails.
     */
    @Test
    public void testACaptureCollapsesItsOwnThrowsOnly() throws Exception
    {
        needsADisplay();

        assertEquals(savedAfterCapturing(Arrays.asList(switchLine(7, false), RouteCommand.RouteCommandRoute("Yard")),
            switchLine(7, true).toLine(null), switchLine(7, false).toLine(null), switchLine(7, true).toLine(null)),
            "7,0 | Route Yard | 7,1",
            "three throws of one switch did not settle to one row, or took the user's own rows with them");
    }

    private static RouteCommand switchLine(int address, boolean turn)
    {
        return RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, turn);
    }

    /** What Save would write, the editor opened on these saved commands and these lines then captured into it. */
    private static String savedAfterCapturing(List<RouteCommand> saved, String... captured) throws Exception
    {
        final String[] lines = new String[1];

        RouteEditing.with(() -> new RouteEditorWindow(null, "Hand",
            new MarklinRoute(model, "Hand", 47529, saved, 0, null, false, null)), frame ->
        {
            RouteEditing.append(frame, captured);

            lines[0] = RouteEditing.commandsOf(frame.commandsAsSaved());
        });

        return lines[0];
    }

    private static void needsADisplay()
    {
        Display.needed("the route editor is a window - this needs a display");
    }

    /**
     * A command the editor has no controls for keeps its PLACE when the rows around it are edited.
     *
     * The order is the route: a sub-route call between two turnouts still sits between them after the row above it is
     * deleted.
     */
    @Test
    public void testAKeptCommandStaysWhereItWasWhenARowIsDeleted() throws Exception
    {
        needsADisplay();

        RouteEditing.with(() -> new RouteEditorWindow(null, null), frame ->
        {
            // An editable command, one the editor has no controls for, then another editable one
            RouteEditing.append(frame, switchLine(1, true), RouteCommand.RouteCommandRoute("Yard"), switchLine(5, true));

            assertEquals(frame.commandCount(), 3,
                "a command with no controls must still occupy a row - hiding it is what let it drift");

            assertTrue(frame.commandsAsSaved().get(1).isRoute(),
                "the kept command should sit between the two turnouts, where it was put");

            Components.run(() -> frame.removeCommandAt(0));

            List<RouteCommand> after = frame.commandsAsSaved();

            assertEquals(after.size(), 2);

            assertTrue(after.get(0).isRoute(),
                "deleting the row ABOVE a kept command moved that command below the row beneath it - the "
                + "sub-route now runs after the turnout instead of before it, and nothing on screen said "
                + "so");

            assertEquals(after.get(1).getAddress(), 5);
        });
    }

    /** A line that means nothing is ignored rather than ending the capture. */
    @Test
    public void testRubbishDoesNotBreakACapture() throws Exception
    {
        needsADisplay();

        RouteEditing.with(() -> new RouteEditorWindow(null, null), frame ->
        {
            RouteEditing.append(frame, "this is not a command", null, "");

            assertEquals(frame.commandCount(), 0,
                "rubbish was captured as a command");
        });
    }

    /**
     * Capture can be pointed at the CONDITIONS instead of the commands.
     *
     * "Run this route when these points are already set the way I have just set them" is otherwise a
     * lot of addresses typed by hand.  The destination is explicit rather than guessed, because a
     * capture that quietly wrote to the wrong table would be worse than one that did nothing.
     */
    @Test
    public void testCaptureCanBePointedAtTheConditions() throws Exception
    {
        needsADisplay();

        MarklinAccessory turnout = model.newSwitch(294, Accessory.accessoryDecoderType.MM2, false);

        turnout.setSwitched(true);

        final String captured = turnout.toAccessorySettingString();

        RouteEditing.with(() -> new RouteEditorWindow(null, null), frame ->
        {
            Components.run(() -> frame.setCapturingIntoConditions(true));

            RouteEditing.append(frame, captured, captured);

            assertEquals(frame.conditionCount(), 2,
                "a capture pointed at the conditions did not reach them");

            assertEquals(frame.commandCount(), 0,
                "it went into the commands as well, so the destination is not being honoured");

            // And back the other way, so the control is a control rather than a one-way switch
            Components.run(() -> frame.setCapturingIntoConditions(false));

            RouteEditing.append(frame, captured);

            assertEquals(frame.commandCount(), 1, "pointing it back at the commands had no effect");
            assertEquals(frame.conditionCount(), 2, "and it must not have added another condition");
        });
    }
}
