package org.traincontrol.gui.app;

import java.awt.event.MouseEvent;
import java.util.logging.Level;
import java.util.regex.Pattern;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.util.I18n;
import support.Components;

/**
 * `LogPanel` on its own (FR-190, FR-257, FR-285): the level a key names, the boxes that hide a type, the search,
 * newest on top, the plain text, the triangles beside the first line of warnings and errors, and the cap.  `regression.testTheLogIsStampedAndExports` is its integration test,
 * through the real window.
 */
public class testLogPanel
{
    private static final String STAMP = "\\d\\d:\\d\\d:\\d\\d ";

    /** What the panel shows once everything logged so far has reached it. */
    private static LogPanel settled(LogPanel panel) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });

        return panel;
    }

    private static Level[] levels(LogPanel panel, int lines) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            Level[] found = new Level[lines];

            for (int i = 0; i < lines; i++) found[i] = panel.levelAt(i);

            return found;
        });
    }

    /**
     * A key whose last part starts with "error" logs an error, whatever its namespace.
     *
     * MUTATION: in `I18n.levelOf`, drop `name.startsWith("error") ||`, and this fails.
     */
    @Test
    public void testAnErrorKeyLogsAnError()
    {
        assertEquals(org.traincontrol.util.I18n.levelOf("ui.errorSavingUiState"), Level.SEVERE);
        assertEquals(org.traincontrol.util.I18n.levelOf("layout.ui.errorLinkedPageGone"), Level.SEVERE);
    }

    /**
     * A key whose last part starts with "fatalError" logs an error.
     *
     * MUTATION: in `I18n.levelOf`, drop `|| name.startsWith("fatalError")`, and this fails.
     */
    @Test
    public void testAFatalErrorKeyLogsAnError()
    {
        assertEquals(org.traincontrol.util.I18n.levelOf("ui.fatalErrorInitializing"), Level.SEVERE);
    }

    /**
     * A key whose last part starts with "warn" ("warnX" or "warningX") logs a warning.
     *
     * MUTATION: in `I18n.levelOf`, answer `Level.INFO` in place of `Level.WARNING`, and this fails.
     */
    @Test
    public void testAWarnKeyLogsAWarning()
    {
        assertEquals(org.traincontrol.util.I18n.levelOf("autolayout.warnAtomicRoutesKeptOn"), Level.WARNING);
        assertEquals(org.traincontrol.util.I18n.levelOf("route.warningRouteNotExistCalledFrom"), Level.WARNING);
    }

    /**
     * Any other key logs a notice: one that only names an error further in, one in the "error." namespace whose last
     * part does not, and an info key.
     *
     * MUTATION: in `I18n.levelOf`, test `key` in place of `name` (the whole key), and "error.prefLoadAdminHint"
     * logs an error.
     */
    @Test
    public void testAnyOtherKeyLogsANotice()
    {
        assertEquals(org.traincontrol.util.I18n.levelOf("route.ui.autolayoutErrorS88RequiredForAutoFire"), Level.INFO);
        assertEquals(org.traincontrol.util.I18n.levelOf("error.prefLoadAdminHint"), Level.INFO);
        assertEquals(org.traincontrol.util.I18n.levelOf("ui.infoLogSaved"), Level.INFO);
    }

    /**
     * The newest entry is on top, stamped; an entry of several lines has the stamp on its first.
     *
     * MUTATION: in `LogPanel.log`, insert at the document's end in place of 0, and this fails.
     */
    @Test
    public void testTheNewestEntryIsOnTop() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("first", Level.INFO);
        panel.log("second\nmore", Level.INFO);

        String text = Components.onTheEventThread(settled(panel)::text);

        assertTrue(Pattern.matches(STAMP + "second\nmore\n" + STAMP + "first\n", text), text);
    }

    /**
     * A warning's and an error's text is the same plain text a notice of the same words shows: no mark is written into
     * it, so selection, copy and Export Log read what they read before.
     *
     * MUTATION: in `LogPanel.log`, put "! " before the message of a level above INFO, and this fails.
     */
    @Test
    public void testTheTextIsPlainAtEveryLevel() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("same words", Level.INFO);
        panel.log("same words", Level.WARNING);
        panel.log("same words", Level.SEVERE);

        String text = Components.onTheEventThread(settled(panel)::text);

        assertTrue(Pattern.matches("(" + STAMP + "same words\n){3}", text), text);
    }

    /**
     * An error shows the red triangle and a warning the yellow one beside the entry's first line; a notice and the
     * later lines of an entry show none, with the tooltip saying which.
     *
     * MUTATION: in `LogPanel.levelAt`, answer the entry's level for every line of it, and the second line of the
     * warning is marked too.
     */
    @Test
    public void testWarningsAndErrorsAreMarkedOnTheirFirstLine() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("an error", Level.SEVERE);
        panel.log("a warning\nits detail", Level.WARNING);
        panel.log("a notice", Level.INFO);
        settled(panel);

        assertEquals(levels(panel, 4), new Level[] {Level.INFO, Level.WARNING, Level.INFO, Level.SEVERE});

        String[] tips = Components.onTheEventThread(() ->
        {
            JComponent gutter = panel.gutter;
            JTextArea area = panel.area;
            String[] said = new String[4];

            // Laid out as a shown text area would be: a text area with no size places no line
            area.setSize(area.getPreferredSize());

            for (int line = 0; line < 4; line++)
            {
                int y = area.modelToView(area.getLineStartOffset(line)).y + 1;

                said[line] = gutter.getToolTipText(new MouseEvent(gutter, MouseEvent.MOUSE_MOVED, 0, 0, 2, y, 0, false));
            }

            return said;
        });

        assertEquals(tips, new String[] {null, I18n.t("ui.log.markWarning"), null, I18n.t("ui.log.markError")});
        assertNotSame(panel.iconFor(Level.SEVERE), panel.iconFor(Level.WARNING), "the error and warning marks are one");
        assertNull(panel.iconFor(Level.INFO), "a notice is marked");
    }

    /** The notices of 100 characters that fill the cap. */
    private static final int FULL = LogPanel.MAX_CHARS / 100;

    /** Logs `count` notices of 100 characters each, stamp and line break included. */
    private static void hundreds(LogPanel panel, int count)
    {
        for (int i = 0; i < count; i++) panel.log(String.format("%090d", i), Level.INFO);
    }

    /**
     * The text is cut at the cap, keeping the newest; a warning whose first line still shows keeps its mark, and one
     * cut off entirely is forgotten.
     *
     * MUTATION: in `LogPanel.trim`, leave out the `while` that forgets cut entries, and the older warning is still
     * remembered.
     */
    @Test
    public void testTheCapKeepsTheNewestAndForgetsWhatWasCut() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("older warning", Level.WARNING);
        panel.log(new String(new char[200]).replace('\0', 'w'), Level.WARNING);
        hundreds(panel, FULL - 1);

        String text = Components.onTheEventThread(settled(panel)::text);

        assertEquals(text.length(), LogPanel.MAX_CHARS, "the text is not cut at the cap");
        assertTrue(Pattern.compile("^" + STAMP + String.format("%090d", FULL - 2) + "\n").matcher(text).find(),
            "the newest entry is not on top");
        assertEquals(levels(panel, FULL + 1)[FULL - 1], Level.WARNING,
            "the warning whose first line shows lost its mark");
        assertEquals(levels(panel, FULL + 1)[FULL], Level.INFO, "the warning cut off entirely is still remembered");
    }

    /**
     * The log keeps half a million characters, about five thousand lines (OB-546): 150,000 stay whole, oldest last.
     *
     * MUTATION: put `LogPanel.MAX_CHARS` back to 100000, and the oldest lines are cut.
     */
    @Test
    public void testTheLogKeepsFiveTimesAsMuchAsBefore() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        hundreds(panel, 1500);

        String text = Components.onTheEventThread(settled(panel)::text);

        assertEquals(text.length(), 150000, "the log cut lines short of half a million characters");
        assertTrue(text.endsWith(String.format("%090d", 0) + "\n"), "the oldest line is gone");
    }

    /**
     * A cut just after a line break leaves an empty last line, which holds no entry: the warning cut there leaves no
     * triangle beside the empty line.
     *
     * MUTATION: in `LogPanel.trim`, leave out the `kept--` for an empty last line, and the warning is kept.
     */
    @Test
    public void testACutAtALineBreakLeavesNoMarkOnTheEmptyLine() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("cut warning", Level.WARNING);
        hundreds(panel, FULL);

        String text = Components.onTheEventThread(settled(panel)::text);

        assertTrue(text.endsWith(String.format("%090d", 0) + "\n"), "the cut is not at a line break");
        assertEquals(levels(panel, FULL + 1)[FULL], Level.INFO, "the empty line left by the cut is marked");
    }

    private static void tick(JCheckBox box, boolean on) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            if (box.isSelected() != on) box.doClick();

            return null;
        });
    }

    private static String shown(LogPanel panel) throws Exception
    {
        return Components.onTheEventThread(settled(panel)::text).replaceAll(STAMP, "").replace('\n', '|');
    }

    /**
     * Each box hides its type and shows it again, the rest in their order, nothing lost while hidden; all three are
     * ticked at the start (FR-257).
     *
     * MUTATION: in `LogPanel.shows`, test `infoBox` for a warning, and Warnings hides the wrong lines.
     */
    @Test
    public void testEachBoxHidesItsTypeAndTickingShowsItInOrder() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("n1", Level.INFO);
        panel.log("w1", Level.WARNING);
        panel.log("e1", Level.SEVERE);
        panel.log("n2", Level.CONFIG);
        assertEquals(shown(panel), "n2|e1|w1|n1|", "not all shown at the start");

        tick(panel.warningBox, false);
        assertEquals(shown(panel), "n2|e1|n1|");
        tick(panel.warningBox, true);
        tick(panel.errorBox, false);
        assertEquals(shown(panel), "n2|w1|n1|");
        tick(panel.errorBox, true);
        tick(panel.infoBox, false);
        assertEquals(shown(panel), "e1|w1|");
        tick(panel.warningBox, false);
        tick(panel.errorBox, false);
        assertEquals(shown(panel), "", "everything hidden still shows something");
        tick(panel.infoBox, true);
        tick(panel.warningBox, true);
        tick(panel.errorBox, true);
        assertEquals(shown(panel), "n2|e1|w1|n1|", "the hidden lines did not come back as they were");
    }

    /**
     * A line logged while its type is hidden stays hidden, and shows in its place when the box is ticked; one of a
     * shown type still shows at once.
     *
     * MUTATION: in `LogPanel.log`, keep an entry only when `shows(level)`, and the hidden line never comes back.
     */
    @Test
    public void testALineArrivingWhileHiddenAppearsOnTick() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("w1", Level.WARNING);
        tick(panel.warningBox, false);
        panel.log("w2", Level.WARNING);
        panel.log("n1", Level.INFO);
        assertEquals(shown(panel), "n1|", "a hidden line showed, or a shown one did not");
        tick(panel.warningBox, true);
        assertEquals(shown(panel), "n1|w2|w1|");
    }

    /**
     * The triangles follow the lines shown: with notices hidden the first line is the warning's.
     *
     * MUTATION: in `LogPanel.levelAt`, drop `if (!entry.shown) continue;`, and the marks sit on hidden lines.
     */
    @Test
    public void testTheMarksFollowTheLinesShown() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("a warning", Level.WARNING);
        panel.log("a notice\nmore", Level.INFO);
        panel.log("an error", Level.SEVERE);
        tick(panel.infoBox, false);
        settled(panel);

        assertEquals(levels(panel, 2), new Level[] {Level.SEVERE, Level.WARNING});
    }

    /**
     * The cap counts the hidden lines too: with notices hidden, a capful of them cut the older warning, and ticking
     * Info shows exactly the capped text.
     *
     * MUTATION: in `LogPanel.trim`, count only the shown lines, and the older warning is still there.
     */
    @Test
    public void testTheCapHoldsWithAFilterOn() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("older warning", Level.WARNING);
        tick(panel.infoBox, false);
        hundreds(panel, FULL);
        assertEquals(shown(panel), "", "the warning outlived the cap");

        tick(panel.infoBox, true);
        assertEquals(Components.onTheEventThread(settled(panel)::text).length(), LogPanel.MAX_CHARS);
    }

    /**
     * A cut that falls in a line hidden by its box or by the search leaves the shown text alone, and one that falls in
     * a shown line cuts the shown text at its end.
     *
     * MUTATION: in `LogPanel.trim`, remove from the document whether or not the oldest line is shown (box), or test
     * `shows(last.level)` in place of `last.shown` (search), and a shown line loses its end for a hidden one's cut.
     */
    @Test
    public void testACutInAHiddenLineLeavesTheShownTextWhole() throws Exception
    {
        for (boolean bySearch : new boolean[] {false, true})
        {
            LogPanel panel = Components.onTheEventThread(LogPanel::new);

            panel.log(new String(new char[200]).replace('\0', 'w'), Level.WARNING);
            if (bySearch) search(panel, "0000");
            else tick(panel.warningBox, false);
            hundreds(panel, FULL - 1);

            // 210 and the cap less 100 are 110 over the cap, all taken from the hidden warning
            assertEquals(Components.onTheEventThread(settled(panel)::text).length(), LogPanel.MAX_CHARS - 100,
                "the shown text was cut" + (bySearch ? " for a line the search hides" : ""));

            if (bySearch) search(panel, "");
            else tick(panel.warningBox, true);
            assertEquals(Components.onTheEventThread(settled(panel)::text).length(), LogPanel.MAX_CHARS);
        }
    }

    /**
     * The boxes sit flush with the log's left edge and take no keyboard from the window's keys, and a triangle sits
     * right beside its own box, clearly nearer to it than to the next box (OB-549).
     *
     * MUTATION: in `LogPanel.box`, drop `box.setFocusable(false)`; give the row's FlowLayout its old gap of 8 (flush
     * and spacing); drop the strut of 3 (beside).
     */
    @Test
    public void testTheBoxesSitFlushAndEachTriangleBesideItsOwn() throws Exception
    {
        int[] measured = Components.onTheEventThread(() ->
        {
            LogPanel panel = new LogPanel();
            panel.setSize(800, 400);
            laidOut(panel);
            java.awt.Container row = panel.warningBox.getParent();

            java.awt.Component log = SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, panel.area);
            java.awt.Component triangle = null;
            for (java.awt.Component part : row.getComponents())
            {
                if (triangle == null && part instanceof javax.swing.JLabel && part.getX() > panel.warningBox.getX())
                {
                    triangle = part;
                }
            }
            JCheckBox box = panel.warningBox;
            JCheckBox next = panel.errorBox;
            int focusable = 0;
            for (JCheckBox each : new JCheckBox[] {panel.infoBox, box, next}) if (each.isFocusable()) focusable++;
            return new int[] {row.getX() + panel.infoBox.getX() + panel.infoBox.getInsets().left - log.getX(),
                triangle.getX() - (box.getX() + box.getWidth() - box.getInsets().right),
                next.getX() + next.getInsets().left - triangle.getX() - triangle.getWidth(), focusable};
        });

        assertEquals(measured[3], 0, "boxes that take the keyboard from the locomotive keys");
        assertEquals(measured[0], 0, "the first box is not flush with the log's left edge");
        assertTrue(measured[1] > 0 && measured[2] >= 2 * measured[1], "the warning triangle sits " + measured[1]
            + " pixels from its own box and " + measured[2] + " from the next: it does not read as its box's");
    }

    /**
     * The search sits at the row's right end, flush with the log's right edge, after a `Search` label in the blue
     * heading style, with no (i) mark.
     *
     * MUTATION: add the search beside the boxes again (right end); label it with `UiStyle.label` (style); add the
     * `InfoMark` back after it (no mark).
     */
    @Test
    public void testTheSearchSitsAtTheRightEnd() throws Exception
    {
        Object[] measured = Components.onTheEventThread(() ->
        {
            LogPanel panel = new LogPanel();
            panel.setSize(800, 400);
            laidOut(panel);
            java.awt.Component log = SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, panel.area);
            java.awt.Rectangle field = SwingUtilities.convertRectangle(panel.search.getParent(),
                panel.search.getBounds(), panel);
            javax.swing.JLabel label = Components.find(panel, javax.swing.JLabel.class,
                l -> I18n.t("ui.log.search").equals(l.getText()));
            return new Object[] {log.getX() + log.getWidth() - field.x - field.width, label.getFont(), label.getForeground(),
                Components.find(panel, javax.swing.JLabel.class,
                    l -> l.getIcon() != null && l.getIcon() == org.traincontrol.gui.widgets.InfoMark.icon())};
        });

        assertEquals(measured[0], 0, "pixels between the search's right edge and the log's");
        assertEquals(measured[1], org.traincontrol.gui.util.UiStyle.LABEL_FONT, "the search label's font");
        assertEquals(measured[2], org.traincontrol.gui.util.UiStyle.BLUE, "the search label's color");
        assertNull(measured[3], "an (i) mark on the search");
    }

    /**
     * At 100%, 125% and 150% typed text with descenders fits inside the search's border, and each type's box is
     * centered on the search (MT-1144), also once the boxes take a larger font than the search's.
     *
     * MUTATION: give the search a type box's height again (fits); put the boxes back in a FlowLayout panel of their own
     * (centered).
     */
    @Test
    public void testTheSearchKeepsTypedTextWholeAndTheBoxesCenteredAtEveryScale() throws Exception
    {
        for (String scale : new String[] {"1", "1.25", "1.5"})
        {
            double[] measured = searchAt(scale);

            assertTrue(measured[0] >= measured[1], "at " + scale + ", typed text needs " + measured[1]
                + " px and the search holds " + measured[0] + ": its descenders are cut");
            assertTrue(measured[2] <= 1, "at " + scale + ", a type's box sits " + measured[2] + " px off the search's"
                + " center");
            assertTrue(measured[3] <= 1, "at " + scale + ", with larger boxes, a type's box sits " + measured[3]
                + " px off the search's center");
        }
    }

    /**
     * In a row narrower than it wants (500 px in English at 100%, 600 in French at 150%) the search shrinks but stays
     * showing, inside the row, clear of the boxes, as tall as at full width (MT-1144).
     *
     * MUTATION: put the label, the gap and the search back in a FlowLayout panel of their own (showing).
     */
    @Test
    public void testTheSearchStaysShowingInANarrowRow() throws Exception
    {
        for (Object[] at : new Object[][] {{"en", "1", 500}, {"fr", "1.5", 600}})
        {
            java.util.Locale was = I18n.getLocale();
            try
            {
                I18n.setLocale(new java.util.Locale((String) at[0]));
                assertNull(atScale((String) at[1], () -> narrow((Integer) at[2])), at[0] + " at " + at[1]);
            }
            finally
            {
                I18n.setLocale(was);
            }
        }
    }

    /** What is wrong with the search in a row `width` px wide, or narrower when the row wants less (Java 21), or null. */
    private static String narrow(int width)
    {
        LogPanel panel = new LogPanel();
        int tall = panel.search.getPreferredSize().height;
        java.awt.Container row = panel.infoBox.getParent();
        panel.setSize(Math.min(width, row.getPreferredSize().width - 1), 400);
        laidOut(panel);
        if (row.getWidth() >= row.getPreferredSize().width) return "precondition: the row has its preferred width";
        java.awt.Rectangle field = SwingUtilities.convertRectangle(panel.search.getParent(), panel.search.getBounds(),
            row);
        if (field.width < 1 || field.height != tall || !new java.awt.Rectangle(row.getSize()).contains(field))
        {
            return "the search at " + field + " is not whole, " + tall + " px tall, inside the row " + row.getSize();
        }
        for (java.awt.Component part : row.getComponents())
        {
            if (!SwingUtilities.isDescendingFrom(panel.search, part) && part.getBounds().intersects(field))
            {
                return "the search at " + field + " overlaps " + part;
            }
        }
        return null;
    }

    /** The most a type's box's vertical center is off the search's, in pixels. */
    private static double offCenter(LogPanel panel)
    {
        double search = SwingUtilities.convertRectangle(panel.search.getParent(), panel.search.getBounds(), panel)
            .getCenterY();
        double most = 0;
        for (JCheckBox box : new JCheckBox[] {panel.infoBox, panel.warningBox, panel.errorBox})
        {
            most = Math.max(most, Math.abs(SwingUtilities.convertRectangle(box.getParent(), box.getBounds(), panel)
                .getCenterY() - search));
        }
        return most;
    }

    /** The text's room and need in the search, and how far off center the boxes sit, again larger. */
    private static double[] searchAt(String scale) throws Exception
    {
        return atScale(scale, () ->
        {
            LogPanel panel = new LogPanel();
            panel.setSize(800, 400);
            panel.search.setText("Gyp jq Wg");
            laidOut(panel);
            java.awt.Insets insets = panel.search.getInsets();
            int room = panel.search.getHeight() - insets.top - insets.bottom;
            int need = panel.search.getFontMetrics(panel.search.getFont()).getHeight();
            double centered = offCenter(panel);
            java.awt.Font larger = new java.awt.Font("Dialog", java.awt.Font.PLAIN, 20);
            for (JCheckBox box : new JCheckBox[] {panel.infoBox, panel.warningBox, panel.errorBox})
            {
                box.setFont(larger);
            }
            laidOut(panel);
            return new double[] {room, need, centered, offCenter(panel)};
        });
    }

    /** What `measure` finds on the event thread under FlatLaf at `scale`; look and scale put back. */
    private static <T> T atScale(String scale, java.util.concurrent.Callable<T> measure) throws Exception
    {
        String was = System.getProperty("flatlaf.uiScale");
        javax.swing.LookAndFeel look = javax.swing.UIManager.getLookAndFeel();

        try
        {
            return Components.onTheEventThread(() ->
            {
                System.setProperty("flatlaf.uiScale", scale);
                com.formdev.flatlaf.FlatLightLaf.setup();
                assertEquals(com.formdev.flatlaf.util.UIScale.getUserScaleFactor(), Float.parseFloat(scale), 0.001f,
                    "precondition: the scale");
                return measure.call();
            });
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                if (was == null) System.clearProperty("flatlaf.uiScale");
                else System.setProperty("flatlaf.uiScale", was);
                javax.swing.UIManager.setLookAndFeel(look);
                return null;
            });
        }
    }

    private static void laidOut(java.awt.Container part)
    {
        part.doLayout();
        for (java.awt.Component child : part.getComponents())
        {
            if (child instanceof java.awt.Container) laidOut((java.awt.Container) child);
        }
    }

    private static void search(LogPanel panel, String text) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            panel.search.setText(text);

            return null;
        });
    }

    /**
     * The search shows only the messages holding its text, case ignored, together with the boxes, a message of two
     * lines whole when its second holds it; the stamp is not searched; cleared, it shows everything again (FR-285).
     *
     * MUTATION: in `LogPanel.shows(Entry)`, drop `toLowerCase` from the entry's text (case); drop
     * `shows(entry.level) &&` (with the boxes); search the first line only (two lines); search from 0, not `STAMPED`
     * (the stamp); drop the search document's listener (filters at all); in `LogPanel.refilter`, leave `entry.shown`
     * as it was (the marks).
     */
    @Test
    public void testTheSearchShowsOnlyTheLinesWithItsText() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("gamma w\nan alpha too", Level.WARNING);
        panel.log("Alpha n", Level.INFO);
        panel.log("beta w", Level.WARNING);
        panel.log("ALPHA w", Level.WARNING);
        panel.log("alpha e", Level.SEVERE);
        search(panel, "aLpHa");
        assertEquals(shown(panel), "alpha e|ALPHA w|Alpha n|gamma w|an alpha too|",
            "the search does not show just its messages, whole and case ignored");
        assertEquals(levels(panel, 5), new Level[] {Level.SEVERE, Level.WARNING, Level.INFO, Level.WARNING, Level.INFO},
            "the marks do not follow the search");

        tick(panel.warningBox, false);
        assertEquals(shown(panel), "alpha e|Alpha n|", "the search shows a type whose box is unticked");
        tick(panel.warningBox, true);

        search(panel, ":");
        assertEquals(shown(panel), "", "the search finds its text in the time stamps");

        search(panel, "");
        assertEquals(shown(panel), "alpha e|ALPHA w|beta w|Alpha n|gamma w|an alpha too|",
            "clearing the search does not show everything");
    }

    /**
     * A line logged while searching shows at once only when it holds the search text, and its triangle follows.
     *
     * MUTATION: in `LogPanel.log`, set `added.shown` from `shows(level)`, and the line without the text shows.
     */
    @Test
    public void testALineArrivingWhileSearchingShowsOnlyIfItMatches() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("old match", Level.INFO);
        search(panel, "match");
        panel.log("other", Level.WARNING);
        panel.log("new MATCH", Level.WARNING);
        assertEquals(shown(panel), "new MATCH|old match|", "a new line without the text showed, or one with it did not");
        assertEquals(levels(panel, 2), new Level[] {Level.WARNING, Level.INFO}, "the marks do not follow the search");
    }

    /**
     * The search takes a no-break space for a space, in a message and in the search: a name listed with them in a
     * popup's Details, or pasted from there, is found as typed.
     *
     * MUTATION: in `LogPanel.plain`, drop the `replace`, and both searches miss a line.
     */
    @Test
    public void testANoBreakSpaceIsASpaceToTheSearch() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("Not placed: 75\u00A0407\u00A0DB, EN57-203.", Level.INFO);
        panel.log("Left out: 75 407 DB.", Level.INFO);
        panel.log("Left out: 75 408 DB.", Level.INFO);
        String both = "Left out: 75 407 DB.|Not placed: 75\u00A0407\u00A0DB, EN57-203.|";
        search(panel, "75 407");
        assertEquals(shown(panel), both, "a search typed with a space misses a name with no-break spaces");
        search(panel, "75\u00A0407");
        assertEquals(shown(panel), both, "a search with a no-break space misses a name with plain spaces");
    }

    /**
     * The search box takes the keyboard only when clicked: not focusable at first, focusable once pressed, and not
     * again once the keyboard has gone elsewhere for good; a passing loss (another window) keeps it.  Escape clears it
     * and shows everything (OB-548).
     *
     * MUTATION: in `LogPanel.searchable`, drop `setFocusable(false)` at the start (at first); drop
     * `setFocusable(true)` from the press (pressed); answer the focus loss whether temporary or not (passing); drop
     * `setText("")` from Escape.
     */
    @Test
    public void testTheSearchTakesTheKeyboardOnlyWhenClicked() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        panel.log("one", Level.INFO);
        panel.log("two", Level.INFO);
        search(panel, "two");
        assertEquals(shown(panel), "two|");

        boolean[] focusable = Components.onTheEventThread(() ->
        {
            javax.swing.JTextField box = panel.search;
            boolean[] said = new boolean[4];
            said[0] = box.isFocusable();
            box.dispatchEvent(new MouseEvent(box, MouseEvent.MOUSE_PRESSED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
            said[1] = box.isFocusable();
            lose(box, true);
            said[2] = box.isFocusable();
            // Escape's binding, as a key reaches it only while the box is showing
            Object escape = box.getInputMap().get(javax.swing.KeyStroke.getKeyStroke("ESCAPE"));
            box.getActionMap().get(escape).actionPerformed(new java.awt.event.ActionEvent(box, 0, null));
            lose(box, false);
            said[3] = box.isFocusable();
            return said;
        });

        assertFalse(focusable[0], "the search box takes the keyboard before it is clicked");
        assertTrue(focusable[1], "a click on the search box does not let it take the keyboard");
        assertTrue(focusable[2], "the search box let go of the keyboard for a passing loss of focus");
        assertFalse(focusable[3], "the search box can still take the keyboard without a click once it lost it");
        assertEquals(shown(panel), "two|one|", "Escape did not clear the search");
        assertEquals(Components.onTheEventThread(panel.search::getText), "");
    }

    /**
     * Messages that come while the window is busy are drawn in one edit, and one cut at the cap, newest on top with
     * their marks: one edit each for the thousands Sync Full Function State logs would freeze the window for seconds.
     *
     * MUTATION: in `LogPanel.drawWaiting`, `int count = this.waiting.size()` to `Math.min(1, this.waiting.size())`.
     */
    @Test
    public void testABurstIsDrawnInOneEdit() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        hundreds(settled(panel), FULL);
        settled(panel);

        int[] edits = new int[2];

        SwingUtilities.invokeAndWait(() ->
        {
            panel.area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
            {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e)
                {
                    edits[0]++;
                }
                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e)
                {
                    edits[1]++;
                }
                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e)
                {
                }
            });

            hundreds(panel, 500);
            panel.log("last but one", Level.WARNING);
            panel.log("last", Level.INFO);
        });

        String text = Components.onTheEventThread(settled(panel)::text);

        assertTrue(Pattern.compile("^" + STAMP + "last\n" + STAMP + "last but one\n" + STAMP
            + String.format("%090d", 499) + "\n").matcher(text).find(), "the burst is not newest first");
        assertEquals(text.length(), LogPanel.MAX_CHARS, "the text is not cut at the cap");
        assertEquals(levels(panel, 3), new Level[] {Level.INFO, Level.WARNING, Level.INFO}, "the marks moved");
        assertEquals(edits, new int[] {1, 1}, "502 messages logged at once took more than one insert and one cut");
    }

    /** A focus loss as the focus manager reports one; dispatched, it is dropped while nothing holds the keyboard. */
    private static void lose(java.awt.Component box, boolean temporary)
    {
        java.awt.event.FocusEvent lost = new java.awt.event.FocusEvent(box, java.awt.event.FocusEvent.FOCUS_LOST,
            temporary);
        for (java.awt.event.FocusListener each : box.getFocusListeners()) each.focusLost(lost);
    }

    /**
     * A keystroke in the search with the log at its cap takes under 100 ms, the text shown again included (FR-285).
     * The first keystroke warms up; each of the next five is timed.
     *
     * MUTATION: in `LogPanel.refilter`, insert each shown entry into the text area in turn in place of one `setText`,
     * and this fails.
     */
    @Test
    public void testAKeystrokeAtTheCapIsQuick() throws Exception
    {
        LogPanel panel = Components.onTheEventThread(LogPanel::new);

        hundreds(panel, FULL);
        settled(panel);

        long slowest = Components.onTheEventThread(() ->
        {
            panel.setSize(800, 400);
            panel.validate();
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(800, 400,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
            long worst = 0;
            String typed = "000123";
            for (int i = 0; i < typed.length(); i++)
            {
                long start = System.nanoTime();
                panel.search.getDocument().insertString(i, typed.substring(i, i + 1), null);
                panel.validate();
                java.awt.Graphics g = image.getGraphics();
                panel.paint(g);
                g.dispose();
                if (i > 0) worst = Math.max(worst, (System.nanoTime() - start) / 1000000);
            }
            return worst;
        });

        assertTrue(Components.onTheEventThread(panel::text).contains("000123\n"), "the search found nothing");
        assertTrue(slowest < 100, "a keystroke in the search at the cap took " + slowest + " ms");
    }
}
