package ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.UIManager;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.gui.autonomy.RunningLayoutSync;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;
import support.StationDoors;

/**
 * `AutonomyEditorPanel.gesture` (FR-345): a menu item, a window's press, a click and a key each tell the diagram, the
 * findings and the railway of what their door changed, once, whether or not the door said so.  On a fixture session in a
 * frame never shown, with a fake main window.
 */
public class testAGestureAnnouncesOnce
{
    private static final TileKey WEST = new TileKey("line", 3, 1), TRACK = new TileKey("line", 4, 1),
        EAST = new TileKey("line", 5, 1);
    private static final TileKey LINK = new TileKey("line", 1, 0), OTHER_LINK = new TileKey("line", 5, 0);

    /** What one announcement asks for, and what a door that changed nothing does. */
    private static final String ONCE = "grid 1, arrows 0, findings 1, railway 1",
        NOTHING = "grid 0, arrows 0, findings 0, railway 0";

    private static final Function<String, Answering.Answer> OK =
        message -> Answering.press(UIManager.getString("OptionPane.okButtonText")), YES = message -> Answering.pressAt(0);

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
        for (TileKey link : new TileKey[] {LINK, OTHER_LINK})
        {
            session.getPages().get(0).addComponent(componentType.LINK, link.getX(), link.getY(), 0, 0, 0, 0,
                accessoryDecoderType.MM2, null);
        }
        session.open(session.getPages());
        session.stations().setPointName(EAST, "East");
        // Its name on the diagram already, or a door draws it first
        session.captions().setCaption(new TileKey("line", 3, 0), WEST);
        session.save();
        rebuild = () -> { };

        panel = Components.onTheEventThread(() ->
        {
            ApplicationLook.installLookAndFeel();

            AutonomyEditorPanel made = new AutonomyEditorPanel(session, "line", () -> checked++);

            new JFrame().add(made);
            made.setOnDiagramChanged(() -> grid++);
            made.setLocomotiveNames(() -> Arrays.asList("ICE", "BR 103"));
            made.setMainWindow(aWindow());
            return made;
        });
        inThePanel("setOnAnnotationsChanged", (Runnable) () -> arrows++);
        told();
        assertEquals(unsavedLine(), "", "precondition: the setup starts unsaved");
    }

    private AutonomyEditorPanel.Main aWindow()
    {
        return (AutonomyEditorPanel.Main) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {AutonomyEditorPanel.Main.class}, (proxy, method, args) ->
            {
                if ("pressFromWindow".equals(method.getName())) ((Runnable) args[1]).run();

                if ("getAutonomySession".equals(method.getName())) return session;

                if ("trainLengths".equals(method.getName())) return Collections.emptyMap();

                if ("trainsWithoutALength".equals(method.getName())) return Collections.emptyList();

                if ("squareAtRest".equals(method.getName()))
                {
                    LayoutLabel blank = new LayoutLabel(null, (Container) args[1], 30, null, true);

                    Reflect.field(LayoutLabel.class, "component").set(blank, args[0]);
                    return blank;
                }

                if ("rebuildRunningLayoutFromSetup".equals(method.getName()))
                {
                    rebuilt++;
                    rebuild.run();
                }

                return method.getReturnType() == boolean.class ? (Object) false : null;
            });
    }

    /** What was asked for since the last call, once everything posted has run. */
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

    /** The same, with its question answered. */
    private void onTheEditor(Runnable door, Function<String, Answering.Answer> rule)
    {
        try (Answering answering = Answering.start(rule))
        {
            onTheEditor(door);
            assertEquals(answering.asked().size(), 1, "precondition: the door did not ask once: " + answering.asked());
        }
    }

    private <T> T inThePanel(String method, Object... args)
    {
        return Components.onTheEventThread(() -> Reflect.<T>call(AutonomyEditorPanel.class, panel, method, args));
    }

    /** Chooses a menu item of the panel's over this door. */
    private void choose(Runnable door)
    {
        AbstractButton item = inThePanel("item", "door", door);

        onTheEditor(item::doClick);
    }

    private void press(Runnable door)
    {
        inThePanel("pressedFrom", null, door);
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
     * MUTATION: in `AutonomyEditorPanel.gesture`, leave out `placementChanged`, and this fails; so it does with `item`
     * calling `refresh` whatever `gesture` answered.
     */
    @Test(timeOut = 60000)
    public void testAnItemThatSaysNothingIsAnnouncedOnce()
    {
        choose(() -> edit(1));
        assertEquals(told(), ONCE, "one silent write");

        choose(() ->
        {
            edit(2);
            session.stations().setPointName(EAST, "Ashby");
            edit(3);
        });
        assertEquals(told(), ONCE, "three silent writes");

        choose(() -> { });
        assertEquals(told(), "grid 0, arrows 0, findings 1, railway 0", "a door that writes nothing");
    }

    /**
     * A door that says so itself is not announced again, the light way for an arrow included, or every tile would flicker
     * (MT-334); what it writes after saying so is.
     *
     * MUTATION: drop `changesSaid.set` from `annotationsChanged` or `setupChanged`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testADoorThatSaidSoIsNotAnnouncedAgain()
    {
        choose(() ->
        {
            session.directions().setPortalDisabled(TRACK, true);
            inThePanel("annotationsChanged");
        });
        assertEquals(told(), "grid 0, arrows 1, findings 1, railway 1", "a door that redrew the arrows");

        choose(() ->
        {
            edit(1);
            inThePanel("setupChanged");
        });
        assertEquals(told(), ONCE, "a door that said the setup changed");

        choose(() ->
        {
            inThePanel("setupChanged");
            edit(2);
        });
        assertEquals(told(), "grid 2, arrows 0, findings 1, railway 1", "a door that wrote after it said so");
    }

    /**
     * A gesture inside another, as a press posted under a question, leaves the outer door's edits to be announced.
     *
     * MUTATION: in `gesture`, take the count anew whatever `outer` says, or leave `inGesture` false at its end, and this
     * fails; so it does with `pressedFrom` running its door without `gesture`.
     */
    @Test(timeOut = 60000)
    public void testAGestureInsideAnotherAddsToIt()
    {
        press(() ->
        {
            press(() -> { });
            edit(1);
            press(() -> { });
        });
        assertEquals(told(), ONCE, "an edit between two presses inside a gesture");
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
            inThePanel("placementChanged", (Object) null);
            askAndCancel();
        });
        assertEquals(session.trains().getFacing(WEST), Side.E, "precondition: the rebuild recorded no train");
        assertTrue(told().matches("grid 1, arrows 0, findings \\d+, railway 1"), "the rebuild's own write was announced");

        choose(() ->
        {
            inThePanel("setupChanged");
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

    /**
     * Unavailable While marks the setup unsaved from its list, from a square clicked on the diagram and from the red X
     * (OB-635); the list's OK with nothing changed does not.  A click also announces what lands under the list it opens.
     *
     * MUTATION: in `SetupStations.setBlockingPoints`, leave out `touched()`, and this fails; leave out the return for the
     * same squares, and its last line does.  In `AutonomyEditorPanel.tileClicked`, leave out `gesture`, and the click does.
     */
    @Test(timeOut = 120000)
    public void testUnavailableWhileMarksTheSetupUnsaved() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, WEST);

        StationDoors.press(window, "station.unavailableChoose", message ->
        {
            tick("East");
            return OK.apply(message);
        });
        assertHeldBack("the list", EAST);

        StationDoors.press(window, "station.unavailableReset", YES);
        assertHeldBack("the red X");
        StationDoors.close(window);

        inThePanel("armBlockerPick", WEST);
        told();
        onTheEditor(() -> panel.tileClicked(EAST, session.getGraph().getTiles().get(EAST), false), message ->
        {
            onTheEditor(() -> edit(9));
            return Answering.press(UIManager.getString("OptionPane.cancelButtonText"));
        });
        assertTrue(told().startsWith("grid 2, "), "a click did not announce what its door forgot");
        assertHeldBack("a click on the diagram", EAST);

        window = StationDoors.open(panel, WEST);
        StationDoors.press(window, "station.unavailableChoose", OK);
        StationDoors.close(window);
        assertEquals(unsavedLine(), "", "OK with nothing changed marked the setup unsaved");
    }

    private void assertHeldBack(String door, TileKey... by) throws Exception
    {
        assertEquals(session.getStore().getBlockingPoints(WEST), Arrays.asList(by), "precondition: " + door + " wrote nothing");
        assertNotEquals(unsavedLine(), "", door + " changed Unavailable While alone, and Why not Moving? does not say the"
            + " setup is unsaved");
        session.save();
    }

    /** The line Why not Moving? ends with while the setup is unsaved. */
    private String unsavedLine() throws Exception
    {
        Object why = Reflect.get(AutonomyEditorPanel.class, panel, "whyAnswers");

        return (String) Reflect.method(why.getClass(), "unsavedWarning").invoke(why);
    }

    /** Ticks the box that reads so in the question now showing. */
    private static void tick(String text)
    {
        Components.onTheEventThread(() ->
        {
            for (Window each : Window.getWindows())
            {
                if (!(each instanceof JDialog) || !each.isShowing()) continue;

                JCheckBox box = Components.inside((JDialog) each, JCheckBox.class, found -> text.equals(found.getText()));

                if (box != null) box.setSelected(true);
            }
            return null;
        });
    }

    /**
     * Control+S, Control+E and Control+B bring the findings up to date, as their menu items do (OB-634).
     *
     * MUTATION: in `AutonomyEditorPanel.key`, drop the `refresh()`, and Control+E fails.
     */
    @Test(timeOut = 60000)
    public void testAKeyLeavesNoFindingItFixed() throws Exception
    {
        // A square behind a station trains turn round at is counted while it has no length, a station with no maximum is
        // listed once any track is measured
        session.lengths().setTileLength(new TileKey("line", 6, 1), 2);
        session.stations().setTurning(WEST, true, false);

        assertTheFindingsFollow("Control+S", () -> panel.promptNameFor(WEST), "Ashby");
        assertTheFindingsFollow("Control+E", () -> panel.promptLengthFor(TRACK), "3");
        assertTheFindingsFollow("Control+B", () -> panel.promptMaxTrainLengthFor(WEST), "4");
    }

    private void assertTheFindingsFollow(String key, Runnable door, String answer) throws Exception
    {
        onTheEditor(panel::refresh);

        String before = findings();

        onTheEditor(door, message -> Answering.type(answer));

        String shown = findings();

        onTheEditor(panel::refresh);
        assertNotEquals(findings(), before, "precondition: " + key + "'s answer changes no finding");
        assertEquals(shown, findings(), "the findings are as they were before " + key + "'s answer");
    }

    /** The findings as listed. */
    private String findings() throws Exception
    {
        DefaultListModel<?> listed = (DefaultListModel<?>) Reflect.get(AutonomyEditorPanel.class, panel, "findingsModel");

        return Components.onTheEventThread(() -> Collections.list(listed.elements()).toString());
    }

    /**
     * Pick on the Diagram from the track diagram leaves the redraw to the one posted behind the editor it opens, so the
     * main window is not redrawn first, nor twice.
     *
     * MUTATION: in `EditorPrompts.promptBlockingPoints`, drop the line that sets `changesSaid`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAPickHandedToTheEditorIsAnnouncedOnce() throws Exception
    {
        onTheEditor(() -> panel.setMenuOnly(true));

        StationSettingsWindow window = StationDoors.open(panel, WEST);

        told();
        StationDoors.press(window, "station.unavailableChoose", message ->
        {
            tick("East");
            return Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"));
        });
        assertEquals(told(), ONCE, "the answer was not announced once");
        assertEquals(session.getStore().getBlockingPoints(WEST), Collections.singletonList(EAST));
    }

    /** Something the user presses. */
    private interface Door
    {
        void press() throws Exception;
    }

    /** What was wrong with each door pressed. */
    private final List<String> wrong = new ArrayList<>();

    private void once(String name, Door door) throws Exception
    {
        once(name, ONCE, door);
    }

    /** Presses a door and notes it unless it changed the setup and `asks` was asked for. */
    private void once(String name, String asks, Door door) throws Exception
    {
        int before = session.changesSoFar();

        told();
        door.press();

        String said = told();

        if (!said.matches(asks)) wrong.add(name + ": " + said);
        if (session.changesSoFar() == before) wrong.add(name + " changed nothing");
    }

    /**
     * Every door whose edit only its gesture announces, pressed as the user presses it, is announced once; its side and
     * its tail's road are pressed in `regression.testTheTailCanBeGivenInTheEditor`.  A key canceled announces nothing,
     * not even the throttle's turn that came under its question.
     *
     * MUTATION: leave `gesture` out of any key's door or out of `pressedFrom`, `item` or `tileClicked`, or call
     * `setupChanged` in a door, and this fails.
     */
    @Test(timeOut = 240000)
    public void testEveryDoorIsAnnouncedOnce() throws Exception
    {
        String[] keys = {"Control+S", "Control+E", "Control+B", "Control+N"};
        Runnable[] pressed = {() -> panel.promptNameFor(WEST), () -> panel.promptLengthFor(TRACK),
            () -> panel.promptMaxTrainLengthFor(WEST), () -> panel.showStationNameFor(TRACK)};

        wrong.clear();
        session.trains().placeLocomotive(WEST, "ICE");
        session.trains().setFacing(WEST, Side.E);

        for (int i = 0; i < keys.length; i++)
        {
            Runnable key = pressed[i];
            Function<String, Answering.Answer> answer = i == 3 ? OK : i == 0 ? m -> Answering.type("Ashby") : m -> Answering.type("3");

            told();
            onTheEditor(key, message ->
            {
                onTheEditor(() -> session.trains().flipFacing("ICE", null));
                return Answering.press(UIManager.getString("OptionPane.cancelButtonText"));
            });
            assertEquals(told(), NOTHING, keys[i] + " canceled");
            once(keys[i], () -> onTheEditor(key, answer));
        }

        StationSettingsWindow window = StationDoors.open(panel, WEST);

        for (String box : new String[] {"runsThrough", "turnMay", "arrive.E", "preset.TERMINUS"})
        {
            once(box, () -> StationDoors.press(window, "station." + box, YES));
        }
        once("speed", () -> StationDoors.typeAndEnter(window, "station.speed", "50"));
        once("home", () -> StationDoors.pickAndAnswer(window, "station.home", "ICE", YES));
        once("Blacklist", () -> StationDoors.press(window, "station.whichBlack", m -> Answering.type("BR 103")));
        once("All", () -> StationDoors.press(window, "station.whichAll", YES));
        StationDoors.close(window);

        once("Facing", () ->
        {
            JPopupMenu menu = new JPopupMenu();

            onTheEditor(() -> panel.addFacingItems(menu, WEST));
            StationDoors.pressAndAnswer(Components.find(menu, AbstractButton.class, null), YES);
        });
        chooseOnALink("menuSetName", m -> Answering.type("Yard"));
        chooseOnALink("menuPairLink", OK);
        chooseOnALink("menuUnpairLink", YES);
        chooseOnALink("menuUseLink", YES);

        // Each bulk tool that is live; the walks read the findings at every step
        int[] named = {0};
        List<String> chosen = new ArrayList<>();

        session.directions().setOneWayRun(WEST, EAST);
        session.lengths().clearEveryTileLength();
        for (int i = 0; i < bulk().getItemCount(); i++)
        {
            AbstractButton tool = bulk().getItem(i);

            if (tool == null || !tool.isEnabled() || "massAssignTrainLengths".equals(tool.getName())
                || tool.getText().equals(I18n.t("autosetup.ui.toolOneWay"))) continue;

            chosen.add(tool.getText());
            once(tool.getText(), "grid 1, arrows 0, findings \\d, railway 1", () -> StationDoors.pressAndAnswer(tool,
                m -> m.contains("Name this") ? Answering.type("Name " + ++named[0])
                    : m.startsWith("<html>") ? Answering.type("4") : Answering.pressAt(0)));
        }
        assertEquals(String.join("\n", wrong), "", "not announced once");
        assertEquals(chosen.size(), 10, "the bulk tools chosen: " + chosen);
    }

    private JMenu bulk()
    {
        return Components.onTheEventThread(() -> panel.buildBulkMenuForTest());
    }

    private void chooseOnALink(String key, Function<String, Answering.Answer> rule) throws Exception
    {
        Component menu = Components.onTheEventThread(() -> panel.buildTileMenu(LINK, session.getGraph().getTiles().get(LINK)));

        once(key, () -> StationDoors.pressAndAnswer(Components.find(menu, AbstractButton.class,
            item -> I18n.t("autosetup.ui." + key).equals(item.getText())), rule));
    }

    /**
     * A door that fails after its write is announced, from a window's press or a radio item, which catch nothing.
     *
     * MUTATION: in `AutonomyEditorPanel.gesture`, announce after the `finally` instead of in it, and this fails; so it
     * does with `radio` running its door without `gesture`.
     */
    @Test(timeOut = 60000)
    public void testADoorThatFailsAfterItsWriteIsAnnounced()
    {
        Runnable half = () ->
        {
            edit(1);
            throw new IllegalStateException("half way");
        };
        AbstractButton radio = inThePanel("radio", null, "door", null, false, half);

        assertThrows(IllegalStateException.class, () -> press(half));
        assertEquals(told(), ONCE, "a window's press");
        assertThrows(IllegalStateException.class, () -> onTheEditor(radio::doClick));
        assertEquals(told(), ONCE, "a radio item");
    }
}
