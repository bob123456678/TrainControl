package ui;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.DiskState;
import support.Display;
import support.EditorWindow;
import support.Keys;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.PageWindow;
import support.Questions;
import support.Railway;
import support.Reflect;
import support.Settle;
import support.StationDoors;
import static support.StandingTrain.squareNamed;

/**
 * The track diagram's right-click Place, and Control+X then Control+V, keep a train's heading, on the frozen copy of
 * Adam's railway with its bars as he left them, so BottomMainA takes no arrivals from the east.
 *
 * His own 75 407 DB, made the active locomotive the way the window makes one; read back where the steps read it: the
 * diagram's *... Is Facing* menu, and the autonomy editor's Why Not Moving?.  MT-581 is BottomMainB, which holds both
 * headings; MT-585 and MT-498 are BottomMainA facing west, the way no train may arrive there.
 *
 * @author Adam
 */
public class testThePlaceDoorsKeepTheHeading
{
    private static final String HIS_TRAIN = "75 407 DB";

    private static Railway opened;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Locomotive train;
    private static int trainLength;

    private static TileKey mainA;
    private static TileKey mainB;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the diagram's doors belong to a window, and a window needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        opened = Railway.open("live-snapshot");

        model = opened.model;
        ui = opened.ui;

        session = opened.session();

        if (session == null) throw new AssertionError("no autonomy setup on this railway");

        assertNotNull(railway(), "the frozen railway built no autonomy layout");

        train = model.getLocByName(HIS_TRAIN);

        assertNotNull(train, "precondition: this data has no " + HIS_TRAIN + ", the train the steps use");

        trainLength = train.getTrainLength();

        mainA = squareNamed(session, "BottomMainA");
        mainB = squareNamed(session, "BottomMainB");

        nothingStanding();

        answerThePlacement(null, null);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MainWindow.answerThePlacement(null, null, null);

        if (opened != null) opened.close();
    }

    /**
     * The active locomotive, as the window makes one, checked before every claim.  Set, never toggled:
     * `mapLocToCurrentButton` takes a train OFF a button that already holds it.
     */
    @BeforeMethod
    public static void hisTrainIsActive() throws Exception
    {
        makeActive(HIS_TRAIN);
    }

    private static void makeActive(String name) throws Exception
    {
        final Locomotive loc = model.getLocByName(name);

        Components.drain(1);

        if (ui.getActiveLoc() != loc) ui.mapLocToCurrentButton(name);

        assertTrue(Components.waitFor(() -> ui.getActiveLoc() == loc, 10000), "precondition: " + name + " could not be made"
            + " the active locomotive");
    }

    /**
     * Nothing left open for the next claim, as a claim that fails with a question up leaves it modal on the screen; and
     * every question a placement asks answered again as the steps answer it.
     */
    @AfterMethod(alwaysRun = true)
    public static void leaveNothingOpen() throws Exception
    {
        if (ui == null) return;

        answerThePlacement(null, null);

        Questions.closeAll();

        for (LayoutEditor editor : EditorWindow.editors()) EditorWindow.closeAnsweringYes(ui, editor);

        train.setTrainLength(trainLength);
    }

    /** Answers the side a train came in by and the way it faces, null to be asked; where its tail lies is not said (Cancel). */
    private static void answerThePlacement(String cameInBy, Side faces)
    {
        MainWindow.answerThePlacement(cameInBy, faces, TailCrossedPrompt.DISMISSED);
    }

    /**
     * BottomMainB holds both headings, and the right-click Place puts the active train there facing the way it faced,
     * three times over from each heading, placed back between (MT-581).
     *
     * MUTATION: have the right-click Place choose a copy that is not the heading's, and this fails.
     */
    @Test
    public void testTheRightClickPlaceAtBottomMainBKeepsTheHeading() throws Exception
    {
        Map<String, Side> atB = placeableCopiesOf(mainB);

        assertTrue(atB.containsValue(Side.E) && atB.containsValue(Side.W), "precondition: BottomMainB does not hold both"
            + " headings, as MT-581 says it does: " + atB);

        TileKey origin = aStationHoldingBothHeadings();

        assertNotNull(origin, "precondition: the frozen railway has no other station holding both headings to start from");

        for (Side heading : new Side[] {Side.E, Side.W})
        {
            // STEP 1: standing on a station, facing the way noted.
            standOn(origin, heading);

            assertEquals(facingShown(origin), heading, "precondition: at " + name(origin) + " the Facing item does not"
                + " say what the train stands on");

            for (int round = 1; round <= 3; round++)
            {
                // STEPS 2 AND 3.
                placeByRightClick(mainB);

                assertEquals(facingShown(mainB), heading, "placed on BottomMainB by the right-click Place, a train facing "
                    + heading + " faces " + facingShown(mainB) + " (MT-581, time " + round + ")");

                // STEP 4: back where it came from, facing the way noted.
                placeByRightClick(origin);

                if (facingShown(origin) != heading) turnTo(origin, heading);

                assertEquals(facingShown(origin), heading, "precondition: the train could not be turned back to face "
                    + heading + " at " + name(origin));
            }
        }
    }

    /**
     * At BottomMainA, which takes no arrivals from the east, the right-click Place keeps a train facing west, and Why
     * Not Moving? says trains may not arrive there facing that way, so autonomy will not start it there (MT-585).
     *
     * MUTATION: let the right-click Place choose among the copies trains may arrive at only, and this fails.
     */
    @Test
    public void testTheRightClickPlaceAtBottomMainAKeepsWest() throws Exception
    {
        // STEP 1: on BottomMainB, turned to face west through its Facing menu.
        standOn(mainB, Side.E);

        turnTo(mainB, Side.W);

        assertEquals(facingShown(mainB), Side.W, "precondition: the Facing menu did not turn the train west at"
            + " BottomMainB");

        // STEP 2.
        placeByRightClick(mainA);

        // STEP 3.
        assertEquals(facingShown(mainA), Side.W, "placed on BottomMainA by the right-click Place, a train facing west"
            + " faces " + facingShown(mainA) + " (MT-585)");

        String said = whyNotMoving(mainA);

        // Spaces as the hint line reads them: the report is HTML, and the reader folds runs of spaces into one.
        String expected = I18n.f("autolayout.why.startFacingBarred", "BottomMainA",
            I18n.t("autosetup.ui.menuArrivalsGroup")).replaceAll("\\s+", " ");

        assertTrue(said.contains(expected), "Why Not Moving? for the train facing west at BottomMainA does not say trains"
            + " may not arrive there facing that way (MT-585): " + said);
    }

    /**
     * A train facing west at BottomMainA is still facing west there after Control+X and Control+V (MT-498).
     *
     * MUTATION: have the paste choose among the copies trains may arrive at only, and this fails; so when `takeOff` keeps no facing.
     */
    @Test
    public void testACutAndPasteAtBottomMainAKeepsWest() throws Exception
    {
        // STEP 1: at BottomMainA, facing west.
        standOn(mainA, Side.W);

        assertEquals(facingShown(mainA), Side.W, "precondition: the train does not face west at BottomMainA");

        // STEP 2: Control+X over it.
        assertEquals(gesture(mainA, KeyEvent.VK_X), Boolean.TRUE, "Control+X over BottomMainA was not taken");

        assertNull(railway().getLocomotiveLocation(train), "Control+X left the train on the railway, so this is not a cut");
        assertEquals(MainWindow.cutFacing(ui), Side.W, "the way it faced as it was cut was not kept (MT-368)");

        // STEP 3: Control+V over BottomMainA.
        assertEquals(gesture(mainA, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainA was not taken");

        assertNotNull(railway().getLocomotiveLocation(train), "the paste put the train nowhere");

        assertEquals(facingShown(mainA), Side.W, "a train cut facing west at BottomMainA and pasted back faces "
            + facingShown(mainA) + " (MT-498)");
    }

    /**
     * Control+X again over the square it emptied, as a held key repeats it, or Delete there changes nothing: Control+V
     * puts down the train cut, facing as it did, and not the selected locomotive (OB-639).
     *
     * MUTATION: in `DiagramTrainKeys.takeOff`, take out the `!byMenu && point.getCurrentLocomotive() == null` return.
     */
    @Test
    public void testARepeatedCutKeepsTheTrainCut() throws Exception
    {
        standOn(mainA, Side.W);

        String selected = anotherTrain();

        makeActive(selected);

        for (int press = 1; press <= 3; press++)
        {
            assertEquals(gesture(mainA, KeyEvent.VK_X), Boolean.TRUE, "Control+X number " + press + " was not taken");
        }

        assertEquals(MainWindow.keyOver(ui, mainA, KeyEvent.VK_DELETE, false), Boolean.TRUE, "Delete was not taken");

        assertNull(railway().getLocomotiveLocation(train), "precondition: Control+X left the train on the railway");

        assertEquals(gesture(mainA, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainA was not taken");

        assertNull(railway().getLocomotiveLocation(model.getLocByName(selected)), "Control+V put down " + selected
            + ", the selected locomotive, not the train cut");
        assertTrue(standsOn(mainA), "Control+V did not put the cut train back");
        assertEquals(facingShown(mainA), Side.W, "the cut train came back facing another way");
    }

    /**
     * A locomotive named `<html>...` is shown by that name, not drawn as HTML: by the heading, its card, the diagram's
     * caption, the timetable, the locomotive list and the menus (OB-651).
     *
     * MUTATION: leave out the property in `UiStyle.plain`, or in `StationCaption.setText`.
     */
    @Test
    public void testANameThatLooksLikeHtmlIsShownAsItIs() throws Exception
    {
        final String name = "<html>Big";

        model.newMM2Locomotive(name, 65);

        try
        {
            makeActive(name);
            nothingStanding();

            Components.run(() ->
            {
                // Facing east, whose arrow comes after the name
                for (Map.Entry<String, Side> copy : placeableCopiesOf(mainB).entrySet())
                {
                    if (copy.getValue() == Side.E) railway().moveLocomotive(name, copy.getKey(), false, true);
                }

                ui.updateVisiblePoints();
                ui.repaintAutoLocList(false);
                ui.getLocSelector().refreshLocSelectorList();
            });

            // The heading, the card, the caption and the list each have it, some a moment later
            assertTrue(Components.waitFor(() -> showing(name, JLabel.class).size() >= 4, 20000), "precondition: shown only by "
                + showing(name, JLabel.class));

            final JPopupMenu menu = rightClick(mainB);

            List<JComponent> all = new ArrayList<>(showing(name, JComponent.class));

            all.addAll(Components.all(menu, JMenuItem.class, item -> item.getText().contains(name)));

            assertTrue(all.stream().anyMatch(each -> each instanceof JMenuItem), "precondition: no item names it");

            for (JComponent each : all)
            {
                assertNull(each.getClientProperty(BasicHTML.propertyKey), "drawn as HTML: " + each);
            }

            JTable timetable = (JTable) MainWindow.control(ui, "timetable");
            JLabel cell = (JLabel) timetable.getDefaultRenderer(Object.class)
                .getTableCellRendererComponent(timetable, name, false, false, 0, 0);

            assertNull(cell.getClientProperty(BasicHTML.propertyKey), "the timetable draws HTML");
        }
        finally
        {
            Mouse.closeMenus();
            nothingStanding();
            makeActive(HIS_TRAIN);
            model.deleteLoc(name);
        }
    }

    /** The labels and buttons of every window whose text has this. */
    private static <T extends JComponent> List<T> showing(String name, Class<T> type)
    {
        List<T> out = new ArrayList<>();

        for (Window window : Window.getWindows()) out.addAll(Components.all(window, type, each -> says(each).contains(name)));

        return out;
    }

    private static String says(JComponent each)
    {
        return String.valueOf(each instanceof JLabel ? ((JLabel) each).getText()
            : each instanceof AbstractButton ? ((AbstractButton) each).getText() : "");
    }

    /**
     * Placed from the autonomy editor's Station Settings Train tab, the train records the side it came in by and is
     * asked where its tail lies: the list, hung off the window that asked, in front of the editor, and choosing
     * TunnelPre answers it (MT-575).  His 75 407 DB with a length of 5, on Tunnel, whose one way in is from the north.
     *
     * MUTATION: drop `askWhereTheTailIsOnceBuilt` from `AutonomyEditorPanel.placeLocomotive`, and no question comes and
     * this fails.
     */
    @Test(timeOut = 180000)
    public void testFromTheEditorTheTailQuestionIsTheListInFrontOfIt() throws Exception
    {
        final TileKey tunnel = squareNamed(session, "Tunnel");

        // STEP 1: a length of 5, and nothing standing on the railway
        train.setTrainLength(5);

        nothingStanding();

        // THE QUESTION ASKED FOR REAL: this class answers it "Not known" for the other claims.
        TailCrossedPrompt.answerForTests(null);

        final AutonomyEditorPanel panel = AutonomyPanel.in(openTheEditorOn(tunnel.getPage()));

        // STATION SETTINGS' TRAIN TAB ON TUNNEL, and his train, standing nowhere, chosen behind its last row.
        final StationSettingsWindow window = StationDoors.openTrain(panel, tunnel);

        assertNotNull(window, "the editor opened no Station Settings Train tab on Tunnel");

        SwingUtilities.invokeLater(() -> StationDoors.part(window, "train.train", JComboBox.class)
            .setSelectedItem(I18n.t("autosetup.ui.trainsForAnother")));
        StationDoors.answerThePicker(HIS_TRAIN);

        // THE QUESTION: the list, in front of the editor, hung off Station Settings.
        final JDialog question = awaitDialog(I18n.t("autolayout.ui.askArrivalSideTitle"));

        assertEquals(MainWindow.sensorsLitForTheTail(), Collections.emptySet(), "with the editor open the tail question was"
            + " put on the main window's diagram, which the editor covers (MT-575)");

        assertEquals(question.getOwner(), window, "the tail question's list does not hang off the Station Settings that"
            + " asked: its owner is " + question.getOwner());

        assertEquals(session.getArrivedFrom(tunnel), "N", "the placement recorded no arrival side, or the wrong one");

        // TUNNELPRE, CHOSEN IN IT.
        final JList<?> list = Components.inside(question.getContentPane(), JList.class);

        assertNotNull(list, "the tail question has no list");

        StationDoors.choosingRows(row -> row.contains("TunnelPre"));

        assertTrue(Components.onTheEventThread(list::getSelectedIndex) >= 0,
            "the tail question's list does not offer TunnelPre");

        SwingUtilities.invokeLater(() -> Questions.pane(question).setValue(I18n.t("ui.ok")));

        Components.waitFor(() -> !question.isShowing(), 10000);
        Components.settle();

        // ANSWERED: the train stands on Tunnel with TunnelPre's road behind it.
        Point standing = railway().getLocomotiveLocation(train);

        assertNotNull(standing, "Station Settings' Train tab put the train nowhere");

        assertEquals(standing.getArrivedFrom(), "N", "the railway's copy holds no arrival side, or the wrong one");

        TailCrossedPrompt.Choice tunnelPre = TailCrossedPrompt.choicesFor(railway(), standing, "N", 5, null).stream()
            .filter(choice -> choice.getFarthest().getName().startsWith("TunnelPre")).findFirst().orElse(null);

        assertNotNull(tunnelPre, "precondition: a five-unit train at Tunnel from the north is not offered TunnelPre");

        assertEquals(named(standing.getArrivedAlong()), named(tunnelPre.getRoad()), "choosing TunnelPre in the list did"
            + " not give the train at Tunnel TunnelPre's road (MT-575)");
    }

    /**
     * The tail question waits on the track diagram with the whole program live: an edit made meanwhile in the autonomy
     * editor is still unsaved once a lit sensor is clicked, and the railway is not rebuilt with it (FR-345).
     *
     * MUTATION: in `AutonomyEditorPanel.askWhereTheTailIsOnceBuilt`, ask through `pressedFrom`, and this fails.
     */
    @Test(timeOut = 200000)
    public void testAnEditMadeWhileTheTailQuestionWaitsStaysUnsaved() throws Exception
    {
        assertAnEditStaysUnsavedWhileTheTailWaits(false);
    }

    /**
     * The same where the tail question waits inside another press's gesture: Closed While Occupied's red X, pressed before the
     * placement was finished and answered No (FR-345).
     *
     * MUTATION: in `AutonomyEditorPanel.gesture`, announce whether an editor is open or not, and this fails.
     */
    @Test(timeOut = 200000)
    public void testAnEditMadeWhileTheTailQuestionWaitsUnderAPressStaysUnsaved() throws Exception
    {
        assertAnEditStaysUnsavedWhileTheTailWaits(true);
    }

    private static void assertAnEditStaysUnsavedWhileTheTailWaits(boolean underAPress) throws Exception
    {
        final TileKey tunnel = squareNamed(session, "Tunnel");
        final JSONObject asFound = Components.onTheEventThread(() -> session.edits().snapshotSetup());

        try
        {
            train.setTrainLength(5);

            Components.run(() ->
            {
                session.trains().clearEveryPlacement();
                session.stations().setBlockingPoints(tunnel, Collections.singletonList(mainB));
                session.save();
            });

            nothingStanding();
            TailCrossedPrompt.answerForTests(null);

            Components.onTheEventThread(() -> ui.stationSettingsItem(tunnel));

            final AutonomyEditorPanel diagram = Reflect.liveSetupPanel(ui);
            final StationSettingsWindow window = StationDoors.openTrain(diagram, tunnel);

            if (underAPress) placeUnderTheRedX(diagram, window, tunnel);
            else StationDoors.pickTrain(window, HIS_TRAIN);

            assertEquals(AutonomyPanel.inGesture(diagram), underAPress, "precondition");

            final Set<TileKey> lit = MainWindow.sensorsLitForTheTail();

            assertFalse(lit.isEmpty(), "precondition: no tail question waits on the diagram");

            SwingUtilities.invokeLater(() -> ui.openAutonomyEditor(tunnel));
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(ui.editorWindows()::isLayoutEditorOpen), 60000),
                "precondition: no editor opened");
            Components.settle();
            Components.onTheEventThread(() -> session.stations().setPointNumber(mainA, "priority", 77, 0));

            final int edits = session.changesSoFar();
            final Layout built = railway();
            final Map<String, String> saved = DiskState.setup(opened.sandbox.getFolder());

            clickOneOf(lit);
            Components.settle();

            assertEquals(session.changesSoFar(), edits, "precondition: the late answer was written");
            assertEquals(DiskState.setup(opened.sandbox.getFolder()), saved, "the answer saved the editor's edit");
            assertTrue(session.isDirty(), "the editor's edit is no longer marked unsaved");
            assertSame(railway(), built, "the answer rebuilt the railway with the editor's edit");
        }
        finally
        {
            leaveNothingOpen();
            putBack(asFound);
        }
    }

    /** Presses Closed While Occupied's red X as his train is placed, and answers it No once the tail question waits on top. */
    private static void placeUnderTheRedX(AutonomyEditorPanel diagram, StationSettingsWindow window, TileKey square)
    {
        try (Answering answering = Answering.start(message ->
        {
            Components.waitFor(() -> !MainWindow.sensorsLitForTheTail().isEmpty(), 20000);

            return Answering.pressAt(1);
        }))
        {
            Components.run(() ->
            {
                Components.press(StationDoors.part(window, "station.unavailableReset", AbstractButton.class));

                AutonomyPanel.placeFromAPress(diagram, window, square, HIS_TRAIN);
            });

            Components.waitFor(() -> !MainWindow.sensorsLitForTheTail().isEmpty(), 30000);
            Components.settle();
        }
    }

    /** Clicks each picture of each lit sensor, as a square may have a picture off the screen too, until one answers. */
    private static void clickOneOf(Set<TileKey> lit)
    {
        for (TileKey square : lit)
        {
            for (JLabel sensor : ui.getDiagramTileRegistry().labelsFor(square))
            {
                Mouse.click(sensor);

                if (Components.waitFor(() -> MainWindow.sensorsLitForTheTail().isEmpty(), 1000)) return;
            }
        }

        fail("precondition: no click answered the question");
    }

    /**
     * With the autonomy editor open but minimized, the tail question's list belongs to the main window, where it can be
     * seen: on Windows a window owned by a minimized frame is hidden, so the question would be a modal nobody could
     * see.
     *
     * NO DOOR REACHES THIS TODAY (every main-window door that asks the question refuses while an editor is open, and
     * the editor's own door cannot be used while minimized), so this pins the owner rule itself, asked as a door would
     * ask it, against the day a door does reach it.
     *
     * MUTATION: hang the list from any editor that is open, and this fails.
     */
    @Test
    public void testWithTheEditorMinimisedTheTailQuestionBelongsToTheMainWindow() throws Exception
    {
        train.setTrainLength(5);

        // NO EDITOR LEFT FROM THE CLAIM BEFORE: closing one finishes after the window has gone.
        Components.waitFor(() -> !ui.editorWindows().isLayoutEditorOpen()
            && ui.editorWindows().whyLayoutCannotBeEdited() == null, 20000);

        assertFalse(ui.editorWindows().isLayoutEditorOpen(), "precondition: an editor from the claim before is still open");

        assertNull(ui.editorWindows().whyLayoutCannotBeEdited(), "precondition: the layout cannot be edited: "
            + ui.editorWindows().whyLayoutCannotBeEdited());

        PageWindow.minimize(openTheEditorOn(squareNamed(session, "Tunnel").getPage()), true);

        // HIS TRAIN ON TUNNEL FROM THE NORTH, and the question asked as the main window's doors ask it.
        nothingStanding();

        final Point tunnel = railway().getPoint("Tunnel (southbound)");

        Components.run(() -> railway().moveLocomotive(HIS_TRAIN, tunnel.getName(), false));

        assertTrue(tunnel.getCurrentLocomotive() == train, "precondition: " + HIS_TRAIN + " could not be stood on Tunnel");

        TailCrossedPrompt.answerForTests(null);

        SwingUtilities.invokeLater(() -> TailCrossedPrompt.askAfterPlacement(railway(), tunnel, "N", 5, HIS_TRAIN, ui,
            null, null));

        final JDialog[] question = new JDialog[1];

        try
        {
            assertTrue(Components.waitFor(() -> (question[0] = shownOrHidden(I18n.t("autolayout.ui.askArrivalSideTitle")))
                != null, 15000), "precondition: no tail question was asked for " + HIS_TRAIN + " at Tunnel from the north: "
                + showing());

            assertEquals(question[0].getOwner(), ui, "with the editor minimised, the tail question's list belongs to "
                + question[0].getOwner() + " - hidden with a minimised editor, a modal nobody can see (RLA-C4)");
        }
        finally
        {
            // Hidden with the editor, it is past `leaveNothingOpen`
            if (question[0] != null) Components.run(question[0]::dispose);
        }
    }

    /** The dialog of this title, showing or not: one hung from a minimized window is hidden with it. */
    private static JDialog shownOrHidden(String title)
    {
        for (Window window : Window.getWindows())
        {
            if (window instanceof JDialog && window.isVisible() && title.equals(((JDialog) window).getTitle()))
            {
                return (JDialog) window;
            }
        }

        return null;
    }

    /**
     * The track diagram's right-click Place and Control+V at every station of the frozen railway, from no square and
     * from a square facing each way (FR-331).  The right-click Place keeps the heading: it stands the train on the
     * heading's copy where the square can be left that way, else on its one way out, else on the first copy it can be
     * sent on from, records that copy's facing and never asks the facing.  Control+V records the walk's heading where
     * the square holds it, and asks the facing exactly at a square trains may turn at that holds two.  Both ask the
     * tail only where `wouldAsk` says, place the train in the setup and save it.
     *
     * MUTATION: have the right-click Place take the walk's heading, or the paste keep the heading, and this fails.
     */
    @Test
    public void testEveryDiagramPlacementDoorLandsWhereItDid() throws Exception
    {
        TileKey origin = aStationHoldingBothHeadings();

        assertNotNull(origin, "precondition: the frozen railway has no station holding both headings to start from");

        List<String> wrong = new ArrayList<>();
        int placed = 0;

        for (TileKey square : stations())
        {
            if (square.equals(origin)) continue;

            for (Side from : new Side[] {null, Side.E, Side.W})
            {
                for (boolean paste : new boolean[] {false, true})
                {
                    String result = placeOnce(square, origin, from, paste);

                    if (result != null) placed++;

                    if (result != null && !result.isEmpty()) wrong.add(result);
                }
            }
        }

        assertTrue(placed > 20, "precondition: only " + placed + " placements were offered on the frozen railway");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + placed + " placements left something else: " + wrong);
    }

    /**
     * Remove on the right-click menu, Delete and Control+X take the train off the railway and the setup, and save it
     * (FR-331); Control+X keeps it for Control+V, which puts it back facing the way it was cut, and Delete keeps none.
     *
     * MUTATION: drop the save from the shared take-off, or let Control+X forget the train, and this fails; so when Delete
     * leaves the one cut before it held.
     */
    @Test
    public void testEveryDiagramTakeOffDoorEmptiesTheSquareAndSaves() throws Exception
    {
        for (String door : new String[] {"Remove", "Control+X", "Delete", "Control+X"})
        {
            standOnMainBInTheSetupToo();

            if ("Remove".equals(door))
            {
                choose(mainB, I18n.f("layout.ui.menuRemoveLocomotive", HIS_TRAIN));
            }
            else
            {
                assertEquals(MainWindow.keyOver(ui, mainB, "Delete".equals(door) ? KeyEvent.VK_DELETE : KeyEvent.VK_X,
                    !"Delete".equals(door)), Boolean.TRUE, door + " over BottomMainB was not taken");

                Components.drain(1);

                assertSame(MainWindow.cutTrain(ui), "Delete".equals(door) ? null : train, "on the clipboard after " + door);
            }

            assertTakenOffMainB(door);
        }

        // BottomMainB is one trains may turn at: the paste asks, answered as it was cut
        answerThePlacement("N", Side.W);

        assertEquals(gesture(mainB, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainB was not taken");

        assertTrue(standsOn(mainB), "Control+V did not put back the train Control+X took");

        assertEquals(facingShown(mainB), Side.W, "the train Control+X took facing west came back facing "
            + facingShown(mainB));
    }

    /** His train on BottomMainB facing west, on the railway and in the saved setup. */
    private static void standOnMainBInTheSetupToo() throws Exception
    {
        standOn(mainB, Side.W);

        Components.run(() -> session.trains().placeLocomotive(mainB, HIS_TRAIN));

        session.save();
    }

    private static void assertTakenOffMainB(String door) throws Exception
    {
        assertNull(railway().getLocomotiveLocation(train), door + " left the train on the railway");

        assertNull(session.trains().getLocomotiveNameAt(mainB), door + " left the train on BottomMainB in the setup");

        assertNull(onDisk().trains().getLocomotiveNameAt(mainB), door + " did not save the setup without the train");
    }

    /**
     * With no heading to keep, the right-click Place stands the train on the first copy it can leave and be sent on
     * from, not on the copy the label speaks for where that one has no way out (FR-331).
     *
     * MUTATION: in `place`, keep `point` where no copy faces the heading (no `firstToSendFrom`), and this fails.
     */
    @Test
    public void testWithNoHeadingTheRightClickPlaceGoesWhereItCanBeSentOn() throws Exception
    {
        final JSONObject asFound = session.edits().snapshotSetup();
        final TileKey rampDown = squareNamed(session, "RampDown");

        try
        {
            Components.run(() ->
            {
                lift();

                for (TileKey square : stations())
                {
                    if (HIS_TRAIN.equals(session.trains().getLocomotiveNameAt(square))) session.trains().placeLocomotive(square, null);
                }
            });

            noWayOutOf("RampDown (southbound)");

            assertNull(session.facingOf(HIS_TRAIN, railway()), "precondition: " + HIS_TRAIN + " still has a heading");

            assertTrue(session.trains().departableFacingsFor(rampDown, railway()).values().containsAll(
                Arrays.asList(Side.N, Side.S)), "precondition: RampDown cannot be left both ways");

            answerThePlacement("N", null);

            placeByRightClick(rampDown);

            assertEquals(railway().getLocomotiveLocation(train).getName(), "RampDown (southbound, reverse)",
                "the right-click Place stood a train with no heading on a copy of RampDown other than the first it"
                + " can leave and be sent on from");
        }
        finally
        {
            putBack(asFound);
        }
    }

    /**
     * Where no copy can be left, the right-click Place stands the train on the copy the build would, not on the one
     * the label speaks for, here the turning copy another train stands on (OB-350).
     *
     * MUTATION: in `place`, replace `copyWithNoFacing` by null, and this fails.
     */
    @Test
    public void testWithNoWayOutTheRightClickPlaceUsesTheBuildsCopy() throws Exception
    {
        final JSONObject asFound = session.edits().snapshotSetup();
        final String turning = "BottomMainB (eastbound, reverse)";

        try
        {
            Components.run(() ->
            {
                lift();

                railway().moveLocomotive(anotherTrain(), turning, false, true);
            });

            noWayOutOf("BottomMainB (eastbound)", turning);

            assertFalse(session.canDepartFrom(railway(), mainB), "precondition: BottomMainB can still be left");

            assertEquals(Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(mainB)).getName(),
                turning, "precondition: BottomMainB's label does not speak for its turning copy");

            answerThePlacement("N", null);

            placeByRightClick(mainB);

            assertEquals(railway().getLocomotiveLocation(train).getName(), "BottomMainB (eastbound)",
                "the right-click Place on BottomMainB, which no copy can leave, did not use the build's copy");
        }
        finally
        {
            putBack(asFound);
        }
    }

    /**
     * The right-click Place and Remove of another train, its drop in the autonomy editor and its Delete leave the train
     * Control+X took on the clipboard, so Control+V puts the cut train back rather than the active one (FR-331), and
     * empties it.  A cut train put elsewhere since is let go of by a Delete (OB-842).
     *
     * MUTATION: have the menu's Place clear the clipboard, or its Remove fill it as Delete does, and this fails; so when
     * `dropByPaste` does not put back what was held, `place` leaves it held, or `takeOff` empties it for a Delete whatever
     * train it holds, or never.
     */
    @Test
    public void testTheMenuLeavesTheCutTrainOnTheClipboard() throws Exception
    {
        final String other = anotherTrain();

        standOn(mainB, Side.W);

        assertEquals(gesture(mainB, KeyEvent.VK_X), Boolean.TRUE, "Control+X over BottomMainB was not taken");

        makeActive(other);

        answerThePlacement("N", Side.W);

        choose(mainA, I18n.f("layout.ui.menuPlaceLocomotive", other));

        assertNotNull(railway().getLocomotiveLocation(model.getLocByName(other)), "precondition: " + other
            + " was not placed on BottomMainA");

        choose(mainA, I18n.f("layout.ui.menuRemoveLocomotive", other));

        assertTrue(Components.onTheEventThread(() -> ui.diagramLocGestures().dropByPaste(model.getLocByName(other), mainA)),
            "precondition: " + other + " was not dropped on BottomMainA");
        deleteFromMainA(other);

        assertEquals(gesture(mainB, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainB was not taken");

        assertTrue(standsOn(mainB), "Control+V put " + railway().getPoint("BottomMainB (eastbound)")
            .getCurrentLocomotive() + " on BottomMainB, not the train Control+X took, after the right-click menu"
            + " placed and removed " + other + " and Delete took it off");
        assertNull(MainWindow.cutTrain(ui), "the train pasted is still on the clipboard, so the next Control+V would move it");

        // Cut again, but put back by the menu
        assertEquals(gesture(mainB, KeyEvent.VK_X), Boolean.TRUE, "the second Control+X over BottomMainB was not taken");
        choose(mainA, I18n.f("layout.ui.menuPlaceLocomotive", other));
        makeActive(HIS_TRAIN);
        choose(mainB, I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN));
        assertTrue(standsOn(mainB), "precondition: the cut train was not placed on BottomMainB");
        deleteFromMainA(other);

        assertNull(MainWindow.cutTrain(ui), "a cut train that stands on the railway again is still on the clipboard");
    }

    /** Delete with the pointer over BottomMainA, which takes this train off the railway. */
    private static void deleteFromMainA(String name) throws Exception
    {
        assertEquals(MainWindow.keyOver(ui, mainA, KeyEvent.VK_DELETE, false), Boolean.TRUE, "Delete was not taken");
        Components.drain(1);
        assertNull(railway().getLocomotiveLocation(model.getLocByName(name)), "precondition: Delete left " + name);
    }

    /**
     * A station's menu left open closes when Control+V, Control+X or Delete acts on the station under the pointer, so its
     * Remove cannot take off a train it does not name; a key with nothing to do there leaves it open (OB-719).
     *
     * MUTATION: in `DiagramTrainKeys.remembered`, leave out `closeOpenMenu()`, and the menu stays open after all three.
     */
    @Test
    public void testAStationsMenuClosesWhenAKeyActsOnItsTrain() throws Exception
    {
        final JTabbedPane keyboard = MainWindow.keyboard(ui);
        final String other = anotherTrain();
        final StringBuilder open = new StringBuilder();

        answerThePlacement("N", Side.W);

        try
        {
            for (int key : new int[] {KeyEvent.VK_V, KeyEvent.VK_X, KeyEvent.VK_DELETE})
            {
                final String there = key == KeyEvent.VK_V ? other : HIS_TRAIN;

                standOn(mainB, Side.W);

                if (key == KeyEvent.VK_V)
                {
                    gesture(mainB, KeyEvent.VK_X);
                    Components.run(() -> railway().moveLocomotive(other, "BottomMainB (eastbound)", false, true));
                }

                final JPopupMenu menu = rightClick(mainB);

                assertNotNull(Components.onTheEventThread(() -> Menus.find(menu, I18n.f("layout.ui.menuRemoveLocomotive", there))),
                    "precondition: the menu does not offer to remove " + there);

                Keys.press(keyboard, key, key == KeyEvent.VK_DELETE ? 0 : InputEvent.CTRL_DOWN_MASK);
                Components.drain(1);

                assertEquals(standsOn(mainB), key == KeyEvent.VK_V, "precondition: the key did not act on the station");

                if (menu.isShowing()) open.append(' ').append(KeyEvent.getKeyText(key));

                Mouse.closeMenus();
            }

            assertEquals(open.toString(), "", "the station's menu still offers the train that stood there after these");

            final JPopupMenu menu = rightClick(mainB);

            Keys.press(keyboard, KeyEvent.VK_DELETE);

            assertTrue(menu.isShowing(), "Delete on an empty station closed its menu");
        }
        finally
        {
            Mouse.closeMenus();
            nothingStanding();
        }
    }

    /**
     * A station's menu left open is closed before Control+V asks which side the train came in by, and before it asks which
     * way it is facing, so it does not lie over the question (OB-734).
     *
     * MUTATION: in `DiagramTrainKeys.place`, leave out either `closeOpenMenu()`, and the menu is open over that question.
     */
    @Test
    public void testAStationsMenuClosesBeforeAQuestionComesUp() throws Exception
    {
        final JTabbedPane keyboard = MainWindow.keyboard(ui);
        final List<String> asked = new ArrayList<>(), covered = new ArrayList<>();
        final JPopupMenu[] menu = {null};
        final TileKey square = stations().stream().filter(each -> session.stations().isMayTurn(each)
            && session.stations().arrivalSides(each).size() > 1
            && FacingPrompt.wouldAsk(session.stations().facingsFor(each).values())).findFirst().orElse(null);
        assertNotNull(square, "precondition: no station asks both questions");
        final Side facing = FacingPrompt.choicesFor(session.stations().facingsFor(square).values()).get(0);
        final Set<Side> barred = new HashSet<>(session.stations().getBarredArrivals(square));
        final List<Side> sides = session.stations().arrivalSides(square);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).looking(dialog ->
        {
            asked.add(dialog.getTitle());
            if (menu[0].isShowing()) covered.add(dialog.getTitle());
        }))
        {
            // One question at a time, as the first would close the menu for the second: with every side but one barred,
            // the train can only have come in by that one, and the facing question comes alone
            for (boolean side : new boolean[] {true, false})
            {
                session.stations().setBarredArrivals(square, new HashSet<>(sides.subList(side ? sides.size() : 1,
                    sides.size())));
                answerThePlacement(null, side ? facing : null);
                standOn(mainB, Side.W);
                gesture(mainB, KeyEvent.VK_X);
                menu[0] = rightClick(square);
                assertTrue(menu[0].isShowing(), "precondition: the station's menu is not open");

                Keys.press(keyboard, KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
                Components.drain(1);
                assertTrue(standsOn(square), "precondition: Control+V did not put the train down");
                Mouse.closeMenus();
            }

            assertEquals(asked, Arrays.asList(I18n.t("autolayout.ui.askArrivalSideTitle"),
                I18n.t("autolayout.ui.askFacingTitle")), "precondition: the questions Control+V asked");
            assertEquals(covered, new ArrayList<String>(), "the station's menu is still open over these questions");
        }
        finally
        {
            Mouse.closeMenus();
            nothingStanding();
            session.stations().setBarredArrivals(square, barred);
        }
    }

    /**
     * The right-click Place shows what its save did in a dialog: here a save that left the setup alone for a page that
     * is not loaded (FR-331).
     *
     * MUTATION: log the menu's save report, as the keys do, and this fails.
     */
    @Test
    public void testTheMenusPlaceShowsWhatTheSaveDid() throws Exception
    {
        @SuppressWarnings("unchecked")
        final Map<String, String> written = (Map<String, String>) Reflect.get(
            AutonomyCompanionStore.class, session.getStore(), "pageNamesWhenWritten");

        lift();

        written.put("FR-331", "FR-331 page not downloaded");

        answerThePlacement("N", null);

        try
        {
            assertFalse(session.pagesSafeToJudge(), "precondition: a page missing does not stop the save tidying");

            Components.press(menuItem(mainA, I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN)));

            awaitDialog(I18n.t("autosetup.ui.titleSetupNotTidied"));
        }
        finally
        {
            written.remove("FR-331");
        }
    }

    /**
     * A Delete the railway refuses, as a run started after the door's own check makes it, leaves the setup's train,
     * facing and arrival side as they were (FR-331).
     *
     * MUTATION: in `takeOff`, ignore the railway's answer to the move, and this fails.
     */
    @Test
    public void testADeleteTheRailwayRefusesLeavesTheSetupAlone() throws Exception
    {
        // Put back by Control+V at a square trains may not turn at, so no facing is left chosen
        standOn(mainA, Side.E);

        gesture(mainA, KeyEvent.VK_X);

        answerThePlacement("N", null);

        gesture(mainA, KeyEvent.VK_V);

        assertTrue(standsOn(mainA), "precondition: Control+V did not put the train back on BottomMainA");

        session.trains().setFacing(mainA, Side.E);
        session.setArrivedFrom(mainA, "W");
        session.save();

        final Layout railway = railway();
        final AtomicInteger runs = (AtomicInteger) Reflect.get(Layout.class, railway, "locomotiveThreads");
        final Thread pressing = Components.onTheEventThread(Thread::currentThread);
        final BooleanSupplier atTheMove = () -> pressing.getState() == Thread.State.BLOCKED
            && Arrays.toString(pressing.getStackTrace()).contains("moveLocomotive");
        boolean started = false;

        try
        {
            // The railway held until the press waits for it in the move, then a run starts
            synchronized (railway)
            {
                MainWindow.keyOverLater(ui, mainA, KeyEvent.VK_DELETE, false);

                assertTrue(Settle.until(atTheMove, 10000), "precondition: the Delete did not wait for the"
                    + " railway's move");

                started = runs.incrementAndGet() > 0;
            }

            Components.drain(1);
        }
        finally
        {
            if (started) runs.decrementAndGet();
        }

        assertTrue(standsOn(mainA), "precondition: the railway let the Delete take the train off");

        assertEquals(session.trains().getLocomotiveNameAt(mainA), HIS_TRAIN, "a Delete the railway refused emptied the setup");

        assertEquals("facing " + session.trains().getFacing(mainA) + ", came in from " + session.getArrivedFrom(mainA),
            "facing E, came in from W", "a Delete the railway refused rewrote BottomMainA's facing or arrival side");
    }

    /**
     * With "Show autonomy" off, Remove on a station's right-click menu takes the train off the railway and the setup,
     * saved, without an error: the railway and the setup never disagree about it (D419).
     *
     * MUTATION: have the menu hand `takeOff` the overlay's square, null with the overlay off, and this fails.
     */
    @Test
    public void testWithTheOverlayOffTheMenusRemoveTakesTheTrainOffEverywhere() throws Exception
    {
        standOnMainBInTheSetupToo();

        try
        {
            showAutonomy(false);

            choose(mainB, I18n.f("layout.ui.menuRemoveLocomotive", HIS_TRAIN));

            assertTakenOffMainB("Remove with Show autonomy off");
        }
        finally
        {
            Mouse.closeMenus();

            showAutonomy(true);
        }
    }

    /** Ticks or unticks Show autonomy over the diagram. */
    private static void showAutonomy(boolean on) throws Exception
    {
        final JCheckBox shown = MainWindow.showAutonomyBox(ui);

        if (shown.isSelected() != on) Components.run(shown::doClick);

        assertEquals(shown.isSelected(), on, "precondition: a click on Show autonomy did not turn it");
    }

    /**
     * With "Show autonomy" off, Place <active> Here on a station's right-click menu stands the train there as with it
     * on: on the copy of the heading it had, the tail asked as the right-click asks it, saved (D419).
     *
     * MUTATION: have the menu hand `place` the overlay's square, null with the overlay off, and this fails.
     */
    @Test
    public void testWithTheOverlayOffTheMenusPlaceKeepsTheHeading() throws Exception
    {
        final TileKey origin = aStationHoldingBothHeadings();

        assertNotNull(origin, "precondition: the frozen railway has no other station holding both headings to start from");

        try
        {
            showAutonomy(false);

            for (Side heading : new Side[] {Side.E, Side.W})
            {
                standOn(origin, heading);

                final Layout railway = railway();
                final Point expected = session.trains().copyFacing(mainB,
                    AutonomySession.facingAfterAPaste(session.trains().departableFacingsFor(mainB, railway), heading, null), railway);
                final boolean tailAsked = ArrivalSidePrompt.wouldAsk(railway, expected, session.stations().isMayTurn(mainB),
                    session.stations().unbarredArrivalSides(mainB));

                answerThePlacement("N", null);
                MainWindow.forgetWhatThePlacementAsked();

                placeByRightClick(mainB);

                Mouse.closeMenus();

                assertEquals(railway().getLocomotiveLocation(train).getName(), expected.getName(), "with Show autonomy"
                    + " off, Place put a train facing " + heading + " on another copy of BottomMainB");

                assertEquals(session.trains().getFacing(mainB), heading, "with Show autonomy off, Place turned the train");

                assertEquals(ArrivalSidePrompt.lastAskedAboutForTests() != null, tailAsked, "with Show autonomy off,"
                    + " Place asked the tail where the right-click does not, or the other way round");

                assertEquals(onDisk().trains().getLocomotiveNameAt(mainB), HIS_TRAIN, "with Show autonomy off, Place did not"
                    + " save the train on BottomMainB");
            }
        }
        finally
        {
            Mouse.closeMenus();

            showAutonomy(true);
        }
    }

    /**
     * One placement of his train on a square, after standing it on `origin` facing `from` (or lifting it, for null):
     * null where the door is not offered, empty where it landed as it did, else what differed.
     */
    private static String placeOnce(TileKey square, TileKey origin, Side from, boolean paste) throws Exception
    {
        if (from != null) standOn(origin, from);
        else lift();

        final Layout railway = railway();
        final Point speaker = Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(square));

        if (speaker == null || !speaker.isDestination() || speaker.getCurrentLocomotive() != null) return null;

        Side heading = session.facingOf(HIS_TRAIN, railway);
        Map<String, Side> departable = session.trains().departableFacingsFor(square, railway);
        Collection<Side> canHold = session.stations().facingsFor(square).values();
        boolean facingAsked = paste && session.stations().isMayTurn(square) && FacingPrompt.wouldAsk(canHold);
        Side walked = paste ? session.facingByPath(railway, HIS_TRAIN, square) : null;
        Side answer = facingAsked ? FacingPrompt.choicesFor(canHold).get(0) : Side.N;

        // The right-click Place's copy: the heading's, else the first a train can leave and be sent on from
        Point expected = departable.isEmpty() ? session.trains().copyWithNoFacing(square, railway)
            : session.trains().copyFacing(square, AutonomySession.facingAfterAPaste(departable, heading, null), railway);

        for (String copy : departable.keySet())
        {
            Point each = railway.getPoint(copy);

            if (expected == null && each.isDestination() && railway.standingTrains().canReachAnyDestination(each)) expected = each;
        }

        boolean tailAsked = ArrivalSidePrompt.wouldAsk(railway, paste ? speaker : expected, session.stations().isMayTurn(square),
            session.stations().unbarredArrivalSides(square));

        answerThePlacement("N", answer);
        MainWindow.forgetWhatThePlacementAsked();

        if (paste)
        {
            gesture(square, KeyEvent.VK_V);
        }
        else
        {
            final JMenuItem place = menuItem(square, I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN));

            if (place == null) return null;

            Components.run(place::doClick);

            Components.drain(1);
        }

        String said = name(square) + (paste ? " pasted" : " placed") + " from " + from + ": ";
        Point at = railway().getLocomotiveLocation(train);

        if (at == null || !square.equals(session.getStationIndex().squareOf(at.getName())))
        {
            return said + "not on the square but " + (at == null ? null : at.getName()) + ", expected " + expected;
        }

        Side want = paste ? (facingAsked ? answer : AutonomySession.facingAfterAPaste(departable, walked, null))
            : departable.isEmpty() ? null : session.stations().facingsFor(square).get(expected.getName());

        List<String> off = new ArrayList<>();

        if (!paste && !at.getName().equals(expected.getName())) off.add("on " + at.getName() + ", not " + expected.getName());

        if (session.trains().getFacing(square) != want) off.add("facing " + session.trains().getFacing(square) + ", not " + want);

        if ((FacingPrompt.lastAskedAboutForTests() != null) != facingAsked) off.add("facing asked " + !facingAsked);

        if ((ArrivalSidePrompt.lastAskedAboutForTests() != null) != tailAsked) off.add("tail asked " + !tailAsked);

        if (!HIS_TRAIN.equals(session.trains().getLocomotiveNameAt(square))) off.add("not in the setup");

        if (!HIS_TRAIN.equals(onDisk().trains().getLocomotiveNameAt(square))) off.add("not saved");

        return off.isEmpty() ? "" : said + off;
    }

    /** The setup as read back from disk. */
    private static AutonomySession onDisk() throws Exception
    {
        AutonomySession read = new AutonomySession(opened.sandbox.getFolder());

        read.getStore().load();

        return read;
    }

    /** Every station of the frozen railway, in a fixed order. */
    private static List<TileKey> stations()
    {
        List<TileKey> stations = new ArrayList<>();

        for (TileKey key : session.getStore().getNamedTiles())
        {
            if (session.getStore().isStation(key)) stations.add(key);
        }

        stations.sort(Comparator.comparing(TileKey::toString));

        return stations;
    }

    /** A road as the names of its rails, which survive a rebuild of the railway. */
    private static List<String> named(List<Edge> road)
    {
        List<String> out = new ArrayList<>();

        if (road != null) for (Edge edge : road) out.add(edge.getStart().getName() + " -> " + edge.getEnd().getName());

        return out;
    }

    /** Opens the autonomy editor on a page, as Autonomy > Edit Autonomy does. */
    private static LayoutEditor openTheEditorOn(String page)
    {
        SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(page));

        assertTrue(Components.waitFor(() -> EditorWindow.editorOn(page) != null, 60000), "the autonomy editor did not open on "
            + page + "; showing: " + showing());

        Components.settle();

        return EditorWindow.editorOn(page);
    }

    /** The dialog of this title, once it shows. */
    private static JDialog awaitDialog(String title)
    {
        assertTrue(Components.waitFor(() -> Questions.titled(title) != null, 15000), "no dialog titled \"" + title
            + "\" appeared; showing: " + showing());

        return Questions.titled(title);
    }

    // ---------------------------------------------------------------- the doors

    /** Right-clicks the square on the track diagram and chooses Place (the active train), as the steps do. */
    private static void placeByRightClick(TileKey square) throws Exception
    {
        final String label = I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN);

        final JMenuItem place = menuItem(square, label);

        assertNotNull(place, "the right-click menu on " + name(square) + " has no " + label + " item");

        assertTrue(place.isEnabled(), "the right-click menu on " + name(square) + " greys " + label + ": "
            + place.getToolTipText());

        Components.press(place);

        Components.waitFor(() -> standsOn(square), 10000);
        Components.drain(1);

        assertTrue(standsOn(square), "the right-click Place did not put " + HIS_TRAIN + " on " + name(square)
            + "; showing: " + showing());
    }

    /** The item of this label on the square's right-click menu, or null; the menu is really opened with Show autonomy off. */
    private static JMenuItem menuItem(TileKey square, String label) throws Exception
    {
        final JPopupMenu menu = MainWindow.showAutonomyBox(ui).isSelected() ? StationDoors.diagramMenu(ui, square)
            : rightClick(square);

        return Components.onTheEventThread(() -> Menus.find(menu, label));
    }

    /** The menu a right-click on the square opens on the track diagram, its page shown first. */
    private static JPopupMenu rightClick(TileKey square) throws Exception
    {
        MainWindow.showThePageOf(ui, square);

        return MainWindow.menuOn(ui, ui, square);
    }

    /** Chooses the item of this label on the square's right-click menu on the track diagram. */
    private static void choose(TileKey square, String label) throws Exception
    {
        final JMenuItem item = menuItem(square, label);

        assertNotNull(item, "the right-click menu on " + name(square) + " has no " + label + " item");

        Components.run(item::doClick);

        Components.drain(1);
    }

    /** Which way the diagram's Change Direction on this square says the train there faces (FR-181). */
    private static Side facingShown(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            JPopupMenu menu = new JPopupMenu();

            ui.addAutonomyFacingItems(menu, square);

            Side shown = null;

            for (JMenuItem item : Components.all(menu, JMenuItem.class, null))
            {
                for (Side side : Side.values())
                {
                    // The label "now facing", or a ticked radio where there is no one-click turn
                    if (item.getText().equals(I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide(side.name())))
                        || item.isSelected() && item.getText().equals(I18n.t("autosetup.ui.facing" + side.name()))) shown = side;
                }
            }

            return shown;
        });
    }

    /** Turns the train to a heading with the diagram's Change Direction, as the steps turn a train. */
    private static void turnTo(TileKey square, Side heading)
    {
        if (facingShown(square) == heading) return;

        final JMenuItem item = Components.onTheEventThread(() ->
        {
            JPopupMenu menu = new JPopupMenu();

            if (!ui.addAutonomyFacingItems(menu, square)) return null;

            // The radio where there is no one-click turn, else the one click
            JMenuItem radio = Menus.find(menu, I18n.t("autosetup.ui.facing" + heading.name()));
            Component change = menu.getComponent(0);

            return radio != null || !change.isEnabled() || change instanceof JMenu ? radio : (JMenuItem) change;
        });

        assertNotNull(item, "Change Direction on " + name(square) + " cannot turn the train to " + heading);

        Components.press(item);

        Components.waitFor(() -> facingShown(square) == heading, 10000);
    }

    /** Presses Why Not Moving? in the autonomy editor on this square's page, clicks the square, and reads the answer. */
    private static String whyNotMoving(TileKey square)
    {
        final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, square.getPage(), () -> { });

        panel.setRunningLayoutSource(() -> model.getAutoLayout());
        panel.setLayoutSource(() -> model.getAutoLayout());

        Components.run(AutonomyPanel.toolButton(panel, AutonomyEditorPanel.Tool.WHY)::doClick);
        Components.run(() -> panel.tileClicked(square, session.getGraph().getTiles().get(square), false));

        Components.waitFor(() -> AutonomyPanel.hintMarkup(panel) != null
            && !AutonomyPanel.hint(panel).contains(I18n.t("autolayout.ui.whyWorking")), 30000);

        return AutonomyPanel.hint(panel).replaceAll("\\s+", " ");
    }

    /** Presses a key over a square, through the diagram's own gesture door. */
    private static Object gesture(TileKey over, int key) throws Exception
    {
        Object handled = MainWindow.keyOver(ui, over, key, true);

        Components.drain(1);

        return handled;
    }

    // ---------------------------------------------------------------- the railway

    /** Stands his train on the copy of this square facing this way - on the railway, as a hand drive leaves it. */
    private static void standOn(TileKey square, Side heading) throws Exception
    {
        String copy = null;

        for (Map.Entry<String, Side> each : session.stations().facingsFor(square).entrySet())
        {
            if (each.getValue() == heading && railway().getPoint(each.getKey()) != null) copy = each.getKey();
        }

        assertNotNull(copy, "precondition: " + name(square) + " has no copy facing " + heading + ": "
            + session.stations().facingsFor(square));

        final String onto = copy;

        Components.run(() ->
        {
            lift();

            railway().moveLocomotive(HIS_TRAIN, onto, false, true);
        });

        Components.drain(1);

        assertTrue(standsOn(square), "precondition: " + HIS_TRAIN + " could not be stood on " + onto);
    }

    /** Nothing standing on the railway, so every square the steps use is free for his train. */
    private static void nothingStanding()
    {
        Components.run(() ->
        {
            for (Point point : railway().getPoints())
            {
                if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), true);
            }
        });
    }

    /** Takes every road out of these copies off the railway, as red arrows would; a rebuild puts them back. */
    private static void noWayOutOf(String... copies) throws Exception
    {
        for (String copy : copies)
        {
            for (Edge road : railway().getNeighbors(railway().getPoint(copy)))
            {
                railway().deleteEdge(road.getStart().getName(), road.getEnd().getName());
            }
        }
    }

    /** The setup as it was found, and the railway built from it with nothing standing. */
    private static void putBack(JSONObject asFound) throws Exception
    {
        // On the event thread, where a closed editor's reload may still be walking the setup
        Components.run(() ->
        {
            session.edits().restoreSetup(asFound);
            ui.rebuildRunningLayoutFromSetup();
        });

        Components.drain(8);

        nothingStanding();
    }

    /** One of his trains other than the one the steps use. */
    private static String anotherTrain()
    {
        for (String name : model.getLocList())
        {
            if (!HIS_TRAIN.equals(name)) return name;
        }

        throw new AssertionError("precondition: the frozen data has no train but " + HIS_TRAIN);
    }

    /** Takes his train off the railway. */
    private static void lift()
    {
        Components.run(() ->
        {
            Point was = railway().getLocomotiveLocation(train);

            if (was != null) railway().moveLocomotive(null, was.getName(), false);
        });
    }

    private static boolean standsOn(TileKey square)
    {
        Point at = railway().getLocomotiveLocation(train);

        return at != null && session.stations().facingsFor(square).containsKey(at.getName());
    }

    /** A station other than the two the steps use, whose copies a train may stand on hold both headings. */
    private static TileKey aStationHoldingBothHeadings()
    {
        for (TileKey station : stations())
        {
            Map<String, Side> copies = placeableCopiesOf(station);

            if (station.equals(mainA) || station.equals(mainB)) continue;

            if (copies.containsValue(Side.E) && copies.containsValue(Side.W)) return station;
        }

        return null;
    }

    /** The copies of a square a train may stand on, with the way each faces. */
    private static Map<String, Side> placeableCopiesOf(TileKey square)
    {
        Map<String, Side> out = new LinkedHashMap<>();

        for (Map.Entry<String, Side> copy : session.stations().facingsFor(square).entrySet())
        {
            Point point = railway().getPoint(copy.getKey());

            if (point != null && point.isDestination()) out.put(copy.getKey(), copy.getValue());
        }

        return out;
    }

    private static String name(TileKey square)
    {
        return session.getStore().getPointName(square);
    }

    /** The dialogs on screen, for a failure message. */
    private static String showing()
    {
        List<String> out = new ArrayList<>();

        for (Window window : Window.getWindows())
        {
            if (!(window instanceof JDialog) || !window.isShowing()) continue;

            JOptionPane pane = Questions.pane((JDialog) window);

            out.add('"' + ((JDialog) window).getTitle() + '"' + (pane == null ? "" : " [" + pane.getMessage() + ']'));
        }

        return out.isEmpty() ? "nothing" : String.join(", ", out);
    }

    /**
     * The railway as the model has it NOW: turning a train with the Facing menu rebuilds the running railway, so a
     * railway read once and kept is the one before.
     */
    private static Layout railway()
    {
        return model.getAutoLayout();
    }
}
