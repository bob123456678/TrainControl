package ui;

import java.awt.Component;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.UIResource;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.util.FallbackFonts;
import support.Components;
import support.EditorWindow;
import support.Railway;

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
     * Tahoma, and a label added after it opened gets the look and feel's font too, Semibold its semibold one; so does a
     * font set after it opened, once it is shown again, and not on hiding it.  The look and feel's fonts are Dialog and
     * DialogInput here, as Windows' own are Segoe UI.
     *
     * MUTATION: in `ApplicationLook.installLookAndFeel`, leave out `FallbackFonts.install()`, and the window keeps its
     * written-in fonts (so it does without `if (asked) install()` in `assumeInstalled`, the hook never being added on
     * Windows); in `FallbackFonts.install`, leave out `c.isShowing()`, and hiding the window walks it; walk only on
     * `COMPONENT_ADDED`, and the window shown again keeps the Tahoma.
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

            late.setFont(new Font("Tahoma", Font.BOLD, 11));
            SwingUtilities.invokeAndWait(() -> frame[0].setVisible(false));
            Components.settle();
            assertEquals(late.getFont().getName(), "Tahoma", "hiding the window walked it");
            SwingUtilities.invokeAndWait(() -> frame[0].setVisible(true));
            Components.settle();
            assertEquals(late.getFont().getName(), Font.DIALOG, "a font set after the window opened was kept once it"
                + " was shown again");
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
     * The fonts built once, in static fields, go through the rule, the painted ones included (the keycaps, the decoder
     * pill, the page badge, the switch counts): each class loaded afresh with the families missing holds no Segoe UI or
     * Tahoma.  The diagram's captions ask `FallbackFonts` whether Segoe UI Symbol is installed.
     *
     * MUTATION: build any of these fonts, such as `CurrentKeyRow.KEY_FONT`, without `FallbackFonts.replacement`, and
     * it keeps its written family; in `StationCaption`, ask the system for the families again, and it finds Segoe UI
     * Symbol on Windows.
     */
    @Test
    public void testTheFontsBuiltOnceFollowTheRule() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the look and feel's fonts are a window's");

        final Object lookAndFeels = UIManager.get("defaultFont"), semibold = UIManager.get("semibold.font");
        final List<java.net.URL> code = new ArrayList<>();

        // The run's own class path, in its order, so a class compiled ahead of the build (a mutation) is the one loaded
        for (String entry : System.getProperty("java.class.path").split(java.io.File.pathSeparator))
        {
            code.add(new java.io.File(entry).toURI().toURL());
        }

        try (java.net.URLClassLoader fresh = new java.net.URLClassLoader(code.toArray(new java.net.URL[0]),
            ClassLoader.getSystemClassLoader().getParent()))
        {
            UIManager.put("defaultFont", new FontUIResource(Font.DIALOG, Font.PLAIN, 12));
            UIManager.put("semibold.font", new FontUIResource(Font.DIALOG_INPUT, Font.PLAIN, 12));
            Predicate<String> none = family -> false;
            Class.forName(FallbackFonts.class.getName(), true, fresh).getMethod("assumeInstalled", Predicate.class)
                .invoke(null, none);

            List<String> kept = new ArrayList<>();

            for (String name : new String[] {"org.traincontrol.gui.locomotive.CurrentKeyRow",
                "org.traincontrol.gui.accessory.AccessoryKeyboard", "org.traincontrol.gui.autonomy.AutonomyBanner",
                "org.traincontrol.gui.locomotive.LocomotiveKeyboardPages",
                "org.traincontrol.gui.locomotive.LocomotiveSelectorItem"})
            {
                Class<?> loaded = Class.forName(name, true, fresh);

                assertTrue(loaded != Class.forName(name), "precondition: " + name + " was not loaded afresh");

                for (Field f : loaded.getDeclaredFields())
                {
                    if (!Modifier.isStatic(f.getModifiers()) || f.getType() != Font.class) continue;

                    f.setAccessible(true);

                    String family = ((Font) f.get(null)).getName();

                    if (family.startsWith("Segoe UI") || family.equals("Tahoma")) kept.add(f.getName() + " " + family);
                }
            }

            assertEquals(kept, new ArrayList<String>(), "with Segoe UI and Tahoma missing, these fonts kept them");
            assertEquals(Class.forName("org.traincontrol.gui.layout.StationCaption", true, fresh)
                .getField("LABEL_FONT").get(null), "Segoe UI", "the diagram's captions did not ask FallbackFonts");
        }
        finally
        {
            UIManager.put("defaultFont", lookAndFeels);
            UIManager.put("semibold.font", semibold);
        }
    }

    /**
     * The findings lists' renderer, which sets its fonts on every line, draws a heading in the look and feel's semibold
     * font and a finding in its font where the families are missing.
     *
     * MUTATION: in the `FindingRenderer` constructor, keep the fonts as given, and both lines are Segoe UI.
     */
    @Test
    public void testTheFindingsUseTheLookAndFeelsFont() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the look and feel's fonts are a window's");

        final Object lookAndFeels = UIManager.get("defaultFont"), semibold = UIManager.get("semibold.font");

        try
        {
            UIManager.put("defaultFont", new FontUIResource(Font.DIALOG, Font.PLAIN, 12));
            UIManager.put("semibold.font", new FontUIResource(Font.DIALOG_INPUT, Font.PLAIN, 12));
            FallbackFonts.assumeInstalled(family -> false);

            List<String> drawn = Components.onTheEventThread(() ->
            {
                AutonomyConfigurationsPanel.FindingRenderer renderer = new AutonomyConfigurationsPanel.FindingRenderer(
                    Arrays.asList((AutonomyChecks.Severity) null, AutonomyChecks.Severity.ERROR),
                    Arrays.asList(null, "a square"), new Font("Segoe UI", Font.PLAIN, 14),
                    AutonomyConfigurationsPanel.FONT_GROUP);
                JList<String> list = new JList<>(new String[] {"Station", "a finding"});
                List<String> out = new ArrayList<>();

                for (int line = 0; line < 2; line++)
                {
                    out.add(renderer.getListCellRendererComponent(list, list.getModel().getElementAt(line), line, false,
                        false).getFont().getName());
                }

                return out;
            });

            assertEquals(drawn, Arrays.asList(Font.DIALOG_INPUT, Font.DIALOG), "the heading, then the finding");
        }
        finally
        {
            UIManager.put("defaultFont", lookAndFeels);
            UIManager.put("semibold.font", semibold);
            FallbackFonts.assumeInstalled(null);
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

    /**
     * The main window with its train cards, and the track editor with its palette, ask for no font this computer does not
     * have: Java opens every font file on the event thread to look for one (OB-791).
     *
     * MUTATION: in `AutonomyLocomotiveStatus`, ask for Arial Unicode MS whether it is installed or not; or in
     * `LayoutEditor`, name the palette's font "Sans Serif", which is no family.
     */
    @Test(timeOut = 180000)
    public void testNoFontIsAskedForThatIsNotInstalled() throws Exception
    {
        try (Railway railway = Railway.open("live-snapshot"))
        {
            final LayoutEditor editor = Components.onTheEventThread(() -> new LayoutEditor(
                railway.model.getLayout(railway.model.getLayoutList().get(0)), 30, railway.ui, 0));

            assertTrue(Components.waitFor(() -> !Components.all(railway.ui, AutonomyLocomotiveStatus.class, null).isEmpty(),
                20000), "precondition: no train card");
            assertFalse(Components.onTheEventThread(() -> EditorWindow.palette(editor)).isEmpty(), "precondition: no palette");

            assertEquals(Components.onTheEventThread(() ->
            {
                Set<String> missing = new TreeSet<>();

                for (Component root : new Component[] {railway.ui, editor})
                {
                    for (Component c : Components.all(root, Component.class, null))
                    {
                        String name = c.isFontSet() ? c.getFont().getName() : Font.DIALOG;

                        if (!FallbackFonts.installed(name)) missing.add(c.getClass().getSimpleName() + " " + name);
                    }
                }

                return missing;
            }), new TreeSet<String>(), "fonts asked for that are not installed");
        }
        finally
        {
            EditorWindow.closeAll();
        }
    }
}
