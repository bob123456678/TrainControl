package core;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.awt.Color;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JRootPane;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.traincontrol.automationui.TileAnnotation;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileAnnotation.Mark;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.model.ViewListener;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.AutonomyPanel;
import support.AutonomySessionFixture;
import support.Components;
import support.Diagrams;
import support.Pixels;
import support.Reflect;
import support.SetupPages;

/**
 * The track diagram and the autonomy editor draw the arrows trains may follow, and take the clicks that set them: the
 * whole chain, from a decision somebody made to the graph a train could run on (FR-136).  The session and layout folder
 * every claim starts from are built by `AutonomySessionFixture`.
 *
 * @author Adam
 */
public class testTheDiagramDrawsWhatTrainsMayDo extends AutonomySessionFixture
{
    /** The one road over a plain straight. */
    private static final RouteId ONLY_ROAD = new RouteId(0, 0);

    /** Where the editor remembers the view chosen in Show Directions. */
    private static final String REMEMBERED_VIEW = "autonomyEditorDirections";

    /** The road over a straight open both ways. */
    private static final Mark ONE_STRAIGHT = new Mark(Side.W, Side.E, Direction.BOTH);

    /**
     * A page left out grays the routing tools, Test a Path and Why Not Moving?, which test what trains may do there
     * (FR-105), and has no path type left to gray (FR-221).
     *
     * MUTATION: leave Test a Path live on a page left out, and this fails.
     */
    @Test
    public void testAPageLeftOutGreysTheRoutingTools() throws Exception
    {
        threeStationsInARow("FR-105");

        session.setPageExcluded("main", true);

        AutonomyEditorPanel panel = anEditorOn("main");

        Components.run(panel::refresh);

        for (String part : new String[] {"testButton", "whyButton"})
        {
            assertFalse(AutonomyPanel.<Component>part(panel, part).isEnabled(), part + " is live on a page left out of autonomy (FR-105)");
        }

        session.setPageExcluded("main", false);

        Components.run(panel::refresh);

        for (String part : new String[] {"testButton", "whyButton"})
        {
            assertTrue(AutonomyPanel.<Component>part(panel, part).isEnabled(), part + " stayed greyed with the page back in (FR-105)");
        }

        for (Field field : AutonomyEditorPanel.class.getDeclaredFields())
        {
            assertFalse(JRadioButton.class.isAssignableFrom(field.getType()), "the editor still has a"
                + " radio button, " + field.getName() + ": Path Type is retired (FR-221)");
        }
    }

    /**
     * A tooltip short enough for one line is not padded to the width a long one wraps at (MT-613); a long one still
     * wraps.
     *
     * MUTATION: set every tooltip at the wrapping width, and this fails.
     */
    @Test
    public void testAShortTooltipIsNotPaddedToTheWrappingWidth() throws Exception
    {
        String reason = I18n.t("autolayout.errorCannotEditWhileRunning");

        String shown = TooltipText.wrapped(reason);

        assertFalse(shown.contains("width"), "a tooltip of one short line was padded to the wrapping width (MT-613): "
            + shown);

        assertTrue(shown.contains(reason), "a short tooltip lost its text: " + shown);

        String sentence = I18n.t("autosetup.ui.tooltipNeedsLoaded");

        String longer = TooltipText.wrapped(sentence + "  " + sentence + "  " + sentence);

        int width = TooltipText.TOOLTIP_WIDTH;

        assertTrue(longer.contains("width: " + width + "px"), "a tooltip three sentences long no longer wraps: " + longer);
    }

    /**
     * A one-way run of plain track is drawn once on the track diagram, at its first square, as the editor draws it
     * (OB-321).  A run's direction is stored on every square of it.
     *
     * MUTATION: draw every square's arrows again, or none of the run's, and this fails.
     */
    @Test
    public void testAOneWayRunIsDrawnOnceOnTheDiagram() throws Exception
    {
        List<TileKey> run = aRunOfFourBetweenTwoStations("OB-321");

        TileKey leader = session.directions().runLeaders().get(run.get(0));

        assertTrue(session.directions().setOneWayRun(onMain(1, 1), onMain(6, 1)) > 0,
            "precondition: the run could not be made one-way");

        session.rebuild();

        Map<TileKey, TileAnnotation> drawn = session.directions().staticAnnotations(run, true, false);

        assertFalse(drawsNothing(drawn.get(leader)), "the run's first square draws nothing, so a"
            + " one-way run has no arrow on the diagram at all");

        for (TileKey square : run)
        {
            if (square.equals(leader)) continue;

            assertTrue(drawsNothing(drawn.get(square)), square + " draws its own arrows though it"
                + " says only what the run's first square says (OB-321)");
        }
    }

    /** Whether the diagram says nothing on a square. */
    private static boolean drawsNothing(TileAnnotation annotation)
    {
        return annotation == null || annotation.isBlank();
    }

    /**
     * A run whose squares say different things is brought to one, its narrowest (what a train finds), stored on every
     * square and drawn at its first square (OB-361), on the diagram and in the editor; the log says it once.
     *
     * MUTATION: leave a run's squares as stored, draw a square that follows its run, or draw the first square's own
     * direction.
     */
    @Test
    public void testARunThatSaysTwoThingsIsBroughtToWhatATrainFinds() throws Exception
    {
        List<TileKey> run = aRunOfFourBetweenTwoStations("OB-361 odd");

        TileKey leader = session.directions().runLeaders().get(run.get(0));

        assertTrue(session.directions().setOneWayRun(onMain(1, 1), onMain(6, 1)) > 0,
            "precondition: the run could not be made one-way");

        TileKey odd = onMain(4, 1);

        assertFalse(odd.equals(leader), "precondition: the square closed is the run's first");

        session.migration().takeSquaresBroughtToTheirArrows();

        // ONE SQUARE CLOSED ALONE, as no door of the editor does now but a file or an older version can
        session.directions().setDirection(odd, ONLY_ROAD, Direction.NONE);

        for (TileKey square : run)
        {
            assertEquals(session.getStore().getTileDirection(square, ONLY_ROAD), Direction.NONE, square + " is"
                + " stored otherwise than closed, in a run a closed square closes (OB-361)");
        }

        assertEquals(session.migration().getSquaresBroughtToTheirArrows().keySet(), Collections.singleton(leader), "the run"
            + " brought to one direction is not said once, under its first square: "
            + session.migration().getSquaresBroughtToTheirArrows());

        session.migration().takeSquaresBroughtToTheirArrows();
        session.rebuild();

        assertTrue(session.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "the run was said again by the next rebuild");

        Map<TileKey, TileAnnotation> drawn = session.directions().staticAnnotations(run, true, false);

        assertTrue(drawn.get(leader) != null && drawn.get(leader).getMarks().size() == 1
            && drawn.get(leader).getMarks().get(0).getDirection() == Direction.NONE, "the run's first square does not draw"
            + " the run closed, and a train can pass no square of it: " + (drawn.get(leader) == null ? null
                : drawn.get(leader).getMarks()));

        AutonomyEditorPanel panel = anEditorOn("main");

        for (TileKey square : run)
        {
            if (!square.equals(leader))
            {
                assertTrue(drawsNothing(drawn.get(square)), square + " draws its own arrows though"
                    + " it follows its run (OB-361)");
            }

            List<Mark> diagram = drawn.get(square) == null
                ? new ArrayList<Mark>() : drawn.get(square).getMarks();

            assertEquals(diagram, panel.annotationFor(square).getMarks(), square + " is drawn otherwise on the track diagram"
                + " than in the editor (OB-361)");
        }
    }

    /**
     * A one-way road turned and then put into a run gives the run no direction until the pages are read again; then the run
     * runs one way, and the log says it once (OB-721).
     *
     * MUTATION: in `AutonomySession.moveTiles`, leave `turned` alone, and the run is one way at once.
     */
    @Test
    public void testATurnedRoadGivesItsRunNoDirectionUntilThePagesAreRead() throws Exception
    {
        final List<TileKey> run = aRunOfFourBetweenTwoStations("OB-721");
        final RouteId road = ONLY_ROAD;
        final TileKey turned = onMain(3, 0), joins = onMain(3, 1);

        session.getStore().setTileDirection(turned, road, Direction.TOWARD_A);
        session.turnTiles(Collections.singletonMap(turned, 1));
        session.moveTile(turned, joins);
        for (TileKey square : run) assertEquals(session.getStore().getTileDirection(square, road),
            square.equals(joins) ? Direction.TOWARD_A : null, "stored of " + square);

        session.save();
        session.open(session.getPages());
        for (TileKey square : run) assertEquals(session.getStore().getTileDirection(square, road), Direction.TOWARD_A,
            "stored of " + square + " once the pages are read");
        assertEquals(session.migration().takeSquaresBroughtToTheirArrows().size(), 1, "said in the log");
    }

    /** A station at 1,1 and three straights from it, with nothing after them, in a configuration of this name: its page. */
    private LayoutDiagram aRunToTheEndOfTheTrack(String configuration) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 3, null, null);

        Diagrams.row(page, 1, 1, "FSSS", 64);
        page.setPageId("1");

        initialized(configuration, page);
        stationAt(1, 1);

        return page;
    }

    /**
     * A click on a run whose track simply stops sets every square of it, the last one too, as a boundary (OB-361).
     *
     * MUTATION: leave the square beside the end of the track out again, and this fails.
     */
    @Test
    public void testARunToTheEndOfTheTrackIsSetToItsEnd() throws Exception
    {
        aRunToTheEndOfTheTrack("OB-361 end of the track");

        TileKey leader = session.directions().runLeaders().get(onMain(3, 1));

        assertNotNull(leader, "precondition: the straights are not a run");

        assertEquals(session.directions().runs().get(leader).getTiles().size(), 3, "precondition: the three straights are not one run");

        session.migration().takeSquaresBroughtToTheirArrows();

        assertTrue(session.directions().setRunDirection(leader, ONLY_ROAD, Direction.TOWARD_A) > 0, "precondition: the run"
            + " could not be made one way");

        for (TileKey square : session.directions().runs().get(leader).getTiles())
        {
            assertNotNull(session.getStore().getTileDirection(square, ONLY_ROAD), square + " of the run clicked one"
                + " way was left both ways");
        }

        assertTrue(session.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "the click left its run for the correction to"
            + " bring into line");
    }

    /**
     * Track laid on a blank square beside a one-way run takes the run's direction and is saved with the edit.  The
     * store holds nothing about the blank square, so the drop is done as the editor does it (tile placed,
     * `forgetTiles`, a save when that says something changed).
     *
     * MUTATION: answer only what the store forgot again.
     */
    @Test
    public void testTrackLaidBesideAOneWayRunIsSavedWithTheEdit() throws Exception
    {
        LayoutDiagram page = aRunToTheEndOfTheTrack("RSA75-C1");

        TileKey leader = session.directions().runLeaders().get(onMain(3, 1));

        assertTrue(session.directions().setRunDirection(leader, ONLY_ROAD, Direction.TOWARD_A) > 0, "precondition: the run"
            + " could not be made one way");

        session.save();

        TileKey laid = onMain(5, 1);

        Diagrams.straight(page, 5, 1);

        if (session.forgetTiles(Arrays.asList(laid))) session.saveQuietly();

        assertNotNull(session.getStore().getTileDirection(laid, ONLY_ROAD), "precondition: the straight laid did"
            + " not take its run's direction");

        AutonomySession reopened = reopenedOn(page);

        assertNotNull(reopened.getStore().getTileDirection(laid, ONLY_ROAD), "the straight laid beside the one-way"
            + " run took the run's direction in memory and was not saved with the edit (RSA75-C1)");

        assertTrue(reopened.migration().getSquaresBroughtToTheirArrows().isEmpty(), "the next open logged the track just laid as a"
            + " correction (RSA75-C1): " + reopened.migration().getSquaresBroughtToTheirArrows());
    }

    /**
     * A run whose squares point opposite ways, so no train can pass it, is left as it is and is a warning about the
     * run, naming its squares (OB-361); a click on its arrow sets one way for all of it, and the warning goes.
     *
     * MUTATION: say nothing, or close the run, or name another square, and this fails.
     */
    @Test
    public void testARunPointingOppositeWaysIsAWarning() throws Exception
    {
        List<TileKey> run = aRunOfFourBetweenTwoStations("OB-361 opposite");

        TileKey leader = session.directions().runLeaders().get(run.get(0));

        TileKey west = onMain(2, 1);
        TileKey east = onMain(5, 1);

        // ONE END ONE WAY, THE OTHER THE OTHER, as no door of the editor does but a file or an older version can
        session.directions().setDirection(west, ONLY_ROAD, Direction.TOWARD_A);
        session.directions().setDirection(east, ONLY_ROAD, Direction.TOWARD_B);

        assertEquals(session.getStore().getTileDirection(east, ONLY_ROAD), Direction.TOWARD_B, "the run pointing"
            + " opposite ways was not left as it is");
        assertNotEquals(session.getStore().getTileDirection(west, ONLY_ROAD), Direction.NONE, "the run pointing"
            + " opposite ways was closed");

        AutonomyChecks.Finding said = findingFor("autosetup.ui.checkRunPointsOppositeWays");

        assertNotNull(said, "a run no train can pass, its squares pointing opposite ways, is not a warning: "
            + session.checks().check());

        assertEquals(said.getSeverity(), AutonomyChecks.Severity.WARNING, "graded");

        assertEquals(said.getTile(), leader, "the warning is not about the run's first square, where its arrow is");

        assertEquals(new LinkedHashSet<>(said.getRelated()), new LinkedHashSet<>(run), "the warning does not name the"
            + " run's squares, so a click on it cannot outline the run");

        session.directions().setRunDirection(leader, ONLY_ROAD, Direction.TOWARD_A);

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            assertNotEquals(finding.getMessageKey(), "autosetup.ui.checkRunPointsOppositeWays", "the warning stayed after"
                + " the run was set one way");
        }
    }

    /**
     * The track diagram draws the restrictions, the directions trains may run, or both, each its own choice (FR-110,
     * MT-675).  The station ingress arrows follow the restrictions.
     *
     * MUTATION: draw the green without its option, drop it with it, draw the red without its option, or draw nothing
     * with the green alone, and this fails.
     */
    @Test
    public void testTheGreenArrowsAreDrawnWhenAskedFor() throws Exception
    {
        List<TileKey> run = aRunOfFourBetweenTwoStations("FR-110");

        TileKey leader = session.directions().runLeaders().get(run.get(0));

        TileAnnotation restrictions = session.directions().staticAnnotationFor(leader, true);

        assertNotNull(restrictions, "precondition: an open run's first square says nothing with the arrows on");

        assertEquals(session.directions().staticAnnotations(run, true, false).get(leader), restrictions, "without the option, the run's"
            + " first square is drawn otherwise than with the restrictions alone");

        assertEquals(session.directions().staticAnnotations(run, true, true).get(leader),
            session.directions().staticAnnotationFor(leader, true).withAllowedDirections(), "with the option, the run's first square"
            + " is not drawn with the green arrows (FR-110)");

        // THE GREEN ALONE: drawn, with no red and no ingress arrows (MT-675)
        assertEquals(session.directions().staticAnnotations(run, false, true).get(leader),
            session.directions().staticAnnotationFor(leader, true, false).withAllowedDirections().withoutRestrictions(), "with only the"
            + " allowed directions chosen, the run's first square is not drawn in green alone (MT-675)");

        assertNull(session.directions().staticAnnotations(run, false, false).get(leader), "with neither chosen, the run's first square"
            + " is drawn anyway");
    }

    /** These roads as the track diagram draws them: only what is shut. */
    private static TileAnnotation onTheDiagram(Mark... roads)
    {
        return drawing(true, roads);
    }

    /** These roads as the autonomy editor draws them, open and shut. */
    private static TileAnnotation inTheEditor(Mark... roads)
    {
        return drawing(false, roads);
    }

    /** An annotation of these roads and nothing else. */
    private static TileAnnotation drawing(boolean blockedOnly, Mark... roads)
    {
        return new TileAnnotation(Arrays.asList(roads), -1, false, null, false, false, false, null, blockedOnly, null);
    }

    /**
     * The green arrows are a light green with a dark green edge, on the track diagram and in the autonomy editor alike,
     * not the signals' green (MT-675).
     *
     * MUTATION: drop the edge, or paint either surface another green, and this fails.
     */
    @Test
    public void testTheGreenArrowsAreLightGreenWithADarkEdge() throws Exception
    {
        Color lightGreen = (Color) privateConstant(TileAnnotation.class, "ONE_WAY");
        Color darkGreen = (Color) privateConstant(TileAnnotation.class, "ONE_WAY_EDGE");

        TileAnnotation diagram = onTheDiagram(ONE_STRAIGHT).withAllowedDirections();
        TileAnnotation editor = inTheEditor(ONE_STRAIGHT);

        for (TileAnnotation annotation : Arrays.asList(diagram, editor))
        {
            String which = annotation == diagram ? "the track diagram's" : "the autonomy editor's";

            assertTrue(pixelsOf(annotation, lightGreen) > 0, which + " green arrows are not the light green");

            assertTrue(pixelsOf(annotation, darkGreen) > 0, which + " green arrows have no dark green edge");

            assertEquals(pixelsOf(annotation, new Color(0, 255, 0)), 0, which + " green arrows are the signals' green");
        }
    }

    /**
     * Every arrow sits on its rail: a Y's toe arrow as wide each side of the toe, a straight's as tall above as below
     * (lit pixels of a 30-pixel tile 9 to 20) - "your down arrow on the Y may still be slightly off center".  An
     * outline rounded to the pixel grid hangs half a pixel right and down (9 to 21).
     *
     * MUTATION: stroke an arrow's outline on the pixel grid again, or anchor the arrows half a pixel over.
     */
    @Test
    public void testTheArrowsSitOnTheArtsCentreLine()
    {
        Mark[] intoTheToe = {new Mark(Side.W, Side.S, Direction.TOWARD_B), new Mark(Side.E, Side.S, Direction.TOWARD_B)};
        Mark[] outOfTheToe = {new Mark(Side.W, Side.S, Direction.TOWARD_A), new Mark(Side.E, Side.S, Direction.TOWARD_A)};
        Mark east = new Mark(Side.W, Side.E, Direction.TOWARD_B);

        assertCentred(onTheDiagram(intoTheToe).withAllowedDirections().withoutRestrictions(), true, "a Y's green toe arrow");

        assertCentred(onTheDiagram(outOfTheToe), true, "a Y's red toe arrow");

        assertCentred(onTheDiagram(east).withAllowedDirections().withoutRestrictions(), false, "a straight's green arrow");

        assertCentred(onTheDiagram(east), false,
            "a straight's red arrow");
    }

    /** A private constant of a class, read by reflection so a claim asks the program's rule instead of restating it. */
    private static Object privateConstant(Class<?> owner, String name) throws Exception
    {
        return Reflect.get(owner, null, name);
    }

    /** Asserts an annotation's lit pixels on a 30-pixel tile run from 9 to 20 across its rail, about 15.0. */
    private static void assertCentred(TileAnnotation annotation, boolean columns, String which)
    {
        Rectangle lit = Pixels.bounds(paintedOnBlack(annotation, 30), rgb -> (rgb & 0xFFFFFF) != 0);

        assertNotNull(lit, "precondition: nothing was painted where the arrow should be");

        int first = columns ? lit.x : lit.y;
        int last = first + (columns ? lit.width : lit.height) - 1;

        assertEquals(first + "-" + last, "9-20", which + " is not centred on its rail - " + (columns ? "columns" : "rows")
            + " " + first + " to " + last + " of a 30-pixel tile, whose rail is at 15.0");
    }

    /** An annotation painted on black, on a square of this size. */
    private static BufferedImage paintedOnBlack(TileAnnotation annotation, int size)
    {
        return Pixels.on(Color.BLACK, size, size, g -> annotation.paint(g, size, size, false));
    }

    /** Whether a color is one of the annotation's green arrows. */
    private static boolean isGreen(Color c)
    {
        return c.getGreen() > 150 && c.getRed() < 120 && c.getBlue() < 140;
    }

    /** How many pixels of exactly this color an annotation paints on black. */
    private static int pixelsOf(TileAnnotation annotation, Color colour)
    {
        return Pixels.count(paintedOnBlack(annotation, 48), rgb -> (rgb & 0xFFFFFF) == (colour.getRGB() & 0xFFFFFF));
    }

    /**
     * The green arrows are painted on an annotation that draws the restrictions, with no wash under them, which the
     * restrictions do not have either (FR-110).
     *
     * MUTATION: skip the open sides whatever the option, or wash the square with them, and this fails.
     */
    @Test
    public void testTheGreenArrowsArePaintedWithoutAWash()
    {
        int[] restrictions = greenAndCorner(onTheDiagram(ONE_STRAIGHT));
        int[] green = greenAndCorner(onTheDiagram(ONE_STRAIGHT).withAllowedDirections());

        assertEquals(restrictions[0], 0, "precondition: the restrictions alone paint green on open track");

        assertTrue(green[0] > 0, "asked for the green arrows, an open straight paints none (FR-110)");

        assertEquals(green[1], Color.BLACK.getRGB(), "the green arrows came with a wash over the square");
    }

    /**
     * Allowed only paints the directions trains may run and none of the shut ones ("add 'allowed only' to the autonomy
     * editor").
     *
     * MUTATION: draw the shut sides under Allowed only, and this fails.
     */
    @Test
    public void testAllowedOnlyPaintsTheGreenAndNoneOfTheRed()
    {
        Mark oneWay = new Mark(Side.W, Side.E, Direction.TOWARD_B);

        int[] all = greenAndRed(inTheEditor(oneWay));
        int[] allowed = greenAndRed(inTheEditor(oneWay).withoutRestrictions());

        assertTrue(all[0] > 0 && all[1] > 0, "precondition: Show All does not paint a one-way square green and red");

        assertTrue(allowed[0] > 0, "Allowed only paints no green arrow on a one-way square");

        assertEquals(allowed[1], 0, "Allowed only paints the shut side's red arrow");
    }

    /**
     * Runs a claim that sets one of the application's preferences, then puts it back as it was found, unset included: a
     * test may read the user's settings, not decide them.
     */
    private static void keepingThePreference(String key, PreferenceClaim claim) throws Exception
    {
        Preferences prefs = TrainControlUI.getPrefs();
        String was = prefs.get(key, null);

        try
        {
            claim.with(prefs);
        }
        finally
        {
            if (was == null) prefs.remove(key);
            else prefs.put(key, was);
        }
    }

    /** What is claimed while a preference is the test's. */
    private interface PreferenceClaim
    {
        void with(Preferences prefs) throws Exception;
    }

    /**
     * The autonomy editor offers Allowed only right after Restrictions only, draws a one-way square under it in green
     * alone, and remembers it; a view remembered before it was added opens as it did, since the box is remembered by
     * what a view means, not by its place.
     *
     * MUTATION: remember the box by its place, or leave Allowed only drawing the red, and this fails.
     */
    @Test
    public void testTheEditorOffersAllowedOnlyAndRemembersEachViewByItsMeaning() throws Exception
    {
        threeStationsInARow("Allowed only");

        final TileKey straight = onMain(2, 1);

        session.directions().setDirection(straight, ONLY_ROAD, Direction.TOWARD_B);
        session.rebuild();

        keepingThePreference(REMEMBERED_VIEW, prefs ->
        {
            String[][] remembered = {{"2", "autosetup.ui.directionsNone"}, {"3", "autosetup.ui.directionsArrivals"},
                {"1", "autosetup.ui.directionsRestrictions"}, {"0", "autosetup.ui.directionsAll"}};

            for (String[] view : remembered)
            {
                prefs.putInt(REMEMBERED_VIEW, Integer.parseInt(view[0]));

                assertEquals(anEditorOn("main").getShowDirections().getSelectedItem(), I18n.t(view[1]),
                    "a view remembered as " + view[0] + " before Allowed only was added opens as another");
            }

            final AutonomyEditorPanel panel = anEditorOn("main");

            final JComboBox<String> box = panel.getShowDirections();

            assertEquals(box.getItemAt(1), I18n.t("autosetup.ui.directionsRestrictions"),
                "precondition: Restrictions only is not the second view");

            assertEquals(box.getItemAt(2), I18n.t("autosetup.ui.directionsAllowed"), "the editor"
                + " does not offer Allowed only right after Restrictions only");

            final TileAnnotation[] drawn = new TileAnnotation[2];

            Components.run(() ->
            {
                box.setSelectedItem(I18n.t("autosetup.ui.directionsAll"));
                drawn[0] = panel.annotationFor(straight);

                box.setSelectedItem(I18n.t("autosetup.ui.directionsAllowed"));
                drawn[1] = panel.annotationFor(straight);
            });

            assertTrue(greenAndRed(drawn[0])[1] > 0, "precondition: under Show All the one-way square has no red arrow");

            int[] allowed = greenAndRed(drawn[1]);

            assertTrue(allowed[0] > 0 && allowed[1] == 0, "under Allowed only the one-way square is not drawn in green"
                + " alone: green " + allowed[0] + ", red " + allowed[1]);

            assertTrue(panel.isShowingDirections(),
                "Allowed only is not counted as showing directions, so the editor draws no arrows under it");

            assertEquals(prefs.getInt(REMEMBERED_VIEW, -1),
                (int) (Integer) privateConstant(AutonomyEditorPanel.class, "VIEW_ALLOWED"),
                "Allowed only is not remembered by its own value");

            assertEquals(anEditorOn("main").getShowDirections().getSelectedItem(),
                I18n.t("autosetup.ui.directionsAllowed"), "Allowed only does not open again");
        });
    }

    /**
     * The editor's Station Arrivals view marks no way in at a station with nothing barred, as every other view (D488
     * A); with a side barred it marks every side, and the station still offers every side under May arrive from.
     *
     * MUTATION: have the editor's Arrivals view mark every way in of every station again, and this fails.
     */
    @Test
    public void testTheArrivalsViewMarksNoWayInWhereNothingIsBarred() throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();
        final TileKey station = onMain(3, 1);

        namedStationInSession(station, "Platform");
        session.rebuild();

        final List<Side> ways = session.stations().arrivalSides(station);

        assertTrue(ways.size() > 1, "precondition: the station has fewer than two ways in");

        keepingThePreference(REMEMBERED_VIEW, prefs ->
        {
            final List<List<TileAnnotation.Arrival>> drawn = new ArrayList<>();

            for (Set<Side> barred : Arrays.asList(EnumSet.noneOf(Side.class), EnumSet.of(ways.get(0))))
            {
                session.stations().setBarredArrivals(station, barred);

                Components.run(() ->
                {
                    panel.getShowDirections().setSelectedItem(I18n.t("autosetup.ui.directionsArrivals"));
                    drawn.add(panel.annotationFor(station).getArrivals());
                });
            }

            assertEquals(drawn.get(0), new ArrayList<TileAnnotation.Arrival>(), "the editor's Station Arrivals view"
                + " marks the ways into a station with nothing barred - Adam's ruling D488 A: no arrival arrows at a"
                + " station with nothing barred, like every other view");

            assertEquals(drawn.get(1).size(), ways.size(), "control: with a side barred the Arrivals view does not mark"
                + " every way in");

            assertEquals(session.stations().arrivalSides(station), ways, "the station no longer offers every side to bar");
        });
    }

    /** An annotation painted on black: how many of its pixels are green, and how many red. */
    private static int[] greenAndRed(TileAnnotation annotation)
    {
        BufferedImage shot = paintedOnBlack(annotation, 48);

        return new int[] {Pixels.count(shot, rgb -> isGreen(new Color(rgb))), Pixels.count(shot, rgb ->
        {
            Color c = new Color(rgb);

            return c.getRed() > 150 && c.getGreen() < 80 && c.getBlue() < 80;
        })};
    }

    /**
     * A Y's arrows lie along its track (MT-676): the toe's straight out of the square, and each leg's along the chord
     * from the toe, as on a curve, so the two legs mirror each other.
     *
     * MUTATION: aim a Y's arrows from one point of the square again, and this fails.
     */
    @Test
    public void testAYsArrowsLieAlongItsTrack() throws Exception
    {
        TileAnnotation y = inTheEditor(new Mark(Side.W, Side.S, Direction.BOTH), new Mark(Side.E, Side.S, Direction.BOTH));

        double[] toe = headingOf(y, Side.S);
        double[] west = headingOf(y, Side.W);
        double[] east = headingOf(y, Side.E);

        assertTrue(Math.abs(toe[0]) < 1e-9 && toe[1] > 0, "the arrow at a Y's toe does not point straight out of the"
            + " square (MT-676): " + Arrays.toString(toe));

        assertTrue(west[0] < 0 && west[1] < 0 && Math.abs(Math.abs(west[0]) - Math.abs(west[1])) <= 2, "the arrow on a"
            + " Y's west leg does not lie along the chord from the toe, as on a curve (MT-676): " + Arrays.toString(west));

        assertTrue(Math.abs(east[0] + west[0]) <= 1 && Math.abs(east[1] - west[1]) <= 1, "the arrows on a Y's two legs do"
            + " not mirror each other (MT-676): west " + Arrays.toString(west) + ", east " + Arrays.toString(east));
    }

    /** Which way an annotation aims its arrow at a side, on a 48-pixel square. */
    private static double[] headingOf(TileAnnotation annotation, Side side) throws Exception
    {
        return Reflect.call(TileAnnotation.class, annotation, "heading", side, 48, 48);
    }

    /** An annotation painted on black: how many of its pixels are green, and the color of its corner. */
    private static int[] greenAndCorner(TileAnnotation annotation)
    {
        BufferedImage shot = paintedOnBlack(annotation, 48);

        return new int[] {Pixels.count(shot, rgb -> isGreen(new Color(rgb))), shot.getRGB(1, 1)};
    }

    /**
     * Allow Every Path opens both ways every square whose setting shuts a move (one-way track, closed track, and a
     * switch still at its base-to-forks default) and says how many squares (FR-108).
     *
     * MUTATION: leave any of the three out of the count or the opening, and this fails.
     */
    @Test
    public void testAllowEveryPathOpensWhatTheSettingShuts() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 7, 5, null, null);

        Diagrams.straight(page, 2, 1);
        Diagrams.straight(page, 4, 1);
        Diagrams.put(page, componentType.SWITCH_LEFT, 2, 3, 0, 1, 1);
        page.setPageId("1");

        initialized("FR-108", page);

        TileKey oneWay = onMain(2, 1);
        TileKey closed = onMain(4, 1);
        TileKey turnout = onMain(2, 3);

        session.directions().setDirection(oneWay, ONLY_ROAD, Direction.TOWARD_B);
        session.directions().setDirection(closed, ONLY_ROAD, Direction.NONE);
        session.rebuild();

        Map<TileKey, List<RouteId>> shut = session.directions().routesNotOpenBothWays();

        assertEquals(new HashSet<>(shut.keySet()), new HashSet<>(Arrays.asList(oneWay, closed,
            turnout)), "Allow Every Path does not count exactly the one-way, the closed and the defaulted switch's squares");

        assertEquals(session.directions().allowEveryPath(), 3, "Allow Every Path does not say it opened the three squares");

        for (TileKey square : Arrays.asList(oneWay, closed, turnout))
        {
            for (RouteId route : session.getGraph().getRoutes(square).keySet())
            {
                assertEquals(session.getGraph().getDirection(square, route), Direction.BOTH, square + "'s road " + route
                    + " is not open both ways after Allow Every Path");
            }
        }

        assertTrue(session.directions().routesNotOpenBothWays().isEmpty(), "after Allow Every Path, some square still counts as shut: "
            + session.directions().routesNotOpenBothWays());
    }

    /**
     * A turnout with no address is opened only as far as its blades let a train through (FR-108): at its default, or
     * set to run the one way its blades do, it is not counted; closed, it is counted; opened, it runs the one way the
     * hardware does, into its toe.
     *
     * MUTATION: count a road only the hardware restricts, or leave a closed one out, and this fails.
     */
    @Test
    public void testAllowEveryPathLeavesAPermanentTurnoutAsItsBladesRun() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 5, 5, null, null);

        Diagrams.put(page, componentType.CUSTOM_PERM_LEFT, 2, 2, 0, 0, 0);
        page.setPageId("1");

        initialized("FR-108 permanent", page);

        TileKey turnout = onMain(2, 2);

        assertFalse(session.directions().routesNotOpenBothWays().containsKey(turnout), "a turnout with no address, at its default, is"
            + " counted as shut, though nothing a setting does opens it further");

        RouteId road = session.getGraph().getRoutes(turnout).keySet().iterator().next();

        Route route = session.getGraph().getRoutes(turnout).get(road);

        assertTrue(route.getA() == Side.S || route.getB() == Side.S, "precondition: the turnout's road does not end at its"
            + " toe, the south side");

        Side fork = route.other(Side.S);

        // SET TO RUN THE WAY ITS BLADES DO, which is not "both ways" and shuts nothing
        session.directions().setDirection(turnout, road, route.getA() == Side.S ? Direction.TOWARD_A : Direction.TOWARD_B);
        session.rebuild();

        assertFalse(session.directions().routesNotOpenBothWays().containsKey(turnout), "a turnout with no address, set to run into its"
            + " toe as its blades do, is counted as shut, though it refuses nothing a train could do");

        session.directions().setDirection(turnout, road, Direction.NONE);
        session.rebuild();

        // CLOSED AT ITS TOE, so both its roads (OB-351): a road shut shuts the arm it leaves by, and every road leaves
        // by the toe, whose arrow is the whole of what the square says
        assertEquals(session.directions().routesNotOpenBothWays().get(turnout), new ArrayList<>(session.getGraph().getRoutes(turnout)
            .keySet()), "a turnout with no address, closed, is not counted as shut on both its roads");

        assertEquals(session.directions().allowEveryPath(), 1, "Allow Every Path does not say it opened the closed turnout");

        assertTrue(leavesBy(turnout, fork, Side.S), "opened, the turnout does not let a train run into its toe");

        assertFalse(leavesBy(turnout, Side.S, fork), "opened, the turnout lets a train out through blades it cannot throw");
    }

    /** Whether a train that entered a square by one side may leave it by another. */
    private boolean leavesBy(TileKey tile, Side entry, Side exit)
    {
        for (TileGraph.Exit leaving : session.getGraph().exits(tile, entry))
        {
            if (leaving.getSide() == exit) return true;
        }

        return false;
    }

    /** Stations at 1,1 and 6,1 with four straights between them, in a configuration of this name: the straights. */
    private List<TileKey> aRunOfFourBetweenTwoStations(String configuration) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 3, null, null);

        Diagrams.row(page, 1, 1, "FSSSSF", 64, 65);
        page.setPageId("1");

        initialized(configuration, page);

        stationAt(1, 1);
        stationAt(6, 1);

        List<TileKey> run = new ArrayList<>();

        for (int x = 2; x <= 5; x++) run.add(onMain(x, 1));

        TileKey leader = session.directions().runLeaders().get(run.get(0));

        assertNotNull(leader, "precondition: the straights are not a run");

        assertEquals(new LinkedHashSet<>(session.directions().runs().get(leader).getTiles()), new LinkedHashSet<>(run),
            "precondition: the four straights are not one run");

        return run;
    }

    /**
     * A plain square marked out of service draws its cross while trains are running, not only while editing: the
     * running diagram badges a square only when worth it, but a plain sensor switched off must get the cross, as it
     * says "nothing may pass here".
     *
     * MUTATION: dropping the `|| shut` term from `worthABadge` fails this and nothing else.
     */
    @Test
    public void testAShutPlainSquareDrawsItsCrossOnTheRunningDiagram() throws Exception
    {
        LayoutDiagram page = SetupPages.deadEndRun(null);

        session.open(Arrays.asList(page));

        activeConfiguration("Shut");

        // The MIDDLE sensor is neither a station nor anywhere trains turn around, so only being switched off can earn it
        // a badge.
        TileKey plain = onMain(4, 1);

        session.rebuild();

        TileAnnotation open = session.directions().staticAnnotationFor(plain);

        assertTrue(open == null || open.getBadge() == null,
            "control: an ordinary plain sensor already carries a badge on the running diagram, so "
            + "this fixture cannot show what switching one off adds.  Got: " + open);

        session.stations().setPointProperty(plain, "active", Boolean.FALSE);

        session.rebuild();

        TileAnnotation shut = session.directions().staticAnnotationFor(plain);

        assertNotNull(shut, "a square switched off is described as nothing at all on the running "
            + "diagram, so it draws exactly like one in use");

        assertNotNull(shut.getBadge(),
            "a square switched off earns no badge on the running diagram, so the cross the editor "
            + "draws for it disappears the moment autonomy starts");

        assertTrue(shut.getBadge().isImpassable(),
            "the badge for a square nothing may use does not say so, so it draws as an ordinary "
            + "point rather than as a cross");
    }

    /**
     * And the running graph is told, so trains do not drive through it: the editor's **Out of service** writes `active`
     * and nothing else, so the builder must not drop that property for a non-station, and `Layout.isPathClear` needs
     * the flag to refuse a path through an inactive point.
     *
     * MUTATION: putting back `if ("active".equals(key) && !point.isStation()) continue;`.
     */
    @Test
    public void testAShutPlainSquareReachesTheRunningGraph() throws Exception
    {
        LayoutDiagram page = SetupPages.deadEndRun(null);

        session.open(Arrays.asList(page));

        activeConfiguration("ShutBuild");

        TileKey plain = onMain(4, 1);

        session.rebuild();

        // THE CONTROL, ASKED OF THE COPIES: the names in the built configuration are the emitted COPY names, not the
        // BASE name `pointNameForTile` gives.  It catches a fixture that ships the square already inactive, which would
        // make the whole test vacuous.
        List<String> beforeAnything =
            session.stations().pointNamesFor(session.stations().pointNameForTile(plain));

        assertFalse(beforeAnything.isEmpty(), "the square emitted no Points to begin with");

        for (String copy : beforeAnything)
        {
            assertFalse(inactivePointNames().contains(copy),
                "control: " + copy + " is already inactive in the built graph before anything switched "
                + "it off, so this fixture cannot show the flag arriving");
        }

        session.stations().setPointProperty(plain, "active", Boolean.FALSE);

        session.rebuild();

        String name = session.stations().pointNameForTile(plain);

        assertNotNull(name, "the square stopped being a Point when it was switched off");

        // EVERY COPY OF IT, not just one: a square with track on both sides is emitted once per arrival side, and a
        // train barred from one side and admitted from the other is a square half switched off, which neither the menu
        // nor the cross can express.
        List<String> copies = session.stations().pointNamesFor(name);

        // TWO, not one: a fixture that emits one satisfies the loop below while testing nothing it is written for.
        assertTrue(copies.size() >= 2,
            "precondition: this needs a square that became several Points, and it got " + copies.size()
            + " - " + copies);

        for (String copy : copies)
        {
            assertTrue(inactivePointNames().contains(copy),
                "a plain square switched off is built as an ACTIVE point (" + copy + "), so the "
                + "runtime never learns about it and trains carry on running through the square the "
                + "editor draws a cross on.  Inactive points in the build: "
                + inactivePointNames());
        }
    }

    /** The names of the points the built configuration marks inactive; empty when nothing is switched off. */
    private List<String> inactivePointNames() throws Exception
    {
        List<String> out = new ArrayList<>();

        for (JSONObject point : pointsOf(new JSONObject(session.buildConfigurationForInspection())))
        {
            if (point.has("active") && !point.optBoolean("active", true)) out.add(point.getString("name"));
        }

        return out;
    }

    /**
     * A road the operator has shut draws no arrow, even where the blades would have one: `directionMarks` must not
     * override the authored answer merely because it is not `NONE`.  On a permanent turnout every route is directed at
     * the toe, so `TOWARD_A` permits only an entry the blades refuse: nothing passes, and no arrow may point at the
     * toe.
     *
     * MUTATION: drop the `isPassable` branch from `directionMarks`; make `isPassable` answer true for everything.
     */
    @Test
    public void testAShutRouteDrawsNoArrow() throws IOException
    {
        session.open(Arrays.asList(permanentTurnout()));

        TileKey toe = onMain(3, 1);

        Map<RouteId, Route> routes =
            session.directions().getRoutes(toe);

        assertFalse(routes.isEmpty(), "the fixture gave the permanent turnout no routes at all");

        for (Map.Entry<RouteId, Route> entry
            : routes.entrySet())
        {
            Route route = entry.getValue();

            assertNotNull(route.getDirectedToward(),
                "precondition: this tile's routes should be directed at the toe, and nothing below is"
                + " about a permanent turnout if they are not");

            // THE ANSWER THAT PERMITS ONLY THE ENTRY THE BLADES REFUSE: a closure, not a direction.  Travel TOWARD A
            // means entering at B, which `isTraversableFrom` allows only when the route is directed at A; so the shut
            // answer names the side the route is NOT directed at.
            Direction shut = route.getDirectedToward() == route.getA() ? Direction.TOWARD_B
                : Direction.TOWARD_A;

            session.directions().setDirection(toe, entry.getKey(), shut);
        }

        for (Mark mark : session.directions().directionMarks(toe))
        {
            assertEquals(mark.getDirection(), Direction.NONE,
                "the diagram draws an arrow along a road the operator has shut: the answer stored"
                + " permits only an entry the blades refuse, so no train can pass either way, and the"
                + " arrow says trains run toward the toe");
        }

        // AND THE DEFAULT STILL DRAWS THE ONE ROAD THERE IS: a rule that drew nothing for these tiles would take away
        // the arrow that says which way the turnout can be used at all.
        for (Map.Entry<RouteId, Route> entry
            : routes.entrySet())
        {
            session.directions().setDirection(toe, entry.getKey(), Direction.BOTH);
        }

        // A MARK PER ROAD, which is what keeps the loop below from running over nothing (FR-136)
        assertEquals(session.directions().directionMarks(toe).size(), routes.size(),
            "the turnout is open in the direction the blades allow, and the diagram draws no mark for its roads");

        for (Mark mark : session.directions().directionMarks(toe))
        {
            assertNotEquals(mark.getDirection(), Direction.NONE,
                "the turnout is open in the direction the blades allow, and the diagram draws nothing");
        }
    }

    /** A run of track with a permanently-set turnout at its far end: no address, trailing moves only. */
    private LayoutDiagram permanentTurnout() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.CUSTOM_PERM_LEFT, 3, 1, 1, 0, 0);
        Diagrams.feedback(page, 4, 1, 6, 12);

        page.setPageId("1");

        return page;
    }

    /**
     * THE TWO ARCS OF A DOUBLE CURVE ARE TWO PIECES OF METAL (OB-238): the station is the arc with the contact, and the
     * other arc is plain track past it (OB-609), run without stopping and locked against nothing of the station's.
     *
     * MUTATION: in `GraphReducer.continueWalk`, stop at the double curve by either arc again, and this fails.
     */
    @Test
    public void testEachArcOfADoubleCurveIsItsOwnPieceOfMetal() throws IOException
    {
        initialized("OB-609", doubleCurveCrossroads(0));

        TileKey curve = aStationAmongTurningStations();
        TileKey north = onMain(2, 1);
        TileKey west = onMain(1, 2);

        JSONObject built = new JSONObject(session.buildConfiguration());

        Set<String> past = new LinkedHashSet<>();

        for (JSONObject edge : edgesOf(built))
        {
            Set<TileKey> ends = new LinkedHashSet<>(Arrays.asList(session.stations().tileForPointName(edge.getString("start")),
                session.stations().tileForPointName(edge.getString("end"))));

            assertFalse(ends.contains(curve) && (ends.contains(north) || ends.contains(west)), "a train on the arc"
                + " without the contact still stops at the station, where no sensor can see it: " + edge);

            // Start first: the two ways past are told apart by order
            if (!ends.equals(new LinkedHashSet<>(Arrays.asList(north, west)))) continue;

            past.add(String.valueOf(ends));

            JSONArray locks = edge.optJSONArray("lockedges");

            for (int i = 0; locks != null && i < locks.length(); i++)
            {
                JSONObject lock = locks.getJSONObject(i);

                assertFalse(curve.equals(session.stations().tileForPointName(lock.getString("start")))
                    || curve.equals(session.stations().tileForPointName(lock.getString("end"))), "the way past on the other arc is"
                    + " locked against the station's own track, though a train on one arc does not stand on the other: "
                    + edge);
            }
        }

        assertEquals(past.size(), 2, "the arc without the contact is not run past the station both ways: " + built);
    }

    /**
     * A station on a double-curve sensor is its curve with the contact (OB-609): with track on all four sides, trains
     * arrive only by that curve's two ends, read off the art, in every orientation.
     *
     * MUTATION: in `GraphReducer.continueWalk`, stop at the double curve by either arc again, and this fails.
     */
    @Test
    public void testADoubleCurveStationIsArrivedAtByItsContactCurveOnly() throws Exception
    {
        for (int orientation = 0; orientation < 4; orientation++)
        {
            LayoutDiagram page = doubleCurveCrossroadsOpened(orientation, "ways in " + orientation);

            TileKey curve = onMain(2, 2);

            session.stations().setStation(curve, true);

            assertEquals(new LinkedHashSet<>(session.stations().arrivalSides(curve)),
                new LinkedHashSet<>(contactRoadOnTheArt(page.getComponent(2, 2), orientation)), "a double-curve station"
                + " turned " + orientation + " is arrived at by other sides than its curve with the contact");
        }
    }

    /**
     * And a train sent to it along its curve with the contact still arrives, by the side it came in by, in every
     * orientation (OB-609).
     *
     * MUTATION: have `TilePorts.passesTheSensor` pass a double curve by every side, and this fails.
     */
    @Test
    public void testADoubleCurveStationIsStillReachedAlongItsContactCurve() throws Exception
    {
        for (int orientation = 0; orientation < 4; orientation++)
        {
            LayoutDiagram page = aStationAmongTurningStationsTurned(orientation);

            TileKey curve = onMain(2, 2);

            for (Side side : contactRoadOnTheArt(page.getComponent(2, 2), orientation))
            {
                List<GraphReducer.ReducedEdge> path =
                    session.testPathForAutonomy(curve.beside(side), curve);

                assertNotNull(path, "a train beside the contact's curve turned " + orientation + " at " + side
                    + " cannot be sent to the station");

                assertEquals(path.get(path.size() - 1).getEntrySide(), side, "a train sent to the double-curve station"
                    + " turned " + orientation + " from " + side + " does not arrive by that side");
            }
        }
    }

    /**
     * A setup saved with a double-curve station's arrivals barred on its curve without the contact loads, says so in
     * the log and ignores the bar (OB-609): the station's ways in are its contact curve's, both open.
     *
     * MUTATION: drop the sentence `AutonomySession.open` makes for it, and this fails.
     */
    @Test
    public void testABarOnADoubleCurvesOtherCurveIsIgnoredOnLoad() throws Exception
    {
        LayoutDiagram page = doubleCurveCrossroads(0);

        Set<Side> contact = contactRoadOnTheArt(page.getComponent(2, 2), 0);

        assertFalse(contact.contains(Side.W), "precondition: the west side is on the contact's curve");

        // Straight to the file: the session's own save drops sides that no longer exist
        AutonomySession reopened = reopenedAfter(page, curve ->
        {
            session.stations().setStation(curve, true);
            session.getStore().setBarredArrivals(curve, EnumSet.of(Side.W));
        });

        TileKey curve = onMain(2, 2);

        assertTrue(reopened.stations().getBarredArrivals(curve).isEmpty(), "the bar on the curve without the contact is still"
            + " counted: " + reopened.stations().getBarredArrivals(curve));

        assertEquals(new LinkedHashSet<>(reopened.stations().arrivalSides(curve)), contact, "the station's ways in are not its"
            + " contact curve's");

        assertEquals(said(reopened, "arrivalOffTheContact"), 1, "the load does not say the bar is ignored");
    }

    /**
     * Trains listed by a side of a double-curve station's other curve (FR-260), as an older version saved them: the load
     * says so once, in the station's sentence alone, and the next save drops them and keeps the contact curve's (OB-609,
     * OB-611).
     *
     * MUTATION: leave the lists out of `SetupMigration.arrivalsOffTheContact`, keep their rows in
     * `forgetArrivalsThatNoLongerExist`, or drop the contact curve's rows there instead, and this fails.
     */
    @Test
    public void testTrainsListedOnADoubleCurvesOtherCurveAreSaidOnceAndDroppedOnSave() throws Exception
    {
        AutonomySession reopened = reopenedAfter(doubleCurveCrossroads(0), curve ->
        {
            session.stations().setStation(curve, true);
            session.stations().setWhichTrains(curve, Side.E, false, AutonomySession.WhichTrains.WHITELIST, Arrays.asList("Kept"));
            session.stations().setWhichTrains(curve, Side.W, false, AutonomySession.WhichTrains.WHITELIST, Arrays.asList("Somebody"));

            assertTrue(session.stations().hasTrainsBySide(curve), "precondition: the station has no trains listed by side");
        });

        TileKey curve = onMain(2, 2);

        assertEquals(reopened.migration().takeSquaresBroughtToTheirArrows(), Arrays.asList(sentence(reopened,
            "arrivalOffTheContact")), "the load does not say once, in the station's sentence alone, that the trains"
            + " listed by the curve without the contact are ignored");
        assertTrue(reopened.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "the load says it twice");

        reopened.save();

        Object rows = reopened.stations().getPointProperty(curve, Point.TRAINS_BY_SIDE);

        assertNotEquals(reopened.stations().getTrainList(curve, Side.W, false), Arrays.asList("Somebody"), "the save keeps the"
            + " trains listed by the curve without the contact: " + rows);
        assertEquals(reopened.stations().getTrainList(curve, Side.E, false), Arrays.asList("Kept"), "the save drops the trains"
            + " listed by the contact curve: " + rows);
    }

    /**
     * An s88 double curve that is no station, switched out of service and with trains listed by its other curve, as an
     * older version saved it: the load says each once (OB-611, Adam's D492 A: the other curve is plain track).
     *
     * MUTATION: leave either sentence out of `SetupMigration.arrivalsOffTheContact`, or say them again at each save in
     * `describeTheOtherCurves`, and this fails.
     */
    @Test
    public void testADoubleCurveOutOfServiceOrListedByItsOtherCurveIsSaidOnLoad() throws Exception
    {
        AutonomySession reopened = reopenedAfter(doubleCurveCrossroads(0), curve ->
        {
            session.stations().setPointProperty(curve, "active", Boolean.FALSE);
            session.stations().setWhichTrains(curve, Side.W, true, AutonomySession.WhichTrains.WHITELIST, Arrays.asList("Somebody"));
        });

        assertEquals(reopened.migration().takeSquaresBroughtToTheirArrows(), Arrays.asList(sentence(reopened, "listsOffTheContact"),
            sentence(reopened, "outOfServiceOffTheContact")), "the load does not say once that the lists by the curve"
            + " without the contact are ignored and that out of service closes the contact curve alone");

        reopened.save();

        assertTrue(reopened.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "a save after the load says it again");
    }

    /**
     * Out of service on an s88 double curve whose other curve has track at one end only is not said: no train can run
     * along it (OB-611).
     *
     * MUTATION: in `SetupMigration.arrivalsOffTheContact`, say it for track at either end, and this fails.
     */
    @Test
    public void testADoubleCurveOutOfServiceWithADeadEndOtherCurveSaysNothing() throws Exception
    {
        LayoutDiagram page = doubleCurveCrossroads(0);

        page.addComponent(null, 1, 2);

        assertFalse(contactRoadOnTheArt(page.getComponent(2, 2), 0).contains(Side.W), "precondition: the west side is on"
            + " the contact's curve");
        assertTrue(reopenedAfter(page, curve -> session.stations().setPointProperty(curve, "active", Boolean.FALSE))
            .migration().takeSquaresBroughtToTheirArrows().isEmpty(), "out of service is said for a dead-end other curve");
    }

    /**
     * A configuration made active after the setup opened, as the Auto tab's load does (made active, rebuilt, saved),
     * says what it holds on a double curve's other curve before its save drops it (OB-611).
     *
     * MUTATION: leave `describeTheOtherCurves` out of `SetupMigration.forgetArrivalsThatNoLongerExist`, and this fails.
     */
    @Test
    public void testAConfigurationMadeActiveSaysItsOtherCurveBeforeItsSave() throws Exception
    {
        AutonomySession reopened = reopenedAfter(doubleCurveCrossroads(0), curve ->
        {
            session.stations().setStation(curve, true);
            try
            {
                session.getStore().configurationFiles().createConfiguration("B", null);
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
            session.getStore().setActiveConfiguration("B");
            session.stations().setStation(curve, true);
            session.stations().setWhichTrains(curve, Side.W, false, AutonomySession.WhichTrains.WHITELIST, Arrays.asList("Somebody"));
            session.getStore().setActiveConfiguration("older");
        });

        assertTrue(reopened.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "precondition: the load said something");

        reopened.getStore().setActiveConfiguration("B");
        reopened.rebuild();
        reopened.save();

        assertEquals(said(reopened, "arrivalOffTheContact"), 1, "B's list on the curve without the contact was dropped"
            + " by its save with nothing said: " + reopened.stations().getPointProperty(onMain(2, 2),
            Point.TRAINS_BY_SIDE));
    }

    /**
     * A copy made through the API without the window, which is then the one in use, says once what its save drops on a
     * double curve's other curve (OB-611).
     *
     * MUTATION: in `AutonomySetup.copyConfiguration`, call `configure` for `configureAndSay`, and this fails.
     */
    @Test
    public void testACopyMadeWithoutTheWindowSaysWhatItsSaveDrops() throws Exception
    {
        assertItsSaveSaysOnce(api -> api.saveConfigurationAs("Copy"), "the copy");
    }

    /**
     * A configuration chosen through the API without the window says what its save drops, and not what the open said of
     * the one in use before it (OB-611).
     *
     * MUTATION: in `AutonomySetup.configureAndSay`, keep what the open queued, and this fails.
     */
    @Test
    public void testAConfigurationChosenWithoutTheWindowSaysItsOwnOtherCurveOnly() throws Exception
    {
        AutonomySession reopened = aStationListedOnItsOtherCurve();
        List<String> logged = new ArrayList<>();

        reopened.getStore().configurationFiles().createConfiguration("B", null);
        reopened.getStore().setActiveConfiguration("B");
        reopened.stations().setPointProperty(onMain(2, 2), "active", Boolean.FALSE);
        reopened.getStore().setActiveConfiguration("older");
        withoutTheWindow(reopened, logged).setActiveConfiguration("B");

        assertEquals(logged, Arrays.asList(sentence(reopened, "outOfServiceOffTheContact")), "choosing B did not say"
            + " B's double curve alone");
    }

    /**
     * Choosing the configuration already in use through the API without the window says what its save drops (vob611b).
     *
     * MUTATION: in `AutonomySetup.configureAndSay`, drop what the open queued whatever stays in use, and this fails.
     */
    @Test
    public void testTheConfigurationInUseChosenWithoutTheWindowSaysWhatItsSaveDrops() throws Exception
    {
        assertItsSaveSaysOnce(api -> api.setActiveConfiguration(api.getActiveConfiguration()), "choosing the one in use");
    }

    /**
     * A train recorded facing along a double curve's other curve, as an older version placed it, still stops autonomy,
     * with a finding that says to move it, not to turn it (OB-611).
     *
     * MUTATION: report it as `FACING_IMPOSSIBLE` in `AutonomyChecks.checkFacings`, and this fails.
     */
    @Test
    public void testATrainRecordedAlongADoubleCurvesOtherCurveIsToldToMove() throws Exception
    {
        aStationAmongTurningStationsTurned(0);

        TileKey curve = onMain(2, 2);

        session.trains().placeLocomotive(curve, "Along the other curve");
        session.trains().setFacing(curve, Side.N);
        session.rebuild();

        List<String> found = new ArrayList<>();

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            if (curve.equals(finding.getTile())) found.add(finding.getSeverity() + " " + finding.getMessageKey());
        }

        assertTrue(found.contains("ERROR " + AutonomyChecks.FACING_OFF_THE_CONTACT)
            && !found.contains("ERROR " + AutonomyChecks.FACING_IMPOSSIBLE), "a train facing"
            + " along the curve without the contact is not refused with the finding that says to move it: " + found);
    }

    /**
     * And a train at it leaves only by that curve (OB-609): no edge starts from the double curve by its other one, in
     * every orientation.
     *
     * MUTATION: in `GraphReducer.walkEdges`, start from the double curve by either arc again, and this fails.
     */
    @Test
    public void testADoubleCurveStationIsLeftByItsContactCurveOnly() throws Exception
    {
        for (int orientation = 0; orientation < 4; orientation++)
        {
            LayoutDiagram page = aStationAmongTurningStationsTurned(orientation);

            Set<Side> contact = contactRoadOnTheArt(page.getComponent(2, 2), orientation), left = new LinkedHashSet<>();

            for (GraphReducer.ReducedEdge edge : session.getReducer().getEdges())
            {
                if (onMain(2, 2).equals(edge.getStart())) left.add(edge.getExitSide());
            }

            assertEquals(left, contact, "a double-curve station turned " + orientation + " is left by other sides than its"
                + " curve with the contact");
        }
    }

    /**
     * A double curve with track only on its curve without the contact is no stop (OB-609): no Point but an isolated
     * sensor, and a station there is said at load to be one no longer.
     *
     * MUTATION: in `GraphReducer.hasAnyConnection`, count track by either arc again, or drop the sentence for it in
     * `SetupMigration.arrivalsOffTheContact`, and this fails.
     */
    @Test
    public void testADoubleCurveWithTrackOnItsOtherCurveOnlyIsNoStop() throws Exception
    {
        LayoutDiagram page = doubleCurveTrackedNorthAndWest(0);

        Set<Side> contact = contactRoadOnTheArt(page.getComponent(2, 2), 0);

        assertFalse(contact.contains(Side.N) || contact.contains(Side.W), "precondition: the track is on the contact's"
            + " curve " + contact);

        AutonomySession reopened = reopenedAfter(page, curve -> session.getStore().setStation(curve, true));

        assertFalse(reopened.getReducer().getPoints().containsKey(onMain(2, 2)), "the double curve is still a Point");
        assertEquals(reopened.getReducer().getIsolatedFeedbackTiles(), 1, "the double curve is not an isolated sensor");

        assertEquals(said(reopened, "stationOffTheContact"), 1, "the load does not say the station is no longer a stop");
    }

    /** The page's setup with what `older` wrote of the double curve at 2,2 as an older version saved it, reopened. */
    private AutonomySession reopenedAfter(LayoutDiagram page, Consumer<TileKey> older) throws IOException
    {
        initialized("older", page);

        older.accept(onMain(2, 2));
        session.getStore().save();

        return reopenedOn(page);
    }

    /** How often the load said its `autosetup.log.` sentence of this name for the double curve at 2,2. */
    private static int said(AutonomySession reopened, String name)
    {
        return Collections.frequency(reopened.migration().takeSquaresBroughtToTheirArrows(), sentence(reopened, name));
    }

    /** A double-curve station at 2,2 listing a train by its other curve, as an older version saved it, reopened. */
    private AutonomySession aStationListedOnItsOtherCurve() throws IOException
    {
        return reopenedAfter(doubleCurveCrossroads(0), curve ->
        {
            session.stations().setStation(curve, true);
            session.stations().setWhichTrains(curve, Side.W, false, AutonomySession.WhichTrains.WHITELIST, Arrays.asList("Somebody"));
        });
    }

    /** A step a script takes through the API. */
    private interface ApiStep
    {
        void on(AutonomySetup api) throws IOException;
    }

    /** Run without the window over `aStationListedOnItsOtherCurve`, the step says once what its save drops. */
    private void assertItsSaveSaysOnce(ApiStep step, String what) throws IOException
    {
        AutonomySession reopened = aStationListedOnItsOtherCurve();
        List<String> logged = new ArrayList<>();

        step.on(withoutTheWindow(reopened, logged));

        assertEquals(logged, Arrays.asList(sentence(reopened, "arrivalOffTheContact")), what + " did not say once that its"
            + " save drops the list on the curve without the contact");
    }

    /** A setup over `s` as a script without the window has it, with what it logs added to `logged`. */
    private static AutonomySetup withoutTheWindow(AutonomySession s, List<String> logged)
    {
        ClassLoader loader = AutonomySetup.class.getClassLoader();
        Object view = Proxy.newProxyInstance(loader, new Class<?>[] {ViewListener.class}, (p, m, a) ->
        {
            if (m.getName().equals("log")) logged.add(String.valueOf(a[0]));
            return null;
        });
        Object host = Proxy.newProxyInstance(loader, new Class<?>[] {AutonomySetup.Host.class}, (p, m, a) ->
            m.getName().equals("write") ? ((Supplier<?>) a[0]).get() : m.getName().equals("model") ? view
            : m.getReturnType() == boolean.class ? Boolean.FALSE : null);

        return AutonomySetup.over(() -> s, (AutonomySetup.Host) host);
    }

    /** The `autosetup.log.` sentence of this name for the double curve at 2,2. */
    private static String sentence(AutonomySession reopened, String name)
    {
        return I18n.f("autosetup.log." + name, reopened.stations().describeTile(onMain(2, 2)),
            "2,2", "main");
    }

    /**
     * A station on a double-curve sensor is drawn on the curve that carries the contact (MT-712), read off the art (the
     * white inside the contact's ring), so the claim cannot agree with a wrong rule about which road that is.
     *
     * MUTATION: badge the square's first road again.
     */
    @Test
    public void testADoubleCurveStationIsDrawnOnTheCurveWithTheContact() throws Exception
    {
        for (int orientation = 0; orientation < 4; orientation++)
        {
            LayoutDiagram page = doubleCurveCrossroadsOpened(orientation, "contact " + orientation);

            TileKey curve = onMain(2, 2);

            session.stations().setStation(curve, true);

            Set<Side> contact = contactRoadOnTheArt(page.getComponent(2, 2), orientation);

            TileAnnotation annotation = session.directions().staticAnnotationFor(curve, false, false);

            assertNotNull(annotation, "precondition: the station at orientation " + orientation + " has no annotation");
            assertNotNull(annotation.getBadge(), "precondition: the station at orientation " + orientation + " has no badge");

            Set<Side> badged = new LinkedHashSet<>(Arrays.asList(annotation.getBadge().getA(), annotation.getBadge().getB()));

            assertEquals(badged, contact, "a station on a double-curve sensor turned " + orientation + " is drawn on the curve"
                + " " + badged + ", and the contact is on " + contact + " - Adam: \"the station gets rendered on the track"
                + " without the sensor rather than the one with the sensor\"");
        }
    }

    /**
     * And the arrows on BOTH its curves lie along their rails (MT-712): both roads one-way here, so each has a red
     * arrow at its shut end, and each arrow's ink is centered on its own curve's chord.
     *
     * MUTATION: annotate a sensor square as not curved again, and this fails.
     */
    @Test
    public void testADoubleCurvesArrowsLieAlongBothItsCurves() throws Exception
    {
        int size = 60;

        for (int orientation = 0; orientation < 4; orientation++)
        {
            LayoutDiagram page = doubleCurveCrossroadsOpened(orientation, "arrows " + orientation);

            TileKey curve = onMain(2, 2);

            for (Map.Entry<RouteId, Route> route : session.getGraph().getRoutes(curve).entrySet())
            {
                session.directions().setDirection(curve, route.getKey(), Direction.TOWARD_A);
            }

            TileAnnotation annotation = session.directions().staticAnnotationFor(curve, true, false);

            assertNotNull(annotation, "precondition: the square at orientation " + orientation + " has no annotation");

            BufferedImage shot = Pixels.on(Color.WHITE, size, size, g -> annotation.paint(g, size, size));

            for (Route road : session.getGraph().getRoutes(curve).values())
            {
                double[] a = midpointOf(road.getA(), size), b = midpointOf(road.getB(), size);

                double sumX = 0, sumY = 0;
                int red = 0;

                for (int x = 0; x < size; x++)
                {
                    for (int y = 0; y < size; y++)
                    {
                        int rgb = shot.getRGB(x, y);

                        if (((rgb >> 16) & 0xFF) < 150 || ((rgb >> 8) & 0xFF) > 90 || (rgb & 0xFF) > 90) continue;

                        if (Math.hypot(x + 0.5 - b[0], y + 0.5 - b[1]) > size * 0.4) continue;

                        sumX += x + 0.5;
                        sumY += y + 0.5;
                        red++;
                    }
                }

                assertTrue(red > 10, "precondition: no red arrow at the shut end " + road.getB() + " of the curve "
                    + road.getA() + "-" + road.getB() + " at orientation " + orientation);

                double cx = sumX / red, cy = sumY / red;

                // distance of the arrow's middle from the line through the curve's two edge midpoints
                double dx = b[0] - a[0], dy = b[1] - a[1];
                double off = Math.abs(dy * (cx - a[0]) - dx * (cy - a[1])) / Math.hypot(dx, dy);

                assertTrue(off <= 3, "the red arrow at " + road.getB() + " on the double curve's " + road.getA() + "-"
                    + road.getB() + " curve, turned " + orientation + ", is centred " + Math.round(off) + " pixels off its"
                    + " rail - Adam: \"They are not parallel with the track on one side.\"");
            }
        }
    }

    /**
     * Which of a double-curve sensor's two roads its art draws the contact on: the one whose chord middle is the white
     * inside the contact's ring.
     */
    private static Set<Side> contactRoadOnTheArt(LayoutDiagramComponent square, int orientation)
        throws IOException
    {
        int size = 60;

        BufferedImage art = LayoutDiagramComponent.toBufferedImage(square.getImage(size, true));

        Set<Side> found = null;

        for (Route road : TilePorts.ports(componentType.FEEDBACK_DOUBLE_CURVE, orientation, 0))
        {
            double[] a = midpointOf(road.getA(), size), b = midpointOf(road.getB(), size);

            int rgb = art.getRGB((int) ((a[0] + b[0]) / 2), (int) ((a[1] + b[1]) / 2));

            boolean white = ((rgb >> 16) & 0xFF) > 230 && ((rgb >> 8) & 0xFF) > 230 && (rgb & 0xFF) > 230
                && ((rgb >>> 24) & 0xFF) > 200;

            if (!white) continue;

            assertNull(found, "precondition: both curves of the double-curve art turned " + orientation + " are white in"
                + " the middle");

            found = new LinkedHashSet<>(Arrays.asList(road.getA(), road.getB()));
        }

        assertNotNull(found, "precondition: neither curve of the double-curve art turned " + orientation + " has the"
            + " contact's white in its middle");

        return found;
    }

    /** The middle of a side of a square this size, x and y. */
    private static double[] midpointOf(Side side, int size)
    {
        switch (side)
        {
            case N: return new double[] {size / 2.0, 0};
            case E: return new double[] {size, size / 2.0};
            case S: return new double[] {size / 2.0, size};
            default: return new double[] {0, size / 2.0};
        }
    }

    /** {@link #aStationAmongTurningStations} on the crossroads turned to `orientation`, in a fresh session. */
    private LayoutDiagram aStationAmongTurningStationsTurned(int orientation) throws IOException
    {
        LayoutDiagram page = doubleCurveCrossroadsOpened(orientation, "turned " + orientation);

        aStationAmongTurningStations();

        return page;
    }

    /** The double curve made a station, among four stations trains may turn at, so that every way round it is run. */
    private TileKey aStationAmongTurningStations()
    {
        TileKey curve = onMain(2, 2);

        session.stations().setStation(curve, true);

        for (Side side : Side.values())
        {
            session.stations().setStation(curve.beside(side), true);
            session.stations().setPointFlag(curve.beside(side), AutonomyBuilder.CAN_REVERSE, true);
        }

        return curve;
    }

    /** A double-curve sensor turned to `orientation` with track on its north and west sides only. */
    private LayoutDiagram doubleCurveTrackedNorthAndWest(int orientation) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 6, 6, null, null);

        Diagrams.put(page, componentType.FEEDBACK, 2, 1, 1, 21, 21);
        Diagrams.feedback(page, 1, 2, 22, 22);
        Diagrams.put(page, componentType.FEEDBACK_DOUBLE_CURVE, 2, 2, orientation, 25, 25);

        page.setPageId("1");

        return page;
    }

    /** The same with track east and south too: on both of its arcs, in every orientation. */
    private LayoutDiagram doubleCurveCrossroads(int orientation) throws IOException
    {
        LayoutDiagram page = doubleCurveTrackedNorthAndWest(orientation);

        Diagrams.feedback(page, 3, 2, 23, 23);
        Diagrams.put(page, componentType.FEEDBACK, 2, 3, 1, 24, 24);

        return page;
    }

    /** The same opened in a session of its own, in a configuration of this name. */
    private LayoutDiagram doubleCurveCrossroadsOpened(int orientation, String configuration) throws IOException
    {
        LayoutDiagram page = doubleCurveCrossroads(orientation);

        session = new AutonomySession(layout);
        initialized(configuration, page);

        return page;
    }

    /**
     * A restricted piece of TRACK gets its arrow on the ordinary diagram, not only a sensor (FR-037).  The option is
     * set through the preference the code reads, and put back afterwards.
     *
     * MUTATION: computing the marks after the Point test fails this.
     */
    @Test
    public void testARestrictedStraightGetsAnArrowOnTheDiagram() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        activeConfiguration("FR037");

        // A STRAIGHT, deliberately: the feedbacks are at 1, 3 and 5, so this square is track and nothing else.
        TileKey straight = onMain(2, 1);
        TileKey west = onMain(1, 1);
        TileKey east = onMain(5, 1);

        assertFalse(session.getReducer().getPoints().containsKey(straight),
            "precondition: the square being tested is a Point, so it would have drawn an arrow even "
            + "with the defect this test is about");

        assertTrue(session.directions().setOneWayRun(west, east) > 0,
            "precondition: the run could not be made one-way, so there is no restriction to draw");

        session.rebuild();

        keepingThePreference(Preference.RESTRICTION_ARROWS.key, prefs ->
        {
            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key, false);

            TileAnnotation off = session.directions().staticAnnotationFor(straight);

            assertTrue(drawsNothing(off),
                "a plain piece of track is described on the diagram with the option OFF, so the "
                + "default has stopped being a bare diagram");

            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key, true);

            TileAnnotation on = session.directions().staticAnnotationFor(straight);

            assertNotNull(on,
                "a one-way straight is described as nothing at all with the option ON - which is what "
                + "Adam saw: the arrows were added after the test that returns null for anything that "
                + "is not a sensor, and a restriction is a fact about track");

            assertFalse(on.isBlank(),
                "the annotation for a one-way straight carries nothing to draw, so the square stays "
                + "as bare as it was with the option off");
        });
    }

    /**
     * The station ingress arrows follow the same switch as the travel restrictions: "Couple the station ingress arrows
     * to this setting in the track viewer, but be careful not to disturb their behavior in the editor."  The preference
     * is set through the key the code reads and put back afterwards (they are the real preferences of whoever runs the
     * suite).
     *
     * MUTATION: drawing the arrivals unconditionally fails the first half.
     */
    @Test
    public void testTheIngressArrowsFollowTheSettingInTheViewer() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        activeConfiguration("Ingress");

        TileKey station = onMain(3, 1);

        namedStationInSession(station, "Platform");

        session.rebuild();

        List<Side> ways =
            session.stations().arrivalSides(station);

        assertTrue(ways.size() > 1,
            "precondition: the station has fewer than two ways in, so barring one leaves nothing to "
            + "draw a chevron about");

        session.stations().setBarredArrivals(station,
            new LinkedHashSet<>(Arrays.asList(ways.get(0))));

        session.rebuild();

        keepingThePreference(Preference.RESTRICTION_ARROWS.key, prefs ->
        {
            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key, false);

            TileAnnotation off =
                session.directions().staticAnnotationFor(station);

            assertTrue(off == null || off.getArrivals().isEmpty(),
                "the barred way into a platform is still drawn on the diagram with travel "
                + "restrictions switched OFF, so the setting turns off the arrows and leaves the "
                + "chevrons - which is the half-working state the coupling was asked for to stop");

            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key, true);

            TileAnnotation on =
                session.directions().staticAnnotationFor(station);

            assertNotNull(on, "a station with a barred way in is described as nothing at all");

            assertFalse(on.getArrivals().isEmpty(),
                "the barred way into a platform is not drawn with travel restrictions switched ON, "
                + "so the coupling took the chevrons away instead of following the switch");
        });
    }

    /**
     * A link is never offered a direction, and ordinary track always is.  The guard is the only thing standing between
     * a user and a setting that silently does nothing: a link's route is a stub (the same side twice), so "toward A"
     * and "toward B" name the same place and the traversal would allow both.  See TileGraph.PORTAL_ROUTE.
     */
    @Test
    public void testALinkIsNotOfferedADirection() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        Diagrams.put(page, componentType.LINK, 6, 1, 0, 0, 0);

        session.open(Arrays.asList(page));
        session.rebuild();

        assertFalse(session.directions().canCarryDirection(onMain(6, 1)),
            "a link was offered the four direction answers, none of which can mean anything on it");

        assertTrue(session.directions().canCarryDirection(onMain(2, 1)),
            "ordinary track must still be able to carry a direction, or the rule has gone too far");
    }

    /**
     * The autonomy editor's Show Trains switch is on until it is turned off, and says what it is set to (FR-119).
     *
     * MUTATION: answer the squares anything but the switch's state, and this fails.
     */
    @Test
    public void testTheEditorHasAShowTrainsSwitch() throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();

        final JCheckBox[] trains = new JCheckBox[1];
        final boolean[] seen = new boolean[3];

        Components.run(() ->
        {
            trains[0] = panel.getShowTrains();

            boolean was = trains[0].isSelected();

            trains[0].setSelected(true);
            seen[0] = panel.isShowingTrains();

            trains[0].setSelected(false);
            seen[1] = panel.isShowingTrains();

            trains[0].setSelected(was);
            seen[2] = was;
        });

        assertTrue(seen[0], "the editor's Show Trains switch, ticked, says not to show the trains (FR-119)");
        assertFalse(seen[1], "the editor's Show Trains switch, unticked, says to show the trains (FR-119)");
        assertEquals(trains[0].getText(), I18n.t("autosetup.ui.btnShowTrains"), "the switch is not"
            + " the one called Show Trains");
    }

    /**
     * A sensor with no name is named as it becomes a station (FR-120), through the editor's `setUsage`: Cancel, a blank
     * name, or a name another square has leave a sensor; a free name makes a station; a named square is not asked.
     *
     * MUTATION: make an unnamed sensor a station without asking, or take a name another square has.
     */
    @Test
    public void testAnUnnamedSensorIsNamedAsItBecomesAStation() throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();

        final TileKey unnamed = onMain(5, 1);
        final TileKey named = onMain(1, 1);

        session.stations().setPointName(named, "North Yard");

        final List<String[]> asked = new ArrayList<>();
        final LinkedList<String> answers = new LinkedList<>();

        answerItsNameQuestion(panel, (message, typed) ->
        {
            asked.add(new String[] {message, typed});

            return answers.isEmpty() ? null : answers.removeFirst();
        });

        // CANCEL: nothing changes
        answers.add(null);
        answerTheStationMenu(panel, unnamed, true);

        assertEquals(asked.size(), 1, "an unnamed sensor was made a station without being asked its name - Adam: \"when"
            + " an unnamed sensor is converted to a station, pop up a box to ask for its name\"");
        assertFalse(session.getStore().isStation(unnamed), "Cancel made the unnamed sensor a station - Adam: \"if none is"
            + " provided, changes are cancelled\"");

        // BLANK: nothing changes
        answers.add("   ");
        answerTheStationMenu(panel, unnamed, true);

        assertFalse(session.getStore().isStation(unnamed), "a blank name made the unnamed sensor a station");
        assertNull(session.getStore().getPointName(unnamed), "a blank name named the sensor");

        // ANOTHER SQUARE'S NAME, in another case: refused, and asked again with what was typed
        asked.clear();
        answers.add(" north yard ");
        answers.add("Far Yard");
        answerTheStationMenu(panel, unnamed, true);

        assertEquals(asked.size(), 2, "a name another square has was taken, not refused and asked for again - Adam: \"we"
            + " apply a name duplication check here\"");
        assertEquals(asked.get(1)[1], "north yard", "asked again, the name typed was not kept for correcting");
        assertTrue(asked.get(1)[0].contains(I18n.f("autosetup.ui.errorPointNameTaken", "north yard")),
            "asked again without saying the name is taken: " + asked.get(1)[0]);

        assertTrue(session.getStore().isStation(unnamed), "a free name did not make the sensor a station");
        assertEquals(session.getStore().getPointName(unnamed), "Far Yard", "the station is not called what was typed");

        // NAMED ALREADY: not asked
        asked.clear();
        answerTheStationMenu(panel, named, true);

        assertTrue(asked.isEmpty(), "a sensor with a name was asked for one as it became a station - Adam: \"names are"
            + " remembered so future changes are applied\"");
        assertTrue(session.getStore().isStation(named), "a named sensor was not made a station");
    }

    /**
     * A name with quotation marks typed as an unnamed sensor becomes a station is stored without them, as every door
     * that names a square stores it (OB-578).
     *
     * MUTATION: in `asAName` keep the quotes: red, the quotes are stored.
     */
    @Test
    public void testANewStationsNameLosesItsQuotes() throws Exception
    {
        final TileKey station = aSensorMadeAStationNamed(" \"Far\" Yard ");

        assertEquals(session.getStore().getPointName(station), "Far Yard", "the new station's name kept its quotes");
    }

    /**
     * An unnamed sensor made a station shows its new name on the diagram at once (OB-310).
     *
     * MUTATION: drop `captionIfNone` from `setUsage`: red, the new station has no caption.
     */
    @Test
    public void testANewStationIsCaptionedAtOnce() throws Exception
    {
        final TileKey station = aSensorMadeAStationNamed("Far Yard");

        assertTrue(session.captions().getLabelledStationTiles().contains(station), "the new station's name is not on the diagram");
    }

    /** An unnamed sensor of `anEditorOverATwoEndedStation` made a station through `setUsage`, answering its name. */
    private TileKey aSensorMadeAStationNamed(final String answer) throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();

        final TileKey unnamed = onMain(5, 1);

        answerItsNameQuestion(panel, (message, typed) -> answer);

        answerTheStationMenu(panel, unnamed, true);

        assertTrue(session.getStore().isStation(unnamed), "the named sensor was not made a station");

        return unnamed;
    }

    /** Answers the editor's question for a new station's name: of the question and what it opens with, what is typed. */
    private static void answerItsNameQuestion(AutonomyEditorPanel panel, BiFunction<String, String, String> typed)
        throws Exception
    {
        Reflect.set(AutonomyEditorPanel.class, panel, "askForAName", typed);
    }

    /** The editor over `pageWithATwoEndedStation`, its three sensors plain points. */
    private AutonomyEditorPanel anEditorOverATwoEndedStation() throws Exception
    {
        initialized("Default", SetupPages.twoEndedStation(pageFileUrl()));

        return anEditorOn("main");
    }

    /**
     * Show Trains off hides the train mark the editor's own annotation draws where the setup puts a train, as well as
     * the trains' icons and tails.
     *
     * MUTATION: mark the setup's train whatever the switch says, and this fails.
     */
    @Test
    public void testShowTrainsOffHidesTheSetupsTrainMarkToo() throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();

        final TileKey station = onMain(3, 1);

        namedStationInSession(station, "Platform");
        session.trains().placeLocomotive(station, "Probe Train");

        assertNotNull(session.trains().getLocomotiveNameAt(station), "precondition: no train placed on the station");

        final boolean[] marked = new boolean[2];

        Components.run(() ->
        {
            JCheckBox trains = panel.getShowTrains();
            boolean was = trains.isSelected();

            trains.setSelected(true);
            marked[0] = (Boolean) Reflect.get(TileAnnotation.class, panel.annotationFor(station), "occupied");

            trains.setSelected(false);
            marked[1] = (Boolean) Reflect.get(TileAnnotation.class, panel.annotationFor(station), "occupied");

            trains.setSelected(was);
        });

        assertTrue(marked[0], "precondition: the editor does not mark the setup's train with Show Trains on");
        assertFalse(marked[1], "with Show Trains off the editor still marks where the setup puts a train (RSA63-C3)");
    }

    /**
     * Show Trains redraws every square in its window, not only those whose annotation it changes: the trains' icons are
     * drawn from the railway by squares that ask the switch as they paint, and where the setup places no train (setup
     * unable to build) no annotation changes.  A panel shares its window with a square it knows nothing about: each
     * click of the switch asks for it to be redrawn.
     *
     * MUTATION: drop the switch's redraw of its window.
     */
    @Test
    public void testShowTrainsRedrawsEverySquareInItsWindow() throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();

        final boolean[] redrawn = new boolean[2];

        Components.run(() ->
        {
            final JRootPane window = new JRootPane();
            final JPanel square = new JPanel();

            window.setSize(800, 600);
            window.getContentPane().setLayout(null);
            window.getContentPane().add(panel);
            window.getContentPane().add(square);
            window.doLayout();

            panel.setBounds(0, 0, 400, 600);
            square.setBounds(500, 100, 30, 30);

            final Rectangle where = SwingUtilities.convertRectangle(square,
                new Rectangle(0, 0, 30, 30), window);

            final List<Rectangle> dirty = new ArrayList<>();

            RepaintManager was = RepaintManager.currentManager(window);

            RepaintManager.setCurrentManager(new RepaintManager()
            {
                @Override
                public void addDirtyRegion(JComponent c, int x, int y, int w, int h)
                {
                    dirty.add(SwingUtilities.convertRectangle(c, new Rectangle(x, y, w, h), window));

                    super.addDirtyRegion(c, x, y, w, h);
                }
            });

            JCheckBox trains = panel.getShowTrains();
            boolean before = trains.isSelected();

            try
            {
                trains.setSelected(true);

                for (int click = 0; click < 2; click++)
                {
                    dirty.clear();

                    trains.doClick();

                    for (Rectangle r : dirty) redrawn[click] |= r.contains(where);
                }
            }
            finally
            {
                RepaintManager.setCurrentManager(was);

                if (trains.isSelected() != before) trains.doClick();
            }
        });

        assertTrue(redrawn[0], "switching the trains off did not redraw a square in the editor's window whose annotation"
            + " it does not change - a train the railway has there stays drawn (RSA64-C1)");
        assertTrue(redrawn[1], "switching the trains back on did not redraw a square in the editor's window whose"
            + " annotation it does not change - a train the railway has there is not drawn back (RSA64-C1)");
    }

    /**
     * A route button on a running line takes direction clicks like the track it sits on (OB-332); a button beside the
     * line, with no track through it, is still grayed and takes no click.
     *
     * MUTATION: gray every route button again, and this fails.
     */
    @Test
    public void testARouteButtonOnALineTakesADirectionClick() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, pageFileUrl(), null);

        // a sensor, track, a sensor, a ROUTE BUTTON on the line, a sensor - and another button beside the line, under it
        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.feedback(page, 3, 1, 6, 12);
        Diagrams.put(page, componentType.ROUTE, 4, 1, 0, 41, 0);
        Diagrams.feedback(page, 5, 1, 7, 13);
        Diagrams.put(page, componentType.ROUTE, 4, 3, 0, 42, 0);

        page.setPageId("1");

        initialized("Default", page);

        final AutonomyEditorPanel panel = anEditorOn("main");

        final TileKey button = onMain(4, 1), beside = onMain(4, 3);

        assertEquals(session.directions().getRoutes(button).size(), 1, "precondition: the line does not run through the route button");
        assertTrue(session.directions().getRoutes(beside).isEmpty(), "precondition: track runs through the button beside the line");

        final RouteId road = session.directions().getRoutes(button).keySet().iterator().next();

        final Direction before = session.getGraph().getDirection(button, road);

        final boolean[] seen = new boolean[4];

        Components.run(() ->
        {
            TileAnnotation on = panel.annotationFor(button), off = panel.annotationFor(beside);

            seen[0] = on == null || !on.isIgnored();
            seen[1] = off != null && off.isIgnored();
            seen[2] = panel.clickChangesDirections(button);
            seen[3] = panel.clickChangesDirections(beside);

            panel.tileClicked(button, page.getComponent(4, 1), false);
        });

        assertTrue(seen[0], "a route button on the line is greyed in the editor - Adam: " + "\"those are greyed out in the"
            + " autonomy editor and can't be clicked/changed\"");
        assertTrue(seen[2], "a route button on the line offers no direction click - Adam: \"We need the direction arrows"
            + " to be editable and clickable.\"");
        assertNotEquals(session.getGraph().getDirection(button, road), before, "a click on a route button on the line"
            + " left its direction " + before);

        assertTrue(seen[1], "a route button beside the line, with no track through it, is not greyed");
        assertFalse(seen[3], "a route button beside the line, with no track through it, offers a direction click");
    }

    /**
     * A click on an s88 square never steps its directions, in service or out, with an arrow or without: it opens Station
     * Settings, whose May depart sets them (OB-472).
     *
     * MUTATION: let the click cycle an s88 square that does not run both ways, and this fails.
     */
    @Test
    public void testAClickChangesNoDirectionOnAnS88Square() throws Exception
    {
        final AutonomyEditorPanel panel = anEditorOverATwoEndedStation();

        final TileKey square = onMain(3, 1);
        final RouteId road = session.directions().getRoutes(square).keySet().iterator().next();

        assertTrue(session.stations().isSensorSquare(square), "precondition: the square at main 3,1 is not an s88 square");

        for (Boolean active : new Boolean[] {null, Boolean.FALSE})
        {
            session.stations().setPointProperty(square, "active", active);

            for (Direction way : new Direction[] {Direction.BOTH, Direction.TOWARD_A})
            {
                // As May depart or a setup file leaves it
                session.getStore().setTileDirection(square, road, way);
                session.rebuild();

                assertFalse(panel.clickChangesDirections(square), "the editor offers a direction click on an s88 square"
                    + " running " + way + (active == null ? "" : ", out of service"));
            }
        }
    }

    /**
     * With both arrow options on, a station open every way draws its green arrows on the diagram like any other square:
     * the user's options alone decide what is drawn (MT-1106).
     *
     * MUTATION: have `SetupDirections.staticAnnotations` leave out an open station's greens, and this fails.
     */
    @Test
    public void testAnOpenStationDrawsItsGreenOnTheDiagram() throws Exception
    {
        initialized("Default", SetupPages.twoEndedStation(pageFileUrl()));

        TileKey station = onMain(3, 1);

        session.stations().setStation(station, true);

        TileAnnotation drawn = session.directions().staticAnnotations(Collections.singleton(station), true, true).get(station);

        assertNotNull(drawn, "precondition: the station's square draws nothing with both options on");

        BufferedImage image = Pixels.on(Color.BLACK, 60, 60, g -> drawn.paint(g, 60, 60));

        // The green arrows' fill, which nothing else on the square uses
        assertTrue(Pixels.count(image, rgb -> rgb == new Color(70, 205, 90).getRGB()) > 0,
            "a station open every way draws no green arrows on the diagram with"
            + " Display Allowed Directions on");
    }
}
