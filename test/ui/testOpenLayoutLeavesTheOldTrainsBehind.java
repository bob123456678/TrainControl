package ui;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import support.Answering;
import support.Components;
import support.MainWindow;
import support.Restart;
import support.Scenario;
import support.StationRig;
import support.Trees;

/**
 * File &gt; Open Layout..., answered with another railway's folder, leaves the railway that was open behind: its setup,
 * the trains standing on it and the track they claim, while its locomotives stay in the database (OB-363).  Answered
 * with the folder already open, it keeps that railway's trains standing.  The window starts on a copy of the frozen
 * railway, answered first with its own folder and then with a copy of the `single-switch` railway.
 *
 * MUTATION: each claim names the line it rests on; see its javadoc.
 *
 * @author Adam
 */
public class testOpenLayoutLeavesTheOldTrainsBehind
{
    private static final long PATIENCE_MS = 30000;

    private static Restart restart;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    /** Where the frozen railway's trains stood before the switch, by name. */
    private static final List<String> STOOD = new ArrayList<>();

    /** Where they stood once Open Layout... had been answered with the frozen railway's own folder. */
    private static final List<String> STOOD_AFTER_THE_SAME_FOLDER = new ArrayList<>();

    /** Each of those trains' database record before the switch: address, length and icon, by name. */
    private static final Map<String, String> RECORDS = new LinkedHashMap<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the window needs a display");

        restart = Restart.open(Scenario.folderFor("live-snapshot"));

        model = restart.getModel();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui.getActiveDiagramConfiguration(), "precondition: the frozen railway's setup is not loaded");

        STOOD.addAll(StationRig.standing(model.getAutoLayoutIfLoaded()));

        assertFalse(STOOD.isEmpty(), "precondition: no train stands on the frozen railway");

        for (String stood : STOOD)
        {
            String name = stood.substring(stood.indexOf('=') + 1);

            RECORDS.put(name, record(name));
        }

        // THE SAME RAILWAY FIRST: its own folder, as the window has it
        final String source = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        assertFalse(source.isEmpty(), "precondition: the frozen railway has no folder");

        // The reset that every reload of the pages makes says it has run: no configuration is loaded after it
        openLayout(new File(source), () -> Components.onTheEventThread(ui::getActiveDiagramConfiguration) == null,
            "Open Layout... on the frozen railway's own folder did not reload its pages");

        assertEquals(TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, ""), source,
            "precondition: Open Layout... answered with the frozen railway's own folder named another");

        STOOD_AFTER_THE_SAME_FOLDER.addAll(StationRig.standing(model.getAutoLayoutIfLoaded()));

        // The other railway, a copy of its own, so the window writes nothing checked in
        final File other = Files.createTempDirectory("tc-other-railway").toFile();

        Trees.copyForTheRun(Scenario.folderFor("single-switch"), other);

        // The window's page list too, which is where the window takes the switch in
        final List<String> junction = Collections.singletonList("1 - Junction");

        openLayout(other, () -> model.getLayoutList().equals(junction) && StationRig.pagesListed(ui).equals(junction),
            "Open Layout... did not open the other railway's pages, or the window's page list does not show its page");
    }

    /** File &gt; Open Layout..., choosing `folder`, once `opened` says it is in. */
    private static void openLayout(File folder, BooleanSupplier opened, String failure)
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).choosing(folder))
        {
            Components.press(MainWindow.menuItem(ui, "ui.main.toolbar.layouts", "ui.main.toolbar.openLayout"));
            assertTrue(Components.waitFor(opened, PATIENCE_MS), failure + "; pages " + model.getLayoutList() + ", listed "
                + StationRig.pagesListed(ui));
            Components.settle();
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (restart != null) restart.close();
    }

    /**
     * The setup of the railway that was open is no longer the window's: none of its configurations is loaded over the
     * other railway's pages.
     *
     * MUTATION: in `TrainControlUI.initializeTrackDiagram`, take out `this.autonomyLifecycle.resetAutonomySession();`.
     */
    @Test
    public void testTheOldRailwaysSetupIsNoLongerLoaded()
    {
        assertNull(Components.onTheEventThread(ui::getActiveDiagramConfiguration), "the frozen railway's configuration"
            + " is still loaded over the other railway's pages");
    }

    /**
     * No train of the railway that was open still stands, and nothing it claimed is still claimed, once another
     * railway is open (OB-363): its autonomy layout leaves memory, as Unload leaves it.
     *
     * MUTATION: in `TrainControlUI.sourceIsNow`, take out `this.model.clearAutoLayout();`.
     */
    @Test
    public void testNoTrainOfTheOldRailwayStillStandsOrClaims()
    {
        Layout running = model.getAutoLayoutIfLoaded();

        if (running == null) return;

        List<String> still = StationRig.standing(running);

        still.retainAll(STOOD);

        assertTrue(still.isEmpty(), "trains of the railway that was open still stand, on a railway that is not: " + still);

        assertTrue(running.edgesCoveredByStandingTrains().isEmpty() && running.getActiveLocomotives().isEmpty(),
            "track of the railway that was open is still claimed");
    }

    /**
     * The trains of the railway that was open stay in the locomotive database once another railway is open, each with
     * the address, length and icon it had (OB-363).
     *
     * MUTATION: in `TrainControlUI.sourceIsNow`, delete each standing train from the database before the clear.
     */
    @Test
    public void testTheOldRailwaysLocomotivesStayInTheDatabase()
    {
        for (Map.Entry<String, String> train : RECORDS.entrySet())
        {
            assertEquals(record(train.getKey()), train.getValue(), train.getKey() + " of the railway that was open is"
                + " gone from the locomotive database, or changed in it, after the switch");
        }
    }

    /**
     * Open Layout... answered with the folder already open reloads the same railway, and its trains go on standing
     * where they stood: only another railway's folder takes them out of memory.
     *
     * MUTATION: in `TrainControlUI.sourceIsNow`, clear the autonomy layout on every switch of source, the same one too.
     */
    @Test
    public void testTheSameRailwayChosenAgainKeepsItsTrains()
    {
        assertEquals(STOOD_AFTER_THE_SAME_FOLDER, STOOD, "Open Layout... answered with the folder already open took"
            + " that railway's trains off it");
    }

    /** A locomotive's database record, as "address/length/icon", or null where the database has no such name. */
    private static String record(String name)
    {
        MarklinLocomotive loc = model.getLocByName(name);

        return loc == null ? null : loc.getAddress() + "/" + loc.getTrainLength() + "/" + loc.getImageURL();
    }
}
