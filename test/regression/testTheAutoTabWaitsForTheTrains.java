package regression;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.awt.event.ActionListener;
import java.awt.event.ItemListener;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.DefaultComboBoxModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RemoteDeviceCollection;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyOverlayToggle;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import static support.Answering.answeringYes;
import static support.Answering.closingEveryQuestion;
import static support.AutonomyPanel.closeTheEditor;
import support.Components;
import support.EditorWindow;
import support.FastSimulation;
import support.FaultWatch;
import support.MainWindow;
import static support.MainWindow.WAITING_FOR_THE_TRAINS;
import static support.MainWindow.control;
import static support.MainWindow.showsSomethingRuns;
import support.Pixels;
import support.ProgramConstants;
import support.Reflect;
import support.SandboxedWindow;
import support.Settle;

/**
 * The Auto tab waits for the trains at both ends of a run it did not see coming: a Start that starts nothing gives it
 * back, and a hand send grays it from its click.  The rule itself, and a whole run, are claimed in
 * `regression.testNoSetupEditDuringARun`, whose helpers these share.  Its own class: each test drives a real run in
 * its window, and every window keeps its threads, so a class of many runs out of heap.
 *
 * @author Adam
 */
public class testTheAutoTabWaitsForTheTrains
{
    /**
     * A Start that starts nothing gives Start and the Auto tab back: every train to run was skipped (here each with no
     * speed), and the railway must clear its own flag, or Start stays grayed and the Auto tab says to wait for trains
     * that are not moving.
     *
     * MUTATION: leave Start's buttons as they are when nothing started, or say nothing, and this fails.
     */
    @Test
    public void testAStartThatStartsNothingGivesTheAutoTabBack() throws Exception
    {
        final Map<Locomotive, Integer> speeds = new LinkedHashMap<>();

        final AtomicBoolean going = new AtomicBoolean(true);

        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            // EVERY TRAIN TO RUN SKIPPED, for want of a speed
            for (Locomotive loc : railway.getLocomotivesToRun())
            {
                speeds.put(loc, loc.getPreferredSpeed());

                loc.setPreferredSpeed(0);
            }

            assertFalse(speeds.isEmpty(), "precondition: no train is in the run list, so Start would be refused before it"
                + " dispatched");

            final Map<String, String> atRest = tooltipsOfWhatWaits(ui);

            // GRACEFUL STOP WATCHED, so its offer and its going are both seen however fast they come
            final JComponent stop = control(ui, "gracefulStop");

            final List<Object> offered = Collections.synchronizedList(new ArrayList<>());

            final PropertyChangeListener watch = event -> offered.add(event.getNewValue());

            Components.run(() -> stop.addPropertyChangeListener("enabled", watch));

            final List<String> answered = answeringYes(() -> MainWindow.press(ui, "startAutonomyActionPerformed"));

            final JComponent startButton = control(ui, "startAutonomy");

            // WHAT IT SAYS, read and closed - started once Start's own questions are answered
            final List<String> said = Collections.synchronizedList(new ArrayList<String>());

            closingEveryQuestion(said, new ArrayList<String>(), going);

            Settle.until(() -> offered.contains(Boolean.TRUE) && !stop.isEnabled() && startButton.isEnabled(), 10000);

            assertTrue(offered.contains(Boolean.TRUE), "precondition: Start did not dispatch its run - Graceful Stop was"
                + " never offered");

            assertFalse(railway.isRunning(), "precondition: a train ran, though every train to run had no speed");

            assertFalse(stop.isEnabled(), "a Start that started nothing left Graceful Stop offered (RSA27-C1)");

            assertTrue(startButton.isEnabled(), "a Start that started nothing left Start greyed (RSA27-C1)");

            assertTheAutoTabIsBack(ui, atRest, "a Start that started nothing (RSA27-C1)");

            Components.run(() -> stop.removePropertyChangeListener("enabled", watch));

            final String nothing = I18n.t("autolayout.ui.errorNothingStarted");

            // Start's own answerer may close the message before the watcher above begins, so both lists count
            Settle.until(() -> said.contains(nothing) || answered.contains(nothing), 5000);

            assertTrue(said.contains(nothing) || answered.contains(nothing), "a Start that started nothing said nothing"
                + " - only the log said why: " + said + " " + answered);
        }, ui ->
        {
            going.set(false);

            for (Map.Entry<Locomotive, Integer> was : speeds.entrySet())
            {
                was.getKey().setPreferredSpeed(was.getValue());
            }

        });
    }

    /**
     * A hand send grays the Auto tab from its click, not once its train sets off: the dispatch sets the route first
     * (seconds on a long one), so the settings would be offered and then refused.  Given back at the train's arrival.
     *
     * MUTATION: leave the Auto tab to the train's departure, or never count the hand send down, and this fails.
     */
    @Test
    public void testAHandSendGreysTheAutoTabFromItsClick() throws Exception
    {
        final FastSimulation[] unpaced = new FastSimulation[1];

        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final Layout railway = ui.getModel().getAutoLayout();

            // UNPACED: the claim is about the click and the arrival, not the seconds the simulation waits at each sensor
            unpaced[0] = FastSimulation.unpace(railway);

            // THE LONGEST PATH ANY TRAIN MAY TAKE, so its route takes a while to set
            Locomotive train = null;

            List<Edge> path = null;

            for (Locomotive loc : railway.getLocomotivesToRun())
            {
                for (List<Edge> candidate : railway.getPossiblePaths(loc, true))
                {
                    if ((path == null || candidate.size() > path.size()) && MainWindow.<String>call(ui, "whyThisPathCannotBeTaken",
                        railway, candidate, loc) == null)
                    {
                        path = candidate;
                        train = loc;
                    }
                }
            }

            assertNotNull(path, "precondition: no train on the snapshot may take any path");

            final Map<String, String> atRest = tooltipsOfWhatWaits(ui);

            final List<Edge> chosen = path;

            final Locomotive sent = train;

            final List<String> offeredAtTheClick = Collections.synchronizedList(new ArrayList<>());

            answeringYes(() ->
            {
                ui.sendATrainByHand(railway, chosen, sent);

                // STRAIGHT AFTER THE CLICK, in the same event: before the route is set or the train sets off
                for (String name : WAITING_FOR_THE_TRAINS)
                {
                    if (control(ui, name).isEnabled()) offeredAtTheClick.add(name);
                }

                // and Start turning, as it does whenever anything runs (OB-309)
                if (!showsSomethingRuns(ui)) offeredAtTheClick.add("no turning mark on Start (OB-309)");
            });

            Settle.until(railway::isRunning, 5000);

            assertTrue(railway.isRunning(), "precondition: the hand send of " + sent.getName() + " did not set off");

            assertEquals(offeredAtTheClick, new ArrayList<String>(), "offered between a hand send's click and its train"
                + " setting off (RSA27-C2)");

            // AND GIVEN BACK at its arrival
            Settle.until(() -> !railway.isRunning(), 180000);

            assertFalse(railway.isRunning(), "precondition: " + sent.getName() + " did not arrive within three minutes");

            final JComponent first = control(ui, WAITING_FOR_THE_TRAINS[0]);

            Settle.until(first::isEnabled, 5000);

            assertTheAutoTabIsBack(ui, atRest, "the hand-sent train arrived");
        }, ui ->
        {
            if (unpaced[0] != null) unpaced[0].close();
        });
    }

    /** The tooltip of each control that waits for the trains, by the control's name. */
    private static Map<String, String> tooltipsOfWhatWaits(TrainControlUI ui)
    {
        final Map<String, String> tooltips = new LinkedHashMap<>();

        for (String name : WAITING_FOR_THE_TRAINS) tooltips.put(name, control(ui, name).getToolTipText());

        return tooltips;
    }

    private static void assertTheAutoTabIsBack(TrainControlUI ui, Map<String, String> atRest, String after)
    {
        Components.settle();

        for (String name : WAITING_FOR_THE_TRAINS)
        {
            JComponent c = control(ui, name);

            assertTrue(c.isEnabled(), name + " is still greyed after " + after);

            assertEquals(c.getToolTipText(), atRest.get(name), name + " did not get its own tooltip back");
        }
    }

    /**
     * The Auto tab's Edit Autonomy Paths in Track Diagram opens the autonomy editor, whichever editor was used last:
     * the Edit button's code opens the editor used last, the track diagram's after it.
     *
     * MUTATION: send the button to the Edit button's code, and this fails.
     */
    @Test
    public void testTheSettingsTabOpensTheAutonomyEditor() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            // THE TRACK EDITOR, USED LAST
            openTheTrackEditor(ui);

            closeTheEditor(ui);

            // THE SETTINGS TAB'S BUTTON
            answeringYes(() -> MainWindow.press(ui, "editAutonomyFromSettingsActionPerformed"));

            LayoutEditor opened = theEditor(ui);

            assertNotNull(opened, "Edit Autonomy Paths in Track Diagram opened no editor");

            assertTrue(opened.isAutonomyMode(), "Edit Autonomy Paths in Track Diagram opened the track editor, the one used"
                + " last, not the autonomy editor");

            closeTheEditor(ui);
        });
    }

    /**
     * An editor stays one editor through its own switches, and is counted open until it closes.
     *
     * Each switch hands over through the main window's teardown, which gives Edit and Edit Autonomy Paths back until
     * the posted arrival grays them again; a press in between opens a second editor, and closing the newer would let
     * Start run trains with the other still open.  So open is asked of the editor windows.  Watched through Autonomy
     * Setup to Track Diagram (both buttons pressed in the gap), back, and a page switch.
     *
     * MUTATION: ask the window's flag, not its editor windows, and this fails.
     */
    @Test
    public void testAnEditorStaysOneThroughItsSwitches() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            // EITHER BUTTON OFFERED WHILE AN EDITOR WINDOW IS THERE
            final List<String> offered = Collections.synchronizedList(new ArrayList<String>());

            final String[] during = {"opening"};

            PropertyChangeListener watch = e ->
            {
                if (Boolean.TRUE.equals(e.getNewValue()) && editorWindows(ui) > 0)
                {
                    offered.add(((AbstractButton) e.getSource()).getText() + " during " + during[0]);
                }
            };

            final AbstractButton edit = MainWindow.part(ui, "editLayoutButton");
            final AbstractButton paths = MainWindow.part(ui, "editAutonomyFromSettings");

            edit.addPropertyChangeListener("enabled", watch);
            paths.addPropertyChangeListener("enabled", watch);

            final LayoutEditor editor = openTheAutonomyEditor(ui);

            // AUTONOMY SETUP TO TRACK DIAGRAM, both buttons pressed in the hand-over's gap
            during[0] = "the switch to Track Diagram";

            final AbstractButton track = Components.withText(editor.getRootPane(), I18n.t("layout.ui.sidebarTrack"));

            assertNotNull(track, "precondition: no Track Diagram in the editor's sidebar");

            answeringYes(() ->
            {
                track.doClick();

                SwingUtilities.invokeLater(() ->
                {
                    edit.doClick();
                    paths.doClick();
                });
            });

            waitForTheSwitch(ui, editor);

            assertEquals(editorWindows(ui), 1, "Edit or Edit Autonomy Paths pressed while the autonomy editor handed over to"
                + " Track Diagram opened a second editor (RSA28-B1)");

            assertFalse(editor.isAutonomyMode(), "precondition: the editor did not arrive at Track Diagram");

            // TRACK DIAGRAM TO AUTONOMY SETUP
            during[0] = "the switch to Autonomy Setup";

            final AbstractButton setup = Components.withText(editor.getRootPane(), I18n.t("layout.ui.sidebarAutonomy"));

            assertNotNull(setup, "precondition: no Autonomy Setup in the editor's sidebar");

            answeringYes(() -> setup.doClick());

            waitForTheSwitch(ui, editor);

            assertTrue(editor.isAutonomyMode(), "precondition: the editor did not arrive at Autonomy Setup");

            // A PAGE SWITCH
            during[0] = "a page switch";

            answeringYes(() -> EditorWindow.call(editor, "stepPage", 1));

            waitForTheSwitch(ui, editor);

            assertEquals(editorWindows(ui), 1, "precondition: the switches left " + editorWindows(ui) + " editors");

            // THE GATE SHUT WHILE IT IS OPEN
            assertTrue(ui.editorWindows().isLayoutEditorOpen(), "the gate does not see the editor that is open (RSA28-B1)");

            assertEquals(offered, new ArrayList<String>(), "Edit or Edit Autonomy Paths was offered while an editor was open"
                + " (RSA28-B1)");

            // AND THE CLOSE - the window's own - GIVES BOTH BACK
            during[0] = "the close";

            answeringYes(() -> EditorWindow.call(editor, "confirmExit"));

            waitForTheSwitch(ui, editor);

            assertEquals(editorWindows(ui), 0, "the editor did not close");

            assertTrue(edit.isEnabled() && paths.isEnabled(), "Edit or Edit Autonomy Paths is still greyed once the editor"
                + " closed");

            // AND A CLOSE THAT GIVES EDIT BACK BEFORE ITS WINDOW GOES - a switch to a page that has gone, a build that
            // failed: asked again once the window has gone
            during[0] = "an editor given up on";

            final LayoutEditor again = openTheTrackEditor(ui);

            answeringYes(() -> EditorWindow.call(again, "confirmExitWithoutAsking"));

            Components.drain(10);

            assertEquals(editorWindows(ui), 0, "precondition: the editor given up on is still there");

            assertTrue(edit.isEnabled() && paths.isEnabled(), "Edit or Edit Autonomy Paths is still greyed once an editor"
                + " that gave them back before its window went has gone (RSA28-B1)");

            assertEquals(offered, new ArrayList<String>(), "Edit or Edit Autonomy Paths was offered while an editor was open"
                + " (RSA28-B1)");
        });
    }

    /**
     * A Save and Continue at a switch leaves nothing to ask at a close in the switch's gap: the save must take the undo
     * point again, or the close asks *"lose every change since your last save"*.
     *
     * MUTATION: keep the old undo point at a Save and Continue, and this fails.
     */
    @Test
    public void testASaveAtASwitchLeavesNothingToAskAtTheClose() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final LayoutEditor editor = openTheAutonomyEditor(ui);

            // AN EDIT: a station's longest train
            final AutonomySession session = ui.getAutonomySession();

            TileKey station = null;

            for (TileKey tile : session.getReducer().getPoints().keySet())
            {
                if (station == null && session.getStore().isStation(tile)) station = tile;
            }

            assertNotNull(station, "precondition: no station in the setup");

            final TileKey edited = station;

            final Object was = session.stations().getPointProperty(edited, "maxTrainLength");

            final int length = was instanceof Number && ((Number) was).intValue() == 7 ? 6 : 7;

            Components.run(() -> session.stations().setPointProperty(edited, "maxTrainLength", length));

            assertTrue(EditorWindow.hasUnsavedAutonomyWork(editor), "precondition: the edit is not unsaved work");

            final AbstractButton track = Components.withText(editor.getRootPane(), I18n.t("layout.ui.sidebarTrack"));

            // TRACK DIAGRAM, SAVE AND CONTINUE (the question's first answer), AND THE CLOSE IN THE SWITCH'S GAP
            List<String> asked = clickAndCloseInTheSwitchsGap(track, editor);

            assertFalse(asked.contains(I18n.t("autosetup.ui.confirmExitWithoutSaving")), "a close straight after Save and"
                + " Continue asked to throw away everything changed since the last save (RSA28-C1): " + asked);

            assertEquals(asked.size(), 1, "the close asked something after Save and Continue, or the switch asked nothing: "
                + asked);

            assertEquals(asked.get(0), I18n.t("layout.ui.confirmSwitchWithUnsavedWork"), "precondition: the switch's question"
                + " was not the first");

            waitForTheSwitch(ui, editor);

            Object kept = session.stations().getPointProperty(edited, "maxTrainLength");

            assertTrue(kept instanceof Number && ((Number) kept).intValue() == length, "the saved edit was lost: " + kept);

            assertEquals(editorWindows(ui), 0, "the editor did not close");
        });
    }

    /**
     * An editor that fails to build leaves no frame behind: the main window counts every editor frame, so one left by a
     * build that threw keeps Edit grayed for the session.  Driven through the real door with a page the model does not
     * have, chosen in the page list with its listeners off.
     *
     * MUTATION: let the build's failure leave its frame, and this fails.
     */
    @Test
    public void testAnEditorThatFailsToBuildLeavesNoFrame() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            // A PAGE THE MODEL DOES NOT HAVE, chosen with the list's listeners off
            openTheEditorOnAPageChosenWithTheListenersOff(ui, "No such page (RSA29-C1)");

            assertEquals(editorWindows(ui), 0, "an editor that failed to build left its frame (RSA29-C1)");

            assertFalse(ui.editorWindows().isLayoutEditorOpen(), "the gate counts an editor that failed to build (RSA29-C1)");

            assertTrue(bothEditButtonsAreOffered(ui), "Edit or Edit Autonomy Paths is greyed after an"
                + " editor failed to build (RSA29-C1)");
        });
    }

    /**
     * An editor whose build raises an Error, rather than an exception, gives Edit back and opens the gate:
     * `openLayoutEditor`'s catch must take an Error too.  Driven with a page whose first use raises an
     * `AssertionError`.
     *
     * MUTATION: catch only exceptions there again, and this fails.
     */
    @Test
    public void testAnEditorWhoseBuildRaisesAnErrorGivesEditBack() throws Exception
    {
        final String failing = "Fails to build (RSA30-C6)";

        SandboxedWindow.with("live-snapshot", copy -> copy.simulated(), ui ->
        {
            // A PAGE WHOSE FIRST USE RAISES AN ERROR
            thePages(ui).add(new LayoutDiagram(failing, 12, 8, null, ui.getModel())
            {
                @Override
                public boolean getShowAddress()
                {
                    throw new AssertionError("RSA30-C6: an Error in the editor's build");
                }
            }, failing, failing);

            openTheEditorOnAPageChosenWithTheListenersOff(ui, failing);

            Components.settle();
            FaultWatch.takeExpected("RSA30-C6: an Error in the editor's build");

            assertEquals(editorWindows(ui), 0, "an editor whose build raised an Error left its frame");

            assertFalse(MainWindow.<Boolean>part(ui, "editorOnItsWay"), "an editor whose build raised an Error is still on its way, so every"
                + " train is refused 'Close the editor first' (RSA30-C6)");

            assertTrue(bothEditButtonsAreOffered(ui), "Edit or Edit Autonomy Paths is greyed after an"
                + " editor's build raised an Error (RSA30-C6)");
        }, ui ->
        {
            if (ui != null) thePages(ui).delete(failing);
        });
    }

    /**
     * An editor whose posted build (the drawing, after the frame is made) raises an Error gives Edit back and opens
     * the gate: `render`'s catch must take Errors too.  Driven with a page whose size raises an `AssertionError`.
     *
     * MUTATION: let `render`'s catch take exceptions only again, and this fails.
     */
    @Test
    public void testAnEditorWhoseDrawingRaisesAnErrorGivesEditBack() throws Exception
    {
        final String failing = "Fails to draw (RSA31-C3)";

        // THE OPERATOR WANTS THE MAIN WINDOW ON TOP, put back as it was in the finally
        final String onTopKey = Preference.ALWAYS_ON_TOP.key;
        final String onTopWas = TrainControlUI.getPrefs().get(onTopKey, null);

        SandboxedWindow.with("live-snapshot", copy ->
        {
            copy.simulated();

            TrainControlUI.getPrefs().putBoolean(onTopKey, true);
        }, ui ->
        {
            thePages(ui).add(aPageThatFailsToDraw(failing, ui), failing, failing);

            openTheEditorOnAPageChosenWithTheListenersOff(ui, failing);

            Components.settle();
            FaultWatch.takeExpected("an Error in the drawing");

            assertEquals(editorWindows(ui), 0, "an editor whose drawing raised an Error left its frame, counted as open"
                + " (RSA31-C3)");

            assertFalse(ui.editorWindows().isLayoutEditorOpen(), "the gate counts an editor whose drawing raised an Error (RSA31-C3)");

            assertTrue(bothEditButtonsAreOffered(ui), "Edit or Edit Autonomy Paths is greyed after an"
                + " editor's drawing raised an Error (RSA31-C3)");

            // AND THE MAIN WINDOW BACK ON TOP: opening took the setting off, and the window that failed to
            // draw is the only one that can put it back as it goes
            assertTrue(ui.isAlwaysOnTop(), "after an editor failed to draw, the main window is not put back on top as"
                + " the operator's setting asks");
        }, ui ->
        {
            if (onTopWas == null) TrainControlUI.getPrefs().remove(onTopKey);
            else TrainControlUI.getPrefs().put(onTopKey, onTopWas);

            if (ui != null) thePages(ui).delete(failing);
        });
    }

    /**
     * A page switch that raises an Error gives the window up, as one that throws an exception does: `arriveAt` must
     * catch more than `RuntimeException`, or the window is left half switched and counted as an open editor.
     *
     * MUTATION: let `arriveAt`'s catch take exceptions only again, and this fails.
     */
    @Test
    public void testAPageSwitchThatRaisesAnErrorGivesTheWindowUp() throws Exception
    {
        final String failing = "Fails to draw on a switch (RSA31-C3)";

        SandboxedWindow.with("live-snapshot", copy -> copy.simulated(), ui ->
        {
            final LayoutEditor editor = openTheTrackEditor(ui);

            thePages(ui).add(aPageThatFailsToDraw(failing, ui), failing, failing);

            final Throwable thrown = whatIsThrownBy(() -> EditorWindow.arriveAt(editor, failing, false));

            Components.drain(10);
            Thread.sleep(500);
            Components.drain(10);

            assertTrue(thrown instanceof AssertionError, "precondition: the switch did not raise the page's Error: "
                + thrown);

            assertEquals(editorWindows(ui), 0, "a page switch that raised an Error left its window, half switched and"
                + " counted as open (RSA31-C3)");

            assertTrue(control(ui, "editLayoutButton").isEnabled(), "Edit is greyed after a page switch raised an Error"
                + " (RSA31-C3)");
        }, ui ->
        {
            if (ui != null) thePages(ui).delete(failing);
        });
    }

    /** What this throws, or null. */
    private static Throwable whatIsThrownBy(Components.Action action)
    {
        return Components.onTheEventThread(() ->
        {
            try
            {
                action.run();

                return null;
            }
            catch (Exception | AssertionError thrown)
            {
                return thrown;
            }
        });
    }

    private static boolean bothEditButtonsAreOffered(TrainControlUI ui)
    {
        return control(ui, "editLayoutButton").isEnabled() && control(ui, "editAutonomyFromSettings").isEnabled();
    }

    /** The model's pages. */
    @SuppressWarnings("unchecked")
    private static RemoteDeviceCollection<LayoutDiagram, String> thePages(TrainControlUI ui)
        throws ReflectiveOperationException
    {
        return (RemoteDeviceCollection<LayoutDiagram, String>) Reflect.get(MarklinControlStation.class, ui.getModel(), "layoutDB");
    }

    /** A page whose size, asked by the editor's drawing, raises an Error - asked by anything else, answers. */
    private static LayoutDiagram aPageThatFailsToDraw(String name, TrainControlUI ui)
    {
        return new LayoutDiagram(name, 12, 8, null, ui.getModel())
        {
            @Override
            public int getSx()
            {
                for (StackTraceElement step : Thread.currentThread().getStackTrace())
                {
                    if ("drawGrid".equals(step.getMethodName())) throw new AssertionError("an Error in the drawing");
                }

                return super.getSx();
            }
        };
    }

    /**
     * A Save and Continue at the track editor's switch leaves nothing to ask at a close in the switch's gap: the save
     * must clear the undo history as the arrival does, or the close asks *"Are you sure you want to close the editor
     * without saving changes?"*.  A tile is turned through `rotate`, then Autonomy Setup, Save and Continue.
     *
     * MUTATION: keep the undo history at a Save and Continue, and this fails.
     */
    @Test
    public void testATrackSaveAtASwitchLeavesNothingToAskAtTheClose() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final LayoutEditor editor = openTheTrackEditor(ui);

            // A TILE TURNED through the editor's own rotate: a station on the page shown
            final LayoutDiagram page = editor.getMarklinLayout();

            final AutonomySession session = ui.getAutonomySession();

            TileKey square = null;

            for (TileKey tile : session.getReducer().getPoints().keySet())
            {
                if (square == null && page.getName().equals(tile.getPage())
                    && page.getComponent(tile.getX(), tile.getY()) != null) square = tile;
            }

            assertNotNull(square, "precondition: no sensor on " + page.getName());

            final TileKey turned = square;

            final int before = page.getComponent(turned.getX(), turned.getY()).getOrientation();

            Components.run(() -> editor.rotate(EditorWindow.square(editor, turned.getX(), turned.getY())));

            assertTrue(editor.canUndo(), "precondition: the turn is not in the editor's undo history");

            final AbstractButton setup = Components.withText(editor.getRootPane(), I18n.t("layout.ui.sidebarAutonomy"));

            assertNotNull(setup, "precondition: no Autonomy Setup in the editor's sidebar");

            // AUTONOMY SETUP, SAVE AND CONTINUE (the question's first answer), AND THE CLOSE IN THE SWITCH'S GAP
            List<String> asked = clickAndCloseInTheSwitchsGap(setup, editor);

            assertFalse(asked.contains(I18n.t("layout.ui.confirmExitWithoutSaving")), "a close straight after the track"
                + " editor's Save and Continue asked to close without saving (RSA29-C2): " + asked);

            assertEquals(asked.size(), 1, "the close asked something after Save and Continue, or the switch asked nothing: "
                + asked);

            assertEquals(asked.get(0), I18n.t("layout.ui.confirmSwitchWithUnsavedWork"), "precondition: the switch's question"
                + " was not the first");

            waitForTheSwitch(ui, editor);

            assertEquals(editorWindows(ui), 0, "the editor did not close");

            LayoutDiagram reread = ui.getModel().getLayout(turned.getPage());

            assertTrue(reread != null && reread.getComponent(turned.getX(), turned.getY()) != null
                && reread.getComponent(turned.getX(), turned.getY()).getOrientation() != before, "the saved turn was lost");
        });
    }

    /** How many editor windows of this window are still there. */
    private static int editorWindows(TrainControlUI ui)
    {
        int count = 0;

        for (LayoutEditor editor : EditorWindow.editors())
        {
            if (EditorWindow.<Object>part(editor, "parent") == ui) count++;
        }

        return count;
    }

    /** Chooses `page` in the page list with its listeners off, presses Edit, and puts the list back as it was. */
    private static void openTheEditorOnAPageChosenWithTheListenersOff(final TrainControlUI ui, final String page)
        throws Exception
    {
        final JComboBox<String> list = MainWindow.part(ui, "LayoutList");

        final Object[] was = new Object[1];
        final ActionListener[][] actions = new ActionListener[1][];
        final ItemListener[][] items = new ItemListener[1][];

        Components.run(() ->
        {
            was[0] = list.getSelectedItem();
            actions[0] = list.getActionListeners();
            items[0] = list.getItemListeners();

            for (ActionListener l : actions[0]) list.removeActionListener(l);
            for (ItemListener l : items[0]) list.removeItemListener(l);

            ((DefaultComboBoxModel<String>) list.getModel()).addElement(page);
            list.setSelectedItem(page);
        });

        try
        {
            answeringYes(() -> openEditor(ui, false));

            Components.drain(10);
            Thread.sleep(1000);
            Components.drain(10);
        }
        finally
        {
            Components.run(() ->
            {
                ((DefaultComboBoxModel<String>) list.getModel()).removeElement(page);
                list.setSelectedItem(was[0]);

                for (ActionListener l : actions[0]) list.addActionListener(l);
                for (ItemListener l : items[0]) list.addItemListener(l);
            });
        }
    }

    /** Presses `button` and closes `editor` in one answerer run, the close landing in the switch's gap; what was asked. */
    private static List<String> clickAndCloseInTheSwitchsGap(final AbstractButton button,
        final LayoutEditor editor) throws Exception
    {
        return answeringYes(() ->
        {
            button.doClick();

            EditorWindow.call(editor, "confirmExit");
        });
    }

    /**
     * Waits until an editor's switch has arrived, or not, and the refresh behind it is done.
     */
    private static void waitForTheSwitch(TrainControlUI ui, LayoutEditor editor) throws Exception
    {
        final AtomicInteger refreshes = MainWindow.part(ui, "refreshesUnderWay");

        Settle.until(() -> !isSwitching(editor) && refreshes.get() == 0, 30000);

        Components.drain(10);
        Thread.sleep(2000);
        Components.drain(10);
    }

    /**
     * The strip above the track diagram holds its buttons to the page's own button height, at every display scaling
     * (OB-313).  Asked at the checkbox size a 100% display gives: the look and feel's own 12-point Segoe UI.
     *
     * MUTATION: hold the button to the checkbox again, and this fails.
     */
    @Test
    public void testTheStripsButtonsAreAsTallAsThePagesOwn() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomyOverlayToggle strip = MainWindow.part(ui, "autonomyOverlayToggle");

            assertNotNull(strip, "precondition: the track diagram has no strip");

            final JComponent edit = control(ui, "editLayoutButton");

            final JCheckBox show = part(strip, "show");
            final JButton run = part(strip, "run");

            final int[] heights = new int[4];
            final Insets[] padding = new Insets[2];

            Components.run(() ->
            {
                // A 100% DISPLAY's checkbox
                show.setFont(new javax.swing.plaf.FontUIResource("Segoe UI", Font.PLAIN, 12));

                strip.syncRun();

                JButton load = new JButton("Load");
                strip.styleAsRunButton(load);

                heights[0] = edit.getPreferredSize().height;
                heights[1] = run.getPreferredSize().height;
                heights[2] = load.getPreferredSize().height;
                heights[3] = show.getPreferredSize().height;

                padding[0] = run.getMargin();
                padding[1] = load.getMargin();
            });

            assertTrue(run.isVisible(), "precondition: the strip shows no button");

            assertEquals(heights[1], heights[0], "at a 100% display's checkbox (" + heights[3] + " px) the strip's button is "
                + heights[1] + " px tall and the page's Edit " + heights[0] + " - too narrow vertically (OB-313)");

            assertEquals(heights[2], heights[0], "the banner's button, styled as the strip's, is " + heights[2] + " px tall"
                + " and the page's Edit " + heights[0] + " (OB-313)");

            assertTrue(padding[0].top >= 2 && padding[0].bottom >= 2 && padding[1].top >= 2 && padding[1].bottom >= 2,
                "the strip's buttons have no padding above and below their text: " + padding[0] + ", " + padding[1]);
        });
    }

    /**
     * A button held to the app's button height keeps that height, and takes the width its text asks, after its text and
     * its font change: a later language or font swap does not leave it at the width it was held at (OB-313).
     *
     * MUTATION: in `holdToButtonHeight`, leave out the listener, and the button keeps its first width.
     */
    @Test
    public void testAHeldButtonFollowsItsTextAndFont() throws Exception
    {
        final int tall = ProgramConstants.integer(AutonomyOverlayToggle.class, "BUTTON_HEIGHT");

        Dimension[] sizes = Components.onTheEventThread(() ->
        {
            JButton held = new JButton("Edit");
            Reflect.call(AutonomyOverlayToggle.class, null, "holdToButtonHeight", held);
            Dimension first = held.getPreferredSize();
            held.setText("Edit the whole layout");
            held.setFont(held.getFont().deriveFont(held.getFont().getSize2D() * 2));
            // The same button never held: what its new text and font ask for
            JButton free = new JButton(held.getText());
            free.setFont(held.getFont());
            return new Dimension[] {first, held.getPreferredSize(), free.getPreferredSize()};
        });

        assertTrue(sizes[2].height > tall, "precondition: the bigger font asks for " + sizes[2].height + " px, no more than "
            + tall);
        assertEquals(sizes[0].height, tall, "the held button is " + sizes[0].height + " px tall");
        assertEquals(sizes[1].width, sizes[2].width, "after its text and font changed the held button is " + sizes[1].width
            + " px wide, its text asks " + sizes[2].width + " (held at " + sizes[0].width + ")");
        assertEquals(sizes[1].height, tall, "after its text and font changed the held button is " + sizes[1].height
            + " px tall");
    }

    /**
     * The banner's Load is in Start's bold, like the strip's Fix it, even when it is styled before Start is bound
     * (OB-391).  A strip with no window, its Start in the window's own font.
     *
     * MUTATION: style the banner's button in `show.getFont()` before Start is bound in `styleAsRunButton`, and this
     * fails.
     */
    @Test
    public void testTheFixItButtonsAreInTheBannersFont() throws Exception
    {
        final Font startsFont = new Font("Segoe UI", Font.BOLD, 12);
        final Font[] fonts = new Font[3];
        final String[] said = new String[2];

        Components.run(() ->
        {
            AutonomyOverlayToggle strip = new AutonomyOverlayToggle(null);

            // Styled first, as at start-up, before a layout binds Start
            JButton load = new JButton(I18n.t("autosetup.ui.btnLoadConfiguration"));
            strip.styleAsRunButton(load);

            JButton start = new JButton("Start");
            start.setFont(startsFont);

            // Nothing running, so Stop is grayed and the strip stands in for Start
            JButton stop = new JButton("Stop");
            stop.setEnabled(false);

            strip.setLoaded(true);
            strip.bindRunButtons(start, stop);

            JButton run = part(strip, "run");

            fonts[2] = run.getFont();
            said[1] = run.getText();

            strip.setFindings(1, 0, 1, 0, null);

            fonts[0] = load.getFont();
            fonts[1] = run.getFont();
            said[0] = run.getText();
        });

        assertEquals(said[0], I18n.t("autosetup.ui.btnFixSetup"), "precondition: with an error the strip does not offer"
            + " Fix it");

        assertEquals(fonts[0], startsFont, "the banner's button, styled"
            + " before Start was bound, is not in Start's bold: " + fonts[0]);

        assertEquals(fonts[1], fonts[0], "the strip's Fix it is set in " + fonts[1] + ", the banner's button in "
            + fonts[0]);

        assertEquals(fonts[2], startsFont, "the strip's " + said[1] + " no"
            + " longer takes Start's own font");
    }

    /** A part of the strip: its button that stands in for Start, Stop or Fix it ("run"), its checkbox ("show"). */
    @SuppressWarnings("unchecked")
    private static <T> T part(AutonomyOverlayToggle strip, String name)
    {
        try
        {
            return (T) Reflect.get(AutonomyOverlayToggle.class, strip, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the strip: " + missing, missing);
        }
    }

    /**
     * The turning mark turns about its own center (MT-650): every frame, at the sizes the two buttons use and at 100%
     * to 200% scaling, where the ink sits, turned back by the frame's angle, must be the same each time.
     *
     * MUTATION: draw the arc with `drawArc` on whole pixels again, and this fails.
     */
    @Test
    public void testTheTurningMarkTurnsAboutItsOwnCentre() throws Exception
    {
        List<String> unsteady = new ArrayList<>();

        double worst = 0;

        for (int size : new int[] {11, 12, 13, 14, 16, 18})
        {
            for (double scale : new double[] {1.0, 1.25, 1.5, 2.0})
            {
                double spread = wobbleOfTheMark(size, scale);

                worst = Math.max(worst, spread);

                if (spread > 0.3)
                {
                    unsteady.add(String.format(Locale.ROOT, "size %d at %.0f%%: %.2f px", size, scale * 100, spread));
                }
            }
        }

        assertEquals(unsteady, new ArrayList<String>(), "the turning mark does not turn about one centre - it steps by"
            + " up to the pixels named as it turns (MT-650; worst " + String.format(Locale.ROOT, "%.2f", worst) + " px)");
    }

    /** How far, in pixels, the mark's ink strays through twelve frames from where a steady turn would keep it. */
    private static double wobbleOfTheMark(int size, double scale) throws Exception
    {
        final Class<?> mark = Class.forName("org.traincontrol.gui.widgets.TurningArc");

        final java.lang.reflect.Constructor<?> make = mark.getDeclaredConstructor(int.class);

        make.setAccessible(true);

        final Icon arc = (Icon) make.newInstance(size);

        final int side = (int) Math.ceil((size + 2) * scale) + 2;

        // The icon's own center, in the picture's pixels: painted at (1, 1), scaled
        final double center = scale * (1 + size / 2.0);

        List<double[]> turnedBack = new ArrayList<>();

        for (int frame = 0; frame < 12; frame++)
        {
            double[] ink = centerOfTheInk(Pixels.on(null, side, side, g ->
            {
                g.scale(scale, scale);
                arc.paintIcon(null, g, 1, 1);
            }));

            assertTrue(ink != null, "the turning mark drew nothing at size " + size + ", scale " + scale);

            // Where the ink sits from the center, turned back by the frame's angle (counterclockwise, y up)
            double x = ink[0] - center, y = -(ink[1] - center);

            double r = Math.toRadians((Integer) Reflect.get(mark, arc, "angle"));

            turnedBack.add(new double[] {x * Math.cos(r) + y * Math.sin(r), -x * Math.sin(r) + y * Math.cos(r)});

            Reflect.call(mark, arc, "advance");
        }

        double mx = 0, my = 0;

        for (double[] u : turnedBack)
        {
            mx += u[0] / turnedBack.size();
            my += u[1] / turnedBack.size();
        }

        double spread = 0;

        for (double[] u : turnedBack) spread = Math.max(spread, Math.hypot(u[0] - mx, u[1] - my));

        return spread;
    }

    /** Where the picture's ink sits, by how solid each pixel is, or null when nothing is drawn. */
    private static double[] centerOfTheInk(BufferedImage picture)
    {
        double ink = 0, sx = 0, sy = 0;

        for (int y = 0; y < picture.getHeight(); y++)
        {
            for (int x = 0; x < picture.getWidth(); x++)
            {
                double a = (picture.getRGB(x, y) >>> 24) / 255.0;

                ink += a;
                sx += a * (x + 0.5);
                sy += a * (y + 0.5);
            }
        }

        return ink > 0 ? new double[] {sx / ink, sy / ink} : null;
    }

    /**
     * Closing the editor while it switches to Track Diagram gives Edit and Edit Autonomy Paths back (MT-649): the
     * switch's own work is posted and arrives after a close that lands in between, and a closed window is not arrived
     * at.
     *
     * MUTATION: drop the closed-window return from `LayoutEditor.arriveAt`, and this fails.
     */
    @Test
    public void testClosingTheEditorMidSwitchGivesTheButtonsBack() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final LayoutEditor editor = openTheAutonomyEditor(ui);

            final AbstractButton track = Components.withText(editor.getRootPane(), I18n.t("layout.ui.sidebarTrack"));

            assertNotNull(track, "precondition: no Track Diagram in the editor's sidebar");

            // TRACK DIAGRAM, AND THE CLOSE BEFORE THE SWITCH'S POSTED WORK HAS RUN
            clickAndCloseInTheSwitchsGap(track, editor);

            // Until the switch has arrived, or not: its latch comes down first thing either way
            Settle.until(() -> !isSwitching(editor), 30000);

            assertFalse(isSwitching(editor), "precondition: the switch never finished");

            Components.drain(10);
            Thread.sleep(1000);
            Components.drain(10);

            assertFalse(editor.isDisplayable(), "the editor closed mid-switch was put back together after it closed"
                + " (MT-649)");

            assertTrue(control(ui, "editLayoutButton").isEnabled(), "Edit is greyed after the editor was closed while"
                + " it switched to Track Diagram (MT-649)");

            assertTrue(control(ui, "editAutonomyFromSettings").isEnabled(), "Edit Autonomy Paths in Track Diagram is"
                + " greyed after the editor was closed while it switched to Track Diagram (MT-649)");
        });
    }

    /** Whether the editor is between two pages or modes, its arrival still posted. */
    private static boolean isSwitching(LayoutEditor editor)
    {
        return EditorWindow.part(editor, "changingPage");
    }

    private static LayoutEditor openTheAutonomyEditor(TrainControlUI ui) throws Exception
    {
        answeringYes(() -> openEditor(ui, true));

        final LayoutEditor editor = theEditor(ui);

        assertNotNull(editor, "precondition: the autonomy editor did not open");

        assertTrue(editor.isAutonomyMode(), "precondition: the editor opened was not the autonomy editor");

        return editor;
    }

    private static LayoutEditor openTheTrackEditor(TrainControlUI ui) throws Exception
    {
        answeringYes(() -> openEditor(ui, false));

        final LayoutEditor editor = theEditor(ui);

        assertNotNull(editor, "precondition: the track editor did not open");

        assertFalse(editor.isAutonomyMode(), "precondition: the editor opened was not the track editor");

        return editor;
    }

    /** The window's editor once it is there, within twenty seconds, or null. */
    private static LayoutEditor theEditor(TrainControlUI ui)
    {
        final LayoutEditor[] editor = new LayoutEditor[1];

        return Settle.until(() ->
        {
            editor[0] = Components.onTheEventThread(() -> MainWindow.openEditor(ui));

            return editor[0] != null && editor[0].isDisplayable();
        }, 20000) ? editor[0] : null;
    }

    /** Opens the editor as Edit does, `autonomy` choosing which of the two. */
    private static void openEditor(TrainControlUI ui, boolean autonomy)
    {
        MainWindow.call(ui, "openLayoutEditor", null, autonomy, null, true);
    }
}
