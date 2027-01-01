package ui;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu;
import org.traincontrol.util.I18n;
import support.Components;
import support.LanguageFit;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.Railway;
import support.Reflect;
import support.StationDoors;
import support.WindowPerClaimTest;

/**
 * The track diagram's right-click menu over a train opens at once while the railway is busy, as it is while a dispatch
 * sets another train's switches, and fills in the train's destinations when they are found (FR-355).
 */
public class testTheDiagramMenuOpensAtOnce extends WindowPerClaimTest
{
    private static final String LOOKING = "autolayout.ui.menuLooking";

    /** Two squares on the page shown, each with a train that has destinations. */
    private TileKey first;
    private TileKey second;

    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        use(Railway.open("live-snapshot"));

        // As they stand, a page's trains that have somewhere to go
        Map<String, List<TileKey>> byPage = new TreeMap<>();

        for (TileKey square : railway.session().getStationIndex().squares())
        {
            if (destinations(complete(square)).isEmpty()) continue;

            byPage.computeIfAbsent(square.getPage(), page -> new ArrayList<>()).add(square);
        }

        for (List<TileKey> squares : byPage.values())
        {
            if (squares.size() < 2) continue;

            first = squares.get(0);
            second = squares.get(1);
        }

        assertNotNull(second, "precondition: no page has two trains with destinations: " + byPage);

        MainWindow.showThePageOf(ui, first);
        Components.settle();
    }

    /**
     * While another thread holds the railway's monitor the menu opens within a second, whole but for one grayed line
     * where the destinations go; that line lists them, in the usual order, once the railway is free.
     *
     * MUTATION: show the menu from `showFor`'s answer alone, or make `looking` a JMenu, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheMenuOpensAtOnceAndFillsIn() throws Exception
    {
        JPopupMenu complete = complete(first);
        StationDoors.head(complete);

        String heading = I18n.f("autolayout.ui.menuSendTo", trainOn(first));
        List<String> usual = direct(complete);
        int at = usual.indexOf(heading);

        assertTrue(at > 0, "precondition: the menu has no \"" + heading + "\": " + usual);

        List<String> listed = new ArrayList<>(usual.subList(at + 1, at + 1 + destinations(complete).size()));
        usual.subList(at + 1, at + 1 + listed.size()).clear();

        JPopupMenu menu = whileHeld(() ->
        {
            JPopupMenu open = rightClick(first);

            usual.add(at + 1, I18n.t(LOOKING));

            assertEquals(direct(open), usual, "the menu shown while the railway is busy");
            assertFalse(Menus.item(open, I18n.t(LOOKING)).isEnabled(), "the looking line can be chosen");
            assertFalse(Menus.item(open, I18n.t(LOOKING)) instanceof JMenu, "the looking line has a submenu's arrow");

            return open;
        });

        JMenu filled = awaitFilled(menu, first);

        assertTrue(filled.isEnabled(), "the destinations are there and cannot be opened");
        assertFalse(filled.isPopupMenuVisible(), "the destinations opened by themselves, with the pointer elsewhere");
        assertEquals(direct(filled.getPopupMenu()), listed, "the destinations filled in");
    }

    /**
     * Nothing on the open menu moves as the destinations arrive: every item stays the one under the same point of the
     * screen, an open submenu stays open, and the looking line's place sends nothing by a click.
     *
     * MUTATION: list the destinations on the menu itself in `fillIn`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNothingUnderThePointerChanges() throws Exception
    {
        final List<Rectangle> before = new ArrayList<>();
        final JMenu[] setup = new JMenu[1];

        JPopupMenu menu = whileHeld(() ->
        {
            JPopupMenu open = rightClick(first);

            setup[0] = openSetup(open);
            before.addAll(places(open));

            return open;
        });

        JMenu filled = awaitFilled(menu, first);

        assertEquals(places(menu), before, "the menu's items moved as the destinations came");
        assertTrue(setup[0].isPopupMenuVisible(), "the open Autonomy Setup submenu closed as the destinations came");

        Components.run(() ->
        {
            for (Component each : menu.getComponents())
            {
                Point inMenu = SwingUtilities.convertPoint(each, each.getWidth() / 2, each.getHeight() / 2, menu);

                assertSame(SwingUtilities.getDeepestComponentAt(menu, inMenu.x, inMenu.y), each);
            }
        });

        assertEquals(filled.getActionListeners().length, 0, "a click on the line that looked acts by itself");
    }

    /**
     * In every language the line that looked has room for each thing it may say, and nothing on the menu moves.
     *
     * MUTATION: drop `makeRoomForTheAnswer()` in `show`, or measure only the looking text there, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheLineHasRoomForTheAnswer() throws Exception
    {
        Locale language = I18n.getLocale();

        try
        {
            for (String each : LanguageFit.BUNDLED)
            {
                Components.run(() -> I18n.setLocale(new Locale(each)));

                final List<Rectangle> before = new ArrayList<>();
                JPopupMenu menu = whileHeld(() ->
                {
                    JPopupMenu open = rightClick(first);

                    before.addAll(places(open));

                    return open;
                });
                JMenu line = awaitFilled(menu, first);

                assertEquals(places(menu), before, "the menu's items moved as the destinations came, in " + each);

                // What it asked for: other items may make the menu wider
                java.awt.Dimension has = line.getPreferredSize();

                for (String says : new String[] {line.getText(), I18n.t("autolayout.ui.menuNoDestinations")})
                {
                    java.awt.Dimension needs = Components.onTheEventThread(() ->
                    {
                        line.setText(says);
                        line.setPreferredSize(null);

                        return line.getPreferredSize();
                    });

                    assertTrue(has.width >= needs.width && has.height >= needs.height, "\"" + says + "\" has " + has
                        + " of " + needs);
                }

                Mouse.closeMenus();
            }
        }
        finally
        {
            I18n.setLocale(language);
        }
    }

    /**
     * A mark turns at the end of the line while the railway looks, and is gone once it says there are no destinations.
     *
     * MUTATION: drop `turnWhileLooking()` in `show`, or `looking = null` in `fillIn`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAMarkTurnsWhileTheRailwayLooks() throws Exception
    {
        final JMenuItem[] line = new JMenuItem[1];

        whileHeld(() ->
        {
            line[0] = Menus.item(rightClick(first), I18n.t(LOOKING));

            int[] still = endOf(line[0]);

            assertTrue(Components.waitFor(() -> !java.util.Arrays.equals(endOf(line[0]), still), 5000), "nothing turns");

            awaitASearchThatWaits();
            model.clearAutoLayout();

            return null;
        });

        awaitAnswered();

        assertEquals(line[0].getText(), I18n.t("autolayout.ui.menuNoDestinations"), "precondition: what the line says");
        assertEquals(java.util.Arrays.stream(endOf(line[0])).distinct().count(), 1, "a mark is left on the line");
    }

    /**
     * A train that can go nowhere has "Send ... To:" on its menu all the same, and under it that there are no
     * destinations (MT-1230), also while it may not be sent at all.
     *
     * MUTATION: head only a list that has destinations in `addDestinations`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testATrainThatCanGoNowhereSaysSo() throws Exception
    {
        JPopupMenu menu = menuOf(first, null);
        List<String> says = direct(menu);
        int at = says.indexOf(I18n.f("autolayout.ui.menuSendTo", trainOn(first)));

        assertTrue(at >= 0, "no heading: " + says);
        assertEquals(says.get(at + 1), I18n.t("autolayout.ui.menuNoDestinations"), "under the heading");
        assertOffersNone(menu);
    }

    /**
     * Destinations that come while the pointer rests on the line open by themselves, also when the pointer came by way
     * of an open Autonomy Setup.
     *
     * MUTATION: drop `setSelectedPath` in `fillIn`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheDestinationsOpenUnderARestingPointer() throws Exception
    {
        for (boolean bySetup : new boolean[] {false, true})
        {
            JMenu filled = awaitFilled(whileHeld(() ->
            {
                JPopupMenu open = rightClick(first);

                if (bySetup) openSetup(open);

                Mouse.enter(Menus.item(open, I18n.t(LOOKING)));

                return open;
            }), first);

            String by = bySetup ? ", with Autonomy Setup open before" : "";

            assertTrue(filled.isPopupMenuVisible(), "the destinations did not open under a resting pointer" + by);
            assertTrue(filled.isSelected(), "the line under the pointer is not highlighted" + by);

            Mouse.closeMenus();
        }
    }

    /**
     * An Autonomy Setup the user is in stays open as the destinations come, and they stay closed: with the pointer on
     * Autonomy Setup or on one of its items, also when it crossed the line that looks before.
     *
     * MUTATION: open the destinations in `fillIn` whatever is selected, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnAutonomySetupTheUserIsInStaysOpen() throws Exception
    {
        for (boolean onAnItem : new boolean[] {false, true})
        {
            final JMenu[] setup = new JMenu[1];

            JMenu filled = awaitFilled(whileHeld(() ->
            {
                JPopupMenu open = rightClick(first);

                Mouse.enter(Menus.item(open, I18n.t(LOOKING)));
                Mouse.exit(Menus.item(open, I18n.t(LOOKING)));

                setup[0] = openSetup(open);

                Mouse.enter(onAnItem ? setup[0].getMenuComponent(0) : setup[0]);

                return open;
            }), first);

            String where = onAnItem ? "one of its items" : "Autonomy Setup";

            assertTrue(setup[0].isPopupMenuVisible(), "Autonomy Setup closed with the pointer on " + where);
            assertFalse(filled.isPopupMenuVisible(), "the destinations opened with the pointer on " + where);

            Mouse.closeMenus();
        }
    }

    /**
     * With the railway free the menu opens once, complete, with the destinations on the menu itself.
     *
     * MUTATION: make `SHOWN_AFTER_MS` 0, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAQuickAnswerOpensTheMenuOnceComplete() throws Exception
    {
        boolean complete = false;

        // Thrice at most: on a computer busy with other work a search can take longer than the menu waits
        for (int i = 0; i < 3 && !complete; i++)
        {
            Mouse.closeMenus();

            final JPopupMenu[] shown = new JPopupMenu[1];

            assertEquals(menusOpenedBy(() -> shown[0] = rightClick(first)).size(), 1, "menus opened");
            assertTrue(shown[0].isVisible(), "the menu closed by itself");

            complete = !destinations(shown[0]).isEmpty();
        }

        assertTrue(complete, "the menu opened without its destinations");
    }

    /**
     * An answer that comes after its menu was closed opens nothing and changes nothing, and opening it again and again
     * leaves one search.
     *
     * MUTATION: drop `!isVisible()` in `fillIn`, or give each right-click a thread of its own, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAnAnswerAfterTheMenuClosedDoesNothing() throws Exception
    {
        JPopupMenu closed = whileHeld(() ->
        {
            JPopupMenu open = null;

            for (int i = 0; i < 5; i++)
            {
                open = rightClick(first);
                Mouse.closeMenus();
            }

            long searches = Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().equals("DiagramAutonomyContextMenu options")).count();

            assertEquals(searches, 1, "searches running after five right-clicks");

            return open;
        });

        awaitAnswered();

        assertNull(Components.popupShowing(), "the late answer opened a menu");
        assertTrue(Menus.has(closed, I18n.t(LOOKING)), "the late answer changed the closed menu: " + Menus.texts(closed));
    }

    /**
     * A menu opened on another train while the first train's search still waits shows its own train's destinations.
     *
     * MUTATION: in `showFor`, fill in the open menu from whichever answer comes, and this fails.
     */
    @Test(timeOut = 120000)
    public void testASecondMenuShowsItsOwnDestinations() throws Exception
    {
        List<String> own = destinations(complete(second));

        JPopupMenu[] both = whileHeld(() -> new JPopupMenu[] {rightClick(first), rightClick(second)});

        assertNotSame(both[0], both[1], "precondition: one menu for both trains");
        assertEquals(direct(awaitFilled(both[1], second).getPopupMenu()), own, "the second train's destinations");
        assertTrue(Menus.has(both[0], I18n.t(LOOKING)), "the first menu was filled in: " + Menus.texts(both[0]));
        assertSame(Components.popupShowing(), both[1], "the menu on screen");
    }

    /**
     * Of two right-clicks before a menu shows only the last opens one, also when the first one's answer still comes.
     *
     * MUTATION: drop `asked.stop()` in `showFor`, or `asked != wait` there, and this fails.
     */
    @Test(timeOut = 120000)
    public void testOnlyTheLastOfTwoQuickRightClicksOpens() throws Exception
    {
        Component at = MainWindow.awaitTileIn(ui, ui, first);

        List<JPopupMenu> opened = menusOpenedBy(() ->
        {
            whileHeld(() ->
            {
                // In one turn of the event thread, so no menu opens in between
                Components.run(() ->
                {
                    ui.showTileMenu(first, first, at, 1, 1);
                    awaitASearchThatWaits();
                    ui.showTileMenu(second, second, at, 1, 1);
                });

                return Components.waitFor(() -> Components.popupShowing() != null, 5000);
            });

            awaitAnswered();
        });

        assertEquals(opened.size(), 1, "menus opened");
        assertTrue(Menus.has(opened.get(0), I18n.f("autolayout.ui.menuLocomotiveActive", trainOn(second))),
            "the menu that opened is not the last right-click's: " + Menus.texts(opened.get(0)));
    }

    /**
     * Destinations found on a railway unloaded meanwhile are not offered: the line says there are none, with nothing to open.
     *
     * MUTATION: drop the comparison with `getAutoLayoutIfLoaded()` in `fillIn`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testDestinationsOfAnUnloadedRailwayAreNotOffered() throws Exception
    {
        final Layout old = model.getAutoLayout();

        // The search is under way on the old railway as it is replaced, so its answer is about that one
        JPopupMenu menu = whileHeld(() ->
        {
            JPopupMenu open = rightClick(first);

            awaitASearchThatWaits();
            model.clearAutoLayout();

            return open;
        });

        awaitAnswered();

        assertNotSame(model.getAutoLayoutIfLoaded(), old, "precondition: the railway is still loaded");
        assertOffersNone(menu);
    }

    /**
     * Destinations found for another train, put on the square before its search began, are not offered to the train the
     * menu is about.
     *
     * MUTATION: drop `locomotive.equals(options.locomotive)` in `offersAny`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testDestinationsOfAnotherTrainAreNotOffered() throws Exception
    {
        JPopupMenu menu = whileHeld(() ->
        {
            // The first search waits for the railway, so the second menu's has not begun as its train changes
            rightClick(second);
            awaitASearchThatWaits();

            JPopupMenu open = rightClick(first);

            Reflect.call(org.traincontrol.automation.Point.class, pointAt(first), "assign",
                pointAt(second).getCurrentLocomotive());

            return open;
        });

        awaitAnswered();

        assertFalse(destinations(complete(first)).isEmpty(), "precondition: the other train has no destinations here");
        assertOffersNone(menu);
    }

    /**
     * Over a station with no train, which has no destinations to look for, the menu opens at once and once, without the line.
     *
     * MUTATION: drop the return for no train in `showFor`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAStationWithNoTrainLooksForNothing() throws Exception
    {
        TileKey empty = null;

        for (TileKey square : railway.session().getStationIndex().squares())
        {
            org.traincontrol.automation.Point point = pointAt(square);

            if (square.getPage().equals(first.getPage()) && point != null && point.getCurrentLocomotive() == null) empty = square;
        }

        final TileKey clicked = empty;

        assertNotNull(clicked, "precondition: every station on " + first.getPage() + " has a train");

        List<JPopupMenu> opened = menusOpenedBy(() -> whileHeld(() -> rightClick(clicked)));

        assertEquals(opened.size(), 1, "menus opened");
        assertFalse(Menus.has(opened.get(0), I18n.t(LOOKING)), "looks for no train: " + Menus.texts(opened.get(0)));
    }

    /**
     * No square's menu waits for the railway's monitor: every station and one square of each kind, built on the event
     * thread while another thread holds it.
     *
     * MUTATION: ask the railway for `getHomeStations()` in the constructor, and this fails.
     */
    @Test(timeOut = 120000)
    public void testNoSquaresMenuWaitsForTheRailway() throws Exception
    {
        final Map<String, TileKey> squares = new LinkedHashMap<>();

        for (TileKey square : railway.session().getStationIndex().squares()) squares.put(square.toString(), square);

        for (String page : model.getLayoutList())
        {
            for (LayoutDiagramComponent tile : model.getLayout(page).getAll())
            {
                squares.putIfAbsent(tile.getUserFriendlyTypeName(), new TileKey(page, tile.getX(), tile.getY()));
            }
        }

        assertTrue(squares.size() > 20, "precondition: only " + squares.size() + " squares");

        int built = whileHeld(() ->
        {
            int menus = 0;

            for (TileKey square : squares.values()) if (menuOf(square, null).getComponentCount() > 0) menus++;

            return menus;
        });

        assertTrue(built > 20, "precondition: only " + built + " squares have a menu");
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Runs `work` while another thread holds the railway's monitor, for half a minute at most: an event thread waiting
     * for that monitor fails the claim and is let go.
     */
    private <T> T whileHeld(Callable<T> work) throws Exception
    {
        FutureTask<T> task = new FutureTask<>(work);

        return Components.withTheMonitorHeld(model.getAutoLayout(), () ->
        {
            Thread worker = new Thread(task, "FR-355 while held");

            worker.setDaemon(true);
            worker.start();

            return task.get(30, TimeUnit.SECONDS);
        });
    }

    /** The menus this opens, and any that opens in the half second after it. */
    private static List<JPopupMenu> menusOpenedBy(Components.Action work) throws Exception
    {
        final List<JPopupMenu> opened = new CopyOnWriteArrayList<>();
        final ChangeListener watch = e ->
        {
            MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();

            if (path.length > 0 && !opened.contains(path[0])) opened.add((JPopupMenu) path[0]);
        };

        MenuSelectionManager.defaultManager().addChangeListener(watch);

        try
        {
            work.run();
            Components.waitFor(() -> opened.size() > 1, 500);

            return opened;
        }
        finally
        {
            MenuSelectionManager.defaultManager().removeChangeListener(watch);
        }
    }

    /** Until a search waits for the railway's monitor. */
    private static void awaitASearchThatWaits()
    {
        assertTrue(Components.waitFor(() -> Thread.getAllStackTraces().keySet().stream().anyMatch(thread ->
            thread.getName().equals("DiagramAutonomyContextMenu options") && thread.getState() == Thread.State.BLOCKED),
            10000), "precondition: no search waits for the railway");
    }

    /** Right-clicks the square; its menu, on screen within a second. */
    private JPopupMenu rightClick(TileKey square)
    {
        JPopupMenu menu = Mouse.rightClick(MainWindow.awaitTileIn(ui, ui, square), 1000);

        assertNotNull(menu, "no menu opened on " + square + " within a second");

        return menu;
    }

    /** This square's menu as it opens with the railway free, never shown. */
    private JPopupMenu complete(TileKey square) throws Exception
    {
        Object options = Reflect.call(DiagramAutonomyContextMenu.class, null, "gatherPathOptions", ui, pointAt(square));

        if (options != null) Components.run(() ->
            Reflect.call(options.getClass(), options, "sortAsRead", railway.session()));

        return menuOf(square, options);
    }

    /** This square's menu with these destinations, built on the event thread and never shown. */
    private JPopupMenu menuOf(TileKey square, Object options) throws Exception
    {
        java.lang.reflect.Constructor<?> make = DiagramAutonomyContextMenu.class.getDeclaredConstructor(
            DiagramAutonomyContextMenu.Main.class, TileKey.class, TileKey.class,
            Class.forName(DiagramAutonomyContextMenu.class.getName() + "$PathOptions"));

        make.setAccessible(true);

        return Components.onTheEventThread(() -> (JPopupMenu) make.newInstance(ui, square, square, options));
    }

    private String trainOn(TileKey square)
    {
        return pointAt(square).getCurrentLocomotive().getName();
    }

    private org.traincontrol.automation.Point pointAt(TileKey square)
    {
        return Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(square));
    }

    /** Opens the menu's Autonomy Setup submenu. */
    private static JMenu openSetup(JPopupMenu menu)
    {
        JMenu setup = (JMenu) Menus.item(menu, I18n.t("autosetup.ui.menuAutonomySetup"));

        Components.run(() -> MenuSelectionManager.defaultManager().setSelectedPath(
            new MenuElement[] {menu, setup, setup.getPopupMenu()}));

        return setup;
    }

    /** The line that looked says there are no destinations, and has no arrow. */
    private static void assertOffersNone(JPopupMenu menu)
    {
        JMenuItem line = Menus.direct(menu, I18n.t("autolayout.ui.menuNoDestinations"));

        assertNotNull(line, "the menu does not say there are no destinations: " + Menus.texts(menu));
        assertFalse(line instanceof JMenu || line.isEnabled(), "the line has a submenu's arrow, or can be chosen");
        assertTrue(destinations(menu).isEmpty(), "the menu lists destinations: " + Menus.texts(menu));
    }

    /** The line's last pixels, where its mark or arrow is. */
    private static int[] endOf(JMenuItem line)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(line.getWidth(), line.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_RGB);

            line.paint(image.getGraphics());

            return image.getRGB(line.getWidth() - 22, 4, 20, line.getHeight() - 8, null, 0, 20);
        });
    }

    /** Until no right-click waits for its answer, and what the answer did is done. */
    private static void awaitAnswered()
    {
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() ->
            Reflect.get(DiagramAutonomyContextMenu.class, null, "asked")) == null, 30000), "the search was never answered");

        Components.settle();
    }

    /** The menu's destinations, filled in for this square's train. */
    private JMenu awaitFilled(JPopupMenu menu, TileKey square)
    {
        awaitAnswered();

        assertNotNull(Menus.direct(menu, I18n.f("autolayout.ui.menuSendTo", trainOn(square))), "no heading: " + Menus.texts(menu));

        String title = I18n.t("autolayout.ui.menuDestinations");
        JMenuItem line = Menus.direct(menu, title);

        assertTrue(line instanceof JMenu, "the menu has no \"" + title + "\" submenu: " + Menus.texts(menu));

        return (JMenu) line;
    }

    /** What the items of the menu itself say, top to bottom. */
    private static List<String> direct(JPopupMenu menu)
    {
        List<String> out = new ArrayList<>();

        for (Component each : menu.getComponents()) if (each instanceof JMenuItem) out.add(((JMenuItem) each).getText());

        return out;
    }

    /** The items under "Send ... To:" on the menu itself: its destinations, "..." and More Destinations. */
    private static List<String> destinations(JPopupMenu menu)
    {
        List<String> out = direct(menu);

        out.removeIf(text -> !text.startsWith("-> ") && !text.equals("...")
            && !text.equals(I18n.t("autolayout.ui.menuMoreDestinations")));

        return out;
    }

    /** Where each part of the menu, top to bottom, and the menu itself, is on the screen. */
    private static List<Rectangle> places(JPopupMenu menu)
    {
        return Components.onTheEventThread(() ->
        {
            List<Rectangle> out = new ArrayList<>();

            for (Component each : menu.getComponents()) out.add(new Rectangle(each.getLocationOnScreen(), each.getSize()));

            out.add(new Rectangle(menu.getLocationOnScreen(), menu.getSize()));

            return out;
        });
    }
}
