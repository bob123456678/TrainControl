package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import support.Components;
import support.Display;
import support.Narrowed;
import support.Reflect;
import support.Teardown;
import static support.Settle.until;

/**
 * The route list turns a mark beside every route that is running (FR-137): the mark is the one Start and Return Home
 * turn (OB-309), drawn by the list's renderer from `Route.isExecuting()`, so it is on for a route whoever started it
 * and off when the route really ends.  The route is a real one, run by `MarklinRoute.execRoute` with a delay between
 * its commands; the list's other doors and the route editor's own are driven as the operator drives them (FR-136), and
 * each claim names the line it rests on.
 *
 * MUTATION: take the `routeStarted` notice out of `MarklinRoute.execRoute`, or the paint out of the renderer, and the
 * claims fail.
 *
 * @author Adam
 */
public class testTheRouteListShowsWhatRuns
{
    private static final String PREFIX = "FR137 ";

    private static final int CELL_W = 300;
    private static final int CELL_H = 30;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the main window needs a display");

        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        // The window is the model's own, so the notices a route sends reach it as they do in the application
        model = support.TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window to tell");

        // `init` posts the window's display and returns; behind it, twice, because display() posts work of its own
        for (int turn = 0; turn < 2; turn++) SwingUtilities.invokeAndWait(() -> { });
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null)
            {
                for (String name : new ArrayList<>(model.getRouteList()))
                {
                    if (name.startsWith(PREFIX)) model.deleteRoute(name);
                }
            }
        }
        finally
        {
            Teardown.close(sandbox, model, ui);
        }
    }

    /**
     * A running route has the mark beside it, turning, and a route that is not running does not; when the route ends the
     * mark goes and the animation stops.
     */
    @Test
    public void testTheMarkIsOnWhileARouteRunsAndOffWhenItEnds() throws Exception
    {
        String slow = aSlowRoute(PREFIX + "slow", 4);
        String idle = aSlowRoute(PREFIX + "idle", 1);

        assertFalse(markOf(slow), "precondition: the mark is on a route at rest");
        assertFalse(isTurning(), "precondition: the mark is turning with nothing running");

        model.getRoute(slow).execRoute(false);

        assertTrue(until(() -> model.getRoute(slow).isExecuting(), 5000), "precondition: the route never started");

        assertTrue(until(() -> markOf(slow), 3000), "a route is running and the route list shows no mark beside it."
            + "  Adam, FR-137: \"show a spinner next to any route that is currently running\"");

        assertTrue(model.getRoute(slow).isExecuting(), "precondition: the route ended before the mark could be looked at");

        assertFalse(markOf(idle), "a route that is not running has a mark beside it");

        assertTrue(isTurning(), "the mark is on and nothing animates it");

        // TURNING: the picture changes with time
        BufferedImage first = pictureOf(slow);

        Thread.sleep(250);

        BufferedImage second = pictureOf(slow);

        assertTrue(model.getRoute(slow).isExecuting(), "precondition: the route ended while the mark was watched");
        assertTrue(differ(first, second), "the mark did not turn between two looks a quarter of a second apart");

        // OVER: gone, and the animation with it
        assertTrue(until(() -> !model.getRoute(slow).isExecuting(), 30000), "precondition: the route never ended");

        assertTrue(until(() -> !markOf(slow), 3000), "the route ended and the mark is still beside it");
        assertTrue(until(() -> !isTurning(), 3000), "nothing runs and the mark is still being animated");
    }

    /**
     * A route started by another route shows the mark too: the one that fires it can be over before the other has begun.
     */
    @Test
    public void testARouteStartedByAnotherRouteShowsTheMark() throws Exception
    {
        String inner = aSlowRoute(PREFIX + "inner", 4);

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandRoute(inner));

        String outer = PREFIX + "outer";

        assertTrue(model.newRoute(outer, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the outer route was not made");

        refresh();

        model.getRoute(outer).execRoute(false);

        assertTrue(until(() -> model.getRoute(inner).isExecuting(), 5000),
            "precondition: the route the other fires never started");

        assertTrue(until(() -> markOf(inner), 3000), "a route started by another route has no mark beside it");

        assertTrue(until(() -> isTurning(), 3000), "a route started by another route has its mark and nothing animates it");

        assertTrue(until(() -> !model.getRoute(inner).isExecuting() && !model.getRoute(outer).isExecuting(), 30000),
            "precondition: the routes never ended");

        assertTrue(until(() -> !markOf(inner) && !markOf(outer) && !isTurning(), 3000),
            "the routes ended and a mark is still there");
    }

    /**
     * With the power off, a click on a route's row - not its play button - opens the route's editor and asks nothing
     * (FR-140).  The click is posted rather than waited for, so a modal dialog cannot hold the run; any dialog left
     * open is closed at the end.
     *
     * MUTATION: take the power question out of `RouteListMouseClicked`, and this fails.
     */
    @Test
    public void testWithThePowerOffARowClickOpensTheRoutesEditor() throws Exception
    {
        final String route = aSlowRoute(PREFIX + "edit", 1);

        final java.lang.reflect.Field power = Reflect.field(MarklinControlStation.class, "powerState");

        final boolean was = power.getBoolean(model);

        try
        {
            power.setBoolean(model, false);

            final java.awt.event.MouseEvent[] click = new java.awt.event.MouseEvent[1];

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    JTable table = (JTable) Reflect.get(TrainControlUI.class, ui, "RouteList");

                    for (int row = 0; row < table.getRowCount() && click[0] == null; row++)
                    {
                        for (int column = 0; column < table.getColumnCount(); column++)
                        {
                            Object value = table.getValueAt(row, column);

                            if (!(value instanceof org.traincontrol.base.Route)
                                || !route.equals(((org.traincontrol.base.Route) value).getName())) continue;

                            Rectangle cell = table.getCellRect(row, column, false);

                            // the left of the cell, on the route's name and away from the play button at its right
                            click[0] = new java.awt.event.MouseEvent(table, java.awt.event.MouseEvent.MOUSE_CLICKED,
                                System.currentTimeMillis(), 0, cell.x + 6, cell.y + cell.height / 2, 1, false,
                                java.awt.event.MouseEvent.BUTTON1);

                            break;
                        }
                    }
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            assertNotNull(click[0], "precondition: the route " + route + " is not in the route list");

            final java.lang.reflect.Method clicked =
                Reflect.method(TrainControlUI.class, "RouteListMouseClicked", java.awt.event.MouseEvent.class);

            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    clicked.invoke(ui, click[0]);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            assertTrue(until(() -> routeEditorShowing(), 8000), "with the power off, a click on the route's row did not"
                + " open its editor.  Adam, FR-140: \"when the power is off, clicking on routes in the route tab should open"
                + " the editor rather than ask for execution\"");

            assertFalse(model.getRoute(route).isExecuting(), "a click on the row ran the route with the power off");
        }
        finally
        {
            power.setBoolean(model, was);

            SwingUtilities.invokeAndWait(() ->
            {
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window instanceof javax.swing.JDialog
                        || "RouteEditorWindow".equals(window.getClass().getSimpleName()))
                    {
                        window.dispose();
                    }
                }
            });
        }
    }

    /**
     * With the power off the route list's button is a wrench in the play button's place, and with it on, the green
     * triangle (FR-164).  Read as the renderer paints the cell; the power is turned off and on by the station's report,
     * as a Central Station's GO and STOP arrive.
     *
     * MUTATION: in `CustomTableRenderer.paintComponent`, change `if (routeListPanel.routeListEditsRoutes())` to
     * `if (false)`, and the wrench is never painted.
     */
    @Test
    public void testTheButtonIsAWrenchWithThePowerOffAndATriangleWithItOn() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "wrench", 246);

        try
        {
            BufferedImage on = pictureOf(route);

            assertTrue(glyphInk(on, true) >= 40, "with the power on the route's button is not the green triangle");
            assertEquals(glyphInk(on, false), 0, "with the power on the button has the wrench's gray in it");

            thePowerIs(false);

            BufferedImage off = pictureOf(route);

            assertTrue(glyphInk(off, false) >= 10, "with the power off the route's button is not a wrench.  Adam,"
                + " FR-164: \"when the power is off, replace the current green play icon with a wrench icon to edit\"");
            assertEquals(glyphInk(off, true), 0, "with the power off the green triangle is still painted");

            thePowerIs(true);

            assertTrue(glyphInk(pictureOf(route), true) >= 40, "the triangle did not come back with the power");
        }
        finally
        {
            thePowerIs(true);
        }
    }

    /**
     * The list is asked to repaint when the power changes, so the wrench and the triangle follow it without the pointer
     * having to move (FR-164).  The power moves by the station's report, the path the power button's echo and a
     * Central Station's report take to `updatePowerState`.
     *
     * MUTATION: take the `RouteList.repaint()` out of `TrainControlUI.updatePowerState`, and this fails.
     */
    @Test
    public void testThePowerChangeRepaintsTheRouteList() throws Exception
    {
        aQuickRoute(PREFIX + "repaint", 246);

        final JTable table = routeTable();

        final javax.swing.RepaintManager real = javax.swing.RepaintManager.currentManager(table);

        final java.util.concurrent.atomic.AtomicBoolean asked = new java.util.concurrent.atomic.AtomicBoolean();

        javax.swing.RepaintManager watching = new javax.swing.RepaintManager()
        {
            @Override
            public void addDirtyRegion(javax.swing.JComponent c, int x, int y, int w, int h)
            {
                if (c == table) asked.set(true);

                real.addDirtyRegion(c, x, y, w, h);
            }
        };

        try
        {
            for (boolean on : new boolean[] {false, true})
            {
                Components.settle();

                asked.set(false);

                javax.swing.RepaintManager.setCurrentManager(watching);

                reportThePower(on);

                assertTrue(model.waitForPowerState(on, 5000), "precondition: the power did not go " + (on ? "on" : "off"));

                assertTrue(support.Components.waitFor(asked::get, 5000), "the power went " + (on ? "on" : "off")
                    + " and the route list was not asked to repaint, so its buttons keep the old picture");

                javax.swing.RepaintManager.setCurrentManager(real);
            }
        }
        finally
        {
            javax.swing.RepaintManager.setCurrentManager(real);

            thePowerIs(true);
        }
    }

    /**
     * With the power off, a click on the wrench itself opens the route's editor and runs nothing (FR-164): the whole
     * cell does what a click elsewhere on the row does.
     *
     * MUTATION: in `RouteListPanel.RouteListMouseClicked`, change the power question to
     * `routeListEditsRoutes() && !isOverTheRoutePlayButton(evt)`, and this fails.
     */
    @Test
    public void testWithThePowerOffAClickOnTheWrenchOpensTheEditorAndRunsNothing() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "wrench click", 246, 247);

        support.WireRecorder wire = support.WireRecorder.open();

        try
        {
            thePowerIs(false);

            int mark = wire.mark();

            clickTheRoute(route, true, java.awt.event.MouseEvent.MOUSE_CLICKED, false);

            assertTrue(support.Components.waitFor(() -> routeEditorShowing(), 8000), "with the power off, a click on the"
                + " wrench did not open the route's editor.  Adam, FR-164: \"the overall click behavior of cell can"
                + " remain unchanged\"");

            Components.settle();

            assertEquals(accessoryCommandsSince(wire, mark), 0, "a click on the wrench sent the route's commands: "
                + wire.since(mark));
            assertFalse(model.getRoute(route).isExecuting(), "a click on the wrench ran the route");
            assertFalse(switched(246) || switched(247), "a click on the wrench switched the route's accessories");
        }
        finally
        {
            thePowerIs(true);

            wire.close();

            closeTheEditors();
        }
    }

    /**
     * The right-click menu's Execute Route still runs the route with the power off (FR-164).
     *
     * MUTATION: in `RouteContextMenu`, give the Execute Route item `setEnabled(ui.getModel().getPowerState())`, and
     * this fails.
     */
    @Test
    public void testRightClickExecuteRunsTheRouteWithThePowerOff() throws Exception
    {
        executeFromTheMenu(PREFIX + "menu run off", true);
    }

    /**
     * Chooses Execute Route in a new route's right-click menu, the power as asked, and waits for the route's accessories
     * to switch and their commands to reach the railway.
     */
    private static void executeFromTheMenu(String name, boolean powerOff) throws Exception
    {
        final String route = aQuickRoute(name, 246, 247);

        support.WireRecorder wire = support.WireRecorder.open();

        try
        {
            if (powerOff) thePowerIs(false);

            int mark = wire.mark();

            final javax.swing.AbstractButton execute = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuExecute"));

            assertNotNull(execute, "the route's right-click menu has no Execute Route");

            assertTrue(execute.isEnabled(), "the menu's Execute Route is grayed out");

            support.Mouse.choose((javax.swing.JMenuItem) execute);

            assertTrue(until(() -> switched(246) && switched(247), 10000), "Execute did not switch the route's"
                + " accessories");

            assertTrue(until(() -> accessoryCommandsSince(wire, mark) >= 2, 5000), "Execute switched the accessories"
                + " and no command for them reached the railway: " + wire.since(mark));
        }
        finally
        {
            wire.close();

            theRouteIsOver(route);

            thePowerIs(true);

            closeAnyMenu();
        }
    }

    /**
     * The menu opens with a grayed, bold line naming the route and its id, a divider, and then Execute Route, plain
     * (FR-164).
     *
     * MUTATION: in `RouteContextMenu`, delete the header's `setFont(...)` line, and this fails.
     */
    @Test
    public void testTheMenuOpensWithAGrayHeaderAndExecuteRouteBelowIt() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "menu head", 246);

        try
        {
            java.awt.Component[] items = rightClickTheRoute(route).getComponents();

            String name = route + " (" + org.traincontrol.util.I18n.t("route.ui.id") + ": " + model.getRouteId(route) + ")";

            assertTrue(items.length >= 4 && items[0] instanceof javax.swing.JMenuItem
                && items[2] instanceof javax.swing.JMenuItem, "precondition: the menu does not open with an item,"
                + " a divider and an item");

            javax.swing.JMenuItem header = (javax.swing.JMenuItem) items[0];
            javax.swing.JMenuItem execute = (javax.swing.JMenuItem) items[2];

            assertEquals(header.getText(), name, "the menu's first line does not name the route and its id");
            assertFalse(header.isEnabled(), "the menu's first line, naming the route, can be pressed instead of being"
                + " grayed");

            assertTrue(header.getFont().isBold(), "the menu's first line is not bold");
            assertFalse(execute.getFont().isBold(), "Execute Route is bold like the header");

            assertTrue(items[1] instanceof javax.swing.JPopupMenu.Separator, "there is no divider right below the"
                + " menu's first line.  Adam, FR-164: \"has a divider right below it\"");

            assertEquals(execute.getText(), org.traincontrol.util.I18n.t("route.ui.menuExecute"),
                "under the divider, the menu's next line is not plain Execute Route");
            assertTrue(execute.isEnabled(), "Execute Route is grayed out");

            assertTrue(items[3] instanceof javax.swing.JPopupMenu.Separator, "Execute Route is not followed by the"
                + " divider that opens the rest of the menu");
        }
        finally
        {
            closeAnyMenu();
        }
    }

    /**
     * A row whose route the model has just dropped, as a sync's re-read of a station route does before the list is
     * rebuilt, is still drawn under its own name and id, and the list paints (OB-534).
     *
     * MUTATION: in `CustomTableRenderer.getTableCellRendererComponent`, read the lock, id and armed state from
     * `model.getRoute(name)` again instead of `shown`, and the paint throws.
     */
    @Test
    public void testARouteTheModelHasJustDroppedIsStillDrawn() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "dropped", 247);
        final int id = model.getRouteId(route);

        try
        {
            model.deleteRoute(route);

            String text = drawn(route).getText().trim();

            assertTrue(text.equals(route) || text.equals(id + ". " + route), "the row of a route the model has just"
                + " dropped reads \"" + text + "\", not its name or \"" + id + ". " + route + "\"");
        }
        finally
        {
            refresh();
        }
    }

    /**
     * A route replaced under the list, as Enable Auto Execution's delete-and-re-add does before the list is rebuilt, is
     * drawn as the model now has it, armed in red bold, not as the disabled object it replaced (OB-534).
     *
     * MUTATION: in `CustomTableRenderer.getTableCellRendererComponent`, `shown = live != null ? live : (Route) value`
     * to `shown = (Route) value`, and the row stays plain.
     */
    @Test
    public void testARouteReplacedUnderTheListIsDrawnAsTheModelHasIt() throws Exception
    {
        final String route = aSensorRoute(PREFIX + "replaced", 4792, false, 249);

        try
        {
            MarklinRoute r = model.getRoute(route);

            assertTrue(model.editRoute(route, route, r.getRoute(), r.getS88(), r.getTriggerType(), true,
                r.getConditions()), "precondition: the route was not armed");

            javax.swing.JLabel drawn = drawn(route);

            assertEquals(drawn.getForeground(), Color.RED, "a route armed under the list is not drawn red");
            assertTrue(drawn.getFont().isBold(), "a route armed under the list is not drawn bold");
        }
        finally
        {
            disarm(route);
            refresh();
        }
    }

    /**
     * The right-click menu of a row whose route the model has just dropped opens, naming the route and its id (OB-534);
     * every item on it asks the model again and does nothing for a route that has gone.
     *
     * MUTATION: in `RouteContextMenu.getRouteTooltip`, look the route up by name in the model, and the menu throws.
     */
    @Test
    public void testTheMenuOfARouteTheModelHasJustDroppedStillOpens() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "dropped menu", 247);
        final String header = route + " (" + org.traincontrol.util.I18n.t("route.ui.id") + ": "
            + model.getRouteId(route) + ")";

        try
        {
            model.deleteRoute(route);

            Component first = rightClickTheRoute(route).getComponent(0);

            assertEquals(((javax.swing.JMenuItem) first).getText(), header, "the menu of a route the model has just"
                + " dropped does not name it and its id");
        }
        finally
        {
            closeAnyMenu();
            refresh();
        }
    }

    /** The route's cell as the list draws it, once the whole list has painted. */
    private static javax.swing.JLabel drawn(String route)
    {
        return Components.onTheEventThread(() ->
        {
            JTable table = routeTable();
            BufferedImage image = new BufferedImage(Math.max(1, table.getWidth()), Math.max(1, table.getHeight()),
                BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = image.createGraphics();

            try
            {
                g.setClip(0, 0, image.getWidth(), image.getHeight());
                table.paint(g);
            }
            finally
            {
                g.dispose();
            }

            Rectangle cell = cellOf(route);

            assertNotNull(cell, "precondition: the list does not hold " + route);

            int row = table.rowAtPoint(cell.getLocation());
            int column = table.columnAtPoint(cell.getLocation());

            return (javax.swing.JLabel) table.getCellRenderer(row, column).getTableCellRendererComponent(table,
                table.getValueAt(row, column), false, false, row, column);
        });
    }

    /** The station reporting the power on or off, as a Central Station's GO or STOP does (a simulation sends no echo). */
    private static void reportThePower(boolean on)
    {
        org.traincontrol.marklin.udp.CS2Message sent = new org.traincontrol.marklin.udp.CS2Message(
            org.traincontrol.marklin.udp.CS2Message.CMD_SYSTEM, new byte[]
            {
                0, 0, 0, 0, (byte) (on ? org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_GO
                    : org.traincontrol.marklin.udp.CS2Message.CMD_SYSSUB_STOP)
            });

        model.receiveMessage(new org.traincontrol.marklin.udp.CS2Message(sent.getCommand(), sent.getHash(), true,
            sent.getData()));
    }

    /** Puts the track power on or off by the station's report, and waits for the window to hear. */
    private static void thePowerIs(boolean on) throws Exception
    {
        if (model.getPowerState() == on) return;

        reportThePower(on);

        assertTrue(model.waitForPowerState(on, 5000), "precondition: the power did not go " + (on ? "on" : "off"));

        Components.settle();
    }

    /** How many pixels of a route button's glyph are the triangle's green (or, if not, the wrench's gray). */
    private static int glyphInk(BufferedImage picture, boolean green)
    {
        Rectangle glyph = TrainControlUI.routePlayGlyphBox(
            TrainControlUI.routePlayButtonBox(new Rectangle(0, 0, CELL_W, CELL_H)));

        int ink = 0;

        for (int x = glyph.x; x < glyph.x + glyph.width; x++)
        {
            for (int y = glyph.y; y < glyph.y + glyph.height; y++)
            {
                int rgb = picture.getRGB(x, y);

                int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;

                boolean hit = green ? g > 110 && r < 90 && b < 90
                    : r < 170 && Math.abs(r - g) < 12 && Math.abs(r - b) < 12;

                if (hit) ink++;
            }
        }

        return ink;
    }

    // The route list as the user drives it (FR-136): real clicks on the table, its right-click menu, Find Route and
    // Bulk Enable, each answered through the real dialogs.

    /**
     * A click on a route's play button runs it at once, with no question: its accessories switch and their commands
     * go to the railway (FR-043, MT-217).
     */
    @Test
    public void testThePlayButtonRunsTheRouteWithoutAsking() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "play", 246, 247);

        support.WireRecorder wire = support.WireRecorder.open();

        try (support.Answering answering = support.Answering.start(message -> support.Answering.pressAt(1)))
        {
            int mark = wire.mark();

            clickTheRoute(route, true, java.awt.event.MouseEvent.MOUSE_CLICKED, false);

            assertTrue(until(() -> switched(246) && switched(247), 10000), "the play button did not switch the"
                + " route's accessories");

            assertTrue(until(() -> accessoryCommandsSince(wire, mark) >= 2, 5000), "the route's accessories switched"
                + " and no command for them reached the railway: " + wire.since(mark));

            assertEquals(answering.asked(), new ArrayList<String>(), "the play button asked before running the route"
                + " (MT-217: it runs without confirming)");
        }
        finally
        {
            wire.close();

            theRouteIsOver(route);
        }
    }

    /**
     * A click elsewhere on a route's row asks first, naming the route and its id; Yes runs it (FR-043).
     */
    @Test
    public void testARowClickAsksAndYesRunsTheRoute() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "row yes", 246, 247);

        support.WireRecorder wire = support.WireRecorder.open();

        try (support.Answering answering = support.Answering.start(
            message -> support.Answering.press(org.traincontrol.util.I18n.t("ui.yes"))))
        {
            int mark = wire.mark();

            clickTheRoute(route, false, java.awt.event.MouseEvent.MOUSE_CLICKED, false);

            assertTrue(answering.awaitAsked(1, 10000), "a click on the route's row asked nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f("route.ui.confirmExecuteRouteWithId",
                route, model.getRouteId(route)), "the question does not name the route and its id");

            assertTrue(until(() -> switched(246) && switched(247), 10000), "Yes did not switch the route's accessories");

            assertTrue(until(() -> accessoryCommandsSince(wire, mark) >= 2, 5000), "Yes switched the accessories and"
                + " no command for them reached the railway: " + wire.since(mark));
        }
        finally
        {
            wire.close();

            theRouteIsOver(route);
        }
    }

    /**
     * The same question answered No runs nothing: no accessory switches and nothing goes to the railway.
     */
    @Test
    public void testARowClickAnsweredNoSendsNothing() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "row no", 246, 247);

        support.WireRecorder wire = support.WireRecorder.open();

        try (support.Answering answering = support.Answering.start(
            message -> support.Answering.press(org.traincontrol.util.I18n.t("ui.no"))))
        {
            int mark = wire.mark();

            clickTheRoute(route, false, java.awt.event.MouseEvent.MOUSE_CLICKED, false);

            assertTrue(answering.awaitAsked(1, 10000), "a click on the route's row asked nothing");

            Components.settle();

            assertFalse(model.getRoute(route).isExecuting(), "No ran the route");

            assertFalse(switched(246) || switched(247), "No switched the route's accessories");

            assertEquals(accessoryCommandsSince(wire, mark), 0, "No sent the route's commands: " + wire.since(mark));
        }
        finally
        {
            wire.close();
        }
    }

    /**
     * Find Route, given part of a route's name that only it has, brings the route list forward and highlights that
     * route's cell (FR-044, MT-218).
     */
    @Test
    public void testFindRouteShowsTheRoute() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "findable zebra", 246);
        final String other = aQuickRoute(PREFIX + "plain", 247);

        // Another tab in front, as when the user is driving
        final JTable table = routeTable();

        SwingUtilities.invokeAndWait(() ->
        {
            javax.swing.JTabbedPane tabs = (javax.swing.JTabbedPane) SwingUtilities.getAncestorOfClass(
                javax.swing.JTabbedPane.class, table);

            tabs.setSelectedIndex(0);
        });

        assertFalse(table.isShowing(), "precondition: the route list is in front already");

        final javax.swing.AbstractButton find = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("route.ui.menuFindRoute"));

        assertNotNull(find, "the window has no Find Route");

        try (support.Answering answering = support.Answering.start(message -> support.Answering.type("ZEBRA")))
        {
            SwingUtilities.invokeLater(find::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Find Route asked nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.t("route.ui.promptFindRoute"), "asked: "
                + answering.asked());

            assertTrue(until(table::isShowing, 5000), "Find Route did not bring the route list forward");

            Components.settle();
        }

        assertTrue(until(() -> !backgroundOf(route).equals(backgroundOf(other)), 5000), "Find Route did not highlight"
            + " the route it found");

        // Until the next click in the table, which clears it
        clickTheRoute(other, false, java.awt.event.MouseEvent.MOUSE_PRESSED, false);
    }

    /**
     * Find Route scrolls the route it found into view when the list is scrolled away from it, and the pointer arriving
     * on the highlight dismisses it (FR-044, MT-218).
     *
     * MUTATION: drop `scrollRectToVisible` from `RouteListPanel.showRouteInTheList`, or `foundRoute = null` from
     * `RouteListPanel.clearFoundRoute`, and this fails.
     */
    @Test
    public void testFindRouteScrollsToTheRouteAndThePointerDismissesIt() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "findable quokka", 246);
        final JTable table = routeTable();

        // Scrolled to the far end from the route, then another tab in front
        Components.select(table);
        Components.settle();
        final Rectangle before = cellOf(route);
        final boolean routeIsLow = before.y > table.getHeight() / 2;
        SwingUtilities.invokeAndWait(() -> table.scrollRectToVisible(routeIsLow ? new Rectangle(0, 0, 1, 1)
            : new Rectangle(0, table.getHeight() - 1, 1, 1)));
        Components.settle();

        assertFalse(Components.onTheEventThread(() -> table.getVisibleRect().intersects(before)), "precondition: the"
            + " route list shows every route at once, so there is nothing to scroll to");

        SwingUtilities.invokeAndWait(() -> ((javax.swing.JTabbedPane) SwingUtilities.getAncestorOfClass(
            javax.swing.JTabbedPane.class, table)).setSelectedIndex(0));

        final javax.swing.AbstractButton find = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("route.ui.menuFindRoute"));

        try (support.Answering answering = support.Answering.start(message -> support.Answering.type("QUOKKA")))
        {
            SwingUtilities.invokeLater(find::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Find Route asked nothing");
            assertTrue(until(table::isShowing, 5000), "Find Route did not bring the route list forward");

            Components.settle();
        }

        assertTrue(until(() -> Components.onTheEventThread(() ->
        {
            Rectangle cell = cellOf(route);

            return cell != null && table.getVisibleRect().contains(cell);
        }), 5000), "Find Route left the route it found scrolled out of view");

        final Color found = backgroundOf(route);

        // The pointer arrives on the highlighted cell
        SwingUtilities.invokeAndWait(() ->
        {
            Rectangle cell = cellOf(route);

            table.dispatchEvent(new java.awt.event.MouseEvent(table, java.awt.event.MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, cell.x + 6, (int) cell.getCenterY(), 0, false));
        });

        assertTrue(until(() -> !backgroundOf(route).equals(found), 5000), "the pointer arrived on the route Find Route"
            + " highlighted and the highlight stayed");
    }

    /**
     * Resetting the spinners puts every running route's play button back and forgets when each was marked: a database
     * sync, an import and a completed route edit reset them (FR-043).
     *
     * MUTATION: drop `routesExecuting.clear()` or `startedRunningAt.clear()` from `RouteListPanel.resetRouteSpinners`,
     * and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testResettingTheSpinnersPutsEveryPlayButtonBack() throws Exception
    {
        final String first = aQuickRoute(PREFIX + "spun one", 246);
        final String second = aQuickRoute(PREFIX + "spun two", 247);

        final Color atRest = backgroundOf(first);
        final Color secondAtRest = backgroundOf(second);

        final java.util.Set<String> running = (java.util.Set<String>) Reflect.get(TrainControlUI.class, ui,
            "routesExecuting");
        final java.util.Map<String, Long> since = (java.util.Map<String, Long>) Reflect.get(TrainControlUI.class, ui,
            "startedRunningAt");

        try
        {
            // Marked as the play button marks them, and held: neither route really runs
            for (String name : new String[] {first, second})
            {
                running.add(name);
                since.put(name, System.currentTimeMillis());
            }

            refresh();

            assertNotEquals(backgroundOf(first), atRest, "precondition: a running route's cell is not gray");

            SwingUtilities.invokeAndWait(ui.routeListPanel()::resetRouteSpinners);

            refresh();

            assertEquals(backgroundOf(first), atRest, "a reset left the first route's play button gray");
            assertEquals(backgroundOf(second), secondAtRest, "a reset left the second route's play button gray");
            assertTrue(since.isEmpty(), "a reset kept when routes were marked: " + since);
        }
        finally
        {
            running.remove(first);
            running.remove(second);
            since.remove(first);
            since.remove(second);
        }
    }

    /**
     * Find Route, given a name no route has, says so, naming what was typed.
     */
    @Test
    public void testFindRouteSaysWhenNoRouteHasTheName() throws Exception
    {
        final String missing = PREFIX + "no such route " + System.nanoTime();

        final javax.swing.AbstractButton find = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("route.ui.menuFindRoute"));

        try (support.Answering answering = support.Answering.start(message ->
            message.equals(org.traincontrol.util.I18n.t("route.ui.promptFindRoute"))
                ? support.Answering.type(missing) : support.Answering.press(org.traincontrol.util.I18n.t("ui.ok"))))
        {
            SwingUtilities.invokeLater(find::doClick);

            assertTrue(answering.awaitAsked(2, 10000), "Find Route said nothing about a route that is not there: "
                + answering.asked());

            assertEquals(answering.asked().get(1), org.traincontrol.util.I18n.f("route.ui.errorNoSuchRoute", missing), "asked: "
                + answering.asked());
        }
    }

    /**
     * Bulk Enable, given part of a name, arms exactly the routes with a sensor whose names contain it.
     */
    @Test
    public void testBulkEnableArmsOnlyTheMatchingRoutes() throws Exception
    {
        final String match = PREFIX + "bulk kiwi";
        final String unmatched = PREFIX + "bulk other";

        for (String name : new String[] {match, unmatched})
        {
            List<RouteCommand> commands = new ArrayList<>();

            commands.add(RouteCommand.RouteCommandAccessory(248, Accessory.accessoryDecoderType.MM2, true));

            if (model.getRoute(name) != null) model.deleteRoute(name);

            assertTrue(model.newRoute(name, commands, 77, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: the route " + name + " was not made");
        }

        refresh();

        assertFalse(model.getRoute(match).isEnabled() || model.getRoute(unmatched).isEnabled(),
            "precondition: a route is armed before Bulk Enable");

        final javax.swing.AbstractButton bulk = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("ui.main.bulkEnable"));

        assertNotNull(bulk, "the route list has no Bulk Enable");

        try (support.Answering answering = support.Answering.start(message -> support.Answering.type("kiwi")))
        {
            SwingUtilities.invokeLater(bulk::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Bulk Enable asked for nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f(
                "route.ui.promptEnterSearchStringWithS88State", org.traincontrol.util.I18n.t("ui.stateEnabled")));

            assertTrue(until(() -> armed(match, true), 30000), "Bulk Enable did not arm the route"
                + " whose name matches");

            Components.settle();

            assertTrue(until(() -> model.getRoute(unmatched) != null, 10000), "the unmatched route is gone");

            assertFalse(model.getRoute(unmatched).isEnabled(), "Bulk Enable armed a route whose name does not match");
        }
    }

    /**
     * Find Route, given part of a name several routes have, asks which, and shows the one picked (MT-218).
     */
    @Test
    public void testFindRouteAsksWhichWhenSeveralMatch() throws Exception
    {
        final String first = aQuickRoute(PREFIX + "twin mango one", 246);
        final String second = aQuickRoute(PREFIX + "twin mango two", 247);

        final JTable table = routeTable();

        final javax.swing.AbstractButton find = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("route.ui.menuFindRoute"));

        List<String> asked;

        try (support.Answering answering = support.Answering.start(message ->
            message.equals(org.traincontrol.util.I18n.t("route.ui.promptFindRoute"))
                ? support.Answering.type("mango") : support.Answering.type(second)))
        {
            SwingUtilities.invokeLater(find::doClick);

            assertTrue(answering.awaitAsked(2, 10000), "Find Route did not ask which of two matching routes: "
                + answering.asked());

            assertEquals(answering.asked().get(1), org.traincontrol.util.I18n.t("route.ui.promptWhichRoute"), "asked: "
                + answering.asked());

            assertTrue(until(table::isShowing, 5000), "Find Route did not bring the route list forward");

            asked = answering.asked();
        }

        assertTrue(until(() -> !backgroundOf(second).equals(backgroundOf(first)), 5000), "Find Route did not highlight"
            + " the route picked; asked " + asked);

        clickTheRoute(first, false, java.awt.event.MouseEvent.MOUSE_PRESSED, false);
    }

    /**
     * Bulk Disable, given part of a name, disarms exactly the armed routes whose names contain it.
     */
    @Test
    public void testBulkDisableDisarmsOnlyTheMatchingRoutes() throws Exception
    {
        final String match = PREFIX + "armed lime";
        final String unmatched = PREFIX + "armed other";

        for (String name : new String[] {match, unmatched})
        {
            List<RouteCommand> commands = new ArrayList<>();

            commands.add(RouteCommand.RouteCommandAccessory(248, Accessory.accessoryDecoderType.MM2, true));

            if (model.getRoute(name) != null) model.deleteRoute(name);

            assertTrue(model.newRoute(name, commands, 78, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null),
                "precondition: the route " + name + " was not made");
        }

        refresh();

        assertTrue(model.getRoute(match).isEnabled() && model.getRoute(unmatched).isEnabled(),
            "precondition: a route is not armed before Bulk Disable");

        final javax.swing.AbstractButton bulk = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("ui.main.bulkDisable"));

        assertNotNull(bulk, "the route list has no Bulk Disable");

        try (support.Answering answering = support.Answering.start(message -> support.Answering.type("lime")))
        {
            SwingUtilities.invokeLater(bulk::doClick);

            assertTrue(answering.awaitAsked(1, 10000), "Bulk Disable asked for nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f(
                "route.ui.promptEnterSearchStringWithS88State", org.traincontrol.util.I18n.t("ui.stateDisabled")));

            assertTrue(until(() -> armed(match, false), 30000), "Bulk Disable did not disarm the route"
                + " whose name matches");

            Components.settle();

            assertTrue(until(() -> model.getRoute(unmatched) != null, 10000), "the unmatched route is gone");

            assertTrue(model.getRoute(unmatched).isEnabled(), "Bulk Disable disarmed a route whose name does not match");
        }
    }

    /**
     * The right-click menu's Edit Route opens the route's editor, titled with its name and id; a second Edit while it
     * is open says only one route can be edited at a time, and opens no second editor.
     */
    @Test
    public void testEditRouteOpensOneEditorAtATime() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "edit me", 246);

        final String title = org.traincontrol.util.I18n.f("route.ui.dialogEditRouteWithId", route,
            model.getRouteId(route));

        try
        {
            javax.swing.JPopupMenu menu = rightClickTheRoute(route);

            final javax.swing.AbstractButton edit = support.Components.withText(menu,
                org.traincontrol.util.I18n.t("route.ui.menuEditRoute"));

            assertNotNull(edit, "the route's right-click menu has no Edit Route");

            SwingUtilities.invokeLater(edit::doClick);

            assertTrue(until(() -> routeEditorsTitled(title) == 1, 10000), "Edit Route opened no editor titled \""
                + title + "\"");

            closeAnyMenu();

            try (support.Answering answering = support.Answering.start(message -> null))
            {
                final javax.swing.AbstractButton again = support.Components.withText(rightClickTheRoute(route),
                    org.traincontrol.util.I18n.t("route.ui.menuEditRoute"));

                support.Mouse.choose((javax.swing.JMenuItem) again);

                assertTrue(answering.awaitAsked(1, 10000), "a second Edit Route said nothing");

                assertEquals(answering.asked().get(0),
                    org.traincontrol.util.I18n.t("route.ui.errorOnlyOneRouteEditorAllowed"));

                Components.settle();
            }

            assertEquals(routeEditorsTitled(title), 1, "a second Edit Route opened a second editor");
        }
        finally
        {
            closeAnyMenu();

            SwingUtilities.invokeAndWait(() ->
            {
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if ("RouteEditorWindow".equals(window.getClass().getSimpleName())) window.dispose();
                }
            });
        }
    }

    /**
     * Add Route opens the route editor on a new route, titled as new and offered the first free name; while it is open,
     * Add Route, Routes > New Route..., Edit Route and a row click with the power off each say only one route can be
     * edited at a time and open no second editor.
     *
     * MUTATION: drop the one-at-a-time check or the `proposeName` from `RouteListPanel.openEditor`, or pass the name
     * (not null) to the editor for a new route (Save would then edit a route that does not exist), and this fails.
     */
    @Test
    public void testEveryRouteEditorDoorOpensOneEditorAtATime() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "one door", 246);
        final String adding = org.traincontrol.util.I18n.t("route.ui.dialogAddNewRoute");
        final String proposed = org.traincontrol.util.I18n.t("route.ui.route") + " %s";

        int free = 1;

        while (model.getRoute(String.format(proposed, free)) != null) free++;

        final javax.swing.AbstractButton add = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("ui.main.addRoute"));

        assertNotNull(add, "precondition: the Routes tab has no Add Route button");

        try
        {
            SwingUtilities.invokeLater(add::doClick);

            assertTrue(until(() -> routeEditorsTitled(adding) == 1, 10000), "Add Route opened no editor titled \""
                + adding + "\"");

            org.traincontrol.gui.RouteEditorWindow opened = (org.traincontrol.gui.RouteEditorWindow)
                support.RouteListDoors.editorsShowing().get(0);

            assertEquals(support.Components.onTheEventThread(() -> ((javax.swing.JTextField) editorField(opened,
                "nameField")).getText()), String.format(proposed, free), "Add Route offered another name");

            assertEquals(editorField(opened, "originalName"), "", "Add Route's editor is on a route that exists");

            for (String door : new String[] {"Add Route", "New Route...", "Edit Route", "a click with the power off"})
            {
                try (support.Answering answering = support.Answering.start(message -> null))
                {
                    if (door.equals("Add Route")) SwingUtilities.invokeLater(add::doClick);
                    else if (door.equals("New Route...")) SwingUtilities.invokeLater(ui::newRoute);
                    else if (door.equals("Edit Route"))
                    {
                        support.Mouse.choose((javax.swing.JMenuItem) support.Components.withText(rightClickTheRoute(
                            route), org.traincontrol.util.I18n.t("route.ui.menuEditRoute")));
                    }
                    else
                    {
                        thePowerIs(false);

                        clickTheRoute(route, false, java.awt.event.MouseEvent.MOUSE_CLICKED, false);
                    }

                    assertTrue(answering.awaitAsked(1, 10000), door + " with an editor open said nothing");

                    assertEquals(answering.asked().get(0),
                        org.traincontrol.util.I18n.t("route.ui.errorOnlyOneRouteEditorAllowed"), door + " said");

                    Components.settle();
                }

                assertEquals(support.RouteListDoors.editorsShowing().size(), 1, door + " opened a second editor");
                assertTrue(opened.isShowing(), door + " closed the open editor");
            }
        }
        finally
        {
            thePowerIs(true);

            closeTheEditors();
        }
    }

    /**
     * Add Route offers the first free "Route n": with "Route 1" taken it offers "Route 2".
     *
     * MUTATION: drop the `while` that skips taken names in `RouteListPanel.addRoute`, and this fails.
     */
    @Test
    public void testAddRouteOffersTheFirstFreeName() throws Exception
    {
        final String proposed = org.traincontrol.util.I18n.t("route.ui.route") + " %s";

        int free = 1;

        while (model.getRoute(String.format(proposed, free)) != null) free++;

        final String taken = aQuickRoute(String.format(proposed, free), 246);

        final javax.swing.AbstractButton add = support.Components.withText(ui,
            org.traincontrol.util.I18n.t("ui.main.addRoute"));

        assertNotNull(add, "precondition: the Routes tab has no Add Route button");

        try
        {
            SwingUtilities.invokeLater(add::doClick);

            assertTrue(until(() -> !support.RouteListDoors.editorsShowing().isEmpty(), 10000), "Add Route opened no editor");

            org.traincontrol.gui.RouteEditorWindow opened = (org.traincontrol.gui.RouteEditorWindow)
                support.RouteListDoors.editorsShowing().get(0);

            final int next = free + 1;

            assertEquals(support.Components.onTheEventThread(() -> ((javax.swing.JTextField) editorField(opened,
                "nameField")).getText()), String.format(proposed, next), "Add Route offered a taken name");
        }
        finally
        {
            closeTheEditors();

            model.deleteRoute(taken);
        }
    }

    /**
     * The right-click menu's Change Route ID, answered with an id no route has, gives the route that id.
     *
     * MUTATION: in `RouteListPanel.changeRouteId`, `if (newId != currentRoute.getId())` to `if (false)`.
     */
    @Test
    public void testChangeRouteIdGivesTheRouteTheTypedId() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "renumbered", 246);

        final int free = aFreeRouteId();

        try (support.Answering answering = support.Answering.start(
            message -> support.Answering.type(Integer.toString(free))))
        {
            final javax.swing.AbstractButton change = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuChangeRouteId"));

            assertNotNull(change, "the route's right-click menu has no Change Route ID");

            support.Mouse.choose((javax.swing.JMenuItem) change);

            assertTrue(answering.awaitAsked(1, 10000), "Change Route ID asked nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.t("route.ui.promptEnterNewRouteId"));

            assertTrue(until(() -> model.getRouteId(route) == free, 10000), "the route's id is "
                + model.getRouteId(route) + " after " + free + " was typed");

            Components.settle();

            assertEquals(answering.asked().size(), 1, "Change Route ID to a free id said more: " + answering.asked());
        }
        finally
        {
            closeAnyMenu();
        }
    }

    /**
     * Change Route ID, answered with the id another route has, says so and leaves the route its own id.
     *
     * MUTATION: in `RouteListPanel.changeRouteId`, `if (!this.ui.getModel().changeRouteId(routeName, newId))` to
     * `if (!this.ui.getModel().changeRouteId(routeName, newId) && false)`.
     */
    @Test
    public void testChangeRouteIdToATakenIdSaysSoAndKeepsTheId() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "keeps its id", 246);
        final String other = aQuickRoute(PREFIX + "holds the id", 247);

        final int was = model.getRouteId(route);
        final int taken = model.getRouteId(other);

        try (support.Answering answering = support.Answering.start(
            message -> support.Answering.type(Integer.toString(taken))))
        {
            final javax.swing.AbstractButton change = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuChangeRouteId"));

            assertNotNull(change, "the route's right-click menu has no Change Route ID");

            support.Mouse.choose((javax.swing.JMenuItem) change);

            assertTrue(answering.awaitAsked(2, 10000), "Change Route ID to a taken id did not say so: "
                + answering.asked());

            assertEquals(answering.asked().get(1), org.traincontrol.util.I18n.t("route.ui.errorDuplicateRouteId"));
        }
        finally
        {
            closeAnyMenu();
        }

        assertEquals(model.getRouteId(route), was, "the route lost its id to a refused change");
        assertEquals(model.getRouteId(other), taken, "the other route lost its id");
    }

    /**
     * Change Route ID, answered with text that is no number, says the id must be a positive integer and leaves the
     * route its own id.
     *
     * MUTATION: in `RouteListPanel.changeRouteId`, `route.ui.errorIdMustBePositiveInteger` to
     * `route.ui.errorDuplicateRouteId`.
     */
    @Test
    public void testChangeRouteIdToTextSaysItMustBeANumberAndKeepsTheId() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "keeps its id for text", 250);

        final int was = model.getRouteId(route);

        try (support.Answering answering = support.Answering.start(message -> support.Answering.type("abc")))
        {
            SwingUtilities.invokeLater(() -> Narrowed.changeRouteId(ui.routeListPanel(), route));

            assertTrue(answering.awaitAsked(2, 10000), "Change Route ID to text did not say so: " + answering.asked());

            assertEquals(answering.asked().get(1), org.traincontrol.util.I18n.t("route.ui.errorIdMustBePositiveInteger"));
        }

        assertEquals(model.getRouteId(route), was, "the route lost its id to a non-numeric answer");
    }

    /**
     * Delete Route, answered Yes, removes the route and the commands of other routes that ran it, after a question
     * that says how many routes run it.
     *
     * MUTATION: in `RouteListPanel.deleteRoute`, `this.ui.getModel().deleteRouteAndItsCalls(route.getName())` to
     * `this.ui.getModel().deleteRoute(route.getName())`.
     */
    @Test
    public void testDeleteRouteAnsweredYesRemovesItAndTheCommandsThatRunIt() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "deleted", 246);
        final String caller = aCallingRoute(PREFIX + "runs the deleted", route);

        try (support.Answering answering = support.Answering.start(
            message -> support.Answering.press(org.traincontrol.util.I18n.t("ui.yes"))))
        {
            final javax.swing.AbstractButton delete = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuDeleteRoute"));

            assertNotNull(delete, "the route's right-click menu has no Delete Route");

            support.Mouse.choose((javax.swing.JMenuItem) delete);

            assertTrue(answering.awaitAsked(1, 10000), "Delete Route asked nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f("route.ui.confirmDeleteRouteWithCallers",
                route, 1), "the question does not say that one route runs it");

            assertTrue(until(() -> model.getRoute(route) == null, 10000), "Delete Route answered Yes left the route");

            assertTrue(until(() -> cellOf(route) == null, 10000), "the deleted route is still in the list");
        }
        finally
        {
            closeAnyMenu();
        }

        assertNotNull(model.getRoute(caller), "the route that ran it was deleted too");

        for (RouteCommand command : model.getRoute(caller).getRoute())
        {
            assertFalse(command.isRoute() && route.equals(command.getName()), "the route that ran the deleted route"
                + " still runs it: " + model.getRoute(caller).toCSV());
        }
    }

    /**
     * Delete Route, answered No, removes nothing.
     *
     * MUTATION: in `RouteListPanel.deleteRoute`, `if (dialogResult == JOptionPane.YES_OPTION)` to `if (true)`.
     */
    @Test
    public void testDeleteRouteAnsweredNoKeepsIt() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "not deleted", 246);
        final String caller = aCallingRoute(PREFIX + "runs the kept", route);

        try (support.Answering answering = support.Answering.start(
            message -> support.Answering.press(org.traincontrol.util.I18n.t("ui.no"))))
        {
            final javax.swing.AbstractButton delete = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuDeleteRoute"));

            assertNotNull(delete, "the route's right-click menu has no Delete Route");

            support.Mouse.choose((javax.swing.JMenuItem) delete);

            assertTrue(answering.awaitAsked(1, 10000), "Delete Route asked nothing");

            Components.settle();
        }
        finally
        {
            closeAnyMenu();
        }

        assertNotNull(model.getRoute(route), "Delete Route answered No removed the route");

        assertEquals(model.routesCalling(route), java.util.Arrays.asList(caller), "Delete Route answered No took the"
            + " route out of the route that runs it");
    }

    /**
     * Enable Auto Execution from the right-click menu arms the route, and the station reporting its sensor clear then
     * made then fires it: its accessories switch.
     *
     * MUTATION: in `RouteListPanel.enableOrDisableRoute`, `writeRouteEnabledState(r, enable);` to
     * `writeRouteEnabledState(r, false);`.
     */
    @Test
    public void testEnableAutoExecutionLetsTheSensorFireTheRoute() throws Exception
    {
        final int sensor = 4790;

        final String route = aSensorRoute(PREFIX + "armed by hand", sensor, false, 248);

        try
        {
            final javax.swing.AbstractButton enable = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuEnableAutoExecution"));

            assertNotNull(enable, "the right-click menu of a route with a sensor has no Enable Auto Execution");

            support.Mouse.choose((javax.swing.JMenuItem) enable);

            assertTrue(until(() -> model.getRoute(route) != null && model.getRoute(route).isEnabled(), 10000),
                "Enable Auto Execution did not arm the route");

            // Its monitor on the sensor before the station reports it, or the report comes too soon to be heard
            assertTrue(until(() -> support.RouteMonitor.watching(model.getRoute(route)), 10000),
                "Enable Auto Execution armed the route and nothing is watching its sensor");

            pulse(sensor);

            assertTrue(until(() -> switched(248), 10000), "the station reported the armed route's sensor clear then"
                + " made, and the route did not run");
        }
        finally
        {
            closeAnyMenu();

            disarm(route);
        }
    }

    /**
     * Disable Auto Execution from the right-click menu disarms the route: the station reporting its sensor clear then
     * made runs nothing.
     *
     * MUTATION: in `RouteListPanel.enableOrDisableRoute`, `writeRouteEnabledState(r, enable);` to
     * `writeRouteEnabledState(r, true);`.
     */
    @Test
    public void testDisableAutoExecutionStopsTheSensorFiringTheRoute() throws Exception
    {
        final int sensor = 4791;

        final String route = aSensorRoute(PREFIX + "disarmed by hand", sensor, true, 249);

        try
        {
            assertTrue(until(() -> support.RouteMonitor.watching(model.getRoute(route)), 10000),
                "precondition: the armed route is not watching its sensor");

            final javax.swing.AbstractButton disable = support.Components.withText(rightClickTheRoute(route),
                org.traincontrol.util.I18n.t("route.ui.menuDisableAutoExecution"));

            assertNotNull(disable, "the right-click menu of an armed route has no Disable Auto Execution");

            support.Mouse.choose((javax.swing.JMenuItem) disable);

            assertTrue(until(() -> model.getRoute(route) != null && !model.getRoute(route).isEnabled(), 10000),
                "Disable Auto Execution did not disarm the route");

            pulse(sensor);

            assertFalse(until(() -> switched(249), org.traincontrol.base.Locomotive.FEEDBACK_DURATION_THRESHOLD * 5L),
                "the station reported the disarmed route's sensor clear then made, and the route ran");
        }
        finally
        {
            closeAnyMenu();

            disarm(route);
        }
    }

    /**
     * Enable Auto Execution on a route with no sensor is refused, saying a sensor is required, and the route stays
     * disabled.
     *
     * MUTATION: in `RouteListPanel.enableOrDisableRoute`, `if (!enable || r.hasS88())` to `if (true)`.
     */
    @Test
    public void testEnableAutoExecutionWithoutASensorIsRefused() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "no sensor to arm", 251);

        try (support.Answering answering = support.Answering.start(message -> support.Answering.pressAt(0)))
        {
            Narrowed.enableOrDisableRoute(ui.routeListPanel(), route, true);

            assertTrue(answering.awaitAsked(1, 10000), "Enable Auto Execution on a route with no sensor said nothing");

            assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f("route.ui.errorS88RequiredForAutoFire",
                route));
        }

        assertFalse(model.getRoute(route).isEnabled(), "a route with no sensor was armed");
    }

    /** An id no route has, among the ids this program hands out itself. */
    private static int aFreeRouteId()
    {
        int highest = 1000;

        for (String name : model.getRouteList()) highest = Math.max(highest, model.getRouteId(name));

        return highest + 1;
    }

    /** A route whose only command runs another route. */
    private static String aCallingRoute(String name, String called) throws Exception
    {
        if (model.getRoute(name) != null) model.deleteRoute(name);

        List<RouteCommand> list = new ArrayList<>();

        list.add(RouteCommand.RouteCommandRoute(called));

        assertTrue(model.newRoute(name, list, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route " + name + " was not made");

        assertEquals(model.routesCalling(called), java.util.Arrays.asList(name), "precondition: the route does not run "
            + called);

        refresh();

        return name;
    }

    /** A route switching one accessory on, triggered by a sensor the station has reported clear, armed or not. */
    private static String aSensorRoute(String name, int sensor, boolean armed, int address) throws Exception
    {
        model.receiveMessage(support.Packets.s88(sensor, false));

        assertTrue(until(() -> model.isFeedbackSet(Integer.toString(sensor))
            && !model.getFeedbackState(Integer.toString(sensor)), 5000), "precondition: the sensor is not known, or not"
            + " clear");

        if (model.getRoute(name) != null) model.deleteRoute(name);

        model.setAccessoryState(address, Accessory.accessoryDecoderType.MM2, false);

        List<RouteCommand> list = new ArrayList<>();

        list.add(RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(name, list, sensor, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, armed, null),
            "precondition: the route " + name + " was not made");

        assertEquals(model.getRoute(name).isEnabled(), armed, "precondition: the route is not as armed as asked");

        assertFalse(switched(address), "precondition: the accessory is switched before the route runs");

        refresh();

        return name;
    }

    /** The station reports the sensor clear, then made, each held long enough to count. */
    private static void pulse(int sensor) throws InterruptedException
    {
        for (boolean made : new boolean[] {false, true})
        {
            Thread.sleep(org.traincontrol.base.Locomotive.FEEDBACK_DURATION_THRESHOLD * 2L);

            model.receiveMessage(support.Packets.s88(sensor, made));
        }
    }

    /** Leaves no route watching a sensor for the rest of the class. */
    private static void disarm(String route)
    {
        org.traincontrol.base.Route r = model.getRoute(route);

        if (r != null) model.deleteRoute(route);
    }

    /** The button the first question asked starts on. */
    private static String startsOn(support.Answering answering)
    {
        return answering.questions().get(0).startsOn;
    }

    /**
     * A route renamed elsewhere while its editor is open: Save asks, naming both names and starting on No, and Yes
     * saves onto the route under its new name, keeping its id.
     *
     * MUTATION: in `RouteEditorWindow.nameToSaveAs`, `return typed != null && typed.equals(originalName) ? nowCalled : typed;`
     * to `return typed;`; or the rename's `confirmedMove(..., 1)` to `confirmedMove(..., 0)`.
     */
    @Test
    public void testSavingARouteRenamedElsewhereAsksAndYesKeepsItsNewName() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "editor renamed", 246);
        final String renamed = PREFIX + "editor renamed elsewhere";
        final int id = model.getRouteId(route);

        try
        {
            java.awt.Window editor = openTheEditor(route);

            renameElsewhere(route, renamed);

            try (support.Answering answering = answeringPressing("ui.yes"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the rename");

                assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f("route.ui.confirmRouteRenamed", route,
                    renamed));

                assertEquals(startsOn(answering), org.traincontrol.util.I18n.t("ui.no"),
                    "the rename question does not start on No");

                assertTrue(until(() -> !editor.isShowing(), 10000), "Save answered Yes left the editor open");
            }

            assertNotNull(model.getRoute(renamed), "the save took the route's new name away: " + model.getRouteList());
            assertNull(model.getRoute(route), "the save renamed the route back to what it was called when the editor"
                + " opened");
            assertEquals(model.getRouteId(renamed), id, "the save gave the route another id");
        }
        finally
        {
            closeTheEditors();

            if (model.getRoute(renamed) != null) model.deleteRoute(renamed);
        }
    }

    /**
     * The same question answered No saves nothing, and leaves the editor open.
     *
     * MUTATION: in `RouteEditorWindow.onSave`, the rename's `if (!confirmedMove(...)) return;` to
     * `confirmedMove(...);`.
     */
    @Test
    public void testSavingARouteRenamedElsewhereAnsweredNoSavesNothing() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "editor kept", 246);
        final String renamed = PREFIX + "editor kept elsewhere";

        try
        {
            java.awt.Window editor = openTheEditor(route);

            renameElsewhere(route, renamed);

            final String before = model.getRoute(renamed).toCSV();

            try (support.Answering answering = answeringPressing("ui.no"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the rename");

                Components.settle();
            }

            assertTrue(editor.isShowing(), "Save answered No closed the editor");

            assertNull(model.getRoute(route), "Save answered No renamed the route back");
            assertEquals(model.getRoute(renamed).toCSV(), before, "Save answered No changed the route");
        }
        finally
        {
            closeTheEditors();

            if (model.getRoute(renamed) != null) model.deleteRoute(renamed);
        }
    }

    /**
     * A route deleted elsewhere while its editor is open: Save asks whether to save it as a new route, starting on Yes,
     * and Yes does.
     *
     * MUTATION: in `RouteEditorWindow.onSave`, the `newRoute` call under `"gone".equals(moved)` to `false`; or the gone
     * route's `confirmedMove(..., 0)` to `confirmedMove(..., 1)`.
     */
    @Test
    public void testSavingARouteDeletedElsewhereAsksAndYesAddsItBack() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "editor gone", 246);
        final String commands = model.getRoute(route).toCSV();

        try
        {
            java.awt.Window editor = openTheEditor(route);

            model.deleteRoute(route);

            try (support.Answering answering = answeringPressing("ui.yes"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the deleted route");

                assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f("route.ui.confirmRouteGoneSaveAsNew",
                    route));

                assertEquals(startsOn(answering), org.traincontrol.util.I18n.t("ui.yes"),
                    "the deleted route's question does not start on Yes");

                assertTrue(until(() -> model.getRoute(route) != null, 10000), "Save answered Yes did not add the route"
                    + " back");
            }

            assertEquals(model.getRoute(route).toCSV(), commands, "the route added back is not what the editor showed");
        }
        finally
        {
            closeTheEditors();
        }
    }

    /**
     * The route's own settings each count as a change: typed into the editor (name, sensor, trigger, Automatically
     * Fire), the editor holds unsaved work until it is put back; saved elsewhere (sensor, trigger, Automatically Fire),
     * the editor sees the route changed until it is put back.
     *
     * MUTATION: in `RouteEditorWindow.head`, leave out `.append(enabled)`, and this fails.
     */
    @Test
    public void testEachOfTheRoutesOwnSettingsIsAChange() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "own settings", 246);

        try
        {
            final org.traincontrol.gui.RouteEditorWindow editor = (org.traincontrol.gui.RouteEditorWindow)
                openTheEditor(route);

            assertFalse(Components.onTheEventThread(editor::hasUnsavedWork), "precondition: the route opens unsaved");

            final javax.swing.JTextField name = (javax.swing.JTextField) editorField(editor, "nameField");
            final javax.swing.JTextField s88 = (javax.swing.JTextField) editorField(editor, "s88Field");
            final javax.swing.JComboBox<?> trigger = (javax.swing.JComboBox<?>) editorField(editor, "triggerBox");
            final javax.swing.JCheckBox enabled = (javax.swing.JCheckBox) editorField(editor, "enabledBox");

            final String[] was = Components.onTheEventThread(() -> new String[] {name.getText(), s88.getText()});
            final int triggerWas = Components.onTheEventThread(trigger::getSelectedIndex);

            String[] fields = {"name", "sensor", "trigger", "Automatically Fire"};

            for (int i = 0; i < fields.length; i++)
            {
                final int which = i;

                for (boolean typed : new boolean[] {true, false})
                {
                    SwingUtilities.invokeAndWait(() ->
                    {
                        if (which == 0) name.setText(typed ? was[0] + " typed" : was[0]);
                        if (which == 1) s88.setText(typed ? "7" : was[1]);
                        if (which == 2) trigger.setSelectedIndex(typed ? (triggerWas + 1) % trigger.getItemCount()
                            : triggerWas);
                        if (which == 3) enabled.setSelected(!enabled.isSelected());
                    });

                    assertEquals((boolean) Components.onTheEventThread(editor::hasUnsavedWork), typed, "the "
                        + fields[i] + (typed ? " changed" : " put back") + " in the editor");
                }
            }

            MarklinRoute r = model.getRoute(route);
            Object[][] elsewhere = {{5, r.getTriggerType(), r.isEnabled()},
                {r.getS88(), MarklinRoute.s88Triggers.values()[(r.getTriggerType().ordinal() + 1)
                    % MarklinRoute.s88Triggers.values().length], r.isEnabled()},
                {r.getS88(), r.getTriggerType(), !r.isEnabled()}};

            for (int i = 0; i < elsewhere.length; i++)
            {
                assertTrue(model.editRoute(route, route, r.getRoute(), (Integer) elsewhere[i][0],
                    (MarklinRoute.s88Triggers) elsewhere[i][1], (Boolean) elsewhere[i][2], r.getConditions()),
                    "precondition: the route could not be changed elsewhere");

                assertEquals(Components.onTheEventThread(editor::howTheRouteMoved), "changed", "the "
                    + fields[i + 1] + " changed elsewhere");

                assertTrue(model.editRoute(route, route, r.getRoute(), r.getS88(), r.getTriggerType(), r.isEnabled(),
                    r.getConditions()), "precondition: the route could not be put back elsewhere");

                assertNull(Components.onTheEventThread(editor::howTheRouteMoved), "the " + fields[i + 1]
                    + " put back elsewhere");
            }
        }
        finally
        {
            closeTheEditors();
        }
    }

    private static Object editorField(org.traincontrol.gui.RouteEditorWindow editor, String name) throws Exception
    {
        return Reflect.get(org.traincontrol.gui.RouteEditorWindow.class, editor, name);
    }

    /**
     * A route changed elsewhere while its editor is open: Save asks, starting on No, and No keeps the other change and
     * the editor.
     *
     * MUTATION: in `RouteEditorWindow.onSave`, `"changed".equals(moved) && !confirmedMove(` to
     * `false && !confirmedMove(`; or the change's `confirmedMove(..., 1)` to `confirmedMove(..., 0)`.
     */
    @Test
    public void testSavingARouteChangedElsewhereAnsweredNoKeepsTheOtherChange() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "editor changed", 246);

        try
        {
            java.awt.Window editor = openTheEditor(route);

            // Changed elsewhere: another accessory added to it
            List<RouteCommand> other = new ArrayList<>(model.getRoute(route).getRoute());

            other.add(RouteCommand.RouteCommandAccessory(247, Accessory.accessoryDecoderType.MM2, true));

            assertTrue(model.editRoute(route, route, other, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: the route could not be changed elsewhere");

            final String theirs = model.getRoute(route).toCSV();

            try (support.Answering answering = answeringPressing("ui.no"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the change made elsewhere");

                assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.f(
                    "route.ui.confirmRouteChangedUnderneath", route));

                assertEquals(startsOn(answering), org.traincontrol.util.I18n.t("ui.no"),
                    "the changed route's question does not start on No");

                Components.settle();
            }

            assertEquals(model.getRoute(route).toCSV(), theirs, "Save answered No wrote over the change made elsewhere");

            assertTrue(editor.isShowing(), "Save answered No closed the editor");
        }
        finally
        {
            closeTheEditors();
        }
    }

    /**
     * Cancel over a change typed into the editor asks first, and No keeps the editor and what was typed.
     *
     * MUTATION: in `RouteEditorWindow.closeIfThrowingNothingAway`, `if (answer == 0) dispose();` to `dispose();`.
     */
    @Test
    public void testCancelOverATypedChangeAnsweredNoKeepsTheEditor() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "editor cancel", 246);

        try
        {
            java.awt.Window editor = openTheEditor(route);

            final javax.swing.JTextField name = support.Components.find(editor, javax.swing.JTextField.class,
                field -> route.equals(field.getText()));

            assertNotNull(name, "the editor shows no field holding the route's name");

            support.Components.onTheEventThread(() ->
            {
                name.setText(route + " typed");

                return null;
            });

            try (support.Answering answering = answeringPressing("ui.no"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameCancel",
                    "Cancel over a typed change asked nothing");

                assertEquals(answering.asked().get(0), org.traincontrol.util.I18n.t("route.ui.confirmDiscardChanges"));

                Components.settle();
            }

            assertTrue(editor.isShowing(), "Cancel answered No closed the editor");

            assertEquals(support.Components.onTheEventThread(name::getText), route + " typed", "Cancel answered No"
                + " threw away what was typed");

            assertNotNull(model.getRoute(route), "Cancel saved the typed name");
        }
        finally
        {
            closeTheEditors();
        }
    }

    /** Opens the route's editor from its right-click menu, and gives back its window. */
    private static java.awt.Window openTheEditor(String route) throws Exception
    {
        return support.RouteListDoors.edit(ui, route);
    }

    /** Renames a route behind the editor's back, keeping everything else, as another window would. */
    private static void renameElsewhere(String route, String renamed)
    {
        MarklinRoute r = model.getRoute(route);

        if (model.getRoute(renamed) != null) model.deleteRoute(renamed);

        assertTrue(model.editRoute(route, renamed, r.getRoute(), r.getS88(), r.getTriggerType(), r.isEnabled(),
            r.getConditions()), "precondition: the route could not be renamed elsewhere");
    }

    /** An answerer that presses the dialog button the bundle key `buttonKey` labels. */
    private static support.Answering answeringPressing(String buttonKey)
    {
        return support.Answering.start(message -> support.Answering.press(org.traincontrol.util.I18n.t(buttonKey)));
    }

    /** Presses the editor's button the key labels, and asserts the answerer was asked a question. */
    private static void pressAndAwaitAQuestion(support.Answering answering, java.awt.Window editor, String buttonKey,
        String nothingAsked) throws Exception
    {
        support.Components.press(support.Components.withText(editor, org.traincontrol.util.I18n.t(buttonKey)));

        assertTrue(answering.awaitAsked(1, 10000), nothingAsked);
    }

    private static void closeTheEditors() throws Exception
    {
        closeAnyMenu();

        SwingUtilities.invokeAndWait(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if ("RouteEditorWindow".equals(window.getClass().getSimpleName())) window.dispose();
            }
        });
    }

    /** How many route editors are showing under this title. */
    private static int routeEditorsTitled(String title)
    {
        return support.RouteListDoors.editorsTitled(title);
    }

    /** The route list's table: the one holding routes. */
    private static JTable routeTable()
    {
        return support.RouteListDoors.table(ui);
    }

    /** A route's cell in the list, or null. */
    private static Rectangle cellOf(final String route)
    {
        return support.RouteListDoors.cellOf(ui, route);
    }

    /**
     * Brings the route list forward and sends a mouse event to a route's cell, posted so a question the click asks
     * cannot hold this thread.
     */
    private static void clickTheRoute(String route, boolean onThePlayButton, final int kind, boolean popup)
        throws Exception
    {
        support.RouteListDoors.click(ui, route, onThePlayButton, kind, popup);
    }

    /**
     * The route under the pointer in the route list is the route of the cell there, whichever row it is, and nothing is
     * under a pointer off the rows.
     *
     * MUTATION: in `RouteListPanel.getRouteAtCursor`, ask the row for `0` in place of the point's row, and this fails.
     */
    @Test
    public void testThePointerPicksTheRouteUnderIt() throws Exception
    {
        String first = aSlowRoute(PREFIX + "pick one", 1);
        String second = aSlowRoute(PREFIX + "pick two", 1);

        for (String name : new String[] {first, second})
        {
            Rectangle cell = cellOf(name);

            assertNotNull(cell, "precondition: " + name + " is not in the route list");

            Object picked = pointerOver(cell.x + 6, (int) cell.getCenterY());

            assertNotNull(picked, "the pointer is on the cell of " + name + " and no route is under it");
            assertEquals(((org.traincontrol.base.Route) picked).getName(), name,
                "the pointer is on the cell of " + name + " and another route is under it");
        }

        assertNull(pointerOver(-5, -5), "the pointer is off the list and a route is under it");
    }

    private static Object pointerOver(final int x, final int y)
    {
        return Components.onTheEventThread(() -> Narrowed.getRouteAtCursor(ui.routeListPanel(), new java.awt.event.MouseEvent(
            routeTable(), java.awt.event.MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0, false)));
    }

    /**
     * Sort by Name lists the routes by name, each under its name alone; Sort by ID lists them by id, each as "id. name".
     * Both are pressed, so neither rests on the stored choice, which is put back.
     *
     * MUTATION: drop `Collections.sort(names)` from `RouteListPanel.refreshRouteList`, and this fails.
     */
    @Test
    public void testTheSortChoiceOrdersAndLabelsTheRoutes() throws Exception
    {
        // Made in this order, so by id the later name comes first
        aQuickRoute(PREFIX + "zzz sorts last", 250);
        aQuickRoute(PREFIX + "aaa sorts first", 251);

        String was = TrainControlUI.getPrefs().get(TrainControlUI.ROUTE_SORT_PREF, null);

        final javax.swing.AbstractButton sortByName = (javax.swing.AbstractButton) Reflect.get(TrainControlUI.class, ui,
            "sortByName");
        final javax.swing.AbstractButton sortByID = (javax.swing.AbstractButton) Reflect.get(TrainControlUI.class, ui,
            "sortByID");

        final javax.swing.AbstractButton shown = Components.onTheEventThread(sortByName::isSelected) ? sortByName
            : sortByID;

        try
        {
            for (boolean byName : new boolean[] {true, false})
            {
                final javax.swing.AbstractButton sort = byName ? sortByName : sortByID;

                SwingUtilities.invokeAndWait(sort::doClick);

                List<String> names = new ArrayList<>(model.getRouteList());

                if (byName) java.util.Collections.sort(names);

                final List<String> expected = new ArrayList<>();

                for (String route : names) expected.add(byName ? route : model.getRouteId(route) + ". " + route);

                assertTrue(until(() -> labels().equals(expected), 5000), (byName ? "Sort by Name" : "Sort by ID")
                    + " lists the routes as " + labels() + ", not as " + expected);
            }
        }
        finally
        {
            // The choice shown before, pressed again, so the window and the store agree for later claims
            SwingUtilities.invokeAndWait(shown::doClick);

            if (was == null) TrainControlUI.getPrefs().remove(TrainControlUI.ROUTE_SORT_PREF);
            else TrainControlUI.getPrefs().put(TrainControlUI.ROUTE_SORT_PREF, was);

            refresh();
        }
    }

    /** What the route list draws for each route, row by row, trimmed, less the " *" of a station's route. */
    private static List<String> labels()
    {
        return Components.onTheEventThread(() ->
        {
            JTable table = routeTable();
            List<String> labels = new ArrayList<>();

            for (int row = 0; row < table.getRowCount(); row++)
            {
                for (int column = 0; column < table.getColumnCount(); column++)
                {
                    Object value = table.getValueAt(row, column);

                    if (!(value instanceof org.traincontrol.base.Route)) continue;

                    Component drawn = table.getCellRenderer(row, column)
                        .getTableCellRendererComponent(table, value, false, false, row, column);

                    labels.add(((javax.swing.JLabel) drawn).getText().trim().replaceFirst(" \\*$", ""));
                }
            }

            return labels;
        });
    }

    /**
     * A right-click as Windows sends it, the popup trigger on the release and then a click, opens the route's menu and
     * leaves it open, with the power on and off (MT-876).
     *
     * MUTATION: drop `this.RouteList.addMouseListener(new RouteContextMenu(this))` from `TrainControlUI`, and no
     * menu opens.
     */
    @Test
    public void testAWindowsRightClickOpensTheRoutesMenu() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "right click", 248, 249);

        try
        {
            for (boolean powerOff : new boolean[] {false, true})
            {
                thePowerIs(!powerOff);

                rightClickTheRoute(route);

                // Still open once everything the click set off has run: a menu shown and then closed is gone too
                Components.settle();
                Components.settle();

                javax.swing.JPopupMenu open = support.Components.popupShowing();

                assertNotNull(open, "the route's menu opened and closed again with the power " + (powerOff ? "off"
                    : "on"));

                assertNotNull(support.Components.withText(open, org.traincontrol.util.I18n.t("route.ui.menuExecute")),
                    "the menu that stayed open is not the route's");

                closeAnyMenu();
            }
        }
        finally
        {
            thePowerIs(true);
            closeAnyMenu();
        }
    }

    /**
     * Right-clicks a route's cell as Windows does, the popup trigger on the release and then a click, through the
     * window, and gives back the menu that opened: the menu's own listener on the list is part of what is tested.
     */
    private static javax.swing.JPopupMenu rightClickTheRoute(String route) throws Exception
    {
        return support.RouteListDoors.rightClick(ui, route);
    }

    private static void closeAnyMenu()
    {
        support.Components.onTheEventThread(() ->
        {
            javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();

            return null;
        });
    }

    /** The background the list paints a route's cell with. */
    private static Color backgroundOf(final String route)
    {
        return support.Components.onTheEventThread(() ->
        {
            JTable table = routeTable();

            for (int row = 0; row < table.getRowCount(); row++)
            {
                for (int column = 0; column < table.getColumnCount(); column++)
                {
                    Object value = table.getValueAt(row, column);

                    if (value instanceof org.traincontrol.base.Route
                        && route.equals(((org.traincontrol.base.Route) value).getName()))
                    {
                        return table.getCellRenderer(row, column).getTableCellRendererComponent(table, value, false,
                            false, row, column).getBackground();
                    }
                }
            }

            throw new AssertionError("the route " + route + " is not in the route list");
        });
    }

    /**
     * A route switching these MM2 accessories on at once, each switched off first so the route has something to change;
     * the power on, so a row click asks rather than opening the editor.  An application route, unlocked with a local
     * id, so Delete Route and the editor's Save start no sync with the station (FR-136); a claim moved onto a station's
     * route would leave that sync running into the next claim.
     */
    private static String aQuickRoute(String name, int... addresses) throws Exception
    {
        List<RouteCommand> list = new ArrayList<>();

        for (int address : addresses)
        {
            list.add(RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true));

            model.setAccessoryState(address, Accessory.accessoryDecoderType.MM2, false);
        }

        if (model.getRoute(name) != null) model.deleteRoute(name);

        assertTrue(model.newRoute(name, list, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route " + name + " was not made");

        if (!model.getPowerState()) model.go();

        assertTrue(until(() -> model.getPowerState(), 5000), "precondition: the power is off");

        for (int address : addresses)
        {
            assertFalse(switched(address), "precondition: accessory " + address + " is switched before the route runs");
        }

        refresh();

        return name;
    }

    /** Waits until the route has ended and its mark has stopped, so the next claim starts with nothing running. */
    private static void theRouteIsOver(String route)
    {
        assertTrue(until(() -> !model.getRoute(route).isExecuting() && !isTurning(), 10000), "the route "
            + route + " never ended");
    }

    private static boolean switched(int address)
    {
        return model.getAccessoryState(address, Accessory.accessoryDecoderType.MM2);
    }

    /** How many accessory commands the railway was sent since a mark. */
    private static int accessoryCommandsSince(support.WireRecorder wire, int mark)
    {
        int seen = 0;

        for (String line : wire.since(mark))
        {
            if (line.contains("Type: Accessory")) seen++;
        }

        return seen;
    }

    /** Whether a route editor window is showing. */
    private static boolean routeEditorShowing()
    {
        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            if ("RouteEditorWindow".equals(window.getClass().getSimpleName()) && window.isShowing()) return true;
        }

        return false;
    }

    /** A route of this many commands with half a second between them, put in the list. */
    private static String aSlowRoute(String name, int commands) throws Exception
    {
        List<RouteCommand> list = new ArrayList<>();

        for (int i = 0; i < commands; i++)
        {
            RouteCommand rc = RouteCommand.RouteCommandAccessory(246 + i, Accessory.accessoryDecoderType.MM2, true);

            rc.setDelay(500);

            list.add(rc);
        }

        assertTrue(model.newRoute(name, list, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route " + name + " was not made");

        refresh();

        return name;
    }

    private static void refresh() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ui.routeListPanel().refreshRouteList());

        for (int turn = 0; turn < 4; turn++) SwingUtilities.invokeAndWait(() -> { });
    }

    private static boolean isTurning()
    {
        try
        {
            return (Boolean) TrainControlUI.class.getMethod("isRouteMarkTurning").invoke(ui);
        }
        catch (NoSuchMethodException e)
        {
            return false;
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** The list's cell for a route, as the renderer paints it at the size a cell has. */
    private static BufferedImage pictureOf(final String route)
    {
        final BufferedImage[] picture = new BufferedImage[1];

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    JTable table = (JTable) Reflect.get(TrainControlUI.class, ui, "RouteList");

                    for (int row = 0; row < table.getRowCount(); row++)
                    {
                        for (int column = 0; column < table.getColumnCount(); column++)
                        {
                            Object value = table.getValueAt(row, column);

                            if (!(value instanceof org.traincontrol.base.Route)
                                || !route.equals(((org.traincontrol.base.Route) value).getName())) continue;

                            Component cell = table.getCellRenderer(row, column)
                                .getTableCellRendererComponent(table, value, false, false, row, column);

                            cell.setSize(CELL_W, CELL_H);

                            picture[0] = new BufferedImage(CELL_W, CELL_H, BufferedImage.TYPE_INT_ARGB);

                            java.awt.Graphics2D g = picture[0].createGraphics();

                            try
                            {
                                g.setColor(Color.WHITE);
                                g.fillRect(0, 0, CELL_W, CELL_H);

                                cell.paint(g);
                            }
                            finally
                            {
                                g.dispose();
                            }

                            return;
                        }
                    }
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });
        }
        catch (InterruptedException | java.lang.reflect.InvocationTargetException e)
        {
            throw new IllegalStateException(e);
        }

        assertNotNull(picture[0], "the route " + route + " is not in the route list");

        return picture[0];
    }

    /**
     * Whether the strip of cell just left of the play button holds the mark's gray, which a short name never reaches.
     */
    private static boolean markOf(String route)
    {
        BufferedImage picture = pictureOf(route);

        Rectangle play = TrainControlUI.routePlayButtonBox(new Rectangle(0, 0, CELL_W, CELL_H));

        int ink = 0;

        for (int x = play.x - 24; x < play.x; x++)
        {
            for (int y = 0; y < CELL_H; y++)
            {
                int rgb = picture.getRGB(x, y);

                int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;

                if (r < 140 && Math.abs(r - g) < 12 && Math.abs(r - b) < 12) ink++;
            }
        }

        return ink >= 8;
    }

    private static boolean differ(BufferedImage a, BufferedImage b)
    {
        for (int x = 0; x < CELL_W; x++)
        {
            for (int y = 0; y < CELL_H; y++)
            {
                if (a.getRGB(x, y) != b.getRGB(x, y)) return true;
            }
        }

        return false;
    }

    /**
     * Whether the route exists and is armed as asked; Bulk Enable and Disable delete and re-add a route, so for a
     * moment that is false, not a throw.
     */
    private static boolean armed(String name, boolean enabled)
    {
        org.traincontrol.marklin.MarklinRoute route = model.getRoute(name);

        return route != null && route.isEnabled() == enabled;
    }

    /**
     * A route that has been marked running longer than the play button's minimum gets the button back at once when it
     * ends, not after another wait.
     *
     * MUTATION: drop the closing `clearRunningRoute(route);` of `RouteListPanel.releaseTheRoutePlayButton`, and this
     * fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testARouteThatRanLongEnoughHasItsPlayButtonBackAtOnce() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "ran long", 246);

        final Color atRest = backgroundOf(route);

        final java.util.Set<String> running = (java.util.Set<String>) Reflect.get(TrainControlUI.class, ui,
            "routesExecuting");
        final java.util.Map<String, Long> since = (java.util.Map<String, Long>) Reflect.get(TrainControlUI.class, ui,
            "startedRunningAt");
        final java.lang.reflect.Method release = Reflect.method(org.traincontrol.gui.RouteListPanel.class,
            "releaseTheRoutePlayButton", String.class);

        try
        {
            running.add(route);
            since.put(route, System.currentTimeMillis() - 10 * 60000L);

            refresh();

            assertNotEquals(backgroundOf(route), atRest, "precondition: a running route's cell is not gray");

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    release.invoke(ui.routeListPanel(), route);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            assertFalse(running.contains(route), "a route that ran long enough was still marked running at its end");

            refresh();

            assertEquals(backgroundOf(route), atRest, "the play button stayed gray after the route ended");
        }
        finally
        {
            running.remove(route);
            since.remove(route);
        }
    }
}
