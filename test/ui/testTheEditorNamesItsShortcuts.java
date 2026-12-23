package ui;

import org.traincontrol.util.Preference;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Components;
import support.Display;
import support.EditorWindow;
import support.Reflect;
import support.Teardown;

/**
 * The autonomy editor's keyboard shortcuts are named where their actions are offered (OB-214).  Asked of the real
 * menu, through `buildTileMenu` - the method the right-click calls - and of the item that carries each action rather
 * than of the menu as a whole, so a hint put on the wrong item fails.
 *
 * MUTATION: delete the `showShortcut` of `lengthItem` and the station menu's claim fails.
 *
 * @author Adam
 */
public class testTheEditorNamesItsShortcuts
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static LayoutEditor editor;
    private static LayoutDiagram page;

    private static final String PAGE = "1 - Main";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the autonomy editor and its menus need a display");

        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.TestStation.simulatedInDebug();

        SwingUtilities.invokeAndWait(() -> ui = new TrainControlUI());

        support.SandboxedWindow.wire(ui, model);

        session = ui.getAutonomySession();

        if (session == null || session.getStore().getActiveConfiguration() == null)
        {
            throw new AssertionError("no autonomy configuration, so there is no editor menu to open");
        }

        page = model.getLayout(PAGE);

        if (page == null) throw new AssertionError("no page " + PAGE);

        editor = anAutonomyEditor();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Teardown.close(sandbox, model, editor, ui);
    }

    /**
     * Nothing in the autonomy editor's window takes the keyboard from it (OB-200, OB-019): the shortcuts are the
     * window's own key handler.  Asked of every control a click would give the keyboard to, in the whole window, so one
     * added later is asked too.
     *
     * MUTATION: let the findings list or the directions box take the keyboard again, and this fails.
     */
    @Test
    public void testNothingInTheAutonomyEditorTakesTheKeyboard() throws Exception
    {
        final java.util.List<String> taking = new java.util.ArrayList<>();
        final java.util.List<java.awt.Component> asked = new java.util.ArrayList<>();
        final java.awt.Component[] list = new java.awt.Component[1];

        SwingUtilities.invokeAndWait(() ->
        {
            controlsTakingTheKeyboard(editor, taking, asked);

            list[0] = AutonomyEditorPanel.of(editor).getFindingsPanel().getViewport().getView();
        });

        assertTrue(asked.contains(list[0]), "precondition: the findings list is not among the controls asked, so this asks"
            + " nothing about the control Adam clicked");

        assertTrue(taking.isEmpty(), "a control of the autonomy editor takes the keyboard when it is clicked, and the"
            + " editor's shortcuts stop until something gives it back (OB-200): " + taking);
    }

    /**
     * Collects every visible control in a container that a click would give the keyboard to, by its class and its
     * words.  Visible, not showing, so the answer does not depend on the window being on a screen.
     */
    private static void controlsTakingTheKeyboard(java.awt.Container in, java.util.List<String> out,
        java.util.List<java.awt.Component> asked)
    {
        for (java.awt.Component c : in.getComponents())
        {
            if (!c.isVisible()) continue;

            boolean takesAClick = c instanceof javax.swing.JList || c instanceof javax.swing.JComboBox
                || c instanceof javax.swing.AbstractButton || c instanceof javax.swing.JSpinner
                || c instanceof javax.swing.JTable || c instanceof javax.swing.JTree || c instanceof javax.swing.JSlider
                || c instanceof javax.swing.text.JTextComponent;

            if (takesAClick) asked.add(c);

            // A control that never asks for the keyboard on a click (the notices' X, which Tab reaches) keeps the window's
            if (takesAClick && c.isFocusable()
                && !(c instanceof javax.swing.JComponent && !((javax.swing.JComponent) c).isRequestFocusEnabled()))
            {
                out.add(c.getClass().getSimpleName() + (c instanceof javax.swing.AbstractButton
                    ? " '" + ((javax.swing.AbstractButton) c).getText() + "'" : ""));
            }

            if (c instanceof java.awt.Container) controlsTakingTheKeyboard((java.awt.Container) c, out, asked);
        }
    }

    /**
     * A page switch in the autonomy editor never shows the track editor's title (MT-669): the title is the arriving
     * mode's from the start.
     *
     * MUTATION: set the track editor's title on the way into autonomy mode again, and this fails.
     */
    @Test
    public void testAPageSwitchShowsOnlyTheAutonomyEditorsTitle() throws Exception
    {
        String to = null;

        for (String name : model.getLayoutList())
        {
            if (!PAGE.equals(name) && session.getGraph() != null && session.getGraph().getPages().contains(name)) to = name;
        }

        if (to == null) throw new AssertionError("the frozen railway has no second page in autonomy");

        final String toPage = to;

        final LayoutEditor track = anAutonomyEditor();

        final List<String> titles = java.util.Collections.synchronizedList(new ArrayList<String>());

        try
        {
            settleTheEditor();

            assertEquals(track.getTitle(), autonomyTitle(PAGE), "precondition: the editor is not the autonomy editor on "
                + PAGE);

            track.addPropertyChangeListener("title", e -> titles.add(String.valueOf(e.getNewValue())));

            final java.lang.reflect.Method arrive =
                Reflect.method(LayoutEditor.class, "arriveAt", String.class, boolean.class);

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    arrive.invoke(track, toPage, true);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            settleTheEditor();

            assertEquals(track.getTitle(), autonomyTitle(toPage), "precondition: the switch did not arrive in the"
                + " autonomy editor on " + toPage);

            assertFalse(titles.contains(I18n.f("app.ui.windowLayoutEditorTitle", toPage)), "switching the autonomy"
                + " editor's page showed the track editor's title on the way (MT-669): " + titles);

            // And the track editor's title as it reads with the configuration loaded (FR-127)
            if (ui.getActiveDiagramConfiguration() != null)
            {
                assertFalse(titles.contains(I18n.f("app.ui.windowLayoutEditorTitleConfiguration", toPage,
                    ui.getActiveDiagramConfiguration())), "switching the autonomy editor's page showed the track editor's"
                    + " title, with the configuration, on the way (MT-669): " + titles);
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Both editors' titles name the configuration that is loaded, beside the page, and follow it (FR-127).  Run last
     * (priority 1) because unloading rebuilds the session the other claims share, which is taken afresh at the end.
     *
     * MUTATION: build the title from the page alone, leave a rename or an unload out of the places that set it again,
     * or name the autonomy editor's configuration by what is loaded and not what is chosen, and this fails.
     */
    @Test(priority = 1)
    public void testTheEditorTitlesNameTheLoadedConfiguration() throws Exception
    {
        final String first = theResumedConfiguration();

        assertNotNull(first, "precondition: the start-up resume loaded no configuration, so there is none to name");

        // The class's own editor closed too: Stop Using Autonomy refuses while any editor is open, and the unload
        // rebuilds the session it was built on.  Run last, nothing after this uses it.
        SwingUtilities.invokeAndWait(() -> editor.dispose());

        // [0] the track editor, [1] the autonomy editor
        final LayoutEditor[] open = new LayoutEditor[2];

        open[1] = anAutonomyEditor();
        open[0] = aTrackEditor();

        settleTheEditor();

        try
        {
            assertTrue(open[1].isAutonomyMode(), "precondition: the second editor is not the autonomy editor");

            // OPENED WITH IT LOADED: named from the start
            assertTitles(open, first, first, "of editors opened with " + first + " loaded");

            // UNLOADED, with the editors closed first as Stop Using Autonomy requires: the track editor's title is
            // today's, and the autonomy editor names what it edits
            unloadAutonomy(open, first);

            assertTitles(open, null, first, "after " + first + " was unloaded");

            // AN AUTONOMY EDITOR OPENED NOW, with it chosen and not loaded: it names what it edits from the start
            final LayoutEditor[] late = {anAutonomyEditor()};

            try
            {
                settleTheEditor();

                assertTrue(late[0].isAutonomyMode(), "precondition: the editor opened with nothing loaded is not the"
                    + " autonomy editor");

                assertTitles(new LayoutEditor[] {null, late[0]}, null, first, "of an autonomy editor opened with " + first
                    + " chosen and not loaded");
            }
            finally
            {
                SwingUtilities.invokeAndWait(() -> late[0].dispose());
            }

            // LOADED again: the title names it
            loadConfiguration(first);

            assertEquals(ui.getActiveDiagramConfiguration(), first, "precondition: " + first + " did not load");

            assertTitles(open, first, first, "after " + first + " was loaded");

            // SWITCHED to another configuration
            final String other = "FR-127 Yard";

            ui.getAutonomySession().getStore().configurationFiles().createConfiguration(other, first, true);
            ui.getAutonomySession().save();

            loadConfiguration(other);

            assertEquals(ui.getActiveDiagramConfiguration(), other, "precondition: " + other + " did not load");

            assertTitles(open, other, other, "after switching to " + other);

            // RENAMED while loaded, the way the Rename door does it
            final String renamed = "FR-127 Siding";

            ui.getAutonomySession().getStore().configurationFiles().renameConfiguration(other, renamed);
            ui.getAutonomySession().save();

            SwingUtilities.invokeAndWait(() -> ui.autonomySetupRenamed(other, renamed));

            settleTheEditor();

            assertTitles(open, renamed, renamed, "after " + other + " was renamed");

            // UNLOADED again, editors closed first: the track editor's title is today's, the autonomy editor's names
            // what it edits
            unloadAutonomy(open, renamed);

            assertTitles(open, null, renamed, "after autonomy was unloaded");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                open[0].dispose();
                open[1].dispose();
            });

            // As the window started: the configuration loaded, on the session the unload rebuilt
            if (ui.getActiveDiagramConfiguration() == null) loadConfiguration(first);

            session = ui.getAutonomySession();
        }
    }

    /**
     * The configuration the start-up resume loaded, waited for: the resume is posted behind the window's set-up.
     *
     * @return its name, or null if nothing loaded in fifteen seconds
     */
    private static String theResumedConfiguration() throws Exception
    {
        for (long end = System.currentTimeMillis() + 15000;
            ui.getActiveDiagramConfiguration() == null && System.currentTimeMillis() < end; )
        {
            SwingUtilities.invokeAndWait(() -> { });

            Thread.sleep(100);
        }

        return ui.getActiveDiagramConfiguration();
    }

    /**
     * Stops using autonomy, the way the Autonomy menu does, with the editors closed first as it requires, then opens
     * them again and lets the window settle.
     *
     * @param open the editors, replaced by the reopened ones
     * @param chosen the configuration the setup must still have chosen afterward
     */
    private static void unloadAutonomy(LayoutEditor[] open, String chosen) throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            open[0].dispose();
            open[1].dispose();
        });

        final boolean[] unloaded = new boolean[1];

        SwingUtilities.invokeAndWait(() -> unloaded[0] = ui.autonomyLifecycle().unloadAutonomy());

        settleTheEditor();

        assertTrue(unloaded[0], "precondition: Stop Using Autonomy was declined");

        assertNull(ui.getActiveDiagramConfiguration(), "precondition: a configuration is still loaded");

        assertEquals(ui.getAutonomySession().getStore().getActiveConfiguration(), chosen, "precondition: unloading"
            + " left a different configuration chosen than " + chosen);

        open[1] = anAutonomyEditor();
        open[0] = aTrackEditor();

        settleTheEditor();
    }

    /**
     * Loads a configuration the way the Autonomy menu does and lets the window settle.
     *
     * @param name the configuration
     */
    private static void loadConfiguration(final String name) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(name, false));

        settleTheEditor();
    }

    /**
     * What each editor's title says about the configuration (FR-127).
     *
     * @param editors the track editor and the autonomy editor, either of them null to leave it out
     * @param loaded the configuration loaded, which the track editor names, or null for none
     * @param chosen the configuration the setup has chosen, which the autonomy editor names, or null for none
     * @param when what has just happened, for the message
     */
    private static void assertTitles(LayoutEditor[] editors, String loaded, String chosen, String when)
    {
        String[] shown = {loaded, chosen};
        String[] plain = {I18n.f("app.ui.windowLayoutEditorTitle", PAGE), I18n.f("autosetup.ui.windowTitle", PAGE)};
        String[] kind = {"track", "autonomy"};

        for (int i = 0; i < 2; i++)
        {
            if (editors[i] == null) continue;

            String title = editors[i].getTitle();

            String expected = plain[i];

            if (shown[i] != null)
            {
                expected = i == 0 ? I18n.f("app.ui.windowLayoutEditorTitleConfiguration", PAGE, shown[i])
                    : I18n.f("autosetup.ui.windowTitleConfiguration", PAGE, shown[i]);

                // The page taken out first: a configuration called "Main" is in every title of the page "1 - Main"
                assertTrue(title.contains(PAGE) && title.replace(PAGE, "").contains(shown[i]), "the " + kind[i]
                    + " editor's title '" + title + "' does not name both the page " + PAGE + " and the configuration "
                    + shown[i] + " " + when + " (FR-127)");
            }

            assertEquals(title, expected, "the " + kind[i] + " editor's title " + when);
        }
    }

    /**
     * The autonomy editor's title for a page: the configuration it edits, the setup's chosen one, beside the page name
     * (FR-127).
     *
     * @param page the page
     * @return the title
     */
    private static String autonomyTitle(String page)
    {
        String chosen = ui.getAutonomySession().getStore().getActiveConfiguration();

        return chosen == null ? I18n.f("autosetup.ui.windowTitle", page)
            : I18n.f("autosetup.ui.windowTitleConfiguration", page, chosen);
    }

    /**
     * Select by Dragging a Box has a key, named on its item in the track diagram editor's right-click menu (FR-107),
     * and the key does what the item does: one box, then back to normal.
     *
     * MUTATION: take the key out of the editor's key handler, or its name off the item, and this fails.
     */
    @Test
    public void testSelectByDraggingABoxHasAKey() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            Thread.sleep(500);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            // A SQUARE WITH TRACK ON IT, to open the menu on
            java.lang.reflect.Field gridField = Reflect.field(LayoutEditor.class, "grid");

            final org.traincontrol.gui.layout.LayoutGrid grid = (org.traincontrol.gui.layout.LayoutGrid) gridField.get(track);

            org.traincontrol.gui.layout.LayoutLabel label = null;

            org.traincontrol.base.LayoutDiagramComponent component = null;

            for (int x = page.getMinx(); x <= page.getMaxx() && label == null; x++)
            {
                for (int y = page.getMiny(); y <= page.getMaxy() && label == null; y++)
                {
                    if (page.getComponent(x, y) != null && grid.getValueAt(x, y) != null)
                    {
                        label = grid.getValueAt(x, y);
                        component = page.getComponent(x, y);
                    }
                }
            }

            assertNotNull(label, "precondition: no square with track on " + PAGE);

            final org.traincontrol.gui.layout.LayoutLabel on = label;

            final org.traincontrol.base.LayoutDiagramComponent what = component;

            List<javax.swing.JMenuItem> items = new java.util.ArrayList<>();

            collect(theTrackMenu(track, on, what).getSubElements(), items);

            javax.swing.JMenuItem oneBox = byText(items, I18n.t("layout.ui.menuSelectByDragging"));

            assertNotNull(oneBox, "precondition: the track editor's menu has no Select by Dragging a Box");

            assertEquals(oneBox.getAccelerator(), LayoutEditor.SELECT_BY_DRAGGING_KEY,
                "Select by Dragging a Box does not show its key");

            // WITH THE POINTER ON A SQUARE, as it is when the key is pressed: hovering gives a square its own pointer
            hoverOver(track, on);

            // AND THE KEY DOES IT
            final java.lang.reflect.Method pressed =
                Reflect.method(LayoutEditor.class, "formKeyPressed", java.awt.event.KeyEvent.class);

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    pressed.invoke(track, new java.awt.event.KeyEvent(track, java.awt.event.KeyEvent.KEY_PRESSED,
                        System.currentTimeMillis(), java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_M,
                        'm'));
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            java.lang.reflect.Field once = Reflect.field(LayoutEditor.class, "selectOnce");

            assertTrue(once.getBoolean(track), "Control+M did not start Select by Dragging a Box");

            // And it shows, as the pointer (MT-661): a crosshair over the
            // diagram while picking - the square already under the pointer included
            assertEquals(grid.getContainer().getCursor().getType(), java.awt.Cursor.CROSSHAIR_CURSOR, "the pointer over the"
                + " diagram is not a crosshair while picking");

            assertEquals(on.getCursor().getType(), java.awt.Cursor.CROSSHAIR_CURSOR, "the square under the pointer when the"
                + " key was pressed keeps its own pointer, not the crosshair, until the pointer moves off it");

            // AND GOES WHEN PICKING STOPS
            SwingUtilities.invokeAndWait(() -> track.setSelectMode(false));

            assertTrue(grid.getContainer().getCursor().getType() != java.awt.Cursor.CROSSHAIR_CURSOR
                && on.getCursor().getType() != java.awt.Cursor.CROSSHAIR_CURSOR, "the pointer is still a crosshair after"
                + " picking stopped");

            // AND OUTLIVES A REDRAW OF THE DIAGRAM: an edit, Undo, the grid's key and a switch of mode each
            // build a new diagram panel, and picking goes on through them - so the new panel shows it too
            SwingUtilities.invokeAndWait(() -> track.setSelectMode(true));

            final java.lang.reflect.Method redraw = Reflect.method(LayoutEditor.class, "drawGrid");

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    redraw.invoke(track);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            final org.traincontrol.gui.layout.LayoutGrid redrawn = (org.traincontrol.gui.layout.LayoutGrid) gridField.get(track);

            assertTrue(redrawn != grid && track.isSelectMode(), "precondition: the redraw built no new diagram, or"
                + " picking ended with it");

            assertEquals(redrawn.getContainer().getCursor().getType(), java.awt.Cursor.CROSSHAIR_CURSOR, "after a redraw of"
                + " the diagram the pointer is an arrow while a drag still picks (RSA30-C5)");

            SwingUtilities.invokeAndWait(() -> track.setSelectMode(false));

            assertTrue(redrawn.getContainer().getCursor().getType() != java.awt.Cursor.CROSSHAIR_CURSOR, "the pointer is"
                + " still a crosshair after picking stopped, on a redrawn diagram");

            // BUT NOT IN AUTONOMY SETUP, where no drag picks: picking carried there shows the arrow, and the
            // crosshair again on the way back, where it is still on
            SwingUtilities.invokeAndWait(() -> track.setSelectMode(true));

            SwingUtilities.invokeAndWait(() -> track.setAutonomyMode(session));

            for (int i = 0; i < 20; i++) SwingUtilities.invokeAndWait(() -> { });

            Thread.sleep(300);

            for (int i = 0; i < 20; i++) SwingUtilities.invokeAndWait(() -> { });

            final org.traincontrol.gui.layout.LayoutGrid inAutonomy = (org.traincontrol.gui.layout.LayoutGrid) gridField.get(track);

            assertTrue(track.isAutonomyMode() && track.isSelectMode(), "precondition: not in Autonomy Setup with"
                + " picking carried in");

            assertTrue(inAutonomy.getContainer().getCursor().getType() != java.awt.Cursor.CROSSHAIR_CURSOR, "in Autonomy"
                + " Setup, where no drag picks, the pointer is the crosshair (RSA31-C4)");

            SwingUtilities.invokeAndWait(() -> track.setAutonomyMode(null));

            for (int i = 0; i < 20; i++) SwingUtilities.invokeAndWait(() -> { });

            Thread.sleep(300);

            for (int i = 0; i < 20; i++) SwingUtilities.invokeAndWait(() -> { });

            final org.traincontrol.gui.layout.LayoutGrid back = (org.traincontrol.gui.layout.LayoutGrid) gridField.get(track);

            assertTrue(!track.isAutonomyMode() && track.isSelectMode(), "precondition: not back in the track editor"
                + " with picking still on");

            assertEquals(back.getContainer().getCursor().getType(), java.awt.Cursor.CROSSHAIR_CURSOR, "back in the track"
                + " editor with picking still on, the pointer is not the crosshair");

            SwingUtilities.invokeAndWait(() -> track.setSelectMode(false));
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /** The track editor's right-click menu on a square, as the right-click builds it. */
    private static javax.swing.JPopupMenu theTrackMenu(LayoutEditor track, org.traincontrol.gui.layout.LayoutLabel on,
        org.traincontrol.base.LayoutDiagramComponent what) throws Exception
    {
        final java.lang.reflect.Constructor<?> make = Class.forName("org.traincontrol.gui.layouteditor.LayoutEditorContextMenu")
            .getConstructor(LayoutEditor.class, LayoutEditor.Main.class, org.traincontrol.gui.layout.LayoutLabel.class,
                org.traincontrol.base.LayoutDiagramComponent.class);

        make.setAccessible(true);

        return support.Components.onTheEventThread(() -> (javax.swing.JPopupMenu) make.newInstance(track, ui, on, what));
    }

    /** A square holding a tile that turns and has an address, so its menu offers every item; its place in `at`. */
    private static org.traincontrol.gui.layout.LayoutLabel aSwitchSquare(LayoutEditor track, int[] at) throws Exception
    {
        // The grid is drawn after the window opens
        assertTrue(support.Components.waitFor(() -> support.Components.onTheEventThread(() -> gridOf(track) != null),
            10000), "precondition: the track editor drew no grid");

        final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

        for (int x = page.getMinx(); x <= page.getMaxx(); x++)
        {
            for (int y = page.getMiny(); y <= page.getMaxy(); y++)
            {
                org.traincontrol.base.LayoutDiagramComponent tile = page.getComponent(x, y);

                if (tile != null && grid.getValueAt(x, y) != null && !tile.isText() && tile.isClickable()
                    && tile.getNumOrientations() > 1)
                {
                    at[0] = x;
                    at[1] = y;

                    return grid.getValueAt(x, y);
                }
            }
        }

        return null;
    }

    /** The keys the track editor's menu items show, by the item's text; Rotate in the Selection submenu has none. */
    private static final String[] TRACK_MENU_KEYS = ("ui.paste PASTE_KEY, ui.undo UNDO_KEY, ui.redo REDO_KEY, ui.cut CUT_KEY,"
        + " ui.copy COPY_KEY, ui.rotate ROTATE_KEY, layout.ui.editTextLabel TEXT_KEY, ui.delete DELETE_KEY,"
        + " layout.ui.menuSelectByDragging SELECT_BY_DRAGGING_KEY").split(", ");

    /**
     * Every item of the track editor's right-click menu that has a key in the editor shows it on its right, the very
     * stroke the editor's key handler acts on, with no tooltip that only names it and no binding of its own;
     * every such key is shown somewhere on the menu.
     *
     * MUTATION: a plain `setAccelerator` in `LayoutEditorContextMenu.keyed` (the items bind their keys), or
     * `LayoutEditor.REDO_KEY` on Undo, or no `showShortcut` on the Selection submenu's Rotate.
     */
    @Test
    public void testTheTrackMenuShowsTheKeysItsHandlerActsOn() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            int[] at = new int[2];

            org.traincontrol.gui.layout.LayoutLabel on = aSwitchSquare(track, at);

            assertNotNull(on, "precondition: no switch on " + PAGE);

            javax.swing.JPopupMenu menu = theTrackMenu(track, on, page.getComponent(at[0], at[1]));

            java.util.Set<javax.swing.KeyStroke> shown = new java.util.HashSet<>();

            for (java.awt.Component each : menu.getComponents())
            {
                List<javax.swing.JMenuItem> items = new ArrayList<>();

                if (each instanceof javax.swing.JMenu) collect(((javax.swing.JMenu) each).getSubElements(), items);
                else if (each instanceof javax.swing.JMenuItem) items.add((javax.swing.JMenuItem) each);

                for (javax.swing.JMenuItem item : items)
                {
                    for (String row : TRACK_MENU_KEYS)
                    {
                        String[] pair = row.split(" ");

                        if (!item.getText().equals(I18n.t(pair[0]))) continue;

                        assertEquals(item.getAccelerator(), LayoutEditor.class.getField(pair[1]).get(null),
                            "\"" + item.getText() + "\" shows the wrong key");
                    }

                    javax.swing.KeyStroke key = item.getAccelerator();

                    if (key == null) continue;

                    shown.add(key);

                    String tip = item.getToolTipText();

                    assertFalse(tip != null && tip.matches("(Control\\+\\w+|Delete)"), "\"" + item.getText()
                        + "\" still has a tooltip that only names its key: " + tip);

                    Object bound = item.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);

                    assertNull(bound == null ? null : item.getActionMap().get(bound), "\"" + item.getText() + "\" binds "
                        + key);
                }
            }

            assertEquals(shown, new java.util.HashSet<>(java.util.Arrays.asList(LayoutEditor.PASTE_KEY,
                LayoutEditor.UNDO_KEY, LayoutEditor.REDO_KEY, LayoutEditor.CUT_KEY, LayoutEditor.COPY_KEY,
                LayoutEditor.ROTATE_KEY, LayoutEditor.ADDRESS_KEY, LayoutEditor.TEXT_KEY, LayoutEditor.DELETE_KEY,
                LayoutEditor.GROW_KEY, LayoutEditor.SELECT_BY_DRAGGING_KEY)), "the menu does not show every key it has");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * After the track editor's menu has been open and closed, the key its Rotate item shows turns the square under the
     * pointer exactly as the item does: once.
     *
     * MUTATION: in the editor's key handler, `rotate` twice for `ROTATE_KEY`; or test Control+E there.
     */
    @Test
    public void testTheRotateKeyTheMenuShowsTurnsOnce() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            int[] at = new int[2];

            org.traincontrol.gui.layout.LayoutLabel on = aSwitchSquare(track, at);

            assertNotNull(on, "precondition: no switch on " + PAGE);

            int before = track.getMarklinLayout().getComponent(at[0], at[1]).getOrientation();

            List<javax.swing.JMenuItem> items = new ArrayList<>();

            javax.swing.JPopupMenu menu = theTrackMenu(track, on, page.getComponent(at[0], at[1]));

            for (java.awt.Component each : menu.getComponents())
            {
                if (each instanceof javax.swing.JMenuItem && !(each instanceof javax.swing.JMenu))
                {
                    items.add((javax.swing.JMenuItem) each);
                }
            }

            javax.swing.JMenuItem rotate = byText(items, I18n.t("ui.rotate"));

            assertNotNull(rotate, "precondition: the switch's menu has no Rotate");

            // The item's own turn, then back
            support.Components.onTheEventThread(() ->
            {
                rotate.doClick(0);

                return null;
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            int byTheItem = track.getMarklinLayout().getComponent(at[0], at[1]).getOrientation();

            assertTrue(byTheItem != before, "precondition: Rotate did not turn the switch");

            turnBack(track, at, before);

            assertEquals(track.getMarklinLayout().getComponent(at[0], at[1]).getOrientation(), before,
                "precondition: the switch did not turn back");

            // The menu shown and closed, as a right-click and a click elsewhere leave it
            support.Components.onTheEventThread(() ->
            {
                menu.show(gridOf(track).getValueAt(at[0], at[1]), 1, 1);
                menu.setVisible(false);

                return null;
            });

            hoverOver(track, gridOf(track).getValueAt(at[0], at[1]));

            javax.swing.KeyStroke key = rotate.getAccelerator();

            final java.lang.reflect.Method pressed =
                Reflect.method(LayoutEditor.class, "formKeyPressed", java.awt.event.KeyEvent.class);

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    pressed.invoke(track, new java.awt.event.KeyEvent(track, java.awt.event.KeyEvent.KEY_PRESSED,
                        System.currentTimeMillis(), key.getModifiers(), key.getKeyCode(),
                        java.awt.event.KeyEvent.CHAR_UNDEFINED));
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertEquals(track.getMarklinLayout().getComponent(at[0], at[1]).getOrientation(), byTheItem,
                key + " did not turn the switch once, as Rotate does");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Escape that drops a tile picked up to move takes its red outline with it, or it says a tile is picked up when it
     * is not.  A track tile picked, a hover, then Escape through the editor's own keys.
     *
     * MUTATION: let Escape put back only the palette again.
     */
    @Test
    public void testEscapeTakesThePickedUpOutlineWithIt() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            Thread.sleep(500);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

            java.lang.reflect.Field what = Reflect.field(org.traincontrol.gui.layout.LayoutLabel.class, "component");

            // A TRACK TILE, and another square to hover over
            org.traincontrol.gui.layout.LayoutLabel tile = null, other = null;

            for (java.awt.Component c : grid.getContainer().getComponents())
            {
                if (!(c instanceof org.traincontrol.gui.layout.LayoutLabel) || ((org.traincontrol.gui.layout.LayoutLabel) c).isSpacer()) continue;

                Object component = what.get(c);

                if (tile == null && component != null && !((org.traincontrol.base.LayoutDiagramComponent) component).isText())
                {
                    tile = (org.traincontrol.gui.layout.LayoutLabel) c;
                }
                else if (tile != null && other == null && component == null)
                {
                    other = (org.traincontrol.gui.layout.LayoutLabel) c;
                }
            }

            assertTrue(tile != null && other != null, "precondition: no track tile and empty square on " + PAGE);

            final org.traincontrol.gui.layout.LayoutLabel picked = tile;

            final org.traincontrol.gui.layout.LayoutLabel hovered = other;

            // PICKED UP, and the outline drawn by the next hover
            SwingUtilities.invokeAndWait(() -> track.receiveClickEvent(new java.awt.event.MouseEvent(picked,
                java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), picked));

            hoverOver(track, hovered);

            assertTrue(track.hasToolFlag() && wearsTheOutline(picked), "precondition: the tile was not picked up, or its"
                + " outline not drawn");

            escape(track);

            assertTrue(!track.hasToolFlag() && track.isDisplayable(), "precondition: Escape did not let go of the tile,"
                + " or closed the editor");

            for (java.awt.Component c : grid.getContainer().getComponents())
            {
                assertFalse(c instanceof javax.swing.JLabel && wearsTheOutline((javax.swing.JLabel) c), "after Escape let go"
                    + " of it, a square still wears the picked-up tile's red outline (RSA32-C1)");
            }

            // BUT THE SQUARE UNDER THE POINTER KEEPS ITS BLUE ONE: it says which square the pointer is over
            assertTrue(wearsTheHover(track, hovered), "after Escape, the square the pointer is still over lost its hover"
                + " outline - it shows nothing until the pointer enters another square (RSA33-C1)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * A square the pointer is over shows its hover outline while squares are picked: the redraw of the picked squares
     * and the grip puts every square back first, so it must draw the hover back.
     *
     * MUTATION: let the selection's redraw leave the hover out again.
     */
    @Test
    public void testTheHoverShowsOverASelection() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

            // THREE SQUARES PICKED, as a box picks them
            final org.traincontrol.base.TileSelection selection =
                (org.traincontrol.base.TileSelection) Reflect.get(LayoutEditor.class, track, "selection");

            final java.lang.reflect.Method redraw = Reflect.method(LayoutEditor.class, "refreshSelectionBorders");

            SwingUtilities.invokeAndWait(() ->
            {
                selection.addRectangle(1, 1, 3, 1);

                try
                {
                    redraw.invoke(track);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            final org.traincontrol.gui.layout.LayoutLabel over = grid.getValueAt(2, 4);

            assertNotNull(over, "precondition: no square at 2,4");

            hoverOver(track, over);

            assertTrue(wearsTheHover(track, over), "with three squares picked, the square the pointer is over shows no"
                + " hover outline (RSA33-C1)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Escape pressed while a box is being drawn drops the box too (FR-065): Escape is how a half-made gesture is
     * dropped.
     *
     * MUTATION: leave the box out of what Escape drops again, and this fails.
     */
    @Test
    public void testEscapeDropsABoxBeingDrawn() throws Exception
    {
        for (final boolean picking : new boolean[] {true, false})
        {
            final LayoutEditor track = aTrackEditor();

            try
            {
                settleTheEditor();

                final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

                final org.traincontrol.gui.layout.LayoutLabel from = grid.getValueAt(1, 4);
                final org.traincontrol.gui.layout.LayoutLabel to = grid.getValueAt(5, 4);

                assertTrue(from != null && to != null, "precondition: no squares at 1,4 and 5,4");

                if (picking) SwingUtilities.invokeAndWait(() -> track.setSelectMode(true));

                final int held = picking ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK
                    : java.awt.event.InputEvent.BUTTON1_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK;

                // THE BOX, the button still down
                dragABox(track, from, to, held, false);

                escape(track);

                assertTrue(track.isDisplayable(), "Escape pressed while a box was being drawn, with nothing else held ("
                    + (picking ? "picking" : "Shift") + "), closed the editor with the button still down (RSA33-C2)");

                // THE RELEASE
                releaseOn(track, to);

                java.lang.reflect.Field selectionField = Reflect.field(LayoutEditor.class, "selection");

                assertTrue(((org.traincontrol.base.TileSelection) selectionField.get(track)).isEmpty(), "the box Escape"
                    + " should have dropped was picked on the release (" + (picking ? "picking" : "Shift") + ", RSA33-C2)");
            }
            finally
            {
                SwingUtilities.invokeAndWait(() -> track.dispose());
            }
        }
    }

    /**
     * The hover outline is not drawn back on a square the pointer has left: the keys' square is never forgotten, so
     * only the square that wore it gets it back.  Three squares picked, a hover, the margin entered, then Escape.
     *
     * MUTATION: draw the hover back on the keys' square again.
     */
    @Test
    public void testTheHoverIsNotDrawnBackWhereThePointerLeft() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

            pick(track, 1, 1, 3, 1);

            final org.traincontrol.gui.layout.LayoutLabel over = grid.getValueAt(2, 4);

            assertNotNull(over, "precondition: no square at 2,4");

            hoverOver(track, over);

            assertTrue(wearsTheHover(track, over), "precondition: the hover outline was not drawn");

            // THE MARGIN, as the pointer enters it
            enterTheMargin(track);

            assertFalse(wearsTheHover(track, over), "precondition: entering the margin did not take the outline off");

            escape(track);

            for (java.awt.Component c : grid.getContainer().getComponents())
            {
                assertFalse(c instanceof javax.swing.JLabel && wearsTheHover(track, (javax.swing.JLabel) c), "after the"
                    + " pointer left for the margin, Escape drew the hover outline back on a square it is not over (RSA34-C1)");
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Escape between a box's press and its release stops the click that follows too: with Shift it would pick the
     * square, with Control+M's picking pick the tile up.
     *
     * MUTATION: let the click after a dropped box through again.
     */
    @Test
    public void testEscapeStopsTheClickOfADroppedBox() throws Exception
    {
        for (final boolean picking : new boolean[] {false, true})
        {
            final LayoutEditor track = aTrackEditor();

            try
            {
                settleTheEditor();

                final org.traincontrol.gui.layout.LayoutLabel square = aTrackSquare(track);

                if (picking) SwingUtilities.invokeAndWait(() -> track.setSelectMode(true));

                final int held = picking ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK
                    : java.awt.event.InputEvent.BUTTON1_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK;

                // THE POINTER OVER THE SQUARE, and then the press - as a real pointer presses it
                SwingUtilities.invokeAndWait(() ->
                {
                    track.receiveMoveEvent(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(), 0, 1, 1, 0, false), square);
                    track.beginDrag(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(), held, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), square);
                });

                escape(track);

                assertTrue(track.isDisplayable(), "precondition: Escape with a box pressed closed the editor");

                // THE RELEASE AND THE CLICK, on the square pressed
                SwingUtilities.invokeAndWait(() ->
                {
                    track.endDrag(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(), held & ~java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 1, 1, 1, false,
                        java.awt.event.MouseEvent.BUTTON1), square);
                    track.receiveClickEvent(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_CLICKED,
                        System.currentTimeMillis(), held & ~java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 1, 1, 1, false,
                        java.awt.event.MouseEvent.BUTTON1), square);
                });

                for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

                java.lang.reflect.Field selectionField = Reflect.field(LayoutEditor.class, "selection");

                assertTrue(((org.traincontrol.base.TileSelection) selectionField.get(track)).isEmpty()
                    && !track.hasToolFlag(), "the click after a box Escape dropped " + (picking ? "picked the tile up"
                    : "picked the square") + " (" + (picking ? "Control+M" : "Shift") + ", RSA34-C2)");
            }
            finally
            {
                SwingUtilities.invokeAndWait(() -> track.dispose());
            }
        }
    }

    /**
     * A box being drawn keeps its outline when the pointer enters a square: the hover's pass puts every square back, so
     * it must redraw the box too (nothing picked yet).
     *
     * MUTATION: redraw only for picked squares again.
     */
    @Test
    public void testABoxKeepsItsOutlineAsThePointerEntersASquare() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

            final org.traincontrol.gui.layout.LayoutLabel from = grid.getValueAt(1, 4);
            final org.traincontrol.gui.layout.LayoutLabel to = grid.getValueAt(5, 4);

            assertTrue(from != null && to != null, "precondition: no squares at 1,4 and 5,4");

            SwingUtilities.invokeAndWait(() -> track.setSelectMode(true));

            dragABox(track, from, to, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, false);

            java.lang.reflect.Field picked = Reflect.field(LayoutEditor.class, "COMPONENT_BORDER_SELECTED_COLOR");

            String outlined = highlightKey(((java.awt.Color) picked.get(null)).getRGB());

            for (int x = 1; x <= 5; x++)
            {
                assertTrue(keyOf(track, grid.getValueAt(x, 4)).startsWith(outlined), "the box being drawn lost its"
                    + " outline at " + x + ",4 when the pointer entered a square (RSA34-C4): " + keyOf(track,
                    grid.getValueAt(x, 4)));
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    private static org.traincontrol.gui.layout.LayoutGrid gridOf(LayoutEditor editor) throws ReflectiveOperationException
    {
        return (org.traincontrol.gui.layout.LayoutGrid) Reflect.get(LayoutEditor.class, editor, "grid");
    }

    /** Picks a rectangle of squares, as a box does, and draws them picked. */
    private static void pick(final LayoutEditor editor, final int fromX, final int fromY, final int toX, final int toY)
        throws Exception
    {
        java.lang.reflect.Field selectionField = Reflect.field(LayoutEditor.class, "selection");

        final org.traincontrol.base.TileSelection selection = (org.traincontrol.base.TileSelection) selectionField.get(editor);

        final java.lang.reflect.Method redraw = Reflect.method(LayoutEditor.class, "refreshSelectionBorders");

        SwingUtilities.invokeAndWait(() ->
        {
            selection.addRectangle(fromX, fromY, toX, toY);

            try
            {
                redraw.invoke(editor);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Escape, through the editor's own keys. */
    private static void escape(final LayoutEditor editor) throws Exception
    {
        final java.lang.reflect.Method pressed =
            Reflect.method(LayoutEditor.class, "formKeyPressed", java.awt.event.KeyEvent.class);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                pressed.invoke(editor, new java.awt.event.KeyEvent(editor, java.awt.event.KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_ESCAPE, (char) 27));
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** A square with track on it. */
    private static org.traincontrol.gui.layout.LayoutLabel aTrackSquare(LayoutEditor editor) throws ReflectiveOperationException
    {
        java.lang.reflect.Field what = Reflect.field(org.traincontrol.gui.layout.LayoutLabel.class, "component");

        for (java.awt.Component c : gridOf(editor).getContainer().getComponents())
        {
            if (c instanceof org.traincontrol.gui.layout.LayoutLabel && !((org.traincontrol.gui.layout.LayoutLabel) c).isSpacer())
            {
                Object component = what.get(c);

                if (component != null && !((org.traincontrol.base.LayoutDiagramComponent) component).isText())
                {
                    return (org.traincontrol.gui.layout.LayoutLabel) c;
                }
            }
        }

        throw new IllegalStateException("no track square on " + PAGE);
    }

    /** What the editor's own record says a square wears. */
    private static String keyOf(LayoutEditor editor, javax.swing.JLabel square) throws ReflectiveOperationException
    {
        Object key = ((java.util.Map<?, ?>) Reflect.get(LayoutEditor.class, editor, "borderState")).get(square);

        return key == null ? "" : key.toString();
    }

    /**
     * A page switch forgets the square under the pointer (Adam: *"on page switch - yes, clear the active square"*): the
     * track editor's `lastHoveredX/Y` and the autonomy editor's `autonomyHover` must not be read against the new page.
     *
     * MUTATION: let a switch keep either square.
     */
    @Test
    public void testAPageSwitchForgetsTheSquareUnderThePointer() throws Exception
    {
        String other = null;

        for (String name : model.getLayoutList()) if (other == null && !PAGE.equals(name)) other = name;

        if (other == null) throw new AssertionError("the snapshot has one page only");

        final String to = other;

        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final org.traincontrol.gui.layout.LayoutLabel over = gridOf(track).getValueAt(2, 4);

            assertNotNull(over, "precondition: no square at 2,4");

            final java.lang.reflect.Field autonomyHover = Reflect.field(LayoutEditor.class, "autonomyHover");

            final java.lang.reflect.Field hoveredX = Reflect.field(LayoutEditor.class, "lastHoveredX");

            final java.lang.reflect.Method arrive =
                Reflect.method(LayoutEditor.class, "arriveAt", String.class, boolean.class);

            // THE HOVER, THE SWITCH AND THE READING IN ONE EVENT: this class shows the editor, and a real pointer
            // resting over it moves the keys' square between events - over the palette, to -1 - so the claim could pass
            // without the fix
            final Object[] read = new Object[4];

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    track.receiveMoveEvent(new java.awt.event.MouseEvent(over, java.awt.event.MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(), 0, 1, 1, 0, false), over);

                    // THE AUTONOMY EDITOR'S SQUARE, as its own hover sets it
                    autonomyHover.set(track, over);

                    read[0] = hoveredX.getInt(track);

                    arrive.invoke(track, to, false);

                    read[1] = hoveredX.getInt(track);
                    read[2] = autonomyHover.get(track);
                    read[3] = track.hoveredSquare();
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            settleTheEditor();

            assertEquals(read[0], 2, "precondition: the hover did not set the keys' square");

            assertTrue(track.isDisplayable(), "precondition: the switch to " + to + " gave the window up");

            assertEquals(read[1], -1, "after a switch to " + to + ", the keys still act on the square hovered on " + PAGE
                + " (Adam, 2026-10-04)");

            assertTrue(read[2] == null && read[3] == null, "after a switch to " + to + ", the autonomy editor's keys still"
                + " act on the square hovered on " + PAGE + " (Adam, 2026-10-04)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Two requests to redraw the diagram, made before the first is drawn, draw it once: the pending redraw reads the
     * latest state.  Opening autonomy mode makes exactly this pair.
     *
     * MUTATION: queue a second redraw for a request made before the first has started.
     */
    @Test
    public void testTwoRedrawRequestsBeforeTheFirstIsDrawnDrawOnce() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final java.lang.reflect.Method redraw = Reflect.method(LayoutEditor.class, "refreshGrid");

            int before = org.traincontrol.gui.layout.LayoutLabel.COUNT_CONSTRUCTED.get();

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    redraw.invoke(track);
                    redraw.invoke(track);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            settleTheEditor();

            int built = org.traincontrol.gui.layout.LayoutLabel.COUNT_CONSTRUCTED.get() - before;

            // THE SQUARES A DRAW MAKES - the panel holds captions and overlays besides, which a draw does not count
            int perDraw = 0;

            for (java.awt.Component c : gridOf(track).getContainer().getComponents())
            {
                if (c instanceof org.traincontrol.gui.layout.LayoutLabel) perDraw++;
            }

            assertTrue(perDraw > 0 && built > 0, "precondition: nothing was drawn");

            assertEquals(built, perDraw, "two requests made before the first redraw had started drew the diagram "
                + ((double) built / perDraw) + " times (" + built + " squares at " + perDraw + " a draw)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * A click that changes a switch's directions refreshes the autonomy editor once: the switch's own step and the
     * click's refresh must not both fire.  A counting listener, one click on a square with several routes.
     *
     * MUTATION: let the switch's step refresh as well again.
     */
    @Test
    public void testAClickOnASwitchRefreshesOnce() throws Exception
    {
        TileKey branching = null;

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (branching == null && PAGE.equals(tile.getPage()) && session.directions().getRoutes(tile).size() > 1) branching = tile;
        }

        if (branching == null) throw new AssertionError("no square with more than one route on " + PAGE);

        final TileKey square = branching;

        final org.traincontrol.base.LayoutDiagramComponent what = session.getGraph().getTiles().get(square);

        final org.json.JSONObject asFound = session.edits().snapshotSetup();

        final int[] refreshed = {0};

        final AutonomyEditorPanel[] panel = new AutonomyEditorPanel[1];

        try
        {
            SwingUtilities.invokeAndWait(() -> panel[0] = new AutonomyEditorPanel(session, PAGE, () -> refreshed[0]++));

            refreshed[0] = 0;

            SwingUtilities.invokeAndWait(() -> panel[0].tileClicked(square, what, false));

            assertEquals(refreshed[0], 1, "one click on " + square + ", a switch, refreshed the autonomy editor "
                + refreshed[0] + " times - each a whole setup check");
        }
        finally
        {
            session.edits().restoreSetup(asFound);
        }
    }

    /**
     * The square under the pointer keeps its hover outline through Escape though it wore another outline (tile picked
     * up, picked, grip), and a square the pointer left for the palette does not get it back.
     *
     * MUTATION: draw the blue back from the record again, or wherever the pointer was last.
     */
    @Test
    public void testTheHoverFollowsThePointerThroughEscape() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final String blue = highlightKey(editorColour("COMPONENT_BORDER_HOVERED_COLOR").getRGB());

            // A TILE PICKED UP UNDER THE POINTER, then Escape
            final org.traincontrol.gui.layout.LayoutLabel tile = aTrackSquare(track);

            hoverOver(track, tile);

            clickOn(track, tile, java.awt.event.MouseEvent.BUTTON1);

            assertTrue(track.hasToolFlag(), "precondition: the click did not pick the tile up");

            escape(track);

            assertTrue(keyOf(track, tile).startsWith(blue), "after Escape dropped the tile picked up under the pointer,"
                + " that square shows no hover outline (RSA35-C1): " + keyOf(track, tile));

            // TWO SQUARES PICKED, A HOVER, THE POINTER ONTO THE PALETTE, then Escape
            pick(track, 1, 1, 2, 1);

            final org.traincontrol.gui.layout.LayoutLabel over = gridOf(track).getValueAt(6, 5);

            assertNotNull(over, "precondition: no square at 6,5");

            hoverOver(track, over);

            final org.traincontrol.gui.layout.LayoutLabel piece = aPalettePiece(track);

            hoverOver(track, piece);

            escape(track);

            for (java.awt.Component c : gridOf(track).getContainer().getComponents())
            {
                assertFalse(c instanceof javax.swing.JLabel && keyOf(track, (javax.swing.JLabel) c).startsWith(blue),
                    "after the pointer left for the palette, Escape drew the hover outline back on a square (RSA35-C1)");
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * A box Escape dropped after its drag left its square leaves that square's next click alone: the click set aside to
     * ignore must be forgotten at a release off the square (only a left click is ever ignored).  Control+M, a box
     * dragged two squares on, Escape, release, then a middle click on the first square: the tile turns.
     *
     * MUTATION: keep the click to ignore past a release off its square again.
     */
    @Test
    public void testADroppedBoxsDragLeavesTheNextClickAlone() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(track);

            // A TRACK SQUARE with a square two to its right
            org.traincontrol.gui.layout.LayoutLabel start = null, end = null;

            final int[] at = new int[2];

            for (int y = 1; y < 20 && start == null; y++)
            {
                for (int x = 1; x < 20 && start == null; x++)
                {
                    org.traincontrol.gui.layout.LayoutLabel here = grid.getValueAt(x, y), there = grid.getValueAt(x + 2, y);

                    if (here != null && there != null && !here.isSpacer() && !there.isSpacer() && here.getComponent() != null
                        && !here.getComponent().isText())
                    {
                        start = here;
                        end = there;
                        at[0] = x;
                        at[1] = y;
                    }
                }
            }

            assertNotNull(start, "precondition: no track square with a square two to its right on " + PAGE);

            final org.traincontrol.gui.layout.LayoutLabel from = start, to = end;

            final int turnedWas = from.getComponent().getOrientation();

            SwingUtilities.invokeAndWait(() -> track.setSelectMode(true));

            dragABox(track, from, to, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, true);

            escape(track);

            // THE RELEASE, delivered - as Swing delivers it - to the square pressed, with the pointer on the other
            releaseOn(track, from);

            // A MIDDLE CLICK on the square the box started on
            clickOn(track, from, java.awt.event.MouseEvent.BUTTON2);

            org.traincontrol.base.LayoutDiagramComponent now = gridOf(track).getValueAt(at[0], at[1]).getComponent();

            boolean turned = now != null && now.getOrientation() != turnedWas;

            // PUT BACK
            for (int i = 0; i < 8 && now != null && now.getOrientation() != turnedWas; i++)
            {
                final org.traincontrol.gui.layout.LayoutLabel again = gridOf(track).getValueAt(at[0], at[1]);

                clickOn(track, again, java.awt.event.MouseEvent.BUTTON2);

                now = again.getComponent();
            }

            assertTrue(turned, "a middle click on the square a dropped box's drag had left was swallowed - the tile did not"
                + " turn (RSA35-C2)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /** A track square with a square two to its right, as {square, the one two along}, its column and row in at. */
    private static org.traincontrol.gui.layout.LayoutLabel[] aTrackSquareWithRoom(LayoutEditor editor, int[] at)
        throws ReflectiveOperationException
    {
        final org.traincontrol.gui.layout.LayoutGrid grid = gridOf(editor);

        for (int y = 1; y < 20; y++)
        {
            for (int x = 1; x < 20; x++)
            {
                org.traincontrol.gui.layout.LayoutLabel here = grid.getValueAt(x, y), there = grid.getValueAt(x + 2, y);

                if (here != null && there != null && !here.isSpacer() && !there.isSpacer() && here.getComponent() != null
                    && !here.getComponent().isText())
                {
                    at[0] = x;
                    at[1] = y;

                    return new org.traincontrol.gui.layout.LayoutLabel[] {here, there};
                }
            }
        }

        return null;
    }

    /** Turns the tile at a square back to an orientation with middle clicks, each on the square as it is drawn now. */
    private static void turnBack(LayoutEditor editor, int[] at, int orientation) throws Exception
    {
        for (int i = 0; i < 8; i++)
        {
            final org.traincontrol.gui.layout.LayoutLabel again = gridOf(editor).getValueAt(at[0], at[1]);

            if (again.getComponent() == null || again.getComponent().getOrientation() == orientation) return;

            clickOn(editor, again, java.awt.event.MouseEvent.BUTTON2);
        }
    }

    /**
     * Each tile of the editor's page tied to something, by square and kind, to what it is tied to.
     *
     * @param editor the editor
     * @return the ties, compared by identity
     * @throws ReflectiveOperationException reading the editor's page
     */
    private static java.util.Map<String, Object> tiesOf(LayoutEditor editor) throws ReflectiveOperationException
    {
        java.lang.reflect.Field field = Reflect.field(LayoutEditor.class, "layout");

        java.util.Map<String, Object> out = new java.util.TreeMap<>();

        for (org.traincontrol.base.LayoutDiagramComponent c : ((LayoutDiagram) field.get(editor)).getAll())
        {
            String at = c.getX() + "," + c.getY();

            if (c.getAccessory() != null) out.put(at + " accessory", c.getAccessory());
            if (c.getAccessory2() != null) out.put(at + " second accessory", c.getAccessory2());
            if (c.getFeedback() != null) out.put(at + " sensor", c.getFeedback());
            if (c.getRoute() != null) out.put(at + " route", c.getRoute());
        }

        return out;
    }

    /** How many ties of one kind. */
    private static long tiesOfKind(java.util.Map<String, Object> ties, String kind)
    {
        return ties.keySet().stream().filter(k -> k.endsWith(" " + kind)).count();
    }

    /**
     * An undo in the track diagram editor puts the tiles back still tied to their switches, signals, sensors and route
     * buttons: each undo copy must keep the ties, or after Control+Z every switch counts as unaddressed.
     *
     * MUTATION: let the copy leave out the accessory, or the sensor.
     */
    @Test
    public void testAnUndoKeepsTheTilesTiedToTheirAccessories() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final java.util.Map<String, Object> before = tiesOf(track);

            assertTrue(tiesOfKind(before, "accessory") > 0 && tiesOfKind(before, "sensor") > 0, "precondition: "
                + PAGE + " has no switch or signal tied to an accessory, or no sensor tied to one: " + before.keySet());

            final int[] at = new int[2];

            final org.traincontrol.gui.layout.LayoutLabel[] squares = aTrackSquareWithRoom(track, at);

            assertNotNull(squares, "precondition: no track square on " + PAGE);

            // A TILE TURNED, AND THE TURN UNDONE
            SwingUtilities.invokeAndWait(() ->
            {
                track.rotate(squares[0]);
                track.undo();
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            java.util.Map<String, Object> after = tiesOf(track);

            java.util.Set<String> lost = new java.util.TreeSet<>(before.keySet());

            lost.removeAll(after.keySet());

            assertTrue(lost.isEmpty(), "after an undo " + lost.size() + " of " + before.size() + " ties on " + PAGE
                + " were lost - the first: " + (lost.isEmpty() ? "" : lost.iterator().next()));

            assertEquals(after, before, "after an undo a tile on " + PAGE + " is tied to something else");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Control+K keeps the picked squares, the grip and the pointer's blue outline: the grid's redraw (`setShowGrid`)
     * must draw the outlines back as the undo's does.
     *
     * MUTATION: end `setShowGrid` without drawing the outlines back.
     */
    @Test
    public void testControlKKeepsTheGripAndThePointersOutline() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        final boolean gridWas = org.traincontrol.gui.layout.LayoutGrid.showGrid();

        try
        {
            settleTheEditor();

            final int[] at = new int[2];

            assertNotNull(aTrackSquareWithRoom(track, at), "precondition: no track square on " + PAGE);

            java.lang.reflect.Field gridField = Reflect.field(LayoutEditor.class, "grid");

            final int x = at[0];
            final int y = at[1];

            // TWO SQUARES PICKED, AND THE POINTER OVER A THIRD
            twoPickedAndAHoverBelow(track, gridField, x, y);

            assertTrue(gripIsDrawn(gridField, track) && wearsTheHover(track, squareAt(gridField, track, x, y + 1)),
                "precondition: before Control+K the selection's grip or the pointer's outline is not drawn");

            // CONTROL+K, twice - off and back - with the pointer where it was
            for (int turn = 0; turn < 2; turn++)
            {
                SwingUtilities.invokeAndWait(() -> track.setShowGrid(!org.traincontrol.gui.layout.LayoutGrid.showGrid()));

                for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

                assertTrue(gripIsDrawn(gridField, track), "after Control+K the picked squares lost the grip that moves"
                    + " them, though it still moves them (RSA44-C2)");

                assertTrue(wearsTheHover(track, squareAt(gridField, track, x, y + 1)), "after Control+K the square the"
                    + " pointer is still over lost its blue outline (RSA44-C2)");
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                if (org.traincontrol.gui.layout.LayoutGrid.showGrid() != gridWas) track.setShowGrid(gridWas);

                track.dispose();
            });
        }
    }

    /**
     * The pointer gone off the squares takes its blue outline with it, wherever it went (it may go straight onto the
     * tools column, crossing no margin), a move to the next square does not, and the margin keeps the grip.
     *
     * MUTATION: leave the blue where the pointer went off, take it off on a move to the next square, or have the margin
     * take the grip off.
     */
    @Test
    public void testThePointerOffTheSquaresTakesItsOutlineWithIt() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        final boolean gridWas = org.traincontrol.gui.layout.LayoutGrid.showGrid();

        try
        {
            settleTheEditor();

            final int[] at = new int[2];

            assertNotNull(aTrackSquareWithRoom(track, at), "precondition: no track square on " + PAGE);

            final java.lang.reflect.Field gridField = Reflect.field(LayoutEditor.class, "grid");

            final int x = at[0];
            final int y = at[1];

            // TWO SQUARES PICKED, AND THE POINTER OVER A THIRD
            twoPickedAndAHoverBelow(track, gridField, x, y);
            EditorWindow.pointAway(track);

            final javax.swing.JLabel over = squareAt(gridField, track, x, y + 1);
            final javax.swing.JLabel next = squareAt(gridField, track, x + 1, y + 1);

            assertNotNull(next, "precondition: no square beside the one the pointer is over");

            assertTrue(gripIsDrawn(gridField, track) && wearsTheHover(track, over), "precondition: the selection's"
                + " grip or the pointer's outline is not drawn");

            // ONTO THE NEXT SQUARE: leaving one square for another takes nothing off - the next square's own hover moves it
            leaveFor(over, next.getX() - over.getX() + next.getWidth() / 2, next.getY() - over.getY() + next.getHeight() / 2);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertTrue(wearsTheHover(track, over), "a move onto the next square took the pointer's outline off before that"
                + " square's own hover drew it");

            // STRAIGHT OFF THE SQUARES - onto the tools column and the Grid box beside them - crossing no margin
            java.awt.Point outside = SwingUtilities.convertPoint(over.getParent(), new java.awt.Point(-20, -20), over);

            leaveFor(over, outside.x, outside.y);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(wearsTheHover(track, over), "the pointer went off the squares, crossing no margin, and its outline"
                + " stayed on the last square it was over");

            assertTrue(gripIsDrawn(gridField, track), "the pointer going off the squares took the selection's grip off");

            // THE GRID BOX, twice, the pointer on it: the outlines drawn back, and not the pointer's - asked of the squares
            // the redraw built, which are new ones
            for (int turn = 0; turn < 2; turn++)
            {
                SwingUtilities.invokeAndWait(() -> track.setShowGrid(!org.traincontrol.gui.layout.LayoutGrid.showGrid()));

                for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

                for (java.awt.Component c : squareAt(gridField, track, x, y + 1).getParent().getComponents())
                {
                    assertFalse(c instanceof javax.swing.JLabel && wearsTheHover(track, (javax.swing.JLabel) c), "the"
                        + " Grid box drew the pointer's outline back on a square the pointer had left for it (RSA45, noted)");
                }

                assertTrue(gripIsDrawn(gridField, track), "after the Grid box the picked squares lost their grip"
                    + " (RSA44-C2)");
            }

            // THE MARGIN, from a square: the pointer's outline off, and the grip kept
            final javax.swing.JLabel again = squareAt(gridField, track, x, y + 1);

            final org.traincontrol.gui.layout.LayoutLabel square = (org.traincontrol.gui.layout.LayoutLabel) again;

            hoverOver(track, square);

            assertTrue(wearsTheHover(track, again), "precondition: the pointer's outline was not drawn again");

            enterTheMargin(track);

            assertFalse(wearsTheHover(track, again), "entering the margin did not take the pointer's outline off"
                + " (RSA34-C1)");

            assertTrue(gripIsDrawn(gridField, track), "entering the margin took the selection's grip off, though it"
                + " still moves the picked squares (RSA45, noted)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                if (org.traincontrol.gui.layout.LayoutGrid.showGrid() != gridWas) track.setShowGrid(gridWas);

                track.dispose();
            });
        }
    }

    /**
     * The pointer gone off the squares from what covers one (an address label, a menu closed over the tools column)
     * takes its blue outline too, as does a square entered and left in one go, or left for the grid's padding.  The
     * pass that takes the outline off is posted behind the last hover's; the padding is no square.
     *
     * MUTATION: let an address label keep the square's exit to itself, let the window not hear the pointer arrive off
     * the squares, take the outline off at once, or count the padding as a square.
     */
    @Test
    public void testThePointerOffTheSquaresFromWhatCoversThemTakesItsOutline() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        final boolean gridWas = org.traincontrol.gui.layout.LayoutGrid.showGrid();
        final boolean[] addressesOn = new boolean[1];

        try
        {
            settleTheEditor();

            final java.lang.reflect.Field gridField = Reflect.field(LayoutEditor.class, "grid");

            // ADDRESSES SHOWN, as the box shows them - turned on only when they are off: the run's preferences start as the
            // operator's, and his Show Addresses may already have them on, which a toggle would turn off
            final LayoutDiagram shown = (LayoutDiagram) Reflect.get(LayoutEditor.class, track, "layout");

            SwingUtilities.invokeAndWait(() ->
            {
                if (!shown.getShowAddress())
                {
                    track.toggleAddresses();

                    addressesOn[0] = true;
                }
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            final javax.swing.JPanel squares = gridOf(track).getContainer();

            // AN ADDRESS LABEL, and the square it lies on
            javax.swing.JLabel address = null;
            org.traincontrol.gui.layout.LayoutLabel under = null;

            for (java.awt.Component c : squares.getComponents())
            {
                // the address label itself
                if (c instanceof org.traincontrol.gui.layout.AddressLabel)
                {
                    for (java.awt.Component s : squares.getComponents())
                    {
                        if (s instanceof org.traincontrol.gui.layout.LayoutLabel && !((org.traincontrol.gui.layout.LayoutLabel) s).isSpacer()
                            && s.getBounds().contains(c.getX() + 1, c.getY() + 1))
                        {
                            address = (javax.swing.JLabel) c;
                            under = (org.traincontrol.gui.layout.LayoutLabel) s;
                        }
                    }

                    if (address != null) break;
                }
            }

            assertNotNull(address, "precondition: no accessory's address label on " + PAGE);

            final javax.swing.JLabel label = address;
            final org.traincontrol.gui.layout.LayoutLabel square = under;

            // (a) OVER THE SQUARE, ONTO ITS ADDRESS, AND FROM THERE STRAIGHT OFF THE SQUARES
            hoverOver(track, square);

            assertTrue(wearsTheHover(track, square), "precondition: the pointer's outline was not drawn on the square");

            leaveFor(square, label.getX() - square.getX() + 2, label.getY() - square.getY() + 2);

            arriveOn(label);

            assertTrue(wearsTheHover(track, square), "precondition: moving onto the square's own address label took its"
                + " outline off");

            java.awt.Point off = SwingUtilities.convertPoint(squares, new java.awt.Point(-20, -20), label);

            leaveFor(label, off.x, off.y);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(anyWearsTheHover(track), "the pointer went off the squares from an accessory's address label, and"
                + " its outline stayed on the square (RSA46-C1)");

            theGridBoxTwice(track, "after the pointer left from an address label (RSA46-C1)");

            // (b) A MENU OVER A SQUARE, then the pointer out from under it over the tools column
            final org.traincontrol.gui.layout.LayoutLabel menued = squareNextTo(gridOf(track).getContainer(), square);

            hoverOver(track, menued);

            assertTrue(wearsTheHover(track, menued), "precondition: the pointer's outline was not drawn on the square");

            // The menu opening over the square takes its exit where the pointer still is
            leaveFor(menued, menued.getWidth() / 2, menued.getHeight() / 2);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertTrue(wearsTheHover(track, menued), "a menu opened over a square took the outline off the square it is"
                + " about");

            java.lang.reflect.Field box = Reflect.field(LayoutEditor.class, "showGridCheckbox");

            final java.awt.Component tools = (java.awt.Component) box.get(track);

            arriveOn(tools);

            assertFalse(anyWearsTheHover(track), "the pointer came out from under a menu onto the tools column, and the"
                + " outline stayed on the square the menu was over (RSA46-C1)");

            theGridBoxTwice(track, "after the pointer came out from under a menu (RSA46-C1)");

            // ONTO A SQUARE AND STRAIGHT OFF THE SQUARES, IN ONE GO, nothing picked: the pass that takes the outline off
            // lands after the one the hover queued
            final org.traincontrol.gui.layout.LayoutLabel quick = squareNextTo(gridOf(track).getContainer(), menued);

            SwingUtilities.invokeAndWait(() ->
            {
                track.receiveMoveEvent(new java.awt.event.MouseEvent(quick, java.awt.event.MouseEvent.MOUSE_MOVED,
                    System.currentTimeMillis(), 0, 1, 1, 0, false), quick);

                java.awt.Point gone = SwingUtilities.convertPoint(quick.getParent(), new java.awt.Point(-20, -20), quick);

                quick.dispatchEvent(new java.awt.event.MouseEvent(quick, java.awt.event.MouseEvent.MOUSE_EXITED,
                    System.currentTimeMillis(), 0, gone.x, gone.y, 0, false));
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(anyWearsTheHover(track), "a square entered and then left for off the squares in one go kept its"
                + " outline: the pass that takes it off ran before the hover's (RSA46-C2)");

            // ONTO THE GRID'S PADDING, beside the last column: no square
            javax.swing.JPanel now = gridOf(track).getContainer();

            org.traincontrol.gui.layout.LayoutLabel spacer = null, beside = null;

            for (java.awt.Component c : now.getComponents())
            {
                if (!(c instanceof org.traincontrol.gui.layout.LayoutLabel) || !((org.traincontrol.gui.layout.LayoutLabel) c).isSpacer()) continue;

                for (java.awt.Component s : now.getComponents())
                {
                    if (s instanceof org.traincontrol.gui.layout.LayoutLabel && !((org.traincontrol.gui.layout.LayoutLabel) s).isSpacer()
                        && s.getY() == c.getY() && s.getX() + s.getWidth() == c.getX())
                    {
                        spacer = (org.traincontrol.gui.layout.LayoutLabel) c;
                        beside = (org.traincontrol.gui.layout.LayoutLabel) s;
                    }
                }

                if (spacer != null) break;
            }

            assertNotNull(spacer, "precondition: no square beside the grid's padding on " + PAGE);

            final org.traincontrol.gui.layout.LayoutLabel last = beside;

            hoverOver(track, last);

            assertTrue(wearsTheHover(track, last), "precondition: the pointer's outline was not drawn on the last column");

            leaveFor(last, spacer.getX() - last.getX() + spacer.getWidth() / 2, spacer.getY() - last.getY()
                + spacer.getHeight() / 2);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(anyWearsTheHover(track), "the pointer went from the last column onto the grid's padding, and the"
                + " outline stayed: the padding was taken for a square (RSA46-C2)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() ->
            {
                if (addressesOn[0]) track.toggleAddresses();

                if (org.traincontrol.gui.layout.LayoutGrid.showGrid() != gridWas) track.setShowGrid(gridWas);

                track.dispose();
            });
        }
    }

    /**
     * The pointer is found off the squares however it gets there, and only from this window: out from under the
     * right-click menu once it closes, back into the window over a part nothing listens on, or past the edge of a
     * square cut by the view, not by an arrival in a dialog.  The toolkit watch lives with the window.
     *
     * MUTATION: ask nothing when the menu closes, leave the window's own entry out, count the hidden half of a square,
     * act on an arrival in another window, or leave the watch on the toolkit after dispose.
     */
    @Test
    public void testThePointerIsFoundOffTheSquaresWhereverItGoes() throws Exception
    {
        int watchesBefore = pointerWatches();

        final LayoutEditor track = aTrackEditor();

        javax.swing.JDialog over = null;

        try
        {
            settleTheEditor();

            assertEquals(pointerWatches(), watchesBefore + 1, "the editor window put no watch on the toolkit, or more than"
                + " one");

            final int[] at = new int[2];

            assertNotNull(aTrackSquareWithRoom(track, at), "precondition: no track square on " + PAGE);

            final java.lang.reflect.Field gridField = Reflect.field(LayoutEditor.class, "grid");

            final org.traincontrol.gui.layout.LayoutLabel p = (org.traincontrol.gui.layout.LayoutLabel) squareAt(gridField, track, at[0],
                at[1]);

            // (C1) A MENU OVER THE SQUARE, closed with the pointer off the squares
            hoverOver(track, p);

            assertTrue(wearsTheHover(track, p), "precondition: the pointer's outline was not drawn on the square");

            leaveFor(p, p.getWidth() / 2, p.getHeight() / 2);

            java.lang.reflect.Method made = Reflect.method(LayoutEditor.class,
                "menuFor", org.traincontrol.gui.layout.LayoutLabel.class, org.traincontrol.base.LayoutDiagramComponent.class);

            final javax.swing.JPopupMenu[] menu = new javax.swing.JPopupMenu[1];

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    menu[0] = (javax.swing.JPopupMenu) made.invoke(track, p, page.getComponent(at[0], at[1]));
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertTrue(wearsTheHover(track, p), "precondition: a menu over the square took its outline off");

            // WHERE THE POINTER IS, said through the editor's own reader rather than read off the screen: the
            // real pointer is wherever it was left, and this window is off the screen
            final java.lang.reflect.Field pointerOver = Reflect.field(LayoutEditor.class, "pointerOver");

            final Object theScreens = pointerOver.get(track);

            final javax.swing.JPanel panelOfSquares = gridOf(track).getContainer();

            final java.awt.Point overP = SwingUtilities.convertPoint(p, p.getWidth() / 2, p.getHeight() / 2,
                panelOfSquares);

            // CLOSED WITH THE POINTER OVER THE SQUARE: the outline stays
            pointerOver.set(track, (java.util.function.Function<javax.swing.JPanel, java.awt.Point>) on -> overP);

            closeTheMenu(menu[0]);

            assertTrue(wearsTheHover(track, p), "the right-click menu closed with the pointer over the square it was"
                + " opened on, and the outline was taken off (RSA48-C3)");

            // (C1) AND OFF THE SQUARES: it goes
            pointerOver.set(track, (java.util.function.Function<javax.swing.JPanel, java.awt.Point>) on -> null);

            closeTheMenu(menu[0]);

            pointerOver.set(track, theScreens);

            assertFalse(anyWearsTheHover(track), "the right-click menu closed with the pointer off the squares, and the"
                + " outline stayed on the square it was over (RSA47-C1)");

            // (C1) BACK INTO THE WINDOW WHERE NOTHING LISTENS: the window's own entry, as AWT hands it to the watch
            final org.traincontrol.gui.layout.LayoutLabel q = (org.traincontrol.gui.layout.LayoutLabel) squareAt(gridField, track, at[0],
                at[1]);

            hoverOver(track, q);

            assertTrue(wearsTheHover(track, q), "precondition: the pointer's outline was not drawn again");

            leaveFor(q, q.getWidth() / 2, q.getHeight() / 2);

            final java.awt.event.AWTEventListener watch = theWatchOf(track);

            assertNotNull(watch, "precondition: no watch of this window's on the toolkit");

            SwingUtilities.invokeAndWait(() -> watch.eventDispatched(new java.awt.event.MouseEvent(track,
                java.awt.event.MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 1, 1, 0, false)));

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(anyWearsTheHover(track), "the pointer came back into the window over a part nothing listens on,"
                + " and the outline stayed (RSA47-C1)");

            // (C3) AN ARRIVAL IN ANOTHER WINDOW - a dialog over the square - leaves the outline where it is
            final org.traincontrol.gui.layout.LayoutLabel r = (org.traincontrol.gui.layout.LayoutLabel) squareAt(gridField, track, at[0],
                at[1]);

            hoverOver(track, r);

            final javax.swing.JButton inTheDialog = new javax.swing.JButton("OK");

            final javax.swing.JDialog[] dialog = new javax.swing.JDialog[1];

            SwingUtilities.invokeAndWait(() ->
            {
                dialog[0] = new javax.swing.JDialog(track);
                dialog[0].getContentPane().add(inTheDialog);
                dialog[0].pack();
            });

            over = dialog[0];

            arriveOn(inTheDialog);

            assertTrue(wearsTheHover(track, r), "an arrival in a dialog over the square took its outline off, as though"
                + " the pointer had gone somewhere else in the editor (RSA47-C3)");

            // (C2) PAST THE EDGE OF THE VIEW, from a square half scrolled out of sight - the window narrowed first, so the
            // view scrolls and keeps where it is scrolled to: a view that fits is put back at 0 by the next layout
            SwingUtilities.invokeAndWait(() ->
            {
                track.setSize(560, 560);
                track.validate();
            });

            settleTheEditor();

            javax.swing.JPanel squares = gridOf(track).getContainer();

            final javax.swing.JViewport viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(
                javax.swing.JViewport.class, squares);

            assertNotNull(viewport, "precondition: the squares are not in a scrolled view");

            final int room = squares.getWidth() - viewport.getExtentSize().width;

            assertTrue(room > 0, "precondition: the view does not scroll in this window - " + viewport.getExtentSize()
                + " of " + squares.getSize());

            org.traincontrol.gui.layout.LayoutLabel cut = null;

            for (java.awt.Component c : squares.getComponents())
            {
                if (c instanceof org.traincontrol.gui.layout.LayoutLabel && !((org.traincontrol.gui.layout.LayoutLabel) c).isSpacer()
                    && c.getX() > c.getWidth() && c.getY() > 0 && c.getWidth() > 4 && c.getX() + c.getWidth() / 2 <= room
                    && (cut == null || c.getX() < cut.getX()))
                {
                    cut = (org.traincontrol.gui.layout.LayoutLabel) c;
                }
            }

            assertNotNull(cut, "precondition: no square away from the left edge to scroll half out of sight");

            final org.traincontrol.gui.layout.LayoutLabel half = cut;

            hoverOver(track, half);

            SwingUtilities.invokeAndWait(() -> viewport.setViewPosition(new java.awt.Point(half.getX() + half.getWidth() / 2,
                0)));

            assertFalse(squares.getVisibleRect().contains(half.getX() + half.getWidth() / 4, half.getY() + 1), "precondition:"
                + " the left half of the square is still in view");

            assertTrue(wearsTheHover(track, half), "precondition: the pointer's outline is not on the half-hidden square");

            leaveFor(half, half.getWidth() / 4, half.getHeight() / 2);

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(anyWearsTheHover(track), "the pointer left a square cut by the edge of the view, past that edge,"
                + " and the outline stayed: the hidden half counted as a square (RSA47-C2)");

            SwingUtilities.invokeAndWait(() -> viewport.setViewPosition(new java.awt.Point(0, 0)));
        }
        finally
        {
            final javax.swing.JDialog closing = over;

            SwingUtilities.invokeAndWait(() ->
            {
                if (closing != null) closing.dispose();

                track.dispose();
            });
        }

        // (C3) THE WATCH GONE WITH THE WINDOW
        assertEquals(pointerWatches(), watchesBefore, "the editor's watch stayed on the toolkit after the window was"
            + " disposed, holding nothing and called on every mouse event for the rest of the session (RSA47-C3)");
    }

    /** The toolkit's listeners that are editor windows' pointer watches. */
    private static int pointerWatches()
    {
        int n = 0;

        for (java.awt.event.AWTEventListener l : java.awt.Toolkit.getDefaultToolkit().getAWTEventListeners())
        {
            java.awt.event.AWTEventListener inner = l instanceof java.awt.event.AWTEventListenerProxy
                ? ((java.awt.event.AWTEventListenerProxy) l).getListener() : l;

            if (inner.getClass().getName().endsWith("$PointerWatch")) n++;
        }

        return n;
    }

    /** This editor window's pointer watch, as the toolkit holds it. */
    private static java.awt.event.AWTEventListener theWatchOf(LayoutEditor editor) throws Exception
    {
        return (java.awt.event.AWTEventListener) Reflect.get(LayoutEditor.class, editor, "pointerWatch");
    }

    /** The pointer's hover over a square, as its own listener gives it, and the event thread after it. */
    private static void hoverOver(final LayoutEditor editor, final org.traincontrol.gui.layout.LayoutLabel square) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> editor.receiveMoveEvent(new java.awt.event.MouseEvent(square,
            java.awt.event.MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, 1, 1, 0, false), square));

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** A click of one button on a square, as the square's own listener gives it, and the event thread after it. */
    private static void clickOn(final LayoutEditor editor, final org.traincontrol.gui.layout.LayoutLabel square, final int button)
        throws Exception
    {
        SwingUtilities.invokeAndWait(() -> editor.receiveClickEvent(new java.awt.event.MouseEvent(square,
            java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 1, 1, 1, false, button), square));

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /**
     * A box drawn from one square into another on the event thread, the buttons in `held` down, and the event thread
     * after it; `hoverFirst` moves the pointer onto the first square before the press.
     */
    private static void dragABox(final LayoutEditor track, final org.traincontrol.gui.layout.LayoutLabel from,
        final org.traincontrol.gui.layout.LayoutLabel to, final int held, final boolean hoverFirst) throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            if (hoverFirst)
            {
                track.receiveMoveEvent(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_MOVED,
                    System.currentTimeMillis(), 0, 1, 1, 0, false), from);
            }

            track.beginDrag(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(), held, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), from);
            track.receiveMoveEvent(new java.awt.event.MouseEvent(to, java.awt.event.MouseEvent.MOUSE_ENTERED,
                System.currentTimeMillis(), 0, 1, 1, 0, false), to);
            track.updateDrag(new java.awt.event.MouseEvent(to, java.awt.event.MouseEvent.MOUSE_DRAGGED,
                System.currentTimeMillis(), held, 1, 1, 0, false), to);
        });

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** The release of the primary button on a square, ending a drag, and the event thread after it. */
    private static void releaseOn(final LayoutEditor editor, final org.traincontrol.gui.layout.LayoutLabel square) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> editor.endDrag(new java.awt.event.MouseEvent(square,
            java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 1, 1, 1, false,
            java.awt.event.MouseEvent.BUTTON1), square));

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** The pointer arriving on a component of the editor, as the toolkit tells it, and the event thread after it. */
    private static void arriveOn(final java.awt.Component component) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> component.dispatchEvent(new java.awt.event.MouseEvent(component,
            java.awt.event.MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 2, 2, 0, false)));

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** The pointer entering the margin around the diagram, and the event thread after it. */
    private static void enterTheMargin(final LayoutEditor editor) throws Exception
    {
        java.lang.reflect.Field marginField = Reflect.field(LayoutEditor.class, "ExtLayoutPanel");

        final java.awt.Component margin = (java.awt.Component) marginField.get(editor);

        final java.lang.reflect.Method entered =
            Reflect.method(LayoutEditor.class, "ExtLayoutPanelMouseEntered", java.awt.event.MouseEvent.class);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                entered.invoke(editor, new java.awt.event.MouseEvent(margin, java.awt.event.MouseEvent.MOUSE_ENTERED,
                    System.currentTimeMillis(), 0, 1, 1, 0, false));
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** Whether any square of the editor's grid as it stands wears the pointer's outline. */
    private static boolean anyWearsTheHover(LayoutEditor editor) throws Exception
    {
        for (java.awt.Component c : gridOf(editor).getContainer().getComponents())
        {
            if (c instanceof javax.swing.JLabel && wearsTheHover(editor, (javax.swing.JLabel) c)) return true;
        }

        return false;
    }

    /** The Grid box twice, the pointer on it: no square may wear the pointer's outline after either. */
    private static void theGridBoxTwice(final LayoutEditor editor, String when) throws Exception
    {
        for (int turn = 0; turn < 2; turn++)
        {
            SwingUtilities.invokeAndWait(() -> editor.setShowGrid(!org.traincontrol.gui.layout.LayoutGrid.showGrid()));

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            assertFalse(anyWearsTheHover(editor), "the Grid box drew the pointer's outline back on a square " + when);
        }
    }

    /** A square of the grid that is not this one, and not the padding: the nearest to its right or below it. */
    private static org.traincontrol.gui.layout.LayoutLabel squareNextTo(javax.swing.JPanel squares,
        org.traincontrol.gui.layout.LayoutLabel not)
    {
        org.traincontrol.gui.layout.LayoutLabel best = null;

        for (java.awt.Component c : squares.getComponents())
        {
            if (!(c instanceof org.traincontrol.gui.layout.LayoutLabel) || ((org.traincontrol.gui.layout.LayoutLabel) c).isSpacer()) continue;

            if (c.getBounds().equals(not.getBounds()) || c.getWidth() == 0) continue;

            if (best == null || c.getLocation().distance(not.getLocation()) < best.getLocation().distance(not.getLocation()))
            {
                best = (org.traincontrol.gui.layout.LayoutLabel) c;
            }
        }

        return best;
    }

    /** The pointer leaving a square for a point in the square's own coordinates, as AWT tells the square. */
    private static void leaveFor(final java.awt.Component square, final int x, final int y) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> square.dispatchEvent(new java.awt.event.MouseEvent(square,
            java.awt.event.MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, x, y, 0, false)));
    }

    /**
     * The click's tooltip line is for the visit: a page switch keeps it gone, as do the editor's own reopenings, and
     * the next opening through the main window says it again (MT-697).  The class's own editor is put away for the
     * test.
     *
     * MUTATION: let a page switch or any of the three reopenings forget the click or hand on one nobody made; or keep
     * it in the main window past the editor's closing.
     */
    @Test(timeOut = 300000)
    public void testTheClickLineIsForTheVisit() throws Exception
    {
        // THE CLASS'S EDITOR PUT AWAY - by dispose, not its X: the other claims leave it holding edits, which its X would ask
        // about on the screen
        final LayoutEditor first = editor;

        SwingUtilities.invokeAndWait(() -> first.dispose());

        // THE MAIN WINDOW AS AFTER EVERY EDITOR HAS CLOSED: other claims of this class build editors of their own and put
        // them away with a bare dispose, which does not give Edit back - and a door asked while Edit is gray answers with a
        // dialog that waits on the screen
        SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));

        // Every window this claim opens, put away in the finally
        List<LayoutEditor> opened = new ArrayList<>();

        LayoutEditor a = null;

        try
        {
            String says = I18n.t("autosetup.ui.tooltipClickToChangeDirections");

            // OPENED AS THE MAIN WINDOW OPENS IT
            a = openedBy(() -> ui.editorWindows().openAutonomyEditor(new TileKey(PAGE, 1, 1)), null);

            opened.add(a);

            int[] track = new int[2];

            assertNotNull(aTrackSquareWithRoom(a, track), "precondition: no track square on " + PAGE);

            assertTrue(says(a, track, says), "precondition: an editor just opened does not say what a click does");

            // ANY SQUARE CLICKED - a blank one
            int[] blank = blankSquare(a);

            final LayoutEditor clicking = a;
            final org.traincontrol.gui.layout.LayoutLabel square = gridOf(a).getValueAt(blank[0], blank[1]);

            SwingUtilities.invokeAndWait(() -> clicking.receiveClickEvent(new java.awt.event.MouseEvent(square,
                java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), square));

            settleTheEditor();

            assertFalse(says(a, track, says), "after a square was clicked the track still says what a click does");

            // A PAGE SWITCH IN PLACE keeps it gone - with nothing unsaved, so it asks nothing
            assertFalse(unsaved(a), "precondition: the editor has unsaved work, so leaving the page would ask on the screen");

            java.lang.reflect.Method leave =
                Reflect.method(LayoutEditor.class, "leaveFor", String.class, boolean.class);

            final LayoutEditor switching = a;

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    leave.invoke(switching, OTHER_PAGE, true);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            settleTheEditor();

            assertTrue(a.isDisplayable(), "precondition: the page switch closed the window, so it was not a switch in place");

            int[] there = new int[2];

            assertNotNull(aTrackSquareWithRoom(a, there), "precondition: no track square on " + OTHER_PAGE);

            assertFalse(says(a, there, says), "after a page switch in place the track says what a click does again, though"
                + " the visit is the same (MT-699 step 3)");

            // THE EDITOR'S OWN REOPENINGS - a finding on another page, a guard notice on another page, a link's other end:
            // each closes the window and has another opened, and the user closed nothing - the same visit, by
            // every door
            String[][] clicked = {{"finding", PAGE}, {"notice", OTHER_PAGE}, {"link", PAGE}};

            LayoutEditor from = a;

            for (String[] door : clicked)
            {
                LayoutEditor to = throughDoor(from, door[0], new TileKey(door[1], 1, 1));

                opened.add(to);

                int[] again = new int[2];

                assertNotNull(aTrackSquareWithRoom(to, again), "precondition: no track square on " + door[1]);

                assertFalse(says(to, again, says), "the window the " + door[0] + "'s door opened says what a click does"
                    + " again, though the user closed nothing (RSA44-C1, RSA45-C2)");

                from = to;
            }

            // CLOSED BY THE USER - the X - and opened again through the same main window: said again
            closeAsTheUserDoes(from);

            assertFalse(from.isDisplayable(), "precondition: the X did not close the editor");

            LayoutEditor c = openedBy(() -> ui.editorWindows().openAutonomyEditor(new TileKey(PAGE, 1, 1)), from);

            opened.add(c);

            int[] fresh = new int[2];

            assertNotNull(aTrackSquareWithRoom(c, fresh), "precondition: no track square on " + PAGE);

            assertTrue(says(c, fresh, says), "an editor opened after the user closed the one a square was clicked in does"
                + " not say what a click does - Adam: \"have that tooltip tracking state reset after the editor is closed\"");

            // AND NO DOOR HANDS ON A CLICK NOBODY MADE: from a window nothing was clicked in, each door's window
            // still says what a click does
            String[][] unclicked = {{"finding", OTHER_PAGE}, {"notice", PAGE}, {"link", OTHER_PAGE}};

            from = c;

            for (String[] door : unclicked)
            {
                LayoutEditor to = throughDoor(from, door[0], new TileKey(door[1], 1, 1));

                opened.add(to);

                int[] still = new int[2];

                assertNotNull(aTrackSquareWithRoom(to, still), "precondition: no track square on " + door[1]);

                assertTrue(says(to, still, says), "the window the " + door[0] + "'s door opened from one nothing was"
                    + " clicked in does not say what a click does - a click handed on that nobody made (RSA45-C2)");

                from = to;
            }
        }
        finally
        {
            for (LayoutEditor open : opened)
            {
                if (open != null)
                {
                    final LayoutEditor closing = open;

                    SwingUtilities.invokeAndWait(() -> { if (closing.isDisplayable()) closing.dispose(); });
                }
            }

            settleTheEditor();

            // Edit as every editor closed leaves it, whatever stopped this claim part way
            SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));

            // THE CLASS'S EDITOR BACK, as setUpClass built it
            editor = anAutonomyEditor();

            settleTheEditor();
        }
    }

    /**
     * While an editor window is open the main window is not kept on top of it, even when the editor switches page in
     * place, and closing the editor puts the operator's setting back (Adam: "when opening the autonomy editor,
     * temporarily turn off 'always on top' in the main window, then restore it ... seems to have regressed").
     *
     * MUTATION: let the refresh apply the setting whatever is open, or not apply it when the editor goes.
     */
    @Test(timeOut = 300000)
    public void testTheMainWindowStaysBelowAnOpenEditor() throws Exception
    {
        final String key = Preference.ALWAYS_ON_TOP.key;
        final String was = TrainControlUI.getPrefs().get(key, null);
        final boolean onTopWas = ui.isAlwaysOnTop();

        final java.lang.reflect.Field itemField = Reflect.field(TrainControlUI.class, "windowAlwaysOnTopMenuItem");

        final javax.swing.JCheckBoxMenuItem item = (javax.swing.JCheckBoxMenuItem) itemField.get(ui);
        final boolean tickedWas = item.isSelected();

        final LayoutEditor first = editor;

        SwingUtilities.invokeAndWait(() -> first.dispose());
        SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));

        LayoutEditor a = null;

        try
        {
            // THE OPERATOR WANTS IT ON TOP, said as he says it: the Window menu's tick, which the closing paths read back into
            // the setting.  Set, never toggled.
            SwingUtilities.invokeAndWait(() -> { if (!item.isSelected()) item.doClick(); });

            assertTrue(TrainControlUI.getPrefs().getBoolean(key, false), "precondition: ticking the menu item did not set the setting");

            SwingUtilities.invokeAndWait(() -> ui.setAlwaysOnTop(true));

            a = openedBy(() -> ui.editorWindows().openAutonomyEditor(new TileKey(PAGE, 1, 1)), null);

            assertFalse(ui.isAlwaysOnTop(), "precondition: opening the autonomy editor left the main window on top of it");

            // A PAGE SWITCH IN PLACE, nothing unsaved
            assertFalse(unsaved(a), "precondition: the editor has unsaved work, so leaving the page would ask on the screen");

            java.lang.reflect.Method leave =
                Reflect.method(LayoutEditor.class, "leaveFor", String.class, boolean.class);

            final LayoutEditor switching = a;

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    leave.invoke(switching, OTHER_PAGE, true);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            settleTheEditor();

            assertTrue(a.isDisplayable(), "precondition: the page switch closed the window, so it was not a switch in place");

            assertFalse(ui.isAlwaysOnTop(), "after a page switch inside the editor the main window is kept on top of it"
                + " again - the editor's own refresh put the setting back with the editor still open");

            // CLOSED BY THE USER: the setting back
            closeAsTheUserDoes(a);

            // WAITED FOR, NOT SLEPT FOR: the restore is posted work (`dispose` and the Window menu's posted
            // `autonomyEditorClosed` both apply it), and a fixed settle is a guess about a loaded event thread.  The
            // wait is on the event thread that owns the flag, with a deadline long enough that only a restore that
            // never comes fails.  The two claims above need the flag to STAY down and cannot be waited for.
            assertTrue(alwaysOnTopWithin(true, 30000), "after the editor closed, the main window is not put back on top as the"
                + " operator's setting asks");
        }
        finally
        {
            if (a != null)
            {
                final LayoutEditor closing = a;

                SwingUtilities.invokeAndWait(() -> { if (closing.isDisplayable()) closing.dispose(); });
            }

            settleTheEditor();

            SwingUtilities.invokeAndWait(() -> item.setSelected(tickedWas));

            if (was == null) TrainControlUI.getPrefs().remove(key);
            else TrainControlUI.getPrefs().put(key, was);

            SwingUtilities.invokeAndWait(() -> ui.setAlwaysOnTop(onTopWas));

            SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));

            editor = anAutonomyEditor();

            settleTheEditor();
        }
    }

    /** The other page of the frozen railway, for a switch in place. */
    private static final String OTHER_PAGE = "2 - Bottom";

    /**
     * The editor one of the editor's own reopenings opens: a finding or guard notice on another page, or a link's other
     * end, each closing its window and having the main window open another.
     *
     * @param from the window the door is in, with nothing unsaved
     * @param door "finding", "notice" or "link"
     * @param tile the square it goes to
     * @return the editor opened
     */
    private static LayoutEditor throughDoor(LayoutEditor from, String door, TileKey tile) throws Exception
    {
        // NOTHING UNSAVED, so the link's door asks nothing on the screen
        assertFalse(unsaved(from), "precondition: the editor has unsaved work, so the " + door + "'s door would ask on the"
            + " screen");

        Runnable opening;

        if ("finding".equals(door))
        {
            java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "onJumpToPage");

            @SuppressWarnings("unchecked")
            final java.util.function.Consumer<TileKey> toPage =
                (java.util.function.Consumer<TileKey>) field.get(AutonomyEditorPanel.of(from));

            opening = () -> toPage.accept(tile);
        }
        else if ("notice".equals(door))
        {
            java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "onJumpToNotice");

            @SuppressWarnings("unchecked")
            final java.util.function.BiConsumer<TileKey, List<TileKey>> toNotice =
                (java.util.function.BiConsumer<TileKey, List<TileKey>>) field.get(AutonomyEditorPanel.of(from));

            opening = () -> toNotice.accept(tile, new ArrayList<TileKey>());
        }
        else
        {
            assertEquals(door, "link", "precondition: no such door");

            opening = () -> from.jumpToSquare(tile);
        }

        LayoutEditor opened = openedBy(opening, from);

        assertFalse(from.isDisplayable(), "precondition: the " + door + "'s door did not close the window it left");

        return opened;
    }

    /**
     * The autonomy editor the main window shows after an opening, waited for until it is a new window in autonomy mode.
     *
     * @param opening what opens it, run on the event thread
     * @param not the editor it must not be, or null
     * @return the editor
     */
    private static LayoutEditor openedBy(Runnable opening, LayoutEditor not) throws Exception
    {
        // NOT WITH EDIT GRAY: the main window answers that with a dialog that waits on the screen
        java.lang.reflect.Field button = Reflect.field(TrainControlUI.class, "editLayoutButton");

        final boolean[] live = new boolean[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                live[0] = ((javax.swing.JButton) button.get(ui)).isEnabled();
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        if (not == null || !not.isDisplayable())
        {
            assertTrue(live[0], "precondition: the main window's Edit is grey, so an editor would be refused with a dialog");
        }

        SwingUtilities.invokeAndWait(opening);

        java.lang.reflect.Field shown = Reflect.field(TrainControlUI.class, "openEditor");

        long until = System.currentTimeMillis() + 20000;

        while (System.currentTimeMillis() < until)
        {
            settleTheEditor();

            Object open = shown.get(ui);

            if (open instanceof LayoutEditor && open != not && ((LayoutEditor) open).isDisplayable()
                && ((LayoutEditor) open).isAutonomyMode() && gridOf((LayoutEditor) open) != null)
            {
                return (LayoutEditor) open;
            }
        }

        Object open = shown.get(ui);

        java.lang.reflect.Field onItsWay = Reflect.field(TrainControlUI.class, "editorOnItsWay");

        StringBuilder windows = new StringBuilder();

        for (java.awt.Window w : java.awt.Window.getWindows())
        {
            if (w.isDisplayable()) windows.append(w.getClass().getSimpleName()).append(w.isShowing() ? "(showing) " : " ");
        }

        throw new AssertionError("precondition: no autonomy editor was opened - the window's editor " + open
            + (open instanceof LayoutEditor ? " displayable " + ((LayoutEditor) open).isDisplayable() + " autonomy "
                + ((LayoutEditor) open).isAutonomyMode() : "")
            + "; on its way " + onItsWay.get(ui) + "; windows " + windows + "; the log: " + logTop());
    }

    /** Whether an editor holds autonomy work its Save has not written. */
    private static boolean unsaved(LayoutEditor on) throws Exception
    {
        java.lang.reflect.Method asked = Reflect.method(LayoutEditor.class, "hasUnsavedAutonomyWork");

        final boolean[] out = new boolean[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                out[0] = (Boolean) asked.invoke(on);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        return out[0];
    }

    /**
     * Closes an autonomy editor as its X does, after making sure it has nothing unsaved - so the close asks nothing on the
     * screen, and the main window is told, as a bare dispose does not tell it.
     */
    private static void closeAsTheUserDoes(LayoutEditor on) throws Exception
    {
        if (on == null || !on.isDisplayable()) return;

        assertFalse(unsaved(on), "precondition: the editor has unsaved work, so its X would ask on the screen");

        SwingUtilities.invokeAndWait(() -> on.dispatchEvent(
            new java.awt.event.WindowEvent(on, java.awt.event.WindowEvent.WINDOW_CLOSING)));

        settleTheEditor();
    }

    /** The newest lines of the main window's log, for a failure to say what went wrong. */
    private static String logTop() throws Exception
    {
        String text = ((org.traincontrol.gui.app.LogPanel) Reflect.get(TrainControlUI.class, ui, "logView")).text();

        return text.substring(0, Math.min(1500, text.length()));
    }

    /** Whether the track square at these coordinates says what a click does, the pointer moved over it. */
    private static boolean says(LayoutEditor on, int[] at, String line) throws Exception
    {
        final String[] tip = new String[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                org.traincontrol.gui.layout.LayoutLabel square = gridOf(on).getValueAt(at[0], at[1]);

                on.receiveMoveEvent(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_MOVED,
                    System.currentTimeMillis(), 0, 1, 1, 0, false), square);

                tip[0] = square.getToolTipText();
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        return String.valueOf(tip[0]).contains(line);
    }

    /** A blank square of an editor's grid. */
    private static int[] blankSquare(LayoutEditor on) throws ReflectiveOperationException
    {
        org.traincontrol.gui.layout.LayoutGrid grid = gridOf(on);

        for (int y = 0; y < 20; y++)
        {
            for (int x = 0; x < 20; x++)
            {
                org.traincontrol.gui.layout.LayoutLabel here = grid.getValueAt(x, y);

                if (here != null && !here.isSpacer() && here.getComponent() == null) return new int[] {x, y};
            }
        }

        throw new AssertionError("precondition: no blank square");
    }

    /**
     * An undo's redraw keeps the selection's grip and the pointer's blue outline: Control+Z is pressed with the mouse
     * still, so the redraw must not end with a pass that leaves only the picked squares' yellow.
     *
     * MUTATION: end the redraw with the border pass alone again.
     */
    @Test
    public void testAnUndoKeepsTheGripAndThePointersOutline() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final int[] at = new int[2];

            final org.traincontrol.gui.layout.LayoutLabel[] squares = aTrackSquareWithRoom(track, at);

            assertNotNull(squares, "precondition: no track square on " + PAGE);

            java.lang.reflect.Field gridField = Reflect.field(LayoutEditor.class, "grid");

            // SOMETHING TO UNDO
            SwingUtilities.invokeAndWait(() -> track.rotate(squares[0]));

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            // TWO SQUARES PICKED, AND THE POINTER OVER A THIRD - on the grid as it now stands
            final int x = at[0];
            final int y = at[1];

            twoPickedAndAHoverBelow(track, gridField, x, y);

            assertTrue(gripIsDrawn(gridField, track) && wearsTheHover(track, squareAt(gridField, track, x, y + 1)),
                "precondition: before the undo the selection's grip or the pointer's outline is not drawn");

            // CONTROL+Z, with the pointer where it was
            SwingUtilities.invokeAndWait(() -> track.undo());

            for (int i = 0; i < 20; i++) SwingUtilities.invokeAndWait(() -> { });

            assertTrue(gripIsDrawn(gridField, track), "after an undo the picked squares lost the grip that moves them,"
                + " though it still moves them (RSA43-C4)");

            assertTrue(wearsTheHover(track, squareAt(gridField, track, x, y + 1)), "after an undo the square the pointer"
                + " is still over lost its blue outline (RSA43-C4)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /** The pointer over this square, wherever a redraw puts it, as the editor asks after each (OB-628). */
    private static void keepThePointerOn(final LayoutEditor editor, final int x, final int y) throws Exception
    {
        Reflect.set(LayoutEditor.class, editor, "pointerOver", (java.util.function.Function<javax.swing.JPanel, java.awt.Point>)
            squares -> Components.onTheEventThread(() ->
            {
                java.awt.Point at = gridOf(editor).getValueAt(x, y).getLocation();
                at.translate(5, 5);
                return at;
            }));
    }

    /** Picks the squares at x,y and x+1,y with Shift, puts the pointer over the one below x,y, and lets the events run. */
    private static void twoPickedAndAHoverBelow(final LayoutEditor editor, final java.lang.reflect.Field gridField,
        final int x, final int y) throws Exception
    {
        keepThePointerOn(editor, x, y + 1);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                org.traincontrol.gui.layout.LayoutGrid grid = (org.traincontrol.gui.layout.LayoutGrid) gridField.get(editor);

                for (int dx = 0; dx < 2; dx++)
                {
                    org.traincontrol.gui.layout.LayoutLabel square = grid.getValueAt(x + dx, y);

                    editor.receiveClickEvent(new java.awt.event.MouseEvent(square,
                        java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                        java.awt.event.InputEvent.SHIFT_DOWN_MASK | java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 1, 1, 1,
                        false, java.awt.event.MouseEvent.BUTTON1), square);
                }

                org.traincontrol.gui.layout.LayoutLabel over = grid.getValueAt(x, y + 1);

                editor.receiveMoveEvent(new java.awt.event.MouseEvent(over, java.awt.event.MouseEvent.MOUSE_MOVED,
                    System.currentTimeMillis(), 0, 1, 1, 0, false), over);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** The label the editor's grid holds now at a square. */
    private static javax.swing.JLabel squareAt(java.lang.reflect.Field gridField, LayoutEditor editor, int x, int y)
        throws Exception
    {
        final javax.swing.JLabel[] out = new javax.swing.JLabel[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                out[0] = ((org.traincontrol.gui.layout.LayoutGrid) gridField.get(editor)).getValueAt(x, y);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        return out[0];
    }

    /** Whether any square of the editor's grid wears the selection's grip. */
    private static boolean gripIsDrawn(java.lang.reflect.Field gridField, LayoutEditor editor) throws Exception
    {
        final boolean[] out = new boolean[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                for (java.awt.Component c : ((org.traincontrol.gui.layout.LayoutGrid) gridField.get(editor)).getContainer().getComponents())
                {
                    if (c instanceof javax.swing.JLabel && ((javax.swing.JLabel) c).getBorder() != null
                        && ((javax.swing.JLabel) c).getBorder().getClass().getName().endsWith("SelectionGrip")) out[0] = true;
                }
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        return out[0];
    }

    /**
     * A box Escape dropped and released on its own square after the pointer moved with the button down leaves that
     * square's next click alone: AWT makes no click of a press and release with movement between, so the click set
     * aside must be forgotten there.  Control+M, a press, the pointer moved (once within the square, once out two
     * squares and back), Escape, release, then a LEFT click (only the next left click is set aside): the tile is picked
     * up.  Each step in one event, so a real pointer cannot move the hover between steps.
     *
     * MUTATION: keep the click to ignore past a release after the pointer moved.
     */
    @Test
    public void testAPressThatMovedLeavesTheNextClickAlone() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final int[] at = new int[2];

            final org.traincontrol.gui.layout.LayoutLabel[] squares = aTrackSquareWithRoom(track, at);

            assertNotNull(squares, "precondition: no track square with a square two to its right on " + PAGE);

            // ESCAPE'S OWN ACTION: the key handler posts it, and this is all one event
            final java.lang.reflect.Method key = Reflect.method(LayoutEditor.class, "escapePressed");

            final java.lang.reflect.Field ignoring = Reflect.field(LayoutEditor.class, "clickToIgnore");

            for (final boolean outAndBack : new boolean[] {false, true})
            {
                final org.traincontrol.gui.layout.LayoutLabel from = gridOf(track).getValueAt(at[0], at[1]);

                final org.traincontrol.gui.layout.LayoutLabel to = gridOf(track).getValueAt(at[0] + 2, at[1]);

                final Object[] escaped = new Object[2];

                SwingUtilities.invokeAndWait(() ->
                {
                    try
                    {
                        int held = java.awt.event.InputEvent.BUTTON1_DOWN_MASK;

                        track.setSelectMode(true);
                        track.receiveMoveEvent(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_MOVED,
                            System.currentTimeMillis(), 0, 1, 1, 0, false), from);
                        track.beginDrag(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_PRESSED,
                            System.currentTimeMillis(), held, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), from);

                        if (outAndBack)
                        {
                            track.receiveMoveEvent(new java.awt.event.MouseEvent(to,
                                java.awt.event.MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 1, 1, 0, false), to);
                            track.updateDrag(new java.awt.event.MouseEvent(from,
                                java.awt.event.MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), held, 65, 1, 0, false),
                                from);
                            track.receiveMoveEvent(new java.awt.event.MouseEvent(from,
                                java.awt.event.MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 1, 1, 0, false),
                                from);
                        }

                        // THE POINTER MOVED: a drag event within the square
                        track.updateDrag(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            System.currentTimeMillis(), held, 2, 1, 0, false), from);

                        key.invoke(track);

                        escaped[0] = ignoring.get(track);

                        // THE RELEASE, on the square pressed - AWT makes no click of it
                        track.endDrag(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_RELEASED,
                            System.currentTimeMillis(), 0, 2, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), from);

                        // A LEFT CLICK there, which picks the tile up
                        track.receiveClickEvent(new java.awt.event.MouseEvent(from,
                            java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 2, 1, 1, false,
                            java.awt.event.MouseEvent.BUTTON1), from);

                        escaped[1] = track.hasToolFlag();
                    }
                    catch (ReflectiveOperationException e)
                    {
                        throw new IllegalStateException(e);
                    }
                });

                for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

                // THE TILE LET GO OF
                if (Boolean.TRUE.equals(escaped[1])) escape(track);

                assertTrue(escaped[0] == from, "precondition: Escape did not set the box's click aside" + (outAndBack
                    ? " after the drag out and back" : ""));

                assertEquals(escaped[1], Boolean.TRUE, "a left click on the square of a dropped box, released there after the"
                    + " pointer moved" + (outAndBack ? " out and back" : " within it") + ", was swallowed - the tile was not"
                    + " picked up (RSA36-C1)");
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * Only the release's own left click is ignored: any other click that comes first acts and takes the record with it.
     * Control+M, a still press, Escape, release, then a middle and a left click in one event: the tile turns, and is
     * picked up.
     *
     * MUTATION: ignore a click of any button again, or keep the record past a click that was not the one set aside.
     */
    @Test
    public void testOnlyTheReleasesOwnClickIsIgnored() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final int[] at = new int[2];

            final org.traincontrol.gui.layout.LayoutLabel[] squares = aTrackSquareWithRoom(track, at);

            assertNotNull(squares, "precondition: no track square with a square two to its right on " + PAGE);

            final org.traincontrol.gui.layout.LayoutLabel from = squares[0];

            final int turnedWas = from.getComponent().getOrientation();

            // ESCAPE'S OWN ACTION: the key handler posts it, and this is all one event
            final java.lang.reflect.Method key = Reflect.method(LayoutEditor.class, "escapePressed");

            final java.lang.reflect.Field ignoring = Reflect.field(LayoutEditor.class, "clickToIgnore");

            final Object[] read = new Object[3];

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    int held = java.awt.event.InputEvent.BUTTON1_DOWN_MASK;

                    track.setSelectMode(true);
                    track.receiveMoveEvent(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_MOVED,
                        System.currentTimeMillis(), 0, 1, 1, 0, false), from);
                    track.beginDrag(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(), held, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), from);

                    key.invoke(track);

                    // THE RELEASE, on the square pressed, the pointer held still: its click is the one set aside
                    track.endDrag(new java.awt.event.MouseEvent(from, java.awt.event.MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(), 0, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1), from);

                    read[0] = ignoring.get(track);

                    // A MIDDLE CLICK first - not that click
                    track.receiveClickEvent(new java.awt.event.MouseEvent(from,
                        java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 1, 1, 1, false,
                        java.awt.event.MouseEvent.BUTTON2), from);

                    // AND A LEFT CLICK, which picks the tile up
                    track.receiveClickEvent(new java.awt.event.MouseEvent(from,
                        java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 1, 1, 1, false,
                        java.awt.event.MouseEvent.BUTTON1), from);

                    read[2] = track.hasToolFlag();
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

            // THE TILE LET GO OF, then read, and turned back
            if (Boolean.TRUE.equals(read[2])) escape(track);

            org.traincontrol.base.LayoutDiagramComponent now = gridOf(track).getValueAt(at[0], at[1]).getComponent();

            boolean turned = now != null && now.getOrientation() != turnedWas;

            turnBack(track, at, turnedWas);

            assertTrue(read[0] == from, "precondition: a release held still did not keep the box's click aside");

            assertTrue(turned, "a middle click after a dropped box's release was"
                + " swallowed - only the release's own left click is set aside (RSA36-C1)");

            assertEquals(read[2], Boolean.TRUE, "the left click after a middle click on a dropped box's square was swallowed"
                + " - the record outlived the click that was not it (RSA36-C1)");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /**
     * A palette piece held across a page switch leaves the palette's red outline behind: the switch drops the tool, so
     * the palette must not go on showing it armed.
     *
     * MUTATION: let a switch drop the tool without the palette's outline again.
     */
    @Test
    public void testAPageSwitchTakesTheArmedPiecesOutline() throws Exception
    {
        String other = null;

        for (String name : model.getLayoutList()) if (other == null && !PAGE.equals(name)) other = name;

        if (other == null) throw new AssertionError("the snapshot has one page only");

        final String to = other;

        final LayoutEditor track = aTrackEditor();

        try
        {
            settleTheEditor();

            final String red = highlightKey(editorColour("NEW_COMPONENT_BORDER_ACTIVE_COLOR").getRGB());

            final org.traincontrol.gui.layout.LayoutLabel piece = aPalettePiece(track);

            clickOn(track, piece, java.awt.event.MouseEvent.BUTTON1);

            assertTrue(track.hasToolFlag() && keyOf(track, piece).startsWith(red), "precondition: the palette piece"
                + " was not picked up and outlined: " + keyOf(track, piece));

            final java.lang.reflect.Method arrive =
                Reflect.method(LayoutEditor.class, "arriveAt", String.class, boolean.class);

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    arrive.invoke(track, to, false);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            settleTheEditor();

            assertFalse(track.hasToolFlag(), "precondition: the switch did not drop the tool");

            java.lang.reflect.Field paletteField = Reflect.field(LayoutEditor.class, "newComponents");

            for (java.awt.Component c : ((java.awt.Container) paletteField.get(track)).getComponents())
            {
                assertFalse(c instanceof javax.swing.JLabel && keyOf(track, (javax.swing.JLabel) c).startsWith(red),
                    "after a switch dropped the tool, the palette still shows a piece armed (RSA35-C3)");
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /** The first piece of the editor's palette. */
    private static org.traincontrol.gui.layout.LayoutLabel aPalettePiece(LayoutEditor editor) throws ReflectiveOperationException
    {
        java.lang.reflect.Field paletteField = Reflect.field(LayoutEditor.class, "newComponents");

        for (java.awt.Component c : ((java.awt.Container) paletteField.get(editor)).getComponents())
        {
            if (c instanceof org.traincontrol.gui.layout.LayoutLabel) return (org.traincontrol.gui.layout.LayoutLabel) c;
        }

        throw new IllegalStateException("the palette has no piece");
    }

    private static LayoutEditor aTrackEditor() throws Exception
    {
        final LayoutEditor[] built = new LayoutEditor[1];

        SwingUtilities.invokeAndWait(() ->
        {
            built[0] = new LayoutEditor(page, 30, ui, 0);
            built[0].render();
        });

        return built[0];
    }

    private static LayoutEditor anAutonomyEditor() throws Exception
    {
        final LayoutEditor[] built = new LayoutEditor[1];

        SwingUtilities.invokeAndWait(() ->
        {
            built[0] = new LayoutEditor(page, 30, ui, 0);
            built[0].render();
            built[0].setAutonomyMode(ui.getAutonomySession());
        });

        return built[0];
    }

    /** Lets an editor just rendered finish its posted build. */
    private static void settleTheEditor() throws Exception
    {
        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });

        // OUT FROM UNDER THE REAL POINTER.  The editor windows these claims open are shown on the screen, and a pointer
        // resting where one appears is told it has arrived over a part nothing listens on, which takes a simulated
        // hover's outline off part way through a claim.  Off the screen, no real pointer reaches them.
        SwingUtilities.invokeAndWait(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof LayoutEditor && window.isShowing() && window.getX() > -5000) window.setLocation(-8000, -8000);
            }
        });

        Thread.sleep(500);

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /**
     * Whether the main window's always-on-top flag reaches the value asked for within a deadline, polled on the event
     * thread (the flag is set by posted work of unknown delay).
     *
     * @param wanted the value the flag should have
     * @param millis the longest to wait for it
     * @return whether the flag had the value when last read
     */
    private static boolean alwaysOnTopWithin(boolean wanted, long millis) throws Exception
    {
        final boolean[] now = new boolean[1];

        long until = System.currentTimeMillis() + millis;

        while (true)
        {
            SwingUtilities.invokeAndWait(() -> now[0] = ui.isAlwaysOnTop());

            if (now[0] == wanted || System.currentTimeMillis() >= until) return now[0] == wanted;

            Thread.sleep(50);
        }
    }

    /** Closes a right-click menu as Swing tells the editor it has closed, and lets what that posts run. */
    private static void closeTheMenu(final javax.swing.JPopupMenu menu) throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            for (javax.swing.event.PopupMenuListener heard : menu.getPopupMenuListeners())
            {
                if (heard.getClass().getName().startsWith(LayoutEditor.class.getName()))
                {
                    heard.popupMenuWillBecomeInvisible(new javax.swing.event.PopupMenuEvent(menu));
                }
            }
        });

        for (int i = 0; i < 10; i++) SwingUtilities.invokeAndWait(() -> { });
    }

    /** The color the track editor draws one of its borders in, asked of the editor's own constant. */
    private static java.awt.Color editorColour(String constant)
    {
        return support.ProgramConstants.colour(LayoutEditor.class, constant);
    }

    /** How the editor's record of a square's border begins when the border is a highlight of this color. */
    private static String highlightKey(int rgb)
    {
        return support.ProgramConstants.get(LayoutEditor.class, "HIGHLIGHT_KEY_PREFIX") + Integer.toString(rgb) + ":";
    }

    /** Whether a square wears the hover outline (`COMPONENT_BORDER_HOVERED_COLOR`), read from the editor's own record of what each square wears. */
    private static boolean wearsTheHover(LayoutEditor editor, javax.swing.JLabel square) throws ReflectiveOperationException
    {
        Object key = ((java.util.Map<?, ?>) Reflect.get(LayoutEditor.class, editor, "borderState")).get(square);

        return key != null && key.toString().startsWith(highlightKey(editorColour("COMPONENT_BORDER_HOVERED_COLOR").getRGB()));
    }

    /** Whether a square wears the track editor's picked-up outline (`COMPONENT_BORDER_COPIED_COLOR`). */
    private static boolean wearsTheOutline(javax.swing.JLabel square)
    {
        javax.swing.border.Border border = square.getBorder();

        return border instanceof javax.swing.border.LineBorder
            && editorColour("COMPONENT_BORDER_COPIED_COLOR").equals(((javax.swing.border.LineBorder) border).getLineColor());
    }

    /**
     * Control+O opens Station Settings on the square under the pointer (FR-111); with the pointer off the diagram and
     * no finding chosen it does nothing.
     *
     * MUTATION: drop the `over != null` branch from the key's handler in `LayoutEditor`.
     */
    @Test
    public void testControlOOpensTheSquareUnderThePointer() throws Exception
    {
        final TileKey station = aStationOnThePage();

        final AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

        final java.lang.reflect.Method pressed =
            Reflect.method(LayoutEditor.class, "formKeyPressed", java.awt.event.KeyEvent.class);

        final Runnable controlO = () ->
        {
            try
            {
                pressed.invoke(editor, new java.awt.event.KeyEvent(editor, java.awt.event.KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(), java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_O, 'o'));
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        };

        SwingUtilities.invokeAndWait(() -> { panel.closeStationWindows(); controlO.run(); });

        SwingUtilities.invokeAndWait(() -> { });

        assertNull(panel.stationSettingsWindow(), "with the pointer off the diagram and no finding, Control+O opened a window");

        final org.traincontrol.gui.layout.LayoutLabel square = gridOf(editor).getValueAt(station.getX(), station.getY());

        // In one step: the real pointer moving moves the hover
        SwingUtilities.invokeAndWait(() ->
        {
            editor.receiveMoveEvent(new java.awt.event.MouseEvent(square, java.awt.event.MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, 1, 1, 0, false), square);

            controlO.run();
        });

        // The handler runs in an invokeLater of its own
        SwingUtilities.invokeAndWait(() -> { });

        assertNotNull(panel.stationSettingsWindow(), "Control+O over a station opened no window");

        assertEquals(panel.stationSettingsWindow().squareForTest(), station, "Control+O opened another square's window");

        SwingUtilities.invokeAndWait(panel::closeStationWindows);
    }

    /**
     * A station's right-click menu shows Control+E, Control+O and Control+N on the items they do, and its window
     * names Control+S and Control+H on the controls they do.
     */
    @Test
    public void testTheStationMenuNamesItsKeys() throws Exception
    {
        final TileKey station = aStationOnThePage();

        final List<javax.swing.JMenuItem> items = new ArrayList<>();

        SwingUtilities.invokeAndWait(() ->
        {
            javax.swing.JPopupMenu menu = AutonomyEditorPanel.of(editor).buildTileMenu(station,
                page.getComponent(station.getX(), station.getY()));

            collect(menu.getSubElements(), items);
        });

        assertTrue(items.size() > 0, "precondition: the station's menu came back empty");

        javax.swing.JMenuItem length = byText(items, I18n.t("autosetup.ui.menuSetLength"));

        assertNotNull(length, "precondition: " + station + " offers no Segment Length item");

        assertEquals(length.getAccelerator(), LayoutEditor.LENGTH_KEY,
            "Segment Length does not show Control+E. Adam, OB-214: \"Set Segment Length needs a tooltip"
            + " that says Control+E\"");

        javax.swing.JMenuItem settings = byText(items, I18n.t("autosetup.ui.menuStationSettings"));

        assertNotNull(settings, "precondition: " + station + " offers no Station Settings item");

        assertEquals(settings.getAccelerator(), LayoutEditor.SETTINGS_KEY,
            "Station Settings does not show Control+O, the key that opens it");

        org.traincontrol.gui.autonomyeditor.StationSettingsWindow window =
            support.StationDoors.open(AutonomyEditorPanel.of(editor), station);

        assertEquals(support.StationDoors.part(window, "station.name", javax.swing.JTextField.class).getToolTipText(),
            AutonomyEditorPanel.SHORTCUT_NAME, "the Name field does not say Control+S, the key that names the square under"
            + " the pointer");

        assertEquals(support.StationDoors.part(window, "station.home", javax.swing.JComboBox.class).getToolTipText(),
            AutonomyEditorPanel.SHORTCUT_HOME, "the Home Locomotive list does not say Control+H");

        support.StationDoors.close(window);

        // AND CONTROL+N, on the item that shows a station's name on a square (FR-086, Adam on MT-397: "let's add a hotkey
        // for 'show station name here' too").  Its tooltip says what a caption is, and keeps saying it.
        javax.swing.JMenuItem showHere = null;

        for (javax.swing.JMenuItem item : items)
        {
            String text = item.getText();

            if (text != null && (text.equals(I18n.t("autosetup.ui.menuShowStationHere"))
                || text.equals(I18n.t("autosetup.ui.menuShowStationHereNamed"))
                || text.equals(I18n.t("autosetup.ui.menuStationShowsItself"))))
            {
                showHere = item;
            }
        }

        assertNotNull(showHere, "precondition: " + station + " offers no Show a Station Name Here item");

        assertEquals(showHere.getAccelerator(), LayoutEditor.STATION_KEY,
            "Show a Station Name Here does not show Control+N");

        assertNotNull(showHere.getToolTipText(), "Show a Station Name Here lost the sentence that says what a caption is");
    }

    /**
     * The Track Lengths toggle names Control+G, as the three toggles beside it name theirs.
     */
    @Test
    public void testTheTrackLengthsToggleNamesItsKey() throws Exception
    {
        java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "showLengths");

        final javax.swing.JCheckBox toggle = (javax.swing.JCheckBox) field.get(AutonomyEditorPanel.of(editor));

        final String[] tip = new String[1];

        SwingUtilities.invokeAndWait(() -> tip[0] = toggle.getToolTipText());

        assertTrue(tip[0] != null && tip[0].contains(AutonomyEditorPanel.SHORTCUT_LENGTHS),
            "the Track Lengths toggle does not say Control+G: " + tip[0]);
    }

    private static TileKey aStationOnThePage()
    {
        for (TileKey tile : session.getStore().getNamedTiles())
        {
            if (PAGE.equals(tile.getPage()) && session.getStore().isStation(tile)
                && page.getComponent(tile.getX(), tile.getY()) != null)
            {
                return tile;
            }
        }

        throw new AssertionError("no station on " + PAGE);
    }

    private static void collect(javax.swing.MenuElement[] elements, List<javax.swing.JMenuItem> into)
    {
        for (javax.swing.MenuElement element : elements)
        {
            if (element instanceof javax.swing.JMenuItem) into.add((javax.swing.JMenuItem) element);

            collect(element.getSubElements(), into);
        }
    }

    private static javax.swing.JMenuItem byText(List<javax.swing.JMenuItem> items, String text)
    {
        for (javax.swing.JMenuItem item : items)
        {
            if (text.equals(item.getText())) return item;
        }

        return null;
    }

    /**
     * The exit brings a minimized track editor back before it asks about its unsaved work (MT-703): a minimized window
     * hides the question it owns.
     *
     * MUTATION: ask without bringing the editor back, and this fails.
     */
    @Test
    public void testTheExitBringsAMinimisedEditorBackBeforeItAsks() throws Exception
    {
        final LayoutEditor track = aTrackEditor();

        final Thread[] answering = new Thread[1];

        final java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();

        try
        {
            settleTheEditor();

            // SOMETHING UNSAVED, so the exit asks
            final org.traincontrol.gui.layout.LayoutLabel[] squares = aTrackSquareWithRoom(track, new int[2]);

            assertNotNull(squares, "precondition: the page has no track square to turn");

            SwingUtilities.invokeAndWait(() -> track.rotate(squares[0]));

            final boolean[] canUndo = new boolean[1];

            SwingUtilities.invokeAndWait(() -> canUndo[0] = track.canUndo());

            assertTrue(canUndo[0], "precondition: turning a square left the editor nothing unsaved to ask about");

            SwingUtilities.invokeAndWait(() -> track.setExtendedState(java.awt.Frame.ICONIFIED));

            long until = System.currentTimeMillis() + 5000;

            while ((track.getExtendedState() & java.awt.Frame.ICONIFIED) == 0 && System.currentTimeMillis() < until)
            {
                Thread.sleep(50);
            }

            assertTrue((track.getExtendedState() & java.awt.Frame.ICONIFIED) != 0, "precondition: the editor would"
                + " not minimise");

            // THE QUESTION, answered Discard - the editor read while it shows; and closed unanswered if it never shows
            // as a button can be pressed on, so a question nobody can see fails this rather than hanging it
            final String discard = I18n.t("layout.ui.switchDiscard");

            final java.util.concurrent.atomic.AtomicReference<String> seen = new java.util.concurrent.atomic.AtomicReference<>();

            final java.util.concurrent.atomic.AtomicReference<java.awt.Window> owner =
                new java.util.concurrent.atomic.AtomicReference<>();

            answering[0] = new Thread(() ->
            {
                long giveUp = System.currentTimeMillis() + 10000;

                while (!stop.get())
                {
                    for (java.awt.Window w : java.awt.Window.getWindows())
                    {
                        // ANY OWNER: a question owned elsewhere is answered too, and its owner read, rather than left
                        // to hang the exit
                        if (!(w instanceof javax.swing.JDialog) || !w.isVisible()) continue;

                        if (System.currentTimeMillis() > giveUp)
                        {
                            SwingUtilities.invokeLater(w::dispose);

                            continue;
                        }

                        javax.swing.AbstractButton button = buttonIn(w, discard);

                        if (button == null) continue;

                        if (seen.compareAndSet(null, (track.getExtendedState() & java.awt.Frame.ICONIFIED) != 0
                            ? "minimised" : "shown"))
                        {
                            owner.set(w.getOwner());
                        }

                        SwingUtilities.invokeLater(button::doClick);
                    }

                    try
                    {
                        Thread.sleep(50);
                    }
                    catch (InterruptedException e)
                    {
                        return;
                    }
                }
            }, "the exit's question");

            answering[0].setDaemon(true);
            answering[0].start();

            final boolean[] may = new boolean[1];

            SwingUtilities.invokeAndWait(() -> may[0] = track.maySettleBeforeExit());

            assertNotNull(seen.get(), "precondition: the exit did not ask about the turned square");

            assertTrue(may[0], "precondition: Discard did not let the exit go on");

            assertTrue(owner.get() == track, "the exit's question about the editor's unsaved work is owned by "
                + owner.get() + ", not by the editor");

            assertEquals(seen.get(), "shown", "the exit asked about the editor's unsaved work while the editor was still"
                + " minimised - where the question it owns cannot be seen");
        }
        finally
        {
            stop.set(true);

            if (answering[0] != null) answering[0].join(2000);

            SwingUtilities.invokeAndWait(() -> track.dispose());
        }
    }

    /** The button of that text in a window, or null. */
    private static javax.swing.AbstractButton buttonIn(java.awt.Container in, String text)
    {
        for (java.awt.Component child : in.getComponents())
        {
            if (child instanceof javax.swing.AbstractButton && text.equals(((javax.swing.AbstractButton) child).getText()))
            {
                return (javax.swing.AbstractButton) child;
            }

            if (child instanceof java.awt.Container)
            {
                javax.swing.AbstractButton found = buttonIn((java.awt.Container) child, text);

                if (found != null) return found;
            }
        }

        return null;
    }
}
