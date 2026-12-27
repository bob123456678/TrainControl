package org.traincontrol.gui.layouteditor;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;
import static org.testng.Assert.*;
import org.json.JSONObject;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.model.ViewListener;

/**
 * `EditorUndoPoint` on a fake window and a one-page setup: what Cancel and Discard put back.  Its integration claims
 * are MT-406's in `regression.testCancelUndoesAutonomyEdits`, `regression.testEditorSwitchClearsPageState` and the
 * discard claims of `ui.testTheTrainWindow`.
 */
public class testEditorUndoPoint
{
    private File folder;
    private AutonomySession session;
    private EditorUndoPoint point;
    private LayoutDiagram page;

    /** What the fake window and the save were asked, in order. */
    private final List<String> asked = new ArrayList<>();

    private static final TileKey NEAR = new TileKey("main", 3, 1);
    private static final TileKey FAR = new TileKey("main", 5, 1);

    @BeforeMethod
    public void setUp() throws IOException
    {
        asked.clear();
        folder = Files.createTempDirectory("tc-undo-point").toFile();
        session = aSession();
        point = new EditorUndoPoint(fakeWindow(), () -> page, s -> asked.add("remember"));
    }

    /** The setup's folder, deepest first so each folder is empty when its turn comes. */
    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        try (Stream<Path> deepestFirst = Files.walk(folder.toPath()).sorted(Comparator.reverseOrder()))
        {
            deepestFirst.forEach(each -> each.toFile().delete());
        }
    }

    /**
     * Taken, the point holds the setup as it was and writes the disk note; Cancel puts the setup back; the window's
     * close gives the note back.
     *
     * MUTATION: in `takeTheUndoPoint`, take no snapshot (`autonomyAsOpened = null`), and this fails.
     */
    @Test
    public void testTheUndoPointIsTakenAndGivenBack()
    {
        JSONObject opened = session.edits().snapshotSetup();

        point.takeTheUndoPoint(session);

        assertTrue(session.getStore().editNote().hasUnfinishedEditNote(), "taking the point wrote no disk note for a restart");

        session.setPageExcluded("main", true);

        assertTrue(point.setupChangedSince(), "an edit since the point was not seen, so closing would not ask");

        point.undoAutonomyEdits();

        assertTrue(session.edits().snapshotSetup().similar(opened), "Cancel did not put the setup back as the point took it");
        assertTrue(asked.contains("standTheTrainsBack"), "Cancel did not stand the trains back: " + asked);
        assertFalse(point.setupChangedSince(), "the point is still held after Cancel used it");

        point.giveTheNoteBack();

        assertFalse(session.getStore().editNote().hasUnfinishedEditNote(), "the note stayed after the window closed, and would "
            + "revert saved work at the next start");
    }

    /**
     * Cancel puts the track back before the setup, whose rebuild fits it to the track it finds and saves it (OB-678).
     *
     * MUTATION: in `undoAutonomyEdits`, put the page back after `restoreSetup`, or not at all.
     */
    @Test
    public void testTheTrackIsPutBackBeforeTheSetup() throws IOException
    {
        point.takeTheUndoPoint(session);

        page.setEdit();
        page.shiftRight(2);
        assertNotEquals(page.getComponent(3, 1).getType(), componentType.FEEDBACK, "precondition: the track did not move");

        point.undoAutonomyEdits();

        assertEquals(page.getComponent(3, 1).getType(), componentType.FEEDBACK, "the track was not put back");
        assertEquals(page.getSx(), 8, "the page keeps the column the edit added");
        assertTrue(session.getReducer().getPoints().containsKey(NEAR), "the setup was rebuilt on the edited track, not on "
            + "the track as opened: " + session.getReducer().getPoints().keySet());
    }

    /**
     * Discard puts the opening setup back and has the railway rebuilt from it; with no point, the panel's own discard
     * answers.
     *
     * MUTATION: in `discardAutonomyWork`, skip `restoreSetup` (`failed = null` on both branches), and this fails.
     */
    @Test
    public void testADiscardPutsTheOpeningSetupBack()
    {
        JSONObject opened = session.edits().snapshotSetup();

        point.takeTheUndoPoint(session);

        session.setPageExcluded("main", true);

        assertNull(point.discardAutonomyWork(() -> "the panel's"), "the discard failed");
        assertTrue(session.edits().snapshotSetup().similar(opened), "Discard did not put the opening setup back");
        assertTrue(asked.contains("rebuildRunningLayoutFromSetup"), "the railway was not rebuilt from the setup put "
            + "back: " + asked);

        point.takeTheUndoPoint(null);

        assertEquals(point.discardAutonomyWork(() -> "the panel's"), "the panel's",
            "with no point taken, the panel's own discard did not answer");
    }

    /**
     * A train turned an odd number of times since the point is turned again on Discard, and the setup saved; one
     * turned twice faces as it did and is left alone.
     *
     * MUTATION: in `discardAutonomyWork`, drop the `turnAgain` call, and this fails.
     */
    @Test
    public void testATrainTurnedSinceIsTurnedAgain()
    {
        session.trains().placeLocomotive(NEAR, "BR 218");
        session.trains().setFacing(NEAR, Side.E);
        session.trains().placeLocomotive(FAR, "BR 01");
        session.trains().setFacing(FAR, Side.E);

        point.takeTheUndoPoint(session);

        session.trains().turned("BR 218");
        session.trains().turned("BR 01");
        session.trains().turned("BR 01");

        assertNull(point.discardAutonomyWork(() -> "the panel's"), "the discard failed");
        assertEquals(session.trains().getFacing(NEAR), Side.W, "the train turned since was not turned again");
        assertEquals(session.trains().getFacing(FAR), Side.E, "a train turned twice does not face as it did");
        assertTrue(asked.contains("remember") && asked.contains("autonomySetupChanged"),
            "the turn put back was not saved and told: " + asked);
    }

    /** A window answering only what the point asks; every other question gets its type's zero. */
    private LayoutEditor.Main fakeWindow()
    {
        ViewListener model = (ViewListener) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) -> zero(method.getReturnType()));

        return (LayoutEditor.Main) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {LayoutEditor.Main.class}, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "getModel": return model;
                    case "getAutonomySession": return session;
                    case "whereTheTrainsAre": return new LinkedHashMap<String, String[]>();
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    case "toString": return "fake window";
                    default: break;
                }

                asked.add(method.getName());

                return zero(method.getReturnType());
            });
    }

    private static Object zero(Class<?> type)
    {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        return null;
    }

    /** A setup of one line of sensors, 1 to 7, stations at 3 and 5, in its own folder. */
    private AutonomySession aSession() throws IOException
    {
        page = new LayoutDiagram("main", 8, 2, null, null);

        for (int x = 1; x <= 7; x++)
            page.addComponent(x % 2 == 1 ? componentType.FEEDBACK : componentType.STRAIGHT, x, 1, 0, 0, x % 2 * x,
                x % 2 * (x + 8), accessoryDecoderType.MM2, null);

        AutonomySession built = new AutonomySession(Files.createTempDirectory(folder.toPath(), "setup").toFile());

        built.open(Arrays.asList(page));
        built.initialize("Undo");

        for (TileKey station : new TileKey[] {NEAR, FAR}) built.stations().setStation(station, true);

        return built;
    }
}
