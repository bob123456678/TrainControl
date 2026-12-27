package core;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.SkipException;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.SetupDirections;
import org.traincontrol.automationui.SetupLengths;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import support.Diagrams;
import support.Narrowed;
import support.Reflect;
import support.SourceOf;
import support.Trees;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.SetupChecks;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.LanguageFit;
import support.LayoutSandbox;
import support.Menus;
import support.Questions;
import support.Scenario;
import support.StationDoors;
import support.TestStation;

/**
 * Mass Assign Lengths and the Unmeasured Track display: which squares they ask for, and how a piece's whole length is
 * shared out.  Every leg on the pages autonomy uses is cut into PIECES at its switches (FR-087), each square in exactly
 * one piece, and a piece needs a length only while its TOTAL is 0: *"It is only indeterminate if the entire logical
 * segment has length 0."*
 *
 * @author Adam
 */
public class testMassAssignLengths
{
    private File folder;
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("tc-mass-assign-lengths").toFile();
        session = new AutonomySession(folder);
    }

    @AfterMethod
    public void tearDown()
    {
        closeEveryDialog();

        Trees.delete(folder);
    }

    /**
     * How many squares of Adam's own **1 - Main** the crossing prompt really asks about (MT-459 says "which may be
     * fewer"): only those four crossing-shaped squares that trains run over on BOTH roads.  Read off the frozen
     * snapshot.
     */
    @Test
    public void testHowManySharedSquaresHisOwnMainPageAsksAbout() throws Exception
    {
        onACopyOf("live-snapshot", (model, copy) ->
        {
            List<LayoutDiagram> pages = new ArrayList<>();

            for (String name : model.getLayoutList()) pages.add(model.getLayout(name));

            assertFalse(pages.isEmpty(), "precondition: the snapshot opened with no pages at all");

            session.open(pages);
            session.initialize("Lengths");
            session.rebuild();

            Set<TileKey> shared = session.lengths().sharedSquaresALengthRuleReads();

            long onMain = shared.stream().filter(square -> MAIN.equals(square.getPage())).count();

            assertEquals(onMain, 0,
                "the crossing prompt asks about " + onMain + " squares of 1 - Main.  It asked about"
                + " none when this was measured, and MT-459 tells him so - if it has moved, the entry"
                + " has gone stale: " + shared);

            assertFalse(shared.isEmpty(),
                "the rule found no shared squares anywhere on his railway, so the nought above says"
                + " nothing about 1 - Main");
        });
    }

    // ------------------------------------------------------------------------------------------------ which squares

    /**
     * Every leg is cut into pieces at its switches, each square is in one piece, and the switch is in none.  2,1 lies
     * BEFORE the switch on the way into the berth, and the branch to 3,0 leads to no station but is still a leg a route
     * runs along.
     */
    @Test
    public void testEveryLegIsCutIntoPiecesAtItsSwitches() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        assertEquals(tileSets(session.lengths().stretchesALengthRuleReads()),
            new HashSet<>(Arrays.asList(set(key(1, 1), key(2, 1)), set(key(4, 1), key(5, 1)), set(key(3, 0)))),
            "the pieces are the track either side of the switch and the branch: "
            + describe(session.lengths().stretchesALengthRuleReads()));

        assertEquals(session.lengths().switchesALengthRuleReads(), set(key(3, 1)), "the switch square is asked for on its own");

        assertNoSquareIsInTwoPieces(session.lengths().stretchesALengthRuleReads());
    }

    /** Two switches back to back leave no piece between them, and both are asked for as switches. */
    @Test
    public void testTwoSwitchesBackToBackLeaveNoPieceBetweenThem() throws IOException
    {
        openTwoSwitchesBackToBack();

        List<SetupLengths.Stretch> pieces = session.lengths().stretchesALengthRuleReads();

        assertFalse(pieces.isEmpty(), "precondition: the fixture built no legs at all");

        for (SetupLengths.Stretch piece : pieces)
        {
            assertFalse(piece.getTiles().isEmpty(), "an empty piece would be a prompt about nothing: " + describe(pieces));
            assertFalse(piece.getTiles().contains(key(2, 1)) || piece.getTiles().contains(key(3, 1)),
                "a switch square is inside a piece: " + describe(pieces));
        }

        assertEquals(session.lengths().switchesALengthRuleReads(), set(key(2, 1), key(3, 1)), "both switches are asked for");

        assertNoSquareIsInTwoPieces(pieces);
    }

    /**
     * A leg over a permanent turnout is cut there, as at a switch, and the turnout is asked for with the switches
     * (`GraphReducer.boundsTheRoom`, OB-233): a length typed for a piece must not be shared onto the turnout and the
     * track beyond it.  Here nothing else cuts the piece: the branch leads nowhere, so it is no shared square either.
     *
     * MUTATION: cut the pieces at `isSwitch()` alone again, and this fails.
     */
    @Test
    public void testAPermanentTurnoutCutsAPieceAsASwitchDoes() throws IOException
    {
        // 1,1 sensor - 2,1 - 3,1 permanent left, toe west and its branch north to nothing - 4,1 - 5,1 sensor.  Trains
        // trail it only, from 5,1 to 1,1.
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.CUSTOM_PERM_LEFT, 3, 1, 3, 0, 0);
        Diagrams.straight(page, 4, 1);
        Diagrams.feedback(page, 5, 1, 6, 12);

        openWithNothingSet(page);
        session.stations().setStation(key(1, 1), true);
        session.rebuild();

        assertTrue(timesOver(edge(key(5, 1), key(1, 1)), key(3, 1)) > 0,
            "precondition: the leg from 5,1 to 1,1 does not run over the permanent turnout");

        assertFalse(session.lengths().sharedSquaresALengthRuleReads().contains(key(3, 1)), "precondition: two legs run over the"
            + " turnout, so it is cut out as a shared square and this asks nothing about the switch rule");

        assertEquals(tileSets(session.lengths().stretchesALengthRuleReads()),
            new HashSet<>(Arrays.asList(set(key(1, 1), key(2, 1)), set(key(4, 1), key(5, 1)))), "a leg over a"
            + " permanent turnout is one piece, so a length typed for it is shared onto the turnout and the track"
            + " beyond it, where the room walk stops (OB-233): " + describe(session.lengths().stretchesALengthRuleReads()));

        assertEquals(session.lengths().switchesALengthRuleReads(), set(key(3, 1)), "the permanent turnout is not asked for with"
            + " the switches, though the room walk ends at it as at a switch");
    }

    /** A piece is measured once its total is above 0, and a square inside it may hold 0. */
    @Test
    public void testAPieceIsMeasuredWhenItsTotalIsAboveZero() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        session.lengths().setTileLength(key(4, 1), 3);

        assertFalse(session.lengths().squaresNeedingALength().contains(key(5, 1)),
            "a square inside a piece that has a length is still highlighted - the whole piece is what is measured, and"
            + " a short square may rightly hold nothing");

        assertTrue(session.lengths().squaresNeedingALength().contains(key(2, 1)),
            "control: the unmeasured piece before the switch is no longer highlighted");

        session.lengths().setTileLength(key(4, 1), 0);

        assertTrue(session.lengths().squaresNeedingALength().contains(key(4, 1)),
            "a piece set back to 0 is measured again, but 0 and 'not given' are the same thing in the store");
    }

    /** The walk is per page: a piece on another page is not asked for from this one. */
    @Test
    public void testTheWalkAsksOnlyAboutThisPage() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        assertEquals(session.lengths().stretchesNeedingALengthOn("main").size(), 3, "the pieces on this page were not offered");
        assertTrue(session.lengths().stretchesNeedingALengthOn("elsewhere").isEmpty(),
            "a page with no track on it was offered a piece from another page");
        assertEquals(session.lengths().switchesNeedingALengthOn("main"), set(key(3, 1)));
        assertTrue(session.lengths().switchesNeedingALengthOn("elsewhere").isEmpty());
    }

    // ------------------------------------------------------------------------------------------------ sharing it out

    /**
     * Units never cross a switch: the room past it is exactly the piece past it, and the leg adds up.  Asked of the
     * reducer the running layout is built from, so this is the number the room rule and the FR-087 allowance will read.
     */
    @Test
    public void testUnitsNeverCrossASwitch() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        assertTrue(session.lengths().assignStretchLength(piece(key(1, 1)), 5));
        assertTrue(session.lengths().assignStretchLength(piece(key(4, 1)), 7));
        assertTrue(session.lengths().assignSwitchLength(session.lengths().switchesNeedingALengthOn("main"), 2));
        assertTrue(session.lengths().assignStretchLength(piece(key(3, 0)), 1), "the branch is a piece of its own");

        session.rebuild();

        GraphReducer.ReducedEdge in = edge(key(1, 1), key(5, 1));

        assertEquals(in.getRoomAtTheEnd(), 7,
            "the room past the switch is not the piece past the switch, so a share of it landed on the switch or before it");

        assertEquals(in.getLength(), length(2, 1) + 2 + 7,
            "the leg does not add up to the track before the switch, the switch and the piece past it");

        assertTrue(session.lengths().squaresNeedingALength().isEmpty(), "everything has a length and something is still highlighted");
    }

    /**
     * The unit over goes to the square a train stands on first: that square's length is an allowance the tail and berth
     * walks never spend, so a unit there is a unit less of rail they can spend, the refusing direction.
     */
    @Test
    public void testTheUnitOverGoesToTheSquareATrainStandsOn() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        assertTrue(session.lengths().assignStretchLength(piece(key(5, 1)), 7), "a whole length the piece can hold was refused");

        assertEquals(length(5, 1) + length(4, 1), 7, "the shares do not add up to what was typed");
        assertEquals(length(5, 1), 4, "the unit over should go to the berth, whose length is not spent by its own tail");
        assertEquals(length(4, 1), 3);
    }

    /**
     * Fewer units than squares can be entered, and so can 0, which answers the piece and reads as no length (OB-274).
     * Adam: *"allow a length of 0 as a length that is set deliberately ... same meaning to the model, but this will
     * allow everything to get assigned without what appears to be a skip."*
     */
    @Test
    public void testFewerUnitsThanSquaresCanBeEnteredAndZeroIsAnAnswer() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        SetupLengths.Stretch beforeTheSwitch = piece(key(1, 1));

        assertEquals(session.lengths().leastWholeLengthOf(beforeTheSwitch), 0, "the least a piece can be given is 0 since OB-274");

        assertTrue(pieceNeedsALength(key(1, 1)), "precondition: the piece is not asked about before anything is typed");

        assertTrue(session.lengths().assignStretchLength(beforeTheSwitch, 0), "0 was refused, though it is now an answer");

        assertEquals(length(1, 1) + length(2, 1), 0, "a deliberate 0 reads as a length");

        assertFalse(pieceNeedsALength(key(1, 1)),
            "a piece answered 0 is still offered by the walk - the phantom skip OB-274 is about");

        assertFalse(session.lengths().squaresNeedingALength().contains(key(2, 1)),
            "a square answered 0 is still highlighted as needing a length");

        assertFalse(session.getStore().measuresAnyTrack(), "a deliberate 0 made the railway read as measured");

        // CONTROL, on the other piece of the same railway: one unit over two squares is still shared and still measures.
        SetupLengths.Stretch theBerth = piece(key(5, 1));

        assertTrue(session.lengths().assignStretchLength(theBerth, 1), "one unit over two squares was refused");
        assertEquals(length(5, 1) + length(4, 1), 1);
        assertFalse(pieceNeedsALength(key(5, 1)), "a piece whose total is now 1 is still asked for");
    }

    /** 0 answers the switches too, and a switch already measured keeps its length (OB-274). */
    @Test
    public void testZeroAnswersTheSwitchesAndKeepsAMeasuredOne() throws IOException
    {
        openTwoSwitchesBackToBack();

        session.lengths().setTileLength(key(2, 1), 3);

        Set<TileKey> switches = session.lengths().switchesNeedingALengthOn("main");

        assertEquals(switches, set(key(3, 1)), "precondition: the switch without a length is the one asked about");

        assertTrue(session.lengths().assignSwitchLength(Arrays.asList(key(2, 1), key(3, 1)), 0),
            "0 was refused for the switches");

        assertTrue(session.lengths().switchesNeedingALengthOn("main").isEmpty(), "a switch answered 0 is still offered");
        assertFalse(session.lengths().squaresNeedingALength().contains(key(3, 1)), "a switch answered 0 is still highlighted");
        assertEquals(length(3, 1), 0, "a switch answered 0 reads as a length");
        assertEquals(length(2, 1), 3, "answering 0 overwrote the switch that was already measured");
    }

    /**
     * One turnout length goes to every switch on the page that has none, and a switch already measured keeps its own.
     */
    @Test
    public void testOneTurnoutLengthGoesToEverySwitchStillWithout() throws IOException
    {
        openTwoSwitchesBackToBack();

        session.lengths().setTileLength(key(2, 1), 3);

        assertEquals(session.lengths().switchesNeedingALengthOn("main"), set(key(3, 1)), "a measured switch is asked for again");

        assertTrue(session.lengths().assignSwitchLength(session.lengths().switchesNeedingALengthOn("main"), 2));

        assertEquals(length(3, 1), 2, "the switch without a length did not get the turnout length");
        assertEquals(length(2, 1), 3, "the switch that already had a length was overwritten");
    }

    // ------------------------------------------------------------------------------------------------ the display

    /**
     * The highlight is a display choice, and it marks the pieces and switches still needing a length.  Asked of the
     * editor's own `annotationFor`; the toggle is set directly so the test does not write Adam's remembered view
     * settings.
     */
    @Test
    public void testTheHighlightIsADisplayChoiceAndMarksWhatIsStillUnmeasured() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = panel();

        panel.getShowUnmeasured().setSelected(false);

        assertFalse(marked(panel, key(4, 1)), "the highlight showed with the display choice off");

        panel.getShowUnmeasured().setSelected(true);

        for (TileKey square : Arrays.asList(key(1, 1), key(2, 1), key(3, 1), key(4, 1), key(5, 1), key(3, 0)))
        {
            assertTrue(marked(panel, square), square + " is on a leg with no length and is not highlighted");
        }
    }

    /**
     * An edit through Control+E updates the highlight.  It reaches `promptLengthFor` -> `applyLength` ->
     * `setupChanged()` and never the panel's `refresh()`, which forgot the highlighted squares.  The dialog cannot be
     * driven here, so the write is made the way `applyLength` makes it and `setupChanged` is called as it calls it.
     */
    @Test
    public void testAnEditThroughControlEUpdatesTheHighlight() throws Exception
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = panel();

        panel.getShowUnmeasured().setSelected(true);

        assertTrue(marked(panel, key(4, 1)), "precondition: the square is highlighted before it is measured");

        session.lengths().setTileLength(key(4, 1), 3);

        AutonomyPanel.setupChanged(panel);

        assertFalse(marked(panel, key(4, 1)), "the square was measured through Control+E's path and is still amber");
        assertFalse(marked(panel, key(5, 1)), "the rest of a piece that now has a length is still amber");
    }

    /** A square whose only mark is "needs a length" still paints (FR-005). */
    @Test
    public void testASquareMarkedOnlyAsUnmeasuredIsNotBlank()
    {
        TileAnnotation plain = new TileAnnotation(null, -1, false);
        TileAnnotation marked = new TileAnnotation(null, -1, false).needsALength();

        assertTrue(plain.isBlank(), "control: an annotation with nothing on it is blank");
        assertFalse(marked.isBlank(), "a square whose only mark is 'needs a length' would never be painted");
        assertNotEquals(marked, plain, "the mark is left out of equals, so a repaint could be skipped as unchanged");
        assertNotEquals(marked.hashCode(), plain.hashCode(), "the mark is left out of hashCode");
    }

    /**
     * Escape stops the walk rather than writing what was typed.  JDK 8's option pane answers Escape with
     * `Integer.valueOf(CLOSED_OPTION)`, not null, so the one decision both dialogs make through must read it as a stop.
     */
    @Test
    public void testEscapeStopsRatherThanAnswering()
    {
        Object[] answers = { "OK", "Skip", "Cancel" };

        assertEquals(AutonomyEditorPanel.dialogAnswer(Integer.valueOf(JOptionPane.CLOSED_OPTION), answers),
            AutonomyEditorPanel.ANSWER_STOP, "Escape read the field instead of stopping");

        assertEquals(AutonomyEditorPanel.dialogAnswer(null, answers), AutonomyEditorPanel.ANSWER_STOP, "the close box");
        assertEquals(AutonomyEditorPanel.dialogAnswer("Cancel", answers), AutonomyEditorPanel.ANSWER_STOP, "Cancel");
        assertEquals(AutonomyEditorPanel.dialogAnswer("Skip", answers), AutonomyEditorPanel.ANSWER_SKIP, "Skip");
        assertEquals(AutonomyEditorPanel.dialogAnswer("OK", answers), AutonomyEditorPanel.ANSWER_OK, "OK");
    }

    /**
     * The walk's prompt comes back where it was left, and a new round starts afresh (Adam, MT-454: *"make sure it
     * remembers its location unless I reopen a new mass assignment round from the right click menu."*).
     */
    @Test
    public void testTheWalkPromptStaysWhereItWasLeftUntilANewRound() throws Exception
    {
        needsADisplay();

        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        Point movedTo = new Point(37, 41);

        Components.press(AutonomyPanel.bulkItem(panel, LENGTHS));

        JDialog first = awaitPrompt(LENGTHS);

        Components.run(() -> first.setLocation(movedTo));

        Questions.answer(first, SKIP);

        Point secondAt = cancelTheWalk(LENGTHS);

        assertEquals(secondAt, movedTo, "the next prompt of the same walk was centred again instead of opening where"
            + " the last one was left - Adam: \"every skip press re centers it\"");

        Components.press(AutonomyPanel.bulkItem(panel, LENGTHS));

        assertNotEquals(cancelTheWalk(LENGTHS), movedTo, "a new round from the menu opened where the last round left its prompt");
    }

    /** A number typed and answered with OK is the first piece's length, and the walk moves on (MT-454). */
    @Test
    public void testTheNumberTypedInTheLengthsWalkIsWritten() throws Exception
    {
        needsADisplay();

        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        Components.press(AutonomyPanel.bulkItem(panel, LENGTHS));

        enter(LENGTHS, "3");

        cancelTheWalk(LENGTHS);

        long written = session.lengths().stretchesALengthRuleReads().stream().filter(piece ->
            piece.getTiles().stream().mapToInt(this::length).sum() == 3).count();

        assertEquals(written, 1, "OK after typing 3 did not give the first piece its length before moving on");
    }

    // ------------------------------------------------------------------------------------------------ station maxima

    /**
     * The stations Mass Assign Station Max Train Lengths asks about: those on this page with no maximum, row by row.
     * Nothing here is measured and no locomotive has a length, where the `NO_MAX_TRAIN_LENGTH` notice stays quiet; the
     * walk must not, because opening it is saying lengths are being modeled.
     */
    @Test
    public void testTheMaximumWalkAsksAboutStationsWithNone() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        session.stations().setStation(key(3, 0), true);
        setMaximum(key(3, 0), 6);

        assertFalse(session.getStore().measuresAnyTrack(), "precondition: something on this railway is measured");

        assertEquals(session.lengths().stationsWithoutAMaximumOn("main"), Arrays.asList(key(5, 1)),
            "the stations without a maximum are not the ones asked about - 3,0 has one and 1,1 is no station");

        setMaximum(key(3, 0), 0);

        assertEquals(session.lengths().stationsWithoutAMaximumOn("main"), Arrays.asList(key(3, 0), key(5, 1)),
            "a maximum of 0 is any length, so that station is asked about too - and the upper row first");

        assertTrue(session.lengths().stationsWithoutAMaximumOn("elsewhere").isEmpty(), "a station on another page was offered");
    }

    /**
     * A maximum of 0 is refused, and a station that already has one keeps it: 0 is "any length"
     * (`Point.validateTrainLength`).
     */
    @Test
    public void testAMaximumOfZeroIsRefusedAndOneAlreadySetIsKept() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        assertFalse(session.lengths().assignMaxTrainLength(key(5, 1), 0), "a maximum of 0 was taken");
        assertNull(maximum(key(5, 1)), "a refused 0 was written anyway");

        assertTrue(session.lengths().assignMaxTrainLength(key(5, 1), 8), "a real maximum was refused");
        assertEquals(maximum(key(5, 1)), 8);

        assertFalse(session.lengths().assignMaxTrainLength(key(5, 1), 9), "a station that has a maximum was given another");
        assertEquals(maximum(key(5, 1)), 8, "the maximum already set was overwritten");

        assertFalse(session.lengths().assignMaxTrainLength(key(1, 1), 5), "a square that is not a station was given a maximum");
    }

    /**
     * The walk itself: a maximum typed and answered with OK is written to the station asked about, and the walk moves
     * on.
     */
    @Test
    public void testTheMaximumWalkWritesWhatIsTypedAndMovesOn() throws Exception
    {
        needsADisplay();

        openBerthBehindASwitch(key(5, 1));

        session.stations().setStation(key(3, 0), true);

        assertEquals(session.lengths().stationsWithoutAMaximumOn("main"), Arrays.asList(key(3, 0), key(5, 1)), "precondition");

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        Components.press(AutonomyPanel.bulkItem(panel, MAXIMA));

        enter(MAXIMA, "7");

        Questions.answer(awaitPrompt(MAXIMA), SKIP);

        awaitTheWalksEnd(MAXIMA);

        assertEquals(maximum(key(3, 0)), 7,
            "the maximum typed for the first station was not written to it");

        assertNull(maximum(key(5, 1)), "the skipped station was given a maximum");

        assertEquals(session.lengths().stationsWithoutAMaximumOn("main"), Arrays.asList(key(5, 1)),
            "the walk's own list does not know the first station now has a maximum");
    }

    /**
     * Clear All Station Max Train Lengths takes every maximum off, on every page, and counts only the ones above 0.
     * The second page is the half a per-page clear would fail; the 0 is the half that would count stations with nothing
     * to lose, because the setup writes an explicit 0 on every destination.
     */
    @Test
    public void testClearAllMaxTrainLengthsClearsEveryPage() throws IOException
    {
        openBerthAndASecondPage();

        setMaximum(key(5, 1), 8);
        session.stations().setStation(key(3, 0), true);
        setMaximum(key(3, 0), 0);
        setMaximum(new TileKey("other", 3, 1), 5);

        assertEquals(new HashSet<>(session.lengths().tilesWithAMaxTrainLength()),
            set(key(5, 1), new TileKey("other", 3, 1)), "the stations with a maximum are not the ones counted");

        assertEquals(session.lengths().clearEveryMaxTrainLength(), 2, "the clear did not report the two maxima it took");

        assertNull(maximum(key(5, 1)), "the maximum on this page survived");
        assertNull(maximum(new TileKey("other", 3, 1)),
            "the maximum on the other page survived - Clear All is across every page");

        assertTrue(session.lengths().tilesWithAMaxTrainLength().isEmpty());

        assertTrue(session.lengths().stationsWithoutAMaximumOn("main").contains(key(5, 1)),
            "Mass Assign Station Max Train Lengths does not offer the station whose maximum was just cleared");
    }

    /**
     * The menu item sits with the other clears, carries the count, grays when there is nothing to clear, and its
     * tooltip is the short form of the sentence the confirmation shows (FR-112).
     */
    @Test
    public void testTheClearMaxTrainLengthsItemCountsAndGreys() throws Exception
    {
        openBerthAndASecondPage();

        setMaximum(key(5, 1), 8);
        setMaximum(new TileKey("other", 3, 1), 5);

        AutonomyEditorPanel panel = panel();

        JMenuItem item = clearMaximaItem(panel);

        assertNotNull(item, "the Bulk Tools menu has no Clear All Station Max Train Lengths item");
        assertTrue(item.isEnabled(), "the item is greyed with two maxima to clear");
        assertEquals(item.getText(), I18n.f("autolayout.ui.menuClearAllMaxTrainLengths", 2));
        assertEquals(stripped(item.getToolTipText()),
            I18n.f("autosetup.ui.tipClearAllMaxTrainLengths", 2),
            "the tooltip is not the short form of the sentence the confirmation shows");

        session.lengths().clearEveryMaxTrainLength();

        item = clearMaximaItem(panel);

        assertFalse(item.isEnabled(), "the item offers to clear maxima on a railway that has none");
        assertEquals(stripped(item.getToolTipText()),
            I18n.t("autosetup.ui.infoNoMaxTrainLengthsToClear"), "the greyed item does not say why");
    }

    /** The item, off the Bulk Tools menu as the right-click menu builds it, found by the clear it sits after. */
    private static JMenuItem clearMaximaItem(AutonomyEditorPanel panel)
    {
        List<JMenuItem> items = bulkItems(panel);

        return items.get(items.indexOf(clearLengthsItem(items)) + 1);
    }

    /** The Clear All Track Lengths item, whose label carries a count. */
    private static JMenuItem clearLengthsItem(List<JMenuItem> items)
    {
        String label = Questions.before(I18n.t("autolayout.ui.menuClearAllTrackLengths"), "(");

        return items.stream().filter(item -> item != null && item.getText().startsWith(label)).findFirst()
            .orElseThrow(() -> new AssertionError("precondition: Bulk Tools has no item starting " + label));
    }

    /** The items of Bulk Tools as the right-click menu builds it, null for a line between two. */
    private static List<JMenuItem> bulkItems(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() ->
        {
            JMenu bulk = panel.buildBulkMenuForTest();
            List<JMenuItem> items = new ArrayList<>();

            for (int i = 0; i < bulk.getItemCount(); i++) items.add(bulk.getItem(i));

            return items;
        });
    }

    // ---------------------------------------------------------------- on his railway (MT-518, 519, 520, 521, 530)

    private static final String MAIN = "1 - Main";
    private static final String BOTTOM = "2 - Bottom";

    /**
     * On the frozen copy of Adam's railway, Clear All Station Max Train Lengths asks first; No changes nothing, and Yes
     * takes the maximum off every station on every page and says how many (MT-518, MT-519).  Each maximum is read from
     * the station's Maximum train length field (FR-111).
     *
     * MUTATION: clear on No, clear one page only, or say a count other than the item's, and this fails naming it.
     */
    @Test
    public void testClearAllMaximaOnHisRailwayAsksAndClearsEveryPage() throws Exception
    {
        needsADisplay();

        onHisRailway((model, copy) ->
        {
            Map<TileKey, Object> before = maxima();

            TileKey onMain = firstOn(before.keySet(), MAIN);
            TileKey onBottom = firstOn(before.keySet(), BOTTOM);

            assertNotNull(onMain, "precondition: no station on " + MAIN + " has a maximum on the frozen railway, so"
                + " the steps' first right-click has nothing to show: " + before);

            assertNotNull(onBottom, "precondition: no station on " + BOTTOM + " has a maximum on the frozen railway,"
                + " so \"every page\" is not asked: " + before);

            int count = before.size();

            AutonomyEditorPanel panel = StationDoors.inAWindow(session, MAIN);

            JMenuItem item = clearMaximaItem(panel);

            assertNotNull(item, "the Bulk Tools menu has no Clear All Station Max Train Lengths item");

            assertEquals(item.getText(), I18n.f("autolayout.ui.menuClearAllMaxTrainLengths",
                count), "the item does not carry the number of stations with a maximum");

            assertEquals(confirm(item, item.getText(), Questions.NO).startsOn, Questions.NO, "the confirmation does not start on"
                + " No");

            assertEquals(maxima(), before, "answered No, Clear All Station Max Train Lengths changed a maximum (MT-518)");

            assertEquals(maximumShown(MAIN, onMain), shownAs(before.get(onMain)), "answered No, Station Settings of "
                + session.getStore().getPointName(onMain) + " does not show its maximum (MT-518 step 4)");

            assertEquals(maximumShown(BOTTOM, onBottom), shownAs(before.get(onBottom)), "answered No, Station Settings"
                + " of " + session.getStore().getPointName(onBottom) + " does not show its maximum (MT-518 step 4)");

            confirm(item, item.getText(), Questions.YES);

            assertEquals(AutonomyPanel.hint(panel), I18n.f("autosetup.ui.infoMaxTrainLengthsCleared", count),
                "the hint line does not say the " + count + " stations the item named were cleared (MT-519 step 3)");

            assertTrue(session.lengths().tilesWithAMaxTrainLength().isEmpty(), "answered Yes, a maximum survived - Clear All is"
                + " across every page (MT-519): " + session.lengths().tilesWithAMaxTrainLength());

            String any = shownAs(0);

            assertEquals(maximumShown(MAIN, onMain), any, "answered Yes, Station Settings of "
                + session.getStore().getPointName(onMain) + " on " + MAIN + " does not show any length (MT-519 step 4)");

            assertEquals(maximumShown(BOTTOM, onBottom), any, "answered Yes, Station Settings of "
                + session.getStore().getPointName(onBottom) + " on " + BOTTOM + " does not show any length (MT-519"
                + " step 4)");
        });
    }

    /**
     * On the frozen railway with every maximum cleared (MT-519), Mass Assign Station Max Train Lengths on 1 - Main asks
     * about each station in turn, naming and outlining it, refuses 0, takes a number answered with OK, and ends on
     * Cancel (MT-520, MT-521).
     *
     * MUTATION: write the refused 0, stop outlining the station, or name another in the prompt, and this fails.
     */
    @Test
    public void testTheMaximumWalkOnHisRailway() throws Exception
    {
        needsADisplay();

        onHisRailway((model, copy) ->
        {
            session.lengths().clearEveryMaxTrainLength();

            List<TileKey> stations = session.lengths().stationsWithoutAMaximumOn(MAIN);

            assertTrue(stations.size() >= 2, "precondition: " + MAIN + " has fewer than two stations to ask about, so"
                + " the walk moving on is not seen: " + stations);

            TileKey first = stations.get(0);
            TileKey second = stations.get(1);

            Object firstBefore = maximum(first);
            Object secondBefore = maximum(second);

            AutonomyEditorPanel panel = StationDoors.inAWindow(session, MAIN);

            Components.press(AutonomyPanel.bulkItem(panel, MAXIMA));

            JDialog prompt = awaitPrompt(MAXIMA);

            String question = I18n.f("autosetup.ui.promptMassAssignMaxTrainLength", 1,
                stations.size(), AutonomyPanel.nameInAWalk(panel, first));

            assertEquals(Questions.words(prompt).trim(), question, "the first prompt does not name the station and which of"
                + " how many it is (MT-520)");

            assertEquals(selectionOf(panel), Collections.singleton(first), "the station asked about is not"
                + " the one outlined (MT-520)");

            enter(MAXIMA, "0");

            assertEquals(closeTheRefusal(), I18n.t("autosetup.ui.errorMaxTrainLengthZero"),
                "0 was not refused with the sentence that says 0 means any length (MT-521)");

            prompt = awaitPrompt(MAXIMA);

            assertEquals(Questions.words(prompt).trim(), question, "after refusing 0 the walk did not ask about the same"
                + " station again (MT-521)");

            assertEquals(maximum(first), firstBefore, "a refused 0 was written"
                + " (MT-521)");

            enter(MAXIMA, "7");

            JDialog next = awaitPrompt(MAXIMA);

            assertEquals(Questions.words(next).trim(), I18n.f("autosetup.ui.promptMassAssignMaxTrainLength",
                2, stations.size(), AutonomyPanel.nameInAWalk(panel, second)), "after OK the walk did not move on to the next"
                + " station (MT-520 step 3)");

            cancelTheWalk(MAXIMA);

            assertEquals(maximum(first), 7, "the number typed and entered was not"
                + " recorded for " + session.getStore().getPointName(first) + " (MT-520)");

            assertEquals(maximumShown(MAIN, first), shownAs(7), "Station Settings of "
                + session.getStore().getPointName(first) + " does not show the number typed (MT-520 step 5)");

            assertEquals(maximum(second), secondBefore, "Cancel gave the next station"
                + " a maximum");

            assertTrue(selectionOf(panel).isEmpty(), "the outline stayed on the diagram after the walk ended");
        });
    }

    /**
     * On the frozen railway's 2 - Bottom, after Clear All Track Lengths, Mass Assign Lengths asks for the squares two
     * roads cross on their own; one length typed there goes to every one of them and takes their highlight away
     * (MT-530).
     *
     * MUTATION: put a crossing back into a stretch, give the answer to one crossing only, or leave it highlighted, and
     * this fails.
     */
    @Test
    public void testTheCrossingPromptOnHisBottomPage() throws Exception
    {
        needsADisplay();

        onHisRailway((model, copy) ->
        {
            AutonomyEditorPanel panel = StationDoors.inAWindow(session, BOTTOM);

            JMenuItem clear = clearLengthsItem(bulkItems(panel));

            confirm(clear, clear.getText(), Questions.YES);

            Set<TileKey> crossings = session.lengths().sharedSquaresALengthRuleReads().stream()
                .filter(square -> BOTTOM.equals(square.getPage())).collect(Collectors.toSet());

            assertFalse(crossings.isEmpty(), "precondition: " + BOTTOM + " has no square two roads cross, so there is"
                + " no crossing prompt to reach");

            for (TileKey crossing : crossings)
            {
                assertEquals(length(crossing), 0, "precondition: Clear All Track Lengths left"
                    + " crossing " + crossing + " with a length");
            }

            assertTrue(session.lengths().squaresNeedingALength().containsAll(crossings), "precondition: the cleared crossings"
                + " are not highlighted, so losing the highlight would say nothing");

            Components.press(AutonomyPanel.bulkItem(panel, LENGTHS));

            String crossingPrompt = I18n.f("autosetup.ui.promptMassAssignCrossings",
                crossings.size());

            String stretchPrompt = Questions.before(I18n.t("autosetup.ui.promptMassAssignLength"), "{");

            String text = null;

            int stretches = 0;

            for (int asked = 0; asked < 400; asked++)
            {
                JDialog prompt = awaitPrompt(LENGTHS);

                text = Questions.words(prompt).trim();

                if (text.equals(crossingPrompt)) break;

                if (text.startsWith(stretchPrompt))
                {
                    stretches++;

                    Set<TileKey> outlined = selectionOf(panel);

                    outlined.retainAll(crossings);

                    assertTrue(outlined.isEmpty(), "a stretch prompt before the crossings included " + outlined
                        + " (MT-530): " + text);
                }

                Questions.answer(prompt, SKIP);
            }

            assertEquals(text, crossingPrompt, "the walk did not come to a prompt for the " + crossings.size()
                + " squares two roads cross on " + BOTTOM);

            assertTrue(stretches > 0, "CONTROL: no stretch prompt came before the crossings, so none of them including"
                + " a crossing says nothing");

            assertEquals(selectionOf(panel), crossings, "the crossing prompt does not"
                + " outline the squares it asks about");

            enter(LENGTHS, "3");

            // The walk goes on to ask for more
            closeEveryDialog();

            for (TileKey crossing : crossings)
            {
                assertEquals(length(crossing), 3, "crossing " + crossing + " did not take the"
                    + " one length typed (MT-530)");
            }

            Set<TileKey> still = new HashSet<>(session.lengths().squaresNeedingALength());

            still.retainAll(crossings);

            assertTrue(still.isEmpty(), "crossings still highlighted after they took a length (MT-530): " + still);
        });
    }

    /**
     * On the frozen railway, One-Way Run is grayed on 4 - Combined (left out of autonomy), button and Bulk Tools item;
     * armed on 1 - Main, it is put down and grayed when Exclude Page is ticked and answered Yes (MT-568).
     * `testTheOneWayButtonIsGreyedAndPutDownOnAPageLeftOut` holds the same on a fixture.
     *
     * MUTATION: leave the button live or armed on a page left out, or drop the item's tooltip, and this fails.
     */
    @Test
    public void testOneWayRunOnHisRailwayIsGreyedWhereThePageIsLeftOut() throws Exception
    {
        needsADisplay();

        onHisRailway((model, copy) ->
        {
            assertTrue(session.getStore().getExcludedPages().contains(LEFT_OUT), "precondition: " + LEFT_OUT + " is not"
                + " left out of autonomy on the frozen railway");

            AutonomyEditorPanel there = StationDoors.inAWindow(session, LEFT_OUT);

            assertFalse(oneWay(there).isEnabled(), "the One-Way Run button is offered on " + LEFT_OUT + ", which"
                + " is left out of autonomy (MT-568 step 2)");

            AbstractButton item = AutonomyPanel.bulkItem(there, I18n.t("autosetup.ui.toolOneWay"));

            assertFalse(item.isEnabled(), "Bulk Tools > One-Way Run is offered on " + LEFT_OUT + " (MT-568 step 2)");

            assertEquals(stripped(item.getToolTipText()),
                I18n.t("autosetup.ui.infoPageLeftOutNothingToMeasure"), "the greyed One-Way Run"
                + " item's tooltip does not say the page is left out (MT-568 step 2)");

            AutonomyEditorPanel main = StationDoors.inAWindow(session, MAIN);

            AbstractButton oneWay = oneWay(main);

            Components.run(oneWay::doClick);

            String first = I18n.t("autosetup.ui.promptOneWayFrom");

            assertTrue(oneWay.isSelected() && AutonomyPanel.hint(main).contains(first), "precondition: One-Way Run"
                + " did not arm on " + MAIN + ", or does not ask for the first square: " + AutonomyPanel.hint(main));

            confirm(main.getExcludePage(), I18n.t("autosetup.ui.btnExcludeThisPage"), Questions.YES);

            assertTrue(session.getStore().getExcludedPages().contains(MAIN), "precondition: answered Yes, " + MAIN
                + " was not left out");

            assertFalse(oneWay.isEnabled(), "with " + MAIN + " left out, the One-Way Run button is still offered"
                + " (MT-568 step 3)");

            assertFalse(oneWay.isSelected(), "with " + MAIN + " left out, One-Way Run is still pressed - a click waits"
                + " for its second square (MT-568 step 3)");

            assertFalse(AutonomyPanel.hint(main).contains(first), "with " + MAIN + " left out, the hint still asks"
                + " for the first square (MT-568 step 3): " + AutonomyPanel.hint(main));
        });
    }

    /** The page of the frozen railway left out of autonomy, which MT-568 opens. */
    private static final String LEFT_OUT = "4 - Combined";

    private static AbstractButton oneWay(AutonomyEditorPanel panel)
    {
        return AutonomyPanel.toolButton(panel, AutonomyEditorPanel.Tool.ONE_WAY);
    }

    private static String stripped(String html)
    {
        return html == null ? null : html.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&").trim();
    }

    /** What a refusal over the walk's prompt says - its message, as read - after closing it as its OK does. */
    private static String closeTheRefusal()
    {
        JOptionPane refusal = Questions.awaitPane(null, 10000);

        assertNotNull(refusal, "the walk did not refuse with a message");

        Components.run(() -> refusal.setValue(JOptionPane.OK_OPTION));

        return stripped(String.valueOf(refusal.getMessage()));
    }

    /**
     * Closes every dialog still showing, as Escape closes it, until none is left; a walk asks again a moment after a
     * refusal.
     */
    private static void closeEveryDialog()
    {
        for (int round = 0; round < 50; round++)
        {
            // Returns once the walk has reached its next modal prompt, or finished: the prompt pumps what is queued.
            Components.settle();

            JOptionPane asked = Questions.awaitPane(null, 0);

            if (asked == null) return;

            Components.run(() -> asked.setValue(JOptionPane.CLOSED_OPTION));
        }
    }

    /**
     * The claim on a copy of a railway (OB-111), a folder under `test/layouts` or, with null, the fixture; every dialog
     * closed, the model stopped and the copy closed after.
     */
    private static void onACopyOf(String railway, OnTheRailway claim) throws Exception
    {
        LayoutSandbox copy = null;

        try
        {
            copy = railway == null ? LayoutSandbox.open() : LayoutSandbox.open(Scenario.folderFor(railway));

            MarklinControlStation model = TestStation.simulated();

            try
            {
                claim.run(model, copy);
            }
            finally
            {
                closeEveryDialog();

                model.stop();
            }
        }
        finally
        {
            if (copy != null) copy.close();
        }
    }

    /** The claim on the frozen copy of his railway, opened into this class's session as the window opens it. */
    private void onHisRailway(OnTheRailway claim) throws Exception
    {
        onACopyOf("live-snapshot", (model, copy) ->
        {
            session = new AutonomySession(copy.getFolder());

            session.open(LayoutSandbox.wiredPages(model));

            claim.run(model, copy);
        });
    }

    /**
     * Whatever a page is called, Mass Assign Lengths asks for the same 13 pieces, of the same squares: a leg that crosses
     * pages never takes a square from a leg on one page (OB-684).
     *
     * MUTATION: in `SetupLengths.legKey`, let the legs crossing pages come first, and this fails.  Keyed by page name in
     * `byPageId` alone, it does not.
     */
    @Test
    public void testRenamingAPageChangesNoPiece() throws Exception
    {
        onHisRailway((model, copy) ->
        {
            List<LayoutDiagram> pages = LayoutSandbox.wiredPages(model);
            Set<String> before = piecesAsked("", "");

            assertEquals(session.lengths().stretchesNeedingALengthOn("1 - Main").size(), 13);

            for (LayoutDiagram page : pages)
            {
                String was = page.getName();

                for (String now : new String[] {"0 First", "zz Last"})
                {
                    rename(page, now, pages);
                    assertEquals(piecesAsked(now + ":", was + ":"), before, was + " renamed " + now);
                    rename(page, was, pages);
                }
            }
        });
    }

    private void rename(LayoutDiagram page, String now,
        List<LayoutDiagram> pages) throws Exception
    {
        session.renamePage(page.getName(), now);
        Reflect.set(LayoutDiagram.class, page, "name", now);
        assertTrue(session.saveQuietly());
        session.open(pages);
    }

    /** The squares of each piece still asked for, one page's name written as another. */
    private Set<String> piecesAsked(String page, String as)
    {
        return session.lengths().stretchesNeedingALength().stream().map(piece -> piece.getTiles().stream()
            .map(square -> square.toString().replace(page, as)).sorted().collect(Collectors.joining(", ")))
            .collect(Collectors.toCollection(TreeSet::new));
    }

    private interface OnTheRailway
    {
        void run(MarklinControlStation model, LayoutSandbox copy) throws Exception;
    }

    /** Every station with a maximum, and that maximum. */
    private Map<TileKey, Object> maxima()
    {
        return session.lengths().tilesWithAMaxTrainLength().stream().collect(Collectors.toMap(station -> station,
            this::maximum));
    }

    private static TileKey firstOn(Collection<TileKey> keys, String page)
    {
        return keys.stream().filter(key -> page.equals(key.getPage())).min(Comparator.comparing(TileKey::toString))
            .orElse(null);
    }

    /** The Maximum train length field's text for this maximum: Any for any length (FR-234). */
    private static String shownAs(Object maximum)
    {
        int value = maximum instanceof Number ? ((Number) maximum).intValue() : 0;

        return value == 0 ? I18n.t("autosetup.ui.stationLengthAny") : String.valueOf(value);
    }

    /** The Maximum train length field of Station Settings, opened from the station's right-click menu on its page. */
    private String maximumShown(String page, TileKey station) throws Exception
    {
        AutonomyEditorPanel onItsPage = StationDoors.inAWindow(session, page);

        Components.press(Menus.item(AutonomyPanel.menuOn(onItsPage, station), I18n.t("autosetup.ui.menuStationSettings")));

        StationSettingsWindow window = StationDoors.showing(StationSettingsWindow.class);

        try
        {
            StationDoors.current(window);

            return StationDoors.text(window, "station.maxLength");
        }
        finally
        {
            StationDoors.close(window);
        }
    }

    /** The squares outlined. */
    private static Set<TileKey> selectionOf(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() -> new HashSet<>(AutonomyPanel.selection(panel)));
    }

    // ------------------------------------------------------------------------------ OB-273: route tiles take no length

    /**
     * A route tile is in no piece, and does not cut the piece it sits in (OB-273): *"a route tile should not need or
     * accept a length.  it just implicitly connects things as if it were a crossing."*  The railway here is sensor,
     * straight, ROUTE TILE, straight, sensor: one leg, which the route tile conducts straight through.
     */
    @Test
    public void testARouteTileIsInNoPieceAndDoesNotCutIt() throws IOException
    {
        openARouteTileInARun();

        SetupLengths.Stretch piece = piece(key(2, 1));

        assertNotNull(piece, "precondition: the straight beside the route tile is in no piece at all, so the route"
            + " tile may not be conducting and nothing below is about it");

        assertFalse(piece.getTiles().contains(key(3, 1)), "the route tile is a square of a piece: " + piece);

        assertTrue(piece.getTiles().contains(key(4, 1)),
            "the piece stops at the route tile instead of running on across it: " + piece);
    }

    /**
     * His example, as he gave it: three squares and a route tile, 4 typed, comes out 2, 1, 1 and nothing on the route
     * tile (*"for example 3 regular tiles, 1 route, length 4 = 3 tiles have length 1.  i'd prefer one to have length 2,
     * and two others length 1"*).  The even share (OB-275) is over the squares other than the route tile.
     */
    @Test
    public void testALengthIsSharedAroundARouteTileAndNotOnIt() throws IOException
    {
        openARouteTileInARun();

        SetupLengths.Stretch piece = piece(key(2, 1));

        assertEquals(piece.getTiles().size(), 4, "precondition: sensor, straight, straight, sensor - " + piece);

        assertTrue(session.lengths().assignStretchLength(piece, 5), "a whole length the piece can hold was refused");

        assertEquals(length(3, 1), 0, "the route tile was given a share of the piece's length");

        assertEquals(length(1, 1) + length(2, 1) + length(4, 1) + length(5, 1), 5,
            "the shares of the squares either side do not add up to what was typed");
    }

    /**
     * A route tile with track on all four sides conducts two roads, like a crossing, and is still not asked for a
     * length (OB-273).
     */
    @Test
    public void testARouteTileIsNotAskedForOnItsOwnLikeACrossing() throws IOException
    {
        openARouteTileCrossroads();

        assertTrue(session.directions().getRoutes(key(2, 2)).size() > 1,
            "precondition: the route tile conducts one road, not two, so it is not the crossing shape at all");

        assertFalse(session.lengths().sharedSquaresALengthRuleReads().contains(key(2, 2)),
            "a route tile two roads cross is asked for a length on its own, as a crossing is");

        assertFalse(session.lengths().squaresNeedingALength().contains(key(2, 2)),
            "a route tile is listed as a square still needing a length");
    }

    /**
     * A berth whose approach runs over a route tile is not half measured because of it (OB-273), with the control that
     * a plain square left unmeasured still makes it so.
     */
    @Test
    public void testARouteTileDoesNotMakeABerthHalfMeasured() throws IOException
    {
        openARouteTileInARun();

        session.stations().setAutoDestination(key(5, 1), false);

        session.getStore().setTileLength(key(5, 1), 2);

        session.getStore().setTileLength(key(2, 1), 2);

        assertTrue(halfMeasured(key(5, 1)),
            "CONTROL: with the straight at 4,1 unmeasured the berth is not reported half measured, so the check"
            + " below could pass by never firing at all");

        session.getStore().setTileLength(key(4, 1), 2);

        assertFalse(halfMeasured(key(5, 1)),
            "the berth is reported half measured when every square that takes a length is measured - the route tile"
            + " is being counted as unmeasured track");
    }

    /**
     * The reducer never names a route tile as the unmeasured track after the last switch (OB-273): that list feeds the
     * "no length" notice, which would ask for a length the tile does not take.
     */
    @Test
    public void testTheReducerNeverAsksForARouteTilesLength() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.SWITCH_LEFT, 3, 1, 3, 7, 7);
        Diagrams.put(page, componentType.ROUTE, 4, 1, 0, 0, 0);
        Diagrams.feedback(page, 5, 1, 6, 12);
        Diagrams.put(page, componentType.FEEDBACK, 3, 0, 1, 7, 13);

        wire(page, 3, 1, 7);

        openWithNothingSet(page);
        session.stations().setStation(key(5, 1), true);
        session.rebuild();

        GraphReducer.ReducedEdge arriving = edge(key(1, 1), key(5, 1));

        assertTrue(timesOver(arriving, key(4, 1)) > 0, "precondition: the edge does not run over the route tile - "
            + arriving.getPath());

        assertFalse(session.getReducer().unmeasuredAfterTheLastSwitch(arriving).contains(key(4, 1)),
            "the route tile is named as unmeasured track after the switch, so the notice asks for its length");
    }

    /** 1,1 sensor - 2,1 - ROUTE TILE 3,1 - 4,1 - 5,1 sensor, with 5,1 a station. */
    private static LayoutDiagram aRouteTileInARun() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);
        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.ROUTE, 3, 1, 0, 0, 0);
        Diagrams.straight(page, 4, 1);
        Diagrams.feedback(page, 5, 1, 6, 12);

        page.setPageId("1");

        return page;
    }

    private void openARouteTileInARun() throws IOException
    {
        openWithNothingSet(aRouteTileInARun());
        session.stations().setStation(key(5, 1), true);
        session.rebuild();
    }

    /**
     * A route tile's place reaches the railway as answered, so a leg answered 0 around it counts as measured there
     * (*"0 lengths count as measures"*; OB-273).
     *
     * MUTATION: mark only the squares answered 0, and this fails.
     */
    @Test
    public void testARouteTileReachesTheRailwayAsAnswered() throws IOException
    {
        openARouteTileInARun();

        session.lengths().answerTileLengthsZero(Arrays.asList(key(1, 1), key(2, 1), key(4, 1), key(5, 1)));
        session.rebuild();

        for (GraphReducer.Place place : session.getReducer().placesAlong(edge(key(1, 1), key(5, 1))))
        {
            assertTrue(place.isAnswered(), "the leg's every square was answered 0 and its route tile takes no length, and"
                + " the railway is told " + place.getId() + " has no answer - so the leg reads as unmeasured track");
        }
    }

    /**
     * The build marks, on each edge, the places Mass Assign Lengths would ask a length for, which the own-tail note
     * counts (OB-297).
     *
     * MUTATION: mark the pieces from the runtime's own reading, or mark the route tile, and this fails.
     */
    @Test
    public void testTheBuildMarksWhatMassAssignAsksFor() throws Exception
    {
        openARouteTileInARun();

        // Both ends are stations trains turn at, so the leg is one a train is sent along and the build emits it.
        session.stations().setStation(key(1, 1), true);
        session.stations().setPointProperty(key(1, 1), "canReverse", Boolean.TRUE);
        session.stations().setPointProperty(key(5, 1), "canReverse", Boolean.TRUE);
        session.rebuild();

        assertFalse(session.lengths().stretchesNeedingALength().isEmpty(), "precondition: nothing on the leg is measured, and Mass"
            + " Assign Lengths asks for nothing");

        JSONObject built = inspected();

        for (String end : new String[] {"main:5,1", "main:1,1"})
        {
            JSONArray places = placesEndingAt(built, end);

            assertNotNull(places, "precondition: no edge over the route tile ends at " + end);

            String key = null;

            for (int i = 0; i < places.length(); i++)
            {
                JSONObject place = places.getJSONObject(i);

                if (place.getString("at").startsWith("main:3,1"))
                {
                    assertFalse(place.has("toMeasure"), "the route tile is marked as track to measure - it takes no"
                        + " length (OB-273)");

                    continue;
                }

                assertTrue(place.has("toMeasure"), place.getString("at") + " is in the piece Mass Assign asks for, and the"
                    + " edge ending at " + end + " does not say so (ADA-C1)");

                if (key == null) key = place.getString("toMeasure");

                assertEquals(place.getString("toMeasure"), key, "one piece is marked as two, on the edge ending at " + end);
            }
        }

        SetupLengths.Stretch piece = piece(key(2, 1));

        assertTrue(session.lengths().assignStretchLength(piece, 1), "precondition: one unit was refused");

        session.rebuild();

        assertEquals(length(1, 1) + length(5, 1), 1, "precondition: Mass Assign put the unit somewhere other than a"
            + " station's square");

        built = inspected();

        for (String end : new String[] {"main:5,1", "main:1,1"})
        {
            JSONArray places = placesEndingAt(built, end);

            for (int i = 0; i < places.length(); i++)
            {
                assertFalse(places.getJSONObject(i).has("toMeasure"), places.getJSONObject(i).getString("at") + " on the"
                    + " edge ending at " + end + " is marked as track to measure, where Mass Assign asks for nothing -"
                    + " the note would ask for a length the editor says is there (ADA-C1)");
            }
        }
    }

    /**
     * What the own-tail note counts is what Mass Assign Lengths asks for, grouped as it asks: all a page's switches
     * with no length are one answer, and so are all its crossings, and the note says so in the tool's own name.
     *
     * MUTATION: key each switch on its own, and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testTheSwitchesOfAPageAreOneThingToMeasure() throws Exception
    {
        openTwoSwitchesBackToBack();

        Map<TileKey, String> keys = Reflect.call(SetupLengths.class, session.lengths(), "piecesToMeasure");

        assertTrue(keys.containsKey(key(2, 1)) && keys.containsKey(key(3, 1)), "precondition: the two switches are not"
            + " both still wanting a length: " + keys);

        assertEquals(keys.get(key(2, 1)), keys.get(key(3, 1)), "Mass Assign Lengths asks one length for all of a page's"
            + " switches, and the note counts each switch on the way round as one more thing to measure: " + keys);

        Properties english = messagesIn(new File(BUNDLES, "messages.properties"));

        String note = english.getProperty("autolayout.errorOwnTailPartlyUnmeasured");

        assertTrue(note.contains("Mass Assign Lengths") && !note.contains("stretch"), "the note counts what Mass Assign"
            + " Lengths asks for and calls it stretches of track (ADU2-C4): " + note);
    }

    private JSONObject inspected()
    {
        return Reflect.call(SetupChecks.class, session.checks(), "builtForInspection");
    }

    private static final File BUNDLES = new File("src/org/traincontrol/resources");

    private static Properties messagesIn(File bundle) throws IOException
    {
        Properties messages = new Properties();

        try (InputStream in = new FileInputStream(bundle))
        {
            messages.load(in);
        }

        return messages;
    }

    private static JSONArray placesEndingAt(JSONObject built, String end)
    {
        JSONArray edges = built.getJSONArray("edges");

        for (int i = 0; i < edges.length(); i++)
        {
            JSONArray places = edges.getJSONObject(i).optJSONArray("places");

            if (places == null || places.length() == 0) continue;

            if (!end.equals(places.getJSONObject(places.length() - 1).getString("at"))) continue;

            for (int j = 0; j < places.length(); j++)
            {
                if (places.getJSONObject(j).getString("at").startsWith("main:3,1")) return places;
            }
        }

        return null;
    }

    /**
     * A route tile's length is folded into the track beside it when the setup is opened, keeping the total (*"Fold
     * them, they were likely auto set during the mass assignment run."*); written to the file and read back.
     *
     * MUTATION: dropping the fold from `open` leaves the route tile's length where it was.
     */
    @Test
    public void testARouteTilesLengthIsFoldedIntoTheTrackBesideIt() throws IOException
    {
        openARouteTileInARun();

        session.getStore().setTileLength(key(2, 1), 2);
        session.getStore().setTileLength(key(3, 1), 1);
        session.getStore().setTileLength(key(4, 1), 3);

        session.save();

        session.open(Arrays.asList(aRouteTileInARun()));

        assertEquals(length(3, 1), 0,
            "the route tile at 3,1 still holds a length after the setup was opened - Adam: \"Fold them\"");

        int beside = length(2, 1) + length(4, 1);

        assertEquals(beside, 6, "the track either side of the route tile measures " + beside + " rather than the 2 + 1 +"
            + " 3 the piece measured - the route tile's unit was dropped rather than folded");

        assertEquals(session.migration().getFoldedRouteTiles().keySet(), Collections.singleton(key(3, 1)),
            "the fold does not say which route tile it moved");
    }

    /**
     * The fold never puts a length on a sensor square (OB-278): that would lengthen every OTHER approach to the sensor,
     * so the straight on the other side takes the unit.
     *
     * MUTATION: let the fold take a sensor square again and this fails.
     */
    @Test
    public void testTheFoldNeverPutsALengthOnASensor() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.ROUTE, 3, 1, 0, 0, 0);
        Diagrams.feedback(page, 4, 1, 6, 12);
        Diagrams.straight(page, 5, 1);
        Diagrams.feedback(page, 6, 1, 7, 13);

        page.setPageId("1");

        session.open(Arrays.asList(page));
        session.initialize("Fold");

        session.getStore().setTileLength(key(3, 1), 1);
        session.getStore().setTileLength(key(4, 1), 2);

        session.save();

        session.open(Arrays.asList(page));

        assertEquals(length(4, 1), 2, "the route tile's unit was folded onto the sensor at"
            + " 4,1 - which lengthens every other approach to that sensor as well");

        assertEquals(length(2, 1), 1, "the route tile's unit did not go to the straight at"
            + " 2,1, the plain track beside it");
    }

    /**
     * Opening Adam's own railway folds his five route tiles, and no other square (*"Fold them"*), taken from the
     * railway as frozen before the fold first ran (`unfolded-route-tiles`).
     *
     * MUTATION: dropping the fold from `open` folds nothing, and this fails.
     */
    @Test
    public void testHisFiveRouteTilesAreFoldedWhenHisRailwayIsOpened() throws Exception
    {
        onACopyOf("unfolded-route-tiles", (model, copy) ->
        {
            AutonomySession his = new AutonomySession(copy.getFolder());

            his.open(LayoutSandbox.wiredPages(model));

            Set<TileKey> expected = new LinkedHashSet<>(Arrays.asList(
                new TileKey("2 - Bottom", 19, 3), new TileKey("2 - Bottom", 4, 11), new TileKey("1 - Main", 6, 7),
                new TileKey("1 - Main", 16, 12), new TileKey("1 - Main", 15, 13)));

            assertEquals(new LinkedHashSet<>(his.migration().getFoldedRouteTiles().keySet()), expected,
                "opening his railway folded " + his.migration().getFoldedRouteTiles() + " rather than his five route tiles");

            for (TileKey routeTile : expected)
            {
                assertEquals(his.getStore().getTileLength(routeTile), 0, routeTile + " still holds a length");
            }
        });
    }

    /** A route tile at 2,2 with a sensor on each side - two roads through it, north-south and east-west. */
    private void openARouteTileCrossroads() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 6, 6, null, null);

        Diagrams.put(page, componentType.FEEDBACK, 2, 1, 1, 21, 21);
        Diagrams.feedback(page, 1, 2, 22, 22);
        Diagrams.put(page, componentType.ROUTE, 2, 2, 0, 0, 0);
        Diagrams.feedback(page, 3, 2, 23, 23);
        Diagrams.put(page, componentType.FEEDBACK, 2, 3, 1, 24, 24);

        openWithNothingSet(page);
        session.stations().setStation(key(2, 1), true);
        session.stations().setStation(key(2, 3), true);
        session.stations().setStation(key(1, 2), true);
        session.stations().setStation(key(3, 2), true);
        session.rebuild();
    }

    // ------------------------------------------------------------------------------ FR-094: the train-length walk

    /**
     * A train-length door with no window behind it: a map of lengths, and a record of what was written.  The claims are
     * about the WALK; the door the window really supplies is pinned by
     * `testTheWalkAsksTheRefusalsListAndWritesThroughTheOneDoor`.
     */
    private static final class Lengths implements AutonomyEditorPanel.TrainLengthDoor
    {
        final Map<String, Integer> length = new TreeMap<>();
        final List<String> written = new ArrayList<>();

        Lengths(Object... pairs)
        {
            for (int i = 0; i < pairs.length; i += 2) length.put((String) pairs[i], (Integer) pairs[i + 1]);
        }

        @Override
        public List<String> trainsWithoutALength()
        {
            List<String> out = new ArrayList<>();

            for (Map.Entry<String, Integer> e : length.entrySet())
            {
                if (e.getValue() == null || e.getValue() <= 0) out.add(e.getKey());
            }

            return out;
        }

        @Override
        public void applyTrainLength(String train, int units)
        {
            length.put(train, units);
            written.add(train + "=" + units);
        }

        public Map<String, Integer> trainLengths()
        {
            return new TreeMap<>(length);
        }
    }

    /**
     * The walk asks about each train with no length in turn, writes what is typed, and leaves a skipped one alone.  It
     * is the station walk's shape over the trains the door says have no length; OK rather than Enter, for the reason
     * `testTheMaximumWalkWritesWhatIsTypedAndMovesOn` gives.
     */
    @Test
    public void testTheTrainWalkWritesWhatIsTypedAndSkipLeavesATrainAlone() throws Exception
    {
        needsADisplay();

        openBerthBehindASwitch(key(5, 1));

        Lengths lengths = new Lengths("Alpha", 0, "Bravo", 0, "Charlie", 5);

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        panel.setTrainLengthDoorForTest(lengths);

        Components.press(trainWalkItem(panel));

        JDialog first = awaitPrompt(TRAINS);

        assertTrue(Questions.words(first).contains("Alpha"), "the first prompt does not name the first train: "
            + Questions.words(first));

        enter(TRAINS, "3");

        JDialog second = awaitPrompt(TRAINS);

        assertTrue(Questions.words(second).contains("Bravo"), "the second prompt does not name the second train");

        Questions.answer(second, SKIP);

        awaitTheWalksEnd(TRAINS);

        assertEquals(lengths.written, Arrays.asList("Alpha=3"),
            "the walk wrote something other than the one length typed - a skip must write nothing, and a train that"
            + " already has a length must not be asked about");
    }

    /**
     * A length of 0, or one past the locomotive menu's own maximum, is refused with a sentence and asked again: 0 is
     * what a train with no length already holds, and `AutonomySession.ROUTE_TRAIN_LENGTH_MAX` is the most the dropdown
     * can show.
     */
    @Test
    public void testATrainLengthOfZeroOrPastTheMaximumIsRefusedAndAskedAgain() throws Exception
    {
        needsADisplay();

        openBerthBehindASwitch(key(5, 1));

        Lengths lengths = new Lengths("Alpha", 0);

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        panel.setTrainLengthDoorForTest(lengths);

        Components.press(trainWalkItem(panel));

        for (String refused : new String[] { "0", String.valueOf(AutonomySession.ROUTE_TRAIN_LENGTH_MAX + 1) })
        {
            enter(TRAINS, refused);

            closeTheRefusal();

            assertTrue(lengths.written.isEmpty(), "a train length of " + refused + " was written: " + lengths.written);

        }

        enter(TRAINS, "4");

        awaitTheWalksEnd(TRAINS);

        assertEquals(lengths.written, Arrays.asList("Alpha=4"), "the length typed after the refusals was not written once");
    }

    @Test
    public void testATrainLengthIsOneToTheLocomotiveMenusMaximum()
    {
        int max = AutonomySession.ROUTE_TRAIN_LENGTH_MAX;

        assertFalse(AutonomyEditorPanel.acceptsATrainLength(0), "0 is the length a train without one already has");
        assertTrue(AutonomyEditorPanel.acceptsATrainLength(1));
        assertTrue(AutonomyEditorPanel.acceptsATrainLength(max));
        assertFalse(AutonomyEditorPanel.acceptsATrainLength(max + 1), "the locomotive menu cannot show " + (max + 1));
    }

    /**
     * The Bulk Tools item is never grayed, and its label counts the trains missing a length (MT-533): *"This
     * option should never be greyed out completely (show the number of missing trains in parens)."*
     *
     * MUTATION: gray it again with none missing, or drop the count from its label, and this fails.
     */
    @Test
    public void testTheTrainWalkItemCountsAndIsNeverGreyed() throws Exception
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = panel();

        panel.setTrainLengthDoorForTest(new Lengths("Alpha", 0, "Bravo", 0, "Charlie", 5));

        JMenuItem item = trainWalkItem(panel);

        assertNotNull(item, "the Bulk Tools menu has no Mass Assign Locomotive Train Lengths item");
        assertTrue(item.isEnabled(), "the item is greyed with two trains to ask about");
        assertEquals(stripped(item.getToolTipText()),
            I18n.f("autosetup.ui.tooltipMassAssignTrainLengths", 2));

        panel.setTrainLengthDoorForTest(new Lengths("Charlie", 5));

        item = trainWalkItem(panel);

        assertNotNull(item, "the Bulk Tools menu has no Mass Assign Locomotive Train Lengths item when every train has a"
            + " length");

        assertTrue(item.isEnabled(), "the item is greyed when every train has a length - Adam, MT-533: \"This option"
            + " should never be greyed out completely\"");

        assertEquals(item.getText(), I18n.f(TRAINS_COUNTED, 0), "the item does not say how many"
            + " trains are missing a length - Adam, MT-533: \"show the number of missing trains in parens\"");

        panel.setTrainLengthDoorForTest(new Lengths("Alpha", 0, "Bravo", 0, "Charlie", 5));

        assertEquals(trainWalkItem(panel).getText(), I18n.f(TRAINS_COUNTED, 2),
            "the item's count is not the number of trains missing a length");
    }

    /**
     * With every train measured, the walk goes through all of them, each with the length it has, and Skip keeps it
     * (MT-533).
     *
     * MUTATION: say every train has a length and walk nothing again, and this fails.
     */
    @Test
    public void testWithEveryTrainMeasuredTheWalkShowsEachAndSkipKeepsIt() throws Exception
    {
        needsADisplay();

        openBerthBehindASwitch(key(5, 1));

        Lengths lengths = new Lengths("Charlie", 5, "Delta", 2);

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        panel.setTrainLengthDoorForTest(lengths);

        Components.press(trainWalkItem(panel));

        JDialog first = awaitPrompt(TRAINS);

        assertTrue(Questions.words(first).contains("Charlie") && Questions.words(first).contains("5"), "the first prompt does not"
            + " name Charlie and the length it has: " + Questions.words(first));

        JTextField field = Questions.field(first);

        assertEquals(Components.onTheEventThread(field::getText), "5", "the length box is empty for Charlie, whose length is 5 (MT-566)");

        // Run here since a test cannot count on the window being given the focus: selected, so a number typed replaces
        // it (MT-566).
        String selected = Components.onTheEventThread(() ->
        {
            field.select(0, 0);

            for (FocusListener listener : field.getFocusListeners())
            {
                listener.focusGained(new FocusEvent(field, FocusEvent.FOCUS_GAINED));
            }

            return field.getSelectedText();
        });

        assertEquals(selected, "5", "Charlie's 5 is not selected when the box takes the keyboard, so a number typed is"
            + " added to it - 5 and 7 make 57 (MT-566, RLV9-C7)");

        Questions.answer(first, SKIP);

        JDialog second = awaitPrompt(TRAINS);

        assertTrue(Questions.words(second).contains("Delta"), "the second prompt does not name Delta");

        enter(TRAINS, "4");

        awaitTheWalksEnd(TRAINS);

        assertEquals(lengths.written, Arrays.asList("Delta=4"), "the walk wrote something other than the one length"
            + " typed - Skip must keep the length a train has");
    }

    /**
     * In its every-train mode the walk says what is true of the trains it goes through (MT-533): no "leave this
     * train without a length" for a train that has one, and no tooltip claiming every locomotive has a length while a click says
     * none is placed.
     *
     * MUTATION: answer 0 in that mode with the missing-length sentence, or choose the tooltip on the missing count
     * alone, and this fails.
     */
    @Test
    public void testTheWalkOfEveryTrainSaysWhatIsTrueOfIt() throws Exception
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        panel.setTrainLengthDoorForTest(new Lengths());

        JMenuItem item = trainWalkItem(panel);

        assertNotNull(item, "the Bulk Tools menu has no train walk with no trains placed");

        assertEquals(stripped(item.getToolTipText()),
            I18n.t("autosetup.ui.infoNoTrainToMeasure"), "with no train placed, the train walk's"
            + " tooltip does not say so - it says every locomotive has a length, and a click says none is placed");

        if (GraphicsEnvironment.isHeadless()) return;

        panel.setTrainLengthDoorForTest(new Lengths("Charlie", 5));

        Components.press(trainWalkItem(panel));

        enter(TRAINS, "0");

        String refused = closeTheRefusal();

        assertFalse(refused.contains(I18n.f("autosetup.ui.errorTrainLengthOutOfRange",
            AutonomySession.ROUTE_TRAIN_LENGTH_MAX).replaceAll("<[^>]*>", "").substring(60)),
            "0 typed for Charlie, whose prompt says it is 5 long, was answered with the sentence for a train with no"
            + " length - \"leave this train without a length\": " + refused);

        cancelTheWalk(TRAINS);
    }

    /**
     * Train lengths and the stations' maximum train lengths are named apart (MT-533), the trains' as plain "Train
     * Lengths" (MT-567): *"better disambiguate labels for 'train lengths' from 'max train lengths', since the latter
     * deals with stations."*  Read from the English bundle.
     */
    @Test
    public void testTrainLengthsAndStationMaximaAreNamedApart() throws Exception
    {
        Properties english = messagesIn(new File(BUNDLES, "messages.properties"));

        assertEquals(english.getProperty(TRAINS_COUNTED), "Mass Assign Train Lengths ({0} missing)...", "the train walk's"
            + " label is not the one Adam asked for on MT-567");

        assertEquals(english.getProperty("autosetup.ui.menuMassAssignTrainLengths"), "Mass Assign Train Lengths...",
            "the train walk's label, uncounted, is"
            + " not the one Adam asked for on MT-567");

        assertTrue(String.valueOf(english.getProperty("autosetup.ui.menuMassAssignMaxTrainLengths")).contains("Station"),
            "the maximum walk's label does not say"
            + " it is about stations: " + english.getProperty("autosetup.ui.menuMassAssignMaxTrainLengths"));

        assertTrue(String.valueOf(english.getProperty("autolayout.ui.menuClearAllMaxTrainLengths")).contains("Station"),
            "Clear All Station Max Train Lengths does not say it is about stations: "
            + english.getProperty("autolayout.ui.menuClearAllMaxTrainLengths"));
    }

    /**
     * One-way run is grayed on a page left out of autonomy, as Mass Assign Lengths is (MT-528, OB-235): nothing on such
     * a page is built, so a run closed one way there closes nothing.
     *
     * MUTATION: leave One-way run enabled on a page left out, and this fails.
     */
    @Test
    public void testOneWayRunIsGreyedOnAPageLeftOut() throws Exception
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = panel();

        assertTrue(AutonomyPanel.bulkItem(panel, I18n.t("autosetup.ui.toolOneWay")).isEnabled(),
            "precondition: One-way run is greyed on a page autonomy uses");

        session.setPageExcluded("main", true);

        Components.run(panel::refresh);

        assertFalse(AutonomyPanel.bulkItem(panel, I18n.t("autosetup.ui.menuMassAssignLengths")).isEnabled(),
            "precondition: Mass Assign Lengths is not greyed on a page left out (MT-528)");

        assertFalse(AutonomyPanel.bulkItem(panel, I18n.t("autosetup.ui.toolOneWay")).isEnabled(),
            "One-way run is offered on a page left out of autonomy - Adam, MT-528: \"works, but one-way run isn't\"");
    }

    /**
     * The One-Way Run BUTTON is grayed on a page left out too, and a run armed when the page is left out is put down,
     * with its prompt (OB-235, MT-568): un-pressing a toggle fires no action.
     *
     * MUTATION: leave the button enabled on a page left out, leave it armed, put the button down and leave the tool,
     * or leave the prompt, and this fails.
     */
    @Test
    public void testTheOneWayButtonIsGreyedAndPutDownOnAPageLeftOut() throws Exception
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = panel();

        AbstractButton oneWay = oneWay(panel);

        assertTrue(oneWay.isEnabled(), "precondition: the One-Way Run button is greyed on a page autonomy uses");

        Components.run(oneWay::doClick);

        assertTrue(oneWay.isSelected(), "precondition: One-Way Run did not arm");

        session.setPageExcluded("main", true);

        Components.run(panel::refresh);

        assertFalse(oneWay.isEnabled(), "the One-Way Run button is offered on a page left out of autonomy (OB-235)");

        assertFalse(oneWay.isSelected(), "One-Way Run was left armed on a page left out of autonomy - a click there waits"
            + " for its second square (OB-235)");

        assertEquals(panel.getTool(), AutonomyEditorPanel.Tool.NONE, "the One-Way Run button was put down on a page left"
            + " out, and the tool it arms was not - tick the page back in and the next click starts a one-way run with"
            + " nothing pressed (TDD2-C7)");

        String hint = AutonomyPanel.hint(panel);

        assertFalse(hint.contains(I18n.t("autosetup.ui.promptOneWayFrom")),
            "One-Way Run was put down on a page left out and its prompt still asks for the first square (TDD2-C7): "
            + hint);
    }

    /**
     * The door the main window supplies asks the list the Atomic Routes refusal names, and writes through the one
     * train-length door (FR-094).  Read from the source because the window is the half these claims replace with a
     * stand-in.
     */
    @Test
    public void testTheWalkAsksTheRefusalsListAndWritesThroughTheOneDoor() throws Exception
    {
        String door = SourceOf.declaration("    TrainLengthDoor trainLengthDoor()");

        assertTrue(door.contains("window.trainsWithoutALength()"),
            "the walk no longer asks the list the Atomic Routes refusal names");
        assertTrue(door.contains("window.applyTrainLength("),
            "the walk no longer writes through applyTrainLength, so the findings and the grey are not told");

        assertTrue(SourceOf.declaration("public List<String> trainsWithoutALength()\n    {")
            .contains("trainsWithNoLength()"),
            "TrainControlUI.trainsWithoutALength no longer asks TrainFit.trainsWithNoLength, the refusal's own list");

        assertFalse(SourceOf.declaration("    void massAssignTrainLengths()").contains("setTrainLength("),
            "the walk sets a length itself, past applyTrainLength");
    }

    private static JMenuItem trainWalkItem(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() -> Components.named(panel.buildBulkMenuForTest(), TRAIN_WALK_ITEM, JMenuItem.class));
    }

    /**
     * A square two roads cross is in no piece, is asked for on its own, and counts on both roads (Adam: *"For
     * crossings: if its length is set, count that length once in each direction."*).
     */
    @Test
    public void testACrossingIsCutOutOfEveryPieceAndCountsOnBothRoads() throws IOException
    {
        openACrossing();

        TileKey crossing = key(3, 2);

        assertEquals(session.lengths().sharedSquaresALengthRuleReads(), set(crossing),
            "the square two roads cross is not asked for on its own");

        List<SetupLengths.Stretch> pieces = session.lengths().stretchesNeedingALength();

        for (SetupLengths.Stretch piece : pieces)
        {
            assertFalse(piece.getTiles().contains(crossing),
                "the crossing is inside a piece, so its share is counted on the other road too: " + describe(pieces));
        }

        assertEquals(pieces.size(), 4,
            "each road should be cut into two pieces at the crossing: " + describe(pieces));

        assertNoSquareIsInTwoPieces(pieces);

        // Every piece 6, the crossing 3: each road is 15 of track, of which the reduction counts all but the 3 the
        // train starts on.
        for (SetupLengths.Stretch piece : pieces) assertTrue(session.lengths().assignStretchLength(piece, 6), "6 was refused");

        assertTrue(session.lengths().assignSwitchLength(session.lengths().sharedSquaresNeedingALengthOn("main"), 3),
            "the crossing would not take a length of its own");

        session.rebuild();

        assertEquals(edge(key(1, 2), key(5, 2)).getLength(), 12, "the east-west road does not add up");
        assertEquals(edge(key(3, 0), key(3, 4)).getLength(), 12, "the north-south road does not add up");

        assertEquals(length(crossing), 3,
            "the crossing holds something other than the one length typed for it");

        assertTrue(session.lengths().squaresNeedingALength().isEmpty(),
            "everything has a length and something is still highlighted: " + session.lengths().squaresNeedingALength());
    }

    /** An unmeasured crossing is highlighted and offered, and the walk's counts include it. */
    @Test
    public void testAnUnmeasuredCrossingIsOfferedAndHighlighted() throws IOException
    {
        openACrossing();

        assertTrue(session.lengths().squaresNeedingALength().contains(key(3, 2)),
            "the crossing is in no piece now, so nothing would ever ask the operator to measure it");

        assertEquals(session.lengths().sharedSquaresNeedingALengthOn("main"), set(key(3, 2)));
        assertTrue(session.lengths().sharedSquaresNeedingALengthOn("elsewhere").isEmpty(), "another page was offered it");

        session.lengths().setTileLength(key(3, 2), 3);

        assertFalse(session.lengths().squaresNeedingALength().contains(key(3, 2)), "a measured crossing is still highlighted");
        assertTrue(session.lengths().sharedSquaresNeedingALengthOn("main").isEmpty(), "a measured crossing is still offered");
    }

    /**
     * A crossing only one road runs over is ordinary track, and stays inside its piece.  Both halves of the rule are
     * needed: without the legs, every square in front of a switch qualifies and the pieces would be cut to bits;
     * without the geometry, a crossing whose other road nobody can reach becomes a prompt of its own.
     */
    @Test
    public void testACrossingOnlyOneRoadUsesStaysOrdinaryTrack() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 6, null, null);

        Diagrams.feedback(page, 1, 2, 5, 11);
        Diagrams.straight(page, 2, 2);
        Diagrams.put(page, componentType.CROSSING, 3, 2, 0, 0, 0);
        Diagrams.straight(page, 4, 2);
        Diagrams.feedback(page, 5, 2, 6, 12);

        openWithNothingSet(page);
        session.rebuild();

        assertTrue(session.directions().getRoutes(key(3, 2)).size() > 1,
            "precondition: this square does not carry two roads, so it cannot show what the second half of the rule"
            + " is for");

        assertTrue(session.lengths().sharedSquaresALengthRuleReads().isEmpty(),
            "a crossing with track on one road only is asked for on its own, although it is ordinary track there");

        List<SetupLengths.Stretch> pieces = session.lengths().stretchesNeedingALength();

        assertEquals(pieces.size(), 1, "the one road was cut into pieces: " + describe(pieces));
        assertTrue(pieces.get(0).getTiles().contains(key(3, 2)), "the crossing is not in the piece it belongs to");
    }

    /**
     * 1,2 - 2,2 - CROSSING 3,2 - 4,2 - 5,2 east to west, and 3,0 - 3,1 - the crossing - 3,3 - 3,4 north to south, each
     * road between two sensors, so the crossing is a square two legs run over.
     */
    private void openACrossing() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 6, null, null);

        Diagrams.feedback(page, 1, 2, 5, 11);
        Diagrams.straight(page, 2, 2);
        Diagrams.put(page, componentType.CROSSING, 3, 2, 0, 0, 0);
        Diagrams.straight(page, 4, 2);
        Diagrams.feedback(page, 5, 2, 6, 12);

        Diagrams.put(page, componentType.FEEDBACK, 3, 0, 1, 7, 13);
        Diagrams.straight(page, 3, 1, 1);
        Diagrams.straight(page, 3, 3, 1);
        Diagrams.put(page, componentType.FEEDBACK, 3, 4, 1, 8, 14);

        openWithNothingSet(page);
        session.rebuild();
    }

    /**
     * A negative maximum train length is refused at the door, and one already stored can be cleared.  `promptNumber` is
     * shared with `priority`, where a negative is meaningful, so the refusal is asked per key; `Layout.fromJSON`
     * invalidates the WHOLE configuration for a maximum below 0, so Clear All Station Max Train Lengths must count it.
     */
    @Test
    public void testANegativeMaximumTrainLengthIsRefused() throws IOException
    {
        assertNotNull(Narrowed.whyNotThisNumber("maxTrainLength", -3),
            "the door takes a negative maximum, which stops the configuration loading");

        assertNull(Narrowed.whyNotThisNumber("maxTrainLength", 0), "0 is any length, and is allowed");
        assertNull(Narrowed.whyNotThisNumber("maxTrainLength", 5), "a real maximum is allowed");

        assertNull(Narrowed.whyNotThisNumber("priority", -3),
            "a negative priority is meaningful and was refused with the maximum");

        openBerthBehindASwitch(key(5, 1));

        setMaximum(key(5, 1), -3);

        assertEquals(session.lengths().tilesWithAMaxTrainLength(), Arrays.asList(key(5, 1)),
            "Clear All Station Max Train Lengths cannot see a negative maximum, so it greys itself on the setting that is"
            + " stopping the railway loading");

        assertEquals(session.lengths().clearEveryMaxTrainLength(), 1, "the clear did not take it off");
        assertNull(maximum(key(5, 1)));
    }

    /**
     * After a walk, Segment Length shows the whole run and writes the whole run, though the leader holds only a share
     * (`behaviour/length.md` section 5b: *"a run of plain track has one square that speaks for it, and both
     * doors write there, so measuring a run through both does not count it twice."*).
     */
    @Test
    public void testTheSingleDoorSpeaksForTheWholeRunAfterAWalk() throws Exception
    {
        // No display is needed: the panel is built without one and the two public seams are asked directly.
        openARunOfTwoPlainSquares();

        List<SetupLengths.Stretch> pieces = session.lengths().stretchesNeedingALength();

        assertEquals(pieces.size(), 1, "precondition: the fixture made " + pieces.size() + " pieces");
        assertTrue(session.lengths().assignStretchLength(pieces.get(0), 7), "the walk refused 7");

        AutonomyEditorPanel panel = panel();

        TileKey leader = panel.squareTheLengthWouldGoOn(key(3, 1));

        assertNotNull(leader, "precondition: the menu offers no length on a plain square of the run");
        assertTrue(length(leader) < 7,
            "precondition: the walk did not share the length out, so there is nothing for this to be about");

        // The walk gave the four squares of the piece 2, 2, 1 and 2; the RUN is the two plain squares, so the dialog
        // opens on 3.
        assertEquals(panel.lengthShownFor(key(3, 1)), 3,
            "Segment Length opens on one square's share rather than on what the run measures");

        panel.setRunLength(key(3, 1), 4);

        int run = length(2, 1) + length(3, 1);

        assertEquals(run, 4, "the run was given 4 through Segment Length and measures " + run);

        assertEquals(panel.lengthShownFor(key(2, 1)), 4, "the dialog opened on a follower disagrees with its run");
    }

    /**
     * Segment Length's 0 is a deliberate 0, and Clear takes the length away (OB-274; Adam: *"no, add a clear
     * button."*).
     *
     * MUTATION: `applyLengthAnswer` writing 0 as a plain length again leaves the run unanswered; Clear answering 0
     * leaves it answered.
     */
    @Test
    public void testSegmentLengthZeroIsAnAnswerAndClearTakesItAway() throws IOException
    {
        openARunOfTwoPlainSquares();

        AutonomyEditorPanel panel = panel();

        TileKey[] run = { key(2, 1), key(3, 1) };

        panel.applyLengthAnswer(key(3, 1), 0);

        for (TileKey square : run)
        {
            assertTrue(session.getStore().isTileLengthAnswered(square),
                "Segment Length was given 0 on the run and " + square + " is not recorded as answered - so Mass Assign"
                + " Lengths offers it again, and the 0 typed on purpose reads as a length never given");

            assertEquals(length(square), 0,
                "an answered 0 is still a 0: " + square + " measures " + length(square));
        }

        panel.applyLengthAnswer(key(3, 1), null);

        for (TileKey square : run)
        {
            assertFalse(session.getStore().isTileLengthAnswered(square),
                "Clear left " + square + " answered, so there is no way back from a deliberate 0 to \"not given\"");
        }
    }

    /**
     * A length typed for a selection is written to every square in one re-derivation of the setup, not one per square:
     * each re-derivation rebuilds the whole graph, so ten squares took ten.
     *
     * MUTATION: write the selection's squares through `setTileLength` one by one again, and this fails.
     */
    @Test
    public void testALengthForASelectionRebuildsTheSetupOnce() throws Exception
    {
        Set<Object> graphs = Collections.newSetFromMap(new IdentityHashMap<>());

        // Every re-derivation ends by asking its directions for the run leaders, so the graphs seen there count them.
        session = new AutonomySession(folder)
        {
            @Override
            public SetupDirections directions()
            {
                graphs.add(getGraph());
                return super.directions();
            }
        };

        openARunOfTwoPlainSquares();

        AutonomyEditorPanel panel = panel();

        TileKey[] picked = { key(2, 1), key(3, 1) };

        // Picked out with a shift-click, as a length for several squares is
        Components.run(() ->
        {
            for (TileKey square : picked) panel.tileClicked(square, null, true);
        });

        assertEquals(panel.getSelection().size(), 2, "precondition: the two squares were not picked out");

        Object before = session.getGraph();

        graphs.clear();

        Components.run(() -> panel.applyLengthAnswer(key(3, 1), 5));

        graphs.remove(before);

        for (TileKey square : picked)
        {
            assertEquals(length(square), 5, square + " did not get the length typed");
        }

        assertEquals(graphs.size(), 1, "a length for two selected squares re-derived the setup " + graphs.size()
            + " times: once per square, where one re-derivation writes them all");
    }

    /**
     * An answered 0 is not reported as a berth's missing length (*"stop listing answered zeros as missing"*): a square
     * answered 0 has been given one on purpose.  CONTROL first: unanswered, it is reported.
     */
    @Test
    public void testAnAnsweredZeroDoesNotMakeABerthHalfMeasured() throws IOException
    {
        openARouteTileInARun();

        session.stations().setAutoDestination(key(5, 1), false);

        session.getStore().setTileLength(key(5, 1), 2);

        session.getStore().setTileLength(key(2, 1), 2);

        assertTrue(halfMeasured(key(5, 1)),
            "CONTROL: with the straight at 4,1 unmeasured the berth is not reported half measured, so the check below"
            + " could pass by never firing at all");

        session.getStore().answerTileLengthZero(key(4, 1));

        assertFalse(halfMeasured(key(5, 1)),
            "the straight at 4,1 was answered 0 on purpose and the berth is still reported half measured - an answered"
            + " zero listed as missing");
    }

    /**
     * A berth whose own measured squares hold its longest train is not warned about, whatever lies unmeasured behind
     * them (OB-288): the berth walk spends the berth's own square first (OB-278).
     */
    @Test
    public void testABerthThatHoldsItsLongestTrainIsNotWarnedAbout() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        session.lengths().setTileLength(key(5, 1), 3);

        assertTrue(halfMeasured(key(5, 1)),
            "CONTROL: a berth measured on its own square with nothing behind, and no longest train, is not reported - so"
            + " the claim below could pass by never firing at all");

        assertTrue(session.lengths().assignMaxTrainLength(key(5, 1), 3), "precondition: the berth was not given a longest train");

        assertFalse(halfMeasured(key(5, 1)),
            "a berth whose own square measures 3, taking trains of 3 at most, is warned that it can refuse trains that"
            + " would otherwise fit - no train it takes ever reaches an unmeasured square (OB-288)");

        setMaximum(key(5, 1), 4);

        assertTrue(halfMeasured(key(5, 1)),
            "a berth taking trains of 4, with 3 measured before an unmeasured square, is no longer warned about - and a"
            + " four-unit train is refused there for the hole in the measurements");
    }

    /**
     * A square with no length between a berth and its switch does not end the count (MT-552): the berth's own square
     * 1, 22,7 with no length, 22,8 and 22,9 1 each, then the switch at 22,10.  A three-unit train is spent at 22,9,
     * short of the switch, and nothing refuses it; the count does stop at the switch.
     *
     * MUTATION: stop the count at a square with no length again, or let it run on past the switch, and this fails.
     */
    @Test
    public void testASquareWithNoLengthBeforeTheSwitchDoesNotEndTheCount() throws IOException
    {
        openBerthBehindALongerRun(componentType.SWITCH_LEFT, key(7, 1));

        TileKey berth = key(7, 1);

        session.lengths().setTileLength(berth, 1);
        session.lengths().setTileLength(key(5, 1), 1);
        session.lengths().setTileLength(key(4, 1), 1);
        setMaximum(berth, 3);

        assertFalse(halfMeasured(berth), "a berth taking trains of 3, with 1"
            + " on its own square, nothing on the next and 1 on each of the two before the switch, is warned that it can"
            + " refuse trains that would otherwise fit - the walk passes the square with no length and a three-unit train"
            + " is spent before the switch.  Adam, MT-552: \"trains of length 3 can hold there\"");

        setMaximum(berth, 4);

        assertTrue(halfMeasured(berth), "a berth taking trains of 4, with 3"
            + " measured before the switch, is not warned about - so the claim above could pass by never firing");

        session.lengths().setTileLength(key(2, 1), 5);

        assertTrue(halfMeasured(berth), "measured track beyond the switch"
            + " was counted as room for the berth's longest train - a train spent there lies across the points");
    }

    /**
     * The count stops where the berth rule does: at a permanent turnout (OB-233) and at a crossing, as well as at a
     * switch.  Run on past either, the count would leave quiet a berth whose longest train the rule refuses.
     *
     * MUTATION: stop the count at a switch only, and this fails.
     */
    @Test
    public void testTheCountStopsAtATurnoutOrACrossingAsTheRuleDoes() throws IOException
    {
        // A permanent turnout between a berth and measured track lets trains run from 7,1 to 1,1 only, so the berth is
        // 1,1.
        TileKey atTheTurnout = key(1, 1);

        openBerthBehindALongerRun(componentType.CUSTOM_PERM_LEFT, atTheTurnout);

        session.lengths().setTileLength(atTheTurnout, 1);
        session.lengths().setTileLength(key(4, 1), 5);
        setMaximum(atTheTurnout, 2);

        assertTrue(halfMeasured(atTheTurnout), "a berth taking trains of 2,"
            + " with 1 measured before a permanent turnout, is not warned about - the count ran on past the turnout and"
            + " counted the 5 beyond it, where the room walk stops (OB-233)");

        // Only the count tells them apart: the leg from the turnout's branch is warned about whether the turnout ends
        // the count or not.
        assertEquals(session.lengths().stationsWithAHalfMeasuredApproach().get(atTheTurnout), Integer.valueOf(1), "the count ran"
            + " on past the permanent turnout and counted its square as one to measure (OB-233)");

        openBerthBehindACrossing();

        TileKey berth = key(7, 1);

        session.lengths().setTileLength(berth, 1);
        session.lengths().setTileLength(key(4, 1), 3);
        setMaximum(berth, 3);

        assertTrue(halfMeasured(berth), "a berth taking trains of 3, with 1"
            + " measured before a crossing, is not warned about - the count ran on past the crossing and counted the 3"
            + " beyond it, and the berth rule refuses a three-unit train at the crossing");

        assertEquals(session.lengths().stationsWithAHalfMeasuredApproach().get(berth), Integer.valueOf(1), "the half-measured"
            + " notice counts squares beyond the crossing, which the operator would measure for nothing - only 6,1 lies"
            + " between the berth and it");
    }

    /**
     * With nothing spent before the crossing, a parking berth refuses every train there: answered 0, it is a warning of
     * its own (*"Give it its own sentence as a warning, make it sound intuitive (the effective specified length of the
     * track is 0)."*); unanswered, the half-measured warning names the squares.
     *
     * MUTATION: leave the answered berth to the run-in notice, or grade its sentence a notice, and this fails.
     */
    @Test
    public void testNothingSpentBeforeTheCrossingIsAWarningOfItsOwn() throws Exception
    {
        openBerthBehindACrossing();

        TileKey berth = key(7, 1);

        session.lengths().setTileLength(key(5, 1), 1);
        session.lengths().setTileLength(key(4, 1), 3);
        session.lengths().setTileLength(key(3, 1), 1);
        session.lengths().setTileLength(key(2, 1), 1);
        session.lengths().answerTileLengthsZero(Arrays.asList(berth, key(6, 1)));
        setMaximum(berth, 5);
        session.rebuild();

        Map<TileKey, int[]> said = runInsSaid();

        assertFalse(said.containsKey(berth), "a parking berth with nothing but answered zeros before a crossing takes no"
            + " train, and the run-in notice - written for a berth that holds something - still says it: "
            + figures(said, berth));

        List<AutonomyChecks.Finding> own = findings(BERTH_GIVEN_NO_ROOM, berth);

        assertFalse(own.isEmpty(), "a parking berth whose track before the crossing was all answered 0 takes no train, and has"
            + " no sentence of its own saying so (TDA4-C2): " + session.checks().check());

        assertEquals(own.get(0).getSeverity(), AutonomyChecks.Severity.WARNING, "a berth that"
            + " takes no train is a warning, as the half-measured berth beside it is (TDA4-C2)");

        assertFalse(halfMeasured(berth), "precondition: answered zeros are"
            + " named by the half-measured notice");

        session.lengths().setTileLength(berth, 0);
        session.lengths().setTileLength(key(6, 1), 0);
        session.rebuild();

        said = runInsSaid();

        assertTrue(halfMeasured(berth), "precondition: two unanswered squares"
            + " before the crossing are not named by the half-measured notice");

        assertFalse(said.containsKey(berth), "with nothing measured before the crossing the run-in notice quotes the room"
            + " to the switch, a figure the berth rule never gives - the half-measured notice beside it names the squares"
            + " (TDA3-C1): " + figures(said, berth));
    }

    private static final String BERTH_GIVEN_NO_ROOM = "autosetup.ui.checkBerthTrackGivenNoLength";

    /** The berth's own sentence is in all ten languages and says the track was given no length. */
    @Test
    public void testTheBerthGivenNoRoomIsSaidInEveryLanguage() throws Exception
    {
        File[] bundles = BUNDLES.listFiles(
            (dir, name) -> name.startsWith("messages") && name.endsWith(".properties"));

        assertTrue(bundles != null && bundles.length == LanguageFit.BUNDLED.length, "precondition: the message"
            + " bundles of LanguageFit.BUNDLED are not where"
            + " this looks for them");

        for (File bundle : bundles)
        {
            String sentence = messagesIn(bundle).getProperty(BERTH_GIVEN_NO_ROOM);

            assertNotNull(sentence, bundle.getName() + " has no " + BERTH_GIVEN_NO_ROOM);

            assertTrue(sentence.contains("{0}") && !sentence.contains("{2}"), bundle.getName() + ": the sentence names the"
                + " berth, and no figure - there is none but 0: " + sentence);

            if (bundle.getName().equals("messages.properties"))
            {
                assertTrue(sentence.contains("every train with a length"), "the warning says every train arriving that way"
                    + " is refused, and a train with no length is let through: " + sentence);

                assertFalse(sentence.contains("can take no train"), "the warning opens by saying the berth takes no train"
                    + " at all, and closes by saying only trains with a length are refused (ADU2-C3): " + sentence);
            }

            Map<String, String> openedWith = new HashMap<>();

            openedWith.put("messages_da.properties", "kan ikke tage imod et tog");
            openedWith.put("messages_de.properties", "kann keinen Zug aufnehmen");
            openedWith.put("messages_es.properties", "no puede recibir ning");
            openedWith.put("messages_fr.properties", "ne peut accueillir aucun train");
            openedWith.put("messages_it.properties", "accogliere alcun treno");
            openedWith.put("messages_nl.properties", "kan geen trein opnemen");
            openedWith.put("messages_pl.properties", "nie przyjmie");

            String old = openedWith.get(bundle.getName());

            assertTrue(old == null || !sentence.contains(old), bundle.getName() + " still opens by saying the berth takes no"
                + " train at all (ADU2-C3): " + sentence);
        }
    }

    /**
     * The berth rule itself refuses at the crossing, which the crossing claims above take as given: with every square
     * measured, a two-unit train is held before the crossing and a three-unit one is refused.  The notices model the
     * rule with `endsTheBerthsRoom`; this asks the rule.
     */
    @Test
    public void testTheBerthRuleRefusesAtTheCrossing() throws Exception
    {
        onACopyOf(null, (model, copy) ->
        {
            openBerthBehindACrossing();

            TileKey berth = key(7, 1);

            for (int x = 2; x <= 7; x++) session.lengths().setTileLength(key(x, 1), x == 4 ? 3 : 1);

            session.rebuild();

            model.parseAuto(session.buildConfiguration());

            Layout layout = model.getAutoLayout();

            assertNotNull(layout, "precondition: the page did not build a railway");

            String name = session.getStationIndex().nameOf(berth);

            Edge in = null;

            for (Edge edge : layout.getEdges())
            {
                if (edge.getEnd() != null && edge.getEnd().getName().startsWith(name)
                    && edge.getPlaceIds().size() > 3) in = edge;
            }

            assertNotNull(in, "precondition: no rail into the berth over the crossing on the built railway");

            Locomotive train = model.newMM2Locomotive("TDA3-C2 train", 2310);

            try
            {
                train.setTrainLength(2);

                assertNull(TrainFit.whyABerthCannotHoldIt(Arrays.asList(in), train),
                    "the berth rule refused a two-unit train, which is spent on the berth's own square and the one"
                    + " before the crossing");

                train.setTrainLength(3);

                assertNotNull(TrainFit.whyABerthCannotHoldIt(Arrays.asList(in),
                    train), "the berth rule held a three-unit train whose spending reaches the crossing - the two"
                    + " notices say it refuses there, and it does not (TDA3-C2)");
            }
            finally
            {
                model.deleteLoc("TDA3-C2 train");
            }
        });
    }

    /**
     * The same 0 behind a SWITCH: every square between the berth and its switch answered 0, and track beyond the switch
     * measured.  The berth rule refuses every train, and that is the berth's own warning, not the run-in notice.
     */
    @Test
    public void testNothingSpentBeforeTheSwitchIsAWarningOfItsOwn() throws Exception
    {
        openBerthBehindALongerRun(componentType.SWITCH_LEFT, key(7, 1));

        TileKey berth = key(7, 1);

        session.lengths().answerTileLengthsZero(Arrays.asList(key(4, 1), key(5, 1), key(6, 1), berth));
        session.lengths().setTileLength(key(2, 1), 1);
        setMaximum(berth, 3);
        session.rebuild();

        Map<TileKey, int[]> said = runInsSaid();

        assertFalse(said.containsKey(berth), "a parking berth with nothing but answered zeros before its switch takes no"
            + " train, and the run-in notice still says it (TDA4-C2): "
            + figures(said, berth));

        assertTrue(warnsOfNoRoom(berth), "a parking berth with nothing but answered zeros before its switch refuses every"
            + " train, and is not warned about (TDA4-C2): " + session.checks().check());
    }

    /**
     * A parking berth whose approach was answered 0 throughout is warned about as one given no room (*"we can't
     * possibly have positive lengths everywhere because the tracks just aren't that long.  We need to find a way to
     * allow trains in atomic mode in as well if the total track lengths allow"*).
     *
     * MUTATION: have the editor's test of a measured approach ignore answered zeros, and this fails.
     */
    @Test
    public void testAnApproachAnsweredZeroThroughoutIsWarnedAbout() throws Exception
    {
        openBerthBehindACrossing();

        TileKey berth = key(7, 1);

        session.lengths().answerTileLengthsZero(Arrays.asList(key(2, 1), key(3, 1), key(4, 1), key(5, 1), key(6, 1), berth));
        setMaximum(berth, 5);

        // Something is measured off the approach, or the railway reads as one that models no lengths and gives no
        // length notice (`measuresAnyTrack`: a deliberate 0 alone does not arm them).
        session.lengths().setTileLength(key(5, 0), 1);
        session.rebuild();

        assertTrue(session.getStore().measuresAnyTrack(), "precondition: the railway measures nothing, so no length notice"
            + " is given anywhere");

        assertTrue(warnsOfNoRoom(berth), "a parking berth whose approach was answered 0 throughout holds no train, and"
            + " is not warned about: " + session.checks().check());
    }

    /** What the berths' run-in notice says, read from the session by reflection: tile to the figures quoted. */
    private Map<TileKey, int[]> runInsSaid()
    {
        return Reflect.call(SetupLengths.class, session.lengths(), "runInsShorterThanTheBerth");
    }

    private static String figures(Map<TileKey, int[]> said, TileKey berth)
    {
        return said.containsKey(berth) ? Arrays.toString(said.get(berth)) : "no entry";
    }

    private boolean warnsOfNoRoom(TileKey berth)
    {
        return !findings(BERTH_GIVEN_NO_ROOM, berth).isEmpty();
    }

    /** The notices with this message about this square. */
    private List<AutonomyChecks.Finding> findings(String message, TileKey square)
    {
        return session.checks().check().stream().filter(finding -> message.equals(finding.getMessageKey())
            && square.equals(finding.getTile())).collect(Collectors.toList());
    }

    /**
     * No 0 where nothing refuses: behind a permanent turnout whose other road ends at the berth, the berth rule passes
     * that road over and the room walk judges nothing, so a train is admitted and the run-in notice must not say that
     * everything longer than 0 is refused.
     *
     * MUTATION: take the berth rule's figure at every switch, turnout and crossing, and this fails.
     */
    @Test
    public void testNoZeroWhereNothingRefuses() throws Exception
    {
        TileKey berth = key(1, 1);

        openBerthBehindALongerRun(componentType.CUSTOM_PERM_LEFT, berth);

        session.lengths().answerTileLengthsZero(Arrays.asList(berth, key(2, 1)));
        session.lengths().setTileLength(key(4, 1), 5);
        setMaximum(berth, 3);
        session.rebuild();

        Map<TileKey, int[]> said = runInsSaid();

        assertFalse(said.containsKey(berth), "behind a permanent turnout whose other road ends at the berth nothing refuses"
            + " a three-unit train, and the run-in notice says everything longer than 0 is (TDA5-C1): "
            + figures(said, berth));

        assertFalse(warnsOfNoRoom(berth), "behind a permanent turnout whose other road ends at the berth nothing refuses a"
            + " three-unit train, and the berth is warned it takes none (TDA5-C1, TDA4-C2)");
    }

    /**
     * Nothing measured on the leg at all (answered zeros before the crossing, nothing beyond it) is not judged by the
     * berth rule, which admits every train, and the run-in notice says nothing, though the railway measures the
     * crossing's other road.
     *
     * MUTATION: take the berth rule's figure without asking whether it judges the leg, and this fails.
     */
    @Test
    public void testALegNothingMeasuresIsNotSaidAsNothing() throws Exception
    {
        openBerthBehindACrossing();

        TileKey berth = key(7, 1);

        session.lengths().answerTileLengthsZero(Arrays.asList(berth, key(6, 1)));
        session.lengths().setTileLength(key(5, 2), 1);
        setMaximum(berth, 5);
        session.rebuild();

        Map<TileKey, int[]> said = runInsSaid();

        assertFalse(said.containsKey(berth), "a berth on a leg nothing measures - which the berth rule does not judge - is"
            + " said to refuse every train: " + figures(said, berth));

        assertFalse(warnsOfNoRoom(berth), "a berth on a leg nothing measures - which the berth rule does not judge - is"
            + " warned it takes no train (TDA4-C3, TDA4-C2)");
    }

    /**
     * A parking berth's crossing on a leg with no switch is said too: the room walk finds no switch there, and the
     * berth rule stops at the crossing.
     *
     * MUTATION: take the berth rule's figure only where the room walk found a switch, and this fails.
     */
    @Test
    public void testACrossingOnALegWithNoSwitchIsSaid() throws Exception
    {
        openBerthBehindACrossing(false);

        TileKey berth = key(7, 1);

        for (int x = 2; x <= 7; x++) session.lengths().setTileLength(key(x, 1), x == 4 ? 3 : 1);

        setMaximum(berth, 3);
        session.rebuild();

        Map<TileKey, int[]> said = runInsSaid();

        assertTrue(said.containsKey(berth) && said.get(berth)[1] == 2, "a parking berth set to take a train of 3, with 2"
            + " measured before a crossing on a leg with no switch, is not warned: "
            + figures(said, berth));
    }

    /**
     * A parking berth's run-in notice stops where the berth rule does, at a crossing as well as at a switch, and does
     * not quote the room back to the switch; a platform autonomy may choose keeps the room rule's number.
     *
     * MUTATION: take the room to the switch alone again, and this fails.
     */
    @Test
    public void testTheRunInNoticeStopsAtACrossingForABerth() throws Exception
    {
        openBerthBehindACrossing();

        TileKey berth = key(7, 1);

        session.lengths().setTileLength(berth, 1);
        session.lengths().setTileLength(key(6, 1), 1);
        session.lengths().setTileLength(key(5, 1), 1);
        session.lengths().setTileLength(key(4, 1), 3);
        session.lengths().setTileLength(key(3, 1), 1);
        session.lengths().setTileLength(key(2, 1), 1);
        setMaximum(berth, 3);
        session.rebuild();

        assertFalse(halfMeasured(berth), "precondition: every square is"
            + " measured, and the berth is warned about as half measured");

        Map<TileKey, int[]> said = runInsSaid();

        assertTrue(said.containsKey(berth) && said.get(berth)[1] == 2, "a berth set to take a train of 3, with 2 measured"
            + " before a crossing, is not warned that a train longer than 2 is refused - the berth rule refuses it at the"
            + " crossing: " + figures(said, berth));

        session.stations().setAutoDestination(berth, true);
        session.rebuild();

        said = runInsSaid();

        assertFalse(said.containsKey(berth), "control: a platform autonomy may choose, with 6 of room to the switch, is"
            + " warned that a train of 3 is refused - the berth rule does not judge it");
    }

    /**
     * 1,1 sensor - 2,1 - 3,1 switch or permanent turnout - 4,1 - 5,1 - 6,1 - 7,1 sensor, its branch to a sensor at 3,0: three
     * plain squares behind it; the parking berth at the end asked for.
     */
    private void openBerthBehindALongerRun(componentType atThree, TileKey berth) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 11, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, atThree, 3, 1, 3, 7, 7);
        Diagrams.row(page, 4, 1, "SSS");
        Diagrams.feedback(page, 7, 1, 6, 12);
        Diagrams.put(page, componentType.FEEDBACK, 3, 0, 1, 7, 13);

        if (atThree == componentType.SWITCH_LEFT) wire(page, 3, 1, 7);

        openWithNothingSet(page);
        parkAt(berth);
    }

    /**
     * 1,1 sensor - 2,1 - 3,1 switch - 4,1 - 5,1 crossing - 6,1 - 7,1 berth.  The crossing's other road is one a train
     * can drive (the switch's branch curves to a sensor at 4,0, then round over the crossing to a station at 5,2):
     * without something leading onto them, the sensors at 5,0 and 5,2 would build no rail over the crossing.
     */
    private void openBerthBehindACrossing() throws IOException
    {
        openBerthBehindACrossing(true);
    }

    /**
     * The same, with a plain straight at 3,1 where asked (a leg the room walk finds no switch on), the other road fed
     * from 1,0 along row 0.
     */
    private void openBerthBehindACrossing(boolean withTheSwitch) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 11, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);

        if (withTheSwitch)
        {
            Diagrams.put(page, componentType.SWITCH_LEFT, 3, 1, 3, 7, 7);
            Diagrams.put(page, componentType.CURVE, 3, 0, 0, 0, 0);
        }
        else
        {
            Diagrams.straight(page, 3, 1);
            Diagrams.feedback(page, 1, 0, 10, 16);
            Diagrams.straight(page, 2, 0);
            Diagrams.straight(page, 3, 0);
        }

        Diagrams.straight(page, 4, 1);
        Diagrams.put(page, componentType.CROSSING, 5, 1, 0, 0, 0);
        Diagrams.straight(page, 6, 1);
        Diagrams.feedback(page, 7, 1, 6, 12);

        Diagrams.feedback(page, 4, 0, 7, 13);
        Diagrams.put(page, componentType.CURVE, 5, 0, 3, 0, 0);
        Diagrams.put(page, componentType.FEEDBACK, 5, 2, 1, 9, 15);

        if (withTheSwitch) wire(page, 3, 1, 7);

        openWithNothingSet(page, "Crossing");
        session.stations().setStation(key(5, 2), true);
        parkAt(key(7, 1));
    }

    /** 1,1 sensor - 2,1 - 3,1 - 4,1 station: a run of two plain squares between two sensors. */
    private void openARunOfTwoPlainSquares() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.straight(page, 3, 1);
        Diagrams.feedback(page, 4, 1, 6, 12);

        openWithNothingSet(page);
        session.stations().setStation(key(4, 1), true);
        session.rebuild();
    }

    private static final String LENGTHS = I18n.t("autosetup.ui.menuMassAssignLengths");
    private static final String MAXIMA = I18n.t("autosetup.ui.menuMassAssignMaxTrainLengths");

    private static final String SKIP = I18n.t("autosetup.ui.btnSkipOne");

    /** The train walk's menu item's name, which does not change with the count its text carries (MT-533). */
    private static final String TRAIN_WALK_ITEM = "massAssignTrainLengths";

    /** The train walk's label, with the count of trains missing a length (MT-533). */
    private static final String TRAINS_COUNTED = "autosetup.ui.menuMassAssignTrainLengthsCounted";
    private static final String TRAINS = I18n.t("autosetup.ui.menuMassAssignTrainLengths");

    private static JDialog awaitPrompt(String title)
    {
        assertTrue(Components.waitFor(() -> Questions.titled(title) != null, 10000), "no " + title + " prompt appeared.  Showing"
            + " now: " + Questions.onScreen());

        return Questions.titled(title);
    }

    /**
     * Types this into the walk's prompt and answers OK.  Not Enter: that needs the prompt to have the keyboard focus, which
     * a battery machine does not always give.
     */
    private static void enter(String title, String length)
    {
        JDialog prompt = awaitPrompt(title);

        Components.run(() -> Questions.field(prompt).setText(length));

        Questions.answer(prompt, I18n.t("ui.ok"));
    }

    /** Answers the walk's prompt with Cancel, which ends it; where the prompt stood. */
    private static Point cancelTheWalk(String title)
    {
        JDialog prompt = awaitPrompt(title);
        Point at = Components.onTheEventThread(prompt::getLocation);

        Questions.answer(prompt, I18n.t("ui.cancel"));

        awaitTheWalksEnd(title);

        return at;
    }

    /** The last prompt closing is not the walk ending: what is queued behind the walk runs only once it returned. */
    private static void awaitTheWalksEnd(String title)
    {
        Components.settle();

        Questions.awaitGone(title, "the " + title + " prompt did not close");
    }

    /** Clicks what asks one question, titled so, and answers it with this button. */
    private static Answering.Question confirm(AbstractButton button, String title, String answer) throws Exception
    {
        List<Answering.Question> asked = StationDoors.pressAndAsk(button, message -> Answering.press(answer));

        assertEquals(asked.stream().map(question -> question.title).collect(Collectors.toList()), Arrays.asList(title),
            "not the one question");

        return asked.get(0);
    }

    private static void needsADisplay()
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the walk's prompts need a display");
    }

    // ------------------------------------------------------------------------------------------------ the railways

    /**
     * 1,1 sensor - 2,1 - SWITCH 3,1 - 4,1 - 5,1 sensor, the switch's branch to a sensor at 3,0 so it is a real fork.
     * The given square becomes a parking berth.
     */
    private void openBerthBehindASwitch(TileKey berth) throws IOException
    {
        openWithNothingSet(aSwitchBetweenThreeSensors());
        parkAt(berth);
    }

    private static LayoutDiagram aSwitchBetweenThreeSensors() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);
        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.SWITCH_LEFT, 3, 1, 3, 7, 7);
        Diagrams.straight(page, 4, 1);
        Diagrams.feedback(page, 5, 1, 6, 12);
        Diagrams.put(page, componentType.FEEDBACK, 3, 0, 1, 7, 13);
        wire(page, 3, 1, 7);

        page.setPageId("1");

        return page;
    }

    /** Opens one page as the whole railway, with nothing set yet. */
    private void openWithNothingSet(LayoutDiagram page) throws IOException
    {
        openWithNothingSet(page, "Lengths");
    }

    /** The same under a setup name of its own, for a claim that opens a second railway. */
    private void openWithNothingSet(LayoutDiagram page, String setup) throws IOException
    {
        page.setPageId("1");

        session.open(Arrays.asList(page));
        session.initialize(setup);
    }

    /** Makes a square a station autonomy parks at and does not choose. */
    private void parkAt(TileKey berth) throws IOException
    {
        session.stations().setStation(berth, true);
        session.stations().setAutoDestination(berth, false);
        session.rebuild();
    }

    /** The berth railway on "main", and a second page, "other": 1,1 sensor - 2,1 - 3,1 sensor, with 3,1 a station. */
    private void openBerthAndASecondPage() throws IOException
    {
        LayoutDiagram other = new LayoutDiagram("other", 9, 4, null, null);

        Diagrams.row(other, 1, 1, "FSF", 21, 22);

        other.setPageId("2");

        session.open(Arrays.asList(aSwitchBetweenThreeSensors(), other));
        session.initialize("Lengths");
        session.stations().setStation(key(5, 1), true);
        session.stations().setStation(new TileKey("other", 3, 1), true);
        session.rebuild();
    }

    /** 1,1 sensor - SWITCH 2,1 - SWITCH 3,1 - 4,1 sensor, both toes west, each branching north to a sensor above it. */
    private void openTwoSwitchesBackToBack() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.put(page, componentType.SWITCH_LEFT, 2, 1, 3, 7, 7);
        Diagrams.put(page, componentType.SWITCH_LEFT, 3, 1, 3, 8, 8);
        Diagrams.feedback(page, 4, 1, 6, 12);
        Diagrams.put(page, componentType.FEEDBACK, 2, 0, 1, 7, 13);
        Diagrams.put(page, componentType.FEEDBACK, 3, 0, 1, 8, 14);

        wire(page, 2, 1, 7);
        wire(page, 3, 1, 8);

        openWithNothingSet(page);
        session.stations().setStation(key(4, 1), true);
        session.rebuild();
    }

    private static void wire(LayoutDiagram page, int x, int y, int address)
    {
        page.getComponent(x, y).setAccessory(new MarklinAccessory(
            null, address, Accessory.accessoryType.SWITCH, accessoryDecoderType.MM2,
            "Switch " + address, false, 0));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static TileKey key(int x, int y)
    {
        return new TileKey("main", x, y);
    }

    private static Set<TileKey> set(TileKey... keys)
    {
        return new HashSet<>(Arrays.asList(keys));
    }

    private int length(int x, int y)
    {
        return length(key(x, y));
    }

    private int length(TileKey square)
    {
        return session.getStore().getTileLength(square);
    }

    /** What the store holds as a station's longest train, or null. */
    private Object maximum(TileKey square)
    {
        return session.stations().getPointProperty(square, "maxTrainLength");
    }

    private void setMaximum(TileKey square, int length) throws IOException
    {
        session.stations().setPointProperty(square, "maxTrainLength", length);
    }

    private boolean halfMeasured(TileKey berth)
    {
        return session.lengths().stationsWithAHalfMeasuredApproach().containsKey(berth);
    }

    /** The editor's panel on this page, in no window. */
    private AutonomyEditorPanel panel()
    {
        return new AutonomyEditorPanel(session, "main", () -> { });
    }

    private SetupLengths.Stretch piece(TileKey containing)
    {
        for (SetupLengths.Stretch piece : session.lengths().stretchesALengthRuleReads())
        {
            if (piece.getTiles().contains(containing)) return piece;
        }

        fail("no piece contains " + containing + ": " + describe(session.lengths().stretchesALengthRuleReads()));

        return null;
    }

    private boolean pieceNeedsALength(TileKey containing)
    {
        return session.lengths().stretchesNeedingALengthOn("main").stream().anyMatch(piece -> piece.getTiles()
            .contains(containing));
    }

    private GraphReducer.ReducedEdge edge(TileKey start, TileKey end)
    {
        for (GraphReducer.ReducedEdge edge : session.getReducer().getEdges())
        {
            if (edge.getStart().equals(start) && edge.getEnd().equals(end)) return edge;
        }

        fail("no leg from " + start + " to " + end);

        return null;
    }

    /** How often a leg runs over this square. */
    private static long timesOver(GraphReducer.ReducedEdge leg, TileKey square)
    {
        return leg.getPath().stream().filter(step -> square.equals(step.getTile())).count();
    }

    private static Set<Set<TileKey>> tileSets(List<SetupLengths.Stretch> pieces)
    {
        return pieces.stream().map(piece -> new HashSet<>(piece.getTiles())).collect(Collectors.toSet());
    }

    private static void assertNoSquareIsInTwoPieces(List<SetupLengths.Stretch> pieces)
    {
        Set<TileKey> seen = new HashSet<>();

        for (SetupLengths.Stretch piece : pieces)
        {
            for (TileKey square : piece.getTiles())
            {
                assertTrue(seen.add(square), square + " is in two pieces, so the second answer overwrites the first: "
                    + describe(pieces));
            }
        }
    }

    private static boolean marked(AutonomyEditorPanel panel, TileKey tile)
    {
        TileAnnotation annotation = panel.annotationFor(tile);

        return annotation != null && annotation.isUnmeasured();
    }

    private static String describe(List<SetupLengths.Stretch> stretches)
    {
        StringBuilder out = new StringBuilder("[");

        for (SetupLengths.Stretch stretch : stretches) out.append(stretch.getTiles()).append("; ");

        return out.append("]").toString();
    }

    /**
     * A square that stops being a station remembers its maximum train length, and has it again when made a station
     * again (OB-291): *"make max train length be remembered if a station is changed to a non-station, and then
     * restored if it is changed back to a station.  don't modify the behavior of this attribute: it is still to be
     * ignored for non-stations."*  The bulk clear counts only stations.
     *
     * MUTATION: clear the maximum in `SetupStations.setStation` again, or count every square that carries one, and
     * this fails.
     */
    @Test
    public void testADemotedStationRemembersItsMaximumTrainLength() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        setMaximum(key(5, 1), 8);

        assertEquals(session.lengths().tilesWithAMaxTrainLength(), Arrays.asList(key(5, 1)), "precondition");

        session.stations().setStation(key(5, 1), false);

        assertEquals(maximum(key(5, 1)), 8, "the square was made pass-through and lost"
            + " its maximum of 8 - Adam, OB-291: \"make max train length be remembered if a station is changed to a"
            + " non-station\"");

        assertTrue(session.lengths().tilesWithAMaxTrainLength().isEmpty(), "a square that is no longer a station is counted by"
            + " Clear All Station Max Train Lengths, which says \"on {0} stations\" (SET-C2) - \"it is still to be ignored for"
            + " non-stations\"");

        session.stations().setStation(key(5, 1), true);

        assertEquals(session.lengths().tilesWithAMaxTrainLength(), Arrays.asList(key(5, 1)), "made a station again, the square does"
            + " not have its maximum back - Adam, OB-291: \"and then restored if it is changed back to a station\"");
    }

    /**
     * A NEGATIVE maximum is counted by the bulk clear on any square (OB-291): `Layout.fromJSON` refuses one on any
     * point, and the bulk clear is the door that takes it off.
     *
     * MUTATION: count stations only, negatives included, and this fails.
     */
    @Test
    public void testANegativeMaximumOnADemotedStationCanStillBeCleared() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        setMaximum(key(5, 1), -1);

        session.stations().setStation(key(5, 1), false);

        assertEquals(maximum(key(5, 1)), -1, "precondition: the negative was not kept");

        assertEquals(session.lengths().tilesWithAMaxTrainLength(), Arrays.asList(key(5, 1)), "a negative maximum on a square that"
            + " is not a station stops the railway loading, and Clear All Station Max Train Lengths does not offer to clear it");

        assertEquals(session.lengths().clearEveryMaxTrainLength(), 1);

        assertNull(maximum(key(5, 1)), "the bulk clear left the negative in place");
    }

    /**
     * A maximum remembered on a non-station does not make the railway one that models lengths (OB-291): *"No max train
     * length"* is listed for every station only where some station has one.  The control: with the maximum on a
     * station, the other station IS listed.
     *
     * MUTATION: let `modelsAnyLength` read a maximum off any square, and this fails.
     */
    @Test
    public void testARememberedMaximumDoesNotStartTheLengthNotices() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        session.stations().setStation(key(1, 1), true);

        setMaximum(key(5, 1), 8);

        assertEquals(noMaximumNoticesAbout(key(1, 1)), 1, "precondition: with a station carrying a maximum, the other"
            + " station is not listed as having none, so this fixture cannot show the notice at all");

        session.stations().setStation(key(5, 1), false);

        assertEquals(noMaximumNoticesAbout(key(1, 1)), 0, "the only maximum on the railway is remembered on a square that"
            + " is no longer a station, and it still makes the railway one that models lengths: 1,1 is listed as having"
            + " none - Adam, OB-291: \"it is still to be ignored for non-stations\"");
    }

    private int noMaximumNoticesAbout(TileKey square)
    {
        return findings(AutonomyChecks.NO_MAX_TRAIN_LENGTH, square).size();
    }

    /**
     * A leg that runs over one square twice - a figure of eight - is cut at it too.  The rule counts how often a
     * crossing is run OVER rather than how many legs run over it, because a single leg using both of a crossing's roads
     * reads that square twice.
     */
    @Test
    public void testALegThatCrossesItsOwnSquareTwiceIsCutAtIt() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 6, null, null);

        Diagrams.feedback(page, 1, 2, 5, 11);
        Diagrams.straight(page, 2, 2);
        Diagrams.put(page, componentType.CROSSING, 3, 2, 0, 0, 0);
        Diagrams.straight(page, 4, 2);

        Diagrams.put(page, componentType.CURVE, 5, 2, 2, 0, 0);
        Diagrams.straight(page, 5, 1, 1);
        Diagrams.put(page, componentType.CURVE, 5, 0, 3, 0, 0);
        Diagrams.straight(page, 4, 0);
        Diagrams.put(page, componentType.CURVE, 3, 0, 0, 0, 0);
        Diagrams.straight(page, 3, 1, 1);

        // The second sensor sits directly below the crossing, so the crossing is the last intermediate square on the
        // leg: only then does the off-by-one (`i + 1 < leg.size() - 1`, dropping that square) differ from the rule.
        Diagrams.put(page, componentType.FEEDBACK, 3, 3, 1, 6, 12);

        openWithNothingSet(page);
        session.rebuild();

        TileKey crossing = key(3, 2);

        // Precondition: one leg really does run over the crossing twice, or this tests nothing on a loop that never
        // joined up.
        assertTrue(session.getReducer().getEdges().stream().anyMatch(leg -> timesOver(leg, crossing) > 1),
            "precondition: no leg runs over the crossing twice, so the fixture does not show this");

        assertTrue(session.lengths().sharedSquaresALengthRuleReads().contains(crossing),
            "a square one leg runs over twice is left inside that leg's piece, so its share is counted on both of"
            + " the roads the leg uses");

        for (SetupLengths.Stretch piece : session.lengths().stretchesNeedingALength())
        {
            assertFalse(piece.getTiles().contains(crossing), "the crossing is in a piece: "
                + describe(session.lengths().stretchesNeedingALength()));
        }

        // Every piece 4, the crossing 3: the leg runs over the crossing twice, so it counts 3 twice, and the pieces'
        // totals once each.  The reduction reports everything but the square the train starts on.
        for (SetupLengths.Stretch piece : session.lengths().stretchesNeedingALength())
        {
            assertTrue(session.lengths().assignStretchLength(piece, 4), "4 was refused for a piece");
        }

        assertTrue(session.lengths().assignSwitchLength(session.lengths().sharedSquaresNeedingALengthOn("main"), 3),
            "the crossing would not take a length");

        session.rebuild();

        int pieces = session.lengths().stretchesALengthRuleReads().size();

        for (GraphReducer.ReducedEdge leg : session.getReducer().getEdges())
        {
            long over = timesOver(leg, crossing);

            if (over < 2) continue;

            // The endpoint term is not zero here (`getTileLength(leg.getStart())` is 2), so the subtraction does work:
            // a piece's length is shared over its squares, and the square this leg starts on takes a share.
            long expected = 4 * pieces + 3 * over - length(leg.getStart());

            assertEquals(leg.getLength(), expected,
                "the figure of eight does not add up: its pieces total " + (4 * pieces) + ", it runs over the"
                + " crossing " + over + " times at 3 each, and the reduction does not count the square it starts"
                + " on");
        }
    }

    /**
     * A berth whose approach is half measured is warned about, and a whole one is not (*"As long as lengths are
     * specified on the berth, it will work, right?  We want clear warnings to the user if so, then it's fine."*): the
     * room walk judges as soon as anything is measured.  Three states: nothing, switch only, everything.
     */
    @Test
    public void testAHalfMeasuredApproachIsWarnedAbout() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        assertTrue(session.lengths().stationsWithAHalfMeasuredApproach().isEmpty(),
            "a railway with nothing measured is warned about, and nothing is known there");

        session.lengths().setTileLength(key(3, 1), 1);

        assertTrue(halfMeasured(key(5, 1)),
            "the berth behind a measured switch and an unmeasured piece takes no train at all, and nothing says so");

        assertFalse(findings(AutonomyChecks.HALF_MEASURED_APPROACH, key(5, 1)).isEmpty(),
            "the editor's findings say nothing about a berth that is closed to every train");

        session.lengths().setTileLength(key(4, 1), 2);
        session.lengths().setTileLength(key(2, 1), 2);
        session.lengths().setTileLength(key(1, 1), 2);
        session.lengths().setTileLength(key(5, 1), 2);

        assertTrue(session.lengths().stationsWithAHalfMeasuredApproach().isEmpty(),
            "the approach is measured throughout and the warning is still up: "
            + session.lengths().stationsWithAHalfMeasuredApproach());
    }

    /**
     * The warning is about the berths the rule runs on, and about ONE approach at a time.  `whyABerthCannotHoldIt`
     * returns at once for a station autonomy chooses, and the walk judges the approach a train arrives on: a station
     * with one approach measured throughout and another with nothing measured is half measured on neither.
     */
    @Test
    public void testTheHalfMeasuredWarningMatchesTheRuleItQuotes() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        session.lengths().setTileLength(key(3, 1), 1);

        assertTrue(halfMeasured(key(5, 1)),
            "precondition: the parking berth is not warned about, so the exemption below shows nothing");

        session.stations().setAutoDestination(key(5, 1), true);

        assertTrue(session.lengths().stationsWithAHalfMeasuredApproach().isEmpty(),
            "an ordinary platform is warned about a refusal that never happens there - the berth rule exempts"
            + " every station autonomy may choose");
    }

    /**
     * The berth's own square counts, as the berth rule counts it (OB-278): the leg's path leaves out the square the leg
     * ends on, so the notice looks at that square too.
     *
     * MUTATION: stop the notice looking at the leg's end and both claims fail.
     */
    @Test
    public void testTheBerthsOwnSquareCountsInTheHalfMeasuredNotice() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        session.lengths().setTileLength(key(5, 1), 2);

        assertTrue(halfMeasured(key(5, 1)), "a berth measured on its own"
            + " square with nothing behind it is judged by the berth rule, which then refuses every train longer than the"
            + " berth - and the notice says nothing: " + session.lengths().stationsWithAHalfMeasuredApproach());

        session.lengths().setTileLength(key(5, 1), 0);
        session.lengths().setTileLength(key(4, 1), 2);
        session.lengths().setTileLength(key(3, 1), 1);
        session.lengths().setTileLength(key(2, 1), 2);

        assertTrue(halfMeasured(key(5, 1)), "the approach is measured and"
            + " the berth itself is not, which the berth rule counts as a square with no length - and the notice does"
            + " not: " + session.lengths().stationsWithAHalfMeasuredApproach());
    }

    /**
     * Segment Length opens empty on a run with no length and no answer, so pressing OK untouched records nothing; an
     * answered 0 still shows as 0 (*"no, add a clear button"*).
     *
     * MUTATION: prefill the measured length whatever it is, as it was, and the first claim fails.
     */
    @Test
    public void testSegmentLengthOpensEmptyWhereNothingHasBeenSaid() throws IOException
    {
        openBerthBehindASwitch(key(5, 1));

        AutonomyEditorPanel panel = panel();

        assertEquals(panel.segmentLengthPrefill(key(4, 1), true), "", "Segment Length opens holding a 0 on a run nobody"
            + " has measured or answered, so pressing OK records a deliberate 0 - off Mass Assign Lengths and off every"
            + " list of what still needs measuring - that nobody typed (GUI-B2)");

        session.lengths().answerTileLengthsZero(Collections.singleton(key(4, 1)));

        assertEquals(panel.segmentLengthPrefill(key(4, 1), false), "0", "a square answered 0 opens empty, hiding the"
            + " answer that was given");

        session.lengths().setTileLength(key(2, 1), 3);

        assertEquals(panel.segmentLengthPrefill(key(2, 1), false), "3", "a measured square does not open on its length");
    }

    /**
     * Segment Length on a run re-derives the railway once, not once per square: `touched()` is a full builder
     * construction, so a run is written in one call.  Counted through the graph's identity, which is what a rebuild
     * replaces.
     */
    @Test
    public void testSettingARunsLengthRebuildsOnce() throws IOException
    {
        openARunOfTwoPlainSquares();

        Map<TileKey, Integer> run = new LinkedHashMap<>();

        run.put(key(2, 1), 3);
        run.put(key(3, 1), 0);

        Object before = session.getGraph();

        session.lengths().setTileLengths(run);

        assertNotSame(session.getGraph(), before, "precondition: nothing was re-derived at all, so nothing was written");

        assertEquals(length(2, 1), 3, "the run did not take its length");
        assertEquals(length(3, 1), 0, "the follower was not cleared");

        // One per call, not one per square: two writes of two squares are two derivations and not four.
        Object after = session.getGraph();

        run.put(key(2, 1), 4);

        session.lengths().setTileLengths(run);

        assertNotSame(session.getGraph(), after, "the second write re-derived nothing");
    }
}
