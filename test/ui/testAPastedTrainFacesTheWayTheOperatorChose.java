package ui;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Display;
import support.MainWindow;
import support.Railway;
import static support.StandingTrain.squareNamed;

/**
 * A train pasted onto a may-reverse square faces the way the operator said, on the railway itself (MT-394).  The
 * railway encodes a train's direction by which copy of a square it stands on, so this drives a real paste through the
 * window's own key door, with the two questions answered by the test (a modal dialog hung this suite once), and asks
 * the running layout which copy the train stands on.  Asked both ways, so whichever copy a broken paste lands on, one
 * claim is about the other heading and fails.
 *
 * @author Adam
 */
public class testAPastedTrainFacesTheWayTheOperatorChose
{
    private static final String SQUARE_NAME = "BottomMainB";

    private static Railway railway;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Layout layout;

    private static TileKey square;
    private static Locomotive train;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the paste door belongs to a window, and a window needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        railway = Railway.open("live-snapshot");

        model = railway.model;
        ui = railway.ui;
        session = railway.session();

        if (session == null) throw new AssertionError("no autonomy setup on this railway");

        model.parseAuto(session.buildConfiguration());

        layout = model.getAutoLayout();

        assertNotNull(layout, "the configuration did not build");

        square = squareNamed(session, SQUARE_NAME);

        assertTrue(session.stations().mayTurnTiles().contains(square), SQUARE_NAME + " is not a may-reverse square on this railway,"
            + " so no facing question is put there");

        Map<String, Side> copies = session.stations().facingsFor(square);

        assertTrue(copies.containsValue(Side.E) && copies.containsValue(Side.W), SQUARE_NAME
            + " does not hold both east and west here: " + copies);

        train = model.getLocByName("75 407 DB");

        if (train == null && !model.getLocList().isEmpty())
        {
            train = model.getLocByName(model.getLocList().get(0));
        }

        if (train == null) throw new AssertionError("this railway has no locomotives");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MainWindow.answerThePlacement(null, null, null);

        if (railway != null) railway.close();
    }

    /**
     * Chosen east, it stands facing east; testAPastedTrainShowsItsLocomotiveOnTheStation chooses west.
     */
    @Test
    public void testChosenEastItFacesEast() throws Exception
    {
        assertEquals(pasteFacing(Side.E), Side.E,
            "a train pasted onto " + SQUARE_NAME + " was told to face EAST and is standing on a copy"
            + " facing another way, so the paste is not following the answer in either direction");
    }

    /**
     * A train pasted onto a square that is no station says it can only be placed at a station, and asks nothing first
     * (OB-365).  Real dialogs, answered by {@link support.Answering}, which keeps what each one said: the only thing
     * asked is the notice.
     *
     * MUTATION: take the station check out of the paste door in TrainControlUI and the questions are asked again, so
     * this fails.
     */
    @Test
    public void testPastingOnASquareThatIsNoStationSaysSoAndAsksNothing() throws Exception
    {
        clearTheSquareAndTheTrain();

        final Point standOn = session.getStationIndex().speakerAt(layout, square);

        assertNotNull(standOn, "precondition: " + SQUARE_NAME + " has no Point to stand the train on");

        Components.run(() -> layout.moveLocomotive(train.getName(), standOn.getName(), false));

        askedByPressing(KeyEvent.VK_X);

        assertOnNoPoint("precondition: Control+X over " + SQUARE_NAME + " did not take the train off ", "");

        // The may-reverse square demoted: it keeps its turning copies and is no station, which is the square that
        // could be asked both questions and then refused.
        session.stations().setStation(square, false);

        try
        {
            rebuild();

            assertTrue(session.stations().mayTurnTiles().contains(square), "precondition: " + SQUARE_NAME + " is no longer a"
                + " may-reverse square once it is no station, so no question is put there");

            Point speaker = session.getStationIndex().speakerAt(layout, square);

            assertNotNull(speaker, "precondition: " + SQUARE_NAME + " has no Point once it is no station");

            assertTrue(ArrivalSidePrompt.wouldAsk(layout, speaker, true, session.stations().unbarredArrivalSides(square))
                || FacingPrompt.wouldAsk(session.stations().facingsFor(square).values()), "precondition: no question is put at "
                + SQUARE_NAME + " once it is no station, so this claim would assert nothing");

            // The rebuild stands the snapshot's trains again, this one among them.
            clearTheSquareAndTheTrain();

            MainWindow.answerThePlacement(null, null, null);

            List<String> asked = askedByPressing(KeyEvent.VK_V);

            assertEquals(asked, Collections.singletonList(I18n.t("autolayout.ui.errorTrainOnlyAtStation")),
                "pasting a train onto " + SQUARE_NAME + ", which is no station, should show the one notice and ask"
                + " nothing (OB-365), but the dialogs shown were: " + asked);

            assertOnNoPoint("the train was put on ", ", though " + SQUARE_NAME + " is no station");

            assertSame(MainWindow.cutTrain(ui), train, "the refused paste took the train off the clipboard");
        }
        finally
        {
            session.stations().setStation(square, true);

            rebuild();
        }
    }

    /** The train stands on no Point of the railway; `before` and `after` go round the name of one it does stand on. */
    private static void assertOnNoPoint(String before, String after)
    {
        for (Point point : layout.getPoints())
        {
            assertTrue(point.getCurrentLocomotive() != train, before + point.getName() + after);
        }
    }

    /**
     * Builds the railway again from the setup, as the other claims here found it.
     */
    private static void rebuild() throws Exception
    {
        model.parseAuto(session.buildConfiguration());

        layout = model.getAutoLayout();

        Components.drain(1);
    }

    /**
     * The pointer enters the square on the main window's diagram and a key is pressed there with Control held, as the
     * keyboard sends it, in one event-thread turn so the real pointer cannot move the hover between the two; the dialogs
     * that came of it, each answered with its first button.
     */
    private static List<String> askedByPressing(int keyCode) throws Exception
    {
        final LayoutLabel over = MainWindow.awaitTileIn(ui, ui, square);
        final Component keyboard = MainWindow.part(ui, "KeyboardTab");

        try (Answering answering = Answering.start(message -> null))
        {
            Components.run(() ->
            {
                long now = System.currentTimeMillis();

                over.dispatchEvent(new MouseEvent(over, MouseEvent.MOUSE_ENTERED, now, 0, over.getWidth() / 2,
                    over.getHeight() / 2, 0, false));

                keyboard.dispatchEvent(new KeyEvent(keyboard, KeyEvent.KEY_PRESSED, now, InputEvent.CTRL_DOWN_MASK, keyCode,
                    KeyEvent.CHAR_UNDEFINED));
                keyboard.dispatchEvent(new KeyEvent(keyboard, KeyEvent.KEY_RELEASED, now + 1, InputEvent.CTRL_DOWN_MASK,
                    keyCode, KeyEvent.CHAR_UNDEFINED));
            });

            Components.drain(1);

            return answering.asked();
        }
    }

    /**
     * Both questions name the square the way the diagram does, not by the copy the paste happened to pick: a split
     * square's Points are named with a heading ("BottomMainB (eastbound)") and both questions are ABOUT direction, so
     * the name put an arbitrary answer in the question (on an empty square any copy will do).
     *
     * MUTATION: name the square by its Point again in either question and this fails.
     */
    @Test
    public void testBothQuestionsNameTheSquare() throws Exception
    {
        pasteFacing(Side.W);

        assertEquals(FacingPrompt.lastAskedAboutForTests(), SQUARE_NAME, "the facing question named the square"
            + " by one of its copies, whose name states a direction the operator is being asked about (GUI-C7)");

        // THE ARRIVAL-SIDE QUESTION, put where it is asked: this paste does not ask it (the train fits and the walk
        // answers), so it is asked here of one of the square's copies directly, as the paste and the right-click
        // Place door ask it.
        Point copy = null;

        for (Point point : layout.getPoints())
        {
            if (point.getName().startsWith(SQUARE_NAME + " (")) copy = point;
        }

        assertNotNull(copy, "precondition: " + SQUARE_NAME + " has no copy named with a heading, so there is nothing"
            + " for this claim to catch");

        // Two ways in, given as the build's sides are, so the question is really put: what this asks about is the
        // name it is put with, not which squares it is put at.
        List<Side> sides = Arrays.asList(Side.E, Side.W);

        assertTrue(ArrivalSidePrompt.wouldAsk(layout, copy, true, sides), "precondition: the arrival-side question"
            + " is not asked at " + copy.getName() + ", so this claim would assert nothing");

        ArrivalSidePrompt.forPlacement(layout, copy, null, true, null, sides);

        assertEquals(ArrivalSidePrompt.lastAskedAboutForTests(), SQUARE_NAME, "the arrival-side question named"
            + " the square as " + ArrivalSidePrompt.lastAskedAboutForTests() + ", one of its copies, whose name states"
            + " a direction the operator is being asked about (GUI-C7)");
    }

    /**
     * A train pasted onto a station at rest shows the locomotive a run draws there, facing the way it was put, and
     * taken off by the cut it shows none (Adam: "when a train is standing somewhere, can we show its locomotive icon on
     * top of the station in the track diagram viewer, while maintaining editability? same icon as when a run is
     * started").
     *
     * Through the window's own key doors.  Each writes the setup, and the rebuild that follows tells the diagram.
     *
     * MUTATION: leave the parked trains out of the monitor's picture, and this fails; or have the chosen facing not
     * pick the copy it stands on (MT-394).
     */
    @Test
    public void testAPastedTrainShowsItsLocomotiveOnTheStation() throws Exception
    {
        MainWindow.showTheTrains(ui, session);

        assertEquals(pasteFacing(Side.W), Side.W, "precondition: the paste did not stand the train facing west");

        TileOverlay shown = MainWindow.awaitMark(ui, square, mark -> mark != null && mark.hasTrain());

        assertTrue(shown != null && shown.isParked(), "a train pasted onto " + SQUARE_NAME + " at rest shows no"
            + " locomotive there (Adam, 2026-10-01): " + shown);

        assertEquals(shown.getFacing(), Side.W, "the locomotive on " + SQUARE_NAME + " does not face the way the"
            + " train was put");

        // AND CUT, by the same door's Control+X
        final Object handled = MainWindow.keyOver(ui, square, KeyEvent.VK_X, true);

        assertEquals(handled, Boolean.TRUE, "precondition: the cut door did not take Control+X over " + SQUARE_NAME
            + ": " + handled);

        TileOverlay after = MainWindow.awaitMark(ui, square, mark -> mark == null || !mark.hasTrain());

        assertTrue(after == null || !after.hasTrain(), "the locomotive stayed on " + SQUARE_NAME + " after the train"
            + " was cut from it: " + after);
    }

    /**
     * Pastes the train onto the square with both questions answered, and says which way it now faces (null when it is
     * on none of the copies).
     */
    private static Side pasteFacing(Side chosen) throws Exception
    {
        clearTheSquareAndTheTrain();

        // The tail question comes first at a may-reverse square; any side the square offers will do,
        // because this class is about the heading, not about the tail.
        List<Side> sides = session.stations().unbarredArrivalSides(square);

        MainWindow.answerThePlacement(sides == null || sides.isEmpty() ? null : sides.get(0).name(), chosen, null);

        // No remembered heading, so the facing comes from the question and nothing else.
        MainWindow.setCutTrain(ui, train, null);

        final Object handled = MainWindow.keyOver(ui, square, KeyEvent.VK_V, true);

        Components.drain(1);

        assertEquals(handled, Boolean.TRUE,
            "the diagram's paste door did not take Control+V over " + SQUARE_NAME + ": " + handled);

        Point standing = layout.getLocomotiveLocation(train);

        assertNotNull(standing,
            "the paste over " + SQUARE_NAME + " put the train nowhere, so the door declined - and this"
            + " claim would otherwise report the heading of a train that was never placed");

        return session.stations().facingsFor(square).get(standing.getName());
    }

    /** Takes the chosen train off wherever it is, and anything off the square, on the running layout. */
    private static void clearTheSquareAndTheTrain() throws Exception
    {
        Components.run(() ->
        {
            for (Point point : layout.getPoints())
            {
                if (point.getCurrentLocomotive() == train) layout.moveLocomotive(null, point.getName(), true);
            }

            for (String copy : session.stations().facingsFor(square).keySet())
            {
                Point point = layout.getPoint(copy);

                if (point != null && point.getCurrentLocomotive() != null)
                {
                    layout.moveLocomotive(null, copy, true);
                }
            }
        });

        Components.drain(1);
    }
}
