package org.traincontrol.gui.util;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.UIManager;

/**
 * Tooltips that wrap at a fixed width instead of running off the screen.
 */
public final class TooltipText
{
    private TooltipText()
    {
    }

    /** Text as HTML shows it literally; none for null. */
    public static String escaped(String text)
    {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Text wrapped at `width` pixels as `wrapped` wraps a tooltip; 0 or less leaves it on one line. */
    public static String wrappedAt(String text, int width)
    {
        if (text == null || width <= 0) return text;
        return "<html><body style='width: " + width + "px'>"
            + escaped(text)
            + "</body></html>";
    }

    /** A tooltip that wraps instead of running off the screen. */
    public static String wrapped(String text)
    {
        if (text == null || text.trim().isEmpty()) return text;
        // Already markup: left as it is
        if (text.trim().toLowerCase().startsWith("<html")) return text;

        // One line where it fits (MT-613), or a short reason sits in a wide box.
        if (fitsOnOneLine(text)) return "<html>" + escaped(text) + "</html>";
        return "<html><body style='width: " + TOOLTIP_WIDTH + "px'>" + escaped(text) + "</body></html>";
    }

    /** A tooltip, or null, wrapped only where too wide for one line; "Control+A" stays plain text (FR-112). */
    public static String wrappedIfLong(String text)
    {
        if (text == null || text.trim().toLowerCase().startsWith("<html") || fitsOnOneLine(text)) return text;
        return wrapped(text);
    }

    /** Wraps every too-wide tooltip on a menu and its submenus (FR-112), and shows its items' texts, names in them, plain. */
    public static void wrapTheTooltips(Container menu)
    {
        Component[] items = menu instanceof JMenu ? ((JMenu) menu).getMenuComponents() : menu.getComponents();
        for (Component item : items)
        {
            if (item instanceof JComponent)
            {
                JComponent each = (JComponent) item;
                String tip = each.getToolTipText();
                if (tip != null) each.setToolTipText(wrappedIfLong(tip));
                if (item instanceof JMenuItem) UiStyle.plain(each);
            }

            if (item instanceof JMenu) wrapTheTooltips((JMenu) item);
        }
    }

    /** The width a tooltip wraps at, in pixels. */
    public static final int TOOLTIP_WIDTH = 320;

    /** TOOLTIP_WIDTH in measuring pixels: a CSS width is drawn at the screen's resolution (OB-358). */
    private static int wrappingWidth()
    {
        int dpi = java.awt.GraphicsEnvironment.isHeadless() ? 96 : Toolkit.getDefaultToolkit().getScreenResolution();
        return dpi > 0 ? (int) Math.round(TOOLTIP_WIDTH * dpi / 96.0) : TOOLTIP_WIDTH;
    }

    /** Whether a tooltip's text fits one line of the wrapping width, in the tooltip font. */
    private static boolean fitsOnOneLine(String text)
    {
        if (text.indexOf('\n') >= 0) return false;

        Font font = UIManager.getFont("ToolTip.font");
        if (font == null) font = new Font(Font.DIALOG, Font.PLAIN, 12);
        java.awt.Graphics2D scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();

        try
        {
            return scratch.getFontMetrics(font).stringWidth(text) <= wrappingWidth();
        }
        finally
        {
            scratch.dispose();
        }
    }
}
