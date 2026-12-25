package ui;

import java.awt.Color;
import java.awt.Component;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.swing.Icon;
import javax.swing.JLabel;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.DiagramColours;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.autonomy.DiagramTrainKeys;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Mouse;
import support.ProgramConstants;
import support.Reflect;
import support.SandboxedWindow;
import support.Scenario;
import support.Settle;
import support.TestStation;

/**
 * A running route's captions speak the route's colors, its destination is a warm yellow, and the Auto tab's station
 * badge is the captions' blue (Adam: "Build 2,3,5,6", the diagram look proposals), asked of the real window on his
 * frozen railway with a run staged part way along its route.  The colors themselves are claimed beside the pill
 * (`ui.testDiagramLooksRight`); this asks `StationCaptionText.updateStationLabels`, since a rule tested apart from its
 * caller says nothing about the caller.
 */
public class testARunsCaptionsSpeakInItsColours
{
    /** The train the run is staged with, from TopMainR2Inter to TopMainR1. */
    private static final String MOVER = "2-8-4 3505 SP";

    /** The other train, at BottomMainA. */
    private static final String STANDING_BY = "75 407 DB";

    private static final TileKey TOP_MAIN_R2_INTER = new TileKey("1 - Main", 0, 11);

    private static final TileKey BOTTOM_MAIN_A = new TileKey("1 - Main", 20, 12);

    private static final Color OLD_YELLOW = new Color(255, 255, 0);

    private static final Color WARM_YELLOW = new Color(255, 214, 64);

    /**
     * The darker blue the window's own labels are written in (`HEADING_COLOUR`, which the Auto tab's `TAB_BLUE` is),
     * asked rather than restated.
     */
    private static final Color LABEL_BLUE = ProgramConstants.colour(AutonomyConfigurationsPanel.class, "HEADING_COLOUR");

    private static void settle(long ms) throws Exception
    {
        Components.drain(4);
        Thread.sleep(ms);
        Components.drain(4);
    }

    /** The window's station captions on these squares that are as asked, read on the event thread. */
    private static List<StationCaption> captions(TrainControlUI ui, Predicate<Object> square, Predicate<StationCaption> which)
    {
        final Map<Object, Set<JLabel>> stations = MainWindow.part(ui, "layoutStations");

        return Components.onTheEventThread(() ->
        {
            List<StationCaption> found = new ArrayList<>();

            for (Map.Entry<Object, Set<JLabel>> station : stations.entrySet())
            {
                if (!square.test(station.getKey())) continue;

                for (JLabel label : station.getValue())
                {
                    if (label instanceof StationCaption && which.test((StationCaption) label)) found.add((StationCaption) label);
                }
            }

            return found;
        });
    }

    /** The captions drawn as pills and visible. */
    private static List<StationCaption> pillsOn(TrainControlUI ui)
    {
        return captions(ui, square -> true, caption -> caption.isPill() && caption.isVisible());
    }

    /** Whether a color is this one, whatever its transparency. */
    private static boolean sameInk(Color c, Color wanted)
    {
        return c != null && c.getRed() == wanted.getRed() && c.getGreen() == wanted.getGreen()
            && c.getBlue() == wanted.getBlue();
    }

    /**
     * Staged on the frozen railway: 2-8-4 3505 SP from TopMainR2Inter to TopMainR1, with 75 407 DB standing at
     * BottomMainA past its first sensor, then held there: simulation is switched off once the run is waiting for that
     * sensor.
     *
     * MUTATION: put the old yellow back on a destination, or the old red on a station not yet reached, or the navy on
     * the Auto tab's badge, or paint the badge of a train at its assigned home teal again, and this fails.
     */
    @Test
    public void testACaptionAlongARunSpeaksTheRoutesColours() throws Exception
    {
        Display.needed("needs a display");

        // Its trains, named: the run, and one train standing by.  Their lengths are cleared: his 3505 SP of four units
        // cannot stop at TopMainR1 (room for three), and a claim about colors keeps the length rule out.
        try (Open open = new Open(copy -> copy.withNoTrains().standing(TOP_MAIN_R2_INTER, MOVER, "E", "N")
            .standing(BOTTOM_MAIN_A, STANDING_BY, "E", "W"), MOVER, STANDING_BY))
        {
            final Layout layout = open.model.getAutoLayout();

            assertTrue(layout != null && layout.isSimulate(),
                "precondition: the frozen railway's setup is not simulated here, so no run can be staged");

            final Locomotive mover = open.model.getLocByName(MOVER);
            final List<Edge> road = theLongestWayToTopMainR1(layout, mover);

            final Thread run = new Thread(() -> layout.executePath(road, mover, 30, null), "captions run");

            run.setDaemon(true);
            run.start();

            try
            {
                holdAtItsNextSensor(layout, mover);

                open.drawTheCaptions();

                assertTheRunsCaptions(pillsOn(open.ui), mover);

                assertTheCardsAreInTheLabelBlue(open.ui, mover);
            }
            finally
            {
                run.interrupt();
            }
        }
    }

    /** The longest way from where the train stands to TopMainR1, three legs at least. */
    private static List<Edge> theLongestWayToTopMainR1(Layout layout, Locomotive train)
    {
        List<Edge> path = null;

        for (List<Edge> candidate : layout.getPossiblePaths(train, false))
        {
            if (!"TopMainR1".equals(candidate.get(candidate.size() - 1).getEnd().getName())) continue;

            if (candidate.size() >= 3 && (path == null || candidate.size() > path.size())) path = candidate;
        }

        assertNotNull(path, "precondition: " + MOVER + " has no route of three legs from TopMainR2Inter to TopMainR1");

        return path;
    }

    /** Lets the run come to wait for the sensor after its start, then simulates no more, so it waits there. */
    private static void holdAtItsNextSensor(Layout layout, Locomotive mover) throws Exception
    {
        final Map<?, ?> pending = (Map<?, ?>) Reflect.get(Layout.class, layout, "locomotivePendingS88");
        final String startedAt = layout.getLatestMilestoneS88(mover);

        Settle.until(() -> pending.get(mover) != null && !pending.get(mover).equals(startedAt), 30000);

        Reflect.set(Layout.class, layout, "simulate", false);

        Thread.sleep(3000);

        assertTrue(layout.getActiveLocomotives().containsKey(mover),
            "precondition: the staged run is not under way, so there is no route to caption");
    }

    private static void assertTheRunsCaptions(List<StationCaption> pills, Locomotive mover)
    {
        assertFalse(pills.isEmpty(), "precondition: the window shows no station captions");

        StationCaption destination = null;
        int ahead = 0, red = 0, oldYellow = 0, warmYellow = 0;

        for (StationCaption pill : pills)
        {
            Color fill = pill.getBackground(), text = pill.getForeground();

            // THE TRAIN'S LINE AS IT SHOWS ON WHITE, SOLID (Adam: "Make the yellow labels (trains on their way
            // somewhere) have the same orange background color as occupied train tiles, just without the fading",
            // then "Go with as the line actually looks on white")
            if (sameInk(fill, DiagramColours.DESTINATION) && fill.getAlpha() == 255) destination = pill;
            if (sameInk(fill, WARM_YELLOW)) warmYellow++;
            if (sameInk(fill, OLD_YELLOW)) oldYellow++;
            if (text != null && text.getBlue() > text.getRed() + 60 && text.getBlue() > text.getGreen() + 40) ahead++;
            if (text != null && text.getRed() > 140 && text.getGreen() < 100 && text.getBlue() < 100) red++;
        }

        assertEquals(oldYellow, 0, "a destination is still the old pure yellow");

        assertEquals(warmYellow, 0, "a destination is still the warm yellow, where Adam asked for the orange of the track a"
            + " train is on");

        assertNotNull(destination, mover.getName() + "'s destination is not the train's line as it shows on white,"
            + " " + DiagramColours.DESTINATION + ", solid");

        Color text = destination.getForeground();

        assertTrue((0.299 * text.getRed() + 0.587 * text.getGreen() + 0.114 * text.getBlue()) / 255.0 < 0.3,
            "the destination's text is " + text + ", not dark");

        assertEquals(red, 0, red + " captions along the run are still in the old red");

        assertTrue(ahead > 0, "no caption along " + mover.getName() + "'s run is in the route's blue");
    }

    /**
     * The Auto tab's badge and text, the window's label blue (Adam: "match the color of the text and pills to the darker
     * blue used on text labels"): every card whose badge is not idle gray, and every destination not in red.  A parked
     * train is given the station it stands on as its assigned home first, since the badge of such a card is the same
     * blue, the house beside its second line (MT-709).
     */
    private static void assertTheCardsAreInTheLabelBlue(TrainControlUI ui, Locomotive mover) throws Exception
    {
        final List<AutonomyLocomotiveStatus> cards = Components.all(ui.getContentPane(), AutonomyLocomotiveStatus.class,
            card -> true);

        assertFalse(cards.isEmpty(), "precondition: the Auto tab has no locomotive cards");

        final AutonomyLocomotiveStatus atHome = aParkedTrainsCard(cards, mover);

        assertNotNull(atHome, "precondition: no Auto tab card's train is parked on an active station");

        final Point home = whereItStands(atHome);
        final Locomotive homeWas = home.getHomeLoc();

        home.setHomeLoc(atHome.getLocomotive());

        try
        {
            for (AutonomyLocomotiveStatus card : cards)
            {
                Components.run(() -> card.updateState(card.getLocomotive(), null, card.getRunningLayout()));
            }

            final Icon mark = labelOn(atHome, "locDest").getIcon();

            assertTrue(mark == Reflect.get(AutonomyLocomotiveStatus.class, null, "HOUSE")
                || (mark != null && mark.getClass().getSimpleName().equals("BothMarks")),
                "precondition: the card of a train at its assigned home shows no house");

            int blueBadges = 0;
            boolean homeChecked = false;

            for (AutonomyLocomotiveStatus card : cards)
            {
                Color badge = labelOn(card, "locStation").getBackground();

                if (badge.equals(Color.LIGHT_GRAY)) continue;

                blueBadges++;
                homeChecked |= card == atHome;

                assertTrue(sameInk(badge, LABEL_BLUE), "an Auto tab card's station badge is " + badge + ", not the darker"
                    + " blue the window's labels are written in, " + LABEL_BLUE);

                Color written = labelOn(card, "locDest").getForeground();

                if (written.getRed() > 140) continue;

                assertTrue(sameInk(written, LABEL_BLUE), "an Auto tab card's text is " + written + ", not the darker blue"
                    + " the window's labels are written in, " + LABEL_BLUE);
            }

            assertTrue(blueBadges > 0, "precondition: no Auto tab card has a station badge in blue to look at");

            assertTrue(homeChecked, "the card of a train at its assigned home has an idle gray badge, not the blue");
        }
        finally
        {
            home.setHomeLoc(homeWas);
        }
    }

    /** The first card whose train is parked on an active station of the layout the card draws from, or null. */
    private static AutonomyLocomotiveStatus aParkedTrainsCard(List<AutonomyLocomotiveStatus> cards, Locomotive mover)
    {
        for (AutonomyLocomotiveStatus card : cards)
        {
            Point at = whereItStands(card);

            if (at != null && at.isActive() && !card.getLocomotive().equals(mover)
                && !card.getRunningLayout().getActiveLocomotives().containsKey(card.getLocomotive())) return card;
        }

        return null;
    }

    private static Point whereItStands(AutonomyLocomotiveStatus card)
    {
        return card.getRunningLayout() == null ? null : card.getRunningLayout().getLocomotiveLocation(card.getLocomotive());
    }

    private static JLabel labelOn(AutonomyLocomotiveStatus card, String name) throws Exception
    {
        return (JLabel) Reflect.get(AutonomyLocomotiveStatus.class, card, name);
    }

    /** The frozen railway's window with its setup built and its captions drawn; closing puts everything away. */
    private static final class Open implements AutoCloseable
    {
        private final Map<Locomotive, Integer> lengthsWere = new HashMap<>();

        LayoutSandbox sandbox;
        MarklinControlStation model;
        TrainControlUI ui;

        /**
         * @param trains stands the claim's trains on the copy first; nothing keeps the railway's own
         * @param lengthless the trains whose lengths are cleared while the window is open
         */
        Open(SandboxedWindow.OnTheSandbox trains, String... lengthless) throws Exception
        {
            try
            {
                sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));

                trains.run(sandbox.simulated());

                model = TestStation.simulatedWithWindowInDebug();
                model.setNetworkCommState(false);

                for (String name : lengthless) clearTheLengthOf(name);

                ui = (TrainControlUI) model.getGUI();

                assertNotNull(ui, "there is no window");

                settle(300);

                AutonomySession session = ui.getAutonomySession();

                if (session == null) throw new AssertionError("no autonomy setup on this railway");

                model.parseAuto(session.buildConfiguration());

                drawTheCaptions();
            }
            catch (Exception | Error failed)
            {
                close();

                throw failed;
            }
        }

        void drawTheCaptions() throws Exception
        {
            ui.updateVisiblePoints();

            settle(1200);
        }

        private void clearTheLengthOf(String name)
        {
            Locomotive train = model.getLocByName(name);

            assertNotNull(train, "precondition: the database has no " + name);

            lengthsWere.put(train, train.getTrainLength());

            train.setTrainLength(0);
        }

        @Override
        public void close() throws Exception
        {
            for (Map.Entry<Locomotive, Integer> was : lengthsWere.entrySet()) was.getKey().setTrainLength(was.getValue());

            if (model != null) model.stop();

            if (ui != null) Components.run(() -> ui.dispose());

            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * An empty station's dash is drawn dimmer than a name on the running diagram (D1 of the look's design pass; Adam:
     * "Do D1 and D2"): `StationCaption.onPill` dims a placeholder, and the running diagram asked it with black.
     *
     * MUTATION: color the dash black again and this fails.
     */
    @Test
    public void testAnEmptyStationsDashIsDimmerThanAName() throws Exception
    {
        Display.needed("needs a display");

        try (Open open = new Open(copy -> { }))
        {
            double nameContrast = -1, dashContrast = -1;

            for (StationCaption pill : pillsOn(open.ui))
            {
                Color fill = pill.getBackground(), text = pill.getForeground();

                if (fill == null || text == null) continue;

                double contrast = Math.sqrt(Math.pow(fill.getRed() - text.getRed(), 2)
                    + Math.pow(fill.getGreen() - text.getGreen(), 2) + Math.pow(fill.getBlue() - text.getBlue(), 2));

                if (LayoutGrid.LAYOUT_STATION_EMPTY.equals(pill.getText())) dashContrast = contrast;
                else if (pill.getText().matches(".*[A-Za-z0-9].*")) nameContrast = Math.max(nameContrast, contrast);
            }

            assertTrue(dashContrast >= 0 && nameContrast >= 0,
                "precondition: the frozen railway shows no empty station or no named caption at rest");

            assertTrue(dashContrast < nameContrast - 40, "an empty station's dash stands out from its pill by "
                + Math.round(dashContrast) + ", a train's name by " + Math.round(nameContrast) + " - the placeholder is as"
                + " loud as a name");
        }
    }

    /** The square the main window believes the pointer is over, or null. */
    private static String hovered(TrainControlUI ui) throws Exception
    {
        Object tile = Reflect.get(DiagramTrainKeys.class, ui.diagramLocGestures(), "hoveredDiagramTile");

        return tile == null ? null : tile.toString();
    }

    /**
     * The pointer on a live station name reports that station's square, leaving it reports none, a right-click opens
     * the autonomy menu, and a left-click on a train's name makes that train the selected one.  A plain track square
     * reports and clears its own square the same way.
     *
     * MUTATION: in `LayoutGrid` (the live caption's `MouseAdapter`), empty `mouseEntered`, `mouseExited` or the BUTTON3
     * branch of `mouseClicked`, or the `jumpToLocomotive` call, and this fails; in `LayoutLabel`, empty the hover
     * listener's `mouseExited`; in `TrainControlUI`, empty the `hoveredTile` hook both listeners report through.
     */
    @Test
    public void testThePointerOnACaptionAndASquareIsHeard() throws Exception
    {
        Display.needed("needs a display");

        try (Open open = new Open(copy -> copy.withNoTrains().standing(TOP_MAIN_R2_INTER, MOVER, "E", "N")))
        {
            final TrainControlUI ui = open.ui;

            final List<StationCaption> named = captions(ui, square -> square.toString().equals(TOP_MAIN_R2_INTER.toString()),
                StationCaption::isShowing);

            final StationCaption caption = named.isEmpty() ? null : named.get(0);

            assertNotNull(caption, "precondition: no train's name is shown on a station of the frozen railway");

            Mouse.enter(caption);

            assertEquals(hovered(ui), TOP_MAIN_R2_INTER.toString(), "the pointer on a station's name did not report its square");

            Mouse.exit(caption);

            assertNull(hovered(ui), "the pointer leaving a station's name still reports its square");

            try
            {
                assertNotNull(Mouse.rightClick(caption, 15000), "a right-click on a station's name opened no menu");
            }
            finally
            {
                Mouse.closeMenus();
            }

            final Locomotive train = open.model.getLocByName(MOVER);

            assertNotNull(train, "precondition: the database has no " + MOVER);

            showAnotherTrainThan(ui, train);

            assertTrue(Components.waitFor(() -> ui.getActiveLoc() != null
                && STANDING_BY.equals(ui.getActiveLoc().getName()), 10000), "precondition: the other train is not on show");

            Mouse.click(caption);

            assertTrue(Components.waitFor(() -> train.equals(ui.getActiveLoc()), 10000),
                "a click on a train's name on the diagram did not select that train");

            final LayoutLabel square = Components.find(ui.getContentPane(), LayoutLabel.class,
                l -> l.isShowing() && l.getWidth() > 0);

            assertNotNull(square, "precondition: no square is drawn on the diagram");

            Mouse.enter(square);

            assertNotNull(hovered(ui), "the pointer on a square did not report it");

            Mouse.exit(square);

            assertNull(hovered(ui), "the pointer leaving a square still reports it");
        }
    }

    /**
     * Puts the train on the button in use and another train on the next, which becomes the one on show: a name is found
     * by the buttons it is mapped to.
     */
    private static void showAnotherTrainThan(TrainControlUI ui, Locomotive train)
    {
        Components.run(() ->
        {
            ui.mapLocToCurrentButton(train.getName());

            Component next = null;

            for (Component button : MainWindow.<Map<Component, ?>>part(ui, "labelMapping").keySet())
            {
                if (next == null && !train.equals(ui.currentLocMapping().get(button))) next = button;
            }

            MainWindow.set(ui, "currentButton", next);

            ui.mapLocToCurrentButton(STANDING_BY);
        });
    }
}
