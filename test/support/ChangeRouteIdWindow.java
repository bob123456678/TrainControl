package support;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;

/**
 * The main window over the live snapshot, with the doors and readings the Change Route ID claims share: renumbering
 * through the route list, a route square's id, and the setups' activation lists on disk.
 */
public abstract class ChangeRouteIdWindow extends LiveSnapshotWindow
{
    protected static final String PAGE = "1 - Main";

    protected void openTheEditor() throws Exception
    {
        openTheEditor(false);
    }

    protected void openTheEditor(boolean autonomy) throws Exception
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

    /** The activation list of the setup built now, in its memory. */
    protected List<Integer> activatedInTheSession() throws Exception
    {
        return Components.onTheEventThread(() -> idsIn(ui.getAutonomySession().getStore().getConfiguration("Main")));
    }

    /** The setup built again from its files and saved; the activation list on disk then. */
    protected List<Integer> savedAgain() throws Exception
    {
        Components.onTheEventThread(() ->
        {
            Reflect.set(org.traincontrol.gui.autonomy.AutonomyRun.class, support.Reflect.run(ui), "autonomySession", null);
            ui.getAutonomySession().getStore().save();
            return null;
        });

        return activatedOnDisk();
    }

    /** What the layout's read asks, waiting up to `millis` for `questions` of them; each answered with OK. */
    protected List<String> askedAsItReads(int questions, long millis) throws Exception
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
    protected java.nio.file.Path heldPage()
    {
        return new File(sandbox.getFolder(), "config/gleisbilder/OB577 held.cs2").toPath();
    }

    /** Runs `what` on the event thread with no setup built and the layout folder held at the start. */
    protected void whileHeld(String path, java.util.concurrent.Callable<Object> what) throws Exception
    {
        try
        {
            Components.onTheEventThread(() ->
            {
                Reflect.set(org.traincontrol.gui.autonomy.AutonomyRun.class, support.Reflect.run(ui), "autonomySession", null);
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

    protected static byte[] aPageWithASquareAt(int id)
    {
        return ("[gleisbildseite]\r\nelement\r\n .id=0x101\r\n .typ=fahrstrasse\r\n .artikel=" + id + "\r\n")
            .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    protected static String textOf(java.nio.file.Path file) throws IOException
    {
        return new String(java.nio.file.Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    /** The first route square on the page, with a route for its id; that id. */
    protected int aRoutedSquareId() throws Exception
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

    /** A route of this name and id (0: the one New Route gives) that throws one accessory, shown in the route list. */
    protected void aListedRoute(String name, int id, int accessory) throws Exception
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
    protected List<String> squaresOf(int id)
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
    protected void activate(int id) throws Exception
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
    protected List<Integer> activatedOnDisk() throws IOException
    {
        return activatedOnDisk("Main");
    }

    /** The activation list in that configuration's file. */
    protected List<Integer> activatedOnDisk(String configuration) throws IOException
    {
        return idsIn(read("configuration-" + configuration + ".json"));
    }

    protected org.json.JSONObject read(String file) throws IOException
    {
        File in = new File(sandbox.getFolder(), "config/autonomy/" + file);

        return new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(in.toPath()),
            java.nio.charset.StandardCharsets.UTF_8));
    }

    protected static List<Integer> idsIn(org.json.JSONObject configuration)
    {
        org.json.JSONArray list = configuration.getJSONObject("globals").optJSONArray("activateRouteIDs");
        List<Integer> ids = new ArrayList<>();

        for (int i = 0; list != null && i < list.length(); i++) ids.add(list.getInt(i));

        return ids;
    }

    /** An id no route has, in the range this application allocates, so no sync follows. */
    protected int aFreeLocalRouteId()
    {
        int id = 1500;

        while (model.getRoute(id) != null) id++;

        return id;
    }

    /** The route list's Change Route ID, answered with the new id. */
    protected void renumber(String name, int to) throws Exception
    {
        renumber(name, to, 1, 0);
    }

    /** The same, waiting up to `millis` for `questions` questions; what was asked, each later one answered with OK. */
    protected List<String> renumber(String name, int to, int questions, long millis) throws Exception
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
}
