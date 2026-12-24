package ui;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractButton;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveSelectorItem;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Keys;
import support.Mouse;
import support.OwnClipboard;
import support.Reflect;
import support.Restart;
import support.WireRecorder;

/**
 * The locomotive keyboard's pages moved about (FR-351), by dragging a page's tab and from the page menu: the page's
 * trains and name go along, everything kept by page number follows, and the order is there after a restart.
 *
 * Every claim starts from six pages, page 2 named Shed and page 4 Yard, a train on A of page 2 and another on S of
 * page 4.  The unit tests are `org.traincontrol.gui.locomotive.testKeyboardPageDrag`.
 */
public class testMovingTheKeyboardPages
{
    private static final int PAGES = 6;
    private static final long WAIT = 8000;
    private static final String SHUNTER = "MP shunter", EXPRESS = "MP express";

    private static final Map<Preference, String> STORED = new HashMap<>();

    private static Restart restart;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static JTabbedPane tabs;
    private static Locomotive shunter, express;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        support.Display.needed("the keyboard is on a window");
        OwnClipboard.take();

        for (Preference each : new Preference[] {Preference.PAGE_TABS, Preference.LOC_MAPPING_PAGES, Preference.PAGE_NUMBERS})
            STORED.put(each, TrainControlUI.getPrefs().get(each.key, null));
        TrainControlUI.getPrefs().putBoolean(Preference.PAGE_TABS.key, true);
        TrainControlUI.getPrefs().putBoolean(Preference.PAGE_NUMBERS.key, false);
        TrainControlUI.getPrefs().putInt(Preference.LOC_MAPPING_PAGES.key, PAGES);

        restart = Restart.open(support.Scenario.folderFor("one-page"));
        restart.getModel().newMFXLocomotive(SHUNTER, 3511);
        restart.getModel().newMFXLocomotive(EXPRESS, 3512);
        use(restart.getModel());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null) model.stop();
            if (restart != null) restart.close();
        }
        finally
        {
            STORED.forEach((each, was) ->
            {
                if (was == null) TrainControlUI.getPrefs().remove(each.key);
                else TrainControlUI.getPrefs().put(each.key, was);
            });
            OwnClipboard.giveBack();
        }
    }

    /** Takes the program running now: its window, its page tabs and its two trains. */
    private static void use(MarklinControlStation running) throws Exception
    {
        model = running;
        ui = (TrainControlUI) running.getGUI();
        tabs = (JTabbedPane) Reflect.get(TrainControlUI.class, ui, "locKeyTabs");
        shunter = running.getLocByName(SHUNTER);
        express = running.getLocByName(EXPRESS);
    }

    @BeforeMethod
    public void lay() throws Exception
    {
        Mouse.closeMenus();
        pagesTo(PAGES);
        Components.onTheEventThread(() ->
        {
            for (int page = 1; page <= PAGES; page++) ui.locMapping(page).clear();
            ui.locMapping(2).put(key(KeyEvent.VK_A), shunter);
            ui.locMapping(4).put(key(KeyEvent.VK_S), express);
            ui.pageNames().clear();
            ui.pageNames().put(2, "Shed");
            ui.pageNames().put(4, "Yard");
            ui.clearCopyTarget();
            ui.repaintMappings();
            return null;
        });
        turnTo(1);
        choose(KeyEvent.VK_Q);
    }

    /**
     * A tab dragged past others takes its page's trains and name there, those between move up by one, an unnamed page is
     * worded by its new number, and the page dragged is the one showing, under its new number everywhere.  Its keys'
     * pictures are asked for again, as one still loading was asked for under the old number.
     *
     * MUTATION: in `LocomotiveKeyboardPages.movePage`, leave out `renumber(from, to)`, and the names stay behind; leave out
     * `ui.switchLocMapping(showing)`, and another page shows; in `TrainControlUI.movePage`, leave out the
     * `repaintMappings(null, true)`, and the stale picture stays.
     */
    @Test
    public void testADraggedTabTakesItsPageAlong() throws Exception
    {
        turnTo(2);
        ImageIcon stale = new ImageIcon();
        Components.onTheEventThread(() ->
        {
            key(KeyEvent.VK_A).setIcon(stale);
            return null;
        });

        press(over(2, 0.5));
        drag(over(5, 0.8));
        release(over(5, 0.8));

        assertEquals(titles(), Arrays.asList(unnamed(1), unnamed(2), "Yard", unnamed(4), "Shed", unnamed(6)), "the tabs");
        assertSame(on(5, KeyEvent.VK_A), shunter, "the page's train did not go along");
        assertSame(on(3, KeyEvent.VK_S), express, "the page passed over did not keep its train");
        assertEquals(ui.getAllLocButtonMappings(shunter),
            Collections.singletonList(I18n.f("loc.ui.buttonPageLabel", "A", "5")), "the train's key as its lists give it");

        assertEquals(ui.getLocMappingNumber(), 5, "the page dragged is not the one showing");
        assertEquals((int) Components.onTheEventThread(tabs::getSelectedIndex), 4, "the tab chosen");
        assertEquals(((JLabel) field("LocMappingNumberLabel")).getText(), "Shed", "the page label");
        assertEquals(((JTabbedPane) field("KeyboardTab")).getToolTipTextAt(0),
            I18n.f("loc.ui.tooltip.locomotiveControlPage", 5), "the keyboard's tab");
        assertEquals(Components.onTheEventThread(() -> tabs.getToolTipTextAt(4)), I18n.f("page.ui.pageNo", 5), "tooltip");
        assertNotSame(key(KeyEvent.VK_A).getIcon(), stale, "a key keeps a picture asked for under the old number");
    }

    /**
     * What is kept of a page's number follows a move: the chosen key and its line, the locomotive driven, a copied
     * locomotive and the mappings copied for pasting.
     *
     * MUTATION: in `TrainControlUI.movePage`, leave out the line on `copyTargetPage`, or the one on
     * `currentButtonlocMappingNumber`; in `LocomotiveKeyboardPages.renumber`, the one on `pageToCopy`.
     */
    @Test
    public void testTheChosenKeyAndWhatIsCopiedFollowTheirPage() throws Exception
    {
        turnTo(4);
        choose(KeyEvent.VK_S);
        Keys.press(keyboard(), KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);
        assertTrue(Components.waitFor(ui::hasCopyTarget, WAIT), "precondition: Control+C copied nothing");
        chooseMenu("page.ui.menuCopyMappings");

        // Another page goes past it, by the menu
        turnTo(5);
        chooseMenu("page.ui.menuMovePageLeft");
        assertEquals(ui.getLocMappingNumber(), 4, "the page moved is not the one showing");

        assertTrue(Components.waitFor(() -> pageOnTheLine() == 5, WAIT), "the line over the name says " + pageOnTheLine());
        assertSame(ui.getActiveLoc(), express, "the locomotive driven changed");
        assertSame(ui.getSwapTarget(), express, "the copied locomotive is looked for on another page");
        assertTrue(Components.onTheEventThread(key(KeyEvent.VK_S)::isEnabled), "S is marked on the page that moved");

        turnTo(1);
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            chooseMenu("page.ui.menuPasteMappings");
            assertTrue(answering.awaitAsked(1, WAIT), "Paste Mappings asked nothing");
            assertEquals(answering.asked().get(0), I18n.f("page.ui.confirmReplaceMappings", unnamed(1),
                I18n.f("page.ui.plainPageName", 5, "Yard")), "the page to paste");
        }
        Components.settle();
        assertSame(on(1, KeyEvent.VK_S), express, "another page's mappings were pasted");
    }

    /**
     * The keys Quick Find has shown stay shown after a move: the next search goes on to the key not seen yet.
     *
     * MUTATION: in `TrainControlUI.movePage`, leave `lastResults` as it is, and the search goes back to a key it showed.
     */
    @Test
    public void testQuickFindGoesOnAfterAMove() throws Exception
    {
        Components.onTheEventThread(() ->
        {
            for (int page : new int[] {1, 3, 6}) ui.locMapping(page).put(key(KeyEvent.VK_D), express);
            ui.locMapping(4).clear();
            return null;
        });

        for (int page : new int[] {1, 3})
        {
            Components.onTheEventThread(() ->
            {
                ui.jumpToLocomotive(EXPRESS);
                return null;
            });
            assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == page, WAIT), "precondition: not on " + page);
            Components.settle();
        }

        // Page 1, seen, becomes page 2; only page 6 is left
        turnTo(1);
        press(over(1, 0.5));
        drag(over(2, 0.8));
        release(over(2, 0.8));
        assertSame(on(2, KeyEvent.VK_D), express, "precondition: page 1 did not become page 2");

        Components.onTheEventThread(() ->
        {
            ui.jumpToLocomotive(EXPRESS);
            return null;
        });
        assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == 6, WAIT), "the search went to page "
            + ui.getLocMappingNumber() + ", not to the key it had not shown");
    }

    /**
     * A click, one with a small slip, a drag within the tab, a release outside the tabs and Escape all move nothing;
     * Escape still turns the power off.  A bar and nothing else shows where the page would go, and goes with the drag.
     *
     * MUTATION: in `KeyboardPageDrag.mouseDragged`, leave out the distance test, and the slip moves the page; in
     * `dispatchKeyEvent`, leave out `end()`, or answer true and the power stays on; in `placeAt`, leave out the
     * `contains` test, and a release outside moves it; in `end`, leave out `layer.remove(mark)`, and the bar stays.
     */
    @Test
    public void testAClickASlipEscapeAndAReleaseOutsideMoveNothing() throws Exception
    {
        List<String> were = titles();

        press(over(3, 0.5));
        release(over(3, 0.5));
        assertEquals(ui.getLocMappingNumber(), 3, "a click does not choose the page");

        // From the last pixels of a tab onto the first of the next: past its middle, that would move it
        Point edge = over(3, 0.98);
        press(edge);
        drag(new Point(edge.x + 4, edge.y));
        assertEquals(marks().size(), 0, "a slip is a drag");
        release(over(4, 0.9));
        assertEquals(titles(), were, "a click with a slip moved the page");

        press(over(3, 0.3));
        drag(over(3, 0.7));
        assertEquals(marks().size(), 0, "a bar over the page's own place");
        release(over(3, 0.7));
        assertEquals(titles(), were, "a drag within the tab moved the page");

        press(over(3, 0.5));
        drag(over(5, 0.8));
        assertEquals(ui.locMapping(2).get(key(KeyEvent.VK_A)), shunter, "something moved before the release");
        Rectangle tab = Components.onTheEventThread(() -> tabs.getBoundsAt(4)), bar = marks().get(0).getBounds();
        Point at = Components.onTheEventThread(
            () -> javax.swing.SwingUtilities.convertPoint(tabs, tab.x + tab.width, tab.y, layer()));
        assertTrue(Math.abs(bar.x + bar.width / 2 - at.x) <= 2 && bar.y == at.y && bar.height == tab.height,
            "the bar is at " + bar + ", the tab's edge at " + at);
        drag(over(1, 0.2));
        at = Components.onTheEventThread(() -> javax.swing.SwingUtilities.convertPoint(tabs, tabs.getBoundsAt(0).x, 0, layer()));
        assertTrue(Math.abs(marks().get(0).getX() - at.x) <= 2, "the bar is not before the first tab");

        Point outside = new Point(tabs.getWidth() + 40, over(1, 0.2).y);
        drag(outside);
        assertEquals(marks().size(), 0, "a bar with the pointer off the tabs");
        release(outside);
        assertEquals(titles(), were, "a release outside the tabs moved the page");

        press(over(3, 0.5));
        drag(over(5, 0.8));
        WireRecorder wire = WireRecorder.open();
        Keys.press(keyboard(), KeyEvent.VK_ESCAPE);
        assertEquals(marks().size(), 0, "the bar is still there after Escape");
        drag(over(6, 0.8));
        release(over(6, 0.8));
        assertEquals(titles(), were, "the page moved after Escape");
        assertTrue(Components.waitFor(() -> !wire.systemCommandsSince(0, CS2Message.CMD_SYSSUB_STOP).isEmpty(), WAIT),
            "Escape did not turn the power off");
        wire.close();
    }

    /**
     * A window that opens during a drag, whose release then goes elsewhere, puts the tab down: no bar stays, and a release
     * over the tabs later moves nothing.
     *
     * MUTATION: in `KeyboardPageDrag.mouseDragged`, leave out the line on `away`, and the bar stays.
     */
    @Test
    public void testAWindowOpeningPutsTheTabDown() throws Exception
    {
        assertTrue(Components.waitFor(ui::isActive, WAIT), "precondition: the window is not the active one");
        List<String> were = titles();
        press(over(3, 0.5));
        drag(over(5, 0.8));
        assertEquals(marks().size(), 1, "precondition: no bar shows the drag");

        JDialog message = Components.onTheEventThread(() -> new JDialog(ui));
        try
        {
            Components.onTheEventThread(() ->
            {
                message.setSize(200, 100);
                message.setVisible(true);
                return null;
            });
            assertTrue(Components.waitFor(() -> !ui.isActive(), WAIT), "precondition: the new window is not the active one");
            Components.settle();
            assertEquals(marks().size(), 0, "the bar is still there");
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                message.dispose();
                return null;
            });
        }

        release(over(5, 0.8));
        assertEquals(titles(), were, "the page moved");
    }

    /**
     * The other button pressed during a drag puts the tab down: the page stays where it is when the first is let go.
     *
     * MUTATION: in `KeyboardPageDrag.mousePressed`, leave out `end()`, and the bar stays.
     */
    @Test
    public void testARightClickDuringADragPutsTheTabDown() throws Exception
    {
        List<String> were = titles();
        press(over(3, 0.5));
        drag(over(5, 0.8));
        assertEquals(marks().size(), 1, "precondition: no bar shows the drag");

        mouse(MouseEvent.MOUSE_PRESSED, over(5, 0.8), InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK,
            MouseEvent.BUTTON3);
        assertEquals(marks().size(), 0, "the bar is still there");
        release(over(5, 0.8));
        assertEquals(titles(), were, "the page moved");
    }

    /**
     * The locomotive list says which key and page a locomotive is on after its page moved.
     *
     * MUTATION: in `TrainControlUI.movePage`, leave out `selector.refreshToolTips()`, and it names the old page.
     */
    @Test
    public void testTheLocomotiveListNamesTheNewPage() throws Exception
    {
        ui.getLocSelector().refreshLocSelectorList();
        assertTrue(Components.waitFor(() -> mappedTo("2").equals(listed()), WAIT), "precondition: the list says " + listed());

        press(over(2, 0.5));
        drag(over(5, 0.8));
        release(over(5, 0.8));
        assertSame(on(5, KeyEvent.VK_A), shunter, "precondition: the page did not move");
        assertTrue(Components.waitFor(() -> mappedTo("5").equals(listed()), WAIT), "the list says " + listed());
    }

    private static String mappedTo(String page)
    {
        return I18n.f("loc.ui.tooltip.mappedTo", I18n.f("loc.ui.buttonPageLabel", "A", page));
    }

    /** The shunter's tooltip in the locomotive list. */
    private static String listed()
    {
        return Components.onTheEventThread(() -> Components.all(ui.getLocSelector(), LocomotiveSelectorItem.class,
            each -> SHUNTER.equals(each.getText())).stream().map(LocomotiveSelectorItem::getToolTipText).findFirst()
            .orElse(null));
    }

    /**
     * A page turned by key during a drag shows on: the tab let go of is the one pressed, and the page showing keeps
     * showing under its new number.
     *
     * MUTATION: in `LocomotiveKeyboardPages.movePage`, show page `to` in place of `showing`, and the dragged page shows.
     */
    @Test
    public void testAPageTurnedByKeyDuringADragStaysShowing() throws Exception
    {
        press(over(2, 0.5));
        drag(over(5, 0.8));
        Keys.press(keyboard(), KeyEvent.VK_PERIOD);
        Keys.press(keyboard(), KeyEvent.VK_PERIOD);
        assertEquals(ui.getLocMappingNumber(), 4, "precondition: the key did not turn the page");
        Keys.press(keyboard(), KeyEvent.VK_S);
        release(over(5, 0.8));

        assertEquals(titles().get(4), "Shed", "the tab pressed is not the one that moved");
        assertEquals(ui.getLocMappingNumber(), 3, "the page showing changed");
        assertSame(ui.getActiveLoc(), express, "S does not drive the locomotive of the page showing");
        assertTrue(Components.waitFor(() -> pageOnTheLine() == 3, WAIT), "the line over the name says " + pageOnTheLine());
    }

    /**
     * Move Page Left and Move Page Right move the page showing by one, and each is gray, saying why, at its end.
     *
     * MUTATION: in `KeyboardPageContextMenu.addMove`, take `- by` for `+ by`, and the items go the wrong way; leave out
     * the `canMovePage` test, and the items are lit at the ends.
     */
    @Test
    public void testTheMenuMovesThePageByOneAndIsGrayAtTheEnds() throws Exception
    {
        assertItem("page.ui.menuMovePageLeft", false, "layout.ui.tooltipPageIsFirst");
        assertItem("page.ui.menuMovePageRight", true, null);

        turnTo(PAGES);
        assertItem("page.ui.menuMovePageLeft", true, null);
        assertItem("page.ui.menuMovePageRight", false, "layout.ui.tooltipPageIsLast");

        turnTo(2);
        chooseMenu("page.ui.menuMovePageRight");
        assertEquals(titles().subList(1, 4), Arrays.asList(unnamed(2), "Shed", "Yard"), "Move Page Right");
        chooseMenu("page.ui.menuMovePageLeft");
        chooseMenu("page.ui.menuMovePageLeft");
        assertEquals(titles().subList(0, 4), Arrays.asList("Shed", unnamed(2), unnamed(3), "Yard"), "Move Page Left");
        assertEquals(ui.getLocMappingNumber(), 1, "the page moved is not the one showing");
    }

    /**
     * With fifty pages, resting past the tabs in view scrolls the others in, and the page goes among them.
     *
     * MUTATION: in `KeyboardPageDrag.scroll`, leave out the action, and the last tab never comes into view.
     */
    @Test
    public void testAPageGoesToATabOutOfView() throws Exception
    {
        pagesTo(50);
        turnTo(2);
        Point beside = new Point(tabs.getWidth() - 4, over(2, 0.5).y);
        press(over(2, 0.5));
        drag(beside);
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
        {
            Point last = over(50, 0.8);
            return tabs.indexAtLocation(last.x, last.y) == 49;
        }), 30000), "the last page's tab did not come into view");
        drag(over(50, 0.8));
        release(over(50, 0.8));

        assertEquals(titles().get(49), "Shed", "the page did not go to the end");
        assertSame(on(50, KeyEvent.VK_A), shunter, "nor its train");
        assertEquals(ui.getLocMappingNumber(), 50, "it is not the page showing");
    }

    /**
     * After a restart the pages are in the order they were moved to, with their names, trains and the page showing.
     *
     * MUTATION: in `TrainControlUI.movePage`, leave out the line that moves the page in `locMapping`, and the trains come
     * back on the wrong page.
     */
    @Test(priority = 1)
    public void testTheOrderIsThereAfterARestart() throws Exception
    {
        turnTo(4);
        press(over(4, 0.5));
        drag(over(1, 0.2));
        release(over(1, 0.2));
        turnTo(3);
        List<String> were = titles();
        assertEquals(were.subList(0, 3), Arrays.asList("Yard", unnamed(2), "Shed"), "precondition: the pages did not move");

        model.stop();
        use(restart.again());

        assertEquals(titles(), were, "the names or their order");
        assertSame(on(1, KeyEvent.VK_S), express, "the moved page's train");
        assertSame(on(3, KeyEvent.VK_A), shunter, "the train of a page passed over");
        assertEquals(ui.getLocMappingNumber(), 3, "the page showing");
        assertEquals(ui.getNumLocMappings(), PAGES, "the number of pages");
    }

    // The tabs, by the mouse

    /** The point this far across (0 to 1) the tab of a page. */
    private static Point over(int page, double across)
    {
        Rectangle tab = Components.onTheEventThread(() -> tabs.getBoundsAt(page - 1));
        return new Point(tab.x + (int) (tab.width * across), tab.y + tab.height / 2);
    }

    private static void press(Point at)
    {
        mouse(MouseEvent.MOUSE_PRESSED, at, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1);
    }

    private static void drag(Point at)
    {
        mouse(MouseEvent.MOUSE_DRAGGED, at, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.NOBUTTON);
    }

    private static void release(Point at)
    {
        mouse(MouseEvent.MOUSE_RELEASED, at, 0, MouseEvent.BUTTON1);
    }

    private static void mouse(int id, Point at, int held, int button)
    {
        Components.onTheEventThread(() ->
        {
            tabs.dispatchEvent(new MouseEvent(tabs, id, System.currentTimeMillis(), held, at.x, at.y, 1, false, button));
            return null;
        });
        Components.settle();
    }

    private static JLayeredPane layer()
    {
        return ui.getLayeredPane();
    }

    /** The bars showing on the window's drag layer. */
    private static List<Component> marks()
    {
        return Components.onTheEventThread(() ->
        {
            List<Component> showing = new ArrayList<>(Arrays.asList(layer().getComponentsInLayer(JLayeredPane.DRAG_LAYER)));
            showing.removeIf(each -> !each.isVisible());
            return showing;
        });
    }

    // The pages

    private static void pagesTo(int count) throws Exception
    {
        while (ui.getNumLocMappings() > count)
        {
            turnTo(ui.getNumLocMappings());
            Components.onTheEventThread(() ->
            {
                ui.currentLocMapping().clear();
                ui.locMappingPages().deleteCurrentLocMappingPage(ui);
                return null;
            });
        }

        Components.onTheEventThread(() ->
        {
            while (ui.getNumLocMappings() < count) ui.locMappingPages().addLocMappingPage(ui);
            return null;
        });
        Components.settle();
    }

    private static void turnTo(int page)
    {
        Components.onTheEventThread(() ->
        {
            tabs.setSelectedIndex(page - 1);
            return null;
        });
        Components.settle();
    }

    private static List<String> titles()
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();
            for (int at = 0; at < tabs.getTabCount(); at++) out.add(tabs.getTitleAt(at));
            return out;
        });
    }

    private static String unnamed(int page)
    {
        return I18n.f("page.ui.pageNo", page);
    }

    private static Locomotive on(int page, int code)
    {
        return Components.onTheEventThread(() -> ui.locMapping(page).get(key(code)));
    }

    private static int pageOnTheLine()
    {
        return Components.onTheEventThread(
            () -> ((org.traincontrol.gui.locomotive.CurrentKeyRow) field("currentKeyRow")).getContent().getPage());
    }

    private static void choose(int code)
    {
        Keys.press(keyboard(), code);
        assertTrue(Components.waitFor(() -> field("currentButton") == key(code), WAIT), "the key was not chosen");
    }

    private static JButton key(int code)
    {
        return (JButton) ((Map<?, ?>) field("buttonMapping")).get(code);
    }

    private static Component keyboard()
    {
        return (Component) field("KeyboardTab");
    }

    private static Object field(String name)
    {
        try
        {
            return Reflect.get(TrainControlUI.class, ui, name);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    // The page menu

    private static AbstractButton item(String key)
    {
        JPopupMenu menu = Mouse.rightClickAt(tabs, over(ui.getLocMappingNumber(), 0.5), 3000);
        assertNotNull(menu, "the right-click opened no page menu");
        AbstractButton item = Components.withText(menu, I18n.t(key));
        assertNotNull(item, "the page menu has no " + key);
        return item;
    }

    private static void assertItem(String key, boolean lit, String reason)
    {
        AbstractButton item = item(key);
        assertEquals((boolean) Components.onTheEventThread(item::isEnabled), lit, key);
        assertEquals(item.getToolTipText(), reason == null ? null : I18n.t(reason), "the reason on " + key);
        Mouse.closeMenus();
    }

    private static void chooseMenu(String key)
    {
        AbstractButton item = item(key);
        assertTrue(Components.onTheEventThread(item::isEnabled), key + " is gray");
        Mouse.choose((JMenuItem) item);
        Components.settle();
    }
}
