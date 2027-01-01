package support;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.event.MenuListener;
import org.testng.Assert;
import org.traincontrol.gui.util.TooltipText;

/** Menu items, found through submenus by what they say. */
public final class Menus
{
    private Menus()
    {
    }

    /** Has a menu of the menu bar fill itself and gray what it must, as opening it does; nothing shows on the screen. */
    public static void open(JMenu menu)
    {
        Components.run(() ->
        {
            for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);
        });
    }

    /**
     * An item of a menu, its submenus searched too, by what it says.
     *
     * @param menu the open menu
     * @param text what the item says
     * @return the item
     */
    public static JMenuItem item(Container menu, String text)
    {
        final JMenuItem found = find(menu, text);

        Assert.assertNotNull(found, "precondition: the menu has no \"" + text + "\"");

        return found;
    }

    /**
     * The menu item that says exactly this, through a menu's items and its submenus' (a container's children
     * otherwise), on the calling thread; null when none, or no menu.
     */
    public static JMenuItem find(Container menu, String text)
    {
        if (menu == null) return null;

        Component[] children = menu instanceof JMenu ? ((JMenu) menu).getMenuComponents() : menu.getComponents();

        for (Component child : children)
        {
            if (child instanceof JMenuItem && text.equals(((JMenuItem) child).getText()))
            {
                return (JMenuItem) child;
            }

            if (child instanceof JMenu)
            {
                JMenuItem found = find((JMenu) child, text);

                if (found != null) return found;
            }
        }

        return null;
    }

    /** The item of the menu itself, not of a submenu, that says this; null when none, or no menu. */
    public static JMenuItem direct(Container menu, String text)
    {
        if (menu == null) return null;

        for (Component child : menu instanceof JMenu ? ((JMenu) menu).getMenuComponents() : menu.getComponents())
        {
            if (child instanceof JMenuItem && text.equals(((JMenuItem) child).getText())) return (JMenuItem) child;
        }

        return null;
    }

    /** Whether the menu holds an item that says this. */
    public static boolean has(Container menu, String text)
    {
        return find(menu, text) != null;
    }

    /** What each item says, top to bottom, a submenu's own text and then its items'; dividers left out. */
    public static List<String> texts(Container menu)
    {
        List<String> out = new ArrayList<>();

        for (Component child : menu instanceof JMenu ? ((JMenu) menu).getMenuComponents() : menu.getComponents())
        {
            if (child instanceof JMenuItem) out.add(((JMenuItem) child).getText());

            if (child instanceof JMenu) out.addAll(texts((JMenu) child));
        }

        return out;
    }

    /** Chooses an item that is not grayed, answering by the rule, until this many questions are asked; what they were. */
    public static List<Answering.Question> choose(JMenuItem item, Function<String, Answering.Answer> rule,
        int questions)
    {
        Assert.assertTrue(item.isEnabled(), "precondition: \"" + item.getText() + "\" is grayed");

        try (Answering answering = Answering.start(rule))
        {
            Mouse.choose(item);

            Assert.assertTrue(answering.awaitAsked(questions, 20000), "\"" + item.getText() + "\" asked " + answering.asked());

            Components.settle();

            return answering.questions();
        }
    }

    /** The menu's items were made ready as it was shown: no tooltip runs past one line (FR-112), names in them stay plain. */
    public static void assertTipsWrapped(JPopupMenu menu)
    {
        for (JMenuItem item : Components.all(menu, JMenuItem.class, each -> true))
        {
            Assert.assertEquals(item.getToolTipText(), TooltipText.wrappedIfLong(item.getToolTipText()), item.getText());
            Assert.assertEquals(item.getClientProperty("html.disable"), true, item.getText() + " may be read as markup");
        }
    }

    /** Every tooltip on a menu, its items and its submenus. */
    public static void tipsIn(Container menu, Set<String> into)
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
}
