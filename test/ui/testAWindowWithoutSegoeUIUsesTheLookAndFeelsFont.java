package ui;

import java.awt.Component;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.UIResource;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.gui.RouteEditorWindow;
import org.traincontrol.gui.widgets.FallbackFonts;
import support.Components;

/**
 * FR-280: on a machine without Segoe UI or Tahoma (Linux, macOS), a window that asks for them by name shows the look
 * and feel's font instead of Java's Dialog, through the hook the application installs with its look and feel; where
 * they are installed, no font is replaced.  `unit.testFallbackFonts` holds the rules.
 */
public class testAWindowWithoutSegoeUIUsesTheLookAndFeelsFont
{
    /** The components of the tree with a font of their own written in Segoe UI or Tahoma, not the look and feel's. */
    private static List<String> writtenIn(Component root)
    {
        List<String> found = new ArrayList<>();

        for (Component c : Components.all(root, Component.class, null))
        {
            String name = c.isFontSet() && !(c.getFont() instanceof UIResource) ? c.getFont().getName() : "";

            if (name.startsWith("Segoe UI") || name.equals("Tahoma")) found.add(c.getClass().getSimpleName() + " "
                + name);
        }

        return found;
    }

    /**
     * The route editor, built where the families are installed and opened where they are not, keeps no Segoe UI or
     * Tahoma, and a label added after it opened gets the look and feel's font too, Semibold its semibold one.  The
     * look and feel's fonts are Dialog and DialogInput here, as Windows' own are Segoe UI.
     *
     * MUTATION: in `TrainControlUI.installLookAndFeel`, leave out `FallbackFonts.install()`, and the window keeps its
     * written-in fonts.
     */
    @Test
    public void testTheWindowKeepsNoSegoeUIOrTahoma() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the route editor is a window");

        final RouteEditorWindow[] frame = new RouteEditorWindow[1];
        final JLabel late = new JLabel("added after opening");
        final Object lookAndFeels = UIManager.get("defaultFont"), semibold = UIManager.get("semibold.font");

        try
        {
            UIManager.put("defaultFont", new FontUIResource(Font.DIALOG, Font.PLAIN, 12));
            UIManager.put("semibold.font", new FontUIResource(Font.DIALOG_INPUT, Font.PLAIN, 12));
            FallbackFonts.assumeInstalled(family -> true);
            SwingUtilities.invokeAndWait(() -> frame[0] = new RouteEditorWindow(null, null));
            assertFalse(Components.onTheEventThread(() -> writtenIn(frame[0])).isEmpty(),
                "precondition: the route editor asks for no Segoe UI or Tahoma, so this proves nothing");

            FallbackFonts.assumeInstalled(family -> false);
            SwingUtilities.invokeAndWait(() -> frame[0].setVisible(true));
            Components.settle();
            assertEquals(Components.onTheEventThread(() -> writtenIn(frame[0])), new ArrayList<String>(),
                "with Segoe UI and Tahoma missing, these kept them and so fall back to Dialog");

            late.setFont(new Font("Segoe UI Semibold", Font.PLAIN, 13));
            SwingUtilities.invokeAndWait(() -> frame[0].getContentPane().add(late));
            Components.settle();
            assertEquals(late.getFont().getName(), Font.DIALOG_INPUT, "a label added after the window opened kept "
                + late.getFont().getName());
            assertEquals(late.getFont().getStyle(), Font.PLAIN, "the style was not kept");
            assertEquals(late.getFont().getSize(), 13, "the size was not kept");
        }
        finally
        {
            UIManager.put("defaultFont", lookAndFeels);
            UIManager.put("semibold.font", semibold);
            FallbackFonts.assumeInstalled(null);
            if (frame[0] != null) SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
    }

    /**
     * On Windows, where the families are installed, the system says so and opening the window replaces no font object.
     *
     * MUTATION: in `FallbackFonts.replacement`, drop `|| installed(name)`, and every written-in font is replaced.
     */
    @Test
    public void testWhereTheFamiliesAreInstalledNoFontIsReplaced() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the route editor is a window");
        if (!System.getProperty("os.name").startsWith("Windows")) throw new SkipException("Segoe UI is Windows' own");

        for (String name : new String[] {"Segoe UI", "Segoe UI Semibold", "Segoe UI Black", "Tahoma"})
        {
            Font f = new Font(name, Font.PLAIN, 14);

            assertTrue(FallbackFonts.replacement(f) == f, name + " is not found installed on Windows");
        }

        final RouteEditorWindow[] frame = new RouteEditorWindow[1];
        final Map<Component, Font> before = new IdentityHashMap<>();

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                frame[0] = new RouteEditorWindow(null, null);
                for (Component c : Components.all(frame[0], Component.class, null))
                {
                    if (c.isFontSet()) before.put(c, c.getFont());
                }
                frame[0].setVisible(true);
            });
            Components.settle();
            assertFalse(Components.onTheEventThread(() -> writtenIn(frame[0])).isEmpty(),
                "precondition: the route editor asks for no Segoe UI or Tahoma, so this proves nothing");

            List<String> replaced = Components.onTheEventThread(() ->
            {
                List<String> out = new ArrayList<>();

                for (Map.Entry<Component, Font> e : before.entrySet())
                {
                    if (e.getKey().getFont() != e.getValue()) out.add(e.getKey().getClass().getSimpleName() + " "
                        + e.getValue().getName() + " became " + e.getKey().getFont().getName());
                }

                return out;
            });

            assertEquals(replaced, new ArrayList<String>(), "on Windows, opening the window replaced these fonts");
        }
        finally
        {
            if (frame[0] != null) SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        }
    }
}
