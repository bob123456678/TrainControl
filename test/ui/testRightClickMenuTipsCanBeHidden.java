package ui;

import java.awt.Component;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JToolTip;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.HoverTooltips;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Components;
import support.EditorWindow;
import support.Keys;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.OwnClipboard;
import support.PageWindow;
import support.Railway;
import support.Reflect;
import support.StandingTrain;

/**
 * Preferences > Hide Hover Tooltips (FR-168, FR-199): off, menus keep their tooltips and keys; on, every item of any
 * menu (the menu bar's and left-click pop-ups included, D37 on MT-910) shows no key, and every enabled one no tooltip; a
 * closed menu's items have their own tips and keys back; the keys act either way; the choice is stored; tooltips
 * outside menus are untouched.  The menus are opened as a user opens them: right-clicks, clicks on the menu bar and on
 * a button.
 */
public class testRightClickMenuTipsCanBeHidden
{
    private static final long PATIENCE_MS = 20000;

    private static final Pattern HOTKEY = Pattern.compile("(?:(?:Control|Alt)[+-]\\w+|Delete)");

    private static final KeyStroke CONTROL_W = KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK);

    private static Railway railway;
    private static TrainControlUI ui;
    private static LayoutPopupWindow page;
    private static TileKey mainB;
    private static String wasStored;
    private static int tooltipDelay;
    private static boolean lastEditorWasAutonomy;

    /** A window with a menu of the claim's own, or null. */
    private static JFrame standIn;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        OwnClipboard.take();

        railway = Railway.open("live-snapshot");
        ui = railway.ui;

        Components.settle();

        mainB = StandingTrain.squareNamed(ui.getAutonomySession(), "BottomMainB");

        MainWindow.showThePageOf(ui, mainB);

        page = PageWindow.open(ui);
        wasStored = TrainControlUI.getPrefs().get(HoverTooltips.PREF, null);
        tooltipDelay = ToolTipManager.sharedInstance().getInitialDelay();
        lastEditorWasAutonomy = Preference.EDIT_OPENS_AUTONOMY.flag();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            PageWindow.close(page);

            if (railway != null) railway.close();
        }
        finally
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, lastEditorWasAutonomy);

            OwnClipboard.giveBack();
        }
    }

    /** What a claim opened is closed and the setting, its checkbox and the tooltips' delay are as they were. */
    @AfterMethod(alwaysRun = true)
    public void putItBack()
    {
        if (page == null) return;

        Mouse.closeMenus();

        if (standIn != null) Components.run(standIn::dispose);

        standIn = null;

        closeEditors();
        ToolTipManager.sharedInstance().setInitialDelay(tooltipDelay);
        tick(false);

        if (wasStored == null) TrainControlUI.getPrefs().remove(HoverTooltips.PREF);
        else TrainControlUI.getPrefs().put(HoverTooltips.PREF, wasStored);
    }

    /** The setting alone, without its checkbox. */
    private static void hide(boolean on)
    {
        TrainControlUI.getPrefs().putBoolean(HoverTooltips.PREF, on);
    }

    /** The setting through its checkbox in Preferences. */
    private static void tick(boolean on)
    {
        if (checkbox().isSelected() != on) Components.run(checkbox()::doClick);
    }

    private static AbstractButton checkbox()
    {
        return Components.withText(ui, I18n.t("ui.main.toolbar.hideRightClickTips"));
    }

    // ------------------------------------------------------------------------------------------ the menus

    private enum Door { LOC_BUTTON, MAIN_DIAGRAM, PAGE_DIAGRAM, EDITOR }

    /** The doors that need no editor: an open editor changes what the diagram menus offer. */
    private static final Door[] DIAGRAM_AND_BUTTON = {Door.LOC_BUTTON, Door.MAIN_DIAGRAM, Door.PAGE_DIAGRAM};

    /** What the items of an open menu and its submenus showed, by their text. */
    private static final class Shown
    {
        /** Each item's tooltip, null for none. */
        final Map<String, String> tips = new LinkedHashMap<>();

        /** The items that were grayed: they keep their tips, which say why. */
        final Set<String> grayed = new HashSet<>();

        /** The keys at the items' right: ticked, the setting hides them (FR-199). */
        final Map<String, KeyStroke> keys = new HashMap<>();

        void add(String name, JMenuItem item, String tip)
        {
            tips.put(name, tip);

            if (!item.isEnabled()) grayed.add(name);
            if (item.getAccelerator() != null) keys.put(name, item.getAccelerator());
        }

        /** Whether an item shows a tooltip that says more than a key. */
        boolean hasASentence()
        {
            return tips.values().stream().anyMatch(tip -> tip != null && !isHotkey(tip));
        }
    }

    private static boolean isHotkey(String tip)
    {
        return tip != null && HOTKEY.matcher(tip).matches();
    }

    /** What a menu's items show, asked of the items. */
    private static Shown read(JPopupMenu menu)
    {
        return Components.onTheEventThread(() ->
        {
            Shown read = new Shown();

            read(menu.getComponents(), read);

            return read;
        });
    }

    private static void read(Component[] items, Shown into)
    {
        for (Component each : items)
        {
            if (each instanceof JMenuItem) into.add(((JMenuItem) each).getText(), (JMenuItem) each,
                ((JMenuItem) each).getToolTipText());

            if (each instanceof JMenu) read(((JMenu) each).getMenuComponents(), into);
        }
    }

    /** Right-clicks a door as a user does, reads the menu, and closes it. */
    private static Shown menuOf(Door door) throws Exception
    {
        JPopupMenu menu = rightClicked(targetOf(door), door.toString());
        Shown shown = read(menu);

        Mouse.closeMenus();
        Components.settle();

        return shown;
    }

    private static Component targetOf(Door door) throws Exception
    {
        switch (door)
        {
            case LOC_BUTTON:
                JButton key = MainWindow.key(ui, KeyEvent.VK_A);

                Components.select(key);

                return key;

            case MAIN_DIAGRAM:
                Components.select(MainWindow.<Component>part(ui, "LayoutList"));

                return MainWindow.awaitTileIn(ui, ui, mainB);

            case PAGE_DIAGRAM:
                return MainWindow.awaitTileIn(ui, page, mainB);

            default:
                return anEditorTile();
        }
    }

    private static JPopupMenu rightClicked(Component target, String what)
    {
        assertNotNull(target, "precondition: nothing to right-click for " + what);

        JPopupMenu menu = Mouse.rightClick(target, PATIENCE_MS);

        assertNotNull(menu, "a right-click for " + what + " opened no menu");

        return menu;
    }

    /** A square of the track editor, opened by Manage Pages when none is open. */
    private static Component anEditorTile() throws Exception
    {
        if (EditorWindow.editors().isEmpty())
        {
            // Manage Pages opens the kind of editor used last, whichever claim or class that was (OB-727)
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);

            Components.press(Components.withText(ui, I18n.t("ui.main.toolbar.managePages")));

            assertTrue(Components.waitFor(() -> !EditorWindow.editors().isEmpty(), PATIENCE_MS),
                "precondition: Manage Pages opened no editor");

            Components.settle();
        }

        LayoutEditor editor = EditorWindow.editors().get(0);

        assertFalse(editor.isAutonomyMode(), "precondition: Manage Pages opened the autonomy editor, not the track editor");

        assertTrue(Components.waitFor(() -> aSquareShowing(editor) != null, PATIENCE_MS),
            "precondition: the editor draws no squares");

        return aSquareShowing(editor);
    }

    private static LayoutLabel aSquareShowing(LayoutEditor editor)
    {
        return Components.find(editor, LayoutLabel.class, Component::isShowing);
    }

    /** The same items as before hiding, each showing what hiding leaves: a grayed one its reason, any other nothing. */
    private static void assertOnlyReasonsLeft(String which, Shown before, Shown after)
    {
        assertEquals(after.tips.keySet(), before.tips.keySet(), which + " offers other items on the second opening");

        for (Map.Entry<String, String> item : before.tips.entrySet())
        {
            assertEquals(after.tips.get(item.getKey()), before.grayed.contains(item.getKey()) ? item.getValue() : null,
                which + ": \"" + item.getKey() + "\" was \"" + item.getValue() + "\" and now shows the wrong thing");
        }
    }

    // ---------------------------------------------------------------------------------------------- claims

    /**
     * Off, which is how it starts, every right-click menu keeps its tooltips: the diagram menus' sentences.  The
     * locomotive button's menu shows its keys on the items' right, so no tooltip there names one.
     *
     * MUTATION: strip the tips even when the setting is off.
     */
    @Test
    public void testOffTheMenusKeepTheirTips() throws Exception
    {
        TrainControlUI.getPrefs().remove(HoverTooltips.PREF);

        assertFalse(HoverTooltips.hidden(), "the setting is not off by default");

        for (Door door : DIAGRAM_AND_BUTTON)
        {
            Shown shown = menuOf(door);

            if (door == Door.LOC_BUTTON)
            {
                assertFalse(shown.keys.isEmpty(), door + ": no item shows its key");
                assertFalse(shown.tips.values().stream().anyMatch(tip -> isHotkey(tip)), door + ": a tooltip names a key: "
                    + shown.tips);
            }
            else assertTrue(shown.hasASentence(), door + ": no sentence tooltip: " + shown.tips);
        }
    }

    /**
     * On, no enabled item of any right-click menu has a tooltip, and the locomotive button's menu shows no key on its
     * items' right (FR-199).
     *
     * MUTATION: skip the strip of the keys (the key menu shows its keys), or of the tips (the sentences stay).
     */
    @Test
    public void testNoTipOrKeyRemainsWhenHidden() throws Exception
    {
        for (Door door : DIAGRAM_AND_BUTTON)
        {
            hide(false);

            Shown before = menuOf(door);

            hide(true);

            Shown after = menuOf(door);

            assertOnlyReasonsLeft(door.toString(), before, after);

            if (door == Door.LOC_BUTTON)
            {
                assertFalse(before.keys.isEmpty(), door + ": no item shows a key to prove");
                assertEquals(after.keys, Collections.emptyMap(), door + ": the menu still shows keys");
            }
            else
            {
                assertTrue(before.tips.entrySet().stream().anyMatch(item -> item.getValue() != null
                    && !before.grayed.contains(item.getKey())), door + ": no sentence tooltip to prove hidden: " + before.tips);
            }
        }
    }

    /**
     * The track editor's right-click menu: hidden, its items show no key on their right and its enabled items no tip;
     * off again, the very keys and tips are back.
     *
     * MUTATION: skip the strip of the keys (the keys stay while hidden).
     */
    @Test
    public void testTheTrackEditorsMenuFollowsTheSetting() throws Exception
    {
        hide(false);

        Shown before = menuOf(Door.EDITOR);

        assertFalse(before.keys.isEmpty(), "the editor menu shows no key");

        hide(true);

        Shown hidden = menuOf(Door.EDITOR);

        assertOnlyReasonsLeft("the editor menu", before, hidden);
        assertEquals(hidden.keys, Collections.emptyMap(), "hidden, the editor menu still shows keys");

        hide(false);

        Shown again = menuOf(Door.EDITOR);

        assertEquals(again.tips, before.tips, "the editor menu's tips did not come back");
        assertEquals(again.keys, before.keys, "the editor menu's keys did not come back");
    }

    /**
     * The menu bar's Locomotives menu, built at start-up and opened by a click on its title: ticked through the
     * Preferences checkbox, its items show no key; cleared, they show the very keys the window's shortcut table acts on,
     * without a restart (FR-199).
     *
     * MUTATION: skip the strip of the keys (the keys stay while ticked).
     */
    @Test
    public void testTheMenuBarShowsItsKeysOnlyWhileTipsShow() throws Exception
    {
        hide(false);

        for (boolean ticked : new boolean[] {false, true, false})
        {
            tick(ticked);
            keysOfTheLocomotivesMenu(!ticked);
        }
    }

    /** Opens the bar's menu by a click, checks that three of its items show their keys or none, and closes it. */
    private static void keysOfTheLocomotivesMenu(boolean shown) throws Exception
    {
        JMenu title = MainWindow.part(ui, "locomotiveMenu");

        // Each item by its field, and the name the window's shortcut table has for what it does
        String[][] rows = {{"quickFindMenuItem", "find a locomotive"}, {"viewDatabaseMenuItem", "choose a locomotive"},
            {"addLocomotiveMenuItem", "add a locomotive"}};

        Mouse.click(title);

        assertTrue(Components.waitFor(title::isPopupMenuVisible, PATIENCE_MS), "the menu did not open");

        Components.settle();

        for (String[] row : rows)
        {
            JMenuItem item = MainWindow.part(ui, row[0]);

            assertEquals(Components.onTheEventThread(item::getAccelerator),
                shown ? TrainControlUI.KeyShortcuts.named(row[1]).stroke() : null,
                "\"" + item.getText() + "\" shows the wrong key " + (shown ? "with tips shown" : "while ticked"));
        }

        Mouse.closeMenus();
        Components.settle();
    }

    /**
     * Ticked, a menu bar menu the keyboard opens (Right or Left arrow across an open bar sets the menu and its pop-up in
     * one step, so the pop-up is sized with its keys first) is as wide as its items without the key column (FR-199).
     *
     * MUTATION: leave out `HoverTooltips.apply`'s `pack()` of a showing pop-up, and it keeps the keys' width.
     */
    @Test(timeOut = 120000)
    public void testAMenuTheKeyboardOpensIsSizedWithoutItsKeys() throws Exception
    {
        // A stand-in bar whose items are short, so the key column is most of the width
        JMenu menu = new JMenu("Stand-in");
        JMenuItem keyed = new JMenuItem("Go");
        JMenuBar bar = new JMenuBar();

        hide(true);

        Components.run(() ->
        {
            ControlHints.showShortcut(keyed, KeyStroke.getKeyStroke(KeyEvent.VK_1, InputEvent.CTRL_DOWN_MASK));

            menu.add(keyed);
            bar.add(menu);

            standIn = new JFrame("stand-in");
            standIn.setJMenuBar(bar);
            standIn.setSize(300, 200);
            standIn.setVisible(true);
        });
        Components.settle();

        Components.run(() -> MenuSelectionManager.defaultManager().setSelectedPath(
            new MenuElement[] {bar, menu, menu.getPopupMenu()}));

        assertTrue(Components.waitFor(menu::isPopupMenuVisible, PATIENCE_MS), "the menu did not open");

        Components.settle();

        assertNull(Components.onTheEventThread(keyed::getAccelerator), "precondition: the menu shows its key");

        int width = Components.onTheEventThread(() -> menu.getPopupMenu().getWidth());
        int wanted = Components.onTheEventThread(() -> menu.getPopupMenu().getPreferredSize().width);

        assertEquals(width, wanted, "the menu the keyboard opened is as wide as its key made it");
    }

    /**
     * Ticked, with a key's menu open and showing no keys, Control+C still copies the key's train: only the display
     * changes, never what the keys do.
     *
     * MUTATION: the setting turns the keys off with their hints (`row.run` skipped while it is on).
     */
    @Test
    public void testAKeyActsWhileItsHintIsHidden() throws Exception
    {
        Component keyboard = MainWindow.part(ui, "KeyboardTab");
        JButton s = MainWindow.key(ui, KeyEvent.VK_S);
        JButton a = MainWindow.key(ui, KeyEvent.VK_A);

        // S copied first, so that a copy of A is seen to happen
        Keys.press(keyboard, KeyEvent.VK_S);
        Keys.press(keyboard, KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);

        assertSame(MainWindow.<Object>part(ui, "copyTargetButton"), s, "precondition: Control+C did not copy S");

        hide(true);

        Keys.press(keyboard, KeyEvent.VK_A);
        Components.select(a);

        assertEquals(read(rightClicked(a, "A")).keys, Collections.emptyMap(), "precondition: the key's menu shows keys");

        Keys.press(keyboard, KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);

        assertSame(MainWindow.<Object>part(ui, "copyTargetButton"), a, "Control+C did not copy A while its menu hid the key");
    }

    /**
     * The checkbox in Preferences writes the choice, and it starts off.
     *
     * MUTATION: the item's action leaves the preference alone.
     */
    @Test
    public void testTheSettingIsStoredByItsCheckbox() throws Exception
    {
        TrainControlUI.getPrefs().remove(HoverTooltips.PREF);

        assertNotNull(checkbox(), "Preferences has no Hide Right-Click Menu Tips");
        assertFalse(checkbox().isSelected(), "the setting does not start off");

        Components.run(checkbox()::doClick);

        assertTrue(TrainControlUI.getPrefs().getBoolean(HoverTooltips.PREF, false), "ticking the item stored nothing");
        assertTrue(HoverTooltips.hidden(), "ticked, the setting is not on");

        Components.run(checkbox()::doClick);

        assertFalse(TrainControlUI.getPrefs().getBoolean(HoverTooltips.PREF, true), "clearing the item stored nothing");
    }

    /**
     * On, a button's tooltip is as it was while right-click menus and a menu bar menu are open and after they close.
     *
     * MUTATION: strip the tip of every component in an open menu's window, not only the menu's items.
     */
    @Test
    public void testTipsOutsideMenusAreUntouched() throws Exception
    {
        hide(false);

        AbstractButton button = MainWindow.part(ui, "OnButton");
        String buttonTip = button.getToolTipText();

        assertNotNull(buttonTip, "precondition: the button has no tooltip");

        hide(true);

        menuOf(Door.LOC_BUTTON);
        menuOf(Door.MAIN_DIAGRAM);

        // Opened as a click on it does
        Components.run(preferencesMenu()::doClick);
        Components.settle();

        assertEquals(button.getToolTipText(), buttonTip, "a button lost its tooltip while a menu was open");

        Mouse.closeMenus();

        assertEquals(button.getToolTipText(), buttonTip, "a button lost its tooltip");
    }

    private static JMenu preferencesMenu()
    {
        return MainWindow.part(ui, "interfaceMenu");
    }

    /**
     * Every item of the track diagram's Bulk Tools submenu follows the setting: ticked, an enabled item shows no
     * sentence and a grayed one keeps its reason; cleared, every tip is back as it was.
     *
     * MUTATION: build the Bulk Tools submenu after the tips are taken off, and its items keep their sentences.
     */
    @Test
    public void testEveryBulkToolsItemFollowsTheSetting() throws Exception
    {
        String[] keys = {"autosetup.ui.menuMassAssignLengths", "autosetup.ui.menuMassAssignMaxTrainLengths",
            "autosetup.ui.menuMassAssignTrainLengthsCounted", "autolayout.ui.menuClearAllTrackLengths",
            "autolayout.ui.menuClearAllMaxTrainLengths", "autolayout.ui.menuAllowEveryPath",
            "autolayout.ui.menuHomeEveryTrainWhereItStands", "autolayout.ui.menuPlaceEveryTrainAtHome",
            "autolayout.ui.menuClearAllHomeLocomotives", "autolayout.ui.menuClearLocomotives",
            "autosetup.ui.menuActivateAllTrains", "autosetup.ui.menuDeactivateAllTrains"};

        hide(false);

        Shown off = menuOf(Door.MAIN_DIAGRAM);

        hide(true);

        Shown on = menuOf(Door.MAIN_DIAGRAM);

        int enabled = 0;
        int grayed = 0;

        for (String key : keys)
        {
            String[] around = I18n.f(key, "@@").split("@@", -1);

            for (String label : off.tips.keySet())
            {
                // The diagram's menu has no page, so the two Mass Assign lengths are not on it
                if (label == null || !label.startsWith(around[0]) || !label.endsWith(around[around.length - 1])) continue;

                boolean isGray = off.grayed.contains(label);

                if (isGray) grayed++;
                else enabled++;

                assertEquals(on.tips.get(label), isGray ? off.tips.get(label) : null,
                    "\"" + label + "\" does not follow the setting while it is ticked");
            }
        }

        assertTrue(enabled > 0 && grayed > 0, "precondition: the diagram's Bulk Tools has " + enabled + " enabled and "
            + grayed + " grayed items");

        hide(false);

        assertEquals(menuOf(Door.MAIN_DIAGRAM).tips, off.tips, "cleared, the Bulk Tools tips are not as they were");
    }

    // ------------------------------------------------------------------------------------------ a stand-in's pop-up

    /**
     * Ticked, a closed menu's items have their own tips and keys back at once, not only when it next opens: code that
     * saves an item's tooltip, as graying a Layout menu item for a run does, must never save a hidden one.
     *
     * MUTATION: put the tips back on the next opening instead of at the close.
     */
    @Test
    public void testAClosedMenuHasItsOwnTipsBack() throws Exception
    {
        hide(true);

        JPopupMenu menu = openedByALeftClick();
        JMenuItem accelerated = Menus.item(menu, "Accelerated");

        assertNull(read(menu).tips.get("Sentence"), "precondition: the open menu kept its sentence");
        assertNull(accelerated.getAccelerator(), "precondition: the open menu kept its key");

        Mouse.closeMenus();
        Components.settle();

        Map<String, String> tips = read(menu).tips;

        assertEquals(tips.get("Sentence"), "An explanation.", "closed, an item has not got its own tip back");
        assertEquals(tips.get("Grayed"), "Close the editor first.", "closed, a grayed item lost its tip");
        assertEquals(tips.get("Keyed"), "Control+Q", "closed, a hotkey item has not got its own tip back");
        assertEquals(accelerated.getAccelerator(), CONTROL_W, "closed, an item has not got its own key back");
    }

    /**
     * A grayed item keeps its tooltip, which says why it is grayed; an enabled item beside it loses its sentence, and
     * one whose tip names a key loses that too.
     *
     * MUTATION: strip grayed items too.
     */
    @Test
    public void testAGrayedItemKeepsItsTip() throws Exception
    {
        hide(true);

        Map<String, String> tips = read(rightClicked(aButtonWithAPopup(true), "the stand-in")).tips;

        assertEquals(tips.get("Grayed"), "Close the editor first.", "a grayed item lost its reason");
        assertNull(tips.get("Sentence"), "an enabled item kept its sentence");
        assertNull(tips.get("Keyed"), "an item kept a tip that names a key");
    }

    /**
     * An item with a shortcut of its own (an accelerator) shows neither the shortcut nor its tip.
     *
     * MUTATION: skip the strip of the keys.
     */
    @Test
    public void testAnItemsOwnShortcutGoesWithItsTip() throws Exception
    {
        hide(true);

        JPopupMenu menu = rightClicked(aButtonWithAPopup(true), "the stand-in");

        assertNull(read(menu).tips.get("Accelerated"), "the item kept its tip");
        assertNull(Menus.item(menu, "Accelerated").getAccelerator(), "the item still shows its shortcut");
    }

    /**
     * A pop-up opened by a left-click, such as a button's drop-down, hides its tips as a right-click menu does (D37 on
     * MT-910): a grayed item keeps its reason, and an item whose tip names a key shows nothing.
     *
     * MUTATION: hide the tips in right-click menus only.
     */
    @Test
    public void testALeftClickPopupHidesItsTipsToo() throws Exception
    {
        hide(true);

        Map<String, String> tips = read(openedByALeftClick()).tips;

        assertNull(tips.get("Sentence"), "a left-click pop-up kept a sentence");
        assertEquals(tips.get("Grayed"), "Close the editor first.", "a left-click pop-up's grayed item lost its reason");
        assertNull(tips.get("Keyed"), "a left-click pop-up's item kept a tip that names a key");
    }

    /** The stand-in's pop-up, opened by a left-click on its button. */
    private static JPopupMenu openedByALeftClick() throws Exception
    {
        JButton button = aButtonWithAPopup(false);

        JPopupMenu menu = Mouse.menuBy(() ->
        {
            Mouse.enter(button);
            Mouse.click(button);
        }, PATIENCE_MS);

        assertNotNull(menu, "the left-click opened no pop-up");

        return menu;
    }

    /** The one button of the stand-in window, which opens a pop-up of four items on a right-click or on a left-click. */
    private static JButton aButtonWithAPopup(boolean onRightClick) throws Exception
    {
        ApplicationLook.installLookAndFeel();

        JButton button = new JButton("stand-in");

        Components.run(() ->
        {
            JPopupMenu menu = new JPopupMenu();

            add(menu, "Sentence", "An explanation.");
            add(menu, "Grayed", "Close the editor first.").setEnabled(false);
            add(menu, "Keyed", "Control+Q");
            add(menu, "Accelerated", "Closes it.  Shortcut: Control+Q.").setAccelerator(CONTROL_W);

            if (onRightClick)
            {
                button.addMouseListener(new MouseAdapter()
                {
                    @Override
                    public void mouseReleased(MouseEvent e)
                    {
                        if (e.isPopupTrigger()) menu.show(button, e.getX(), e.getY());
                    }
                });
            }
            else button.addActionListener(e -> menu.show(button, 0, button.getHeight()));

            standIn = new JFrame("stand-in");
            standIn.add(button);
            standIn.pack();
            standIn.setVisible(true);
        });
        Components.settle();

        return button;
    }

    private static JMenuItem add(JPopupMenu menu, String text, String tip)
    {
        JMenuItem item = new JMenuItem(text);

        item.setToolTipText(tip);
        menu.add(item);

        return item;
    }

    // ------------------------------------------------------------------------------------------ the editors

    /** Closes every editor by its close box, as the user does: disposed, the main window would still count it open. */
    private static void closeEditors()
    {
        for (LayoutEditor editor : EditorWindow.editors())
        {
            SwingUtilities.invokeLater(() -> editor.dispatchEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSING)));
        }

        // Until the main window would open one again: its menus gray what an editor holds, and give it back late.
        assertTrue(Components.waitFor(() -> EditorWindow.editors().isEmpty()
            && ui.editorWindows().whyAutonomyEditorCannotOpen() == null, PATIENCE_MS), "an editor did not close: "
            + EditorWindow.titles() + " " + ui.editorWindows().whyAutonomyEditorCannotOpen());

        Components.settle();
    }

    /**
     * Ticked, the autonomy editor's menu bar, hovered through its window, shows Find a Point... with no key and no tip
     * (its tip names the key).
     *
     * MUTATION: skip the strip of the keys (Ctrl+F shows).
     */
    @Test(timeOut = 300000)
    public void testTheEditorsMenuBarHidesItsKey() throws Exception
    {
        hide(true);

        LayoutEditor autonomy = theAutonomyEditorOnThePage();
        Shown shown = hoveredBar(Components.onTheEventThread(() -> autonomy.getJMenuBar().getMenu(0)));
        String find = I18n.t("layout.ui.menuFindAPoint");

        assertTrue(shown.tips.containsKey(find), "precondition: no Find a Point...: " + shown.tips);
        assertNull(shown.tips.get(find), "Find a Point... shows a tip");
        assertEquals(shown.keys, Collections.emptyMap(), "the editor's menu shows keys");
    }

    /** The autonomy editor on the page of BottomMainB, once it draws its squares. */
    private static LayoutEditor theAutonomyEditorOnThePage()
    {
        String on = mainB.getPage();

        Components.run(() -> ui.openLayoutEditor(on, true, null));

        assertTrue(Components.waitFor(() ->
        {
            LayoutEditor editor = EditorWindow.editorOn(on);

            return editor != null && editor.getJMenuBar() != null && editor.isAutonomyMode()
                && aSquareShowing(editor) != null;
        }, PATIENCE_MS), "precondition: no editor opened on " + on + ": " + EditorWindow.titles());

        Components.settle();

        return EditorWindow.editorOn(on);
    }

    /**
     * The setting sits under Remember Window Locations, above the divider (MT-910).
     *
     * MUTATION: add the item at the end of Preferences again.
     */
    @Test
    public void testTheSettingSitsUnderRememberWindowLocations() throws Exception
    {
        List<Component> items = Components.onTheEventThread(() -> Arrays.asList(preferencesMenu().getMenuComponents()));

        int remember = items.indexOf(Components.withText(ui, I18n.t("ui.main.toolbar.rememberWindowLoc")));
        int hide = items.indexOf(checkbox());

        assertTrue(remember >= 0 && hide >= 0, "precondition: Preferences lacks one of the two items");

        assertEquals(hide, remember + 1, "the setting is not directly under Remember Window Locations");

        assertTrue(items.get(hide + 1) instanceof JPopupMenu.Separator, "the divider does not follow the setting");
    }

    // ------------------------------------------------------------------------------------------ hovered, as a user reads tips

    /**
     * As the owner tests it (D37 on MT-910): ticked through the Preferences checkbox, the track diagram's autonomy menu
     * over a station with a train and the menu bar's Preferences menu, each hovered item by item through its window,
     * show only grayed items' reasons; cleared, both show every tip they showed before, without a restart.
     *
     * MUTATION: hide the tips in right-click menus only (the Preferences menu keeps its sentences while ticked).
     */
    @Test(timeOut = 300000)
    public void testTheDiagramAndTheMenuBarFollowTheCheckbox() throws Exception
    {
        hide(false);
        tick(false);

        Components.select(MainWindow.<Component>part(ui, "LayoutList"));

        Component station = MainWindow.awaitTileIn(ui, ui, aStationWithATrain());

        Shown diagram = hovered(station);
        Shown bar = hoveredBar(preferencesMenu());

        for (Shown before : Arrays.asList(diagram, bar))
        {
            assertTrue(before.hasASentence(), "precondition: no item shows a sentence: " + before.tips);
        }

        tick(true);

        assertOnlyReasonsLeft("hovered while ticked, the diagram's menu", diagram, hovered(station));
        assertOnlyReasonsLeft("hovered while ticked, the Preferences menu", bar, hoveredBar(preferencesMenu()));

        tick(false);

        assertEquals(hovered(station).tips, diagram.tips, "cleared, the diagram menu's hovered tips are not as they were");

        assertEquals(hoveredBar(preferencesMenu()).tips, bar.tips, "cleared, the Preferences menu's hovered tips are not as"
            + " they were");
    }

    /** A station in the main window's diagram with a train standing on it, whose menu has a sentence to hide. */
    private static TileKey aStationWithATrain()
    {
        for (TileKey key : ui.getAutonomySession().getStore().getNamedTiles())
        {
            String name = ui.getAutonomySession().getStore().getPointName(key);

            if (ui.getModel().getAutoLayoutIfLoaded().getPoints().stream().anyMatch(point -> name.equals(point.getName())
                && point.getCurrentLocomotive() != null) && MainWindow.tileIn(ui, ui, key) != null) return key;
        }

        throw new AssertionError("precondition: no train stands at a station drawn in the main window");
    }

    /**
     * As the owner tests it: the Preferences checkbox ticked, then cleared, with the track editor's right-click menu
     * hovered item by item through its window each time, its Bulk Tools submenu opened by hovering, and the tip the
     * tooltip manager shows read off it.  Ticked, an enabled item shows nothing, a grayed one its reason; cleared, every
     * item shows what it showed before.
     *
     * MUTATION: skip the strip (the sentences show while ticked).
     */
    @Test(timeOut = 300000)
    public void testTheHoveredTipsFollowTheCheckbox() throws Exception
    {
        hide(false);
        tick(false);

        Component tile = anEditorTile();
        Shown before = hovered(tile);

        assertTrue(before.tips.keySet().stream().anyMatch(k -> k.contains(" > ")), "precondition: no submenu was hovered: "
            + before.tips);
        assertTrue(before.hasASentence(), "precondition: no item shows a sentence: " + before.tips);

        tick(true);

        assertOnlyReasonsLeft("hovered while ticked, the menu", before, hovered(tile));

        tick(false);

        assertEquals(hovered(tile).tips, before.tips, "cleared, the hovered tips are not as they were");
    }

    /** {@link #hovered(Callable)}, for the menu a right-click on the square opens. */
    private static Shown hovered(Component target) throws Exception
    {
        return hovered(() -> Mouse.rightClick(target, PATIENCE_MS));
    }

    /** {@link #hovered(Callable)}, for a menu of the menu bar opened by a click on its title. */
    private static Shown hoveredBar(JMenu title) throws Exception
    {
        return hovered(() ->
        {
            Mouse.click(title);

            return Components.waitFor(title::isPopupMenuVisible, PATIENCE_MS) ? title.getPopupMenu() : null;
        });
    }

    /**
     * Opens the menu, then moves the pointer over each item through the window it is drawn in, as a real pointer does,
     * opening submenus by hovering them; what each item showed, its tip being the one on the screen.
     */
    private static Shown hovered(Callable<JPopupMenu> open) throws Exception
    {
        ToolTipManager.sharedInstance().setInitialDelay(0);

        // A window taking the focus, such as another test run's, closes the menu under the pointer: walk again.
        for (int attempt = 1; ; attempt++)
        {
            JPopupMenu menu = open.call();
            Shown shown = new Shown();

            // A walk that left a submenu unopened is partial: the menu is walked again, not compared as it is
            boolean whole = menu != null && hoverAll("", menu, shown) && menu.isShowing();

            Mouse.closeMenus();
            Components.settle();

            if (whole) return shown;

            assertTrue(attempt < 5, "the menu closed before every item was hovered, five times: " + shown.tips);
        }
    }

    /** Hovers each item; whether every submenu opened under the pointer, so that the walk is whole. */
    private static boolean hoverAll(String path, JPopupMenu menu, Shown into) throws Exception
    {
        for (Component each : Components.onTheEventThread(menu::getComponents))
        {
            if (!(each instanceof JMenuItem) || !each.isShowing()) continue;

            JMenuItem item = (JMenuItem) each;

            into.add(path + item.getText(), item, tipShownOver(item));

            if (item instanceof JMenu)
            {
                JMenu sub = (JMenu) item;

                // Not opened is a closed menu, or a submenu missing from what the claim compares: walked again.
                if (!Components.waitFor(sub::isPopupMenuVisible, 3000)) return false;

                if (!hoverAll(path + item.getText() + " > ", sub.getPopupMenu(), into)) return false;

                moveTo(item);
            }
        }

        return true;
    }

    /** The tip on screen once the pointer rests on the item, or null when none is shown for it. */
    private static String tipShownOver(JMenuItem item) throws Exception
    {
        // Read the moment it shows, as the manager takes it down again after its dismiss delay.
        String[] seen = new String[1];

        BooleanSupplier showing = () ->
        {
            Object tip = tipManager("tip");

            if (tipManager("insideComponent") == item && Boolean.TRUE.equals(tipManager("tipShowing"))
                && tip instanceof JToolTip && ((JToolTip) tip).getComponent() == item)
            {
                seen[0] = ((JToolTip) tip).getTipText();
            }

            return seen[0] != null;
        };

        hoverAfresh(item);

        // The manager shows tips only for the items it listens to; for those, its timer may take a while under load.
        if (Components.onTheEventThread(() -> Arrays.asList(item.getMouseListeners())
            .contains(ToolTipManager.sharedInstance())))
        {
            Components.waitFor(showing, PATIENCE_MS);
        }

        // An item that has a tip and showed none was missed by the manager, not hidden: hover it again rather than
        // record a null that reads as hidden
        boolean hasTip = Components.onTheEventThread(() -> item.getToolTipText() != null);

        for (int again = 0; seen[0] == null && hasTip && again < 2; again++)
        {
            hoverAfresh(item);
            Components.waitFor(showing, PATIENCE_MS);
        }

        if (seen[0] == null && hasTip) throw new AssertionError("the tip of " + item.getText() + " never showed");

        return seen[0];
    }

    /** The pointer onto the item as after a pause: moving straight on from a tip, the manager may still show the last. */
    private static void hoverAfresh(Component item)
    {
        Components.run(() -> ToolTipManager.sharedInstance().mousePressed(null));
        moveTo(item);
    }

    /** A field of the tooltip manager, which keeps what it shows to itself. */
    private static Object tipManager(String name)
    {
        try
        {
            return Reflect.get(ToolTipManager.class, ToolTipManager.sharedInstance(), name);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** A pointer move to the item's middle, posted to the window it is drawn in, which passes it on as AWT does. */
    private static void moveTo(Component item)
    {
        SwingUtilities.invokeLater(() ->
        {
            Window window = SwingUtilities.getWindowAncestor(item);
            Point at = SwingUtilities.convertPoint(item, item.getWidth() / 2, item.getHeight() / 2, window);
            Point screen = new Point(at);

            SwingUtilities.convertPointToScreen(screen, window);

            Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(window, MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, at.x, at.y, screen.x, screen.y, 0, false, MouseEvent.NOBUTTON));
        });

        Components.settle();
    }
}
