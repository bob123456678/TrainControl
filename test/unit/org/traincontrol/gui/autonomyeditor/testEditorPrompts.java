package org.traincontrol.gui.autonomyeditor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import javax.swing.JCheckBox;
import javax.swing.UIManager;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Reflect;
import support.StationDoors;

/**
 * `EditorPrompts` on a fixture session, in a frame never shown: Unavailable While marks the setup unsaved from each of
 * its three doors, so Why not Moving? says so (OB-635).  Its integration claims are in `ui.testStationSettingsWindow`.
 */
public class testEditorPrompts
{
    private static final TileKey WEST = new TileKey("main", 1, 1), EAST = new TileKey("main", 5, 1);

    private File folder;
    private AutonomySession session;
    private AutonomyEditorPanel panel;

    @BeforeMethod
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("tc-editor-prompts").toFile();
        session = testEditorClicks.aStationRun(folder, "Prompts", 3);
        session.stations().setPointName(WEST, "West");
        session.stations().setPointName(EAST, "East");
        session.save();
        panel = StationDoors.inAWindow(session, "main");

        assertEquals(unsavedLine(), "", "precondition: the setup starts unsaved");
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        testEditorClicks.deleteAll(folder);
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
            Components.onTheEventThread(() ->
            {
                panel.armBlockerPick(WEST);
                panel.tileClicked(EAST, session.getGraph().getTiles().get(EAST), false);
                return null;
            });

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

    private void assertHeldBack(List<TileKey> by) throws Exception
    {
        assertEquals(session.getStore().getBlockingPoints(WEST), by, "precondition: the door did not write the setup");
        assertNotEquals(unsavedLine(), "", "Unavailable While changed alone, and Why not Moving? does not say the setup is"
            + " unsaved");
    }

    /** The line Why not Moving? ends with while the setup is unsaved. */
    private String unsavedLine() throws Exception
    {
        return (String) Reflect.method(EditorWhy.class, "unsavedWarning").invoke(panel.whyAnswers);
    }

    /** Ticks the box that reads so in the list now showing. */
    private static void tick(String text)
    {
        Components.onTheEventThread(() ->
        {
            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                JCheckBox box = each instanceof javax.swing.JDialog && each.isShowing()
                    ? Components.inside((javax.swing.JDialog) each, JCheckBox.class, b -> text.equals(b.getText())) : null;

                if (box != null) box.setSelected(true);
            }

            return null;
        });
    }
}
