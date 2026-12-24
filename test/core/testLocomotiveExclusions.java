package core;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.HomeStaging;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RouteSearch;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.Diagrams;
import support.LayoutSandbox;
import support.Reflect;
import support.TestStation;
import support.TrackPlan;
import static org.testng.Assert.*;

/**
 * A locomotive excluded from a point is not sent through it, or to it.
 *
 * Adam: "make sure we have test cases for locomotive exclusions - both on points that are intermediate, and stations -
 * that paths that try to send a locomotive down those are refused."
 *
 * An excluded **intermediate** point cannot be TRAVERSED (`isPathClear`); an excluded **station** cannot be STOPPED AT
 * and may still be driven through.  The asymmetry is deliberate: blocking passage through stations too was reverted
 * (see `Layout.isPathClear`), because on Adam's railway it removed 45% of the reachable station pairs.  The third test
 * pins the passage that is allowed and goes red if the two rules are merged.
 */
public class testLocomotiveExclusions
{
    private static MarklinControlStation model;

    /**
     * The sandbox, opened BEFORE the model and held for the class: init() loads whatever layout the machine's
     * preferences point at, which on Adam's machine is his real railway, and a sandbox opened after the model protects
     * nothing.
     */
    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();
    }

    @AfterClass
    public static void tearDownClass()
    {
        if (sandbox != null) sandbox.close();
    }

    /** A locomotive excluded from an intermediate point is not routed through it. */
    @Test
    public void testAnExcludedIntermediatePointIsNotTraversed() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive loc = placed(layout);

        // Both ways are open to begin with: without it, "no route through EX_Middle" could be true because there never
        // was one.
        assertTrue(usesPoint(layout.getPossiblePaths(loc, false), "EX_Middle"),
            "the fixture does not route through EX_Middle at all, so excluding it would prove nothing");

        list(layout, "EX_Middle", loc);

        assertFalse(usesPoint(layout.getPossiblePaths(loc, false), "EX_Middle"),
            "a locomotive excluded from an intermediate point was still routed through it - the "
            + "exclusion on a non-station means it may not pass, not merely may not stop");
    }

    /**
     * A locomotive excluded from a station is not sent there.  Asked of pickPath, where autonomy CHOOSES, not of
     * getPossiblePaths, which applies no exclusions (it feeds the right-click menu).  EX_Far is the only place
     * autonomy may choose here, so refusing it means refusing everything and the assertion is a null.
     */
    @Test
    public void testAnExcludedStationIsNotChosenAsADestination() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive loc = placed(layout);

        assertNotNull(layout.pickPath(loc),
            "the fixture offers autonomy nothing at all, so excluding a station would prove nothing");

        list(layout, "EX_Far", loc);

        assertNull(layout.pickPath(loc),
            "a locomotive excluded from the only station it could be sent to was still sent there");
    }

    /**
     * ...and may still drive THROUGH an excluded station, the half that is easy to break.  EX_Through is a station
     * autonomy may not choose, so its exclusion can only affect passage.
     */
    @Test
    public void testAnExcludedStationMayStillBeDrivenThrough() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive loc = placed(layout);

        layout.getPoint("EX_Through").setAutoDestination(false);

        assertNotNull(layout.pickPath(loc),
            "the fixture cannot reach EX_Far past EX_Through, so this proves nothing");

        list(layout, "EX_Through", loc);

        assertNotNull(layout.pickPath(loc),
            "excluding a STATION stopped the locomotive driving through it to somewhere else. That is "
            + "the change that was tried and reverted: on Adam's railway it removed 45% of the "
            + "reachable station pairs, because he uses station exclusions on through routes");
    }

    /**
     * Excluding ONE locomotive does not shut the point to the others: `!getExcludedLocs().isEmpty()` in place of
     * `getExcludedLocs().contains(loc)` would stay green for a single locomotive.  Both enforcement points are asked,
     * passage (`isPathClear`) and stopping (`pickPath`), each placing a DIFFERENT locomotive.
     *
     * MUTATION this catches: `!getExcludedLocs().isEmpty()` in place of `contains(loc)`, at either
     * `isPathClear` or `canEnter`'s station rule, fails the half that guards it.
     */
    @Test
    public void testExcludingOneLocomotiveDoesNotBarTheOthers() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive first = placed(layout);
        Locomotive second = other(first);

        // passage
        list(layout, "EX_Middle", first);

        assertFalse(usesPoint(layout.getPossiblePaths(first, false), "EX_Middle"),
            "precondition: the exclusion has to bite the locomotive it names, or the assertion "
            + "below passes for a rule that is not being enforced at all");

        layout.moveLocomotive(second.getName(), "EX_Start", false);

        assertTrue(usesPoint(layout.getPossiblePaths(second, false), "EX_Middle"),
            "a locomotive that is NOT excluded was refused passage through the point, so one "
            + "operator's exclusion has shut it to the whole fleet");

        // stopping
        Layout station = twoWaysRound();

        Locomotive firstAgain = placed(station);
        Locomotive secondAgain = other(firstAgain);

        list(station, "EX_Far", firstAgain);

        assertNull(station.pickPath(firstAgain),
            "precondition: EX_Far is the only place autonomy may choose, so the named locomotive "
            + "must be refused - otherwise the assertion below proves nothing");

        station.moveLocomotive(secondAgain.getName(), "EX_Start", false);

        assertNotNull(station.pickPath(secondAgain),
            "a locomotive that is NOT excluded was refused the only destination on the layout, so "
            + "excluding one train from a station has taken it out of service for everybody");
    }

    /**
     * A station whose list names the only locomotives allowed takes the named one and no other (FR-121).  Autonomy
     * sends the named locomotive to EX_Far, the one place it may choose here, and refuses the other.
     *
     * MUTATION: read an allow-only list as a list of exclusions - in `pickPath`, or in the yield probe that mirrors it
     * - and this fails.
     */
    @Test
    public void testAnAllowOnlyStationTakesOnlyTheLocomotivesItNames() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive first = placed(layout);
        Locomotive second = other(first);

        Point far = list(layout, "EX_Far", first);
        far.setAllowOnlyListed(true);

        assertNotNull(layout.pickPath(first), "the one locomotive an allow-only station names was not sent to it");

        assertTrue(theYieldProbeSends(layout, first), "the yield probe says autonomy has nowhere to send the one"
            + " locomotive an allow-only station names");

        layout.moveLocomotive(second.getName(), "EX_Start", false);

        assertNull(layout.pickPath(second), "a locomotive an allow-only station does not name was sent to it - Adam:"
            + " \"just flip it to anything other than what is selected by the user\"");

        assertFalse(theYieldProbeSends(layout, second), "the yield probe says autonomy has somewhere to send a"
            + " locomotive an allow-only station does not name - the other trains would wait for a train never sent");
    }

    /**
     * And a locomotive added to the database after the list was made is kept out too: the list is read in its mode.
     * THE CONTROL: the same list keeping the chosen locomotives out lets the new one in.
     *
     * MUTATION: make an allow-only list a list of exclusions of the locomotives there are when it is set, and this
     * fails.
     */
    @Test
    public void testAnAllowOnlyListKeepsOutALocomotiveAddedLater() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive first = placed(layout);

        Point far = list(layout, "EX_Far", first);
        far.setAllowOnlyListed(true);

        String name = "FR-121 added later";

        Locomotive later = model.newMM2Locomotive(name, 79);

        try
        {
            assertNotNull(later, "precondition: no locomotive was added");

            assertTrue(far.excludes(later), "a locomotive added after an allow-only list was made is let in - Adam: \"we"
                + " don't want to allow new locomotives that get added later when that mode is on\"");

            assertFalse(far.excludes(first), "the locomotive an allow-only list names is kept out");

            far.setAllowOnlyListed(false);

            assertFalse(far.excludes(later), "control: a list keeping the chosen locomotives out kept a new one out too");
        }
        finally
        {
            model.deleteLoc(name);
        }
    }

    /**
     * On a point that is not a station an allow-only list lets only its locomotives pass: the same list, read in its
     * mode.
     *
     * MUTATION: read an allow-only list as a list of exclusions where a route is checked for passage, and this fails.
     */
    @Test
    public void testAnAllowOnlyPointLetsOnlyItsLocomotivesPass() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive first = placed(layout);
        Locomotive second = other(first);

        list(layout, "EX_Middle", second).setAllowOnlyListed(true);

        assertFalse(usesPoint(layout.getPossiblePaths(first, false), "EX_Middle"),
            "a locomotive an allow-only point does not name was routed through it");

        layout.moveLocomotive(second.getName(), "EX_Start", false);

        assertTrue(usesPoint(layout.getPossiblePaths(second, false), "EX_Middle"),
            "the locomotive an allow-only point names was refused passage through it");
    }

    /**
     * And the mode survives a save: written beside the list as `excludedLocsMode: whitelist` and read back, where a
     * list of exclusions writes no mode at all.
     *
     * MUTATION: leave the mode out of the saved layout, or out of the reading, and this fails.
     */
    @Test
    public void testAnAllowOnlyListSurvivesASave() throws Exception
    {
        Layout layout = twoWaysRound();

        Locomotive first = placed(layout);
        Locomotive second = other(first);

        Point far = list(layout, "EX_Far", first);
        far.setAllowOnlyListed(true);

        list(layout, "EX_Middle", second);

        assertEquals(far.toJSON().optString(Point.EXCLUDED_LOCS_MODE, null), Point.ALLOW_ONLY_LISTED,
            "an allow-only list was saved without its mode, so it comes back as a list of exclusions");

        assertFalse(layout.getPoint("EX_Middle").toJSON().has(Point.EXCLUDED_LOCS_MODE),
            "a list of exclusions was saved with a mode");

        // as a saved layout has one, or it does not load
        layout.setDefaultLocSpeed(30);

        Layout back = Layout.fromJSON(layout.toJSON(), model);

        assertTrue(back.isValid(), "precondition: the saved layout does not load: " + back.getInvalidReason());

        Point farBack = back.getPoint("EX_Far");

        assertNotNull(farBack, "precondition: the saved layout came back without EX_Far");

        assertTrue(farBack.isAllowOnlyListed(), "an allow-only list came back from a save as a list of exclusions");
        assertTrue(farBack.excludes(second), "a locomotive an allow-only list does not name is let in after a save");
        assertFalse(farBack.excludes(first), "the locomotive an allow-only list names is kept out after a save");

        assertFalse(back.getPoint("EX_Middle").isAllowOnlyListed(), "a list of exclusions came back as an allow-only list");
    }

    /** Whether the yield probe says autonomy has somewhere to send the train; it has to agree with pickPath. */
    private static boolean theYieldProbeSends(Layout layout, Locomotive loc)
    {
        return Reflect.call(RouteSearch.class, layout.routes(), "hasAutonomousDestination", loc);
    }

    /** Puts the locomotive on the point's list, which keeps out who is on it unless the point is set to allow only them. */
    private static Point list(Layout layout, String point, Locomotive loc)
    {
        layout.getPoint(point).setExcludedLocs(new HashSet<>(Arrays.asList(loc)));

        return layout.getPoint(point);
    }

    /**
     * Start, a plain intermediate point, a station in the middle, and a station beyond it, plus a second way round that
     * avoids the intermediate point but not the middle station, so each test can turn exactly one thing off.
     */
    private static Layout twoWaysRound() throws Exception
    {
        Layout layout = TrackPlan.on(model, 301).stations("EX_Start", "EX_Through", "EX_Far").plain("EX_Middle", "EX_Around")
            .line("EX_Start", "EX_Middle", "EX_Through", "EX_Far").line("EX_Start", "EX_Around", "EX_Through").layout();

        // A station, but not one autonomy may send a train TO; otherwise "was it refused" becomes "which of two came
        // up".
        layout.getPoint("EX_Through").setAutoDestination(false);

        return layout;
    }

    private static Locomotive placed(Layout layout) throws Exception
    {
        Locomotive loc = model.getLocByName(model.getLocList().get(0));
        layout.moveLocomotive(loc.getName(), "EX_Start", false);

        return loc;
    }

    /** Whether any offered route passes through this point, at either end of any of its edges. */
    private static boolean usesPoint(List<List<Edge>> paths, String name)
    {
        for (List<Edge> path : paths)
        {
            for (Edge edge : path)
            {
                if (name.equals(edge.getStart().getName())
                    || name.equals(edge.getEnd().getName())) return true;
            }
        }

        return false;
    }
    /**
     * A second locomotive from the database, borrowed like `placed` so this class owns no addresses, and asserted to be
     * a different object (two names resolving to one locomotive would make the test ask one question twice).
     */
    private static Locomotive other(Locomotive notThisOne) throws Exception
    {
        for (String name : model.getLocList())
        {
            Locomotive candidate = model.getLocByName(name);

            if (candidate != null && !candidate.equals(notThisOne)) return candidate;
        }

        throw new AssertionError(
            "the locomotive database holds only one locomotive, so there is no second one to ask about");
    }

    /** Beta's tag, whether it is a station, whether barred from the west, its list and mode, and whether Y may pass. */
    @DataProvider(name = "betasThatListTrains")
    public static Object[][] betasThatListTrains()
    {
        return new Object[][]
        {
            {"RQ1", true, true, "RSA65 Y", null, true},
            {"RQ2", true, true, "RSA65 X", Point.ALLOW_ONLY_LISTED, true},
            {"RQ3", false, false, "RSA65 X", Point.ALLOW_ONLY_LISTED, false},
        };
    }

    /**
     * A station whose arrival from one side is barred still lets the trains its list keeps out drive through it that
     * way: a station's list says who may not STOP there, so it is asked of the square, not of the barred side's copy
     * (no destination).  The control: on a plain sensor the list is still a wall.
     *
     * MUTATION: ask the copy's own destination flag again, in `Layout.isPathClear` or in Return Home's
     * `HomeStaging.canEnter`, and this fails.
     */
    @Test(dataProvider = "betasThatListTrains")
    public void testABarredSideDoesNotTurnAStationsListIntoAWall(String tag, boolean station, boolean barred, String listed,
        String mode, boolean passes) throws Exception
    {
        aTrain("RSA65 X", 2901);
        Locomotive y = aTrain("RSA65 Y", 2902);

        lineAcrossBeta(tag, station, barred, mode, listed);

        Layout rail = model.getAutoLayout();
        List<Edge> path = eastThroughBeta(rail, tag);
        assertNotNull(path, tag + ": precondition: no path east through Beta");

        Point beta = path.get(0).getEnd();

        if (barred)
        {
            assertFalse(beta.isDestination(), tag + ": precondition: the copy for the barred side is a destination,"
                + " so this case tests nothing");
        }

        path.get(0).getStart().setLocomotive(y);

        assertEquals(rail.isPathClear(path, y, false), passes, tag + ": a train the list keeps out "
            + (passes ? "could not drive through the station" : "drove through the plain sensor") + " - "
            + Layout.getLastError());

        Object planned = Reflect.call(HomeStaging.class, HomeStaging.snapshot(rail), "canEnter", beta, y,
            new HashSet<String>(), new HashMap<Point, Locomotive>());

        assertEquals(planned, passes, tag + ": Return Home's planner "
            + (passes ? "would not drive a train the list keeps out through the station"
                : "drove a train through the plain sensor its list walls off"));
    }

    /**
     * An old autonomy.json imported into a configuration leaves the list of an allow-only square as it is: the file's
     * list says who is kept OUT.  The control: a square with no mode still takes the file's list.
     *
     * MUTATION: gap-fill the list whatever the square's mode, and this fails.
     */
    @Test
    public void testAnOldFileDoesNotFillAnAllowOnlySquaresList() throws Exception
    {
        Locomotive x = aTrain("RSA65 X", 2901), y = aTrain("RSA65 Y", 2902);

        for (boolean allowOnly : new boolean[] {true, false})
        {
            String tag = allowOnly ? "RQ4" : "RQ5";

            // Beta's sensor is the line's second
            int betaSensor = nextSensor + 1;
            AutonomySession s = lineAcrossBeta(tag, true, false, allowOnly ? Point.ALLOW_ONLY_LISTED : null);

            JSONObject legacy = new JSONObject();

            legacy.put("points", new JSONArray().put(new JSONObject().put("name", tag + "Old")
                .put("s88", betaSensor).put("station", true).put("excludedLocs", new JSONArray().put("RSA65 Y"))));

            legacy.put("edges", new JSONArray());

            s.imports().importLegacy(legacy);

            s.rebuild();

            model.parseAuto(s.buildConfiguration());

            Point beta = model.getAutoLayout().getPoints().stream()
                .filter(point -> point.getName().startsWith(tag + "Beta")).reduce((one, next) -> next).orElse(null);

            assertNotNull(beta, tag + ": precondition: Beta was not built");

            if (allowOnly)
            {
                assertTrue(beta.excludes(x) && beta.excludes(y), "an old file's list - the locomotives it kept OUT - became"
                    + " the only ones an allow-only square lets in: excludes X " + beta.excludes(x) + ", excludes Y "
                    + beta.excludes(y));
            }
            else
            {
                assertTrue(!beta.excludes(x) && beta.excludes(y), "the control: a square with no mode did not take the old"
                    + " file's list: excludes X " + beta.excludes(x) + ", excludes Y " + beta.excludes(y));
            }
        }
    }

    /** Where the next line's sensors start, so no two lines share one. */
    private static int nextSensor = 2950;

    /** A locomotive by name, made if the database has none: reversible, one unit long, with a speed. */
    private static Locomotive aTrain(String name, int address)
    {
        Locomotive l = model.getLocByName(name);

        if (l == null) l = model.newMM2Locomotive(name, address);

        l.setReversible(true);
        l.setTrainLength(1);
        l.setPreferredSpeed(30);

        return l;
    }

    /**
     * A line Alpha - Beta - Gamma - Delta, built by the setup's own builder; Alpha and Delta must turn.
     * `betaStation`: Beta is a station; `barredFromWest`: arriving at Beta from the west may not stop; `mode` and
     * `list` are Beta's list's mode (or null) and names.
     */
    private static AutonomySession lineAcrossBeta(String tag, boolean betaStation, boolean barredFromWest, String mode,
        String... list) throws Exception
    {
        int first = nextSensor;
        nextSensor += 10;
        for (int i = 0; i < 4; i++) model.newFeedback(first + i, null);

        LayoutDiagram page = new LayoutDiagram("main", 9, 3, null, null);
        Diagrams.row(page, 1, 1, "FSFSFSF", first, first + 1, first + 2, first + 3);
        page.setPageId("1");

        AutonomySession s = new AutonomySession(Files.createTempDirectory("rsa65-" + tag).toFile());

        s.open(Arrays.asList(page));
        s.initialize(tag);

        TileGraph.TileKey alpha = new TileGraph.TileKey("main", 1, 1),
            beta = new TileGraph.TileKey("main", 3, 1),
            gamma = new TileGraph.TileKey("main", 5, 1),
            delta = new TileGraph.TileKey("main", 7, 1);

        for (TileGraph.TileKey t : Arrays.asList(alpha, gamma, delta)) s.stations().setStation(t, true);

        if (betaStation) s.stations().setStation(beta, true);

        s.stations().setPointName(alpha, tag + "Alpha");
        s.stations().setPointName(beta, tag + "Beta");
        s.stations().setPointName(gamma, tag + "Gamma");
        s.stations().setPointName(delta, tag + "Delta");

        s.stations().setPointProperty(alpha, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);
        s.stations().setPointProperty(delta, AutonomyBuilder.MUST_REVERSE, Boolean.TRUE);

        if (barredFromWest)
        {
            s.stations().setBarredArrivals(beta, new LinkedHashSet<>(Arrays.asList(TilePorts.Side.W)));
        }

        if (list.length > 0) s.stations().setPointProperty(beta, "excludedLocs", new JSONArray(Arrays.asList(list)));

        if (mode != null) s.stations().setPointProperty(beta, Point.EXCLUDED_LOCS_MODE, mode);

        s.rebuild();

        model.parseAuto(s.buildConfiguration());

        return s;
    }

    /** Alpha to Gamma eastbound through a copy of Beta, from the built railway's own edges; null if there is none. */
    private static List<Edge> eastThroughBeta(Layout rail, String tag)
    {
        for (Edge in : rail.getEdges())
        {
            if (!in.getStart().getName().startsWith(tag + "Alpha") || !in.getEnd().getName().startsWith(tag + "Beta")) continue;

            for (Edge out : rail.getEdges())
            {
                if (out.getStart() == in.getEnd() && out.getEnd().getName().startsWith(tag + "Gamma")) return Arrays.asList(in, out);
            }
        }

        return null;
    }
}
