package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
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
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.route.RouteListPanel;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.Mouse;
import support.Narrowed;
import support.Packets;
import support.Pixels;
import support.Questions;
import support.Rendered;
import support.Reflect;
import support.RepaintRecorder;
import support.RouteEditing;
import support.RouteListDoors;
import support.RouteMonitor;
import support.Scenario;
import static support.Settle.until;
import support.Teardown;
import support.TestStation;
import support.WireRecorder;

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

    /** The play button in a cell of that size. */
    private static final Rectangle PLAY = RouteListPanel.routePlayButtonBox(new Rectangle(0, 0, CELL_W, CELL_H));

    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the main window needs a display");

        sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));

        // The window is the model's own, so the notices a route sends reach it as they do in the application
        model = TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window to tell");

        // `init` posts the window's display and returns; behind it, twice, because display() posts work of its own
        Components.drain(2);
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
        assertFalse(RouteListDoors.aMarkIsTurning(ui), "precondition: the mark is turning with nothing running");

        model.getRoute(slow).execRoute(false);

        assertTrue(until(() -> model.getRoute(slow).isExecuting(), 5000), "precondition: the route never started");

        assertTrue(until(() -> markOf(slow), 3000), "a route is running and the route list shows no mark beside it."
            + "  Adam, FR-137: \"show a spinner next to any route that is currently running\"");

        assertTrue(model.getRoute(slow).isExecuting(), "precondition: the route ended before the mark could be looked at");

        assertFalse(markOf(idle), "a route that is not running has a mark beside it");

        assertTrue(RouteListDoors.aMarkIsTurning(ui), "the mark is on and nothing animates it");

        // TURNING: the picture changes with time
        BufferedImage first = pictureOf(slow);

        Thread.sleep(250);

        BufferedImage second = pictureOf(slow);

        assertTrue(model.getRoute(slow).isExecuting(), "precondition: the route ended while the mark was watched");
        assertTrue(Pixels.differing(first, second) > 0,
            "the mark did not turn between two looks a quarter of a second apart");

        // OVER: gone, and the animation with it
        assertTrue(until(() -> !model.getRoute(slow).isExecuting(), 30000), "precondition: the route never ended");

        assertTrue(until(() -> !markOf(slow), 3000), "the route ended and the mark is still beside it");
        assertTrue(until(() -> !RouteListDoors.aMarkIsTurning(ui), 3000),
            "nothing runs and the mark is still being animated");
    }

    /**
     * A route started by another route shows the mark too: the one that fires it can be over before the other has begun.
     */
    @Test
    public void testARouteStartedByAnotherRouteShowsTheMark() throws Exception
    {
        String inner = aSlowRoute(PREFIX + "inner", 4);

        String outer = aRoute(PREFIX + "outer", 0, false, RouteCommand.RouteCommandRoute(inner));

        model.getRoute(outer).execRoute(false);

        assertTrue(until(() -> model.getRoute(inner).isExecuting(), 5000),
            "precondition: the route the other fires never started");

        assertTrue(until(() -> markOf(inner), 3000), "a route started by another route has no mark beside it");

        assertTrue(until(() -> RouteListDoors.aMarkIsTurning(ui), 3000), "a route started by another route has its mark"
            + " and nothing animates it");

        assertTrue(until(() -> !model.getRoute(inner).isExecuting() && !model.getRoute(outer).isExecuting(), 30000),
            "precondition: the routes never ended");

        assertTrue(until(() -> !markOf(inner) && !markOf(outer) && !RouteListDoors.aMarkIsTurning(ui), 3000),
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

        final boolean was = model.getPowerState();

        try
        {
            thePowerIs(false);

            RouteListDoors.click(ui, route, false, MouseEvent.MOUSE_CLICKED, false);

            assertTrue(until(() -> RouteEditing.editorShowing() != null, 8000), "with the power off, a click on the"
                + " route's row did not open its editor.  Adam, FR-140: \"when the power is off, clicking on routes in"
                + " the route tab should open the editor rather than ask for execution\"");

            assertFalse(model.getRoute(route).isExecuting(), "a click on the row ran the route with the power off");
        }
        finally
        {
            thePowerIs(was);

            Questions.closeAll();
            RouteEditing.closeEditors();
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

        final JTable table = RouteListDoors.table(ui);

        try (RepaintRecorder asked = RepaintRecorder.install())
        {
            for (boolean on : new boolean[] {false, true})
            {
                Components.settle();

                asked.clear();

                reportThePower(on);

                assertTrue(model.waitForPowerState(on, 5000), "precondition: the power did not go " + (on ? "on" : "off"));

                assertTrue(until(() -> asked.dirtied().contains(table), 5000), "the power went " + (on ? "on" : "off")
                    + " and the route list was not asked to repaint, so its buttons keep the old picture");
            }
        }
        finally
        {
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

        WireRecorder wire = WireRecorder.open();

        try
        {
            thePowerIs(false);

            int mark = wire.mark();

            RouteListDoors.click(ui, route, true, MouseEvent.MOUSE_CLICKED, false);

            assertTrue(until(() -> RouteEditing.editorShowing() != null, 8000), "with the power off, a click on the"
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

            RouteEditing.closeEditors();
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

        WireRecorder wire = WireRecorder.open();

        try
        {
            if (powerOff) thePowerIs(false);

            int mark = wire.mark();

            JMenuItem execute = itemOf(route, "route.ui.menuExecute", "the route's right-click menu has no Execute Route");

            assertTrue(execute.isEnabled(), "the menu's Execute Route is grayed out");

            Mouse.choose(execute);

            assertTheRouteRan("Execute", wire, mark);
        }
        finally
        {
            wire.close();

            theRouteIsOver(route);

            thePowerIs(true);

            Mouse.closeMenus();
        }
    }

    /** The route's two accessories switched, and two commands for them went to the railway. */
    private static void assertTheRouteRan(String by, WireRecorder wire, int mark)
    {
        assertTrue(until(() -> switched(246) && switched(247), 10000), by + " did not switch the route's accessories");

        assertTrue(until(() -> accessoryCommandsSince(wire, mark) >= 2, 5000), by + " switched the accessories and"
            + " no command for them reached the railway: " + wire.since(mark));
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
            Component[] items = RouteListDoors.rightClick(ui, route).getComponents();

            assertTrue(items.length >= 4 && items[0] instanceof JMenuItem
                && items[2] instanceof JMenuItem, "precondition: the menu does not open with an item,"
                + " a divider and an item");

            JMenuItem header = (JMenuItem) items[0];
            JMenuItem execute = (JMenuItem) items[2];

            assertEquals(header.getText(), menuHeaderOf(route), "the menu's first line does not name the route and its"
                + " id");

            assertFalse(header.isEnabled(), "the menu's first line, naming the route, can be pressed instead of being"
                + " grayed");

            assertTrue(header.getFont().isBold(), "the menu's first line is not bold");
            assertFalse(execute.getFont().isBold(), "Execute Route is bold like the header");

            assertTrue(items[1] instanceof JPopupMenu.Separator, "there is no divider right below the"
                + " menu's first line.  Adam, FR-164: \"has a divider right below it\"");

            assertEquals(execute.getText(), I18n.t("route.ui.menuExecute"),
                "under the divider, the menu's next line is not plain Execute Route");
            assertTrue(execute.isEnabled(), "Execute Route is grayed out");

            assertTrue(items[3] instanceof JPopupMenu.Separator, "Execute Route is not followed by the"
                + " divider that opens the rest of the menu");
        }
        finally
        {
            Mouse.closeMenus();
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

            theWholeListPaints();

            String text = RouteListDoors.drawn(ui, route, JLabel::getText).trim();

            assertTrue(text.equals(route) || text.equals(id + ". " + route), "the row of a route the model has just"
                + " dropped reads \"" + text + "\", not its name or \"" + id + ". " + route + "\"");
        }
        finally
        {
            RouteListDoors.refresh(ui);
        }
    }

    /**
     * A route replaced under the list, as Enable Automatic Firing's delete-and-re-add does before the list is rebuilt, is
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

            theWholeListPaints();

            assertEquals(RouteListDoors.drawn(ui, route, Component::getForeground), Color.RED,
                "a route armed under the list is not drawn red");
            assertTrue(RouteListDoors.drawn(ui, route, cell -> cell.getFont().isBold()),
                "a route armed under the list is not drawn bold");
        }
        finally
        {
            disarm(route);
            RouteListDoors.refresh(ui);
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
        final String header = menuHeaderOf(route);

        try
        {
            model.deleteRoute(route);

            Component first = RouteListDoors.rightClick(ui, route).getComponent(0);

            assertEquals(((JMenuItem) first).getText(), header, "the menu of a route the model has just"
                + " dropped does not name it and its id");
        }
        finally
        {
            Mouse.closeMenus();
            RouteListDoors.refresh(ui);
        }
    }

    /** The first line of the route's right-click menu. */
    private static String menuHeaderOf(String route)
    {
        return route + " (" + I18n.t("route.ui.id") + ": " + model.getRouteId(route) + ")";
    }

    /** The whole list painted, as it is on screen: a route the renderer cannot draw throws here (OB-534). */
    private static void theWholeListPaints()
    {
        final JTable table = RouteListDoors.table(ui);
        final int width = Math.max(1, table.getWidth()), height = Math.max(1, table.getHeight());

        Components.run(() -> Pixels.on(Color.WHITE, width, height, g ->
        {
            g.setClip(0, 0, width, height);
            table.paint(g);
        }));
    }

    /** The station reporting the power on or off, as a Central Station's GO or STOP does (a simulation sends no echo). */
    private static void reportThePower(boolean on)
    {
        model.receiveMessage(on ? Packets.powerGo() : Packets.powerStop());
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
        Rectangle glyph = RouteListDoors.glyphBox(PLAY);

        return Pixels.count(picture.getSubimage(glyph.x, glyph.y, glyph.width, glyph.height), rgb ->
        {
            int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;

            return green ? g > 110 && r < 90 && b < 90
                : r < 170 && Math.abs(r - g) < 12 && Math.abs(r - b) < 12;
        });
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

        WireRecorder wire = WireRecorder.open();

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            int mark = wire.mark();

            RouteListDoors.click(ui, route, true, MouseEvent.MOUSE_CLICKED, false);

            assertTheRouteRan("the play button", wire, mark);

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

        WireRecorder wire = WireRecorder.open();

        try (Answering answering = answeringPressing("ui.yes"))
        {
            int mark = wire.mark();

            RouteListDoors.click(ui, route, false, MouseEvent.MOUSE_CLICKED, false);

            assertTrue(answering.awaitAsked(1, 10000), "a click on the route's row asked nothing");

            assertEquals(answering.asked().get(0), I18n.f("route.ui.confirmExecuteRouteWithId",
                route, model.getRouteId(route)), "the question does not name the route and its id");

            assertTheRouteRan("Yes", wire, mark);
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

        WireRecorder wire = WireRecorder.open();

        try (Answering answering = answeringPressing("ui.no"))
        {
            int mark = wire.mark();

            RouteListDoors.click(ui, route, false, MouseEvent.MOUSE_CLICKED, false);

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
        final JTable table = RouteListDoors.table(ui);

        bringTheFirstTabForward(table);

        assertFalse(table.isShowing(), "precondition: the route list is in front already");

        assertNotNull(button("route.ui.menuFindRoute"), "the window has no Find Route");

        try (Answering answering = Answering.start(message -> Answering.type("ZEBRA")))
        {
            Components.press(button("route.ui.menuFindRoute"));

            assertTrue(answering.awaitAsked(1, 10000), "Find Route asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("route.ui.promptFindRoute"), "asked: "
                + answering.asked());

            assertTrue(until(table::isShowing, 5000), "Find Route did not bring the route list forward");

            Components.settle();
        }

        assertTrue(until(() -> !backgroundOf(route).equals(backgroundOf(other)), 5000), "Find Route did not highlight"
            + " the route it found");

        // Until the next click in the table, which clears it
        RouteListDoors.click(ui, other, false, MouseEvent.MOUSE_PRESSED, false);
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
        final JTable table = RouteListDoors.table(ui);

        // Scrolled to the far end from the route, then another tab in front
        Components.select(table);
        Components.settle();
        final Rectangle before = RouteListDoors.cellOf(ui, route);
        final boolean routeIsLow = before.y > table.getHeight() / 2;
        Components.run(() -> table.scrollRectToVisible(routeIsLow ? new Rectangle(0, 0, 1, 1)
            : new Rectangle(0, table.getHeight() - 1, 1, 1)));
        Components.settle();

        assertFalse(Components.onTheEventThread(() -> table.getVisibleRect().intersects(before)), "precondition: the"
            + " route list shows every route at once, so there is nothing to scroll to");

        bringTheFirstTabForward(table);

        try (Answering answering = Answering.start(message -> Answering.type("QUOKKA")))
        {
            Components.press(button("route.ui.menuFindRoute"));

            assertTrue(answering.awaitAsked(1, 10000), "Find Route asked nothing");
            assertTrue(until(table::isShowing, 5000), "Find Route did not bring the route list forward");

            Components.settle();
        }

        assertTrue(until(() -> Components.onTheEventThread(() ->
        {
            Rectangle cell = RouteListDoors.cellOf(ui, route);

            return cell != null && table.getVisibleRect().contains(cell);
        }), 5000), "Find Route left the route it found scrolled out of view");

        final Color found = backgroundOf(route);

        // The pointer arrives on the highlighted cell
        Components.run(() ->
        {
            Rectangle cell = RouteListDoors.cellOf(ui, route);

            table.dispatchEvent(pointerAt(cell.x + 6, (int) cell.getCenterY()));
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
    public void testResettingTheSpinnersPutsEveryPlayButtonBack() throws Exception
    {
        final String first = aQuickRoute(PREFIX + "spun one", 246);
        final String second = aQuickRoute(PREFIX + "spun two", 247);

        final Color atRest = backgroundOf(first);
        final Color secondAtRest = backgroundOf(second);

        try
        {
            // Marked as the play button marks them, and held: neither route really runs
            for (String name : new String[] {first, second})
            {
                RouteListDoors.markRunning(ui, name, System.currentTimeMillis());
            }

            RouteListDoors.refresh(ui);

            assertNotEquals(backgroundOf(first), atRest, "precondition: a running route's cell is not gray");

            Components.run(ui.routeListPanel()::resetRouteSpinners);

            RouteListDoors.refresh(ui);

            assertEquals(backgroundOf(first), atRest, "a reset left the first route's play button gray");
            assertEquals(backgroundOf(second), secondAtRest, "a reset left the second route's play button gray");
            assertTrue(RouteListDoors.runningSince(ui).isEmpty(), "a reset kept when routes were marked: "
                + RouteListDoors.runningSince(ui));
        }
        finally
        {
            RouteListDoors.unmarkRunning(ui, first);
            RouteListDoors.unmarkRunning(ui, second);
        }
    }

    /**
     * A route that has been marked running longer than the play button's minimum gets the button back at once when it
     * ends, not after another wait.
     *
     * MUTATION: drop the closing `clearRunningRoute(route);` of `RouteListPanel.releaseTheRoutePlayButton`, and this
     * fails.
     */
    @Test
    public void testARouteThatRanLongEnoughHasItsPlayButtonBackAtOnce() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "ran long", 246);

        final Color atRest = backgroundOf(route);

        try
        {
            RouteListDoors.markRunning(ui, route, System.currentTimeMillis() - 10 * 60000L);

            RouteListDoors.refresh(ui);

            assertNotEquals(backgroundOf(route), atRest, "precondition: a running route's cell is not gray");

            RouteListDoors.theRouteEnded(ui, route);

            assertFalse(RouteListDoors.isMarkedRunning(ui, route),
                "a route that ran long enough was still marked running at its end");

            RouteListDoors.refresh(ui);

            assertEquals(backgroundOf(route), atRest, "the play button stayed gray after the route ended");
        }
        finally
        {
            RouteListDoors.unmarkRunning(ui, route);
        }
    }

    /**
     * Find Route, given a name no route has, says so, naming what was typed.
     */
    @Test
    public void testFindRouteSaysWhenNoRouteHasTheName() throws Exception
    {
        final String missing = PREFIX + "no such route " + System.nanoTime();

        try (Answering answering = Answering.start(message ->
            message.equals(I18n.t("route.ui.promptFindRoute"))
                ? Answering.type(missing) : Answering.press(I18n.t("ui.ok"))))
        {
            Components.press(button("route.ui.menuFindRoute"));

            assertTrue(answering.awaitAsked(2, 10000), "Find Route said nothing about a route that is not there: "
                + answering.asked());

            assertEquals(answering.asked().get(1), I18n.f("route.ui.errorNoSuchRoute", missing), "asked: "
                + answering.asked());
        }
    }

    /**
     * Bulk Enable and Bulk Disable are gray while there are no routes, saying so, and lit with their own tooltips once
     * there is one (FR-348).
     *
     * MUTATION: in `RouteListPanel.refreshRouteList`, leave out a button's `setEnabled` or `setToolTipText`, and this
     * fails.
     */
    @Test
    public void testTheBulkButtonsAreGrayWithNoRoutes() throws Exception
    {
        String none = I18n.t("route.ui.tooltipNoRoutes");

        for (String name : new ArrayList<>(model.getRouteList())) model.deleteRoute(name);

        ui.refreshRouteList();
        Components.drain(2);
        assertEquals(bulkButtons(), "false " + none + ", false " + none, "with no routes");

        aRoute(PREFIX + "bulk first", 0, false, turning(248));
        Components.drain(2);
        assertEquals(bulkButtons(), "true " + I18n.t("ui.main.tooltip.bulkEnable") + ", true "
            + I18n.t("ui.main.tooltip.bulkDisable"), "with a route");
    }

    /** Whether Bulk Enable and Bulk Disable are lit, each with its tooltip. */
    private static String bulkButtons()
    {
        return Components.onTheEventThread(() ->
        {
            AbstractButton on = button("ui.main.bulkEnable");
            AbstractButton off = button("ui.main.bulkDisable");

            return on.isEnabled() + " " + on.getToolTipText() + ", " + off.isEnabled() + " " + off.getToolTipText();
        });
    }

    /**
     * Bulk Enable, given part of a name, arms exactly the routes with a sensor whose names contain it.
     */
    @Test
    public void testBulkEnableArmsOnlyTheMatchingRoutes() throws Exception
    {
        bulkSwitchesOnlyTheMatchingRoute(true, PREFIX + "bulk kiwi", PREFIX + "bulk other", 77, "kiwi");
    }

    /**
     * Presses Bulk Enable or Bulk Disable, given part of a name, over two routes the other way about: the one whose name
     * contains it follows, and the other stays as it was.
     */
    private static void bulkSwitchesOnlyTheMatchingRoute(boolean enable, String match, String unmatched, int sensor,
        String typed) throws Exception
    {
        final String name = enable ? "Bulk Enable" : "Bulk Disable";
        final String key = enable ? "ui.main.bulkEnable" : "ui.main.bulkDisable";

        for (String route : new String[] {match, unmatched}) aRoute(route, sensor, !enable, turning(248));

        assertFalse(armed(match, enable) || armed(unmatched, enable), "precondition: a route is "
            + (enable ? "armed before " : "not armed before ") + name);

        assertNotNull(button(key), "the route list has no " + name);

        try (Answering answering = Answering.start(message -> Answering.type(typed)))
        {
            Components.press(button(key));

            assertTrue(answering.awaitAsked(1, 10000), name + " asked for nothing");

            assertEquals(answering.asked().get(0), I18n.f("route.ui.promptEnterSearchStringWithS88State",
                I18n.t(enable ? "ui.stateEnabled" : "ui.stateDisabled")));

            assertTrue(until(() -> armed(match, enable), 30000), name + (enable ? " did not arm" : " did not disarm")
                + " the route whose name matches");

            Components.settle();

            assertTrue(until(() -> model.getRoute(unmatched) != null, 10000), "the unmatched route is gone");

            assertFalse(armed(unmatched, enable), name + (enable ? " armed" : " disarmed")
                + " a route whose name does not match");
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

        final JTable table = RouteListDoors.table(ui);

        List<String> asked;

        try (Answering answering = Answering.start(message ->
            message.equals(I18n.t("route.ui.promptFindRoute"))
                ? Answering.type("mango") : Answering.type(second)))
        {
            Components.press(button("route.ui.menuFindRoute"));

            assertTrue(answering.awaitAsked(2, 10000), "Find Route did not ask which of two matching routes: "
                + answering.asked());

            assertEquals(answering.asked().get(1), I18n.t("route.ui.promptWhichRoute"), "asked: "
                + answering.asked());

            assertTrue(until(table::isShowing, 5000), "Find Route did not bring the route list forward");

            asked = answering.asked();
        }

        assertTrue(until(() -> !backgroundOf(second).equals(backgroundOf(first)), 5000), "Find Route did not highlight"
            + " the route picked; asked " + asked);

        RouteListDoors.click(ui, first, false, MouseEvent.MOUSE_PRESSED, false);
    }

    /**
     * Bulk Disable, given part of a name, disarms exactly the armed routes whose names contain it.
     */
    @Test
    public void testBulkDisableDisarmsOnlyTheMatchingRoutes() throws Exception
    {
        bulkSwitchesOnlyTheMatchingRoute(false, PREFIX + "armed lime", PREFIX + "armed other", 78, "lime");
    }

    /**
     * The right-click menu's Edit Route opens the route's editor, titled with its name and id; a second Edit while it
     * is open says only one route can be edited at a time, and opens no second editor.
     */
    @Test
    public void testEditRouteOpensOneEditorAtATime() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "edit me", 246);

        final String title = I18n.f("route.ui.dialogEditRouteWithId", route,
            model.getRouteId(route));

        try
        {
            RouteListDoors.edit(ui, route);

            try (Answering answering = Answering.start(message -> null))
            {
                Mouse.choose(itemOf(route, "route.ui.menuEditRoute", "the route's right-click menu has no Edit Route"));

                assertTrue(answering.awaitAsked(1, 10000), "a second Edit Route said nothing");

                assertEquals(answering.asked().get(0),
                    I18n.t("route.ui.errorOnlyOneRouteEditorAllowed"));

                Components.settle();
            }

            assertEquals(RouteListDoors.editorsTitled(title), 1, "a second Edit Route opened a second editor");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Add Route opens the route editor on a new route, titled as new and offered the first free name (the next, with
     * one taken); while it is open, Add Route, Routes > New Route..., Edit Route and a row click with the power off
     * each say only one route can be edited at a time and open no second editor.
     *
     * MUTATION: drop the one-at-a-time check or the `proposeName` from `RouteListPanel.openEditor`, or pass the name
     * (not null) to the editor for a new route (Save would then edit a route that does not exist), and this fails.
     */
    @Test
    public void testEveryRouteEditorDoorOpensOneEditorAtATime() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "one door", 246);
        final String adding = I18n.t("route.ui.dialogAddNewRoute");
        final String proposed = I18n.t("route.ui.route") + " %s";

        int free = 1;

        while (model.getRoute(String.format(proposed, free)) != null) free++;

        // A taken name in the way: the first free one is the next
        final String taken = aQuickRoute(String.format(proposed, free++), 247);

        assertNotNull(button("ui.main.addRoute"), "precondition: the Routes tab has no Add Route button");

        try
        {
            Components.press(button("ui.main.addRoute"));

            assertTrue(until(() -> RouteListDoors.editorsTitled(adding) == 1, 10000),
                "Add Route opened no editor titled \"" + adding + "\"");

            RouteEditorWindow opened = RouteEditing.editorShowing();

            assertEquals(Components.onTheEventThread(RouteEditing.nameField(opened)::getText),
                String.format(proposed, free), "Add Route offered another name");

            assertEquals(RouteEditing.openedOn(opened), "", "Add Route's editor is on a route that exists");

            for (String door : new String[] {"Add Route", "New Route...", "Edit Route", "a click with the power off"})
            {
                try (Answering answering = Answering.start(message -> null))
                {
                    if (door.equals("Add Route")) Components.press(button("ui.main.addRoute"));
                    else if (door.equals("New Route...")) SwingUtilities.invokeLater(ui::newRoute);
                    else if (door.equals("Edit Route"))
                    {
                        Mouse.choose(itemOf(route, "route.ui.menuEditRoute",
                            "the route's right-click menu has no Edit Route"));
                    }
                    else
                    {
                        thePowerIs(false);

                        RouteListDoors.click(ui, route, false, MouseEvent.MOUSE_CLICKED, false);
                    }

                    assertTrue(answering.awaitAsked(1, 10000), door + " with an editor open said nothing");

                    assertEquals(answering.asked().get(0),
                        I18n.t("route.ui.errorOnlyOneRouteEditorAllowed"), door + " said");

                    Components.settle();
                }

                assertEquals(RouteListDoors.editorsShowing().size(), 1, door + " opened a second editor");
                assertTrue(opened.isShowing(), door + " closed the open editor");
            }
        }
        finally
        {
            thePowerIs(true);

            RouteEditing.closeEditors();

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

        try (Answering answering = Answering.start(
            message -> Answering.type(Integer.toString(free))))
        {
            Mouse.choose(itemOf(route, "route.ui.menuChangeRouteId",
                "the route's right-click menu has no Change Route ID"));

            assertTrue(answering.awaitAsked(1, 10000), "Change Route ID asked nothing");

            assertEquals(answering.asked().get(0), I18n.t("route.ui.promptEnterNewRouteId"));

            assertTrue(until(() -> model.getRouteId(route) == free, 10000), "the route's id is "
                + model.getRouteId(route) + " after " + free + " was typed");

            Components.settle();

            assertEquals(answering.asked().size(), 1, "Change Route ID to a free id said more: " + answering.asked());
        }
        finally
        {
            Mouse.closeMenus();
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

        try (Answering answering = Answering.start(
            message -> Answering.type(Integer.toString(taken))))
        {
            Mouse.choose(itemOf(route, "route.ui.menuChangeRouteId",
                "the route's right-click menu has no Change Route ID"));

            assertTrue(answering.awaitAsked(2, 10000), "Change Route ID to a taken id did not say so: "
                + answering.asked());

            assertEquals(answering.asked().get(1), I18n.t("route.ui.errorDuplicateRouteId"));
        }
        finally
        {
            Mouse.closeMenus();
        }

        assertEquals(model.getRouteId(route), was, "the route lost its id to a refused change");
        assertEquals(model.getRouteId(other), taken, "the other route lost its id");
    }

    /**
     * Change Route ID, answered with text that is no number, 0 or a negative number (OB-653), says the id must be a
     * positive integer and leaves the route its own id.
     *
     * MUTATION: in `RouteListPanel.changeRouteId`, `route.ui.errorIdMustBePositiveInteger` to
     * `route.ui.errorDuplicateRouteId`, or take out the check for a number under 1.
     */
    @Test
    public void testChangeRouteIdToTextSaysItMustBeANumberAndKeepsTheId() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "keeps its id for text", 250);

        final int was = model.getRouteId(route);

        for (String typed : new String[] {"abc", "0", "-94713"})
        {
            try (Answering answering = Answering.start(message -> Answering.type(typed)))
            {
                SwingUtilities.invokeLater(() -> Narrowed.changeRouteId(ui.routeListPanel(), route));

                assertTrue(answering.awaitAsked(2, 10000), "Change Route ID to " + typed + " did not say so: "
                    + answering.asked());

                assertEquals(answering.asked().get(1),
                    I18n.t("route.ui.errorIdMustBePositiveInteger"));
            }

            assertEquals(model.getRouteId(route), was, "the route lost its id to " + typed);
        }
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

        try (Answering answering = answeringPressing("ui.yes"))
        {
            Mouse.choose(itemOf(route, "route.ui.menuDeleteRoute", "the route's right-click menu has no Delete Route"));

            assertTrue(answering.awaitAsked(1, 10000), "Delete Route asked nothing");

            assertEquals(answering.asked().get(0), I18n.f("route.ui.confirmDeleteRouteWithCallers",
                route, 1), "the question does not say that one route runs it");

            assertTrue(until(() -> model.getRoute(route) == null, 10000), "Delete Route answered Yes left the route");

            assertTrue(until(() -> RouteListDoors.cellOf(ui, route) == null, 10000), "the deleted route is"
                + " still in the list");
        }
        finally
        {
            Mouse.closeMenus();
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
     * MUTATION: in `RouteListPanel.deleteRoute`, delete whatever the question gives.
     */
    @Test
    public void testDeleteRouteAnsweredNoKeepsIt() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "not deleted", 246);
        final String caller = aCallingRoute(PREFIX + "runs the kept", route);

        try (Answering answering = answeringPressing("ui.no"))
        {
            Mouse.choose(itemOf(route, "route.ui.menuDeleteRoute", "the route's right-click menu has no Delete Route"));

            assertTrue(answering.awaitAsked(1, 10000), "Delete Route asked nothing");

            Components.settle();
        }
        finally
        {
            Mouse.closeMenus();
        }

        assertNotNull(model.getRoute(route), "Delete Route answered No removed the route");

        assertEquals(model.routesCalling(route), Arrays.asList(caller), "Delete Route answered No took the"
            + " route out of the route that runs it");
    }

    /**
     * Enable Automatic Firing from the right-click menu arms the route, and the station reporting its sensor clear then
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
            Mouse.choose(itemOf(route, "route.ui.menuEnableAutoExecution",
                "the right-click menu of a route with a sensor has no Enable Automatic Firing"));

            assertTrue(until(() -> armed(route, true), 10000),
                "Enable Automatic Firing did not arm the route");

            // Its monitor on the sensor before the station reports it, or the report comes too soon to be heard
            assertTrue(until(() -> RouteMonitor.watching(model.getRoute(route)), 10000),
                "Enable Automatic Firing armed the route and nothing is watching its sensor");

            pulse(sensor);

            assertTrue(until(() -> switched(248), 10000), "the station reported the armed route's sensor clear then"
                + " made, and the route did not run");
        }
        finally
        {
            Mouse.closeMenus();

            disarm(route);
        }
    }

    /**
     * Disable Automatic Firing from the right-click menu disarms the route: the station reporting its sensor clear then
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
            assertTrue(until(() -> RouteMonitor.watching(model.getRoute(route)), 10000),
                "precondition: the armed route is not watching its sensor");

            Mouse.choose(itemOf(route, "route.ui.menuDisableAutoExecution",
                "the right-click menu of an armed route has no Disable Automatic Firing"));

            assertTrue(until(() -> armed(route, false), 10000),
                "Disable Automatic Firing did not disarm the route");

            pulse(sensor);

            assertFalse(until(() -> switched(249), Locomotive.FEEDBACK_DURATION_THRESHOLD * 5L),
                "the station reported the disarmed route's sensor clear then made, and the route ran");
        }
        finally
        {
            Mouse.closeMenus();

            disarm(route);
        }
    }

    /**
     * Enable Automatic Firing on a route with no sensor is refused, saying a sensor is required, and the route stays
     * disabled.
     *
     * MUTATION: in `RouteListPanel.enableOrDisableRoute`, `if (!enable || r.hasS88())` to `if (true)`.
     */
    @Test
    public void testEnableAutoExecutionWithoutASensorIsRefused() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "no sensor to arm", 251);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Narrowed.enableOrDisableRoute(ui.routeListPanel(), route, true);

            assertTrue(answering.awaitAsked(1, 10000), "Enable Automatic Firing on a route with no sensor said nothing");

            assertEquals(answering.asked().get(0), I18n.f("route.ui.errorS88RequiredForAutoFire",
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
        aRoute(name, 0, false, RouteCommand.RouteCommandRoute(called));

        assertEquals(model.routesCalling(called), Arrays.asList(name), "precondition: the route does not run "
            + called);

        return name;
    }

    /** A route switching one accessory on, triggered by a sensor the station has reported clear, armed or not. */
    private static String aSensorRoute(String name, int sensor, boolean armed, int address) throws Exception
    {
        model.receiveMessage(Packets.s88(sensor, false));

        assertTrue(until(() -> model.isFeedbackSet(Integer.toString(sensor))
            && !model.getFeedbackState(Integer.toString(sensor)), 5000), "precondition: the sensor is not known, or not"
            + " clear");

        model.setAccessoryState(address, Accessory.accessoryDecoderType.MM2, false);

        aRoute(name, sensor, armed, turning(address));

        assertEquals(model.getRoute(name).isEnabled(), armed, "precondition: the route is not as armed as asked");

        assertFalse(switched(address), "precondition: the accessory is switched before the route runs");

        return name;
    }

    /**
     * A route of these commands, the one of that name replaced, triggered by a sensor (0 for none) reported clear then
     * made, armed or not, and put in the list.
     */
    private static String aRoute(String name, int sensor, boolean armed, RouteCommand... commands) throws Exception
    {
        if (model.getRoute(name) != null) model.deleteRoute(name);

        assertTrue(model.newRoute(name, new ArrayList<>(Arrays.asList(commands)), sensor,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, armed, null), "precondition: the route " + name
            + " was not made");

        RouteListDoors.refresh(ui);

        return name;
    }

    /** The command that switches an MM2 accessory on. */
    private static RouteCommand turning(int address)
    {
        return RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true);
    }

    /** The station reports the sensor clear, then made, each held long enough to count. */
    private static void pulse(int sensor) throws InterruptedException
    {
        for (boolean made : new boolean[] {false, true})
        {
            Thread.sleep(Locomotive.FEEDBACK_DURATION_THRESHOLD * 2L);

            model.receiveMessage(Packets.s88(sensor, made));
        }
    }

    /** Leaves no route watching a sensor for the rest of the class. */
    private static void disarm(String route)
    {
        if (model.getRoute(route) != null) model.deleteRoute(route);
    }

    /** The button the first question asked starts on. */
    private static String startsOn(Answering answering)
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
            Window editor = RouteListDoors.edit(ui, route);

            renameElsewhere(route, renamed);

            try (Answering answering = answeringPressing("ui.yes"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the rename");

                assertEquals(answering.asked().get(0), I18n.f("route.ui.confirmRouteRenamed", route,
                    renamed));

                assertEquals(startsOn(answering), I18n.t("ui.no"),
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
            RouteEditing.closeEditors();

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
            Window editor = RouteListDoors.edit(ui, route);

            renameElsewhere(route, renamed);

            final String before = model.getRoute(renamed).toCSV();

            try (Answering answering = answeringPressing("ui.no"))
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
            RouteEditing.closeEditors();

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
            Window editor = RouteListDoors.edit(ui, route);

            model.deleteRoute(route);

            try (Answering answering = answeringPressing("ui.yes"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the deleted route");

                assertEquals(answering.asked().get(0), I18n.f("route.ui.confirmRouteGoneSaveAsNew",
                    route));

                assertEquals(startsOn(answering), I18n.t("ui.yes"),
                    "the deleted route's question does not start on Yes");

                assertTrue(until(() -> model.getRoute(route) != null, 10000), "Save answered Yes did not add the route"
                    + " back");
            }

            assertEquals(model.getRoute(route).toCSV(), commands, "the route added back is not what the editor showed");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A save the route list will not take says so by the name it was saving, and leaves the editor open and the route as it
     * was: over a route that is running, over one renamed elsewhere that is running, and of a gone route whose name another
     * route has taken since.
     *
     * MUTATION: in `RouteEditorWindow.written`, leave out the message, name `was` in it, or return true after it; or in
     * `onSave`, take `if (...) return;` off any of the three; and this fails.
     */
    @Test
    public void testASaveTheRouteListRefusesIsSaidAndLeavesTheEditorOpen() throws Exception
    {
        for (String moved : new String[] {"", "renamed", "gone"})
        {
            final String route = aQuickRoute(PREFIX + "editor refused", 246);
            final String saving = moved.equals("renamed") ? route + " elsewhere" : route;
            final String refused = I18n.f("route.ui.errorEditRouteFailed", saving);

            try
            {
                Window editor = RouteListDoors.edit(ui, route);

                if (moved.equals("renamed")) renameElsewhere(route, saving);

                if (moved.equals("gone"))
                {
                    model.deleteRoute(route);

                    assertTrue(model.newRoute(route, 99246, new ArrayList<>(Arrays.asList(turning(247))), 0,
                        MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null), "precondition: the name was not taken");
                }
                else assertTrue(model.getRoute(saving).setExecuting(), "precondition: the route is not running");

                final String before = model.getRoute(saving).toCSV();
                final int id = model.getRouteId(saving);

                try (Answering answering = Answering.start(message -> message.equals(refused) ? null
                    : Answering.press(I18n.t("ui.yes"))))
                {
                    Components.press(Components.withText(editor, I18n.t("route.ui.frameSave")));

                    assertTrue(until(() -> answering.asked().contains(refused), 10000), "a refused save said nothing ("
                        + moved + "): " + answering.asked());

                    assertEquals(answering.asked().size(), moved.isEmpty() ? 1 : 2, "the questions of a refused save ("
                        + moved + "): " + answering.asked());
                }

                Components.settle();

                assertTrue(editor.isShowing(), "a refused save closed the editor (" + moved + ")");
                assertEquals(model.getRoute(saving).toCSV(), before, "a refused save changed the route (" + moved + ")");
                assertEquals(model.getRouteId(saving), id, "a refused save gave the route another id (" + moved + ")");
            }
            finally
            {
                if (model.getRoute(saving) != null) model.getRoute(saving).stopExecuting();

                RouteEditing.closeEditors();
                disarm(saving);
                disarm(route);
            }
        }
    }

    /**
     * The route's own settings each count as a change: typed into the editor (name, sensor, trigger, Fire
     * Automatically), the editor holds unsaved work until it is put back; saved elsewhere (sensor, trigger, Fire Automatically),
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
            final RouteEditorWindow editor = (RouteEditorWindow) RouteListDoors.edit(ui, route);

            assertFalse(Components.onTheEventThread(editor::hasUnsavedWork), "precondition: the route opens unsaved");

            final JTextField name = RouteEditing.nameField(editor);
            final JTextField s88 = RouteEditing.sensorField(editor);
            final JComboBox<?> trigger = RouteEditing.triggerBox(editor);
            final AbstractButton enabled = RouteEditing.automaticBox(editor);

            final String[] was = Components.onTheEventThread(() -> new String[] {name.getText(), s88.getText()});
            final int triggerWas = Components.onTheEventThread(trigger::getSelectedIndex);

            String[] fields = {"name", "sensor", "trigger", "Fire Automatically"};

            for (int i = 0; i < fields.length; i++)
            {
                final int which = i;

                for (boolean typed : new boolean[] {true, false})
                {
                    Components.run(() ->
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
            RouteEditing.closeEditors();
        }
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
            Window editor = RouteListDoors.edit(ui, route);

            // Changed elsewhere: another accessory added to it
            List<RouteCommand> other = new ArrayList<>(model.getRoute(route).getRoute());

            other.add(RouteCommand.RouteCommandAccessory(247, Accessory.accessoryDecoderType.MM2, true));

            assertTrue(model.editRoute(route, route, other, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
                "precondition: the route could not be changed elsewhere");

            final String theirs = model.getRoute(route).toCSV();

            try (Answering answering = answeringPressing("ui.no"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameSave",
                    "Save asked nothing about the change made elsewhere");

                assertEquals(answering.asked().get(0), I18n.f(
                    "route.ui.confirmRouteChangedUnderneath", route));

                assertEquals(startsOn(answering), I18n.t("ui.no"),
                    "the changed route's question does not start on No");

                Components.settle();
            }

            assertEquals(model.getRoute(route).toCSV(), theirs, "Save answered No wrote over the change made elsewhere");

            assertTrue(editor.isShowing(), "Save answered No closed the editor");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Cancel over a change typed into the editor asks first, and No keeps the editor and what was typed.
     *
     * MUTATION: in `RouteEditorWindow.closeIfThrowingNothingAway`, `dispose()` whatever the question gives.
     */
    @Test
    public void testCancelOverATypedChangeAnsweredNoKeepsTheEditor() throws Exception
    {
        final String route = aQuickRoute(PREFIX + "editor cancel", 246);

        try
        {
            Window editor = RouteListDoors.edit(ui, route);

            final JTextField name = RouteEditing.nameField((RouteEditorWindow) editor);

            RouteEditing.typeInto(name, route + " typed");

            try (Answering answering = answeringPressing("ui.no"))
            {
                pressAndAwaitAQuestion(answering, editor, "route.ui.frameCancel",
                    "Cancel over a typed change asked nothing");

                assertEquals(answering.asked().get(0), I18n.t("route.ui.confirmDiscardChanges"));

                Components.settle();
            }

            assertTrue(editor.isShowing(), "Cancel answered No closed the editor");

            assertEquals(Components.onTheEventThread(name::getText), route + " typed", "Cancel answered No"
                + " threw away what was typed");

            assertNotNull(model.getRoute(route), "Cancel saved the typed name");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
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
    private static Answering answeringPressing(String buttonKey)
    {
        return Answering.start(message -> Answering.press(I18n.t(buttonKey)));
    }

    /** Presses the editor's button the key labels, and asserts the answerer was asked a question. */
    private static void pressAndAwaitAQuestion(Answering answering, Window editor, String buttonKey,
        String nothingAsked) throws Exception
    {
        Components.press(Components.withText(editor, I18n.t(buttonKey)));

        assertTrue(answering.awaitAsked(1, 10000), nothingAsked);
    }

    /** The button of the window this bundle key names, or null. */
    private static AbstractButton button(String key)
    {
        return Components.withText(ui, I18n.t(key));
    }

    /** An item of the route's right-click menu, opened for it; `missing` is what broke when the menu has none. */
    private static JMenuItem itemOf(String route, String key, String missing)
    {
        AbstractButton item = Components.withText(RouteListDoors.rightClick(ui, route), I18n.t(key));

        assertNotNull(item, missing);

        return (JMenuItem) item;
    }

    /** Puts another tab in front of the route list's, as when the user is driving. */
    private static void bringTheFirstTabForward(JTable routes)
    {
        Components.run(() -> ((JTabbedPane) SwingUtilities.getAncestorOfClass(JTabbedPane.class, routes))
            .setSelectedIndex(0));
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
            Rectangle cell = RouteListDoors.cellOf(ui, name);

            assertNotNull(cell, "precondition: " + name + " is not in the route list");

            Object picked = pointerOver(cell.x + 6, (int) cell.getCenterY());

            assertNotNull(picked, "the pointer is on the cell of " + name + " and no route is under it");
            assertEquals(((Route) picked).getName(), name,
                "the pointer is on the cell of " + name + " and another route is under it");
        }

        assertNull(pointerOver(-5, -5), "the pointer is off the list and a route is under it");
    }

    private static Object pointerOver(final int x, final int y)
    {
        return Components.onTheEventThread(() -> Narrowed.getRouteAtCursor(ui.routeListPanel(), pointerAt(x, y)));
    }

    /** The pointer moving over the route list at this point. */
    private static MouseEvent pointerAt(int x, int y)
    {
        return new MouseEvent(RouteListDoors.table(ui), MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0,
            false);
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

        String was = TrainControlUI.getPrefs().get(Preference.ROUTES_BY_NAME.key, null);

        final AbstractButton sortByName = button("ui.main.sortByName");
        final AbstractButton sortByID = button("ui.main.sortByRouteID");

        final AbstractButton shown = Components.onTheEventThread(sortByName::isSelected) ? sortByName : sortByID;

        try
        {
            for (boolean byName : new boolean[] {true, false})
            {
                Components.run((byName ? sortByName : sortByID)::doClick);

                List<String> names = new ArrayList<>(model.getRouteList());

                if (byName) Collections.sort(names);

                final List<String> expected = new ArrayList<>();

                for (String route : names) expected.add(byName ? route : model.getRouteId(route) + ". " + route);

                assertTrue(until(() -> RouteListDoors.labels(ui).equals(expected), 5000), (byName ? "Sort by Name"
                    : "Sort by ID") + " lists the routes as " + RouteListDoors.labels(ui) + ", not as " + expected);
            }
        }
        finally
        {
            // The choice shown before, pressed again, so the window and the store agree for later claims
            Components.run(shown::doClick);

            if (was == null) TrainControlUI.getPrefs().remove(Preference.ROUTES_BY_NAME.key);
            else TrainControlUI.getPrefs().put(Preference.ROUTES_BY_NAME.key, was);

            RouteListDoors.refresh(ui);
        }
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

                RouteListDoors.rightClick(ui, route);

                // Still open once everything the click set off has run: a menu shown and then closed is gone too
                Components.settle();
                Components.settle();

                JPopupMenu open = Components.popupShowing();

                assertNotNull(open, "the route's menu opened and closed again with the power " + (powerOff ? "off"
                    : "on"));

                assertNotNull(Components.withText(open, I18n.t("route.ui.menuExecute")),
                    "the menu that stayed open is not the route's");

                Mouse.closeMenus();
            }
        }
        finally
        {
            thePowerIs(true);
            Mouse.closeMenus();
        }
    }

    /** The background the list paints a route's cell with. */
    private static Color backgroundOf(String route)
    {
        return RouteListDoors.drawn(ui, route, Component::getBackground);
    }

    /**
     * A route switching these MM2 accessories on at once, each switched off first so the route has something to change;
     * the power on, so a row click asks rather than opening the editor.  An application route, unlocked with a local
     * id, so Delete Route and the editor's Save start no sync with the station (FR-136); a claim moved onto a station's
     * route would leave that sync running into the next claim.
     */
    private static String aQuickRoute(String name, int... addresses) throws Exception
    {
        for (int address : addresses) model.setAccessoryState(address, Accessory.accessoryDecoderType.MM2, false);

        if (!model.getPowerState()) model.go();

        assertTrue(until(() -> model.getPowerState(), 5000), "precondition: the power is off");

        aRoute(name, 0, false, Arrays.stream(addresses).mapToObj(address -> turning(address))
            .toArray(RouteCommand[]::new));

        for (int address : addresses)
        {
            assertFalse(switched(address), "precondition: accessory " + address + " is switched before the route runs");
        }

        return name;
    }

    /** Waits until the route has ended and its mark has stopped, so the next claim starts with nothing running. */
    private static void theRouteIsOver(String route)
    {
        assertTrue(until(() -> !model.getRoute(route).isExecuting() && !RouteListDoors.aMarkIsTurning(ui), 10000),
            "the route " + route + " never ended");
    }

    private static boolean switched(int address)
    {
        return model.getAccessoryState(address, Accessory.accessoryDecoderType.MM2);
    }

    /** How many accessory commands the railway was sent since a mark. */
    private static int accessoryCommandsSince(WireRecorder wire, int mark)
    {
        int seen = 0;

        for (String line : wire.since(mark))
        {
            if (line.contains("Type: Accessory")) seen++;
        }

        return seen;
    }

    /** A route of this many commands with half a second between them, put in the list. */
    private static String aSlowRoute(String name, int commands) throws Exception
    {
        RouteCommand[] list = new RouteCommand[commands];

        for (int i = 0; i < commands; i++)
        {
            list[i] = turning(246 + i);
            list[i].setDelay(500);
        }

        return aRoute(name, 0, false, list);
    }

    /** The list's cell for a route, as the renderer paints it at the size a cell has. */
    private static BufferedImage pictureOf(String route)
    {
        return RouteListDoors.drawn(ui, route, cell ->
        {
            cell.setSize(CELL_W, CELL_H);

            return Rendered.onWhite(cell, CELL_W, CELL_H);
        });
    }

    /**
     * Whether the strip of cell just left of the play button holds the mark's gray, which a short name never reaches.
     */
    private static boolean markOf(String route)
    {
        return Pixels.count(pictureOf(route).getSubimage(PLAY.x - 24, 0, 24, CELL_H), rgb ->
        {
            int r = (rgb >> 16) & 0xff, g = (rgb >> 8) & 0xff, b = rgb & 0xff;

            return r < 140 && Math.abs(r - g) < 12 && Math.abs(r - b) < 12;
        }) >= 8;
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
     * The main window's tooltips come from the bundle and name keys as Ctrl (OB-789).  The page list's and the page tabs'
     * were English in every language, and the bulk buttons did not say what they turn on.
     *
     * MUTATION: in the `TrainControlUI` constructor, drop the line that sets one of the first two tooltips, or the one
     * that replaces "Control" in the function buttons', and this fails.
     */
    @Test
    public void testTheMainWindowsTooltipsComeFromTheBundle() throws Exception
    {
        // With no routes the bulk buttons say that instead
        aRoute(PREFIX + "tooltips", 0, false, turning(248));
        Components.drain(2);

        String[][] tips =
        {
            { "LayoutList", "ui.main.tooltip.pageMinusPlus" }, { "locKeyTabs", "ui.main.tooltip.locPageKeys" },
            { "BulkEnable", "ui.main.tooltip.bulkEnable" }, { "BulkDisable", "ui.main.tooltip.bulkDisable" }
        };

        for (String[] tip : tips)
        {
            assertEquals(((JComponent) Reflect.get(TrainControlUI.class, ui, tip[0])).getToolTipText(), I18n.t(tip[1]), tip[0]);
        }

        List<String> old = new ArrayList<>();

        for (JComponent shown : Components.all(ui, JComponent.class, c -> c.getToolTipText() != null))
        {
            if (shown.getToolTipText().matches("(?s).*\\bControl ?[-+].*")) old.add(shown.getToolTipText());
        }

        assertTrue(old.isEmpty(), "tooltips that say Control: " + old);
    }
}
