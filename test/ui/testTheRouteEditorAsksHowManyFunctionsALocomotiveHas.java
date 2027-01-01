package ui;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JTable;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.ConditionOutline;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.ClosingTest;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.RouteEditing;
import support.TestStation;

/**
 * The route editor refuses a function number the locomotive has not got (MT-464).  Not a claim in
 * `testRouteEditorValidation` (`new RouteEditorWindow(null, null)`: `problemsWith` returns before any per-row rule when
 * the parent is null); this pays for a real window and locomotive database and goes through the CELL.  The third claim
 * is about the command table's row mark (OB-246).
 *
 * MUTATION: drop `|| number >= loco.getNumF()` from the FUNCTION rule in `problemsWith` (first claim); dropping the
 * whole rule leaves the control green, which is why the pair is worth having.
 *
 * @author Adam
 */
public class testTheRouteEditorAsksHowManyFunctionsALocomotiveHas extends ClosingTest
{
    private static MarklinControlStation model;

    private static TrainControlUI ui;

    /** An MM2 locomotive, which has five functions and so has no F32. */
    private static final String LOC = "ProbeF32";

    private static final int ADDRESS = 63;

    /**
     * A locomotive whose name holds a COMMA, the one name a route cannot store: `RouteCommand.isNameUsable` refuses it
     * because a command line is comma-separated (brackets are allowed).  A real database can hold one.
     */
    private static final String LOC_COMMA = "Probe, Comma";

    private static final int COMMA_ADDRESS = 64;

    @BeforeClass
    public void setUpClass() throws Exception
    {
        Display.needed("this asks a real editor window, and a window needs a display");

        // BEFORE init, which opens whatever the layout preference names - Adam's own railway on his
        // machine (OB-111).
        closing(LayoutSandbox.open());

        model = TestStation.simulatedWithWindowInDebug();

        model.setNetworkCommState(false);

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "there is no window, so the editor would have no model and no rule to ask");

        assertNotNull(model.newMM2Locomotive(LOC, ADDRESS), "the probe locomotive could not be added");

        assertNotNull(model.getLocByName(LOC), "the probe locomotive is not in the database");

        assertNotNull(model.newMM2Locomotive(LOC_COMMA, COMMA_ADDRESS),
            "the comma-named probe locomotive could not be added, so the third claim has no"
            + " unstorable name to be about");

        assertFalse(RouteCommand.isNameUsable(LOC_COMMA),
            "precondition: a route can store " + LOC_COMMA + " after all, so there is nothing for the"
            + " mark to say about it");

        assertTrue(RouteCommand.isNameUsable(LOC),
            "precondition: the ordinary probe's own name is unstorable, so the control below would"
            + " be marked too and the claim would not discriminate");

        assertTrue(model.getLocByName(LOC).getNumF() < 32,
            "precondition: this locomotive reports " + model.getLocByName(LOC).getNumF()
            + " functions, so F32 is not out of range for it and this test asks nothing");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (model != null)
        {
            try { model.deleteLoc(LOC); } catch (Exception ignored) { }
            try { model.deleteLoc(LOC_COMMA); } catch (Exception ignored) { }

            model.stop();
        }
    }

    /**
     * F32 on a five-function locomotive, as a route saved before the cell offered a list holds it, is refused, and F3
     * picked in its place is not.
     */
    @Test
    public void testAFunctionPastTheEndIsRefusedAndOneInRangeIsNot() throws Exception
    {
        withAnEditor(frame ->
        {
            RouteEditing.append(frame, RouteCommand.RouteCommandFunction(LOC, 32, true));

            assertTrue(RouteEditing.commandTable(frame).getRowCount() > 0,
                "the function command was not added, so there is no row to check");

            String outOfRange = I18n.f("route.ui.frameNoSuchFunction", "32 / " + LOC);

            assertTrue(complains(frame, outOfRange),
                "F32 against a locomotive with " + model.getLocByName(LOC).getNumF() + " functions is"
                + " not refused, so the route saves and the command does nothing on the rails - Adam's"
                + " \"there is no validation of the function count on mm2 locomotives\".  What the"
                + " editor did say: " + RouteEditing.whatStopsASave(frame));

            // THE CONTROL.  A rule that complains about everything is not a rule, and the address check
            // beside this one was written without one and passed while asking nothing.
            RouteEditing.pick(RouteEditing.commandTable(frame), 0, RouteEditing.COMMAND_NUMBER, "3");

            assertFalse(complains(frame, " / " + LOC),
                "F3 on a five-function locomotive is refused as well, so this door now blocks a command"
                + " that works.  What the editor said: " + RouteEditing.whatStopsASave(frame));
        });
    }

    /** A claim on a new route's editor over the window. */
    private static void withAnEditor(RouteEditing.OnTheEditor claim) throws Exception
    {
        RouteEditing.with(() -> new RouteEditorWindow(ui, null, null), claim);
    }

    /** Makes "this locomotive is at this sensor" the editor's only condition. */
    private static void onlyConditionIsAt(RouteEditorWindow frame, String locomotive, int sensor)
    {
        RouteEditing.setConditionRows(frame, Arrays.asList(ConditionOutline.Row.condition(1,
            RouteCommand.RouteCommandAutoLocomotive(locomotive, sensor))));
    }

    /**
     * A row Save would refuse is marked as it is typed, and a row Save accepts is not (OB-246): marked rather than
     * hidden, since dropping a name would refuse a legal selection with nothing shown.  Asserted through the table's
     * own renderer (what the user SEES); the third assertion pins the mark as the SAME answer as the gate by name.
     *
     * MUTATION: have `settle` record nothing (first claim); drop the `named` clause (fourth: a row nobody has filled in
     * would be red when added); stop `unshaded` clearing the tooltip (+ row claim).
     */
    @Test
    public void testARowSaveWouldRefuseIsMarkedAsItIsTyped() throws Exception
    {
        withAnEditor(frame ->
        {
            RouteEditing.append(frame, RouteCommand.RouteCommandFunction(LOC, 1, true));

            // NOTHING SELECTED: a selected row is painted in the look-and-feel's selection ink, which hides the rule.
            final JTable table = RouteEditing.commandTable(frame);

            Components.run(table::clearSelection);

            assertTrue(table.getRowCount() > 0,
                "the function command was not added, so there is no row to mark");

            // THE CONTROL FIRST: a row naming a locomotive a route can store is not marked.
            assertNull(tooltipOf(frame, 0),
                "a row Save accepts carries a reason it would be refused: " + tooltipOf(frame, 0));

            assertNotEquals(inkOf(frame, 0), RouteEditing.refusedInk(),
                "a row Save accepts is already drawn in the refusal ink, so the mark says nothing");

            // AND NOW THE NAME A ROUTE CANNOT STORE, chosen exactly as the dropdown offers it.
            RouteEditing.pick(table, 0, RouteEditing.COMMAND_TARGET, LOC_COMMA);
            Components.run(table::clearSelection);

            assertEquals(inkOf(frame, 0), RouteEditing.refusedInk(),
                "picking " + LOC_COMMA + " from the dropdown leaves the row drawn in ordinary ink,"
                + " so the operator learns at Save that the only way out is to rename the locomotive"
                + " (OB-246).  What Save would say: " + RouteEditing.whatStopsASave(frame));

            String unusable = I18n.f("route.ui.frameNameNotUsable", LOC_COMMA);

            assertEquals(tooltipOf(frame, 0), unusable,
                "the mark gives no reason, or a different one from the gate's - which would be a"
                + " second rule to keep in step with the first.  Tooltip: " + tooltipOf(frame, 0));

            assertTrue(complains(frame, unusable),
                "the row is marked for something Save does not refuse, so the mark and the gate"
                + " disagree.  What Save said: " + RouteEditing.whatStopsASave(frame));

            // A ROW NOBODY HAS FILLED IN YET IS NOT MARKED: Save refuses it, but marking on that answer alone would
            // paint every new row red before a character was typed.
            RouteEditing.pressOnTheCommands(frame, "route.ui.menuAddCommand");
            Components.run(table::clearSelection);

            final int added = table.getRowCount() - 1;

            // AND IT SAYS NOTHING: this renderer is one recycled component, so it wore the refusal of the row drawn
            // before it.
            String onAdded = Components.onTheEventThread(() ->
            {
                targetCell(frame, 0);

                return tooltipOf(frame, added);
            });

            assertNull(onAdded, "the row under it, just added, wears the refusal of the row drawn"
                + " before it: " + onAdded + " (GUI-C2)");

            assertNotEquals(inkOf(frame, added), RouteEditing.refusedInk(),
                "a command row is red the moment it is added, before anybody has typed into it - a"
                + " mark that is always there is a mark nobody reads");
        });
    }

    /** The ink the table draws a command row's target cell in. */
    private static Color inkOf(RouteEditorWindow frame, int row)
    {
        return Components.onTheEventThread(() -> targetCell(frame, row).getForeground());
    }

    private static JLabel targetCell(RouteEditorWindow frame, int row)
    {
        return RouteEditing.cell(RouteEditing.commandTable(frame), row, RouteEditing.COMMAND_TARGET);
    }

    /** The reason the table hangs on a command row's target cell, if any. */
    private static String tooltipOf(RouteEditorWindow frame, int row)
    {
        return Components.onTheEventThread(() -> targetCell(frame, row).getToolTipText());
    }

    /**
     * The function column offers that locomotive's functions, and keeps a number already in the row (OB-090): a combo
     * box handed a value it has not got keeps its selection, so F32 on a five-function locomotive would be rewritten to
     * F0 by a click.  Where the target is not a locomotive this database has, a typed number is still taken.
     *
     * MUTATION: put `column == NUMBER` back on the `digitsOnly()` line (first claim); drop the "keep what is there"
     * clause from `functionsOffered` (second).
     */
    @Test
    public void testTheFunctionCellOffersWhatThatLocomotiveHas() throws Exception
    {
        withAnEditor(frame ->
        {
            // The second holds a number already, which is how a route saved before this rule opens; the third names a
            // locomotive this railway has not.
            RouteEditing.append(frame, RouteCommand.RouteCommandFunction(LOC, 1, true),
                RouteCommand.RouteCommandFunction(LOC, 32, true),
                RouteCommand.RouteCommandFunction("NoSuchLocomotive", 1, true));

            int has = model.getLocByName(LOC).getNumF();

            List<String> offered = functionChoices(frame, 0);

            assertNotNull(offered,
                "the function cell offers nothing at all for a locomotive this database has, so the"
                + " operator is free to type F32 on a " + has + "-function decoder and hear about it"
                + " minutes later at Save (MT-464)");

            assertEquals(offered.size(), has,
                "the cell offers " + offered + " for a locomotive with " + has + " functions");

            assertTrue(offered.contains("0") && offered.contains(String.valueOf(has - 1)),
                "the numbers offered are not this locomotive's own: " + offered);

            assertFalse(offered.contains(String.valueOf(has)),
                "the cell offers F" + has + " on a locomotive whose functions stop at F" + (has - 1)
                + ": " + offered);

            assertTrue(functionChoices(frame, 1).contains("32"),
                "a row already holding F32 is offered a list without it, so the combo box keeps its own"
                + " selection and one click rewrites the command to F0 - the lights - without anybody"
                + " choosing anything: " + functionChoices(frame, 1));

            assertNull(functionChoices(frame, 2),
                "the cell offers a fixed list for a locomotive this database does not have, which"
                + " leaves no way to write a function command for a locomotive that is not on this"
                + " railway - a check that refuses something legal is worse than no check");
        });
    }

    private static List<String> functionChoices(RouteEditorWindow frame, int row)
    {
        return RouteEditing.choices(RouteEditing.commandTable(frame), row, RouteEditing.COMMAND_NUMBER);
    }

    private static List<String> targetChoices(RouteEditorWindow frame, int row)
    {
        return RouteEditing.choices(RouteEditing.commandTable(frame), row, RouteEditing.COMMAND_TARGET);
    }

    /**
     * A name the database no longer has stays in the cell that holds it (Adam: "Fix b5, 253"): a combo box handed a
     * value it has not got keeps its own selection, so one click into a route naming a deleted locomotive and one away
     * would rewrite the command to the first locomotive in the list.  The function column does the same (MT-464,
     * above).
     *
     * MUTATION: offer only the database's names again, and this fails.
     */
    @Test
    public void testANameTheDatabaseNoLongerHasStaysInItsCell() throws Exception
    {
        final String gone = "GSR-B5 deleted locomotive";
        final String goneRoute = "GSR-B5 deleted route";

        assertNull(model.getLocByName(gone), "precondition: the database has a locomotive named " + gone);
        assertNull(model.getRoute(goneRoute), "precondition: the database has a route named " + goneRoute);

        withAnEditor(frame ->
        {
            RouteEditing.append(frame, RouteCommand.RouteCommandFunction(gone, 1, true),
                RouteCommand.RouteCommandRoute(goneRoute));

            onlyConditionIsAt(frame, gone, 8851);

            assertTrue(targetChoices(frame, 0).contains(gone), "a command naming a locomotive the database no"
                + " longer has is offered a list without it, so one click into the cell and one away rewrites it to"
                + " another locomotive: " + targetChoices(frame, 0));

            assertTrue(targetChoices(frame, 1).contains(goneRoute), "a command naming a route the database no"
                + " longer has is offered a list without it: " + targetChoices(frame, 1));

            JTable conditions = RouteEditing.conditionTable(frame);
            List<String> offered = RouteEditing.choices(conditions, RouteEditing.screen(conditions, 0),
                RouteEditing.CONDITION_TARGET);

            assertTrue(offered.contains(gone), "a condition naming a locomotive the"
                + " database no longer has is offered a list without it: " + offered);
        });
    }

    /**
     * A condition that a locomotive is at a sensor names a sensor: saved with the sensor 0, the route could never fire,
     * so it is refused as a sensor condition is (`frameNotASensor`).
     *
     * MUTATION: drop the sensor check and this fails.
     */
    @Test
    public void testAnAutoLocomotiveConditionNeedsASensor() throws Exception
    {
        withAnEditor(frame ->
        {
            onlyConditionIsAt(frame, LOC, 8851);

            List<String> good = RouteEditing.whatStopsASave(frame);

            onlyConditionIsAt(frame, LOC, 0);

            List<String> bad = RouteEditing.whatStopsASave(frame);

            assertFalse(good.stream().anyMatch(p -> p.contains("8851")), "control: a condition on sensor 8851 is"
                + " refused: " + good);

            assertTrue(bad.size() > good.size() && bad.stream().anyMatch(p -> p.contains("0")), "a condition that "
                + LOC + " is at sensor 0 saves, though no sensor is 0 and the route can never fire (GSR-C1): " + bad);
        });
    }

    /**
     * A route is not offered as a route it can call: Save refuses a route that calls itself (`frameRouteCallsItself`),
     * so the ROUTE column's dropdown must not offer the choice.
     *
     * MUTATION: offer the database's whole list again and this fails.
     */
    @Test
    public void testARouteIsNotOfferedToItself() throws Exception
    {
        final String name = "GSR-C3 route";

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandRoute("GSR-C3 elsewhere"));

        assertTrue(model.newRoute(name, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null), "precondition: the route could not be made");

        try
        {
            RouteEditing.with(() -> new RouteEditorWindow(ui, name), frame ->
            {
                List<String> offered = targetChoices(frame, 0);

                assertTrue(model.getRouteList().contains(name), "precondition: the database has no route " + name);

                assertFalse(offered.contains(name), "editing " + name + ", its ROUTE column offers " + name + " itself,"
                    + " which Save then refuses as a route calling itself (GSR-C3): " + offered);
            });
        }
        finally
        {
            try { model.deleteRoute(name); } catch (Exception ignored) { }
        }
    }

    /**
     * A name with a space at either end stays in its cell as it stands: a combo box cannot select a value it has not
     * got, so offering the name trimmed would write the first locomotive in the list after one click in and one away.
     * Only a routes file edited by hand carries such a name.
     *
     * MUTATION: offer the cell's name trimmed again, and this fails.
     */
    @Test
    public void testAPaddedNameStaysInItsCellAsItStands() throws Exception
    {
        final String padded = " RSA56-C3 padded ";

        List<RouteCommand> commands = new ArrayList<>();
        commands.add(RouteCommand.RouteCommandFunction(padded, 1, true));

        final MarklinRoute route = new MarklinRoute(model, "RSA56-C3 route", 9865, commands, 0,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        RouteEditing.with(() -> new RouteEditorWindow(ui, "RSA56-C3 route", route), frame ->
        {
            assertEquals(RouteEditing.commandTable(frame).getValueAt(0, RouteEditing.COMMAND_TARGET), padded, "precondition: the editor did not keep the"
                + " name as the route holds it");

            assertTrue(targetChoices(frame, 0).contains(padded), "a command naming \"" + padded + "\" is"
                + " offered a list without that name as it stands, so one click into the cell and one away writes another"
                + " locomotive: " + targetChoices(frame, 0));
        });
    }

    /**
     * Whether the editor's save gate names this problem.
     */
    private static boolean complains(RouteEditorWindow editor, String problem)
    {
        for (String line : RouteEditing.whatStopsASave(editor))
        {
            if (line != null && line.contains(problem)) return true;
        }

        return false;
    }
}
