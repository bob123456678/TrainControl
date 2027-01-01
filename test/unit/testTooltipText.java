package unit;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.UIManager;
import org.traincontrol.gui.util.TooltipText;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TooltipText` on its own: a tooltip that fits stays one line, a long one wraps at `TOOLTIP_WIDTH`, markup is left
 * alone, and a menu's tooltips are wrapped down every submenu.  Its integration tests are
 * `regression.testTheToolbarButtonsHonourTheirTooltips` and `regression.testTheMenuBarIsWired`.
 */
public class testTooltipText
{
    /** Three sentences: wider than one line of the wrapping width at any screen resolution. */
    private static final String LONG = "The train waits at the station until the road ahead is clear of every other"
        + " train.  It leaves once the signal turns green.  Nothing else holds it back, and nothing else lets it go.";

    /**
     * A short tooltip is one line of html, escaped, and not padded to the wrapping width (MT-613); `wrappedIfLong`
     * leaves it plain, and blank text is left as it is.
     *
     * MUTATION: in `wrapped`, drop the one-line case, and the short text gets the wrapping width.
     */
    @Test
    public void testAShortTooltipStaysOneLine()
    {
        assertEquals(TooltipText.wrapped("Stop <now> & go"), "<html>Stop &lt;now&gt; &amp; go</html>");
        assertEquals(TooltipText.wrappedIfLong("Control+A"), "Control+A", "a short tooltip was made html");
        assertNull(TooltipText.wrapped(null));
        assertEquals(TooltipText.wrapped("  "), "  ", "blank text was changed");
    }

    /**
     * A medium tooltip, wider than a third of `TOOLTIP_WIDTH` in the tooltip font and well inside it, stays one line:
     * it is measured against TOOLTIP_WIDTH at the screen's resolution (OB-358).
     *
     * MUTATION: make `wrappingWidth` return `TOOLTIP_WIDTH / 3`, and the medium tooltip wraps.
     */
    @Test
    public void testAMediumTooltipStaysOneLine()
    {
        String medium = "Stops the train at the next station it reaches";
        Font font = UIManager.getFont("ToolTip.font") != null ? UIManager.getFont("ToolTip.font")
            : new Font(Font.DIALOG, Font.PLAIN, 12);
        Graphics2D scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        int width = scratch.getFontMetrics(font).stringWidth(medium);
        scratch.dispose();

        assertTrue(width > TooltipText.TOOLTIP_WIDTH / 3 && width < TooltipText.TOOLTIP_WIDTH * 3 / 4,
            "precondition: the medium tooltip is " + width + " pixels wide");
        assertEquals(TooltipText.wrappedIfLong(medium), medium, "a medium tooltip was wrapped");
        assertEquals(TooltipText.wrapped(medium), "<html>" + medium + "</html>", "a medium tooltip got the full width");
    }

    /**
     * A long tooltip, or one with a line break, wraps at `TOOLTIP_WIDTH` by `wrapped` and `wrappedIfLong` alike;
     * `wrappedAt` wraps at the width it is given, and leaves the text alone at 0.
     *
     * MUTATION: in `wrappedIfLong`, return the text whatever its length, and the long one runs off the screen.
     */
    @Test
    public void testALongTooltipWrapsAtTheWidth()
    {
        String atTheWidth = "<html><body style='width: " + TooltipText.TOOLTIP_WIDTH + "px'>";

        assertEquals(TooltipText.TOOLTIP_WIDTH, 320);
        assertEquals(TooltipText.wrapped(LONG), atTheWidth + LONG + "</body></html>");
        assertEquals(TooltipText.wrappedIfLong(LONG), atTheWidth + LONG + "</body></html>");
        assertEquals(TooltipText.wrapped("One\nTwo"), atTheWidth + "One\nTwo</body></html>",
            "text with a line break was put on one line");

        assertEquals(TooltipText.wrappedAt("a < b", 200), "<html><body style='width: 200px'>a &lt; b</body></html>");
        assertEquals(TooltipText.wrappedAt(LONG, 0), LONG, "a width of 0 wrapped the text");
    }

    /**
     * Text put into markup is shown as it was typed, tags and ampersands included; no text is nothing.
     *
     * MUTATION: in `escaped`, drop the replacement of `&`, `<` or `>`, or the answer for null.
     */
    @Test
    public void testTextIsEscapedForMarkup()
    {
        assertEquals(TooltipText.escaped("<b>R&D</b> &lt;"), "&lt;b&gt;R&amp;D&lt;/b&gt; &amp;lt;");
        assertEquals(TooltipText.escaped(null), "");
    }

    /**
     * Text that is already markup is left as it is, in any case and after spaces, short or long.
     *
     * MUTATION: in `wrapped`, drop the `<html` check, and markup is escaped into tags shown as text.
     */
    @Test
    public void testMarkupIsLeftAlone()
    {
        assertEquals(TooltipText.wrapped("<html><b>Busy</b></html>"), "<html><b>Busy</b></html>");
        assertEquals(TooltipText.wrapped(" <HTML>x"), " <HTML>x");
        assertEquals(TooltipText.wrappedIfLong("<html>" + LONG), "<html>" + LONG);
    }

    /**
     * `wrapTheTooltips` wraps every too-wide tooltip on a menu, its submenus' items included, and leaves a short one
     * plain (FR-112).
     *
     * MUTATION: in `wrapTheTooltips`, drop the walk into submenus, and the nested item's tooltip runs off the screen.
     */
    @Test
    public void testAMenuIsWrappedDownEverySubmenu()
    {
        JMenu menu = new JMenu("File");
        JMenu submenu = new JMenu("Open");
        JMenuItem top = new JMenuItem("Save");
        JMenuItem nested = new JMenuItem("Recent");
        JMenuItem plain = new JMenuItem("Quit");

        top.setToolTipText(LONG);
        nested.setToolTipText(LONG);
        plain.setToolTipText("Control+Q");
        submenu.add(nested);
        menu.add(top);
        menu.add(submenu);
        menu.add(plain);

        TooltipText.wrapTheTooltips(menu);

        assertEquals(top.getToolTipText(), TooltipText.wrapped(LONG), "the menu's own item was not wrapped");
        assertEquals(nested.getToolTipText(), TooltipText.wrapped(LONG), "the submenu's item was not wrapped");
        assertEquals(plain.getToolTipText(), "Control+Q", "a short tooltip was changed");
    }
}
