package core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;
import support.Scenario;
import support.StandingTrain;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * Place All at Their Homes (FR-115; Adam: "Place all at their homes.  Teleports locomotives to their home stations,
 * facing the correct way, and clears all other locomotives from other stations (without actually moving anything)").
 *
 * On Adam's frozen railway (`test/operator_layout`), with three locomotives of this class's own: one homed on BottomMainA
 * facing west and standing on RampDown, one homed on BottomMainC with no facing recorded and standing nowhere, and one
 * with no home standing on BottomSecondary.  The setup the tool writes, and the running layout built from it, must have
 * the first two on their homes the right way round and the third nowhere - and nothing else placed.
 */
public class testPlaceAllAtTheirHomes
{
    private static final String HOMED = "FR-115 homed west";
    private static final String HOMED_TOO = "FR-115 homed, no facing";
    private static final String HOMELESS = "FR-115 no home";
    private static final String TWICE = "FR-115 homed twice";

    private Scenario railway;

    private AutonomySession session;

    /** Each claim on a copy of its own, as the setup is what it writes. */
    @BeforeMethod
    public void openHisRailway() throws Exception
    {
        File frozen = new File("test/operator_layout");

        if (!frozen.isDirectory()) throw new AssertionError("test/operator_layout is not here");

        railway = Scenario.openSimulated(frozen);
        session = railway.getSession();

        railway.getModel().stop();
    }

    @AfterMethod(alwaysRun = true)
    public void closeIt()
    {
        if (railway != null) railway.close();

        railway = null;
    }

    /**
     * Every train with a home is put on it, facing the way it was homed, and every other train is taken off - in the
     * setup, and so in the layout built from it.
     *
     * MUTATION: leave the trains without a home where they stand, or ignore the home's facing, or leave a train out of
     * the names the rebuild is given, and this fails.
     */
    @Test
    public void testEveryTrainIsPutOnItsHomeFacingAsHomedAndTheRestTakenOff() throws Exception
    {
        MarklinControlStation model = railway.getModel();

        railway.newTrain(HOMED, 2401);
        railway.newTrain(HOMED_TOO, 2402);
        railway.newTrain(HOMELESS, 2403);

        TileKey mainA = StandingTrain.squareNamed(session, "BottomMainA");
        TileKey mainC = StandingTrain.squareNamed(session, "BottomMainC");
        TileKey ramp = StandingTrain.squareNamed(session, "RampDown");
        TileKey secondary = StandingTrain.squareNamed(session, "BottomSecondary");

        // Both plain copies of BottomMainA placeable, as testATrainComesHomeFacingTheWayItWasHomed has it
        session.stations().setBarredArrivals(mainA, Collections.<Side>emptySet());

        // NOTHING OF HIS STANDING OR HOMED, so the answer is about these three alone
        session.trains().clearEveryPlacement();
        session.trains().clearEveryHome();

        session.trains().setHome(mainA, HOMED, Side.W);
        session.trains().setHome(mainC, HOMED_TOO, null);

        session.trains().placeLocomotive(ramp, HOMED);
        session.trains().placeLocomotive(secondary, HOMELESS);

        // The way a train on BottomMainC faces, from its own copies - what the running layout's home copy would give
        Map<String, Side> facingsAtC = session.getStationIndex().facingsAt(mainC);

        assertTrue(facingsAtC != null && !facingsAtC.isEmpty(), "precondition: BottomMainC has no copy to face");

        Side fallback = facingsAtC.values().iterator().next();

        Set<String> touched = session.trains().placeEveryTrainAtHome(Collections.singletonMap(mainC, fallback));

        // THE SETUP
        Map<TileKey, String> placed = session.trains().placementsAutonomyWillWrite();

        assertEquals(placed.size(), 2, "after Place All at Their Homes the setup places " + placed + ", where it should"
            + " place the two trains with a home and nothing else");

        assertEquals(placed.get(mainA), HOMED, "the train homed on BottomMainA is not placed there: " + placed);
        assertEquals(placed.get(mainC), HOMED_TOO, "the train homed on BottomMainC is not placed there: " + placed);

        assertEquals(String.valueOf(session.stations().getPointProperty(mainA, AutonomyBuilder.FACING)), "W", "the train homed"
            + " on BottomMainA facing west is placed facing " + session.stations().getPointProperty(mainA, AutonomyBuilder.FACING));

        assertEquals(String.valueOf(session.stations().getPointProperty(mainC, AutonomyBuilder.FACING)), fallback.name(), "a home"
            + " recorded with no facing did not take the facing it was given (" + fallback + ")");

        assertTrue(touched.containsAll(Arrays.asList(HOMED, HOMED_TOO, HOMELESS)), "the names the rebuild"
            + " is told about leave one out, and it would put that train back where it stood: " + touched);

        // AND THE LAYOUT BUILT FROM IT
        model.parseAuto(session.buildConfiguration());

        Layout layout = model.getAutoLayout();

        assertNotNull(layout, "the setup did not build: " + Layout.getLastError());

        Point a = layout.getLocomotiveLocation(model.getLocByName(HOMED));

        assertNotNull(a, "the train homed on BottomMainA is nowhere on the layout built from the setup");

        assertEquals(a.getName(), "BottomMainA (westbound)", "the train homed on BottomMainA facing west stands on "
            + a.getName());

        Point c = layout.getLocomotiveLocation(model.getLocByName(HOMED_TOO));

        assertTrue(c != null && c.getName().startsWith("BottomMainC"), "the train homed on BottomMainC stands on "
            + (c == null ? "nothing" : c.getName()));

        assertNull(layout.getLocomotiveLocation(model.getLocByName(HOMELESS)), "the train with no home is still on the"
            + " layout, where every train without one should have been taken off");
    }

    /**
     * A locomotive homed on two squares (an older or hand-edited setup) is put on ONE of them, the one the loader keeps
     * (`Layout.rebuildHomeStations` drops the second), and counted once (FR-115).  Every pair of four stations is
     * tried, because which of two the loader keeps is the order its points iterate in.
     *
     * MUTATION: offer the locomotive on every square it is homed on, or offer the one the loader drops, and this fails.
     */
    @Test
    public void testALocomotiveHomedTwiceIsPlacedOnceWhereTheLoaderKeepsItsHome() throws Exception
    {
        MarklinControlStation model = railway.getModel();

        Locomotive twice = railway.newTrain(TWICE, 2404);

        String[] names = {"BottomMainA", "BottomMainB", "BottomMainC", "BottomInner"};

        List<TileKey> squares = new ArrayList<>();

        for (String name : names) squares.add(StandingTrain.squareNamed(session, name));

        int pairs = 0;

        for (int first = 0; first < squares.size(); first++)
        {
            for (int second = first + 1; second < squares.size(); second++)
            {
                TileKey one = squares.get(first);
                TileKey other = squares.get(second);

                session.trains().clearEveryPlacement();
                session.trains().clearEveryHome();

                // Written straight to the setup, as an older build left it: the editor's door would sweep the first
                session.stations().setPointProperty(one, "home", TWICE);
                session.stations().setPointProperty(other, "home", TWICE);

                String where = names[first] + " and " + names[second];

                assertEquals(session.trains().homesToPlace().size(), 1, "a locomotive homed on " + where + " is offered "
                    + session.trains().homesToPlace() + ", where Place All should count it once");

                // WHICH ONE THE LOADER KEEPS, by loading the setup with both homes still on it
                model.parseAuto(session.buildConfiguration());

                Layout loaded = model.getAutoLayout();

                assertNotNull(loaded, "the setup homing a locomotive on " + where + " did not build: "
                    + Layout.getLastError());

                Point kept = loaded.getHomeStation(twice);

                assertNotNull(kept, "the loader kept no home for a locomotive homed on " + where);

                TileKey keptSquare = session.getStationIndex().squareOf(kept);

                assertEquals(session.trains().homesToPlace().keySet().iterator().next(), keptSquare, "Place All would home a"
                    + " locomotive homed on " + where + " on a different square than the loader keeps (" + kept.getName()
                    + ")");

                session.trains().placeEveryTrainAtHome(Collections.<TileKey, Side>emptyMap());

                Map<TileKey, String> placed = session.trains().placementsAutonomyWillWrite();

                assertEquals(placed.size(), 1, "after Place All the setup places " + placed + " for a locomotive homed on "
                    + where + ", where it should be on one square");

                assertEquals(placed.keySet().iterator().next(), keptSquare, "Place All stood the locomotive on a square"
                    + " other than the one the loader keeps its home on");

                // AND THE CONFIGURATION STILL LOADS VALID
                model.parseAuto(session.buildConfiguration());

                assertNotNull(model.getAutoLayout(), "after Place All the setup with a locomotive homed on " + where
                    + " no longer loads: " + Layout.getLastError());

                pairs++;
            }
        }

        assertEquals(pairs, 6);
    }
}
