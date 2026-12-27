package ui;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JTextField;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.EditorWindow;
import support.Railway;
import support.Reflect;
import support.RouteEditing;
import support.RouteListDoors;

/**
 * Change Route ID takes the new id to every square, setup and pre-edit note that names the route, including those of a
 * layout folder held at the start, paid as it reads (OB-577, OB-579).
 */
public class testChangeRouteIdTakesTheIdAlong extends support.ChangeRouteIdWindow
{
    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        use(Railway.open("live-snapshot").withPages(5));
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
        Components.run(() ->
        {
            ui.getAutonomySession().getStore().configurationFiles().createConfiguration("Second", "Main");
            ui.getAutonomySession().getStore().save();
        });

        assertEquals(activatedOnDisk("Second"), Collections.singletonList(id), "precondition: the second configuration");

        for (boolean save : new boolean[] {true, false})
        {
            String door = save ? "Save" : "Cancel";

            openTheEditor(true);
            Components.run(() ->
            {
                org.traincontrol.automationui.AutonomySession setup = ui.getAutonomySession();
                setup.stations().setPointProperty(setup.getReducer().getPoints().keySet().iterator().next(), "maxTrainLength",
                    save ? 7 : 8);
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
        Components.run(() -> Reflect.setRun(ui, "autonomySession", null));

        int to = aFreeLocalRouteId();

        // The route list's refresh after the model's renumber builds a setup again, from the file
        renumber(name, to);

        assertEquals(activatedOnDisk(), Collections.singletonList(to), "the setup nothing has open kept another list");
    }

    /**
     * With the page editor open and an undo step pending, Change Route ID reaches that step too: Undo puts the page
     * back with the route's squares still on the new id, running the route (OB-577).
     *
     * MUTATION: leave out the undo stacks, or `pageAsOpened`, in `LayoutEditor.routeRenumbered`, and this fails.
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
        Components.run(() -> Reflect.method(LayoutEditor.class, "snapshotLayout").invoke(open));

        int to = aFreeLocalRouteId();

        renumber(name, to);
        Components.run(() -> open.undo());
        Components.settle();

        assertEquals(squaresOf(to), squares, "Undo put the route's squares back on " + id + ", not " + to);

        // And the page as opened, which Cancel puts back before the setup (OB-678)
        final Object opened = Reflect.get(LayoutEditor.class, open, "undoPoint");

        Components.onTheEventThread(() -> Reflect.call(opened.getClass(), opened, "undoAutonomyEdits"));
        assertEquals(squaresOf(to), squares, "Cancel put the route's squares back on " + id + ", not " + to);
    }

    /**
     * A route square cut as a group before Change Route ID, or copied before an Undo and it, is pasted with the new id, and
     * the palette's own route piece, held, keeps its address.
     *
     * MUTATION: in `LayoutEditor.routeRenumbered`, leave out the group held, the piece held, or `this.lastX != -1`.
     */
    @Test
    public void testARouteSquareHeldThroughChangeRouteIdIsPastedWithTheNewId() throws Exception
    {
        int id = aRoutedSquareId();
        final String name = model.getRoute(id).getName();
        final List<String> squares = squaresOf(id);
        final LayoutDiagramComponent route = model.getLayout(PAGE).getAll().stream()
            .filter(c -> c != null && c.isRoute() && c.getAddress() == id).findFirst().get();
        final int x = route.getX(), y = route.getY();

        openTheEditor(false);

        final LayoutEditor open = editor;
        int now = id;

        for (boolean group : new boolean[] {true, false})
        {
            final int from = now, to = aFreeLocalRouteId();

            if (group) EditorWindow.pick(open, x, y, x, y);
            Components.run(() ->
            {
                if (group) open.cutSelection();
                else
                {
                    // Undo puts new pieces on the page, so the one held is no longer the page's
                    open.initCopy(EditorWindow.square(open, x, y), null, false);
                    open.undo();
                    open.redo();
                }
            });
            assertEquals(squaresOf(from).size(), squares.size() - (group ? 1 : 0), "precondition: the squares before it");

            renumber(name, to);
            Components.run(() ->
            {
                if (group) open.pasteSelection(x, y);
                else open.executeTool(EditorWindow.square(open, x, y));
            });
            Components.settle();

            assertEquals(squaresOf(to), squares, "a route square " + (group ? "cut" : "copied") + " at " + from
                + " and pasted after Change Route ID made it " + to);
            now = to;
        }

        if (model.getRoute(1) == null) aListedRoute("Route one", 1, 39);

        final LayoutLabel palette = Components.find(open, LayoutLabel.class, each -> each.getComponent() != null
            && each.getComponent().isRoute() && open.getGridX(each) < 0);

        Components.run(() -> open.initCopy(palette, palette.getComponent(), false));
        renumber(model.getRoute(1).getName(), aFreeLocalRouteId());
        assertEquals(palette.getComponent().getAddress(), 1, "Change Route ID changed the palette's route piece");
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

    /** Renumbers a routed square's route, its setup active, while the layout's folder is held; the new id. */
    private int renumberedWhileHeld() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        activate(id);

        int to = aFreeLocalRouteId();

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));

        return to;
    }

    /** Reads the layout, then does this, while the setup's file cannot be written. */
    private void readingWithTheSetupReadOnly(java.util.concurrent.Callable<?> then) throws Exception
    {
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
            then.call();
        }
        finally
        {
            configuration.setWritable(true);
        }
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
        renumberedWhileHeld();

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
        int to = renumberedWhileHeld();

        readingWithTheSetupReadOnly(() -> null);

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
        int to = renumberedWhileHeld();
        String name = model.getRoute(to).getName();

        readingWithTheSetupReadOnly(() ->
        {
            Components.run(() -> Reflect.setRun(ui, "autonomySession", null));
            renumber(name, to + 1, 2, PATIENCE_MS);
            return null;
        });
        askedAsItReads(1, 3000);

        assertEquals(savedAgain(), Collections.singletonList(to + 1), "the chain lost the route");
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
     * A stale entry naming the new id still goes from a configuration that never named the route, or that
     * configuration would start activating it (OB-577).
     *
     * MUTATION: in `SetupRepairs.renumberRouteIn`, leave a list that does not name `from` as it is, and this
     * fails.
     */
    @Test
    public void testAStaleNewIdGoesFromAConfigurationWithoutTheRoute() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();

        activate(id);
        Components.run(() ->
        {
            ui.getAutonomySession().getStore().configurationFiles().createConfiguration("Second", "Main");
            ui.getAutonomySession().getStore().getConfiguration("Second").getJSONObject("globals")
                .put("activateRouteIDs", new org.json.JSONArray(Collections.singletonList(to)));
            ui.getAutonomySession().getStore().save();
        });

        renumber(model.getRoute(id).getName(), to);

        assertEquals(activatedOnDisk("Second"), Collections.<Integer>emptyList(), "Second kept the stale entry");
    }

    /** The setup built now saved; the activation list on disk then. */
    private List<Integer> savedInTheSession() throws Exception
    {
        Components.run(() -> ui.getAutonomySession().getStore().save());

        return activatedOnDisk();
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

    /**
     * Change Route ID onto an id a deleted route left in a configuration's list, ahead of the renumbered route, takes
     * the stale entry out and keeps the route (OB-577).
     *
     * MUTATION: in `SetupRepairs.renumberRouteIn`, keep an entry naming `to`, and this fails.
     */
    @Test
    public void testChangeRouteIdOntoADeletedRoutesIdDropsItsStaleEntry() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int to = aFreeLocalRouteId();

        activate(id);
        Components.run(() ->
        {
            ui.getAutonomySession().getStore().configurationFiles().createConfiguration("Second", "Main");
            ui.getAutonomySession().getStore().getConfiguration("Second").getJSONObject("globals")
                .put("activateRouteIDs", new org.json.JSONArray(Arrays.asList(to, id)));
            ui.getAutonomySession().getStore().save();
        });

        renumber(name, to);

        assertEquals(activatedOnDisk("Second"), Collections.singletonList(to),
            "Second's list, the stale entry ahead of the renumbered route, came out otherwise");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "Main lost the renumbered route");
    }

    /** The activation lists of every configuration in the pre-edit note, one after the other. */
    private List<Integer> activatedInTheNote() throws IOException
    {
        org.json.JSONObject copies = read("setup-before-edit.json").getJSONObject("configurations");
        List<Integer> ids = new ArrayList<>();

        for (String name : new java.util.TreeSet<>(copies.keySet())) ids.addAll(idsIn(copies.getJSONObject(name)));

        return ids;
    }
}
