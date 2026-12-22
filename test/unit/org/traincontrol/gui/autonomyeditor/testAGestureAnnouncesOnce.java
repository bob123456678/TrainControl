package org.traincontrol.gui.autonomyeditor;

import java.lang.reflect.Proxy;
import java.util.Collections;
import javax.swing.JFrame;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.gui.autonomy.RunningLayoutSync;
import org.traincontrol.gui.widgets.ApplicationLook;
import support.Components;

/**
 * `AutonomyEditorPanel.gesture` (FR-345): a menu item, a window's press, a click and a key each tell the diagram, the
 * findings and the railway of what their door changed, once, whether or not the door said so.  On a fixture session and a
 * fake main window; the doors that ask are in `ui.testTheEditorsQuestionsAnnounceTheirAnswers`.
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
     * MUTATION: drop `changesSaid.set` from `annotationsChanged` or `setupChanged`, and this fails.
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
     * A window's press is a gesture too.
     *
     * MUTATION: in `AutonomyEditorPanel.pressedFrom`, run the door without `gesture`, and this fails.
     */
    @Test
    public void testAWindowsPressIsAnnounced()
    {
        onTheEditor(() -> panel.pressedFrom(null, () -> edit(1)));
        assertEquals(told(), "grid 1, arrows 0, findings 1, railway 1");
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
        session.trains().placeLocomotive(WEST, "ICE");

        // The rebuild's own recorder, over a railway without the train's square
        rebuild = () -> RunningLayoutSync.recordTheTrainsNotPutBack(Layout.forSettings(),
            Collections.singletonMap("ICE", new String[] {"West", null, null, WEST.toString(), "E"}),
            Collections.singleton("ICE"), session, null);

        choose(() ->
        {
            edit(1);
            panel.placementChanged(null);
            askAndCancel();
        });
        assertEquals(session.trains().getFacing(WEST), Side.E, "precondition: the rebuild recorded no train");
        assertTrue(told().matches("grid 1, arrows 0, findings \\d+, railway 1"), "the rebuild's own write was announced");

        choose(() ->
        {
            panel.setupChanged();
            edit(2);
            askAndCancel();
        });
        assertTrue(told().startsWith("grid 2, "), "an edit before the rebuild was taken for the rebuild's own");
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
