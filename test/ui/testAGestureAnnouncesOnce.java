package ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JList;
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
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.RunningLayoutSync;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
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
        NOTHING = "grid 0, arrows 0, findings 0, railway 0", TWICE_READ = "grid 1, arrows 0, findings [23], railway 1";

    private static final Function<String, Answering.Answer> OK =
        message -> Answering.press(UIManager.getString("OptionPane.okButtonText")), YES = message -> Answering.pressAt(0);

    private AutonomySession session;
    private AutonomyEditorPanel panel;

    /** How often the grid was asked for, the arrows alone, the findings, and the railway. */
    private int grid, arrows, checked, rebuilt;

    /** Whether a square was outlined, at each redraw. */
    private final List<Boolean> outlined = new ArrayList<>();

    /** The fake window's model, for a claim that reads the log. */
    private ViewListener model;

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
        model = null;

        panel = Components.onTheEventThread(() ->
        {
            ApplicationLook.installLookAndFeel();

            AutonomyEditorPanel made = new AutonomyEditorPanel(session, "line", () ->
            {
                checked++;
                outlined.add(panel != null && !panel.getSelection().isEmpty());
            });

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

                if ("getModel".equals(method.getName())) return model;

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
        Components.run(() -> door.run());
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

    /**
     * A failure under a menu item and under a ticked one is said in the same words and logged with its stack; the ticked
     * one's never reached the log (OB-851).
     *
     * MUTATION: take `reportFailedDoor` out of `item` or `toggle`, or the log line out of it, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAFailedMenuItemIsSaidAndLogged()
    {
        final List<Object> logged = new ArrayList<>();
        final RuntimeException broken = new IllegalStateException("broken"), silent = new NullPointerException();

        model = (ViewListener) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ViewListener.class},
            (proxy, method, args) ->
            {
                if ("log".equals(method.getName())) logged.add(args[0]);
                return method.getReturnType() == boolean.class ? (Object) false : null;
            });

        for (RuntimeException each : new RuntimeException[] {broken, silent})
        {
            final Runnable door = () -> { throw each; };
            final AbstractButton item = inThePanel("item", "door", door),
                ticked = inThePanel("toggle", "door", null, false, (Consumer<Boolean>) on -> door.run());

            for (AbstractButton button : new AbstractButton[] {item, ticked})
            {
                logged.clear();

                try (Answering answering = Answering.start(OK))
                {
                    onTheEditor(button::doClick);
                    assertEquals(answering.asked(), Collections.singletonList(
                        I18n.f("error.generic", each == broken ? "broken" : "NullPointerException")));
                }

                assertEquals(logged, Collections.singletonList(each), "the log, " + button.getClass().getSimpleName());
            }
        }
    }

    /** An edit no door says anything of. */
    private void edit(int priority)
    {
        session.stations().setPointNumber(WEST, "priority", priority, 0);
    }

    /**
     * A menu item that writes nothing only reads the findings again, but a facing, in the menu and on the Train tab, is
     * announced whatever it wrote: where the railway has another train than the setup, it turns that one alone.  So is
     * the tab's Active.
     *
     * MUTATION: drop `radio`'s own `placementChanged`, the one in `TrainTab.fillFacing` or the `refresh` in `pressActive`,
     * and this fails.
     */
    @Test(timeOut = 60000)
    public void testAFacingIsAnnouncedWhateverItWrote() throws Exception
    {
        Layout railway = Layout.forSettings();

        railway.createPoint(session.stations().facingsFor(WEST).keySet().iterator().next(), false, null)
            .setLocomotive(new MarklinLocomotive(null, 3141, Locomotive.decoderType.MM2, "BR 103"));
        session.trains().placeLocomotive(WEST, "ICE");
        session.setRunningLayoutSource(() -> railway);
        panel.setRunningLayoutSource(() -> railway);
        told();

        int edits = session.changesSoFar();

        choose(() -> { });
        assertEquals(told(), "grid 0, arrows 0, findings 1, railway 0", "an item that writes nothing");
        changeDirection();
        assertEquals(told(), ONCE, "Change Direction");

        StationSettingsWindow window = StationDoors.openTrain(panel, WEST);

        told();
        StationDoors.press(window, "train.facing.W");
        assertEquals(told(), ONCE, "the Train tab's facing");
        StationDoors.press(window, "train.active");
        assertEquals(told(), ONCE, "the Train tab's Active");
        StationDoors.close(window);
        assertEquals(session.changesSoFar(), edits, "precondition: a facing was written, which its gesture announces");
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
     * Closed While Occupied marks the setup unsaved from its list, from a square clicked on the diagram and from the red X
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
        assertNotEquals(unsavedLine(), "", door + " changed Closed While Occupied alone, and Why Not Moving? does not say the"
            + " setup is unsaved");
        session.save();
    }

    /** The line Why Not Moving? ends with while the setup is unsaved. */
    private String unsavedLine() throws Exception
    {
        Object why = Reflect.get(AutonomyEditorPanel.class, panel, "whyAnswers");

        return (String) Reflect.method(why.getClass(), "unsavedWarning").invoke(why);
    }

    /** Clicks the box that reads so in the question now showing. */
    private static void tick(String text)
    {
        Components.run(() ->
        {
            for (Window each : Window.getWindows())
            {
                if (!(each instanceof JDialog) || !each.isShowing()) continue;

                JCheckBox box = Components.inside((JDialog) each, JCheckBox.class, found -> text.equals(found.getText()));

                if (box != null) box.doClick();
            }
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
     * Every door, pressed as the user presses it, is announced once; its side and its tail's road are pressed in
     * `regression.testTheTailCanBeGivenInTheEditor`.  A key brings the findings up to date too, as its menu item does
     * (OB-634); canceled, it announces nothing, not even the throttle's turn that came under its question.
     *
     * MUTATION: in `AutonomyEditorPanel`, leave out `gesture`'s `placementChanged` or `key`'s `refresh`; leave `gesture`
     * out of any key's door, the page box, the label's drop, the guard's X, `askAgainOnceDone`, `pressedFrom`, `item` or
     * `tileClicked`; call `setupChanged` in a door, or leave it out of `EditorSignals.addGuardSignal`; or leave
     * `annotationsChanged` out of `EditorAnnotations.setRunDirection`.  Each fails this.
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
        once("All except", () -> StationDoors.press(window, "station.whichBlack", m -> Answering.type("BR 103")));
        once("All", () -> StationDoors.press(window, "station.whichAll", YES));

        Function<String, Answering.Answer> eastTicked = message ->
        {
            tick("East");
            return OK.apply(message);
        };

        once("Closed While Occupied", () -> StationDoors.press(window, "station.unavailableChoose", eastTicked));
        inThePanel("armBlockerPick", WEST);
        // Escape and the guard window read the findings for themselves too
        once("Closed While Occupied, back by Escape", TWICE_READ, () ->
        {
            try (Answering answering = Answering.start(eastTicked))
            {
                onTheEditor(panel::putToolsDown);
                assertTrue(answering.awaitAsked(1, 10000), "Escape did not bring the list back");
                Components.settle();
            }
        });
        Components.press(StationDoors.part(window, "station.exitGuardChange", AbstractButton.class));
        assertTrue(Components.waitFor(() -> StationDoors.guardWindow() != null, 15000), "the guard window did not open");

        JDialog guards = StationDoors.guardWindow();

        once("a guard added", TWICE_READ, () -> StationDoors.pressAndAnswer(
            Components.withText(guards, I18n.t("autosetup.ui.optionSignalAddress")), m -> Answering.type("97")));
        once("a guard removed", TWICE_READ, () -> onTheEditor(() ->
            Components.inside(guards.getContentPane(), JList.class).getActionMap().get("removeChosen").actionPerformed(null)));
        Components.press(Components.withText(guards, I18n.t("autosetup.ui.optionSignalsDone")));
        Components.settle();
        StationDoors.close(window);

        once("Exclude Page", () -> StationDoors.pressAndAnswer(panel.getExcludePage(), YES));
        once("Exclude Page off", () -> StationDoors.pressAndAnswer(panel.getExcludePage(), YES));
        // From where Control+N put it
        once("a label dragged", () -> onTheEditor(() -> panel.moveCaption(TRACK, new TileKey("line", 3, 0), null)));

        once("Facing", this::changeDirection);
        chooseOn(TRACK, "menuRouteNone", "grid 0, arrows 1, findings 1, railway 1", YES);
        chooseOn(LINK, "menuSetName", ONCE, m -> Answering.type("Yard"));
        chooseOn(LINK, "menuPairLink", ONCE, OK);
        chooseOn(LINK, "menuUnpairLink", ONCE, YES);
        chooseOn(LINK, "menuUseLink", ONCE, YES);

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

    /** Presses Change Direction in the station's menu. */
    private void changeDirection() throws Exception
    {
        JPopupMenu menu = new JPopupMenu();

        onTheEditor(() -> panel.addFacingItems(menu, WEST));
        StationDoors.pressAndAnswer(Components.find(menu, AbstractButton.class, null), YES);
    }

    private void chooseOn(TileKey square, String key, String asks, Function<String, Answering.Answer> rule) throws Exception
    {
        Component menu = Components.onTheEventThread(() -> panel.buildTileMenu(square, session.getGraph().getTiles().get(square)));

        once(key, asks, () -> StationDoors.pressAndAnswer(Components.find(menu, AbstractButton.class,
            item -> I18n.t("autosetup.ui." + key).equals(item.getText())), rule));
    }

    /**
     * Name Everything canceled from its button leaves no square outlined: what is drawn last has nothing selected.
     *
     * MUTATION: in `nameEverything`, leave out the last `refresh`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testNameEverythingCanceledLeavesNoOutline() throws Exception
    {
        session.stations().setPointName(EAST, "");
        onTheEditor(panel::refresh);
        outlined.clear();

        AbstractButton nameAll = (AbstractButton) Reflect.get(AutonomyEditorPanel.class, panel, "nameAll");
        onTheEditor(nameAll::doClick, m -> Answering.pressAt(2));
        Components.settle();
        assertEquals(outlined, Arrays.asList(true, false));
    }

    /**
     * The stations offered for a name on the diagram, and those to close while occupied, are in the order a person reads
     * (OB-713), a name that looks like HTML shown as it is (OB-651).
     *
     * MUTATION: in `promptStationLabel` or in `promptBlockingPoints`, sort without `compareAsRead` or leave out `UiStyle.plain`, and
     * this fails.
     */
    @Test(timeOut = 60000)
    public void testTheStationListsAreInTheOrderRead() throws Exception
    {
        session.stations().setPointName(WEST, "Track 10");
        session.stations().setPointName(EAST, "Track 4");
        List<String> named = new ArrayList<>(), closed = new ArrayList<>();
        List<Object> plain = new ArrayList<>();
        Object prompts = Reflect.get(AutonomyEditorPanel.class, panel, "prompts");

        try (Answering answering = Answering.start(m -> Answering.pressAt(1)).looking(asked ->
        {
            for (javax.swing.JComboBox<?> box : Components.all(asked, javax.swing.JComboBox.class, x -> true))
            {
                for (int i = 0; i < box.getItemCount(); i++) named.add(String.valueOf(box.getItemAt(i)));
                plain.add(((javax.swing.JComponent) box.getRenderer()).getClientProperty("html.disable"));
            }
            for (JCheckBox box : Components.all(asked, JCheckBox.class, x -> true))
            {
                closed.add(box.getText());
                plain.add(box.getClientProperty("html.disable"));
            }
        }))
        {
            onTheEditor(() -> panel.showStationNameFor(TRACK));
            onTheEditor(() -> Reflect.call(prompts.getClass(), prompts, "promptBlockingPoints", new TileKey("line", 0, 9)));
        }

        assertFalse(plain.isEmpty() || plain.contains(null), "drawn as HTML: " + plain);
        assertTrue(named.contains("Track 4") && named.indexOf("Track 4") < named.indexOf("Track 10"), "names: " + named);
        assertTrue(closed.contains("Track 4") && closed.indexOf("Track 4") < closed.indexOf("Track 10"), "closed: " + closed);
    }

    /**
     * No list in Station Settings draws a name that looks like HTML (OB-651).
     *
     * MUTATION: in `StationWindowBase.Choice`, leave out `UiStyle.plain`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testNoListInStationSettingsDrawsHtml() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, WEST);

        for (javax.swing.JComboBox<?> list : Components.onTheEventThread(() -> Components.all(window, javax.swing.JComboBox.class, x -> true)))
        {
            assertEquals(((javax.swing.JComponent) list.getRenderer()).getClientProperty("html.disable"), true, list.getName());
        }

        assertNotNull(StationDoors.part(window, "station.home", javax.swing.JComboBox.class));
        StationDoors.close(window);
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
