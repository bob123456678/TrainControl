package regression;

import java.awt.Component;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyMenu;
import org.traincontrol.gui.autonomy.JsonExportPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.util.I18n;
import support.Components;
import support.DialogWatch;
import support.DiskState;
import support.EditorWindow;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.OwnClipboard;
import support.RouteEditing;
import support.SandboxedWindow;
import support.SourceOf;

/**
 * The Autonomy and Routes menus after the menu review: every item that moved, was renamed or is new reaches the door
 * it reached before, found in the real menu by its text and clicked, and each menu offers what it offered before,
 * changed only as the answers say.
 *
 * On a copy of the frozen railway in debug, because the doors write the setup and the debug export is part of the
 * census.
 *
 * @author Adam
 */
public class testTheAutonomyAndRoutesMenusKeepTheirWiring
{
    /** A second configuration, so the Configuration submenu has a choice to make. */
    private static final String SPARE = "D50 spare";

    private static final String DIVIDER = "---";

    /** The Autonomy menu of the menu bar. */
    private static final String AUTONOMY = "autosetup.ui.menuAutonomy";

    /** The page the editor is opened on. */
    private static final String PAGE = "1 - Main";

    /** One claim's window over its own copy of the frozen railway, with a configuration loaded. */
    private static void onItsOwnWindow(SandboxedWindow.OnTheWindow claim) throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            assertNotNull(ui.getAutonomySession(), "precondition: the window has no autonomy session");

            String kept = ui.getAutonomySession().getStore().getActiveConfiguration();

            assertNotNull(kept, "precondition: the frozen railway has no configuration");

            if (ui.getActiveDiagramConfiguration() == null) load(ui, kept);

            assertTrue(Components.waitFor(() -> ui.getActiveDiagramConfiguration() != null, 30000),
                "precondition: no configuration is loaded");

            claim.run(ui);
        }, ui ->
        {
            Mouse.closeMenus();

            EditorWindow.closeAll();
        });
    }

    // ---------------------------------------------------------------- one Manage list

    /**
     * The Autonomy menu's Manage Configurations holds the one list, in the answer's order.
     *
     * MUTATION: put Import... and Export... back in the Configuration submenu, and this fails.
     */
    @Test
    public void testTheMenuHoldsTheManageList() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            List<String> list = Arrays.asList(t("autosetup.ui.menuNewConfiguration"), DIVIDER,
                t("autosetup.ui.menuSaveAsConfiguration"), t("autosetup.ui.menuRenameConfiguration"), t("autosetup.ui.menuDeleteConfiguration"), DIVIDER,
                t("autosetup.ui.btnImportConfiguration"), t("autosetup.ui.btnExportConfiguration"), DIVIDER,
                t("autosetup.ui.menuUnloadAutonomy"), t("autosetup.ui.menuDeleteSetup"));

            assertEquals(shape(theManageSubmenu(ui).getMenuComponents()), list,
                "the Autonomy menu's Manage Configurations is not the one list (D50)");
        });
    }

    /**
     * Each item of the Manage list, clicked, reaches its door: New Configuration... asks for the copy's name,
     * Rename... for the configuration's new one, Delete... which to delete, Import... for a file to open, Export... for
     * one to save, deleting the whole setup asks first, and Stop Using Autonomy unloads.
     *
     * MUTATION: wire an item of the list to another item's action, and this fails.
     */
    @Test
    public void testEveryManageItemReachesItsDoor() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            String loaded = ui.getActiveDiagramConfiguration();

            aSpare(session, loaded);

            try (Doors doors = new Doors())
            {
                // TO ITS DOOR, THEN AWAY: every question is closed unanswered
                assertTrue(doors.click(manageItem(ui, "autosetup.ui.menuNewConfiguration")).startsWith(
                    t("autosetup.ui.menuNewConfiguration") + " | " + t("autosetup.ui.promptConfigurationName")
                        + " | "), "New Configuration... does not ask for the copy's name: " + doors.seen);

                assertTrue(doors.click(manageItem(ui, "autosetup.ui.menuSaveAsConfiguration")).startsWith(
                    t("autosetup.ui.menuSaveAsConfiguration") + " | " + t("autosetup.ui.promptConfigurationName")
                        + " | "), "Save As... does not ask for the copy name: " + doors.seen);

                assertTrue(doors.click(manageItem(ui, "autosetup.ui.menuRenameConfiguration"))
                    .endsWith(" | " + t("autosetup.ui.promptConfigurationName") + " | " + loaded),
                    "Rename... does not ask for a new name for " + loaded + ": " + doors.seen);

                assertTrue(doors.click(manageItem(ui, "autosetup.ui.menuDeleteConfiguration")).startsWith(
                    t("autosetup.ui.titleDeleteConfiguration") + " | "
                        + t("autosetup.ui.promptWhichConfigurationToDelete") + " | "),
                    "Delete... does not ask which configuration: " + doors.seen);

                assertEquals(doors.click(manageItem(ui, "autosetup.ui.btnImportConfiguration")),
                    "open a file", "Import... does not ask for a file to open");

                assertEquals(doors.click(manageItem(ui, "autosetup.ui.btnExportConfiguration")),
                    "save a file", "Export... does not ask where to save");

                assertEquals(doors.click(manageItem(ui, "autosetup.ui.menuDeleteSetup")),
                    t("autosetup.ui.menuDeleteSetup") + " | "
                        + I18n.f("autosetup.ui.confirmDeleteSetup", session.getStore().getConfigurationNames().size()),
                    "deleting the whole setup does not ask first");

                assertTrue(session.getStore().getConfigurationNames().containsAll(Arrays.asList(loaded, SPARE)),
                    "a question closed unanswered deleted a configuration: " + doors.seen);

                assertStopUnloads(ui, loaded);
            }
        });
    }

    /**
     * Each item that may change the setup tells the window once it has acted, which shows the setup again: the five of
     * the Manage list, and the two offered before anything is set up.  Export..., which changes nothing, does not.
     *
     * MUTATION: in `AutonomyMenu`, make one of these seven items by `UiStyle.item` instead of `acted`, or have `acted`
     * leave out `autonomyMenuActed`, and this fails.
     */
    @Test
    public void testAnItemThatMayChangeTheSetupTellsTheWindow() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            AtomicInteger told = new AtomicInteger();
            AutonomyMenu menu = new AutonomyMenu((AutonomyMenu.Main) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {AutonomyMenu.Main.class}, (proxy, method, given) ->
                {
                    if (method.getName().equals("autonomyMenuActed")) told.incrementAndGet();

                    return method.invoke(ui, given);
                }));
            List<String> silent = new ArrayList<>();

            try (Doors doors = new Doors())
            {
                for (String key : Arrays.asList("menuNewConfiguration", "menuSaveAsConfiguration", "menuRenameConfiguration",
                    "menuDeleteConfiguration", "btnImportConfiguration", "btnExportConfiguration"))
                {
                    if (!tells(menu, key, doors, told)) silent.add(key);
                }

                assertStopUnloads(ui, ui.getActiveDiagramConfiguration());

                ui.getAutonomySession().getStore().configurationFiles().deleteEverything();

                for (String key : Arrays.asList("menuInitialize", "btnImportConfiguration"))
                {
                    if (!tells(menu, key, doors, told)) silent.add("first " + key);
                }
            }

            assertEquals(silent, Arrays.asList("btnExportConfiguration"), "the items that do not tell the window");
        });
    }

    /** Clicks the item in the menu as it opens now, its question closed; whether the window was told, once. */
    private static boolean tells(AutonomyMenu menu, String key, Doors doors, AtomicInteger told) throws Exception
    {
        int before = told.get();

        Menus.open(menu);
        doors.click(Menus.item(menu, t("autosetup.ui." + key)));

        return told.get() == before + 1;
    }

    /** Stop Using Autonomy unloads the configuration, and Save As... is grayed from then on, saying why. */
    private static void assertStopUnloads(TrainControlUI ui, String loaded) throws Exception
    {
        Components.press(manageItem(ui, "autosetup.ui.menuUnloadAutonomy"));

        assertTrue(Components.waitFor(() -> ui.getActiveDiagramConfiguration() == null, 30000),
            "Stop Using Autonomy did not unload " + loaded);

        // The menu's actions are built again, without a configuration
        assertTrue(Components.waitFor(() -> ui.getAutonomyViewerPanel() != null, 30000),
            "the Autonomy menu has no Manage list after Stop Using Autonomy");

        JMenuItem saveAs = manageItem(ui, "autosetup.ui.menuSaveAsConfiguration");

        assertFalse(saveAs.isEnabled(), "Save As... is enabled with no configuration loaded");

        assertTrue(String.valueOf(saveAs.getToolTipText()).contains(t("autosetup.ui.tooltipNeedsLoaded")),
            "Save As... does not say a configuration must be loaded first");
    }

    /**
     * The Configuration submenu lists only the configurations, one choice each, and choosing each loads it.
     *
     * MUTATION: leave Import... in the submenu, or load another configuration than the one chosen, and this fails.
     */
    @Test
    public void testEachConfigurationInTheSubmenuLoadsIt() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            String loaded = ui.getActiveDiagramConfiguration();

            List<String> names = aSpare(session, loaded);

            assertEquals(shape(theConfigurationSubmenu(ui).getMenuComponents()), names,
                "the Configuration submenu holds more than the configurations (D50)");

            try (Doors doors = new Doors())
            {
                for (final String name : new String[] {SPARE, loaded})
                {
                    JMenuItem choice = Menus.direct(theConfigurationSubmenu(ui), name);

                    assertTrue(choice instanceof JRadioButtonMenuItem, "the Configuration submenu has no " + name);

                    Components.press(choice);

                    assertTrue(Components.waitFor(() -> name.equals(ui.getActiveDiagramConfiguration()), 30000),
                        "choosing " + name + " in the Configuration submenu did not load it: "
                            + ui.getActiveDiagramConfiguration() + ", " + doors.seen);
                }
            }
        });
    }

    /**
     * Census: the Autonomy menu offers what it offered before, changed only as the answers say: the guide is in Help only,
     * and Import... and Export... are in Manage Configurations, once each.  Besides those,
     * the configurations, the pages to edit and the pages to tick, each once.
     *
     * MUTATION: offer Import... in both submenus, or drop Stop Using Autonomy, and this fails.
     */
    @Test
    public void testTheAutonomyMenuOffersWhatItDid() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            // BEFORE the change, with the debug export a debug window shows
            List<String> before = new ArrayList<>(Arrays.asList("autosetup.ui.btnImportConfiguration",
                "autosetup.ui.btnExportConfiguration", "autosetup.ui.menuNewConfiguration",
                "autosetup.ui.menuSaveAsConfiguration", "autosetup.ui.menuRenameConfiguration", "autosetup.ui.menuDeleteConfiguration",
                "autosetup.ui.menuUnloadAutonomy", "autosetup.ui.menuDeleteSetup", "autosetup.ui.menuGlobalSettings",
                "autosetup.ui.menuExportRawGraph"));

            List<String> expected = new ArrayList<>();

            for (String key : before) expected.add(t(key));

            AutonomySession session = ui.getAutonomySession();

            expected.addAll(session.getStore().getConfigurationNames());

            for (LayoutDiagram page : session.getPages())
            {
                if (!session.getStore().getExcludedPages().contains(page.getName())) expected.add(page.getName());

                expected.add(page.getName());
            }

            assertOffers(MainWindow.openMenu(ui, AUTONOMY).getMenuComponents(), expected, "the Autonomy menu");
        });
    }

    // ---------------------------------------------------------------- Routes

    /**
     * Routes reads New Route... / Find Route... / divider / Export Routes... / Import Routes....  New Route...
     * opens the route editor for a new route, as the Add Route button does; Find Route... asks for a name; Export and
     * Import are the items they were, with their handlers.  Census: what it offered before, plus New Route....
     *
     * MUTATION: wire New Route... to anything but the Add Route button's handler, or drop it, and this fails.
     */
    @Test
    public void testTheRoutesMenuReadsAndActsAsAnswered() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            JMenu routes = MainWindow.menu(ui, "ui.main.toolbar.routes");

            assertEquals(shape(routes.getMenuComponents()), Arrays.asList(t("route.ui.menuNewRoute"),
                t("route.ui.menuFindRoute"), DIVIDER, t("ui.main.toolbar.export"), t("ui.main.toolbar.tooltip.import")),
                "the Routes menu does not read as answered (D51)");

            // CENSUS: before (inventory), then New Route... added
            List<String> expected = new ArrayList<>(Arrays.asList(t("route.ui.menuFindRoute"),
                t("ui.main.toolbar.export"), t("ui.main.toolbar.tooltip.import")));

            expected.add(0, t("route.ui.menuNewRoute"));

            assertOffers(routes.getMenuComponents(), expected, "the Routes menu");

            // EXPORT AND IMPORT ARE THE GENERATED ITEMS, whose handlers nothing here touched
            assertSame(Menus.find(routes, t("ui.main.toolbar.export")), MainWindow.part(ui, "exportRoutesMenuItem"),
                "Export Routes... is not the item that exports the routes");

            assertSame(Menus.find(routes, t("ui.main.toolbar.tooltip.import")), MainWindow.part(ui, "importRoutesMenuItem"),
                "Import Routes... is not the item that imports them");

            try (Doors doors = new Doors())
            {
                assertEquals(doors.click(Menus.find(routes, t("route.ui.menuFindRoute"))),
                    t("route.ui.menuFindRoute") + " | " + t("route.ui.promptFindRoute") + " | null",
                    "Find Route... does not ask for a name");

                // NEW ROUTE..., AS THE ADD ROUTE BUTTON
                assertTrue(opensANewRoute(Menus.find(routes, t("route.ui.menuNewRoute"))),
                    "New Route... did not open the route editor on a new route: " + doors.seen);

                AbstractButton add = Components.withText(ui, t("ui.main.addRoute"));

                assertNotNull(add, "precondition: the Routes tab has no Add Route button");

                assertTrue(opensANewRoute(add), "precondition: Add Route did not open the route editor on a new route");
            }
        });
    }

    // ---------------------------------------------------------------- an editor open

    /**
     * With an editor open, Layouts and Autonomy both start with Go to the Opened Editor and a divider; it brings the
     * editor back; every item the editor grays says "Close the editor to use this."; New
     * Route... opens the route editor as Add Route does.  Closed, Layouts hides the two and gives each item its own tooltip back.
     *
     * MUTATION: drop the divider, leave a grayed item without the reason, keep the reason after the editor closes, or
     * leave the Autonomy menu's items live (`part.setEnabled(false)` in `AutonomyMenu.guardWhileEditing`), and this
     * fails.
     */
    @Test
    public void testWithAnEditorOpenBothMenusLeadBackToIt() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            JMenu layouts = MainWindow.openMenu(ui, "ui.main.toolbar.layouts");

            Map<JMenuItem, String> tipsAtRest = new IdentityHashMap<>();

            for (Component part : layouts.getMenuComponents())
            {
                if (part instanceof JMenuItem) tipsAtRest.put((JMenuItem) part, ((JMenuItem) part).getToolTipText());
            }

            openTheEditor(ui);

            final LayoutEditor editor = EditorWindow.editorOn(PAGE);

            assertLeadsBackTo(editor, layouts, false);
            assertLeadsBackTo(editor, MainWindow.menu(ui, AUTONOMY), true);

            assertNull(Menus.find(MainWindow.openMenu(ui, AUTONOMY), t("ui.menu.autonomyGuide")), "the Autonomy menu offers"
                + " the guide, which is in Help only (OB-468)");

            // Adam: "Allow the route editor while the autonomy editor is open"
            assertTrue(opensANewRoute(Menus.find(MainWindow.menu(ui, "ui.main.toolbar.routes"), t("route.ui.menuNewRoute"))),
                "with an editor open, New Route... did not open the route editor");

            // CLOSED: the two hidden, and every tooltip back
            Components.run(editor::dispose);

            assertTrue(Components.waitFor(() -> !ui.editorWindows().isLayoutEditorOpen(), 10000), "precondition: the editor would not"
                + " close");

            Menus.open(layouts);

            assertFalse(shape(shown(layouts)).contains(t("autosetup.ui.menuGoToOpenEditor")), "Go to the Opened Editor stays"
                + " after the editor closed");

            assertFalse(layouts.getMenuComponent(0).isVisible() || layouts.getMenuComponent(1).isVisible(),
                "Go to the Opened Editor or its divider stays after the editor closed");

            for (Map.Entry<JMenuItem, String> was : tipsAtRest.entrySet())
            {
                assertEquals(was.getKey().getToolTipText(), was.getValue(), was.getKey().getText() + " did not get its"
                    + " own tooltip back once the editor closed");
            }
        });
    }

    /**
     * With this editor open, the menu starts with Go to the Opened Editor and a divider, says why each item is gray, and
     * brings the editor back; where nothing below the divider may be used, each item is gray.
     */
    private static void assertLeadsBackTo(LayoutEditor editor, JMenu menu, boolean nothingBelowIsLive)
    {
        Menus.open(menu);

        String name = menu.getText();
        Component[] shown = shown(menu);

        assertTrue(shown[0] instanceof JMenuItem && t("autosetup.ui.menuGoToOpenEditor")
            .equals(((JMenuItem) shown[0]).getText()) && shown[0].isEnabled(), name + " does not start"
            + " with Go to the Opened Editor: " + shape(menu.getMenuComponents()));

        assertTrue(shown[1] instanceof JSeparator, name + " has no divider under Go to the Opened Editor");

        int grayed = 0;

        for (Component part : Arrays.asList(shown).subList(1, shown.length))
        {
            if (!(part instanceof JMenuItem)) continue;

            JMenuItem item = (JMenuItem) part;

            if (nothingBelowIsLive)
            {
                assertFalse(item.isEnabled(), name + "'s " + item.getText() + " is live with an editor open");
            }

            // A bold one is a heading
            if (item.isEnabled() || item.getFont().isBold()) continue;

            grayed++;

            assertTrue(String.valueOf(item.getToolTipText()).contains(t("autosetup.ui.tooltipCloseTheEditor")), name
                + "'s grayed " + item.getText() + " does not say why: " + item.getToolTipText());
        }

        assertTrue(grayed > 0, name + " grays nothing with an editor open: " + shape(menu.getMenuComponents()));

        Components.run(() -> editor.setVisible(false));

        Components.press((JMenuItem) shown[0]);

        assertTrue(Components.waitFor(editor::isVisible, 10000), name + "'s Go to the Opened Editor did not"
            + " bring the editor back");
    }

    /**
     * With an editor open, every door of the Manage list that changes the configurations refuses with "Close the editor
     * first", before any question, and nothing changes: no configuration renamed or deleted, the running one still
     * loaded.  The items are a menu's that was open since before the editor, which are not grayed.
     *
     * MUTATION: drop `ui.refuseWhileEditorOpen()` from `AutonomyConfigurationsPanel.rename` or `delete`, and this fails.
     */
    @Test
    public void testManageRefusesWhileAnEditorIsOpen() throws Exception
    {
        onItsOwnWindow(ui ->
        {
            AutonomySession session = ui.getAutonomySession();

            String loaded = ui.getActiveDiagramConfiguration();

            List<String> names = aSpare(session, loaded);

            List<JMenuItem> items = new ArrayList<>();

            for (String key : new String[] {"autosetup.ui.menuNewConfiguration", "autosetup.ui.menuSaveAsConfiguration",
                "autosetup.ui.menuRenameConfiguration", "autosetup.ui.menuDeleteConfiguration",
                "autosetup.ui.btnImportConfiguration", "autosetup.ui.btnExportConfiguration",
                "autosetup.ui.menuUnloadAutonomy", "autosetup.ui.menuDeleteSetup"}) items.add(manageItem(ui, key));

            openTheEditor(ui);

            try (Doors doors = new Doors())
            {
                for (JMenuItem item : items)
                {
                    assertEquals(doors.click(item), t("autosetup.ui.menuEditorOpen"), "with an editor open, "
                        + item.getText() + " did not refuse before asking anything: " + doors.seen);
                }
            }

            assertEquals(new ArrayList<>(session.getStore().getConfigurationNames()), names,
                "a door changed the configurations with an editor open");

            assertEquals(ui.getActiveDiagramConfiguration(), loaded,
                "a door unloaded or changed the running configuration with an editor open");
        });
    }

    // ---------------------------------------------------------------- the doors

    /**
     * Watches for the program's dialogs and closes each unanswered, keeping what it was: a file chooser's kind, or a
     * question's title, words and starting text.
     */
    private static final class Doors implements AutoCloseable
    {
        final List<String> seen = Collections.synchronizedList(new ArrayList<>());

        /** Where a Save window saves; null cancels every file window. */
        volatile File saveInto;

        private final AtomicBoolean going = new AtomicBoolean(true);

        Doors()
        {
            final Set<Object> handled = Collections.newSetFromMap(new IdentityHashMap<>());

            Thread watching = new Thread(() -> DialogWatch.until(going::get, 50, dialog ->
            {
                final JFileChooser chooser = Components.inside(dialog.getContentPane(), JFileChooser.class);

                if (chooser != null)
                {
                    if (!handled.add(chooser)) return;

                    final boolean saving = chooser.getDialogType() == JFileChooser.SAVE_DIALOG;
                    final File into = saveInto;

                    seen.add(saving ? "save a file" : "open a file");

                    SwingUtilities.invokeLater(() ->
                    {
                        if (!saving || into == null)
                        {
                            chooser.cancelSelection();
                            return;
                        }

                        chooser.setSelectedFile(into);
                        chooser.approveSelection();
                    });

                    return;
                }

                final JOptionPane pane = Components.inside(dialog.getContentPane(), JOptionPane.class);

                if (pane == null || !handled.add(pane)) return;

                seen.add(pane.getWantsInput()
                    ? dialog.getTitle() + " | " + pane.getMessage() + " | " + pane.getInitialSelectionValue()
                    : pane.getOptions() != null ? dialog.getTitle() + " | " + pane.getMessage()
                    : String.valueOf(pane.getMessage()));

                SwingUtilities.invokeLater(() -> pane.setValue(Integer.valueOf(JOptionPane.CLOSED_OPTION)));
            }), "menu wiring doors");

            watching.setDaemon(true);
            watching.start();
        }

        /** Clicks the item and returns the first dialog it shows. */
        String click(final JMenuItem item) throws Exception
        {
            assertNotNull(item, "precondition: no such item");

            assertTrue(item.isEnabled(), "precondition: " + item.getText() + " is grayed");

            final int before = seen.size();

            Components.press(item);

            assertTrue(Components.waitFor(() -> seen.size() > before, 20000), item.getText() + " showed nothing");

            Components.drain(6);

            return seen.get(before);
        }

        @Override
        public void close()
        {
            going.set(false);
        }
    }

    // ---------------------------------------------------------------- the menus

    /** A second configuration, saved; the names then. */
    private static List<String> aSpare(AutonomySession session, String from) throws Exception
    {
        session.getStore().configurationFiles().createConfiguration(SPARE, from);
        session.getStore().save();

        return new ArrayList<>(session.getStore().getConfigurationNames());
    }

    private static void load(TrainControlUI ui, String configuration)
    {
        Components.run(() -> ui.getAutonomyViewerPanel().load(configuration, false));
    }

    private static void openTheEditor(TrainControlUI ui)
    {
        Components.run(() -> ui.openLayoutEditor(PAGE, false, null));

        assertTrue(Components.waitFor(() -> EditorWindow.editorOn(PAGE) != null, 20000),
            "precondition: the editor did not open on " + PAGE);
    }

    private static String t(String key)
    {
        return I18n.t(key);
    }

    /** The texts of these parts in order, a divider as `---`. */
    private static List<String> shape(Component[] parts)
    {
        List<String> out = new ArrayList<>();

        for (Component part : parts)
        {
            if (part instanceof JSeparator) out.add(DIVIDER);
            else if (part instanceof JMenuItem) out.add(((JMenuItem) part).getText());
        }

        return out;
    }

    /** Every item that acts, in every submenu: what the menu offers. */
    private static void leavesOf(Component[] parts, List<String> into)
    {
        for (Component part : parts)
        {
            if (part instanceof JMenu) leavesOf(((JMenu) part).getMenuComponents(), into);
            else if (part instanceof JMenuItem) into.add(((JMenuItem) part).getText());
        }
    }

    /** Census: the items that act, in every submenu, are the expected ones, none lost, added or doubled. */
    private static void assertOffers(Component[] parts, List<String> expected, String what)
    {
        List<String> leaves = new ArrayList<>();

        leavesOf(parts, leaves);

        List<String> wanted = new ArrayList<>(expected);

        Collections.sort(wanted);
        Collections.sort(leaves);

        assertEquals(leaves, wanted, what + " offers something lost, added or doubled");
    }

    /** The parts of a menu that show. */
    private static Component[] shown(JMenu menu)
    {
        return Arrays.stream(menu.getMenuComponents()).filter(Component::isVisible).toArray(Component[]::new);
    }

    private static JMenu submenuCalled(JMenu menu, String text)
    {
        JMenuItem found = Menus.direct(menu, text);

        if (found instanceof JMenu) return (JMenu) found;

        throw new AssertionError("the " + menu.getText() + " menu has no " + text + ": " + shape(menu.getMenuComponents()));
    }

    private static JMenu theManageSubmenu(TrainControlUI ui)
    {
        return submenuCalled(MainWindow.openMenu(ui, AUTONOMY), t("autosetup.ui.btnManage"));
    }

    private static JMenu theConfigurationSubmenu(TrainControlUI ui)
    {
        return submenuCalled(MainWindow.openMenu(ui, AUTONOMY), I18n.f("autosetup.ui.menuConfigurations",
            ui.getActiveDiagramConfiguration()));
    }

    /** The item of this text on the Autonomy menu's Manage list. */
    private static JMenuItem manageItem(TrainControlUI ui, String key)
    {
        JMenu list = theManageSubmenu(ui);
        JMenuItem found = Menus.direct(list, t(key));

        if (found == null) throw new AssertionError("the Manage list has no " + t(key) + ": "
            + Menus.texts(list));

        return found;
    }

    /** Whether pressing the item opens the route editor on a new route; the editor is closed again. */
    private static boolean opensANewRoute(AbstractButton item)
    {
        Components.press(item);

        boolean opened = Components.waitFor(() ->
        {
            RouteEditorWindow editor = RouteEditing.editorShowing();

            return editor != null && t("route.ui.dialogAddNewRoute").equals(editor.getTitle());
        }, 20000);

        RouteEditing.closeEditors();

        return opened;
    }

    /**
     * Export Routes opens its Save window: a save writes the routes' JSON to the file, a cancel ends the export with no
     * panel, and neither copies anything to the clipboard.  The program's copies go to a clipboard of the test's own
     * (the desktop's is shared with every program, which may hold it open for as long as it likes), and the export's
     * code names no clipboard, so a copy that goes around that one shows too.
     *
     * MUTATION: in `TrainControlUI.showExport`, copy the export with `AutonomyConfigurationsPanel.copyNoticeToClipboard`
     * (or to the system clipboard) once the panel closes, or in `JsonExportPanel.save`, write nothing, and this fails.
     */
    @Test
    public void testExportRoutesSavesTheJsonAndLeavesTheClipboardAlone() throws Exception
    {
        assertFalse(SourceOf.withoutComments(SourceOf.body("private void showExport(")).contains("Clipboard")
            || SourceOf.withoutComments(SourceOf.fileDeclaring("public class JsonExportPanel")).contains("Clipboard"),
            "the export's code uses a clipboard: Export Routes must not copy the routes' JSON");

        onItsOwnWindow(ui ->
        {
            final JMenuItem door = MainWindow.part(ui, "exportRoutesMenuItem");
            final String json = ui.getModel().exportRoutes();
            final File folder = Files.createTempDirectory("tc-export-routes").toFile();
            final File into = new File(folder, "routes.json");

            final Clipboard clipboard = OwnClipboard.take();

            try (Doors doors = new Doors())
            {
                doors.saveInto = into;
                Components.press(door);

                assertTrue(Components.waitFor(() -> json.equals(textOf(into)), 30000),
                    "the Save window did not write the routes' JSON: " + doors.seen);

                // The panel closes itself once the file is written; a copy would follow on the event thread
                assertTrue(Components.waitFor(() -> !aWindowShows(JsonExportPanel.class), 30000),
                    "the export panel stayed open");
                Components.drain(6);

                doors.saveInto = null;
                final int asked = doors.seen.size();
                Components.press(door);

                assertTrue(Components.waitFor(() -> doors.seen.size() > asked, 30000), "Export Routes opened no Save window");
                assertEquals(doors.seen.get(asked), "save a file", "Export Routes did not open its Save window");

                Components.drain(6);
                assertFalse(Components.waitFor(() -> doors.seen.size() > asked + 1 || aWindowShows(JsonExportPanel.class),
                    1000), "a panel followed Cancel: " + doors.seen);

                assertFalse(json.equals(OwnClipboard.text(clipboard)),
                    "Export Routes copied the routes' JSON to the clipboard");
            }
            finally
            {
                OwnClipboard.giveBack();
                into.delete();
                folder.delete();
            }
        });
    }

    /** The file's text, or null while it cannot be read. */
    private static String textOf(File file)
    {
        try
        {
            return DiskState.text(file);
        }
        catch (IOException notYet)
        {
            return null;
        }
    }

    /** Whether a showing window holds a component of this type. */
    private static boolean aWindowShows(final Class<?> type)
    {
        return Components.onTheEventThread(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window.isShowing() && Components.inside(window, type) != null) return true;
            }

            return false;
        });
    }
}
