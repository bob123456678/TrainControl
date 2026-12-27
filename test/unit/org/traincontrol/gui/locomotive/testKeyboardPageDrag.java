package org.traincontrol.gui.locomotive;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Scanner;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import static support.Components.onTheEventThread;

/**
 * `KeyboardPageDrag` on its own, over a strip of tabs and a stand-in for the main window: where a tab let go of puts
 * its page, whatever the number of pages and rows.  Its integration tests are `ui.testMovingTheKeyboardPages`.
 */
public class testKeyboardPageDrag
{
    /**
     * Every number kept for a page follows it: with any page put in any place, `numberAfter` names the place where the
     * list of pages has each one.
     *
     * MUTATION: in `LocomotiveKeyboardPages.numberAfter`, `page < to` for `page <= to`, and the page passed last stays.
     */
    @Test
    public void testNumbersFollowThePages()
    {
        for (int from = 1; from <= 5; from++) for (int to = 1; to <= 5; to++)
        {
            List<Integer> pages = new ArrayList<>(java.util.Arrays.asList(1, 2, 3, 4, 5));
            pages.add(to - 1, pages.remove(from - 1));
            for (int page = 1; page <= 5; page++)
                assertEquals(LocomotiveKeyboardPages.numberAfter(page, from, to), pages.indexOf(page) + 1,
                    "page " + page + " with " + from + " put at " + to);
            for (int none : new int[] {-2, -1, 0}) assertEquals(LocomotiveKeyboardPages.numberAfter(none, from, to), none);
        }
    }

    /**
     * Over the left half of a tab the page goes before it, over the right half after it; past the last tab of the row it
     * goes to the end; on its own place, or the near half of a neighbor, it stays.
     *
     * MUTATION: in `KeyboardPageDrag.placeAt`, leave out the test on the tab's middle, and the right half counts as the
     * left; `before > from` for `before >= from` in its last line, and the near half of the next tab moves the page.
     */
    @Test
    public void testThePageGoesToTheNearerSideOfTheTab()
    {
        check(
            "6 700 3 5 0.2 0: 3 to 4",
            "6 700 3 5 0.8 0: 3 to 5",
            "6 700 3 1 0.2 0: 3 to 1",
            "6 700 3 1 0.8 0: 3 to 2",
            "6 700 3 6 1.5 0: 3 to 6",
            "6 700 3 4 0.2 0: stays",
            "6 700 3 2 0.8 0: stays",
            "6 700 6 6 1.5 0: stays");
    }

    /**
     * One page stays; two change places; and of fifty in several rows a page goes to a tab in another row.
     *
     * MUTATION: in `KeyboardPageDrag.placeAt`, leave out the test on the tab's middle, and the pages go one short.
     */
    @Test
    public void testOneTwoAndFiftyPagesInRows()
    {
        check(
            "1 700 1 1 0.9 0: stays",
            "2 700 1 2 0.8 0: 1 to 2",
            "2 700 2 1 0.2 0: 2 to 1",
            "50 500 3 40 0.8 0: 3 to 40",
            "50 500 48 2 0.2 0: 48 to 2");
    }

    /**
     * Let go off the tabs but on their pane, right of the last tab and below its row, the page stays.
     *
     * MUTATION: in `KeyboardPageDrag.placeAt`, leave out the two tests on the last tab's row, and it goes to the end.
     */
    @Test
    public void testBelowTheTabsThePageStays()
    {
        check(
            "6 700 3 6 1.5 100: stays");
    }

    /** Each case: pages, the strip's width, the page dragged, the tab it is let go at, how far across and below it: what came. */
    private static void check(String... cases)
    {
        for (String each : cases)
        {
            Scanner in = new Scanner(each.substring(0, each.indexOf(':'))).useLocale(Locale.ROOT);
            assertEquals(dropped(in.nextInt(), in.nextInt(), in.nextInt(), in.nextInt(), in.nextDouble(), in.nextInt()),
                each.substring(each.indexOf(':') + 2), each);
        }
    }

    /** What the pages were told when page `from`'s tab is let go this far across page `over`'s, `down` below its middle. */
    private static String dropped(int count, int width, int from, int over, double across, int down)
    {
        return onTheEventThread(() ->
        {
            String[] told = {"stays"};
            Map<Integer, String> names = new HashMap<>(Collections.singletonMap(2, "A rather long page name"));
            LocomotiveKeyboardPages.Keyboard ui = (LocomotiveKeyboardPages.Keyboard) Proxy.newProxyInstance(
                LocomotiveKeyboardPages.class.getClassLoader(), new Class<?>[] {LocomotiveKeyboardPages.Keyboard.class},
                (proxy, method, args) ->
                {
                    switch (method.getName())
                    {
                        case "getNumLocMappings": return count;
                        case "getLocMappingNumber": return from;
                        case "pageNames": return names;
                        case "movePage": told[0] = args[0] + " to " + args[1]; return null;
                        case "switchLocMapping": return null;
                        default: throw new AssertionError("the pages asked for " + method.getName());
                    }
                });

            JTabbedPane tabs = new JTabbedPane(JTabbedPane.TOP, JTabbedPane.WRAP_TAB_LAYOUT);
            LocomotiveKeyboardPages pages = new LocomotiveKeyboardPages(ui, new LocomotiveKeyboardPages.Controls(
                new JLabel(""), tabs, new JMenu(), new JCheckBoxMenuItem()));
            for (int page = 1; page <= count; page++) tabs.addTab(pages.getLocMappingPageTabTitle(page), new JPanel());
            tabs.setSize(width, 400);
            tabs.doLayout();
            if (count == 50) assertTrue(tabs.getTabRunCount() > 1, "precondition: the tabs are in one row");

            Rectangle at = tabs.getBoundsAt(from - 1);
            Point start = new Point(at.x + at.width / 2, at.y + at.height / 2);
            send(tabs, MouseEvent.MOUSE_PRESSED, start, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1);

            // Choosing a tab may turn its row to the front
            tabs.doLayout();
            Rectangle to = tabs.getBoundsAt(over - 1);
            Point end = new Point(to.x + (int) (to.width * across), to.y + to.height / 2 + down);
            send(tabs, MouseEvent.MOUSE_DRAGGED, end, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.NOBUTTON);
            send(tabs, MouseEvent.MOUSE_RELEASED, end, 0, MouseEvent.BUTTON1);
            return told[0];
        });
    }

    private static void send(JTabbedPane tabs, int id, Point at, int held, int button)
    {
        tabs.dispatchEvent(new MouseEvent(tabs, id, System.currentTimeMillis(), held, at.x, at.y, 1, false, button));
    }
}
