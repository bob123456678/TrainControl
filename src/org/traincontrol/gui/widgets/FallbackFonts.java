package org.traincontrol.gui.widgets;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerEvent;
import java.awt.font.TextAttribute;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.swing.UIManager;

/**
 * Where Segoe UI or Tahoma is not installed (Linux, macOS), a font written in those names would fall back to Dialog:
 * such a component gets the look and feel's own font in the same style and size instead (FR-280).  Where the family is
 * installed, no font is replaced.
 */
public final class FallbackFonts
{
    private static Predicate<String> installed;
    private static Set<String> families;

    /** Applies the rule to each component as it is shown, a window each time it opens, or added; called once. */
    public static void install()
    {
        Toolkit.getDefaultToolkit().addAWTEventListener(e ->
        {
            if (e.getID() == ComponentEvent.COMPONENT_SHOWN) apply((Component) e.getSource());
            else if (e.getID() == ContainerEvent.COMPONENT_ADDED) apply(((ContainerEvent) e).getChild());
        }, AWTEvent.COMPONENT_EVENT_MASK | AWTEvent.CONTAINER_EVENT_MASK);
    }

    /** Which font families count as installed; null asks the system (for tests). */
    public static synchronized void assumeInstalled(Predicate<String> which)
    {
        installed = which;
    }

    /** Gives every component in the tree whose own font is a missing Segoe UI or Tahoma the look and feel's font. */
    public static void apply(Component c)
    {
        if (c.isFontSet())
        {
            Font f = c.getFont(), swapped = replacement(f);
            if (swapped != f) c.setFont(swapped);
        }
        if (c instanceof Container) for (Component child : ((Container) c).getComponents()) apply(child);
    }

    /**
     * The font, or for a missing Segoe UI or Tahoma the look and feel's: semibold for Semibold, bold for Black, with
     * the written font's other attributes, such as an underline.
     */
    public static Font replacement(Font f)
    {
        String name = f == null ? "" : f.getName();
        Font base = UIManager.getFont(name.endsWith(" Semibold") ? "semibold.font" : "defaultFont");
        if (base == null || !(name.startsWith("Segoe UI") || name.equals("Tahoma")) || installed(name)) return f;
        Map<TextAttribute, Object> rest = new HashMap<>(f.getAttributes());
        rest.keySet().removeAll(Arrays.asList(TextAttribute.FAMILY, TextAttribute.WEIGHT));
        return base.deriveFont(f.getStyle() | (name.endsWith(" Black") ? Font.BOLD : Font.PLAIN), f.getSize2D())
            .deriveFont(rest);
    }

    /** Whether the font family is installed here, asked of the system once. */
    public static synchronized boolean installed(String family)
    {
        if (installed != null) return installed.test(family);
        if (families == null)
        {
            families = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        }
        return families.contains(family);
    }
}
