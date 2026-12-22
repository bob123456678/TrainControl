package org.traincontrol.gui.autonomyeditor;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import javax.swing.DefaultListModel;
import javax.swing.JFrame;
import javax.swing.UIManager;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.gui.autonomy.RunningLayoutSync;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;

/**
 * `AutonomyEditorPanel.gesture` (FR-345): a menu item, a window's press, a click and a key each tell the diagram, the
 * findings and the railway of what their door changed, once, whether or not the door said so.  On a fixture session and a
 * fake main window; the real one is in `ui.testAutonomySetupInTheApp`.
 */
public class testAGestureAnnouncesOnce
{
    private static final TileKey WEST = new TileKey("line", 3, 1), TRACK = new TileKey("line", 4, 1),
        EAST = new TileKey("line", 5, 1);

    private AutonomySession session;
    private AutonomyEditorPanel panel;

    /** How often the grid was asked for, the arrows alone, the findings, and the railway. */
    private int grid, arrows, checked, rebuilt;

    /** What the fake window's rebuild does. */
    private Runnable rebuild;

    @BeforeMethod
    public void setUp() throws Exception
    {
        session = org.traincontrol.automationui.testSetupTrains.aLine();
        rebuild = () -> { };

        panel = Components.onTheEventThread(() ->
        {
            ApplicationLook.installLookAndFeel();

            AutonomyEditorPanel made = new AutonomyEditorPanel(session, "line", () -> checked++);

            new JFrame().add(made);
            made.setOnDiagramChanged(() -> grid++);
            made.setOnAnnotationsChanged(() -> arrows++);
            made.setMainWindow(aWindow());
            return made;
        });
        told();
    }

    private AutonomyEditorPanel.Main aWindow()
    {
        return (AutonomyEditorPanel.Main) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {AutonomyEditorPanel.Main.class}, (proxy, method, args) ->
            {
                if ("pressFromWindow".equals(method.getName())) ((Runnable) args[1]).run();

                if ("rebuildRunningLayoutFromSetup".equals(method.getName()))
                {
                    rebuilt++;
                    rebuild.run();
                }

                return method.getReturnType() == boolean.class ? (Object) false : null;
            });
    }

    /** What was asked for since the last call, once every posted rebuild has run. */
    private String told()
    {
        Components.settle();

        String said = "grid " + grid + ", arrows " + arrows + ", findings " + checked + ", railway " + rebuilt;

        grid = arrows = checked = rebuilt = 0;

        return said;
    }

    private void onTheEditor(Runnable door)
    {
        Components.onTheEventThread(() ->
        {
            door.run();
            return null;
        });
    }

    /** Chooses a menu item of the panel's over this door. */
    private void choose(Runnable door)
    {
        onTheEditor(() -> panel.item("door", door).doClick());
    }

    /** An edit no door says anything of. */
    private void edit(int priority)
    {
        session.stations().setPointNumber(WEST, "priority", priority, 0);
    }

    /**
     * A menu item whose door writes and says nothing is announced once, however often it wrote, and checked (which on
     * the track diagram saves) once; one that writes nothing only reads the findings again.
     *
     * MUTATION: in `AutonomyEditorPanel.gesture`, return false before `placementChanged`, and this fails; so it does with
     * `item` calling `refresh` whatever `gesture` answered.
     */
    @Test
    public void testAnItemThatSaysNothingIsAnnouncedOnce()
    {
        choose(() -> edit(1));
        assertEquals(told(), "grid 1, arrows 0, findings 1, railway 1", "one silent write");

        choose(() ->
        {
            edit(2);
            session.stations().setPointName(EAST, "East");
            edit(3);
        });
        assertEquals(told(), "grid 1, arrows 0, findings 1, railway 1", "three silent writes");

        choose(() -> { });
        assertEquals(told(), "grid 0, arrows 0, findings 1, railway 0", "a door that writes nothing");
    }

    /**
     * A door that says so itself is not announced again, the light way for an arrow included, or every tile would flicker
     * (MT-334); what it writes after saying so is.
     *
     * MUTATION: drop `changesSaid = session.changesSoFar()` from `annotationsChanged` or `setupChanged`, and this fails.
     */
    @Test
    public void testADoorThatSaidSoIsNotAnnouncedAgain()
    {
        choose(() ->
        {
            session.directions().setPortalDisabled(TRACK, true);
            panel.annotationsChanged();
        });
        assertEquals(told(), "grid 0, arrows 1, findings 1, railway 1", "a door that redrew the arrows");

        choose(() ->
        {
            edit(1);
            panel.setupChanged();
        });
        assertEquals(told(), "grid 1, arrows 0, findings 1, railway 1", "a door that said the setup changed");

        choose(() ->
        {
            panel.setupChanged();
            edit(2);
        });
        assertEquals(told(), "grid 2, arrows 0, findings 1, railway 1", "a door that wrote after it said so");
    }

    /**
     * A gesture inside another, as a press posted under a question, leaves the outer door's edits to be announced.
     *
     * MUTATION: in `gesture`, take the count anew whatever `outer` says, or leave `inGesture` false at its end, and this
     * fails.
     */
    @Test
    public void testAGestureInsideAnotherAddsToIt()
    {
        onTheEditor(() -> panel.pressedFrom(null, () ->
        {
            panel.pressedFrom(null, () -> { });
            edit(1);
            panel.pressedFrom(null, () -> { });
        }));
        assertEquals(told(), "grid 1, arrows 0, findings 1, railway 1", "an edit between two presses inside a gesture");
    }

    /**
     * A window's press, a click on the diagram and each of the four keys announce what lands in them unsaid.
     *
     * MUTATION: in `pressedFrom`, `tileClicked` or a key's door (`promptNameFor`, `promptLengthFor`,
     * `promptMaxTrainLengthFor`, `showStationNameFor`), run the door without `gesture`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testEveryGestureAnnouncesWhatItsDoorForgot()
    {
        onTheEditor(() -> panel.pressedFrom(null, () -> edit(1)));
        assertEquals(told(), "grid 1, arrows 0, findings 1, railway 1", "a window's press");

        session.stations().setPointName(EAST, "East");

        Map<String, Runnable> gestures = new LinkedHashMap<>();

        gestures.put("Control+S", () -> panel.promptNameFor(WEST));
        gestures.put("Control+E", () -> panel.promptLengthFor(TRACK));
        gestures.put("Control+B", () -> panel.promptMaxTrainLengthFor(WEST));
        gestures.put("Control+N", () -> panel.showStationNameFor(TRACK));

        int priority = 1;

        for (Map.Entry<String, Runnable> gesture : gestures.entrySet())
        {
            int next = ++priority;

            canceled(gesture.getValue(), () -> edit(next));
            assertTrue(told().startsWith("grid 1, "), gesture.getKey() + " did not announce what its door forgot");
        }

        // The click announces its own write before the list comes back, and then what lands under the list
        onTheEditor(() -> panel.armBlockerPick(WEST));
        told();
        canceled(() -> panel.tileClicked(EAST, session.getGraph().getTiles().get(EAST), false), () -> edit(9));
        assertTrue(told().startsWith("grid 2, "), "a click did not announce what its door forgot");
    }

    /** Runs a door on the event thread, does `meanwhile` there under its question, and cancels the question. */
    private void canceled(Runnable door, Runnable meanwhile)
    {
        try (Answering answering = Answering.start(message ->
        {
            onTheEditor(meanwhile);
            return Answering.press(UIManager.getString("OptionPane.cancelButtonText"));
        }))
        {
            onTheEditor(door);
            assertEquals(answering.asked().size(), 1, "precondition: the door did not ask once: " + answering.asked());
        }
    }

    /**
     * Control+S, Control+E and Control+B bring the findings up to date, as their menu items do (OB-634).
     *
     * MUTATION: in `AutonomyEditorPanel.key`, drop the `refresh()`, and all three fail.
     */
    @Test(timeOut = 60000)
    public void testANameGivenByItsKeyLeavesTheFindings() throws Exception
    {
        assertTheFindingsFollow(() -> panel.promptNameFor(WEST), "Ashby");
    }

    /** The same for a length: the squares behind a station trains turn round at that have none are counted. */
    @Test(timeOut = 60000)
    public void testALengthGivenByItsKeyLeavesTheFindings() throws Exception
    {
        session.lengths().setTileLength(new TileKey("line", 6, 1), 2);
        session.stations().setTurning(WEST, true, false);

        assertTheFindingsFollow(() -> panel.promptLengthFor(TRACK), "3");
    }

    /** The same for a maximum train length: a station with none is listed once any track is measured. */
    @Test(timeOut = 60000)
    public void testAMaximumGivenByItsKeyLeavesTheFindings() throws Exception
    {
        session.lengths().setTileLength(new TileKey("line", 6, 1), 2);

        assertTheFindingsFollow(() -> panel.promptMaxTrainLengthFor(WEST), "4");
    }

    private void assertTheFindingsFollow(Runnable key, String answer) throws Exception
    {
        onTheEditor(panel::refresh);

        String before = findings();
        Function<String, Answering.Answer> typed = message -> Answering.type(answer);

        try (Answering answering = Answering.start(typed))
        {
            onTheEditor(key);
        }

        String shown = findings();

        onTheEditor(panel::refresh);
        assertNotEquals(findings(), before, "precondition: the answer changes no finding");
        assertEquals(shown, findings(), "the findings are as they were before the key's answer");
    }

    /** The findings as listed. */
    private String findings() throws Exception
    {
        DefaultListModel<?> listed = (DefaultListModel<?>) Reflect.get(AutonomyEditorPanel.class, panel, "findingsModel");

        return Components.onTheEventThread(() -> Collections.list(listed.elements()).toString());
    }

    /**
     * A throttle's turn while a key's question is open, then canceled, announces nothing: the turn goes to the railway
     * its own way.
     *
     * MUTATION: in `SetupTrains.recordTheTurn`, leave `owner.changes` where the write took it, and this fails; so it does
     * with `key` calling `refresh` for a door that changed nothing.
     */
    @Test(timeOut = 60000)
    public void testATurnUnderACanceledQuestionAnnouncesNothing()
    {
        session.trains().placeLocomotive(WEST, "ICE");
        session.trains().setFacing(WEST, Side.E);

        canceled(() -> panel.promptNameFor(WEST), () -> assertEquals(session.trains().flipFacing("ICE", null), WEST));

        assertEquals(session.trains().getFacing(WEST), Side.W, "precondition: the train was not turned");
        assertEquals(told(), "grid 0, arrows 0, findings 0, railway 0", "a canceled question announced the turn");
    }

    /**
     * A train the rebuild cannot put back is written into the setup under the question that follows the change, and that
     * asks for no second rebuild; an edit made meanwhile does.
     *
     * MUTATION: in `rebuildRunningLayoutSoon`, drop the line that adds the rebuild's writes to `changesSaid`, and the first
     * half fails; set it to `session.changesSoFar()` instead, and the second does.
     */
    @Test(timeOut = 60000)
    public void testATrainNotPutBackAsksForNoSecondRebuild()
    {
        session.stations().setPointName(EAST, "East");
        session.trains().placeLocomotive(WEST, "ICE");

        // The rebuild's own recorder, over a railway without the train's square
        rebuild = () -> RunningLayoutSync.recordTheTrainsNotPutBack(Layout.forSettings(),
            Collections.singletonMap("ICE", new String[] {"West", null, null, WEST.toString(), "E"}),
            Collections.singleton("ICE"), session, null);

        onTheEditor(() -> panel.armBlockerPick(WEST));
        told();
        canceled(() -> panel.tileClicked(EAST, session.getGraph().getTiles().get(EAST), false), () -> { });

        assertEquals(session.trains().getFacing(WEST), Side.E, "precondition: the rebuild recorded no train");
        assertTrue(told().matches("grid 1, arrows 0, findings \\d+, railway 1"), "the rebuild's own write was announced");

        choose(() ->
        {
            panel.setupChanged();
            edit(1);
            askAndCancel();
        });
        assertTrue(told().startsWith("grid 2, "), "an edit before the rebuild was taken for the rebuild's own");
    }

    /**
     * Unavailable while's Pick on the Diagram from the track diagram: the gesture's end leaves the redraw to the one
     * posted behind the editor it opens, so the main window does not redraw first, nor twice.
     *
     * MUTATION: in `EditorPrompts.promptBlockingPoints`, drop the line that sets `changesSaid`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAPickHandedToTheEditorIsAnnouncedBehindIt()
    {
        session.stations().setPointName(EAST, "East");

        int[] atTheEnd = {-1};

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"))))
        {
            onTheEditor(() ->
            {
                panel.setMenuOnly(true);
                panel.pressedFrom(null, () -> panel.prompts.promptBlockingPoints(WEST));
                atTheEnd[0] = grid;
            });
            assertEquals(answering.asked().size(), 1, "precondition: the list did not ask once: " + answering.asked());
        }

        assertEquals(atTheEnd[0], 0, "the diagram was redrawn before the editor could show");
        assertTrue(told().matches("grid 1, arrows 0, findings \\d+, railway 1"), "the answer was not announced once behind it");
    }

    /** On the event thread: waits as a question does, letting what is posted run, and is answered by nothing. */
    private static void askAndCancel()
    {
        java.awt.SecondaryLoop question = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();

        // Behind the rebuild already posted
        javax.swing.SwingUtilities.invokeLater(question::exit);
        question.enter();
    }
}
