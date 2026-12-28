package core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.LayoutSandbox;

/**
 * Which Trains (FR-111): All, All except or Only sharing one list.  All keeps the list and the railway never sees
 * it, so a list held back keeps nobody out, here or in an older build.  On `single-switch`, at `Approach`.
 *
 * @author Adam
 */
public class testWhichTrainsKeepsOneList
{
    private static support.Scenario scenario;
    private static MarklinControlStation model;
    private static AutonomySession session;
    private static List<LayoutDiagram> pages;
    private static Locomotive listed;
    private static Locomotive unlisted;
    private static TileKey square;
    private static JSONObject pristine;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = support.Scenario.open("single-switch");

        model = scenario.getModel();

        pages = scenario.getPages();

        session = scenario.getSession();

        square = new TileKey(pages.get(0).getName(), 3, 3);

        listed = scenario.newTrain("Which trains listed", 2211);
        unlisted = scenario.newTrain("Which trains unlisted", 2212);

        pristine = session.edits().snapshotSetup();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    @BeforeMethod
    public void aFreshSetup() throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));
    }

    private static Point built() throws Exception
    {
        Layout railway = scenario.build();

        assertTrue(railway.isValid(), "the setup did not build: " + Layout.getLastError());

        for (Point p : railway.getPoints())
        {
            if (p.getName().startsWith("Approach")) return p;
        }

        throw new AssertionError("no Approach on the railway");
    }

    private static List<String> theList()
    {
        return Collections.singletonList(listed.getName());
    }

    /**
     * All remembers the list and keeps nobody out, and the build carries none of it.
     *
     * MUTATION: stop leaving `REMEMBERED_LOCS` out in `AutonomyBuilder`, or keep All's list under `excludedLocs` in
     * `SetupStations.storeTrains`, and this fails.
     */
    @Test
    public void testAllKeepsTheListAndTheBuildLeavesItOut() throws Exception
    {
        session.stations().setTrainList(square, theList());
        session.stations().setWhichTrains(square, WhichTrains.BLACKLIST);

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.BLACKLIST, "a list in force does not read All except");

        session.stations().setWhichTrains(square, WhichTrains.ALL);

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "All did not read back");

        assertEquals(session.stations().getTrainList(square), theList(), "All forgot the list");

        String build = session.buildConfiguration();

        assertFalse(build.contains(AutonomyBuilder.REMEMBERED_LOCS), "the remembered list went into the railway");

        assertFalse(build.contains(listed.getName()), "the name on the remembered list went into the railway");

        Point point = built();

        assertFalse(point.excludes(listed), "All kept a train out");
        assertFalse(point.excludes(unlisted), "All kept a train out");
        assertTrue(point.getExcludedLocs().isEmpty(), "the railway holds the remembered list");
    }

    /**
     * One list, through all three: each reads it its own way, and coming back to All it is the same list.
     *
     * MUTATION: have `SetupStations.setWhichTrains` pass an empty list on and this fails.
     */
    @Test
    public void testTheThreeShareOneList() throws Exception
    {
        session.stations().setWhichTrains(square, WhichTrains.WHITELIST);
        session.stations().setTrainList(square, theList());

        Point whitelist = built();

        assertFalse(whitelist.excludes(listed), "an Only list kept out the train it lists");
        assertTrue(whitelist.excludes(unlisted), "an Only list let in a train it does not list");

        session.stations().setWhichTrains(square, WhichTrains.BLACKLIST);

        assertEquals(session.stations().getTrainList(square), theList(), "All except has another list");

        Point blacklist = built();

        assertTrue(blacklist.excludes(listed), "an All except list let in the train it lists");
        assertFalse(blacklist.excludes(unlisted), "an All except list kept out a train it does not list");

        session.stations().setWhichTrains(square, WhichTrains.ALL);

        session.stations().setWhichTrains(square, WhichTrains.WHITELIST);

        assertEquals(session.stations().getTrainList(square), theList(), "the list did not come back from All");

        assertFalse(built().excludes(listed), "the list came back and is not in force");
    }

    /**
     * An empty Only list keeps every train out; an empty All or All except is nothing at all, with no key to show for it.
     *
     * MUTATION: write the mode only with a list in `SetupStations.storeTrains` and this fails.
     */
    @Test
    public void testAnEmptyListMeansWhatItSays() throws Exception
    {
        session.stations().setWhichTrains(square, WhichTrains.WHITELIST);

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.WHITELIST, "an empty Only list did not read back");

        assertTrue(built().excludes(listed), "an empty Only list let a train in");

        session.stations().setWhichTrains(square, WhichTrains.ALL);

        for (String key : Arrays.asList("excludedLocs", Point.EXCLUDED_LOCS_MODE, AutonomyBuilder.REMEMBERED_LOCS))
        {
            assertNull(session.stations().getPointProperty(square, key), "All with no list left " + key + " behind");
        }

        session.stations().setWhichTrains(square, WhichTrains.BLACKLIST);

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "an All except list of nobody is not All");
    }

    /**
     * A file written before this reads as it did: a list with no mode is an All except list, the whitelist key an Only list,
     * neither key All.
     *
     * MUTATION: read an absent mode as ALL in `SetupStations.getWhichTrains` and this fails.
     */
    @Test
    public void testAnOldListReadsAsItDid() throws Exception
    {
        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "a square with nothing set is not All");

        session.stations().setPointProperty(square, "excludedLocs", new JSONArray(theList()));

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.BLACKLIST, "an old list did not read as an All except list");

        assertEquals(session.stations().getTrainList(square), theList(), "an old list was not found");

        session.stations().setPointProperty(square, Point.EXCLUDED_LOCS_MODE, Point.ALLOW_ONLY_LISTED);

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.WHITELIST, "an old whitelist did not read back");
    }

    /**
     * A remembered list stays through a save and reopen and a capture from the running railway, which reads the list off
     * the railway and has none to read.
     *
     * MUTATION: add `REMEMBERED_LOCS` to `RailwayFold.POINT_OPERATIONAL_KEYS` and this fails.
     */
    @Test
    public void testARememberedListSurvivesASaveAndACapture() throws Exception
    {
        session.stations().setTrainList(square, theList());

        assertEquals(session.stations().getWhichTrains(square), WhichTrains.ALL, "setting a list changed the choice");

        session.save();

        AutonomySession reopened = LayoutSandbox.sessionOn(scenario.getFolder(), pages);

        assertEquals(reopened.stations().getTrainList(square), theList(), "a reopen lost the list");

        model.parseAuto(reopened.buildConfiguration());

        reopened.fold().captureFromLayout(model.getAutoLayout().toJSON());

        assertEquals(reopened.stations().getWhichTrains(square), WhichTrains.ALL, "a capture changed the choice");

        assertEquals(reopened.stations().getTrainList(square), theList(), "a capture from the railway lost the list");
    }

    /**
     * A locomotive renamed or deleted is followed on a list held back too, or it would come back naming a train that is
     * gone.
     *
     * MUTATION: take the `REMEMBERED_LOCS` line out of the store's rename and this fails.
     */
    @Test
    public void testARenameFollowsARememberedList() throws Exception
    {
        session.stations().setTrainList(square, theList());

        session.getStore().repairs().locomotiveRenamed(listed.getName(), "Which trains renamed");

        assertEquals(session.stations().getTrainList(square), Collections.singletonList("Which trains renamed"),
            "a rename missed the remembered list");

        session.getStore().repairs().locomotiveDeleted("Which trains renamed");

        assertEquals(session.stations().getTrainList(square), Collections.emptyList(), "a deletion left the name on the list");
    }
}
