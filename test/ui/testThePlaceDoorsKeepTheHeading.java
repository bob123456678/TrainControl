package ui;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Components;
import support.Display;
import support.Reflect;
import static support.Components.itemNamed;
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

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static Locomotive train;

    private static TileKey mainA;
    private static TileKey mainB;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the diagram's doors belong to a window, and a window needs a display");

        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111).
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.WindowRailway.open();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "there is no window");

        session = ui.getAutonomySession();

        if (session == null) throw new AssertionError("no autonomy setup on this railway");

        assertNotNull(railway(), "the frozen railway built no autonomy layout");

        train = model.getLocByName(HIS_TRAIN);

        assertNotNull(train, "precondition: this data has no " + HIS_TRAIN + ", the train the steps use");

        mainA = squareNamed(session, "BottomMainA");
        mainB = squareNamed(session, "BottomMainB");

        nothingStanding();

        hisTrainIsActive();

        // EVERY QUESTION A PLACEMENT MAY ASK, answered as the steps answer it: where the tail lies is not said (Cancel).
        TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            FacingPrompt.answerForTests(null);
            ArrivalSidePrompt.answerForTests(null);
            TailCrossedPrompt.answerForTests(null);
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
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
        Components.drain(1);

        if (ui.getActiveLoc() == null || !name.equals(ui.getActiveLoc().getName())) ui.mapLocToCurrentButton(name);

        Components.waitFor(() -> ui.getActiveLoc() != null && name.equals(ui.getActiveLoc().getName()), 10000);

        assertNotNull(ui.getActiveLoc(), "precondition: " + name + " could not be made the active locomotive");

        assertEquals(ui.getActiveLoc().getName(), name, "precondition: another train is the active locomotive");
    }

    /** Nothing left open for the next claim: a claim that fails with a question up leaves it modal on the screen. */
    @AfterMethod(alwaysRun = true)
    public void closeEveryDialog() throws Exception
    {
        for (int round = 0; round < 50; round++)
        {
            Components.drain(1);

            boolean any = false;

            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!(window instanceof javax.swing.JDialog) || !window.isShowing()) continue;

                final javax.swing.JOptionPane pane = Components.inside(((javax.swing.JDialog) window).getContentPane(),
                    javax.swing.JOptionPane.class);

                if (pane == null) continue;

                any = true;

                SwingUtilities.invokeAndWait(() -> pane.setValue(Integer.valueOf(javax.swing.JOptionPane.CLOSED_OPTION)));
            }

            if (!any) return;

            Thread.sleep(100);
        }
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
     * MUTATION: have the paste choose among the copies trains may arrive at only, and this fails.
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

        assertEquals(support.WindowRailway.keyOver(ui, mainA, KeyEvent.VK_DELETE, false), Boolean.TRUE, "Delete was not taken");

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
            SwingUtilities.invokeAndWait(testThePlaceDoorsKeepTheHeading::nothingStanding);

            SwingUtilities.invokeAndWait(() ->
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
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> showing(name, javax.swing.JLabel.class))
                .size() >= 4, 20000), "precondition: shown only by "
                + showing(name, javax.swing.JLabel.class));

            final javax.swing.JPopupMenu menu = support.Mouse.rightClick(labelOf(mainB), 15000);

            assertNotNull(menu, "precondition: no menu opened");

            List<javax.swing.JComponent> all = new ArrayList<>(showing(name, javax.swing.JComponent.class));

            all.addAll(Components.all(menu, javax.swing.JMenuItem.class, item -> item.getText().contains(name)));

            assertTrue(all.stream().anyMatch(each -> each instanceof javax.swing.JMenuItem), "precondition: no item names it");

            for (javax.swing.JComponent each : all)
            {
                assertNull(each.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey), "drawn as HTML: " + each);
            }

            javax.swing.JTable timetable = (javax.swing.JTable) Reflect.get(TrainControlUI.class, ui, "timetable");
            javax.swing.JLabel cell = (javax.swing.JLabel) timetable.getDefaultRenderer(Object.class)
                .getTableCellRendererComponent(timetable, name, false, false, 0, 0);

            assertNull(cell.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey), "the timetable draws HTML");
        }
        finally
        {
            support.Mouse.closeMenus();
            SwingUtilities.invokeAndWait(testThePlaceDoorsKeepTheHeading::nothingStanding);
            makeActive(HIS_TRAIN);
            model.deleteLoc(name);
        }
    }

    /** The labels and buttons of every window whose text has this. */
    private static <T extends javax.swing.JComponent> List<T> showing(String name, Class<T> type)
    {
        List<T> out = new ArrayList<>();

        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            out.addAll(Components.all(window, type, c -> (c instanceof javax.swing.JLabel
                ? String.valueOf(((javax.swing.JLabel) c).getText()) : c instanceof javax.swing.AbstractButton
                ? String.valueOf(((javax.swing.AbstractButton) c).getText()) : "").contains(name)));
        }

        return out;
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
        TileKey tunnel = squareNamed(session, "Tunnel");

        Integer lengthWas = train.getTrainLength();

        java.awt.Window editor = null;

        try
        {
            // STEP 1: a length of 5, and nothing standing on the railway
            train.setTrainLength(5);

            SwingUtilities.invokeAndWait(() ->
            {
                for (Point point : railway().getPoints())
                {
                    if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), false);
                }
            });

            // THE QUESTION ASKED FOR REAL: this class answers it "Not known" for the other claims.
            TailCrossedPrompt.answerForTests(null);

            // THE EDITOR, as Autonomy > Edit Autonomy > 1 - Main opens it.
            SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(tunnel.getPage()));

            final java.awt.Window[] opened = new java.awt.Window[1];

            support.Components.waitFor(() ->
            {
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window.isShowing() && "LayoutEditor".equals(window.getClass().getSimpleName())) opened[0] = window;
                }

                return opened[0] != null;
            }, 60000);

            editor = opened[0];

            assertNotNull(editor, "the autonomy editor did not open on " + tunnel.getPage());

            for (int turn = 0; turn < 6; turn++) Components.drain(1);

            java.lang.reflect.Field panelField = Reflect.field(editor.getClass(), "autonomyPanel");

            final AutonomyEditorPanel panel = (AutonomyEditorPanel) panelField.get(editor);

            assertNotNull(panel, "precondition: the editor opened without its autonomy panel");

            // STATION SETTINGS' TRAIN TAB ON TUNNEL, and his train chosen in its list.
            final org.traincontrol.gui.autonomyeditor.StationSettingsWindow window = support.StationDoors.openTrain(panel, tunnel);

            assertNotNull(window, "the editor opened no Station Settings Train tab on Tunnel");

            final javax.swing.JComboBox<?> trains = support.StationDoors.part(window, "train.train", javax.swing.JComboBox.class);

            // His row, marked if he is placed elsewhere; else the last, Another Locomotive..., and his row in its picker
            final int listed = Components.onTheEventThread(() ->
            {
                for (int i = 0; i < trains.getItemCount(); i++)
                {
                    Object each = trains.getItemAt(i);

                    if (HIS_TRAIN.equals(each) || I18n.f("autosetup.ui.locomotiveElsewhere", HIS_TRAIN).equals(each)) return i;
                }

                return -1;
            });

            SwingUtilities.invokeLater(() -> trains.setSelectedIndex(listed < 0 ? trains.getItemCount() - 1 : listed));

            if (listed < 0) support.StationDoors.answerThePicker(HIS_TRAIN);

            // THE QUESTION: the list, in front of the editor, hung off Station Settings.
            javax.swing.JDialog question = awaitDialogStarting(I18n.t("autolayout.ui.askArrivalSideTitle"));

            java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");

            assertNull(armed.get(null), "with the editor open the tail question was put on the main window's diagram,"
                + " which the editor covers (MT-575)");

            assertEquals(question.getOwner(), window, "the tail question's list does not hang off the Station Settings that"
                + " asked: its owner is " + question.getOwner());

            assertEquals(session.getArrivedFrom(tunnel), "N", "the placement recorded no arrival side, or the wrong one");

            // TUNNELPRE, CHOSEN IN IT.
            final javax.swing.JList<?> list = Components.inside(question.getContentPane(), javax.swing.JList.class);

            assertNotNull(list, "the tail question has no list");

            support.StationDoors.choosingRows(row -> row.contains("TunnelPre"));

            assertTrue(support.Components.onTheEventThread(list::getSelectedIndex) >= 0,
                "the tail question's list does not offer TunnelPre");

            final javax.swing.JOptionPane asked = Components.inside(question.getContentPane(), javax.swing.JOptionPane.class);

            SwingUtilities.invokeLater(() -> asked.setValue(I18n.t("ui.ok")));

            final javax.swing.JDialog answered = question;

            support.Components.waitFor(() -> !answered.isShowing(), 10000);

            for (int turn = 0; turn < 6; turn++) Components.drain(1);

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
        finally
        {
            TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

            closeEveryDialog();

            if (editor != null) support.WindowRailway.closeEditor(ui, editor);

            train.setTrainLength(lengthWas);
        }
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
        final java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");
        final org.json.JSONObject asFound = Components.onTheEventThread(() -> session.edits().snapshotSetup());
        final Integer lengthWas = train.getTrainLength();

        try
        {
            train.setTrainLength(5);
            Components.onTheEventThread(() ->
            {
                session.trains().clearEveryPlacement();
                session.stations().setBlockingPoints(tunnel, java.util.Collections.singletonList(mainB));
                session.save();
                return null;
            });
            nothingStanding();
            TailCrossedPrompt.answerForTests(null);

            Components.onTheEventThread(() -> ui.stationSettingsItem(tunnel));

            final AutonomyEditorPanel diagram = Reflect.liveSetupPanel(ui);
            final java.awt.Window window = support.StationDoors.openTrain(diagram, tunnel);

            if (!underAPress) support.StationDoors.pickTrain(window, HIS_TRAIN);
            // The X, pressed as the train is placed, is answered No once the tail question waits on top of its own
            else try (support.Answering answering = support.Answering.start(message ->
            {
                Components.waitFor(() -> Components.onTheEventThread(() -> armed.get(null)) != null, 20000);
                return support.Answering.pressAt(1);
            }))
            {
                Components.onTheEventThread(() ->
                {
                    SwingUtilities.invokeLater(support.StationDoors.part(window, "station.unavailableReset",
                        javax.swing.AbstractButton.class)::doClick);
                    return Reflect.call(AutonomyEditorPanel.class, diagram, "pressedFrom", window,
                        (Runnable) () -> Reflect.call(AutonomyEditorPanel.class, diagram, "placeLocomotive", tunnel, HIS_TRAIN));
                });
                Components.waitFor(() -> Components.onTheEventThread(() -> armed.get(null)) != null, 30000);
                Components.settle();
            }
            assertEquals(Reflect.get(AutonomyEditorPanel.class, diagram, "inGesture"), underAPress, "precondition");

            final Object pick = Components.onTheEventThread(() -> armed.get(null));

            assertNotNull(pick, "precondition: no tail question waits on the diagram");

            SwingUtilities.invokeLater(() -> ui.openAutonomyEditor(tunnel));
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(ui.editorWindows()::isLayoutEditorOpen), 60000),
                "precondition: no editor opened");
            Components.settle();
            Components.onTheEventThread(() -> session.stations().setPointNumber(mainA, "priority", 77, 0));

            final int edits = session.changesSoFar();
            final Object built = railway();
            final Map<String, String> saved = support.StandingTrain.setupFiles(sandbox.getFolder());

            // Each picture of each lit sensor, as a square may have a picture off the screen too, until one answers
            for (Object lit : ((Map<?, ?>) Reflect.get(pick.getClass(), pick, "bySquare")).keySet())
            {
                for (javax.swing.JLabel sensor : ui.getDiagramTileRegistry().labelsFor((TileKey) lit))
                {
                    if (Components.onTheEventThread(() -> armed.get(null)) == null) break;

                    SwingUtilities.invokeLater(() -> sensor.dispatchEvent(new java.awt.event.MouseEvent(sensor,
                        java.awt.event.MouseEvent.MOUSE_CLICKED, 0, 0, 10, 10, 1, false, java.awt.event.MouseEvent.BUTTON1)));
                    Components.waitFor(() -> Components.onTheEventThread(() -> armed.get(null)) == null, 1000);
                }
            }
            assertNull(Components.onTheEventThread(() -> armed.get(null)), "precondition: no click answered the question");
            Components.settle();

            assertEquals(session.changesSoFar(), edits, "precondition: the late answer was written");
            assertEquals(support.StandingTrain.setupFiles(sandbox.getFolder()), saved, "the answer saved the editor's edit");
            assertTrue(session.isDirty(), "the editor's edit is no longer marked unsaved");
            assertSame(railway(), built, "the answer rebuilt the railway with the editor's edit");
        }
        finally
        {
            TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);
            train.setTrainLength(lengthWas);
            if (ui.editorWindows().isLayoutEditorOpen())
            {
                support.WindowRailway.closeEditor(ui, (java.awt.Window) Reflect.get(TrainControlUI.class, ui, "openEditor"));
            }
            putBack(asFound);
        }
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
        TileKey tunnel = squareNamed(session, "Tunnel");

        Integer lengthWas = train.getTrainLength();

        java.awt.Window editor = null;

        try
        {
            train.setTrainLength(5);

            // NO EDITOR LEFT FROM THE CLAIM BEFORE: closing one finishes after the window has gone.
            for (long end = System.currentTimeMillis() + 20000; (ui.editorWindows().isLayoutEditorOpen()
                || ui.editorWindows().whyLayoutCannotBeEdited() != null) && System.currentTimeMillis() < end; )
            {
                Thread.sleep(100);

                Components.drain(1);
            }

            assertFalse(ui.editorWindows().isLayoutEditorOpen(), "precondition: an editor from the claim before is still open");

            assertNull(ui.editorWindows().whyLayoutCannotBeEdited(), "precondition: the layout cannot be edited: "
                + ui.editorWindows().whyLayoutCannotBeEdited());

            // THE EDITOR, as Autonomy > Edit Autonomy opens it - and then minimized.
            SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(tunnel.getPage()));

            for (long end = System.currentTimeMillis() + 60000; editor == null && System.currentTimeMillis() < end; )
            {
                Thread.sleep(100);

                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window.isShowing() && "LayoutEditor".equals(window.getClass().getSimpleName())) editor = window;
                }
            }

            assertNotNull(editor, "the autonomy editor did not open on " + tunnel.getPage() + "; showing: " + showing()
                + "; says: " + messagesShowing());

            final java.awt.Frame minimising = (java.awt.Frame) editor;

            SwingUtilities.invokeAndWait(() -> minimising.setExtendedState(java.awt.Frame.ICONIFIED));

            for (long end = System.currentTimeMillis() + 10000; (minimising.getExtendedState() & java.awt.Frame.ICONIFIED)
                == 0 && System.currentTimeMillis() < end; ) Thread.sleep(50);

            assertTrue((minimising.getExtendedState() & java.awt.Frame.ICONIFIED) != 0, "precondition: the editor could"
                + " not be minimised");

            // HIS TRAIN ON TUNNEL FROM THE NORTH, and the question asked as the main window's doors ask it.
            final Point[] at = new Point[1];

            SwingUtilities.invokeAndWait(() ->
            {
                for (Point point : railway().getPoints())
                {
                    if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), false);
                }

                railway().moveLocomotive(HIS_TRAIN, "Tunnel (southbound)", false);

                at[0] = railway().getPoint("Tunnel (southbound)");
            });

            assertTrue(at[0] != null && at[0].getCurrentLocomotive() == train, "precondition: " + HIS_TRAIN + " could not"
                + " be stood on Tunnel");

            TailCrossedPrompt.answerForTests(null);

            SwingUtilities.invokeLater(() -> TailCrossedPrompt.askAfterPlacement(railway(), at[0], "N", 5, HIS_TRAIN, ui,
                null, null));

            javax.swing.JDialog question = null;

            for (long end = System.currentTimeMillis() + 15000; question == null && System.currentTimeMillis() < end; )
            {
                Thread.sleep(50);

                // SHOWING OR NOT: a list hung from the minimized editor is hidden with it.
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window instanceof javax.swing.JDialog && window.isVisible() && I18n.t("autolayout.ui.askArrivalSideTitle")
                        .equals(((javax.swing.JDialog) window).getTitle())) question = (javax.swing.JDialog) window;
                }
            }

            assertNotNull(question, "precondition: no tail question was asked for " + HIS_TRAIN + " at Tunnel from the"
                + " north: " + showing());

            assertEquals(question.getOwner(), ui, "with the editor minimised, the tail question's list belongs to "
                + question.getOwner() + " - hidden with a minimised editor, a modal nobody can see (RLA-C4)");
        }
        finally
        {
            TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

            // THE QUESTION TAKEN DOWN BY ITS OWN PANE, shown or hidden: a hidden one is past closeEveryDialog.
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!(window instanceof javax.swing.JDialog) || !window.isVisible()) continue;

                final javax.swing.JOptionPane pane = Components.inside(((javax.swing.JDialog) window).getContentPane(),
                    javax.swing.JOptionPane.class);

                if (pane != null) SwingUtilities.invokeAndWait(() -> pane.setValue(
                    Integer.valueOf(javax.swing.JOptionPane.CLOSED_OPTION)));
            }

            closeEveryDialog();

            if (editor != null) support.WindowRailway.closeEditor(ui, editor);

            train.setTrainLength(lengthWas);
        }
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

        try
        {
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
        }
        finally
        {
            FacingPrompt.answerForTests(null);
            ArrivalSidePrompt.answerForTests(null);
        }

        assertTrue(placed > 20, "precondition: only " + placed + " placements were offered on the frozen railway");

        assertTrue(wrong.isEmpty(), wrong.size() + " of " + placed + " placements left something else: " + wrong);
    }

    /**
     * Remove on the right-click menu, Delete and Control+X take the train off the railway and the setup, and save it
     * (FR-331); Control+X keeps it for Control+V, which puts it back facing the way it was cut.
     *
     * MUTATION: drop the save from the shared take-off, or let Control+X forget the train, and this fails.
     */
    @Test
    public void testEveryDiagramTakeOffDoorEmptiesTheSquareAndSaves() throws Exception
    {
        for (String door : new String[] {"Remove", "Delete", "Control+X"})
        {
            standOn(mainB, Side.W);

            SwingUtilities.invokeAndWait(() -> session.trains().placeLocomotive(mainB, HIS_TRAIN));

            session.save();

            if ("Remove".equals(door))
            {
                final javax.swing.JMenuItem remove = menuItem(mainB, I18n.f("layout.ui.menuRemoveLocomotive", HIS_TRAIN));

                assertNotNull(remove, "the right-click menu on BottomMainB has no Remove");

                SwingUtilities.invokeAndWait(remove::doClick);

                Components.drain(1);
            }
            else
            {
                assertEquals(support.WindowRailway.keyOver(ui, mainB, "Delete".equals(door) ? KeyEvent.VK_DELETE
                    : KeyEvent.VK_X, !"Delete".equals(door)), Boolean.TRUE, door + " over BottomMainB was not taken");

                Components.drain(1);
            }

            assertNull(railway().getLocomotiveLocation(train), door + " left the train on the railway");

            assertNull(session.trains().getLocomotiveNameAt(mainB), door + " left the train on BottomMainB in the setup");

            assertNull(onDisk().trains().getLocomotiveNameAt(mainB), door + " did not save the setup without the train");
        }

        // BottomMainB is one trains may turn at: the paste asks, answered as it was cut
        FacingPrompt.answerForTests(Side.W);
        ArrivalSidePrompt.answerForTests("N");

        try
        {
            assertEquals(gesture(mainB, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainB was not taken");
        }
        finally
        {
            FacingPrompt.answerForTests(null);
            ArrivalSidePrompt.answerForTests(null);
        }

        assertTrue(standsOn(mainB), "Control+V did not put back the train Control+X took");

        assertEquals(facingShown(mainB), Side.W, "the train Control+X took facing west came back facing "
            + facingShown(mainB));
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
        final org.json.JSONObject asFound = session.edits().snapshotSetup();
        final TileKey rampDown = squareNamed(session, "RampDown");

        try
        {
            SwingUtilities.invokeAndWait(() ->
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
                java.util.Arrays.asList(Side.N, Side.S)), "precondition: RampDown cannot be left both ways");

            ArrivalSidePrompt.answerForTests("N");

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
        final org.json.JSONObject asFound = session.edits().snapshotSetup();
        final String turning = "BottomMainB (eastbound, reverse)";

        try
        {
            SwingUtilities.invokeAndWait(() ->
            {
                lift();

                railway().moveLocomotive(anotherTrain(), turning, false, true);
            });

            noWayOutOf("BottomMainB (eastbound)", turning);

            assertFalse(session.canDepartFrom(railway(), mainB), "precondition: BottomMainB can still be left");

            assertEquals(Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(mainB)).getName(),
                turning, "precondition: BottomMainB's label does not speak for its turning copy");

            ArrivalSidePrompt.answerForTests("N");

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
     * The right-click Place and Remove of another train leave the train Control+X took on the clipboard, so Control+V
     * puts the cut train back rather than the active one (FR-331).
     *
     * MUTATION: have the menu's Place clear the clipboard, or its Remove fill it as Delete does, and this fails.
     */
    @Test
    public void testTheMenuLeavesTheCutTrainOnTheClipboard() throws Exception
    {
        final String other = anotherTrain();

        standOn(mainB, Side.W);

        assertEquals(gesture(mainB, KeyEvent.VK_X), Boolean.TRUE, "Control+X over BottomMainB was not taken");

        makeActive(other);

        FacingPrompt.answerForTests(Side.W);
        ArrivalSidePrompt.answerForTests("N");

        try
        {
            choose(mainA, I18n.f("layout.ui.menuPlaceLocomotive", other));

            assertNotNull(railway().getLocomotiveLocation(model.getLocByName(other)), "precondition: " + other
                + " was not placed on BottomMainA");

            choose(mainA, I18n.f("layout.ui.menuRemoveLocomotive", other));

            assertEquals(gesture(mainB, KeyEvent.VK_V), Boolean.TRUE, "Control+V over BottomMainB was not taken");

            assertTrue(standsOn(mainB), "Control+V put " + railway().getPoint("BottomMainB (eastbound)")
                .getCurrentLocomotive() + " on BottomMainB, not the train Control+X took, after the right-click menu"
                + " placed and removed " + other);
        }
        finally
        {
            FacingPrompt.answerForTests(null);
            ArrivalSidePrompt.answerForTests(null);
        }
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
        final java.awt.Component keyboard = (java.awt.Component) Reflect.get(TrainControlUI.class, ui, "KeyboardTab");
        final String other = anotherTrain();
        final StringBuilder open = new StringBuilder();

        FacingPrompt.answerForTests(Side.W);
        ArrivalSidePrompt.answerForTests("N");

        try
        {
            for (int key : new int[] {KeyEvent.VK_V, KeyEvent.VK_X, KeyEvent.VK_DELETE})
            {
                final String there = key == KeyEvent.VK_V ? other : HIS_TRAIN;

                standOn(mainB, Side.W);

                if (key == KeyEvent.VK_V)
                {
                    gesture(mainB, KeyEvent.VK_X);
                    SwingUtilities.invokeAndWait(() -> railway().moveLocomotive(other, "BottomMainB (eastbound)", false, true));
                }

                final javax.swing.JPopupMenu menu = support.Mouse.rightClick(labelOf(mainB), 15000);

                assertNotNull(Components.onTheEventThread(() -> itemNamed(menu, I18n.f("layout.ui.menuRemoveLocomotive", there))),
                    "precondition: the menu does not offer to remove " + there);

                support.Keys.press(keyboard, key, key == KeyEvent.VK_DELETE ? 0 : java.awt.event.InputEvent.CTRL_DOWN_MASK);
                Components.drain(1);

                assertEquals(standsOn(mainB), key == KeyEvent.VK_V, "precondition: the key did not act on the station");

                if (menu.isShowing()) open.append(' ').append(KeyEvent.getKeyText(key));

                support.Mouse.closeMenus();
            }

            assertEquals(open.toString(), "", "the station's menu still offers the train that stood there after these");

            final javax.swing.JPopupMenu menu = support.Mouse.rightClick(labelOf(mainB), 15000);

            support.Keys.press(keyboard, KeyEvent.VK_DELETE);

            assertTrue(menu.isShowing(), "Delete on an empty station closed its menu");
        }
        finally
        {
            support.Mouse.closeMenus();
            FacingPrompt.answerForTests(null);
            ArrivalSidePrompt.answerForTests(null);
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
        final java.awt.Component keyboard = (java.awt.Component) Reflect.get(TrainControlUI.class, ui, "KeyboardTab");
        final List<String> asked = new ArrayList<>(), covered = new ArrayList<>();
        final javax.swing.JPopupMenu[] menu = {null};
        final TileKey square = stations().stream().filter(each -> session.stations().isMayTurn(each)
            && session.stations().arrivalSides(each).size() > 1
            && FacingPrompt.wouldAsk(session.stations().facingsFor(each).values())).findFirst().orElse(null);
        assertNotNull(square, "precondition: no station asks both questions");
        final Side facing = FacingPrompt.choicesFor(session.stations().facingsFor(square).values()).get(0);
        final java.util.Set<Side> barred = new java.util.HashSet<>(session.stations().getBarredArrivals(square));

        // With a side barred, the train can only have come in by the other
        session.stations().setBarredArrivals(square, java.util.Collections.emptySet());

        try (support.Answering answering = support.Answering.start(message -> support.Answering.pressAt(0)).looking(dialog ->
        {
            asked.add(dialog.getTitle());
            if (menu[0].isShowing()) covered.add(dialog.getTitle());
        }))
        {
            // One question at a time, the other answered without a dialog: the first would close the menu for the second
            for (boolean side : new boolean[] {true, false})
            {
                ArrivalSidePrompt.answerForTests(side ? null : "N");
                FacingPrompt.answerForTests(side ? facing : null);
                standOn(mainB, Side.W);
                gesture(mainB, KeyEvent.VK_X);
                menu[0] = support.Mouse.rightClick(labelOf(square), 15000);
                assertTrue(menu[0].isShowing(), "precondition: the station's menu is not open");

                support.Keys.press(keyboard, KeyEvent.VK_V, java.awt.event.InputEvent.CTRL_DOWN_MASK);
                Components.drain(1);
                assertTrue(standsOn(square), "precondition: Control+V did not put the train down");
                support.Mouse.closeMenus();
            }

            assertEquals(asked, java.util.Arrays.asList(I18n.t("autolayout.ui.askArrivalSideTitle"),
                I18n.t("autolayout.ui.askFacingTitle")), "precondition: the questions Control+V asked");
            assertEquals(covered, new ArrayList<String>(), "the station's menu is still open over these questions");
        }
        finally
        {
            support.Mouse.closeMenus();
            FacingPrompt.answerForTests(null);
            ArrivalSidePrompt.answerForTests(null);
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
            org.traincontrol.automationui.AutonomyCompanionStore.class, session.getStore(), "pageNamesWhenWritten");

        SwingUtilities.invokeAndWait(() -> lift());

        written.put("FR-331", "FR-331 page not downloaded");

        ArrivalSidePrompt.answerForTests("N");

        try
        {
            assertFalse(session.pagesSafeToJudge(), "precondition: a page missing does not stop the save tidying");

            final javax.swing.JMenuItem place = menuItem(mainA, I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN));

            SwingUtilities.invokeLater(place::doClick);

            awaitDialogStarting(I18n.t("autosetup.ui.titleSetupNotTidied"));
        }
        finally
        {
            written.remove("FR-331");

            ArrivalSidePrompt.answerForTests(null);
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

        ArrivalSidePrompt.answerForTests("N");

        try
        {
            gesture(mainA, KeyEvent.VK_V);
        }
        finally
        {
            ArrivalSidePrompt.answerForTests(null);
        }

        assertTrue(standsOn(mainA), "precondition: Control+V did not put the train back on BottomMainA");

        session.trains().setFacing(mainA, Side.E);
        session.setArrivedFrom(mainA, "W");
        session.save();

        final Layout railway = railway();
        final java.util.concurrent.atomic.AtomicInteger runs = (java.util.concurrent.atomic.AtomicInteger) Reflect.get(
            Layout.class, railway, "locomotiveThreads");
        final java.lang.reflect.Method door = Reflect.method(TrainControlUI.class, "locomotiveGestureOnDiagram",
            int.class, boolean.class);
        final Thread[] pressing = new Thread[1];
        final java.util.function.BooleanSupplier atTheMove = () -> pressing[0] != null
            && pressing[0].getState() == Thread.State.BLOCKED
            && java.util.Arrays.toString(pressing[0].getStackTrace()).contains("moveLocomotive");
        boolean started = false;

        try
        {
            // The railway held until the press waits for it in the move, then a run starts
            synchronized (railway)
            {
                SwingUtilities.invokeLater(() ->
                {
                    pressing[0] = Thread.currentThread();

                    ui.diagramLocGestures().setHoveredDiagramTile(mainA.getPage(), mainA.getX(), mainA.getY());

                    try
                    {
                        door.invoke(ui, KeyEvent.VK_DELETE, false);
                    }
                    catch (ReflectiveOperationException failed)
                    {
                        throw new IllegalStateException(failed);
                    }
                });

                assertTrue(support.Settle.until(atTheMove, 10000), "precondition: the Delete did not wait for the"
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
        final javax.swing.JCheckBox shown = overlayBox();

        standOn(mainB, Side.W);

        SwingUtilities.invokeAndWait(() -> session.trains().placeLocomotive(mainB, HIS_TRAIN));

        session.save();

        try
        {
            SwingUtilities.invokeAndWait(shown::doClick);

            assertFalse(shown.isSelected(), "precondition: Show autonomy is still ticked");

            final javax.swing.JMenuItem remove = menuItem(mainB, I18n.f("layout.ui.menuRemoveLocomotive", HIS_TRAIN));

            assertNotNull(remove, "the right-click menu on BottomMainB has no Remove with Show autonomy off");

            try
            {
                SwingUtilities.invokeAndWait(remove::doClick);
            }
            catch (java.lang.reflect.InvocationTargetException thrown)
            {
                fail("Remove with Show autonomy off threw " + thrown.getCause(), thrown.getCause());
            }

            Components.drain(1);

            assertNull(railway().getLocomotiveLocation(train), "Remove left the train on the railway");

            assertNull(session.trains().getLocomotiveNameAt(mainB), "Remove left the train on BottomMainB in the setup");

            assertNull(onDisk().trains().getLocomotiveNameAt(mainB), "Remove did not save the setup without the train");
        }
        finally
        {
            support.Mouse.closeMenus();

            if (!shown.isSelected()) SwingUtilities.invokeAndWait(shown::doClick);
        }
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
        final javax.swing.JCheckBox shown = overlayBox();
        final TileKey origin = aStationHoldingBothHeadings();

        assertNotNull(origin, "precondition: the frozen railway has no other station holding both headings to start from");

        try
        {
            SwingUtilities.invokeAndWait(shown::doClick);

            assertFalse(shown.isSelected(), "precondition: Show autonomy is still ticked");

            for (Side heading : new Side[] {Side.E, Side.W})
            {
                standOn(origin, heading);

                final Layout railway = railway();
                final Point expected = session.trains().copyFacing(mainB,
                    AutonomySession.facingAfterAPaste(session.trains().departableFacingsFor(mainB, railway), heading, null), railway);
                final boolean tailAsked = ArrivalSidePrompt.wouldAsk(railway, expected, session.stations().isMayTurn(mainB),
                    session.stations().unbarredArrivalSides(mainB));

                ArrivalSidePrompt.answerForTests("N");
                Reflect.field(ArrivalSidePrompt.class, "askedAboutByATest").set(null, null);

                placeByRightClick(mainB);

                support.Mouse.closeMenus();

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
            ArrivalSidePrompt.answerForTests(null);
            support.Mouse.closeMenus();

            if (!shown.isSelected()) SwingUtilities.invokeAndWait(shown::doClick);
        }
    }

    /**
     * One placement of his train on a square, after standing it on `origin` facing `from` (or lifting it, for null):
     * null where the door is not offered, empty where it landed as it did, else what differed.
     */
    private static String placeOnce(TileKey square, TileKey origin, Side from, boolean paste) throws Exception
    {
        if (from != null)
        {
            standOn(origin, from);
        }
        else
        {
            SwingUtilities.invokeAndWait(() -> lift());
        }

        final Layout railway = railway();
        final Point speaker = Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(square));

        if (speaker == null || !speaker.isDestination() || speaker.getCurrentLocomotive() != null) return null;

        Side heading = session.facingOf(HIS_TRAIN, railway);
        Map<String, Side> departable = session.trains().departableFacingsFor(square, railway);
        java.util.Collection<Side> canHold = session.stations().facingsFor(square).values();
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

        FacingPrompt.answerForTests(answer);
        ArrivalSidePrompt.answerForTests("N");
        Reflect.field(FacingPrompt.class, "askedAboutByATest").set(null, null);
        Reflect.field(ArrivalSidePrompt.class, "askedAboutByATest").set(null, null);

        if (paste)
        {
            gesture(square, KeyEvent.VK_V);
        }
        else
        {
            final javax.swing.JMenuItem place = menuItem(square, I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN));

            if (place == null) return null;

            SwingUtilities.invokeAndWait(place::doClick);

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
        AutonomySession read = new AutonomySession(sandbox.getFolder());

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

        stations.sort(java.util.Comparator.comparing(TileKey::toString));

        return stations;
    }

    /** The messages of the dialogs on screen, for a failure to show. */
    private static String messagesShowing()
    {
        StringBuilder out = new StringBuilder();

        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            if (!(window instanceof javax.swing.JDialog) || !window.isShowing()) continue;

            javax.swing.JOptionPane pane = Components.inside(((javax.swing.JDialog) window).getContentPane(), javax.swing.JOptionPane.class);

            if (pane != null) out.append('[').append(pane.getMessage()).append(']');
        }

        return out.toString();
    }

    /** Every item's text on a menu and its submenus, for a failure to show. */
    private static void texts(java.awt.Container menu, List<String> into)
    {
        java.awt.Component[] children = menu instanceof javax.swing.JMenu
            ? ((javax.swing.JMenu) menu).getMenuComponents() : menu.getComponents();

        for (java.awt.Component child : children)
        {
            if (child instanceof javax.swing.JMenuItem) into.add(((javax.swing.JMenuItem) child).getText());

            if (child instanceof javax.swing.JMenu) texts((javax.swing.JMenu) child, into);
        }
    }

    /** A road as the names of its rails, which survive a rebuild of the railway. */
    private static List<String> named(List<Edge> road)
    {
        List<String> out = new ArrayList<>();

        if (road != null) for (Edge edge : road) out.add(edge.getStart().getName() + " -> " + edge.getEnd().getName());

        return out;
    }

    private static javax.swing.JDialog awaitDialogStarting(String title) throws Exception
    {
        for (long end = System.currentTimeMillis() + 15000; System.currentTimeMillis() < end; )
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window.isShowing()
                    && String.valueOf(((javax.swing.JDialog) window).getTitle()).startsWith(title))
                {
                    return (javax.swing.JDialog) window;
                }
            }

            Thread.sleep(50);
        }

        fail("no dialog titled \"" + title + "...\" appeared; showing: " + showing());

        return null;
    }

    // ---------------------------------------------------------------- the doors

    /** Right-clicks the square on the track diagram and chooses Place (the active train), as the steps do. */
    private static void placeByRightClick(TileKey square) throws Exception
    {
        final String label = I18n.f("layout.ui.menuPlaceLocomotive", HIS_TRAIN);

        final javax.swing.JMenuItem[] place = {menuItem(square, label)};

        assertNotNull(place[0], "the right-click menu on " + name(square) + " has no " + label + " item");

        assertTrue(place[0].isEnabled(), "the right-click menu on " + name(square) + " greys " + label + ": "
            + place[0].getToolTipText());

        SwingUtilities.invokeLater(place[0]::doClick);

        for (long end = System.currentTimeMillis() + 10000; !standsOn(square) && System.currentTimeMillis() < end; )
        {
            Thread.sleep(50);
        }

        Components.drain(1);

        assertTrue(standsOn(square), "the right-click Place did not put " + HIS_TRAIN + " on " + name(square)
            + "; showing: " + showing());
    }

    /** The item of this label on the square's right-click menu on the track diagram, or null. */
    private static javax.swing.JMenuItem menuItem(TileKey square, String label) throws Exception
    {
        final javax.swing.JPopupMenu menu = overlayBox().isSelected() ? support.StationDoors.diagramMenu(ui, square)
            : support.Mouse.rightClick(labelOf(square), 15000);

        assertNotNull(menu, "a right-click on " + name(square) + " opened no menu");

        return Components.onTheEventThread(() -> itemNamed(menu, label));
    }

    /** The main window's "Show autonomy" box; with it off, the menu is the one a real right-click opens. */
    private static javax.swing.JCheckBox overlayBox() throws Exception
    {
        return (javax.swing.JCheckBox) Reflect.get(org.traincontrol.gui.autonomy.AutonomyOverlayToggle.class,
            Reflect.get(TrainControlUI.class, ui, "autonomyOverlayToggle"), "show");
    }

    /** Chooses the item of this label on the square's right-click menu on the track diagram. */
    private static void choose(TileKey square, String label) throws Exception
    {
        final javax.swing.JMenuItem item = menuItem(square, label);

        assertNotNull(item, "the right-click menu on " + name(square) + " has no " + label + " item");

        SwingUtilities.invokeAndWait(item::doClick);

        Components.drain(1);
    }

    /** The square's label on the main window's track diagram, its page shown first. */
    private static java.awt.Component labelOf(TileKey square) throws Exception
    {
        final java.lang.reflect.Method pages = Reflect.method(TrainControlUI.class, "layoutList");

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                ((javax.swing.JComboBox<?>) pages.invoke(ui)).setSelectedItem(square.getPage());
            }
            catch (ReflectiveOperationException failed)
            {
                throw new IllegalStateException(failed);
            }
        });

        final java.awt.Component[] label = new java.awt.Component[1];

        support.Settle.until(() ->
        {
            for (java.awt.Component each : ui.getDiagramTileRegistry().labelsFor(square))
            {
                if (each.isShowing() && SwingUtilities.getWindowAncestor(each) == ui) label[0] = each;
            }

            return label[0] != null;
        }, 15000);

        assertNotNull(label[0], "precondition: " + name(square) + " is not drawn in the main window");

        return label[0];
    }

    /** Which way the diagram's Change Direction on this square says the train there faces (FR-181). */
    private static Side facingShown(TileKey square) throws Exception
    {
        final Side[] shown = new Side[1];

        SwingUtilities.invokeAndWait(() ->
        {
            javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();

            ui.addAutonomyFacingItems(menu, square);

            for (javax.swing.JMenuItem item : support.Components.all(menu, javax.swing.JMenuItem.class, null))
            {
                for (Side side : Side.values())
                {
                    // The label "now facing", or a ticked radio where there is no one-click turn
                    if (I18n.f("autosetup.ui.menuChangeDirection", org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.menuSide(side.name()))
                        .equals(item.getText())) shown[0] = side;

                    if (item.isSelected() && I18n.t("autosetup.ui.facing" + side.name()).equals(item.getText()))
                    {
                        shown[0] = side;
                    }
                }
            }
        });

        return shown[0];
    }

    /** Turns the train to a heading with the diagram's Change Direction, as the steps turn a train. */
    private static void turnTo(TileKey square, Side heading) throws Exception
    {
        if (facingShown(square) == heading) return;

        final javax.swing.JMenuItem[] item = new javax.swing.JMenuItem[1];

        SwingUtilities.invokeAndWait(() ->
        {
            javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();

            if (!ui.addAutonomyFacingItems(menu, square)) return;

            // The radio where there is no one-click turn, else the one click
            item[0] = itemNamed(menu, I18n.t("autosetup.ui.facing" + heading.name()));

            java.awt.Component change = menu.getComponent(0);

            if (item[0] == null && change.isEnabled() && !(change instanceof javax.swing.JMenu))
            {
                item[0] = (javax.swing.JMenuItem) change;
            }
        });

        assertNotNull(item[0], "Change Direction on " + name(square) + " cannot turn the train to " + heading);

        SwingUtilities.invokeLater(item[0]::doClick);

        for (long end = System.currentTimeMillis() + 10000; facingShown(square) != heading
            && System.currentTimeMillis() < end; ) Thread.sleep(50);
    }

    /** Presses Why Not Moving? in the autonomy editor on this square's page, clicks the square, and reads the answer. */
    private static String whyNotMoving(TileKey square) throws Exception
    {
        final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, square.getPage(), () -> { });

        panel.setRunningLayoutSource(() -> model.getAutoLayout());
        panel.setLayoutSource(() -> model.getAutoLayout());

        java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "whyButton");

        final javax.swing.AbstractButton why = (javax.swing.AbstractButton) field.get(panel);

        SwingUtilities.invokeAndWait(why::doClick);

        SwingUtilities.invokeAndWait(() -> panel.tileClicked(square, session.getGraph().getTiles().get(square), false));

        String working = I18n.t("autolayout.ui.whyWorking");

        String said = hintOf(panel);

        for (long end = System.currentTimeMillis() + 30000; (said == null || said.contains(working))
            && System.currentTimeMillis() < end; )
        {
            Thread.sleep(100);

            Components.drain(1);

            said = hintOf(panel);
        }

        return String.valueOf(said);
    }

    /** Presses a key over a square, through the diagram's own gesture door. */
    private static Object gesture(TileKey over, int key) throws Exception
    {
        Object handled = support.WindowRailway.keyOver(ui, over, key, true);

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

        SwingUtilities.invokeAndWait(() ->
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
        for (Point point : railway().getPoints())
        {
            if (point.getCurrentLocomotive() != null) railway().moveLocomotive(null, point.getName(), true);
        }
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
    private static void putBack(org.json.JSONObject asFound) throws Exception
    {
        ArrivalSidePrompt.answerForTests(null);

        // On the event thread, where a closed editor's reload may still be walking the setup
        SwingUtilities.invokeAndWait(() ->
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

    /** Takes his train off the railway, on the event thread. */
    private static void lift()
    {
        Point was = railway().getLocomotiveLocation(train);

        if (was != null) railway().moveLocomotive(null, was.getName(), false);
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

    private static String hintOf(AutonomyEditorPanel panel) throws Exception
    {
        java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "hint");

        final String[] text = new String[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                text[0] = ((javax.swing.JLabel) field.get(panel)).getText();
            }
            catch (IllegalAccessException cannot)
            {
                throw new IllegalStateException(cannot);
            }
        });

        return text[0] == null ? null : text[0].replaceAll("<[^>]*>", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&").replace("&quot;", "\"").replaceAll("\\s+", " ").trim();
    }

    /** The dialogs on screen, for a failure message. */
    private static String showing()
    {
        StringBuilder out = new StringBuilder();

        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            if (window instanceof javax.swing.JDialog && window.isShowing())
            {
                out.append(out.length() > 0 ? ", " : "").append('"').append(((javax.swing.JDialog) window).getTitle())
                    .append('"');
            }
        }

        return out.length() == 0 ? "nothing" : out.toString();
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
