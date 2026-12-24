package core;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.RouteSearch;
import org.traincontrol.automation.StandingTrains;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automation.TrainFit;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import support.Components;
import support.DiskState;
import support.Reflect;
import support.TestStation;
import support.TrackPlan;
import support.Trips;
import static org.testng.Assert.*;

/**
 *
 */
public class testAutoLayout
{    
    public static MarklinControlStation model;

    private static final List<String> TEST_LOCOMOTIVES = Arrays.asList("Test loc MU 1+2", "Test loc MU 3+2", "Test loc 1",
        "Test loc 1 copy", "Test loc 2", "Test loc 3", "Test loc 4", "Test loc 5", "Test loc 1 DCC", "Test loc MU CS");

    /** What the two locomotives that claims borrow were set to as the claim began */
    private final Map<Locomotive, Integer> lengthsBefore = new HashMap<>();
    private boolean reversibleBefore;
    
    public testAutoLayout()
    {
    }
    
    @Test
    public void testAutoRoute()
    { 
        Layout layout = model.getAutoLayout();
        
        MarklinRoute r = model.getRoute("Testcase Route 1");
        
        layout.setActivateRouteIDs(Collections.singletonList(r.getId()));
        layout.setActivateRoutes(false);
        
        assertEquals(r.isEnabled(), false);

        // A SECOND ROUTE, ENABLED, which autonomy has to switch off.  The test configuration holds only the route
        // above, so without it the loop at the end would have nothing to disable and could not fail.
        model.newRoute("AR switched off by autonomy", 9823,
            Collections.singletonList(RouteCommand.RouteCommandStop()), 8873,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, true, null);

        MarklinRoute other = model.getRoute("AR switched off by autonomy");

        other.enable();

        assertEquals(other.isEnabled(), true);

        // This should not enable the route
        model.applyAutonomyRouteActivations();

        layout.setActivateRoutes(true);
        assertEquals(r.isEnabled(), false);

        // This should now enable the route
        model.applyAutonomyRouteActivations();

        assertEquals(r.isEnabled(), true);

        // And disable all other routes
        int others = 0;

        for (MarklinRoute otherRoute : model.getRoutes())
        {
            assertEquals(otherRoute.isEnabled(), otherRoute.getId() == r.getId());
            if (otherRoute.getId() != r.getId()) others++;
        }

        assertTrue(others > 0, "there is no other route, so nothing was disabled");
    }
    
    /**
     * A route autonomy activates is really watching its sensor: only `executeAutoRoute()` parks a thread on the s88.
     *
     * MUTATION: delete `r.executeAutoRoute();` from `applyAutonomyRouteActivations` and this fails while
     * `testAutoRoute` stays green.
     */
    @Test
    public void testAnActivatedRouteIsArmedAndNotJustFlagged() throws Exception
    {
        MarklinAccessory acc = straightSwitch(295);
        String sensor = model.newFeedback(8871, null).getName();

        // Built disabled, so nothing is armed until autonomy says so - which is the sequence under test.
        MarklinRoute route = routeThrowing("AR arm probe", 9821, 295, 8871, false);

        assertFalse(route.isEnabled(), "precondition: the route starts disarmed");

        autonomyActivatesOnly(9821);

        assertTrue(route.isEnabled(), "precondition: autonomy reports the route as enabled");

        pulseFeedback(sensor);

        assertTrue(acc.isSwitched(),
            "autonomy enabled the route and the sensor then fired, but the turnout did not move - "
            + "so the route carries the flag and nothing is watching the railway.  enable() sets a "
            + "boolean; executeAutoRoute() is what parks the monitor");
    }

    /**
     * A route autonomy switches off really stops firing (the parked monitor tests `enabled` after each wait).
     *
     * MUTATION: take the `r.disable()` out of the non-listed branch of `applyAutonomyRouteActivations`
     * and this fails.
     */
    @Test
    public void testADeactivatedRouteStopsFiring() throws Exception
    {
        MarklinAccessory acc = straightSwitch(297);
        String sensor = model.newFeedback(8872, null).getName();

        MarklinRoute route = routeThrowing("AR disarm probe", 9822, 297, 8872, true);

        route.enable();
        route.executeAutoRoute();

        Thread.sleep(600);

        // THE CONTROL: it fires while it is armed, so the assertion below is about the disarming.
        pulseFeedback(sensor);
        assertTrue(acc.isSwitched(),
            "control: the route did not fire even while armed, so this test cannot tell a disarmed "
            + "route from a broken fixture");

        acc.setSwitched(false);

        // Autonomy now loads a configuration that does not list this route.
        autonomyActivatesOnly(9823);

        assertFalse(route.isEnabled(), "precondition: autonomy reports the route as disabled");

        pulseFeedback(sensor);
        assertFalse(acc.isSwitched(),
            "the route was switched off by autonomy and still threw its turnout when the sensor "
            + "fired.  Two systems command this railway and the operator was told this one had "
            + "stopped");
    }

    /**
     * Routes armed and disarmed by hand against the configuration's list follow the list again when a run starts, as
     * long as Activate Routes is ticked; with it clear they stay as set.  The run starts with nothing to run.
     */
    private static void aRunStartHoldsToTheRouteList(Consumer<Layout> start) throws Exception
    {
        final Layout layout = model.getAutoLayout();
        final MarklinRoute listed = model.getRoute("Testcase Route 1");
        final boolean wasOn = layout.isActivateRoutes();
        final List<Integer> wasListed = new ArrayList<>(layout.getActivateRouteIDs());
        final boolean listedWas = listed.isEnabled();

        @SuppressWarnings("unchecked")
        final Set<Locomotive> toRun = (Set<Locomotive>) Reflect.get(Layout.class, layout,
            "locomotivesToRun");
        final List<Locomotive> wasToRun = new ArrayList<>(toRun);
        final List<TimetablePath> wasTimetable = new ArrayList<>(layout.getTimetable());

        model.newRoute("AR armed by hand", 9824, Collections.singletonList(RouteCommand.RouteCommandStop()), 8874,
            MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        try
        {
            final MarklinRoute byHand = model.getRoute("AR armed by hand");

            toRun.clear();
            layout.getTimetable().clear();
            layout.setActivateRouteIDs(Collections.singletonList(listed.getId()));

            for (boolean on : new boolean[] { true, false })
            {
                layout.setActivateRoutes(on);

                // Against the list, by hand
                byHand.enable();
                listed.disable();

                start.accept(layout);
                Reflect.set(Layout.class, layout, "running", false);

                assertEquals(byHand.isEnabled(), !on, "a route armed by hand against the list, with Activate Routes "
                    + (on ? "on" : "off") + ", after the run started");
                assertEquals(listed.isEnabled(), on, "a listed route disarmed by hand, with Activate Routes "
                    + (on ? "on" : "off") + ", after the run started");
            }
        }
        finally
        {
            Reflect.set(Layout.class, layout, "running", false);
            toRun.addAll(wasToRun);
            layout.getTimetable().addAll(wasTimetable);
            layout.setActivateRouteIDs(wasListed);
            layout.setActivateRoutes(wasOn);
            if (listedWas) listed.enable(); else listed.disable();
            model.deleteRoute("AR armed by hand");
        }
    }

    /**
     * Start Autonomy holds to the configuration's route list.
     *
     * MUTATION: leave the `applyAutonomyRouteActivations()` call out of `Layout.runLocomotives` and this fails.
     */
    @Test
    public void testStartingAutonomyArmsTheRoutesTheConfigurationLists() throws Exception
    {
        aRunStartHoldsToTheRouteList(Layout::runLocomotives);
    }

    /**
     * A timetable run, Return Home's included, holds to it too.
     *
     * MUTATION: leave the `applyAutonomyRouteActivations()` call out of `RunControl.takeTheClaim` and this fails.
     */
    @Test
    public void testATimetableRunArmsTheRoutesTheConfigurationLists() throws Exception
    {
        aRunStartHoldsToTheRouteList(Layout::executeTimetable);
    }

    /**
     * A route with no sensor cannot be activated, and is not reported as activated: `applyAutonomyRouteActivations`
     * guards the enable on `hasS88()` and logs `autolayoutErrorS88RequiredForAutoFire`, since a route with nothing to
     * watch would claim to be automatic and never fire.
     */
    @Test
    public void testAListedRouteWithNoSensorIsNotActivated() throws Exception
    {
        MarklinRoute route = routeThrowing("AR sensorless probe", 9823, 299, 0, false);

        assertFalse(route.hasS88(), "precondition: the route has no sensor");

        autonomyActivatesOnly(9823);

        assertFalse(route.isEnabled(),
            "a route with no sensor was marked as automatically firing, which it can never do");
    }

    /** The MM2 switch at this address, set straight. */
    private static MarklinAccessory straightSwitch(int address)
    {
        MarklinAccessory turnout = model.getAccessoryByAddress(address, MarklinAccessory.accessoryDecoderType.MM2);
        turnout.setSwitched(false);

        return turnout;
    }

    /** A new route that turns one MM2 switch when its sensor goes from clear to occupied. */
    private static MarklinRoute routeThrowing(String name, int id, int turnout, int sensor, boolean enabled)
    {
        model.newRoute(name, id, Arrays.asList(RouteCommand.RouteCommandAccessory(turnout, Accessory.accessoryDecoderType.MM2,
            true)), sensor, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, enabled, null);

        return model.getRoute(name);
    }

    /** Autonomy loads a configuration that lists this route and no other. */
    private static void autonomyActivatesOnly(int route)
    {
        model.getAutoLayout().setActivateRouteIDs(Collections.singletonList(route));
        model.getAutoLayout().setActivateRoutes(true);
        model.applyAutonomyRouteActivations();
    }

    /**
     * Drives a sensor clear then occupied, holding each state past FEEDBACK_DURATION_THRESHOLD, then
     * allows time for the route body to run.  The same shape testRoutes uses.
     */
    private static void pulseFeedback(String feedbackName) throws InterruptedException
    {
        model.setFeedbackState(feedbackName, false);
        Thread.sleep(400);
        model.setFeedbackState(feedbackName, true);
        Thread.sleep(1500);
    }

    /**
     * An edge's arrival side survives Export JSON and Load JSON, over the whole live configuration.
     *
     * MUTATION: drop the `entrySide` line from `Edge.toJSON` and this fails, reporting 0 sides written.
     */
    @Test
    public void testAnEdgeKeepsItsArrivalSideThroughTheJSON() throws Exception
    {
        // THE BASELINE CONFIGURATION, not the sample layout: entrySide is written by AutonomyBuilder, so the legacy
        // sample has none and the test would pass with nothing to preserve (hence the floor below).
        String file = DiskState.text(new File(System.getProperty("baseline.dir", "test/baseline"), "configuration.json"));

        Layout layout = Layout.fromJSON(file, model);

        assertNotNull(layout, "precondition: the baseline configuration could not be read");

        long sides = arrivalSides(layout);

        assertTrue(sides > 0,
            "precondition: no edge in the baseline configuration has an arrival side, so this test "
            + "would pass vacuously.  AutonomyBuilder is what writes them");

        // The program's own export, read back by the program's own reader.
        Layout back = Layout.fromJSON(layout.toJSON().toString(), model);

        assertNotNull(back, "the exported configuration could not be read back at all");

        long sidesBack = arrivalSides(back);

        assertEquals(sidesBack, sides,
            "the layout has " + sides + " edges with an arrival side and the export brought back "
            + sidesBack + ".  Edge.toJSON did not write entrySide, which Layout.fromJSON reads and the "
            + "field's javadoc says travels in the configuration - so Export JSON then Load JSON lost "
            + "the arrival side of every edge (S14-B3)");
    }

    /** How many of the railway's edges say which side trains arrive by. */
    private static long arrivalSides(Layout layout)
    {
        return layout.getEdges().stream().filter(e -> e.getEntrySide() != null).count();
    }

    /**
     * Test multi unit creation
     */
    @Test
    public void testMultiUnit()
    {         
        Layout layout = model.getAutoLayout();
        
        assertNotEquals(layout, null);
        
        System.out.println(layout.getPoints());

        // Fetch our locomotives
        MarklinLocomotive mu_1_2 = model.getLocByName("Test loc MU 1+2");
        MarklinLocomotive mu_3_2 = model.getLocByName("Test loc MU 3+2");

        MarklinLocomotive l1 = model.getLocByName("Test loc 1");
        MarklinLocomotive l1copy = model.getLocByName("Test loc 1 copy");
        
        MarklinLocomotive l2 = model.getLocByName("Test loc 2");
        MarklinLocomotive l3 = model.getLocByName("Test loc 3");
        MarklinLocomotive l4 = model.getLocByName("Test loc 4");
        MarklinLocomotive l5 = model.getLocByName("Test loc 5");

        MarklinLocomotive l1_dcc = model.getLocByName("Test loc 1 DCC");
        
        MarklinLocomotive mu_1_2_cs = model.getLocByName("Test loc MU CS");
        
        Map<String, Double> locList12 = new HashMap<String, Double>() {{ put(l1.getName(), 1.0); put(l2.getName(), -1.0); }};        
        Map<String, Double> locList2 = new HashMap<String, Double>() {{ put(l2.getName(), -1.0); }};
        Map<String, Double> locList1copy = new HashMap<String, Double>() {{ put(l1copy.getName(), 1.0); }};

        // Initialize multi-units
        mu_1_2_cs.setModelMultiUnitLocomotives(locList12);
        mu_1_2.preSetLinkedLocomotives(locList2);
        mu_3_2.preSetLinkedLocomotives(locList2);
        l5.preSetLinkedLocomotives(locList1copy);
        mu_1_2.setLinkedLocomotives();
        mu_3_2.setLinkedLocomotives();
        l5.setLinkedLocomotives();

        assertTrue(mu_1_2.getLinkedLocomotiveNames().containsKey(l2.getName()));
        assertTrue(mu_3_2.getLinkedLocomotiveNames().containsKey(l2.getName()));
        assertTrue(l5.getLinkedLocomotiveNames().containsKey(l1copy.getName()));

        // Place the locomotive on station 1
        put(mu_1_2, "Station 1");
        
        standsAt(mu_1_2, "Station 1");

        // Place the other mu on station 2.  Station 1 should be cleared.
        put(mu_3_2, "Station 2");
        
        standsNowhere(mu_1_2);
        standsAt(mu_3_2, "Station 2");
        
        // Place loc 2 on station 1.  Station 2 should then be cleared
        put(mu_3_2, "Station 2");
        put(l2, "Station 1");
        standsNowhere(mu_3_2);
        standsAt(l2, "Station 1");

        // Place loc 3 on station 1.  Station 2 should then be cleared
        put(mu_3_2, "Station 2");
        put(l3, "Station 1");
        standsNowhere(mu_3_2);
        standsAt(l3, "Station 1");
        standsNowhere(l2);

        // Place unrelated loc on station 2.  Station 1 should remain the same
        put(l4, "Station 2");
        standsAt(l3, "Station 1");
        standsAt(l4, "Station 2");

        // Place MU 3_2 on another station.  l3 should be cleared from station 1
        put(mu_3_2, "StationArrival");
        standsNowhere(l3);
        standsAt(mu_3_2, "StationArrival");
        
        // Place MU 1_2 on station 1.  MU3_2 should vanish.
        put(mu_1_2, "Station 1");
        standsNowhere(mu_3_2);
        standsAt(mu_1_2, "Station 1");
        standsAt(l4, "Station 2");

        // Place dcc 1 on station 2.  MU 1_2 should stay put
        put(l1_dcc, "Station 2");
        standsAt(mu_1_2, "Station 1");
        standsAt(l1_dcc, "Station 2");

        // Place locomotive 1 on station 1 and 1 dcc on station2, then add 1 copy to StationArrival and locomotive 1 should vanish
        put(l1, "Station 1");
        put(l1_dcc, "Station 2");
        standsAt(l1_dcc, "Station 2");
        standsAt(l1, "Station 1");
        put(l1copy, "StationArrival");
        standsAt(l1_dcc, "Station 2");
        standsNowhere(l1);
        standsAt(l1copy, "StationArrival");
        
        // l5 contains a locomotive with the same address as mu1_2 and l1. l5 should delete l1, and mu1_2 should delete l5
        put(l1, "Station 1");
        standsAt(l1, "Station 1");

        put(l5, "Station 2");
        standsNowhere(l1);
        standsAt(l5, "Station 2");

        put(mu_1_2, "Station 1");
        standsAt(mu_1_2, "Station 1");
        standsNowhere(l5);
        
        // Place CS MU, should overwrite the TC one
        put(mu_1_2_cs, "Station 2");
        standsNowhere(mu_1_2);
        standsAt(mu_1_2_cs, "Station 2");

        // Vice versa
        put(mu_1_2, "Station 1");
        standsNowhere(mu_1_2_cs);
        standsAt(mu_1_2, "Station 1");
        
        // Same with 3_2
        put(mu_1_2_cs, "Station 2");
        put(mu_3_2, "Station 1");
        standsNowhere(mu_1_2_cs);
        standsAt(mu_3_2, "Station 1");

        // Placing l1 should delete cs MU
        put(mu_1_2_cs, "Station 2");
        put(l1, "Station 1");
        standsNowhere(mu_1_2_cs);
        standsAt(l1, "Station 1");

        // Same for l2
        put(mu_1_2_cs, "Station 2");
        put(l2, "Station 1");
        standsNowhere(mu_1_2_cs);
        standsAt(l2, "Station 1"); 
        
        // Should remove l2
        put(mu_1_2_cs, "Station 2");
        standsAt(mu_1_2_cs, "Station 2");
        standsNowhere(l2);         
    }
    
    /** Puts a locomotive on a station by hand, over whatever stands there. */
    private static void put(Locomotive loc, String station)
    {
        model.getAutoLayout().moveLocomotive(loc.getName(), station, true);
    }

    private static void standsAt(Locomotive loc, String station)
    {
        assertEquals(model.getAutoLayout().getLocomotiveLocation(loc), model.getAutoLayout().getPoint(station));
    }

    private static void standsNowhere(Locomotive loc)
    {
        assertEquals(model.getAutoLayout().getLocomotiveLocation(loc), null);
    }

    /** The first rail out of this point ends at that one. */
    private static void leadsTo(String from, String to)
    {
        Layout layout = model.getAutoLayout();

        assertTrue(layout.getNeighbors(layout.getPoint(from)).get(0).getEnd().equals(layout.getPoint(to)));
    }

    /** The search finds a way from this point to that one. */
    private static void reaches(String from, String to) throws Exception
    {
        Layout layout = model.getAutoLayout();

        assertTrue(!layout.bfs(layout.getPoint(from), layout.getPoint(to), null).isEmpty());
    }

    /**
     * Test connections
     */
    @Test
    public void testConnections() throws Exception
    {  
        Layout layout = model.getAutoLayout();
        
        leadsTo("Station 1", "Departure");
        leadsTo("Station 2", "Departure");
        leadsTo("Departure", "Main Track");
        leadsTo("Main Track", "StationArrival");
        assertEquals(layout.getNeighbors(layout.getPoint("StationArrival")).size(), 2);
        
        reaches("Station 1", "StationArrival");
        reaches("Station 2", "StationArrival");
        reaches("StationArrival", "Station 1");
        reaches("StationArrival", "Station 2");
    }
    
    @BeforeClass
    public static void setUpClass() throws Exception
    {
        testAutoLayout.model = TestStation.simulatedInDebug(); 
        model.stop();
        
        reloadSampleLayout();
        
        model.newMM2Locomotive("Test loc MU 1+2", 1);
        model.newMM2Locomotive("Test loc MU 3+2", 3);

        model.newMM2Locomotive("Test loc 1", 1);
        model.newMM2Locomotive("Test loc 1 copy", 1);

        model.newMM2Locomotive("Test loc 2", 2);
        model.newMM2Locomotive("Test loc 3", 3);
        model.newMM2Locomotive("Test loc 4", 4);
        model.newMM2Locomotive("Test loc 5", 5);

        model.newDCCLocomotive("Test loc 1 DCC", 1);
        
        model.newDCCLocomotive("Test loc MU CS", 2);
        model.changeLocAddress("Test loc MU CS", 100, MarklinLocomotive.decoderType.MULTI_UNIT);
        
        model.newRoute("Testcase Route 1", 
                Collections.singletonList(RouteCommand.RouteCommandStop()),
                2001, MarklinRoute.s88Triggers.OCCUPIED_THEN_CLEAR, false, null);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (model == null) return;

        for (String name : TEST_LOCOMOTIVES) model.deleteLoc(name);
        model.deleteRoute("Testcase Route 1");
    }

    @BeforeMethod
    public void setUpMethod() throws Exception
    {
        lengthsBefore.clear();
        for (Locomotive loc : Arrays.asList(train(0), model.getLocByName("Test loc 1"))) lengthsBefore.put(loc, loc.getTrainLength());

        reversibleBefore = train(0).isReversible();
    }

    @AfterMethod
    public void tearDownMethod() throws Exception
    {
        lengthsBefore.forEach(Locomotive::setTrainLength);
        train(0).setReversible(reversibleBefore);

        for (String route : new ArrayList<>(model.getRouteList())) if (route.startsWith("AR ")) model.deleteRoute(route);
    }

    /** One of the station's locomotives, by its place in the list. */
    private static MarklinLocomotive train(int place)
    {
        return model.getLocByName(model.getLocList().get(place));
    }

    /**
     * A locomotive cannot be in two places: setting it on a Point clears every other copy of it.  A Point with no
     * layout behind it (every Point built by hand) is untouched.
     */
    @Test
    public void testALocomotiveCanOnlyBeInOnePlace() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9911).stations("EX_First", "EX_Second", "EX_Third").layout();
        Point first = layout.getPoint("EX_First");
        Point second = layout.getPoint("EX_Second");
        Point third = layout.getPoint("EX_Third");

        Locomotive loc = train(0);

        first.setLocomotive(loc);
        second.setLocomotive(loc);

        assertNull(first.getCurrentLocomotive(),
            "the locomotive is standing in two places, which nothing physical can do");

        assertEquals(second.getCurrentLocomotive(), loc);

        // and from a state that already had it twice - which is what an older configuration file, or a
        // build from before this rule, hands over
        first.setLocomotive(loc);

        assertEquals(first.getCurrentLocomotive(), loc);
        assertNull(second.getCurrentLocomotive());

        third.setLocomotive(loc);

        assertNull(first.getCurrentLocomotive(), "every other copy is cleared, not just the first");
        assertNull(second.getCurrentLocomotive());
        assertEquals(third.getCurrentLocomotive(), loc);
    }

    /**
     * Clearing a Point does not disturb anything else: the sweep runs only when a locomotive is PUT somewhere.
     */
    @Test
    public void testRemovingALocomotiveLeavesTheOthersAlone() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9911).stations("EX_One", "EX_Two").layout();
        Point one = layout.getPoint("EX_One");
        Point two = layout.getPoint("EX_Two");

        Locomotive a = train(0);
        Locomotive b = train(1);

        one.setLocomotive(a);
        two.setLocomotive(b);

        one.setLocomotive(null);

        assertNull(one.getCurrentLocomotive());
        assertEquals(two.getCurrentLocomotive(), b, "a removal swept a platform it had no business at");
    }

    /**
     * Track answered 0 on purpose is measured track of no length: to the Atomic Routes gate and the release escape it
     * stands for, and to every other length rule (the route in and the room walk count on past it; a stretch nobody
     * answered still ends them).
     *
     * MUTATION: count answered track as unmeasured at the gate, at the escape, in the route in or in the room walk, and
     * this fails.
     */
    @Test
    public void testTrackAnsweredZeroIsMeasuredTrack() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9911).stations("AZ_C", "AZ_A", "AZ_B", "AZ_P", "AZ_D").rail("AZ_C", "AZ_A", 3)
            .line("AZ_A", "AZ_B", "AZ_A").layout();
        Edge ca = layout.getEdge("AZ_C", "AZ_A");
        Edge ab = layout.getEdge("AZ_A", "AZ_B");
        Edge ba = layout.getEdge("AZ_B", "AZ_A");
        ca.setPlaces(Arrays.asList("AZ:1"), Arrays.asList(3));

        for (Edge adjacent : new Edge[] {ab, ba})
        {
            adjacent.setPlaces(Arrays.asList("AZ:2", "AZ:3"), Arrays.asList(0, 0));
        }

        assertEquals(releasable(layout).size(), 1, "CONTROL: the rail between AZ_A and AZ_B"
            + " has no length and nobody answered it, so it is the one piece a non-atomic run could release under a"
            + " train - counted: " + releasable(layout));

        // ANSWERED 0 ON PURPOSE - his adjacent tracks.
        ab.setAnsweredPlaces(Arrays.asList("AZ:2", "AZ:3"));
        ba.setAnsweredPlaces(Arrays.asList("AZ:2", "AZ:3"));

        assertEquals(releasable(layout).size(), 0, "the rail was answered 0 on purpose - Adam,"
            + " 2026-09-24, TDU-C6: \"0 lengths count as measures, so non-atomic should be allowed\" - and Atomic Routes"
            + " is still held on for it: " + releasable(layout));

        // THE ESCAPE AGREES, or the gate lets through a railway the runtime then releases under a train.
        assertEquals(Reflect.<Object>call(TrainFit.class, null, "pathIsUnmeasured", Arrays.asList(ab)), Boolean.FALSE, "a path over track answered 0"
            + " is still taken for one with nothing measured, so `tailHasProvablyPassed` hands its edges back at once -"
            + " the gate and the escape have to ask one question");

        // AND THE ROUTE IN COUNTS ON PAST IT, adding nothing: 3, then 0, then 2.  A leg nobody answered still ends it.
        Edge bp = layout.createEdge("AZ_B", "AZ_P");

        bp.setPlaces(Arrays.asList("AZ:4", "AZ:5"), Arrays.asList(1, 1));
        bp.setLength(2);

        List<Edge> road = Arrays.asList(ca, ab, bp);

        assertEquals(TrainFit.measuredRouteIn(road), 5, "the route in stops at a leg answered 0, so a train the 5 measured"
            + " end to end holds is refused - Adam, 2026-09-25: \"allow trains in ... if the total track lengths allow\"");

        MarklinLocomotive loc = model.getLocByName("Test loc 1");

        assertNotNull(loc, "precondition: this class's Test loc 1 is gone");

        loc.setTrainLength(4);

        // THE ROOM WALK TOO: no switch on this road, so the room is the whole of it, over the 0.
        assertEquals(TrainFit.measuredRoomAtTheEndOf(road, loc), Integer.valueOf(5), "the room walk stops at a leg"
            + " answered 0 as if nobody had measured it");

        // AND A ROOM OF 0 IS A ROOM, not an unknown: the leg alone, answered 0, holds nothing.
        assertEquals(TrainFit.measuredRoomAtTheEndOf(Arrays.asList(ab), loc), Integer.valueOf(0), "a leg"
            + " answered 0 is read as a room nobody measured, so nothing is judged there");

        // AND WHERE THE WALK STOPS AT A LEG NOBODY MEASURED, the answered 0 it counted first is still a room of 0.
        Edge da = layout.createEdge("AZ_D", "AZ_A");

        da.setPlaces(Arrays.asList("AZ:6"), Arrays.asList(0));

        assertEquals(TrainFit.measuredRoomAtTheEndOf(Arrays.asList(da, ab), loc), Integer.valueOf(0), "the room"
            + " walk counted a leg answered 0, stopped at one nobody measured, and called the room unknown");

        // A LEG NOBODY ANSWERED STILL ENDS BOTH.
        ab.setAnsweredPlaces(Collections.<String>emptyList());

        assertEquals(TrainFit.measuredRouteIn(road), 2, "CONTROL: the route in counts on past a leg nobody answered");

        assertEquals(TrainFit.measuredRoomAtTheEndOf(road, loc), Integer.valueOf(2), "CONTROL: the room walk counts on"
            + " past a leg nobody answered");
    }

    /**
     * Where two roads part behind a standing train, a rail answered 0 is covered as far as the tail reaches, like a
     * measured one.
     *
     * MUTATION: have either decline a rail answered 0, as both declined a rail with no length, and this fails.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testAnAnsweredRailIsCoveredWhereTheRoadsPart() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9911).stations("RP_X", "RP_Y", "RP_P").rail("RP_X", "RP_P").rail("RP_Y", "RP_P").layout();
        Edge xp = layout.getEdge("RP_X", "RP_P");
        Edge yp = layout.getEdge("RP_Y", "RP_P");

        xp.setPlaces(Arrays.asList("RP:x", "RP:s", "RP:p"), Arrays.asList(0, 0, 0));
        yp.setPlaces(Arrays.asList("RP:y", "RP:s", "RP:p"), Arrays.asList(0, 0, 0));

        xp.setAnsweredPlaces(Arrays.asList("RP:x", "RP:s", "RP:p"));
        yp.setAnsweredPlaces(Arrays.asList("RP:y", "RP:s", "RP:p"));

        MarklinLocomotive loc = model.getLocByName("Test loc 1");

        assertNotNull(loc, "precondition: this class's Test loc 1 is gone");

        loc.setTrainLength(3);

        Map<String, Locomotive> places = new LinkedHashMap<>();
        Object parted = Reflect.call(StandingTrains.class, null, "claimUpToWhereTheRailsPart", Arrays.asList(xp, yp), loc,
            places, new HashSet<String>(), 3, null);

        assertEquals(parted, Boolean.TRUE, "two rails answered 0 were declined as rails nobody measured, so the"
            + " squares they share behind the train are left to the ordinary walk's guess of one road");

        assertEquals(places.keySet(), new LinkedHashSet<>(Arrays.asList("RP:p", "RP:s")), "the"
            + " claim up to where the rails part does not claim the two squares they share: " + places.keySet());

        Set<String> covered = Reflect.call(TailCrossedPrompt.class, null, "reachOf", xp, 3);

        assertEquals(covered, new LinkedHashSet<>(Arrays.asList("RP:p", "RP:s", "RP:x")), "the"
            + " tail question reads a rail answered 0 as reaching nothing, where a tail of 3 lies over all of it: "
            + covered);
    }

    /**
     * A railway can say which track non-atomic mode could release under a train: the one question the atomic-routes
     * gate asks, at all seven of its doors.  The claims are commented where each is asserted.
     *
     * MUTATION: drop the de-duplication and the first claim goes red; replace the reachability walk with the rule it
     * replaced and the fourth does; mark only the direct predecessors of a destination and the sixth does; bound the
     * walk at two levels and the seventh does; drop `!back.isActive()` and the eighth does; delete `Collections.sort`
     * and the last does.
     */
    @Test
    public void testARailwayCountsItsUnmeasuredDrivableTrack() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9911).unsensed("UE_A").stations("UE_B", "UE_C", "UE_D").unsensed("UE_E")
            .stations("UE_F").unsensed("UE_G", "UE_H", "UE_I", "UE_J", "UE_K")
            .rail("UE_A", "UE_B", 3).line("UE_B", "UE_C", "UE_B").rail("UE_C", "UE_D", 2).layout();
        Edge bc = layout.getEdge("UE_B", "UE_C");
        Edge cb = layout.getEdge("UE_C", "UE_B");
        Edge cd = layout.getEdge("UE_C", "UE_D");

        // BOTH DIRECTIONS OF ONE RAIL, neither measured: one piece of track, not two.
        assertEquals(releasable(layout).size(), 1,
            "UE_B and UE_C are joined by one rail written as two edges, and neither has a length, so"
            + " this railway has ONE unmeasured piece of track - it counts "
            + releasable(layout) + ".  Telling the operator 2 about one piece is a number"
            + " that means nothing to him");

        // THE CONTROL: measured end to end, so nothing is in the way of running non-atomic.
        bc.setLength(1);
        cb.setLength(1);

        assertEquals(releasable(layout).size(), 0,
            "every rail has a length and the railway still reports " + releasable(layout)
            + " without one - so a setup that is measured end to end would have non-atomic mode taken"
            + " away from it at every load");

        // AND TRACK NOTHING CAN BE DRIVEN ONTO: the far end switched off, the length taken away.
        cd.setLength(0);
        layout.getPoint("UE_D").setActive(false);

        assertEquals(releasable(layout).size(), 0,
            "the rail into UE_D has no length, but UE_D is switched off - `isPathClear` refuses a path"
            + " whose destination or intermediate point is inactive, so no train can ever be driven"
            + " over it and it must not hold the setting back.  Counted: "
            + releasable(layout));

        // AND AN UNMEASURED RAIL WITH MEASURED TRACK BETWEEN IT AND EVERY DESTINATION: the three above are about rails
        // whose far end IS an active destination, so replacing the reachability walk with "every unmeasured edge" would
        // leave them green.  Refusing the setting for such a rail takes non-atomic mode away from a railway where it is
        // provably safe.

        // ONE-WAY, AND THAT IS THE WHOLE POINT: a train can be sent UE_C -> UE_E and never come back, so there is no
        // unmeasured way from UE_E to any destination; the fifth claim adds the reverse to show the difference.
        Edge ce = layout.createEdge("UE_C", "UE_E");
        Edge ef = layout.createEdge("UE_E", "UE_F");

        ef.setLength(4);

        assertEquals(releasable(layout).size(), 0,
            "UE_C - UE_E has no length, but UE_E is not a destination, the rail is one-way, and the"
            + " only way on from UE_E is measured - so no path over that rail can be an unmeasured"
            + " one and no train can be released onto it.  Counted: "
            + releasable(layout));

        // AND IT COUNTS THE MOMENT THERE IS AN UNMEASURED WAY ON, including the reverse of itself: UE_E -> UE_C is a
        // complete unmeasured path to the destination UE_C.
        Edge ec = layout.createEdge("UE_E", "UE_C");

        assertEquals(releasable(layout).size(), 1,
            "with the reverse direction added and unmeasured, UE_E -> UE_C is itself a path with no"
            + " measurement anywhere on it, ending at the destination UE_C - so the rail CAN be"
            + " released under a train and has to be counted.  Counted: "
            + releasable(layout));

        ec.setLength(5);

        assertEquals(releasable(layout).size(), 0,
            "the way back from UE_E is measured again, so the rail is once more one a train can only"
            + " be sent along.  Counted: " + releasable(layout));

        // AND THE WALK IS A CHAIN, not one hop back from each destination: UE_H reaches a destination only through
        // UE_G, which reaches one only through UE_E, and the rail into UE_G is counted only if the walk got that far.
        layout.createEdge("UE_G", "UE_E");
        layout.createEdge("UE_H", "UE_G");

        ef.setLength(0);

        assertEquals(releasable(layout).size(), 4,
            "UE_H -> UE_G -> UE_E -> UE_F has no measurement anywhere on it and ends at a"
            + " destination, so every one of its rails would be handed back under the train, and so"
            + " would UE_C - UE_E.  Counted: " + releasable(layout)
            + " - a walk that marks only the direct predecessors of a destination finds three of"
            + " them, and one that asks whether a rail's far end IS a destination finds one");

        // AND THE WALK RUNS OUT OF TRACK, NOT OUT OF PATIENCE: a walk bounded at two levels satisfies the claim above,
        // as nothing lies behind UE_H.  One more rail behind it, and only a walk that goes on until nothing is left to
        // mark finds five.
        layout.createEdge("UE_I", "UE_H");

        assertEquals(releasable(layout).size(), 5,
            "UE_I - UE_H is four unmeasured rails from the destination UE_F, and a train on it would"
            + " be handed its own track back like any other.  Counted: "
            + releasable(layout) + " - a walk that stops two marks deep"
            + " finds four");

        // AND A POINT THAT IS SWITCHED OFF IS NOT A WAY THROUGH.  The walk's `isActive` test needs an inactive point
        // with a rail out of it, or the line could be deleted with every claim still green: a rail whose only route to
        // a destination passes through one can never be part of an unmeasured path.
        layout.getPoint("UE_J").setActive(false);

        layout.createEdge("UE_J", "UE_E");
        layout.createEdge("UE_K", "UE_J");

        assertEquals(releasable(layout).size(), 6,
            "UE_J - UE_E ends at a square the walk has marked, so it counts; UE_K - UE_J does not,"
            + " because UE_J is switched off and no path may run through it - a train cannot be"
            + " driven from UE_K to any destination over unmeasured track.  Counted: "
            + releasable(layout) + " - seven means the walk marks squares"
            + " that are off, and a railway is refused non-atomic mode over track nothing can reach");

        // AND IN ALPHABETICAL ORDER: `this.edges` is a HashMap, the message names only the first three, and three
        // arbitrary names that move between runs are no list to work down.
        List<String> named = releasable(layout);

        List<String> sorted = new ArrayList<>(named);

        Collections.sort(sorted);

        assertEquals(named, sorted,
            "the rails come back in the graph's own order, which is a HashMap's and therefore none -"
            + " the refusal shows the first three of them, so on the same railway it would name a"
            + " different three from one run to the next.  " + named);
    }

    /** The unmeasured track a non-atomic run could release under a train. */
    private static List<String> releasable(Layout layout)
    {
        return layout.fit().unmeasuredTrackThatCouldBeReleased();
    }

    /**
     * Locking a path reserves every point along it, not only its destination: the reservation holds a junction the
     * train has passed.  Reserving a path and placing a train do not share an entry point.  In simulate mode.
     */
    @Test
    public void testLockingAPathReservesEveryPointOnIt() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9901).unsensed("RS_A").stations("RS_B", "RS_C").line("RS_A", "RS_B", "RS_C").layout();

        layout.setSimulate(true);

        Locomotive loc = train(0);

        // where the train stands before it departs
        layout.getPoint("RS_A").setLocomotive(loc);

        boolean locked = layout.configureAndLockPath(TrackPlan.path(layout, "RS_A", "RS_B", "RS_C"), loc);

        assertTrue(locked, "the clean path should lock in simulation");

        assertEquals(layout.getPoint("RS_A").getCurrentLocomotive(), loc,
            "the start was swept off its own reservation");

        assertEquals(layout.getPoint("RS_B").getCurrentLocomotive(), loc,
            "the junction the train must pass was left free for another train");

        assertEquals(layout.getPoint("RS_C").getCurrentLocomotive(), loc,
            "the destination was not reserved");
    }

    /**
     * Two trains cannot be routed onto one square, however many Points that square became: occupancy is read across
     * all the copies.  The block ties the copies together, not the s88, which different places share on a real layout.
     */
    @Test
    public void testASecondTrainIsNotRoutedOntoAnOccupiedSquare() throws Exception
    {
        // one square, two arrival-side copies, plus somewhere for each train to start; the copies are one piece of track -
        // which only the builder can say, so it is said here
        Layout layout = TrackPlan.on(model, 9911).unsensed("BK_WestApproach", "BK_EastApproach")
            .stations("BK_Platform (eastbound)", "BK_Platform (westbound)")
            .block("main:5,5", "BK_Platform (eastbound)", "BK_Platform (westbound)")
            .rail("BK_WestApproach", "BK_Platform (eastbound)").rail("BK_EastApproach", "BK_Platform (westbound)").layout();
        Point eastbound = layout.getPoint("BK_Platform (eastbound)");
        Point westbound = layout.getPoint("BK_Platform (westbound)");
        Edge toEast = layout.getEdge("BK_WestApproach", "BK_Platform (eastbound)");
        Edge toWest = layout.getEdge("BK_EastApproach", "BK_Platform (westbound)");

        Locomotive first = train(0);
        Locomotive second = train(1);

        // the first train is standing on the platform, on the eastbound copy
        eastbound.setLocomotive(first);

        assertEquals(westbound.getBlockLocomotive(), first,
            "the other copy of an occupied platform is not free - it is the same track");

        assertTrue(toWest.isOccupied(second),
            "a second train was offered the platform its twin is standing on");

        // and the copy the train is actually on is still occupied for anyone else
        assertTrue(toEast.isOccupied(second));

        // But a LOCK edge asks the narrower question: track held clear so that two routes cannot take one throat at
        // once, not a claim on the platform beyond it, or converging platforms would refuse every route out of either.
        assertFalse(toWest.isLockHeld(second),
            "a lock edge must not be blocked by a train standing on the far platform");

        assertTrue(toWest.isOccupied(second, true),
            "while running ONTO that track is still refused - the copies are one piece of rail");

        // And the same of the copy the train is ACTUALLY standing on: reduction cuts an edge at every sensor, so the
        // sensor a train stands on is never the track a lock edge protects; asked, any train parked next to a junction
        // would be a permanent roadblock.
        assertFalse(toEast.isLockHeld(second),
            "a lock edge must not be blocked by a train standing at the point it leads to");

        // But a lock edge another route is HOLDING is refused, which is the whole mechanism; the symmetric locks are
        // what make the narrow question above safe.
        toEast.setOccupied();

        assertTrue(toEast.isLockHeld(second),
            "a lock edge held by another route must refuse this one");

        toEast.setUnoccupied();

        // while the train already there is not blocked by itself
        assertFalse(toEast.isOccupied(first));
        assertFalse(toWest.isOccupied(first));
    }

    /**
     * The route preference defaults to what every earlier version did, and nothing has to be set for that to be true: a
     * railway driven from a script has no menu to look at, so upgrading must never quietly re-route somebody's trains.
     */
    @Test
    public void testTheRoutePreferenceDefaultsToTheOldBehaviour()
    {
        assertEquals(new Layout(model).getPathPreference(), Layout.PathPreference.RANDOM,
            "the default must be the behaviour existing layouts already have");
    }

    /**
     * "Fewest sensors" counts SENSORS, not hops of the running graph.
     *
     * On a derived graph a square is several Points - one per arrival side - and they share a block.
     * Counting hops therefore counts the model's own structure: two routes crossing exactly the same
     * physical s88s can come out with different numbers, and the route that "wins" wins for a reason
     * nothing on the diagram shows.
     *
     * The fixture makes that concrete.  One way round goes through two Points that are two copies of a
     * single square; the other goes through two genuinely different squares.  By hops they are equal.
     * By sensors the first is one shorter, and that is the one it must take.
     */
    @Test
    public void testFewestSensorsCountsSensorsAndNotGraphHops() throws Exception
    {
        // Two copies of ONE square, the way the builder emits an arrival-side split, and two genuinely different squares:
        // both ways are THREE hops
        Layout layout = TrackPlan.on(model, 81).stations("SC_Start").square("SC_SharedSquare", "SC_Split1", "SC_Split2")
            .plain("SC_PlainA", "SC_PlainB").block("SC_SquareA", "SC_PlainA").block("SC_SquareB", "SC_PlainB")
            .stations("SC_End").line("SC_Start", "SC_Split1", "SC_Split2", "SC_End")
            .line("SC_Start", "SC_PlainA", "SC_PlainB", "SC_End").layout();
        layout.getPoint("SC_Split1").setDestination(false);
        layout.getPoint("SC_Split2").setDestination(false);

        MarklinLocomotive loc = train(0);

        layout.moveLocomotive(loc.getName(), "SC_Start", false);

        layout.setPathPreference(Layout.PathPreference.FEWEST_POINTS);

        assertEquals(nameOfSecondPoint(layout.pickPath(loc)), "SC_Split1",
            "the two routes are the same length in hops, so a hop count cannot tell them apart - "
            + "but one crosses ONE sensor and the other crosses two, and fewest-sensors has to "
            + "take the one that crosses one");
    }

    /**
     * "Least recently visited" sends trains where they have not been.
     *
     * The rule an operator reaches for first, and the one every other rule here cannot express: none
     * of the others knows or cares where trains have already been, so a layout with a favorite loop
     * can leave its far corner untouched all evening.
     */
    @Test
    public void testLeastRecentlyVisitedGoesWhereTrainsHaveNotBeen() throws Exception
    {
        Layout layout = TrackPlan.on(model, 86).stations("LR_Start", "LR_Nearby", "LR_Faraway").rail("LR_Start", "LR_Nearby")
            .rail("LR_Start", "LR_Faraway").layout();

        MarklinLocomotive loc = train(0);

        layout.moveLocomotive(loc.getName(), "LR_Start", false);

        layout.setPathPreference(Layout.PathPreference.LEAST_RECENTLY_VISITED);

        // One of them has just had a train.  The other has never had one.
        layout.noteArrivalForTest("LR_Nearby");

        assertEquals(nameOfSecondPoint(layout.pickPath(loc)), "LR_Faraway",
            "a station that has just had a train was chosen over one that has never had one, so "
            + "the rule is not ranking by where trains have been at all");

        // And now the other way round, so this cannot be passing by luck of the ordering
        Thread.sleep(1100);

        layout.noteArrivalForTest("LR_Faraway");

        assertEquals(nameOfSecondPoint(layout.pickPath(loc)), "LR_Nearby",
            "with the far station now the more recently visited, the choice has to swap - a rule "
            + "that always picks the same one is indistinguishable from no rule");
    }

    /**
     * Where the trains have been survives a setup gesture (`parseAuto` replaces the whole `Layout`): the carry is keyed
     * by point NAME, not `recencyKeyOf`, and must be READABLE across a real `parseAuto`.
     */
    @Test
    public void testTheVisitHistorySurvivesASetupRebuild() throws Exception
    {
        Layout before = model.getAutoLayout();

        assertNotNull(before, "precondition: no autonomy layout is loaded at all");

        // THE SHARED SETUP IS PUT BACK.  This is the only test here that goes through parseAuto, which
        // replaces the layout every other test in this class reads.
        String was = before.toJSON().toString();

        // AND ITS VISITS, which the re-parse below carries forward: put back as they were, not with this test's arrival in
        // them (OB-267)
        Map<String, Long> visitsWere = new HashMap<>(before.routes().getVisitHistory());

        try
        {
            String visited = before.getPoints().iterator().next().getName();

            before.noteArrivalForTest(visited);

            Map<String, Long> history = before.routes().getVisitHistory();

            assertFalse(history.isEmpty(),
                "precondition: noting an arrival at " + visited + " recorded nothing, so there is no"
                + " history for a rebuild to lose");

            // THE GESTURE.  This is what applying a diagram edit or placing a locomotive does.
            model.parseAuto(was);

            Layout rebuilt = model.getAutoLayout();

            assertNotSame(rebuilt, before, "precondition: parseAuto did not actually build a new layout");

            assertEquals(rebuilt.routes().getVisitHistory(), history,
                "after a setup rebuild the layout no longer knows a train has just been to " + visited
                + ", so every station reads as never visited and Least Recently Visited chooses at"
                + " random - the degraded state that rule was written to end (AUR-C3)");
        }
        finally
        {
            model.parseAuto(was);

            Layout restored = model.getAutoLayout();

            ((Map<?, ?>) Reflect.get(Layout.class, restored, "lastArrival")).clear();

            restored.routes().restoreVisitHistory(visitsWere);
        }
    }

    /** The name of the point a route reaches first, which is what says which way it went. */
    private String nameOfSecondPoint(List<Edge> path)
    {
        assertNotNull(path, "no route was offered at all");

        return path.get(0).getEnd().getName();
    }

    /**
     * An accessory this layout already has, borrowed rather than created (newSignal would persist an invented signal
     * in the user's real accessory database).
     *
     * @param which how many to skip, so two tests can each have one of their own
     */
    private MarklinAccessory borrowedAccessory(int which)
    {
        int seen = 0;

        for (int address = 1; address <= 256; address++)
        {
            MarklinAccessory found = model.getAccessoryByAddressIfPresent(
                address, Accessory.accessoryDecoderType.MM2);

            if (found == null) continue;

            if (seen++ == which) return found;
        }

        fail("this layout has no accessories to borrow, so the signal tests cannot run without "
            + "adding one - which is what they exist to avoid");

        return null;
    }

    /**
     * A protecting signal follows the PLATFORM, not one copy of it: the memo that stops a redundant command belongs to
     * the whole square, or a refresh on one copy leaves the signal GREEN with a train standing at the platform.
     */
    @Test
    public void testAProtectingSignalIsRedWheneverThePlatformIsHeld() throws Exception
    {
        Layout layout = TrackPlan.on(model, 101).square("main:5,5", "SIG_east", "SIG_west").layout();
        MarklinAccessory signal = borrowedAccessory(0);

        // Signals are only thrown while trains are being RUN - see refreshProtectingSignal.  Placing
        // one by hand is how a railway is arranged before a run, and driving real ironwork from that
        // is what the guard exists to stop.
        running(layout);

        layout.getPoint("SIG_east").setProtectingSignal(signal.getName());
        layout.getPoint("SIG_west").setProtectingSignal(signal.getName());

        MarklinLocomotive first = train(0);
        MarklinLocomotive second = train(1);

        // a train claims the platform through the west copy
        layout.getPoint("SIG_west").setLocomotive(first);

        assertTrue(signal.isRed(), "a claimed platform must show red");

        // the east copy is written to while the platform is still claimed through the west one.
        // Every occupancy change refreshes the signal, so this is the ordinary door, not a back one.
        layout.getPoint("SIG_east").setLocomotive(second);
        layout.getPoint("SIG_east").setLocomotive(null);

        assertTrue(signal.isRed(), "still claimed - the other copy holds a train");

        // the west copy releases, and the platform is genuinely empty
        layout.getPoint("SIG_west").setLocomotive(null);

        assertTrue(signal.isGreen(), "an empty platform must show green");

        // and now a train really does arrive on the east copy
        layout.getPoint("SIG_east").setLocomotive(first);

        assertTrue(signal.isRed(),
            "the signal was left GREEN with a train standing at the platform");
    }

    /**
     * Two signals, one platform: BOTH follow it.  A platform reachable from two directions needs a signal on each
     * approach; a train standing there has to put both to red and leaving has to release both.  The failure is quiet in
     * the worst way: the approach whose signal was dropped stays green with a train in the platform.
     */
    @Test
    public void testEverySignalGuardingAPlatformIsThrown() throws Exception
    {
        Layout layout = TrackPlan.on(model, 104).stations("BOTH_ENDS").layout();
        MarklinAccessory north = borrowedAccessory(0);
        MarklinAccessory south = borrowedAccessory(1);

        running(layout);

        layout.getPoint("BOTH_ENDS").setProtectingSignals(
            Arrays.asList(north.getName(), south.getName()));

        assertEquals(layout.getPoint("BOTH_ENDS").getProtectingSignals().size(), 2,
            "a platform could not be given two signals at all");

        MarklinLocomotive train = train(0);

        layout.getPoint("BOTH_ENDS").setLocomotive(train);

        assertTrue(north.isRed(), "the first signal stayed green with a train in the platform");
        assertTrue(south.isRed(), "the second signal stayed green with a train in the platform, so "
            + "that approach is unprotected and nothing on the diagram says so");

        layout.getPoint("BOTH_ENDS").setLocomotive(null);

        assertTrue(north.isGreen(), "the first signal was left red on an empty platform");
        assertTrue(south.isGreen(), "the second signal was left red on an empty platform");
    }

    /**
     * Switching a protecting signal by hand asks only in the direction that removes protection (MT-256): green with a
     * train standing there is asked; red there never; either way with the platform empty never.
     *
     * MUTATION: drop `commandingGreen` from `clearsProtection` and the second assertion fails; drop the occupancy half
     * and the third does.
     */
    @Test
    public void testSwitchingAProtectingSignalByHandAsksOnlyOneWay() throws Exception
    {
        Layout layout = TrackPlan.on(model, 210).stations("MT256_PLATFORM").layout();
        MarklinAccessory signal = borrowedAccessory(0);

        running(layout);

        layout.getPoint("MT256_PLATFORM").setProtectingSignals(
            Arrays.asList(signal.getName()));

        MarklinLocomotive train = train(0);

        // THE CONTROL, and step 4 of the manual test: with the platform EMPTY, neither direction is a
        // question.  Without this, "asked when green" passes on a rule that asks about everything.
        assertFalse(layout.locks().clearsProtection(signal, true),
            "control: with no train at the platform, turning its signal green was still a question - "
            + "so the rule is not about occupancy at all");

        assertFalse(layout.locks().clearsProtection(signal, false),
            "control: with no train at the platform, turning its signal red was a question");

        layout.getPoint("MT256_PLATFORM").setLocomotive(train);

        // Step 3: green, with a train standing there.
        assertTrue(layout.locks().clearsProtection(signal, true),
            "turning a protecting signal GREEN with a train standing at the platform it protects "
            + "was not a question.  That is the command that takes protection off, and it is the "
            + "one the operator has to be asked about (MT-256)");

        // Step 2: red, with the same train standing there.
        assertFalse(layout.locks().clearsProtection(signal, false),
            "turning a protecting signal RED was a question.  That is doing what the protection "
            + "mechanism would do anyway - the over-strictness WK3-B1 removed from the route door "
            + "and this rule must not put back");

        // AND AN ACCESSORY THAT PROTECTS NOTHING is never a question, whichever way it is sent.
        assertFalse(layout.locks().clearsProtection(borrowedAccessory(1), true),
            "an accessory that protects no platform was treated as one, so every hand-switched "
            + "turnout on the railway would raise a dialog");

        layout.getPoint("MT256_PLATFORM").setLocomotive(null);

        // And it stops asking the moment the train leaves.
        assertFalse(layout.locks().clearsProtection(signal, true),
            "the train left and the signal is still protected, so the question outlives the train it "
            + "was about");
    }
    /**
     * A square switched out of service refuses trains at every door but its own: inactive endpoints and intermediates
     * are refused in manual mode as well, only an inactive start point is exempt.
     *
     * MUTATION: put `&& this.isAutoRunning()` back on the destination rule and the second assertion
     * fails; refuse the start too and the third does.
     */
    @Test
    public void testAClosedSquareRefusesTrainsExceptAsAStart() throws Exception
    {
        Layout layout = TrackPlan.on(model, 220).stations("SHUT_A", "SHUT_B", "SHUT_C").line("SHUT_A", "SHUT_B", "SHUT_C").layout();
        MarklinLocomotive train = train(0);
        List<Edge> toB = TrackPlan.path(layout, "SHUT_A", "SHUT_B");
        List<Edge> toC = TrackPlan.path(layout, "SHUT_A", "SHUT_B", "SHUT_C");

        layout.getPoint("SHUT_A").setLocomotive(train);

        // NOT running: this is the manual tier, which is exactly what the ruling is about.
        assertFalse(layout.isAutoRunning(),
            "precondition: autonomy must NOT be running, or every rule below is the autonomy one and "
            + "the test says nothing about the manual tier");

        // THE CONTROL: with everything in service the path is clear, so a refusal below is about the
        // closure and not about a fixture that never worked.
        assertTrue(layout.isPathClear(toC, train, false),
            "control: the path must be clear with every square in service, or nothing below is "
            + "measuring what closing one does");

        layout.getPoint("SHUT_C").setActive(false);

        assertFalse(layout.isPathClear(toC, train, false),
            "a hand-driven send was allowed to FINISH on a square switched out of service.  Inactive "
            + "means nothing can pass, and the destination rule was fenced behind isAutoRunning so "
            + "the same square refused a Return Home run and accepted this one");

        layout.getPoint("SHUT_C").setActive(true);
        layout.getPoint("SHUT_B").setActive(false);

        assertFalse(layout.isPathClear(toC, train, false),
            "a hand-driven send was allowed to pass THROUGH a square switched out of service");

        // AND THE START, which is the one case Adam kept.
        layout.getPoint("SHUT_B").setActive(true);
        layout.getPoint("SHUT_A").setActive(false);

        assertTrue(layout.isPathClear(toB, train, false),
            "a train standing on a square that has been switched off can no longer be driven off it.  "
            + "That is how a train is held in place, and it is the whole of the exception: \"just not "
            + "inactive start points\"");

        layout.getPoint("SHUT_A").setActive(true);

        // AND THE DOOR, not only the rule: `getPossiblePaths` is what the right-click menu and the Locomotive commands
        // tab OFFER, and a rule can be tested while its call site is not.
        assertTrue(waysTo(layout, train, "SHUT_C").size() > 0,
            "control: SHUT_C must be offered with every square in service, or the assertion below "
            + "passes on a door that offers nothing at all");

        layout.getPoint("SHUT_C").setActive(false);

        assertFalse(waysTo(layout, train, "SHUT_C").size() > 0,
            "a square switched out of service is still offered as somewhere to send a train by hand.  "
            + "isPathClear refuses it now, so the operator is offered a destination the railway will "
            + "refuse - which is the shape testTheCheckerAgreesWithTheBuild exists to stop");

        layout.getPoint("SHUT_C").setActive(true);
    }

    /** The ways the manual destination doors offer for sending this locomotive to this point. */
    private static List<List<Edge>> waysTo(Layout layout, Locomotive loc, String point)
    {
        return layout.getPossiblePaths(loc, false).stream()
            .filter(path -> path.get(path.size() - 1).getEnd().getName().equals(point)).collect(Collectors.toList());
    }
    /**
     * One signal protecting TWO platforms stays red while either of them is claimed (the release is the failure to
     * catch).
     *
     * MUTATION: make `refreshOneSignal` ask only the point it was called for, rather than every point that lists the
     * signal, and the third assertion fails.
     */
    @Test
    public void testOneSignalProtectingTwoPlatforms() throws Exception
    {
        Layout layout = TrackPlan.on(model, 105).stations("PLATFORM_ONE", "PLATFORM_TWO").layout();
        MarklinAccessory shared = borrowedAccessory(0);

        running(layout);

        // The same signal on both, which is what pairing 63 to R1 and to R0 produces.
        layout.getPoint("PLATFORM_ONE").setProtectingSignals(Arrays.asList(shared.getName()));
        layout.getPoint("PLATFORM_TWO").setProtectingSignals(Arrays.asList(shared.getName()));

        MarklinLocomotive one = train(0);
        MarklinLocomotive two = train(1);

        assertNotSame(one, two, "precondition: two different locomotives are needed, or both "
            + "platforms are claimed by the same one and the release below is not a release");

        // THE CONTROL: green while both stand empty, so the assertions below are about occupancy
        // and not about a signal that was red from the start.
        assertTrue(shared.isGreen(),
            "precondition: the signal must start green, or nothing here shows it turning red");

        layout.getPoint("PLATFORM_ONE").setLocomotive(one);

        assertTrue(shared.isRed(),
            "a shared signal stayed green with a train in the first platform it protects");

        layout.getPoint("PLATFORM_TWO").setLocomotive(two);

        assertTrue(shared.isRed(), "and with both claimed");

        // THE RELEASE, which is the whole test.
        layout.getPoint("PLATFORM_ONE").setLocomotive(null);

        assertTrue(shared.isRed(),
            "one platform emptied and the shared signal went green while the OTHER platform it "
            + "protects still holds a train.  A signal shows one aspect, so two owners have to agree "
            + "- and this is worse than never pairing it, because a green signal in front of an "
            + "occupied platform reads as protection (RG5-C1).  Adam is pairing 63 and 64 to "
            + "TopMainR0 on top of R1 and R2, which is exactly this shape");

        // And only when the last of them lets go.
        layout.getPoint("PLATFORM_TWO").setLocomotive(null);

        assertTrue(shared.isGreen(),
            "both platforms are empty and the shared signal was left red, so it never comes back");
    }
    /**
     * A configuration carrying a list of signals is read back as that list.  parseAuto has always taken a bare string,
     * and a file written before this feature still holds one; both shapes must arrive as a list, or an upgraded railway
     * comes back with every platform unprotected and nothing saying so.
     */
    @Test
    public void testBothShapesOfProtectingSignalAreRead() throws Exception
    {
        // The s88 is written as a NUMBER, and the run-wide delays are present, because parseAuto
        // invalidates the WHOLE layout over either - and an invalidated layout answers null for every
        // point in it, which reads exactly like the signal having been dropped
        String json = "{"
            + "\"points\": ["
            + "  {\"name\": \"OLD_SHAPE\", \"station\": true, \"s88\": 106,"
            + "   \"protectingSignal\": \"Signal 12\"},"
            + "  {\"name\": \"NEW_SHAPE\", \"station\": true, \"s88\": 107,"
            + "   \"protectingSignal\": [\"Signal 12\", \"Signal 14\"]}"
            + "],"
            + "\"edges\": [{\"start\": \"OLD_SHAPE\", \"end\": \"NEW_SHAPE\", \"length\": 1}],"
            + "\"minDelay\": 1, \"maxDelay\": 2, \"defaultLocSpeed\": 35}";

        Layout parsed = Layout.fromJSON(json, model);

        assertEquals(parsed.getPoint("OLD_SHAPE").getProtectingSignals(),
            Arrays.asList("Signal 12"),
            "a pairing written as a bare string was not read, which would unprotect every platform "
            + "on a railway set up before this version");

        assertEquals(parsed.getPoint("NEW_SHAPE").getProtectingSignals(),
            Arrays.asList("Signal 12", "Signal 14"), "a list of signals did not survive the file");

        // and what is read is written back out the same way round
        JSONObject back = parsed.getPoint("NEW_SHAPE").toJSON();

        assertTrue(back.get("protectingSignal") instanceof JSONArray,
            "two signals were exported as something an import would read as one");

        assertTrue(parsed.getPoint("OLD_SHAPE").toJSON().get("protectingSignal") instanceof String,
            "one signal was exported as a list, which the version before this one cannot read");
    }

    /**
     * Arranging the railway does not throw its signals: setting a layout up before a run must not drive real
     * ironwork.  The memo of what each signal was last told is cleared when a run begins.
     */
    @Test
    public void testPlacingATrainByHandDoesNotThrowItsSignals() throws Exception
    {
        Layout layout = TrackPlan.on(model, 106).stations("ARRANGING").layout();
        MarklinAccessory signal = borrowedAccessory(0);
        layout.getPoint("ARRANGING").setProtectingSignal(signal.getName());

        // Whatever it happens to be showing now is what it must still be showing afterwards
        boolean before = signal.isRed();

        MarklinLocomotive train = train(0);

        // Nothing is running: this is somebody setting their railway up
        layout.getPoint("ARRANGING").setLocomotive(train);

        assertEquals(signal.isRed(), before,
            "putting a train on a platform by hand threw its protecting signal.  The railway was "
            + "being arranged, not run, and real ironwork moved");

        layout.getPoint("ARRANGING").setLocomotive(null);

        assertEquals(signal.isRed(), before, "and taking it off again threw it back");

        // A train put on the platform while nothing was running, and left there
        layout.getPoint("ARRANGING").setLocomotive(train);

        assertEquals(signal.isRed(), before, "still arranging, still not throwing anything");

        // And now the run begins.  No occupancy CHANGE is coming for this train - it was already
        // standing there - so the signal is only protected if starting a run asks every signal again.
        running(layout);
        layout.locks().refreshAllProtectingSignals();

        assertTrue(signal.isRed(),
            "the run started with a train already standing at the platform and its signal stayed "
            + "clear.  Nothing calls the refresh for a square whose occupancy has not changed, so "
            + "forgetting the memo is not enough - every signal has to be asked again");
    }

    /**
     * Makes a layout report itself as running, without dispatching anything: isRunning() is true while any locomotive
     * is active, so an entry in the map executePath writes (under the same lock) is enough.
     */
    private static void running(Layout layout)
    {
        synchronized (layout.getActiveLocomotives())
        {
            layout.getActiveLocomotives().put(
                train(0), new ArrayList<>());
        }
    }

    /**
     * One signal, two platforms: red while EITHER is occupied (ask the signal, not the square).
     */
    @Test
    public void testASignalSharedByTwoStationsStaysRedWhileEitherIsHeld() throws Exception
    {
        Layout layout = TrackPlan.on(model, 102).stations("SHARE_A", "SHARE_B").layout();
        MarklinAccessory signal = borrowedAccessory(1);

        running(layout);

        layout.getPoint("SHARE_A").setProtectingSignal(signal.getName());
        layout.getPoint("SHARE_B").setProtectingSignal(signal.getName());

        MarklinLocomotive first = train(0);
        MarklinLocomotive second = train(1);

        layout.getPoint("SHARE_A").setLocomotive(first);
        layout.getPoint("SHARE_B").setLocomotive(second);

        assertTrue(signal.isRed(), "both platforms held");

        layout.getPoint("SHARE_B").setLocomotive(null);

        assertTrue(signal.isRed(),
            "one platform is still occupied, so the signal it protects cannot be green");

        layout.getPoint("SHARE_A").setLocomotive(null);

        assertTrue(signal.isGreen(), "and green once both are clear");
    }

    /**
     * Everything comes back from a configuration that already had two trains on one square: a FILE is a door the hand
     * placement rule does not close, so load itself repairs it.
     */
    @Test
    public void testAConfigurationWithTwoTrainsOnOneSquareIsRepairedOnLoad() throws Exception
    {
        String first = model.getLocList().get(0);
        String second = model.getLocList().get(1);

        String json = "{"
            + "\"points\": ["
            + "  {\"name\":\"LOAD_east\",\"station\":true,\"s88\":110,\"block\":\"main:6,6\","
            + "   \"loc\":{\"name\":\"" + first + "\"}},"
            + "  {\"name\":\"LOAD_west\",\"station\":true,\"s88\":110,\"block\":\"main:6,6\","
            + "   \"loc\":{\"name\":\"" + second + "\"}},"
            + "  {\"name\":\"LOAD_far\",\"station\":true,\"s88\":111}"
            + "],"
            + "\"edges\": ["
            + "  {\"start\":\"LOAD_east\",\"end\":\"LOAD_far\",\"length\":1}"
            + "],"
            + "\"minDelay\":1,\"maxDelay\":2,\"defaultLocSpeed\":35}";

        // parseAuto replaces the model's layout wholesale, and every test in this class shares the one
        // loaded in setUpClass - so this puts it back, or everything after it runs against a railway
        // with three points on it.
        try
        {
            model.parseAuto(json);

            Layout loaded = model.getAutoLayout();

            assertTrue(loaded.isValid(),
                "the configuration must still load - refusing it leaves a railway nobody can use: "
                    + loaded.getInvalidReason());

            int standing = 0;

            for (String name : new String[]{"LOAD_east", "LOAD_west"})
            {
                if (loaded.getPoint(name).getCurrentLocomotive() != null) standing++;
            }

            assertEquals(standing, 1,
                "a file holding two trains on one square put them both back on load");
        }
        finally
        {
            reloadSampleLayout();
        }
    }

    /**
     * Puts back the layout setUpClass loaded, for a test that had to replace it.
     */
    private static void reloadSampleLayout() throws Exception
    {
        model.parseAuto(readTheSample());
    }

    /**
     * The sample autonomy layout this class runs on: a test fixture, not part of the program.
     *
     * @return the file's text
     */
    private static String readTheSample() throws Exception
    {
        return DiskState.text(new File(SAMPLE_AUTONOMY));
    }

    /** Where the sample autonomy layout is, from the project root the tests run in. */
    private static final String SAMPLE_AUTONOMY = "test/sample_autonomy.json";

    /**
     * Every key parseAuto reads off a Point, toJSON writes back, checked by asking the reader: adding a key to both
     * means adding it to this list.
     */
    @Test
    public void testEveryKeyParseAutoReadsIsAlsoWritten() throws Exception
    {
        // Read afresh, so that nothing set below reaches the railway the rest of this class runs on
        Layout layout = Layout.fromJSON(readTheSample(), model);
        Point point = layout.getPoints().iterator().next();

        // A second, unrelated point of the same railway, purely to be named as a blocker
        Point blocker = layout.getPoints().stream().filter(candidate -> candidate != point).findFirst().orElse(null);

        assertNotNull(blocker,
            "precondition: needed a second point of the same layout to name as a blocker");

        // Everything optional set to a non-default, so nothing is omitted for being absent
        point.setBlock("main:9,9");
        point.setProtectingSignal("Signal 12");
        point.setHomeLoc(model.getLocByName("Test loc 1"));
        point.setMaxTrainLength(7);
        point.setPriority(3);
        point.setSpeedMultiplier(0.75);
        point.setAutoDestination(false);
        point.setExcludedLocs(new HashSet<>(Arrays.asList(model.getLocByName("Test loc 2"))));
        point.setAllowOnlyListed(true);
        point.setBlockedBy(Arrays.asList(blocker));

        // Not the default, deliberately: the format omits a field that holds its default ("active" is written only
        // when false), so demanding every key would assert something it does not promise.  What it DOES promise is
        // that a value somebody set is written, so every field is moved off its default first.
        point.setActive(false);

        JSONObject json = point.toJSON();

        // The keys parseAuto looks for on a point, in the reader's order so the two compare by eye.  "terminus",
        // "reversing" and "loc" are checked separately below: the first two are mutually exclusive (each setter
        // refuses the other).
        String[] readsOffAPoint =
        {
            "name", "station", "s88", "x", "y",
            "block", "protectingSignal", "home", "maxTrainLength",
            "active", "autoDestination", "priority", "speedMultiplier",
            "blockedBy", "excludedLocs", "excludedLocsMode"
        };

        for (String key : readsOffAPoint)
        {
            assertTrue(json.has(key),
                "parseAuto reads \"" + key + "\" off a point and toJSON did not write it, so a "
                    + "setup exported and imported comes back without it: " + json.toString());
        }

        // "terminus", "reversing" and "loc" are checked on a standalone Point, so setLocomotive cannot move a
        // locomotive the rest of this class depends on.
        //
        // MUTATION: delete the corresponding `jsonObj.put(...)` in Point.toJSON and export drops that flag or
        // locomotive.
        Point standalone = new Point("Terminus check", true, "999");

        standalone.setTerminus(true);
        assertTrue(standalone.toJSON().has("terminus"),
            "parseAuto reads \"terminus\" off a point and toJSON did not write it");
        standalone.setTerminus(false);

        standalone.setReversing(true);
        assertTrue(standalone.toJSON().has("reversing"),
            "parseAuto reads \"reversing\" off a point and toJSON did not write it");
        standalone.setReversing(false);

        standalone.setLocomotive(model.getLocByName("Test loc 1"));
        assertTrue(standalone.toJSON().has("loc"),
            "parseAuto reads \"loc\" off a point and toJSON did not write it");
    }

    /**
     * A Point with no block is unchanged (every Point of a hand-written configuration): points that share an s88
     * without sharing a square must not start blocking each other.
     */
    @Test
    public void testPointsThatMerelyShareASensorDoNotBlockEachOther() throws Exception
    {
        // two DIFFERENT places that happen to report on one feedback, as a real layout has
        Layout layout = TrackPlan.on(model, 9911).unsensed("BK_Start").stations("BK_ApproachGuard")
            .onTheSensorOf("BK_ApproachGuard", true, "BK_Station").rail("BK_Start", "BK_Station").layout();
        Point guard = layout.getPoint("BK_ApproachGuard");
        Point station = layout.getPoint("BK_Station");
        Edge toStation = layout.getEdge("BK_Start", "BK_Station");

        Locomotive first = train(0);
        Locomotive second = train(1);

        guard.setLocomotive(first);

        assertNull(station.getBlockLocomotive(),
            "these are different places that share a sensor, not one square");

        assertFalse(toStation.isOccupied(second),
            "a shared sensor must not block a path the layout has always allowed");
    }

    /**
     * Somewhere to GO is not somewhere to be sent: a copy can reach only plain points, reversing points or parking,
     * while autonomy sends a train only to a destination.  On the sample layout Tunnel (northbound) offers routes and
     * Tunnel (southbound) offers none.
     */
    @Test
    public void testACopyWithNowhereToBeSentIsNotPlaceable() throws Exception
    {
        // the two arrival copies of one platform: northbound leads on to a real station; southbound only to a plain point
        Layout layout = TrackPlan.on(model, 9911).stations("RD_Platform (northbound)", "RD_Platform (southbound)", "RD_Onward")
            .unsensed("RD_PlainPoint").rail("RD_Platform (northbound)", "RD_Onward")
            .rail("RD_Platform (southbound)", "RD_PlainPoint").layout();
        Point northbound = layout.getPoint("RD_Platform (northbound)");
        Point southbound = layout.getPoint("RD_Platform (southbound)");
        Point deadEnd = layout.getPoint("RD_PlainPoint");

        assertTrue(layout.standingTrains().canReachAnyDestination(northbound),
            "this copy reaches a station and a train placed here can be dispatched");

        assertFalse(layout.standingTrains().canReachAnyDestination(southbound),
            "this copy has an outgoing edge and nowhere to be SENT - a train here never moves");

        // and the plain point itself is a place with no destination beyond it
        assertFalse(layout.standingTrains().canReachAnyDestination(deadEnd));
    }

    /**
     * Parking does not count as somewhere to be sent: a copy whose only reachable station is a berth is a copy a train
     * would sit on forever.
     */
    @Test
    public void testParkingDoesNotMakeACopyPlaceable() throws Exception
    {
        Layout layout = TrackPlan.on(model, 9911).stations("RD_From", "RD_Berth").rail("RD_From", "RD_Berth").layout();
        Point from = layout.getPoint("RD_From");
        Point berth = layout.getPoint("RD_Berth");

        assertTrue(layout.standingTrains().canReachAnyDestination(from), "precondition: a plain station counts");

        berth.setAutoDestination(false);

        assertFalse(layout.standingTrains().canReachAnyDestination(from),
            "a berth is somewhere autonomy will not send a train, so it is not somewhere to go");
    }

    /**
     * A failure part way along a path stops the run, says so, and gives the track back.
     *
     * The rule is Adam's: *"force a graceful stop, alert the user, then unlock."*  The handler stops everything first,
     * which makes releasing safe, then tells the operator (in every language) because the model frees track a train
     * may be standing on.
     *
     * MUTATION: removing the `unlockPath` call from the handler fails the occupancy assertion; removing
     * `stopLocomotives()` fails the one below it.
     */
    @Test
    public void testAFailedPathStopsTheRunAndGivesTheTrackBack() throws Exception
    {
        Layout layout = TrackPlan.on(model, 140).stations("FAIL_FROM", "FAIL_TO").rail("FAIL_FROM", "FAIL_TO").layout();
        model.setFeedbackState(layout.getPoint("FAIL_FROM").getS88(), true);

        Locomotive loc = train(0);

        layout.getPoint("FAIL_FROM").setLocomotive(loc);

        List<Edge> path = TrackPlan.path(layout, "FAIL_FROM", "FAIL_TO");
        assertNotNull(path.get(0), "the fixture produced no edge, so nothing below is exercised");
        // The throw, fifty lines after the path has been locked.
        failsAtTheStart(loc, () -> { });

        layout.runLocomotives();

        // MOVING BEFORE THE FAULT.  The callback throws ahead of anything that gives the train a speed, so a locomotive
        // standing at 0 reads 0 afterwards whether or not the handler stopped it.
        loc.setSpeed(30);

        assertEquals(loc.getSpeed(), 30, "precondition: the locomotive must be moving before the fault");

        theRunThrows(layout, path, loc, "executePath swallowed the failure, so the handler under test never ran");

        assertFalse(layout.isRunning(),
            "the run did not stop itself.  A locomotive is somewhere on a path with nothing tracking "
            + "it and every other train still going, which is the state RC-A11 exists to end");

        for (Edge e : path)
        {
            assertFalse(e.isOccupied(loc),
                "the abandoned path is still locked: " + e.getName() + ".  The handler had already "
                + "removed this locomotive from activeLocomotives and trips "
                + "- which is what getActiveAccs reads - so the track was held by "
                + "nobody and protected by nothing at the same time, until a graph reload.  Adam's "
                + "ruling: stop, alert, then unlock");
        }

        assertFalse(layout.getActiveLocomotives().containsKey(loc),
            "the locomotive is still registered as active, so isRunning() stays true for the rest of "
            + "the session and every guard built on it stands down");

        assertEquals(loc.getSpeed(), 0,
            "the locomotive that failed is still under power.  Adam’s ruling is \"force a graceful "
            + "stop, alert the user, then unlock\", and stopLocomotives() only sets running = false - "
            + "the only thing that stops THIS train is setSpeed(0), and it used to run after the "
            + "release.  unlockPath is synchronized on the layout monitor, which "
            + "configureAndLockPath holds for seconds on a long path, so the train could keep "
            + "running on track the model had just declared free (VD10-B1)");
    }

    /** Has the locomotive's next run do this as its route starts, and then fail. */
    private static void failsAtTheStart(Locomotive loc, Components.Action first)
    {
        loc.setCallback(Layout.CB_ROUTE_START, l ->
        {
            try
            {
                first.run();
            }
            catch (Exception e)
            {
                throw new RuntimeException(e);
            }

            throw new RuntimeException("deliberate mid-path failure");
        });
    }

    /**
     * Runs the route, which has to throw: the handler does not swallow the failure, as executeTimetable's retry loop
     * depends on that.  Returns what it threw.
     */
    private static RuntimeException theRunThrows(Layout layout, List<Edge> path, Locomotive loc, String otherwise)
    {
        try
        {
            layout.executePath(path, loc, 20, null);
        }
        catch (RuntimeException expected)
        {
            return expected;
        }
        finally
        {
            loc.setCallback(Layout.CB_ROUTE_START, null);
        }

        fail(otherwise);

        return null;
    }

    /**
     * A failure does not release an edge the tail had already given up: the handler
     * must hand the trip to `unlockPath`, or each early-released edge is released twice.
     * Seeded, not driven.
     *
     * MUTATION: `unlockPath(path, loc, null)` in the failure, or dropping its `endTrip`, fails this.
     */
    @Test
    public void testAFailureDoesNotReleaseAnEdgeTheTailAlreadyGaveUp() throws Exception
    {
        Layout layout = TrackPlan.on(model, 150).stations("VD10_FROM", "VD10_MID", "VD10_TO")
            .line("VD10_FROM", "VD10_MID", "VD10_TO").layout();
        layout.setAtomicRoutes(false);
        model.setFeedbackState(layout.getPoint("VD10_FROM").getS88(), true);
        Edge first = layout.getEdge("VD10_FROM", "VD10_MID");
        Edge second = layout.getEdge("VD10_MID", "VD10_TO");
        // The throat: `first` names `second` as a lock edge, so releasing `first` releases it too.
        first.addLockEdge(second);

        Locomotive loc = train(0);

        layout.getPoint("VD10_FROM").setLocomotive(loc);

        // The claim is made IN BETWEEN, after the path is locked and before it fails, because that is the sequence the
        // lookup exists for (a throat claimed beforehand refuses the lock and the handler never runs).  Read at the
        // MOMENT OF FAILURE, since a baseline taken beforehand is a different number.
        final int[] atTheMoment = { -1 };
        failsAtTheStart(loc, () ->
        {
            // SEEDED HERE, not before the dispatch: executePathInternal starts the trip's own record when the run
            // starts, overwriting anything put there earlier; by this callback it exists, as when a real tail adds.
            // The tail has given `first` up: cleared, and released, which is what the unlock reads.
            Trips.cleared(layout, loc).add(first);
            Trips.releasedEarly(layout, loc).add(first);

            // And the claim another train makes in between.
            second.setOccupied();

            atTheMoment[0] = claimsOn(second);
        });

        layout.runLocomotives();

        theRunThrows(layout, Arrays.asList(first), loc, "executePath swallowed the failure, so the handler under test never ran");

        // THE COUNT, not the boolean.  `release()` floors at zero and occupancy is a COUNT, so a throat held by two
        // claims and released once is still "occupied", and asserting isOccupied would pass against both orderings.

        assertTrue(atTheMoment[0] > 0, "the callback never ran, so nothing below is exercised");
        assertTrue(layout.releasedBehind(loc).isEmpty(), "the failed trip's record of its track was left behind");

        assertEquals(claimsOn(second), atTheMoment[0],
            "the failure released a throat this locomotive had already given up, taking away the "
            + "claim another train made after the tail went by.  unlockPath reads releasedEarly to "
            + "know which edges not to release twice, and the handler had emptied that map fifty "
            + "lines earlier - so the lookup was null and every early-released edge went again, "
            + "lock edges included.  The ordinary ending clears the map AFTER the release, which is "
            + "where this one clears it now (VD10-A1)");
    }

    /** How many claims hold this edge. */
    private static int claimsOn(Edge edge) throws ReflectiveOperationException
    {
        return (int) Reflect.get(Edge.class, edge, "occupancy");
    }

    /**
     * The diagram menu's split: what autonomy would choose, and what it never would (FR-058).  The menu needs a window,
     * so the predicate it splits on, `isChoosableByAutonomy`, is asserted.
     *
     * MUTATION: making `isChoosableByAutonomy` ignore `isAutoDestination` puts the parking track in the top-level list
     * and fails this.
     */
    @Test
    public void testTheDiagramMenuSplitsOnWhatAutonomyWouldChoose() throws Exception
    {
        Layout layout = TrackPlan.on(model, 160).stations("FR058_PLAIN", "FR058_PARK", "FR058_OFF").layout();
        Point plain = layout.getPoint("FR058_PLAIN");
        Point park = layout.getPoint("FR058_PARK");
        Point off = layout.getPoint("FR058_OFF");

        // A station autonomy may pick.
        assertTrue(layout.isChoosableByAutonomy(plain),
            "an ordinary active station is not choosable, so the fixture says nothing");

        // One the operator has marked as not an automatic destination - valid to send a train to by
        // hand, never picked on its own.  This is the case that would eat a line of the cap.
        park.setAutoDestination(false);

        assertFalse(layout.isChoosableByAutonomy(park),
            "a square marked as not an automatic destination is still being offered to autonomy, so "
            + "the diagram menu would keep it in the capped top-level list (FR-058)");

        // And one switched off, which stays off the menu altogether (the earlier ruling FR-058 does not change).
        off.setActive(false);

        assertFalse(layout.isChoosableByAutonomy(off),
            "a switched-off square is being offered to autonomy");

        // (No assertion reads back the setter two lines above: it would pass for as long as a setter sets.)
    }

    /**
     * A BERTH stays in the base list, and an excluded square leaves the menu (Adam).  The menu asks
     * `isOfferableToOperator`, not `isChoosableByAutonomy(end, locomotive)`.  A berth is offered to a train that cannot
     * reverse, and an ORDINARY terminus is not (OB-205).
     *
     * MUTATION: dropping `isAutoDestination()` from `isOfferableToOperator`'s terminus clause fails the first
     * assertion; dropping the clause entirely fails the second; dropping the exclusion clause fails the third; dropping
     * `isActive` fails the fourth.  The menu's choice of predicate needs a window: that half is MT-266.
     */
    @Test
    public void testATerminusIsOfferedByHandAndAnExcludedSquareIsNotOfferedAtAll() throws Exception
    {
        Layout layout = TrackPlan.on(model, 170).stations("VD11_TERMINUS", "VD11_EXCLUDED").layout();
        Point terminus = layout.getPoint("VD11_TERMINUS");

        terminus.setTerminus(true);

        Locomotive plain = train(0);

        plain.setReversible(false);

        // THE RULING: a train that cannot turn around may still be backed into a BERTH by hand -
        // somewhere autonomy will never send it, which is what that exemption is for.
        terminus.setAutoDestination(false);

        assertTrue(layout.isOfferableToOperator(terminus, plain),
            "a parking berth is being kept off the menu for a non-reversible train. Putting a train"
            + " away by hand is exactly what Adam's 2026-09-01 exemption is for - \"the operator"
            + " asking for that BERTH by hand is no longer refused\" - and it survived the"
            + " narrowing of 2026-09-12");

        // AND THE HALF HE NARROWED IT TO (OB-205): an ordinary terminus, one autonomy may
        // choose, is not offered to a train that could not get out of it again.
        terminus.setAutoDestination(true);

        assertFalse(layout.isOfferableToOperator(terminus, plain),
            "an ordinary terminus is still offered to a train that cannot reverse. Adam, OB-205:"
            + " \"75 407 DB can go from Tunnel to BottomMainC manually, even though it is not"
            + " reversible and this is not a parking berth (excluded from autonomy). it should not"
            + " be allowed to be chosen\"");

        terminus.setAutoDestination(false);

        // AND THE OTHER RULING: an exclusion is not a demotion, it is a removal.
        Point excluded = layout.getPoint("VD11_EXCLUDED");

        assertTrue(layout.isOfferableToOperator(excluded, plain),
            "an ordinary station is already off the menu, so the exclusion below proves nothing");

        excluded.getExcludedLocs().add(plain);

        assertFalse(layout.isOfferableToOperator(excluded, plain),
            "a station that excludes this train is still on its menu - Adam: 'if it excludes the loc, "
            + "don't even include it in the list'");

        // And the earlier ruling this shares a method with, which is the one it must not break.
        excluded.setActive(false);

        assertFalse(layout.isOfferableToOperator(excluded, null),
            "a switched-off square is still on the menu, which is the 2026-09-01 ruling");
    }
    /**
     * A failure during the LOCK PHASE leaves the train where it is standing, and leaves other trains' claims alone.
     *
     * The fixture has to reach the lock loop (a `null` in `lockEdges` throws earlier, in `isPathClear`): a config
     * command is mapped to a null state on an accessory that exists, so `configureEdge(e, null)` throws inside the
     * try and `handleMisconfiguredPath` genuinely runs.  The handler must not unlock over that recovery.
     *
     * MUTATION: in `Journeys.executePath`, unlock a failed route whether or not `mine.claimed`: the second assertion.
     */
    @Test
    public void testALockPhaseFailureLeavesTheTrainWhereItStands() throws Exception
    {
        Layout layout = TrackPlan.on(model, 180).stations("LOCKFAIL_FROM", "LOCKFAIL_MID", "LOCKFAIL_TO")
            .line("LOCKFAIL_FROM", "LOCKFAIL_MID", "LOCKFAIL_TO").layout();

        Locomotive loc = train(0);

        Point start = layout.getPoint("LOCKFAIL_FROM");

        start.setLocomotive(loc);

        List<Edge> path = TrackPlan.path(layout, "LOCKFAIL_FROM", "LOCKFAIL_MID", "LOCKFAIL_TO");
        assertNotNull(path.get(0), "the fixture produced no first edge");
        assertNotNull(path.get(1), "the fixture produced no second edge");

        // An accessory that EXISTS, commanded to a null state.  The preview formats nothing and
        // passes; the lock loop formats it and throws.
        MarklinAccessory real = model.newSwitch(190,
            Accessory.accessoryDecoderType.MM2, false);

        assertNotNull(model.getAccessoryByName(real.getName()),
            "the accessory has to exist, or configureEdge refuses in the preview and the lock loop is "
            + "never reached at all");

        path.get(0).addConfigCommand(real.getName(), null);

        layout.runLocomotives();

        RuntimeException caught = theRunThrows(layout, path, loc, "the lock loop did not throw, so the handler under test never ran");

        // WHERE IT THREW.
        StringWriter trace = new StringWriter();

        caught.printStackTrace(new PrintWriter(trace));

        // `configureEdge` ALONE DOES NOT SAY WHICH: `configureAndLockPath` calls it twice over, through `isPathClear`'s
        // preview and directly in the lock loop, so a stack carrying it fits both the strong window and the weak one.
        // `isPathClear` tells them apart: it is in the preview stack and not in the lock loop's.
        assertTrue(trace.toString().contains("configureEdge"),
            "the failure did not come out of configureEdge at all, so this is not the window ACC-A1 "
            + "is about.  Stack was:" + trace);

        assertFalse(trace.toString().contains("isPathClear"),
            "the failure came out of the PREVIEW rather than the lock loop - isPathClear is in the "
            + "stack, so nothing had been locked and handleMisconfiguredPath had nothing to recover. "
            + "That is the strictly weaker window the second fixture was rejected for.  Stack was:"
            + trace);

        assertFalse(layout.isRunning(),
            "the run did not stop itself, so this is not the state the handler leaves behind");

        assertEquals(start.getCurrentLocomotive(), loc,
            "the failed locomotive was erased from the model.  configureAndLockPath had released what "
            + "it took and re-reserved the train on the point it never left; the handler then "
            + "unlocked the WHOLE path over the top of that, and unlockPath's i == 0 clause cleared "
            + "the start.  The train stands on a square the model believes is empty, so pickPath can "
            + "route another train into it (ACC-A1)");

    }

    /**
     * Autonomy does not send a reversible train to a terminus it could not leave again at its length.  The terminus is
     * first by priority and leads only to a station of 2: a train of 4 is sent to the other station, a train of 2 to
     * the terminus, and the Why Not Moving? reasons say the same.
     *
     * MUTATION: drop the new clause from pickPath's terminus filter and the first assertion fails; have it refuse every
     * terminus and the third does; drop it from the yield probe and the last does.
     */
    @Test
    public void testAReversibleTrainIsNotSentToATerminusItCouldNotLeave() throws Exception
    {
        Layout layout = TrackPlan.on(model, 8964).stations("TL_Start", "TL_Turn", "TL_Short", "TL_Long")
            .line("TL_Start", "TL_Turn", "TL_Short").rail("TL_Start", "TL_Long").layout();
        Point turn = layout.getPoint("TL_Turn");

        turn.setTerminus(true);
        turn.setMaxTrainLength(4);

        // THE FIRST CHOICE: bands are settled in priority order, so a train that may go there is sent there
        turn.setPriority(5);

        layout.getPoint("TL_Short").setMaxTrainLength(2);
        layout.getPoint("TL_Long").setMaxTrainLength(9);

        layout.setPathPreference(Layout.PathPreference.FEWEST_POINTS);

        MarklinLocomotive loc = train(0);

        loc.setReversible(true);
        loc.setTrainLength(4);

        placed(layout, loc, "TL_Start");

        assertEquals(nameOfSecondPoint(layout.pickPath(loc)), "TL_Long", "a reversible train of 4 was sent to a"
            + " terminus that leads only to a station of 2 - it could never leave it again (E2E-B1, BottomMainB)");

        assertNotNull(layout.explainDestinations(loc).get("TL_Turn"), "Why Not Moving? says the train of 4 may go"
            + " to the terminus that autonomy will not send it to");

        // THE CONTROL: a train of 2 fits the station beyond, so it can leave the terminus and is sent there first
        loc.setTrainLength(2);

        assertEquals(nameOfSecondPoint(layout.pickPath(loc)), "TL_Turn", "a reversible train of 2, which fits the"
            + " station beyond the terminus, was not sent to it - the rule refuses a terminus it could leave");

        assertNull(layout.explainDestinations(loc).get("TL_Turn"), "Why Not Moving? gives a reason against a"
            + " terminus the train of 2 is sent to");

        // AND THE YIELD PROBE AGREES - pickPath's mirror, which decides whether the other trains wait for this one.
        // With the other station switched off, the terminus is all there is for a train of 4, and a train autonomy
        // will send nowhere is not one to wait for.
        loc.setTrainLength(4);

        layout.getPoint("TL_Long").setActive(false);

        assertNull(layout.pickPath(loc), "precondition: autonomy found somewhere to send the train of 4");

        assertFalse(Reflect.<Boolean>call(RouteSearch.class, layout.routes(), "hasAutonomousDestination", loc), "the yield probe says autonomy has somewhere to send the"
            + " train of 4, whose only station is a terminus it could not leave - the other trains would stop and wait"
            + " for a train that is never sent");
    }

    /** Puts the locomotive on this station by hand. */
    private static void placed(Layout layout, Locomotive loc, String station)
    {
        assertTrue(layout.moveLocomotive(loc.getName(), station, false), "precondition: the train is not placed");
    }

    /**
     * A clear route is found although a shorter one that throws a switch both ways reaches a square on it first: the
     * search must not mark a square visited the first time any route reaches it.  Asked twelve times, because the
     * answer depends on the order squares are taken in.
     *
     * MUTATION: key the search on the square alone again and this fails.
     */
    @Test
    public void testAClearRouteIsNotHiddenByAConflictingOne() throws Exception
    {
        Layout layout = TrackPlan.on(model, 8970).stations("RV_S").plain("RV_X", "RV_Y", "RV_W").stations("RV_E")
            .line("RV_S", "RV_X", "RV_E").line("RV_S", "RV_Y", "RV_W", "RV_X").layout();
        MarklinAccessory sw = borrowedAccessory(0);
        layout.getEdge("RV_S", "RV_X").addConfigCommand(sw.getName(), Accessory.accessorySetting.STRAIGHT);
        layout.getEdge("RV_X", "RV_E").addConfigCommand(sw.getName(), Accessory.accessorySetting.TURN);

        Locomotive loc = train(0);

        placed(layout, loc, "RV_S");

        for (int ask = 1; ask <= 12; ask++)
        {
            List<List<Edge>> ways = waysTo(layout, loc, "RV_E");
            List<Edge> found = ways.isEmpty() ? null : ways.get(ways.size() - 1);

            assertNotNull(found, "on ask " + ask + " RV_E was not offered: the only clear way there, by RV_Y and RV_W, was"
                + " hidden by the shorter way through RV_X, which throws the switch both ways (RSA59-B1)");

            assertEquals(found.size(), 4, "RV_E was offered by a way that is not the clear one: " + found);
        }

        assertNull(layout.explainDestinations(loc, true).get("RV_E"), "Why Not Moving? (by hand) gives a reason against"
            + " RV_E, which the clear way reaches: " + layout.explainDestinations(loc, true).get("RV_E"));

    }

    /**
     * Two routes of the same length to a station are both offered, every time: the search marks a square when it is
     * taken OFF the queue.  Asked twelve times, because the order depends on how `getNeighbors` shuffles.
     *
     * MUTATION: mark a square when it is put on the queue and this fails.
     */
    @Test
    public void testTwoRoutesOfTheSameLengthAreBothOffered() throws Exception
    {
        Layout layout = TrackPlan.on(model, 8975).stations("EQ_S").plain("EQ_A", "EQ_B", "EQ_X").stations("EQ_E")
            .line("EQ_S", "EQ_A", "EQ_X", "EQ_E").line("EQ_S", "EQ_B", "EQ_X").layout();

        Locomotive loc = train(0);

        placed(layout, loc, "EQ_S");

        for (int ask = 1; ask <= 12; ask++)
        {
            Set<String> via = new TreeSet<>();
            for (List<Edge> path : waysTo(layout, loc, "EQ_E")) via.add(path.get(0).getEnd().getName());

            assertEquals(via, new TreeSet<>(Arrays.asList("EQ_A", "EQ_B")), "on ask " + ask
                + " EQ_E was offered by way of " + via + " only - the other route of the same length was dropped");
        }
    }

    /**
     * Where the only route to a station throws a switch both ways, Why Not Moving? still says so: the search follows a
     * route whose commands disagree and returns it on reaching the station.  The conflict arises a square BEFORE the
     * station.
     *
     * MUTATION: drop a route the moment its commands disagree and this fails.
     */
    @Test
    public void testAConflictThatIsAllThereIsIsStillTheReason() throws Exception
    {
        Layout layout = TrackPlan.on(model, 8980).stations("RC_S").plain("RC_X", "RC_Y").stations("RC_E")
            .line("RC_S", "RC_X", "RC_Y", "RC_E").layout();
        MarklinAccessory sw = borrowedAccessory(0);
        layout.getEdge("RC_S", "RC_X").addConfigCommand(sw.getName(), Accessory.accessorySetting.STRAIGHT);
        layout.getEdge("RC_X", "RC_Y").addConfigCommand(sw.getName(), Accessory.accessorySetting.TURN);

        Locomotive loc = train(0);

        placed(layout, loc, "RC_S");

        String why = layout.explainDestinations(loc, true).get("RC_E");

        assertNotNull(why, "RC_E, which only a route throwing " + sw.getName() + " both ways reaches, has no reason"
            + " against it");

        assertTrue(why.contains(sw.getName()), "RC_E is explained without the switch whose commands disagree: " + why);
    }

    /**
     * Every Point's getBlockLocomotive is what a walk over every Point finds (D362): on the test files, on a built
     * 300- and 1000-point railway, after points are re-blocked, renamed, deleted and added, and after a JSON round trip.
     * A rebuild right after the edits finds the same index the hooks kept.
     *
     * MUTATION: a block index that setBlock, deletePoint or a new Point leaves stale fails this; so does a rebuild that
     * misses or doubles a Point.
     */
    @Test
    public void testEveryBlockQuestionAnswersAsAWalkDoes() throws Exception
    {
        List<Layout> layouts = new ArrayList<>();

        for (String file : new String[] {"test/baseline/configuration.json", SAMPLE_AUTONOMY, "test/autonomy.json"})
        {
            layouts.add(Layout.fromJSON(DiskState.text(new File(file)), model));
        }

        for (int size : new int[] {300, 1000}) layouts.add(blockRing(size));

        int fromACopy = 0;

        for (Layout layout : layouts)
        {
            fromACopy += blocksAnswerAsAWalk(layout);

            List<Point> all = new ArrayList<>(layout.getPoints());

            all.sort((a, b) -> a.getName().compareTo(b.getName()));

            for (int i = 0; i < all.size(); i++)
            {
                Point p = all.get(i);

                if (i % 7 == 1) p.setBlock("moved " + (i % 3));
                else if (i % 11 == 2) p.setBlock(null);
                else if (i % 13 == 3) layout.renamePoint(p.getName(), p.getName() + " renamed");
                else if (i % 17 == 4 && layout.getEdges().stream().noneMatch(e -> e.getStart() == p || e.getEnd() == p))
                {
                    // A train on a deleted Point is on no square of the layout.
                    layout.deletePoint(p.getName());
                    p.setLocomotive(model.getLocByName("Test loc 1"));
                }
                else if (i % 19 == 5) layout.createPoint(p.getName() + " added", false, null).setBlock(p.getBlock());
            }

            fromACopy += blocksAnswerAsAWalk(layout);

            Map<String, List<Point>> kept = blockIndex(layout);

            Reflect.call(StandingTrains.class, layout.standingTrains(), "reindexBlocks");
            assertEquals(blockIndex(layout).keySet(), kept.keySet(), "the rebuild found other blocks");

            for (Map.Entry<String, List<Point>> e : blockIndex(layout).entrySet())
            {
                List<Point> was = kept.get(e.getKey());

                assertEquals(e.getValue().size(), was.size(), "block " + e.getKey());
                assertTrue(e.getValue().stream().allMatch(p -> was.stream().anyMatch(q -> q == p)),
                    "block " + e.getKey());
            }

            fromACopy += blocksAnswerAsAWalk(Layout.fromJSON(layout.toJSON().toString(), model));
        }

        assertTrue(fromACopy > 20, "precondition: only " + fromACopy + " answers came from another copy");
    }

    /** A copy of the layout's block index, block by block. */
    @SuppressWarnings("unchecked")
    private static Map<String, List<Point>> blockIndex(Layout layout) throws Exception
    {
        Map<String, List<Point>> copy = new HashMap<>();

        ((Map<String, List<Point>>) Reflect.get(Layout.class, layout, "copiesByBlock"))
            .forEach((block, copies) -> copy.put(block, new ArrayList<>(copies)));

        return copy;
    }

    /**
     * A run's start rebuilds the block index (D390), so an index a missed hook left stale is right again from then on.
     *
     * MUTATION: autonomy start without reindexBlocks fails this.
     */
    @Test
    public void testAutonomyStartRebuildsTheBlockIndex() throws Exception
    {
        Layout layout = new Layout(model);
        Point here = layout.createPoint("REINDEX_HERE", false, null).setBlock("REINDEX square");
        Point there = layout.createPoint("REINDEX_THERE", false, null).setBlock("REINDEX square");
        Locomotive loc = model.getLocByName("Test loc 1");

        here.setLocomotive(loc);
        Reflect.set(Layout.class, layout, "copiesByBlock", new ConcurrentHashMap<>());
        assertNull(there.getBlockLocomotive(), "precondition: the emptied index still answered");

        try
        {
            layout.runLocomotives();

            assertTrue(layout.isAutoRunning(), "precondition: the run did not start");
            assertSame(there.getBlockLocomotive(), loc, "autonomy started on a stale block index");
        }
        finally
        {
            layout.stopLocomotives();
            here.setLocomotive(null);
        }
    }

    /** A railway of the given size, its squares in two copies and every tenth Point in none. */
    private static Layout blockRing(int size) throws Exception
    {
        Layout layout = new Layout(model);

        for (int i = 0; i < size; i++)
        {
            layout.createPoint("BR " + i, false, null).setBlock(i % 10 == 9 ? null : "square " + (i / 2));
        }

        return layout;
    }

    /**
     * Puts the test trains on Points of distinct squares, one in three of them, then compares every Point's answer with
     * the walk.
     *
     * @return how many answers came from another copy of the square
     */
    private static int blocksAnswerAsAWalk(Layout layout)
    {
        List<Point> all = new ArrayList<>(layout.getPoints());

        all.sort((a, b) -> a.getName().compareTo(b.getName()));

        for (Point p : all) p.setLocomotive(null);

        List<Locomotive> trains = model.getLocomotives().stream()
            .filter(l -> l.getName().startsWith("Test loc")).collect(Collectors.toList());
        Set<String> taken = new HashSet<>();
        int placed = 0, fromACopy = 0;

        for (int i = 0; i < all.size() && placed < trains.size(); i += 3)
        {
            String block = all.get(i).getBlock();

            if (block == null || taken.add(block)) all.get(i).setLocomotive(trains.get(placed++));
        }

        for (Point p : all)
        {
            Locomotive walked = p.getCurrentLocomotive();

            for (Point other : layout.getPoints())
            {
                if (walked != null || p.getBlock() == null) break;

                if (other != p && p.getBlock().equals(other.getBlock())) walked = other.getCurrentLocomotive();
            }

            assertSame(p.getBlockLocomotive(), walked, p.getName() + " in " + p.getBlock());

            if (walked != null && p.getCurrentLocomotive() == null) fromACopy++;
        }

        return fromACopy;
    }
}
