package ui;

import java.awt.Window;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.UIManager;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;
import support.StationDoors;

/**
 * The autonomy editor's doors that ask a question, on a fixture session in a frame never shown: Unavailable While marks
 * the setup unsaved from each of its three (OB-635), the keys bring the findings up to date (OB-634), and what lands
 * under a question is announced where it is an edit (FR-345).
 */
public class testTheEditorsQuestionsAnnounceTheirAnswers
{
    private static final TileKey WEST = new TileKey("line", 3, 1), TRACK = new TileKey("line", 4, 1),
        EAST = new TileKey("line", 5, 1);

    private AutonomySession session;
    private AutonomyEditorPanel panel;

    /** How often the diagram's redraw and the findings were asked for. */
    private int grid, checked;

    @BeforeMethod
    public void setUp() throws Exception
    {
        session = org.traincontrol.automationui.testSetupTrains.aLine();
        session.stations().setPointName(EAST, "East");
        session.save();

        panel = Components.onTheEventThread(() ->
        {
            ApplicationLook.installLookAndFeel();

            AutonomyEditorPanel made = new AutonomyEditorPanel(session, "line", () -> checked++);

            made.setOnDiagramChanged(() -> grid++);
            new JFrame().add(made);
            return made;
        });
        redrawn();
        assertEquals(unsavedLine(), "", "precondition: the setup starts unsaved");
    }

    /** How often the diagram was redrawn since the last call, once everything posted has run. */
    private int redrawn()
    {
        Components.settle();

        int times = grid;

        grid = 0;
        return times;
    }

    private void onTheEditor(Runnable door)
    {
        Components.onTheEventThread(() ->
        {
            door.run();
            return null;
        });
    }

    /** Arms Unavailable While's pick for the west station. */
    private void pickABlocker()
    {
        onTheEditor(() -> Reflect.call(AutonomyEditorPanel.class, panel, "armBlockerPick", WEST));
        redrawn();
    }

    private void clickEast()
    {
        panel.tileClicked(EAST, session.getGraph().getTiles().get(EAST), false);
    }

    /** An edit no door says anything of. */
    private void edit(int priority)
    {
        session.stations().setPointNumber(WEST, "priority", priority, 0);
    }

    /**
     * The checklist behind the pencil.
     *
     * MUTATION: in `EditorPrompts.promptBlockingPoints`, write the store instead of the session, and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheListMarksTheSetupUnsaved() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, WEST);

        StationDoors.press(window, "station.unavailableChoose", message ->
        {
            tick("East");
            return Answering.press(UIManager.getString("OptionPane.okButtonText"));
        });
        StationDoors.close(window);

        assertHeldBack(Collections.singletonList(EAST));
    }

    /**
     * A square clicked on the diagram.
     *
     * MUTATION: in `EditorClicks.tileClicked`, write the store instead of the session, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAPickOnTheDiagramMarksTheSetupUnsaved() throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(UIManager.getString("OptionPane.cancelButtonText"))))
        {
            pickABlocker();
            onTheEditor(this::clickEast);
            assertEquals(answering.asked().size(), 1, "the list did not come back once: " + answering.asked());
        }

        assertHeldBack(Collections.singletonList(EAST));
    }

    /**
     * The red X in Station Settings.
     *
     * MUTATION: in `StationSettingsForm`, have the red X write the store instead of the session, and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheRedXMarksTheSetupUnsaved() throws Exception
    {
        session.getStore().setBlockingPoints(WEST, Collections.singletonList(EAST));

        StationSettingsWindow window = StationDoors.open(panel, WEST);
        Function<String, Answering.Answer> yes = message -> Answering.press(I18n.t("ui.yes"));

        StationDoors.press(window, "station.unavailableReset", yes);
        StationDoors.close(window);

        assertHeldBack(Collections.<TileKey>emptyList());
    }

    /**
     * A click on the diagram and each of the four keys announce what lands in them unsaid.
     *
     * MUTATION: in `AutonomyEditorPanel.tileClicked` or a key's door (`promptNameFor`, `promptLengthFor`,
     * `promptMaxTrainLengthFor`, `showStationNameFor`), run the door without `gesture`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAKeyAndAClickAnnounceWhatTheirDoorForgot()
    {
        String[] keys = {"S", "E", "B", "N"};
        Runnable[] doors = {() -> panel.promptNameFor(WEST), () -> panel.promptLengthFor(TRACK),
            () -> panel.promptMaxTrainLengthFor(WEST), () -> panel.showStationNameFor(TRACK)};

        for (int i = 0; i < keys.length; i++)
        {
            int next = i + 1;

            canceled(doors[i], () -> edit(next));
            assertEquals(redrawn(), 1, "Control+" + keys[i] + " did not announce what its door forgot");
        }

        // The click announces its own write before the list comes back, and then what lands under the list
        pickABlocker();
        canceled(this::clickEast, () -> edit(9));
        assertEquals(redrawn(), 2, "a click did not announce what its door forgot");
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
     * MUTATION: in `SetupTrains.recordTheTurn`, leave the count where the write took it, and this fails; so it does
     * with `key` calling `refresh` for a door that changed nothing.
     */
    @Test(timeOut = 60000)
    public void testATurnUnderACanceledQuestionAnnouncesNothing()
    {
        session.trains().placeLocomotive(WEST, "ICE");
        session.trains().setFacing(WEST, Side.E);
        checked = 0;

        canceled(() -> panel.promptNameFor(WEST), () -> assertEquals(session.trains().flipFacing("ICE", null), WEST));

        assertEquals(session.trains().getFacing(WEST), Side.W, "precondition: the train was not turned");
        assertEquals(redrawn() + checked, 0, "a canceled question announced the turn");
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

        redrawn();
        StationDoors.press(window, "station.unavailableChoose", message ->
        {
            tick("East");
            return Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"));
        });
        assertEquals(redrawn(), 1, "the answer was not announced once");
        assertEquals(session.getStore().getBlockingPoints(WEST), Collections.singletonList(EAST));
    }

    private void assertHeldBack(List<TileKey> by) throws Exception
    {
        assertEquals(session.getStore().getBlockingPoints(WEST), by, "precondition: the door did not write the setup");
        assertNotEquals(unsavedLine(), "", "Unavailable While changed alone, and Why not Moving? does not say the setup is"
            + " unsaved");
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
}
