package ui;

import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.LayoutLabel;
import org.traincontrol.gui.RouteEditorWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AskingWindows;
import support.Components;
import support.Mouse;
import support.Narrowed;
import support.Reflect;
import support.RouteEditing;
import support.RouteListDoors;

/**
 * What the track editor's doors have the main window say, said over the editor (OB-324): a layout index that cannot be
 * read at a page door; the same doors in the main window say it over the main window.  And the route editor opens over
 * an open editor, from its Open in Route Editor and from the Routes tab.
 */
public class testTheEditorsDoorsAskOverThem
{
    private static final String PAGE = "1 - Main";

    private static final String ROUTE = "OB-324 route";

    private static final long PATIENCE_MS = 20000;

    private support.LayoutSandbox sandbox;
    private MarklinControlStation model;
    private TrainControlUI ui;
    private LayoutEditor editor;
    private Process holding;
    private File letGo;

    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        AskingWindows.Railway opened = AskingWindows.openRailway("live-snapshot", null);

        sandbox = opened.sandbox;
        model = opened.model;
        ui = opened.ui;

        assertTrue(Components.waitFor(() -> model.getLayoutList().size() == 5, PATIENCE_MS),
            "precondition: the railway does not have its five pages: " + model.getLayoutList());

        Components.settle();
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        try
        {
            letTheIndexGo();

            AskingWindows.closeEveryDialog();

            if (model != null && model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);

            if (editor != null)
            {
                final LayoutEditor closing = editor;

                Components.onTheEventThread(() ->
                {
                    closing.dispose();

                    return null;
                });
            }

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                Components.onTheEventThread(() ->
                {
                    closing.dispose();

                    return null;
                });
            }

            if (model != null) model.stop();
        }
        finally
        {
            editor = null;
            ui = null;
            model = null;

            if (sandbox != null) sandbox.close();

            sandbox = null;
        }
    }

    private void openTheEditor() throws Exception
    {
        openTheEditor(false);
    }

    private void openTheEditor(boolean autonomy) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.openLayoutEditor(PAGE, autonomy, null);

            return null;
        });

        assertTrue(Components.waitFor(() ->
        {
            for (java.awt.Frame frame : java.awt.Frame.getFrames())
            {
                if (frame instanceof LayoutEditor && frame.isShowing()) editor = (LayoutEditor) frame;
            }

            return editor != null;
        }, PATIENCE_MS), "the track editor did not open");

        Components.settle();
    }

    /** A route for the page's first route tile, whose square the editor shows. */
    private LayoutLabel aRouteTileInTheEditor() throws Exception
    {
        final LayoutLabel[] tile = new LayoutLabel[1];

        assertTrue(Components.waitFor(() ->
        {
            tile[0] = Components.find(editor, LayoutLabel.class,
                label -> label.isShowing() && editor.getGridX(label) >= 0 && label.getComponent() != null
                    && label.getComponent().isRoute());

            return tile[0] != null;
        }, PATIENCE_MS), "precondition: the page has no route tile");

        giveARoute(tile[0].getComponent().getAddress());

        return tile[0];
    }

    /** Adds a route with this ID unless there is one. */
    private void giveARoute(int id)
    {
        if (model.getRoute(id) != null) return;

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(ROUTE, id, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route was not added");
    }

    /**
     * Open in Route Editor opens the route over the open track editor, with nothing said (Adam: "Allow the route editor
     * while the autonomy editor is open, since the other order already works; Open in Route Editor... then works
     * too.").  Renamed and saved there, the square's menu then opens it under its new name: the editor's square follows.
     *
     * MUTATION: put `refuseWhileEditorOpen(askedFrom)` back at the top of `RouteListPanel.editRoute`, and this fails.
     */
    @Test
    public void testOpenInRouteEditorOpensOverTheEditor() throws Exception
    {
        openTheEditor(false);

        LayoutLabel tile = aRouteTileInTheEditor();
        String name = model.getRoute(tile.getComponent().getAddress()).getName();
        String renamed = name + " renamed";

        try (Answering answering = Answering.start(message -> null))
        {
            for (String called : new String[] {name, renamed})
            {
                JPopupMenu menu = Mouse.rightClick(tile, PATIENCE_MS);

                assertNotNull(menu, "the square's menu did not open");
                Mouse.choose(AskingWindows.itemOf(menu, I18n.t("layout.ui.openInRouteEditor")));
                assertTrue(Components.waitFor(() -> RouteListDoors.editorsTitled(I18n.f("route.ui.dialogEditRouteWithId",
                    called, model.getRouteId(called))) == 1, PATIENCE_MS), "Open in Route Editor opened no editor on " + called);
                assertEquals(answering.asked().toString(), "[]", "Open in Route Editor said something over the track editor");

                RouteEditorWindow frame = RouteEditing.editorShowing();

                if (called.equals(name))
                {
                    RouteEditing.typeInto(RouteEditing.beside(frame, "route.ui.frameName", JTextField.class), renamed);
                    assertEquals(RouteEditing.save(frame), "[]", "Save asked something");
                }
            }
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Edit Route on the Routes tab opens the route editor with the track editor open, saying nothing.
     *
     * MUTATION: put `if (this.ui.refuseWhileEditorOpen()) return;` back in `RouteListPanel.editRoute`'s worker, and this
     * fails.
     */
    @Test
    public void testEditRouteFromTheMainWindowOpensWithTheEditorOpen() throws Exception
    {
        openTheEditor(false);

        String name = model.getRoute(aRouteTileInTheEditor().getComponent().getAddress()).getName();

        try (Answering answering = Answering.start(message -> null))
        {
            RouteListDoors.edit(ui, name);
            Components.settle();

            assertEquals(answering.asked().toString(), "[]", "Edit Route said something with the track editor open");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Edit Route on a route square's menu on the track diagram opens that square's route in the route editor, as the
     * Routes tab's does (FR-336).
     *
     * MUTATION: drop the action listener in `DiagramAutonomyContextMenu.addRouteItem`, and this fails.
     */
    @Test
    public void testEditRouteOnARouteSquaresMenuOpensItsRoute() throws Exception
    {
        LayoutLabel square = aRouteSquareOnTheMainWindow(true);
        String name = model.getRoute(square.getComponent().getAddress()).getName();
        String title = I18n.f("route.ui.dialogEditRouteWithId", name, model.getRouteId(name));
        javax.swing.JMenuItem edit = editRouteOn(square);

        try (Answering answering = Answering.start(message -> null))
        {
            Mouse.choose(edit);
            assertTrue(Components.waitFor(() -> RouteListDoors.editorsTitled(title) == 1, PATIENCE_MS),
                "Edit Route opened no editor on " + name);
            assertEquals(answering.asked().toString(), "[]", "Edit Route on the route square asked something");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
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
        onlyEditRouteOpensIt(square, "with no setup loaded");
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

        LayoutLabel plain = Components.find(ui, LayoutLabel.class, label -> label.isShowing()
            && label.getComponent() != null && !label.getComponent().isRoute() && !label.getComponent().isLink());

        assertNotNull(plain, "precondition: the main window shows no plain square");
        assertNull(Mouse.rightClick(plain, 3000), "a plain square's menu opened with no setup loaded");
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
        onlyEditRouteOpensIt(square, "with Autonomy Controls unticked");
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

        LayoutLabel plain = Components.find(ui, LayoutLabel.class, label -> label.isShowing()
            && label.getComponent() != null && !label.getComponent().isRoute() && !label.getComponent().isLink());
        JPopupMenu menu = Mouse.rightClick(plain, PATIENCE_MS);

        assertNotNull(menu, "a plain square's menu did not open with Autonomy Controls unticked");
        AskingWindows.itemOf(menu, I18n.t("autosetup.ui.menuAutonomySetup"));
        Mouse.closeMenus();
    }

    /**
     * The square's Edit Route goes through the Routes tab's door, so its one-editor rule holds: a second Edit Route
     * while the route editor is open says so and opens no second one.
     *
     * MUTATION: open `RouteEditorWindow` directly in `DiagramAutonomyContextMenu.addRouteItem`, and this fails.
     */
    @Test
    public void testEditRouteOnARouteSquareKeepsTheOneRouteEditorRule() throws Exception
    {
        LayoutLabel square = aRouteSquareOnTheMainWindow(true);
        String name = model.getRoute(square.getComponent().getAddress()).getName();
        String title = I18n.f("route.ui.dialogEditRouteWithId", name, model.getRouteId(name));

        try (Answering answering = Answering.start(message -> null))
        {
            Mouse.choose(editRouteOn(square));
            assertTrue(Components.waitFor(() -> RouteListDoors.editorsTitled(title) == 1, PATIENCE_MS),
                "Edit Route opened no editor on " + name);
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

    /** The square's menu holds only its heading and Edit Route, and Edit Route opens the square's route. */
    private void onlyEditRouteOpensIt(LayoutLabel square, String when)
    {
        String name = model.getRoute(square.getComponent().getAddress()).getName();
        String title = I18n.f("route.ui.dialogEditRouteWithId", name, model.getRouteId(name));
        JPopupMenu menu = Mouse.rightClick(square, PATIENCE_MS);

        assertNotNull(menu, "a route square's menu did not open " + when);
        assertEquals(menu.getSubElements().length, 2, "the menu holds more than its heading and Edit Route " + when);

        try
        {
            Mouse.choose(AskingWindows.itemOf(menu, I18n.t("route.ui.menuEditRoute")));
            assertTrue(Components.waitFor(() -> RouteListDoors.editorsTitled(title) == 1, PATIENCE_MS),
                "Edit Route opened no editor on " + name + " " + when);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /** Unticks Autonomy Controls above the track diagram, as the user does. */
    private void untickTheAutonomyControls() throws Exception
    {
        org.traincontrol.gui.AutonomyOverlayToggle strip = (org.traincontrol.gui.AutonomyOverlayToggle)
            Reflect.get(TrainControlUI.class, ui, "autonomyOverlayToggle");
        javax.swing.JCheckBox box = (javax.swing.JCheckBox)
            Reflect.get(org.traincontrol.gui.AutonomyOverlayToggle.class, strip, "show");

        Components.press(box);
        Components.settle();
        assertFalse(box.isSelected(), "precondition: Autonomy Controls is still ticked");
    }

    /** Unloads the autonomy setup, as a fresh layout has none. */
    private void unloadTheSetup() throws Exception
    {
        Components.settle();
        Reflect.field(TrainControlUI.class, "activeDiagramConfiguration").set(ui, null);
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

    /**
     * A route renamed and saved in the route editor while the autonomy editor is open keeps its new name, id and
     * commands through that editor's Save, and through its Cancel of a setup change: neither writes routes back.
     *
     * MUTATION: put `if (this.ui.refuseWhileEditorOpen()) return;` back in `RouteListPanel.editRoute`'s worker, and this
     * fails.
     */
    @Test
    public void testARouteSavedWhileTheAutonomyEditorIsOpenSurvivesItsSaveAndCancel() throws Exception
    {
        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));
        assertTrue(model.newRoute(ROUTE, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route was not added");
        Components.onTheEventThread(() -> { ui.routeListPanel().refreshRouteList(); return null; });
        Components.settle();

        int id = model.getRouteId(ROUTE);
        String called = ROUTE;

        try
        {
            for (boolean save : new boolean[] {true, false})
            {
                String renamed = ROUTE + (save ? " saved" : " canceled");

                openTheEditor(true);
                Components.onTheEventThread(() ->
                {
                    org.traincontrol.automationui.AutonomySession setup = ui.getAutonomySession();
                    setup.setPointProperty(setup.getReducer().getPoints().keySet().iterator().next(), "maxTrainLength", 7);
                    return null;
                });

                RouteEditorWindow frame = (RouteEditorWindow) RouteListDoors.edit(ui, called);

                RouteEditing.typeInto(RouteEditing.beside(frame, "route.ui.frameName", JTextField.class), renamed);
                assertEquals(RouteEditing.save(frame), "[]", "Save asked something");
                assertNotNull(model.getRoute(renamed), "precondition: the route editor did not save");
                List<RouteCommand> saved = new ArrayList<>(model.getRoute(renamed).getRoute());
                called = renamed;

                final LayoutEditor closing = editor;
                try (Answering answering = Answering.start(message -> null))
                {
                    Reflect.pressLater(LayoutEditor.class, closing,
                        save ? "saveButtonActionPerformed" : "cancelButtonActionPerformed");
                    assertTrue(Components.waitFor(() -> !closing.isDisplayable(), PATIENCE_MS), (save ? "Save" : "Cancel")
                        + " did not close the autonomy editor: " + answering.asked());
                    Components.settle();
                }

                editor = null;

                assertNotNull(model.getRoute(renamed), (save ? "Save" : "Cancel") + " lost the route's new name");
                assertEquals(model.getRouteId(renamed), id, (save ? "Save" : "Cancel") + " changed the route's id");
                assertEquals(model.getRoute(renamed).getRoute(), saved, (save ? "Save" : "Cancel") + " changed its commands");
                assertNull(model.getRoute(save ? ROUTE : ROUTE + " saved"), (save ? "Save" : "Cancel") + " put the old name back");
            }
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Change Route ID takes the route's squares on every page and the setup's activation list along, in memory and in
     * the files: the pages read again from their files still run the route (OB-577).
     *
     * MUTATION: leave out the `renumberRouteSquares` loop in `MarklinControlStation.changeRouteId`, and this fails.
     */
    @Test
    public void testChangeRouteIdTakesTheSquaresAndTheSetupAlong() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        List<String> squares = squaresOf(id);

        activate(id);

        int to = aFreeLocalRouteId();

        renumber(name, to);

        assertEquals(model.getAutoLayout().getActivateRouteIDs(), Collections.singletonList(to), "the railway's list");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "the setup on disk does not activate " + to);
        assertEquals(squaresOf(to), squares, "the route's squares did not follow it from " + id + " to " + to);

        model.refreshLayouts();

        assertEquals(squaresOf(to), squares, "the pages read again from their files lost the route at " + to);
    }

    /**
     * With the autonomy editor open, Change Route ID's new id survives that editor's Save and its Cancel of a setup
     * change: in the railway's activation list, every configuration on disk, the note a crash would revert to, and the
     * squares (OB-577).
     *
     * MUTATION: leave out `this.openEditor.routeRenumbered` in `TrainControlUI.routeRenumbered`, and this fails.
     */
    @Test
    public void testChangeRouteIdWithTheAutonomyEditorOpenSurvivesItsSaveAndCancel() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        List<String> squares = squaresOf(id);

        activate(id);

        // A second configuration activating it, which no fold of the railway reaches
        Components.onTheEventThread(() ->
        {
            ui.getAutonomySession().getStore().createConfiguration("Second", "Main");
            ui.getAutonomySession().getStore().save();
            return null;
        });

        assertEquals(activatedOnDisk("Second"), Collections.singletonList(id), "precondition: the second configuration");

        for (boolean save : new boolean[] {true, false})
        {
            String door = save ? "Save" : "Cancel";

            openTheEditor(true);
            Components.onTheEventThread(() ->
            {
                org.traincontrol.automationui.AutonomySession setup = ui.getAutonomySession();
                setup.setPointProperty(setup.getReducer().getPoints().keySet().iterator().next(), "maxTrainLength",
                    save ? 7 : 8);
                return null;
            });

            final int to = aFreeLocalRouteId();

            renumber(name, to);

            assertEquals(activatedInTheNote(), Arrays.asList(to, to), "the note a crash would revert to");

            final LayoutEditor closing = editor;
            try (Answering answering = Answering.start(message -> null))
            {
                Reflect.pressLater(LayoutEditor.class, closing,
                    save ? "saveButtonActionPerformed" : "cancelButtonActionPerformed");
                assertTrue(Components.waitFor(() -> !closing.isDisplayable(), PATIENCE_MS), door
                    + " did not close the autonomy editor: " + answering.asked());
                Components.settle();
            }

            editor = null;

            Components.waitFor(() -> model.hasAutoLayout()
                && model.getAutoLayout().getActivateRouteIDs().equals(Collections.singletonList(to))
                && squaresOf(to).equals(squares), PATIENCE_MS);

            assertEquals(model.getAutoLayout().getActivateRouteIDs(), Collections.singletonList(to), door
                + " put another list on the railway");
            assertEquals(activatedOnDisk(), Collections.singletonList(to), door + " left another list on disk");
            assertEquals(activatedOnDisk("Second"), Collections.singletonList(to),
                door + " left another list in Second");
            assertEquals(squaresOf(to), squares, door + " lost the route's squares at " + to);
        }
    }

    /**
     * Change Route ID reaches a setup no session has open, in its file, as a locomotive rename does (OB-577).
     *
     * MUTATION: leave out `renumberRouteOnDisk` in `AutonomyLifecycle.repairAutonomyRoute`, and this fails.
     */
    @Test
    public void testChangeRouteIdReachesASetupNothingHasOpen() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        activate(id);

        // No setup built in the window, as before a user's first opening: a repair goes to the file
        Components.onTheEventThread(() ->
        {
            Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
            return null;
        });

        int to = aFreeLocalRouteId();

        // The route list's refresh after the model's renumber builds a setup again, from the file
        renumber(name, to);

        assertEquals(activatedOnDisk(), Collections.singletonList(to), "the setup nothing has open kept another list");
    }

    /**
     * With the page editor open and an undo step pending, Change Route ID reaches that step too: Undo puts the page
     * back with the route's squares still on the new id, running the route (OB-577).
     *
     * MUTATION: leave out the undo stacks in `LayoutEditor.routeRenumbered`, and this fails.
     */
    @Test
    public void testAnUndoAfterChangeRouteIdKeepsTheNewId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        List<String> squares = squaresOf(id);

        openTheEditor(false);

        final LayoutEditor open = editor;

        // The step every edit takes first, so Undo has a page to put back
        Components.onTheEventThread(() ->
        {
            Reflect.method(LayoutEditor.class, "snapshotLayout").invoke(open);
            return null;
        });

        int to = aFreeLocalRouteId();

        renumber(name, to);
        Components.onTheEventThread(() ->
        {
            open.undo();
            return null;
        });
        Components.settle();

        assertEquals(squaresOf(to), squares, "Undo put the route's squares back on " + id + ", not " + to);
    }

    /**
     * Change Route ID changes only the route's lines in a page file: a Latin-1 caption, a UTF-8 one whose euro sign
     * holds 0x82 (which windows-1252 cannot write back) and a signal at the same number keep their bytes (OB-577).
     *
     * MUTATION: read and write as UTF-8 in `LayoutDiagram.renumberRouteSquaresIn`, and this fails.
     */
    @Test
    public void testChangeRouteIdKeepsEveryOtherByteOfThePage() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        java.nio.file.Path file = new File(sandbox.getFolder(), "config/gleisbilder/" + PAGE + ".cs2").toPath();
        byte[] was = java.nio.file.Files.readAllBytes(file);
        String eol = "\r\n";
        byte[] tail = (eol + "element" + eol + " .id=0x7f7f" + eol + " .typ=signal" + eol + " .artikel=" + id + eol
            + "element" + eol + " .id=0x7f7e" + eol + " .typ=text" + eol + " .text=Bahnhof S\u00fcd" + eol
            + new String(("element" + eol + " .id=0x7f7d" + eol + " .typ=text" + eol + " .text=5 \u20ac" + eol)
            .getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.charset.StandardCharsets.ISO_8859_1))
            .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] written = Arrays.copyOf(was, was.length + tail.length);

        System.arraycopy(tail, 0, written, was.length, tail.length);
        java.nio.file.Files.write(file, written);

        int squares = 0;

        for (org.traincontrol.base.LayoutDiagramComponent c : model.getLayout(PAGE).getAll())
        {
            if (c != null && c.isRoute() && c.getAddress() == id) squares++;
        }

        int to = aFreeLocalRouteId();

        renumber(name, to);

        byte[] now = java.nio.file.Files.readAllBytes(file);

        assertEquals(Arrays.copyOfRange(now, Math.max(0, now.length - tail.length), now.length), tail,
            "the signal at " + id + " or the caption after the route's squares changed");
        int longer = Integer.toString(to).length() - Integer.toString(id).length();

        assertEquals(now.length - written.length, squares * longer,
            "the page file changed by more than the route's " + squares + " lines");
    }

    /**
     * The route editor open on a route saves it after Change Route ID, under the new id (OB-577).
     *
     * MUTATION: leave out `this.routeEditor.routeRenumbered` in `TrainControlUI.routeRenumbered`, and this fails.
     */
    @Test
    public void testTheRouteEditorOpenOnARouteSavesItAfterChangeRouteId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        String saved = name + " saved";

        try
        {
            RouteEditorWindow frame = (RouteEditorWindow) RouteListDoors.edit(ui, name);
            int to = aFreeLocalRouteId();

            renumber(name, to);
            RouteEditing.typeInto(RouteEditing.beside(frame, "route.ui.frameName", JTextField.class), saved);

            assertEquals(RouteEditing.save(frame), "[]", "Save asked something after Change Route ID");
            assertEquals(model.getRouteId(saved), to, "the route saved after Change Route ID is not at " + to);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Change Route ID while the layout folder is held at the start (D224) is owed to it: as the folder reads again its
     * pages take the new id, each file on its own, and a page that cannot be written then keeps the old id, as logged;
     * the setup built since takes it too (OB-577).
     *
     * MUTATION: leave out `lacks` for the held folder in `AutonomyLifecycle.repairAutonomyRoute`, and this fails.
     */
    @Test
    public void testChangeRouteIdReachesAFolderHeldAtTheStart() throws Exception
    {
        int id = aRoutedSquareId();
        int to = renumberedWhileHeldAndReadWithAPageOpen(id, model.getRoute(id).getName());

        assertEquals(savedAgain(), Collections.singletonList(to), "the held folder's setup kept another list");
        assertTrue(textOf(heldPage()).contains(".artikel=" + id + "\r\n"),
            "precondition: the page held open was written");
    }

    /**
     * A renumber paid as the held folder read is not paid again at a later read: the route renumbered back since keeps
     * its squares (OB-577).
     *
     * MUTATION: leave out `this.foldersOwed.remove(held)` in `MarklinControlStation.payTheRenumbersOwed`, and this
     * fails.
     */
    @Test
    public void testAPaidRenumberIsNotPaidAgainAfterARenumberBack() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int to = renumberedWhileHeldAndReadWithAPageOpen(id, name);

        Components.onTheEventThread(() -> model.changeRouteId(name, id));
        model.refreshLayouts();
        Components.settle();

        assertEquals(squaresOf(to), Collections.<String>emptyList(), "a later read moved the squares back to " + to
            + "; at " + id + ": " + squaresOf(id));
    }

    /**
     * A renumber paid as the held folder read does not move, at a later read, the square of a new route given the freed
     * id since (OB-577).
     *
     * MUTATION: leave out `this.foldersOwed.remove(held)` in `MarklinControlStation.payTheRenumbersOwed`, and this
     * fails.
     */
    @Test
    public void testAPaidRenumberDoesNotMoveANewRoutesSquare() throws Exception
    {
        int id = aRoutedSquareId();

        renumberedWhileHeldAndReadWithAPageOpen(id, model.getRoute(id).getName());
        aListedRoute("OB-577 newcomer", id, 43);

        // Its square, drawn on a page once the folder was live
        java.nio.file.Path drawn = new File(ui.localLayoutPath(), "config/gleisbilder/OB577 drawn.cs2").toPath();

        java.nio.file.Files.write(drawn, aPageWithASquareAt(id));
        model.refreshLayouts();
        Components.settle();

        assertTrue(textOf(drawn).contains(".artikel=" + id + "\r\n"), "a later read moved the new route's square: "
            + textOf(drawn));
    }

    /**
     * A read while the held folder is still out of reach pays nothing; the renumber waits for a read that works, and
     * the squares take the new id then, as does the setup built since (OB-577).
     *
     * MUTATION: pay without `CS2File.holdsALayout` in `MarklinControlStation.payTheRenumbersOwed`, and this fails.
     */
    @Test
    public void testChangeRouteIdWhileTheHeldFolderIsOutOfReachIsPaidAsItReads() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        String path = ui.localLayoutPath();

        activate(id);

        int to = aFreeLocalRouteId();
        File config = new File(path, "config");
        File away = new File(path, "config-away");

        assertTrue(config.renameTo(away), "precondition: the folder could not be taken out of reach");

        try
        {
            whileHeld(path, () -> model.changeRouteId(name, to));
            whileHeld(path, () ->
            {
                model.refreshLayouts();
                return null;
            });
        }
        finally
        {
            if (away.exists()) assertTrue(away.renameTo(config), "the folder could not be put back");
        }

        model.refreshLayouts();
        Components.settle();

        assertEquals(squaresOf(id), Collections.<String>emptyList(), "squares read again at the old id " + id);
        assertEquals(savedAgain(), Collections.singletonList(to), "the setup read again activates another list");
    }

    /**
     * Two renumbers while the folder is held are paid in order: the squares, an unloaded page and the setup built since
     * end at the last id (OB-577).
     *
     * MUTATION: pay the renumbers owed last first in `MarklinControlStation.payTheRenumbersOwed`, and this fails.
     */
    @Test
    public void testTwoRenumbersWhileHeldArePaidInOrder() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        activate(id);

        int to = aFreeLocalRouteId();
        int last = to + 1;

        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));
        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to) && model.changeRouteId(name, last));
        model.refreshLayouts();
        Components.settle();

        assertEquals(squaresOf(to), Collections.<String>emptyList(), "squares left at the first new id " + to);
        assertTrue(textOf(heldPage()).contains(".artikel=" + last + "\r\n"),
            "the unloaded page: " + textOf(heldPage()));
        assertEquals(savedAgain(), Collections.singletonList(last), "the setup activates another list");
    }

    /**
     * Change Route ID with a page file that cannot be written says so once, naming the file, which keeps the old id
     * (OB-579).
     *
     * MUTATION: leave out `notWritten.add` in `MarklinControlStation.changeRouteId`'s page loop, and this fails.
     */
    @Test
    public void testChangeRouteIdSaysThePageFileItCouldNotWrite() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();
        List<String> asked = renumberedWithThePageReadOnly(id, to);

        assertTrue(asked.size() == 2 && asked.get(1).contains(I18n.f("route.ui.idNotWritten", to))
            && asked.get(1).contains(PAGE + ".cs2"), "Change Route ID did not say once that the page kept " + id
            + ": " + asked);
        assertTrue(textOf(page.toPath()).contains(".artikel=" + id + "\r\n"), "precondition: the page was written");
    }

    /**
     * The notice names a page file that kept the old id by its path, as it names the setup's folder, not by its URL
     * (OB-579).
     *
     * MUTATION: return the URL as it is from `MarklinControlStation.pathOf`, and this fails.
     */
    @Test
    public void testThePageFileItCouldNotWriteIsNamedByItsPath() throws Exception
    {
        List<String> asked = renumberedWithThePageReadOnly(aRoutedSquareId(), aFreeLocalRouteId());

        assertEquals(asked.size(), 2, "precondition: Change Route ID did not say the page kept the old id: " + asked);

        String[] lines = asked.get(1).split("\n");
        List<String> details = Arrays.asList(lines).subList(1, lines.length);

        assertTrue(details.stream().noneMatch(line -> line.contains("file:")), "a URL in the details: " + details);
        assertEquals(details, Collections.singletonList(mainPage().getPath()), "the page is not named by its path");
    }

    private File mainPage()
    {
        return new File(sandbox.getFolder(), "config/gleisbilder/" + PAGE + ".cs2");
    }

    /** Change Route ID from `id` to `to` through the route list while the main page's file is read-only; the asked. */
    private List<String> renumberedWithThePageReadOnly(int id, int to) throws Exception
    {
        File page = mainPage();

        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            return renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS);
        }
        finally
        {
            page.setWritable(true);
        }
    }

    /**
     * Change Route ID with a setup file that cannot be written says so once, naming the setup's folder (OB-579).
     *
     * MUTATION: return no file from the catch of `AutonomyLifecycle.repairAutonomyRoute`, and this fails.
     */
    @Test
    public void testChangeRouteIdSaysTheSetupItCouldNotWrite() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File setup = new File(ui.localLayoutPath(), "config/autonomy");
        File configuration = new File(setup, "configuration-Main.json");
        List<String> asked;

        activate(id);
        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            asked = renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS);
        }
        finally
        {
            configuration.setWritable(true);
        }

        assertTrue(asked.size() == 2 && asked.get(1).contains(I18n.f("route.ui.idNotWritten", to))
            && asked.get(1).contains(setup.getPath()), "Change Route ID did not say once that the setup kept " + id
            + ": " + asked);
        assertEquals(activatedOnDisk(), Collections.singletonList(id), "precondition: the setup was written");
    }

    /**
     * With the autonomy editor open, Change Route ID that cannot rewrite the pre-edit note logs so, naming the route
     * ids.  An earlier, unrelated rewrite that missed is logged as one at the next Change Route ID, which rewrites the
     * note and logs no route miss of its own (OB-579).
     *
     * MUTATION: leave out the note check in `AutonomyLifecycle.repairAutonomyRoute` or log the locomotive key there,
     * say an earlier miss as the route's, or leave the earlier miss unsaid, and this fails.
     */
    @Test
    public void testChangeRouteIdLogsOnlyItsOwnMissedNoteRewrite() throws Exception
    {
        int id = aRoutedSquareId();

        activate(id);
        openTheEditor(true);

        String name = model.getRoute(id).getName();
        int to = aFreeLocalRouteId(), last[] = { 0 };
        Object store = ui.getAutonomySession().getStore();
        // The writer of a locomotive's saved value, of a turn and of a held folder's debt, with a change that applies
        java.lang.reflect.Method rewrite = Reflect.method(store.getClass(), "rewriteTheUnfinishedEditNote",
            java.util.function.Predicate.class);
        List<String> said = loggedWithTheNoteReadOnly(() ->
        {
            renumber(name, to);
            return Components.onTheEventThread(() -> rewrite.invoke(store,
                (java.util.function.Predicate<?>) n -> true));
        }, () ->
        {
            renumber(name, last[0] = aFreeLocalRouteId());
            return null;
        });

        said.retainAll(Arrays.asList(I18n.f("autosetup.log.noteRepairFailed"),
            I18n.f("autosetup.log.noteRenewalFailed"), I18n.f("autosetup.log.noteRouteRepairFailed", id, to),
            I18n.f("autosetup.log.noteRouteRepairFailed", to, last[0])));
        assertEquals(said, Arrays.asList(I18n.f("autosetup.log.noteRouteRepairFailed", id, to),
            I18n.f("autosetup.log.noteRenewalFailed")), "each missed rewrite was not logged once, as its own");
    }

    /**
     * With the autonomy editor open, a locomotive rename that cannot rewrite the pre-edit note logs so once: a later
     * one that rewrites it logs nothing (OB-579).
     *
     * MUTATION: let `didTheNoteRepairFail` keep its flag, or leave out its check in `AutonomyLifecycle`'s rename
     * repair, and this fails.
     */
    @Test
    public void testARenameThatCannotRewriteThePreEditNoteLogsItOnce() throws Exception
    {
        openTheEditor(true);

        String loc = model.getLocList().get(0), renamed = loc + " OB-579";
        List<String> said = loggedWithTheNoteReadOnly(
            () -> Components.onTheEventThread(() -> model.renameLoc(loc, renamed)),
            () -> Components.onTheEventThread(() -> model.renameLoc(renamed, loc)));

        said.retainAll(Collections.singletonList(I18n.f("autosetup.log.noteRepairFailed")));
        assertEquals(said.size(), 1, "the rename's missed note rewrite was not logged once");
    }

    /**
     * Change Route ID that writes every file asks nothing more (OB-579).
     *
     * MUTATION: drop `!notWritten.isEmpty()` in `MarklinControlStation.changeRouteId`, and this fails.
     */
    @Test
    public void testChangeRouteIdThatWritesEveryFileSaysNothing() throws Exception
    {
        int id = aRoutedSquareId();

        activate(id);

        assertEquals(renumber(model.getRoute(id).getName(), aFreeLocalRouteId(), 2, 3000).size(), 1,
            "Change Route ID said more than its question");
    }

    /**
     * A held folder's renumber paid in full asks nothing as it reads (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, say every page paid, not only those left owed; and this
     * fails.
     */
    @Test
    public void testAHeldFolderPaidInFullSaysNothing() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        activate(id);

        int to = aFreeLocalRouteId();

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));

        assertEquals(askedAsItReads(1, 3000), Collections.<String>emptyList(), "the read said something");
    }

    /**
     * A held folder's setup that could not be written as the folder read is owed the renumber where its locomotive
     * renames are: the setup built since shows the new id, and its saves, before and after another read, keep it
     * (OB-579).
     *
     * MUTATION: in `AutonomyLifecycle.repairAutonomyRoute`, owe the held folder nothing; and this fails.
     */
    @Test
    public void testAHeldFolderSetupShowsAndKeepsTheNewId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        activate(id);

        int to = aFreeLocalRouteId();

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));
        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
        }
        finally
        {
            configuration.setWritable(true);
        }

        assertEquals(activatedInTheSession(), Collections.singletonList(to), "the setup built since shows another id");
        assertEquals(savedInTheSession(), Collections.singletonList(to), "its save wrote another id");
        askedAsItReads(1, 3000);
        assertEquals(savedInTheSession(), Collections.singletonList(to), "its save after another read wrote another id");
    }

    /**
     * A renumber the held folder's setup kept the old id through, then another with no setup built, is owed once: the
     * setup built after a read ends at the last id, not without the route (OB-579).
     *
     * MUTATION: in `AutonomyLifecycle.repairAutonomyRoute`, owe the held folder nothing; and this fails.
     */
    @Test
    public void testAChainAcrossAHeldReadEndsAtTheLastId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        activate(id);

        int to = aFreeLocalRouteId();

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));
        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
            Components.onTheEventThread(() ->
            {
                Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
                return null;
            });
            renumber(name, to + 1, 2, PATIENCE_MS);
        }
        finally
        {
            configuration.setWritable(true);
        }
        askedAsItReads(1, 3000);

        assertEquals(savedAgain(), Collections.singletonList(to + 1), "the chain lost the route");
    }

    /**
     * Two renumbers while held, with an unloaded page held open as the folder reads: one notice names the page with
     * the route's id now, and the page takes it once let go (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, take the route's id now from the first renumber left
     * only; and this fails.
     */
    @Test
    public void testAHeldChainWithAPageHeldOpenSaysTheIdNow() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();
        int last = to + 1;
        List<String> asked;

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to) && model.changeRouteId(name, last));
        try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(heldPage().toFile(), "r"))
        {
            asked = askedAsItReads(2, 5000);
        }
        askedAsItReads(1, 3000);

        assertTrue(asked.size() == 1 && asked.get(0).contains(I18n.f("route.ui.idNotWritten", last)),
            "the read did not say once that the page kept " + id + ", not " + last + ": " + asked);
        assertTrue(textOf(heldPage()).contains(".artikel=" + last + "\r\n"), "the page: " + textOf(heldPage()));
    }

    /**
     * Two pages held open as the folder reads, one owing a chain's first renumber and its second, the other only the
     * second: one notice names both with the route's id now (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, key the notices by the id each page still has as well
     * as the id now; and this fails.
     */
    @Test
    public void testTwoPagesOfOneChainGetOneNotice() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        java.nio.file.Path second = heldPage().resolveSibling("OB579 held two.cs2");

        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));
        java.nio.file.Files.write(second, aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();
        int last = to + 1;
        List<String> asked;

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));
        try (java.io.RandomAccessFile holdingOne = new java.io.RandomAccessFile(heldPage().toFile(), "r"))
        {
            assertEquals(askedAsItReads(1, PATIENCE_MS).size(), 1, "precondition: the first read said once");
            assertTrue(textOf(second).contains(".artikel=" + to + "\r\n"), "precondition: the second page was paid");
            whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, last));
            try (java.io.RandomAccessFile holdingTwo = new java.io.RandomAccessFile(second.toFile(), "r"))
            {
                asked = askedAsItReads(2, 5000);
            }
        }
        askedAsItReads(1, 3000);

        assertTrue(asked.size() == 1 && asked.get(0).contains(I18n.f("route.ui.idNotWritten", last))
            && asked.get(0).contains(heldPage().toFile().getPath()) && asked.get(0).contains(second.toFile().getPath()),
            "the read did not say once that both pages kept their ids: " + asked);
    }

    /**
     * A layout folder named like a setup folder, held at the start, still has its pages renumbered as it reads: debts
     * are told apart by what they are, not by the name (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, take a folder whose name is `autonomy` for a setup;
     * and this fails.
     */
    @Test
    public void testAHeldFolderNamedAutonomyHasItsPagesRenumbered() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        String was = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        // A copy inside the sandbox, so it goes with it
        java.nio.file.Path from = sandbox.getFolder().toPath(), to = from.resolve("OB579 copy/autonomy");
        try (java.util.stream.Stream<java.nio.file.Path> all = java.nio.file.Files.walk(from.resolve("config")))
        {
            for (java.nio.file.Path each : (Iterable<java.nio.file.Path>) all::iterator)
            {
                java.nio.file.Files.createDirectories(to.resolve(from.relativize(each)).getParent());
                java.nio.file.Files.copy(each, to.resolve(from.relativize(each)));
            }
        }
        java.nio.file.Path page = to.resolve("config/gleisbilder/OB579 held.cs2");
        java.nio.file.Files.write(page, aPageWithASquareAt(id));

        int newId = aFreeLocalRouteId();

        TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, to.toString());
        try
        {
            whileHeld(to.toString(), () -> model.changeRouteId(name, newId));
            askedAsItReads(1, 3000);
        }
        finally
        {
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, was);
        }

        assertTrue(textOf(page).contains(".artikel=" + newId + "\r\n"), "the page: " + textOf(page));
    }

    /**
     * A setup nothing had open that could not take Change Route ID through the route list stays owed it: the setup
     * built since activates the new id, and its next save writes it (OB-579).
     *
     * MUTATION: leave out `store.lacks` in `AutonomyLifecycle.repairAutonomyRoute`'s catch, and this fails.
     */
    @Test
    public void testASetupNothingHadOpenTakesTheNewIdAtItsNextSave() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();

        activate(id);
        Components.onTheEventThread(() ->
        {
            Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
            return null;
        });
        renumberedWithTheSetupReadOnly(id, to);

        assertEquals(savedAgain(), Collections.singletonList(to), "the setup's next save did not write " + to);
    }

    /**
     * A page file that could not take Change Route ID stays owed it: read again still read-only, the page shows the new
     * id, and the first read that can write the file writes it (OB-579).
     *
     * MUTATION: leave out `showTheRenumbersOwed` in `MarklinControlStation.syncLayoutsFromConfiguredSource`, and this
     * fails.
     */
    @Test
    public void testAPageThatKeptTheOldIdTakesItAtTheNextRead() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();

        renumberedWithThePageReadOnly(id, to);
        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
            assertEquals(squaresOf(id), Collections.<String>emptyList(), "the page read again shows the old id");
        }
        finally
        {
            page.setWritable(true);
        }

        askedAsItReads(1, 3000);

        assertTrue(textOf(page.toPath()).contains(".artikel=" + to + "\r\n"), "the read did not write the page");
    }

    /**
     * A square a read renumbers in memory, its page still read-only, runs the route now at that id, so a click on it
     * works (OB-579).
     *
     * MUTATION: leave out `rebindRouteTiles` in `MarklinControlStation.showTheRenumbersOwed`, and this fails.
     */
    @Test
    public void testASquareRenumberedAsItsPageReadsRunsItsRoute() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();

        renumberedWithThePageReadOnly(id, to);
        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
        }
        finally
        {
            page.setWritable(true);
        }

        List<String> squares = squaresOf(to);

        assertTrue(!squares.isEmpty() && squares.stream().noneMatch(each -> each.endsWith(" without its route")),
            "the squares read again at " + to + ": " + squares);
    }

    /**
     * Two Change Route IDs while a page file cannot be written leave it owed both, in order: the read that can write it
     * ends it at the last id (OB-579).
     *
     * MUTATION: leave out the loop that adds a renumber to the debts already open in
     * `MarklinControlStation.changeRouteId`, and this fails.
     */
    @Test
    public void testAChainOfRenumbersAPageMissedEndsAtTheLastId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int to = aFreeLocalRouteId();
        File page = mainPage();

        renumberedWithThePageReadOnly(id, to);
        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            renumber(name, to + 1, 2, 3000);
        }
        finally
        {
            page.setWritable(true);
        }
        askedAsItReads(1, 3000);

        assertTrue(textOf(page.toPath()).contains(".artikel=" + (to + 1) + "\r\n"),
            "the page: " + textOf(page.toPath()));
    }

    /**
     * A page saved after it missed Change Route ID holds the new id, so a read does not renumber it again: a square a
     * new route at the freed id drew in that save keeps it (OB-579).
     *
     * MUTATION: leave out the `owedSince` comparison in `MarklinControlStation.payTheRenumbersOwed`, and this fails.
     */
    @Test
    public void testAPageSavedSinceIsNotRenumberedAgain() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        java.nio.file.Path page = mainPage().toPath();

        renumberedWithThePageReadOnly(id, to);
        model.getLayout(PAGE).saveChanges(null, false);
        aListedRoute("OB-579 newcomer", id, 43);

        // Its square, as that save would have written it
        java.nio.file.attribute.FileTime saved = java.nio.file.Files.getLastModifiedTime(page);
        java.nio.file.Files.write(page, aPageWithASquareAt(id), java.nio.file.StandardOpenOption.APPEND);
        java.nio.file.Files.setLastModifiedTime(page, saved);
        askedAsItReads(1, 3000);

        assertTrue(textOf(page).endsWith(".artikel=" + id + "\r\n"), "the read moved the new route's square");
    }

    /**
     * A stale entry naming the new id still goes from a configuration that never named the route, or that
     * configuration would start activating it (OB-577).
     *
     * MUTATION: in `AutonomyCompanionStore.renumberRouteIn`, leave a list that does not name `from` as it is, and this
     * fails.
     */
    @Test
    public void testAStaleNewIdGoesFromAConfigurationWithoutTheRoute() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();

        activate(id);
        Components.onTheEventThread(() ->
        {
            ui.getAutonomySession().getStore().createConfiguration("Second", "Main");
            ui.getAutonomySession().getStore().getConfiguration("Second").getJSONObject("globals")
                .put("activateRouteIDs", new org.json.JSONArray(Collections.singletonList(to)));
            ui.getAutonomySession().getStore().save();
            return null;
        });

        renumber(model.getRoute(id).getName(), to);

        assertEquals(activatedOnDisk("Second"), Collections.<Integer>emptyList(), "Second kept the stale entry");
    }

    /**
     * A setup the open session could not save at Change Route ID stays owed it, so a setup built again takes it; a save
     * that writes the file pays the debt, so a setup built after that does not take it again (OB-579).
     *
     * MUTATION: leave out both `lacking.files.remove` and `lacksNothing(false)` in `AutonomyCompanionStore.save`, and
     * this fails (either alone clears the debt).
     */
    @Test
    public void testASetupSavedSinceIsNotRenumberedAgain() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();

        activate(id);
        renumberedWithTheSetupReadOnly(id, to);

        assertEquals(savedAgain(), Collections.singletonList(to), "a setup built again did not take " + to);
        assertEquals(savedAgain(), Collections.singletonList(to), "a setup built after the save took the debt again");
    }

    /**
     * At exit, a page and a setup still owed a route's new id are written again, and while they cannot be, the exit's
     * Retry question lists them; Retry once they can writes them (OB-579).
     *
     * MUTATION: leave out `writeRouteRenumbersOwed` in `AutonomyLifecycle.writeRenamesBeforeExit`, and this fails.
     */
    @Test
    public void testFilesStillOwedARouteIdAtExitAreAskedAbout() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");
        List<Answering.Question> asked = leftReadOnlyThenRetriedAtExit(id, to, null);

        assertTrue(asked.size() == 1 && asked.get(0).message.startsWith(I18n.t("route.ui.exitIdsNotWritten") + "  "
            + I18n.t("ui.exitCloseThenRetry")) && asked.get(0).message.contains(page.getPath()) && asked.get(0).message.contains(configuration.getPath()),
            "the exit did not ask once, naming the page and the setup: " + asked);
        assertTrue(textOf(page.toPath()).contains(".artikel=" + to + "\r\n"), "Retry did not write the page");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "Retry did not write the setup");
    }

    /**
     * A rename and a route id both left at exit in files that are held are advised once: the route ids' sentence, then
     * the renames' with its advice (OB-579).
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, give the route ids their advice whatever is left; and
     * this fails.
     */
    @Test
    public void testRenamesAndRouteIdsLeftAtExitAreAdvisedOnce() throws Exception
    {
        List<Answering.Question> asked = leftReadOnlyThenRetriedAtExit(aRoutedSquareId(), aFreeLocalRouteId(),
            "OB-579 renamed");

        assertTrue(asked.size() == 1 && asked.get(0).message.startsWith(I18n.t("route.ui.exitIdsNotWritten") + "  "
            + I18n.t("ui.exitRenamesNotWritten")), "the exit did not advise once: " + messagesOf(asked));
    }

    /**
     * Change Route ID from `id` to `to` with the main page and the setup's file read-only, with `renamed` (when not
     * null) left unwritten in the setup too; then the exit, answered Retry once they are writable.  What it asked.
     */
    private List<Answering.Question> leftReadOnlyThenRetriedAtExit(int id, int to, String renamed) throws Exception
    {
        File page = mainPage();
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        activate(id);
        assertTrue(page.setReadOnly() && configuration.setReadOnly(), "precondition: the files are not read-only");
        try
        {
            renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS);
            if (renamed != null) ui.getAutonomySession().getStore().lacks(lacking(),
                Collections.singletonList("Main"), "OB-579 was", renamed);

            return atExit(message ->
            {
                page.setWritable(true);
                configuration.setWritable(true);
                return Answering.press(I18n.t("ui.exitSaveRetry"));
            });
        }
        finally
        {
            page.setWritable(true);
            configuration.setWritable(true);
        }
    }

    /**
     * A held folder gone at exit is asked about, its pages' folder and its setup named as a folder that cannot be
     * found; Exit Anyway logs each (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, skip a held folder out of reach in silence; and this
     * fails.
     */
    @Test
    public void testAHeldFolderOutOfReachAtExitIsAskedAboutAndLogged() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        String path = ui.localLayoutPath();
        File pages = new File(path, "config/gleisbilder"), setup = new File(path, "config/autonomy");
        File layout = new File(path), away = new File(path + "-away");
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        List<Answering.Question> asked;

        activate(id);

        int to = aFreeLocalRouteId();

        assertTrue(layout.renameTo(away), "precondition: the folder could not be taken away");
        try (AutoCloseable tap = logInto(logged))
        {
            whileHeld(path, () -> model.changeRouteId(name, to));
            asked = atExit(message -> Answering.press(I18n.t("ui.exitAnyway")));
        }
        finally
        {
            if (away.exists()) assertTrue(away.renameTo(layout), "the folder could not be put back");
        }

        assertTrue(asked.size() == 1 && asked.get(0).message.startsWith(I18n.t("route.ui.exitIdsNotWritten") + "  "
            + I18n.t("ui.exitFolderGoneThenRetry")) && asked.get(0).message.contains(pages.getPath())
            && asked.get(0).message.contains(setup.getPath()), "the exit did not ask once, as gone: " + messagesOf(asked));
        assertTrue(logged.contains(I18n.f("route.log.idsDroppedAtExit", pages.getPath()))
            && logged.contains(I18n.f("route.log.idsDroppedAtExit", setup.getPath())), "Exit Anyway did not log them: "
            + logged);
    }

    /**
     * A held folder whose `config` is gone at exit has its setup named in the question too, and Retry once `config`
     * is back writes the new id to the setup as well as the page (OB-579).
     *
     * MUTATION: in `AutonomyCompanionStore.repairOnDisk`, take a layout folder that is there for one with no setup
     * (`store.isUsable()`); and this fails.
     */
    @Test
    public void testAHeldFolderWithItsConfigGoneAtExitIsRetriedWithItsSetup() throws Exception
    {
        int id = aRoutedSquareId();
        String path = ui.localLayoutPath(), name = model.getRoute(id).getName();
        File config = new File(path, "config"), away = new File(path, "config-away");
        List<Answering.Question> asked;

        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();

        assertTrue(config.renameTo(away), "precondition: the folder could not be taken out of reach");
        try
        {
            whileHeld(path, () -> model.changeRouteId(name, to));
            Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", path);
            asked = atExit(message ->
            {
                if (!away.renameTo(config)) return Answering.press(I18n.t("ui.exitAnyway"));
                return Answering.press(I18n.t("ui.exitSaveRetry"));
            });
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);
            if (away.exists()) assertTrue(away.renameTo(config), "the folder could not be put back");
        }

        assertTrue(asked.size() == 1 && asked.get(0).message.contains(new File(path, "config/autonomy").getPath()),
            "the exit did not ask once, naming the setup: " + messagesOf(asked));
        assertTrue(textOf(heldPage()).contains(".artikel=" + to + "\r\n"), "Retry did not write the page");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "Retry did not write the setup");
    }

    /**
     * The note a crash left with the editor open, put back as the setup is built after a held folder reads, takes the
     * held renumber too: memory and disk keep the new id (OB-579).
     *
     * MUTATION: leave out the note's rewrite in `AutonomyCompanionStore.load()`, and this fails.
     */
    @Test
    public void testACrashNotePutBackAfterAHeldRenumberKeepsTheNewId() throws Exception
    {
        crashNotePutBackKeepsTheNewId(true);
    }

    /**
     * The same with the folder not held: the renumber rewrites the note, which is put back with the new id once
     * (OB-579).
     *
     * MUTATION: leave out the note's rewrite in `AutonomyCompanionStore.routeRenumbered`, and this fails.
     */
    @Test
    public void testACrashNotePutBackAfterARenumberKeepsTheNewId() throws Exception
    {
        crashNotePutBackKeepsTheNewId(false);
    }

    /** A pre-edit note on disk, Change Route ID with no setup built (`held` or not), the folder read, a setup built. */
    private void crashNotePutBackKeepsTheNewId(boolean held) throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        File note = new File(ui.localLayoutPath(), "config/autonomy/setup-before-edit.json");

        activate(id);
        assertTrue(Components.onTheEventThread(() -> ui.getAutonomySession().getStore()
            .rememberBeforeEdit(ui.getAutonomySession().getStore().snapshotSetup())), "precondition: the note");

        int to = aFreeLocalRouteId();

        try
        {
            if (held) whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));
            else Components.onTheEventThread(() ->
            {
                Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
                return model.changeRouteId(name, to);
            });
            askedAsItReads(1, 3000);
            Components.onTheEventThread(() ->
            {
                Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
                return null;
            });

            assertEquals(activatedInTheSession(), Collections.singletonList(to), "the setup built since");
            assertFalse(note.isFile(), "precondition: the note was not put back");
            assertEquals(activatedOnDisk(), Collections.singletonList(to), "the setup on disk");
        }
        finally
        {
            note.delete();
        }
    }

    /**
     * The log while `readOnly` runs with the open autonomy editor's pre-edit note read-only, then `writable` with it
     * writable again; neither may answer false.
     */
    private List<String> loggedWithTheNoteReadOnly(java.util.concurrent.Callable<Object> readOnly,
        java.util.concurrent.Callable<Object> writable) throws Exception
    {
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        File note = new File(ui.localLayoutPath(), "config/autonomy/setup-before-edit.json");

        assertTrue(note.isFile() && note.setReadOnly(), "precondition: no pre-edit note to make read-only");
        try (AutoCloseable tap = logInto(logged))
        {
            assertNotEquals(readOnly.call(), Boolean.FALSE, "precondition: the first step was refused");
            Components.settle();
            assertTrue(note.setWritable(true), "precondition: the note could not be made writable");
            // Another line between, as the log drops a repeat of its last line
            model.log("the note is writable again");
            assertNotEquals(writable.call(), Boolean.FALSE, "precondition: the second step was refused");
            Components.settle();
        }
        finally
        {
            note.setWritable(true);
        }
        return new ArrayList<>(logged);
    }

    /** The model's log read into `into` until closed. */
    private static AutoCloseable logInto(List<String> into)
    {
        java.util.logging.Handler tap = support.LogTap.messagesInto(into);
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        log.addHandler(tap);

        return () -> log.removeHandler(tap);
    }

    private static List<String> messagesOf(List<Answering.Question> asked)
    {
        List<String> out = new ArrayList<>();
        for (Answering.Question q : asked) out.add(q.message);
        return out;
    }

    /** The exit with the database saved; its questions, each answered by `rule`. */
    private List<Answering.Question> atExit(java.util.function.Function<String, Answering.Answer> rule)
        throws Exception
    {
        java.lang.reflect.Method exit = Reflect.method(org.traincontrol.gui.AutonomyLifecycle.class,
            "writeRenamesBeforeExit", java.awt.Component.class, boolean.class);

        try (Answering answering = Answering.start(rule))
        {
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    exit.invoke(ui.autonomyLifecycle(), ui, true);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });
            AskingWindows.awaitAnswered();
            Components.settle();

            return answering.questions();
        }
    }

    /** The window's record of what its setups' files lack. */
    private org.traincontrol.automationui.AutonomyCompanionStore.Lacking lacking() throws Exception
    {
        return (org.traincontrol.automationui.AutonomyCompanionStore.Lacking) Reflect.get(
            org.traincontrol.gui.AutonomyLifecycle.class, ui.autonomyLifecycle(), "lacking");
    }

    /** The activation list of the setup built now, in its memory. */
    private List<Integer> activatedInTheSession() throws Exception
    {
        return Components.onTheEventThread(() -> idsIn(ui.getAutonomySession().getStore().getConfiguration("Main")));
    }

    /** The setup built now saved; the activation list on disk then. */
    private List<Integer> savedInTheSession() throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.getAutonomySession().getStore().save();
            return null;
        });

        return activatedOnDisk();
    }

    /** Change Route ID from `id` to `to` through the route list while the setup's file is read-only, said once. */
    private void renumberedWithTheSetupReadOnly(int id, int to) throws Exception
    {
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            assertEquals(renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS).size(), 2,
                "precondition: Change Route ID did not say the setup kept " + id);
        }
        finally
        {
            configuration.setWritable(true);
        }
        assertEquals(activatedOnDisk(), Collections.singletonList(id), "precondition: the setup was written");
    }

    /** The setup built again from its files and saved; the activation list on disk then. */
    private List<Integer> savedAgain() throws Exception
    {
        Components.onTheEventThread(() ->
        {
            Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
            ui.getAutonomySession().getStore().save();
            return null;
        });

        return activatedOnDisk();
    }

    /** What the layout's read asks, waiting up to `millis` for `questions` of them; each answered with OK. */
    private List<String> askedAsItReads(int questions, long millis) throws Exception
    {
        try (Answering answering = Answering.start(message -> null))
        {
            model.refreshLayouts();
            answering.awaitAsked(questions, millis);
            Components.settle();

            return answering.asked();
        }
    }

    /** The unloaded page of the held folder the claims write a square on. */
    private java.nio.file.Path heldPage()
    {
        return new File(sandbox.getFolder(), "config/gleisbilder/OB577 held.cs2").toPath();
    }

    /**
     * Route `name` at `id` renumbered while the folder is held, then the folder read again with an unloaded page
     * holding its square open, which the read says kept the old id (OB-579); the new id.
     */
    private int renumberedWhileHeldAndReadWithAPageOpen(int id, String name) throws Exception
    {
        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));

        try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(heldPage().toFile(), "r"))
        {
            List<String> asked = askedAsItReads(1, PATIENCE_MS);

            assertTrue(asked.size() == 1 && asked.get(0).contains(I18n.f("route.ui.idNotWritten", to))
                && asked.get(0).contains(heldPage().toFile().getPath()),
                "the read did not say the page held open kept " + id + ": " + asked);
        }

        assertEquals(squaresOf(id), Collections.<String>emptyList(), "precondition: the read paid nothing");

        return to;
    }

    /** Runs `what` on the event thread with no setup built and the layout folder held at the start. */
    private void whileHeld(String path, java.util.concurrent.Callable<Object> what) throws Exception
    {
        try
        {
            Components.onTheEventThread(() ->
            {
                Reflect.set(TrainControlUI.class, ui, "autonomySession", null);
                return null;
            });
            Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", path);
            assertNull(ui.localLayoutPath(), "precondition: the folder is not held");
            Components.onTheEventThread(what);
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);
        }
    }

    private static byte[] aPageWithASquareAt(int id)
    {
        return ("[gleisbildseite]\r\nelement\r\n .id=0x101\r\n .typ=fahrstrasse\r\n .artikel=" + id + "\r\n")
            .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    private static String textOf(java.nio.file.Path file) throws IOException
    {
        return new String(java.nio.file.Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    /**
     * An editor open on another route saves it at its own id after Change Route ID, and leaves the renumbered route
     * as it was (OB-577).
     *
     * MUTATION: in `RouteEditorWindow.routeRenumbered`, follow whatever id the editor holds, and this fails.
     */
    @Test
    public void testAnotherRoutesEditorSavesItAfterChangeRouteId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int other = aFreeLocalRouteId();
        String renumberedWas = RouteEditing.commandsOf(model.getRoute(name));

        try
        {
            RouteEditorWindow frame = anEditorOnANewRoute("OB-577 other", other);
            int to = aFreeLocalRouteId();

            renumber(name, to);
            RouteEditing.typeInto(RouteEditing.beside(frame, "route.ui.frameName", JTextField.class),
                "OB-577 other saved");

            assertEquals(RouteEditing.save(frame), "[]", "Save of another route asked something");
            assertEquals(model.getRouteId("OB-577 other saved"), other, "the other route moved");
            assertEquals(model.getRouteId(name), to, "the renumbered route moved again");
            assertEquals(RouteEditing.commandsOf(model.getRoute(name)), renumberedWas,
                "the renumbered route was overwritten");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A route editor left open on a deleted route, whose id Change Route ID then gives another route, does not save
     * onto that route: the renumbered route keeps its commands (OB-577).
     *
     * MUTATION: in `MarklinControlStation.deleteRoute(String)`, pass `false`, and this fails.
     */
    @Test
    public void testAnEditorOnADeletedRouteDoesNotSaveOntoTheRouteTakingItsId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int doomed = aFreeLocalRouteId();

        try
        {
            RouteEditorWindow frame = anEditorOnANewRoute("OB-577 doomed", doomed);
            String renumberedWas = RouteEditing.commandsOf(model.getRoute(name));

            Components.onTheEventThread(() ->
            {
                model.deleteRoute("OB-577 doomed");
                return null;
            });
            renumber(name, doomed);

            String asked = savedAnsweringYes(frame);

            assertEquals(RouteEditing.commandsOf(model.getRoute(name)), renumberedWas,
                "the renumbered route took the deleted route's commands; asked " + asked);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * Change Route ID onto an id a deleted route left in a configuration's list, ahead of the renumbered route, takes
     * the stale entry out and keeps the route (OB-577).
     *
     * MUTATION: in `AutonomyCompanionStore.renumberRouteIn`, keep an entry naming `to`, and this fails.
     */
    @Test
    public void testChangeRouteIdOntoADeletedRoutesIdDropsItsStaleEntry() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int to = aFreeLocalRouteId();

        activate(id);
        Components.onTheEventThread(() ->
        {
            ui.getAutonomySession().getStore().createConfiguration("Second", "Main");
            ui.getAutonomySession().getStore().getConfiguration("Second").getJSONObject("globals")
                .put("activateRouteIDs", new org.json.JSONArray(Arrays.asList(to, id)));
            ui.getAutonomySession().getStore().save();
            return null;
        });

        renumber(name, to);

        assertEquals(activatedOnDisk("Second"), Collections.singletonList(to),
            "Second's list, the stale entry ahead of the renumbered route, came out otherwise");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "Main lost the renumbered route");
    }

    /**
     * An editor open on a route deleted after another route was renumbered, whose name a new route then takes, does
     * not save over that route: Change Route ID left its id alone (OB-577).
     *
     * MUTATION: in `RouteEditorWindow.howTheRouteMoved`, test `loadedId != null &&` before the ids again, and this
     * fails.
     */
    @Test
    public void testAnEditorOnAnotherRouteKeepsItsIdThroughChangeRouteId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        try
        {
            RouteEditorWindow frame = anEditorOnANewRoute("OB-577 X", aFreeLocalRouteId());

            renumber(name, aFreeLocalRouteId());
            Components.onTheEventThread(() ->
            {
                model.deleteRoute("OB-577 X");
                return null;
            });
            aListedRoute("OB-577 X", aFreeLocalRouteId() + 7, 45);

            String was = RouteEditing.commandsOf(model.getRoute("OB-577 X"));
            String asked = savedAnsweringYes(frame);

            assertEquals(RouteEditing.commandsOf(model.getRoute("OB-577 X")), was, "the new route named OB-577 X was"
                + " overwritten; asked " + asked);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A route editor left open on a route deleted from the Routes tab, whose id the next new route takes, does not save
     * onto that route: it adds its route back as a new one (OB-580).
     *
     * MUTATION: in `MarklinControlStation.deleteRoute(String)`, pass `false`, and this fails.
     */
    @Test
    public void testAnEditorOnARouteDeletedFromTheRoutesTabDoesNotSaveOntoTheNewRouteTakingItsId() throws Exception
    {
        try
        {
            RouteEditorWindow frame = anEditorOnANewRoute("OB-580 doomed", 0);
            int id = model.getRouteId("OB-580 doomed");

            try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
            {
                Mouse.choose((javax.swing.JMenuItem) Components.withText(RouteListDoors.rightClick(ui, "OB-580 doomed"),
                    I18n.t("route.ui.menuDeleteRoute")));
                assertTrue(Components.waitFor(() -> model.getRoute("OB-580 doomed") == null, PATIENCE_MS),
                    "precondition: Delete Route left the route; asked " + answering.asked());
            }
            aListedRoute("OB-580 new", 0, 45);
            assertEquals(model.getRouteId("OB-580 new"), id, "precondition: the new route did not take the freed id");

            String was = RouteEditing.commandsOf(model.getRoute("OB-580 new"));
            String asked = savedAnsweringYes(frame);

            assertEquals(RouteEditing.commandsOf(model.getRoute("OB-580 new")), was,
                "the new route taking the deleted route's id was overwritten; asked " + asked);
            assertNotNull(model.getRoute("OB-580 doomed"), "Save did not add the deleted route back; asked " + asked);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A route editor left open on a route the API deletes, off the event thread, does not save onto a new route given
     * its name and its id (OB-580).
     *
     * MUTATION: in `RouteEditorWindow.howTheRouteMoved`, test `loadedId != null &&` before the ids again, and this
     * fails.
     */
    @Test
    public void testAnEditorOnARouteTheApiDeletesDoesNotSaveOntoANewRouteOfItsName() throws Exception
    {
        try
        {
            RouteEditorWindow frame = anEditorOnANewRoute("OB-580 X", 0);
            int id = model.getRouteId("OB-580 X");

            model.deleteRoute("OB-580 X");
            aListedRoute("OB-580 X", 0, 45);
            assertEquals(model.getRouteId("OB-580 X"), id, "precondition: the new route did not take the freed id");

            String was = RouteEditing.commandsOf(model.getRoute("OB-580 X"));

            // Two questions on the fixed path: save as new, then that the name is taken
            try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
            {
                Components.press(Components.withText(frame, I18n.t("route.ui.frameSave")));
                answering.awaitAsked(2, PATIENCE_MS);
                Components.settle();

                assertEquals(RouteEditing.commandsOf(model.getRoute("OB-580 X")), was,
                    "the new route named OB-580 X was overwritten; asked " + answering.asked());
            }
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A route editor left open on a route an import drops, whose id the next new route takes, does not save onto that
     * route (OB-580).
     *
     * MUTATION: leave out the `routeDeleted` loop after `MarklinControlStation.importRoutes` adds the file's routes,
     * and this fails.
     */
    @Test
    public void testAnEditorOnARouteAnImportDropsDoesNotSaveOntoTheNewRouteTakingItsId() throws Exception
    {
        try
        {
            String json = model.exportRoutes();
            RouteEditorWindow frame = anEditorOnANewRoute("OB-580 doomed", 0);
            int id = model.getRouteId("OB-580 doomed");

            model.importRoutes(json, false);
            assertNull(model.getRoute("OB-580 doomed"), "precondition: the import kept the route");
            aListedRoute("OB-580 new", 0, 45);
            assertEquals(model.getRouteId("OB-580 new"), id, "precondition: the new route did not take the freed id");

            String was = RouteEditing.commandsOf(model.getRoute("OB-580 new"));
            String asked = savedAnsweringYes(frame);

            assertEquals(RouteEditing.commandsOf(model.getRoute("OB-580 new")), was,
                "the new route taking the dropped route's id was overwritten; asked " + asked);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A route editor open on a route an import brings back under its id saves onto it without asking, while the import
     * drops another route (OB-580).
     *
     * MUTATION: in `MarklinControlStation.importRoutes`, delete with `forget` true, and this fails.
     */
    @Test
    public void testAnEditorOnARouteAnImportBringsBackStillSavesOntoIt() throws Exception
    {
        try
        {
            aListedRoute("OB-580 kept", 0, 41);

            int id = model.getRouteId("OB-580 kept");
            String json = model.exportRoutes();

            aListedRoute("OB-580 dropped", 0, 45);

            RouteEditorWindow frame = (RouteEditorWindow) RouteListDoors.edit(ui, "OB-580 kept");

            model.importRoutes(json, false);
            assertNull(model.getRoute("OB-580 dropped"), "precondition: the import kept the other route");
            RouteEditing.typeInto(RouteEditing.beside(frame, "route.ui.frameName", JTextField.class),
                "OB-580 kept saved");

            assertEquals(RouteEditing.save(frame), "[]", "Save asked something after the import");
            assertEquals(model.getRouteId("OB-580 kept saved"), id, "the route was not saved at its own id");
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /**
     * A route editor open on a route an import replaces with another route under its id does not save onto that route
     * (OB-580).
     *
     * MUTATION: in `MarklinControlStation.importRoutes`'s after-loop, tell only where `now == null`, and this fails.
     */
    @Test
    public void testAnEditorOnARouteAnImportGivesAnotherNameDoesNotSaveOntoIt() throws Exception
    {
        try
        {
            aListedRoute("OB-580 B", 0, 45);

            int id = model.getRouteId("OB-580 B");
            String json = model.exportRoutes();

            model.deleteRoute("OB-580 B");
            aListedRoute("OB-580 A", id, 41);

            RouteEditorWindow frame = (RouteEditorWindow) RouteListDoors.edit(ui, "OB-580 A");

            model.importRoutes(json, false);
            assertEquals(model.getRouteId("OB-580 B"), id, "precondition: the import did not put B at A's id");

            String was = RouteEditing.commandsOf(model.getRoute("OB-580 B"));
            String asked = savedAnsweringYes(frame);

            assertEquals(RouteEditing.commandsOf(model.getRoute("OB-580 B")), was,
                "B, which the file put at A's id, was overwritten; asked " + asked);
        }
        finally
        {
            RouteEditing.closeEditors();
        }
    }

    /** Save pressed in this route editor, Yes to whatever it asks (onto the route, or as a new one); what it asked. */
    private String savedAnsweringYes(RouteEditorWindow frame) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.press(Components.withText(frame, I18n.t("route.ui.frameSave")));
            Components.waitFor(() -> !frame.isDisplayable(), PATIENCE_MS);
            Components.settle();

            return answering.asked().toString();
        }
    }

    /** The first route square on the page, with a route for its id; that id. */
    private int aRoutedSquareId() throws Exception
    {
        int id = -1;

        for (org.traincontrol.base.LayoutDiagramComponent c : model.getLayout(PAGE).getAll())
        {
            if (id < 0 && c != null && c.isRoute()) id = c.getAddress();
        }

        assertTrue(id >= 0, "precondition: " + PAGE + " has no route square");

        if (model.getRoute(id) == null) aListedRoute(ROUTE, id, 39);

        return id;
    }

    /** The route editor open on a new route of this name and id. */
    private RouteEditorWindow anEditorOnANewRoute(String name, int id) throws Exception
    {
        aListedRoute(name, id, 41);

        return (RouteEditorWindow) RouteListDoors.edit(ui, name);
    }

    /** A route of this name and id (0: the one New Route gives) that throws one accessory, shown in the route list. */
    private void aListedRoute(String name, int id, int accessory) throws Exception
    {
        List<RouteCommand> commands = new ArrayList<>();
        MarklinRoute.s88Triggers trigger = MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED;

        commands.add(RouteCommand.RouteCommandAccessory(accessory, Accessory.accessoryDecoderType.MM2, true));
        assertTrue(id == 0 ? model.newRoute(name, commands, 0, trigger, false, null)
            : model.newRoute(name, id, commands, 0, trigger, false, null),
            "precondition: route " + name + " was not added");
        Components.onTheEventThread(() ->
        {
            ui.routeListPanel().refreshRouteList();
            return null;
        });
    }

    /** Every route square naming this id on every page, by page and place, and whether it runs that route. */
    private List<String> squaresOf(int id)
    {
        List<String> out = new ArrayList<>();

        for (String page : model.getLayoutList())
        {
            LayoutDiagram diagram = model.getLayout(page);

            for (org.traincontrol.base.LayoutDiagramComponent c : diagram == null
                ? new ArrayList<org.traincontrol.base.LayoutDiagramComponent>() : diagram.getAll())
            {
                if (c == null || !c.isRoute() || c.getAddress() != id) continue;

                out.add(page + " " + c.getX() + "," + c.getY()
                    + (c.getRoute() != null && c.getRoute() == model.getRoute(id) ? "" : " without its route"));
            }
        }

        return out;
    }

    /** The setup and the railway both activate this route alone. */
    private void activate(int id) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            ui.getAutonomySession().setGlobal("activateRouteIDs", new org.json.JSONArray(Collections.singletonList(id)));
            ui.rebuildRunningLayoutFromSetup();
            return null;
        });

        assertTrue(Components.waitFor(() -> model.hasAutoLayout()
            && model.getAutoLayout().getActivateRouteIDs().equals(Collections.singletonList(id)), PATIENCE_MS),
            "precondition: the railway does not activate " + id);
        assertEquals(activatedOnDisk(), Collections.singletonList(id), "precondition: the setup on disk");
    }

    /** The activation list in the setup's file. */
    private List<Integer> activatedOnDisk() throws IOException
    {
        return activatedOnDisk("Main");
    }

    /** The activation list in that configuration's file. */
    private List<Integer> activatedOnDisk(String configuration) throws IOException
    {
        return idsIn(read("configuration-" + configuration + ".json"));
    }

    /** The activation lists of every configuration in the pre-edit note, one after the other. */
    private List<Integer> activatedInTheNote() throws IOException
    {
        org.json.JSONObject copies = read("setup-before-edit.json").getJSONObject("configurations");
        List<Integer> ids = new ArrayList<>();

        for (String name : new java.util.TreeSet<>(copies.keySet())) ids.addAll(idsIn(copies.getJSONObject(name)));

        return ids;
    }

    private org.json.JSONObject read(String file) throws IOException
    {
        File in = new File(sandbox.getFolder(), "config/autonomy/" + file);

        return new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(in.toPath()),
            java.nio.charset.StandardCharsets.UTF_8));
    }

    private static List<Integer> idsIn(org.json.JSONObject configuration)
    {
        org.json.JSONArray list = configuration.getJSONObject("globals").optJSONArray("activateRouteIDs");
        List<Integer> ids = new ArrayList<>();

        for (int i = 0; list != null && i < list.length(); i++) ids.add(list.getInt(i));

        return ids;
    }

    /** An id no route has, in the range this application allocates, so no sync follows. */
    private int aFreeLocalRouteId()
    {
        int id = 1500;

        while (model.getRoute(id) != null) id++;

        return id;
    }

    /** The route list's Change Route ID, answered with the new id. */
    private void renumber(String name, int to) throws Exception
    {
        renumber(name, to, 1, 0);
    }

    /** The same, waiting up to `millis` for `questions` questions; what was asked, each later one answered with OK. */
    private List<String> renumber(String name, int to, int questions, long millis) throws Exception
    {
        String prompt = I18n.t("route.ui.promptEnterNewRouteId");

        try (Answering answering = Answering.start(message -> message.equals(prompt)
            ? Answering.type(Integer.toString(to)) : null))
        {
            SwingUtilities.invokeAndWait(() -> Narrowed.changeRouteId(ui.routeListPanel(), name));
            answering.awaitAsked(questions, millis);
            Components.settle();
            assertEquals(model.getRouteId(name), to, "precondition: Change Route ID did not renumber " + name);

            return answering.asked();
        }
    }

    /** A page door on the strip under the Page heading, by what its icon says. */
    private AbstractButton onTheStrip(String key)
    {
        AbstractButton door = Components.find(editor, AbstractButton.class,
            each -> "toolBarButton".equals(each.getClientProperty("JButton.buttonType"))
                && I18n.t(key).equals(each.getToolTipText()));

        assertNotNull(door, "the strip has no " + key);

        return door;
    }

    /** Holds the layout index locked from a JVM of its own, as a sync client's lock does, so that reading it fails. */
    private void lockTheIndex() throws Exception
    {
        File index = new File(sandbox.getFolder(), "config/gleisbild.cs2");

        File ready = new File(sandbox.getFolder(), "ready");

        letGo = new File(sandbox.getFolder(), "stop");

        holding = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(), "-cp",
            System.getProperty("java.class.path"), "support.HoldsALock", index.getPath(), ready.getPath(), letGo.getPath())
            .redirectErrorStream(true).redirectOutput(new File(sandbox.getFolder(), "holding.log")).start();

        assertTrue(Components.waitFor(ready::isFile, PATIENCE_MS), "precondition: the index could not be locked");
    }

    private void letTheIndexGo() throws Exception
    {
        if (holding == null) return;

        java.nio.file.Files.write(letGo.toPath(), new byte[] {1});

        holding.waitFor();

        holding = null;
    }

    /**
     * What a page door said of the locked index, its last word, over this window.  From an editor, stepping out reloads
     * the layout, which meets the lock and goes back to the station's, so the door finds it has no local layout.
     */
    private static void assertTheIndexMessageOver(Answering answering, Window over) throws Exception
    {
        Answering.Question said = awaitTheIndexMessage(answering);

        for (Answering.Question each : answering.questions())
        {
            assertSame(each.owner, over, "\"" + each.message + "\" hangs off the wrong window");
        }

        assertIsTheIndexMessage(said, over);
    }

    /** The door's last word, once it has said what it says of the locked index. */
    private static Answering.Question awaitTheIndexMessage(Answering answering)
    {
        final String saving = I18n.f("layout.ui.errorSavingLayoutWithMessage", "").trim();

        final String notLocal = I18n.t("layout.ui.errorEditingOnlySupportedForLocalFiles");

        assertTrue(Components.waitFor(() -> answering.questions().stream()
            .anyMatch(each -> each.message.startsWith(saving) || each.message.equals(notLocal)), PATIENCE_MS),
            "the door said " + answering.asked());

        Components.settle();

        List<Answering.Question> all = answering.questions();

        return all.get(all.size() - 1);
    }

    private static void assertIsTheIndexMessage(Answering.Question said, Window over)
    {
        final String notLocal = I18n.t("layout.ui.errorEditingOnlySupportedForLocalFiles");

        IOException why = LayoutDiagram.getUnreadableIndex();

        AskingWindows.assertSaid(said, over, said.message.equals(notLocal) ? notLocal
            : I18n.f("layout.ui.errorSavingLayoutWithMessage", why.getMessage()));
    }

    /** Delete Current Page from this button, answered Yes, on a page whose index cannot be read. */
    private void assertDeleteMeetsTheIndex(AbstractButton door, Window over) throws Exception
    {
        lockTheIndex();

        final String confirm = I18n.f("layout.ui.confirmDeleteLayoutPageAreYouSure", PAGE);

        try (Answering answering = Answering.start(message -> confirm.equals(message)
            ? Answering.press(I18n.t("ui.yes")) : null))
        {
            Components.press(door);

            assertTheIndexMessageOver(answering, over);
        }

        Components.settle();

        assertTrue(new File(sandbox.getFolder(), "config/gleisbilder/" + PAGE + ".cs2").isFile(),
            "the page went though the index could not be read");
    }

    /**
     * Delete Current Page from the track editor, with the index unreadable, says so over the editor.
     *
     * MUTATION: `this` for `over` at `settleTheAbsentPages` in `LayoutFileActions.deleteConfirmedPage`, and it hangs off
     * the main window.
     */
    @Test
    public void testAnUnreadableIndexIsSaidOverTheEditor() throws Exception
    {
        openTheEditor();

        assertDeleteMeetsTheIndex(onTheStrip("ui.main.toolbar.deleteCurrentPage"), editor);
    }

    /**
     * And from the Layouts menu, over the main window.
     *
     * MUTATION: `null` for the window in `showOnTheEventThread`, and it hangs off nothing.
     */
    @Test
    public void testAnUnreadableIndexFromTheLayoutsMenuIsSaidOverTheMainWindow() throws Exception
    {
        Components.select(pageList(), PAGE);

        Components.settle();

        assertDeleteMeetsTheIndex((AbstractButton) Reflect.get(TrainControlUI.class, ui, "deleteLayoutMenuItem"), ui);
    }

    private javax.swing.JComboBox<?> pageList() throws Exception
    {
        return (javax.swing.JComboBox<?>) Reflect.get(TrainControlUI.class, ui, "LayoutList");
    }

    /**
     * Duplicate Current Page from the track editor, whose worker meets the unreadable index, says so over the editor.
     *
     * MUTATION: `this.ui` for `over` at `settleTheAbsentPages` in `duplicateOrRenameCurrentLayout`, and it hangs off the
     * main window.
     */
    @Test
    public void testAnUnreadableIndexAtDuplicateIsSaidOverTheEditor() throws Exception
    {
        openTheEditor();

        lockTheIndex();

        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(onTheStrip("ui.main.toolbar.duplicateCurrentPage"));

            assertTheIndexMessageOver(answering, editor);
        }

        assertFalse(model.getLayoutList().stream().anyMatch(page -> page.endsWith(" copy")),
            "the page was made though the index could not be read: " + model.getLayoutList());
    }

    /**
     * Combine Linked Pages from the track editor, whose worker meets the unreadable index, says so over the editor.
     *
     * MUTATION: `this.ui` for the editor at `settleTheAbsentPages` in `combineOnAWorker`, and it hangs off the main
     * window.
     */
    @Test
    public void testAnUnreadableIndexAtCombineIsSaidOverTheEditor() throws Exception
    {
        openTheEditor();

        lockTheIndex();

        final String prompt = I18n.t("layout.ui.promptCombinedPageName");

        try (Answering answering = Answering.start(message -> message.startsWith(prompt)
            ? Answering.type("OB-324 combined") : Answering.pressAt(0)))
        {
            Components.press(Components.withText(editor, I18n.t("layout.ui.menuCombineLinkedPages")));

            assertTheIndexMessageOver(answering, editor);
        }

        assertFalse(model.getLayoutList().contains("OB-324 combined"),
            "the page was made though the index could not be read");
    }

    /**
     * Moving a page from the track editor, with the index unreadable, says so over the editor.
     *
     * MUTATION: `this.ui` for `from == null ? this.ui : from` at `settleTheAbsentPages` in `reorder`, and it hangs off the
     * main window.
     */
    @Test
    public void testAnUnreadableIndexAtAPageMoveIsSaidOverTheEditor() throws Exception
    {
        openTheEditor();

        lockTheIndex();

        try (Answering answering = Answering.start(message -> null))
        {
            Components.press(onTheStrip("layout.ui.tooltipMovePageDown"));

            assertTheIndexMessageOver(answering, editor);
        }
    }

    /**
     * An editor gone by the time its worker has something to say gives way to the main window: the window goes as the name
     * is answered, ahead of whatever the door posts next.
     *
     * MUTATION: `over` for `over.isShowing() ? over : this` in `showOnTheEventThread`, and it hangs off a window that is
     * not there.
     */
    @Test
    public void testAnEditorGoneBeforeItsMessageGivesWayToTheMainWindow() throws Exception
    {
        openTheEditor();

        lockTheIndex();

        final String prompt = I18n.t("layout.ui.promptCombinedPageName");

        try (Answering answering = Answering.start(message ->
        {
            if (!message.startsWith(prompt)) return Answering.pressAt(0);

            // Posted from a post, so that it lands behind the press of OK this answer posts
            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> editor.setVisible(false)));

            return Answering.type("OB-324 combined");
        }))
        {
            Components.press(Components.withText(editor, I18n.t("layout.ui.menuCombineLinkedPages")));

            assertIsTheIndexMessage(awaitTheIndexMessage(answering), ui);
        }
    }
}
