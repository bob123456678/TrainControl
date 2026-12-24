package regression;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.StandingTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Keys;
import support.MainWindow;
import support.Menus;
import support.Questions;
import support.Reflect;
import support.StationDoors;

/**
 * The farthest sensor a standing train's tail has crossed can be given in the autonomy editor, from the right-click
 * menu or by clicking the sensor on the diagram.  Each claim puts the setup back as it found it (OB-111).  Asked
 * through the real doors: the items `AutonomyEditorPanel.addFacingItems` adds on both surfaces, and the diagram click
 * is `tileClicked`.
 *
 * @author Adam
 */
public class testTheTailCanBeGivenInTheEditor extends FrozenWindowTest
{
    /** Long enough that on a railway measured at one unit the tail crosses a sensor past a junction. */
    private static final int LONG = 12;

    /** The Train tab's Pick on the Diagram. */
    private static final String PICK = "train.tailPick";

    /** The train each claim is about, the square it stands on, and the editor's panel on that square's page. */
    private static Locomotive train;
    private static Integer lengthWas;
    private static TileKey square;
    private static AutonomyEditorPanel panel;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration on the snapshot");

        loadTheConfiguration();
    }

    /**
     * Measures the railway at one unit a square, makes a standing train long whose tail can then have crossed a sensor
     * past a junction, and opens the editor on its page.
     */
    @BeforeMethod
    public void standALongTrain() throws Exception
    {
        // On the event thread: a findings refresh still posted there reads the lengths
        Components.run(() ->
        {
            for (TileKey each : new ArrayList<>(session.getGraph().getTiles().keySet())) session.lengths().setTileLength(each, 1);

            ui.rebuildRunningLayoutFromSetup();
        });

        Components.drain(8);

        Point standing = aPointWithATailToAskAbout();

        train = standing.getCurrentLocomotive();
        square = session.getStationIndex().squareOf(standing);

        lengthWas = train.getTrainLength();
        train.setTrainLength(LONG);

        editor = frozen.render(model.getLayout(square.getPage()), true);
        panel = AutonomyPanel.in(editor);

        Components.drain(8);
    }

    private static Point aPointWithATailToAskAbout()
    {
        Layout running = model.getAutoLayout();

        for (Point point : running.getPoints())
        {
            if (point.getCurrentLocomotive() == null || point.getArrivedFrom() == null) continue;

            TileKey at = session.getStationIndex().squareOf(point);

            if (at != null && model.getLayout(at.getPage()) != null
                && TailCrossedPrompt.wouldAsk(running, point, point.getArrivedFrom(), LONG)) return point;
        }

        throw new AssertionError("no standing train on the snapshot, measured at one unit, has a tail of " + LONG
            + " units that can have crossed a sensor past a junction");
    }

    /** Closes what the claim opened, and puts the train's length and the setup back. */
    @AfterMethod(alwaysRun = true)
    public void putTheSetupBack() throws Exception
    {
        MainWindow.answerThePlacement(null, null, null);

        Questions.closeAll();

        FrozenEditor.dispose(MainWindow.openEditor(ui));
        FrozenEditor.dispose(editor);

        editor = null;

        if (train != null) train.setTrainLength(lengthWas);

        train = null;

        frozen.putBack();
    }

    /** The menu lists every sensor the tail can have crossed, Not Known, and a way to pick on the diagram. */
    @Test
    public void testTheMenuListsTheSensorsTheTailCanHaveCrossed() throws Exception
    {
        // tailMenu() fails where the train's menu does not ask how far back its tail reaches
        List<String> texts = Menus.texts(tailMenu());

        for (TailCrossedPrompt.Choice choice : choices())
        {
            assertTrue(texts.contains(choice.getLabel()),
                "the menu does not offer " + choice.getLabel() + ", a sensor the tail can have crossed. Items: " + texts);
        }

        assertTrue(texts.contains(I18n.t("autosetup.ui.tailCrossedNotKnown")),
            "the menu does not offer Not Known. Items: " + texts);

        assertTrue(texts.contains(I18n.t("autosetup.ui.menuPickTailCrossed")),
            "the editor's menu does not offer picking the sensor on the diagram. Items: " + texts);
    }

    /**
     * How far back the tail reaches is a submenu on the station's own menu, in the editor and on the track diagram, only
     * where there is a choice: the same train made too short to reach past the junction is not asked (FR-181).
     *
     * MUTATION: let `tailFacts` answer where `TailCrossedPrompt.wouldAsk` says no, and this fails.
     */
    @Test
    public void testTheTailIsAskedOnlyWhereThereIsAChoice() throws Exception
    {
        final String title = tailMenuTitle();

        assertTrue(offers(AutonomyPanel.menuOn(panel, square), title), "the editor's menu at " + square + " does not ask how"
            + " far back the tail of " + train.getName() + " reaches: no " + title);

        makeItTooShortToAsk();

        assertFalse(offers(AutonomyPanel.menuOn(panel, square), title), "the editor's menu asks how far back the tail of a"
            + " train reaches where there is only one answer");

        closeTheEditorForTheDiagram();

        assertFalse(offers(StationDoors.diagramMenu(ui, square), title), "the track diagram's menu asks how"
            + " far back the tail of a train reaches where there is only one answer");

        train.setTrainLength(LONG);

        assertTrue(offers(StationDoors.diagramMenu(ui, square), title), "the track diagram's menu at "
            + square + " does not ask how far back the tail reaches: no " + title);
    }

    /** Whether the menu itself, not a submenu of it, has an item saying this. */
    private static boolean offers(JPopupMenu menu, String text)
    {
        return Menus.direct(menu, text) != null;
    }

    /**
     * The train window's tail row, where the tail has a choice, ends in a Pick button in the application's button font,
     * Segoe UI Bold 12, as the Locomotive Settings button above it.
     *
     * MUTATION: give `train.tailPick` a Plain 13 font again in `TrainTab.addTailChoices`, and this fails.
     */
    @Test
    public void testTheTrainWindowsPickButtonWearsTheButtonFont() throws Exception
    {
        StationSettingsWindow window = StationDoors.openTrain(panel, square);

        assertEquals(StationDoors.part(window, PICK, AbstractButton.class).getFont(), UiStyle.BUTTON_FONT, "Pick is not Bold 12");
    }

    /**
     * On Station Settings' Train tab each answer of Tail lies stands on a line of its own, one under the other (Adam: "put
     * each radio button for 'tail lies' on its own line, so that wide station names don't further widen the window").
     *
     * MUTATION: lay `train.tail` out as a row again (`FlowLayout`) in `TrainTab`, and this fails.
     */
    @Test
    public void testEachTailAnswerStandsOnItsOwnLine() throws Exception
    {
        StationSettingsWindow window = StationDoors.openTrain(panel, square);

        List<java.awt.Point> at = new ArrayList<>();

        Components.run(() -> tailAnswers(window).forEach(answer -> at.add(answer.getLocation())));

        assertTrue(at.size() >= 3, "precondition: Tail lies has not two sensors and Not known: " + at);

        for (int i = 1; i < at.size(); i++)
        {
            assertEquals(at.get(i).x, at.get(0).x, "the answers of Tail lies do not start at one left edge: " + at);
            assertTrue(at.get(i).y > at.get(i - 1).y, "an answer of Tail lies is not on a line below the last: " + at);
        }
    }

    /** The answers of Tail lies on the Train tab. */
    private static List<JRadioButton> tailAnswers(StationSettingsWindow window)
    {
        return Components.all(Components.named(window, "train.tail", Container.class), JRadioButton.class, null);
    }

    /**
     * A station named at great length, among Tail lies' answers, leaves Station Settings as wide as it opened before
     * (FR-195): the Train tab takes the room the window has and asks for none.
     *
     * MUTATION: have `TrainTab` extend `JPanel`, which asks for its width, rather than `RoomyPanel`, and this fails.
     */
    @Test
    public void testALongStationNameDoesNotWidenTheWindow() throws Exception
    {
        StationSettingsWindow window = StationDoors.openTrain(panel, square);

        int before = Components.onTheEventThread(window::getWidth);

        StationDoors.close(window);

        TileKey named = session.getStationIndex().squareOf(choices().get(0).getFarthest());

        assertNotNull(named, "precondition: the first answer of Tail lies has no square to name");

        // Longer than the window is wide, so a tab that asked for its width would have to widen it
        String longName = "Upper Ballymacarrett Junction Carriage Sidings and Goods Yard (Northbound Loop), beside"
            + " the Lower Ballymacarrett Junction Carriage Sidings and Goods Yard (Southbound Loop)";

        window = StationDoors.open(panel, named);

        StationDoors.typeAndEnter(window, "station.name", longName);

        StationDoors.close(window);

        StationSettingsWindow shown = StationDoors.openTrain(panel, square);

        JRadioButton carrying = tailAnswers(shown).stream().filter(answer -> answer.getText().contains(longName)).findFirst()
            .orElse(null);

        assertNotNull(carrying, "precondition: no answer of Tail lies carries the long name");

        assertTrue(Components.onTheEventThread(() -> carrying.getPreferredSize().width) > before,
            "precondition: the long name is not wider than the window");

        assertEquals((int) Components.onTheEventThread(shown::getWidth), before, "a long station name widened the window");
    }

    /**
     * Choosing a sensor from the menu records the road from it, in the setup and on the running railway, and like the side
     * it came in by redraws the diagram once (FR-345).
     *
     * MUTATION: have `recordTailRoad` or `EditorTileMenus.setArrivedFrom` call `setupChanged`, and this fails.
     */
    @Test
    public void testChoosingASensorFromTheMenuRecordsItsRoad() throws Exception
    {
        TailCrossedPrompt.Choice farthest = farthestChoice();

        JMenuItem item = Menus.item(tailMenu(), farthest.getLabel());

        int[] redrawn = {0};
        Runnable redraw = AutonomyPanel.part(panel, "onDiagramChanged");

        panel.setOnDiagramChanged(() ->
        {
            redrawn[0]++;
            redraw.run();
        });

        Components.run(item::doClick);
        Components.drain(8);

        assertRecorded(farthest, "chosen from the menu");
        assertEquals(redrawn[0], 1, "the tail's road was not announced once");

        Components.run(() -> panel.buildArrivedFromMenu(square).getItem(0).doClick());
        Components.drain(8);

        assertEquals(redrawn[0], 2, "the side it came in by was not announced once");
    }

    /** Picking on the diagram: the sensors are outlined, and a click on one records its road. */
    @Test
    public void testClickingTheSensorOnTheDiagramRecordsItsRoad() throws Exception
    {
        pickFromTheMenu();

        TailCrossedPrompt.Choice target = clickOnTheOnlyRoad();

        assertNull(panel.tailPickFor(), "the click on an outlined sensor did not end the pick");

        assertRecorded(target, "clicked on the diagram");
    }

    /** A click anywhere else says so and stays armed; Escape lets go. */
    @Test
    public void testAClickElsewhereKeepsThePickArmed() throws Exception
    {
        pickFromTheMenu();

        String before = session.trains().getArrivedAlong(square);

        assertFalse(panel.tailPickSquares().contains(square), "precondition: the train's own square is outlined");

        click(square);

        assertEquals(panel.tailPickFor(), square,
            "a click on a square the tail cannot have crossed dropped the pick, so a near miss costs the whole menu");

        assertEquals(session.trains().getArrivedAlong(square), before, "a click on a square the tail cannot have crossed recorded a road");

        escape(panel);

        assertNull(panel.tailPickFor(), "Escape did not let go of the tail pick");

        assertTrue(panel.tailPickSquares().isEmpty(), "Escape left sensors outlined");
    }

    /**
     * Closing Station Settings ends the tail pick waiting about its square, by Done Editing or the close box, however
     * the pick began (its Train tab's Pick on the Diagram, or the square's menu): nothing waits for a click and no
     * sensor stays outlined (MT-959).
     *
     * MUTATION: drop the `endTailPick` call in `StationWindows.closed`, or have the Train tab's Pick on the Diagram
     * arm nothing, and this fails.
     */
    @Test
    public void testClosingStationSettingsEndsTheTailPick() throws Exception
    {
        for (String route : new String[] {"tab, Done Editing", "tab, close box", "menu, Done Editing"})
        {
            final StationSettingsWindow window = StationDoors.openTrain(panel, square);

            if (route.startsWith("menu")) pickFromTheMenu();
            else pressPick(window);

            assertNotNull(panel.tailPickFor(), route + ": precondition: the pick did not begin");

            List<TileKey> outlined = new ArrayList<>(panel.tailPickSquares());

            assertFalse(outlined.isEmpty(), route + ": precondition: the pick outlined no sensor");

            if (route.endsWith("close box"))
            {
                Components.run(() -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)));
            }
            else StationDoors.close(window);

            Components.drain(8);

            assertFalse(isShowing(window), route + ": precondition: the window stayed open");
            assertNull(panel.tailPickFor(), route + ": the pick still waits for a click after the window closed");
            assertEquals(stillOutlined(outlined), new ArrayList<TileKey>(), route + ": sensors stay outlined");
        }
    }

    /**
     * Station Settings steps off the diagram while the tail is picked from its Train tab, so the sensor to click is not
     * under it, and is back where it was once the click records the road, or Escape lets go (OB-486).
     *
     * MUTATION: drop `editor.tailPickFor() != null` from `StationWindows.followTheGuardPick`, and this fails.
     */
    @Test
    public void testStationSettingsStepsAsideWhileTheTailIsPicked() throws Exception
    {
        for (boolean escape : new boolean[] {false, true})
        {
            StationSettingsWindow window = StationDoors.openTrain(panel, square);

            assertTrue(isShowing(window), "precondition: the window is not up");

            pressPick(window);

            assertNotNull(panel.tailPickFor(), "precondition: the pick did not begin");
            assertFalse(isShowing(window), "Station Settings stays over the diagram while the tail is picked");

            if (escape) escape(panel);
            else clickOnTheOnlyRoad();

            assertNull(panel.tailPickFor(), "the pick did not end");
            assertTrue(isShowing(window), "Station Settings did not come back when the pick ended");

            StationDoors.close(window);
        }
    }

    /**
     * The pick scrolls its outlined sensors into view above the prompt floating over the diagram's bottom, however many
     * lines the prompt takes (two in German at the editor's opening size).
     *
     * MUTATION: drop the `onShowAboveTheNotice` call in `AutonomyEditorPanel.armTailPick`, and this fails.
     */
    @Test
    public void testThePickShowsItsSensorsAboveThePrompt() throws Exception
    {
        final StationSettingsWindow window = StationDoors.openTrain(panel, square);

        final JScrollPane scroll = EditorWindow.part(editor, "jScrollPane1");
        final JComponent prompt = EditorWindow.part(editor, "autonomyBanner");

        // Short, so the diagram scrolls under the prompt
        Components.run(() ->
        {
            editor.setSize(editor.getWidth(), 480);
            editor.validate();
        });

        pressPick(window);

        List<TileKey> outlined = new ArrayList<>(panel.tailPickSquares());

        pressPick(window);

        // The lowest outlined sensor at the diagram's bottom edge, where the prompt floats
        Components.run(() ->
        {
            int bottom = 0;

            for (TileKey each : outlined)
            {
                Rectangle at = placeOf(each, scroll.getViewport().getView());

                bottom = Math.max(bottom, at.y + at.height);
            }

            scroll.getViewport().setViewPosition(new java.awt.Point(scroll.getViewport().getViewPosition().x,
                Math.max(0, bottom - scroll.getViewport().getHeight())));
        });

        pressPick(window);

        List<String> hidden = Components.onTheEventThread(() ->
        {
            List<String> out = new ArrayList<>();
            Rectangle clear = new Rectangle(scroll.getViewport().getSize());

            if (prompt.isVisible()) clear.height -= prompt.getHeight();

            for (TileKey each : panel.tailPickSquares())
            {
                Rectangle at = placeOf(each, scroll.getViewport());

                if (!clear.contains(at)) out.add(each + " at " + at + " outside " + clear);
            }

            return out;
        });

        assertEquals(hidden, new ArrayList<String>(), "outlined sensors not in view above the prompt, view "
            + Components.onTheEventThread(() -> scroll.getViewport().getViewRect() + " of " + scroll.getViewport().getViewSize()));
    }

    /** Where the editor draws this square, in the coordinates of a component that holds the diagram. */
    private static Rectangle placeOf(TileKey drawn, Component in)
    {
        Component label = EditorWindow.square(editor, drawn.getX(), drawn.getY());

        return SwingUtilities.convertRectangle(label, new Rectangle(label.getSize()), in);
    }

    /**
     * Pick on the Diagram stays pressed in while the pick waits; pressing it again ends the pick and takes the outlines
     * down, and the window stays open (MT-959).
     *
     * MUTATION: have the button's press arm the pick again without asking `endTailPick` first, and this fails.
     */
    @Test
    public void testPickOnTheDiagramPressedAgainEndsThePick() throws Exception
    {
        StationSettingsWindow window = StationDoors.openTrain(panel, square);

        pressPick(window);

        assertTrue(StationDoors.on(window, PICK), "Pick on the Diagram is not pressed in while it waits");

        List<TileKey> outlined = new ArrayList<>(panel.tailPickSquares());

        pressPick(window);

        assertNull(panel.tailPickFor(), "pressing Pick on the Diagram again did not end the pick");
        assertEquals(stillOutlined(outlined), new ArrayList<TileKey>(), "pressing it again left sensors outlined");
        assertFalse(StationDoors.on(window, PICK), "the button stayed pressed in after the pick ended");
        assertTrue(isShowing(window), "pressing it again closed the window");
    }

    /**
     * From the track diagram's Station Settings, the Train tab's Pick on the Diagram hands the pick to the editor as
     * Closed while occupied's does (Adam: "yes, same flow for tail crossed"): the editor opens on the station with the tail
     * pick waiting, and the track diagram's window closes; a second press meanwhile says nothing.  During a run it
     * opens nothing and says why.
     *
     * MUTATION: have `AutonomyEditorPanel.armTailPick` only jump to the editor (`needsTheGrid`), or the Train tab's
     * press call `actAlone` rather than `pressPencil`, or drop `openTrainTab` from its hand-over, and this fails.
     */
    @Test
    public void testPickOnTheDiagramFromTheTrackDiagramGoesOnInTheEditor() throws Exception
    {
        final StationSettingsWindow window = openTheDiagramsTrainTab();

        duringARun(() ->
        {
            List<String> said = StationDoors.pressThoughGrayed(StationDoors.part(window, PICK, AbstractButton.class));

            Components.drain(8);

            assertTrue(said.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)),
                "Pick on the Diagram during a run did not say why: " + said);

            assertNoEditorIsOpen("the editor opened during a run");
        });

        assertTrue(Components.waitFor(() -> StationDoors.live(window, PICK), 10000),
            "Pick on the Diagram stayed gray after the run");

        // Pressed twice quickly: the second press, with the editor on its way, says nothing
        final AbstractButton pick = StationDoors.part(window, PICK, AbstractButton.class);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() ->
            {
                pick.doClick();
                pick.doClick();
            });

            awaitTheTailPickInTheEditor();

            assertEquals(answering.asked(), new ArrayList<String>(), "a second press during the hand-over said something");
        }

        assertFalse(Components.onTheEventThread(window::isDisplayable), "the track diagram's Station Settings stayed open");

        assertThePickEndsOnTheTrainTab();
    }

    /**
     * The track diagram's right-click menu offers the tail's Pick on the diagram... too, with the same hand-over: the
     * editor opens on the station with the tail pick waiting, the track diagram's Station Settings closes, and the menu
     * then offers nothing to press again.  During a run it opens nothing and says why.
     *
     * MUTATION: have `AutonomyEditorPanel.armTailPick` hand over without arming the pick (`panel.openStationSettings(target)`),
     * and this fails.
     */
    @Test
    public void testPickOnTheDiagramFromTheTrackDiagramsMenuGoesOnInTheEditor() throws Exception
    {
        final String title = tailMenuTitle();

        final StationSettingsWindow window = openTheDiagramsTrainTab();

        final JMenuItem tail = Menus.item(StationDoors.diagramMenu(ui, square), title);
        final JMenuItem pick = Menus.find((JMenu) tail, I18n.t("autosetup.ui.menuPickTailCrossed"));

        assertNotNull(pick, "the track diagram's menu does not offer picking the tail's sensor. Items: " + Menus.texts(tail));

        duringARun(() ->
        {
            List<String> said = StationDoors.pressAndAnswer(pick, message -> Answering.pressAt(0));

            assertTrue(said.contains(I18n.t(ControlHints.NO_EDITS_WHILE_RUNNING)),
                "Pick on the diagram during a run did not say why: " + said);

            assertNoEditorIsOpen("the editor opened during a run");
        });

        Components.press(pick);

        awaitTheTailPickInTheEditor();

        assertFalse(Components.onTheEventThread(window::isDisplayable), "the track diagram's Station Settings stayed open");

        assertNull(Menus.find(StationDoors.diagramMenu(ui, square), title), "with the editor open, the track diagram's menu"
            + " still offers the tail");

        assertThePickEndsOnTheTrainTab();
    }

    /** Opens Station Settings on its Train tab from the track diagram, by the right-click menu's item for the train. */
    private static StationSettingsWindow openTheDiagramsTrainTab() throws Exception
    {
        closeTheEditorForTheDiagram();

        // A bare dispose does not give Edit back as closing the editor does
        Components.run(() -> ui.editorWindows().setEditLayoutEnabled(true));

        Components.run(() -> ui.trainWindowItem(square).doClick());

        return StationDoors.showing(StationSettingsWindow.class);
    }

    /** Does this while Return Home runs, as the window marks it. */
    private static void duringARun(Components.Action work) throws Exception
    {
        Reflect.setRun(ui, "stagingFlowActive", true);

        try
        {
            work.run();
        }
        finally
        {
            Reflect.setRun(ui, "stagingFlowActive", false);
        }
    }

    private static void assertNoEditorIsOpen(String message)
    {
        assertFalse(Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()), message);
    }

    private static void awaitTheTailPickInTheEditor() throws Exception
    {
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> MainWindow.openEditor(ui) != null
            && square.equals(AutonomyEditorPanel.of(MainWindow.openEditor(ui)).tailPickFor())), 15000), "no tail pick waits in"
            + " an editor");

        Components.drain(8);
    }

    /** Ends the handed-over pick as Escape does: the editor's Station Settings is back on Train Placement. */
    private static void assertThePickEndsOnTheTrainTab() throws Exception
    {
        escape(AutonomyPanel.in(MainWindow.openEditor(ui)));

        Window back = StationDoors.showing(StationSettingsWindow.class);

        assertNotNull(back, "the editor's Station Settings did not come back when the pick ended");
        assertTrue(StationDoors.showsTheTrainTab(back), "the handed-over tail pick came back on the Settings tab");
    }

    /**
     * Escape in the editor (`putToolsDown`, what its Escape runs) ends the tail pick, and Station Settings, hidden
     * meanwhile, is back with its button up (MT-959, OB-486).
     */
    @Test
    public void testEscapeEndsThePick() throws Exception
    {
        StationSettingsWindow window = StationDoors.openTrain(panel, square);

        pressPick(window);

        List<TileKey> outlined = new ArrayList<>(panel.tailPickSquares());

        escape(panel);

        assertNull(panel.tailPickFor(), "Escape in the editor did not end the pick");
        assertEquals(stillOutlined(outlined), new ArrayList<TileKey>(), "Escape left sensors outlined");
        assertFalse(StationDoors.on(window, PICK), "the button stayed pressed in after Escape");
        assertTrue(isShowing(window), "Station Settings did not come back");

        Keys.press(window.getRootPane(), KeyEvent.VK_ESCAPE);
        Components.drain(8);

        assertFalse(isShowing(window), "with no pick waiting, Escape did not close the window");
    }

    /**
     * A road picked on the diagram from the Train tab stays when Station Settings closes afterward: ending the pick puts
     * nothing back (MT-959).
     *
     * MUTATION: have `StationWindows.closed` record Not Known for its square (`recordTailRoad(square, null)`), and this
     * fails.
     */
    @Test
    public void testClosingKeepsTheRoadAlreadyPicked() throws Exception
    {
        StationSettingsWindow window = StationDoors.openTrain(panel, square);

        pressPick(window);

        TailCrossedPrompt.Choice target = clickOnTheOnlyRoad();

        StationDoors.close(window);
        Components.drain(8);

        assertRecorded(target, "clicked on the diagram before Station Settings closed");
    }

    /** Presses the Train tab's Pick on the Diagram, as a click does, and waits for the window to read it back. */
    private static void pressPick(StationSettingsWindow window) throws Exception
    {
        StationDoors.press(window, PICK);
        Components.drain(8);

        if (panel.tailPickFor() != null) assertFalse(panel.tailPickSquares().isEmpty(), "the pick outlined no sensor");
    }

    /** Escape in the editor, by what the key runs (a right-click runs `cancelPendingGesture`). */
    private static void escape(AutonomyEditorPanel in) throws Exception
    {
        Components.run(in::putToolsDown);
        Components.drain(8);
    }

    private static boolean isShowing(Window window)
    {
        return Components.onTheEventThread(window::isShowing);
    }

    /** Which of these squares the editor still draws outlined. */
    private static List<TileKey> stillOutlined(List<TileKey> squares)
    {
        List<TileKey> out = new ArrayList<>(squares);

        Components.run(() -> out.removeIf(each -> !panel.isOutlined(each)));

        return out;
    }

    /**
     * Pasting a long train asks for the farthest sensor its tail crossed, and keeps the answer (the paste door).
     *
     * The real Control+V gesture, the questions answered through their test doors.  The answer is the farthest sensor
     * offered, so the road recorded is one no other answer would give.
     */
    @Test
    public void testPastingALongTrainAsksAndKeepsTheAnswer() throws Exception
    {
        final Point before = standing();

        assertNotNull(before, "precondition: the train is not standing anywhere");

        final String side = before.getArrivedFrom();
        final Side heading = session.facingOf(train.getName(), model.getAutoLayout());

        TailCrossedPrompt.Choice farthest = farthestChoice();

        closeTheEditorForTheDiagram();

        // OFF THE RAILWAY AND ON THE CLIPBOARD, which is what Control+X leaves behind.
        Components.run(() -> model.getAutoLayout().moveLocomotive(null, before.getName(), true));

        Components.drain(8);

        paste(side, heading, farthest.getFarthest().getName());

        Point after = standing();

        assertEquals(after.getArrivedFrom(), side, "precondition: the paste recorded a different side, so the"
            + " sensors offered are not the ones this claim answered from");

        assertEquals(session.trains().getArrivedAlong(square), StandingTrains.namesOfRoad(farthest.getRoad()),
            "a " + LONG + "-unit train pasted where its tail can have crossed a sensor past a junction was not asked"
            + " for the farthest one, or the answer " + farthest.getLabel() + " was not kept in the setup");

        TailCrossedPrompt.Choice onTheRailway = TailCrossedPrompt.recordedChoice(choices(), after.getArrivedAlong());

        assertNotNull(onTheRailway, "the answer reached the setup and not the train on the running railway");

        assertEquals(onTheRailway.getFarthest().getName(), farthest.getFarthest().getName(),
            "the train on the running railway follows a different road from the one answered");
    }

    /**
     * A paste that puts no question keeps the road the train has: the doors wrote "no road" whenever nothing was
     * chosen, so pasting a train back where it stands, or OK in its locomotive dialog, erased the road it drove in on.
     */
    @Test
    public void testAPasteThatAsksNothingKeepsTheRoad() throws Exception
    {
        TailCrossedPrompt.Choice farthest = recordARoadByPasting();

        makeItTooShortToAsk();

        pasteInPlace(TailCrossedPrompt.DISMISSED);

        assertEquals(session.trains().getArrivedAlong(square), StandingTrains.namesOfRoad(farthest.getRoad()),
            "the train was pasted back where it stands, nothing was asked, and the setup lost its road");

        assertEquals(StandingTrains.namesOfRoad(standing().getArrivedAlong()), StandingTrains.namesOfRoad(farthest.getRoad()),
            "the train was pasted back where it stands, nothing was asked, and the train on the running railway lost"
            + " its road or was given another (TLW-C3)");
    }

    /** Closing the question without an answer keeps the road the train has. */
    @Test
    public void testDismissingTheQuestionKeepsTheRoad() throws Exception
    {
        TailCrossedPrompt.Choice farthest = recordARoadByPasting();

        assertTrue(TailCrossedPrompt.wouldAsk(model.getAutoLayout(), standing(), standing().getArrivedFrom(), LONG),
            "precondition: the question is not put, so this claim would be about a paste that asks nothing (TLW-C3)");

        pasteInPlace(TailCrossedPrompt.DISMISSED);

        assertEquals(session.trains().getArrivedAlong(square), StandingTrains.namesOfRoad(farthest.getRoad()),
            "the question was closed without an answer, and the setup lost the road the train had");

        assertEquals(StandingTrains.namesOfRoad(standing().getArrivedAlong()), StandingTrains.namesOfRoad(farthest.getRoad()),
            "the question was closed without an answer, and the train on the running railway lost its road");
    }

    /**
     * A paste right after a run keeps the road the run left, though the setup has not caught up: a run writes its
     * arrival on the running railway only, and the doors decided keep-or-replace by reading the SETUP.
     */
    @Test
    public void testAPasteAfterARunKeepsTheRoadTheRunLeft() throws Exception
    {
        TailCrossedPrompt.Choice farthest = farthestChoice();

        // WHAT A RUN LEAVES: the side and road on the running Point, and a setup that has not been told.
        standing().setArrivedAlong(farthest.getRoad());

        session.trains().setArrivedAlong(square, null);
        session.setArrivedFrom(square, null);

        makeItTooShortToAsk();

        pasteInPlace(TailCrossedPrompt.DISMISSED);

        assertEquals(StandingTrains.namesOfRoad(standing().getArrivedAlong()), StandingTrains.namesOfRoad(farthest.getRoad()),
            "the train was pasted back where it stands after a run, nothing was asked, and the running railway lost the"
            + " road the run left - the door read the setup, which had not been told of the run");

        assertEquals(session.trains().getArrivedAlong(square), StandingTrains.namesOfRoad(farthest.getRoad()),
            "the train was pasted back where it stands after a run, nothing was asked, and the setup was not brought"
            + " into line with the road the run left");
    }

    /**
     * The arrival-side menu is not offered for a square no train is standing on: the item appears when the SETUP says a
     * locomotive is there, but it writes to a Point chosen by `pointOnTheLayout`, which falls back to ANY copy, so the
     * side went onto an empty Point nothing reads or saves.  Matches the method's javadoc: "a tail belongs to a train,
     * and a square with none has nothing to say".
     */
    @Test
    public void testTheArrivalSideIsNotOfferedForAnEmptySquare() throws Exception
    {
        assertNotNull(Components.onTheEventThread(() -> panel.buildArrivedFromMenu(square)),
            "precondition: the arrival-side menu is not offered even with a train standing there,"
            + " so this test cannot tell the two cases apart");

        // THE RUNNING RAILWAY LETS GO OF THE TRAIN and the setup keeps it: between assigning a locomotive and
        // placing one.
        for (String name : session.getStationIndex().pointNamesAt(square))
        {
            Point copy = model.getAutoLayout().getPoint(name);

            if (copy != null) copy.setLocomotive(null);
        }

        assertNotNull(session.trains().getLocomotiveNameAt(square),
            "precondition: the SETUP stopped naming a locomotive here too, so the two stores agree"
            + " and the case this is about no longer exists");

        assertNull(Components.onTheEventThread(() -> panel.buildArrivedFromMenu(square)),
            "the arrival-side menu was offered for a square with no train standing on it.  What it"
            + " writes goes onto an unoccupied Point, where nothing reads it and nothing saves it"
            + " (OP3-C7)");
    }

    // ---------------------------------------------------------------- the train and its tail

    /** The running Point the train stands on now - rebuilds replace it. */
    private static Point standing()
    {
        for (Point point : model.getAutoLayout().getPoints())
        {
            if (point.getCurrentLocomotive() == train) return point;
        }

        return null;
    }

    /** The sensors the long train's tail can have crossed, nearest first. */
    private static List<TailCrossedPrompt.Choice> choices()
    {
        Point point = standing();

        return TailCrossedPrompt.choicesFor(model.getAutoLayout(), point, point.getArrivedFrom(), LONG,
            session.stations()::baseNameOf);
    }

    /** The last of them, whose road no other answer would give. */
    private static TailCrossedPrompt.Choice farthestChoice()
    {
        List<TailCrossedPrompt.Choice> offered = choices();

        return offered.get(offered.size() - 1);
    }

    /** Makes the train one unit long, too short to reach past the junction. */
    private static void makeItTooShortToAsk()
    {
        train.setTrainLength(1);

        assertFalse(TailCrossedPrompt.wouldAsk(model.getAutoLayout(), standing(), standing().getArrivedFrom(), 1),
            "precondition: a train of one unit at " + square + " still has two roads back");
    }

    /** Copies the train and pastes it back onto the square it stands on, the tail question answered. */
    private static void pasteInPlace(String tailCrossed) throws Exception
    {
        closeTheEditorForTheDiagram();

        assertNotNull(standing(), "precondition: the train is not standing anywhere");

        paste(standing().getArrivedFrom(), session.facingOf(train.getName(), model.getAutoLayout()), tailCrossed);
    }

    /** Control+V over the square with the train on the clipboard, its questions answered. */
    private static void paste(String cameInBy, Side faces, String tailCrossed) throws Exception
    {
        MainWindow.answerThePlacement(cameInBy, faces, tailCrossed);

        MainWindow.setCutTrain(ui, train, null);

        Object handled = MainWindow.keyOver(ui, square, KeyEvent.VK_V, true);

        Components.drain(8);

        assertEquals(handled, Boolean.TRUE, "the diagram's paste door did not take Control+V: " + handled);
        assertNotNull(standing(), "precondition: the paste put the train nowhere");
    }

    /** Records the farthest sensor's road by pasting the train back in place and answering with it. */
    private static TailCrossedPrompt.Choice recordARoadByPasting() throws Exception
    {
        TailCrossedPrompt.Choice farthest = farthestChoice();

        pasteInPlace(farthest.getFarthest().getName());

        assertEquals(session.trains().getArrivedAlong(square), StandingTrains.namesOfRoad(farthest.getRoad()),
            "precondition: pasting the train back in place and answering " + farthest.getLabel() + " did not record its road");

        return farthest;
    }

    private static String tailMenuTitle()
    {
        return I18n.f("autosetup.ui.menuTailCrossedGroup", train.getName());
    }

    /** The "...'s Tail Reaches Back To..." submenu of the train's items (FR-181); fails where there is none. */
    private static JMenu tailMenu()
    {
        final JPopupMenu items = new JPopupMenu();

        Components.run(() -> panel.addFacingItems(items, square));

        JMenuItem tail = Menus.find(items, tailMenuTitle());

        assertNotNull(tail, "the menu of a train whose tail can have crossed a sensor past a junction does not ask how"
            + " far back it reaches: no " + tailMenuTitle() + " at " + square);

        return (JMenu) tail;
    }

    /** Begins the pick on the diagram from the square's menu. */
    private static void pickFromTheMenu() throws Exception
    {
        JMenuItem pick = Menus.find(tailMenu(), I18n.t("autosetup.ui.menuPickTailCrossed"));

        assertNotNull(pick, "precondition: the editor's menu does not offer picking the sensor on the diagram");

        Components.run(pick::doClick);

        Components.drain(8);

        assertEquals(panel.tailPickFor(), square, "picking on the diagram did not wait for a click about " + square);

        assertFalse(panel.tailPickSquares().isEmpty(), "picking on the diagram outlined no sensor");
    }

    /** A left click on a square of the editor's diagram. */
    private static void click(TileKey clicked) throws Exception
    {
        Components.run(() -> panel.tileClicked(clicked, null, false));

        Components.drain(8);
    }

    /** With a pick armed, clicks the outlined sensor reached by one road alone, so no list asks; its choice. */
    private static TailCrossedPrompt.Choice clickOnTheOnlyRoad() throws Exception
    {
        TailCrossedPrompt.Choice target = null;

        for (TailCrossedPrompt.Choice choice : choices())
        {
            TileKey at = squareOf(choice);

            if (at != null && panel.tailPickSquares().contains(at)
                && choices().stream().filter(other -> at.equals(squareOf(other))).count() == 1) target = choice;
        }

        assertNotNull(target, "precondition: no outlined sensor is reached by exactly one road, so a click would ask"
            + " again. Outlined: " + panel.tailPickSquares());

        click(squareOf(target));

        return target;
    }

    private static TileKey squareOf(TailCrossedPrompt.Choice choice)
    {
        return session.getStationIndex().squareOf(choice.getFarthest());
    }

    /** The setup and the train on the running railway both have the road from this sensor. */
    private static void assertRecorded(TailCrossedPrompt.Choice chosen, String how)
    {
        assertEquals(session.trains().getArrivedAlong(square), StandingTrains.namesOfRoad(chosen.getRoad()),
            chosen.getLabel() + " was " + how + ", and the setup does not hold the road from it");

        Point point = standing();

        assertNotNull(point, "the train is not standing anywhere after the rebuild");

        TailCrossedPrompt.Choice onTheRailway = TailCrossedPrompt.recordedChoice(choices(), point.getArrivedAlong());

        assertNotNull(onTheRailway, chosen.getLabel() + " was " + how + ", and after the rebuild the train on the"
            + " running railway has no road matching any choice: " + StandingTrains.namesOfRoad(point.getArrivedAlong()));

        assertEquals(onTheRailway.getFarthest().getName(), chosen.getFarthest().getName(),
            chosen.getLabel() + " was " + how + ", and the running railway follows a different road");
    }

    /** Closes the editor before the diagram's own doors, which refuse while an editor is open. */
    private static void closeTheEditorForTheDiagram() throws Exception
    {
        Components.run(editor::dispose);

        Components.drain(8);
    }
}
