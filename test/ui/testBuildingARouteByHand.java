package ui;

import java.util.ArrayList;
import java.util.List;
import javax.swing.JTable;
import javax.swing.JTextField;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Restart;
import static support.RouteEditing.*;

/**
 * A route built by hand in the route editor, start to finish, and judged by what Save leaves in the railway's model: a
 * yard entry route made from nothing through the main window's Add Route, a mistake the Save refuses and then lets
 * through once it is put right, the yard route again after the program closes and starts, and a Central Station route
 * that opens to be read and is left as it was.  Every edit goes through the editor's own components: its buttons, its
 * cells' drop-downs and fields, its handles and its captions.
 *
 * The program runs with its window over a copy of the test layout (`support.Restart`), so a restart reads back the
 * database the first program saved.
 */
public class testBuildingARouteByHand
{
    private static final String PREFIX = "BH ";
    private static final String YARD = PREFIX + "Yard entry";
    private static final String LIGHTS = PREFIX + "Yard lights";
    private static final String SIDING = PREFIX + "Siding exit";
    private static final String SHUTTLE = PREFIX + "Station shuttle";

    private static Restart restart;

    private static support.YardRoute yard;

    /** The yard route as Save left it, for the restart to compare. */
    private static String yardAsSaved;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the route editor is a window");

        restart = Restart.open(new java.io.File("test/test_layout"));

        // A run killed before its cleanup leaves its routes in the saved database.
        clearOurRoutes(model());

        yard = support.YardRoute.on(model());
        support.YardRoute.addLights(model(), LIGHTS);

        refresh();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (restart == null) return;

        try
        {
            closeEditors();

            // Saved without them, so the next run's database starts clean.
            clearOurRoutes(model());

            model().saveState(false);
        }
        finally
        {
            restart.close();
        }
    }

    /**
     * Scenario 1: a yard entry route made from nothing.  Add Route opens a new route's editor; the route is named,
     * given two switches, a signal, a three-way point and a call to the yard's lighting route, with conditions "sensor
     * 5 on, and either switch 20 turned or sensor 6 off", set to fire automatically on sensor 7, and saved.  The model
     * then holds exactly that route, under a local id, and the route list shows it.
     *
     * MUTATION: in `ConditionOutline.toExpression`, join every level by AND, and the saved conditions read "Feedback
     * 5,1 & (20,1 & Feedback 6,0)".
     */
    @Test
    public void testAYardEntryRouteMadeFromNothingIsSavedAsBuilt() throws Exception
    {
        final int routesBefore = model().getRouteList().size();

        final RouteEditorWindow frame = addRoute(YARD);

        try
        {
            JTable commands = commandTable(frame);

            for (int add = 0; add < 5; add++) pressOnTheCommands(frame, "route.ui.menuAddCommand");

            type(commands, 0, COMMAND_TARGET, String.valueOf(yard.switch1));
            pick(commands, 0, COMMAND_SETTING, "turn");

            type(commands, 1, COMMAND_TARGET, String.valueOf(yard.switch2));

            // The address names a signal on the layout, so the row becomes one and offers green and red.
            type(commands, 2, COMMAND_TARGET, String.valueOf(yard.signal));
            assertEquals(Components.onTheEventThread(() -> commands.getValueAt(2, COMMAND_KIND)),
                CommandRow.labelFor(CommandRow.Kind.SIGNAL), "a signal's address did not make its row a signal");
            pick(commands, 2, COMMAND_SETTING, "green");
            type(commands, 2, COMMAND_DELAY, "2000");

            pick(commands, 3, COMMAND_KIND, CommandRow.labelFor(CommandRow.Kind.THREE_WAY));
            type(commands, 3, COMMAND_TARGET, String.valueOf(yard.threeWay));
            pick(commands, 3, COMMAND_SETTING, "left");

            pick(commands, 4, COMMAND_KIND, CommandRow.labelFor(CommandRow.Kind.ROUTE));
            pick(commands, 4, COMMAND_TARGET, LIGHTS);

            JTable conditions = conditionTable(frame);

            press(frame, "route.ui.menuAddCondition");
            type(conditions, conditionLine(conditions, CommandRow.Kind.FEEDBACK, 1), CONDITION_TARGET, "5");

            press(frame, "route.ui.menuAddCondition");
            int second = conditionLine(conditions, CommandRow.Kind.FEEDBACK, 1);
            pick(conditions, second, CONDITION_KIND, CommandRow.labelFor(CommandRow.Kind.ACCESSORY));
            type(conditions, second, CONDITION_TARGET, String.valueOf(yard.conditionSwitch));
            pick(conditions, second, CONDITION_SETTING, "turn");

            press(frame, "route.ui.menuAddCondition");
            int third = conditionLine(conditions, CommandRow.Kind.FEEDBACK, 1);
            type(conditions, third, CONDITION_TARGET, "6");
            pick(conditions, third, CONDITION_SETTING, "off");

            selectLine(conditions, lineShowing(conditions, CONDITION_TARGET, String.valueOf(yard.conditionSwitch),
                CONDITION_KIND, CommandRow.labelFor(CommandRow.Kind.ACCESSORY)));
            extendTo(conditions, conditionLine(conditions, CommandRow.Kind.FEEDBACK, 6));
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(conditions, 1, "route.ui.conditionCaptionAny");

            Components.press(Components.withText(frame, I18n.t("route.ui.frameEnabled")));
            Components.settle();
            typeInto(beside(frame, "route.ui.frameS88", JTextField.class), "7");
            Components.select(beside(frame, "route.ui.frameTrigger", javax.swing.JComboBox.class),
                I18n.t("route.ui.triggerLeaves"));

            assertEquals(save(frame), "[]", "Save asked a question about a route it should take");
        }
        finally
        {
            closeEditors();
        }

        Route saved = model().getRoute(YARD);

        assertNotNull(saved, "Save made no route called " + YARD + ": " + model().getRouteList());
        assertEquals(commandsOf(saved), yard.switch1 + ",1 | " + yard.switch2 + ",0 | " + yard.signal + ",0,2000 | "
            + (yard.threeWay + 1) + ",0,300 | " + yard.threeWay + ",1 | Route " + LIGHTS, "the commands Save wrote: two"
            + " switches, the signal green after 2 s, the three-way left as its two motors, then the call");
        assertEquals(conditionsOf(saved.getConditions()), "Feedback 5,1 & (" + yard.conditionSwitch
            + ",1 | Feedback 6,0)", "the conditions Save wrote");
        assertEquals(saved.getS88() + " " + saved.getTriggerType() + " " + saved.isEnabled() + " " + saved.isLocked(),
            "7 OCCUPIED_THEN_CLEAR true false", "fires itself when a train leaves sensor 7, and is the application's");
        assertTrue(MarklinControlStation.isLocalRouteId(saved.getId()), "a route made here took a station's id: "
            + saved.getId());
        assertEquals(model().getRouteList().size(), routesBefore + 1, "Save made more or fewer routes than the one");
        assertTrue(Components.waitFor(() -> support.RouteListDoors.cellOf(ui(), YARD) != null, 10000),
            "the route list does not show the route Save made");

        yardAsSaved = everythingOf(saved);
    }

    /**
     * Scenario 7: the yard route survives a restart.  The program is closed as its close box closes it, which saves the
     * database, and started again; the route it reads back is the same in every part, its id and its conditions'
     * grouping included.  So is the route the export writes and the import parses.
     *
     * MUTATION: in `MarklinSimpleComponent(MarklinRoute r)`, drop `this.conditions = r.getConditions();`, and the route
     * comes back from the database with no conditions.
     */
    @Test(dependsOnMethods = "testAYardEntryRouteMadeFromNothingIsSavedAsBuilt")
    public void testTheYardRouteIsTheSameAfterARestart() throws Exception
    {
        assertNotNull(yardAsSaved, "precondition: the yard route was not saved");

        restart.again();

        assertEquals(everythingOf(model().getRoute(YARD)), yardAsSaved, "the yard route read back after a restart");

        // An import arms only the routes the file says were armed, so a parsed route is manual until then.
        final String json = model().exportRoutes();
        Route exported = null;

        for (Route parsed : model().parseRoutesFromJson(json))
        {
            if (YARD.equals(parsed.getName())) exported = parsed;
        }

        assertNotNull(exported, "the export holds no " + YARD);
        assertEquals(everythingOf(exported), yardAsSaved.replace(" automatic /", " manual /"), "the yard route written"
            + " out by the export and parsed back");
        assertTrue(model().routesSavedArmed(json).contains(YARD), "the export does not say the yard route was armed");

        assertTrue(Components.waitFor(() -> support.RouteListDoors.cellOf(ui(), YARD) != null, 10000),
            "the route list after the restart does not show the yard route");
    }

    /**
     * Scenario 5: a mistake caught, then fixed.  A siding route ticked to fire automatically, with its sensor left at 0
     * and its first switch given no address, is refused by Save, naming both; once the address is typed Save still
     * refuses, naming only the sensor, and with the sensor typed too the model holds the route as corrected.
     *
     * MUTATION: in `RouteEditorWindow.everythingWrong`, drop the `frameAutomaticNeedsSensor` refusal, and the first
     * refusal names only the row.
     */
    @Test
    public void testAMistakeStopsTheSaveUntilItIsPutRight() throws Exception
    {
        final int exitSwitch = switchAt(model(), 40);
        final int sidingSwitch = switchAt(model(), exitSwitch + 1);

        final String unaddressed = I18n.f("route.ui.frameRowNumberIsWrong", "1", I18n.t("route.ui.frameNoAddressYet"));
        final String notAnAddress = I18n.f("route.ui.frameRowNumberIsWrong", "1", I18n.f("route.ui.frameNotAnAddress",
            "9999 (" + org.traincontrol.base.Accessory.DEFAULT_IMPLICIT_PROTOCOL + ")"));
        final String noSensor = I18n.t("route.ui.frameAutomaticNeedsSensor");

        final RouteEditorWindow frame = addRoute(SIDING);

        try
        {
            Components.press(Components.withText(frame, I18n.t("route.ui.frameEnabled")));
            Components.settle();

            JTable commands = commandTable(frame);

            pressOnTheCommands(frame, "route.ui.menuAddCommand");
            pressOnTheCommands(frame, "route.ui.menuAddCommand");
            type(commands, 1, COMMAND_TARGET, String.valueOf(sidingSwitch));
            pick(commands, 1, COMMAND_SETTING, "turn");

            String first = refusal(frame);

            assertTrue(first.contains(unaddressed) && first.contains(noSensor), "Save's refusal should name the switch"
                + " with no address and the missing sensor: " + first);
            assertTrue(frame.isShowing(), "Go Back and Fix closed the editor");
            assertNull(model().getRoute(SIDING), "a refused Save made the route anyway");

            // An address past the last one is named, as ever
            type(commands, 0, COMMAND_TARGET, "9999");
            String high = refusal(frame);
            assertTrue(high.contains(notAnAddress) && !high.contains(unaddressed), "Save's refusal should name the address"
                + " that cannot be used: " + high);

            type(commands, 0, COMMAND_TARGET, String.valueOf(exitSwitch));

            String second = refusal(frame);

            assertTrue(second.contains(noSensor) && !second.contains(unaddressed), "with the address typed, Save should"
                + " refuse for the sensor alone: " + second);

            typeInto(beside(frame, "route.ui.frameS88", JTextField.class), "8");

            assertEquals(save(frame), "[]", "Save asked a question about the corrected route");
        }
        finally
        {
            closeEditors();
        }

        Route saved = model().getRoute(SIDING);

        assertNotNull(saved, "the corrected route was not saved");
        assertEquals(commandsOf(saved) + " / " + saved.getS88() + " " + saved.isEnabled(), exitSwitch + ",0 | "
            + sidingSwitch + ",1 / 8 true", "the corrected route as Save wrote it");
    }

    /**
     * Scenario 8: a Central Station route, opened from the route list by View Route Details, can be looked at and not
     * changed.  Typing into a cell, Alt+Down, the Delete key and the trash on the commands, Add Command, and the Delete
     * key and a right-click on the conditions are each tried; Save is grayed, Cancel closes without asking, and the
     * model's route is as it was.
     *
     * MUTATION: in `RouteEditorWindow.becomeReadOnly`, drop `if (saveButton != null) saveButton.setEnabled(false);`,
     * and Save is offered on the station's route.
     */
    @Test
    public void testACentralStationRouteCanBeReadButNotChanged() throws Exception
    {
        List<RouteCommand> list = new ArrayList<>();

        list.add(RouteCommand.RouteCommandAccessory(switchAt(model(), 50), Accessory.accessoryDecoderType.MM2, true));
        list.add(RouteCommand.RouteCommandAccessory(switchAt(model(), 51), Accessory.accessoryDecoderType.MM2, false));

        int id = 1;

        while (model().getRoute(id) != null) id++;

        assertTrue(model().newRoute(SHUTTLE, id, list, 9, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            org.traincontrol.base.NodeExpression.fromList(java.util.Collections.singletonList(
                RouteCommand.RouteCommandFeedback(9, false)))), "precondition: the station's route was not made");

        model().getRoute(SHUTTLE).setLocked(true);
        refresh();

        final String before = everythingOf(model().getRoute(SHUTTLE));

        final RouteEditorWindow frame = (RouteEditorWindow) support.RouteListDoors.open(ui(), SHUTTLE,
            "route.ui.menuViewRouteDetails");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            JTable commands = commandTable(frame);
            JTable conditions = conditionTable(frame);

            assertFalse(Components.onTheEventThread(() -> commands.editCellAt(0, COMMAND_TARGET)),
                "a cell of the station's route opened for typing");

            selectLine(commands, 0);
            support.Keys.chord(commands, java.awt.event.KeyEvent.VK_DOWN, java.awt.event.InputEvent.ALT_DOWN_MASK);
            support.Keys.press(commands, java.awt.event.KeyEvent.VK_DELETE);
            clickCell(commands, 1, COMMAND_TRASH, 0, 1);

            javax.swing.AbstractButton add = commandButton(frame, "route.ui.menuAddCommand");

            if (Components.onTheEventThread(add::isEnabled)) Components.press(add);

            selectLine(conditions, conditionLine(conditions, CommandRow.Kind.FEEDBACK, 9));
            support.Keys.press(conditions, java.awt.event.KeyEvent.VK_DELETE);

            assertNull(support.Mouse.rightClickAt(conditions, new java.awt.Point(60, 12), 500), "a right-click on the"
                + " station's conditions offered a menu");

            javax.swing.AbstractButton save = Components.withText(frame, I18n.t("route.ui.frameSave"));

            assertFalse(Components.onTheEventThread(save::isEnabled), "Save is offered on a route the station owns");

            Components.press(Components.withText(frame, I18n.t("route.ui.frameCancel")));

            assertTrue(Components.waitFor(() -> !frame.isDisplayable(), 10000), "Cancel left the station's route open");
            assertEquals(answering.asked().toString(), "[]", "Cancel on a route nobody could change asked a question");
        }
        finally
        {
            closeEditors();
        }

        assertEquals(everythingOf(model().getRoute(SHUTTLE)), before, "looking at the station's route changed it");
    }

    /** Add Route on the Routes tab, and the new route's name typed over the one it offers; its editor. */
    private static RouteEditorWindow addRoute(String name)
    {
        javax.swing.AbstractButton add = Components.withText(ui(), I18n.t("ui.main.addRoute"));

        Components.select(add);
        Components.press(add);

        assertTrue(Components.waitFor(() -> editorShowing() != null, 10000), "Add Route opened no route editor");

        RouteEditorWindow frame = editorShowing();

        typeInto(beside(frame, "route.ui.frameName", JTextField.class), name);

        return frame;
    }

    /** Presses Save expecting its refusal, goes back to fix it, and gives back what the refusal said. */
    private static String refusal(RouteEditorWindow frame) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("route.ui.frameGoAndFixIt"))))
        {
            Components.press(Components.withText(frame, I18n.t("route.ui.frameSave")));

            assertTrue(answering.awaitAsked(1, 10000), "Save took a route it should refuse");

            Components.settle();

            assertTrue(answering.asked().get(0).startsWith(I18n.t("route.ui.frameCannotSaveYet")), "Save asked something"
                + " other than what stops it: " + answering.asked());

            return answering.asked().get(0);
        }
    }

    private static MarklinControlStation model()
    {
        return restart.getModel();
    }

    private static TrainControlUI ui()
    {
        return (TrainControlUI) model().getGUI();
    }

    private static void refresh()
    {
        Components.onTheEventThread(() ->
        {
            ui().routeListPanel().refreshRouteList();

            return null;
        });

        Components.settle();
    }

    private static void clearOurRoutes(MarklinControlStation on)
    {
        for (String name : new ArrayList<>(on.getRouteList()))
        {
            if (name.startsWith(PREFIX)) on.deleteRoute(name);
        }
    }

    /**
     * Loc. Stop & Reverse Direction is in the command drop-down by the name Adam gave it (OB-550), with a tooltip saying
     * it also stops the locomotive; a row of it asks for a locomotive and no setting, Save writes the reversal, and the
     * route opens again showing it by that name (FR-264).
     *
     * MUTATION: leave LOCOMOTIVE_REVERSE out of `CommandRow.canBeACommand` and the drop-down does not offer it.
     */
    @Test
    public void testStopAndReverseDirectionIsOfferedAndShownByItsName() throws Exception
    {
        final String name = PREFIX + "Turn back";
        final String label = CommandRow.labelFor(CommandRow.Kind.LOCOMOTIVE_REVERSE);
        final String loc = model().getLocList().get(0);

        assertEquals(I18n.root("route.kind.LOCOMOTIVE_REVERSE"), "Locomotive Stop & Reverse Direction", "the command's English"
            + " name is not the one Adam gave it");

        RouteEditorWindow frame = addRoute(name);

        try
        {
            final JTable commands = commandTable(frame);

            pressOnTheCommands(frame, "route.ui.menuAddCommand");
            pick(commands, 0, COMMAND_KIND, label);
            pick(commands, 0, COMMAND_TARGET, loc);

            assertEquals(Components.onTheEventThread(() -> commands.getValueAt(0, COMMAND_KIND)), label,
                "the row does not show the command by its name");
            assertEquals(Components.onTheEventThread(() -> commands.isCellEditable(0, COMMAND_SETTING) + " "
                + commands.isCellEditable(0, COMMAND_DELAY)), "false true", "the reversal has a setting to fill in,"
                + " though it flips whatever direction the locomotive has, or no wait after it as every locomotive"
                + " command has");

            assertEquals(Components.onTheEventThread(() -> ((javax.swing.JComponent) commands.prepareRenderer(
                commands.getCellRenderer(0, COMMAND_KIND), 0, COMMAND_KIND)).getToolTipText()),
                I18n.t("route.tipReverseDirection"), "the row does not say the reversal stops the locomotive");

            // The drop-down's own item for it carries the tooltip
            String tip = Components.onTheEventThread(() ->
            {
                javax.swing.JComboBox<?> kinds = (javax.swing.JComboBox<?>) ((javax.swing.DefaultCellEditor) commands
                    .getColumnModel().getColumn(COMMAND_KIND).getCellEditor()).getComponent();

                @SuppressWarnings("unchecked")
                javax.swing.ListCellRenderer<Object> renderer = (javax.swing.ListCellRenderer<Object>) kinds.getRenderer();

                return ((javax.swing.JComponent) renderer.getListCellRendererComponent(new javax.swing.JList<>(), label,
                    0, false, false)).getToolTipText();
            });

            assertEquals(tip, I18n.t("route.tipReverseDirection"), "the drop-down does not say the reversal stops the"
                + " locomotive");

            assertEquals(save(frame), "[]", "Save asked a question about a route it should take");
        }
        finally
        {
            closeEditors();
        }

        try
        {
            assertEquals(commandsOf(model().getRoute(name)), "locdir," + loc + ",reverse", "Save did not write the"
                + " reversal");

            frame = (RouteEditorWindow) support.RouteListDoors.edit(ui(), name);
            Components.settle();

            final JTable reopened = commandTable(frame);

            assertEquals(Components.onTheEventThread(() -> reopened.getValueAt(0, COMMAND_KIND) + " / "
                + reopened.getValueAt(0, COMMAND_TARGET)), label + " / " + loc, "the saved route does not open showing"
                + " the reversal by its name");
        }
        finally
        {
            closeEditors();
            model().deleteRoute(name);
        }
    }

    /**
     * A Stop & Reverse Direction row naming a locomotive the layout does not have is marked with the reason, as every
     * locomotive command's is, so Save cannot keep a reversal that turns nothing (FR-264).
     *
     * MUTATION: leave LOCOMOTIVE_REVERSE out of the locomotive cases of `RouteEditorWindow.problemsWith` and this fails.
     */
    @Test
    public void testAStopAndReverseOfAMissingLocomotiveIsMarked() throws Exception
    {
        final String name = PREFIX + "Turn a ghost";
        final String ghost = PREFIX + "no such locomotive";

        assertTrue(model().newRoute(name, java.util.Arrays.asList(RouteCommand.locomotiveReverse(ghost)), 0,
            org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route was not made");

        try
        {
            refresh();

            RouteEditorWindow frame = (RouteEditorWindow) support.RouteListDoors.edit(ui(), name);
            Components.settle();

            final JTable commands = commandTable(frame);

            assertEquals(Components.onTheEventThread(() -> ((javax.swing.JComponent) commands.prepareRenderer(
                commands.getCellRenderer(0, COMMAND_TARGET), 0, COMMAND_TARGET)).getToolTipText()),
                I18n.f("route.ui.frameNoSuchLocomotive", ghost), "a reversal of a locomotive that is not there is not"
                + " marked");
        }
        finally
        {
            closeEditors();
            model().deleteRoute(name);
        }
    }

    /**
     * A command added to a route longer than its list, by Add Command, Capture from the layout and Insert Command Below,
     * is scrolled into view and selected as a click on its address selects it, and a Duplicate's copy is scrolled into
     * view (OB-551): the user sees where it went.
     *
     * MUTATION: drop `pick` from `CommandTable.place` and the new row is neither shown nor selected.
     */
    @Test
    public void testAnAddedCommandIsScrolledToAndSelected() throws Exception
    {
        final String name = PREFIX + "Long list";
        List<RouteCommand> many = new ArrayList<>();

        for (int i = 1; i <= 30; i++) many.add(RouteCommand.RouteCommandAccessory(i, Accessory.accessoryDecoderType.MM2,
            i % 2 == 0));

        assertTrue(model().newRoute(name, many, 0, org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null), "precondition: the route was not made");

        try
        {
            refresh();

            final RouteEditorWindow frame = (RouteEditorWindow) support.RouteListDoors.edit(ui(), name);
            Components.settle();

            final JTable commands = commandTable(frame);

            assertFalse(shownAndSelected(commands, 29).contains("shown"), "precondition: the list is short enough to"
                + " show its last row, so there is nothing to scroll to");

            pressOnTheCommands(frame, "route.ui.menuAddCommand");
            Components.settle();

            String added = shownAndSelected(commands, 30);

            assertEquals(added, "shown, selected [30] at column " + COMMAND_TARGET, "Add Command left the new row"
                + " where the user cannot see it, or unselected");

            clickCell(commands, 30, COMMAND_TARGET, 0, 1);
            Components.settle();

            assertEquals(shownAndSelected(commands, 30), added, "a click on the new row selects it otherwise than"
                + " Add Command did");

            // Back to the top with the first row chosen, as a user looking there when the capture comes
            Components.onTheEventThread(() ->
            {
                if (commands.isEditing()) commands.getCellEditor().cancelCellEditing();

                commands.changeSelection(0, COMMAND_KIND, false, false);

                return null;
            });

            Components.onTheEventThread(() ->
            {
                frame.appendCommand(RouteCommand.RouteCommandAccessory(31, Accessory.accessoryDecoderType.MM2, true)
                    .toLine(null));

                return null;
            });
            Components.settle();

            assertEquals(shownAndSelected(commands, 31), "shown, selected [31] at column " + COMMAND_TARGET,
                "Capture from the layout left the captured row where the user cannot see it, or unselected");

            // Insert Command Below on the last line wholly in view puts the new one just under the view's edge
            final int last = lastWhollyShownFromTheTop(commands);

            rightClickAndChoose(commands, last, "route.ui.menuInsertCommandBelow");
            Components.settle();

            assertEquals(shownAndSelected(commands, last + 1), "shown, selected [" + (last + 1) + "] at column "
                + COMMAND_TARGET, "Insert Command Below left the new row where the user cannot see it, or not chosen as"
                + " a click on it would choose it");

            // So does the copy mark on that line; the copy stays selected as Duplicate selects it
            final int copied = lastWhollyShownFromTheTop(commands);

            clickCell(commands, copied, COMMAND_COPY, 0, 1);
            Components.settle();

            assertTrue(shownAndSelected(commands, copied + 1).startsWith("shown, selected [" + (copied + 1) + "]"),
                "Duplicate left its copy where the user cannot see it, or unselected: "
                + shownAndSelected(commands, copied + 1));
        }
        finally
        {
            closeEditors();
            model().deleteRoute(name);
        }
    }

    /**
     * A capture selects its row but leaves the keyboard in the route's name, where the user is typing (OB-551): the next
     * keys still go into the name, not into the captured row's address.  Add Command, the user's own add, does move it
     * to the new row, as a click there would.
     *
     * MUTATION: pass true for focus in `appendCommand`'s `place` and the commands table takes the keyboard.
     */
    @Test
    public void testACaptureLeavesTheKeyboardInTheName() throws Exception
    {
        final String name = PREFIX + "Typing";
        List<RouteCommand> one = new ArrayList<>();
        one.add(RouteCommand.RouteCommandAccessory(1, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model().newRoute(name, one, 0, org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null), "precondition: the route was not made");

        try
        {
            refresh();

            final RouteEditorWindow frame = (RouteEditorWindow) support.RouteListDoors.edit(ui(), name);
            Components.settle();

            final JTextField field = beside(frame, "route.ui.frameName", JTextField.class);

            Components.onTheEventThread(() -> field.requestFocusInWindow());
            Components.settle();

            assertSame(support.Keys.focusOwnerOf(frame), field, "precondition: the keyboard is in the route's name");

            Components.onTheEventThread(() ->
            {
                frame.appendCommand(RouteCommand.RouteCommandAccessory(2, Accessory.accessoryDecoderType.MM2, false)
                    .toLine(null));

                return null;
            });
            Components.settle();

            assertEquals(shownAndSelected(commandTable(frame), 1), "shown, selected [1] at column " + COMMAND_TARGET,
                "the capture did not add and select its row");
            assertSame(support.Keys.focusOwnerOf(frame), field, "a capture took the keyboard from the route's name, so"
                + " the next keys the user types edit the captured row");

            pressOnTheCommands(frame, "route.ui.menuAddCommand");
            Components.settle();

            assertSame(support.Keys.focusOwnerOf(frame), commandTable(frame), "Add Command, the user's own add, left"
                + " the keyboard off the new row, unlike a click on it");
        }
        finally
        {
            closeEditors();
            model().deleteRoute(name);
        }
    }

    /**
     * The Kind cell opened on a Loc. Stop & Reverse Direction row shows the whole name in every language, and the open
     * drop-down has room for every other kind's name too (OB-550): its arrow takes room the closed cell does not have.
     *
     * MUTATION: put back the Kind column's fixed preferred width of 170 and the opened cell cuts the name off in English.
     */
    @Test(timeOut = 240000)
    public void testTheKindCellOpensWithTheWholeNameInEveryLanguage() throws Exception
    {
        final String name = PREFIX + "Turn back opened";
        List<RouteCommand> one = new ArrayList<>();
        one.add(RouteCommand.fromLine("locdir," + model().getLocList().get(0) + ",reverse", false));

        assertTrue(model().newRoute(name, one, 0, org.traincontrol.marklin.MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null), "precondition: the route was not made");

        try
        {
            refresh();

            java.util.Map<String, List<String>> cut = support.LanguageFit.everyLanguage(language ->
            {
                RouteEditorWindow frame = (RouteEditorWindow) support.RouteListDoors.edit(ui(), name);
                Components.settle();

                try
                {
                    return cutOffWhenOpened(commandTable(frame));
                }
                finally
                {
                    closeEditors();
                }
            });

            assertTrue(cut.values().stream().allMatch(List::isEmpty), "the opened Kind cell cuts names off (name"
                + " needed/room in pixels): " + cut);
        }
        finally
        {
            closeEditors();
            model().deleteRoute(name);
        }
    }

    /** Opens line 0's Kind cell; each kind's name wider than the open drop-down's text room, and what it opened on. */
    private static List<String> cutOffWhenOpened(final JTable commands)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();

            commands.editCellAt(0, COMMAND_KIND);

            javax.swing.JComboBox<?> combo = (javax.swing.JComboBox<?>) commands.getEditorComponent();
            combo.validate();

            if (!CommandRow.labelFor(CommandRow.Kind.LOCOMOTIVE_REVERSE).equals(combo.getSelectedItem()))
            {
                out.add("opened on " + combo.getSelectedItem());
            }

            java.lang.reflect.Method rect = javax.swing.plaf.basic.BasicComboBoxUI.class.getDeclaredMethod(
                "rectangleForCurrentValue");
            rect.setAccessible(true);
            int room = ((java.awt.Rectangle) rect.invoke(combo.getUI())).width;

            @SuppressWarnings("unchecked")
            javax.swing.ListCellRenderer<Object> renderer = (javax.swing.ListCellRenderer<Object>) combo.getRenderer();

            for (int i = 0; i < combo.getItemCount(); i++)
            {
                String label = String.valueOf(combo.getItemAt(i));
                int needed = support.LanguageFit.requiredWidth(renderer.getListCellRendererComponent(
                    new javax.swing.JList<>(), label, -1, false, false), label);

                if (needed > room) out.add(label + " " + needed + "/" + room);
            }

            commands.getCellEditor().cancelCellEditing();

            return out;
        });
    }

    /** Scrolls the list to its top, the first line chosen, and gives the last line wholly in view. */
    private static int lastWhollyShownFromTheTop(final JTable commands)
    {
        return Components.onTheEventThread(() ->
        {
            commands.changeSelection(0, COMMAND_KIND, false, false);

            java.awt.Rectangle view = commands.getVisibleRect();
            int line = commands.rowAtPoint(new java.awt.Point(0, view.y + view.height - 1));

            return view.contains(commands.getCellRect(line, COMMAND_TARGET, true)) ? line : line - 1;
        });
    }

    /** Whether a line is inside the list's view, and which lines are selected with the keyboard on which column. */
    private static String shownAndSelected(final JTable table, final int line)
    {
        return Components.onTheEventThread(() -> (table.getVisibleRect().contains(table.getCellRect(line, COMMAND_TARGET,
            true)) ? "shown" : "hidden") + ", selected " + java.util.Arrays.toString(table.getSelectedRows())
            + " at column " + table.getColumnModel().getSelectionModel().getLeadSelectionIndex());
    }

    /**
     * `RouteListDoors.rightClick` clicks once more when AWT closes the route's menu as it opens, as a menu at the
     * window's edge is when the hidden desktop takes the focus for a moment, and still fails when it closes twice or
     * when the app closed it.
     *
     * MUTATION: drop the second click from `Mouse.menuBy` and the first assertion fails; click again after any close of
     * a menu that opened (ob514-r2-any-close.patch) and the last one does.
     */
    @Test
    public void testTheRightClickDoorClicksAgainOnceAfterAMenuClosesAsItOpens() throws Exception
    {
        assertNotNull(rightClickClosingTheMenu(1, true), "the door gave up on a menu that closed once as it opened");

        support.Mouse.closeMenus();

        refused(2, true, "the door took a menu that closed every time it opened");
        refused(1, false, "the door clicked again on a menu the app closed as it opened");
    }

    /** Fails with `what` unless the door refuses the menu when the first `closes` close as they open. */
    private static void refused(int closes, boolean ungrab, String what)
    {
        try
        {
            rightClickClosingTheMenu(closes, ungrab);

            throw new IllegalStateException(what);
        }
        catch (AssertionError refused)
        {
            assertEquals(refused.getMessage(), "a right-click on the route opened no menu");
        }
    }

    /** The lights' menu by the door, with the first menus that open closed again at once, by AWT or by the app. */
    private static javax.swing.JPopupMenu rightClickClosingTheMenu(int closes, boolean ungrab)
    {
        return support.Mouse.closingTheFirstMenus(closes, ungrab, () -> support.RouteListDoors.rightClick(ui(),
            LIGHTS));
    }
}
