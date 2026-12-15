package ui;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JTextField;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.automation.Point;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;
import support.StationDoors;

/**
 * Station Settings for several stations at once (FR-052), pressed as the user presses it on the frozen railway: Pick
 * Stations picks and drops them, a field they disagree on wears a warning triangle and is left alone, and a change reaches each
 * through the door one station's window takes, writing what the same change made one station at a time writes.
 *
 * @author Adam
 */
public class testSeveralStationsAtOnce
{
    private static support.FrozenEditor frozen;
    private static AutonomySession session;

    private static final String PAGE = "1 - Main";

    private LayoutEditor editor;
    private AutonomyEditorPanel panel;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        frozen = support.FrozenEditor.open();
        session = frozen.session;
    }

    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        if (frozen == null) throw new SkipException("the class did not set up");

        frozen.putBack();

        open();
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        support.FrozenEditor.dispose(editor);

        editor = null;

        support.AskingWindows.closeEveryDialog();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (frozen != null) frozen.close();
    }

    /**
     * Pick Stations picks a station with a click and drops it with another, marks the picks, and the window follows
     * them; putting the tool down drops them all and closes the window.
     *
     * MUTATION: have `pickStation` add a station clicked again instead of dropping it, and this fails.
     */
    @Test(timeOut = 120000)
    public void testPickStationsPicksAndDropsThem() throws Exception
    {
        List<TileKey> three = stations(3);

        StationSettingsWindow window = pick(three);

        for (TileKey each : three) assertEquals(mark(each), TileAnnotation.ToolMark.TOGETHER, each + " is not marked picked");

        assertEquals(window.squaresForTest(), three, "the window is not about the stations picked");

        click(three.get(1));

        assertEquals(mark(three.get(1)), TileAnnotation.ToolMark.PICKABLE, "a station clicked again is still marked picked");

        assertEquals(window.squaresForTest(), Arrays.asList(three.get(0), three.get(2)),
            "the window still sets a station clicked again");

        StationDoors.press(panel, "autonomy.pickStations");

        for (TileKey each : three) assertNull(mark(each), each + " is still marked once the tool is down");

        assertNull(StationDoors.showing(StationSettingsWindow.class), "the window stayed open once the picks were dropped");
    }

    /**
     * Several stations show a green banner at the top naming every one in full, in the editor's green for a ready setup
     * with black text, not the yellow of a warning; they leave out the Name row; with one station left the banner goes
     * and the Name row is back.
     *
     * MUTATION: stop calling `sayWhichArePicked` in `fill`, or leave the Name row out of `showForHowMany`, or give the
     * banner the strip's yellow again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testSeveralStationsAreNamedInAGreenBannerAndHaveNoNameRow() throws Exception
    {
        List<TileKey> three = stations(3);

        StationSettingsWindow window = pick(three);

        javax.swing.JLabel banner = StationDoors.part(window, "station.picked", javax.swing.JLabel.class);

        assertTrue(on(banner::isShowing), "no banner names the stations picked");
        assertEquals(on(banner::getBackground), new java.awt.Color(214, 245, 214), "the banner is not the editor's green");
        assertEquals(on(banner::getForeground), java.awt.Color.BLACK, "the banner's text is not black");
        assertNotEquals(on(banner::getBackground), StationDoors.part(window, "station.strip", javax.swing.JLabel.class)
            .getBackground(), "the banner is the yellow of the window's warnings");

        for (TileKey each : three)
        {
            String named = on(() -> session.getStore().getPointName(each));

            assertTrue(on(banner::getText).contains(named), "the banner leaves out " + named + ": " + on(banner::getText));
        }

        assertFalse(showing(window, "station.name"), "the Name box shows for several stations");
        assertFalse(on(() -> Components.find(window, javax.swing.JLabel.class,
            l -> I18n.t("autosetup.ui.stationName").equals(l.getText())).isShowing()), "the Name label shows for several");

        click(three.get(1));
        click(three.get(2));

        StationDoors.current(window);

        assertFalse(on(banner::isShowing), "the banner stays for one station");
        assertTrue(showing(window, "station.name"), "the Name box is gone for one station");
    }

    /**
     * Several stations' window is as narrow as its form, with the Presets over the form in the left column (Adam: "the
     * presets should be in the left column here, no need to widen"), and nine picked are no wider than two.  The banner
     * names the first four, then how many more, with every name in its tooltip (Adam: "list A, B, C, D ... (5 more) and
     * then a tooltip with the full list").
     *
     * MUTATION: leave the Presets in the right column for several, or have the banner name every station, and this fails.
     */
    @Test(timeOut = 180000)
    public void testSeveralKeepTheFormsWidthAndTheBannerNamesFour() throws Exception
    {
        int two = on(pick(stations(2))::getWidth);

        closeTheEditor();
        frozen.putBack();
        open();

        List<TileKey> nine = stations(9);

        StationSettingsWindow window = pick(nine);

        javax.swing.JPanel form = StationDoors.part(window, "station.form", javax.swing.JPanel.class);
        javax.swing.JLabel presets = StationDoors.part(window, "station.presetsHeading", javax.swing.JLabel.class);
        javax.swing.JLabel banner = StationDoors.part(window, "station.picked", javax.swing.JLabel.class);

        on(() ->
        {
            java.awt.Container content = window.getContentPane();
            java.awt.Point formAt = javax.swing.SwingUtilities.convertPoint(form, 0, 0, content);
            java.awt.Point presetsAt = javax.swing.SwingUtilities.convertPoint(presets, 0, 0, content);

            assertEquals(presetsAt.x, formAt.x, "the Presets do not start where the form does");
            assertTrue(presetsAt.y < formAt.y, "the Presets are not above the form");

            // The content's border is the window's own padding, 10 a side
            assertTrue(content.getWidth() <= form.getWidth() + 2 * 10, "the window is " + content.getWidth() + " wide"
                + " inside, wider than its form (" + form.getWidth() + ") and padding");

            assertEquals(window.getWidth(), two, "nine stations picked make the window wider than two do");

            return null;
        });

        List<String> names = new ArrayList<>();

        for (TileKey each : nine) names.add(on(() -> session.stations().describeTile(each)));

        String shown = on(banner::getText).replaceAll("<[^>]*>", "");

        assertEquals(shown, I18n.f("autosetup.ui.stationsPickedNamed",
            I18n.f("autosetup.ui.stationsNamedMore", String.join(", ", names.subList(0, 4)), 5)),
            "the banner does not name the first four and say how many more");
        assertTrue(shown.contains("(5 more)"), "the banner does not say \"(5 more)\": " + shown);

        String tip = on(banner::getToolTipText);

        assertNotNull(tip, "the banner has no tooltip");

        for (String each : names) assertTrue(tip.contains(each), "the banner's tooltip leaves out " + each + ": " + tip);
    }

    /**
     * The tool is called Mass Edit...; while it is on every square a click can pick wears a gray outline darker than the
     * editor's light gray grid line (MT-920), a pick keeps its own mark over it, squares that cannot be picked wear nothing, and nothing is outlined once
     * the tool is down.
     *
     * MUTATION: have `toolMark` answer null for a station that is not picked, or PICKABLE for a square that cannot be
     * picked, or leave the mark on when the tool goes down, or color PICKABLE otherwise than gray (128), and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testBulkEditOutlinesWhatCanBePickedInGray() throws Exception
    {
        assertEquals(StationDoors.part(panel, "autonomy.pickStations", AbstractButton.class).getText(), I18n.t("autosetup.ui.toolPickStations"));

        List<TileKey> tiles = Components.onTheEventThread(() ->
        {
            List<TileKey> out = new ArrayList<>();

            for (TileKey each : session.getGraph().getTiles().keySet())
            {
                if (PAGE.equals(each.getPage())) out.add(each);
            }

            return out;
        });

        for (TileKey each : tiles) assertNull(mark(each), "precondition: " + each + " is marked with the tool down");

        StationDoors.press(panel, "autonomy.pickStations");

        TileKey picked = stations(1).get(0);

        click(picked);

        int outlined = 0;
        int bare = 0;

        for (TileKey each : tiles)
        {
            boolean can = on(() -> panel.offersStationSettings(each));

            TileAnnotation.ToolMark expected = each.equals(picked) ? TileAnnotation.ToolMark.TOGETHER
                : can ? TileAnnotation.ToolMark.PICKABLE : null;

            assertEquals(mark(each), expected, each + " is marked wrongly while Bulk Edit is on");

            if (expected == TileAnnotation.ToolMark.PICKABLE) outlined++;
            else if (expected == null) bare++;
        }

        assertTrue(outlined > 5 && bare > 5, "precondition: " + outlined + " outlined and " + bare + " bare squares");

        java.awt.image.BufferedImage square = drawn(bare(false).markedByATool(TileAnnotation.ToolMark.PICKABLE));

        assertEquals(square.getRGB(1, 30) & 0xFFFFFF, 0x808080, "the outline is not gray");
        assertEquals(square.getRGB(30, 30) & 0xFFFFFF, 0xFFFFFF, "the outline washes the square");

        StationDoors.press(panel, "autonomy.pickStations");

        for (TileKey each : tiles) assertNull(mark(each), each + " is still marked after Bulk Edit ended");
    }

    /**
     * The picks are drawn in a color no other mark uses, nor the selection's outline (FR-159, OB-394): each of those
     * means something else on the same diagram.
     *
     * MUTATION: have `TileAnnotation.markColour` give TOGETHER `MARK_BLUE`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testThePicksAreMarkedInAColorOfTheirOwn() throws Exception
    {
        java.awt.image.BufferedImage picked = drawn(bare(false).markedByATool(TileAnnotation.ToolMark.TOGETHER));

        int edge = picked.getRGB(30, 2) & 0xFFFFFF;

        assertNotEquals(edge, 0xFFFFFF, "the picked mark draws no edge where the others draw theirs");

        List<TileAnnotation> others = new ArrayList<>();

        for (TileAnnotation.ToolMark each : TileAnnotation.ToolMark.values())
        {
            if (each != TileAnnotation.ToolMark.TOGETHER) others.add(bare(false).markedByATool(each));
        }

        others.add(bare(true));

        for (TileAnnotation other : others)
        {
            assertFalse(colorsIn(drawn(other)).contains(edge), "the picked mark's edge, #" + Integer.toHexString(edge)
                + ", is drawn by " + other + " too");
        }
    }

    /**
     * Several stations' window has no tabs (FR-195): the Train tab is about one station's train, so the window is the
     * Settings tab's content alone, with no tab strip over it.
     *
     * MUTATION: have `StationSettingsForm.showForHowMany` leave the tabs in the window for several, and this fails.
     */
    @Test(timeOut = 120000)
    public void testSeveralHaveNoTrainTab() throws Exception
    {
        StationSettingsWindow window = pick(stations(2));

        assertFalse(showing(window, "station.tabs"), "several stations' window has tabs");
        assertFalse(showing(window, "train.form"), "several stations' window shows a train");
        assertTrue(showing(window, "station.form"), "several stations' window does not show their settings");
    }

    /**
     * Several stations' window has no matrix, picture or row about one station alone, and its name cannot be typed.
     *
     * MUTATION: have `showForHowMany` leave the side column showing, and this fails.
     */
    @Test(timeOut = 120000)
    public void testSeveralHaveNoMatrixPictureOrRowsOfOneStation() throws Exception
    {
        StationSettingsWindow window = pick(stations(3));

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        for (String part : new String[] {"station.matrix", "station.picture", "station.arrivals", "station.exitGuard",
            "station.entryGuard", "station.home", "station.depart", "station.whichChoose", "station.unavailable"})
        {
            assertFalse(showing(window, part), part + " shows for several stations");
        }

        assertTrue(showing(window, "station.several"), "the window does not say several stations are set");

        assertFalse(Components.onTheEventThread(() -> StationDoors.part(window, "station.name", JTextField.class).isEditable()),
            "the name can be typed for several stations");

        for (String part : new String[] {"station.preset.TERMINUS", "station.stops", "station.maxLength", "station.priority",
            "station.whichBlack"})
        {
            assertTrue(showing(window, part) && StationDoors.live(window, part), part + " is not offered for several");
        }
    }

    /**
     * A blank Enter leaves a length or priority they differ on as each has it, so the
     * triangle and the row's (i) say how to set them all instead: 0 for any length, 0 for the default priority.
     *
     * MUTATION: give the two fields' triangles and flyovers the plain `mixedTip()`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testABlankLeavesThemAloneAndTheTipSaysHowToClearThem() throws Exception
    {
        StationSettingsWindow window = pickDiffering("maxTrainLength", "priority");

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.current(window);

        String[][] fields = {{"maxLength", "autosetup.ui.stationMixedLengthTip"},
            {"priority", "autosetup.ui.stationMixedPriorityTip"}};

        for (String[] field : fields)
        {
            String how = I18n.t(field[1]);

            javax.swing.JLabel triangle = StationDoors.part(window, "station." + field[0] + "Mixed", javax.swing.JLabel.class);

            assertTrue(on(triangle::isShowing), "precondition: no triangle beside " + field[0]);
            assertTrue(on(triangle::getToolTipText).contains(how), field[0] + "'s triangle does not say how to set them all: "
                + on(triangle::getToolTipText));
            assertTrue(on(() -> window.flyoverForTest(field[0])).contains(how), field[0] + "'s (i) does not say how to set"
                + " them all");
        }

        String before = setup();

        StationDoors.typeAndEnter(window, "station.priority", "");

        assertEquals(setup(), before, "a blank Enter on the priority they differ on wrote to the stations");
    }

    /**
     * A triangle grays with its row: with Trains can stop here unticked for all, the triangle beside Maximum train length
     * is disabled and drawn gray, as the row's field is.  (Unticked, May choose this station reads the same for both.)
     *
     * MUTATION: leave the triangles out of their section's list, or drop `mixedLabel`'s gray disabled icon, and this fails.
     */
    @Test(timeOut = 120000)
    public void testATriangleGraysWithItsRow() throws Exception
    {
        StationSettingsWindow window = pickDiffering("maxTrainLength");

        StationDoors.press(window, "station.stops", message -> Answering.pressAt(0));
        StationDoors.current(window);

        assertFalse(StationDoors.on(window, "station.stops"), "precondition: Trains can stop here is still ticked");
        assertFalse(StationDoors.live(window, "station.maxLength"), "precondition: the length field did not gray");

        javax.swing.JLabel triangle = StationDoors.part(window, "station.maxLengthMixed", javax.swing.JLabel.class);

        assertTrue(on(triangle::isShowing), "precondition: the length's triangle is not showing");
        assertFalse(on(triangle::isEnabled), "the triangle stays live in a grayed row");
        assertNotNull(on(triangle::getDisabledIcon), "the triangle has no grayed drawing, so Swing draws nothing");

        List<Integer> pixels = on(() -> painted(triangle.getDisabledIcon()));

        assertTrue(pixels.stream().anyMatch(p -> (p >>> 24) > 0), "the triangle's grayed drawing is empty");

        for (int p : pixels)
        {
            if ((p >>> 24) == 0) continue;

            assertTrue(((p >> 16) & 0xff) == ((p >> 8) & 0xff) && ((p >> 8) & 0xff) == (p & 0xff),
                "the triangle is drawn in color in a grayed row: #" + Integer.toHexString(p));
        }
    }

    /**
     * On a scaled screen the grayed triangle is the triangle drawn at the screen's pixels and grayed as Swing grays a
     * picture, not the 16-pixel gray picture stretched; at scale 1 it is that picture.  Painted through a scaled
     * Graphics2D, so no scaled screen is needed.
     *
     * MUTATION: in `StationSettingsWindow.mixedLabel`, set a plain `ImageIcon` of `grayed(triangle, 16, 16)`.
     */
    @Test(timeOut = 120000)
    public void testAGrayedTriangleIsDrawnAtTheScreensPixels() throws Exception
    {
        StationSettingsWindow window = pickDiffering("maxTrainLength");
        javax.swing.JLabel triangle = StationDoors.part(window, "station.maxLengthMixed", javax.swing.JLabel.class);

        for (double scale : new double[] {1, 1.25, 2})
        {
            int[] gray = on(() -> pixelsOf(triangle.getDisabledIcon(), scale, false));
            int[] expected = on(() -> pixelsOf(triangle.getIcon(), scale, true));
            int differ = 0;

            for (int i = 0; i < Math.min(gray.length, expected.length); i++) if (gray[i] != expected[i]) differ++;

            assertEquals(gray.length, expected.length, "the grayed triangle at " + scale + " is another size");
            assertEquals(differ, 0, "the grayed triangle at " + scale + " is not the triangle drawn at that scale, grayed");
        }
    }

    /**
     * Every (i) mark in Station Settings is one picture at 100% and at 125%, wherever the window lays it out: each
     * mark painted where it lies in the window, cut to the pixels it draws, matches the others (OB-501).  The marks
     * lie at every quarter pixel at 125%, so a mark drawn at the pixels it happens to cover differs in size and stem.
     *
     * MUTATION: in `SharpIcon.paintIcon`, size a `WHOLE` icon's art as `COVER` does, by the pixels it covers.
     */
    @Test(timeOut = 120000)
    public void testEveryInfoMarkIsOnePicture() throws Exception
    {
        StationSettingsWindow window = pick(stations(1));
        List<javax.swing.JLabel> marks = Components.all(window, javax.swing.JLabel.class,
            l -> l.getIcon() == org.traincontrol.gui.widgets.InfoMark.icon() && l.isShowing());

        assertTrue(marks.size() >= 4, "precondition: Station Settings shows " + marks.size() + " (i) marks");

        for (double scale : new double[] {1, 1.25})
        {
            Map<List<Integer>, List<String>> pictures = new LinkedHashMap<>();

            for (javax.swing.JLabel mark : marks)
            {
                java.awt.Point at = on(() -> javax.swing.SwingUtilities.convertPoint(mark, 0, 0, window));

                for (int shift = 0; shift < 4; shift++)
                {
                    int x = at.x + shift, y = at.y + shift;

                    pictures.computeIfAbsent(on(() -> markPainted(mark, x, y, scale)), unused -> new ArrayList<>())
                        .add("(" + x + "," + y + ")");
                }
            }

            assertEquals(pictures.size(), 1, "the (i) marks at " + scale + " are " + pictures.size()
                + " pictures; width, height and the marks drawing each: " + describe(pictures));
        }
    }

    /** `mark` painted as at (x, y) of its window at `scale`: its drawn pixels' width, height, then each pixel. */
    private static List<Integer> markPainted(javax.swing.JLabel mark, int x, int y, double scale)
    {
        int dx = (int) Math.floor(scale * x), dy = (int) Math.floor(scale * y);
        BufferedImage image = new BufferedImage((int) Math.ceil(scale * mark.getWidth()) + 2,
            (int) Math.ceil(scale * mark.getHeight()) + 2, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = image.createGraphics();

        // Device pixel 0 is the window's pixel floor(scale * x), so the mark keeps its quarter-pixel offset
        g.translate(-dx, -dy);
        g.scale(scale, scale);
        g.translate(x, y);
        g.clipRect(0, 0, mark.getWidth(), mark.getHeight());
        mark.paint(g);
        g.dispose();

        int left = image.getWidth(), top = image.getHeight(), right = -1, bottom = -1;

        for (int px = 0; px < image.getWidth(); px++)
        {
            for (int py = 0; py < image.getHeight(); py++)
            {
                if ((image.getRGB(px, py) >>> 24) == 0) continue;

                left = Math.min(left, px);
                top = Math.min(top, py);
                right = Math.max(right, px);
                bottom = Math.max(bottom, py);
            }
        }

        List<Integer> out = new ArrayList<>(Arrays.asList(right - left + 1, bottom - top + 1));

        for (int py = top; py <= bottom; py++)
        {
            for (int px = left; px <= right; px++) out.add(image.getRGB(px, py));
        }

        return out;
    }

    private static String describe(Map<List<Integer>, List<String>> pictures)
    {
        StringBuilder out = new StringBuilder();

        for (Map.Entry<List<Integer>, List<String>> each : pictures.entrySet())
        {
            out.append("\n  ").append(each.getKey().get(0)).append("x").append(each.getKey().get(1)).append(": ")
                .append(each.getValue());
        }

        return out.toString();
    }

    /** The icon's pixels painted at `scale` onto a clear picture, and then grayed as Swing grays a picture if asked. */
    private static int[] pixelsOf(javax.swing.Icon icon, double scale, boolean grayAfter)
    {
        int width = (int) Math.round(icon.getIconWidth() * scale), height = (int) Math.round(icon.getIconHeight() * scale);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();

        g.scale(scale, scale);
        icon.paintIcon(null, g, 0, 0);
        g.dispose();

        if (grayAfter)
        {
            java.awt.Image gray = new javax.swing.ImageIcon(javax.swing.GrayFilter.createDisabledImage(out)).getImage();

            out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            g = out.createGraphics();
            g.drawImage(gray, 0, 0, null);
            g.dispose();
        }

        return out.getRGB(0, 0, width, height, null, 0, width);
    }

    /**
     * A field the stations disagree on is blank beside a warning triangle, and nothing is written to it unless the user
     * changes it; a change to another field leaves it as each station has it.
     *
     * MUTATION: have `agreed` answer the first station's value whatever the others hold, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAFieldTheyDisagreeOnSaysMixedAndIsLeftAlone() throws Exception
    {
        List<TileKey> three = stations(3);

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(three.get(0), "maxTrainLength", 10);
            session.stations().setPointProperty(three.get(1), "maxTrainLength", 20);
            session.stations().setAutoDestination(three.get(1), !session.stations().isAutoDestination(three.get(0)));

            for (TileKey each : three) session.stations().setPointProperty(each, "priority", null);

            return null;
        });

        Map<TileKey, Object> lengths = read(three, "maxTrainLength");
        Map<TileKey, Boolean> chosen = new LinkedHashMap<>();

        for (TileKey each : three) chosen.put(each, Components.onTheEventThread(() -> session.stations().isAutoDestination(each)));

        StationSettingsWindow window = pick(three);

        assertEquals(StationDoors.text(window, "station.maxLength"), "", "lengths that differ show a value");
        assertTrue(showing(window, "station.maxLengthMixed"), "lengths that differ do not say so");

        assertTrue(showing(window, "station.fullAutonomyMixed"), "May choose this station does not say it differs");

        assertFalse(StationDoors.on(window, "station.fullAutonomy"), "a box they differ on is ticked");

        String before = setup();

        StationDoors.typeAndEnter(window, "station.maxLength", "");

        assertEquals(setup(), before, "Enter on the blank they differ on wrote to the stations");

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        assertEquals(StationDoors.text(window, "station.priority"), "0", "a priority they share is not shown");
        assertFalse(showing(window, "station.priorityMixed"), "a priority they share is marked as differing");

        StationDoors.typeAndEnter(window, "station.priority", "7");

        StationDoors.close(window);

        assertEquals(read(three, "priority"), sameFor(three, 7), "the priority typed did not reach every station");

        assertEquals(read(three, "maxTrainLength"), lengths, "a change of priority wrote the lengths they differ on");

        for (TileKey each : three)
        {
            assertEquals(Components.onTheEventThread(() -> session.stations().isAutoDestination(each)), chosen.get(each),
                "a change of priority wrote May choose this station, which they differ on");
        }
    }

    /**
     * For several stations the Advanced heading wears a * while a setting under it is set on any of them (FR-226): none
     * set, plain; one station's priority set from another door, so they differ, starred; 0 typed for all, plain again.
     *
     * MUTATION: have `altered` in `StationSettingsForm.fill` take a priority they differ on (`rank` null) for the
     * default, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAdvancedWearsAStarWhereTheyDifferUnderIt() throws Exception
    {
        List<TileKey> two = stations(2);

        Components.onTheEventThread(() ->
        {
            for (TileKey each : two) session.stations().setPointProperty(each, "priority", null);

            return null;
        });

        StationSettingsWindow window = pick(two);

        AbstractButton heading = StationDoors.part(window, "station.advanced", AbstractButton.class);
        String plain = I18n.t("autosetup.ui.stationSectionAdvanced");

        assertEquals(on(heading::getText), plain, "precondition: the heading of two stations with nothing under Advanced");

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(two.get(1), "priority", 3);
            panel.refresh();

            return null;
        });

        Components.settle();
        StationDoors.current(window);

        assertEquals(on(heading::getText), plain + " *", "the heading where their priorities differ");

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.typeAndEnter(window, "station.priority", "0");

        assertEquals(on(heading::getText), plain, "the heading once 0 is typed for both");

        StationDoors.close(window);
    }

    /**
     * Where they differ, each row's (i) is wrapped as every other (i) is, not one line across the screen.
     *
     * MUTATION: return the sentence unwrapped from `StationSettingsWindow.mixedTip`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheTipsOfWhatTheyDifferOnAreWrapped() throws Exception
    {
        List<TileKey> two = stations(2);

        Components.onTheEventThread(() ->
        {
            session.stations().setAutoDestination(two.get(1), !session.stations().isAutoDestination(two.get(0)));

            for (String each : new String[] {"maxTrainLength", "priority"})
            {
                session.stations().setPointProperty(two.get(0), each, 1);
                session.stations().setPointProperty(two.get(1), each, 2);
            }

            return null;
        });

        StationSettingsWindow window = pick(two);

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.current(window);

        for (String row : new String[] {"fullAutonomy", "maxLength", "priority"})
        {
            String tip = on(() -> window.flyoverForTest(row));

            assertTrue(tip.contains(I18n.t("autosetup.ui.stationMixedTip")), "precondition: " + row + "'s (i) does not say"
                + " they differ: " + tip);
            assertTrue(tip.startsWith("<html"), row + "'s (i) is one unwrapped line: " + tip);
        }
    }

    /**
     * The saved setup after a change made to several stations at once is the file the same change makes one station at
     * a time, byte for byte (Adam: "make sure behavior is unchanged").
     *
     * MUTATION: have `actOnEach` leave out the last station picked, and this fails.
     */
    @Test(timeOut = 300000)
    public void testTogetherSavesWhatOneAtATimeSaves() throws Exception
    {
        List<TileKey> three = stations(3);

        String opened = setup();

        Map<String, String> together = saved(three, true);

        assertNotEquals(together.get(SETUP), opened, "precondition: the change changed nothing");

        Map<String, String> oneByOne = saved(three, false);

        assertEquals(together.keySet(), oneByOne.keySet(), "the two saves wrote different files");

        for (String file : together.keySet())
        {
            assertEquals(together.get(file), oneByOne.get(file), file + " differs from the one written one station at a time");
        }
    }

    /**
     * A question one station's change asks is asked for that station among several, and its No stops there: a list that
     * shuts out a station's home locomotive (OB-022) asks, No keeps that station and those after it as they were, and
     * the window says how many changed.
     *
     * A grid per side on the station after the No leaves that said (FR-260).
     *
     * MUTATION: have `actOnEach` go on past a door that answers false, or `pressWhich` name the kept grids after a No,
     * and this fails.
     */
    @Test(timeOut = 180000)
    public void testAQuestionOneStationAsksIsAskedAmongSeveral() throws Exception
    {
        List<TileKey> three = stations(3);

        final TileKey other = three.get(0);
        final TileKey homed = three.get(1);
        final TileKey after = three.get(2);

        final String train = aTrain();

        Components.onTheEventThread(() ->
        {
            session.stations().setPointProperty(homed, "home", train);

            for (TileKey each : three) session.stations().setWhichTrains(each, WhichTrains.ALL, Collections.singletonList(train));

            return null;
        });
        gridOn(after, on(() -> session.stations().arrivalSides(after).get(0)), train);

        Components.settle();

        StationSettingsWindow alone = StationDoors.open(panel, homed);

        List<String> askedAlone = StationDoors.press(alone, "station.whichBlack", message -> Answering.pressAt(1));

        assertEquals(askedAlone.size(), 1, "precondition: one station's window asks nothing about its home: " + askedAlone);

        StationDoors.close(alone);

        StationSettingsWindow window = pick(three);

        List<String> asked = StationDoors.press(window, "station.whichBlack", message -> Answering.pressAt(1));

        assertEquals(asked, askedAlone, "several stations did not ask what one station asks");

        assertEquals(on(() -> session.stations().getWhichTrains(other)), WhichTrains.BLACKLIST, "the station before the No did not change");

        assertEquals(on(() -> session.stations().getWhichTrains(homed)), WhichTrains.ALL, "No did not keep the home's station as it was");

        assertEquals(on(() -> session.stations().getWhichTrains(after)), WhichTrains.ALL, "the station after the No changed all the same");

        assertEquals(StationDoors.said(window, "station.strip"), I18n.f("autosetup.ui.stationPartlyChanged", 1, 3),
            "the window does not say that only some changed");
    }

    /**
     * Stations agree on Allowed trains only where their whole grids per side do (FR-260): a grid on one of two shows the
     * row mixed, its triangle in sight, the same grid on both shows no triangle and the row's (i) says it is set per
     * side, and one cell apart shows it mixed again; grids that differ only in a list kept under All show no triangle.
     * Several never show the lists per side.
     *
     * MUTATION: have `fill` agree on `getWhichTrains` alone, and the first pick shows the row as All; compare grids by
     * `JSONObject.toMap()`, and the last pick shows it mixed; have `trainsRule` read a pass-through's Stop column, and two pass-throughs
     * differing only there differ; drop
     * `whichMixed.setVisible(true)` from `lockTheWidth`, and the triangle wraps out of sight.
     */
    @Test(timeOut = 180000)
    public void testGridsPerSideAgreeOnlyWhole() throws Exception
    {
        List<TileKey> two = twoAlike();
        String train = aTrain();
        TilePorts.Side side = on(() -> session.stations().arrivalSides(two.get(0)).get(0));

        gridOn(two.get(0), side, train);

        StationSettingsWindow window = advanced(pick(two));

        assertTrue(showing(window, "station.whichMixed"), "a grid on one station did not show the row mixed");
        assertTrue(on(() ->
        {
            JComponent mixed = Components.named(window, "station.whichMixed", JComponent.class);

            return new java.awt.Rectangle(mixed.getParent().getSize()).contains(mixed.getBounds());
        }), "the row's triangle is out of sight");
        assertFalse(StationDoors.on(window, "station.whichAll"), "a grid on one station showed the row as All");
        assertFalse(showing(window, "station.which." + side.name() + ".stop"), "several stations showed lists per side");

        StationDoors.press(panel, "autonomy.pickStations");
        gridOn(two.get(1), side, train);

        StationSettingsWindow same = advanced(pick(two));

        assertFalse(showing(same, "station.whichMixed"), "the same grid on both showed the row mixed");
        assertTrue(on(() -> same.flyoverForTest("which")).contains(I18n.t("autosetup.ui.flyWhichBySide")),
            "the same grid on both is not said to be set per side");

        StationDoors.press(panel, "autonomy.pickStations");
        on(() -> { session.stations().setWhichTrains(two.get(1), side, true, WhichTrains.BLACKLIST, Collections.singletonList(train)); return null; });

        StationSettingsWindow apart = advanced(pick(two));

        assertTrue(showing(apart, "station.whichMixed"), "grids one cell apart did not show the row mixed");

        // The same meaning in other data: a list kept under All is no difference
        StationDoors.press(panel, "autonomy.pickStations");
        gridOn(two.get(1), side, train);
        on(() -> { session.stations().setWhichTrains(two.get(0), side, false, WhichTrains.ALL, Collections.singletonList(train)); return null; });

        assertFalse(showing(advanced(pick(two)), "station.whichMixed"), "grids that mean the same showed the row mixed");

        // Two pass-throughs differing only in stale Stop cells agree: a non-station's Stop column reads nothing
        on(() ->
        {
            session.stations().setWhichTrains(two.get(0), side, false, WhichTrains.BLACKLIST, Collections.singletonList(train));
            for (TileKey each : two) session.stations().setStopsAndRunsThrough(each, false, true);

            assertEquals(session.stations().trainsRule(two.get(0)), session.stations().trainsRule(two.get(1)), "stale Stop cells told two pass-throughs apart");
            return null;
        });
    }

    /**
     * A choice of Allowed trains for several keeps a grid per side (FR-260): the station with one takes the choice in its
     * Stop cells and keeps its Run through cell, the strip names it, the others take the choice as before; the editor's
     * Cancel puts the grid and the lists back.
     *
     * MUTATION: have `SetupStations.storeTrains` drop the grid, as before FR-260, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAChoiceForSeveralKeepsAGridAndCancelPutsItBack() throws Exception
    {
        List<TileKey> three = stations(3);
        TileKey gridded = three.get(1);
        String train = aTrain();
        TilePorts.Side side = on(() -> session.stations().arrivalSides(gridded).get(0));

        closeTheEditor();

        on(() ->
        {
            for (TileKey each : three) session.stations().setWhichTrains(each, WhichTrains.ALL, Collections.singletonList(train));

            return null;
        });
        gridOn(gridded, side, train);

        String grid = on(() -> session.stations().getPointProperty(gridded, Point.TRAINS_BY_SIDE).toString());

        open();

        StationSettingsWindow window = advanced(pick(three));

        StationDoors.press(window, "station.whichBlack", message -> Answering.pressAt(0));

        assertTrue(on(() -> session.stations().hasTrainsBySide(gridded)), "a choice for several dropped a grid per side");
        assertEquals(on(() -> session.stations().getWhichTrains(gridded, side, true)), WhichTrains.WHITELIST,
            "a choice for several changed a station's Run through cell");

        for (TilePorts.Side each : on(() -> session.stations().arrivalSides(gridded)))
        {
            assertEquals(on(() -> session.stations().getWhichTrains(gridded, each, false)), WhichTrains.BLACKLIST,
                "a Stop cell did not take the choice for several, from the " + each);
        }

        for (TileKey each : Arrays.asList(three.get(0), three.get(2)))
        {
            assertEquals(on(() -> session.stations().getWhichTrains(each)), WhichTrains.BLACKLIST, each + " did not take the choice");
        }

        assertEquals(StationDoors.said(window, "station.strip"),
            I18n.f("autosetup.ui.stationWhichKeptSides", on(() -> session.stations().describeTile(gridded))),
            "the strip does not say which station kept its grid");

        support.AskingWindows.cancelTheEditor(editor);

        assertTrue(on(() -> new org.json.JSONObject(grid).similar(session.stations().getPointProperty(gridded, Point.TRAINS_BY_SIDE))),
            "Cancel did not put the grid back");

        for (TileKey each : three)
        {
            assertEquals(on(() -> session.stations().getWhichTrains(each)), WhichTrains.ALL, "Cancel did not put " + each + "'s list back");
        }
    }

    /**
     * A choice the stations' one lists already read still reaches a grid's Stop cell that differs from it (FR-260).
     *
     * MUTATION: have `pressWhich` skip a choice `getWhichTrains` reads on every station, or pass over a station with a
     * grid whose one list reads it, and the Stop cell keeps its whitelist.
     */
    @Test(timeOut = 180000)
    public void testAChoiceTheListsReadStillReachesAGrid() throws Exception
    {
        List<TileKey> two = twoAlike();
        TileKey gridded = two.get(1);
        String train = aTrain();
        TilePorts.Side side = on(() -> session.stations().arrivalSides(gridded).get(0));

        on(() ->
        {
            for (TileKey each : two) session.stations().setWhichTrains(each, WhichTrains.BLACKLIST, Collections.singletonList(train));
            session.stations().setWhichTrains(gridded, side, false, WhichTrains.WHITELIST, Collections.singletonList(train));

            return null;
        });

        StationSettingsWindow window = advanced(pick(two));

        StationDoors.press(window, "station.whichBlack", message -> Answering.pressAt(0));

        assertEquals(on(() -> session.stations().getWhichTrains(gridded, side, false)), WhichTrains.BLACKLIST,
            "a choice the one lists already read did not reach a grid's Stop cell");
    }

    /** The window with Advanced open. */
    private static StationSettingsWindow advanced(StationSettingsWindow window)
    {
        if (!showing(window, "station.priority")) Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        return window;
    }

    /** One Run through cell of a station set apart: a whitelist of this train from this side. */
    private static void gridOn(TileKey station, TilePorts.Side side, String train)
    {
        on(() ->
        {
            session.stations().setWhichTrains(station, side, true, WhichTrains.WHITELIST, Collections.singletonList(train));

            return null;
        });
    }

    /** Two plain stations trains arrive at from the same sides, so one grid fits both. */
    private static List<TileKey> twoAlike()
    {
        return on(() ->
        {
            for (TileKey one : session.getReducer().getPoints().keySet())
            {
                for (TileKey other : session.getReducer().getPoints().keySet())
                {
                    if (one.equals(other) || !plain(one) || !plain(other)) continue;

                    if (session.stations().arrivalSides(one).equals(session.stations().arrivalSides(other))) return Arrays.asList(one, other);
                }
            }

            throw new AssertionError("precondition: no two plain stations on " + PAGE + " share their sides");
        });
    }

    private static boolean plain(TileKey square)
    {
        return PAGE.equals(square.getPage()) && session.getStore().isStation(square) && !session.stations().isTurnAround(square)
            && session.getStore().getPointName(square) != null && !session.stations().arrivalSides(square).isEmpty();
    }

    /**
     * Nameless sensors picked together and made stations ask each its name, naming the square, as one at a time does;
     * Cancel on one stops there, those before keep their change, the rest stay as they were, and the window says how
     * many changed.
     *
     * MUTATION: have `askTheNewStationsName` ask with the one-station prompt whatever `oneOfSeveral` says, and this fails.
     */
    @Test(timeOut = 180000)
    public void testACanceledNameStopsTheRestAndSaysSo() throws Exception
    {
        final List<TileKey> three = on(() ->
        {
            List<TileKey> out = new ArrayList<>();

            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                String name = session.getStore().getPointName(each);

                if (out.size() < 3 && PAGE.equals(each.getPage()) && !session.getStore().isStation(each)
                    && (name == null || name.trim().isEmpty())) out.add(each);
            }

            assertEquals(out.size(), 3, "precondition: too few nameless sensors on " + PAGE);

            return out;
        });

        final List<String> called = on(() ->
        {
            List<String> out = new ArrayList<>();

            for (TileKey each : three) out.add(session.stations().describeTile(each));

            return out;
        });

        StationSettingsWindow window = pick(three);

        final int[] asking = {0};

        List<String> asked = StationDoors.press(window, "station.stops", message ->
            ++asking[0] == 1 ? Answering.type("Zed Alpha") : Answering.pressAt(1));

        assertEquals(asked.size(), 2, "the questions did not stop at the Cancel: " + asked);

        for (int i = 0; i < 2; i++)
        {
            assertTrue(asked.get(i).contains(called.get(i)), "question " + (i + 1) + " does not name " + called.get(i)
                + ", so the same words are asked of each: " + asked.get(i));
        }

        assertEquals(on(() -> session.getStore().getPointName(three.get(0))), "Zed Alpha", "the first did not take its name");
        assertTrue(on(() -> session.getStore().isStation(three.get(0))), "the first did not become a station");

        for (TileKey each : three.subList(1, 3))
        {
            assertFalse(on(() -> session.getStore().isStation(each)), each + " changed after the Cancel");
        }

        assertEquals(StationDoors.said(window, "station.strip"), I18n.f("autosetup.ui.stationPartlyChanged", 1, 3),
            "the window does not say that only one of the three changed");
    }

    /**
     * Where they differ, a warning triangle stands in for "(mixed)", and hovering it says they differ and each keeps its
     * own; the line saying changes apply to every station picked points at the triangle and is item text: black, in the
     * standard's regular text (Adam: "blue for section headings, black for item text").
     *
     * MUTATION: give `mixedLabel` its "(mixed)" text back instead of `RowIcons.warning`, or drop its tooltip, or the
     * line its black, and this fails.
     */
    @Test(timeOut = 120000)
    public void testATriangleMarksWhatTheyDifferOnAndTheLineAboveSaysSo() throws Exception
    {
        final List<TileKey> two = stations(2);

        Components.onTheEventThread(() ->
        {
            session.stations().setAutoDestination(two.get(0), true);
            session.stations().setAutoDestination(two.get(1), false);

            return null;
        });

        StationSettingsWindow window = pick(two);

        javax.swing.JLabel triangle = StationDoors.part(window, "station.fullAutonomyMixed", javax.swing.JLabel.class);

        assertTrue(on(triangle::isShowing), "nothing marks May choose this station, which they differ on");
        assertTrue(on(() -> triangle.getText() == null || triangle.getText().isEmpty()), "the mark still says "
            + on(triangle::getText));
        assertNotNull(on(triangle::getIcon), "the mark has no triangle");
        assertEquals(on(() -> painted(triangle.getIcon())), on(() -> painted(org.traincontrol.gui.widgets.RowIcons.warning(16))),
            "the mark is not the warning triangle");
        assertEquals(on(triangle::getToolTipText), TooltipText.wrapped(I18n.t("autosetup.ui.stationMixedTip")),
            "hovering the triangle does not say they differ and each keeps its own");

        javax.swing.JLabel line = StationDoors.part(window, "station.several", javax.swing.JLabel.class);

        assertTrue(on(line::isShowing), "precondition: the line above is not showing");
        assertTrue(on(line::getText).contains("warning triangle") && !on(line::getText).contains("(mixed)"),
            "the line above does not point at the triangle: " + on(line::getText));
        assertEquals(on(line::getForeground), java.awt.Color.BLACK, "the line above is not black");
        assertEquals(on(line::getFont), new java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 14),
            "the line above is not the standard's regular text");
    }

    /** An icon's pixels, to tell one drawing from another. */
    private static List<Integer> painted(javax.swing.Icon icon)
    {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(icon.getIconWidth(), icon.getIconHeight(),
            java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = image.createGraphics();

        icon.paintIcon(null, g, 0, 0);
        g.dispose();

        List<Integer> out = new ArrayList<>();

        for (int each : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) out.add(each);

        return out;
    }

    /**
     * A picked station that goes while the window is open (its page left out) is dropped from the picks, and the
     * window goes on for the rest, unmarked where it went.
     *
     * MUTATION: have `StationSettingsWindow.stillAbout` answer false for any square gone, as it did, and the window
     * closes and this fails.
     */
    @Test(timeOut = 180000)
    public void testAPickedStationThatGoesIsDropped() throws Exception
    {
        final TileKey far = on(() ->
        {
            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (!PAGE.equals(each.getPage()) && session.getStore().isStation(each)) return each;
            }

            return null;
        });

        assertNotNull(far, "precondition: no station on another page than " + PAGE);

        List<TileKey> two = stations(2);

        closeTheEditor();

        editor = frozen.editorOn(far.getPage());

        panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));

        List<TileKey> picks = Arrays.asList(far, two.get(0), two.get(1));

        StationSettingsWindow window = pick(picks);

        assertEquals(window.squaresForTest(), picks, "precondition: the window is not about the three picked");

        AbstractButton exclude = on(() -> panel.getExcludePage());

        assertNotNull(exclude, "precondition: the editor has no Exclude Page");

        StationDoors.pressAndAnswer(exclude, message -> Answering.pressAt(0));

        StationDoors.current(window);

        assertTrue(on(window::isShowing), "the window closed when one of the stations picked went");

        assertEquals(window.squaresForTest(), two, "the window is not about the stations left");

        assertNull(mark(far), "the station that went is still marked picked");
    }

    /**
     * Several stations are taken out of service together by unticking both boxes, and the window says nothing can pass;
     * ticking both puts every one back.
     *
     * MUTATION: have `pressBoxes` set only the first station picked, and this fails.
     */
    @Test(timeOut = 120000)
    public void testSeveralAreTakenOutOfServiceTogether() throws Exception
    {
        List<TileKey> three = stations(3);

        on(() ->
        {
            for (TileKey each : three) session.stations().setStopsAndRunsThrough(each, true, true);

            return null;
        });

        StationSettingsWindow window = pick(three);

        StationDoors.press(window, "station.stops");
        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertEquals(read(three, "active"), sameFor(three, Boolean.FALSE), "unticking both boxes did not take every"
            + " station picked out of service");
        assertTrue(showing(window, "station.closedLine"), "the window does not say nothing can pass");

        StationDoors.press(window, "station.stops");
        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertEquals(read(three, "active"), sameFor(three, null), "ticking both boxes did not put every station back");
        assertFalse(showing(window, "station.closedLine"), "the window still says nothing can pass");
    }

    /**
     * The editor's undo shows in the window on several stations as on one (OB-533): their boxes unticked together come
     * back ticked, and the window no longer says nothing can pass.
     *
     * MUTATION: drop `setupPutBack` from `LayoutEditorUndo.show`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheEditorsUndoShowsInTheWindow() throws Exception
    {
        List<TileKey> three = stations(3);
        java.lang.reflect.Method snapshot = Reflect.method(LayoutEditor.class, "snapshotLayout");

        on(() ->
        {
            for (TileKey each : three) session.stations().setStopsAndRunsThrough(each, true, true);

            return snapshot.invoke(editor);
        });

        StationSettingsWindow window = pick(three);

        StationDoors.press(window, "station.stops");
        StationDoors.press(window, "station.runsThrough");
        StationDoors.current(window);

        assertTrue(showing(window, "station.closedLine"), "precondition: the window does not say nothing can pass");

        on(() -> { editor.undo(); return null; });
        Components.settle();
        StationDoors.current(window);

        assertEquals(read(three, "active"), sameFor(three, null), "precondition: the undo did not put them back");
        assertTrue(StationDoors.on(window, "station.stops") && StationDoors.on(window, "station.runsThrough"),
            "the window does not show the boxes the undo ticked");
        assertFalse(showing(window, "station.closedLine"), "the window still says nothing can pass after the undo");
    }

    /**
     * While a run holds the setup the window opens read-only for several stations, and a press that gets through anyway
     * is refused and writes nothing.
     *
     * MUTATION: drop the `refusedWhileRunning` check from `StationWindowBase.act`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testSeveralAreReadOnlyWhileARunHoldsTheSetup() throws Exception
    {
        final Reflect.RunField staging = Reflect.runField("stagingFlowActive");

        try
        {
            Components.onTheEventThread(() -> { staging.set(frozen.ui, true); return null; });

            StationSettingsWindow window = pick(stations(2));

            assertTrue(window.isReadOnly(), "several stations' window is not read-only during a run");

            assertFalse(StationDoors.live(window, "station.preset.TERMINUS"), "a preset is live during a run");

            String before = setup();

            List<String> said = StationDoors.pressThoughGrayed(StationDoors.part(window, "station.preset.TERMINUS",
                AbstractButton.class));

            assertTrue(said.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)), "a press during a run did not say why: " + said);

            assertEquals(setup(), before, "a press during a run wrote to the stations");
        }
        finally
        {
            Components.onTheEventThread(() -> { staging.set(frozen.ui, false); return null; });
        }
    }

    // ------------------------------------------------------------------------------------------------------- helpers

    private static final String SETUP = "(the setup in memory)";

    /** The editor on the page. */
    private void open()
    {
        editor = frozen.editorOn(PAGE);

        panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
    }

    /** Two plain stations picked together, differing on each of these numbers (1 and 2). */
    private StationSettingsWindow pickDiffering(String... properties) throws Exception
    {
        List<TileKey> two = stations(2);

        Components.onTheEventThread(() ->
        {
            for (String each : properties)
            {
                session.stations().setPointProperty(two.get(0), each, 1);
                session.stations().setPointProperty(two.get(1), each, 2);
            }

            return null;
        });

        return pick(two);
    }

    /** Arms Pick Stations and clicks each square; the window that opens. */
    private StationSettingsWindow pick(List<TileKey> squares) throws Exception
    {
        StationDoors.press(panel, "autonomy.pickStations");

        for (TileKey each : squares) click(each);

        StationSettingsWindow window = StationDoors.showing(StationSettingsWindow.class);

        assertNotNull(window, "picking stations opened no window");

        StationDoors.current(window);

        return window;
    }

    private void click(TileKey square)
    {
        Components.onTheEventThread(() ->
        {
            panel.tileClicked(square, session.getGraph().getTiles().get(square), false);

            return null;
        });

        Components.settle();
    }

    /**
     * The same change, to several stations at once or one at a time: Parking, Running through off, a maximum length,
     * a priority and a speed; then Save, and every file the sandbox holds, with the setup read back.
     */
    private Map<String, String> saved(List<TileKey> squares, boolean together) throws Exception
    {
        closeTheEditor();

        frozen.putBack();

        open();

        if (together) change(pick(squares));
        else for (TileKey each : squares) change(StationDoors.open(panel, each));

        AutonomySession reread = frozen.saveAndReadBack(editor);

        Map<String, String> out = new LinkedHashMap<>();

        out.put(SETUP, Components.onTheEventThread(() -> reread.edits().snapshotSetup().toString()));

        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(frozen.sandbox.getFolder().toPath()))
        {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) walk.filter(Files::isRegularFile).sorted()::iterator)
            {
                out.put(frozen.sandbox.getFolder().toPath().relativize(file).toString(),
                    new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8));
            }
        }

        return out;
    }

    private static void change(StationSettingsWindow window) throws Exception
    {
        StationDoors.press(window, "station.preset.PARKING");
        StationDoors.press(window, "station.turnMay");
        StationDoors.press(window, "station.runsThrough");
        StationDoors.typeAndEnter(window, "station.maxLength", "33");

        if (!showing(window, "station.priority")) Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.typeAndEnter(window, "station.priority", "4");
        StationDoors.typeAndEnter(window, "station.speed", "80");

        StationDoors.current(window);
    }

    /** The first named stations of the page that do not turn, in the order the setup has them. */
    private static List<TileKey> stations(int count)
    {
        return Components.onTheEventThread(() ->
        {
            List<TileKey> out = new ArrayList<>();

            for (TileKey each : session.getReducer().getPoints().keySet())
            {
                if (out.size() < count && PAGE.equals(each.getPage()) && session.getStore().isStation(each)
                    && !session.stations().isTurnAround(each) && session.getStore().getPointName(each) != null) out.add(each);
            }

            assertEquals(out.size(), count, "precondition: too few plain stations on " + PAGE);

            return out;
        });
    }

    private static String aTrain()
    {
        return Components.onTheEventThread(() ->
        {
            Set<String> trains = new LinkedHashSet<>(session.lengths().trainsWhereTheyStand().values());

            assertFalse(trains.isEmpty(), "precondition: no train stands in the setup");

            return trains.iterator().next();
        });
    }

    private TileAnnotation.ToolMark mark(TileKey square)
    {
        return Components.onTheEventThread(() -> panel.annotationFor(square).getToolMark());
    }

    private static TileAnnotation bare(boolean selected)
    {
        return new TileAnnotation(Collections.<TileAnnotation.Mark>emptyList(), -1, selected);
    }

    private static java.awt.image.BufferedImage drawn(TileAnnotation annotation)
    {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(60, 60, java.awt.image.BufferedImage.TYPE_INT_RGB);

        java.awt.Graphics2D g = image.createGraphics();

        try
        {
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, 60, 60);

            annotation.paint(g, 60, 60);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    private static Set<Integer> colorsIn(java.awt.image.BufferedImage image)
    {
        Set<Integer> out = new LinkedHashSet<>();

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++) out.add(image.getRGB(x, y) & 0xFFFFFF);
        }

        return out;
    }

    private static Map<TileKey, Object> read(List<TileKey> squares, String key)
    {
        return Components.onTheEventThread(() ->
        {
            Map<TileKey, Object> out = new LinkedHashMap<>();

            for (TileKey each : squares)
            {
                Object stored = session.stations().getPointProperty(each, key);

                out.put(each, stored instanceof Number ? ((Number) stored).intValue() : stored);
            }

            return out;
        });
    }

    private static Map<TileKey, Object> sameFor(List<TileKey> squares, Object value)
    {
        Map<TileKey, Object> out = new LinkedHashMap<>();

        for (TileKey each : squares) out.put(each, value);

        return out;
    }

    private static <T> T on(java.util.concurrent.Callable<T> question)
    {
        return Components.onTheEventThread(question);
    }

    private static String setup()
    {
        return Components.onTheEventThread(() -> session.edits().snapshotSetup().toString());
    }

    private static boolean showing(java.awt.Component window, String name)
    {
        return Components.onTheEventThread(() ->
        {
            JComponent part = Components.named(window, name, JComponent.class);

            return part != null && part.isShowing();
        });
    }
}
