package unit;

import java.awt.Font;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.AWTEventListenerProxy;
import java.awt.font.TextAttribute;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.widgets.FallbackFonts;
import static org.testng.Assert.*;

/**
 * `FallbackFonts` on its own (FR-280): which fonts it replaces and with what, against a look and feel font set here and
 * families declared installed or missing.  `ui.testAWindowWithoutSegoeUIUsesTheLookAndFeelsFont` is its integration
 * test, in a real window.
 */
public class testFallbackFonts
{
    /** The look and feel's font in these tests: a family no written-in font asks for. */
    private static final Font LAF = new FontUIResource(Font.MONOSPACED, Font.PLAIN, 9);

    /** The look and feel's semibold font: FlatLaf's is the default font itself on Linux. */
    private static final Font SEMIBOLD = new FontUIResource(Font.SERIF, Font.PLAIN, 9);

    private static final Predicate<String> NONE = family -> false, ALL = family -> true;

    private Object defaultFont, semiboldFont;

    @BeforeMethod
    public void lookAndFeelFont()
    {
        defaultFont = UIManager.get("defaultFont");
        semiboldFont = UIManager.get("semibold.font");
        UIManager.put("defaultFont", LAF);
        UIManager.put("semibold.font", SEMIBOLD);
    }

    @AfterMethod(alwaysRun = true)
    public void putBack()
    {
        UIManager.put("defaultFont", defaultFont);
        UIManager.put("semibold.font", semiboldFont);
        FallbackFonts.assumeInstalled(null);
    }

    /**
     * A missing Segoe UI or Tahoma becomes the look and feel's family, in the same style and size, every variant of
     * Segoe UI included.
     *
     * MUTATION: in `replacement`, test `!installed(name)` instead of `installed(name)`, and nothing is replaced.
     */
    @Test
    public void testAMissingFamilyGetsTheLookAndFeelsFont()
    {
        FallbackFonts.assumeInstalled(NONE);

        for (String name : new String[] {"Segoe UI", "Tahoma", "Segoe UI Symbol", "Segoe UI Black"})
        {
            Font got = FallbackFonts.replacement(new Font(name, Font.PLAIN, 14));

            assertEquals(got.getName(), LAF.getName(), name + " was not replaced by the look and feel's font");
            assertEquals(got.getSize(), 14, name + " lost its size");
            assertFalse(got instanceof javax.swing.plaf.UIResource,
                "a UIResource font is replaced again by the look and feel the next time it updates the component");
        }
    }

    /**
     * Where every family it swaps is installed (Windows), `install` adds no AWT event listener, so no layout pays for
     * one; a family declared missing after `install` adds its hook, once, and before `install` none.  A fresh copy of
     * the class, whose hook nothing has asked for yet.
     *
     * MUTATION: in `install`, leave out the test of the families, and a listener is added with all installed; leave
     * out `hooked ||`, and two are added; in `assumeInstalled`, call `install()` without `asked`, and one is added
     * before `install`.
     */
    @Test
    public void testWithEveryFamilyInstalledNoListenerIsAdded() throws Exception
    {
        Toolkit toolkit = Toolkit.getDefaultToolkit();
        int before = toolkit.getAWTEventListeners().length;

        try (URLClassLoader fresh = new URLClassLoader(new URL[] {FallbackFonts.class.getProtectionDomain()
            .getCodeSource().getLocation()}, ClassLoader.getSystemClassLoader().getParent()))
        {
            Class<?> copy = Class.forName(FallbackFonts.class.getName(), true, fresh);

            try
            {
                copy.getMethod("assumeInstalled", Predicate.class).invoke(null, NONE);
                assertEquals(toolkit.getAWTEventListeners().length, before, "a listener was added before install");
                copy.getMethod("assumeInstalled", Predicate.class).invoke(null, ALL);
                copy.getMethod("install").invoke(null);
                assertEquals(toolkit.getAWTEventListeners().length, before, "with all installed, a listener was added");
                copy.getMethod("assumeInstalled", Predicate.class).invoke(null, NONE);
                copy.getMethod("install").invoke(null);
                assertEquals(toolkit.getAWTEventListeners().length, before + 1, "a family missing: not one hook");
            }
            finally
            {
                for (AWTEventListener l : toolkit.getAWTEventListeners())
                {
                    AWTEventListener own = ((AWTEventListenerProxy) l).getListener();

                    if (own.getClass().getClassLoader() == fresh) toolkit.removeAWTEventListener(own);
                }
            }
        }
    }

    /**
     * Style and size are kept: bold, italic, and a size between points.
     *
     * MUTATION: in `replacement`, derive with `Font.PLAIN` instead of `f.getStyle()`, and bold and italic are lost;
     * derive without the size, and the look and feel's 9 comes through.
     */
    @Test
    public void testStyleAndSizeAreKept()
    {
        FallbackFonts.assumeInstalled(NONE);

        Font bold = FallbackFonts.replacement(new Font("Segoe UI", Font.BOLD, 12));
        Font italic = FallbackFonts.replacement(new Font("Tahoma", Font.ITALIC, 17).deriveFont(13.5f));

        assertEquals(bold.getStyle(), Font.BOLD);
        assertEquals(bold.getSize(), 12);
        assertEquals(italic.getStyle(), Font.ITALIC);
        assertEquals(italic.getSize2D(), 13.5f, 0.001f);
    }

    /**
     * The written font's other attributes come along: a link's underline (`ChoiceTable.link`) and a strikethrough stay,
     * with the style and size.
     *
     * MUTATION: in `replacement`, leave out `.deriveFont(rest)`, and the underline is lost; leave out
     * `FAMILY` from what is removed, and the font keeps its written family (`WEIGHT`: Black is no longer bold).
     */
    @Test
    public void testOtherAttributesAreKept()
    {
        FallbackFonts.assumeInstalled(NONE);

        Map<TextAttribute, Object> marks = new HashMap<>();

        marks.put(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON);
        marks.put(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON);

        Font got = FallbackFonts.replacement(new Font("Segoe UI Semibold", Font.BOLD, 13).deriveFont(marks));

        assertEquals(got.getName(), SEMIBOLD.getName(), "the underlined Semibold was not replaced");
        assertEquals(got.getAttributes().get(TextAttribute.UNDERLINE), TextAttribute.UNDERLINE_ON,
            "the underline was lost");
        assertEquals(got.getAttributes().get(TextAttribute.STRIKETHROUGH), TextAttribute.STRIKETHROUGH_ON,
            "the strikethrough was lost");
        assertEquals(got.getStyle(), Font.BOLD);
        assertEquals(got.getSize(), 13);
    }

    /**
     * Semibold takes the look and feel's semibold font in its own style, as bold text is wider than Windows' Semibold
     * and would not fit where it was laid out; Black, which the look and feel has no font for, becomes bold; Symbol
     * stays plain.
     *
     * MUTATION: in `replacement`, ask for `defaultFont` whatever the name, and Semibold gets the default font; test
     * `name.endsWith(" Semibold")` for bold instead of `" Black"`, and Black comes out plain.
     */
    @Test
    public void testSemiboldTakesTheSemiboldFontAndBlackBecomesBold()
    {
        FallbackFonts.assumeInstalled(NONE);

        Font semibold = FallbackFonts.replacement(new Font("Segoe UI Semibold", Font.PLAIN, 13));

        assertEquals(semibold.getName(), SEMIBOLD.getName(), "Semibold did not take the look and feel's semibold font");
        assertEquals(semibold.getStyle(), Font.PLAIN);
        assertEquals(semibold.getSize(), 13);
        assertEquals(FallbackFonts.replacement(new Font("Segoe UI Semibold", Font.ITALIC, 13)).getStyle(), Font.ITALIC);
        assertEquals(FallbackFonts.replacement(new Font("Segoe UI Black", Font.PLAIN, 13)).getStyle(), Font.BOLD);
        assertEquals(FallbackFonts.replacement(new Font("Segoe UI Symbol", Font.PLAIN, 13)).getStyle(), Font.PLAIN);
    }

    /**
     * Where the family is installed (every Windows machine), the very same font object is kept, in a whole tree.
     *
     * MUTATION: in `replacement`, drop `|| installed(name)`, and an installed Segoe UI is replaced.
     */
    @Test
    public void testAnInstalledFamilyIsKept()
    {
        FallbackFonts.assumeInstalled(ALL);

        Font segoe = new Font("Segoe UI", Font.PLAIN, 14), tahoma = new Font("Tahoma", Font.BOLD, 11);
        JPanel panel = new JPanel();
        JLabel label = new JLabel("a");
        JButton button = new JButton("b");

        label.setFont(segoe);
        button.setFont(tahoma);
        panel.add(label);
        panel.add(button);
        FallbackFonts.apply(panel);

        assertSame(label.getFont(), segoe, "an installed Segoe UI was replaced");
        assertSame(button.getFont(), tahoma, "an installed Tahoma was replaced");
        assertSame(FallbackFonts.replacement(segoe), segoe);
    }

    /**
     * Fonts of other families are never touched, even with nothing installed.
     *
     * MUTATION: in `replacement`, test `name.startsWith("Segoe")`, and Segoe Print is replaced;
     * `name.startsWith("Tahoma")`, and Tahoma Bold is.
     */
    @Test
    public void testOtherFontsAreUntouched()
    {
        FallbackFonts.assumeInstalled(NONE);

        for (Font f : new Font[] {new Font("Arial", Font.BOLD, 12), new Font(Font.DIALOG, Font.PLAIN, 14),
            new Font("Segoe Print", Font.PLAIN, 14), new Font("Tahoma Bold", Font.PLAIN, 14)})
        {
            assertSame(FallbackFonts.replacement(f), f, f.getName() + " was replaced");
        }
    }

    /**
     * No font is not a font to replace, and a component that only inherits its parent's font is not given one of its
     * own, even when its parent's font is a missing one.
     *
     * MUTATION: in `apply`, drop the `isFontSet()` test, and the child gets a font of its own.
     */
    @Test
    public void testANullFontIsUntouched()
    {
        FallbackFonts.assumeInstalled(NONE);

        assertNull(FallbackFonts.replacement(null));

        JPanel panel = new JPanel();
        JLabel child = new JLabel("inherits");

        panel.add(child);
        panel.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        child.setFont(null);
        FallbackFonts.apply(child);
        assertFalse(child.isFontSet(), "a component without a font of its own was given one");

        FallbackFonts.apply(panel);
        assertEquals(panel.getFont().getName(), LAF.getName(), "control: the parent's own font was not replaced");
    }

    /**
     * Without the look and feel's font (any look and feel but FlatLaf), the written-in font is kept.
     *
     * MUTATION: in `replacement`, leave out `base == null ||`, and it throws.
     */
    @Test
    public void testWithoutALookAndFeelFontTheFontIsKept()
    {
        FallbackFonts.assumeInstalled(NONE);
        UIManager.put("defaultFont", null);

        Font segoe = new Font("Segoe UI", Font.PLAIN, 14);

        assertSame(FallbackFonts.replacement(segoe), segoe);
    }

    /**
     * The whole tree is walked: a label two panels down gets the look and feel's font.
     *
     * MUTATION: in `apply`, leave out the walk over the children, and the label keeps Segoe UI.
     */
    @Test
    public void testTheWholeTreeIsWalked()
    {
        FallbackFonts.assumeInstalled(NONE);

        JPanel outer = new JPanel(), inner = new JPanel();
        JLabel label = new JLabel("deep");

        label.setFont(new Font("Segoe UI Black", Font.PLAIN, 13));
        inner.add(label);
        outer.add(inner);
        FallbackFonts.apply(outer);

        assertEquals(label.getFont().getName(), LAF.getName());
        assertEquals(label.getFont().getStyle(), Font.BOLD);
        assertEquals(label.getFont().getSize(), 13);
    }
}
