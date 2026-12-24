package org.traincontrol.gui.autonomyeditor;

import java.awt.Component;
import java.awt.Dimension;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import support.Components;

/**
 * `StationSettingsForm` on a fixture session, with its window built and never shown: the rows it builds and what a
 * fill sets.  Its integration tests are `ui.testStationSettingsWindow`'s fill claims, through the real door.
 */
public class testStationSettingsForm
{
    /** The station: a sensor between two others on one row of track, so trains arrive from west and east. */
    private static final TileKey STATION = new TileKey("main", 3, 1);

    private File folder;
    private AutonomySession session;
    private StationSettingsWindow window;

    @BeforeMethod
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("tc-station-form").toFile();
        session = new AutonomySession(folder);

        LayoutDiagram page = new LayoutDiagram("main", 7, 3, null, null);

        // Sensors at 1, 3 and 5 of row 1, plain track between them
        for (int x = 1; x <= 5; x++)
        {
            componentType type = x % 2 == 1 ? componentType.FEEDBACK : componentType.STRAIGHT;
            int address = type == componentType.FEEDBACK ? 4 + x : 0;

            page.addComponent(type, x, 1, 0, 0, address, address, accessoryDecoderType.MM2, null);
        }
        page.setPageId("1");

        session.open(Arrays.asList(page));
        session.initialize("Form");
        session.stations().setStation(STATION, true);
        session.rebuild();

        window = Components.onTheEventThread(() ->
        {
            StationSettingsWindow built = new StationSettingsWindow(new AutonomyEditorPanel(session, "main", () -> { }),
                null);

            built.tile = STATION;
            // Taller than the form, so the matrix's answer never packs the window, which stays undisplayable
            built.setSize(new Dimension(2000, 2000));
            return built;
        });
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws IOException
    {
        if (window != null) Components.onTheEventThread(() ->
        {
            window.tile = null;
            window.dispose();
            return null;
        });

        try (Stream<Path> each = Files.walk(folder.toPath()))
        {
            each.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    private void fill(boolean readOnly)
    {
        Components.onTheEventThread(() ->
        {
            window.fill(readOnly);
            return null;
        });
    }

    /**
     * The form lists the station's sides: a May arrive from box for each side a train arrives from, ticked while none
     * is barred.
     *
     * MUTATION: have `StationSettingsForm.fillArrivals` skip `arrivals.add(allow)`, and this fails.
     */
    @Test
    public void testTheFormListsTheStationsSides()
    {
        fill(false);

        List<String> boxes = new ArrayList<>();

        for (JCheckBox box : Components.all(window.arrivals, JCheckBox.class, null))
        {
            boxes.add(box.getName());
            assertTrue(box.isSelected(), box.getName() + " is not ticked, though no side is barred");
        }

        boxes.sort(null);
        assertEquals(boxes, Arrays.asList("station.arrive.E", "station.arrive.W"), "the May arrive from boxes");
    }

    /**
     * The only way in left, closed, can be opened again; open, its box is gray, as the last way in cannot be closed (OB-730).
     *
     * MUTATION: in `StationSettingsForm.fillArrivals`, ask for more than one way in of a closed side too, and this fails.
     */
    @Test
    public void testTheOnlyWayInCanBeOpenedAgain() throws IOException
    {
        session.getPages().get(0).addComponent(null, 4, 1);
        session.stations().setBarredArrivals(STATION, java.util.Collections.singleton(Side.W));
        assertEquals(session.stations().arrivalSides(STATION), Arrays.asList(Side.W), "precondition: the ways in");

        for (boolean closed : new boolean[] {true, false})
        {
            fill(false);
            JCheckBox box = Components.all(window.arrivals, JCheckBox.class, null).get(0);
            assertEquals(box.isSelected(), !closed, "ticked");
            assertEquals(box.isEnabled(), closed, closed ? "the closed side cannot be opened" : "the last way in can be closed");
            assertEquals(box.getToolTipText() == null, closed, "says it is the only way in");
            session.stations().setArrivalAllowed(STATION, Side.W, true);
        }
    }

    /**
     * A read-only fill grays every choice of the form and every preset; Advanced, a heading that only folds, still
     * opens.  The same fill not read-only leaves them live, so the claim is not met by a form that grays everything.
     *
     * MUTATION: have `StationSettingsForm.fill` pass `true` to `enable(otherControls, ...)`, and this fails naming the
     * priority field.
     */
    @Test
    public void testAReadOnlyFillGraysEveryChoice()
    {
        fill(false);

        assertTrue(live(window.priority) && live(window.stops) && window.presets.values().iterator().next().isEnabled(),
            "precondition: a fill that is not read-only leaves Priority, Trains can stop here and the presets live");

        fill(true);

        List<String> live = new ArrayList<>();

        for (JComponent each : Components.all(window.form, JComponent.class, null))
        {
            boolean choice = each instanceof AbstractButton || each instanceof JComboBox || each instanceof JTextField
                || each instanceof JSpinner;
            // A list's or the arrows' own buttons are theirs, which gray with them
            boolean part = each instanceof AbstractButton
                && (each.getParent() instanceof JComboBox || each.getParent() instanceof JSpinner);

            if (choice && !part && each != window.advanced && live(each)) live.add(String.valueOf(each.getName()));
        }

        for (AbstractButton preset : window.presets.values())
        {
            if (preset.isEnabled()) live.add(preset.getName());
        }

        assertEquals(live, new ArrayList<String>(), "choices left live by a read-only fill");
        assertTrue(window.advanced.isEnabled(), "Advanced no longer folds open in a read-only window");
    }

    /**
     * A fill shows the setup's home in Home's list and its priority in the Priority field.
     *
     * MUTATION: have `StationSettingsForm.fill` drop `showTyped(priority)`, and this fails; or have `fillHome` select
     * the list's first row, and it fails naming the home.
     */
    @Test
    public void testAFillShowsTheSetupsHomeAndPriority()
    {
        Components.onTheEventThread(() ->
        {
            session.trains().setHome(STATION, "BR 01");
            session.stations().setPointProperty(STATION, "priority", 7);
            return null;
        });

        fill(false);

        assertEquals(Components.onTheEventThread(() -> window.home.getSelectedItem()), "BR 01", "Home's list");
        assertEquals(Components.onTheEventThread(() -> window.priority.getText()), "7", "the Priority field");
    }

    /** Takes input: enabled, and a text field editable too. */
    private static boolean live(Component part)
    {
        return Components.onTheEventThread(() -> part.isEnabled()
            && (!(part instanceof JTextField) || ((JTextField) part).isEditable()));
    }
}
