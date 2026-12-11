package ui;

import support.Reflect;
import java.awt.Dimension;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.JLabel;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;
import support.Display;
import support.LanguageFit;

/**
 * Every language fits in the window it was translated for: `testMessageBundles` checks that strings are CORRECT,
 * nothing else checks their LENGTH (German and Polish run half again as long as English).  A Swing component narrower
 * than its text draws it clipped, so one comparison per component, on a window laid out at the size the form declares.
 *
 * ONE sandbox around the whole class, fingerprinting `cs2_sample_layout` and failing on a single moved byte: a sandbox
 * per window let a disposed window's scheduled work write to Adam's real railway.
 *
 * Cannot see: panels filled from a railway (its siblings `testEveryLanguageFitsThe*` open those), containers that overflow (scroll panes legitimately hold wider content),
 * and the tab titles (IMAGES).  `LOCALISED_FLOOR` keeps the count of locale-changed components from becoming none.
 *
 * @author Adam
 */
public class testEveryLanguageFits
{
    private static final String[] LANGUAGES = LanguageFit.LANGUAGES;

    private static final File OUT = LanguageFit.OUT;

    private static final File LIVE = LanguageFit.LIVE;

    /** Every component the main window showed, for the comparison with English (`window-ratio.txt`). */
    private static final LanguageFit.Ledger LEDGER = new LanguageFit.Ledger();

    /**
     * How many text-bearing components a non-English run is expected to change: a FLOOR, to catch the locale failing to
     * reach the window, which would make every clean run a statement about English.
     */
    private static final int LOCALISED_FLOOR = 30;

    /** What each language's window packs to. */
    private static final Map<String, Integer> packedWidth = new LinkedHashMap<>();

    /** 3.1.0's main window in English, as packed here: no language may make it wider (D162). */
    private static final int WIDEST = 1129;

    /**
     * The rule can fail: the nine-language walk cannot carry its own control, so the RULE is controlled on a component
     * this method owns: a short string in 80 pixels fits, the same label with a long one does not.
     *
     * MUTATION: comparing `getPreferredSize().width` against `getWidth()` again fails the second assertion
     * (`setPreferredSize` is how the fixture fixes the width, which that comparison cannot see).
     */
    @Test
    public void testTheClippingRuleCanActuallyFail()
    {
        Display.needed("a font has to be measured");

        JLabel label = new JLabel("OK");

        // The width fixed the way the form fixes it, which is the case that defeated the old rule.
        label.setPreferredSize(new Dimension(80, 20));
        label.setSize(80, 20);

        assertFalse(LanguageFit.clips(label),
            "\"OK\" was called too wide for 80 pixels, so the rule refuses text that fits and every "
            + "finding below is suspect");

        label.setText("Eine Konfigurationseinstellungsmoeglichkeit die viel zu lang ist");

        assertTrue(LanguageFit.clips(label),
            "a 64-character string was called a fit in 80 pixels, so this test cannot see a clipped "
            + "label at all - which is what it was doing until 2026-09-11. The rule has to measure the "
            + "TEXT, because `setPreferredSize` has already decided what the component will ask for");
    }

    /**
     * The alignment rule can fail (FR-286): a field, a check box and a spinner 3 px off their column, a combo box and a
     * field set to another width than their twins (same items, same columns), and a caption running into the field in
     * its row are each found; controls in line, an X button beside a field and a row's second check box are not.
     *
     * MUTATION: set `LanguageFit.COLUMN` to 0, so no two fields make a column, and the field 3 px off is not found.
     */
    @Test
    public void testTheAlignmentRuleCanActuallyFail()
    {
        Display.needed("a font has to be measured");

        javax.swing.JPanel form = new javax.swing.JPanel(null);
        JLabel caption = new JLabel("Name");
        javax.swing.JTextField one = new javax.swing.JTextField(10);
        javax.swing.JTextField two = new javax.swing.JTextField(10);
        javax.swing.JComboBox<String> three = new javax.swing.JComboBox<>(new String[] {"a"});
        javax.swing.JComboBox<String> four = new javax.swing.JComboBox<>(new String[] {"a"});
        javax.swing.JButton x = new javax.swing.JButton("X");
        javax.swing.JTextField five = new javax.swing.JTextField(10);
        javax.swing.JCheckBox box = new javax.swing.JCheckBox("on");
        javax.swing.JCheckBox yes = new javax.swing.JCheckBox("yes");
        javax.swing.JCheckBox no = new javax.swing.JCheckBox("no");
        javax.swing.JSpinner spin = new javax.swing.JSpinner();

        java.util.Arrays.asList(caption, one, two, three, four, x, five, box, yes, no, spin).forEach(form::add);
        caption.setBounds(0, 0, 90, 24);
        one.setBounds(100, 0, 120, 24);
        two.setBounds(100, 30, 120, 24);
        three.setBounds(100, 60, 120, 24);
        four.setBounds(100, 90, 120, 24);
        x.setBounds(104, 120, 24, 24);
        five.setBounds(100, 150, 120, 24);
        box.setBounds(100, 180, 120, 24);
        yes.setBounds(100, 210, 36, 24);
        no.setBounds(136, 210, 40, 24);
        spin.setBounds(100, 240, 60, 24);

        assertEquals(LanguageFit.outOfLine(form), new ArrayList<String>(), "controls in line were called out of line");

        two.setLocation(103, 30);
        four.setPreferredSize(new Dimension(four.getPreferredSize().width + 20, 24));
        four.setSize(110, 24);
        five.setFont(five.getFont().deriveFont(24f));
        five.setSize(130, 24);
        box.setLocation(103, 180);
        spin.setLocation(103, 240);
        caption.setText("A caption far too long for its ninety pixels");
        caption.setSize(caption.getPreferredSize().width, 24);

        List<String> found = LanguageFit.outOfLine(form);

        assertFound(found, "text field", "starts at x 103", "a field 3 px off its column");
        assertFound(found, "combo box", "110 px wide", "a combo box 10 px narrower than its twin");
        assertFound(found, "text field", "130 px wide", "a field 10 px wider than its twin");
        assertFound(found, "check box", "starts at x 103", "a check box 3 px off its column");
        assertFound(found, "mixed kinds: spinner", "starts at x 103", "a spinner 3 px off its column");
        assertFound(found, "caption", "", "a caption over its field");
        assertEquals(found.size(), 6, "more than the six were found: " + found);
    }

    private static void assertFound(List<String> found, String starts, String has, String what)
    {
        assertTrue(found.stream().anyMatch(f -> f.startsWith(starts) && f.contains(has)), what + " was not found: "
            + found);
    }

    /**
     * A checkbox's box counts (OB-523): FlatLaf draws it with no icon on the button, so the German Station Settings
     * box `autosetup.ui.stationMayChoose`, given only the room its words and insets need, is clipped; at its preferred
     * width it fits.
     *
     * MUTATION: drop the default icon from `LanguageFit.requiredWidth`, and the first assertion fails.
     */
    @Test
    public void testTheClippingRuleCountsACheckBoxsBox()
    {
        Display.needed("a font has to be measured");

        Locale was = Locale.getDefault();

        try
        {
            LanguageFit.speak("de");

            javax.swing.JCheckBox box = new javax.swing.JCheckBox(I18n.t("autosetup.ui.stationMayChoose"));
            java.awt.Insets insets = box.getInsets();
            int words = box.getFontMetrics(box.getFont()).stringWidth(box.getText()) + insets.left + insets.right;

            box.setSize(words + LanguageFit.SLACK, 20);

            assertTrue(LanguageFit.clips(box), "a checkbox " + box.getWidth() + " px wide, room for its words but not "
                + "its box, was called a fit: the rule does not count the box the look and feel draws");

            box.setSize(box.getPreferredSize());

            assertFalse(LanguageFit.clips(box), "a checkbox at its own preferred width, " + box.getWidth()
                + " px, was called clipped");
        }
        finally
        {
            LanguageFit.speak(was);
        }
    }

    @Test
    public void testNoLabelIsClippedInAnyLanguage() throws Exception
    {
        Display.needed("a window has to be laid out to be measured");

        OUT.mkdirs();

        String railwayBefore = LanguageFit.fingerprint(LIVE);

        Locale was = Locale.getDefault();

        Map<String, List<String>> clipped = new LinkedHashMap<>();
        Map<String, Integer> inspected = new LinkedHashMap<>();

        // What each language puts on the window, so the reach of this test is a number rather than a hope.
        Map<String, Map<String, String>> localised = new LinkedHashMap<>();

        // ONE sandbox for the whole class, opened before any window and closed after the last: a window schedules work
        // that outlives dispose().
        support.LayoutSandbox sandbox = null;

        try
        {
            // Inside the try, so nothing can leave the preference behind.
            sandbox = support.LayoutSandbox.open();

            for (String language : LANGUAGES)
            {
                int[] seen = {0};

                clipped.put(language, measure(language, seen, localised));

                inspected.put(language, seen[0]);
            }
        }
        finally
        {
            Locale.setDefault(was);
            I18n.setLocale(was);

            // Let what the windows posted run first: work scheduled by a disposed window lands some milliseconds after
            // the last dispose, and fingerprinting before draining the queue samples the folder at the one moment that
            // cannot have seen it.
            try
            {
                for (int pass = 0; pass < 5; pass++)
                {
                    javax.swing.SwingUtilities.invokeAndWait(() -> { });
                }
            }
            catch (Exception draining)
            {
                // A queue that will not drain is not a reason to skip the check below.
            }

            if (sandbox != null) sandbox.close();

            // And in the finally, because the run most likely to have written is the one that threw.
            assertEquals(LanguageFit.fingerprint(LIVE), railwayBefore,
                "this test wrote to " + LIVE + ", which is the operator's real railway and is not "
                + "recoverable.  Whatever it found is beside the point until that is understood");
        }

        StringBuilder report = LanguageFit.report(clipped);

        int total = LanguageFit.total(clipped);

        counts(report, "components with text inspected:", inspected);

        // How many components the locale actually moves, the reach of this test: most of this form's text is baked into
        // the generated layout rather than passed through `I18n`, so a German run leaves it in English and it says
        // nothing about translation length.
        Map<String, String> english = localised.get("en");

        Map<String, Integer> moved = new LinkedHashMap<>();

        if (english != null)
        {
            for (Map.Entry<String, Map<String, String>> e : localised.entrySet())
            {
                if ("en".equals(e.getKey())) continue;

                int differs = 0;

                for (Map.Entry<String, String> one : e.getValue().entrySet())
                {
                    String inEnglish = english.get(one.getKey());

                    if (inEnglish != null && !inEnglish.equals(one.getValue())) differs++;
                }

                moved.put(e.getKey(), differs);
            }

            counts(report, "of those, how many the locale changes:", moved);
        }

        java.nio.file.Files.write(new File(OUT, "clipped.txt").toPath(),
            report.toString().getBytes("UTF-8"));

        LEDGER.write("window");

        // What was looked at, before what was found: a window that is not displayable lays nothing out, so every
        // component has a width of zero and every one is skipped. Both guards below fail on that.
        for (Map.Entry<String, Integer> e : inspected.entrySet())
        {
            assertTrue(e.getValue() >= 40,
                "only " + e.getValue() + " components with text were measured in " + e.getKey()
                + ", which is not a window - the layout did not happen and nothing was asked");
        }

        // The two pictures have to exist first: `sameBytes` answers false when either file is missing and `shoot`
        // swallows a write failure by design, so an unwritable OUT would satisfy the control below by there being
        // nothing to compare.
        assertTrue(new File(OUT, "window-en.png").isFile() && new File(OUT, "window-de.png").isFile(),
            "the screenshots this control compares were never written, so it would pass having "
            + "compared nothing.  Looked in " + OUT);

        assertFalse(LanguageFit.sameBytes(new File(OUT, "window-en.png"), new File(OUT, "window-de.png")),
            "the English and German windows are byte-identical, so the locale is not reaching the "
            + "text and all nine measurements are of the same language");

        // And a floor under the reach, which the screenshot control cannot give: two differing pictures prove the
        // locale reached SOMETHING, this says how many of the measured components are in the language being measured. A
        // floor, because translating one more label should not fail a test.
        for (Map.Entry<String, Integer> e : moved.entrySet())
        {
            assertTrue(e.getValue() >= LOCALISED_FLOOR,
                "only " + e.getValue() + " of the components this measures change when the language is "
                + e.getKey() + ", against " + LOCALISED_FLOOR + " when this was measured. Either the "
                + "locale has stopped reaching the window - in which case every clean run below is "
                + "clean about English - or text has moved out of the bundles and into the form");
        }

        // A component the window's edge or a neighbor covers is laid out wide enough, so the clipping rule below cannot
        // see it: OB-488, the Spanish power ON button 10 pixels under the window's edge.
        List<String> pushed = new ArrayList<>();

        for (LanguageFit.Ledger.Flag f : LEDGER.flags())
        {
            if (f.pushed)
            {
                pushed.add(f.language + " \"" + LanguageFit.oneLine(f.here.text) + "\" wants " + f.here.wants
                    + " and shows " + f.here.visible + " [" + f.path + "]");
            }
        }

        assertTrue(pushed.isEmpty(), "components are pushed partly out of sight at the window's minimum size: " + pushed);

        // The window is never wider than 3.1.0's English default (1129 px here), in any language (D162).
        for (String language : LANGUAGES)
        {
            assertTrue(packedWidth.get(language) <= WIDEST, language + " packs to " + packedWidth.get(language)
                + " px, wider than 3.1.0's English default of " + WIDEST);
        }

        // The layout above copies `display()`'s minimum; this keeps the two from drifting apart.
        String display = new String(java.nio.file.Files.readAllBytes(
            new File("src/org/traincontrol/gui/TrainControlUI.java").toPath()), "UTF-8");
        display = display.replace("\r\n", "\n");
        int packed = display.indexOf("        pack();\n        displayMenuBar();");
        assertTrue(packed >= 0 && display.indexOf(
            "setMinimumSize(new Dimension(this.getSize().width, this.getSize().height));", packed) > packed,
            "display() no longer packs and then takes the packed size as the minimum; update this test's layout to match");

        assertEquals(total, 0,
            "text is clipped - the full list is in " + new File(OUT, "clipped.txt")
            + System.lineSeparator() + report);
    }

    /**
     * What the locomotive panel (power buttons, speed, function buttons) cuts or pushes at the window's minimum width,
     * in ANY language, English included: the ledger's `pushed` flag compares with English, which hid a panel cut 20 px
     * in every language (OB-488).  A component is cut where its visible part is narrower than it is; pushed where it
     * overlaps another button or label of the panel.
     *
     * MUTATION: laying the window out at the form's declared 1110 (the test's `setMinimumSize(getSize())` removed) cuts the ON button, the ">>>>>>>" button and the F3/F7/F11 column, and this fails.
     *
     * The keyboard tab the same way, beside the sidebar's icons (OB-528).  MUTATION: drop `showTabIcons()` from
     * `measure`, and the page walk gives the first tab an icon beside its title, which cuts Latency in every language.
     */
    private static List<String> panelCut(TrainControlUI ui, String name, String called, String language, int least)
    {
        List<String> out = new ArrayList<>();

        try
        {
            java.lang.reflect.Field field = TrainControlUI.class.getDeclaredField(name);

            field.setAccessible(true);

            java.awt.Container panel = (java.awt.Container) field.get(ui);
            List<java.awt.Component> leaves = new ArrayList<>();

            // Its own tab selected, as cutIn skips a hidden page; a tabbed pane sizes every page, shown or not, so this
            // measures the page as the packed window lays it out
            if (panel.getParent() instanceof javax.swing.JTabbedPane)
                ((javax.swing.JTabbedPane) panel.getParent()).setSelectedComponent(panel);

            ui.validate();

            cutIn(panel, panel, language, called, leaves, out);

            for (int a = 0; a < leaves.size(); a++)
            {
                for (int b = a + 1; b < leaves.size(); b++)
                {
                    java.awt.Rectangle one = javax.swing.SwingUtilities.convertRectangle(leaves.get(a).getParent(),
                        leaves.get(a).getBounds(), panel);
                    java.awt.Rectangle two = javax.swing.SwingUtilities.convertRectangle(leaves.get(b).getParent(),
                        leaves.get(b).getBounds(), panel);
                    java.awt.Rectangle both = one.intersection(two);

                    if (both.width > LanguageFit.SLACK && both.height > LanguageFit.SLACK)
                    {
                        out.add(language + " " + called + ": " + named(leaves.get(a)) + " is pushed under "
                            + named(leaves.get(b)));
                    }
                }
            }

            assertTrue(leaves.size() >= least, "the " + called + " held only " + leaves.size() + " buttons and "
                + "labels, so it was not laid out and nothing was measured");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the " + called + " field is gone: " + e);
        }

        return out;
    }

    /**
     * Stop All in a font a quarter larger than Segoe UI 14, as a machine without Segoe UI draws it wider (FR-279).
     *
     * MUTATION: give `EStopLabel` its fixed 82 px again, and German fails.
     */
    private static List<String> stopAllInAWiderFont(TrainControlUI ui, String language)
    {
        JLabel label;

        try
        {
            label = (JLabel) support.Reflect.get(TrainControlUI.class, ui, "EStopLabel");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the Stop All label's field is gone: " + e);
        }

        java.awt.Font was = label.getFont();

        label.setFont(wider(was));
        ui.validate();

        List<String> out = new ArrayList<>();

        if (LanguageFit.clips(label))
        {
            out.add(language + " \"" + label.getText() + "\" in a wider font needs "
                + LanguageFit.requiredWidth(label, label.getText()) + " px, has " + label.getWidth());
        }

        label.setFont(was);
        ui.validate();

        return out;
    }

    /** A font a quarter larger than `font`, in Dialog, as a machine without Segoe UI draws it wider. */
    private static java.awt.Font wider(java.awt.Font font)
    {
        return new java.awt.Font(java.awt.Font.DIALOG, font.getStyle(), Math.round(font.getSize() * 1.25f));
    }

    /**
     * The Routes tab's sort choice shares the buttons' row in the fonts the row names: it moves to a row of its own
     * only once the row is cut (FR-279).  Where those fonts fall back (Linux without Segoe UI) German is cut and wraps,
     * which `routesRowInAWiderFont` covers.
     *
     * MUTATION: drop `wrapTheRoutesRowIfCut`'s minimum-width condition, or its `getWidth() <= 0` guard (the hidden
     * page's first layout then wraps), and English fails.
     */
    private static List<String> routesRowWraps(TrainControlUI ui, String language)
    {
        java.awt.Component sortBy, add;

        try
        {
            sortBy = (java.awt.Component) support.Reflect.get(TrainControlUI.class, ui, "jLabel1");
            add = (java.awt.Component) support.Reflect.get(TrainControlUI.class, ui, "AddRouteButton");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("a field of the Routes tab's row is gone: " + e);
        }

        for (java.awt.Component c : new java.awt.Component[] {sortBy, add})
        {
            if (!c.getFont().getFamily(java.util.Locale.ROOT).equals(c.getFont().getName())) return new ArrayList<>();
        }

        boolean oneRow = sortBy.getY() < add.getY() + add.getHeight() && add.getY() < sortBy.getY() + sortBy.getHeight();

        return oneRow ? new ArrayList<>() : java.util.Collections.singletonList(language + " Routes tab: \""
            + ((JLabel) sortBy).getText() + "\" wraps to its own row, at y " + sortBy.getY() + " over the buttons' "
            + add.getY());
    }

    /**
     * The Routes tab's bottom row in fonts a quarter larger than Segoe UI, as a machine without Segoe UI draws it wider
     * (FR-279: German on Linux ran 47 px past the page).
     *
     * MUTATION: have `wrapTheRoutesRowIfCut` return at once, and German fails.
     */
    private static List<String> routesRowInAWiderFont(TrainControlUI ui, String language)
    {
        Map<java.awt.Component, java.awt.Font> was = new LinkedHashMap<>();

        try
        {
            for (String name : new String[] {"AddRouteButton", "BulkEnable", "BulkDisable", "jLabel1", "sortByName", "sortByID"})
            {
                java.awt.Component c = (java.awt.Component) support.Reflect.get(TrainControlUI.class, ui, name);

                was.put(c, c.getFont());
                c.setFont(wider(c.getFont()));
            }
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("a field of the Routes tab's row is gone: " + e);
        }

        List<String> out = panelCut(ui, "RoutePanel", "Routes tab in a wider font", language, 7);

        was.forEach(java.awt.Component::setFont);
        ui.validate();

        return out;
    }

    /**
     * The Auto tab's three pages as the packed window lays them out, which the window walk skips as hidden (FR-279:
     * Spanish cut the start button and a Train Behavior label), and the start button reading Simulate Autonomous
     * Operation.
     *
     * MUTATION: give `ui.main.defaultLocSpeed` and `autolayout.ui.toggleRoutes` their old Spanish texts, and Spanish fails.
     *
     * The measure's alignment rule holds the Autonomy Settings sliders in line (OB-547).  MUTATION: drop
     * `AutonomySettingsTab.alignSliders` from the constructor, and `maximumLatency`'s track is out of line in every language.
     */
    private static List<String> autoTabCut(TrainControlUI ui, String language)
    {
        List<String> out = new ArrayList<>();

        out.addAll(panelCut(ui, "locCommandTab", "Locomotive Commands page", language, 3));
        out.addAll(panelCut(ui, "timetablePanel", "Timetable page", language, 2));
        out.addAll(panelCut(ui, "autoSettingsPanel", "Autonomy Settings page", language, 15));
        out.addAll(sliderNumbers(ui, language));
        out.addAll(settingsInAWiderFont(ui, language));
        out.addAll(routingLogicOffTheCheckBoxLines(ui, language));

        javax.swing.JButton start;

        try
        {
            start = (javax.swing.JButton) support.Reflect.get(TrainControlUI.class, ui, "startAutonomy");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the start button's field is gone: " + e);
        }

        String was = start.getText();

        start.setText(I18n.t("ui.main.simulateAutonomy"));
        out.addAll(panelCut(ui, "locCommandTab", "Locomotive Commands page in simulation", language, 3));
        start.setText(was);
        ui.validate();

        return out;
    }

    /**
     * The Autonomy Settings captions in a font a quarter larger than Segoe UI, as a machine without Segoe UI draws them
     * wider (linuxvis: English turnOnFunctionsOnDeparture ran 17 px past its column on Linux): no caption runs past its
     * column's sliders, and the sliders stay in line.
     *
     * MUTATION: give `alignSliders`'s sliders their default maximum again, and every language fails.
     */
    private static List<String> settingsInAWiderFont(TrainControlUI ui, String language)
    {
        java.awt.Container box;

        try
        {
            box = (java.awt.Container) support.Reflect.get(TrainControlUI.class, ui, "jPanel3");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the Autonomy Settings box's field is gone: " + e);
        }

        Map<java.awt.Component, java.awt.Font> was = new LinkedHashMap<>();

        for (java.awt.Component c : box.getComponents())
        {
            if (!(c instanceof JLabel || c instanceof javax.swing.AbstractButton)) continue;

            was.put(c, c.getFont());
            c.setFont(wider(c.getFont()));
        }

        assertTrue(was.size() >= 10, "the Autonomy Settings box held only " + was.size() + " captions");
        ui.validate();

        List<String> out = new ArrayList<>();

        for (String line : LanguageFit.outOfLine(box)) out.add(language + " Autonomy Settings page in a wider font: " + line);

        was.forEach(java.awt.Component::setFont);
        ui.validate();

        return out;
    }

    /**
     * The Routing Logic caption never reads as part of a check box's line (D271): on a box's baseline, it
     * starts at least 20 px after the box's text, the narrowest gap between the page's columns.
     *
     * MUTATION: put `jLabel2` back on `turnOnFunctionsOnDeparture`'s baseline group, and English fails (6 px).
     */
    private static List<String> routingLogicOffTheCheckBoxLines(TrainControlUI ui, String language)
    {
        List<String> out = new ArrayList<>();
        JLabel caption;

        try
        {
            caption = (JLabel) support.Reflect.get(TrainControlUI.class, ui, "jLabel2");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the Routing Logic caption's field is gone: " + e);
        }

        int line = caption.getY() + caption.getBaseline(caption.getWidth(), caption.getHeight());
        int boxes = 0;

        for (java.awt.Component c : caption.getParent().getComponents())
        {
            if (!(c instanceof javax.swing.JCheckBox) || !c.isVisible()) continue;

            boxes++;

            int gap = caption.getX() - c.getX() - Math.min(c.getWidth(), c.getPreferredSize().width);

            if (Math.abs(c.getY() + c.getBaseline(c.getWidth(), c.getHeight()) - line) <= LanguageFit.SLACK && gap < 20)
                out.add(language + " Autonomy Settings page: Routing Logic reads as part of \"" + LanguageFit.textOf(c)
                    + "\", on its baseline " + gap + " px after it");
        }

        assertTrue(boxes >= 4, "the Routing Logic caption's box held only " + boxes + " check boxes");

        return out;
    }

    /**
     * Every Autonomy Settings slider is shown and no two of its numbers touch (OB-547); their columns are
     * `LanguageFit.alignment`'s.
     *
     * MUTATION: label the pre-arrival slider every 10 again, and every language fails on its 90 and 100.
     */
    private static List<String> sliderNumbers(TrainControlUI ui, String language)
    {
        List<String> out = new ArrayList<>();
        Map<javax.swing.JSlider, String> sliders = new LinkedHashMap<>();

        try
        {
            for (java.lang.reflect.Field f : TrainControlUI.class.getDeclaredFields())
            {
                f.setAccessible(true);

                if (f.get(ui) instanceof javax.swing.JSlider && javax.swing.SwingUtilities.isDescendingFrom(
                    (java.awt.Component) f.get(ui), (java.awt.Component) support.Reflect.get(TrainControlUI.class, ui,
                    "autoSettingsPanel"))) sliders.put((javax.swing.JSlider) f.get(ui), f.getName());
            }
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the Autonomy Settings page's fields are gone: " + e);
        }

        assertTrue(sliders.size() >= 7, "the Autonomy Settings page showed only " + sliders.size() + " sliders");

        for (Map.Entry<javax.swing.JSlider, String> e : sliders.entrySet())
        {
            javax.swing.JSlider s = e.getKey();

            // Named, as the alignment rule passes a hidden one by
            if (!s.isVisible() || s.getWidth() == 0)
            {
                out.add(language + " Autonomy Settings page: slider " + e.getValue() + " is not shown");
                continue;
            }

            // Its geometry as painted: the slider works it out on a resize event, which has not run yet
            try
            {
                support.Reflect.method(javax.swing.plaf.basic.BasicSliderUI.class, "calculateGeometry").invoke(s.getUI());

                // Its numbers, in value order, each centered on its tick: neighbors' texts must not touch
                java.lang.reflect.Method at = support.Reflect.method(javax.swing.plaf.basic.BasicSliderUI.class,
                    "xPositionForValue", int.class);
                java.util.TreeMap<Integer, JLabel> numbers = new java.util.TreeMap<>();

                for (Object k : java.util.Collections.list(s.getLabelTable().keys()))
                    numbers.put((Integer) k, (JLabel) s.getLabelTable().get(k));

                Map.Entry<Integer, JLabel> was = null;

                for (Map.Entry<Integer, JLabel> n : numbers.entrySet())
                {
                    if (was != null && (int) at.invoke(s.getUI(), n.getKey()) - (int) at.invoke(s.getUI(), was.getKey())
                        < (textWidth(was.getValue()) + textWidth(n.getValue())) / 2 + 4)
                    {
                        out.add(language + " Autonomy Settings page: slider " + e.getValue() + "'s numbers "
                            + was.getValue().getText() + " and " + n.getValue().getText() + " run together");
                    }

                    was = n;
                }
            }
            catch (ReflectiveOperationException ex)
            {
                throw new AssertionError("a slider's numbers are out of reach: " + ex);
            }
        }

        return out;
    }

    private static int textWidth(JLabel label)
    {
        return label.getFontMetrics(label.getFont()).stringWidth(label.getText());
    }

    private static void cutIn(java.awt.Container panel, java.awt.Container in, String language,
        String called, List<java.awt.Component> leaves, List<String> out)
    {
        for (java.awt.Component c : in.getComponents())
        {
            if (!c.isVisible() || !(c instanceof javax.swing.JComponent)) continue;

            javax.swing.JComponent each = (javax.swing.JComponent) c;

            if (each.getVisibleRect().width < each.getWidth() - LanguageFit.SLACK)
            {
                out.add(language + " " + called + ": " + named(each) + " is cut, " + each.getVisibleRect().width
                    + " of " + each.getWidth() + " px show");
            }

            boolean leaf = each instanceof javax.swing.AbstractButton
                || each instanceof JLabel && !((JLabel) each).getText().trim().isEmpty();

            if (leaf) leaves.add(each);

            cutIn(panel, each, language, called, leaves, out);
        }
    }

    private static void counts(StringBuilder report, String title, Map<String, Integer> counts)
    {
        report.append(System.lineSeparator()).append(title).append(System.lineSeparator());

        for (Map.Entry<String, Integer> e : counts.entrySet())
        {
            report.append("   ").append(e.getKey()).append("  ").append(e.getValue()).append(System.lineSeparator());
        }
    }

    private static String named(java.awt.Component c)
    {
        String text = c instanceof javax.swing.AbstractButton ? ((javax.swing.AbstractButton) c).getText()
            : c instanceof JLabel ? ((JLabel) c).getText() : "";

        return c.getClass().getSimpleName() + " \"" + text + "\"";
    }

    /**
     * Builds the window in one language, writes its picture, and returns everything that does not fit; `inspected`
     * counts the components looked at so the caller can insist there were some.
     */
    private List<String> measure(String language, int[] inspected,
        Map<String, Map<String, String>> localised) throws Exception
    {
        LanguageFit.speak(language);

        final TrainControlUI[] ui = new TrainControlUI[1];

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                ui[0] = new TrainControlUI();

                // The sidebar as the app shows it (OB-528): the form's titles are a narrower strip
                Reflect.call(TrainControlUI.class, ui[0], "showTabIcons");

                // PACKED, which makes the window displayable; without it nothing is laid out and eight identical blank
                // pictures come out.
                ui[0].pack();

                packedWidth.put(language, ui[0].getWidth());

                // Then the window as the app leaves it: `display()` sets the minimum to the packed size, which is the
                // narrowest an operator can make it.  The form's declared 1110 is narrower than the locomotive panel needs
                // and is never what a user gets.
                ui[0].setMinimumSize(ui[0].getSize());
                ui[0].setSize(ui[0].getMinimumSize());
                ui[0].validate();
            });

            final List<String> found = new ArrayList<>();

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                // No container-level checks: the per-component rule catches a component whose width is FIXED, since a
                // free layout grants the wider preferred size and the overflow lands elsewhere.
                found.addAll(LanguageFit.measure(LEDGER, "window", language, ui[0], inspected));

                found.addAll(panelCut(ui[0], "LocFunctionsPanel", "locomotive panel", language, 20));

                found.addAll(panelCut(ui[0], "LocControlPanel", "keyboard tab", language, 20));

                found.addAll(stopAllInAWiderFont(ui[0], language));

                found.addAll(routesRowWraps(ui[0], language));

                found.addAll(routesRowInAWiderFont(ui[0], language));

                found.addAll(autoTabCut(ui[0], language));

                localised.put(language, LanguageFit.textByPath(ui[0]));
            });

            return found;
        }
        finally
        {
            if (ui[0] != null)
            {
                final TrainControlUI closing = ui[0];

                javax.swing.SwingUtilities.invokeAndWait(() -> closing.dispose());
            }
        }
    }
}
