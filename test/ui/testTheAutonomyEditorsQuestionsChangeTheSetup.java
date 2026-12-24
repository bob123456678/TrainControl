package ui;

import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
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
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.gui.util.ControlHints;
import support.Answering;
import support.Components;

/**
 * The autonomy editor's questions, answered as the user answers them, and what each answer leaves in the setup once the
 * editor's Save has written it (FR-136 Phase 6).
 *
 * Each claim opens the editor afresh on the frozen railway (never `cs2_sample_layout`, OB-111), picks the item from the
 * menu the editor builds or presses the control of Station Settings, answers the real dialog, presses Save, and reads the
 * setup back from disk.  Between claims the setup is put back as it opened.
 *
 * @author Adam
 */
public class testTheAutonomyEditorsQuestionsChangeTheSetup
{
    private static support.FrozenEditor frozen;
    private static MarklinControlStation model;
    private static AutonomySession session;

    private static final String PAGE = "1 - Main";

    private LayoutEditor editor;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        frozen = support.FrozenEditor.open();
        model = frozen.model;
        session = frozen.session;
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (frozen != null) frozen.close();
    }

    /** The setup put back as it opened, the railway built from it, and the editor opened on the main page. */
    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        if (frozen == null) throw new SkipException("the class did not set up");

        frozen.putBack();

        editor = frozen.editorOn(PAGE);
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        org.traincontrol.gui.autonomy.FacingPrompt.answerForTests(null);

        support.FrozenEditor.dispose(editor);

        editor = null;
    }

    // ---------------------------------------------------------------- Bulk Tools

    /**
     * Home All Trains Where They Stand, answered Yes: every standing train's square is its home, saved.  The question says
     * how many.
     *
     * MUTATION: have the Yes skip `session.trains().homeEveryPlacedTrain()`, and this fails.
     */
    @Test
    public void testHomeAllTrainsWhereTheyStandYesHomesEachOnItsSquare() throws Exception
    {
        Map<TileKey, String> standing = session.lengths().trainsWhereTheyStand();

        assertFalse(standing.isEmpty(), "precondition: no train stands on the frozen railway");

        List<String> asked = pressAndAnswer(bulkItem(I18n.f("autolayout.ui.menuHomeEveryTrainWhereItStands",
            standing.size())), yesTo(I18n.f("autolayout.ui.confirmHomeEveryTrainWhereItStands", standing.size())));

        assertEquals(asked.get(0), I18n.f("autolayout.ui.confirmHomeEveryTrainWhereItStands", standing.size()),
            "the question is not the one about homing the standing trains");

        AutonomySession saved = saveAndReadBack();

        Map<TileKey, String> wrong = new LinkedHashMap<>();

        for (Map.Entry<TileKey, String> e : standing.entrySet())
        {
            if (!e.getValue().equals(saved.stations().getPointProperty(e.getKey(), "home")))
            {
                wrong.put(e.getKey(), String.valueOf(saved.stations().getPointProperty(e.getKey(), "home")));
            }
        }

        assertTrue(wrong.isEmpty(), "after Yes and Save, these squares are not the home of the train on them: " + wrong);
    }

    /**
     * Answered No, it changes no home.
     *
     * MUTATION: let No fall through to the homing, and this fails.
     */
    @Test
    public void testHomeAllTrainsWhereTheyStandNoChangesNoHome() throws Exception
    {
        Map<TileKey, String> homes = homesIn(session);

        Map<TileKey, String> standing = session.lengths().trainsWhereTheyStand();

        assertFalse(standingAsHomes(standing).equals(homes), "precondition: every train already stands at its"
            + " home, so a No and a Yes would leave the same homes");

        pressAndAnswer(bulkItem(I18n.f("autolayout.ui.menuHomeEveryTrainWhereItStands", standing.size())), no());

        assertEquals(homesIn(saveAndReadBack()), homes, "after No and Save, the homes changed");
    }

    /**
     * Clear All Home Locomotives, answered Yes: no square has a home, the strip says how many were cleared, saved; the
     * trains stay where they stand.
     *
     * MUTATION: have the Yes skip `session.trains().clearEveryHome()`, and this fails.
     */
    @Test
    public void testClearAllHomeLocomotivesYesClearsEveryHome() throws Exception
    {
        int homed = session.trains().tilesWithAHome().size();

        assertTrue(homed > 0, "precondition: no square of the frozen railway has a home");

        Map<TileKey, String> placed = session.trains().placementsAutonomyWillWrite();

        List<String> asked = pressAndAnswer(bulkItem(I18n.f("autolayout.ui.menuClearAllHomeLocomotives", homed)),
            yesTo(I18n.t("autolayout.ui.confirmClearAllHomeLocomotives")));

        assertEquals(asked.get(0), I18n.t("autolayout.ui.confirmClearAllHomeLocomotives"), "the question is not the one"
            + " about clearing the homes");

        Object banner = support.Reflect.get(AutonomyEditorPanel.class, panel(), "messageBanner");

        assertEquals(String.valueOf(support.Reflect.get(banner.getClass(), banner, "saying")),
            I18n.f("autosetup.ui.infoHomesCleared", homed), "the strip does not say how many homes were cleared");

        AutonomySession saved = saveAndReadBack();

        assertEquals(saved.trains().tilesWithAHome(), new ArrayList<TileKey>(), "after Yes and Save, squares still have homes");

        assertEquals(saved.trains().placementsAutonomyWillWrite(), placed, "clearing the homes moved the trains");
    }

    /**
     * Answered No, every home stays.
     *
     * MUTATION: let No fall through to the clear, and this fails.
     */
    @Test
    public void testClearAllHomeLocomotivesNoKeepsEveryHome() throws Exception
    {
        Map<TileKey, String> homes = homesIn(session);

        assertFalse(homes.isEmpty(), "precondition: no square of the frozen railway has a home");

        pressAndAnswer(bulkItem(I18n.f("autolayout.ui.menuClearAllHomeLocomotives", session.trains().tilesWithAHome().size())),
            no());

        assertEquals(homesIn(saveAndReadBack()), homes, "after No and Save, the homes changed");
    }

    /**
     * Place All Trains at Their Homes, answered Yes: each train with a home stands on it, and a train with none is taken
     * off, saved.  The question gives both counts.
     *
     * MUTATION: have the Yes skip `session.trains().placeEveryTrainAtHome(...)`, and this fails.
     */
    @Test
    public void testPlaceAllTrainsAtTheirHomesYesStandsEachOnItsHome() throws Exception
    {
        Map<TileKey, String> homes = session.trains().homesToPlace();

        assertTrue(awayFromHome(homes, session) > 0, "precondition: every train already stands at its home");

        String question = I18n.f("autolayout.ui.confirmPlaceEveryTrainAtHome", homes.size(), homeless(homes));

        List<String> asked = pressAndAnswer(bulkItem(I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", homes.size())),
            yesTo(question));

        assertEquals(asked.get(0), question, "the question does not give the homes and the trains without one");

        AutonomySession saved = saveAndReadBack();

        assertEquals(awayFromHome(homes, saved), 0, "after Yes and Save, a train with a home is not on it: "
            + saved.trains().placementsAutonomyWillWrite());

        Set<String> placedNow = new LinkedHashSet<>(saved.trains().placementsAutonomyWillWrite().values());

        placedNow.removeAll(homes.values());

        assertTrue(placedNow.isEmpty(), "after Yes and Save, trains with no home still stand: " + placedNow);
    }

    /**
     * Answered No, no train moves.
     *
     * MUTATION: let No fall through to the placing, and this fails.
     */
    @Test
    public void testPlaceAllTrainsAtTheirHomesNoMovesNoTrain() throws Exception
    {
        Map<TileKey, String> homes = session.trains().homesToPlace();

        assertTrue(awayFromHome(homes, session) > 0, "precondition: every train already stands at its home");

        Map<TileKey, String> placed = session.trains().placementsAutonomyWillWrite();

        pressAndAnswer(bulkItem(I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", homes.size())), no());

        assertEquals(saveAndReadBack().trains().placementsAutonomyWillWrite(), placed, "after No and Save, the trains moved");
    }

    // ---------------------------------------------------------------- a square's own questions

    /**
     * Speed Into Here given 150: the square's multiplier is 1.5, saved.
     *
     * MUTATION: store the percentage as `value / 10.0`, and this fails.
     */
    @Test
    public void testSpeedMultiplierTakesAPercentage() throws Exception
    {
        TileKey square = aStationWithATrain();

        assertNull(session.stations().getPointProperty(square, "speedMultiplier"), "precondition: the square has a multiplier");

        support.StationDoors.typeAndEnter(support.StationDoors.open(panel(), square), "station.speed", "150");

        assertEquals(numberOf(saveAndReadBack().stations().getPointProperty(square, "speedMultiplier")), 1.5,
            "after 150% and Save, the square's multiplier is not 1.5");
    }

    /**
     * Given 250, it is refused beside the field with the sentence giving the range, and nothing is written.
     *
     * MUTATION: let the range run to 300, and this fails.
     */
    @Test
    public void testSpeedMultiplierRefusesAboveTwoHundred() throws Exception
    {
        assertRefusedPercent("250");
    }

    /**
     * Given a word, it is refused with the same sentence, and nothing is written.
     *
     * MUTATION: leave the refusal out of the catch, and this fails.
     */
    @Test
    public void testSpeedMultiplierRefusesAWord() throws Exception
    {
        assertRefusedPercent("fast");
    }

    private void assertRefusedPercent(final String typed) throws Exception
    {
        TileKey square = aStationWithATrain();

        assertNull(session.stations().getPointProperty(square, "speedMultiplier"), "precondition: the square has a multiplier");

        org.traincontrol.gui.autonomyeditor.StationSettingsWindow window = support.StationDoors.open(panel(), square);

        support.StationDoors.typeAndEnter(window, "station.speed", typed);

        assertEquals(support.StationDoors.said(window, "station.speedProblem"),
            I18n.t("autolayout.ui.errorInvalidSpeedMultiplier"), typed + " was refused with another sentence");

        assertEquals(support.StationDoors.text(window, "station.speed"), typed, "the refusal took back what was typed");

        assertNull(saveAndReadBack().stations().getPointProperty(square, "speedMultiplier"), typed + " was written as the square's"
            + " multiplier");
    }

    /**
     * All except with nothing on the list opens it; one chosen and OK: the square keeps that train out, saved.
     *
     * MUTATION: store the list as empty, and this fails.
     */
    @Test
    public void testExcludedLocomotivesKeepsTheChosenOneOut() throws Exception
    {
        TileKey square = aStationWithATrain();

        String home = (String) session.stations().getPointProperty(square, "home");

        String chosen = null;

        for (String name : model.getLocList())
        {
            if (chosen == null && !name.equals(home)) chosen = name;
        }

        assertNotNull(chosen, "precondition: no locomotive to keep out");

        List<String> asked = support.StationDoors.press(support.StationDoors.open(panel(), square), "station.whichBlack",
            choosing(chosen));

        assertEquals(asked.size(), 1, "keeping " + chosen + " out asked more than its question: " + asked);

        assertEquals(String.valueOf(saveAndReadBack().stations().getPointProperty(square, "excludedLocs")),
            new org.json.JSONArray().put(chosen).toString(), "after choosing " + chosen + " and Save, the square does not"
            + " keep it out");
    }

    /**
     * Keeping out the square's own home train asks first, naming it; No writes nothing.
     *
     * MUTATION: let the question's No carry on to the write, and this fails.
     */
    @Test
    public void testExcludingTheHomeTrainAsksAndNoWritesNothing() throws Exception
    {
        TileKey square = null;

        for (Map.Entry<TileKey, String> e : session.trains().homesToPlace().entrySet())
        {
            if (square == null && PAGE.equals(e.getKey().getPage())
                && session.stations().getPointProperty(e.getKey(), "excludedLocs") == null) square = e.getKey();
        }

        assertNotNull(square, "precondition: no square on " + PAGE + " has a home");

        final String home = (String) session.stations().getPointProperty(square, "home");

        final boolean[] listed = {false};

        List<String> asked = support.StationDoors.press(support.StationDoors.open(panel(), square), "station.whichBlack", message ->
        {
            if (listed[0]) return noAnswer();

            listed[0] = true;

            return choosing(home).apply(message);
        });

        assertEquals(asked.size(), 2, "keeping out the home train " + home + " did not ask about it: " + asked);

        assertTrue(asked.get(1).contains(home), "the question does not name the home train " + home + ": " + asked.get(1));

        assertNull(saveAndReadBack().stations().getPointProperty(square, "excludedLocs"), "after No and Save, the square keeps a"
            + " train out");
    }

    /**
     * Home Locomotive given a train homed elsewhere asks before it moves the home; Yes moves it, saved: home here, and not
     * there.
     *
     * MUTATION: skip the question, and this fails.
     */
    @Test
    public void testAHomeElsewhereIsMovedOnlyOnYes() throws Exception
    {
        Object[] picked = aSquareAndATrainHomedElsewhere();

        TileKey square = (TileKey) picked[0];
        String train = (String) picked[1];
        TileKey elsewhere = (TileKey) picked[2];

        String question = I18n.f("autolayout.ui.confirmHomeIsAlreadySet", train, "").trim();

        List<Answering.Question> asked = support.StationDoors.pickAndAnswer(support.StationDoors.open(panel(), square),
            "station.home", train, message ->
            message.startsWith(question.substring(0, Math.min(question.length(), 12))) ? yes() : Answering.pressAt(0));

        assertTrue(asked.size() >= 1 && asked.get(0).message.contains(train), "giving " + train + " a second home did not"
            + " ask first");

        AutonomySession saved = saveAndReadBack();

        assertEquals(saved.stations().getPointProperty(square, "home"), train, "after Yes and Save, " + train + " is not at home here");

        assertNull(saved.stations().getPointProperty(elsewhere, "home"), "after Yes and Save, " + train + " is still at home"
            + " where it was");
    }

    /**
     * Answered No, both homes stay as they were.
     *
     * MUTATION: let No carry on to `setHome`, and this fails.
     */
    @Test
    public void testAHomeElsewhereStaysOnNo() throws Exception
    {
        Object[] picked = aSquareAndATrainHomedElsewhere();

        TileKey square = (TileKey) picked[0];
        String train = (String) picked[1];
        TileKey elsewhere = (TileKey) picked[2];

        Object homeHere = session.stations().getPointProperty(square, "home");

        List<Answering.Question> asked = support.StationDoors.pickAndAnswer(support.StationDoors.open(panel(), square),
            "station.home", train, message -> noAnswer());

        assertTrue(asked.size() >= 1, "giving " + train + " a second home did not ask first");

        AutonomySession saved = saveAndReadBack();

        assertEquals(saved.stations().getPointProperty(square, "home"), homeHere, "after No and Save, the square's home changed");

        assertEquals(saved.stations().getPointProperty(elsewhere, "home"), train, "after No and Save, " + train + " lost its home");
    }

    /**
     * Remove {0} takes the train off the square, saved, and leaves every other train where it was.
     *
     * MUTATION: have the item skip `session.trains().placeLocomotive(target, null)`, and this fails.
     */
    @Test
    public void testRemoveTakesTheTrainOffTheSquare() throws Exception
    {
        TileKey square = aStationWithATrain();

        String train = session.trains().getLocomotiveNameAt(square);

        Map<TileKey, String> others = session.trains().placementsAutonomyWillWrite();

        others.remove(square);

        pressAndAnswer(tileItem(square, I18n.f("layout.ui.menuRemoveLocomotive", train)), message -> null);

        AutonomySession saved = saveAndReadBack();

        assertNull(saved.trains().getLocomotiveNameAt(square), "after Remove and Save, " + train + " still stands on the square");

        assertEquals(saved.trains().placementsAutonomyWillWrite(), others, "Remove moved other trains");
    }

    // ---------------------------------------------------------------- the keys (FR-200)

    /**
     * Delete over a square takes its train off as Remove does; Control+Delete, the main window's database delete, takes
     * nothing off here.
     *
     * MUTATION: drop `is(evt, DELETE_KEY)` from the FR-200 branch of `LayoutEditor.formKeyPressed`, and the train stays.
     */
    @Test
    public void testDeleteTakesTheTrainOffTheSquareUnderThePointer() throws Exception
    {
        TileKey square = aStationWithATrain();

        String train = panel().locomotiveAt(square);

        assertEquals(keyOver(square, java.awt.event.KeyEvent.VK_DELETE, java.awt.event.InputEvent.CTRL_DOWN_MASK),
            new ArrayList<String>(), "Control+Delete asked something");

        assertEquals(panel().locomotiveAt(square), train, "Control+Delete took " + train + " off the square");

        keyOver(square, java.awt.event.KeyEvent.VK_DELETE, 0);

        assertNull(panel().locomotiveAt(square), "Delete left " + train + " on the square under the pointer");
    }

    /**
     * Control+V over an empty station moves the main window's selected locomotive there, as Place {0} does.
     *
     * MUTATION: drop `is(evt, PASTE_KEY)` from the FR-200 branch of `LayoutEditor.formKeyPressed`, and nothing is placed.
     */
    @Test
    public void testControlVPlacesTheSelectedLocomotiveOnTheSquareUnderThePointer() throws Exception
    {
        TileKey square = anEmptyStation();

        // One standing at another station, so it moves: the claims after this one expect the trains the setup has
        String train = session.trains().getLocomotiveNameAt(aStationWithATrain());

        select(train);

        keyOver(square, java.awt.event.KeyEvent.VK_V, java.awt.event.InputEvent.CTRL_DOWN_MASK);

        assertEquals(panel().locomotiveAt(square), train, "Control+V did not put the selected locomotive on the square");
    }

    /**
     * Delete while a run holds the setup takes nothing off and asks nothing, saying why on the editor's strip: a held key
     * repeats.
     *
     * MUTATION: drop `editor.heldByARun()` from `EditorTileMenus.clickByKey`, and Remove's own refusal is a dialog.
     */
    @Test
    public void testDeleteWaitsForARun() throws Exception
    {
        TileKey square = aStationWithATrain();

        String train = panel().locomotiveAt(square);

        org.traincontrol.automation.Layout railway = model.getAutoLayout();

        railway.setStagingInProgress(true);

        try
        {
            assertEquals(keyOver(square, java.awt.event.KeyEvent.VK_DELETE, 0), new ArrayList<String>(),
                "Delete during a run asked something");

            Object banner = support.Reflect.get(AutonomyEditorPanel.class, panel(), "messageBanner");

            assertEquals(String.valueOf(support.Reflect.get(banner.getClass(), banner, "saying")),
                I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING), "Delete during a run did not say why");
        }
        finally
        {
            railway.setStagingInProgress(false);
        }

        assertEquals(panel().locomotiveAt(square), train, "Delete during a run took " + train + " off");
    }

    /**
     * Delete once the pointer has left the squares takes nothing off the square it last outlined: the key is about the
     * square under the pointer.
     *
     * MUTATION: drop `this.pointerOnGrid` from the FR-200 branch of `LayoutEditor.formKeyPressed`, and the train comes
     * off.
     */
    @Test
    public void testDeleteWithThePointerOffTheSquaresTakesNothingOff() throws Exception
    {
        TileKey square = aStationWithATrain();

        String train = panel().locomotiveAt(square);

        keyOver(square, java.awt.event.KeyEvent.VK_DELETE, 0, true);

        assertEquals(panel().locomotiveAt(square), train, "Delete with the pointer off the squares took " + train + " off");
    }

    /**
     * Delete and Control+V while a guard, Closed while occupied or tail pick waits for a click change nothing, in the
     * editor or once saved: the pick owns the next click, as it owns a press on a train.
     *
     * MUTATION: drop `editor.pickOrReturnInProgress()` from `EditorTileMenus.clickByKey`, and Delete takes the train off.
     */
    @Test
    public void testDeleteAndControlVChangeNothingWhileAPickWaits() throws Exception
    {
        TileKey square = aStationWithATrain();
        TileKey empty = anEmptyStation();

        select(panel().locomotiveAt(square));

        AutonomySession disk = new AutonomySession(frozen.sandbox.getFolder());

        disk.open(support.LayoutSandbox.wiredPages(model));

        org.json.JSONObject saved = disk.edits().snapshotSetup();
        org.json.JSONObject asFound = session.edits().snapshotSetup();

        for (String pick : new String[] {"guard", "Closed while occupied", "tail"})
        {
            // The tail pick's own door needs sensors the frozen railway's train crossed: armed as the drag claims do
            if (pick.equals("guard")) armTheGuardPick(square);
            else if (pick.equals("tail")) Components.onTheEventThread(() ->
            {
                support.Reflect.set(AutonomyEditorPanel.class, panel(), "tailFor", square);
                return null;
            });
            else invoke("armBlockerPick", square);

            assertTrue(Components.onTheEventThread(() -> panel().isAToolArmed()), "precondition: no " + pick + " pick");

            keyOver(square, java.awt.event.KeyEvent.VK_DELETE, 0);

            assertTrue(asFound.similar(session.edits().snapshotSetup()), "Delete during a " + pick + " pick changed setup");

            keyOver(empty, java.awt.event.KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);

            assertTrue(asFound.similar(session.edits().snapshotSetup()), "Control+V during a " + pick + " pick changed setup");

            if (pick.equals("guard")) escapeAndDone();
            else invoke("cancelPendingGesture", null);
        }

        assertTrue(saved.similar(saveAndReadBack().edits().snapshotSetup()), "Save wrote a change made during a pick");
    }

    /**
     * Delete with Test a Path armed still takes the train off, as it did: only a guard, Closed while occupied or tail pick
     * owns the key.
     *
     * MUTATION: put `editor.isAToolArmed()` back in `EditorTileMenus.clickByKey`, and Delete does nothing.
     */
    @Test
    public void testDeleteStillWorksWithTestAPathArmed() throws Exception
    {
        TileKey square = aStationWithATrain();

        AbstractButton testButton = (AbstractButton) support.Reflect.get(AutonomyEditorPanel.class, panel(), "testButton");

        SwingUtilities.invokeAndWait(testButton::doClick);

        assertTrue(Components.onTheEventThread(() -> panel().isAToolArmed()), "precondition: Test a Path is not armed");

        keyOver(square, java.awt.event.KeyEvent.VK_DELETE, 0);

        assertNull(panel().locomotiveAt(square), "Delete did nothing with Test a Path armed");
    }

    /**
     * Escape, then Delete queued right behind it, during a guard pick changes nothing: the pick's window is on its way
     * back, and the key waits for it as it does for the pick.
     *
     * MUTATION: test `signalFor != null || blockingFor != null` in `pickOrReturnInProgress` instead, and Delete takes the
     * train off.
     */
    @Test
    public void testDeleteQueuedBehindEscapeDuringAGuardPickChangesNothing() throws Exception
    {
        TileKey square = aStationWithATrain();
        armTheGuardPick(square);

        final org.traincontrol.gui.layout.LayoutLabel label = labelAt(square);
        String train = panel().locomotiveAt(square);

        // Both in one task, so Delete is handled before the guard window comes back
        SwingUtilities.invokeLater(() ->
        {
            editor.receiveMoveEvent(new java.awt.event.MouseEvent(label, java.awt.event.MouseEvent.MOUSE_MOVED,
                System.currentTimeMillis(), 0, 1, 1, 0, false), label);
            editor.dispatchEvent(escape());
            editor.dispatchEvent(new java.awt.event.KeyEvent(editor, java.awt.event.KeyEvent.KEY_PRESSED,
                System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_DELETE, java.awt.event.KeyEvent.CHAR_UNDEFINED));
        });

        doneWithTheGuardWindow();

        assertEquals(panel().locomotiveAt(square), train, "Delete queued behind Escape took " + train + " off");
    }

    /**
     * Escape during a guard pick ends it before a click already queued behind the key: the signal is not added (the
     * click does what a click does once no pick waits), and Escape asks nothing about closing the editor.
     *
     * MUTATION: move the Escape line of `LayoutEditor.formKeyPressed` back into its `invokeLater`, and the click adds
     * the signal, then the closing question comes.
     */
    @Test
    public void testEscapeEndsAGuardPickBeforeAClickQueuedBehindIt() throws Exception
    {
        // A station and a free signal its exit guard takes, on the frozen railway
        TileKey station = new TileKey(PAGE, 1, 10);
        TileKey signal = new TileKey(PAGE, 2, 2);

        assertEquals(session.getGraph().getTiles().get(signal).getType(),
            org.traincontrol.base.LayoutDiagramComponent.componentType.SIGNAL, "precondition: no signal at " + signal);

        armTheGuardPick(station);

        List<TileKey> guards = new ArrayList<>(session.guards().getProtectingSignals(station));
        final org.traincontrol.gui.layout.LayoutLabel label = labelAt(signal);

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            // Both in one task, so the click is handled before anything the key posts
            SwingUtilities.invokeLater(() ->
            {
                long now = System.currentTimeMillis();
                int x = label.getWidth() / 2, y = label.getHeight() / 2;

                editor.dispatchEvent(escape());

                for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED})
                {
                    label.dispatchEvent(new MouseEvent(label, id, now, id == MouseEvent.MOUSE_PRESSED
                        ? InputEvent.BUTTON1_DOWN_MASK : 0, x, y, 1, false, MouseEvent.BUTTON1));
                }
            });

            assertTrue(Components.waitFor(() -> support.StationDoors.guardWindow() != null, 10000),
                "the guard window did not come back");

            // A late Escape's question comes after the window: given two seconds to show
            Components.waitFor(() -> !answering.asked().isEmpty(), 2000);

            assertEquals(answering.asked(), new ArrayList<String>(), "Escape during the pick asked about closing");

            assertEquals(Components.onTheEventThread(() -> new ArrayList<>(session.guards().getProtectingSignals(station))),
                guards, "the click queued behind Escape added a signal to the exit guard");

            assertTrue(editor.isDisplayable(), "Escape during the pick closed the editor");
        }
        finally
        {
            doneWithTheGuardWindow();
        }
    }

    /**
     * With One-Way Run armed, a Closed while occupied or guard pick puts it down first: the click on the signal adds it to
     * the guard and turns no arrow (Adam: "Make sure that when guard signals are clicked, there's no change that
     * direction arrows can be changed.").
     *
     * MUTATION: drop `cancelPendingGesture()` from `armBlockerPick`, or from Click It on the Diagram in `EditorSignals`,
     * and One-Way Run takes the pick's clicks.
     */
    @Test
    public void testAPickPutsOneWayRunDownFirst() throws Exception
    {
        TileKey station = new TileKey(PAGE, 1, 10);
        TileKey signal = new TileKey(PAGE, 2, 2);
        final org.traincontrol.gui.layout.LayoutLabel label = labelAt(signal);
        AbstractButton oneWay = (AbstractButton) support.Reflect.get(AutonomyEditorPanel.class, panel(), "oneWayButton");

        SwingUtilities.invokeAndWait(oneWay::doClick);
        invoke("armBlockerPick", station);

        assertEquals(panel().getTool(), AutonomyEditorPanel.Tool.NONE, "One-Way Run stayed armed in a Closed while occupied pick");

        invoke("cancelPendingGesture", null);

        // As the user does: Station Settings open, then One-Way Run pressed, then the pencil
        org.traincontrol.gui.autonomyeditor.StationSettingsWindow settings = support.StationDoors.open(panel(), station);
        SwingUtilities.invokeAndWait(oneWay::doClick);

        assertEquals(panel().getTool(), AutonomyEditorPanel.Tool.ONE_WAY, "precondition: One-Way Run is not armed");

        pickTheGuardIn(settings);

        List<TileKey> guards = new ArrayList<>(session.guards().getProtectingSignals(station));
        String arrows = Components.onTheEventThread(() -> String.valueOf(session.edits().snapshotSetup().getJSONObject("shared")
            .opt("tileDirections")));

        assertFalse(guards.contains(signal), "precondition: " + signal + " already guards " + station);

        try
        {
            SwingUtilities.invokeLater(() ->
            {
                long now = System.currentTimeMillis();
                int x = label.getWidth() / 2, y = label.getHeight() / 2;

                for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED})
                {
                    label.dispatchEvent(new MouseEvent(label, id, now, id == MouseEvent.MOUSE_PRESSED
                        ? InputEvent.BUTTON1_DOWN_MASK : 0, x, y, 1, false, MouseEvent.BUTTON1));
                }
            });

            Components.waitFor(() -> support.StationDoors.guardWindow() != null, 10000);

            assertTrue(Components.onTheEventThread(() -> session.guards().getProtectingSignals(station).contains(signal)),
                "the click on the signal did not add it to the guard");
            assertEquals(Components.onTheEventThread(() -> String.valueOf(session.edits().snapshotSetup().getJSONObject("shared")
                .opt("tileDirections"))), arrows, "the click on the signal changed direction arrows");
        }
        finally
        {
            Components.onTheEventThread(() -> panel().putToolsDown());
            doneWithTheGuardWindow();
        }
    }

    /**
     * Two Escapes queued together during a guard pick: the first ends it, and the second waits for its window, so it
     * neither asks about closing the editor nor closes it.
     *
     * MUTATION: drop `autonomyPanel.pickOrReturnInProgress()` from `LayoutEditor.letGoOfWhateverIsHeld`, and the second
     * Escape closes the editor.
     */
    @Test
    public void testASecondEscapeQueuedDuringAGuardPickAsksNothing() throws Exception
    {
        armTheGuardPick(new TileKey(PAGE, 1, 10));

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            // Both in one task, so the second is handled before the guard window comes back
            SwingUtilities.invokeLater(() ->
            {
                editor.dispatchEvent(escape());
                editor.dispatchEvent(escape());
            });

            boolean back = Components.waitFor(() -> support.StationDoors.guardWindow() != null, 10000);

            Components.waitFor(() -> !answering.asked().isEmpty(), 2000);

            assertTrue(editor.isDisplayable(), "the second Escape closed the editor");
            assertEquals(answering.asked(), new ArrayList<String>(), "the second Escape asked about closing the editor");
            assertTrue(back, "the guard window did not come back");
        }
        finally
        {
            doneWithTheGuardWindow();
        }
    }

    /**
     * Control+Enter is Save: the editor closes, and the change is in the setup read back from disk.
     *
     * MUTATION: drop the Control+Enter branch from `LayoutEditor.formKeyPressed`, and nothing is written.
     */
    @Test
    public void testControlEnterSaves() throws Exception
    {
        TileKey square = aStationWithATrain();

        pressAndAnswer(tileItem(square, I18n.f("layout.ui.menuRemoveLocomotive", panel().locomotiveAt(square))),
            message -> null);

        try (Answering answering = Answering.start(message -> null))
        {
            support.Keys.press(editor, java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.CTRL_DOWN_MASK);
        }

        assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 10000), "Control+Enter did not save and close");

        AutonomySession saved = new AutonomySession(frozen.sandbox.getFolder());

        saved.open(support.LayoutSandbox.wiredPages(model));

        assertNull(saved.trains().getLocomotiveNameAt(square), "Control+Enter did not write the change");
    }

    /**
     * Place {0} and Remove {0} show the keys that do them over a square.
     *
     * MUTATION: drop the `showShortcut` from `EditorTileMenus.removeItem`.
     */
    @Test
    public void testPlaceAndRemoveShowTheirKeys() throws Exception
    {
        TileKey square = aStationWithATrain();

        AbstractButton remove = tileItem(square, I18n.f("layout.ui.menuRemoveLocomotive", panel().locomotiveAt(square)));

        assertEquals(((javax.swing.JMenuItem) remove).getAccelerator(), LayoutEditor.DELETE_KEY, "Remove does not show Delete");

        String other = null;

        for (String each : model.getLocList()) if (other == null && !each.equals(panel().locomotiveAt(square))) other = each;

        select(other);

        AbstractButton place = tileItem(square, I18n.f("layout.ui.menuPlaceLocomotive", other));

        assertEquals(((javax.swing.JMenuItem) place).getAccelerator(), LayoutEditor.PASTE_KEY, "Place does not show Control+V");
    }

    /**
     * Makes the main window's selected locomotive this one.  Set, never toggled: `mapLocToCurrentButton` takes a train
     * off a button that already holds it.
     */
    private static void select(final String name)
    {
        Components.onTheEventThread(() ->
        {
            if (frozen.ui.getActiveLoc() == null || !name.equals(frozen.ui.getActiveLoc().getName()))
            {
                frozen.ui.mapLocToCurrentButton(name);
            }

            return null;
        });

        assertTrue(Components.waitFor(() -> frozen.ui.getActiveLoc() != null
            && name.equals(frozen.ui.getActiveLoc().getName()), 10000), "precondition: " + name + " is not selected");
    }

    /** Puts the pointer on a square and presses a key on the editor in the same step, and gives what it asked. */
    private List<String> keyOver(TileKey square, int key, int modifiers) throws Exception
    {
        return keyOver(square, key, modifiers, false);
    }

    /** The same, the pointer first leaving the squares for the panel beside them when `left`. */
    private List<String> keyOver(TileKey square, int key, int modifiers, boolean left) throws Exception
    {
        try (Answering answering = Answering.start(message -> null))
        {
            Components.onTheEventThread(() ->
            {
                // Found in the same step too: a redraw leaves an earlier label on no square
                org.traincontrol.gui.layout.LayoutLabel label = labelAt(square);

                editor.receiveMoveEvent(new java.awt.event.MouseEvent(label, java.awt.event.MouseEvent.MOUSE_MOVED,
                    System.currentTimeMillis(), 0, 1, 1, 0, false), label);

                if (left) editor.receiveExitEvent(new java.awt.event.MouseEvent(label,
                    java.awt.event.MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, -5000, -5000, 0, false), label);

                editor.dispatchEvent(new java.awt.event.KeyEvent(editor, java.awt.event.KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(), modifiers, key, java.awt.event.KeyEvent.CHAR_UNDEFINED));

                return null;
            });

            // The handler runs in a posted task of its own
            Components.settle();

            return answering.asked();
        }
    }

    // ---------------------------------------------------------------- what the strip and the questions say (OB-652)

    /**
     * Show a Station Name Here takes a station with no name of its own, which the list gives by its square.
     *
     * MUTATION: look the choice up among the names given only, and this fails.
     */
    @Test
    public void testAStationWithNoNameIsShownOnTheSquareAsked() throws Exception
    {
        TileKey station = new TileKey(PAGE, 8, 6), square = new TileKey(PAGE, 9, 0);

        Components.onTheEventThread(() -> { session.stations().setPointName(station, ""); return null; });

        String listed = session.stations().pointNameForTile(station);

        chooseInTheList(tileItem(square, I18n.t("autosetup.ui.menuShowStationHere")), listed);

        assertEquals(session.captions().getCaptionTarget(square), station, listed + " was chosen, and the square shows another");
        assertTrue(strip().startsWith(I18n.f("autosetup.ui.setStationLabel", session.stations().describeTile(station))), strip());
    }

    /**
     * Segment Length on a square apart from the ones picked sets that square alone; on a picked one, all of them.
     *
     * MUTATION: have `pickedWith` answer the selection whatever the square, and this fails.
     */
    @Test
    public void testSegmentLengthIsForTheSquareAskedAbout() throws Exception
    {
        TileKey one = new TileKey(PAGE, 5, 2), two = new TileKey(PAGE, 6, 2), other = new TileKey(PAGE, 8, 6);
        int was = session.getStore().getTileLength(one);

        for (TileKey asked : new TileKey[] {other, one})
        {
            Components.onTheEventThread(() ->
            {
                panel().tileClicked(one, null, true);
                panel().tileClicked(two, null, true);
                return null;
            });

            pressAndAnswer(tileItem(asked, I18n.t("autosetup.ui.menuSetLength")), message -> Answering.type("77"));

            assertEquals(session.getStore().getTileLength(other), 77, "asked on " + asked);
            assertEquals(session.getStore().getTileLength(one), asked.equals(one) ? 77 : was, "asked on " + asked);
        }

        assertEquals(session.getStore().getTileLength(two), 77, "a picked square was left out");
    }

    /**
     * Pair with a Link on a link that had a partner names the one now left alone.
     *
     * MUTATION: leave the old partner unsaid, and this fails.
     */
    @Test
    public void testPairingALinkSaysWhichOneIsLeftAlone() throws Exception
    {
        TileKey link = new TileKey(PAGE, 0, 0), taken = new TileKey(PAGE, 15, 5);
        TileKey left = session.getStore().getPortalPartner(taken);

        assertNotNull(left, "precondition: " + taken + " has no partner");

        chooseInTheList(tileItem(link, I18n.t("autosetup.ui.menuPairLink")),
            I18n.f("autosetup.ui.labelUnnamedLink", taken.toString()));

        assertEquals(session.getStore().getPortalPartner(link), taken, "precondition: the links were not paired");
        assertEquals(strip(), I18n.f("autosetup.ui.warnLinkNeverPaired", left.toString()));
    }

    /**
     * On a page left out of autonomy the keys that answer say that is why, not that the square cannot be routed or is no
     * sensor.  Unticking the box takes that off the strip, and Control+O on an empty square then says its own sentence.
     *
     * MUTATION: answer `whyIgnored` with the square's own reason, leave Control+O its sentence or give it `whyIgnored`
     * everywhere, or say nothing at the untick, and this fails.
     */
    @Test
    public void testTheKeysSayThePageIsLeftOut() throws Exception
    {
        TileKey station = new TileKey(PAGE, 8, 6);

        Components.onTheEventThread(() -> { session.setPageExcluded(PAGE, true); panel().refresh(); return null; });

        for (int key : new int[] {java.awt.event.KeyEvent.VK_E, java.awt.event.KeyEvent.VK_N,
            java.awt.event.KeyEvent.VK_B, java.awt.event.KeyEvent.VK_H, java.awt.event.KeyEvent.VK_O})
        {
            Components.onTheEventThread(() -> { panel().putToolsDown(); banner("show", "-"); return null; });

            assertEquals(keyOver(station, key, InputEvent.CTRL_DOWN_MASK), new ArrayList<String>());
            assertEquals(strip(), I18n.t("autosetup.ui.infoPageIgnored"), "Control+" + (char) key);
        }

        Components.press(Components.withText(editor, I18n.t("autosetup.ui.btnExcludeThisPage")));
        Components.settle();

        assertEquals(strip(), I18n.t("autosetup.ui.hintClickToCycle"), "after the untick");

        Components.onTheEventThread(() -> panel().openStationSettings(new TileKey(PAGE, 0, 9)));

        assertEquals(strip(), I18n.t("autosetup.ui.infoNoStationSettings"));
    }

    /**
     * Exclude Page puts Mass Edit down, prompt included, and grays it.
     *
     * MUTATION: put down One-Way Run only, or leave Mass Edit enabled, and this fails.
     */
    @Test
    public void testExcludePagePutsMassEditDown() throws Exception
    {
        AbstractButton pick = support.StationDoors.part(editor, "autonomy.pickStations", AbstractButton.class);

        Components.press(pick);
        Components.settle();

        assertEquals(panel().getTool(), AutonomyEditorPanel.Tool.STATIONS, "precondition: Mass Edit is not armed");

        pressAndAnswer(Components.withText(editor, I18n.t("autosetup.ui.btnExcludeThisPage")), message -> yes());

        assertTrue(session.getStore().getExcludedPages().contains(PAGE), "precondition: the page was not excluded");
        assertEquals(panel().getTool(), AutonomyEditorPanel.Tool.NONE, "Mass Edit is still armed");
        assertFalse(pick.isSelected() || pick.isEnabled(), "the Mass Edit button is still offered");
        assertEquals(strip(), I18n.t("autosetup.ui.hintClickToCycle"));
    }

    /**
     * One-Way Run to a square no track leads to says so without asking which way, and waits for another pair.
     *
     * MUTATION: look for the track once the question is answered, and this fails.
     */
    @Test
    public void testOneWayRunWithNoTrackBetweenAsksNothing() throws Exception
    {
        Components.press((AbstractButton) support.Reflect.get(AutonomyEditorPanel.class, panel(), "oneWayButton"));

        try (Answering answering = Answering.start(message -> Answering.pressAt(2)))
        {
            SwingUtilities.invokeLater(() -> panel().tileClicked(new TileKey(PAGE, 3, 1), null, false));
            SwingUtilities.invokeLater(() -> panel().tileClicked(new TileKey(PAGE, 5, 0), null, false));
            Components.settle();

            assertEquals(answering.asked(), new ArrayList<String>());
        }

        assertEquals(strip(), I18n.t("autosetup.ui.oneWayNoPath"));
        assertEquals(panel().getTool(), AutonomyEditorPanel.Tool.ONE_WAY, "One-Way Run was put down");
    }

    /**
     * An Unavailable while pick that finds its square takes the refusal before it off the strip, which goes back to what
     * a click does with Mass Edit on.
     *
     * MUTATION: say nothing once the pick is answered, or what a click does with no tool, and this fails.
     */
    @Test
    public void testAPickAnsweredTakesTheRefusalBeforeItOffTheStrip() throws Exception
    {
        TileKey station = new TileKey(PAGE, 8, 6), noStation = new TileKey(PAGE, 5, 9), other = new TileKey(PAGE, 9, 6);

        Components.press(support.StationDoors.part(editor, "autonomy.pickStations", AbstractButton.class));
        invoke("armBlockerPick", station);
        Components.onTheEventThread(() -> { panel().tileClicked(noStation, null, false); return null; });

        assertEquals(strip(), I18n.f("autosetup.ui.errorBlockerNotAStation", session.stations().describeTile(noStation)));

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() -> panel().tileClicked(other, null, false));
            assertTrue(answering.awaitAsked(1, 10000), "precondition: the list did not come back");
            Components.settle();
        }

        assertTrue(session.getStore().getBlockingPoints(station).contains(other), "precondition: the pick was not taken");
        assertEquals(panel().getTool(), AutonomyEditorPanel.Tool.STATIONS, "precondition: Mass Edit is not on");
        assertEquals(strip(), I18n.t("autosetup.ui.promptPickStations"));
    }

    /** Presses an item whose question holds a list, picks this in it, and OK. */
    private static void chooseInTheList(AbstractButton item, String text)
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).looking(dialog ->
            Components.find(dialog, javax.swing.JComboBox.class, null).setSelectedItem(text)))
        {
            SwingUtilities.invokeLater(item::doClick);
            assertTrue(answering.awaitAsked(1, 10000), "precondition: it asked nothing");
            Components.settle();
        }
    }

    /** What the strip says. */
    private String strip()
    {
        return Components.onTheEventThread(() ->
        {
            Object banner = support.Reflect.get(AutonomyEditorPanel.class, panel(), "messageBanner");

            return String.valueOf(support.Reflect.get(banner.getClass(), banner, "saying"));
        });
    }

    private void banner(String method, String text) throws Exception
    {
        Object banner = support.Reflect.get(AutonomyEditorPanel.class, panel(), "messageBanner");

        support.Reflect.call(banner.getClass(), banner, method, text);
    }

    // ---------------------------------------------------------------- the station's protecting signals

    /**
     * Exit Guard's pencil, then By Address with a signal's address, then Done: the window closes and the station is
     * protected by that signal, saved.
     *
     * MUTATION: have By Address skip pairing what it found, or Done leave the window open, and this fails.
     */
    @Test
    public void testASignalPairedByAddressIsKeptOnDone() throws Exception
    {
        TileKey station = aStationWithNoSignal();
        TileKey signal = aSignalOnThePage();

        int address = session.getGraph().getTiles().get(signal).getAddress();

        List<String> asked = pairBy(station, String.valueOf(address), 1, 1);

        assertEquals(asked, java.util.Collections.singletonList(I18n.t("autosetup.ui.promptSignalAddress")),
            "pairing by address asked something else, or more");

        assertEquals(saveAndReadBack().guards().getProtectingSignals(station), java.util.Collections.singletonList(signal),
            "after By Address " + address + ", Done and Save, the station is not protected by that signal");
    }

    /**
     * An address that is not a number is refused with the sentence naming it, and nothing is paired.
     *
     * MUTATION: drop the sentence for a piece that is not a number, and this fails.
     */
    @Test
    public void testAnAddressThatIsNotANumberIsRefused() throws Exception
    {
        TileKey station = aStationWithNoSignal();

        List<String> asked = pairBy(station, "north", 0, 2);

        assertEquals(asked.size(), 2, "the word was not refused with a message: " + asked);

        assertEquals(asked.get(1), I18n.f("autosetup.ui.errorSignalAddressNotANumber", "north"), "the word was refused"
            + " with another sentence");

        assertEquals(saveAndReadBack().guards().getProtectingSignals(station), new ArrayList<TileKey>(), "a signal was paired"
            + " from a word");
    }

    /**
     * An address in range that no square carries is taken with no question and kept, and the run commands it (FR-326): a
     * guard is kept by address, on the diagram or not.
     *
     * MUTATION: have By Address refuse an address no signal on the diagram carries, and this fails.
     */
    @Test
    public void testAnAddressOnNoPageIsTakenWithNoQuestion() throws Exception
    {
        TileKey station = aStationWithNoSignal();

        assertTrue(carrying(319, org.traincontrol.base.Accessory.accessoryDecoderType.MM2).isEmpty(),
            "precondition: a square carries address 319");

        assertEquals(pairBy(station, "319", 1, 1), java.util.Collections.singletonList(I18n.t("autosetup.ui.promptSignalAddress")),
            "an address on no page brought a question");
        assertEquals(saveAndReadBack().guards().protectingSignalNames().get(station), java.util.Collections.singletonList("Signal 319"),
            "the guard typed by an address on no page was not kept, or is not commanded");
    }

    /**
     * Addresses no decoder has (over 320 for MM2, which an address without DCC is, or over 2048 for DCC) are refused in
     * one sentence giving both ranges, and the ones typed beside them that a decoder can have are kept (OB-650).
     *
     * MUTATION: in `EditorSignals.pairSignalsByAddress`, leave out the `isValidLogicalAddress` check.
     */
    @Test
    public void testAnAddressNoDecoderHasIsRefusedWithTheRanges() throws Exception
    {
        TileKey station = aStationWithNoSignal();

        List<String> asked = pairBy(station, "500, 320, 321 MM2, 2049 DCC, 2048 DCC, 99999", 2, 2);

        assertEquals(saveAndReadBack().guards().protectingSignalNames().get(station),
            java.util.Arrays.asList("Signal 320", "Signal 2048 DCC"), "the guards kept");
        assertEquals(asked, java.util.Arrays.asList(I18n.t("autosetup.ui.promptSignalAddress"),
            I18n.f("autosetup.ui.errorSignalAddressOutOfRange", "500, 321, 2049 DCC, 99999", 320, 2048)), "what was said");
    }

    /**
     * A protocol typed after a refused number is that number's, not the address's before it (OB-650), and 0 or a number
     * too long to read is out of range, not no number (OB-653).
     *
     * MUTATION: in `EditorSignals.pairSignalsByAddress`, add nothing to `addresses` and `protocols` for a refused piece;
     * or put every refused piece in `notNumbers`.
     */
    @Test
    public void testAProtocolAfterARefusedNumberIsNotTheAddressBeforeIts() throws Exception
    {
        TileKey station = aStationWithNoSignal();

        List<String> asked = pairBy(station, "317, 0 DCC, 318, 99999999999 DCC", 2, 2);

        assertEquals(saveAndReadBack().guards().protectingSignalNames().get(station),
            java.util.Arrays.asList("Signal 317", "Signal 318"), "the guards kept");
        assertEquals(asked, java.util.Arrays.asList(I18n.t("autosetup.ui.promptSignalAddress"),
            I18n.f("autosetup.ui.errorSignalAddressOutOfRange", "0, 99999999999", 320, 2048)), "what was said");
    }

    /**
     * A bare address on the diagram as DCC only is that signal's, so one over 320 is taken (OB-650).
     *
     * MUTATION: in `EditorSignals.pairSignalsByAddress`, check the address without asking whether `signal.square` is set.
     */
    @Test
    public void testABareAddressOfADccSignalOnTheDiagramIsTaken() throws Exception
    {
        TileKey station = aStationWithNoSignal();
        TileKey signal = aSignalOnThePage();
        org.traincontrol.base.LayoutDiagramComponent square = session.getGraph().getTiles().get(signal);
        int address = square.getAddress();
        org.traincontrol.base.Accessory.accessoryDecoderType protocol = square.getProtocol();

        square.setLogicalAddress(500, org.traincontrol.base.Accessory.accessoryDecoderType.DCC, false);
        square.setProtocol(org.traincontrol.base.Accessory.accessoryDecoderType.DCC);

        try
        {
            assertEquals(pairBy(station, "500", 1, 1), java.util.Collections.singletonList(
                I18n.t("autosetup.ui.promptSignalAddress")), "the address of a DCC signal on the diagram was refused");
            assertEquals(Components.onTheEventThread(() -> session.guards().protectingSignalNames().get(station)),
                java.util.Collections.singletonList("Signal 500 DCC"), "the guard kept");
        }
        finally
        {
            square.setLogicalAddress(address, protocol, false);
            square.setProtocol(protocol);
        }
    }

    /**
     * An address no decoder has that a setup already holds is still listed and can be taken off (OB-650).
     *
     * MUTATION: in `SetupGuards.getGuards`, leave out a guard whose address is out of range.
     */
    @Test
    public void testAStoredAddressNoDecoderHasIsListedAndRemoved() throws Exception
    {
        TileKey station = aStationWithNoSignal();

        assertNull(Components.onTheEventThread(() -> session.guards().addGuard(station, false,
            session.guards().typedGuard(500, null))), "precondition: the setup holds no such guard");

        final List<String> rows = new java.util.concurrent.CopyOnWriteArrayList<>();
        final AbstractButton item = support.StationDoors.part(support.StationDoors.open(panel(), station),
            "station.exitGuardChange", AbstractButton.class);
        final String title = I18n.t("autosetup.ui.menuPairSignal");

        // The window is modal: opened from a posted task, driven from this thread
        javax.swing.SwingUtilities.invokeLater(item::doClick);

        assertTrue(Components.waitFor(() -> guardWindow(title) != null, 10000), "the guard window did not open");

        Components.onTheEventThread(() ->
        {
            javax.swing.JDialog window = guardWindow(title);
            JList<?> list = Components.find(window, JList.class, null);

            rows.add(String.valueOf(list.getModel().getElementAt(0)));
            list.setSelectedIndex(0);
            list.getActionMap().get("removeChosen").actionPerformed(new java.awt.event.ActionEvent(list,
                java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
            rows.add(String.valueOf(list.getModel().getElementAt(0)));
            Components.press(Components.withText(window, I18n.t("autosetup.ui.optionSignalsDone")));

            return null;
        });

        assertEquals(rows, java.util.Arrays.asList(I18n.f("autosetup.ui.signalListEntryOffDiagram", "500"),
            I18n.t("autosetup.ui.signalListEmpty")), "the guard list, before and after Remove");
    }

    /** The guard window up under this title, or null. */
    private static javax.swing.JDialog guardWindow(String title)
    {
        for (java.awt.Window w : java.awt.Window.getWindows())
        {
            if (w instanceof javax.swing.JDialog && w.isShowing() && title.equals(((javax.swing.JDialog) w).getTitle())
                && Components.find(w, JList.class, null) != null) return (javax.swing.JDialog) w;
        }

        return null;
    }

    /**
     * A switch's address typed in is taken as the guard, with a warning that the switch will be thrown when the station
     * fills and empties (FR-326).
     *
     * MUTATION: drop the `warnGuardIsASwitch` sentence from By Address, and this fails.
     */
    @Test
    public void testASwitchsAddressIsTakenWithAWarning() throws Exception
    {
        TileKey station = aStationWithNoSignal();
        int address = -1;

        for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> e : session.getGraph().getTiles().entrySet())
        {
            org.traincontrol.base.LayoutDiagramComponent one = e.getValue();

            // An MM2 switch whose address no signal carries, so "N" names it
            if (address < 0 && one != null && one.isSwitch() && one.getAddress() > 0
                && one.getProtocol() == org.traincontrol.base.Accessory.accessoryDecoderType.MM2
                && carrying(one.getAddress(), one.getProtocol()).stream().noneMatch(c -> c.isSignal())) address = one.getAddress();
        }

        assertTrue(address > 0, "precondition: no MM2 switch with an address of its own");

        List<String> asked = pairBy(station, String.valueOf(address), 1, 2);

        assertEquals(asked.size(), 2, "the switch's address brought no warning: " + asked);
        assertEquals(asked.get(1), I18n.f("autosetup.ui.warnGuardIsASwitch", String.valueOf(address)),
            "the switch's address was warned about in other words");
        assertEquals(saveAndReadBack().guards().protectingSignalNames().get(station), java.util.Collections.singletonList("Signal " + address),
            "the switch's address was not kept as the guard");
    }

    /** Every accessory on any page with this address and protocol. */
    private static List<org.traincontrol.base.LayoutDiagramComponent> carrying(int address,
        org.traincontrol.base.Accessory.accessoryDecoderType protocol)
    {
        List<org.traincontrol.base.LayoutDiagramComponent> out = new ArrayList<>();

        for (org.traincontrol.base.LayoutDiagram page : session.getPages())
        {
            for (org.traincontrol.base.LayoutDiagramComponent one : page.getAll())
            {
                if (one.isAccessory() && one.getAddress() == address && one.getProtocol() == protocol) out.add(one);
            }
        }

        return out;
    }

    /**
     * Opens the station's Exit Guard Signal window from Station Settings, presses By Address, types this, then presses
     * Done once every question has been answered and the window lists as many signals as expected (or three seconds
     * later).  The window is a dialog of the editor's own, so it is driven here.
     *
     * @param questions how many questions the address brings: its own, and a refusal if there is one
     */
    private List<String> pairBy(TileKey station, final String typed, final int expected, final int questions)
        throws Exception
    {
        final String title = I18n.t("autosetup.ui.menuPairSignal");

        final AbstractButton item = support.StationDoors.part(support.StationDoors.open(panel(), station),
            "station.exitGuardChange", AbstractButton.class);

        final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);
        final java.util.concurrent.atomic.AtomicBoolean byAddress = new java.util.concurrent.atomic.AtomicBoolean();
        final long[] answeredAt = {0};
        final CountDownLatch done = new CountDownLatch(1);

        try (final Answering answering = Answering.start(
            message -> message.equals(I18n.t("autosetup.ui.promptSignalAddress")) ? Answering.type(typed) : null))
        {
            Thread driving = new Thread(() ->
            {
                while (going.get())
                {
                    Components.onTheEventThread(() ->
                    {
                        javax.swing.JDialog window = null;
                        boolean questionUp = false;

                        for (java.awt.Window w : java.awt.Window.getWindows())
                        {
                            if (!(w instanceof javax.swing.JDialog) || !w.isShowing()) continue;

                            if (Components.find(w, JOptionPane.class, null) != null) questionUp = true;
                            else if (title.equals(((javax.swing.JDialog) w).getTitle())) window = (javax.swing.JDialog) w;
                        }

                        if (window == null || questionUp) return null;

                        if (byAddress.compareAndSet(false, true))
                        {
                            Components.press(Components.withText(window, I18n.t("autosetup.ui.optionSignalAddress")));
                        }
                        else if (answering.asked().size() >= questions)
                        {
                            JList<?> list = Components.find(window, JList.class, null);

                            // the empty list says so in a row of its own
                            int listed = list == null ? -1 : list.getModel().getSize() == 1
                                && I18n.t("autosetup.ui.signalListEmpty").equals(list.getModel().getElementAt(0))
                                ? 0 : list.getModel().getSize();

                            if (answeredAt[0] == 0) answeredAt[0] = System.currentTimeMillis();

                            // Done once the list shows the answer, or after three seconds: then the claim reads what
                            // was kept, rather than waiting for a list that is not coming
                            if (listed == expected || System.currentTimeMillis() - answeredAt[0] > 3000)
                            {
                                Components.press(Components.withText(window, I18n.t("autosetup.ui.optionSignalsDone")));
                            }
                        }

                        return null;
                    });

                    try
                    {
                        Thread.sleep(100);
                    }
                    catch (InterruptedException e)
                    {
                        return;
                    }
                }
            }, "pairing");

            driving.setDaemon(true);
            driving.start();

            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    item.doClick();
                }
                finally
                {
                    done.countDown();
                }
            });

            try
            {
                assertTrue(done.await(30, TimeUnit.SECONDS), "the Exit Guard Signal window did not close on Done; it"
                    + " asked: " + answering.asked());
            }
            finally
            {
                going.set(false);

                driving.join(2000);
            }

            Components.settle();

            return answering.asked();
        }
    }

    /** A station on the main page that no signal protects yet. */
    private static TileKey aStationWithNoSignal()
    {
        for (TileKey tile : session.trains().placementsAutonomyWillWrite().keySet())
        {
            if (PAGE.equals(tile.getPage()) && session.guards().getProtectingSignals(tile).isEmpty()
                && session.guards().getEntrySignals(tile).isEmpty()) return tile;
        }

        throw new AssertionError("precondition: every station with a train on " + PAGE + " has a signal");
    }

    /** A signal on the main page with an accessory and an address no other signal has, which pairing by address finds. */
    private static TileKey aSignalOnThePage()
    {
        Map<Integer, List<TileKey>> byAddress = new LinkedHashMap<>();

        for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> e : session.getGraph().getTiles().entrySet())
        {
            if (e.getValue() != null
                && e.getValue().getType() == org.traincontrol.base.LayoutDiagramComponent.componentType.SIGNAL
                && e.getValue().getAccessory() != null)
            {
                byAddress.computeIfAbsent(e.getValue().getAddress(), a -> new ArrayList<>()).add(e.getKey());
            }
        }

        // Its address its own, so the address names this signal and no other
        for (List<TileKey> carrying : byAddress.values())
        {
            if (carrying.size() == 1 && PAGE.equals(carrying.get(0).getPage())) return carrying.get(0);
        }

        throw new AssertionError("precondition: no signal on " + PAGE);
    }

    // ---------------------------------------------------------------- doors

    /** Station Settings' Exit Guard pencil, then Click It on the Diagram: the guard pick waits for a signal. */
    private void armTheGuardPick(TileKey station) throws Exception
    {
        pickTheGuardIn(support.StationDoors.open(panel(), station));
    }

    private static void pickTheGuardIn(org.traincontrol.gui.autonomyeditor.StationSettingsWindow settings) throws Exception
    {
        Components.press(support.StationDoors.part(settings, "station.exitGuardChange", AbstractButton.class));

        assertTrue(Components.waitFor(() -> support.StationDoors.guardWindow() != null, 6000),
            "precondition: no guard window");

        SwingUtilities.invokeAndWait(Components.withText(support.StationDoors.guardWindow(),
            I18n.t("autosetup.ui.optionClickSignal"))::doClick);

        Components.settle();
    }

    /** Calls the panel's package-private method on the event thread, with the square when it takes one. */
    private void invoke(String method, TileKey square) throws Exception
    {
        java.lang.reflect.Method door = square == null ? support.Reflect.method(AutonomyEditorPanel.class, method)
            : support.Reflect.method(AutonomyEditorPanel.class, method, TileKey.class);

        Components.onTheEventThread(() -> square == null ? door.invoke(panel()) : door.invoke(panel(), square));
        Components.settle();
    }

    /** Escape posted, as a modal window may open in its handler, then Done on the guard window it brings back. */
    private void escapeAndDone() throws Exception
    {
        SwingUtilities.invokeLater(() -> editor.dispatchEvent(escape()));

        doneWithTheGuardWindow();
    }

    private java.awt.event.KeyEvent escape()
    {
        return new java.awt.event.KeyEvent(editor, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
            java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.CHAR_UNDEFINED);
    }

    /** Done on the guard window once it is back, and Station Settings closed. */
    private static void doneWithTheGuardWindow() throws Exception
    {
        Components.waitFor(() -> support.StationDoors.guardWindow() != null, 6000);

        javax.swing.JDialog guard = support.StationDoors.guardWindow();

        if (guard != null) SwingUtilities.invokeAndWait(
            Components.withText(guard, I18n.t("autosetup.ui.optionSignalsDone"))::doClick);

        closeStationSettings();
    }

    private static void closeStationSettings() throws Exception
    {
        org.traincontrol.gui.autonomyeditor.StationSettingsWindow open =
            support.StationDoors.showing(org.traincontrol.gui.autonomyeditor.StationSettingsWindow.class);

        if (open != null) support.StationDoors.close(open);

        support.AskingWindows.closeEveryDialog();
    }

    private org.traincontrol.gui.layout.LayoutLabel labelAt(TileKey square) throws Exception
    {
        return ((org.traincontrol.gui.layout.LayoutGrid) support.Reflect.get(LayoutEditor.class, editor, "grid"))
            .getValueAt(square.getX(), square.getY());
    }

    /** An empty station drawn on the main page. */
    private TileKey anEmptyStation()
    {
        for (TileKey tile : session.getStore().getNamedTiles())
        {
            if (PAGE.equals(tile.getPage()) && session.getStore().isStation(tile) && panel().locomotiveAt(tile) == null
                && model.getLayout(PAGE).getComponent(tile.getX(), tile.getY()) != null) return tile;
        }

        throw new AssertionError("precondition: no empty station on " + PAGE);
    }

    /** A square on the main page with a train standing on it, the first in the setup's order. */
    private static TileKey aStationWithATrain()
    {
        for (TileKey tile : session.trains().placementsAutonomyWillWrite().keySet())
        {
            if (PAGE.equals(tile.getPage())) return tile;
        }

        throw new AssertionError("precondition: no train stands on " + PAGE);
    }

    /**
     * A station on the main page and a standing train homed on another square, whose name no other standing train's
     * contains (the picker's filter is typed into).
     */
    private static Object[] aSquareAndATrainHomedElsewhere()
    {
        Set<String> standing = new LinkedHashSet<>(session.trains().placementsAutonomyWillWrite().values());

        for (Map.Entry<TileKey, String> home : session.trains().homesToPlace().entrySet())
        {
            String train = home.getValue();

            if (!standing.contains(train)) continue;

            boolean unique = true;

            for (String other : standing) unique &= other.equals(train) || !other.contains(train);

            if (!unique) continue;

            for (TileKey square : session.trains().placementsAutonomyWillWrite().keySet())
            {
                if (PAGE.equals(square.getPage()) && !square.equals(home.getKey())
                    && session.getStore().isStation(square))
                {
                    return new Object[] {square, train, home.getKey()};
                }
            }
        }

        throw new AssertionError("precondition: no standing train is homed away from a station on " + PAGE);
    }

    private AutonomyEditorPanel panel()
    {
        return AutonomyEditorPanel.of(editor);
    }

    /** An item of Bulk Tools as the editor builds it. */
    private AbstractButton bulkItem(String text)
    {
        javax.swing.JMenu bulk = Components.onTheEventThread(() -> panel().buildBulkMenuForTest());

        AbstractButton item = Components.withText(bulk, text);

        assertNotNull(item, "precondition: Bulk Tools has no \"" + text + "\"");

        assertTrue(item.isEnabled(), "precondition: \"" + text + "\" is greyed: " + item.getToolTipText());

        return item;
    }

    /** An item of a square's right-click menu as the editor builds it. */
    private AbstractButton tileItem(final TileKey square, String text)
    {
        javax.swing.JPopupMenu menu = Components.onTheEventThread(() -> panel().buildTileMenu(square, null));

        assertNotNull(menu, "precondition: " + square + " has no menu");

        AbstractButton item = Components.withText(menu, text);

        assertNotNull(item, "precondition: the menu of " + square + " has no \"" + text + "\"");

        return item;
    }

    private static List<String> pressAndAnswer(final AbstractButton item, Function<String, Answering.Answer> rule)
        throws Exception
    {
        return support.StationDoors.pressAndAnswer(item, rule);
    }

    private AutonomySession saveAndReadBack() throws Exception
    {
        return frozen.saveAndReadBack(editor);
    }

    private static Function<String, Answering.Answer> yesTo(final String question)
    {
        return message -> message.equals(question) ? yes() : null;
    }

    private static Answering.Answer yes()
    {
        return Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]));
    }

    private static Function<String, Answering.Answer> no()
    {
        return message -> noAnswer();
    }

    private static Answering.Answer noAnswer()
    {
        return Answering.press(String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]));
    }

    private static Function<String, Answering.Answer> choosing(final String name)
    {
        return message -> support.StationDoors.choosing(name);
    }

    /** Every home in a setup, square to train. */
    private static Map<TileKey, String> homesIn(AutonomySession setup)
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        for (TileKey tile : setup.trains().tilesWithAHome()) out.put(tile, String.valueOf(setup.stations().getPointProperty(tile, "home")));

        return out;
    }

    /** The homes the standing trains would have if each were homed where it stands, merged over the homes now. */
    private static Map<TileKey, String> standingAsHomes(Map<TileKey, String> standing)
    {
        Map<TileKey, String> out = homesIn(session);

        out.values().removeAll(standing.values());

        out.putAll(standing);

        return out;
    }

    /** How many homed trains do not stand on their home in this setup. */
    private static int awayFromHome(Map<TileKey, String> homes, AutonomySession setup)
    {
        int away = 0;

        for (Map.Entry<TileKey, String> e : homes.entrySet())
        {
            if (!e.getValue().equals(setup.trains().getLocomotiveNameAt(e.getKey()))) away++;
        }

        return away;
    }

    /** The standing trains with no home, which Place All takes off. */
    private static int homeless(Map<TileKey, String> homes)
    {
        int count = 0;

        for (String standing : new LinkedHashSet<>(session.lengths().trainsWhereTheyStand().values()))
        {
            if (standing != null && !homes.containsValue(standing)) count++;
        }

        return count;
    }

    private static double numberOf(Object stored)
    {
        assertTrue(stored instanceof Number, "the stored value is not a number: " + stored);

        return ((Number) stored).doubleValue();
    }
}
