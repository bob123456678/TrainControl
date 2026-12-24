package regression;

import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JSeparator;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.gui.autonomy.AutonomyMenu;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Reflect;
import support.SandboxedWindow;
import support.Teardown;
import support.TestStation;

/**
 * OB-187: the menus stopped being gray in stages as the connect finished.  The autonomy menu is not on the bar when
 * `showConnecting` grays every menu and `connectingFinished` gives them back, so it arrived enabled into a gray bar.
 *
 * This drives the real start-up order (gray the bar, hand the window its model) rather than calling the mounting
 * method, because "arrives after the walk" is the defect and only the order can show it.
 *
 * MUTATION: take the notice's hold out of `AutonomyMenu.refreshEnabled`, or stop `ungreyTheMenus`
 * asking that menu what it should be, and this fails.
 *
 * @author Adam
 */
public class testTheMenusComeBackAtOneMoment
{
    /** A menu added while the notice is up is gray with the rest, and comes back with the rest. */
    @Test
    public void testAMenuMountedDuringTheConnectWaitsForTheOthers() throws Exception
    {
        onAnUnconnectedWindow("a menu bar is on a window", (ui, model) ->
        {
            JMenuBar bar = ui.getJMenuBar();

            assertNotNull(bar, "the window has no menu bar, so this proves nothing");

            int before = bar.getMenuCount();

            assertTrue(before > 1, "one menu is not a menu bar");

            // WHICH SLOT THE AUTONOMY HEADING IS IN, and what is sitting in it now.  A placeholder holds the slot from
            // the first frame (OB-202) and `mountAutonomyMenu` REPLACES it, so "arrives after the walk" is read as
            // identity rather than as a count.
            int slot = -1;

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                if (bar.getMenu(i) != null
                    && I18n.t("autosetup.ui.menuAutonomy")
                        .equals(bar.getMenu(i).getText()))
                {
                    slot = i;
                }
            }

            assertTrue(slot >= 0, "no autonomy heading on the bar before the connect, so OB-202's"
                + " placeholder is not holding the slot and this test cannot watch it being replaced");

            JMenu placeholder = bar.getMenu(slot);

            // THE NOTICE GOES UP: `greyTheMenus` is what `showConnecting` does to the bar, without a window on screen.
            onTheNotice(ui, "greyTheMenus");

            // AND THE CONNECT HAPPENS UNDER IT, which is where the autonomy menu is built and added.
            SandboxedWindow.wire(ui, model);

            assertEquals(bar.getMenuCount(), before,
                "the bar changed shape during the connect. OB-202's placeholder exists so that it"
                + " cannot - the heading must be in its slot from the first frame and stay there");

            assertNotSame(bar.getMenu(slot), placeholder,
                "nothing replaced the placeholder during the connect, so this test is not asking"
                + " about anything - OB-187 is about a menu that arrives after the bar has been"
                + " greyed, and OB-202 turned that arrival from an append into a replacement");

            // THE CONTROL: a menu that ought to be off anyway would be gray for a reason unrelated to the notice.
            assertTrue(ui.editorWindows().isLayoutLoaded() && ui.canUseAutonomy(),
                "the sandbox layout is not one autonomy can be set up for, so the autonomy menu is "
                + "switched off by its own rule and this test cannot see the notice's hold at all");

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                JMenu menu = bar.getMenu(i);

                if (menu == null) continue;

                assertFalse(menu.isEnabled(),
                    "the " + menu.getText() + " menu is live while the window is still saying it is "
                    + "connecting, so it stops being grey at its own moment and the bar settles in "
                    + "stages (OB-187)");
            }

            // AND THE ONE MOMENT.
            onTheNotice(ui, "ungreyTheMenus");

            JMenu autonomy = named(bar, AutonomyMenu.class);

            assertNotNull(autonomy, "the autonomy menu is not on the bar after the connect");

            assertTrue(autonomy.isEnabled(),
                "the autonomy menu did not come back when the notice came off, so holding it during "
                + "the connect has turned a menu that ungreyed early into one that never ungreys");

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                JMenu menu = bar.getMenu(i);

                if (menu == null || menu == autonomy) continue;

                assertTrue(menu.isEnabled(),
                    "the " + menu.getText() + " menu did not come back when the notice came off");
            }
        });
    }

    /**
     * "Combine linked pages" sits immediately after "Duplicate Current Page".
     *
     * Combining pages is the same kind of act as duplicating one.  Found by searching for the item rather than by
     * index, which moves whenever somebody adds an item in the designer.  Both adjacent claims are needed: "after
     * Duplicate" alone passes for an item at the bottom of a menu whose last entry is Duplicate, "not last" alone for
     * one in the middle.
     *
     * MUTATION: move `modifyLocalLayoutMenu.add(combineLinkedPagesMenuItem)` below Delete in
     * `initComponents` and this fails, naming where the item landed.
     */
    @Test
    public void testCombineSitsRightAfterDuplicateCurrentPage() throws Exception
    {
        onAnUnconnectedWindow("a menu is on a window", (ui, model) ->
        {
            // The real start-up, the menu as the user sees it.
            SandboxedWindow.wire(ui, model);

            JMenu manage = MainWindow.part(ui, "modifyLocalLayoutMenu");

            JMenuItem duplicate = MainWindow.part(ui, "duplicateLayoutMenuItem");
            JMenuItem combine = MainWindow.part(ui, "combineLinkedPagesMenuItem");

            assertNotNull(manage, "the Manage Pages menu is not there, so this proves nothing");
            assertNotNull(duplicate, "Duplicate Current Page is not there");
            assertNotNull(combine, "Combine linked pages was never mounted, so its place cannot be "
                + "asserted - the form adds it");

            int at = indexOf(manage, combine);
            int after = indexOf(manage, duplicate);

            assertTrue(at >= 0, "Combine linked pages is not on the Manage Pages menu at all");
            assertTrue(after >= 0, "Duplicate Current Page is not on the Manage Pages menu");

            assertEquals(at, after + 1,
                "Combine linked pages is at position " + at + " and Duplicate Current Page at "
                + after + ", so it is not the next item.  `add()` appends, which put it below the "
                + "divider and below Delete - in the group the menu's gaps say is about destroying a "
                + "page (Adam, 2026-09-10).  The menu holds: " + shapeOf(manage));

            // AND NOT LAST, which is the half "after Duplicate" cannot see on a menu whose last entry
            // is Duplicate.
            assertTrue(at < manage.getMenuComponentCount() - 1,
                "Combine linked pages is the last entry on the menu: " + shapeOf(manage));
        });
    }

    /** What a claim does with its window, which has not been given its model yet. */
    private interface BeforeTheConnect
    {
        void run(TrainControlUI ui, MarklinControlStation model) throws Exception;
    }

    /**
     * A claim on a window of its own, before `SandboxedWindow.wire` connects it to its model; closed after it whatever
     * it does.  Skipped, saying `why`, where there is no display.
     */
    private static void onAnUnconnectedWindow(String why, BeforeTheConnect claim) throws Exception
    {
        Display.needed(why);

        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;
        TrainControlUI ui = null;

        try
        {
            // BEFORE the model (OB-111): `init` reads the machine-global layout preference and would otherwise open
            // Adam's real railway.
            sandbox = LayoutSandbox.open();

            model = TestStation.simulated();

            model.stop();

            ui = Components.onTheEventThread(() -> new TrainControlUI());

            claim.run(ui, model);
        }
        finally
        {
            Teardown.close(sandbox, model, ui);
        }
    }

    /** Where a component sits on a menu, or -1. */
    private static int indexOf(JMenu menu, Object what)
    {
        for (int i = 0; i < menu.getMenuComponentCount(); i++)
        {
            if (menu.getMenuComponent(i) == what) return i;
        }

        return -1;
    }

    /** The menu's entries in order, for a failure message somebody can act on. */
    private static String shapeOf(JMenu menu)
    {
        StringBuilder out = new StringBuilder();

        for (int i = 0; i < menu.getMenuComponentCount(); i++)
        {
            Component c = menu.getMenuComponent(i);

            if (out.length() > 0) out.append(" | ");

            if (c instanceof JSeparator) out.append("----");
            else if (c instanceof JMenuItem) out.append(((JMenuItem) c).getText());
            else out.append(c.getClass().getSimpleName());
        }

        return out.toString();
    }

    /** The first menu on the bar of the given kind: by type, because the menu's text is translated. */
    private static JMenu named(JMenuBar bar, Class<?> kind)
    {
        for (int i = 0; i < bar.getMenuCount(); i++)
        {
            if (kind.isInstance(bar.getMenu(i))) return bar.getMenu(i);
        }

        return null;
    }

    /** A no-argument method of the window's `ConnectingNotice`, by name, on the event thread. */
    private static void onTheNotice(TrainControlUI on, String name)
    {
        final Object notice = MainWindow.part(on, "connectingNotice");

        Components.run(() -> Reflect.call(notice.getClass(), notice, name));
    }

    /**
     * Every tooltip on the menu bar is short, and one too wide for a line is wrapped (FR-112): a hundred characters in
     * English and a hundred and thirty in the others.  After the connect, so the Autonomy menu mounted then is walked
     * with the rest.
     *
     * MUTATION: take the walk out of the constructor, or put a long sentence back on any item, and this fails.
     */
    @Test
    public void testTheMenuBarsTooltipsAreShortAndWrapped() throws Exception
    {
        onAnUnconnectedWindow("a menu bar is on a window", (ui, model) ->
        {
            SandboxedWindow.wire(ui, model);

            final Set<String> tips = new LinkedHashSet<>();

            Components.run(() ->
            {
                for (int i = 0; i < ui.getJMenuBar().getMenuCount(); i++) tipsIn(ui.getJMenuBar().getMenu(i), tips);
            });

            assertTrue(tips.size() > 10, "precondition: the menu bar carries only " + tips.size() + " tooltips, so the walk"
                + " did not reach its items");

            int limit = "en".equals(I18n.getLocale().getLanguage()) ? 100 : 130;

            List<String> wrong = new ArrayList<>();

            for (String tip : tips)
            {
                String said = tip.replaceAll("<[^>]*>", " ").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&amp;", "&").replaceAll("\\s+", " ").trim();

                // A Recent Layouts item's tip is its folder's path: the user's data, not wording, so only its wrap counts
                boolean aPath = new File(said).isAbsolute();

                if (said.length() > limit && !aPath) wrong.add("(" + said.length() + "): " + said);
                else if (!tip.contains("width") && !fitsOnALine(said)) wrong.add("(unwrapped): " + said);
            }

            assertTrue(wrong.isEmpty(), wrong.size() + " tooltips on the menu bar are too long or too wide (FR-112): "
                + wrong);
        });
    }

    /** Every tooltip on a menu, its items and its submenus. */
    private static void tipsIn(Container menu, Set<String> into)
    {
        if (menu == null) return;

        if (menu instanceof JComponent && ((JComponent) menu).getToolTipText() != null)
        {
            into.add(((JComponent) menu).getToolTipText());
        }

        Component[] items = menu instanceof JMenu
            ? ((JMenu) menu).getMenuComponents() : menu.getComponents();

        for (Component item : items)
        {
            if (item instanceof JMenu) tipsIn((JMenu) item, into);
            else if (item instanceof JComponent && ((JComponent) item).getToolTipText() != null)
            {
                into.add(((JComponent) item).getToolTipText());
            }
        }
    }

    /**
     * Whether text fits on one tooltip line, by the editor's own rule (`TooltipText.fitsOnOneLine`), so the
     * claim and the wrapping cannot disagree.
     */
    private static boolean fitsOnALine(String text)
    {
        return Reflect.<Boolean>call(TooltipText.class, null, "fitsOnOneLine", text);
    }
}
