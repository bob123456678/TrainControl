package regression;

import java.awt.Color;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.Point;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.function.Predicate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.LineBorder;
import javax.swing.ImageIcon;
import javax.swing.JCheckBox;
import javax.swing.JPopupMenu;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Keys;
import support.LayoutSandbox;
import support.MainWindow;
import support.Mouse;
import support.Reflect;
import support.StandingTrain;
import support.StationDoors;

/**
 * FR-160: a train drawn on a station in the autonomy editor can be dragged to another station.  It lands through the
 * window's paste of a train, so the setup it leaves is a paste's.
 * Every claim drives real mouse events at the editor's squares on the frozen railway and puts the setup back.
 *
 * @author Adam
 */
public class testATrainDragsFromStationToStation extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    /** The setup as the claim found it. */
    private static JSONObject asFound;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration to drag in");
        // The locomotive list arrives with the first tiles; a configuration loaded before it forgets its trains
        settleTheTiles();
        loadTheConfiguration();
        editor = openEditor();
    }

    @BeforeMethod
    public void takeTheSetup()
    {
        asFound = session.edits().snapshotSetup();
    }

    /** Whatever the claim left open, armed or carried is let go of, and the setup and the railway are as it found them. */
    @AfterMethod(alwaysRun = true)
    public void putThingsBack() throws Exception
    {
        if (session == null) return;

        TailCrossedPrompt.answerForTests(null);
        Mouse.closeMenus();
        closeStationSettings();

        if (editor.isDisplayable()) AutonomyPanel.letGo(panel());

        putBack();
    }

    /**
     * An autonomy editor on the page, shown: the registry hands trains only to squares in a visible window.  The
     * running layout is rebuilt so the squares are given what it holds.
     */
    private static LayoutEditor openEditor() throws Exception
    {
        LayoutEditor made = Components.onTheEventThread(() -> shown(new LayoutEditor(model.getLayout(PAGE), 30, ui, 0)));

        Components.drain(8);
        rebuildTheRailway();

        return made;
    }

    private static void rebuildTheRailway() throws Exception
    {
        Components.run(() -> ui.rebuildRunningLayoutFromSetup());
        Components.drain(8);
    }

    private static void closeTheEditor()
    {
        Components.run(() -> editor.dispose());
    }

    private static AutonomyEditorPanel panel()
    {
        return AutonomyEditorPanel.of(editor);
    }

    private static String trainOn(TileKey square)
    {
        return session.trains().getLocomotiveNameAt(square);
    }

    private static LayoutEditor shown(LayoutEditor window)
    {
        window.render();
        window.setAutonomyMode(session);
        window.setVisible(true);

        return window;
    }

    /**
     * A train pressed, carried across and let go on another station lands there and leaves its old square; the square
     * it left and the one it reached say so in the setup.
     *
     * MUTATION: dropping the `dropTrain` call from `LayoutEditorTrainDrag.release` leaves the train where it was.
     */
    @Test(timeOut = 120000)
    public void testADraggedTrainLandsOnTheStation() throws Exception
    {
        Fixture f = fixture(false);

        String train = trainOn(f.from);

        Map<String, String> expected = placements();

        drag(f.fromLabel, f.toLabel);

        assertEquals(trainOn(f.to), train,
            "the train dragged from " + f.from + " is not on the station it was let go on, " + f.to);

        assertNull(trainOn(f.from), "the train is on its old square as well as the new one");

        expected.remove(f.from.toString());
        expected.put(f.to.toString(), train);

        assertEquals(placements(), expected, "another train moved with it");
    }

    /**
     * A dragged train ends as a real Control+X, Control+V of it ends (FR-160): the facing, the tail's side and road,
     * the copy it stands on and every other train, on several trains and squares, onto squares a paste asks nothing at.
     *
     * MUTATION: having `AutonomyEditorPanel.dropTrain` place through `placeLocomotive` (the picker's door) leaves the
     * facing and the tail unrecorded where the paste records them.
     */
    @Test(timeOut = 600000)
    public void testADragLeavesWhatAPasteLeaves() throws Exception
    {
        fixture(false);

        List<TileKey[]> cases = casesToCompare();

        closeTheEditor();

        Map<String, String> pasted = new TreeMap<>();
        Set<String> asked = new HashSet<>();
        List<String> left = new ArrayList<>();
        List<String> unstable = new ArrayList<>();

        TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

        try (Answering answering = Answering.start(message -> null))
        {
            for (TileKey[] each : cases)
            {
                putBack();

                int before = answering.asked().size();

                String standing = trainOn(each[0]);

                realPaste(each[0], each[1]);

                String first = outcome(each[1]);

                // Twice: a case the paste itself does not repeat is no reference to hold the drag to
                putBack();

                realPaste(each[0], each[1]);

                pasted.put(key(each), outcome(each[1]));

                if (!first.equals(pasted.get(key(each)))) unstable.add(key(each) + " " + first + " / " + pasted.get(key(each)));

                // A paste that asked, or whose cut found no train to take (it then puts down the selected one), is
                // not a move to compare
                boolean wasAsked = answering.asked().size() > before;

                if (wasAsked || !standing.equals(trainOn(each[1])))
                {
                    asked.add(key(each));

                    left.add(key(each) + (wasAsked ? " asked " + answering.asked().subList(before, answering.asked().size())
                        : " put down " + trainOn(each[1]) + " not " + standing));
                }
            }
        }

        TailCrossedPrompt.answerForTests(null);
        putBack();

        editor = openEditor();

        // A new editor reads the remembered Show Trains, and a train not drawn cannot be pressed to drag
        showTheTrains();

        int compared = 0;
        int tailed = 0;

        for (TileKey[] each : cases)
        {
            if (asked.contains(key(each)) || unstable.toString().contains(key(each))) continue;

            putBack();

            dragTrain(each[0], each[1]);

            assertEquals(outcome(each[1]), pasted.get(key(each)),
                "dragging " + key(each) + " leaves what a real paste does not");

            compared++;

            if (session.getArrivedFrom(each[1]) != null) tailed++;
        }

        assertTrue(compared >= 5, "precondition: only " + compared + " of " + cases.size()
            + " moves are ones a paste asks nothing at and repeats, so too few were compared: " + left + unstable);

        assertTrue(tailed > 0, "precondition: no paste recorded the side the tail came in by, so the tail is not compared");
    }

    /**
     * The train a drag displaces takes its own settings with it, and the dragged one keeps its own (FR-160): the
     * placement door starts a different train from nothing, and the same train from what it had.
     *
     * MUTATION: dropping the `name.equals(AutonomySession.nameOfPlacedLocomotive(existing))` test in `SetupTrains.placeLocomotive`
     * gives the dragged train the displaced one's length, reversibility and speed.
     */
    @Test(timeOut = 180000)
    public void testADisplacedTrainsSettingsDoNotPassOn() throws Exception
    {
        Fixture f = fixture(true);

        String dragged = trainOn(f.from);
        String displaced = trainOn(f.to);

        session.stations().setPointProperty(f.from, "loc", settings(dragged, 7, true, 61));
        session.stations().setPointProperty(f.to, "loc", settings(displaced, 3, false, 33));

        rebuildTheRailway();

        drag(f.fromLabel, f.toLabel);

        JSONObject now = (JSONObject) session.stations().getPointProperty(f.to, "loc");

        assertEquals(now.optString("name"), dragged, "precondition: the train did not land");
        assertEquals(now.optInt("trainLength", -1), 7, "the dragged train took the displaced train's length");
        assertTrue(now.optBoolean("reversible"), "the dragged train took the displaced train's reversibility");
        assertEquals(now.optInt("speed", -1), 61, "the dragged train took the displaced train's speed");

        // The same train put down again keeps what it had
        session.stations().setPointProperty(f.to, "loc", settings(dragged, 9, true, 70).put("odd", 1));
        session.trains().placeLocomotive(f.to, dragged);

        JSONObject kept = (JSONObject) session.stations().getPointProperty(f.to, "loc");

        assertEquals(kept.optInt("trainLength", -1), 9, "placing the same train again dropped its settings");
        assertEquals(kept.optInt("odd", -1), 1, "placing the same train again dropped a setting it had");
    }

    private static JSONObject settings(String name, int length, boolean reversible, int speed)
    {
        return new JSONObject().put("name", name).put("trainLength", length).put("reversible", reversible)
            .put("speed", speed);
    }

    /**
     * A train pressed while the picture is between a wipe and the next one is still the train: the press does not fall
     * to a station caption (the intermittent red of `testARefusedReleaseChangesAndSaysNothing`).
     *
     * MUTATION: having `LayoutEditorTrainDrag.press` ask `trainDrawnUnder` instead of `trainStandingUnder` lets the
     * press go to the caption drag, so the train stays and a caption may move.
     */
    @Test(timeOut = 120000)
    public void testAPressOnATrainWhoseOverlayIsWipedStillDragsIt() throws Exception
    {
        Fixture f = fixture(false);

        String train = trainOn(f.from);

        try
        {
            Components.run(() -> f.fromLabel.setAutonomyOverlay(null));

            assertTrue(Components.onTheEventThread(f.fromLabel::trainPictureIsMissing), "precondition: the picture is not missing");

            drag(f.fromLabel, f.toLabel);

            assertEquals(trainOn(f.to), train, "a press on a train between pictures did not drag it");

            assertEquals(asFound.getJSONObject("shared").optJSONObject("captions").toString(),
                session.edits().snapshotSetup().getJSONObject("shared").optJSONObject("captions").toString(),
                "the press fell to the station caption and moved it");
        }
        finally
        {
            // The square's picture was taken away by hand and the monitor does not repaint an unchanged one: a fresh
            // editor takes the published pictures
            closeTheEditor();
        }
    }

    /**
     * With a tool armed, or a tail pick waiting for its click, a press on a train starts no drag and the pending pick
     * still points at its square; so too a drag queued behind the right-click that ends a guard pick.
     *
     * MUTATION: dropping `panel.isAToolArmed()` from `LayoutEditorTrainDrag.press` lets the train be lifted; dropping
     * `|| pickReturning` from `AutonomyEditorPanel.isAToolArmed` lets the queued drag move it.
     */
    @Test(timeOut = 120000)
    public void testAnArmedToolOwnsThePressOnATrain() throws Exception
    {
        Fixture f = fixture(false);

        final AutonomyEditorPanel panel = panel();

        Components.press(AutonomyPanel.toolButton(panel, AutonomyEditorPanel.Tool.TEST));

        drag(f.fromLabel, f.toLabel);

        assertUnchanged("a train was dragged with a tool armed");

        AutonomyPanel.letGo(panel);
        AutonomyPanel.pickATailFor(panel, f.from);

        drag(f.fromLabel, f.toLabel);

        assertUnchanged("a train was dragged with a tail pick waiting");

        assertEquals(panel().tailPickFor(), f.from, "the pending tail pick no longer points at its square");

        // A right-click that ends a guard pick, and a drag queued in the same turn: its window is still on its way back
        Point there = pointOn(f.toLabel, f.fromLabel), middle = center(f.trackLabel);

        AutonomyPanel.pickATailFor(panel, null);
        AutonomyPanel.pickAGuardFor(panel, f.to);
        Components.run(() ->
        {
            for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED})
            {
                dispatch(f.trackLabel, id, middle, id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON3_DOWN_MASK : 0, 1,
                    MouseEvent.BUTTON3);
            }

            for (int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED})
            {
                dispatch(f.fromLabel, id, id == MouseEvent.MOUSE_PRESSED ? center(f.fromLabel) : there,
                    id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK, 1,
                    id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1);
            }
        });
        Components.drain(8);

        assertNull(AutonomyPanel.part(panel, "signalFor"), "the right-click did not end the guard pick");

        assertUnchanged("a train was dragged with a guard pick's window on its way back");
    }

    /**
     * The left click that closes a square's right-click menu only closes it (OB-568): the setup is unchanged and
     * nothing is left to save; the next click turns the square's arrow as before.  A right-click on another square with
     * the menu open opens that square's menu, and the shared `PopupMenu.consumeEventOnClose` is left as it was.
     *
     * MUTATION: drop the `MenuClosingClick.drops` line from `LayoutLabel`'s mouseClicked and the closing click turns
     * the arrow.
     */
    @Test(timeOut = 120000)
    public void testTheClickThatClosesAMenuOnlyClosesIt() throws Exception
    {
        Fixture f = fixture(false);

        boolean dirty = panel().isDirty();
        Object consume = UIManager.get("PopupMenu.consumeEventOnClose");

        aClosingClickChangesNothing(f, "with no tool");

        assertEquals(panel().isDirty(), dirty, "the click that closed the menu left a change to save");

        Mouse.click(arrowSquare());
        Components.drain(8);

        assertFalse(asFound.similar(session.edits().snapshotSetup()), "the click after it did not turn the arrow");

        assertNotNull(Mouse.rightClick(f.toLabel, 10000), "a right-click on a station opened no menu");

        JPopupMenu next = Mouse.rightClick(f.trackLabel, 10000);

        assertNotNull(next, "a right-click on another square with the menu open opened no menu");
        assertSame(next.getInvoker(), f.trackLabel, "the menu open is not the square right-clicked last");
        assertEquals(UIManager.get("PopupMenu.consumeEventOnClose"), consume,
            "the editor's menus changed PopupMenu.consumeEventOnClose");
    }

    /**
     * The same with Test a Path armed, then with a tail pick waiting: the right-click ends either as before, and the
     * click that closes the menu changes nothing (OB-568).
     *
     * MUTATION: drop the `MenuClosingClick.drops` line from `LayoutLabel`'s mouseClicked and the closing click turns
     * the arrow.
     */
    @Test(timeOut = 120000)
    public void testTheClickThatClosesAMenuOnlyClosesItAfterATool() throws Exception
    {
        Fixture f = fixture(false);

        final AutonomyEditorPanel panel = panel();

        Components.press(AutonomyPanel.toolButton(panel, AutonomyEditorPanel.Tool.TEST));

        aClosingClickChangesNothing(f, "after Test a Path");

        assertEquals(AutonomyPanel.<AutonomyEditorPanel.Tool>part(panel, "tool"), AutonomyEditorPanel.Tool.NONE,
            "the right-click did not end Test a Path");

        AutonomyPanel.pickATailFor(panel, f.from);

        aClosingClickChangesNothing(f, "after a tail pick");

        assertNull(panel().tailPickFor(), "the right-click did not end the tail pick");
    }

    /**
     * A press on a train that closes a menu drags nothing: carried to a free station and let go, the train stays put
     * (OB-568).
     *
     * MUTATION: drop the `MenuClosingClick.drops` test from `LayoutLabel`'s mousePressed and the train is carried.
     */
    @Test(timeOut = 120000)
    public void testAPressThatClosesAMenuDragsNoTrain() throws Exception
    {
        Fixture f = fixture(false);

        assertNotNull(Mouse.rightClick(f.trackLabel, 10000), "a right-click on plain track opened no menu");

        drag(f.fromLabel, f.toLabel);

        assertUnchanged("the press that closed the menu dragged a train");
    }

    /**
     * Only the editor's menus (OB-568): with a menu of the main window's diagram open, a click on its turnout still
     * switches it.
     *
     * MUTATION: have the main window turnout's mouseClicked in `LayoutLabel` return on `MenuClosingClick.drops` and
     * the turnout keeps its state.
     */
    @Test(timeOut = 120000)
    public void testTheMainWindowsClickThatClosesAMenuStillActs() throws Exception
    {
        final boolean shown = ui.isShowing();

        final LayoutLabel turnout = Components.onTheEventThread(() -> Components.find(ui, LayoutLabel.class,
            each -> each.getComponent() != null && !each.getComponent().isThreeWay()
            && each.getComponent().getAccessory() != null && each.getComponent().isSwitch()));

        assertNotNull(turnout, "precondition: the main window shows no turnout");

        final Accessory device = turnout.getComponent().getAccessory();
        final boolean was = device.isSwitched();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.optionProceed"))))
        {
            if (!shown) Components.run(() -> ui.setVisible(true));

            assertNotNull(Mouse.rightClick(turnout, 10000), "a right-click on the main window's turnout opened no menu");

            Mouse.click(turnout);

            assertTrue(Components.waitFor(() -> device.isSwitched() != was, 10000),
                "the click that closed the main window's menu did not switch the turnout");

            // Switched back the same way
            Mouse.click(turnout);
            Components.waitFor(() -> device.isSwitched() == was, 10000);
        }
        finally
        {
            Mouse.closeMenus();

            if (!shown) Components.run(() -> ui.setVisible(false));
        }
    }

    /** The squares of the page with a station's name on them and no train. */
    private static List<TileKey> captionsAwayFromATrain()
    {
        return pointsWhere(tile -> session.captions().getCaptionTarget(tile) != null && trainOn(tile) == null
            && labelOf(tile) != null);
    }

    /** A square whose plain click turns an arrow, not a station or a train's square (OB-568). */
    private static LayoutLabel arrowSquare() throws Exception
    {
        return Components.onTheEventThread(() -> labelOf(squareWhere(tile -> !isStation(tile) && trainOn(tile) == null
            && panel().clickChangesDirections(tile))));
    }

    /** Opens a station's menu, then left-clicks a square that turns an arrow, which closes it and must change nothing (OB-568). */
    private static void aClosingClickChangesNothing(Fixture f, String when)
        throws Exception
    {
        assertNotNull(Mouse.rightClick(f.toLabel, 10000), "a right-click on a station opened no menu");

        Mouse.click(arrowSquare());
        Components.drain(8);

        assertNull(Components.popupShowing(), "the click did not close the menu");
        assertUnchanged("the click that closed the menu " + when + " changed the setup");
    }

    /**
     * While a guard pick or a tail pick waits for its click, a station's name carried to a square that takes it stays
     * where it was.
     *
     * MUTATION: drop `panel.pickOrReturnInProgress()`, or `panel.tailPickFor() != null`, from the press branch of
     * `LayoutGrid.dragCaption`, and the name moves during that pick.
     */
    @Test(timeOut = 120000)
    public void testNoNameIsCarriedWhileAPickWaits() throws Exception
    {
        Fixture f = fixture(false);

        final AutonomyEditorPanel panel = panel();
        // A captioned square away from a train, and a square its name may be dropped on
        TileKey[] found = Components.onTheEventThread(() ->
        {
            for (TileKey from : captionsAwayFromATrain())
            {
                for (TileKey to : session.getGraph().getTiles().keySet())
                {
                    LayoutLabel over = PAGE.equals(to.getPage()) ? labelOf(to) : null;

                    if (over != null && panel.canDropCaption(from, to, over.getComponent())) return new TileKey[] {from, to};
                }
            }

            return null;
        });

        assertNotNull(found, "precondition: no station caption on " + PAGE + " with a square that takes it");

        LayoutLabel captioned = labelOf(found[0]), free = labelOf(found[1]);

        for (String pick : new String[] {"signalFor", "tailFor"})
        {
            if (pick.equals("tailFor")) AutonomyPanel.pickATailFor(panel, f.to);
            else AutonomyPanel.pickAGuardFor(panel, f.to);

            Mouse.press(captioned, MouseEvent.BUTTON1);
            carryTo(captioned, free);
            letGoOver(captioned, free);
            Components.drain(8);

            AutonomyPanel.letGo(panel);

            assertUnchanged("a station's name moved while the " + pick + " pick waited");
        }
    }

    /**
     * A right press while a caption is being dragged puts the carried name down at once (FR-035).
     *
     * MUTATION: removing the two `hideCaptionGhost`/`clearCaptionDropTarget` lines from the press branch of
     * `LayoutGrid.dragCaption` leaves the carried name on screen.
     */
    @Test(timeOut = 120000)
    public void testARightPressMidCaptionDragPutsTheNameDown() throws Exception
    {
        Fixture f = fixture(false);

        TileKey named = first(captionsAwayFromATrain());
        assertNotNull(named, "precondition: no station caption on " + PAGE + " away from a train");

        LayoutLabel captioned = labelOf(named);

        Mouse.press(captioned, MouseEvent.BUTTON1);

        // A name carried, as the first drag event lifts it
        Components.run(() -> editor.showCaptionGhost(
            new ImageIcon(new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB)),
            0, 0));

        assertNotNull(EditorWindow.heldText(editor), "precondition: no name is being carried");

        post(captioned, MouseEvent.MOUSE_PRESSED, center(captioned), InputEvent.BUTTON3_DOWN_MASK, 1, MouseEvent.BUTTON3);

        assertNull(EditorWindow.heldText(editor), "a right press mid-drag left the carried caption on screen");

        post(captioned, MouseEvent.MOUSE_RELEASED, center(captioned), 0, 1, MouseEvent.BUTTON3);
        post(captioned, MouseEvent.MOUSE_RELEASED, center(captioned), 0, 1, MouseEvent.BUTTON1);
        Components.drain(8);
    }

    /**
     * What the train brings stays with it (FR-160): a timetable entry of the train is not lost and a paused train stays
     * paused.  Losing a timetable is grade B.
     *
     * MUTATION: clear the timetable in `AutonomyEditorPanel.dropTrain` once the train has landed, and this fails.
     */
    @Test(timeOut = 240000)
    public void testATrainKeepsItsTimetableAndItsPause() throws Exception
    {
        Fixture f = fixture(false);

        String train = trainOn(f.from);

        try
        {
            session.fold().setLocomotivePaused(train, true);

            // The snapshot's one entry is another train's: the dragged train is given a copy of it
            JSONArray all = new JSONArray(String.valueOf(session.fold().getGlobal("timetable")));

            assertTrue(all.length() > 0, "precondition: the snapshot has no timetable entry to copy");

            all.put(new JSONObject(all.getJSONObject(0).toString()).put("loc", train));
            session.fold().setGlobal("timetable", all);

            JSONArray timetable = timetableOf(train);

            assertTrue(timetable.length() > 0, "precondition: the train has no timetable entry");

            drag(f.fromLabel, f.toLabel);

            assertEquals(trainOn(f.to), train, "precondition: the train did not land");
            assertTrue(session.fold().getPausedLocomotives().contains(train), "the drag un-paused the train");
            assertEquals(timetableOf(train).toString(), timetable.toString(), "the drag changed the train's timetable");
        }
        finally
        {
            session.fold().setLocomotivePaused(train, false);
        }
    }

    /**
     * A train that heads a multi-unit goes where a paste would put it, and what a paste does to the member standing
     * elsewhere is what the drag does.
     *
     * MUTATION: as `testADragLeavesWhatAPasteLeaves`.
     */
    @Test(timeOut = 300000)
    public void testAMultiUnitIsTreatedAsAPasteTreatsIt() throws Exception
    {
        Fixture f = fixture(false);

        String head = trainOn(f.from);
        String member = null;

        for (String each : session.trains().placementsAutonomyWillWrite().values())
        {
            if (!each.equals(head)) member = each;
        }

        assertNotNull(member, "precondition: no second train stands on the railway");

        Locomotive lead = model.getLocByName(head);

        lead.setModelMultiUnitLocomotives(new HashMap<>(Collections.singletonMap(member, 1.0)));

        try
        {
            closeTheEditor();

            pasteAnsweringNothing(f.from, f.to);

            String pasted = outcome(f.to);

            putBack();

            editor = openEditor();

            fixture(false);

            dragTrain(f.from, f.to);

            assertEquals(outcome(f.to), pasted, "a multi-unit head dragged is not left as a paste leaves it");
        }
        finally
        {
            lead.setModelMultiUnitLocomotives(new HashMap<String, Double>());
        }
    }

    /**
     * Closing the editor with a train carried puts it down where it stood: the release that follows moves nothing.
     *
     * MUTATION: removing `trainDrag.abandon()` from `LayoutEditor.dispose` lets the release land.
     */
    @Test(timeOut = 120000)
    public void testClosingTheEditorMidDragLeavesTheTrain() throws Exception
    {
        Fixture f = fixture(false);

        liftAndCarry(f);

        assertNotNull(EditorWindow.heldText(editor), "precondition: the train was not being carried");

        final LayoutEditor closing = editor;

        Components.run(closing::dispose);

        letGoOver(f.fromLabel, f.toLabel);
        Components.drain(8);

        assertUnchanged("a train carried when the editor closed landed");
    }

    /**
     * While carrying, the square under the pointer wears green where the drop would take and red where it would
     * refuse, asked of the rule the drop uses.
     *
     * MUTATION: marking every square allowed (`allowed = true` in `LayoutEditorTrainDrag.move`) turns the plain track
     * square green.
     */
    @Test(timeOut = 120000)
    public void testTheTargetSquareReadsBeforeRelease() throws Exception
    {
        Fixture f = fixture(false);

        liftAndCarry(f);

        assertEquals(markOf(f.toLabel), new Color(0, 150, 0), "a station that takes the train is not marked green (canDropTrain "
            + panel().canDropTrain(f.from, f.to) + ", run holds the setup "
            + panel().setupIsHeldByARun() + ")");

        assertNotNull(EditorWindow.heldText(editor), "nothing follows the pointer while the train is carried");

        carryTo(f.fromLabel, f.trackLabel);

        assertEquals(markOf(f.trackLabel), Color.RED, "a square that is no station is not marked as refusing");

        carryTo(f.fromLabel, f.toLabel);

        Mouse.release(f.fromLabel, MouseEvent.BUTTON1);
        Components.drain(8);

        assertNull(EditorWindow.heldText(editor), "the carried name stayed on screen after the release");
    }

    /**
     * Let go on plain track, back on the square it came from, or outside the diagram: nothing changes and no dialog
     * says anything.
     *
     * MUTATION: in `AutonomyEditorPanel.dropTrain`, place the train where `canDropTrain` says no.
     */
    @Test(timeOut = 120000)
    public void testARefusedReleaseChangesAndSaysNothing() throws Exception
    {
        Fixture f = fixture(false);

        try (Answering answering = Answering.start(message -> null))
        {
            drag(f.fromLabel, f.trackLabel);

            assertUnchanged("a release on plain track moved the train");

            drag(f.fromLabel, f.fromLabel);

            assertUnchanged("a release on its own square changed the setup");

            Mouse.press(f.fromLabel, MouseEvent.BUTTON1);

            Point outside = new Point(-50, -50);

            post(f.fromLabel, MouseEvent.MOUSE_DRAGGED, outside, InputEvent.BUTTON1_DOWN_MASK, 0, MouseEvent.NOBUTTON);
            post(f.fromLabel, MouseEvent.MOUSE_RELEASED, outside, 0, 1, MouseEvent.BUTTON1);
            Components.drain(8);

            assertUnchanged("a release outside the diagram changed the setup");

            assertEquals(answering.asked().size(), 0, "a refused release said something: " + answering.asked());

            assertNull(EditorWindow.heldText(editor), "the carried name stayed on screen");
        }
    }

    /**
     * After a refused drag, the next click on the train that reaches it through its station's caption (a press there
     * passes no `beginDrag`) is taken: it opens the station's Station Settings, as any click on a station running both
     * ways does (OB-472).
     *
     * MUTATION: drop the `ignoreTheClickOf(null)` from `LayoutEditorTrainDrag.press`, and the click is swallowed.
     */
    @Test(timeOut = 120000)
    public void testAClickAfterARefusedDragIsTakenThroughTheCaption() throws Exception
    {
        Fixture f = fixture(false);

        // Plain track takes no train
        drag(f.fromLabel, f.trackLabel);

        clickThroughTheCaption(f.fromLabel);

        assertNotNull(StationDoors.showing(StationSettingsWindow.class),
            "the first click on " + f.from + "'s train after a refused drag, through its caption, was swallowed:"
            + " Station Settings did not open");
    }

    /** A press, a release and a click on the train over a square, as its station's caption hands them on. */
    private static void clickThroughTheCaption(LayoutLabel square) throws Exception
    {
        final Point at = center(square);

        Components.run(() ->
        {
            editor.pressTrain(event(square, MouseEvent.MOUSE_PRESSED, at, InputEvent.BUTTON1_DOWN_MASK, 1, MouseEvent.BUTTON1));
            editor.releaseTrain(event(square, MouseEvent.MOUSE_RELEASED, at, 0, 1, MouseEvent.BUTTON1));
            editor.receiveClickEvent(event(square, MouseEvent.MOUSE_CLICKED, at, 0, 1, MouseEvent.BUTTON1), square);
        });
    }

    /**
     * Escape while carrying puts the train back: the release that follows moves nothing, and the editor stays open.
     *
     * MUTATION: having `LayoutEditorTrainDrag.cancel` answer false leaves the drag standing, so the release lands.
     */
    @Test(timeOut = 120000)
    public void testEscapeDropsTheTrain() throws Exception
    {
        Fixture f = fixture(false);

        liftAndCarry(f);

        Keys.press(editor, KeyEvent.VK_ESCAPE);
        Components.drain(8);

        assertNull(EditorWindow.heldText(editor), "Escape left the carried name on screen");

        letGoOver(f.fromLabel, f.toLabel);
        Components.drain(8);

        assertUnchanged("the train moved after Escape");

        assertTrue(editor.isDisplayable(), "Escape while carrying closed the editor");
    }

    /**
     * Escape while carrying, the release already queued behind the key: the train stays, and Escape asks nothing.
     *
     * MUTATION: move the Escape line of `LayoutEditor.formKeyPressed` back into its `invokeLater`, and the release
     * lands the train, then Escape asks to close the editor.
     */
    @Test(timeOut = 120000)
    public void testEscapeBeatsAReleaseQueuedBehindIt() throws Exception
    {
        Fixture f = fixture(false);

        liftAndCarry(f);

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            Point there = pointOn(f.toLabel, f.fromLabel);

            // Only Escape lets go at once
            Components.run(() -> dispatchKey(KeyEvent.VK_SHIFT));
            Components.drain(8);

            assertNotNull(EditorWindow.heldText(editor), "Shift let go of the carried train");

            // Both in one task, so the release is handled before anything the key posts
            Components.run(() ->
            {
                dispatchKey(KeyEvent.VK_ESCAPE);
                dispatch(f.fromLabel, MouseEvent.MOUSE_RELEASED, there, 0, 1, MouseEvent.BUTTON1);
            });
            Components.drain(8);

            assertUnchanged("the release queued behind Escape moved the train");

            assertEquals(answering.asked(), new ArrayList<String>(), "Escape while carrying asked something");

            assertTrue(editor.isDisplayable(), "Escape while carrying closed the editor");
        }
    }

    /**
     * A plain click on the train, and a press that only jitters, are not drags: no name is lifted and nothing moves,
     * and a drag still works afterwards.
     *
     * MUTATION: letting a drag begin at once (`pressedAt.distance(at) < 0`) lifts the name on a two-pixel jitter.
     */
    @Test(timeOut = 120000)
    public void testAClickOrAJitterIsNotADrag() throws Exception
    {
        Fixture f = fixture(false);

        Map<String, String> expectedPlacements = placements();

        Mouse.click(f.fromLabel);
        Components.drain(8);

        // A click on a station does what it does to the square (OB-472: opens Station Settings, or clears its
        // arrows); only the train must stay.
        JSONObject clicked = session.edits().snapshotSetup();

        closeStationSettings();

        assertEquals(placements(), expectedPlacements, "a click on the train moved a train");

        Mouse.press(f.fromLabel, MouseEvent.BUTTON1);

        Point at = center(f.fromLabel);

        post(f.fromLabel, MouseEvent.MOUSE_DRAGGED, new Point(at.x + 2, at.y + 1),
            InputEvent.BUTTON1_DOWN_MASK, 0, MouseEvent.NOBUTTON);

        assertNull(EditorWindow.heldText(editor), "a two-pixel jitter lifted the train");

        post(f.fromLabel, MouseEvent.MOUSE_RELEASED, new Point(at.x + 2, at.y + 1), 0, 1, MouseEvent.BUTTON1);
        Components.drain(8);

        assertUnchanged(clicked, "a jitter changed the setup");

        drag(f.fromLabel, f.toLabel);

        assertNotNull(trainOn(f.to), "after a click and a jitter, a real drag no longer works");
    }

    /**
     * A train dragged onto plain track, where it cannot be put down, opens no Station Settings, though AWT may still send
     * the click that ends the press to the square it began on, where a click opens them (OB-472).
     *
     * MUTATION: drop `editor.ignoreTheClickOf(pressed)` from `LayoutEditorTrainDrag.finish`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testADraggedTrainOpensNoStationSettings() throws Exception
    {
        Fixture f = fixture(false);

        String train = trainOn(f.from);

        Mouse.drag(f.fromLabel, f.trackLabel);

        post(f.fromLabel, MouseEvent.MOUSE_CLICKED, center(f.fromLabel), 0, 1, MouseEvent.BUTTON1);
        Components.drain(8);

        assertEquals(trainOn(f.from), train, "precondition: the train left its station");
        assertNull(StationDoors.showing(StationSettingsWindow.class),
            "the drag opened Station Settings");
    }

    /** Closes a Station Settings window a click opened. */
    private static void closeStationSettings() throws Exception
    {
        Window open = StationDoors.showing(StationSettingsWindow.class);

        if (open != null) StationDoors.close(open);
    }

    /**
     * While a run holds the setup the train is not offered, and one already carried is not let go: pressed with a run
     * holding the setup, or with the run beginning mid-drag, nothing moves.
     *
     * MUTATION: dropping the `setupIsHeldByARun` test from `AutonomyEditorPanel.canDropTrain` leaves the station
     * reading green with a run holding the setup.
     */
    @Test(timeOut = 120000)
    public void testNothingDragsWhileARunHoldsTheSetup() throws Exception
    {
        Fixture f = fixture(false);

        try
        {
            // A run beginning while the train is carried
            liftAndCarry(f);

            assertNotNull(EditorWindow.heldText(editor), "precondition: the train was not being carried before the run began");

            Reflect.setRun(ui, "stagingFlowActive", true);

            assertTrue(ui.aRunHoldsTheSetup(), "precondition: the staging flag does not hold the setup");

            carryTo(f.fromLabel, f.toLabel);

            assertEquals(markOf(f.toLabel), Color.RED, "with a run holding the setup, the station still reads as taking the train");

            Mouse.release(f.fromLabel, MouseEvent.BUTTON1);
            Components.drain(8);

            assertUnchanged("a train carried when a run began landed");

            // A run already holding the setup: the train is still drawn there, and is not picked up
            assertTrue(Components.onTheEventThread(() -> f.fromLabel.trainDrawnAt(center(f.fromLabel))),
                "precondition: the train is no longer drawn under the press, so nothing is tested");

            liftAndCarry(f);

            Mouse.release(f.fromLabel, MouseEvent.BUTTON1);
            Components.drain(8);

            assertUnchanged("a train moved while a run holds the setup");
        }
        finally
        {
            Reflect.setRun(ui, "stagingFlowActive", false);
        }
    }

    /**
     * A train dragged onto another train's square, then Cancel or Discard on a page or mode switch, puts both back where
     * they were in the setup, the file and the railway, with their facing and tail (FR-160): the railway alone lost the
     * displaced train, and a rebuild let the railway's places win over the restored setup.
     *
     * MUTATION: passing null from `EditorUndoPoint.discardAutonomyWork` to the rebuild loses the displaced train from all
     * three stores.
     */
    @Test(timeOut = 400000)
    public void testCancelAndDiscardPutBothTrainsBackWhenTheTargetIsOccupied() throws Exception
    {
        fixture(true);

        for (boolean bySwitch : new boolean[] {false, true})
        {
            putBack();

            closeTheEditor();

            editor = openEditor();

            Fixture f = fixture(true);

            String dragged = trainOn(f.from);

            String before = storesOn(f.from, f.to);

            drag(f.fromLabel, f.toLabel);

            assertEquals(trainOn(f.to), dragged, "precondition: the train did not land");

            if (bySwitch) discardBySwitch();
            else cancelTheEditor();

            assertEquals(storesOn(f.from, f.to), before, (bySwitch ? "a Discard on a switch" : "Cancel")
                + " did not put both trains back");
        }
    }

    /**
     * After a run the railway can hold Z on a square whose setup train X stands on another station: a train dragged onto
     * that square, then Cancel, leaves X and Z where the railway had them, so neither square reads free under a standing
     * train (OB-416).
     *
     * MUTATION: picture nothing in `EditorUndoPoint.pictureTheRailway`, and X goes back onto the square while Z leaves the
     * railway.
     */
    @Test(timeOut = 400000)
    public void testCancelAfterARunLeavesTheRailwaysTrainsWhereTheyStood() throws Exception
    {
        Fixture f = fixture(true);

        String dragged = trainOn(f.from);
        String setupTrain = trainOn(f.to);
        String brought = StandingTrain.standingNowhere(model, session);
        TileKey elsewhere = emptyStations().get(0);

        try
        {
            // As after a run, the railway alone told: the setup's train has gone on, and another stands on its square
            closeTheEditor();

            moveOnTheRailwayAlone(setupTrain, elsewhere);
            moveOnTheRailwayAlone(brought, f.to);

            editor = openEditor();

            fixture(true);

            dragTrain(f.from, f.to);

            assertEquals(trainOn(f.to), dragged, "precondition: the train did not land");

            cancelTheEditor();

            assertEquals(railwaySquareOf(brought), f.to, "Cancel after a run did not put " + brought + " back where it stood");
            assertEquals(railwaySquareOf(setupTrain), elsewhere, "Cancel after a run moved " + setupTrain
                + " from where the run left it");
            assertEquals(railwaySquareOf(dragged), f.from, "Cancel did not put the dragged train back");
        }
        finally
        {
            // Off the railway, which only the setup's trains are put back on
            Components.run(() ->
            {
                org.traincontrol.automation.Point at = pointOf(brought);

                if (at != null) model.getAutoLayout().moveLocomotive(null, at.getName(), false);
            });
        }
    }

    /** The setup, the file and the railway on these squares: each train, its facing and its tail. */
    private static String storesOn(TileKey... squares) throws Exception
    {
        AutonomySession onDisk = LayoutSandbox.sessionOn(sandbox.getFolder(),
            model.getLayoutList().stream().map(model::getLayout).collect(Collectors.toList()));

        StringBuilder out = new StringBuilder();

        for (AutonomySession each : new AutonomySession[] {session, onDisk})
        {
            out.append(each == session ? "setup " : "file ").append(each.trains().placementsAutonomyWillWrite());

            for (TileKey tile : squares)
            {
                for (String property : new String[] {"facing", "arrivedFrom", "arrivedAlong"})
                {
                    out.append(' ').append(each.stations().getPointProperty(tile, property));
                }
            }

            out.append('\n');
        }

        for (org.traincontrol.automation.Point point : model.getAutoLayout().getPoints())
        {
            if (point.getCurrentLocomotive() != null) out.append(point.getCurrentLocomotive().getName()).append('@')
                .append(point.getName()).append(' ');
        }

        return out.toString();
    }

    /** The question a switch asks about unsaved work, answered Discard. */
    private static void discardBySwitch() throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.switchDiscard"))))
        {
            assertTrue(EditorWindow.settleUnsavedWork(editor), "the switch did not go ahead");

            assertEquals(answering.asked().size(), 1, "the switch did not ask about the unsaved work");
        }

        Components.drain(8);
    }

    /**
     * A green mark is true (FR-160): where the railway cannot take the train on that square (a square built since the
     * railway was, a train the roster lacks) or autonomy ignores the page, the mark is red and the release changes
     * nothing.
     *
     * MUTATION: dropping the copy-names loop from `TrainControlUI.canTrainLandOn` leaves the stale square green;
     * dropping the roster test leaves the unknown train green; dropping `ignores` from `canDropTrain` leaves the
     * excluded page green.
     */
    @Test(timeOut = 240000)
    public void testAMarkIsRedWhereTheRailwayCannotTakeTheTrain() throws Exception
    {
        Fixture f = fixture(false);

        String train = trainOn(f.from);

        // A square changed since the railway was built: its copies have other names now
        session.stations().setPointProperty(f.to, AutonomyBuilder.CAN_REVERSE, true);

        assertFalse(panel().canDropTrain(f.from, f.to), "a square the railway has not been rebuilt for is offered");

        JSONObject changed = session.edits().snapshotSetup();

        drag(f.fromLabel, f.toLabel);

        assertUnchanged(changed, "a train was dropped on a square the railway is stale for");

        putBack();

        // A train the roster does not know
        session.stations().setPointProperty(f.from, "loc", settings("No Such Train", 5, false, 40));

        assertFalse(panel().canDropTrain(f.from, f.to), "a train the roster lacks is offered");

        putBack();

        // A page autonomy ignores
        session.setPageExcluded(PAGE, true);

        assertFalse(panel().canDropTrain(f.from, f.to), "a square on an ignored page is offered");

        assertEquals(trainOn(f.from), train, "precondition");
    }

    /**
     * Where the paste would ask, the drag asks nothing and the mark tells the truth (FR-160): on a station trains may
     * turn at, a green mark means the train lands; and a drag handed a square that is no station meets no dialog.
     *
     * MUTATION: removing `!dropping` from the tail-side check in `DiagramTrainKeys` stops a paste there with the
     * mark green; removing `if (dropping) return true;` before `errorTrainOnlyAtStation` shows that dialog; refusing
     * every may-turn square in `canDropTrain` grays the mark.
     */
    @Test(timeOut = 240000)
    public void testAStationTrainsMayTurnAtTakesTheDragAndNoDialogIsMet() throws Exception
    {
        Fixture f = fixture(false);

        String train = trainOn(f.from);

        try (Answering answering = Answering.start(message -> null))
        {
            session.stations().setPointProperty(f.to, AutonomyBuilder.CAN_REVERSE, true);

            rebuildTheRailway();

            Fixture again = fixture(false);

            boolean green = panel().canDropTrain(again.from, again.to);

            assertTrue(green, "the mark is not green on a station trains may turn at");

            dragTrain(again.from, again.to);

            assertEquals(trainOn(again.to), train, "the mark was green and the train did not land");

            // A square the railway has a Point for that is no station
            TileKey notAStation = first(pointsWhere(tile -> !isStation(tile)
                && ui.stationCaptions().getAutonomyPointForTile(tile) != null));

            assertNotNull(notAStation, "precondition: every square the railway has a Point for is a station");

            assertFalse(ui.dropTrainByPaste(train, notAStation), "a train was dropped on a square that is no station");

            assertEquals(answering.asked().size(), 0, "a drag met a dialog: " + answering.asked());
        }
    }

    /**
     * Cancel throws away every drag of the session, in the setup, the file and the railway, with facing and tail
     * (FR-160): the dragged train goes back whatever the target held, a chain of drops leaves no train lost, and a
     * dragged train the railway moved on afterwards goes back too.
     *
     * MUTATION: picture only the trains on an occupied square in `EditorUndoPoint.pictureTheRailway`, and the empty drags
     * stay moved.
     */
    @Test(timeOut = 400000)
    public void testCancelUndoesEveryDragOfTheSession() throws Exception
    {
        List<TileKey> trains = trainSquares();
        List<TileKey> empty = emptyStations();

        assertTrue(trains.size() >= 3 && empty.size() >= 3, "precondition: three trains and three empty stations are needed");

        TileKey a = trains.get(0), b = trains.get(1), c = trains.get(2);

        // Two empty drops, then the railway moves the first train on alone
        reopen();

        String before = storesOn(a, b, c, empty.get(0), empty.get(1), empty.get(2));

        scrollTheDiagram();

        dragTrain(a, empty.get(0));
        dragTrain(b, empty.get(1));

        assertNotNull(trainOn(empty.get(1)), "precondition: the second drop did not land");

        moveOnTheRailwayAlone(trainOn(empty.get(0)), empty.get(2));

        cancelTheEditor();

        assertEquals(storesOn(a, b, c, empty.get(0), empty.get(1), empty.get(2)), before,
            "Cancel left something of two empty drops");

        // A chain: a onto b, then c onto the square a left
        reopen();

        dragTrain(a, b);
        dragTrain(c, a);

        cancelTheEditor();

        assertEquals(storesOn(a, b, c, empty.get(0), empty.get(1), empty.get(2)), before, "Cancel lost a train in a chain of drops");
    }

    /**
     * A shut station edited in the same session comes back with the trains; a train the railway moved alone goes back
     * where the editor opened it (D114); and a Save makes the drags the new starting point, which a later Cancel keeps.
     *
     * MUTATION: drop `pictureTheRailway()` from `LayoutEditor.saveBeforeLeaving`, and Cancel undoes the saved drag.
     */
    @Test(timeOut = 400000)
    public void testCancelKeepsWhatWasSavedAndPutsBackWhatTheRailwayMovedAlone() throws Exception
    {
        List<TileKey> trains = trainSquares();
        List<TileKey> empty = emptyStations();

        TileKey a = trains.get(0), b = trains.get(1);

        // A shut station edited after a drag
        reopen();

        Object activeBefore = session.stations().getPointProperty(empty.get(1), "active");

        String before = storesOn(a, b, empty.get(0), empty.get(1));

        dragTrain(a, empty.get(0));

        session.stations().setPointProperty(empty.get(1), "active", false);

        cancelTheEditor();

        assertEquals(storesOn(a, b, empty.get(0), empty.get(1)), before, "a drag with a shut station was not all undone");
        assertEquals(session.stations().getPointProperty(empty.get(1), "active"), activeBefore, "the shut station stayed shut");

        // A train the railway moved alone, and a drag that was never of it
        reopen();

        String mover = trainOn(b);

        moveOnTheRailwayAlone(mover, empty.get(2));

        dragTrain(a, empty.get(0));

        cancelTheEditor();

        assertEquals(railwaySquareOf(mover), b, "Cancel did not stand a train back where it stood when the editor opened");

        // Save, then Cancel: the saved drag stays
        reopen();

        String saved = trainOn(a);

        dragTrain(a, empty.get(0));

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.switchSave"))))
        {
            EditorWindow.settleUnsavedWork(editor);
        }

        dragTrain(b, empty.get(1));

        cancelTheEditor();

        assertEquals(trainOn(empty.get(0)), saved, "Cancel undid a drag that was saved");
        assertNull(trainOn(empty.get(1)), "Cancel kept a drag made after the save");
    }

    /**
     * A train placed from the train window's list and a drag, in either order, are both undone by Cancel, in the
     * setup, the file and the railway (MT-914): placed on an empty station then a drag, or a drag then a placement on
     * the square the drag left.
     *
     * MUTATION: leave out of `EditorUndoPoint.railwayAsPictured` the trains the picture lacks, and the placed train stays in
     * both orders and this fails.
     */
    @Test(timeOut = 400000)
    public void testCancelUndoesAPlacementAndADragInEitherOrder() throws Exception
    {
        TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

        List<TileKey> trains = trainSquares();
        List<TileKey> empty = emptyStations();

        assertTrue(!trains.isEmpty() && empty.size() >= 2, "precondition: a train and two empty stations are needed");

        TileKey a = trains.get(0);

        String placed = StandingTrain.standingNowhere(model, session);

        for (boolean placeFirst : new boolean[] {true, false})
        {
            reopen();

            String before = storesOn(a, empty.get(0), empty.get(1));

            TileKey placedOn = placeFirst ? empty.get(1) : a;

            if (placeFirst) placeFromTheList(placed, placedOn);

            dragTrain(a, empty.get(0));

            assertNotNull(trainOn(empty.get(0)), "precondition: the drag did not land");

            if (!placeFirst) placeFromTheList(placed, placedOn);

            assertEquals(trainOn(placedOn), placed, "precondition: the list did not place " + placed);

            cancelTheEditor();

            assertEquals(storesOn(a, empty.get(0), empty.get(1)), before,
                (placeFirst ? "placed, then dragged" : "dragged, then placed") + ": Cancel did not undo both");
        }
    }

    /** Puts a train on a square through the editor's train window, as the user picks it from the list. */
    private static void placeFromTheList(String train, TileKey square) throws Exception
    {
        StationDoors.placeFromTheList(panel(), square, train);

        Components.drain(8);
    }

    /**
     * A sensor the railway has, made a station in the setup with no rebuild, is no destination yet: the mark is red.
     *
     * MUTATION: dropping the destination question from `TrainControlUI.canTrainLandOn` leaves it green with nothing
     * landing.
     */
    @Test(timeOut = 120000)
    public void testASquareMadeAStationSinceTheBuildIsRed() throws Exception
    {
        Fixture f = fixture(false);

        TileKey sensor = new TileKey(PAGE, 0, 3);

        assertFalse(isStation(sensor), "precondition: 1 - Main:0,3 is already a station");

        session.stations().setStation(sensor, true);

        assertFalse(panel().canDropTrain(f.from, sensor),
            "a square made a station, not yet a destination on the railway, is offered");
    }

    /**
     * With every station able to turn trains and a train placed in the setup, a drag onto 1,10 or 7,7 records the side
     * (`arrivedFrom`) a real paste onto the same square records (FR-160); the facing too where the paste asks nothing,
     * as a drag takes the rule's answer where a paste asks.  Whether a placement at a may-turn square should record a
     * road is open for Adam: on these two squares neither door records one.
     *
     * MUTATION: dropping the side a drag works out (`if (dropping) ui.tailAtTheLanding = null;` after
     * `ArrivalSidePrompt.forPlacement` in `DiagramTrainKeys`) leaves the side the paste records unrecorded.
     */
    @Test(timeOut = 300000)
    public void testADragRecordsTheSideAPasteRecordsWhereEveryStationMayTurn() throws Exception
    {
        fixture(false);

        TileKey where = new TileKey(PAGE, 9, 6);

        assertTrue(isStation(where) && trainOn(where) == null, "precondition: 1 - Main:9,6 is not an empty station");

        String lone = "02 0314-1 DDR";

        assertTrue(model.getLocList().contains(lone) && !session.trains().placementsAutonomyWillWrite().containsValue(lone),
            "precondition: " + lone + " is not a train that stands in the roster only");

        for (TileKey to : new TileKey[] {new TileKey(PAGE, 1, 10), new TileKey(PAGE, 7, 7)})
        {
            standOnATurningPage(where, lone);

            closeTheEditor();

            boolean pasteAsked = !pasteAnsweringNothing(where, to).isEmpty();

            assertEquals(trainOn(to), lone, "precondition: the paste did not land on " + to);

            String pasted = pasteAsked ? sideAndRoad(to) : outcome(to);

            editor = openEditor();

            standOnATurningPage(where, lone);

            fixture(false);

            assertTrue(panel().canDropTrain(where, to), "precondition: " + to + " does not take the drag");

            dragTrain(where, to);

            assertEquals(trainOn(to), lone, "precondition: the train did not land on " + to);

            assertEquals(pasteAsked ? sideAndRoad(to) : outcome(to), pasted,
                "the drag onto " + to + " records what a real paste does not (paste asked: " + pasteAsked + ")");
        }
    }

    /** The setup as found, every station on the page able to turn trains, and the train placed on one of them. */
    private static void standOnATurningPage(TileKey where, String train) throws Exception
    {
        putBack();

        for (TileKey station : pointsWhere(testATrainDragsFromStationToStation::isStation))
        {
            session.stations().setPointProperty(station, AutonomyBuilder.CAN_REVERSE, true);
        }

        final Set<String> all = new HashSet<>(session.trains().placementsAutonomyWillWrite().values());

        Components.run(() -> ui.rebuildRunningLayoutFromSetup(false, all));
        Components.drain(8);

        session.stations().setPointProperty(where, "loc", settings(train, 5, false, 40));

        // A placement door's redraw, which writing the setup directly skips: without it the train is not drawn
        Components.run(() -> AutonomyPanel.call(panel(), "placementChanged", Collections.singletonList(train)));
        Components.drain(8);
    }

    /** The side a placement records the train came in by, and the road. */
    private static String sideAndRoad(TileKey to)
    {
        return "arrivedFrom=" + session.stations().getPointProperty(to, "arrivedFrom") + " arrivedAlong=" + session.stations().getPointProperty(to, "arrivedAlong");
    }

    /** Opens a fresh editor on the setup as found. */
    private static void reopen() throws Exception
    {
        putBack();

        closeTheEditor();

        editor = openEditor();

        fixture(false);
    }

    /** Every square with a train, by the setup. */
    private static List<TileKey> trainSquares()
    {
        return new ArrayList<>(session.trains().placementsAutonomyWillWrite().keySet());
    }

    /** The squares of the page the railway has a Point for, those that are as asked. */
    private static List<TileKey> pointsWhere(Predicate<TileKey> asked)
    {
        return session.getReducer().getPoints().keySet().stream().filter(tile -> PAGE.equals(tile.getPage()) && asked.test(tile))
            .collect(Collectors.toList());
    }

    private static boolean isStation(TileKey tile)
    {
        return session.getStore().isStation(tile);
    }

    /** The first square of the page with something drawn on it that is as asked, column by column, or null. */
    private static TileKey squareWhere(Predicate<TileKey> asked)
    {
        LayoutGrid grid = EditorWindow.grid(editor);

        for (int x = 0; grid.getValueAt(x, 0) != null; x++)
        {
            for (int y = 0; grid.getValueAt(x, y) != null; y++)
            {
                TileKey tile = new TileKey(PAGE, x, y);

                if (drawnLabel(grid, tile) != null && asked.test(tile)) return tile;
            }
        }

        return null;
    }

    /** The stations on the page with no train, in a fixed order, with a drawn square. */
    private static List<TileKey> emptyStations() throws Exception
    {
        List<TileKey> empty = new ArrayList<>();

        for (TileKey[] each : casesToCompare()) if (!empty.contains(each[1])) empty.add(each[1]);

        return empty;
    }

    /** The railway moves a train on its own, as a run does: the setup is told nothing. */
    private static void moveOnTheRailwayAlone(String train, TileKey to) throws Exception
    {
        final String point = session.getStationIndex().pointNamesAt(to).iterator().next();

        Components.run(() -> assertTrue(model.getAutoLayout().moveLocomotive(train, point, false, true),
            "precondition: the railway would not move " + train + " to " + to));
    }

    private static TileKey railwaySquareOf(String train)
    {
        org.traincontrol.automation.Point at = pointOf(train);

        return at == null ? null : session.getStationIndex().squareOf(at);
    }

    /** Where the railway has this train, or null. */
    private static org.traincontrol.automation.Point pointOf(String train)
    {
        return model.getAutoLayout().getPoints().stream().filter(point -> point.getCurrentLocomotive() != null
            && point.getCurrentLocomotive().getName().equals(train)).findFirst().orElse(null);
    }

    private static void cancelTheEditor() throws Exception
    {
        EditorWindow.cancel(editor);

        Components.drain(8);

        assertFalse(editor.isDisplayable(), "precondition: Cancel did not close the editor");
    }

    // ------------------------------------------------------------------------------------------ the fixture

    /** A train's square and a station to take it, with the labels the mouse is aimed at. */
    private static final class Fixture
    {
        TileKey from;
        TileKey to;
        LayoutLabel fromLabel;
        LayoutLabel toLabel;
        LayoutLabel trackLabel;
    }

    /**
     * Finds a square whose train is drawn, a station to move it to (holding a train when `occupied`), and a plain
     * track square; waits for the drawing.  Re-opens the editor if an earlier claim closed it.
     */
    private static Fixture fixture(boolean occupied) throws Exception
    {
        if (!editor.isDisplayable())
        {
            editor = openEditor();
        }

        needTwoTrains();

        showTheTrains();

        final Fixture[] found = new Fixture[1];

        Components.waitFor(() -> Components.onTheEventThread(() -> (found[0] = look(occupied)) != null), 20000);

        if (found[0] != null) return found[0];

        throw new AssertionError("precondition: no drawn train, " + (occupied ? "occupied" : "empty")
            + " station and plain track square on " + PAGE + ": showing trains " + panel().isShowingTrains() + ", stations "
            + pointsWhere(testATrainDragsFromStationToStation::isStation) + ", trains " + placements());
    }

    /** Those squares as they are drawn now, or null while one is missing. */
    private static Fixture look(boolean occupied)
    {
        TileKey from = first(pointsWhere(tile -> trainOn(tile) != null && drawsItsTrain(tile)));
        TileKey to = first(pointsWhere(tile -> !tile.equals(from) && isStation(tile) && (trainOn(tile) != null) == occupied
            && labelOf(tile) != null));
        TileKey track = squareWhere(tile -> labelOf(tile).getComponent() != null && !isStation(tile) && trainOn(tile) == null);

        if (from == null || to == null || track == null) return null;

        Fixture found = new Fixture();

        found.from = from;
        found.to = to;
        found.fromLabel = labelOf(from);
        found.toLabel = labelOf(to);
        found.trackLabel = labelOf(track);

        return found;
    }

    private static TileKey first(List<TileKey> squares)
    {
        return squares.isEmpty() ? null : squares.get(0);
    }

    /** Whether the square's train is drawn where the mouse presses it. */
    private static boolean drawsItsTrain(TileKey tile)
    {
        LayoutLabel label = labelOf(tile);

        return label != null && label.trainDrawnAt(center(label));
    }

    /** The frozen railway stands trains on this page once the locomotive list has arrived; two are needed. */
    private static void needTwoTrains()
    {
        int standing = pointsWhere(tile -> trainOn(tile) != null).size();

        assertTrue(standing >= 2, "precondition: " + standing + " trains stand on " + PAGE + ", and two are needed");
    }

    /**
     * Show Trains is a remembered view setting, which an earlier class in the run may have left off; the box is ticked
     * without the click, so the setting itself is left as it was.
     */
    private static void showTheTrains() throws Exception
    {
        Components.run(() ->
        {
            AutonomyPanel.<JCheckBox>part(panel(), "showTrains").setSelected(true);
            panel().refresh();
        });

        Components.drain(8);
    }

    /** The square's label if it is really on the page, else null. */
    private static LayoutLabel drawnLabel(LayoutGrid grid, TileKey tile)
    {
        LayoutLabel label = grid.getValueAt(tile.getX(), tile.getY());

        return label == null || label.isSpacer() || label.getParent() == null ? null : label;
    }

    /** The middle of a square, where Mouse presses. */
    private static Point center(Component on)
    {
        return new Point(Math.max(1, on.getWidth() / 2), Math.max(1, on.getHeight() / 2));
    }

    /** The middle of `target` as `from` sees it. */
    private static Point pointOn(LayoutLabel target, LayoutLabel from) throws Exception
    {
        return Components.onTheEventThread(() -> SwingUtilities.convertPoint(target, center(target), from));
    }

    /** Moves the held pointer to the middle of another square, reported to the square it was pressed on. */
    private static void carryTo(LayoutLabel pressed, LayoutLabel over) throws Exception
    {
        post(pressed, MouseEvent.MOUSE_DRAGGED, pointOn(over, pressed), InputEvent.BUTTON1_DOWN_MASK, 0,
            MouseEvent.NOBUTTON);
    }

    private static void post(Component on, int id, Point at, int modifiers, int count, int button) throws Exception
    {
        Components.run(() -> dispatch(on, id, at, modifiers, count, button));
    }

    private static void dispatch(Component on, int id, Point at, int modifiers, int count, int button)
    {
        on.dispatchEvent(event(on, id, at, modifiers, count, button));
    }

    private static MouseEvent event(Component on, int id, Point at, int modifiers, int count, int button)
    {
        Point screen = new Point(at);

        if (on.isShowing()) SwingUtilities.convertPointToScreen(screen, on);

        return new MouseEvent(on, id, System.currentTimeMillis(), modifiers, at.x, at.y, screen.x, screen.y, count, false,
            button);
    }

    private static void dispatchKey(int code)
    {
        editor.dispatchEvent(new KeyEvent(editor, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code,
            KeyEvent.CHAR_UNDEFINED));
    }

    /** The color of the outline a square wears, or null. */
    private static Color markOf(LayoutLabel label) throws Exception
    {
        return Components.onTheEventThread(() -> colorIn(label.getBorder()));
    }

    private static Color colorIn(Border border)
    {
        if (border instanceof LineBorder) return ((LineBorder) border).getLineColor();

        if (border instanceof CompoundBorder)
        {
            CompoundBorder both = (CompoundBorder) border;

            Color outer = colorIn(both.getOutsideBorder());

            return outer != null ? outer : colorIn(both.getInsideBorder());
        }

        return null;
    }

    /** Scrolls the diagram as far from its corner as it goes. */
    private static void scrollTheDiagram() throws Exception
    {
        Components.run(() ->
        {
            JViewport view = EditorWindow.view(editor);

            view.setViewPosition(new Point(
                Math.max(0, view.getViewSize().width - view.getExtentSize().width),
                Math.max(0, view.getViewSize().height - view.getExtentSize().height)));
        });

        Components.drain(8);
    }

    /** Every placement the setup records, by square. */
    private static Map<String, String> placements()
    {
        Map<String, String> out = new TreeMap<>();

        for (Map.Entry<TileKey, String> standing : session.trains().placementsAutonomyWillWrite().entrySet())
        {
            out.put(standing.getKey().toString(), standing.getValue());
        }

        return out;
    }

    /**
     * The setup as found, and the railway made to agree with it: a rebuild lets the railway's places win unless the
     * trains are named, so every train placed before or after is.
     */
    private static void putBack() throws Exception
    {
        final Set<String> trains = new HashSet<>(session.trains().placementsAutonomyWillWrite().values());

        session.edits().restoreSetup(asFound);

        trains.addAll(session.trains().placementsAutonomyWillWrite().values());

        Components.run(() -> ui.rebuildRunningLayoutFromSetup(false, trains));

        Components.drain(8);

        for (Map.Entry<TileKey, String> placed : session.trains().placementsAutonomyWillWrite().entrySet())
        {
            assertEquals(railwaySquareOf(placed.getValue()), placed.getKey(),
                "precondition: after putting the setup back, the railway has "
                + placed.getValue() + " elsewhere than the setup says");
        }
    }

    /** Lets go of the button over another square, reported to the square it was pressed on. */
    private static void letGoOver(LayoutLabel pressed, LayoutLabel over) throws Exception
    {
        post(pressed, MouseEvent.MOUSE_RELEASED, pointOn(over, pressed), 0, 1, MouseEvent.BUTTON1);
    }

    /** Drags with the mouse, and waits for what the drop posts. */
    private static void drag(LayoutLabel from, LayoutLabel to) throws Exception
    {
        Mouse.drag(from, to);
        Components.drain(8);
    }

    /** Presses the train and carries it over the target station, the button still down. */
    private static void liftAndCarry(Fixture f) throws Exception
    {
        Mouse.press(f.fromLabel, MouseEvent.BUTTON1);

        carryTo(f.fromLabel, f.toLabel);
    }

    private static String key(TileKey[] move)
    {
        return move[0] + ">" + move[1];
    }

    private static LayoutLabel labelOf(TileKey tile)
    {
        return Components.onTheEventThread(() -> drawnLabel(EditorWindow.grid(editor), tile));
    }

    /** Drags the train on one square to another with the mouse, once the first is drawn. */
    private static void dragTrain(TileKey from, TileKey to) throws Exception
    {
        LayoutLabel start = labelOf(from);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> start.trainDrawnAt(center(start))), 10000),
            "precondition: no train is drawn on " + from + "; is Show Trains off?");

        drag(start, labelOf(to));
    }

    /** The trains on the page, each with some empty stations, as moves to compare. */
    private static List<TileKey[]> casesToCompare() throws Exception
    {
        List<TileKey> trains = trainSquares();
        List<TileKey> empty = pointsWhere(tile -> isStation(tile) && trainOn(tile) == null && labelOf(tile) != null);
        empty.sort(Comparator.comparing(TileKey::toString));

        List<TileKey[]> cases = new ArrayList<>();

        for (TileKey from : trains)
        {
            for (int i = 0; i < empty.size(); i += 3) cases.add(new TileKey[] {from, empty.get(i)});
        }

        return cases;
    }

    /** A real Control+X on one square and Control+V on another, through the main window's key door. */
    private static void realPaste(final TileKey from, final TileKey to) throws Exception
    {
        // The train is also the one selected in the main window, which is what a paste puts down if its cut took none
        MainWindow.set(ui, "activeLoc", model.getLocByName(trainOn(from)));
        MainWindow.keyOver(ui, from, KeyEvent.VK_X, true);
        MainWindow.keyOver(ui, to, KeyEvent.VK_V, true);

        Components.drain(8);
    }

    /** The same with every question closed, the tail's too, which waits on the diagram for a click; what was asked. */
    private static List<String> pasteAnsweringNothing(TileKey from, TileKey to) throws Exception
    {
        TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

        try (Answering answering = Answering.start(message -> null))
        {
            realPaste(from, to);

            return answering.asked();
        }
        finally
        {
            TailCrossedPrompt.answerForTests(null);
        }
    }

    /** What a placement left on a square: facing, tail side and road, every train's place, and the copy it stands on. */
    private static String outcome(TileKey to)
    {
        StringBuilder out = new StringBuilder();

        for (String property : new String[] {"facing", "arrivedFrom", "arrivedAlong"})
        {
            out.append(property).append('=').append(session.stations().getPointProperty(to, property)).append(' ');
        }

        out.append(placements());

        org.traincontrol.automation.Point at = pointOf(trainOn(to));

        if (at != null) out.append(" on ").append(at.getName()).append(" from ").append(at.getArrivedFrom());

        return out.toString();
    }

    private static JSONArray timetableOf(String train)
    {
        JSONObject globals = session.edits().snapshotSetup().getJSONObject("configurations")
            .getJSONObject(session.getStore().getActiveConfiguration()).optJSONObject("globals");

        JSONArray all = globals == null ? null : globals.optJSONArray("timetable");

        JSONArray mine = new JSONArray();

        for (int i = 0; all != null && i < all.length(); i++)
        {
            if (all.get(i).toString().contains(train)) mine.put(all.get(i));
        }

        return mine;
    }

    private static void assertUnchanged(String message)
    {
        assertUnchanged(asFound, message);
    }

    /** Fails, naming the paths that differ, when the setup is not as it was. */
    private static void assertUnchanged(JSONObject since, String message)
    {
        JSONObject now = session.edits().snapshotSetup();

        if (since.similar(now)) return;

        List<String> differ = new ArrayList<>();

        collectDifferences("", since, now, differ);

        fail(message + ": " + differ.subList(0, Math.min(8, differ.size())) + " of " + differ.size());
    }

    private static void collectDifferences(String path, Object was, Object now, List<String> into)
    {
        if (was instanceof JSONObject && now instanceof JSONObject)
        {
            Set<String> keys = new TreeSet<>(((JSONObject) was).keySet());

            keys.addAll(((JSONObject) now).keySet());

            for (String key : keys)
            {
                collectDifferences(path + "/" + key, ((JSONObject) was).opt(key),
                    ((JSONObject) now).opt(key), into);
            }

            return;
        }

        if (was == null ? now != null : !(now != null && was.toString().equals(now.toString())))
        {
            into.add(path + " " + was + " -> " + now);
        }
    }
}
