package regression;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.StandingTrains;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.autonomy.RunningLayoutSync;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinFeedback;
import support.Diagrams;
import support.LayoutSandbox;
import support.Reflect;
import support.Teardown;
import support.TestStation;

/**
 * A locomotive placed in the autonomy editor is still there when the editor closes (MT-337).  Closing records every
 * placement, rebuilds the layout from the setup and puts the trains back over it; reading the order of those
 * statements, as `testEditorSurfaceRules` does, cannot say what they do to a train.
 *
 * @author Adam
 */
public class testAnEditedPlacementSurvivesTheRebuild
{
    private static MarklinControlStation model;

    private static LayoutSandbox sandbox;

    /** The train the operator re-places in the editor. */
    private static final String MOVED = "OB189 mover";

    /** The train nothing touches, which must still be put back. */
    private static final String STAYER = "OB189 stayer";

    /** The first stations of the row the claims stand trains on, at every other square of it. */
    private static final TileKey ALPHA = square(1);
    private static final TileKey BETA = square(3);
    private static final TileKey GAMMA = square(5);

    private static TileKey square(int x)
    {
        return new TileKey("main", x, 1);
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Before the model: init reads the layout preference and would otherwise open Adam's own railway (OB-111).
        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();
        model.stop();

        model.newMM2Locomotive(MOVED, 61);
        model.newMM2Locomotive(STAYER, 62);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        Teardown.close(sandbox, model);
    }

    /** No railway is left as the running one. */
    @AfterMethod(alwaysRun = true)
    public void theRailwayIsLetGo()
    {
        if (model != null) new Layout(model).runs().makeCurrent();
    }

    /**
     * A new layout of points, each given as its name, whether it is a station, and its sensor's address: the sensors
     * are made and set free first, as a railway's are before its points.
     */
    private static Layout aRailwayOf(Object... points) throws Exception
    {
        Layout built = new Layout(model);

        List<MarklinFeedback> sensors = new ArrayList<>();

        for (int i = 0; i < points.length; i += 3) sensors.add(model.newFeedback((Integer) points[i + 2], null));

        for (MarklinFeedback sensor : sensors) model.setFeedbackState(sensor.getName(), false);

        for (int i = 0; i < points.length; i += 3)
        {
            built.createPoint((String) points[i], (Boolean) points[i + 1], sensors.get(i / 3).getName());
        }

        return built;
    }

    /**
     * A rebuild that already places the train leaves it where the setup put it (MT-337): the rebuilt layout holds
     * `MOVED` at `SIDING` because the editor's write reached the setup, and putting it back to `PLATFORM` would undo
     * the edit.
     *
     * MUTATION: remove the "already placed" test from `putTheTrainsBack` and this fails, reporting the train back at
     * PLATFORM.
     */
    @Test
    public void testTheEditorsPlacementIsNotUndone() throws Exception
    {
        // A destination with a sensor, because only a destination can hold a train and it must have an s88.  The
        // addresses are past the protocol range so they cannot collide with the real railway's sixteen (OB-111).
        Layout built = aRailwayOf("PLATFORM", true, 8394, "SIDING", true, 8395);

        built.moveLocomotive(MOVED, "SIDING", false);

        Map<String, String[]> standing = Collections.singletonMap(MOVED, new String[] {"PLATFORM", null});

        // The door names the train it has just written into the setup, which tells this case apart from the one below.
        RunningLayoutSync.putTheTrainsBack(built, standing, null,
            Collections.singleton(MOVED));

        Point platform = built.getPoint("PLATFORM");
        Point siding = built.getPoint("SIDING");

        assertNull(platform.getCurrentLocomotive(),
            "the rebuild placed " + MOVED + " at SIDING because that is what the setup says after the"
            + " edit, and putting it back at PLATFORM undoes the operator's placement - which is"
            + " exactly what MT-337 reported: placing from the editor appears to do nothing");

        assertNotNull(siding.getCurrentLocomotive(),
            MOVED + " is on no square at all. Putting the trains back moved it off the square the"
            + " rebuild placed it on and did not put it anywhere");

        assertEquals(siding.getCurrentLocomotive().getName(), MOVED,
            "SIDING is holding the wrong locomotive");
    }

    /**
     * A train the rebuild placed nowhere is still put back (OB-183).  The control on the test above: if the fix were
     * "never put anything back", that test would pass and this one would fail.
     *
     * MUTATION: make `putTheTrainsBack` return immediately and this fails.
     */
    @Test
    public void testATrainTheRebuildDroppedIsStillPutBack() throws Exception
    {
        Layout built = aRailwayOf("PLATFORM", true, 8394, "SIDING", true, 8395);

        // The rebuild placed nothing: the setup cannot say where the trains are because they moved after it was
        // written.
        Map<String, String[]> standing = Collections.singletonMap(STAYER, new String[] {"PLATFORM", "north"});

        RunningLayoutSync.putTheTrainsBack(built, standing, null);

        Point platform = built.getPoint("PLATFORM");

        assertNotNull(platform.getCurrentLocomotive(),
            STAYER + " was standing at PLATFORM and the rebuild has no placement for it, so nothing"
            + " else knows where it is. Dropping it here is OB-183, which this restore exists to fix");

        assertEquals(platform.getCurrentLocomotive().getName(), STAYER,
            "PLATFORM is holding the wrong locomotive");

        assertEquals(platform.getArrivedFrom(), "north",
            "the arrival side did not go back with the train. `Point.setLocomotive` clears it when the"
            + " occupant changes, which is right for a different train arriving and wrong for the same"
            + " one being put back - without this the tail blocking switches itself off on every"
            + " rebuild, which is OB-183 wearing different clothes");
    }

    /**
     * A train the rebuilt railway refuses to put back leaves no tail on the square, and is said.  A station demoted
     * after a run, with the train still on it, is put back on its square, tail and all; what still refuses is the
     * railway running.
     *
     * MUTATION: refuse a square that is no station in the put-back, and this fails.
     */
    @Test
    public void testATrainThatCannotBePutBackLeavesNoTailBehind() throws Exception
    {
        Layout built = aRailwayOf("PLATFORM", true, 8394, "PASSING", false, 8396);

        Map<String, String[]> standing = Collections.singletonMap(STAYER, new String[] {"PASSING", "north"});

        List<String> said = new ArrayList<>();

        Set<String> notBack = RunningLayoutSync.putTheTrainsBack(built, standing, said::add);

        Point passing = built.getPoint("PASSING");

        assertTrue(holds(passing, STAYER),
            STAYER + " was not put back on PASSING, which is no station but where it stands - left off the railway, the"
            + " square read free (RSA17-A1): " + notBack);

        assertEquals(passing.getArrivedFrom(), "north", "the arrival side did not go back with the train");

        Layout running = aRailwayOf("OTHER", true, 8397);

        Reflect.set(Layout.class, running, "running", true);

        try
        {
            Set<String> refused = RunningLayoutSync.putTheTrainsBack(running,
                Collections.singletonMap(STAYER, new String[] {"OTHER", "north"}), said::add);

            Point other = running.getPoint("OTHER");

            assertNull(other.getCurrentLocomotive(), "precondition: the railway put a train back while it ran");

            assertNull(other.getArrivedFrom(), "the train could not be put back on OTHER and the square was given its"
                + " arrival side anyway - a tail with no train, which the tail walk and the next capture both read"
                + " (AMS-C2)");

            assertTrue(refused.contains(STAYER), "a train the put-back refused is not said (RSA17-A1): " + refused);
        }
        finally
        {
            Reflect.set(Layout.class, running, "running", false);
        }
    }

    /**
     * A placement NOBODY edited is a record, and a run outran it, so the railway wins: the setup holds a stale entry
     * (the train at PLATFORM; the run took it to SIDING).  The diagram viewer's right-click autonomy menu reaches
     * `rebuildRunningLayoutFromSetup(true)` with no editor, and a train modeled where it does not stand is a block the
     * next dispatch believes is free.  Provenance tells the cases apart: this train is not in the edited set.
     *
     * MUTATION: pass MOVED in the edited set and this fails, reporting the train back at PLATFORM.
     */
    @Test
    public void testAStalePlacementDoesNotOverwriteTheRunningRailway() throws Exception
    {
        Layout built = aRailwayOf("PLATFORM", true, 8394, "SIDING", true, 8395);

        // From a setup last captured before the run: nobody chose this, it is a record that has been overtaken.
        built.moveLocomotive(MOVED, "PLATFORM", false);

        Map<String, String[]> standing = Collections.singletonMap(MOVED, new String[] {"SIDING", "north"});

        RunningLayoutSync.putTheTrainsBack(built, standing, null);

        Point platform = built.getPoint("PLATFORM");
        Point siding = built.getPoint("SIDING");

        assertNotNull(siding.getCurrentLocomotive(),
            MOVED + " is not at SIDING, where the run left it.  A setup nobody captured since the run"
            + " says PLATFORM, and letting that stale record win is the teleport Adam reported as"
            + " OB-183 - reached now through the viewer's right-click menu, which never captures");

        assertEquals(siding.getCurrentLocomotive().getName(), MOVED,
            "SIDING is holding the wrong locomotive");

        assertNull(platform.getCurrentLocomotive(),
            MOVED + " is modeled at PLATFORM while it is standing at SIDING.  Occupancy is currentLoc"
            + " and isPathClear never consults the s88, so the next dispatch can route another train"
            + " into a block that is physically occupied, and can dispatch this one from a square it"
            + " is not on");

        assertEquals(siding.getArrivedFrom(), "north",
            "the arrival side did not go back with the train, so the track behind it stops being"
            + " blocked by its tail");
    }

    /**
     * A train the last run left on a station is put back on it after the station is renamed: a rebuild from the
     * diagram's setup menu carries each train by square and copy, the recorded name traced to the square it named.
     *
     * MUTATION: put the trains back by the names recorded alone, and this fails.
     */
    @Test
    public void testATrainOnARenamedStationIsPutBackOnIt() throws Exception
    {
        AutonomySession session = aRow("rsa4-a1", 8411, "Alpha", "Beta", "Gamma");

        session.trains().placeLocomotive(ALPHA, MOVED);
        session.rebuild();

        Layout running = theRailwayOf(session);

        String atBeta = null;

        for (Point p : running.getPoints())
        {
            if (p.getName().startsWith("Beta") && p.getName().contains("eastbound") && !p.getName().contains("reverse"))
            {
                atBeta = p.getName();
            }
        }

        assertNotNull(atBeta, "precondition: Beta has no copy facing east");

        assertTrue(running.moveLocomotive(MOVED, atBeta, false), "precondition: the train could not be stood at "
            + atBeta);

        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        session.stations().setPointName(BETA, "Bravo");

        Layout built = theRailwayOf(session);

        putBack(built, standing, session);

        String renamed = "Bravo" + atBeta.substring("Beta".length());

        assertNotNull(built.getPoint(renamed), "precondition: no Point " + renamed + " after the rename");

        assertTrue(holds(built.getPoint(renamed), MOVED), MOVED + " is not back on "
            + renamed + ", where the run left it, after Beta was renamed Bravo (RSA4-A1)");

        for (Point p : built.getPoints())
        {
            if (p.getName().startsWith("Alpha"))
            {
                assertTrue(!holds(p, MOVED),
                    MOVED + " is held at " + p.getName() + ", where the setup last had it and the run began, while it"
                    + " stands at " + renamed + " - which reads free (RSA4-A1)");
            }
        }
    }

    /**
     * A train on a square that has since become two copies is put back on the copy facing its way: a copy is its
     * facing, and two-way squares are two copies each named for its heading.
     *
     * MUTATION: carry a name only to the same copy under the square's new name, and this fails.
     */
    @Test
    public void testATrainOnASquareSplitSinceIsPutBackFacingItsWay() throws Exception
    {
        AutonomySession session = aRow("rsa4-a1-split", 8414, "Alpha", "Beta", "Gamma");

        directBothRoadsBesideBeta(session, Direction.TOWARD_A);

        session.rebuild();

        Layout running = theRailwayOf(session);

        assertNotNull(running.getPoint("Beta"), "precondition: Beta is not one copy on a one-way line: "
            + namesOf(running));

        boolean eastward = false;

        for (Edge e : running.getEdges())
        {
            if (e.getStart().getName().startsWith("Alpha") && "Beta".equals(e.getEnd().getName())) eastward = true;
        }

        assertTrue(eastward, "precondition: the line does not run east into Beta: " + namesOf(running));

        assertTrue(running.moveLocomotive(MOVED, "Beta", false), "precondition: the train could not be stood at Beta");

        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        directBothRoadsBesideBeta(session, Direction.BOTH);

        session.rebuild();

        Layout built = theRailwayOf(session);

        assertNotNull(built.getPoint("Beta (eastbound)"), "precondition: Beta did not split: " + namesOf(built));

        putBack(built, standing, session);

        Point back = built.getPoint("Beta (eastbound)");

        assertTrue(holds(back, MOVED), MOVED
            + ", facing east at Beta, is not on Beta (eastbound) once Beta was made two copies (RSA4-A1): "
            + namesOf(built));
    }

    /** The railway this setup builds, as the running one. */
    private static Layout theRailwayOf(AutonomySession session)
    {
        model.parseAuto(session.buildConfiguration());

        return model.getAutoLayout();
    }

    /** Puts the trains back on a rebuilt railway, each by the square and the copy it stood on; those that would not go. */
    private static Set<String> putBack(Layout built, Map<String, String[]> standing, AutonomySession session)
    {
        return RunningLayoutSync.putTheTrainsBack(built, standing, line -> { }, null, session.edits()::pointNamedNow);
    }

    private static boolean holds(Point point, String train)
    {
        return point.getCurrentLocomotive() != null && train.equals(point.getCurrentLocomotive().getName());
    }

    /** The Point this train stands on, or null. */
    private static Point whereItStands(Layout layout, String train)
    {
        return layout.getPoints().stream().filter(point -> holds(point, train)).findFirst().orElse(null);
    }

    /** The session's railway as the running one, with the mover stood on this station. */
    private static Layout runningWithTheMoverOn(AutonomySession session, String station) throws Exception
    {
        Layout running = theRailwayOf(session);

        session.setRunningLayoutSource(() -> model.getAutoLayout());

        assertTrue(running.moveLocomotive(MOVED, station, false), "precondition: " + MOVED + " not stood"
            + " on " + station + ": " + namesOf(running));

        return running;
    }

    /** The moves of squares 1 to 7 on the row two columns right, the last first, as the editor moves them. */
    private static Map<TileKey,
        TileKey> theRowTwoColumnsRight()
    {
        Map<TileKey, TileKey>
            moves = new LinkedHashMap<>();

        for (int x = 7; x >= 1; x--)
        {
            moves.put(square(x),
                square(x + 2));
        }

        return moves;
    }

    /** Records where the running layout's trains stand, rebuilds on the page, and puts the trains back as the carry does. */
    private static Layout carriedOver(Layout running, File folder, LayoutDiagram page)
        throws Exception
    {
        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        AutonomySession next = sessionOver(folder, page);

        Layout built = theRailwayOf(next);

        putBack(built, standing, next);

        return built;
    }

    /** Gives the two squares beside Beta (columns 2 and 4 of the row) the direction. */
    private static void directBothRoadsBesideBeta(AutonomySession session,
        Direction direction)
    {
        session.directions().setDirection(new LinkedHashSet<>(Arrays.asList(square(2), square(4))), direction);
    }

    /** A new folder under the temp directory, removed when the JVM exits. */
    private static File aTempFolder(String name) throws IOException
    {
        File folder = Files.createTempDirectory(name).toFile();

        folder.deleteOnExit();

        return folder;
    }

    private static String namesOf(Layout layout)
    {
        List<String> names = new ArrayList<>();

        for (Point p : layout.getPoints()) names.add(p.getName());

        Collections.sort(names);

        return names.toString();
    }

    /**
     * A train on a station with no facing (no track arrives at it, one way out) is put back on it after the station is
     * renamed: such a square is one copy that records no facing, so only its name, carried to the square's new name,
     * finds it.
     *
     * MUTATION: carry a name only to the copy facing the same way, and this fails.
     */
    @Test
    public void testATrainOnAStationWithNoFacingIsPutBackAfterARename() throws Exception
    {
        AutonomySession session = aRow("rsa4-a1-nofacing", 8417, "Alpha", "Beta", "Gamma");

        directBothRoadsBesideBeta(session, Direction.TOWARD_A);

        session.rebuild();

        Layout running = theRailwayOf(session);

        assertNotNull(running.getPoint("Alpha"), "precondition: Alpha is not one copy: " + namesOf(running));

        assertTrue(running.moveLocomotive(STAYER, "Alpha", false), "precondition: the train could not be stood at"
            + " Alpha");

        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        session.stations().setPointName(ALPHA, "Alfa");

        Layout built = theRailwayOf(session);

        assertNotNull(built.getPoint("Alfa"), "precondition: no Point Alfa after the rename: " + namesOf(built));

        putBack(built, standing, session);

        Point back = built.getPoint("Alfa");

        assertTrue(holds(back, STAYER), STAYER
            + ", left at Alpha by the run, is not on it once Alpha was renamed Alfa (RSA4-A1): " + namesOf(built));
    }

    /**
     * A station renamed to the name another station has keeps both trains the last run left on the two: the name moves
     * to the renamed square, the other is called something else, and each train goes back on its own square, carried by
     * the square it stood on and its facing.
     *
     * MUTATION: take a name the rebuild still gives as the same Point, whatever square it is on now, and this fails.
     */
    @Test
    public void testARenameToAnotherStationsNameKeepsBothTrains() throws Exception
    {
        AutonomySession session = aRow("rsa5-a1", 8421, "Alpha", "Beta", "Gamma", "Delta");

        Layout running = theRailwayOf(session);

        assertNotNull(running.getPoint("Beta (eastbound)"), "precondition: no Beta (eastbound): " + namesOf(running));
        assertNotNull(running.getPoint("Gamma (eastbound)"), "precondition: no Gamma (eastbound): " + namesOf(running));

        assertTrue(running.moveLocomotive(MOVED, "Beta (eastbound)", false), "precondition: " + MOVED + " not stood");
        assertTrue(running.moveLocomotive(STAYER, "Gamma (eastbound)", false), "precondition: " + STAYER + " not stood");

        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        session.stations().setPointName(BETA, "Gamma");

        Layout built = theRailwayOf(session);

        assertNotNull(built.getPoint("Gamma (2) (eastbound)"), "precondition: main 5,1 is not Gamma (2): "
            + namesOf(built));

        putBack(built, standing, session);

        Point renamed = built.getPoint("Gamma (eastbound)");
        Point other = built.getPoint("Gamma (2) (eastbound)");

        assertTrue(holds(renamed, MOVED),
            MOVED + ", left on Beta, is not on it once Beta was renamed Gamma (RSA5-A1): " + standingOn(built));

        assertTrue(holds(other, STAYER),
            STAYER + ", left on the station that was Gamma, is not on it once another station took the name - moved"
            + " onto the renamed one, or off the railway (RSA5-A1): " + standingOn(built));
    }

    /**
     * Stations in a row at 1,1, 3,1, 5,1 and on, one per name, on sensors from the one given: a session in a folder of
     * its own.
     */
    private static AutonomySession aRow(String folderName, int firstSensor,
        String... names) throws Exception
    {
        return unsavedSessionOn(aTempFolder(folderName), aRowPage("main", 0, firstSensor, names.length), folderName, names);
    }

    private static String standingOn(Layout layout)
    {
        List<String> out = new ArrayList<>();

        for (Point p : layout.getPoints())
        {
            if (p.getCurrentLocomotive() != null) out.add(p.getCurrentLocomotive().getName() + " on " + p.getName());
        }

        return out.toString();
    }

    /**
     * A train the last run left on a station, whose way a direction then takes, is recorded in the setup where it
     * stands and kept there through the fold: the railway cannot stand it on a copy facing another way.  The rebuild
     * stands it on no Point rather than on Beta's copy facing east, and the fold keeps it facing west.
     *
     * MUTATION: record nothing, and this fails; so does a fold that clears its square, and a build that stands it on a
     * copy facing another way.
     */
    @Test
    public void testATrainTheRunLeftIsRecordedWhereItStandsWhenItsWayGoes() throws Exception
    {
        AutonomySession session = aRow("r34-railway", 8471, "Alpha", "Beta", "Gamma");

        Layout running = runningWithTheMoverOn(session, "Beta (westbound)");

        running.getPoint("Beta (westbound)").setArrivedFrom("E");

        // Nothing arrives at Beta on this row, so one of its two edges: the record must carry the road the railway
        // has.
        List<Edge> road = new ArrayList<>();

        for (Edge edge : running.getEdges())
        {
            if (road.isEmpty() && edge.getEnd() != null) road.add(edge);
        }

        assertFalse(road.isEmpty(), "precondition: the railway has no edge to give Beta as its road: "
            + running.getEdges().size() + " edges, " + namesOf(running));

        running.getPoint("Beta (westbound)").setArrivedAlong(road);

        String roadNames = StandingTrains.namesOfRoad(road);

        assertTrue(session.trains().getLocomotiveNameAt(BETA) == null, "precondition: the setup already has a train on Beta");

        directBothRoadsBesideBeta(session, Direction.TOWARD_A);

        assertEquals(session.trains().getLocomotiveNameAt(BETA), MOVED, "the train the run left on Beta, whose way the change"
            + " took, is not recorded where it stands");

        assertEquals(session.trains().getFacing(BETA), Side.W, "the train recorded on"
            + " Beta is not recorded facing west, as it stands");

        assertEquals(session.stations().getPointProperty(BETA, "arrivedFrom"), "E", "the train recorded on Beta is recorded"
            + " without the side it came in by");

        assertTrue(sameRoad(session.stations().getPointProperty(BETA, "arrivedAlong"), roadNames), "the train recorded on Beta is"
            + " recorded without the road it came in along: " + session.stations().getPointProperty(BETA, "arrivedAlong")
            + ", came along " + roadNames);

        Layout rebuilt = theRailwayOf(session);

        for (Point point : rebuilt.getPoints())
        {
            assertFalse(holds(point, MOVED),
                "the rebuild stood " + MOVED + " on " + point.getName() + ", though no copy of Beta faces west - a"
                + " copy facing another way: the copy is the facing");
        }

        session.fold().captureWhatTheRailwayOwns(rebuilt.toJSON(rebuilt.standingTrains().getLastPointsReached()),
            session.getStore().getActiveConfiguration(), null);

        assertEquals(session.trains().getLocomotiveNameAt(BETA), MOVED, "the fold of a railway that cannot stand the train"
            + " took it off the setup");

        assertEquals(session.trains().getFacing(BETA), Side.W, "the fold turned the"
            + " train on Beta round in the setup");

        assertEquals(session.trains().trainsOnNoPoint().get(BETA), Side.W, "the train"
            + " on no Point is not listed, facing west, for the diagram to draw on Beta: " + session.trains().trainsOnNoPoint());

        // Asked of the setup's list, since the railway does not have the train.
        assertFalse(session.trains().pausedTrainsOnNoPoint().contains(BETA), "control: the train on no Point is listed as"
            + " paused before anybody paused it");

        session.fold().setLocomotivePaused(MOVED, true);

        try
        {
            assertTrue(session.trains().pausedTrainsOnNoPoint().contains(BETA), "a paused train on no Point is not listed for"
                + " the diagram to draw grey (RSA60-C5): " + session.trains().pausedTrainsOnNoPoint());
        }
        finally
        {
            session.fold().setLocomotivePaused(MOVED, false);
        }
    }

    /**
     * A carry across a load after squares were moved puts each train back on its own station: while a declined edit
     * waits the trains are carried by the square the railway says each stands on, so a move moves the squares the
     * railway's Points say they are copies of, as it moves the setup's.
     *
     * MUTATION: move the setup's squares and not the railway's, and this fails.
     */
    @Test
    public void testACarryAfterAMoveKeepsEachTrainOnItsStation() throws Exception
    {
        File folder = aTempFolder("rsa7-b3-move");

        AutonomySession session = sessionOn(folder, aRowPage("main", 0, 8441, 4), "B3 move",
            "Alpha", "Beta", "Gamma", "Delta");

        Layout running = runningWithTheMoverOn(session, "Gamma (eastbound)");

        session.moveTiles(theRowTwoColumnsRight());
        session.saveWithoutReconciling();

        Layout built = carriedOver(running, folder, aRowPage("main", 2, 8441, 4));

        assertTrue(stoodOn(built, MOVED, "main:7,1", "Gamma"), MOVED + ", left on Gamma, is not on it after Gamma's"
            + " square was moved two columns (RSA7-B3): " + standingOn(built));
    }

    /**
     * A carry across a load after a page was renamed puts each train back on its own station: a rename moves the
     * squares the railway's Points say they are copies of, as it moves the setup's.
     *
     * MUTATION: rename the setup's page and not the railway's squares, and this fails.
     */
    @Test
    public void testACarryAfterAPageRenameKeepsEachTrainOnItsStation() throws Exception
    {
        File folder = aTempFolder("rsa7-b3-rename");

        AutonomySession session = sessionOn(folder, aRowPage("main", 0, 8451, 4),
            "B3 rename", "Alpha", "Beta", "Gamma", "Delta");

        Layout running = runningWithTheMoverOn(session, "Gamma (eastbound)");

        session.renamePage("main", "yard");
        session.saveWithoutReconciling();

        Layout built = carriedOver(running, folder, aRowPage("yard", 0, 8451, 4));

        assertTrue(stoodOn(built, MOVED, "yard:5,1", "Gamma"), MOVED + ", left on Gamma, is not on it after its page"
            + " was renamed (RSA7-B3): " + standingOn(built));
    }

    /**
     * A move canceled puts the railway's squares back with the setup's, or the carry reads every train's square as the
     * move had made it, against the pages as they were.
     *
     * MUTATION: put the setup back and not the railway's squares, and this fails.
     */
    @Test
    public void testACancelledMovePutsTheRailwaysSquaresBack() throws Exception
    {
        File folder = aTempFolder("rsa7-b3-cancel");

        AutonomySession session = sessionOn(folder, aRowPage("main", 0, 8461, 4),
            "B3 cancel", "Alpha", "Beta", "Gamma", "Delta");

        Layout running = runningWithTheMoverOn(session, "Gamma (eastbound)");

        JSONObject asOpened = session.edits().snapshotSetup();

        session.moveTiles(theRowTwoColumnsRight());

        assertTrue(stoodOn(running, MOVED, "main:7,1", "Gamma"), "precondition: the move did not move the railway's"
            + " squares: " + standingOn(running));

        assertTrue(session.edits().restoreSetup(asOpened), "precondition: Cancel could not put the setup back");

        Layout built = carriedOver(running, folder, aRowPage("main", 0, 8461, 4));

        assertTrue(stoodOn(built, MOVED, "main:5,1", "Gamma"), MOVED + ", left on Gamma, is not on it after a move"
            + " was cancelled (RSA7-B3): " + standingOn(built));
    }

    /**
     * Stations moved together in the track editor keep the timetable's legs through them: a move moves what the carry
     * remembers with the squares, or each leg is carried to the station now on its old square.
     *
     * MUTATION: leave the carry's memory where the squares were, and this fails.
     */
    @Test
    public void testAMoveKeepsTheTimetableOnItsStations() throws Exception
    {
        Timetabled made = fiveStationsWithATimetable("rsa8-b2-save", 8471);
        AutonomySession session = made.session;

        session.moveTiles(shiftRow(made.page, 2));

        assertEquals(legsOf(session), made.before, "a move of stations together carried the timetable's legs to the stations"
            + " now on their old squares (RSA8-B2)");
    }

    /**
     * The same after the track editor's Cancel, which must put back what the move made the carry remember.
     *
     * MUTATION: put back the setup and not what the carry remembers, and this fails.
     */
    @Test
    public void testACancelledMoveKeepsTheTimetableOnItsStations() throws Exception
    {
        Timetabled made = fiveStationsWithATimetable("rsa8-b2-cancel", 8481);
        AutonomySession session = made.session;

        JSONObject asOpened = session.edits().snapshotSetup();

        session.moveTiles(shiftRow(made.page, 2));

        assertTrue(session.edits().restoreSetup(asOpened), "precondition: Cancel could not put the setup back");

        assertEquals(legsOf(session), made.before, "a move cancelled carried the timetable's legs to other stations (RSA8-B2)");
    }

    /**
     * The same after the track editor's Ctrl+Z: the undo point holds what the carry remembers and every stored leg, and
     * the undo puts both back.
     *
     * MUTATION: put back the page's setup alone at an undo, and this fails.
     */
    @Test
    public void testAnUndoneMoveKeepsTheTimetableOnItsStations() throws Exception
    {
        Timetabled made = fiveStationsWithATimetable("rsa8-b2-undo", 8491);
        AutonomySession session = made.session;

        Map<String, Object> undoPoint = session.edits().snapshotPage("main");

        session.moveTiles(shiftRow(made.page, 2));

        shiftRow(made.page, -2);
        session.edits().restorePage("main", undoPoint);

        assertEquals(legsOf(session), made.before, "a move undone carried the timetable's legs to other stations (RSA8-B2)");
    }

    /**
     * A leg to a station with no name of its own names it as before once a move is undone: the move renamed the names
     * made from its square ("main 5,1" became "main 7,1"), and the undo must name them back.
     *
     * MUTATION: put back the page's setup alone at an undo, and this fails.
     */
    @Test
    public void testAnUndoneMoveNamesAnUnnamedStationAsBefore() throws Exception
    {
        File folder = aTempFolder("rsa8-b2-unnamed");

        LayoutDiagram page = aRowPage("main", 0, 8501, 5, 13);

        AutonomySession session = sessionOn(folder, page, "B2 unnamed", "Alpha", "Beta");

        for (int x = 5; x <= 9; x += 2)
        {
            session.stations().setStation(square(x), true);
        }

        session.save();

        String[] leg = edgeFrom(new JSONObject(session.buildConfiguration()), "Beta", "main 5,1");

        assertNotNull(leg, "precondition: no edge from Beta to the unnamed station after it");

        session.fold().setGlobal("timetable", new JSONArray().put(anEntry(MOVED, 1, 5, leg)));

        String before = legsOf(session);

        Map<String, Object> undoPoint = session.edits().snapshotPage("main");

        session.moveTiles(shiftRow(page, 2));

        assertTrue(legsOf(session).contains("main 7,1"), "precondition: the move did not rename the unnamed station's"
            + " leg: " + legsOf(session));

        shiftRow(page, -2);
        session.edits().restorePage("main", undoPoint);

        assertEquals(legsOf(session), before, "a move undone left the leg naming the unnamed station by its moved square"
            + " (RSA8-B2)");
    }

    /**
     * A move undone puts the railway's squares back with the page's setup, as Cancel does, or while a declined edit
     * waits the carry puts each train on the station its moved square held.
     *
     * MUTATION: put back the page's setup alone at an undo, and this fails.
     */
    @Test
    public void testAnUndoneMovePutsTheRailwaysSquaresBack() throws Exception
    {
        File folder = aTempFolder("rsa8-b3-undo");

        LayoutDiagram page = aRowPage("main", 0, 8511, 4, 11);

        AutonomySession session = sessionOn(folder, page, "B3 undo", "Alpha", "Beta",
            "Gamma", "Delta");

        Layout running = runningWithTheMoverOn(session, "Gamma (eastbound)");

        Map<String, Object> undoPoint = session.edits().snapshotPage("main");

        session.moveTiles(shiftRow(page, 2));

        assertTrue(stoodOn(running, MOVED, "main:7,1", "Gamma"), "precondition: the move did not move the railway's"
            + " squares: " + standingOn(running));

        shiftRow(page, -2);
        session.edits().restorePage("main", undoPoint);

        assertTrue(stoodOn(running, MOVED, "main:5,1", "Gamma"), "a move undone left the railway's squares moved, so"
            + " the carry puts each train on the station its moved square holds (RSA8-B3): " + standingOn(running));
    }

    /** A setup with a timetable, on one page, and the timetable's legs as they were made. */
    private static final class Timetabled
    {
        final AutonomySession session;
        final LayoutDiagram page;
        final String before;

        Timetabled(AutonomySession session, LayoutDiagram page)
        {
            this.session = session;
            this.page = page;
            this.before = legsOf(session);
        }
    }

    /**
     * Alpha to Epsilon, two squares apart on one row of a page wide enough to move them, a timetable of Beta to Gamma
     * eastward and Delta to Gamma westward.
     */
    private static Timetabled fiveStationsWithATimetable(String folderName, int firstSensor) throws Exception
    {
        File folder = aTempFolder(folderName);

        LayoutDiagram page = aRowPage("main", 0, firstSensor, 5, 13);

        AutonomySession session = sessionOn(folder, page, folderName, "Alpha", "Beta",
            "Gamma", "Delta", "Epsilon");

        JSONObject built = new JSONObject(session.buildConfiguration());

        String[] x = edgeFrom(built, "Beta (eastbound)", "Gamma (eastbound)");
        String[] y = edgeFrom(built, "Delta (westbound)", "Gamma (westbound)");

        assertTrue(x != null && y != null, "precondition: the two legs are not built: " + x + ", " + y);

        session.fold().setGlobal("timetable", new JSONArray().put(anEntry(MOVED, 1, 5, x)).put(anEntry(MOVED, 1, 5, y)));

        return new Timetabled(session, page);
    }

    /** A timetable entry over one leg, as the setup stores it. */
    private static JSONObject anEntry(String train, long executionTime, long secondsToNext, String[] leg)
    {
        return new JSONObject().put("loc", train).put("executionTime", executionTime).put("secondsToNext", secondsToNext)
            .put("path", new JSONArray().put(new JSONObject().put("start", leg[0]).put("end", leg[1])));
    }

    private static String[] edgeFrom(JSONObject built, String from, String to)
    {
        for (Object o : built.getJSONArray("edges"))
        {
            JSONObject e = (JSONObject) o;

            if (e.getString("start").startsWith(from) && e.getString("end").startsWith(to))
            {
                return new String[] {e.getString("start"), e.getString("end")};
            }
        }

        return null;
    }

    private static String legsOf(AutonomySession session)
    {
        StringBuilder out = new StringBuilder();

        JSONArray table = new JSONArray(String.valueOf(session.fold().getGlobal("timetable")));

        for (int i = 0; i < table.length(); i++)
        {
            for (Object p : table.getJSONObject(i).getJSONArray("path"))
            {
                JSONObject leg = (JSONObject) p;

                out.append(out.length() == 0 ? "" : "; ").append(leg.getString("start")).append(" -> ")
                    .append(leg.getString("end"));
            }
        }

        return out.toString();
    }

    private static Map<TileKey,
        TileKey> shiftRow(LayoutDiagram page, int by)
        throws Exception
    {
        Map<TileKey, TileKey>
            moves = new LinkedHashMap<>();

        List<LayoutDiagramComponent> all = new ArrayList<>();

        for (int x = 0; x < page.getSx(); x++)
        {
            LayoutDiagramComponent c = page.getComponent(x, 1);

            if (c != null) all.add(c);
        }

        for (LayoutDiagramComponent c : all) page.addComponent(null, c.getX(), 1);

        for (LayoutDiagramComponent c : all)
        {
            int x = c.getX();

            c.setX(x + by);
            page.addComponent(c, x + by, 1);

            moves.put(new TileKey(page.getName(), x, 1),
                new TileKey(page.getName(), x + by, 1));
        }

        return moves;
    }

    /**
     * A page ticked out keeps its timetable entries through the railway's load and its fold (*"Just keep the entries,
     * and if a path is run that contains a point on a disabled page, reject it with an error"*): the railway built
     * without the page holds its entries as it read them, unrunnable, and the fold writes them back.
     *
     * MUTATION: drop an entry the railway cannot build at the load, and this fails.
     */
    @Test
    public void testAPageOutKeepsItsEntriesThroughTheLoadAndTheFold() throws Exception
    {
        File folder = aTempFolder("keep-the-entries");

        AutonomySession session = twoPagesWithATimetable(folder, "keep", 8541, null);

        String before = legsOf(session);

        session.setPageExcluded("second", true);
        session.rebuild();

        Layout running = theRailwayOf(session);

        assertEquals(running.getTimetable().size(), 2, "the railway built without the page dropped its entry, which"
            + " the next fold erases: " + running.getTimetable());

        assertTrue(running.getTimetable().get(0).isRunnable(), "precondition: the entry on the page in play reads as"
            + " unrunnable");

        assertFalse(running.getTimetable().get(1).isRunnable(), "the entry through the page left out reads as"
            + " runnable");

        session.fold().captureFromLayout(running.toJSON(running.standingTrains().getLastPointsReached()));

        assertEquals(legsOf(session), before, "the fold of the railway built without the page changed the timetable");

        session.setPageExcluded("second", false);
        session.rebuild();

        model.parseAuto(session.buildConfiguration());

        List<TimetablePath> back = model.getAutoLayout().getTimetable();

        assertTrue(back.size() == 2 && back.get(0).isRunnable() && back.get(1).isRunnable(), "the page's entry does"
            + " not run once the page is back: " + back);
    }

    /**
     * Start Timetable asks each locomotive to stand where its first entry the railway can run starts: an entry through
     * a page left out has no start on the railway.
     *
     * MUTATION: ask each locomotive's first entry whatever it is, and this fails.
     */
    @Test
    public void testStartTimetableAsksOnlyEntriesTheRailwayCanRun() throws Exception
    {
        File folder = aTempFolder("start-the-timetable");

        String other = model.getLocList().stream().filter(name -> !MOVED.equals(name)).findFirst().orElse(null);

        assertNotNull(other, "precondition: no second locomotive in the database");

        AutonomySession session = twoPagesWithATimetable(folder, "start", 8551, other);

        session.setPageExcluded("second", true);
        session.rebuild();

        Layout running = theRailwayOf(session);

        assertEquals(running.getTimetable().size(), 2, "precondition: the railway did not keep the page's entry");

        TimetablePath first = running.getTimetable().get(0);

        assertTrue(running.moveLocomotive(MOVED, first.getStart().getName(), false), "precondition: " + MOVED
            + " not stood where its entry starts");

        TimetablePath notThere = running.timetable().aTrainNotAtItsStart();

        assertNull(notThere, "Start Timetable refused the timetable over an entry the railway cannot run, whose"
            + " train has nowhere on the railway to stand: " + notThere);
    }

    /**
     * Two pages of three stations each, Alpha to Gamma on "main" and Delta to Zeta on "second", and a timetable of Beta
     * to Gamma for `MOVED` and Epsilon to Zeta for this locomotive (MOVED where null): the session, saved.
     */
    private static AutonomySession twoPagesWithATimetable(File folder,
        String configuration, int firstSensor, String secondTrain) throws Exception
    {
        LayoutDiagram main = aRowPage("main", 0, firstSensor, 3);
        LayoutDiagram second = aRowPage("second", 0, firstSensor + 5, 3);

        second.setPageId("2");

        AutonomySession session = sessionOver(folder, main, second);

        session.initialize(configuration);
        nameTheStations(session, "main", "Alpha", "Beta", "Gamma");
        nameTheStations(session, "second", "Delta", "Epsilon", "Zeta");

        JSONObject built = new JSONObject(session.buildConfiguration());

        String[] x = edgeFrom(built, "Beta (eastbound)", "Gamma");
        String[] y = edgeFrom(built, "Epsilon (eastbound)", "Zeta");

        assertTrue(x != null && y != null, "precondition: the two legs are not built");

        session.fold().setGlobal("timetable", new JSONArray().put(anEntry(MOVED, 0, 0, x))
            .put(anEntry(secondTrain == null ? MOVED : secondTrain, 0, 0, y)));
        session.save();

        return session;
    }

    /**
     * The editor's Cancel after two stations' names were swapped keeps the timetable on its stations: what the carry of
     * names remembers is taken when the editor opens, as its snapshot is, and put back whether or not a move was made.
     *
     * MUTATION: put back what the carry remembers only after a move, and this fails.
     */
    @Test
    public void testACancelAfterTwoNamesSwappedKeepsTheTimetable() throws Exception
    {
        Timetabled made = fiveStationsWithATimetable("rsa9-b2-swap", 8561);
        AutonomySession session = made.session;

        JSONObject asOpened = session.edits().snapshotSetup();

        session.edits().beginEditSession();

        try
        {
            session.stations().setPointName(BETA, "Tmp");
            session.stations().setPointName(GAMMA, "Beta");
            session.stations().setPointName(BETA, "Gamma");

            assertFalse(legsOf(session).equals(made.before), "precondition: the legs did not follow the swapped names");

            assertTrue(session.edits().restoreSetup(asOpened), "precondition: Cancel could not put the setup back");

            assertEquals(legsOf(session), made.before, "a Cancel after two names were swapped carried the timetable's legs to"
                + " the other stations (RSA9-B2)");
        }
        finally
        {
            session.edits().endEditSession();
        }
    }

    /**
     * Start Timetable asks nothing of the entries past the one the run will stop at: a train whose only entry comes
     * after it never sets off, so asking where it stands would refuse the timetable.
     *
     * MUTATION: ask every entry the railway can run, past the stop too, and this fails.
     */
    @Test
    public void testStartTimetableAsksNothingPastTheEntryTheRunStopsAt() throws Exception
    {
        File folder = aTempFolder("start-past-the-stop");

        String other = model.getLocList().stream().filter(name -> !MOVED.equals(name)).findFirst().orElse(null);

        assertNotNull(other, "precondition: no second locomotive in the database");

        AutonomySession session = twoPagesWithATimetable(folder, "past the stop", 8571, null);

        JSONObject built = new JSONObject(session.buildConfiguration());

        String[] z = edgeFrom(built, "Beta (westbound)", "Alpha");

        assertNotNull(z, "precondition: no edge from Beta westward to Alpha");

        JSONArray table = new JSONArray(String.valueOf(session.fold().getGlobal("timetable")));

        table.put(anEntry(other, 0, 0, z));

        session.fold().setGlobal("timetable", table);

        session.setPageExcluded("second", true);
        session.rebuild();

        Layout running = theRailwayOf(session);

        assertEquals(running.getTimetable().size(), 3, "precondition: the railway did not keep the three entries");

        assertFalse(running.getTimetable().get(1).isRunnable(), "precondition: the second entry can run");

        assertTrue(running.moveLocomotive(MOVED, running.getTimetable().get(0).getStart().getName(), false),
            "precondition: " + MOVED + " not stood where its entry starts");

        TimetablePath notThere = running.timetable().aTrainNotAtItsStart();

        assertNull(notThere, "Start Timetable asked where a train stands of an entry past the one the run stops at"
            + " (RSA10-B2): " + notThere);
    }

    private static LayoutDiagram aRowPage(String name, int offset, int firstSensor, int count)
        throws Exception
    {
        return aRowPage(name, offset, firstSensor, count, 2 * count + 1 + offset);
    }

    private static LayoutDiagram aRowPage(String name, int offset, int firstSensor, int count,
        int width) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram(name, width, 3, null, null);

        for (int i = 0; i < count; i++)
        {
            Diagrams.feedback(page, offset + 1 + 2 * i, 1, firstSensor + i, firstSensor + i);

            if (i + 1 < count)
            {
                Diagrams.straight(page, offset + 2 + 2 * i, 1);
            }
        }

        page.setPageId("1");

        return page;
    }

    private static AutonomySession sessionOn(File folder,
        LayoutDiagram page, String configuration, String... names) throws Exception
    {
        AutonomySession session = unsavedSessionOn(folder, page, configuration, names);

        session.save();

        return session;
    }

    private static AutonomySession unsavedSessionOn(File folder, LayoutDiagram page, String configuration, String... names)
        throws Exception
    {
        AutonomySession session = sessionOver(folder, page);

        session.initialize(configuration);
        nameTheStations(session, page.getName(), names);

        return session;
    }

    /** Makes every other square of a page's row, from the first sensor on, a station of these names. */
    private static void nameTheStations(AutonomySession session, String page, String... names)
    {
        for (int i = 0; i < names.length; i++)
        {
            TileKey square = new TileKey(page, 1 + 2 * i, 1);

            session.stations().setStation(square, true);
            session.stations().setPointName(square, names[i]);
        }
    }

    private static AutonomySession sessionOver(File folder, LayoutDiagram... pages) throws Exception
    {
        AutonomySession next = new AutonomySession(folder);

        next.open(Arrays.asList(pages));

        return next;
    }

    private static boolean stoodOn(Layout layout, String train, String square, String name)
    {
        Point at = whereItStands(layout, train);

        return at != null && square.equals(at.getSquare()) && at.getName().startsWith(name);
    }

    /**
     * A train the last run left on a station that is then marked one trains only pass through stands there still after
     * the rebuild: the put-back must not refuse a copy that is no station.  The train IS there.
     *
     * MUTATION: refuse a copy that is no station in the put-back, and this fails.
     */
    @Test
    public void testATrainOnAStationMadePassThroughIsPutBackOnIt() throws Exception
    {
        AutonomySession session = aRow("r35-passthrough", 8481, "Alpha", "Beta", "Gamma");

        Layout running = runningWithTheMoverOn(session, "Beta (westbound)");

        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        session.stations().setStation(BETA, false);

        Layout rebuilt = theRailwayOf(session);

        Set<String> notBack = putBack(rebuilt, standing, session);

        Point on = whereItStands(rebuilt, MOVED);

        assertTrue(on != null && "main:3,1".equals(on.getSquare()), MOVED + " is not on Beta after Beta was made a"
            + " station trains only pass through, though it stands there - the square reads free: " + standingOn(rebuilt)
            + "; not put back: " + notBack);
    }

    /**
     * A train the last run turned around on a station, whose turning is then taken away, is recorded where it stands and
     * reported, not left where the setup last had it: no copy of the square faces its way any more.
     *
     * MUTATION: put nothing on the list of trains not put back for a copy the rebuild has not got, and this fails.
     */
    @Test
    public void testATrainWhoseTurnIsTakenAwayIsRecordedWhereItStands() throws Exception
    {
        AutonomySession session = aRow("r35-turn", 8491, "Alpha", "Beta", "Gamma");

        directBothRoadsBesideBeta(session, Direction.TOWARD_A);
        session.stations().setPointProperty(BETA, AutonomyBuilder.CAN_REVERSE, Boolean.TRUE);

        Layout running = theRailwayOf(session);

        session.setRunningLayoutSource(() -> model.getAutoLayout());

        String turned = null;

        for (Point point : running.getPoints())
        {
            if ("main:3,1".equals(point.getSquare()) && point.getName().contains(", reverse)")) turned = point.getName();
        }

        assertNotNull(turned, "precondition: Beta has no turning copy: " + namesOf(running));

        assertTrue(running.moveLocomotive(MOVED, turned, false, true), "precondition: " + MOVED + " not stood on "
            + turned);

        running.getPoint(turned).setArrivedFrom("W");

        List<Edge> road = new ArrayList<>();

        for (Edge edge : running.getEdges())
        {
            if (road.isEmpty() && edge.getEnd() != null && turned.equals(edge.getEnd().getName())) road.add(edge);
        }

        assertFalse(road.isEmpty(), "precondition: no edge ends on " + turned);

        running.getPoint(turned).setArrivedAlong(road);

        String roadNames = StandingTrains.namesOfRoad(road);

        Map<String, String[]> standing = TrainControlUI.whereTheTrainsAre(running);

        session.stations().setPointProperty(BETA, AutonomyBuilder.CAN_REVERSE, null);

        Layout rebuilt = theRailwayOf(session);

        Set<String> notBack = putBack(rebuilt, standing, session);

        assertTrue(notBack.contains(MOVED), MOVED + " could not be put back - no copy of Beta faces its way - and the"
            + " put-back did not say so: " + notBack + ", " + standingOn(rebuilt));

        RunningLayoutSync.recordTheTrainsNotPutBack(rebuilt, standing, notBack, session, line -> { });

        assertEquals(session.trains().getLocomotiveNameAt(BETA), MOVED, MOVED + " is not recorded on Beta, where it stands");

        String facing = standing.get(MOVED)[4];

        assertEquals(String.valueOf(session.trains().getFacing(BETA)), facing, MOVED + " is not recorded facing the way it"
            + " stands");

        assertEquals(session.stations().getPointProperty(BETA, "arrivedFrom"), "W", MOVED + " is recorded without the side it"
            + " came in by");

        assertTrue(sameRoad(session.stations().getPointProperty(BETA, "arrivedAlong"), roadNames), MOVED + " is recorded without"
            + " the road it came in along: " + session.stations().getPointProperty(BETA, "arrivedAlong") + ", came along "
            + roadNames);

        assertTrue(findings(session, AutonomyChecks.FACING_IMPOSSIBLE, BETA).stream()
            .anyMatch(finding -> finding.getSeverity() == AutonomyChecks.Severity.ERROR),
            "the train recorded on Beta, which no copy of it can hold, is not reported as an error: "
            + session.checks().check());
    }

    /**
     * A setup record the last run has outrun raises no error: the railway has the train on another square, and the
     * railway wins.  The train the railway has nowhere, recorded where it cannot stand, is listed for the diagram to
     * draw there.
     *
     * MUTATION: ask the setup alone for the error, and this fails.
     */
    @Test
    public void testARecordTheRunOutranRaisesNoError() throws Exception
    {
        AutonomySession session = aRow("r35-stale", 8501, "Alpha", "Beta", "Gamma");

        session.trains().placeLocomotive(BETA, MOVED);
        session.trains().setFacing(BETA, Side.W);

        Layout running = runningWithTheMoverOn(session, "Gamma");

        directBothRoadsBesideBeta(session, Direction.TOWARD_A);

        assertEquals(findings(session, AutonomyChecks.FACING_IMPOSSIBLE, BETA), Collections.emptyList(), "an error about"
            + " Beta, where the setup's record says " + MOVED + " stands, while the railway has it on Gamma");

        assertFalse(session.trains().trainsOnNoPoint().containsKey(BETA), "a record the run outran is listed as a train on no"
            + " Point");
    }

    /**
     * A train of the railway's beside a link that is switched off, where no copy then faces its way, is recorded where
     * it stands: `setPortalDisabled` writes it, as a direction does.
     *
     * MUTATION: take the record out of `setPortalDisabled`, and this fails.
     */
    @Test
    public void testATrainBesideALinkSwitchedOffIsRecordedWhereItStands() throws Exception
    {
        File folder = aTempFolder("r35-link");

        LayoutDiagram page = new LayoutDiagram("main", 7, 3, null, null);

        componentType[] row = {
            componentType.LINK,
            componentType.FEEDBACK,
            componentType.STRAIGHT,
            componentType.FEEDBACK,
            componentType.STRAIGHT,
            componentType.FEEDBACK,
            componentType.LINK};

        int sensor = 8511;

        for (int x = 0; x < row.length; x++)
        {
            boolean feedback = row[x] == componentType.FEEDBACK;

            page.addComponent(row[x], x, 1, x == 0 ? 2 : 0, 0, feedback ? sensor : 0, feedback ? sensor++ : 0,
                Accessory.accessoryDecoderType.MM2, null);
        }

        page.setPageId("1");

        AutonomySession session = unsavedSessionOn(folder, page, "r35-link", "Alpha", "Beta", "Gamma");

        TileKey east = square(6);

        session.pairPortals(square(0), east);

        Layout running = runningWithTheMoverOn(session, "Gamma (westbound)");

        assertTrue(session.trains().getLocomotiveNameAt(GAMMA) == null, "precondition: the setup already has a train on Gamma");

        session.directions().setPortalDisabled(east, true);

        assertTrue(session.getStore().isPortalDisabled(east), "precondition: the link was not switched off");

        assertEquals(session.trains().getLocomotiveNameAt(GAMMA), MOVED, "the train beside the link switched off, which no copy"
            + " of Gamma faces the way of now, is not recorded where it stands");

        assertEquals(session.trains().getFacing(GAMMA), Side.W, "the train recorded on Gamma is not recorded facing"
            + " west, as it stands");
    }

    /**
     * A setup record the last run outran raises no error where the railway has the train on the same square facing the
     * other way: a run turned it and brought it back, and the setup's facing is the one it set off with.
     *
     * MUTATION: ask the setup's facing for a train the railway has on the same square, and this fails.
     */
    @Test
    public void testARecordTheRunTurnedRaisesNoError() throws Exception
    {
        AutonomySession session = aRow("r36-turned", 8521, "Alpha", "Beta", "Gamma");

        session.trains().placeLocomotive(BETA, MOVED);
        session.trains().setFacing(BETA, Side.E);

        Layout running = runningWithTheMoverOn(session, "Beta (westbound)");

        directBothRoadsBesideBeta(session, Direction.TOWARD_B);

        assertEquals(findings(session, AutonomyChecks.FACING_IMPOSSIBLE, BETA), Collections.emptyList(), "an error about the"
            + " facing the setup recorded for " + MOVED + " on Beta, while the railway has it there facing west");
    }

    /**
     * Home All Trains Where They Stand homes each train where the railway has it, not where the setup last had it: from
     * the track diagram's menu, which folds nothing first.
     *
     * MUTATION: walk the setup's placements alone, and this fails.
     */
    @Test
    public void testHomeAllHomesTheTrainsWhereTheyStand() throws Exception
    {
        AutonomySession session = aRow("r36-home", 8531, "Alpha", "Beta", "Gamma", "Delta");

        session.trains().placeLocomotive(BETA, MOVED);

        runningWithTheMoverOn(session, "Gamma (eastbound)");

        session.trains().homeEveryPlacedTrain();

        assertEquals(session.stations().getPointProperty(GAMMA, "home"), MOVED, MOVED + " was not homed on Gamma, where it stands");

        assertNull(session.stations().getPointProperty(BETA, "home"), MOVED + " was homed on Beta, where it set off from");
    }

    /**
     * The no-length notice, on the square a train stands on after a run, names that train and not the one the setup
     * recorded there.
     *
     * MUTATION: name the setup's train, and this fails.
     */
    @Test
    public void testTheNoLengthNoticeNamesTheTrainThatStandsThere() throws Exception
    {
        AutonomySession session = aRow("r37-length", 8541, "Alpha", "Beta", "Gamma", "Delta");

        session.trains().placeLocomotive(BETA, MOVED);
        session.setTrainLengthSource(name -> 0);

        runningWithTheMoverOn(session, "Gamma (eastbound)");

        assertEquals(findings(session, AutonomyChecks.NO_TRAIN_LENGTH, GAMMA).stream()
            .map(AutonomyChecks.Finding::getSubject).collect(Collectors.toList()), Collections.singletonList(MOVED),
            "the no-length notice on Gamma, where " + MOVED + " stands, does not name it");
    }

    /** What the setup's checks say of this kind about this square. */
    private static List<AutonomyChecks.Finding> findings(AutonomySession session, String kind, TileKey square)
    {
        return session.checks().check().stream()
            .filter(finding -> kind.equals(finding.getMessageKey()) && square.equals(finding.getTile()))
            .collect(Collectors.toList());
    }

    /**
     * Whether a recorded road is the road a train came in along: the same steps between the same squares' Points, by
     * name before any heading.
     */
    private static boolean sameRoad(Object recorded, String came)
    {
        if (recorded == null || came == null) return false;

        JSONArray was = new JSONArray(came);
        JSONArray now = new JSONArray(recorded.toString());

        if (was.length() != now.length() || now.length() == 0) return false;

        for (int i = 0; i < now.length(); i++)
        {
            for (int end = 0; end < 2; end++)
            {
                if (!base(was.getJSONArray(i).getString(end)).equals(base(now.getJSONArray(i).getString(end)))) return false;
            }
        }

        return true;
    }

    private static String base(String name)
    {
        int heading = name.indexOf(" (");

        return heading < 0 ? name : name.substring(0, heading);
    }
}
