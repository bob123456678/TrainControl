package ui;

import java.awt.Color;
import java.awt.Container;
import java.awt.Font;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.GrayFilter;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.json.JSONObject;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.RowIcons;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.HeldState;
import support.Pixels;
import support.Questions;
import support.Reflect;
import support.StationDoors;

/**
 * Station Settings for several stations at once (FR-052), pressed as the user presses it on the frozen railway: Pick
 * Stations picks and drops them, a field they disagree on wears a warning triangle and is left alone, and a change reaches each
 * through the door one station's window takes, writing what the same change made one station at a time writes.
 *
 * @author Adam
 */
public class testSeveralStationsAtOnce extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    private AutonomyEditorPanel panel;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.open());
    }

    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        frozen.putBack();

        openOn(PAGE);
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        FrozenEditor.dispose(editor);

        editor = null;

        Questions.closeAll();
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

        StationDoors.clickTile(panel, three.get(1));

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

        JLabel banner = StationDoors.part(window, "station.picked", JLabel.class);

        assertTrue(on(banner::isShowing), "no banner names the stations picked");
        assertEquals(on(banner::getBackground), new Color(214, 245, 214), "the banner is not the editor's green");
        assertEquals(on(banner::getForeground), Color.BLACK, "the banner's text is not black");
        assertNotEquals(on(banner::getBackground), StationDoors.part(window, "station.strip", JLabel.class)
            .getBackground(), "the banner is the yellow of the window's warnings");

        for (TileKey each : three)
        {
            String named = on(() -> session.getStore().getPointName(each));

            assertTrue(on(banner::getText).contains(named), "the banner leaves out " + named + ": " + on(banner::getText));
        }

        assertFalse(StationDoors.shows(window, "station.name"), "the Name box shows for several stations");
        assertFalse(on(() -> Components.find(window, JLabel.class,
            l -> I18n.t("autosetup.ui.stationName").equals(l.getText())).isShowing()), "the Name label shows for several");

        StationDoors.clickTile(panel, three.get(1));
        StationDoors.clickTile(panel, three.get(2));

        StationDoors.current(window);

        assertFalse(on(banner::isShowing), "the banner stays for one station");
        assertTrue(StationDoors.shows(window, "station.name"), "the Name box is gone for one station");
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

        startAgain();

        List<TileKey> nine = stations(9);

        StationSettingsWindow window = pick(nine);

        JPanel form = StationDoors.part(window, "station.form", JPanel.class);
        JLabel presets = StationDoors.part(window, "station.presetsHeading", JLabel.class);
        JLabel banner = StationDoors.part(window, "station.picked", JLabel.class);

        Components.run(() ->
        {
            Container content = window.getContentPane();
            java.awt.Point formAt = SwingUtilities.convertPoint(form, 0, 0, content);
            java.awt.Point presetsAt = SwingUtilities.convertPoint(presets, 0, 0, content);

            assertEquals(presetsAt.x, formAt.x, "the Presets do not start where the form does");
            assertTrue(presetsAt.y < formAt.y, "the Presets are not above the form");

            // The content's border is the window's own padding, 10 a side
            assertTrue(content.getWidth() <= form.getWidth() + 2 * 10, "the window is " + content.getWidth() + " wide"
                + " inside, wider than its form (" + form.getWidth() + ") and padding");

            assertEquals(window.getWidth(), two, "nine stations picked make the window wider than two do");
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

        StationDoors.clickTile(panel, picked);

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

        BufferedImage square = drawn(bare(false).markedByATool(TileAnnotation.ToolMark.PICKABLE));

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
        BufferedImage picked = drawn(bare(false).markedByATool(TileAnnotation.ToolMark.TOGETHER));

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

        assertFalse(StationDoors.shows(window, "station.tabs"), "several stations' window has tabs");
        assertFalse(StationDoors.shows(window, "train.form"), "several stations' window shows a train");
        assertTrue(StationDoors.shows(window, "station.form"), "several stations' window does not show their settings");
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

        StationDoors.withAdvanced(window);

        for (String part : new String[] {"station.matrix", "station.picture", "station.arrivals", "station.exitGuard",
            "station.entryGuard", "station.home", "station.depart", "station.whichChoose", "station.unavailable"})
        {
            assertFalse(StationDoors.shows(window, part), part + " shows for several stations");
        }

        assertTrue(StationDoors.shows(window, "station.several"), "the window does not say several stations are set");

        assertFalse(Components.onTheEventThread(() -> StationDoors.part(window, "station.name", JTextField.class).isEditable()),
            "the name can be typed for several stations");

        for (String part : new String[] {"station.preset.TERMINUS", "station.stops", "station.maxLength", "station.priority",
            "station.whichBlack"})
        {
            assertTrue(StationDoors.shows(window, part) && StationDoors.live(window, part), part + " is not offered for several");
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

        StationDoors.withAdvanced(window);

        String[][] fields = {{"maxLength", "autosetup.ui.stationMixedLengthTip"},
            {"priority", "autosetup.ui.stationMixedPriorityTip"}};

        for (String[] field : fields)
        {
            String how = I18n.t(field[1]);

            JLabel triangle = StationDoors.part(window, "station." + field[0] + "Mixed", JLabel.class);

            assertTrue(on(triangle::isShowing), "precondition: no triangle beside " + field[0]);
            assertTrue(on(triangle::getToolTipText).contains(how), field[0] + "'s triangle does not say how to set them all: "
                + on(triangle::getToolTipText));
            assertTrue(StationDoors.info(window, field[0]).contains(how), field[0] + "'s (i) does not say how to set"
                + " them all");
        }

        String before = HeldState.setup(session);

        StationDoors.typeAndEnter(window, "station.priority", "");

        assertEquals(HeldState.setup(session), before, "a blank Enter on the priority they differ on wrote to the stations");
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

        JLabel triangle = StationDoors.part(window, "station.maxLengthMixed", JLabel.class);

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
        JLabel triangle = StationDoors.part(window, "station.maxLengthMixed", JLabel.class);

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
        List<JLabel> marks = Components.all(window, JLabel.class,
            l -> l.getIcon() == InfoMark.icon() && l.isShowing());

        assertTrue(marks.size() >= 4, "precondition: Station Settings shows " + marks.size() + " (i) marks");

        for (double scale : new double[] {1, 1.25})
        {
            Map<List<Integer>, List<String>> pictures = new LinkedHashMap<>();

            for (JLabel mark : marks)
            {
                java.awt.Point at = on(() -> SwingUtilities.convertPoint(mark, 0, 0, window));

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
    private static List<Integer> markPainted(JLabel mark, int x, int y, double scale)
    {
        int dx = (int) Math.floor(scale * x), dy = (int) Math.floor(scale * y);
        BufferedImage image = Pixels.on(null, (int) Math.ceil(scale * mark.getWidth()) + 2,
            (int) Math.ceil(scale * mark.getHeight()) + 2, g ->
            {
                // Device pixel 0 is the window's pixel floor(scale * x), so the mark keeps its quarter-pixel offset
                g.translate(-dx, -dy);
                g.scale(scale, scale);
                g.translate(x, y);
                g.clipRect(0, 0, mark.getWidth(), mark.getHeight());
                mark.paint(g);
            });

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
    private static int[] pixelsOf(Icon icon, double scale, boolean grayAfter)
    {
        int width = (int) Math.round(icon.getIconWidth() * scale), height = (int) Math.round(icon.getIconHeight() * scale);
        BufferedImage out = Pixels.on(null, width, height, g ->
        {
            g.scale(scale, scale);
            icon.paintIcon(null, g, 0, 0);
        });

        if (grayAfter)
        {
            Image gray = new ImageIcon(GrayFilter.createDisabledImage(out)).getImage();

            out = Pixels.on(null, width, height, g -> g.drawImage(gray, 0, 0, null));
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

        Components.run(() ->
        {
            session.stations().setPointProperty(three.get(0), "maxTrainLength", 10);
            session.stations().setPointProperty(three.get(1), "maxTrainLength", 20);
            session.stations().setAutoDestination(three.get(1), !session.stations().isAutoDestination(three.get(0)));

            for (TileKey each : three) session.stations().setPointProperty(each, "priority", null);
        });

        Map<TileKey, Object> lengths = read(three, "maxTrainLength");
        Map<TileKey, Boolean> chosen = new LinkedHashMap<>();

        for (TileKey each : three) chosen.put(each, Components.onTheEventThread(() -> session.stations().isAutoDestination(each)));

        StationSettingsWindow window = pick(three);

        assertEquals(StationDoors.text(window, "station.maxLength"), "", "lengths that differ show a value");
        assertTrue(StationDoors.shows(window, "station.maxLengthMixed"), "lengths that differ do not say so");

        assertTrue(StationDoors.shows(window, "station.fullAutonomyMixed"), "May choose this station does not say it differs");

        assertFalse(StationDoors.on(window, "station.fullAutonomy"), "a box they differ on is ticked");

        String before = HeldState.setup(session);

        StationDoors.typeAndEnter(window, "station.maxLength", "");

        assertEquals(HeldState.setup(session), before, "Enter on the blank they differ on wrote to the stations");

        StationDoors.withAdvanced(window);

        assertEquals(StationDoors.text(window, "station.priority"), "0", "a priority they share is not shown");
        assertFalse(StationDoors.shows(window, "station.priorityMixed"), "a priority they share is marked as differing");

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

        Components.run(() ->
        {
            for (TileKey each : two) session.stations().setPointProperty(each, "priority", null);
        });

        StationSettingsWindow window = pick(two);

        AbstractButton heading = StationDoors.part(window, "station.advanced", AbstractButton.class);
        String plain = I18n.t("autosetup.ui.stationSectionAdvanced");

        assertEquals(on(heading::getText), plain, "precondition: the heading of two stations with nothing under Advanced");

        Components.run(() ->
        {
            session.stations().setPointProperty(two.get(1), "priority", 3);
            panel.refresh();
        });

        Components.settle();
        StationDoors.current(window);

        assertEquals(on(heading::getText), plain + " *", "the heading where their priorities differ");

        StationDoors.withAdvanced(window);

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

        Components.run(() ->
        {
            session.stations().setAutoDestination(two.get(1), !session.stations().isAutoDestination(two.get(0)));

            for (String each : new String[] {"maxTrainLength", "priority"})
            {
                session.stations().setPointProperty(two.get(0), each, 1);
                session.stations().setPointProperty(two.get(1), each, 2);
            }
        });

        StationSettingsWindow window = pick(two);

        StationDoors.withAdvanced(window);

        for (String row : new String[] {"fullAutonomy", "maxLength", "priority"})
        {
            String tip = StationDoors.info(window, row);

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

        String opened = HeldState.setup(session);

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

        Components.run(() ->
        {
            session.stations().setPointProperty(homed, "home", train);

            for (TileKey each : three) session.stations().setWhichTrains(each, WhichTrains.ALL, Collections.singletonList(train));
        });
        gridOn(after, aSideOf(after), train);

        Components.settle();

        StationSettingsWindow alone = StationDoors.open(panel, homed);

        List<String> askedAlone = StationDoors.press(alone, "station.whichBlack", message -> Answering.pressAt(1));

        assertEquals(askedAlone.size(), 1, "precondition: one station's window asks nothing about its home: " + askedAlone);

        StationDoors.close(alone);

        StationSettingsWindow window = pick(three);

        List<String> asked = StationDoors.press(window, "station.whichBlack", message -> Answering.pressAt(1));

        assertEquals(asked, askedAlone, "several stations did not ask what one station asks");

        assertEquals(which(other), WhichTrains.BLACKLIST, "the station before the No did not change");

        assertEquals(which(homed), WhichTrains.ALL, "No did not keep the home's station as it was");

        assertEquals(which(after), WhichTrains.ALL, "the station after the No changed all the same");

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
        TilePorts.Side side = aSideOf(two.get(0));

        gridOn(two.get(0), side, train);

        StationSettingsWindow window = StationDoors.withAdvanced(pick(two));

        assertTrue(StationDoors.shows(window, "station.whichMixed"), "a grid on one station did not show the row mixed");
        assertTrue(on(() ->
        {
            JComponent mixed = Components.named(window, "station.whichMixed", JComponent.class);

            return new Rectangle(mixed.getParent().getSize()).contains(mixed.getBounds());
        }), "the row's triangle is out of sight");
        assertFalse(StationDoors.on(window, "station.whichAll"), "a grid on one station showed the row as All");
        assertFalse(StationDoors.shows(window, "station.which." + side.name() + ".stop"), "several stations showed lists per side");

        StationDoors.press(panel, "autonomy.pickStations");
        gridOn(two.get(1), side, train);

        StationSettingsWindow same = StationDoors.withAdvanced(pick(two));

        assertFalse(StationDoors.shows(same, "station.whichMixed"), "the same grid on both showed the row mixed");
        assertTrue(StationDoors.info(same, "which").contains(I18n.t("autosetup.ui.flyWhichBySide")),
            "the same grid on both is not said to be set per side");

        StationDoors.press(panel, "autonomy.pickStations");
        Components.run(() -> session.stations().setWhichTrains(two.get(1), side, true, WhichTrains.BLACKLIST, Collections.singletonList(train)));

        StationSettingsWindow apart = StationDoors.withAdvanced(pick(two));

        assertTrue(StationDoors.shows(apart, "station.whichMixed"), "grids one cell apart did not show the row mixed");

        // The same meaning in other data: a list kept under All is no difference
        StationDoors.press(panel, "autonomy.pickStations");
        gridOn(two.get(1), side, train);
        Components.run(() -> session.stations().setWhichTrains(two.get(0), side, false, WhichTrains.ALL, Collections.singletonList(train)));

        assertFalse(StationDoors.shows(StationDoors.withAdvanced(pick(two)), "station.whichMixed"), "grids that mean the same showed the row mixed");

        // Two pass-throughs differing only in stale Stop cells agree: a non-station's Stop column reads nothing
        Components.run(() ->
        {
            session.stations().setWhichTrains(two.get(0), side, false, WhichTrains.BLACKLIST, Collections.singletonList(train));
            for (TileKey each : two) session.stations().setStopsAndRunsThrough(each, false, true);

            assertEquals(session.stations().trainsRule(two.get(0)), session.stations().trainsRule(two.get(1)), "stale Stop cells told two pass-throughs apart");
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
        TilePorts.Side side = aSideOf(gridded);

        closeTheEditor();

        Components.run(() ->
        {
            for (TileKey each : three) session.stations().setWhichTrains(each, WhichTrains.ALL, Collections.singletonList(train));
        });
        gridOn(gridded, side, train);

        String grid = on(() -> session.stations().getPointProperty(gridded, Point.TRAINS_BY_SIDE).toString());

        openOn(PAGE);

        StationSettingsWindow window = StationDoors.withAdvanced(pick(three));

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
            assertEquals(which(each), WhichTrains.BLACKLIST, each + " did not take the choice");
        }

        assertEquals(StationDoors.said(window, "station.strip"),
            I18n.f("autosetup.ui.stationWhichKeptSides", on(() -> session.stations().describeTile(gridded))),
            "the strip does not say which station kept its grid");

        EditorWindow.cancel(editor);

        assertTrue(on(() -> new JSONObject(grid).similar(session.stations().getPointProperty(gridded, Point.TRAINS_BY_SIDE))),
            "Cancel did not put the grid back");

        for (TileKey each : three)
        {
            assertEquals(which(each), WhichTrains.ALL, "Cancel did not put " + each + "'s list back");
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
        TilePorts.Side side = aSideOf(gridded);

        Components.run(() ->
        {
            for (TileKey each : two) session.stations().setWhichTrains(each, WhichTrains.BLACKLIST, Collections.singletonList(train));
            session.stations().setWhichTrains(gridded, side, false, WhichTrains.WHITELIST, Collections.singletonList(train));
        });

        StationSettingsWindow window = StationDoors.withAdvanced(pick(two));

        StationDoors.press(window, "station.whichBlack", message -> Answering.pressAt(0));

        assertEquals(on(() -> session.stations().getWhichTrains(gridded, side, false)), WhichTrains.BLACKLIST,
            "a choice the one lists already read did not reach a grid's Stop cell");
    }

    private static WhichTrains which(TileKey station)
    {
        return on(() -> session.stations().getWhichTrains(station));
    }

    /** The first of the sides trains arrive at this station from. */
    private static TilePorts.Side aSideOf(TileKey station)
    {
        return on(() -> session.stations().arrivalSides(station).get(0));
    }

    /** One Run through cell of a station set apart: a whitelist of this train from this side. */
    private static void gridOn(TileKey station, TilePorts.Side side, String train)
    {
        Components.run(() ->
        {
            session.stations().setWhichTrains(station, side, true, WhichTrains.WHITELIST, Collections.singletonList(train));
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

        Components.run(() ->
        {
            session.stations().setAutoDestination(two.get(0), true);
            session.stations().setAutoDestination(two.get(1), false);
        });

        StationSettingsWindow window = pick(two);

        JLabel triangle = StationDoors.part(window, "station.fullAutonomyMixed", JLabel.class);

        assertTrue(on(triangle::isShowing), "nothing marks May choose this station, which they differ on");
        assertTrue(on(() -> triangle.getText() == null || triangle.getText().isEmpty()), "the mark still says "
            + on(triangle::getText));
        assertNotNull(on(triangle::getIcon), "the mark has no triangle");
        assertEquals(on(() -> painted(triangle.getIcon())), on(() -> painted(RowIcons.warning(16))),
            "the mark is not the warning triangle");
        assertEquals(on(triangle::getToolTipText), TooltipText.wrapped(I18n.t("autosetup.ui.stationMixedTip")),
            "hovering the triangle does not say they differ and each keeps its own");

        JLabel line = StationDoors.part(window, "station.several", JLabel.class);

        assertTrue(on(line::isShowing), "precondition: the line above is not showing");
        assertTrue(on(line::getText).contains("warning triangle") && !on(line::getText).contains("(mixed)"),
            "the line above does not point at the triangle: " + on(line::getText));
        assertEquals(on(line::getForeground), Color.BLACK, "the line above is not black");
        assertEquals(on(line::getFont), new Font("Segoe UI", Font.PLAIN, 14),
            "the line above is not the standard's regular text");
    }

    /** An icon's pixels, to tell one drawing from another. */
    private static List<Integer> painted(Icon icon)
    {
        return Arrays.stream(pixelsOf(icon, 1, false)).boxed().collect(Collectors.toList());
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

        openOn(far.getPage());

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

        Components.run(() ->
        {
            for (TileKey each : three) session.stations().setStopsAndRunsThrough(each, true, true);
        });

        StationSettingsWindow window = pick(three);

        StationDoors.pressAndWait(window, "station.stops", "station.runsThrough");

        assertEquals(read(three, "active"), sameFor(three, Boolean.FALSE), "unticking both boxes did not take every"
            + " station picked out of service");
        assertTrue(StationDoors.shows(window, "station.closedLine"), "the window does not say nothing can pass");

        StationDoors.pressAndWait(window, "station.stops", "station.runsThrough");

        assertEquals(read(three, "active"), sameFor(three, null), "ticking both boxes did not put every station back");
        assertFalse(StationDoors.shows(window, "station.closedLine"), "the window still says nothing can pass");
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

        Components.run(() ->
        {
            for (TileKey each : three) session.stations().setStopsAndRunsThrough(each, true, true);
        });
        StationDoors.undoPoint(editor);

        StationSettingsWindow window = pick(three);

        StationDoors.pressAndWait(window, "station.stops", "station.runsThrough");

        assertTrue(StationDoors.shows(window, "station.closedLine"), "precondition: the window does not say nothing can pass");

        StationDoors.undo(editor, window);

        assertEquals(read(three, "active"), sameFor(three, null), "precondition: the undo did not put them back");
        assertTrue(StationDoors.on(window, "station.stops") && StationDoors.on(window, "station.runsThrough"),
            "the window does not show the boxes the undo ticked");
        assertFalse(StationDoors.shows(window, "station.closedLine"), "the window still says nothing can pass after the undo");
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
        try
        {
            aRunHoldsTheSetup(true);

            StationSettingsWindow window = pick(stations(2));

            assertTrue(window.isReadOnly(), "several stations' window is not read-only during a run");

            assertFalse(StationDoors.live(window, "station.preset.TERMINUS"), "a preset is live during a run");

            String before = HeldState.setup(session);

            List<String> said = StationDoors.pressThoughGrayed(StationDoors.part(window, "station.preset.TERMINUS",
                AbstractButton.class));

            assertTrue(said.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)), "a press during a run did not say why: " + said);

            assertEquals(HeldState.setup(session), before, "a press during a run wrote to the stations");
        }
        finally
        {
            aRunHoldsTheSetup(false);
        }
    }

    // ------------------------------------------------------------------------------------------------------- helpers

    private static final String SETUP = "(the setup in memory)";

    private void openOn(String page)
    {
        editor = frozen.editorOn(page);
        panel = Components.onTheEventThread(() -> AutonomyPanel.in(editor));
    }

    /** The editor closed, and a new one on the setup as the class opened it. */
    private void startAgain() throws Exception
    {
        closeTheEditor();
        openTheEditor();
    }

    /** Two plain stations picked together, differing on each of these numbers (1 and 2). */
    private StationSettingsWindow pickDiffering(String... properties) throws Exception
    {
        List<TileKey> two = stations(2);

        Components.run(() ->
        {
            for (String each : properties)
            {
                session.stations().setPointProperty(two.get(0), each, 1);
                session.stations().setPointProperty(two.get(1), each, 2);
            }
        });

        return pick(two);
    }

    private StationSettingsWindow pick(List<TileKey> squares) throws Exception
    {
        return StationDoors.pickTogether(panel, squares);
    }

    /**
     * The same change, to several stations at once or one at a time: Parking, Running through off, a maximum length,
     * a priority and a speed; then Save, and every file the sandbox holds, with the setup read back.
     */
    private Map<String, String> saved(List<TileKey> squares, boolean together) throws Exception
    {
        startAgain();

        if (together) change(pick(squares));
        else for (TileKey each : squares) change(StationDoors.open(panel, each));

        AutonomySession reread = frozen.saveAndReadBack(editor);

        Map<String, String> out = new LinkedHashMap<>();

        out.put(SETUP, Components.onTheEventThread(() -> reread.edits().snapshotSetup().toString()));

        try (Stream<Path> walk = Files.walk(sandbox.getFolder().toPath()))
        {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile).sorted()::iterator)
            {
                out.put(sandbox.getFolder().toPath().relativize(file).toString(),
                    new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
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

        StationDoors.withAdvanced(window);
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

    /** A run holds the setup, or lets it go, as Staging does while it moves trains. */
    private static void aRunHoldsTheSetup(boolean holds)
    {
        Components.run(() -> Reflect.setRun(ui, "stagingFlowActive", holds));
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

    private static BufferedImage drawn(TileAnnotation annotation)
    {
        return Pixels.on(Color.WHITE, 60, 60, g -> annotation.paint(g, 60, 60));
    }

    private static Set<Integer> colorsIn(BufferedImage image)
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

    private static <T> T on(Callable<T> question)
    {
        return Components.onTheEventThread(question);
    }
}
