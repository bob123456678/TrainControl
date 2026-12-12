package ui;

import javax.swing.JPopupMenu;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AskingWindows;
import support.Components;
import support.Mouse;
import support.Reflect;
import support.RouteEditing;
import support.RouteListDoors;

/**
 * A route square's right-click menu on the main window's track diagram: its Edit Route opens the square's route in the
 * route editor, with or without an autonomy setup and Autonomy Controls (FR-336).
 */
public class testTheRouteSquaresMenu extends support.LiveSnapshotWindow
{
    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        opened(AskingWindows.openRailway("live-snapshot", null));
    }

    /**
     * Edit Route on a route square's menu on the track diagram opens that square's route in the route editor, as the
     * Routes tab's does (FR-336), through its door: a second one says only one route editor may be open.
     *
     * MUTATION: drop the action listener in `DiagramAutonomyContextMenu.addRouteItem`, and this fails.
     * MUTATION: open `RouteEditorWindow` directly in `DiagramAutonomyContextMenu.addRouteItem`, and this fails.
     */
    @Test
    public void testEditRouteOnARouteSquaresMenuOpensItsRoute() throws Exception
    {
        editRouteOpensIt(aRouteSquareOnTheMainWindow(true), 0, "with the setup loaded");
    }

    /**
     * On a route square whose ID no route has, Edit Route is grayed and says why (FR-336).
     *
     * MUTATION: drop `edit.setEnabled(route != null)` in `DiagramAutonomyContextMenu.addRouteItem`, and this fails.
     */
    @Test
    public void testEditRouteIsGrayedWithWhyOnASquareWithNoRoute() throws Exception
    {
        LayoutLabel square = aRouteSquareOnTheMainWindow(false);
        javax.swing.JMenuItem edit = editRouteOn(square);

        assertFalse(edit.isEnabled(), "Edit Route is offered on a square whose ID no route has");

        String why = I18n.f("layout.ui.tooltipNoRouteWithId", "" + square.getComponent().getAddress());

        assertTrue(edit.getToolTipText() != null && edit.getToolTipText().contains(why),
            "the grayed Edit Route does not say why: " + edit.getToolTipText());
        Mouse.closeMenus();
    }

    /**
     * With no autonomy setup loaded, a route square's right-click opens a menu with only its heading and Edit Route,
     * which opens the route (D434).
     *
     * MUTATION: in `DiagramAutonomyContextMenu.showFor`, return for every square when `routeOnly`, and this fails.
     */
    @Test
    public void testWithNoSetupLoadedARouteSquareStillOffersEditRoute() throws Exception
    {
        LayoutLabel square = aRouteSquareOnTheMainWindow(true);

        unloadTheSetup();
        editRouteOpensIt(square, 2, "with no setup loaded");
    }

    /**
     * With no autonomy setup loaded, any other square's menu stays closed (OB-307).
     *
     * MUTATION: make `routeOnly` false in `DiagramAutonomyContextMenu.showFor`, and this fails.
     */
    @Test
    public void testWithNoSetupLoadedAPlainSquareOpensNoMenu() throws Exception
    {
        unloadTheSetup();
        assertNull(Mouse.rightClick(aPlainSquare(), 3000), "a plain square's menu opened with no setup loaded");
    }

    /**
     * With Autonomy Controls unticked, a route square's right-click opens only its heading and Edit Route, which opens
     * the route (FR-336; Adam: "right clicking route icons should show the menu with just that edit option").
     *
     * MUTATION: drop the Autonomy Controls test from `routeOnly` in `DiagramAutonomyContextMenu.showFor`, and this fails.
     */
    @Test
    public void testWithAutonomyControlsUntickedARouteSquareOffersOnlyEditRoute() throws Exception
    {
        LayoutLabel square = aRouteSquareOnTheMainWindow(true);

        untickTheAutonomyControls();
        editRouteOpensIt(square, 2, "with Autonomy Controls unticked");
    }

    /**
     * With Autonomy Controls unticked, any other square keeps its whole menu.
     *
     * MUTATION: drop `route &&` from `routeOnly` in `DiagramAutonomyContextMenu.showFor`, and this fails.
     */
    @Test
    public void testWithAutonomyControlsUntickedAPlainSquareKeepsItsMenu() throws Exception
    {
        untickTheAutonomyControls();

        JPopupMenu menu = Mouse.rightClick(aPlainSquare(), PATIENCE_MS);

        assertNotNull(menu, "a plain square's menu did not open with Autonomy Controls unticked");
        AskingWindows.itemOf(menu, I18n.t("autosetup.ui.menuAutonomySetup"));
        Mouse.closeMenus();
    }

    /**
     * The square's Edit Route opens its route, asking nothing, and a second one says only one route editor may be open:
     * the Routes tab's door.  With `items` above zero, the menu holds that many (its heading and Edit Route).
     */
    private void editRouteOpensIt(LayoutLabel square, int items, String when) throws Exception
    {
        String name = model.getRoute(square.getComponent().getAddress()).getName();
        String title = I18n.f("route.ui.dialogEditRouteWithId", name, model.getRouteId(name));
        JPopupMenu menu = Mouse.rightClick(square, PATIENCE_MS);

        assertNotNull(menu, "a route square's menu did not open " + when);
        if (items > 0) assertEquals(menu.getSubElements().length, items, "the menu holds more than it should " + when);

        try (Answering answering = Answering.start(message -> null))
        {
            Mouse.choose(AskingWindows.itemOf(menu, I18n.t("route.ui.menuEditRoute")));
            assertTrue(Components.waitFor(() -> RouteListDoors.editorsTitled(title) == 1, PATIENCE_MS),
                "Edit Route opened no editor on " + name + " " + when);
            assertEquals(answering.asked().toString(), "[]", "Edit Route on the route square asked something");
            Mouse.choose(editRouteOn(square));
            assertTrue(Components.waitFor(() -> answering.asked().contains(
                I18n.t("route.ui.errorOnlyOneRouteEditorAllowed")), PATIENCE_MS),
                "a second Edit Route did not say only one route editor may be open: " + answering.asked());
            assertEquals(RouteListDoors.editorsTitled(title), 1, "a second Edit Route opened a second editor");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /** A square on the main window that is neither a route nor a link. */
    private LayoutLabel aPlainSquare()
    {
        LayoutLabel plain = Components.find(ui, LayoutLabel.class, label -> label.isShowing()
            && label.getComponent() != null && !label.getComponent().isRoute() && !label.getComponent().isLink());

        assertNotNull(plain, "precondition: the main window shows no plain square");

        return plain;
    }

    /** Unticks Autonomy Controls above the track diagram, as the user does. */
    private void untickTheAutonomyControls() throws Exception
    {
        org.traincontrol.gui.autonomy.AutonomyOverlayToggle strip = (org.traincontrol.gui.autonomy.AutonomyOverlayToggle)
            Reflect.get(TrainControlUI.class, ui, "autonomyOverlayToggle");
        javax.swing.JCheckBox box = (javax.swing.JCheckBox)
            Reflect.get(org.traincontrol.gui.autonomy.AutonomyOverlayToggle.class, strip, "show");

        Components.press(box);
        Components.settle();
        assertFalse(box.isSelected(), "precondition: Autonomy Controls is still ticked");
    }

    /** Unloads the autonomy setup, as a fresh layout has none. */
    private void unloadTheSetup() throws Exception
    {
        Components.settle();
        Reflect.field(org.traincontrol.gui.autonomy.AutonomyRun.class, "activeDiagramConfiguration").set(support.Reflect.run(ui), null);
        assertFalse(ui.isAutonomyLoaded(), "precondition: the setup is still loaded");
    }

    /** Edit Route on the square's right-click menu. */
    private static javax.swing.JMenuItem editRouteOn(LayoutLabel square)
    {
        JPopupMenu menu = Mouse.rightClick(square, PATIENCE_MS);

        assertNotNull(menu, "the route square's menu did not open");

        return AskingWindows.itemOf(menu, I18n.t("route.ui.menuEditRoute"));
    }

    /** The first route square the main window shows, its ID given a route, or taken from it, as asked. */
    private LayoutLabel aRouteSquareOnTheMainWindow(boolean routed) throws Exception
    {
        final LayoutLabel[] tile = new LayoutLabel[1];
        final java.util.function.BooleanSupplier found = () ->
        {
            tile[0] = Components.find(ui, LayoutLabel.class, label -> label.isShowing() && label.getComponent() != null
                && label.getComponent().isRoute());

            return tile[0] != null;
        };

        assertTrue(Components.waitFor(found, PATIENCE_MS), "precondition: the main window shows no route square");

        int id = tile[0].getComponent().getAddress();

        if (routed) giveARoute(id);
        else if (model.getRoute(id) != null) model.deleteRoute(model.getRoute(id).getName());

        Components.settle();
        assertTrue(Components.waitFor(found, PATIENCE_MS) && tile[0].getComponent().getAddress() == id,
            "precondition: the route square is gone");
        assertEquals(model.getRoute(id) != null, routed, "precondition: route " + id + " is not as asked");

        return tile[0];
    }
}
