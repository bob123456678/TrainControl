package ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.SwingUtilities;
import javax.swing.border.LineBorder;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.JTextComponent;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.AddressLabel;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.EditorWindow.Outline;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.MainWindow;
import support.PageWindow;
import support.StationDoors;

/**
 * The autonomy editor's keyboard shortcuts are named where their actions are offered (OB-214).  Asked of the real
 * menu, through `buildTileMenu` - the method the right-click calls - and of the item that carries each action rather
 * than of the menu as a whole, so a hint put on the wrong item fails.
 *
 * MUTATION: delete the `showShortcut` of `lengthItem` and the station menu's claim fails.
 *
 * @author Adam
 */
public class testTheEditorNamesItsShortcuts extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    /** The other page of the frozen railway, for a switch in place. */
    private static final String OTHER_PAGE = "2 - Bottom";

    private static LayoutDiagram page;
    private static boolean gridWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration, so there is no editor menu to open");

        page = frozen.pageOrFail(PAGE);
        frozen.pageOrFail(OTHER_PAGE);

        gridWas = LayoutGrid.showGrid();
        editor = anAutonomyEditor();
    }

    /**
     * After each claim, whatever failed in it: its editors closed, their edits to the railway's own page taken back and
     * the grid shown as it was, and the class's own editor opened again if the claim had put it away.
     */
    @AfterMethod(alwaysRun = true)
    public void closeTheClaimsEditors() throws Exception
    {
        if (editor == null) return;

        for (LayoutEditor left : EditorWindow.editors())
        {
            if (left == editor) continue;

            Components.run(() ->
            {
                if (LayoutGrid.showGrid() != gridWas) left.setShowGrid(gridWas);

                while (!left.isAutonomyMode() && left.canUndo()) left.undo();
            });
            Components.drain(20);
            Components.run(left::dispose);
        }

        if (editor.isDisplayable()) return;

        letTheMainWindowEdit();

        session = ui.getAutonomySession();
        editor = anAutonomyEditor();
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
        List<String> taking = new ArrayList<>();
        List<Component> asked = new ArrayList<>();

        Components.run(() -> controlsTakingTheKeyboard(editor, taking, asked));

        Component findings = AutonomyPanel.in(editor).getFindingsPanel().getViewport().getView();

        assertTrue(asked.contains(findings), "precondition: the findings list is not among the controls asked, so this asks"
            + " nothing about the control Adam clicked");

        assertTrue(taking.isEmpty(), "a control of the autonomy editor takes the keyboard when it is clicked, and the"
            + " editor's shortcuts stop until something gives it back (OB-200): " + taking);
    }

    /**
     * Collects every visible control in a container that a click would give the keyboard to, by its class and its
     * words.  Visible, not showing, so the answer does not depend on the window being on a screen.
     */
    private static void controlsTakingTheKeyboard(Container in, List<String> out, List<Component> asked)
    {
        for (Component c : in.getComponents())
        {
            if (!c.isVisible()) continue;

            boolean takesAClick = c instanceof JList || c instanceof JComboBox || c instanceof AbstractButton
                || c instanceof JSpinner || c instanceof JTable || c instanceof JTree || c instanceof JSlider
                || c instanceof JTextComponent;

            if (takesAClick) asked.add(c);

            // A control that never asks for the keyboard on a click (the notices' X, which Tab reaches) keeps the window's
            if (takesAClick && c.isFocusable()
                && !(c instanceof JComponent && !((JComponent) c).isRequestFocusEnabled()))
            {
                out.add(c.getClass().getSimpleName()
                    + (c instanceof AbstractButton ? " '" + ((AbstractButton) c).getText() + "'" : ""));
            }

            if (c instanceof Container) controlsTakingTheKeyboard((Container) c, out, asked);
        }
    }

    // ------------------------------------------------------------------------------------------------ the titles

    /**
     * A page switch in the autonomy editor never shows the track editor's title (MT-669): the title is the arriving
     * mode's from the start.
     *
     * MUTATION: set the track editor's title on the way into autonomy mode again, and this fails.
     */
    @Test
    public void testAPageSwitchShowsOnlyTheAutonomyEditorsTitle() throws Exception
    {
        LayoutEditor switched = anAutonomyEditor();
        List<String> titles = Collections.synchronizedList(new ArrayList<>());

        assertEquals(switched.getTitle(), autonomyTitle(PAGE), "precondition: the editor is not the autonomy editor on "
            + PAGE);

        switched.addPropertyChangeListener("title", e -> titles.add(String.valueOf(e.getNewValue())));

        EditorWindow.arriveAt(switched, OTHER_PAGE, true);
        settleTheEditor();

        assertEquals(switched.getTitle(), autonomyTitle(OTHER_PAGE), "precondition: the switch did not arrive in the"
            + " autonomy editor on " + OTHER_PAGE);

        assertFalse(titles.contains(trackTitle(OTHER_PAGE, null)), "switching the autonomy editor's page showed the track"
            + " editor's title on the way (MT-669): " + titles);

        // And the track editor's title as it reads with the configuration loaded (FR-127)
        if (ui.getActiveDiagramConfiguration() != null)
        {
            assertFalse(titles.contains(trackTitle(OTHER_PAGE, ui.getActiveDiagramConfiguration())), "switching the autonomy"
                + " editor's page showed the track editor's title, with the configuration, on the way (MT-669): " + titles);
        }
    }

    /**
     * Both editors' titles name the configuration that is loaded, beside the page, and follow it (FR-127).  Run last
     * (priority 1) because unloading rebuilds the session the other claims share.
     *
     * MUTATION: build the title from the page alone, leave a rename or an unload out of the places that set it again,
     * or name the autonomy editor's configuration by what is loaded and not what is chosen, and this fails.
     */
    @Test(priority = 1)
    public void testTheEditorTitlesNameTheLoadedConfiguration() throws Exception
    {
        // The start-up resume is posted behind the window's set-up
        Components.waitFor(() -> ui.getActiveDiagramConfiguration() != null, 15000);

        String first = ui.getActiveDiagramConfiguration();

        assertNotNull(first, "precondition: the start-up resume loaded no configuration, so there is none to name");

        // Stop Using Autonomy refuses while any editor is open, and the unload rebuilds the session this one was built on
        Components.run(editor::dispose);

        LayoutEditor autonomy = anAutonomyEditor();
        LayoutEditor track = aTrackEditor();

        // OPENED WITH IT LOADED: named from the start
        assertTitles(track, first, autonomy, first, "of editors opened with " + first + " loaded");

        // UNLOADED: the track editor's title is the page's alone, and the autonomy editor names what it edits
        unloadAutonomy(first);

        autonomy = anAutonomyEditor();
        track = aTrackEditor();

        assertTitles(track, null, autonomy, first, "after " + first + " was unloaded");

        // AN AUTONOMY EDITOR OPENED NOW, with it chosen and not loaded: it names what it edits from the start
        assertTitle(anAutonomyEditor(), first, autonomyTitle(PAGE, first), "the autonomy editor's title", "of an autonomy"
            + " editor opened with " + first + " chosen and not loaded");

        // LOADED again: the title names it
        loadConfiguration(first);
        assertTitles(track, first, autonomy, first, "after " + first + " was loaded");

        // SWITCHED to another configuration
        String other = "FR-127 Yard";

        ui.getAutonomySession().getStore().configurationFiles().createConfiguration(other, first, true);
        ui.getAutonomySession().save();
        loadConfiguration(other);

        assertTitles(track, other, autonomy, other, "after switching to " + other);

        // RENAMED while loaded, the way the Rename door does it
        String renamed = "FR-127 Siding";

        ui.getAutonomySession().getStore().configurationFiles().renameConfiguration(other, renamed);
        ui.getAutonomySession().save();
        Components.run(() -> ui.autonomySetupRenamed(other, renamed));
        settleTheEditor();

        assertTitles(track, renamed, autonomy, renamed, "after " + other + " was renamed");

        // UNLOADED again
        unloadAutonomy(renamed);
        assertTitles(aTrackEditor(), null, anAutonomyEditor(), renamed, "after autonomy was unloaded");
    }

    /** Stops using autonomy, the way the Autonomy menu does, with every editor closed first as it requires. */
    private static void unloadAutonomy(String stillChosen) throws Exception
    {
        EditorWindow.closeAll();

        boolean unloaded = Components.onTheEventThread(() -> ui.autonomyLifecycle().unloadAutonomy());

        settleTheEditor();

        assertTrue(unloaded, "precondition: Stop Using Autonomy was declined");
        assertNull(ui.getActiveDiagramConfiguration(), "precondition: a configuration is still loaded");
        assertEquals(ui.getAutonomySession().getStore().getActiveConfiguration(), stillChosen, "precondition: unloading"
            + " left a different configuration chosen than " + stillChosen);
    }

    /** Loads a configuration the way the Autonomy menu does. */
    private static void loadConfiguration(String name) throws Exception
    {
        Components.run(() -> ui.getAutonomyViewerPanel().load(name, false));
        settleTheEditor();

        assertEquals(ui.getActiveDiagramConfiguration(), name, "precondition: " + name + " did not load");
    }

    /** What the two editors' titles say: the track editor names the configuration loaded, the autonomy editor the chosen one. */
    private static void assertTitles(LayoutEditor track, String loaded, LayoutEditor autonomy, String chosen, String when)
    {
        assertTrue(autonomy.isAutonomyMode(), "precondition: the second editor is not the autonomy editor");

        assertTitle(track, loaded, trackTitle(PAGE, loaded), "the track editor's title", when);
        assertTitle(autonomy, chosen, autonomyTitle(PAGE, chosen), "the autonomy editor's title", when);
    }

    private static void assertTitle(LayoutEditor on, String configuration, String expected, String whose, String when)
    {
        String title = on.getTitle();

        // The page taken out first: a configuration called "Main" is in every title of the page "1 - Main"
        if (configuration != null)
        {
            assertTrue(title.contains(PAGE) && title.replace(PAGE, "").contains(configuration), whose + " '" + title
                + "' does not name both the page " + PAGE + " and the configuration " + configuration + " " + when
                + " (FR-127)");
        }

        assertEquals(title, expected, whose + " " + when);
    }

    /** The track editor's title, with the configuration loaded or null for none. */
    private static String trackTitle(String page, String loaded)
    {
        return loaded == null ? I18n.f("app.ui.windowLayoutEditorTitle", page)
            : I18n.f("app.ui.windowLayoutEditorTitleConfiguration", page, loaded);
    }

    private static String autonomyTitle(String page, String chosen)
    {
        return chosen == null ? I18n.f("autosetup.ui.windowTitle", page)
            : I18n.f("autosetup.ui.windowTitleConfiguration", page, chosen);
    }

    /** The autonomy editor's title for a page: the configuration it edits, the setup's chosen one, beside the page. */
    private static String autonomyTitle(String page)
    {
        return autonomyTitle(page, ui.getAutonomySession().getStore().getActiveConfiguration());
    }

    // ------------------------------------------------------------------------------------------------ the track editor's menu

    /**
     * Select by Dragging a Box has a key, named on its item in the track diagram editor's right-click menu (FR-107),
     * and the key does what the item does: one box, then back to normal.
     *
     * MUTATION: take the key out of the editor's key handler, or its name off the item, and this fails.
     */
    @Test
    public void testSelectByDraggingABoxHasAKey() throws Exception
    {
        LayoutEditor track = aTrackEditor();
        LayoutLabel on = aTrackSquare(track);

        JMenuItem oneBox = byText(itemsOf(EditorWindow.menuFor(track, on)), I18n.t("layout.ui.menuSelectByDragging"));

        assertNotNull(oneBox, "precondition: the track editor's menu has no Select by Dragging a Box");

        assertEquals(oneBox.getAccelerator(), LayoutEditor.SELECT_BY_DRAGGING_KEY,
            "Select by Dragging a Box does not show its key");

        // WITH THE POINTER ON A SQUARE, as it is when the key is pressed: hovering gives a square its own pointer
        hoverOver(track, on);
        pressKey(track, KeyEvent.VK_M, InputEvent.CTRL_DOWN_MASK);

        assertTrue(EditorWindow.picksOneBox(track), "Control+M did not start Select by Dragging a Box");

        // And it shows, as the pointer (MT-661): a crosshair over the diagram while picking, the square already under
        // the pointer included
        Component diagram = EditorWindow.grid(track).getContainer();

        assertEquals(pointerOver(diagram), Cursor.CROSSHAIR_CURSOR, "the pointer over the diagram is not a crosshair while"
            + " picking");

        assertEquals(pointerOver(on), Cursor.CROSSHAIR_CURSOR, "the square under the pointer when the key was pressed keeps"
            + " its own pointer, not the crosshair, until the pointer moves off it");

        // AND GOES WHEN PICKING STOPS
        Components.run(() -> track.setSelectMode(false));

        assertTrue(pointerOver(diagram) != Cursor.CROSSHAIR_CURSOR && pointerOver(on) != Cursor.CROSSHAIR_CURSOR,
            "the pointer is still a crosshair after picking stopped");

        // AND OUTLIVES A REDRAW OF THE DIAGRAM: an edit, Undo, the grid's key and a switch of mode each
        // build a new diagram panel, and picking goes on through them - so the new panel shows it too
        Components.run(() -> track.setSelectMode(true));
        EditorWindow.drawNow(track);
        Components.drain(10);

        Component redrawn = EditorWindow.grid(track).getContainer();

        assertTrue(redrawn != diagram && track.isSelectMode(), "precondition: the redraw built no new diagram, or"
            + " picking ended with it");

        assertEquals(pointerOver(redrawn), Cursor.CROSSHAIR_CURSOR, "after a redraw of the diagram the pointer is an arrow"
            + " while a drag still picks (RSA30-C5)");

        Components.run(() -> track.setSelectMode(false));

        assertTrue(pointerOver(redrawn) != Cursor.CROSSHAIR_CURSOR, "the pointer is still a crosshair after picking stopped,"
            + " on a redrawn diagram");

        // BUT NOT IN AUTONOMY SETUP, where no drag picks: picking carried there shows the arrow, and the
        // crosshair again on the way back, where it is still on
        Components.run(() -> track.setSelectMode(true));
        Components.run(() -> track.setAutonomyMode(session));
        settleTheEditor();

        assertTrue(track.isAutonomyMode() && track.isSelectMode(), "precondition: not in Autonomy Setup with picking"
            + " carried in");

        assertTrue(pointerOver(EditorWindow.grid(track).getContainer()) != Cursor.CROSSHAIR_CURSOR, "in Autonomy Setup,"
            + " where no drag picks, the pointer is the crosshair (RSA31-C4)");

        Components.run(() -> track.setAutonomyMode(null));
        settleTheEditor();

        assertTrue(!track.isAutonomyMode() && track.isSelectMode(), "precondition: not back in the track editor with"
            + " picking still on");

        assertEquals(pointerOver(EditorWindow.grid(track).getContainer()), Cursor.CROSSHAIR_CURSOR, "back in the track"
            + " editor with picking still on, the pointer is not the crosshair");
    }

    /** The kind of pointer the mouse has over this, of `Cursor`'s. */
    private static int pointerOver(Component on)
    {
        return on.getCursor().getType();
    }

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
        Map<String, KeyStroke> keyOf = new TreeMap<>();

        keyOf.put(I18n.t("ui.paste"), LayoutEditor.PASTE_KEY);
        keyOf.put(I18n.t("ui.undo"), LayoutEditor.UNDO_KEY);
        keyOf.put(I18n.t("ui.redo"), LayoutEditor.REDO_KEY);
        keyOf.put(I18n.t("ui.cut"), LayoutEditor.CUT_KEY);
        keyOf.put(I18n.t("ui.copy"), LayoutEditor.COPY_KEY);
        keyOf.put(I18n.t("ui.rotate"), LayoutEditor.ROTATE_KEY);
        keyOf.put(I18n.t("layout.ui.editTextLabel"), LayoutEditor.TEXT_KEY);
        keyOf.put(I18n.t("ui.delete"), LayoutEditor.DELETE_KEY);
        keyOf.put(I18n.t("layout.ui.menuSelectByDragging"), LayoutEditor.SELECT_BY_DRAGGING_KEY);

        LayoutEditor track = aTrackEditor();
        Point at = aSwitchSquare(track);

        Set<KeyStroke> shown = new HashSet<>();

        for (JMenuItem item : itemsOf(EditorWindow.menuFor(track, squareAt(track, at))))
        {
            KeyStroke key = item.getAccelerator();

            if (keyOf.containsKey(item.getText()))
            {
                assertEquals(key, keyOf.get(item.getText()), "\"" + item.getText() + "\" shows the wrong key");
            }

            if (key == null) continue;

            shown.add(key);

            String tip = item.getToolTipText();

            assertFalse(tip != null && tip.matches("(Control\\+\\w+|Delete)"), "\"" + item.getText()
                + "\" still has a tooltip that only names its key: " + tip);

            Object bound = item.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);

            assertNull(bound == null ? null : item.getActionMap().get(bound), "\"" + item.getText() + "\" binds " + key);
        }

        assertEquals(shown, new HashSet<>(Arrays.asList(LayoutEditor.PASTE_KEY, LayoutEditor.UNDO_KEY,
            LayoutEditor.REDO_KEY, LayoutEditor.CUT_KEY, LayoutEditor.COPY_KEY, LayoutEditor.ROTATE_KEY,
            LayoutEditor.ADDRESS_KEY, LayoutEditor.TEXT_KEY, LayoutEditor.DELETE_KEY, LayoutEditor.GROW_KEY,
            LayoutEditor.SELECT_BY_DRAGGING_KEY)), "the menu does not show every key it has");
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
        LayoutEditor track = aTrackEditor();
        Point at = aSwitchSquare(track);
        int before = tileAt(track, at).getOrientation();

        JPopupMenu menu = EditorWindow.menuFor(track, squareAt(track, at));
        List<JMenuItem> items = new ArrayList<>();

        // Not the Selection submenu's own Rotate
        for (Component each : menu.getComponents())
        {
            if (each instanceof JMenuItem && !(each instanceof JMenu)) items.add((JMenuItem) each);
        }

        JMenuItem rotate = byText(items, I18n.t("ui.rotate"));

        assertNotNull(rotate, "precondition: the switch's menu has no Rotate");

        // The item's own turn, then back
        Components.run(() -> rotate.doClick(0));
        Components.drain(10);

        int byTheItem = tileAt(track, at).getOrientation();

        assertTrue(byTheItem != before, "precondition: Rotate did not turn the switch");

        Components.run(track::undo);
        Components.drain(10);

        assertEquals(tileAt(track, at).getOrientation(), before, "precondition: the switch did not turn back");

        // The menu shown and closed, as a right-click and a click elsewhere leave it
        Components.run(() ->
        {
            menu.show(squareAt(track, at), 1, 1);
            menu.setVisible(false);
        });

        hoverOver(track, squareAt(track, at));

        KeyStroke key = rotate.getAccelerator();

        pressKey(track, key.getKeyCode(), key.getModifiers());

        assertEquals(tileAt(track, at).getOrientation(), byTheItem, key + " did not turn the switch once, as Rotate does");
    }

    // ------------------------------------------------------------------------------------------------ Escape

    /**
     * Escape that drops a tile picked up to move takes its red outline with it, or it says a tile is picked up when it
     * is not.  A track tile picked, a hover, then Escape through the editor's own keys.
     *
     * MUTATION: let Escape put back only the palette again.
     */
    @Test
    public void testEscapeTakesThePickedUpOutlineWithIt() throws Exception
    {
        LayoutEditor track = aTrackEditor();
        LayoutLabel picked = aTrackSquare(track);
        LayoutLabel hovered = aBlankSquare(track);

        // PICKED UP, and the outline drawn by the next hover
        clickOn(track, picked, MouseEvent.BUTTON1);
        hoverOver(track, hovered);

        assertTrue(track.hasToolFlag() && isDrawnHeld(picked), "precondition: the tile was not picked up, or its outline not"
            + " drawn");

        escape(track);

        assertTrue(!track.hasToolFlag() && track.isDisplayable(), "precondition: Escape did not let go of the tile, or"
            + " closed the editor");

        assertTrue(Components.all(EditorWindow.grid(track).getContainer(), JLabel.class, label -> isDrawnHeld(label)).isEmpty(),
            "after Escape let go of it, a square still wears the picked-up tile's red outline (RSA32-C1)");

        // BUT THE SQUARE UNDER THE POINTER KEEPS ITS BLUE ONE: it says which square the pointer is over
        assertTrue(wearsTheHover(track, hovered), "after Escape, the square the pointer is still over lost its hover"
            + " outline - it shows nothing until the pointer enters another square (RSA33-C1)");
    }

    /** Whether the border a square is painted with, whatever the editor's record says, is the picked-up tile's. */
    private static boolean isDrawnHeld(JLabel square)
    {
        return square.getBorder() instanceof LineBorder
            && Outline.HELD.color().equals(((LineBorder) square.getBorder()).getLineColor());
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
        for (boolean picking : new boolean[] {true, false})
        {
            LayoutEditor track = aTrackEditor();
            LayoutLabel from = squareAt(track, new Point(1, 4));
            LayoutLabel to = squareAt(track, new Point(5, 4));

            if (picking) Components.run(() -> track.setSelectMode(true));

            // THE BOX, the button still down
            drawABox(track, from, to, picking ? 0 : InputEvent.SHIFT_DOWN_MASK);
            escape(track);

            assertTrue(track.isDisplayable(), "Escape pressed while a box was being drawn, with nothing else held ("
                + (picking ? "picking" : "Shift") + "), closed the editor with the button still down (RSA33-C2)");

            releaseOn(track, to);

            assertTrue(track.getSelection().isEmpty(), "the box Escape should have dropped was picked on the release ("
                + (picking ? "picking" : "Shift") + ", RSA33-C2)");

            closeTheClaimsEditors();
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
        for (boolean picking : new boolean[] {false, true})
        {
            LayoutEditor track = aTrackEditor();
            LayoutLabel square = aTrackSquare(track);
            int keys = picking ? 0 : InputEvent.SHIFT_DOWN_MASK;

            if (picking) Components.run(() -> track.setSelectMode(true));

            Components.run(() ->
            {
                EditorWindow.hover(track, square);
                EditorWindow.press(track, square, keys);
            });

            escape(track);

            assertTrue(track.isDisplayable(), "precondition: Escape with a box pressed closed the editor");

            // THE RELEASE AND THE CLICK, on the square pressed
            Components.run(() ->
            {
                EditorWindow.release(track, square, keys);
                EditorWindow.click(track, square, MouseEvent.BUTTON1, keys);
            });
            Components.drain(10);

            assertTrue(track.getSelection().isEmpty() && !track.hasToolFlag(), "the click after a box Escape dropped "
                + (picking ? "picked the tile up" : "picked the square") + " (" + (picking ? "Control+M" : "Shift")
                + ", RSA34-C2)");

            closeTheClaimsEditors();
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
        LayoutEditor track = aTrackEditor();
        Point at = aTrackSquareWithRoom(track);
        LayoutLabel from = squareAt(track, at);
        int turnedWas = tileAt(track, at).getOrientation();

        Components.run(() -> track.setSelectMode(true));
        drawABox(track, from, twoToTheRight(track, at), 0);
        escape(track);

        // THE RELEASE, delivered - as Swing delivers it - to the square pressed, with the pointer on the other
        releaseOn(track, from);
        clickOn(track, from, MouseEvent.BUTTON2);

        assertTrue(tileAt(track, at).getOrientation() != turnedWas, "a middle click on the square a dropped box's drag had"
            + " left was swallowed - the tile did not turn (RSA35-C2)");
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
        LayoutEditor track = aTrackEditor();
        Point at = aTrackSquareWithRoom(track);

        for (boolean outAndBack : new boolean[] {false, true})
        {
            LayoutLabel from = squareAt(track, at);
            LayoutLabel to = twoToTheRight(track, at);
            boolean[] did = new boolean[2];

            Components.run(() ->
            {
                track.setSelectMode(true);
                EditorWindow.hover(track, from);
                EditorWindow.press(track, from, 0);

                if (outAndBack)
                {
                    EditorWindow.hover(track, to);
                    EditorWindow.drag(track, from, 0);
                    EditorWindow.hover(track, from);
                }

                EditorWindow.drag(track, from, 0);
                EditorWindow.escapeNow(track);

                did[0] = EditorWindow.clickToIgnore(track) == from;

                // AWT makes no click of this release; the click is the next one, which picks the tile up
                EditorWindow.release(track, from, 0);
                EditorWindow.click(track, from, MouseEvent.BUTTON1, 0);

                did[1] = track.hasToolFlag();
            });
            Components.drain(10);

            // THE TILE LET GO OF
            if (did[1]) escape(track);

            assertTrue(did[0], "precondition: Escape did not set the box's click aside" + (outAndBack
                ? " after the drag out and back" : ""));

            assertEquals(did[1], true, "a left click on the square of a dropped box, released there after the"
                + " pointer moved" + (outAndBack ? " out and back" : " within it") + ", was swallowed - the tile was not"
                + " picked up (RSA36-C1)");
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
        LayoutEditor track = aTrackEditor();
        Point at = aTrackSquareWithRoom(track);
        LayoutLabel from = squareAt(track, at);
        int turnedWas = tileAt(track, at).getOrientation();
        boolean[] did = new boolean[2];

        Components.run(() ->
        {
            track.setSelectMode(true);
            EditorWindow.hover(track, from);
            EditorWindow.press(track, from, 0);
            EditorWindow.escapeNow(track);

            // THE RELEASE, the pointer held still: its click is the one set aside
            EditorWindow.release(track, from, 0);

            did[0] = EditorWindow.clickToIgnore(track) == from;

            // A MIDDLE CLICK first - not that click - and then a left one, which picks the tile up
            EditorWindow.click(track, from, MouseEvent.BUTTON2, 0);
            EditorWindow.click(track, from, MouseEvent.BUTTON1, 0);

            did[1] = track.hasToolFlag();
        });
        Components.drain(10);

        // THE TILE LET GO OF, then read
        if (did[1]) escape(track);

        assertTrue(did[0], "precondition: a release held still did not keep the box's click aside");

        assertTrue(tileAt(track, at).getOrientation() != turnedWas, "a middle click after a dropped box's release was"
            + " swallowed - only the release's own left click is set aside (RSA36-C1)");

        assertEquals(did[1], true, "the left click after a middle click on a dropped box's square was swallowed"
            + " - the record outlived the click that was not it (RSA36-C1)");
    }

    // ------------------------------------------------------------------------------------------------ the pointer's outline

    /**
     * A square the pointer is over shows its hover outline while squares are picked: the redraw of the picked squares
     * and the grip puts every square back first, so it must draw the hover back.
     *
     * MUTATION: let the selection's redraw leave the hover out again.
     */
    @Test
    public void testTheHoverShowsOverASelection() throws Exception
    {
        LayoutEditor track = aTrackEditor();
        LayoutLabel over = squareAt(track, new Point(2, 4));

        EditorWindow.pick(track, 1, 1, 3, 1);
        hoverOver(track, over);

        assertTrue(wearsTheHover(track, over), "with three squares picked, the square the pointer is over shows no"
            + " hover outline (RSA33-C1)");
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
        LayoutEditor track = aTrackEditor();
        LayoutLabel over = squareAt(track, new Point(2, 4));

        EditorWindow.pick(track, 1, 1, 3, 1);
        hoverOver(track, over);

        assertTrue(wearsTheHover(track, over), "precondition: the hover outline was not drawn");

        enterTheMargin(track);

        assertFalse(wearsTheHover(track, over), "precondition: entering the margin did not take the outline off");

        escape(track);

        assertFalse(anyWearsTheHover(track), "after the pointer left for the margin, Escape drew the hover outline back on a"
            + " square it is not over (RSA34-C1)");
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
        LayoutEditor track = aTrackEditor();

        Components.run(() -> track.setSelectMode(true));
        drawABox(track, squareAt(track, new Point(1, 4)), squareAt(track, new Point(5, 4)), 0);

        for (int x = 1; x <= 5; x++)
        {
            LayoutLabel square = squareAt(track, new Point(x, 4));

            assertTrue(EditorWindow.wears(track, square, Outline.PICKED), "the box being drawn lost its outline at " + x
                + ",4 when the pointer entered a square (RSA34-C4): " + EditorWindow.worn(track, square));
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
        LayoutEditor track = aTrackEditor();

        // A TILE PICKED UP UNDER THE POINTER, then Escape
        LayoutLabel tile = aTrackSquare(track);

        hoverOver(track, tile);
        clickOn(track, tile, MouseEvent.BUTTON1);

        assertTrue(track.hasToolFlag(), "precondition: the click did not pick the tile up");

        escape(track);

        assertTrue(wearsTheHover(track, tile), "after Escape dropped the tile picked up under the pointer, that square"
            + " shows no hover outline (RSA35-C1): " + EditorWindow.worn(track, tile));

        // TWO SQUARES PICKED, A HOVER, THE POINTER ONTO THE PALETTE, then Escape
        EditorWindow.pick(track, 1, 1, 2, 1);
        hoverOver(track, squareAt(track, new Point(6, 5)));
        hoverOver(track, EditorWindow.palette(track).get(0));
        escape(track);

        assertFalse(anyWearsTheHover(track), "after the pointer left for the palette, Escape drew the hover outline back on a"
            + " square (RSA35-C1)");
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
        LayoutEditor track = aTrackEditor();
        Point at = aTrackSquareWithRoom(track);

        // SOMETHING TO UNDO
        Components.run(() -> track.rotate(squareAt(track, at)));
        Components.drain(10);

        Point below = pickTwoAndHoverBelow(track, at);

        assertTrue(EditorWindow.showsTheGrip(track) && wearsTheHover(track, squareAt(track, below)), "precondition: before"
            + " the undo the selection's grip or the pointer's outline is not drawn");

        // CONTROL+Z, with the pointer where it was
        Components.run(track::undo);
        Components.drain(20);

        assertTrue(EditorWindow.showsTheGrip(track), "after an undo the picked squares lost the grip that moves them,"
            + " though it still moves them (RSA43-C4)");

        assertTrue(wearsTheHover(track, squareAt(track, below)), "after an undo the square the pointer is still over lost"
            + " its blue outline (RSA43-C4)");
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
        LayoutEditor track = aTrackEditor();
        Point below = pickTwoAndHoverBelow(track, aTrackSquareWithRoom(track));

        assertTrue(EditorWindow.showsTheGrip(track) && wearsTheHover(track, squareAt(track, below)), "precondition: before"
            + " Control+K the selection's grip or the pointer's outline is not drawn");

        // CONTROL+K, twice - off and back - with the pointer where it was
        for (int turn = 0; turn < 2; turn++)
        {
            clickTheGridBox(track);

            assertTrue(EditorWindow.showsTheGrip(track), "after Control+K the picked squares lost the grip that moves"
                + " them, though it still moves them (RSA44-C2)");

            assertTrue(wearsTheHover(track, squareAt(track, below)), "after Control+K the square the pointer is still over"
                + " lost its blue outline (RSA44-C2)");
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
        LayoutEditor track = aTrackEditor();
        Point below = pickTwoAndHoverBelow(track, aTrackSquareWithRoom(track));

        EditorWindow.pointAway(track);

        LayoutLabel over = squareAt(track, below);
        LayoutLabel next = squareAt(track, new Point(below.x + 1, below.y));

        assertTrue(EditorWindow.showsTheGrip(track) && wearsTheHover(track, over), "precondition: the selection's"
            + " grip or the pointer's outline is not drawn");

        // ONTO THE NEXT SQUARE: leaving one square for another takes nothing off - the next square's own hover moves it
        leaveOnto(over, next);

        assertTrue(wearsTheHover(track, over), "a move onto the next square took the pointer's outline off before that"
            + " square's own hover drew it");

        // STRAIGHT OFF THE SQUARES - onto the tools column and the Grid box beside them - crossing no margin
        leaveTheSquares(over);

        assertFalse(wearsTheHover(track, over), "the pointer went off the squares, crossing no margin, and its outline"
            + " stayed on the last square it was over");

        assertTrue(EditorWindow.showsTheGrip(track), "the pointer going off the squares took the selection's grip off");

        // THE GRID BOX, twice, the pointer on it: the outlines drawn back, and not the pointer's - asked of the squares
        // the redraw built, which are new ones
        for (int turn = 0; turn < 2; turn++)
        {
            clickTheGridBox(track);

            assertFalse(anyWearsTheHover(track), "the Grid box drew the pointer's outline back on a square the pointer had"
                + " left for it (RSA45, noted)");

            assertTrue(EditorWindow.showsTheGrip(track), "after the Grid box the picked squares lost their grip"
                + " (RSA44-C2)");
        }

        // THE MARGIN, from a square: the pointer's outline off, and the grip kept
        LayoutLabel again = squareAt(track, below);

        hoverOver(track, again);

        assertTrue(wearsTheHover(track, again), "precondition: the pointer's outline was not drawn again");

        enterTheMargin(track);

        assertFalse(wearsTheHover(track, again), "entering the margin did not take the pointer's outline off (RSA34-C1)");

        assertTrue(EditorWindow.showsTheGrip(track), "entering the margin took the selection's grip off, though it still"
            + " moves the picked squares (RSA45, noted)");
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
        LayoutEditor track = aTrackEditor();

        // Turned on only when off: the run's preferences start as the operator's, which may show addresses already
        boolean addressesWere = track.getMarklinLayout().getShowAddress();

        if (!addressesWere) Components.run(track::toggleAddresses);

        Components.drain(10);

        try
        {
            // (a) OVER A SQUARE, ONTO ITS ADDRESS, AND FROM THERE STRAIGHT OFF THE SQUARES
            AddressLabel address = Components.inside(EditorWindow.grid(track).getContainer(), AddressLabel.class,
                each -> squareUnder(track, each) != null);

            assertNotNull(address, "precondition: no accessory's address label on " + PAGE);

            LayoutLabel square = squareUnder(track, address);

            hoverOver(track, square);

            assertTrue(wearsTheHover(track, square), "precondition: the pointer's outline was not drawn on the square");

            leave(square, address, 2, 2);
            arriveOn(address);

            assertTrue(wearsTheHover(track, square), "precondition: moving onto the square's own address label took its"
                + " outline off");

            leaveTheSquares(address);

            assertFalse(anyWearsTheHover(track), "the pointer went off the squares from an accessory's address label, and"
                + " its outline stayed on the square (RSA46-C1)");

            theGridBoxDrawsNoHover(track, "after the pointer left from an address label (RSA46-C1)");

            // (b) A MENU OVER A SQUARE, then the pointer out from under it over the tools column
            LayoutLabel menued = squareNextTo(track, square);

            hoverOver(track, menued);

            assertTrue(wearsTheHover(track, menued), "precondition: the pointer's outline was not drawn on the square");

            // The menu opening over the square takes its exit where the pointer still is
            leaveOnto(menued, menued);

            assertTrue(wearsTheHover(track, menued), "a menu opened over a square took the outline off the square it is"
                + " about");

            arriveOn(EditorWindow.gridBox(track));

            assertFalse(anyWearsTheHover(track), "the pointer came out from under a menu onto the tools column, and the"
                + " outline stayed on the square the menu was over (RSA46-C1)");

            theGridBoxDrawsNoHover(track, "after the pointer came out from under a menu (RSA46-C1)");

            // ONTO A SQUARE AND STRAIGHT OFF THE SQUARES, IN ONE GO, nothing picked: the pass that takes the outline off
            // lands after the one the hover queued
            LayoutLabel quick = squareNextTo(track, menued);

            Components.run(() ->
            {
                EditorWindow.hover(track, quick);
                dispatchExit(quick, quick.getParent(), -20, -20);
            });
            Components.drain(10);

            assertFalse(anyWearsTheHover(track), "a square entered and then left for off the squares in one go kept its"
                + " outline: the pass that takes it off ran before the hover's (RSA46-C2)");

            // ONTO THE GRID'S PADDING, beside the last column: no square
            LayoutLabel last = aSquareBesideThePadding(track);

            hoverOver(track, last);

            assertTrue(wearsTheHover(track, last), "precondition: the pointer's outline was not drawn on the last column");

            leave(last, last, last.getWidth() + 2, last.getHeight() / 2);

            assertFalse(anyWearsTheHover(track), "the pointer went from the last column onto the grid's padding, and the"
                + " outline stayed: the padding was taken for a square (RSA46-C2)");
        }
        finally
        {
            if (!addressesWere) Components.run(track::toggleAddresses);
        }
    }

    /** The square an address label lies on, or null. */
    private static LayoutLabel squareUnder(LayoutEditor on, Component label)
    {
        for (LayoutLabel square : EditorWindow.squares(on))
        {
            if (square.getBounds().contains(label.getX() + 1, label.getY() + 1)) return square;
        }

        return null;
    }

    /** The nearest other square to this one. */
    private static LayoutLabel squareNextTo(LayoutEditor on, LayoutLabel not)
    {
        LayoutLabel best = null;

        for (LayoutLabel square : EditorWindow.squares(on))
        {
            if (square.getBounds().equals(not.getBounds()) || square.getWidth() == 0) continue;

            if (best == null || square.getLocation().distance(not.getLocation())
                < best.getLocation().distance(not.getLocation())) best = square;
        }

        return best;
    }

    /** A square of the last column, with the grid's padding at its right. */
    private static LayoutLabel aSquareBesideThePadding(LayoutEditor on)
    {
        JPanel squares = EditorWindow.grid(on).getContainer();

        for (LayoutLabel padding : Components.all(squares, LayoutLabel.class, LayoutLabel::isSpacer))
        {
            for (LayoutLabel square : EditorWindow.squares(on))
            {
                if (square.getY() == padding.getY() && square.getX() + square.getWidth() == padding.getX()) return square;
            }
        }

        throw new AssertionError("precondition: no square beside the grid's padding on " + PAGE);
    }

    /** The Grid box twice, the pointer on it: no square may wear the pointer's outline after either. */
    private static void theGridBoxDrawsNoHover(LayoutEditor on, String when) throws Exception
    {
        for (int turn = 0; turn < 2; turn++)
        {
            clickTheGridBox(on);

            assertFalse(anyWearsTheHover(on), "the Grid box drew the pointer's outline back on a square " + when);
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
        int watchesBefore = EditorWindow.pointerWatches();

        LayoutEditor track = aTrackEditor();

        assertEquals(EditorWindow.pointerWatches(), watchesBefore + 1, "the editor window put no watch on the toolkit, or"
            + " more than one");

        // (C1) A MENU OVER THE SQUARE
        Point at = aTrackSquareWithRoom(track);
        LayoutLabel square = squareAt(track, at);

        hoverOver(track, square);

        assertTrue(wearsTheHover(track, square), "precondition: the pointer's outline was not drawn on the square");

        leaveOnto(square, square);

        JPopupMenu menu = EditorWindow.menuFor(track, square);

        Components.drain(10);

        assertTrue(wearsTheHover(track, square), "precondition: a menu over the square took its outline off");

        // CLOSED WITH THE POINTER OVER THE SQUARE: the outline stays
        EditorWindow.keepThePointerOn(track, at.x, at.y);
        closeTheMenu(menu);

        assertTrue(wearsTheHover(track, square), "the right-click menu closed with the pointer over the square it was"
            + " opened on, and the outline was taken off (RSA48-C3)");

        // (C1) AND OFF THE SQUARES: it goes
        EditorWindow.pointAway(track);
        closeTheMenu(menu);

        assertFalse(anyWearsTheHover(track), "the right-click menu closed with the pointer off the squares, and the"
            + " outline stayed on the square it was over (RSA47-C1)");

        // (C1) BACK INTO THE WINDOW WHERE NOTHING LISTENS: the window's own entry, as AWT hands it to the watch
        LayoutLabel again = squareAt(track, at);

        hoverOver(track, again);

        assertTrue(wearsTheHover(track, again), "precondition: the pointer's outline was not drawn again");

        leaveOnto(again, again);

        assertNotNull(EditorWindow.pointerWatch(track), "precondition: no watch of this window's on the toolkit");

        Components.run(() -> EditorWindow.pointerWatch(track).eventDispatched(new MouseEvent(track, MouseEvent.MOUSE_ENTERED,
            System.currentTimeMillis(), 0, 1, 1, 0, false)));
        Components.drain(10);

        assertFalse(anyWearsTheHover(track), "the pointer came back into the window over a part nothing listens on,"
            + " and the outline stayed (RSA47-C1)");

        // (C3) AN ARRIVAL IN ANOTHER WINDOW - a dialog over the square - leaves the outline where it is
        LayoutLabel underTheDialog = squareAt(track, at);
        JButton inTheDialog = new JButton("OK");

        hoverOver(track, underTheDialog);

        Components.run(() ->
        {
            JDialog dialog = new JDialog(track);

            dialog.getContentPane().add(inTheDialog);
            dialog.pack();
        });

        arriveOn(inTheDialog);

        assertTrue(wearsTheHover(track, underTheDialog), "an arrival in a dialog over the square took its outline off, as"
            + " though the pointer had gone somewhere else in the editor (RSA47-C3)");

        // (C2) PAST THE EDGE OF THE VIEW, from a square half scrolled out of sight
        LayoutLabel half = aSquareScrolledHalfOutOfView(track);

        assertTrue(wearsTheHover(track, half), "precondition: the pointer's outline is not on the half-hidden square");

        EditorWindow.pointAway(track);
        leave(half, half, half.getWidth() / 4, half.getHeight() / 2);

        assertFalse(anyWearsTheHover(track), "the pointer left a square cut by the edge of the view, past that edge,"
            + " and the outline stayed: the hidden half counted as a square (RSA47-C2)");

        // (C3) THE WATCH GONE WITH THE WINDOW
        Components.run(track::dispose);

        assertEquals(EditorWindow.pointerWatches(), watchesBefore, "the editor's watch stayed on the toolkit after the window"
            + " was disposed, holding nothing and called on every mouse event for the rest of the session (RSA47-C3)");
    }

    /** Closes a right-click menu as Swing tells the editor it has closed, and lets what that posts run. */
    private static void closeTheMenu(JPopupMenu menu) throws Exception
    {
        Components.run(() ->
        {
            for (PopupMenuListener heard : menu.getPopupMenuListeners())
            {
                if (heard.getClass().getName().startsWith(LayoutEditor.class.getName()))
                {
                    heard.popupMenuWillBecomeInvisible(new PopupMenuEvent(menu));
                }
            }
        });
        Components.drain(10);
    }

    /**
     * A square half hidden by a scroll, with the pointer on the half in view.  The window is narrowed first, so the view scrolls and
     * keeps where it is scrolled to: a view that fits is put back at 0 by the next layout.
     */
    private static LayoutLabel aSquareScrolledHalfOutOfView(LayoutEditor on) throws Exception
    {
        Components.run(() ->
        {
            on.setSize(560, 560);
            on.validate();
        });
        settleTheEditor();

        JPanel squares = EditorWindow.grid(on).getContainer();
        JViewport view = EditorWindow.view(on);
        int room = squares.getWidth() - view.getExtentSize().width;

        assertTrue(room > 0, "precondition: the view does not scroll in this window - " + view.getExtentSize() + " of "
            + squares.getSize());

        LayoutLabel cut = null;

        for (LayoutLabel square : EditorWindow.squares(on))
        {
            Rectangle at = square.getBounds();

            if (at.x > at.width && at.y > 0 && at.width > 4 && at.x + at.width / 2 <= room
                && (cut == null || at.x < cut.getX())) cut = square;
        }

        assertNotNull(cut, "precondition: no square away from the left edge to scroll half out of sight");

        LayoutLabel half = cut;
        Rectangle at = half.getBounds();

        Components.run(() -> view.setViewPosition(new Point(at.x + at.width / 2, 0)));
        Components.drain(10);

        assertFalse(squares.getVisibleRect().contains(at.x + at.width / 4, at.y + 1), "precondition: the left half of the"
            + " square is still in view");

        Components.run(() -> EditorWindow.pointAt(on, half));
        Components.drain(10);

        return half;
    }

    // ------------------------------------------------------------------------------------------------ a page switch, a redraw, an undo

    /**
     * A page switch forgets the square under the pointer (Adam: *"on page switch - yes, clear the active square"*): the
     * track editor's `lastHoveredX/Y` and the autonomy editor's `autonomyHover` must not be read against the new page.
     *
     * MUTATION: let a switch keep either square.
     */
    @Test
    public void testAPageSwitchForgetsTheSquareUnderThePointer() throws Exception
    {
        LayoutEditor track = aTrackEditor();
        LayoutLabel over = squareAt(track, new Point(2, 4));
        int[] column = new int[2];
        boolean[] hoversForAutonomy = new boolean[1];

        // THE HOVER, THE SWITCH AND THE READING IN ONE EVENT: a real pointer resting over the window moves the keys'
        // square between events - over the palette, to -1 - so the claim could pass without the fix
        Components.run(() ->
        {
            EditorWindow.hover(track, over);
            EditorWindow.hoverForAutonomy(track, over);

            column[0] = EditorWindow.lastHovered(track).x;

            EditorWindow.arriveAt(track, OTHER_PAGE, false);

            column[1] = EditorWindow.lastHovered(track).x;
            hoversForAutonomy[0] = EditorWindow.hoversForAutonomy(track);
        });

        settleTheEditor();

        assertEquals(column[0], 2, "precondition: the hover did not set the keys' square");

        assertTrue(track.isDisplayable(), "precondition: the switch to " + OTHER_PAGE + " gave the window up");

        assertEquals(column[1], -1, "after a switch to " + OTHER_PAGE + ", the keys still act on the square hovered on "
            + PAGE + " (Adam, 2026-10-04)");

        assertTrue(!hoversForAutonomy[0], "after a switch to " + OTHER_PAGE + ", the autonomy editor's keys still act on the"
            + " square hovered on " + PAGE + " (Adam, 2026-10-04)");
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
        LayoutEditor track = aTrackEditor();
        LayoutLabel piece = EditorWindow.palette(track).get(0);

        clickOn(track, piece, MouseEvent.BUTTON1);

        assertTrue(track.hasToolFlag() && EditorWindow.wears(track, piece, Outline.ARMED), "precondition: the palette piece"
            + " was not picked up and outlined: " + EditorWindow.worn(track, piece));

        EditorWindow.arriveAt(track, OTHER_PAGE, false);
        settleTheEditor();

        assertFalse(track.hasToolFlag(), "precondition: the switch did not drop the tool");

        assertTrue(EditorWindow.wearing(track, Outline.ARMED, EditorWindow.column(track)).isEmpty(), "after a switch dropped"
            + " the tool, the palette still shows a piece armed (RSA35-C3)");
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
        LayoutEditor track = aTrackEditor();
        int before = LayoutLabel.COUNT_CONSTRUCTED.get();

        Components.run(() ->
        {
            EditorWindow.redraw(track);
            EditorWindow.redraw(track);
        });

        settleTheEditor();

        int built = LayoutLabel.COUNT_CONSTRUCTED.get() - before;

        // THE SQUARES A DRAW MAKES, the padding among them
        int perDraw = Components.all(EditorWindow.grid(track).getContainer(), LayoutLabel.class, null).size();

        assertTrue(perDraw > 0 && built > 0, "precondition: nothing was drawn");

        assertEquals(built, perDraw, "two requests made before the first redraw had started drew the diagram "
            + ((double) built / perDraw) + " times (" + built + " squares at " + perDraw + " a draw)");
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
        TileKey square = session.getGraph().getTiles().keySet().stream()
            .filter(tile -> PAGE.equals(tile.getPage()) && session.directions().getRoutes(tile).size() > 1).findFirst()
            .orElseThrow(() -> new AssertionError("no square with more than one route on " + PAGE));

        JSONObject asFound = session.edits().snapshotSetup();
        AtomicInteger refreshed = new AtomicInteger();

        try
        {
            AutonomyEditorPanel panel = Components.onTheEventThread(() ->
                new AutonomyEditorPanel(session, PAGE, refreshed::incrementAndGet));

            refreshed.set(0);

            Components.run(() -> panel.tileClicked(square, session.getGraph().getTiles().get(square), false));

            assertEquals(refreshed.get(), 1, "one click on " + square + ", a switch, refreshed the autonomy editor "
                + refreshed + " times - each a whole setup check");
        }
        finally
        {
            session.edits().restoreSetup(asFound);
        }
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
        LayoutEditor track = aTrackEditor();
        Map<String, Object> before = tiesOf(track);

        assertTrue(before.keySet().stream().anyMatch(tie -> tie.endsWith(" accessory"))
            && before.keySet().stream().anyMatch(tie -> tie.endsWith(" sensor")), "precondition: " + PAGE + " has no switch"
            + " or signal tied to an accessory, or no sensor tied to one: " + before.keySet());

        // A TILE TURNED, AND THE TURN UNDONE
        LayoutLabel turned = aTrackSquare(track);

        Components.run(() ->
        {
            track.rotate(turned);
            track.undo();
        });
        Components.drain(10);

        Map<String, Object> after = tiesOf(track);
        Set<String> lost = new TreeSet<>(before.keySet());

        lost.removeAll(after.keySet());

        assertTrue(lost.isEmpty(), "after an undo " + lost.size() + " of " + before.size() + " ties on " + PAGE
            + " were lost - the first: " + (lost.isEmpty() ? "" : lost.iterator().next()));

        assertEquals(after, before, "after an undo a tile on " + PAGE + " is tied to something else");
    }

    /** What each tile of the editor's page is tied to, by its square and the kind of tie; compared by identity. */
    private static Map<String, Object> tiesOf(LayoutEditor on)
    {
        Map<String, Object> out = new TreeMap<>();

        for (LayoutDiagramComponent c : on.getMarklinLayout().getAll())
        {
            String at = c.getX() + "," + c.getY();

            if (c.getAccessory() != null) out.put(at + " accessory", c.getAccessory());
            if (c.getAccessory2() != null) out.put(at + " second accessory", c.getAccessory2());
            if (c.getFeedback() != null) out.put(at + " sensor", c.getFeedback());
            if (c.getRoute() != null) out.put(at + " route", c.getRoute());
        }

        return out;
    }

    // ------------------------------------------------------------------------------------------------ opened by the main window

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
        putTheClassEditorAway();

        LayoutEditor visited = openedByTheMainWindow(null);

        assertTrue(saysWhatAClickDoes(visited, PAGE), "precondition: an editor just opened does not say what a click does");

        // ANY SQUARE CLICKED - a blank one
        EditorWindow.click(visited, aBlankSquare(visited), MouseEvent.BUTTON1, 0);
        settleTheEditor();

        assertFalse(saysWhatAClickDoes(visited, PAGE), "after a square was clicked the track still says what a click does");

        switchToTheOtherPage(visited);

        assertFalse(saysWhatAClickDoes(visited, OTHER_PAGE), "after a page switch in place the track says what a click does"
            + " again, though the visit is the same (MT-699 step 3)");

        // THE EDITOR'S OWN REOPENINGS - a finding on another page, a guard notice on another page, a link's other end:
        // each closes the window and has another opened, and the user closed nothing - the same visit, by
        // every door
        for (String[] door : new String[][] {{"finding", PAGE}, {"notice", OTHER_PAGE}, {"link", PAGE}})
        {
            visited = throughDoor(visited, door[0], door[1]);

            assertFalse(saysWhatAClickDoes(visited, door[1]), "the window the " + door[0] + "'s door opened says what a click"
                + " does again, though the user closed nothing (RSA44-C1, RSA45-C2)");
        }

        // CLOSED BY THE USER - the X - and opened again through the same main window: said again
        closeAsTheUserDoes(visited);

        assertFalse(visited.isDisplayable(), "precondition: the X did not close the editor");

        LayoutEditor unclicked = openedByTheMainWindow(visited);

        assertTrue(saysWhatAClickDoes(unclicked, PAGE), "an editor opened after the user closed the one a square was clicked"
            + " in does not say what a click does - Adam: \"have that tooltip tracking state reset after the editor is"
            + " closed\"");

        // AND NO DOOR HANDS ON A CLICK NOBODY MADE: from a window nothing was clicked in, each door's window
        // still says what a click does
        for (String[] door : new String[][] {{"finding", OTHER_PAGE}, {"notice", PAGE}, {"link", OTHER_PAGE}})
        {
            unclicked = throughDoor(unclicked, door[0], door[1]);

            assertTrue(saysWhatAClickDoes(unclicked, door[1]), "the window the " + door[0] + "'s door opened from one nothing"
                + " was clicked in does not say what a click does - a click handed on that nobody made (RSA45-C2)");
        }
    }

    /** Whether a track square of the page this editor shows says what a click does, the pointer moved over it. */
    private static boolean saysWhatAClickDoes(LayoutEditor on, String shown)
    {
        assertEquals(on.getMarklinLayout().getName(), shown, "precondition: the editor is on another page");

        LayoutLabel square = squareAt(on, aTrackSquareWithRoom(on));

        return Components.onTheEventThread(() ->
        {
            EditorWindow.hover(on, square);

            return String.valueOf(square.getToolTipText()).contains(I18n.t("autosetup.ui.tooltipClickToChangeDirections"));
        });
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
        String was = TrainControlUI.getPrefs().get(Preference.ALWAYS_ON_TOP.key, null);
        boolean onTopWas = ui.isAlwaysOnTop();
        JCheckBoxMenuItem item = MainWindow.part(ui, "windowAlwaysOnTopMenuItem");
        boolean tickedWas = item.isSelected();

        putTheClassEditorAway();

        try
        {
            // THE OPERATOR WANTS IT ON TOP, said as he says it: the Window menu's tick, which the closing paths read back into
            // the setting.  Set, never toggled.
            Components.run(() ->
            {
                if (!item.isSelected()) item.doClick();
            });

            assertTrue(TrainControlUI.getPrefs().getBoolean(Preference.ALWAYS_ON_TOP.key, false), "precondition: ticking the"
                + " menu item did not set the setting");

            Components.run(() -> ui.setAlwaysOnTop(true));

            LayoutEditor open = openedByTheMainWindow(null);

            assertFalse(ui.isAlwaysOnTop(), "precondition: opening the autonomy editor left the main window on top of it");

            switchToTheOtherPage(open);

            assertFalse(ui.isAlwaysOnTop(), "after a page switch inside the editor the main window is kept on top of it"
                + " again - the editor's own refresh put the setting back with the editor still open");

            closeAsTheUserDoes(open);

            // Posted work, of `dispose` and of the Window menu's `autonomyEditorClosed`: only one that never comes fails.
            // The two claims above need the flag to STAY down and cannot be waited for.
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(ui::isAlwaysOnTop), 30000), "after the editor"
                + " closed, the main window is not put back on top as the operator's setting asks");
        }
        finally
        {
            Components.run(() -> item.setSelected(tickedWas));

            if (was == null) TrainControlUI.getPrefs().remove(Preference.ALWAYS_ON_TOP.key);
            else TrainControlUI.getPrefs().put(Preference.ALWAYS_ON_TOP.key, was);

            Components.run(() -> ui.setAlwaysOnTop(onTopWas));
        }
    }

    /**
     * The class's own editor closed, for a claim whose editors the main window opens.  By dispose, not its X: the other
     * claims leave it holding edits, which its X would ask about on the screen.
     */
    private static void putTheClassEditorAway()
    {
        Components.run(editor::dispose);

        letTheMainWindowEdit();
    }

    /**
     * Edit as after every editor has closed: a bare dispose does not give it back, and a door asked while Edit is gray
     * answers with a dialog that waits on the screen.
     */
    private static void letTheMainWindowEdit()
    {
        Components.run(() -> ui.editorWindows().setEditLayoutEnabled(true));
    }

    /** The autonomy editor on the page, opened as the main window opens it. */
    private static LayoutEditor openedByTheMainWindow(LayoutEditor not) throws Exception
    {
        AbstractButton edit = MainWindow.part(ui, "editLayoutButton");

        assertTrue(edit.isEnabled(), "precondition: the main window's Edit is grey, so an editor would be refused with a"
            + " dialog");

        return openedBy(() -> ui.editorWindows().openAutonomyEditor(new TileKey(PAGE, 1, 1)), not);
    }

    /**
     * The editor one of the editor's own reopenings opens: a finding or guard notice on another page, or a link's other
     * end, each closing its window and having the main window open another.
     *
     * @param from the window the door is in, with nothing unsaved
     * @param door "finding", "notice" or "link"
     * @param page the page it goes to
     */
    private static LayoutEditor throughDoor(LayoutEditor from, String door, String page) throws Exception
    {
        assertNothingUnsaved(from);

        TileKey tile = new TileKey(page, 1, 1);
        AutonomyEditorPanel panel = AutonomyPanel.in(from);
        Runnable opening;

        if ("finding".equals(door))
        {
            opening = () -> AutonomyPanel.<Consumer<TileKey>>part(panel, "onJumpToPage").accept(tile);
        }
        else if ("notice".equals(door))
        {
            opening = () -> AutonomyPanel.<BiConsumer<TileKey, List<TileKey>>>part(panel, "onJumpToNotice")
                .accept(tile, new ArrayList<>());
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

    /** The autonomy editor the main window holds as open after this opening, once it is not `not` and has drawn its page. */
    private static LayoutEditor openedBy(Runnable opening, LayoutEditor not) throws Exception
    {
        Components.run(opening::run);

        boolean opened = Components.waitFor(() -> Components.onTheEventThread(() ->
        {
            LayoutEditor open = MainWindow.openEditor(ui);

            return open != null && open != not && open.isDisplayable() && open.isAutonomyMode()
                && EditorWindow.grid(open) != null;
        }), 20000);

        settleTheEditor();

        if (!opened) throw new AssertionError("precondition: no autonomy editor was opened - " + whatIsOpen());

        return MainWindow.openEditor(ui);
    }

    /** What the main window has open and says, for a failure to say what went wrong. */
    private static String whatIsOpen()
    {
        StringBuilder windows = new StringBuilder();

        for (Window w : Window.getWindows())
        {
            if (w.isDisplayable()) windows.append(w.getClass().getSimpleName()).append(w.isShowing() ? "(showing) " : " ");
        }

        String log = MainWindow.<LogPanel>part(ui, "logView").text();

        return "the window's editor " + MainWindow.openEditor(ui) + "; on its way " + MainWindow.part(ui, "editorOnItsWay")
            + "; windows " + windows + "; the log: " + log.substring(0, Math.min(1500, log.length()));
    }

    /** The page list's switch to the other page, in the same window. */
    private static void switchToTheOtherPage(LayoutEditor on) throws Exception
    {
        assertNothingUnsaved(on);

        EditorWindow.switchTo(on, OTHER_PAGE, true);
        settleTheEditor();

        assertTrue(on.isDisplayable(), "precondition: the page switch closed the window, so it was not a switch in place");
    }

    /** Closes an autonomy editor as its X does: the main window is told, as a bare dispose does not tell it. */
    private static void closeAsTheUserDoes(LayoutEditor on) throws Exception
    {
        assertNothingUnsaved(on);

        Components.run(() -> on.dispatchEvent(new WindowEvent(on, WindowEvent.WINDOW_CLOSING)));
        settleTheEditor();
    }

    /** Nothing to ask about on the screen, where the question would wait for an answer. */
    private static void assertNothingUnsaved(LayoutEditor on)
    {
        assertFalse(EditorWindow.hasUnsavedAutonomyWork(on), "precondition: the editor has unsaved work, so leaving it would"
            + " ask on the screen");
    }

    // ------------------------------------------------------------------------------------------------ the autonomy editor's keys

    /**
     * Control+O opens Station Settings on the square under the pointer (FR-111); with the pointer off the diagram and
     * no finding chosen it does nothing.
     *
     * MUTATION: drop the `over != null` branch from the key's handler in `LayoutEditor`.
     */
    @Test
    public void testControlOOpensTheSquareUnderThePointer() throws Exception
    {
        TileKey station = aStationOnThePage();
        AutonomyEditorPanel panel = AutonomyPanel.in(editor);

        Components.run(panel::closeStationWindows);
        pressKey(editor, KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK);

        assertNull(panel.stationSettingsWindow(), "with the pointer off the diagram and no finding, Control+O opened a window");

        // In one step: the real pointer moving moves the hover
        Components.run(() ->
        {
            EditorWindow.hover(editor, squareAt(editor, new Point(station.getX(), station.getY())));
            EditorWindow.key(editor, KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK);
        });
        Components.drain(1);

        assertNotNull(panel.stationSettingsWindow(), "Control+O over a station opened no window");

        assertEquals(panel.stationSettingsWindow().squareForTest(), station, "Control+O opened another square's window");

        Components.run(panel::closeStationWindows);
    }

    /**
     * A station's right-click menu shows Control+E, Control+O and Control+N on the items they do, and its window
     * names Control+S and Control+H on the controls they do.
     */
    @Test
    public void testTheStationMenuNamesItsKeys() throws Exception
    {
        TileKey station = aStationOnThePage();
        AutonomyEditorPanel panel = AutonomyPanel.in(editor);

        List<JMenuItem> items = itemsOf(Components.onTheEventThread(() ->
            panel.buildTileMenu(station, page.getComponent(station.getX(), station.getY()))));

        assertTrue(items.size() > 0, "precondition: the station's menu came back empty");

        JMenuItem length = byText(items, I18n.t("autosetup.ui.menuSetLength"));

        assertNotNull(length, "precondition: " + station + " offers no Segment Length item");

        assertEquals(length.getAccelerator(), LayoutEditor.LENGTH_KEY,
            "Segment Length does not show Control+E. Adam, OB-214: \"Set Segment Length needs a tooltip"
            + " that says Control+E\"");

        JMenuItem settings = byText(items, I18n.t("autosetup.ui.menuStationSettings"));

        assertNotNull(settings, "precondition: " + station + " offers no Station Settings item");

        assertEquals(settings.getAccelerator(), LayoutEditor.SETTINGS_KEY,
            "Station Settings does not show Control+O, the key that opens it");

        StationSettingsWindow window = StationDoors.open(panel, station);

        assertEquals(StationDoors.part(window, "station.name", JTextField.class).getToolTipText(),
            AutonomyEditorPanel.SHORTCUT_NAME, "the Name field does not say Control+S, the key that names the square under"
            + " the pointer");

        assertEquals(StationDoors.part(window, "station.home", JComboBox.class).getToolTipText(),
            AutonomyEditorPanel.SHORTCUT_HOME, "the Home Locomotive list does not say Control+H");

        StationDoors.close(window);

        // AND CONTROL+N, on the item that shows a station's name on a square (FR-086, Adam on MT-397: "let's add a hotkey
        // for 'show station name here' too").  Its tooltip says what a caption is, and keeps saying it.
        JMenuItem showHere = byText(items, I18n.t("autosetup.ui.menuShowStationHere"),
            I18n.t("autosetup.ui.menuShowStationHereNamed"), I18n.t("autosetup.ui.menuStationShowsItself"));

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
        String tip = AutonomyPanel.in(editor).getShowLengths().getToolTipText();

        assertTrue(tip != null && tip.contains(AutonomyEditorPanel.SHORTCUT_LENGTHS),
            "the Track Lengths toggle does not say Control+G: " + tip);
    }

    private static TileKey aStationOnThePage()
    {
        for (TileKey tile : session.getStore().getNamedTiles())
        {
            if (PAGE.equals(tile.getPage()) && session.getStore().isStation(tile)
                && page.getComponent(tile.getX(), tile.getY()) != null) return tile;
        }

        throw new AssertionError("no station on " + PAGE);
    }

    // ------------------------------------------------------------------------------------------------ the exit

    /**
     * The exit brings a minimized track editor back before it asks about its unsaved work (MT-703): a minimized window
     * hides the question it owns.
     *
     * MUTATION: ask without bringing the editor back, and this fails.
     */
    @Test
    public void testTheExitBringsAMinimisedEditorBackBeforeItAsks() throws Exception
    {
        LayoutEditor track = aTrackEditor();

        // SOMETHING UNSAVED, so the exit asks
        Components.run(() -> track.rotate(aTrackSquare(track)));

        assertTrue(Components.onTheEventThread(track::canUndo), "precondition: turning a square left the editor nothing"
            + " unsaved to ask about");

        PageWindow.minimize(track, true);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.switchDiscard"))))
        {
            boolean may = Components.onTheEventThread(track::maySettleBeforeExit);

            assertEquals(answering.questions().size(), 1, "precondition: the exit did not ask about the turned square");

            Answering.Question asked = answering.questions().get(0);

            assertTrue(may, "precondition: Discard did not let the exit go on");

            assertTrue(asked.owner == track, "the exit's question about the editor's unsaved work is owned by " + asked.owner
                + ", not by the editor");

            assertFalse(asked.ownerMinimized, "the exit asked about the editor's unsaved work while the editor was still"
                + " minimised - where the question it owns cannot be seen");
        }
    }

    // ------------------------------------------------------------------------------------------------ the editors and their squares

    /** The track diagram editor on the page, open and settled; closed after the claim. */
    private static LayoutEditor aTrackEditor() throws Exception
    {
        return anEditor(false);
    }

    /** The same in autonomy mode, on the setup the main window holds now. */
    private static LayoutEditor anAutonomyEditor() throws Exception
    {
        return anEditor(true);
    }

    private static LayoutEditor anEditor(boolean autonomy) throws Exception
    {
        LayoutEditor built = Components.onTheEventThread(() ->
        {
            LayoutEditor made = new LayoutEditor(page, 30, ui, 0);

            made.render();

            if (autonomy) made.setAutonomyMode(ui.getAutonomySession());

            return made;
        });

        settleTheEditor();

        return built;
    }

    /**
     * Lets an editor just rendered finish its posted build, and moves it off the screen: a real pointer resting where the
     * window appears is told it has arrived over a part nothing listens on, which takes a simulated hover's outline off
     * part way through a claim.
     */
    private static void settleTheEditor() throws Exception
    {
        Components.drain(20);

        Components.run(() ->
        {
            for (LayoutEditor open : EditorWindow.editors())
            {
                if (open.isShowing() && open.getX() > -5000) open.setLocation(-8000, -8000);
            }
        });

        Thread.sleep(500);

        Components.drain(20);
    }

    /** The label the editor's grid holds now at a square. */
    private static LayoutLabel squareAt(LayoutEditor on, Point at)
    {
        LayoutLabel square = EditorWindow.square(on, at.x, at.y);

        if (square == null) throw new AssertionError("precondition: no square at " + at.x + "," + at.y);

        return square;
    }

    private static LayoutLabel twoToTheRight(LayoutEditor on, Point at)
    {
        return squareAt(on, new Point(at.x + 2, at.y));
    }

    /** The tile the editor's page holds now at a square. */
    private static LayoutDiagramComponent tileAt(LayoutEditor on, Point at)
    {
        return on.getMarklinLayout().getComponent(at.x, at.y);
    }

    private static boolean isTrack(LayoutLabel square)
    {
        return square != null && !square.isSpacer() && square.getComponent() != null && !square.getComponent().isText();
    }

    /** A square with track on it. */
    private static LayoutLabel aTrackSquare(LayoutEditor on)
    {
        return EditorWindow.squares(on).stream().filter(square -> isTrack(square)).findFirst()
            .orElseThrow(() -> new AssertionError("precondition: no track square on the page"));
    }

    private static LayoutLabel aBlankSquare(LayoutEditor on)
    {
        return EditorWindow.squares(on).stream().filter(square -> square.getComponent() == null).findFirst()
            .orElseThrow(() -> new AssertionError("precondition: no blank square"));
    }

    /** Where a square with track is that has a square two to its right. */
    private static Point aTrackSquareWithRoom(LayoutEditor on)
    {
        for (int y = 1; y < 20; y++)
        {
            for (int x = 1; x < 20; x++)
            {
                LayoutLabel there = EditorWindow.square(on, x + 2, y);

                if (isTrack(EditorWindow.square(on, x, y)) && there != null && !there.isSpacer()) return new Point(x, y);
            }
        }

        throw new AssertionError("precondition: no track square with a square two to its right on the page");
    }

    /** Where a tile is that turns and has an address, so its menu offers every item. */
    private static Point aSwitchSquare(LayoutEditor on)
    {
        for (int x = page.getMinx(); x <= page.getMaxx(); x++)
        {
            for (int y = page.getMiny(); y <= page.getMaxy(); y++)
            {
                LayoutDiagramComponent tile = page.getComponent(x, y);

                if (tile != null && !tile.isText() && tile.isClickable() && tile.getNumOrientations() > 1
                    && EditorWindow.square(on, x, y) != null) return new Point(x, y);
            }
        }

        throw new AssertionError("precondition: no switch on " + PAGE);
    }

    // ------------------------------------------------------------------------------------------------ gestures, and the event thread after them

    private static void hoverOver(LayoutEditor on, LayoutLabel square) throws Exception
    {
        EditorWindow.hover(on, square);
        Components.drain(10);
    }

    private static void clickOn(LayoutEditor on, LayoutLabel square, int button) throws Exception
    {
        EditorWindow.click(on, square, button, 0);
        Components.drain(10);
    }

    /** A box drawn from one square into another with these keys held, the button still down. */
    private static void drawABox(LayoutEditor on, LayoutLabel from, LayoutLabel to, int keys) throws Exception
    {
        Components.run(() ->
        {
            EditorWindow.hover(on, from);
            EditorWindow.press(on, from, keys);
            EditorWindow.hover(on, to);
            EditorWindow.drag(on, from, keys);
        });
        Components.drain(10);
    }

    private static void releaseOn(LayoutEditor on, LayoutLabel square) throws Exception
    {
        EditorWindow.release(on, square, 0);
        Components.drain(10);
    }

    private static void pressKey(LayoutEditor on, int code, int modifiers) throws Exception
    {
        EditorWindow.key(on, code, modifiers);
        Components.drain(10);
    }

    private static void escape(LayoutEditor on) throws Exception
    {
        pressKey(on, KeyEvent.VK_ESCAPE, 0);
    }

    private static void clickTheGridBox(LayoutEditor on) throws Exception
    {
        Components.run(() -> on.setShowGrid(!LayoutGrid.showGrid()));
        Components.drain(10);
    }

    /** Picks a square and the one to its right with Shift, and rests the pointer on the one below it: where that is. */
    private static Point pickTwoAndHoverBelow(LayoutEditor on, Point at) throws Exception
    {
        Point below = new Point(at.x, at.y + 1);

        EditorWindow.keepThePointerOn(on, below.x, below.y);

        Components.run(() ->
        {
            for (int x = at.x; x < at.x + 2; x++)
            {
                EditorWindow.click(on, squareAt(on, new Point(x, at.y)), MouseEvent.BUTTON1, InputEvent.SHIFT_DOWN_MASK);
            }

            EditorWindow.hover(on, squareAt(on, below));
        });
        Components.drain(10);

        return below;
    }

    private static void enterTheMargin(LayoutEditor on) throws Exception
    {
        EditorWindow.enterTheMargin(on);
        Components.drain(10);
    }

    /** The pointer arriving on a component of the editor, as the toolkit tells it. */
    private static void arriveOn(Component component) throws Exception
    {
        Components.run(() -> component.dispatchEvent(new MouseEvent(component, MouseEvent.MOUSE_ENTERED,
            System.currentTimeMillis(), 0, 2, 2, 0, false)));
        Components.drain(10);
    }

    /** The pointer leaving a square for a point of `onto`, as AWT tells the square. */
    private static void leave(Component square, Component onto, int x, int y) throws Exception
    {
        Components.run(() -> dispatchExit(square, onto, x, y));
        Components.drain(10);
    }

    /** For the middle of another component, or of itself, when something opened over it. */
    private static void leaveOnto(Component square, Component onto) throws Exception
    {
        leave(square, onto, onto.getWidth() / 2, onto.getHeight() / 2);
    }

    private static void leaveTheSquares(Component from) throws Exception
    {
        leave(from, from.getParent(), -20, -20);
    }

    private static void dispatchExit(Component square, Component onto, int x, int y)
    {
        Point at = SwingUtilities.convertPoint(onto, x, y, square);

        square.dispatchEvent(new MouseEvent(square, MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, at.x, at.y, 0,
            false));
    }

    private static boolean wearsTheHover(LayoutEditor on, JLabel square)
    {
        return EditorWindow.wears(on, square, Outline.HOVERED);
    }

    private static boolean anyWearsTheHover(LayoutEditor on)
    {
        return !EditorWindow.wearing(on, Outline.HOVERED).isEmpty();
    }

    // ------------------------------------------------------------------------------------------------ a menu's items

    /** Every item of a menu and of its submenus. */
    private static List<JMenuItem> itemsOf(MenuElement menu)
    {
        List<JMenuItem> out = new ArrayList<>();

        for (MenuElement element : menu.getSubElements())
        {
            if (element instanceof JMenuItem) out.add((JMenuItem) element);

            out.addAll(itemsOf(element));
        }

        return out;
    }

    /** The first item that reads one of these, or null. */
    private static JMenuItem byText(List<JMenuItem> items, String... texts)
    {
        for (JMenuItem item : items) if (Arrays.asList(texts).contains(item.getText())) return item;

        return null;
    }
}
