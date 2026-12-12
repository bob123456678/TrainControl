package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.Stream;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import support.Components;

/**
 * `LiveSetupMenus` on a fake window: when the track diagram's borrowed panel is built, kept and dropped.  Its
 * integration claims are the diagram menu's claims in `ui.testTheTrainWindow` and `ui.testAutonomySetupInTheApp`.
 */
public class testLiveSetupMenus
{
    private File folder;
    private AutonomySession session;
    private boolean local, editorOpen;
    private LiveSetupMenus menus;

    @BeforeMethod
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("tc-live-menus").toFile();
        session = aSession();
        local = true;
        editorOpen = false;
        menus = new LiveSetupMenus(fakeWindow());
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        try (Stream<Path> files = Files.walk(folder.toPath()))
        {
            files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    /**
     * One panel per session: asked again, the same panel; nothing built before the first ask.
     *
     * MUTATION: in `liveSetupPanel`, build a panel on every ask (`if (true)`), and this fails.
     */
    @Test
    public void testOnePanelServesTheSession() throws Exception
    {
        assertNull(menus.panel(), "a panel was built before anything asked for one");

        AutonomyEditorPanel first = built();

        assertNotNull(first, "no panel for a local layout with a setup and no editor");
        assertSame(built(), first, "a second ask built a second panel for the same session");
        assertSame(menus.panel(), first, "the panel held is not the one handed out");
    }

    /**
     * A new session gets a new panel: the old one edits a setup that is no longer loaded.
     *
     * MUTATION: in `liveSetupPanel`, drop `|| autonomyTileMenusFor != session`, and this fails.
     */
    @Test
    public void testANewSessionGetsANewPanel() throws Exception
    {
        AutonomyEditorPanel first = built();

        session = aSession();

        AutonomyEditorPanel second = built();

        assertNotNull(second, "no panel for the new session");
        assertNotSame(second, first, "the old session's panel was kept for the new session");
    }

    /**
     * No panel while an editor holds the setup (OB-076), or for a layout not stored here, or with no setup; one that
     * was built stays held, and the next ask after the editor closes hands it out again.
     *
     * MUTATION: in `liveSetupPanel`, drop `if (ui.isLayoutEditorOpen()) return null;`, and this fails.
     */
    @Test
    public void testNoPanelWhileAnEditorHoldsTheSetup() throws Exception
    {
        AutonomyEditorPanel first = built();

        editorOpen = true;

        assertNull(built(), "a panel was handed out while an editor holds the setup, whose Cancel would revert its edits");
        assertNull(Components.onTheEventThread(() -> menus.tileMenu(new TileKey("main", 3, 1))),
            "the diagram got a setup menu while an editor holds the setup");
        assertSame(menus.panel(), first, "an editor opening dropped the held panel");

        editorOpen = false;

        assertSame(built(), first, "the panel was not handed out again once the editor closed");

        local = false;

        assertNull(built(), "a panel was handed out for a layout not stored on this computer");

        local = true;
        session = null;

        assertNull(built(), "a panel was handed out with no setup");
    }

    /**
     * Forgetting drops the panel, so the next ask builds one afresh.
     *
     * MUTATION: make `forget` leave `autonomyTileMenusFor` set, and this fails.
     */
    @Test
    public void testForgettingBuildsAfresh() throws Exception
    {
        AutonomyEditorPanel first = built();

        menus.forget();

        assertNull(menus.panel(), "forget left the panel held");

        AutonomyEditorPanel again = built();

        assertNotNull(again, "no panel after forget");
        assertNotSame(again, first, "forget kept the old panel");
    }

    private AutonomyEditorPanel built() throws Exception
    {
        return Components.onTheEventThread(() -> menus.liveSetupPanel());
    }

    /** A window answering only what the menus ask; every other question gets its type's zero. */
    private LiveSetupMenus.Main fakeWindow()
    {
        return (LiveSetupMenus.Main) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {LiveSetupMenus.Main.class}, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "isLocalLayout": return local;
                    case "isLayoutEditorOpen": return editorOpen;
                    case "getAutonomySession": return session;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    case "toString": return "fake window";
                    default: break;
                }

                Class<?> type = method.getReturnType();

                if (type == boolean.class) return false;
                if (type == int.class) return 0;
                if (type == long.class) return 0L;
                return null;
            });
    }

    /** A one-page setup: three sensors on a row, a station on the middle one. */
    private AutonomySession aSession() throws IOException
    {
        File here = Files.createTempDirectory(folder.toPath(), "setup").toFile();
        AutonomySession built = new AutonomySession(here);
        LayoutDiagram page = new LayoutDiagram("main", 7, 3, null, null);

        for (int x = 1; x <= 5; x++)
        {
            componentType type = x % 2 == 1 ? componentType.FEEDBACK : componentType.STRAIGHT;
            int address = type == componentType.FEEDBACK ? 4 + x : 0;

            page.addComponent(type, x, 1, 0, 0, address, address, accessoryDecoderType.MM2, null);
        }
        page.setPageId("1");

        built.open(Arrays.asList(page));
        built.initialize("Live");
        built.setStation(new TileKey("main", 3, 1), true);
        built.rebuild();

        return built;
    }
}
